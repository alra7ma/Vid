package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.vidiohatak.core.AppResult
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

class VideoReverseAndFreezeProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    suspend fun extractFreezeFrameImage(
        sourceUri: Uri,
        atMs: Long,
        prefix: String = "freeze"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val outFile = File(storageManager.tempDir, "${prefix}_${System.currentTimeMillis()}.png")
        try {
            retriever.setDataSource(context, sourceUri)
            val bmp = retriever.getFrameAtTime(atMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(atMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext AppResult.Error("تعذر استخراج إطار التجميد عند التوقيت المحدد.")
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            bmp.recycle()
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error("فشل استخراج إطار التجميد: ${t.localizedMessage ?: "خطأ"}", t)
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun renderIntroOutroCard(
        titleText: String,
        subtitleText: String,
        backgroundColorArgb: Int = 0xFF0E1726.toInt(),
        textColorArgb: Int = Color.WHITE,
        width: Int = 1280,
        height: Int = 720
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val outFile = File(storageManager.tempDir, "card_${System.currentTimeMillis()}.png")
        try {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(backgroundColorArgb)

            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF00C2FF.toInt()
                strokeWidth = 6f
            }
            canvas.drawLine(width * 0.25f, height * 0.56f, width * 0.75f, height * 0.56f, accentPaint)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColorArgb
                textSize = 68f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val titleLayout = StaticLayout.Builder
                .obtain(titleText, 0, titleText.length, titlePaint, (width * 0.84f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .build()

            canvas.save()
            canvas.translate(width * 0.08f, height * 0.34f)
            titleLayout.draw(canvas)
            canvas.restore()

            if (subtitleText.isNotBlank()) {
                val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(215, Color.red(textColorArgb), Color.green(textColorArgb), Color.blue(textColorArgb))
                    textSize = 38f
                }
                val subLayout = StaticLayout.Builder
                    .obtain(subtitleText, 0, subtitleText.length, subPaint, (width * 0.84f).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                    .build()
                canvas.save()
                canvas.translate(width * 0.08f, height * 0.62f)
                subLayout.draw(canvas)
                canvas.restore()
            }

            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            bmp.recycle()
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error("فشل إنشاء بطاقة المقدمة/الخاتمة: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    /**
     * Generates a genuine reversed MP4 segment on Dispatchers.IO by stepping backward through timestamps
     * and encoding decoded frames into a fresh H.264 MP4 via MediaCodec + Surface + MediaMuxer.
     */
    suspend fun reverseVideoSegment(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        targetFps: Int = 20,
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val rawSpan = (endMs - startMs).coerceAtLeast(500L)
        val clampedEndMs = if (rawSpan > 45_000L) startMs + 45_000L else endMs
        val spanMs = (clampedEndMs - startMs).coerceAtLeast(500L)

        val retriever = MediaMetadataRetriever()
        val outFile = File(storageManager.tempDir, "reversed_${System.currentTimeMillis()}.mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            retriever.setDataSource(context, sourceUri)
            val srcW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val srcH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            val scale = if (maxOf(srcW, srcH) > 1280) 1280f / maxOf(srcW, srcH).toFloat() else 1f
            val encW = (((srcW * scale).toInt() / 16) * 16).coerceIn(320, 1280)
            val encH = (((srcH * scale).toInt() / 16) * 16).coerceIn(240, 1280)

            val fps = targetFps.coerceIn(12, 30)
            val stepMs = (1000L / fps).coerceAtLeast(33L)
            val frameTimestampsMs = mutableListOf<Long>()
            var t = clampedEndMs
            while (t >= startMs) {
                frameTimestampsMs.add(t)
                t -= stepMs
            }
            if (frameTimestampsMs.isEmpty()) {
                return@withContext AppResult.Error("نطاق المقطع قصير جداً للعكس.")
            }

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_200_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val dstRect = Rect(0, 0, encW, encH)

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                var idleRetries = 0
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream || ++idleRetries > 180) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            idleRetries = 0
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            idleRetries = 0
                            val encoded = encoder.getOutputBuffer(outIdx)
                            if (encoded != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            frameTimestampsMs.forEachIndexed { idx, tsMs ->
                if (!coroutineContext.isActive) {
                    throw kotlinx.coroutines.CancellationException("تم إلغاء عكس الفيديو")
                }
                val rawBmp = retriever.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(tsMs * 1000L)
                if (rawBmp != null) {
                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        canvas.drawColor(Color.BLACK)
                        canvas.drawBitmap(rawBmp, null, dstRect, paint)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    rawBmp.recycle()
                    drainEncoder(false)
                }
                onProgress(((idx + 1).toFloat() / frameTimestampsMs.size.toFloat()).coerceIn(0f, 1f))
            }
            drainEncoder(true)
            if (muxerStarted) muxer.stop()
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error("تعذر عكس الفيديو: ${t.localizedMessage ?: "خطأ في الترميز"}", t)
        } finally {
            runCatching { retriever.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.release() }
        }
    }
}
