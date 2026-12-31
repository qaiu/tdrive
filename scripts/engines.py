"""Stage private native engines. Run from repository root after the UI build."""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess as sp
import sys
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


def darwin():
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
else:
    cert = Path(read("brew","--prefix","ca-certificates"))/"share/ca-certificates/cacert.pem"
    shutil.copy(cert if cert.exists() else Path(read("brew","--prefix"))/"etc/ca-certificates/cert.pem",out/"ca.pem")
{"android":android,"windows":windows,"darwin":darwin,"linux":linux}[platform]()
