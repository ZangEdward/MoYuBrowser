package com.moyu.browser.browser

import android.webkit.CookieManager
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 请求头 / Cookie 复用层。
 *
 * 参考 CocoCut 插件的做法：插件通过 chrome.webRequest.onBeforeSendHeaders
 * 记录 XHR 的请求头，下载时用 credentials: 'include' 带上浏览器 Cookie。
 * 安卓侧对应实现：
 *  - WebView.shouldInterceptRequest 拿到页面实际发出的请求头；
 *  - 注入 JS Hook XMLHttpRequest.setRequestHeader / fetch 的自定义头；
 *  - CookieManager.getCookie() 拿到 WebView 的登录态 Cookie（含 HttpOnly）。
 */
object RequestHeaderStore {

    /** 禁止透传给 HttpURLConnection 的逐跳/受控头 */
    private val BLOCKED = setOf(
        "host", "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
        "te", "trailer", "transfer-encoding", "upgrade", "content-length",
        "accept-encoding", "range", "if-none-match", "if-modified-since"
    )

    private val headers = ConcurrentHashMap<String, MutableMap<String, String>>()
    private val updated = ConcurrentHashMap<String, Long>()
    private val sizes = ConcurrentHashMap<String, Long>()

    /** 保存某个 URL 捕获到的请求头（同名覆盖，大小写不敏感） */
    fun save(url: String, captured: Map<String, String>) {
        if (url.isBlank() || captured.isEmpty()) return
        val slot = headers.getOrPut(url) { ConcurrentHashMap() }
        captured.forEach { (k, v) ->
            if (k.isBlank() || v.isBlank()) return@forEach
            if (k.lowercase(Locale.ROOT) in BLOCKED) return@forEach
            // 去掉同名的旧键（大小写不同）
            slot.keys.removeAll { it.equals(k, ignoreCase = true) }
            slot[k] = v
        }
        updated[url] = System.currentTimeMillis()
    }

    /** 保存响应头里直接读到的文件大小（CocoCut 的 Content-Length 嗅探方式） */
    fun saveSize(url: String, size: Long) {
        if (url.isNotBlank() && size > 0) sizes[url] = size
    }

    fun sizeFor(url: String): Long = sizes[url] ?: -1L

    fun get(url: String): Map<String, String> = headers[url]?.toMap() ?: emptyMap()

    /** 优先精确匹配，其次取同域名最近一次请求（HLS 分片常与 m3u8 不同路径） */
    fun headersFor(url: String): Map<String, String> {
        val exact = get(url)
        if (exact.isNotEmpty()) return exact
        val host = runCatching { URL(url).host.lowercase(Locale.ROOT) }.getOrNull() ?: return emptyMap()
        return headers.entries.filter { (key, value) ->
            value.isNotEmpty() && runCatching { URL(key).host.lowercase(Locale.ROOT) }.getOrNull() == host
        }.maxByOrNull { (key, _) -> updated[key] ?: 0L }?.value?.toMap() ?: emptyMap()
    }

    /** WebView 的 Cookie（含 HttpOnly），下载请求按目标 URL 复用 */
    fun cookieFor(url: String): String = runCatching {
        CookieManager.getInstance()?.getCookie(url).orEmpty()
    }.getOrDefault("")

    /** 解析 JS 回传的 headers JSON */
    fun parseHeaders(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            val result = LinkedHashMap<String, String>()
            obj.keys().forEach { key -> result[key] = obj.optString(key) }
            result
        }.getOrDefault(emptyMap())
    }

    fun clear() {
        headers.clear()
        updated.clear()
        sizes.clear()
    }
}
