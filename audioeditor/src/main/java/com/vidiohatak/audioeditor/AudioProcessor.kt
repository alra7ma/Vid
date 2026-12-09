package com.vidiohatak.audioeditor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

class AudioProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    /**
     * Non-destructive audio extraction or trimming into a new M4A file.
     * Works on both video files (extracts audio track) and audio files.
     */
    suspend fun extractOrTrimAudio(
        sourceUri: Uri,
        startMs: Long = 0L,
        endMs: Long? = null,
        outputPrefix: String = "audio_export"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (endMs != null && endMs <= startMs) {
            return@withContext AppResult.Error("نطاق القص الصوتي غير صالح")
        }

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val outputFile = storageManager.createExportFile(outputPrefix, "m4a")

        try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrackIndex = -1
            var maxBufferSize = 128 * 1024

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                    break
                }
            }

            if (audioTrackIndex == -1) {
                outputFile.delete()
                return@withContext AppResult.Error("الملف المحدد لا يحتوي على مسار صوتي")
            }

            extractor.selectTrack(audioTrackIndex)
            val audioFormat = extractor.getTrackFormat(audioTrackIndex)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val startUs = startMs * 1000L
            val endUs = endMs?.times(1000L)
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (endUs != null && sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs) {
                    bufferInfo.presentationTimeUs = sampleTimeUs - startUs
                    @Suppress("DEPRECATION")
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }

            muxer.stop()
            AppResult.Success(outputFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { outputFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outputFile.delete() }
            AppResult.Error("فشل استخراج أو قص الصوت: ${t.localizedMessage ?: "صيغة غير متوافقة مع M4A"}", t)
        } finally {
            runCatching { extractor.release() }
            runCatching { muxer?.release() }
        }
    }
}
