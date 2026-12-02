package com.moyu.browser.download

import com.moyu.browser.browser.RequestHeaderStore
import com.moyu.browser.model.MediaResource
import com.moyu.browser.state.BrowserState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 资源大小探测。参考 CocoCut 的嗅探列表：在发现地址后异步请求响应头，
 * 依次尝试 HEAD、Range(bytes=0-0)、GET 只读头，取 Content-Range/Content-Length。
 */
object SizeProber {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = mutableSetOf<String>()

    fun probe(resource: MediaResource) {
        if (resource.sizeBytes >= 0) return
        // 探测前再查一次：JS Hook 的 XHR/fetch load 可能已经拿到了 Content-Length，
        // 避免发起多余请求，更重要的是避免探测结果把已写入的正确大小覆盖掉。
        val cached = RequestHeaderStore.sizeFor(resource.url)
        if (cached > 0) {
            BrowserState.updateResourceSize(resource.url, cached)
            return
        }
        synchronized(inFlight) {
            if (!inFlight.add(resource.url)) return
        }
        scope.launch {
            var size = -1L
            try {
                size = probeOnce(resource, "HEAD")
                if (size <= 0) size = probeOnce(resource, "GET_RANGE")
                if (size <= 0) size = probeOnce(resource, "GET")
            } catch (_: Exception) {
            } finally {
                // 只有拿到有效大小才写回；-1 表示探测失败，此时保留状态里的原值
                // （可能 JS 已写入准确值），不能把 "探测中" 永久留在列表里。
                val latest = RequestHeaderStore.sizeFor(resource.url)
                val finalSize = if (size > 0) size else latest
                if (finalSize > 0) BrowserState.updateResourceSize(resource.url, finalSize)
                synchronized(inFlight) { inFlight.remove(resource.url) }
            }
        }
    }

    private fun probeOnce(resource: MediaResource, mode: String): Long {
        val url = resource.url
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 12_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true

            val captured = resource.headers + RequestHeaderStore.headersFor(url)
            captured.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) runCatching { conn.setRequestProperty(k, v) }
            }
            val referer = captured.entries
                .firstOrNull { it.key.equals("Referer", true) }?.value
                ?: resource.pageUrl
            conn.setRequestProperty("Referer", referer)
            conn.setRequestProperty("X-Referer", referer)
            conn.setRequestProperty("Cookie", RequestHeaderStore.cookieFor(url)
                .ifBlank { captured.entries.firstOrNull { it.key.equals("Cookie", true) }?.value.orEmpty() })
            conn.setRequestProperty("Accept", "*/*")
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.setRequestProperty("Cache-Control", "max-age=0")

            when (mode) {
                "HEAD" -> conn.requestMethod = "HEAD"
                "GET_RANGE" -> conn.setRequestProperty("Range", "bytes=0-0")
            }

            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")

            // Content-Range: bytes 0-0/12345 中的 total 最可靠
            val range = conn.getHeaderField("Content-Range")
            if (!range.isNullOrBlank()) {
                val total = range.substringAfter('/').trim()
                val parsed = total.toLongOrNull()
                if (parsed != null && parsed > 0) return parsed
            }
            val length = conn.contentLengthLong
            if (length > 0) length else -1L
        } finally {
            conn.disconnect()
        }
    }
}
