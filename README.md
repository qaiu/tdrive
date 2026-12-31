# T盘

第三方腾讯网盘客户端。使用设备码在系统浏览器授权。项目由独立开发者维护，与腾讯及腾讯网盘官方无隶属或合作关系，未经官方认证或背书。需要腾讯网盘使用资格。

## 代码结构

- frontend/src/views 包含文件、传输和设置页面。组件使用 Vue 3 单文件格式。
- frontend/src/services 负责状态和平台通信。android.js 对接本地 WebView，desktop.js 调用 Wails。
- main.go 启动桌面窗口。auth.go、files.go、transfer.go 和 http.go 分别处理设备授权、目录操作、传输和接口请求。
- android 包含 Android 8+ Java 工程、文件预览、同步与测试。
- scripts 和 .github/workflows/release.yml 提供打包和发布流程。

## 开发

需要 Node.js 24 和 Go 1.26。桌面端使用 Wails v2，直接使用 Go 构建。Windows 需要 WebView2，Linux 需要 GTK 3、WebKitGTK 4.1 和可用的桌面环境，macOS 需要 Xcode Command Line Tools。

```sh
cd frontend
npm ci
npm run build
cd ..
# Linux (Ubuntu 24.04)
sudo apt-get install libgtk-3-dev libwebkit2gtk-4.1-dev aria2 libmpv2 ffmpeg 7zip ca-certificates
go test -tags desktop,production,webkit2_41 ./...
bash scripts/package.sh linux amd64
# Windows 可在 Linux 下交叉编译，macOS 在 Mac 上打包
bash scripts/package.sh windows amd64
# brew install mpv aria2 ca-certificates
# bash scripts/package.sh darwin arm64
```

启动桌面包后点击浏览器授权。桌面端支持目录管理、多选上传和多线程下载，默认保存到系统下载目录，重名自动编号。登录票据存入系统凭证库，凭证库不可用时仅在当前会话使用。桌面端可生成图片、视频及 PDF 缩略图并打开媒体、PDF 和文本。音视频优先使用随包的 libmpv，系统预览作为备选。在「我的」可开启每次询问保存位置，设置单文件下载线程（默认 4 路，最多 16 路）和分段失败重试次数（默认 2 次，范围 0–5）。选择内置分段时，大于 2 MiB 的文件按 2 MiB 分段，不支持 Range 或分段失败会退回单流。Office 文字提取仍限 Android。

在「我的」选择同步源及下载目录。在首页确认后，将源目录单向上传至当前网盘目录，跳过点号开头的项目、符号链接和同名同大小文件。同名不同大小保留副本，不删除文件。退出登录会清除目录设置。网页开发服务器没有原生桥接，无法单独登录。

Android 需要 JDK 17、Gradle 8.9 和 Android SDK 35。每次修改前端后先生成本地单页资源。

```sh
cd frontend
npm ci
npm run android
cd ../android
bash tests/run.sh
gradle assembleDebug
```

## 发布

平常推送 main 仅构建。以严格格式 `release: v主版本.次版本.修订号` 作为 main 最新提交标题可创建新版本，拒绝复用已存在的标签。推送 v 开头的标签会自动创建 Release，手动发布 GitHub Release（包括预发布）也会触发构建。Actions 构建 Windows、Linux、macOS 各 amd64 和 arm64 版本，以及 Android 通用 APK。将已成功构建的包和 SHA256SUMS.txt 附到同一 Release，单个平台构建失败时可重跑失败任务补齐。重复运行会替换同名附件。构建失败时可从成功的任务下载单独的 Actions artifact。

在 Actions → Release 手动运行时，留空 tag 只生成构建产物。输入新版本号会从所选提交创建标签和 Release。输入已有标签可重新构建并更新附件。请仅使用可信代码的标签，发布前核对版本号和 Android versionCode。

Android 正式签名需要以下仓库 Secrets。未配置密钥时仅生成明确标注 debug 的临时签名测试 APK，不能保证覆盖旧版。请保管好自己的签名密钥。

- ANDROID_KEYSTORE_BASE64
- ANDROID_STORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

Windows 文件未做发行商签名。macOS 使用本地 ad hoc 签名，未公证。

## 许可与说明

源码采用 MIT。Solar 图标由 480 Design 设计，遵循 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)，通过 Iconify 本地打包并调整配色。应用图标及 WorkBuddy 等品牌素材不包含在源码许可中。首页含 WorkBuddy 邀请推广链接，注册不保证获得内测资格。使用前请确认相关服务条款及第三方客户端标识的授权范围。

## 0.7 测试版

### 双通道扫码

- 微信或浏览器扫码使用腾讯的设备授权页，桌面端保存 device_code，二维码只含腾讯 HTTPS 页面和 user_code。核对设备码后确认。微信拦截页面时可用系统浏览器打开。
- T盘 APP 扫码需先在 Android 端授权。在电脑选择 T盘 APP 扫码，打开手机首页的扫描按钮，扫描自己电脑屏幕上的二维码，输入 6 位确认码。该模式共享现有网盘读写授权，退出手机不会让电脑自动退出。不要扫描他人发来的图片、截图或远程展示的二维码。需要独立授权时请走腾讯官方页面。
- 配对由 relay/worker.mjs 中转。桌面端生成临时密钥，二维码含密钥，切勿转发。中转服务仅处理会话标识、接收证明和加密载荷，不接收二维码或明文票据。一个会话最多 120 秒且只能领取一次，电脑验证腾讯目录接口后才保存授权。中转域名不可达或腾讯限制跨设备复用时请切换官方授权。
- 自托管时将 Worker 的 Mailbox 绑定到 MAIL，使用 SQLite Durable Object。同步修改 pair.go 和 Android Pairing.java 中的 HTTPS 服务地址。python3 relay/check.py 使用随机测试数据验证线上收发和过期前的单次领取。Go 的 TestAndroidRelay 仅在设置 TDRIVE_PAIR_TEST_CLASSPATH 时运行，需提供编译好的 Android 类、relay/SendTest.java、ZXing 和 Android SDK stub。
- Android 引入 ZXing Core 3.5.3（Apache 2.0）。相机仅在主动扫码时请求，扫描过程在本机完成。

### 文件管理

- 星标、最近打开、续播位置、离线缓存和自动备份偏好按本机授权隔离，不做跨端同步。离线副本保存在应用私有目录，退出前可从离线菜单移除。桌面端文件页可拖入文件和目录，手机端通过系统选择器选择文件夹。
- 点搜全盘或相册时按需递归读取目录，支持中止和刷新。限制 3000 个目录、约 50000 项。相册按修改日期分组。大文件从 100 MiB 起，同名同大小仅为疑似重复，删除前请核对路径。
- 多选支持批量复制、移动和文件下载。Android 批量下载需先指定下载目录。点击 ZIP 可先缓存并列出目录，再按条目解压上传至当前云端目录，重名保留副本。最多 3000 个条目，单个文件上限 128 MiB，不支持加密 ZIP。
- 在我的页面选择相机相册或同步源后可开启自动备份。只在应用前台空闲时每 15 分钟尝试上传至根目录，与手动同步的当前目录目标不同。只按同名同大小判断是否跳过，不会同步删除。请注意流量消耗。

## 原生引擎 0.8.0

解压桌面包请保留 TDrive 旁边的 engines 目录。引擎来源、版本与许可证见 [组件说明](scripts/licenses/ENGINES.md)。打包脚本从上游取 Windows 与 Android 组件并核对 SHA-256，Linux 和 macOS 从对应架构的本机构建环境收集依赖。只执行 go build 时没有配套引擎，继续使用系统预览和内置下载。开发时可设置 TDRIVE_ENGINE_CACHE 指向上游归档缓存目录。

- 桌面端在「我的 → 下载偏好」选择 aria2 或内置分段，1–16 路、同时 1–6 个文件。并发与速率设置在任务下次启动生效。全局预算按最大任务数平分，单文件可进一步限速。启用限速时 aria2 不可用会提示失败，以免静默超速。
- 桌面端按登录凭据隔离队列。重启后在传输页点继续，重新获取地址。仅在源文件校验标识一致且 aria2 控制文件可用时续传。取消清除临时文件，已完成文件不覆盖。内置分段恢复时重新下载。Windows ARM64 依赖 x64 兼容层运行 aria2c。
- Android ARM64 优先使用 aria2，先写私有缓存，再复制到系统文件选择器授权的位置，需要临时空间。暂停和继续限当前会话。其他 ABI、设备不允许执行或引擎不可用时回退内置下载。Android 和桌面均通过标准输入传递签名链接，不开 aria2 RPC 端口。
- 桌面使用独立 libmpv 播放窗口，在主窗口切换音轨、内嵌字幕、倍速、软解和声道。Android 用 SurfaceView 显示，播放栏「更多」包含软解和系统预览。硬解优先，默认禁用音频直通并混音为双声道。检测不到音频输出格式时尝试其他音轨，该检查无法检测设备静音或音轨中的静音内容。
- Linux 集成测试使用本地 HTTP Range 服务及 FFmpeg 生成的 H.265 MKV，不需要网盘凭据。合成音轨包括 DTS、E-AC-3、TrueHD 5.1 和 AAC 2.0，测试使用虚拟音视频输出。

```sh
ARIA="$(command -v aria2c)" go test -tags desktop,production,webkit2_41 ./...
TEST_MPV=libmpv.so.2 TEST_MKV="$(mktemp -d)/tracks.mkv" bash scripts/test-media.sh
```
