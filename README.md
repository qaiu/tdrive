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
sudo apt-get install libgtk-3-dev libwebkit2gtk-4.1-dev
go test -tags desktop,production,webkit2_41 ./...
bash scripts/package.sh linux amd64
# Windows 可在 Linux 下交叉编译，macOS 在 Mac 上打包
bash scripts/package.sh windows amd64
# bash scripts/package.sh darwin arm64
```

启动桌面包后点击浏览器授权。桌面端支持目录管理、多选上传和多线程下载，默认保存到系统下载目录，重名自动编号。登录票据存入系统凭证库，凭证库不可用时仅在当前会话使用。桌面端可生成图片、视频及 PDF 缩略图并打开媒体、PDF 和文本。视频编码支持取决于系统 WebView。在「我的」可开启每次询问保存位置，设置单文件下载线程（默认 4 路，最多 16 路）和分段失败重试次数（默认 2 次，范围 0–5）。大于 2 MiB 的文件按 2 MiB 分段，不支持 Range 或分段失败会退回单流。Office 文字提取仍限 Android。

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

推送 main 仅构建。推送 v 开头的标签会自动创建 Release，手动发布 GitHub Release（包括预发布）也会触发构建。Actions 构建 Windows、Linux、macOS 各 amd64 和 arm64 版本，以及 Android 通用 APK。全部成功后把 7 个包和 SHA256SUMS.txt 附到同一 Release。重复运行会替换同名附件。构建失败时可从成功的任务下载单独的 Actions artifact。

在 Actions → Release 手动运行时，留空 tag 只生成构建产物。输入新版本号会从所选提交创建标签和 Release。输入已有标签可重新构建并更新附件。请仅使用可信代码的标签，发布前核对版本号和 Android versionCode。

Android 正式签名需要以下仓库 Secrets。未配置密钥时仅生成明确标注 debug 的临时签名测试 APK，不能保证覆盖旧版。请保管好自己的签名密钥。

- ANDROID_KEYSTORE_BASE64
- ANDROID_STORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

Windows 文件未做发行商签名。macOS 使用本地 ad hoc 签名，未公证。

## 许可与说明

源码采用 MIT。Solar 图标由 480 Design 设计，遵循 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)，通过 Iconify 本地打包并调整配色。应用图标及 WorkBuddy 等品牌素材不包含在源码许可中。首页含 WorkBuddy 邀请推广链接，注册不保证获得内测资格。使用前请确认相关服务条款及第三方客户端标识的授权范围。
