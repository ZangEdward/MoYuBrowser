package com.moyu.browser.browser

/** Chrome on Windows 11 桌面端 UA（Win11 内核标识仍为 Windows NT 10.0） */
const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

const val HOME_URL = "https://www.bing.com"

private val MEDIA_EXTS = listOf(
    ".m3u8", ".mp4", ".flv", ".mkv", ".webm", ".ts", ".m4s",
    ".mp3", ".m4a", ".aac", ".wav", ".mov", ".m4v"
)

/**
 * 判断一个 URL 是否像媒体资源。
 *
 * 只看**路径**里的扩展名，不看查询串——否则 B 站这类统计打点
 * （`https://data.bilibili.com/log/web?0011...|Default:...`）会因为查询串里
 * 恰好带着 `.mp4` / `.ts` 之类的字样被误判成视频，把嗅探列表刷满垃圾条目。
 */
fun looksLikeMedia(url: String, contentType: String? = null): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    if (MEDIA_EXTS.any { path.endsWith(it) }) return true
    if (path.contains("m3u8") || path.contains("manifest.mpd") || path.contains("/hls/")) return true
    // 少数站点把格式放在查询串里（如 /play?format=m3u8&id=…），只认明确带等号的写法
    val query = url.substringAfter('?', "").lowercase()
    if (query.contains("=m3u8") || query.contains("mpegurl")) return true

    val type = contentType?.lowercase().orEmpty()
    return type.contains("mpegurl") ||
        type.contains("mpegts") ||
        type.contains("video/") ||
        type.contains("audio/")
}

/**
 * B 站 DASH 分片（`.m4s` / upgcxcode CDN）。
 * 这类分片由 BiliResolver 解析出完整的音视频流后合并下载，
 * 单独列出来只会得到一堆无声碎片，因此统一过滤。
 */
fun isBiliDashChunk(url: String): Boolean {
    val lower = url.lowercase()
    if (lower.contains("upgcxcode")) return true
    return lower.contains(".m4s") &&
        (lower.contains("bilivideo") || lower.contains("mcdn") || lower.contains("bilibili"))
}
