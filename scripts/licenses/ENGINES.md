# T盘 0.9.1 第三方引擎

引擎及所依赖的库保留各自的版权与许可证。此目录附 GNU GPL v2 和 v3。源代码和构建方法见下列项目及 T盘的 scripts/engines.py、scripts/package.sh 和 .github/workflows/release.yml。T盘源码 https://github.com/qaiu/tdrive

- aria2 1.37.0, Tatsuhiro Tsujikawa and contributors, GPL-2.0-or-later + OpenSSL exception. https://github.com/aria2/aria2/tree/release-1.37.0
- mpv, mpv contributors, https://github.com/mpv-player/mpv . Windows build afd386480c and dependencies https://github.com/shinchiro/mpv-winbuild-cmake/releases/tag/20261210
- Android libplayer JNI, libmpv and codec libraries from https://github.com/mpv-android/mpv-android/tree/2026-09-17 (see buildscripts and submodules). Only native libraries are used.
- FFmpeg and codec dependencies https://ffmpeg.org/download.html . See the corresponding platform builds for configuration, patches, GPL/LGPL and third-party terms.
- Linux libraries are taken from Debian/Ubuntu packages. See package names and source versions in packages.txt, https://sources.debian.org/ or https://launchpad.net/ubuntu/+sources for corresponding source packages.
- macOS libraries are from Homebrew. See packages.txt and https://github.com/Homebrew/homebrew-core for versioned sources and patches.
- macOS Intel (x86_64) builds use libmpv from https://github.com/media-kit/libmpv-darwin-build (MIT; bundles FFmpeg, libass and other libraries) and aria2 with its libraries from the last Homebrew Intel (Sonoma) bottles on ghcr.io, because Homebrew no longer publishes Intel macOS bottles. Versions are listed in packages.txt.
- CA certificates where bundled are from Mozilla via the ca-certificates package, https://www.mozilla.org/en-US/about/governance/policies/security-group/certs/ .
