package com.vidiohatak.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.vidiohatak.core.AppResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

object AudioVideoMuxer {

    suspend fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputMp4: File
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() == 0L) {
            return@withContext AppResult.Error("ملف الفيديو المؤقت غير صالح للدمج.")
        }
        if (!audioFile.exists() || audioFile.length() == 0L) {
            return@withContext AppResult.Error("ملف الصوت المؤقت غير صالح للدمج.")
        }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIndex = findFirstTrack(videoExtractor, "video/")
            val audioTrackIndex = findFirstTrack(audioExtractor, "audio/")

            if (videoTrackIndex < 0) {
                return@withContext AppResult.Error("لم يتم العثور على مسار فيديو داخل الملف الأول.")
            }
            if (audioTrackIndex < 0) {
                return@withContext AppResult.Error("لم يتم العثور على مسار صوت داخل الملف الصوتي.")
            }

            if (outputMp4.exists()) outputMp4.delete()
            outputMp4.parentFile?.mkdirs()

            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)

            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = 1024 * 1024
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            copySamples(videoExtractor, muxer, outVideoTrack, buffer, bufferInfo)
            copySamples(audioExtractor, muxer, outAudioTrack, buffer, bufferInfo)

            if (!outputMp4.exists() || outputMp4.length() == 0L) {
                return@withContext AppResult.Error("فشل إنشاء الملف النهائي بعد الدمج.")
            }
            AppResult.Success(outputMp4)
        } catch (e: Exception) {
            runCatching { if (outputMp4.exists()) outputMp4.delete() }
            AppResult.Error("تعذر دمج مساري الصوت والفيديو: ${e.localizedMessage ?: "خطأ ترميز غير مدعوم"}")
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findFirstTrack(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outputTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            bufferInfo.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }
}
