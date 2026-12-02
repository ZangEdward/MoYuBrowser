package com.moyu.browser.model

/** 嗅探到的一个可下载媒体资源 */
data class MediaResource(
    val id: String,
    val url: String,
    val title: String,
    val pageUrl: String,
    val source: String,
    /** 嗅探时捕获的请求头（含 Cookie / Referer / Authorization 等），下载时复用 */
    val headers: Map<String, String> = emptyMap(),
    /** 文件大小（字节）。-1=待探测，0=无法获取 */
    val sizeBytes: Long = -1L,
    /** B 站 DASH：视频流地址（本条 resource.url 为视频），音频流地址单独存 */
    val audioUrl: String? = null,
    /** 是否为需要音视频合并的 DASH 资源 */
    val isDash: Boolean = false,
    val detectedAt: Long = System.currentTimeMillis()
) {
    val isHls: Boolean
        get() {
            val u = url.substringBefore('?').substringBefore('#').lowercase()
            return u.endsWith(".m3u8") || u.contains("m3u8") || source.equals("hls", ignoreCase = true)
        }

    val kindLabel: String
        get() = when {
            isDash -> "B站 DASH（音视频合并）"
            isHls -> "m3u8 直播/点播"
            url.substringBefore('?').lowercase().let {
                it.endsWith(".mp3") || it.endsWith(".m4a") || it.endsWith(".aac") || it.endsWith(".wav")
            } -> "音频"
            else -> "视频"
        }
}
