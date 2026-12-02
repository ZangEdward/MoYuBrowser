package com.moyu.browser.browser

/** Chrome on Windows 11 桌面端 UA（Win11 内核标识仍为 Windows NT 10.0） */
const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

const val HOME_URL = "https://www.bing.com"

/** 判断一个 URL 是否像媒体资源，用于网络层兜底嗅探 */
fun looksLikeMedia(url: String): Boolean {
    val lower = url.substringBefore('?').substringBefore('#').lowercase()
    val mediaExts = listOf(
        ".m3u8", ".mp4", ".flv", ".mkv", ".webm", ".ts", ".m4s",
        ".mp3", ".m4a", ".aac", ".wav", ".mov", ".m4v"
    )
    return mediaExts.any { lower.endsWith(it) } || lower.contains("m3u8")
}
