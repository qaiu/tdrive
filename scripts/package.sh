#!/usr/bin/env bash
set -euo pipefail
platform=${1:?windows/linux/darwin}
arch=${2:?amd64/arm64}
mkdir -p out
export GOOS="$platform" GOARCH="$arch"
name="TDrive-$platform-$arch"
case "$platform" in
  windows)
    env -u GOOS -u GOARCH go run github.com/tc-hib/go-winres@v0.3.3 make --in scripts/winres.json --arch "$arch"
    CGO_ENABLED=0 go build -trimpath -tags desktop,production -ldflags="-s -w -H windowsgui" -o "out/$name.exe" .
    (cd out && rm -f "$name.zip" && zip -q "$name.zip" "$name.exe" && rm "$name.exe")
    ;;
  linux)
    go build -trimpath -tags desktop,production,webkit2_41 -ldflags="-s -w" -o out/TDrive .
    (cd out && tar -czf "$name.tar.gz" TDrive && rm TDrive)
    ;;
  darwin)
    bundle=out/TDrive.app
    mkdir -p "$bundle/Contents/MacOS" "$bundle/Contents/Resources"
    cp scripts/Info.plist "$bundle/Contents/"
    mkdir -p out/cloud.iconset
    for n in 16 32 128 256 512; do
      sips -z "$n" "$n" frontend/public/cloud.png --out "out/cloud.iconset/icon_${n}x${n}.png" >/dev/null
      sips -z "$((2*n))" "$((2*n))" frontend/public/cloud.png --out "out/cloud.iconset/icon_${n}x${n}@2x.png" >/dev/null
    done
    iconutil -c icns out/cloud.iconset -o "$bundle/Contents/Resources/cloud.icns"
    rm -rf out/cloud.iconset
    export CGO_ENABLED=1 CGO_CFLAGS="-arch $arch -mmacosx-version-min=12.0" CGO_LDFLAGS="-arch $arch -mmacosx-version-min=12.0"
    if [[ $arch == amd64 ]]; then
      export CGO_CFLAGS="-arch x86_64 -mmacosx-version-min=12.0" CGO_LDFLAGS="-arch x86_64 -mmacosx-version-min=12.0"
    fi
    export CGO_LDFLAGS="$CGO_LDFLAGS -framework UniformTypeIdentifiers"
    go build -trimpath -tags desktop,production -ldflags="-s -w" -o "$bundle/Contents/MacOS/TDrive" .
    codesign --force --sign - "$bundle"
    codesign --verify "$bundle"
    ditto -c -k --keepParent "$bundle" "out/TDrive-macos-$arch.zip"
    rm -rf "$bundle"
    ;;
  *) exit 2 ;;
esac
