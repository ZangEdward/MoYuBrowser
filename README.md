# 墨鱼浏览器 (MoYuBrowser)

一个默认以**电脑访问模式**运行的安卓浏览器，内置**资源嗅探**：网页播放视频或音频时自动发现媒体地址，在地址栏提示并一键下载；m3u8 会自动合并分片并转封装为 MP4。

> 这是送给小苏的专用浏览器。

## 功能特性

- **网页浏览**：基于 Android 系统内置的 Chromium 内核（WebView），支持 JS、DOM Storage、桌面版页面布局与缩放。
- **电脑访问模式（默认开启）**：UA 使用 `Chrome 131 / Windows NT 10.0 Win64`（Chrome on Windows 11 桌面端），站点会返回桌面版页面。
- **资源嗅探**：页面开始播放媒体时自动捕获视频/音频地址，地址栏下载图标会显示角标数量。
  - Hook `<video>/<audio>.src`、`load()`/`play()`、`setAttribute('src')`、动态插入节点、XHR 与 `fetch`；
  - 网络层兜底捕获 `m3u8/mp4/flv/ts/m4s/mp3...` 请求，应对 CSP 拦截 JS 的页面；
  - 自动过滤 `blob:`/`data:` 等无法直接下载的地址。
- **一键下载**：点击地址栏下载图标，从嗅探列表选择资源；下载时携带相同 UA 与页面 Referer，降低防盗链失败率。
- **m3u8 合并**：master playlist 自动选最高码率、6 路并发下载分片、顺序合并，再用 `MediaExtractor + MediaMuxer` 无损转封装为 MP4（无需 FFmpeg）。
- **下载管理**：底部弹窗查看进度、状态，完成后可直接打开成品。
- **深色模式**：界面跟随系统主题。

## 使用方法

1. 打开 App 自动进入电脑访问模式，首页为 Bing。
2. 输入网址或搜索内容，正常浏览网页。
3. 当页面开始播放视频/音频，地址栏右侧下载图标出现数字角标。
4. 点击该图标，查看嗅探到的资源列表，点击「下载资源」。
5. 在菜单 →「下载管理」查看进度；完成后点击「打开文件」。
6. 若某站点显示异常，可在菜单中关闭「电脑访问模式」。

成品保存位置：`Download/墨鱼浏览器/`（Android 10+ 通过 MediaStore 写入）。

## 关于 Chromium 的说明

本项目使用 Android 系统提供的 WebView（其渲染内核就是 Chromium），而不是从 AOSP Chromium 源码完整编译浏览器。完整 Chromium 编译需要数十 GB 源码、专用构建环境与数小时编译时间，无法在 GitHub Actions 免费环境中完成；WebView 方案可正常构建、体积小巧，同时具备完整的现代网页与 JS 支持。

## 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` | 浏览网页与下载资源 |
| `WRITE_EXTERNAL_STORAGE`（仅 Android 9 及以下） | 保存下载文件；Android 10+ 使用 MediaStore，无需此权限 |

嗅探完全在本机进行，不上传任何数据。

## 下载 APK

- 推送到 `main` 后 GitHub Actions 自动构建，在 Run 页面下载 artifact `moyu-browser-debug`。
- 推送 `v*` 标签会自动发布到 GitHub Releases。

## 从源码构建

环境要求：JDK 17、Android SDK Platform 35 / Build Tools 35.0.0。

```bash
./gradlew --no-daemon assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

## 已知限制

- AES-128 加密的 m3u8 暂不支持，会给出明确提示。
- 使用 MSE（`blob:` URL）播放且没有可捕获的 m3u8/mp4 请求时，无法嗅探到可下载地址。
- 部分站点需要登录 Cookie；下载使用独立 HTTP 连接，仅携带 Referer 与 UA，不复用浏览器 Cookie。
- 下载速度受源站限制。

## 技术栈

Kotlin · Jetpack Compose · Material 3 · WebView(Chromium) · JavascriptInterface 注入 · MediaExtractor / MediaMuxer · Gradle Kotlin DSL

本项目仅用于个人学习与合理使用，请遵守当地法律法规和版权规定。
