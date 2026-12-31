"""Stage private native engines. Run from repository root after the UI build."""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess as sp
import sys
import struct
import tarfile
import tempfile
from zipfile import ZipFile

platform, arch, dest = sys.argv[1:]
out = Path(dest).resolve()
out.mkdir(exist_ok=True, parents=True)
cache = Path(os.environ.get("TDRIVE_ENGINE_CACHE", Path.home()/".cache/tdrive"))
cache.mkdir(exist_ok=True, parents=True)
notices = out / "licenses"
shutil.copytree("scripts/licenses", notices, dirs_exist_ok=True)


def fetch(repo, release, name, digest):
    f = cache / name
    if not f.exists():
        url = f"https://github.com/{repo}/releases/download/{release}/{name}"
        sp.check_call(["curl", "--retry", "3", "-fsSL", url, "-o", str(f)+".tmp"])
        Path(str(f)+".tmp").replace(f)
    if hashlib.sha256(f.read_bytes()).hexdigest() != digest:
        sys.exit(f"Integrity check failed for {name}")
    return f


def read(*args):
    return sp.check_output(args, text=True).strip()


def aria(android):
    target, digest = (
        ("aarch64-linux-android", "a22d18b621f06025926f581875b094e89899fda123a7d2286fe5841e1b4e13a1")
        if android else
        ("win-64bit", "67d015301eef0b612191212d564c5bb0a14b5b9c4796b76454276a4d28d9b288")
    )
    name = f"aria2-1.37.0-{target}-build1"
    with ZipFile(fetch("aria2/aria2", "release-1.37.0", name+".zip", digest)) as z:
        for entry in z.namelist():
            if Path(entry).name.startswith(("COPYING", "LICENSE", "AUTHORS")):
                (notices / ("aria2-"+Path(entry).name)).write_bytes(z.read(entry))
        return z.read(name + ("/aria2c" if android else "/aria2c.exe"))


def android():
    lib = Path("android/src/main/jniLibs")
    apk = fetch("mpv-android/mpv-android", "2026-09-17", "app-default-universal-release.apk",
                "c3b505e45b919b767b9867e7f0d16fd823d77bc7c9a6e6b181b80ea60c018a70")
    with ZipFile(apk) as z:
        for entry in z.namelist():
            if re.fullmatch(r"lib/(arm64-v8a|armeabi-v7a|x86|x86_64)/lib[\w+.-]+\.so", entry):
                dest = lib / entry[4:]
                dest.parent.mkdir(exist_ok=True, parents=True)
                dest.write_bytes(z.read(entry))
    for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
        for name in ("libmpv.so", "libplayer.so", "libavcodec.so"):
            assert (lib/abi/name).is_file()
    exe = lib/"arm64-v8a/libaria2c.so"
    exe.write_bytes(aria(True))
    exe.chmod(0o755)


def windows():
    cpu, digest = {
        "amd64": ("x86_64", "9f7cb0c52e4e1297aa5ab2e33fe59273b81646a8d93b9361042d8d4c875d3af5"),
        "arm64": ("aarch64", "2d6c2be4386b90a7f93340df0382272b16769849e1002a055a85dbc7a31786d9")
    }[arch]
    archive = fetch("shinchiro/mpv-winbuild-cmake", "20261210",
                    f"mpv-dev-{cpu}-20261210-git-afd386480c.7z", digest)
    sp.check_call([os.environ.get("SEVEN_ZIP") or shutil.which("7zz") or "7z", "e", "-y", "-r", "-o"+str(out), str(archive), "libmpv-2.dll"])
    assert (out/"libmpv-2.dll").is_file()
    (out/"aria2c.exe").write_bytes(aria(False))


def linux():
    lib = out/"lib"
    lib.mkdir(exist_ok=True)
    aria_bin = os.environ.get("ARIA") or shutil.which("aria2c")
    mpv = os.environ.get("TEST_MPV") or next(Path("/usr/lib").glob("*-linux-gnu/libmpv.so.2"))
    shutil.copy(aria_bin, out/"aria2c")
    shutil.copy(mpv, lib/"libmpv.so.2")
    deps = read("ldd", aria_bin, mpv)
    if "not found" in deps:
        sys.exit(deps)
    # Keep the system loader, glibc and graphics drivers on the host.
    for name, path in re.findall(r"(\S+) => (/\S+)", deps):
        if not re.match(r"lib(c|m|dl|rt|pthread|resolv|util|anl|GL\w*|EGL|drm)\.so\.", name):
            shutil.copy(path, lib/name)
    # Record only packages which contributed files, never the host inventory.
    sources = {Path(path).resolve() for path in re.findall(r"=> (/\S+)", deps)
               if (lib/Path(path).name).exists()}
    sources.update([Path(aria_bin).resolve(),Path(mpv).resolve()])
    owners = sp.run(["dpkg-query","-S",*sorted(sources)],capture_output=True,text=True)
    names = sorted({line.split(": ")[0] for line in owners.stdout.splitlines() if ": " in line})
    versions = read("dpkg-query","-W","-f=${source:Package} ${source:Version}\\n",*names) if names else ""
    (notices/"packages.txt").write_text(versions+"\n"+"\n".join(sorted(f.name for f in sources)))


# Homebrew dropped Intel macOS bottles (Tier 3 since Sept 2026), so `brew install`
# on Intel runners compiles mpv, ffmpeg and every dependency from source.
# Intel builds instead use pinned, checksum-verified prebuilt binaries:
# libmpv from media-kit/libmpv-darwin-build and aria2 plus its libraries from the
# last Homebrew Intel (Sonoma) bottles still published on ghcr.io.
INTEL_MPV = ("media-kit/libmpv-darwin-build", "v0.7.5",
             "libmpv-libs_v0.7.5_macos-amd64-video-full.tar.gz",
             "11dca3223376ec4fad12b75d44cc1827839f88137dc614de23a96e7edebd7825")
INTEL_BOTTLES = {
    # formula: (bottle tag, sha256 of the Sonoma bottle)
    "aria2": ("1.37.0_2", "b88e53b1c54d82af91dea90551fc114b7c02149972d536b9d55a33b12f9a9fd5"),
    "c-ares": ("1.34.6", "841fe91739703803abef71c641ba40486291de060811779e6f6c6bbc79b0e83c"),
    "openssl@3": ("3.6.3", "f81141067a5482b149b6c936fc4c901d19e784a1800810da2f4f7a4ddeaf839d"),
    "libssh2": ("1.11.1_1", "1f270e8ce9bd56c4d7b894d385e04912c64b53be1402d25dfc8b6d7e01521176"),
    "sqlite": ("3.53.4", "bfa1dd82c5cc17a1cdb2dfa7d6911b5d924b97ef761883425c714facb390de89"),
    "gettext": ("1.0", "2cc112cce103be3beb13cc8ba67f521d4e972c4082fd69868d34920d63120c09"),
}
INTEL_CERTS = ("2026-12-03", "e1aab6afe1de59785c1f8ae904b26146abab439ff21954bc3bca35002c5b2eac")


def ghcr_bottle(formula, tag, platform_tag, digest):
    """Download a Homebrew bottle from ghcr.io and verify its SHA-256."""
    import json
    import urllib.request
    name = f"homebrew-{formula.replace('@', '_')}-{tag}-{platform_tag}.tar.gz"
    f = cache / name
    if not f.exists():
        repo = "homebrew/core/" + formula.replace("@", "/")
        token = json.load(urllib.request.urlopen(
            f"https://ghcr.io/token?scope=repository:{repo}:pull", timeout=60))["token"]
        accept = (", ".join(["application/vnd.oci.image.index.v1+json",
                            "application/vnd.docker.distribution.manifest.list.v2+json",
                            "application/vnd.oci.image.manifest.v1+json"]))
        def get(path, acc=None):
            headers = {"Authorization": "Bearer " + token}
            if acc:
                headers["Accept"] = acc
            with urllib.request.urlopen(urllib.request.Request(
                    f"https://ghcr.io/v2/{repo}/{path}", headers=headers), timeout=300) as r:
                return r.read()
        index = json.loads(get("manifests/" + tag, accept))
        manifest = index
        if "manifests" in index:
            ref = f"{tag}.{platform_tag}"
            match = [m for m in index["manifests"]
                     if (m.get("annotations") or {}).get("org.opencontainers.image.ref.name") == ref]
            if not match:
                sys.exit(f"No {ref} bottle for {formula}")
            manifest = json.loads(get("manifests/" + match[0]["digest"], accept))
        data = get("blobs/" + manifest["layers"][0]["digest"])
        Path(str(f) + ".tmp").write_bytes(data)
        Path(str(f) + ".tmp").replace(f)
    if hashlib.sha256(f.read_bytes()).hexdigest() != digest:
        sys.exit(f"Integrity check failed for {name}")
    return f


def macho_load_commands(path):
    """Return (install id, linked libraries, rpaths) of a thin 64-bit Mach-O file."""
    d = Path(path).read_bytes()
    if struct.unpack("<I", d[:4])[0] != 0xFEEDFACF:
        sys.exit(f"{path} is not a thin 64-bit Mach-O file")
    ncmds = struct.unpack("<I", d[16:20])[0]
    off, ident, deps, rpaths = 32, None, [], []
    for _ in range(ncmds):
        cmd, size = struct.unpack("<II", d[off:off+8])
        kind = cmd & 0x7FFFFFFF
        if kind in (0xC, 0xD, 0x1C) or cmd in (0x18, 0x1F, 0x23):
            no = struct.unpack("<I", d[off+8:off+12])[0]
            value = d[off+no:off+size].split(b"\0")[0].decode()
            if kind == 0xD:
                ident = value
            elif kind == 0x1C:
                rpaths.append(value)
            else:
                deps.append(value)
        off += size
    return ident, deps, rpaths


def macho_rewrite(path, new_id=None, changes=None, rpaths=None):
    """Rewrite install names in place, like install_name_tool, without Xcode tools.

    A replacement must fit in the space of the original string inside its load command.
    """
    changes, rpaths = changes or {}, rpaths or {}
    d = bytearray(Path(path).read_bytes())
    if struct.unpack("<I", d[:4])[0] != 0xFEEDFACF:
        sys.exit(f"{path} is not a thin 64-bit Mach-O file")
    ncmds = struct.unpack("<I", d[16:20])[0]
    off = 32
    for _ in range(ncmds):
        cmd, size = struct.unpack("<II", d[off:off+8])
        kind = cmd & 0x7FFFFFFF
        if kind in (0xC, 0xD, 0x1C) or cmd in (0x18, 0x1F, 0x23):
            no = struct.unpack("<I", d[off+8:off+12])[0]
            value = bytes(d[off+no:off+size]).split(b"\0")[0].decode()
            new = None
            if kind == 0xD:
                new = new_id
            elif kind == 0x1C:
                new = rpaths.get(value)
            else:
                new = changes.get(value)
            if new is not None and new != value:
                encoded = new.encode()
                if len(encoded) + 1 > size - no:
                    sys.exit(f"{new} does not fit in place of {value} in {path}")
                d[off+no:off+size] = encoded + b"\0" * (size - no - len(encoded))
        off += size
    Path(path).write_bytes(d)


def darwin_intel():
    tmp = Path(tempfile.mkdtemp(prefix="tdrive-intel-"))
    versions = []
    # libmpv and its bundled dependencies (all @rpath references).
    archive = fetch(*INTEL_MPV)
    with tarfile.open(archive) as t:
        t.extractall(tmp / "mpv")
    libs = next(p for p in (tmp / "mpv").iterdir() if p.is_dir())
    versions.append(f"libmpv {INTEL_MPV[1]} ({INTEL_MPV[0]} {INTEL_MPV[2]})")
    for src in sorted(libs.glob("*.dylib")):
        target = out / ("libmpv.2.dylib" if src.name == "libmpv.dylib" else src.name)
        shutil.copy(src, target)
        target.chmod(0o755)
        # Nix store rpaths do not exist on user Macs; look beside the library instead.
        _, _, rpaths = macho_load_commands(target)
        rp_changes = {rp: "@loader_path" for rp in rpaths if rp.startswith("/nix/")}
        ident = macho_load_commands(target)[0] or ""
        new_id = "@loader_path/" + target.name
        # Keep the original id when the new one would not fit (e.g. "@rpath/libass.dylib").
        macho_rewrite(target, new_id=new_id if len(new_id) <= len(ident) else None, rpaths=rp_changes)
    # aria2 and the libraries it links, from Homebrew Intel bottles.
    roots = {}
    for formula, (tag, digest) in INTEL_BOTTLES.items():
        d = tmp / formula.replace("@", "_")
        with tarfile.open(ghcr_bottle(formula, tag, "sonoma", digest)) as t:
            t.extractall(d)
        roots[formula] = d
        versions.append(f"{formula} {tag} (Homebrew bottle, sonoma)")
    def find(name):
        hits = [p for d in roots.values() for p in d.rglob(name) if p.is_file()]
        if not hits:
            sys.exit(f"{name} not found in Intel bottles")
        return hits[0]
    staged = set()
    def stage(src, name):
        if name in staged:
            return
        staged.add(name)
        target = out / name
        shutil.copy(src, target)
        target.chmod(0o755)
        changes, rp_changes = {}, {}
        for entry in macho_load_commands(target)[1]:
            if entry.startswith(("/usr/lib/", "/System/")):
                continue
            if not entry.startswith(("@@HOMEBREW_PREFIX@@/", "@@HOMEBREW_CELLAR@@/")):
                sys.exit(f"Unexpected dependency {entry} in {name}")
            dep = Path(entry).name
            stage(find(dep), dep)
            changes[entry] = "@loader_path/" + dep
        for rp in macho_load_commands(target)[2]:
            if rp.startswith("@@HOMEBREW_"):
                rp_changes[rp] = "@loader_path"
        macho_rewrite(target, new_id=None if name == "aria2c" else "@loader_path/" + name,
                      changes=changes, rpaths=rp_changes)
    stage(find("aria2c"), "aria2c")
    for name in sorted(staged | {p.name for p in out.glob("*.dylib")}):
        target = out / name
        ident, deps, rpaths = macho_load_commands(target)
        linked = "\n".join([ident or "", *deps, *rpaths])
        if "@@HOMEBREW" in linked or "/nix/" in linked or "/usr/local/" in linked:
            sys.exit(f"Unrelocated dependency in {name}:\n{linked}")
        if struct.unpack("<I", target.read_bytes()[4:8])[0] != 0x01000007:
            sys.exit(f"{name} is not an x86_64 Mach-O file")
        sp.check_call(["codesign", "--force", "--sign", "-", target])
    tag, digest = INTEL_CERTS
    with tarfile.open(ghcr_bottle("ca-certificates", tag, "all", digest)) as t:
        pem = next(m for m in t.getmembers() if m.name.endswith("/cacert.pem"))
        (out / "ca.pem").write_bytes(t.extractfile(pem).read())
    versions.append(f"ca-certificates {tag} (Homebrew bottle)")
    (notices / "packages.txt").write_text("\n".join(versions) + "\n")
    shutil.rmtree(tmp, ignore_errors=True)
    sp.check_call([out / "aria2c", "-v"])


def darwin():
    if arch == "amd64":
        return darwin_intel()
    # Resolve dependencies beside each other so both the helper and aria2c work
    # after moving the application, including on Macs without Homebrew.
    roots = [Path(read("brew","--prefix","mpv"))/"lib/libmpv.2.dylib",
             Path(read("brew","--prefix","aria2"))/"bin/aria2c"]
    prefix = Path(read("brew","--prefix"))
    copied = {}
    def stage(src):
        target = out/src.name
        if target in copied:
            if copied[target] != src.resolve():
                raise ValueError("Library name collision: "+src.name)
            return
        copied[target] = src.resolve()
        shutil.copy(src, target)
        target.chmod(0o755)
        flags = []
        if src.suffix == ".dylib":
            flags += ["-id", "@loader_path/"+src.name]
        for line in read("otool", "-L", src).splitlines()[1:]:
            entry = line.strip().split(" (compatibility")[0]
            if entry.startswith(("/usr/lib/", "/System/")):
                continue
            path = Path(entry.replace("@loader_path",str(src.resolve().parent)))
            if entry.startswith("@rpath/"):
                path = next(p/Path(entry).name for p in
                            (src.resolve().parent,prefix/"lib",*(prefix/"opt").glob("*/lib"))
                            if (p/Path(entry).name).is_file())
            if path.resolve() == src.resolve():
                continue
            stage(path)
            flags += ["-change",entry,"@loader_path/"+path.name]
        if flags:
            sp.check_call(["install_name_tool",*flags,target])
        # lipo requires the input file before the command.
        sp.check_call(["lipo",target,"-verify_arch","arm64" if arch=="arm64" else "x86_64"])
        sp.check_call(["codesign","--force","--sign","-",target])
    for item in roots:
        stage(item)
    (notices/"packages.txt").write_text(read("brew","list","--versions","mpv","aria2",*read("brew","deps","mpv","aria2").split()))
    sp.check_call([out/"aria2c","-v"])


if platform != "darwin":
    certs = sorted(Path("/usr/share/ca-certificates/mozilla").glob("*.crt"))
    if not certs:
        sys.exit("Build on Linux with ca-certificates installed")
    (out/"ca.pem").write_bytes(b"\n".join(c.read_bytes() for c in certs))
elif not (platform == "darwin" and arch == "amd64"):
    cert = Path(read("brew","--prefix","ca-certificates"))/"share/ca-certificates/cacert.pem"
    shutil.copy(cert if cert.exists() else Path(read("brew","--prefix"))/"etc/ca-certificates/cert.pem",out/"ca.pem")
{"android":android,"windows":windows,"darwin":darwin,"linux":linux}[platform]()
