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
import com.moyu.browser.download.SizeProber
import com.moyu.browser.model.MediaResource
import com.moyu.browser.state.BrowserState
import java.util.UUID

/** 承载 WebView 并暴露给 UI 控制 */
class BrowserController {
    var webView: WebView? = null
        private set

    fun attach(view: WebView) { webView = view }

    fun load(url: String) {
        val target = normalizeUrl(url)
        webView?.loadUrl(target)
        BrowserState.setUrl(target)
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

/** 把网络层捕获到的媒体地址上报到统一状态 */
private fun reportNetworkMedia(
    url: String,
    pageUrl: String,
    source: String,
    headers: Map<String, String> = emptyMap(),
    responseHeaders: Map<String, String>? = null
) {
    val contentType = responseHeaders?.entries
        ?.firstOrNull { it.key.equals("Content-Type", true) }?.value
    if (!looksLikeMedia(url, contentType)) return
    if (headers.isNotEmpty()) RequestHeaderStore.save(url, headers)

    // CocoCut 在 onHeadersReceived 直接读 Content-Length；这里复用同一思路，
    // 能在响应回调里拿到体积时就不再额外发探测请求。
    val responseSize = responseHeaders?.entries
        ?.firstOrNull { it.key.equals("Content-Length", true) }
        ?.value?.toLongOrNull() ?: -1L
    val size = if (responseSize > 0) responseSize else RequestHeaderStore.sizeFor(url)
    if (size > 0) RequestHeaderStore.saveSize(url, size)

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
                headers = headers
            )
            if (BrowserState.onResourceFound(resource)) SizeProber.probe(resource)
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
            super.onPageFinished(view, url)
        }

        /** 网络层兜底：JS 被 CSP 拦截时仍能捕获 m3u8/mp4 等请求 */
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val url = request?.url?.toString()
            if (url != null && request != null) {
                // 记录页面真实发出的请求头（含自定义鉴权头），供下载复刻。
                // 不只记录媒体请求：m3u8 分片常是不带扩展名的地址，需要同域头兜底。
                val captured = request.requestHeaders.mapValues { it.value.orEmpty() }
                RequestHeaderStore.save(url, captured)
                reportNetworkMedia(url, view?.url.orEmpty(), "network", captured)
            }
            return super.shouldInterceptRequest(view, request)
        }

        /**
         * Android 13+：响应头已到达，直接读 Content-Type / Content-Length。
         * 对应 CocoCut 的 webRequest.onHeadersReceived，能识别无扩展名的 m3u8 并立即显示体积。
         */
        override fun onReceivedResponseHeaders(
            view: WebView?,
            request: WebResourceRequest?,
            response: WebResourceResponse?
        ) {
            val url = request?.url?.toString()
            if (url != null && response != null) {
                reportNetworkMedia(
                    url = url,
                    pageUrl = view?.url.orEmpty(),
                    source = "response",
                    headers = RequestHeaderStore.headersFor(url),
                    responseHeaders = response.responseHeaders
                )
            }
            super.onReceivedResponseHeaders(view, request, response)
        }

        override fun onLoadResource(view: WebView?, url: String?) {
            if (url != null) reportNetworkMedia(url, view?.url.orEmpty(), "resource")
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
