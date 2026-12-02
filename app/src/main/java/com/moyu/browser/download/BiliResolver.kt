package com.moyu.browser.download

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 哔哩哔哩视频解析器。
 *
 * B 站网页端用 DASH + MSE 播放：视频流和音频流是两条独立的 .m4s，
 * 页面里只能抓到 blob: URL，普通嗅探拿不到可下载地址。
 *
 * 解析思路（综合主流在线解析方案）：
 *  1. 从页面 URL 提取 BV 号（或 av 号）；
 *  2. GET /x/web-interface/view?bvid=xxx 拿到 cid；
 *  3. GET /x/player/playurl?bvid=&cid=&fnval=16 拿 dash.video / dash.audio；
 *  4. 选最高清晰度的视频流 + 最佳音频流，返回带 Referer 的可下载地址；
 *  5. 下载后由 Mp4Remuxer 把视频/音频两条流合并成 MP4。
 *
 * 全程只使用公开接口，不上传任何用户数据。Cookie（如 buvid）来自 WebView，
 * 用于通过部分视频的鉴权校验。
 */
object BiliResolver {

    data class Stream(
        val url: String,
        val bandwidth: Long,
        val width: Int,
        val height: Int,
        val mimeType: String,
        val headers: Map<String, String>
    )

    data class Result(
        val title: String,
        val video: Stream,
        val audio: Stream?,
        val durationSeconds: Long,
        val qualityLabel: String
    )

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val REFERER = "https://www.bilibili.com/"

    /** 从任意 B 站页面 URL 提取 BV/av 号 */
    fun extractBvid(pageUrl: String): String? {
        val bv = Regex("(BV[0-9A-Za-z]{10})").find(pageUrl)?.value
        if (bv != null) return bv
        val av = Regex("/av(\\d+)").find(pageUrl)?.groupValues?.get(1)
        return av?.let { "av$it" }
    }

    fun isBiliPage(pageUrl: String): Boolean =
        pageUrl.contains("bilibili.com/video/") || pageUrl.contains("b23.tv/") ||
            pageUrl.contains("bilibili.com/bangumi/")

    /** 解析页面里的视频，返回可下载的音视频流。cookie 由 WebView 复用。 */
    fun resolve(pageUrl: String, cookie: String): Result? {
        val id = extractBvid(pageUrl) ?: return null
        // av 号和 BV 号用的是不同参数：aid / bvid
        val idQuery = if (id.startsWith("av", true)) {
            "aid=" + id.substring(2)
        } else {
            "bvid=$id"
        }
        try {
            val view = getJson(
                "https://api.bilibili.com/x/web-interface/view?$idQuery", cookie
            )
            if (view.optInt("code", -1) != 0) return null
            val vdata = view.optJSONObject("data") ?: return null
            val cid = vdata.optLong("cid")
            if (cid <= 0) return null
            val title = vdata.optString("title").ifBlank { id }

            val play = getJson(
                "https://api.bilibili.com/x/player/playurl?$idQuery&cid=$cid" +
                    "&qn=127&fnval=16&fnver=0&fourk=1", cookie
            )
            if (play.optInt("code", -1) != 0) return null
            val pdata = play.optJSONObject("data") ?: return null
            val dash = pdata.optJSONObject("dash")
            val duration = pdata.optLong("timelength") / 1000

            val quality = pdata.optInt("quality")
            // accept_quality 是 int 数组，accept_description 是对应的文字数组，按下标对齐
            val qualityArray = pdata.optJSONArray("accept_quality")
            val descArray = pdata.optJSONArray("accept_description")
            val qualityIndex = (0 until (qualityArray?.length() ?: 0))
                .firstOrNull { qualityArray?.optInt(it) == quality }
            val qualityLabel = qualityIndex?.let { descArray?.optString(it) }?.ifBlank { null }
                ?: when (quality) {
                    127, 126, 125, 120 -> "超清 4K"
                    116, 112 -> "高清 1080P+"
                    80 -> "高清 1080P"
                    64 -> "高清 720P"
                    32 -> "清晰 480P"
                    16 -> "流畅 360P"
                    else -> "高清"
                }

            val headers = mapOf(
                "Referer" to REFERER,
                "X-Referer" to REFERER,
                "User-Agent" to UA,
                "Origin" to "https://www.bilibili.com"
            ).toMutableMap()
            if (cookie.isNotBlank()) headers["Cookie"] = cookie

            // 优先 DASH：video + audio 分离，需要合并
            if (dash != null) {
                val videoArray = dash.optJSONArray("video")
                val audioArray = dash.optJSONArray("audio")
                val video = pickBestStream(videoArray, headers)
                val audio = pickBestStream(audioArray, headers)
                if (video != null) {
                    return Result(title, video, audio, duration, qualityLabel)
                }
            }

            // 退路：老式 durl（单文件 mp4/flv，带声音）
            val durl = pdata.optJSONArray("durl")
            if (durl != null && durl.length() > 0) {
                val first = durl.optJSONObject(0) ?: return null
                val url = first.optString("url")
                if (url.isNotBlank()) {
                    val size = first.optLong("size")
                    val stream = Stream(url, size, 0, 0, "video/mp4", headers)
                    return Result(title, stream, null, duration, qualityLabel)
                }
            }
            return null
        } catch (_: Exception) {
            return null
        }
    }

    /** 从 dash.video/audio 数组里挑码率最高的一条（可用备用地址兜底） */
    private fun pickBestStream(array: org.json.JSONArray?, headers: Map<String, String>): Stream? {
        if (array == null || array.length() == 0) return null
        val best = (0 until array.length())
            .mapNotNull { array.optJSONObject(it) }
            .maxByOrNull { it.optLong("bandwidth") }
            ?: return null
        var url = best.optString("baseUrl").ifBlank { best.optString("base_url") }
        if (url.isBlank()) {
            val backup = best.optJSONArray("backupUrl") ?: best.optJSONArray("backup_url")
            url = backup?.optString(0).orEmpty()
        }
        if (url.isBlank()) return null
        return Stream(
            url = url,
            bandwidth = best.optLong("bandwidth"),
            width = best.optInt("width"),
            height = best.optInt("height"),
            mimeType = best.optString("mimeType").ifBlank { best.optString("mime_type") },
            headers = headers
        )
    }

    private fun getJson(url: String, cookie: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Referer", REFERER)
            conn.setRequestProperty("Origin", "https://www.bilibili.com")
            conn.setRequestProperty("Accept", "application/json, text/plain, */*")
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
