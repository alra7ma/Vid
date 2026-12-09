package com.vidiohatak.videoeditor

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

class VideoTrimProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    /**
     * Non-destructive video trim using MediaExtractor + MediaMuxer.
     * Creates a brand new MP4 file in the app exports directory without altering the original source.
     */
    suspend fun trimVideo(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        outputPrefix: String = "trimmed_video"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (endMs <= startMs) {
            return@withContext AppResult.Error("وقت النهاية يجب أن يكون أكبر من وقت البداية")
        }

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val outputFile = storageManager.createExportFile(outputPrefix, "mp4")

        try {
            extractor.setDataSource(context, sourceUri, null)
            val trackCount = extractor.trackCount
            if (trackCount == 0) {
                return@withContext AppResult.Error("لم يتم العثور على مسارات صالحة في الفيديو")
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val indexMap = HashMap<Int, Int>(trackCount)
            var maxBufferSize = 256 * 1024

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstIndex = muxer.addTrack(format)
                    indexMap[i] = dstIndex
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (indexMap.isEmpty()) {
                outputFile.delete()
                return@withContext AppResult.Error("الملف لا يحتوي على مسارات فيديو أو صوت متوافقة")
            }

            muxer.start()
            val startUs = startMs * 1000L
            val endUs = endMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                val trackIndex = extractor.sampleTrackIndex
                val dstTrack = indexMap[trackIndex]
                if (dstTrack != null && sampleTimeUs >= startUs) {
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
            AppResult.Error("فشل قص الفيديو: ${t.localizedMessage ?: "خطأ في المعالجة"}", t)
        } finally {
            runCatching { extractor.release() }
            runCatching { muxer?.release() }
        }
    }
}
