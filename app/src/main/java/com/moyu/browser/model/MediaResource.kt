package com.moyu.browser.model

/** 嗅探到的一个可下载媒体资源 */
data class MediaResource(
    val id: String,
    val url: String,
    val title: String,
    val pageUrl: String,
    val source: String,
    val detectedAt: Long = System.currentTimeMillis()
) {
    val isHls: Boolean
        get() {
            val u = url.substringBefore('?').substringBefore('#').lowercase()
            return u.endsWith(".m3u8") || u.contains("m3u8") || source.equals("hls", ignoreCase = true)
        }

    val kindLabel: String
        get() = when {
            isHls -> "m3u8 直播/点播"
            url.substringBefore('?').lowercase().let {
                it.endsWith(".mp3") || it.endsWith(".m4a") || it.endsWith(".aac") || it.endsWith(".wav")
            } -> "音频"
            else -> "视频"
        }
}
