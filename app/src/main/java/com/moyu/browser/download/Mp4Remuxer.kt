package com.moyu.browser.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * 用系统 MediaExtractor + MediaMuxer 把 TS/fMP4 分片合并后的文件无损转封装为 MP4。
 * 不重新编码，速度快；失败时调用方保留原始 TS 文件。
 */
object Mp4Remuxer {

    fun remuxToMp4(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(input.absolutePath)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                trackMap[i] = muxer.addTrack(format)
                extractor.selectTrack(i)
            }
            if (trackMap.isEmpty()) {
                output.delete()
                return false
            }

            muxer.start()
            val buffer = ByteBuffer.allocateDirect(512 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val outIndex = trackMap[trackIndex]
                if (outIndex != null) {
                    info.set(0, size, extractor.sampleTime, extractor.sampleFlags)
                    muxer.writeSampleData(outIndex, buffer, info)
                }
                extractor.advance()
            }
            muxer.stop()
            return output.exists() && output.length() > 0
        } catch (_: Exception) {
            if (output.exists()) output.delete()
            return false
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    /**
     * 把 B 站 DASH 的独立视频流与音频流合并为一个 MP4。
     * 两个 MediaExtractor 分别读取，写入同一个 MediaMuxer，不重新编码。
     */
    fun remuxDashToMp4(video: File, audio: File?, output: File): Boolean {
        val videoExtractor = MediaExtractor()
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(video.absolutePath)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val sources = mutableListOf<Pair<MediaExtractor, Int>>()
            for (i in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    sources.add(videoExtractor to muxer.addTrack(format))
                    videoExtractor.selectTrack(i)
                    break
                }
            }
            if (audio != null && audio.length() > 0) {
                audioExtractor = MediaExtractor()
                audioExtractor.setDataSource(audio.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val format = audioExtractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        sources.add(audioExtractor to muxer.addTrack(format))
                        audioExtractor.selectTrack(i)
                        break
                    }
                }
            }
            if (sources.isEmpty()) {
                output.delete()
                return false
            }

            muxer.start()
            val buffer = ByteBuffer.allocateDirect(512 * 1024)
            val info = MediaCodec.BufferInfo()
            for ((extractor, trackIndex) in sources) {
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.set(0, size, extractor.sampleTime, extractor.sampleFlags)
                    muxer.writeSampleData(trackIndex, buffer, info)
                    extractor.advance()
                }
            }
            muxer.stop()
            return output.exists() && output.length() > 0
        } catch (_: Exception) {
            if (output.exists()) output.delete()
            return false
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor?.release() } catch (_: Exception) {}
        }
    }
}
