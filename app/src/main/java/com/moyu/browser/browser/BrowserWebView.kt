package com.moyu.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.moyu.browser.download.BiliResolver
import com.moyu.browser.download.SizeProber
import com.moyu.browser.model.MediaResource
import com.moyu.browser.state.BrowserState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/** 承载单个标签的 WebView，并暴露给 UI 控制 */
class BrowserController {
    var webView: WebView? = null
        private set

    private var pendingUrl: String? = null

    fun attach(view: WebView) {
        webView = view
        pendingUrl?.let {
            webView?.loadUrl(it)
            pendingUrl = null
        }
    }

    fun load(url: String) {
        val target = normalizeUrl(url)
        if (webView != null) webView?.loadUrl(target) else pendingUrl = target
    }

    fun reload() { webView?.reload() }
    fun goBack() { webView?.goBack() }
    fun goForward() { webView?.goForward() }

    fun injectSniffer() {
        webView?.evaluateJavascript(MediaSniffer.script(), null)
    }

    companion object {
        fun normalizeUrl(input: String): String {
            val value = input.trim()
            if (value.isEmpty()) return HOME_URL
            if (value.contains(" ") && !value.contains("://")) {
                return "https://www.bing.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
            }
            return when {
                value.startsWith("http://", true) || value.startsWith("https://", true) -> value
                else -> "https://$value"
            }
        }
    }
}

/** B 站解析用的协程作用域 */
private val biliScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * B 站视频嗅探：网页用 MSE 播放 DASH 流，JS 只能拿到 blob: 地址，
 * 因此主动调用公开 playurl 接口解析出视频/音频流，加入嗅探列表。
 */
fun resolveBiliIfNeeded(pageUrl: String) {
    if (!BiliResolver.isBiliPage(pageUrl)) return
    biliScope.launch {
        val result = BiliResolver.resolve(pageUrl, RequestHeaderStore.cookieFor(pageUrl))
            ?: return@launch
        val resource = MediaResource(
            id = UUID.randomUUID().toString(),
            url = result.video.url,
            title = "${result.title}（${result.qualityLabel}）",
            pageUrl = pageUrl,
            source = "B站DASH",
            headers = result.video.headers,
            audioUrl = result.audio?.url,
            isDash = result.audio != null,
            // DASH 拿不到 Content-Length，交给 SizeProber 探测视频+音频总和
            sizeBytes = -1L
        )
        // StateFlow 更新是线程安全的，直接写状态即可，无需切主线程
        if (BrowserState.onResourceFound(resource)) SizeProber.probe(resource)
    }
}

/** 把网络层捕获到的媒体地址上报到统一状态 */
private fun reportNetworkMedia(
    url: String,
    pageUrl: String,
    source: String,
    headers: Map<String, String> = emptyMap()
) {
    if (!looksLikeMedia(url)) return
    // B 站 DASH 分片由 BiliResolver 统一解析合并，普通 mp4/m3u8 照常上报
    if (isBiliDashChunk(url)) return
    if (headers.isNotEmpty()) RequestHeaderStore.save(url, headers)

    val size = RequestHeaderStore.sizeFor(url)
    val title = BrowserState.title.value.ifBlank {
        pageUrl.substringAfterLast('/').take(80)
    }
    val resource = MediaResource(
        id = UUID.randomUUID().toString(),
        url = url,
        title = title,
        pageUrl = pageUrl,
        source = source,
        headers = RequestHeaderStore.headersFor(url),
        sizeBytes = size
    )
    val isNew = BrowserState.onResourceFound(resource)
    if (!isNew && size > 0) BrowserState.updateResourceSize(url, size)
    if (isNew && size <= 0) SizeProber.probe(resource)
}

/** 所有标签的 WebView 共享这个容器，只显示当前标签 */
@Composable
fun TabsHost(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context -> FrameLayout(context).also { TabManager.attachContainer(it) } },
        update = { /* 标签切换由 TabManager 直接控制可见性 */ }
    )
    DisposableEffect(Unit) {
        onDispose { TabManager.active?.webView?.stopLoading() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun createWebView(
    context: Context,
    controller: BrowserController,
    tab: Tab
): WebView {
    val webView = WebView(context)
    // 页面首帧绘制前先铺一层与主题一致的底色，深色模式下不会闪白
    val nightMode = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    webView.setBackgroundColor(if (nightMode) 0xFF111318.toInt() else Color.WHITE)
    webView.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        javaScriptCanOpenWindowsAutomatically = true
        mediaPlaybackRequiresUserGesture = false
        loadWithOverviewMode = true
        useWideViewPort = true
        builtInZoomControls = true
        displayZoomControls = false
        setSupportZoom(true)
        userAgentString = DESKTOP_UA
        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    }

    val bridge = MediaSniffer.Bridge(
        onFound = { url, kind, title, pageUrl, headers ->
            // JS 的 isMedia 规则较宽（要兜住无扩展名的 HLS），这里用 Kotlin 侧同一套规则
            // 再校验一次，挡掉统计打点、.mp4 出现在查询串里的伪媒体地址。
            if (looksLikeMedia(url) && !isBiliDashChunk(url)) {
                val resource = MediaResource(
                    id = UUID.randomUUID().toString(),
                    url = url,
                    title = title.ifBlank { tab.title },
                    pageUrl = pageUrl.ifBlank { tab.rawUrl },
                    source = kind.ifBlank { "页面" },
                    headers = headers,
                    sizeBytes = RequestHeaderStore.sizeFor(url)
                )
                if (BrowserState.onResourceFound(resource) && resource.sizeBytes <= 0) {
                    SizeProber.probe(resource)
                }
            }
        },
        onHeaders = { url, headers -> RequestHeaderStore.save(url, headers) },
        onSize = { url, size -> BrowserState.updateResourceSize(url, size) }
    )
    webView.addJavascriptInterface(bridge, MediaSniffer.INTERFACE_NAME)

    // 允许第三方 Cookie（CDN/视频站点常跨域鉴权），供下载时复用登录态
    runCatching {
        android.webkit.CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
    }

    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val url = request?.url?.toString() ?: return false
            if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                TabManager.onUrlChanged(tab, url)
                tab.rawUrl = url
            }
            return false
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            TabManager.onPageStarted(tab)
            TabManager.onUrlChanged(tab, url)
            tab.rawUrl = url.orEmpty()
            TabManager.onLoadingChanged(tab, true, 0)
            view?.let { controller.injectSniffer() }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            TabManager.onUrlChanged(tab, url)
            tab.rawUrl = url.orEmpty()
            view?.let {
                TabManager.onHistoryChanged(tab, it.canGoBack(), it.canGoForward())
                controller.injectSniffer()
            }
            TabManager.onLoadingChanged(tab, false, 100)
            if (!url.isNullOrBlank()) resolveBiliIfNeeded(url)
            super.onPageFinished(view, url)
        }

        /** SPA 用 history.pushState 改地址不会触发 onPageFinished，这里同步前进/后退可用性 */
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            view?.let { TabManager.onHistoryChanged(tab, it.canGoBack(), it.canGoForward()) }
            TabManager.onUrlChanged(tab, url)
            tab.rawUrl = url.orEmpty()
            super.doUpdateVisitedHistory(view, url, isReload)
        }

        /**
         * 网络层兜底：JS 被 CSP 拦截时仍能捕获 m3u8/mp4 等请求。
         *
         * 注意：此回调运行在 Chromium 的 IO 线程（如 ThreadPoolForeg），
         * 绝不能调用任何 WebView 实例方法（view.url / view.settings 等），
         * 否则 WebView.checkThread() 会直接抛出 RuntimeException 导致闪退。
         * 页面地址改用标签自己的 rawUrl（普通 volatile 字段）。
         */
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val url = request?.url?.toString()
            if (url != null && request != null) {
                // 记录页面真实发出的请求头（含自定义鉴权头），供下载复刻。
                // 不只记录媒体请求：m3u8 分片常是不带扩展名的地址，需要同域头兜底。
                val captured = request.requestHeaders.mapValues { it.value.orEmpty() }
                RequestHeaderStore.save(url, captured)
                reportNetworkMedia(url, tab.rawUrl, "network", captured)
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun onLoadResource(view: WebView?, url: String?) {
            if (url != null) reportNetworkMedia(url, tab.rawUrl, "resource")
            super.onLoadResource(view, url)
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            TabManager.onLoadingChanged(tab, newProgress < 100, newProgress)
            if (newProgress >= 100) {
                view?.let { TabManager.onHistoryChanged(tab, it.canGoBack(), it.canGoForward()) }
            }
            super.onProgressChanged(view, newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            TabManager.onTitleChanged(tab, title)
            super.onReceivedTitle(view, title)
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            result?.cancel()
            return true
        }
    }

    controller.attach(webView)
    return webView
}
