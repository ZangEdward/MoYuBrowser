# 墨鱼浏览器 (MoYuBrowser)

一个默认以**电脑访问模式**运行的安卓浏览器，内置**资源嗅探**：网页播放视频或音频时自动发现媒体地址，在地址栏提示并一键下载；m3u8 会自动合并分片并转封装为 MP4。

> 这是送给小苏的专用浏览器。

## 功能特性

- **Material 3 界面**：完全使用 Material 3 组件与语义化配色（Surface 色调高程、卡片、AssistChip、FilledTonalButton、底部弹层），Android 12+ 跟随系统动态取色（Material You），深色模式自动适配。底部为地址栏 + 导航栏，起始页提供搜索框、快捷入口与嗅探摘要。
- **网页浏览**：基于 Android 系统内置的 Chromium 内核（WebView），支持 JS、DOM Storage、桌面版页面布局与缩放。
- **多标签页**：每个标签独立 WebView、独立前进后退历史，切换不重载、不丢历史；底部标签数角标、标签页弹层可切换/关闭/新建，关闭最后一个标签会自动补一个新标签。
- **地址栏增强**：点开即全选当前地址（直接输入覆盖），双击输入框再次全选；剪切板里有网址时给出「粘贴并访问」快捷入口。
- **电脑访问模式（默认开启）**：UA 使用 `Chrome 131 / Windows NT 10.0 Win64`（Chrome on Windows 11 桌面端），站点会返回桌面版页面。
- **资源嗅探**：页面开始播放媒体时自动捕获视频/音频地址，地址栏下载图标会显示角标数量。
  - Hook `<video>/<audio>.src`、`load()`/`play()`、`setAttribute('src')`、动态插入节点、XHR 与 `fetch`；
  - 网络层兜底捕获 `m3u8/mp4/flv/ts/m4s/mp3...` 请求，应对 CSP 拦截 JS 的页面；
  - 自动过滤 `blob:`/`data:` 等无法直接下载的地址。
- **资源大小**：优先从 XHR/fetch 响应头 `Content-Length` 直接取体积并立刻显示；拿不到时再异步探测（HEAD → Range → GET 响应头），列表直接显示文件大小，便于挑选清晰度。探测前会复查已缓存大小，探测失败不会把已获取的准确值覆盖成「探测中」。
- **一键下载**：点击地址栏下载图标，从嗅探列表选择资源。
- **Cookie / 请求头复用**：对照 CocoCut 3.14 源码实现——捕获页面 XHR/fetch 发出的请求头（Authorization / X-Token 等自定义头）与 WebView Cookie（含 HttpOnly），下载时按 URL 精确匹配、同域最近请求兜底，并同时带 `Referer` 与 `X-Referer`，大幅降低 403 / 防盗链失败率。
- **多线程下载**：直链先发 `Range: bytes=0-0` 探测，按 CocoCut 的条件判断（`206` + 已知总长 + 未压缩 + `Accept-Ranges: bytes`），支持分片时按文件大小规划分片（小文件少片、大文件多片，每连接预留 8 片盈余防止慢片拖尾），多连接工作窃取并发写入，严格校验 `Content-Range` 与实收字节数；若源站返回 `200` 忽略 Range，立即回退单流重下，避免写出错位文件。m3u8 分片也使用同一并发设置。线程数可在菜单中调整（2/4/8/12/16/24/32，默认 8）。
- **m3u8 合并**：master playlist 自动选最高码率、多线程并发下载分片、顺序合并，再用 `MediaExtractor + MediaMuxer` 无损转封装为 MP4（无需 FFmpeg）。
- **哔哩哔哩 DASH 解析**：B 站网页用 MSE 播放，页面里只有 `blob:` 地址，普通嗅探抓不到可用链接。浏览器会自动识别视频页（`/video/BV…`），调用公开接口 `x/web-interface/view` 取 cid、`x/player/playurl`（`fnval=16`）取 DASH 流，挑最高码率视频 + 最佳音频，下载两条流后用 `MediaMuxer` 无损合并成带声音的 MP4；列表显示"视频+音频"的合计体积。裸 `.m4s` 分片会被过滤，不会刷出一堆无声碎片。
- **返回键分层**：返回时依次关闭地址输入框/菜单 → 从新标签页回到网页 → 网页历史后退（含 SPA 的 `pushState`，通过 `doUpdateVisitedHistory` 实时刷新可用性）→ 退到后台，不再直接退出浏览器。
- **下载管理**：底部弹窗查看进度与状态；完成后可「打开」「分享」（系统分享面板，ACTION_SEND + content uri）以及「删除」（同时删除 MediaStore 记录/本地文件与任务记录，删除前二次确认）。
- **深色模式**：界面跟随系统主题。

## 使用方法

1. 打开 App 进入起始页，点搜索框输入网址或关键词（会自动带出剪切板里的网址）。
2. 正常浏览；底部「＋」新建标签，标签数图标可切换或关闭标签。
3. 当页面开始播放视频/音频，地址栏右侧下载图标出现数字角标。
4. 点击该图标，查看嗅探到的资源列表（显示类型与文件大小），点击「下载资源」。
5. 在菜单 →「下载线程」调整并发数（默认 8 路）；「下载管理」查看进度，完成后点击「打开文件」。
6. 若某站点显示异常，可在菜单中关闭「电脑访问模式」。

成品保存位置：`Download/墨鱼浏览器/`（Android 10+ 通过 MediaStore 写入）。

## 关于 Chromium 的说明

本项目使用 Android 系统提供的 WebView（其渲染内核就是 Chromium），而不是从 AOSP Chromium 源码完整编译浏览器。完整 Chromium 编译需要数十 GB 源码、专用构建环境与数小时编译时间，无法在 GitHub Actions 免费环境中完成；WebView 方案可正常构建、体积小巧，同时具备完整的现代网页与 JS 支持。

## 参考实现

嗅探与下载逻辑对照了 CocoCut 浏览器扩展 3.14 版的公开源码：按请求维度保存 XHR 请求头、从响应头读取 `Content-Length`、`Cache-Control: max-age=0` 探测、`Accept-Ranges` 判定、分片被忽略时回退单流。安卓侧改用 WebView + JavascriptInterface 实现同等能力。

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
- 使用 MSE（`blob:` URL）播放且没有可捕获的 m3u8/mp4 请求时，无法嗅探到可下载地址（B 站已通过 DASH 接口解析绕过）。

- 部分源站对 Range 请求返回压缩内容或忽略 Range，此时自动回退单流下载，速度不受线程设置影响。
- Cookie/请求头复用依赖嗅探时页面确实发出了对应请求；极少数站点在下载阶段轮换令牌会失败。
- 下载速度最终受源站带宽与并发限制，线程数过高反而可能被限流。

## 技术栈

Kotlin · Jetpack Compose · Material 3 · WebView(Chromium) · JavascriptInterface 注入 · MediaExtractor / MediaMuxer · Gradle Kotlin DSL

本项目仅用于个人学习与合理使用，请遵守当地法律法规和版权规定。
