package com.moyu.browser.download

import android.content.Context
import com.moyu.browser.browser.DESKTOP_UA
import com.moyu.browser.browser.RequestHeaderStore
import com.moyu.browser.model.DownloadTask
import com.moyu.browser.model.MediaResource
import com.moyu.browser.state.BrowserState
import com.moyu.browser.util.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object DownloadEngine {

    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(2)

    private data class Result(val file: File, val extension: String)

    /** 源站返回 200 而不是 206：Range 被忽略，继续分片只会写出错位文件 */
    private class RangeUnsupported : IOException("服务器忽略 Range 请求")

    fun init(context: Context) {
        if (!::context.isInitialized) {
            this.context = context.applicationContext
            DownloadSettings.init(context)
        }
    }

    fun enqueue(resource: MediaResource) {
        if (!::context.isInitialized) return
        val taskId = UUID.randomUUID().toString()
        BrowserState.addTask(
            DownloadTask(
                id = taskId,
                title = resource.title.ifBlank { resource.url.substringAfterLast('/') },
                url = resource.url,
                detail = "已排队"
            )
        )
        scope.launch {
            permits.acquire()
            try {
                BrowserState.updateTask(taskId) {
                    it.copy(status = DownloadTask.Status.DOWNLOADING, detail = "开始下载")
                }
                val result = when {
                    resource.isDash -> downloadDash(resource, taskId)
                    resource.isHls -> downloadHls(resource, taskId)
                    else -> downloadDirect(resource, taskId)
                }

                BrowserState.updateTask(taskId) {
                    it.copy(status = DownloadTask.Status.MERGING, detail = "正在保存到下载目录", progress = 100)
                }
                val ext = result.extension
                val displayName = FileUtils.ensureExtension(resource.title, ext)
                val saved = DownloadStorage.saveToPublic(context, result.file, displayName)
                BrowserState.updateTask(taskId) {
                    it.copy(
                        status = DownloadTask.Status.DONE,
                        detail = "已保存：${saved.path}",
                        outputPath = saved.path,
                        outputUri = saved.uri?.toString(),
                        progress = 100
                    )
                }
            } catch (e: Exception) {
                BrowserState.updateTask(taskId) {
                    it.copy(
                        status = DownloadTask.Status.FAILED,
                        detail = e.message?.take(160)?.ifBlank { "未知错误" } ?: "未知错误"
                    )
                }
            } finally {
                permits.release()
            }
        }
    }

    /** 直链：先探测 Range，支持则多线程分片下载，不支持则回退单流 */
    private suspend fun downloadDirect(resource: MediaResource, taskId: String): Result {
        val probe = openConnection(resource)
        val code: Int
        try {
            probe.setRequestProperty("Range", "bytes=0-0")
            code = probe.responseCode
        } catch (e: Exception) {
            probe.disconnect()
            throw e
        }
        val redirected = probe.url?.toString() ?: resource.url
        val contentType = probe.contentType.orEmpty()
        val contentRange = probe.getHeaderField("Content-Range")
        val contentEncoding = probe.getHeaderField("Content-Encoding")
        val acceptRanges = probe.getHeaderField("Accept-Ranges")
        probe.disconnect()

        if (contentType.contains("mpegurl", true) ||
            redirected.substringBefore('?').endsWith(".m3u8", true)
        ) {
            return downloadHls(resource.copy(url = redirected), taskId)
        }

        val ext = FileUtils.extensionFrom(contentType, redirected)
        val output = File(DownloadStorage.workDir(context), "$taskId.$ext")
        val total = parseContentRangeTotal(contentRange)
        val compressed = !contentEncoding.isNullOrBlank() &&
            !contentEncoding.equals("identity", ignoreCase = true)

        // CocoCut 的探测条件：206 + 已知总长 + 未压缩 + 未声明禁止 bytes 分片
        val rangesAllowed = acceptRanges.isNullOrBlank() || acceptRanges.equals("bytes", true)
        val useChunks = code == 206 && total > 0 && !compressed && rangesAllowed && total >= 512 * 1024
        if (useChunks) {
            downloadChunked(resource.copy(url = redirected), taskId, total, output)
        } else {
            downloadSingle(resource.copy(url = redirected), taskId, output)
        }

        if ((ext == "ts" || ext == "m2ts") && output.length() > 0) {
            val mp4 = File(DownloadStorage.workDir(context), "${taskId}_remux.mp4")
            if (Mp4Remuxer.remuxToMp4(output, mp4)) {
                output.delete()
                return Result(mp4, "mp4")
            }
        }
        return Result(output, ext)
    }

    /** CocoCut 风格分片规划：按体积给基础片数，每连接 8 片盈余，单片 ≥256KB，上限 512 */
    private fun planChunkCount(total: Long, connections: Int): Int {
        val bySize = when {
            total < 5L * 1024 * 1024 -> 4
            total < 50L * 1024 * 1024 -> 8
            total < 500L * 1024 * 1024 -> 32
            else -> 64
        }
        val want = maxOf(bySize, connections * 8)
        val byMin = (total / (256 * 1024)).toInt().coerceAtLeast(1)
        return minOf(want, byMin).coerceIn(1, 512)
    }

    private suspend fun downloadChunked(
        resource: MediaResource,
        taskId: String,
        total: Long,
        output: File
    ) {
        val connections = DownloadSettings.connections
        val chunkCount = planChunkCount(total, connections)
        val chunkSize = (total + chunkCount - 1) / chunkCount
        val part = File(DownloadStorage.workDir(context), "${taskId}.part")
        if (part.exists()) part.delete()

        // 预分配最终大小，多个 worker 各自 RandomAccessFile.seek 到偏移写入
        RandomAccessFile(part, "rw").use { it.setLength(total) }

        val next = AtomicInteger(0)
        val doneBytes = AtomicLong(0)
        val fallbackToSingle = AtomicBoolean(false)
        var lastReport = 0L
        val workers = minOf(connections, chunkCount)

        BrowserState.updateTask(taskId) {
            it.copy(detail = "多线程下载：$workers 连接 · $chunkCount 分片")
        }

        coroutineScope {
            val jobs = (0 until workers).map {
                async(Dispatchers.IO) {
                    while (true) {
                        val index = next.getAndIncrement()
                        if (index >= chunkCount) break
                        val start = index * chunkSize
                        val end = minOf(start + chunkSize - 1, total - 1)
                        try {
                            downloadChunk(resource, part, start, end, total)
                        } catch (e: RangeUnsupported) {
                            fallbackToSingle.set(true)
                            break
                        }
                        val done = doneBytes.addAndGet(end - start + 1)
                        if (done - lastReport >= 512 * 1024 || done == total) {
                            lastReport = done
                            val percent = (done * 100 / total).toInt().coerceAtMost(99)
                            updateProgress(
                                taskId, percent,
                                "多线程 ${workers} 连接 · ${FileUtils.humanSize(done)}/${FileUtils.humanSize(total)}"
                            )
                        }
                    }
                }
            }
            jobs.awaitAll()
        }

        // 源站忽略 Range（返回 200）时，分片数据不可信，CocoCut 同样回退单流重下。
        if (fallbackToSingle.get()) {
            part.delete()
            BrowserState.updateTask(taskId) {
                it.copy(detail = "源站忽略分片请求，已回退单流下载")
            }
            downloadSingle(resource, taskId, output)
            return
        }

        if (!part.renameTo(output)) {
            part.copyTo(output, overwrite = true)
            part.delete()
        }
    }

    /**
     * 单个分片：严格校验 206 + Content-Range 起止与请求一致 + 实收字节数，
     * 任一不满足就不落盘、退避重试，避免写出错位文件。
     */
    private fun downloadChunk(
        resource: MediaResource,
        part: File,
        start: Long,
        end: Long,
        total: Long
    ) {
        var lastError: IOException? = null
        repeat(3) { attempt ->
            val conn = openConnection(resource)
            try {
                conn.setRequestProperty("Range", "bytes=$start-$end")
                val code = conn.responseCode
                if (code != 206) throw RangeUnsupported()
                val range = conn.getHeaderField("Content-Range")
                    ?: throw IOException("分片缺少 Content-Range")
                val parsed = parseContentRange(range)
                    ?: throw IOException("分片 Content-Range 异常：$range")
                if (parsed.first != start || parsed.second != end || parsed.third != total) {
                    throw IOException("分片范围不匹配：$range，期望 $start-$end/$total")
                }
                val encoding = conn.getHeaderField("Content-Encoding")
                if (!encoding.isNullOrBlank() && !encoding.equals("identity", ignoreCase = true)) {
                    throw IOException("分片被压缩（$encoding），无法按偏移写入")
                }

                val expected = end - start + 1
                RandomAccessFile(part, "rw").use { raf ->
                    raf.seek(start)
                    conn.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var read = 0L
                        while (read < expected) {
                            val count = input.read(buffer, 0, minOf(buffer.size, (expected - read).toInt()))
                            if (count < 0) break
                            raf.write(buffer, 0, count)
                            read += count
                        }
                        if (read != expected) throw IOException("分片字节不足：$read/$expected")
                    }
                }
                return
            } catch (e: RangeUnsupported) {
                throw e
            } catch (e: IOException) {
                lastError = e
            } finally {
                conn.disconnect()
            }
            if (attempt < 2) {
                try {
                    Thread.sleep(250L * (attempt + 1))
                } catch (_: InterruptedException) {
                    throw IOException("分片下载被中断")
                }
            }
        }
        throw lastError ?: IOException("分片下载失败")
    }

    /** source 不支持 Range 或响应被压缩时回退单流 */
    /** B 站 DASH：分别下载视频流与音频流，再用 MediaMuxer 合成 MP4 */
    private suspend fun downloadDash(resource: MediaResource, taskId: String): Result {
        val audioUrl = resource.audioUrl
            ?: throw IOException("缺少音频流地址")
        updateProgress(taskId, 5, "正在下载视频流")

        val videoRes = resource.copy(url = resource.url, headers = resource.headers + mapOf(
            "Referer" to "https://www.bilibili.com/",
            "Origin" to "https://www.bilibili.com"
        ))
        val audioRes = resource.copy(url = audioUrl, headers = resource.headers + mapOf(
            "Referer" to "https://www.bilibili.com/",
            "Origin" to "https://www.bilibili.com"
        ))

        val videoFile = File(DownloadStorage.workDir(context), "${taskId}_video.m4s")
        val audioFile = File(DownloadStorage.workDir(context), "${taskId}_audio.m4s")
        try {
            downloadSingle(videoRes, taskId, videoFile, 5, 70, "视频流")
            updateProgress(taskId, 75, "正在下载音频流")
            downloadSingle(audioRes, taskId, audioFile, 75, 93, "音频流")

            updateProgress(taskId, 95, "正在合并音视频")
            val mp4 = File(DownloadStorage.workDir(context), "${taskId}_dash.mp4")
            if (!Mp4Remuxer.remuxDashToMp4(videoFile, audioFile, mp4)) {
                throw IOException("音视频合并失败")
            }
            return Result(mp4, "mp4")
        } finally {
            if (videoFile.exists()) videoFile.delete()
            if (audioFile.exists()) audioFile.delete()
        }
    }

    private suspend fun downloadSingle(
        resource: MediaResource, taskId: String, output: File,
        progressFrom: Int = 0, progressTo: Int = 100, label: String = "单流下载"
    ) {
        val conn = openConnection(resource)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("服务器返回 HTTP $code")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(output).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    var lastReport = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count <= 0) break
                        out.write(buffer, 0, count)
                        read += count
                        if (read - lastReport >= 400 * 1024) {
                            lastReport = read
                            val fraction = if (total > 0) (read * 100 / total).toInt().coerceIn(0, 99) else -1
                            if (fraction >= 0) {
                                val percent = progressFrom + ((progressTo - progressFrom) * fraction / 100)
                                updateProgress(taskId, percent.coerceIn(0, 100), "$label ${FileUtils.humanSize(read)}")
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadHls(resource: MediaResource, taskId: String): Result {
        var playlist = M3u8Parser.parse(fetchText(resource, resource.url), resource.url)
        var baseUrl = resource.url
        if (playlist.isMaster) {
            val best = playlist.variants.maxByOrNull { it.bandwidth }
                ?: throw IOException("无法解析 m3u8 码率列表")
            baseUrl = best.url
            playlist = M3u8Parser.parse(fetchText(resource, baseUrl), baseUrl)
        }
        if (playlist.encrypted) throw IOException("加密流（AES-128）暂不支持")
        val urls = playlist.segments
        if (urls.isEmpty()) throw IOException("m3u8 中没有可下载的分片")

        val work = File(DownloadStorage.workDir(context), "hls_$taskId").apply { mkdirs() }
        val files = urls.mapIndexed { index, _ -> File(work, String.format("%06d.part", index)) }
        val segmentPermits = Semaphore(DownloadSettings.connections)
        val finished = AtomicInteger(0)

        BrowserState.updateTask(taskId) {
            it.copy(detail = "多线程下载：${DownloadSettings.connections} 连接 · ${urls.size} 个分片")
        }

        coroutineScope {
            val jobs = urls.mapIndexed { index, url ->
                async(Dispatchers.IO) {
                    segmentPermits.acquire()
                    try {
                        downloadToFile(resource, url, files[index])
                        val count = finished.incrementAndGet()
                        val percent = (count * 100 / urls.size).coerceAtMost(99)
                        updateProgress(taskId, percent, "分片 $count/${urls.size}")
                    } finally {
                        segmentPermits.release()
                    }
                }
            }
            jobs.awaitAll()
        }

        BrowserState.updateTask(taskId) {
            it.copy(status = DownloadTask.Status.MERGING, detail = "合并 ${urls.size} 个分片", progress = 99)
        }

        val merged = File(DownloadStorage.workDir(context), "${taskId}_merged.ts")
        FileOutputStream(merged).use { out ->
            files.forEach { part ->
                part.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
            }
        }
        files.forEach { it.delete() }
        work.delete()

        val mp4 = File(DownloadStorage.workDir(context), "${taskId}_final.mp4")
        return if (Mp4Remuxer.remuxToMp4(merged, mp4)) {
            merged.delete()
            Result(mp4, "mp4")
        } else {
            val fallback = if (urls.any { it.substringBefore('?').endsWith(".m4s", true) }) "mp4" else "ts"
            Result(merged, fallback)
        }
    }

    private fun readLimited(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < max) {
            val count = input.read(buffer, 0, minOf(buffer.size, max - total))
            if (count < 0) break
            out.write(buffer, 0, count)
            total += count
        }
        return out.toByteArray()
    }

    private fun fetchText(resource: MediaResource, url: String): String {
        val conn = openConnection(resource, url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("读取播放列表失败：HTTP $code")
            return conn.inputStream.use { readLimited(it, 2 * 1024 * 1024).toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadToFile(resource: MediaResource, url: String, target: File) {
        val conn = openConnection(resource, url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("分片下载失败：HTTP $code")
            conn.inputStream.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out, 64 * 1024) }
            }
        } finally {
            conn.disconnect()
        }
    }

    /** 解析 Content-Range：bytes start-end/total */
    private fun parseContentRange(value: String?): Triple<Long, Long, Long>? {
        if (value.isNullOrBlank()) return null
        val parts = value.removePrefix("bytes ").split("-", "/")
        if (parts.size != 3) return null
        return runCatching {
            Triple(parts[0].trim().toLong(), parts[1].trim().toLong(), parts[2].trim().toLong())
        }.getOrNull()
    }

    private fun parseContentRangeTotal(value: String?): Long = parseContentRange(value)?.third ?: -1L

    /**
     * 打开下载连接：复用嗅探到的请求头 + WebView Cookie，并强制 identity 编码
     * 避免压缩后字节偏移错位。
     */
    private fun openConnection(resource: MediaResource, url: String = resource.url): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 40_000
        conn.instanceFollowRedirects = true

        val captured = resource.headers + RequestHeaderStore.headersFor(url)
        captured.forEach { (k, v) ->
            if (k.isBlank() || v.isBlank()) return@forEach
            runCatching { conn.setRequestProperty(k, v) }
        }

        conn.setRequestProperty("User-Agent", DESKTOP_UA)
        val referer = captured.entries.firstOrNull { it.key.equals("Referer", true) }?.value
            ?: resource.pageUrl
        if (referer.isNotBlank()) {
            conn.setRequestProperty("Referer", referer)
            // CocoCut 同时带 X-Referer，部分 CDN 防盗链只认这个头
            conn.setRequestProperty("X-Referer", referer)
        }

        // 优先 CookieManager（含 HttpOnly），其次 JS 捕获的 document.cookie
        val cookie = RequestHeaderStore.cookieFor(url)
            .ifBlank { captured.entries.firstOrNull { it.key.equals("Cookie", true) }?.value.orEmpty() }
        if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)

        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        conn.setRequestProperty("Accept-Encoding", "identity")
        conn.setRequestProperty("Cache-Control", "max-age=0")
        return conn
    }

    private fun updateProgress(taskId: String, progress: Int, detail: String) {
        BrowserState.updateTask(taskId) {
            it.copy(progress = maxOf(it.progress, progress), detail = detail)
        }
    }
}
