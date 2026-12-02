package com.moyu.browser.browser

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.withContext
import java.util.UUID

/** 承载 WebView 并暴露给 UI 控制 */
class BrowserController {
    var webView: WebView? = null
        private set

    /** WebView 尚未创建时缓存待加载地址（新标签页切换场景） */
    private var pendingUrl: String? = null

    fun attach(view: WebView) {
        webView = view
        pendingUrl?.let {
            webView?.loadUrl(it)
            pendingUrl = null
        }
    }

    fun load(url: String, userInitiated: Boolean = true) {
        val target = normalizeUrl(url)
        if (webView != null) {
            webView?.loadUrl(target)
        } else {
            pendingUrl = target
        }
        // 启动时的预加载不算用户导航，否则返回键在起始页就会误判"有网页可回"
        if (userInitiated) BrowserState.setUserNavigated(true)
        BrowserState.setUrl(target)
    }

    fun reload() { webView?.reload() }
    fun goBack() { webView?.goBack() }
    fun goForward() { webView?.goForward() }

    /** 是否还能在网页历史里后退（WebView 必须主线程访问，这里用状态值） */
    fun canGoBack(): Boolean = BrowserState.canGoBack.value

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
        withContext(Dispatchers.Main) {
            if (BrowserState.onResourceFound(resource)) SizeProber.probe(resource)
        }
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
    // B 站 DASH 分片（.m4s / upgcxcode CDN）由 BiliResolver 统一解析并合并，
    // 不把裸分片加入列表，否则会出现一堆无声的碎片；普通 mp4/m3u8 仍然照常上报。
    val lowerUrl = url.lowercase()
    val isBiliDashChunk = lowerUrl.contains("upgcxcode") ||
        (lowerUrl.contains(".m4s") &&
            (lowerUrl.contains("bilivideo") || lowerUrl.contains("mcdn") || lowerUrl.contains("bilibili")))
    if (isBiliDashChunk) return
    if (headers.isNotEmpty()) RequestHeaderStore.save(url, headers)

    // CocoCut 从响应头直接读 Content-Length；安卓 WebView 没有对应回调，
    // 改由 JS Hook 在 XHR/fetch 的 load 事件里写入，这里只做读取。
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

@Composable
fun BrowserView(controller: BrowserController, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context -> createWebView(context, controller) },
        update = { view ->
            val desired = if (BrowserState.desktopMode.value) DESKTOP_UA else null
            if (desired != null && view.settings.userAgentString != desired) {
                view.settings.userAgentString = desired
                view.reload()
            }
        }
    )
}

private fun createWebView(context: Context, controller: BrowserController): WebView {
    val webView = WebView(context.applicationContext)
    webView.setBackgroundColor(Color.WHITE)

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
            val resource = MediaResource(
                id = UUID.randomUUID().toString(),
                url = url,
                title = title.ifBlank { BrowserState.title.value },
                pageUrl = pageUrl.ifBlank { BrowserState.url.value },
                source = kind.ifBlank { "页面" },
                headers = headers,
                sizeBytes = RequestHeaderStore.sizeFor(url)
            )
            if (BrowserState.onResourceFound(resource) && resource.sizeBytes <= 0) {
                SizeProber.probe(resource)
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
                BrowserState.setUrl(url)
            }
            return false
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            BrowserState.setLoading(true)
            BrowserState.setProgress(0)
            if (!url.isNullOrBlank()) BrowserState.setUrl(url)
            view?.let { controller.injectSniffer() }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            BrowserState.setLoading(false)
            BrowserState.setProgress(100)
            if (!url.isNullOrBlank()) BrowserState.setUrl(url)
            view?.let {
                BrowserState.setNavigation(it.canGoBack(), it.canGoForward())
                controller.injectSniffer()
            }
            if (!url.isNullOrBlank()) resolveBiliIfNeeded(url)
            super.onPageFinished(view, url)
        }

        /** SPA 用 history.pushState 改地址不会触发 onPageFinished，这里同步前进/后退可用性 */
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            view?.let { BrowserState.setNavigation(it.canGoBack(), it.canGoForward()) }
            if (!url.isNullOrBlank()) BrowserState.setUrl(url)
            super.doUpdateVisitedHistory(view, url, isReload)
        }

        /**
         * 网络层兜底：JS 被 CSP 拦截时仍能捕获 m3u8/mp4 等请求。
         *
         * 注意：此回调运行在 Chromium 的 IO 线程（如 ThreadPoolForeg），
         * 绝不能调用任何 WebView 实例方法（view.url / view.settings 等），
         * 否则 WebView.checkThread() 会直接抛出 RuntimeException 导致闪退。
         * 页面地址改用主线程维护的 BrowserState.url，且所有存储均为线程安全容器。
         */
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val url = request?.url?.toString()
            if (url != null && request != null) {
                val captured = request.requestHeaders.mapValues { it.value.orEmpty() }
                RequestHeaderStore.save(url, captured)
                reportNetworkMedia(url, BrowserState.url.value, "network", captured)
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun onLoadResource(view: WebView?, url: String?) {
            if (url != null) reportNetworkMedia(url, BrowserState.url.value, "resource")
            super.onLoadResource(view, url)
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            BrowserState.setProgress(newProgress)
            if (newProgress >= 100) {
                BrowserState.setLoading(false)
                view?.let { BrowserState.setNavigation(it.canGoBack(), it.canGoForward()) }
            }
            super.onProgressChanged(view, newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            BrowserState.setTitle(title.orEmpty())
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
