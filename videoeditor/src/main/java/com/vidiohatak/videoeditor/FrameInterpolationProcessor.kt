package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.FrameInterpolationTarget
import com.vidiohatak.domain.ManualMaskStroke
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.ParsedCubeLut
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.StabilizationAnalysisResult
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.VideoEnhancementConfig
import com.vidiohatak.domain.VideoUpscaleTarget
import com.vidiohatak.domain.VisualIsolationConfig
import com.vidiohatak.domain.VisualIsolationMode
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

object FrameInterpolationMath {

    /**
     * Generates a bidirectional motion-compensated intermediate frame at alpha in [0, 1].
     * Used by FrameInterpolationProcessor and testable directly on JVM/Robolectric.
     */
    fun synthesizeIntermediateFrame(
        frameA: Bitmap,
        frameB: Bitmap,
        alpha: Float,
        globalShiftDxPx: Float = 0f,
        globalShiftDyPx: Float = 0f
    ): Bitmap {
        val w = frameA.width.coerceAtLeast(1)
        val h = frameA.height.coerceAtLeast(1)
        val bResized = if (frameB.width == w && frameB.height == h) {
            frameB
        } else {
            Bitmap.createScaledBitmap(frameB, w, h, true)
        }
        val t = alpha.coerceIn(0f, 1f)
        val invT = 1f - t

        val pixA = IntArray(w * h)
        val pixB = IntArray(w * h)
        frameA.getPixels(pixA, 0, w, 0, 0, w, h)
        bResized.getPixels(pixB, 0, w, 0, 0, w, h)
        if (bResized !== frameB) bResized.recycle()

        val shiftAx = (globalShiftDxPx * t).roundToInt()
        val shiftAy = (globalShiftDyPx * t).roundToInt()
        val shiftBx = (-globalShiftDxPx * invT).roundToInt()
        val shiftBy = (-globalShiftDyPx * invT).roundToInt()

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val ay = (y - shiftAy).coerceIn(0, h - 1)
            val by = (y - shiftBy).coerceIn(0, h - 1)
            val aRow = ay * w
            val bRow = by * w
            val outRow = y * w
            for (x in 0 until w) {
                val ax = (x - shiftAx).coerceIn(0, w - 1)
                val bx = (x - shiftBx).coerceIn(0, w - 1)
                val ca = pixA[aRow + ax]
                val cb = pixB[bRow + bx]
                val r = (Color.red(ca) * invT + Color.red(cb) * t).roundToInt().coerceIn(0, 255)
                val g = (Color.green(ca) * invT + Color.green(cb) * t).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(ca) * invT + Color.blue(cb) * t).roundToInt().coerceIn(0, 255)
                out[outRow + x] = Color.argb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    fun buildManualMaskBitmap(
        width: Int,
        height: Int,
        strokes: List<ManualMaskStroke>,
        defaultAlphaKeep: Boolean = true
    ): Bitmap? {
        if (strokes.isEmpty()) return null
        val w = width.coerceIn(64, 720)
        val h = height.coerceIn(64, 720)
        val pixels = IntArray(w * h)
        val baseColor = Color.argb(if (defaultAlphaKeep) 255 else 0, 0, 0, 0)
        pixels.fill(baseColor)

        for (st in strokes) {
            val cx = (st.normX.coerceIn(0f, 1f) * w).roundToInt()
            val cy = (st.normY.coerceIn(0f, 1f) * h).roundToInt()
            val rad = (minOf(w, h) * st.radiusFraction.coerceIn(0.015f, 0.22f)).roundToInt().coerceAtLeast(4)
            val radSq = rad * rad
            val strokeColor = if (st.keepForeground) {
                Color.argb(255, 255, 0, 0) // Red channel signals force-keep foreground
            } else {
                Color.argb(255, 0, 255, 0) // Green channel signals force-erase background
            }
            val minY = (cy - rad).coerceIn(0, h - 1)
            val maxY = (cy + rad).coerceIn(0, h - 1)
            val minX = (cx - rad).coerceIn(0, w - 1)
            val maxX = (cx + rad).coerceIn(0, w - 1)
            for (y in minY..maxY) {
                val dy = y - cy
                val dySq = dy * dy
                val row = y * w
                for (x in minX..maxX) {
                    val dx = x - cx
                    if (dx * dx + dySq <= radSq) {
                        pixels[row + x] = strokeColor
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

class FrameInterpolationProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    /**
     * Synthesizes motion-compensated intermediate frames via MediaMetadataRetriever + MediaCodec Surface encoder + MediaMuxer,
     * preserving original audio track cleanly when present.
     */
    suspend fun interpolateVideo(
        sourceFile: File,
        targetMode: FrameInterpolationTarget,
        outputPrefix: String = "vid_interp",
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (targetMode == FrameInterpolationTarget.ORIGINAL) {
            return@withContext AppResult.Success(sourceFile)
        }
        val retriever = MediaMetadataRetriever()
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        val outFile = storageManager.createExportFile(outputPrefix, "mp4")

        try {
            retriever.setDataSource(sourceFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?.coerceIn(300L, 600_000L) ?: 3000L
            val srcW = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280)
                .coerceIn(240, 1920).let { if (it % 2 == 0) it else it - 1 }
            val srcH = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720)
                .coerceIn(240, 1920).let { if (it % 2 == 0) it else it - 1 }

            val srcFps = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
                if (frameCount > 4L && durationMs > 200L) {
                    ((frameCount * 1000f) / durationMs.toFloat()).roundToInt().coerceIn(15, 60)
                } else 30
            } else 30

            val targetFps = when (targetMode) {
                FrameInterpolationTarget.SMOOTH_60 -> 60
                FrameInterpolationTarget.DOUBLE_RATE -> (srcFps * 2).coerceIn(30, 60)
                FrameInterpolationTarget.ORIGINAL -> srcFps
            }

            // Cap total encoded frame iterations cleanly for responsiveness on mobile hardware
            val maxSourceFrames = ((durationMs / 1000f) * minOf(srcFps, 24)).roundToInt().coerceIn(6, 420)
            val totalOutFrames = (maxSourceFrames * 2)

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, srcW, srcH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (srcW * srcH * 4).coerceIn(2_000_000, 12_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var muxerStarted = false

            // Check optional audio track from source
            val audioExtractor = MediaExtractor()
            var srcAudioTrack = -1
            var audioFormat: MediaFormat? = null
            runCatching {
                audioExtractor.setDataSource(sourceFile.absolutePath)
                for (i in 0 until audioExtractor.trackCount) {
                    val tf = audioExtractor.getTrackFormat(i)
                    if (tf.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        srcAudioTrack = i
                        audioFormat = tf
                        audioExtractor.selectTrack(i)
                        break
                    }
                }
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var frameOutIdx = 0L
            val usPerOutFrame = (durationMs * 1000L) / totalOutFrames.coerceAtLeast(1)

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder?.signalEndOfInputStream()
                val timeoutUs = if (endOfStream) 10_000L else 0L
                while (true) {
                    val idx = encoder?.dequeueOutputBuffer(bufferInfo, timeoutUs) ?: break
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!endOfStream) break
                    } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer!!.addTrack(encoder!!.outputFormat)
                            if (audioFormat != null) {
                                audioTrackIndex = runCatching { muxer!!.addTrack(audioFormat!!) }.getOrDefault(-1)
                            }
                            muxer!!.start()
                            muxerStarted = true
                        }
                    } else if (idx >= 0) {
                        val encoded = encoder!!.getOutputBuffer(idx)
                        if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                            encoded.position(bufferInfo.offset)
                            encoded.limit(bufferInfo.offset + bufferInfo.size)
                            muxer!!.writeSampleData(videoTrackIndex, encoded, bufferInfo)
                        }
                        encoder!!.releaseOutputBuffer(idx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }

            var prevBmp: Bitmap? = null
            var prevLuma: FloatArray? = null
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)

            for (i in 0 until maxSourceFrames) {
                val timeUs = (durationMs * 1000L * i) / (maxSourceFrames - 1).coerceAtLeast(1)
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                val currBmp = if (raw.width == srcW && raw.height == srcH) raw else {
                    val s = Bitmap.createScaledBitmap(raw, srcW, srcH, true)
                    raw.recycle()
                    s
                }

                val tiny = Bitmap.createScaledBitmap(currBmp, 96, 54, true)
                val currLuma = MotionAndStabilizationMath.extractLumaArray(tiny)
                tiny.recycle()

                if (prevBmp != null && prevLuma != null) {
                    val (dxSmall, dySmall) = MotionAndStabilizationMath.estimateTranslationLuma(prevLuma, currLuma, 96, 54, maxSearchPx = 6)
                    val dxPx = dxSmall * (srcW / 96f)
                    val dyPx = dySmall * (srcH / 54f)

                    // Draw midpoint motion-interpolated frame
                    val midBmp = FrameInterpolationMath.synthesizeIntermediateFrame(prevBmp, currBmp, 0.5f, dxPx, dyPx)
                    val cMid = inputSurface.lockCanvas(null)
                    cMid.drawBitmap(midBmp, 0f, 0f, paint)
                    inputSurface.unlockCanvasAndPost(cMid)
                    midBmp.recycle()
                    frameOutIdx++
                    drainEncoder(false)
                }

                // Draw crisp original frame
                val cCurr = inputSurface.lockCanvas(null)
                cCurr.drawBitmap(currBmp, 0f, 0f, paint)
                inputSurface.unlockCanvasAndPost(cCurr)
                frameOutIdx++
                drainEncoder(false)

                prevBmp?.recycle()
                prevBmp = currBmp
                prevLuma = currLuma
                onProgress((i.toFloat() / maxSourceFrames.toFloat()).coerceIn(0f, 0.92f))
            }
            prevBmp?.recycle()
            drainEncoder(true)

            // Copy original audio samples into muxed output
            if (muxerStarted && audioTrackIndex >= 0 && srcAudioTrack >= 0) {
                val buf = ByteBuffer.allocate(256 * 1024)
                val aInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(buf, 0)
                    if (sampleSize < 0) break
                    aInfo.offset = 0
                    aInfo.size = sampleSize
                    aInfo.presentationTimeUs = audioExtractor.sampleTime
                    aInfo.flags = audioExtractor.sampleFlags
                    muxer?.writeSampleData(audioTrackIndex, buf, aInfo)
                    audioExtractor.advance()
                }
            }
            runCatching { audioExtractor.release() }
            onProgress(1f)
            AppResult.Success(outFile)
        } catch (ce: CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error("تعذر إتمام استيفاء الإطارات: ${t.localizedMessage ?: "خطأ ترميز"}", t)
        } finally {
            runCatching { retriever.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.stop(); muxer?.release() }
        }
    }
}

@OptIn(UnstableApi::class)
class VideoEnhancementLabExporter(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    private val frameInterpolator = FrameInterpolationProcessor(context, storageManager)

    suspend fun exportVideo(
        sourceUri: Uri,
        enhancementConfig: VideoEnhancementConfig,
        stabilization: StabilizationAnalysisResult?,
        parsedLut: ParsedCubeLut?,
        isolationConfig: VisualIsolationConfig,
        subjectTrackPath: MotionTrackPath?,
        privacyRegions: List<PrivacyRegionTrack>,
        trackedCallouts: List<MotionTrackPath>,
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.Main) {
        val intermediateOut = storageManager.createExportFile("vlab", "mp4")
        var manualMaskBmp: Bitmap? = null
        var customBgBmp: Bitmap? = null
        var transformer: Transformer? = null

        try {
            val effects = mutableListOf<Effect>()

            val enhanceFx = VideoEnhancementGlEffect(enhancementConfig, stabilization, parsedLut)
            if (!enhanceFx.isNoOp(1280, 720)) {
                effects.add(enhanceFx)
            }

            if (isolationConfig.mode != VisualIsolationMode.NONE || isolationConfig.manualStrokes.isNotEmpty()) {
                manualMaskBmp = FrameInterpolationMath.buildManualMaskBitmap(
                    width = 360,
                    height = 360,
                    strokes = isolationConfig.manualStrokes,
                    defaultAlphaKeep = isolationConfig.mode != VisualIsolationMode.MANUAL_MASK
                )
                customBgBmp = isolationConfig.backgroundImageUri?.let { bgUriStr ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(Uri.parse(bgUriStr))?.use {
                                BitmapFactory.decodeStream(it)
                            }
                        }.getOrNull()
                    }
                }
                effects.add(
                    VisualIsolationGlEffect(
                        config = isolationConfig,
                        manualMaskBitmap = manualMaskBmp,
                        customBgBitmap = customBgBmp,
                        subjectTrackPath = subjectTrackPath
                    )
                )
            }

            if (privacyRegions.isNotEmpty()) {
                effects.add(VisualPrivacyAndTrackGlEffect(privacyRegions))
            }

            // Optional tracked text callouts overlaid at average/seed positions
            val overlayItems = trackedCallouts.mapNotNull { path ->
                val text = path.attachOverlayText?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val kf = path.keyframes.firstOrNull() ?: return@mapNotNull null
                TextOverlayItem(
                    id = path.id,
                    text = text,
                    positionX = kf.centerX,
                    positionY = kf.centerY,
                    startMs = kf.timeMs,
                    endMs = path.keyframes.lastOrNull()?.timeMs?.coerceAtLeast(kf.timeMs + 1000L) ?: 60_000L
                )
            }
            if (overlayItems.isNotEmpty()) {
                StudioOverlayBuilder.buildOverlayEffectOrNull(
                    context = context,
                    canvasWidth = 1280,
                    canvasHeight = 720,
                    textOverlays = overlayItems,
                    watermark = com.vidiohatak.domain.WatermarkConfig(enabled = false)
                )?.let { effects.add(it) }
            }

            if (enhancementConfig.upscaleTarget != VideoUpscaleTarget.ORIGINAL) {
                effects.add(Presentation.createForHeight(enhancementConfig.upscaleTarget.maxHeightPx))
            }

            val edited = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
                .setEffects(Effects(emptyList(), effects))
                .build()
            val seq = EditedMediaItemSequence.Builder(listOf(edited)).build()
            val composition = Composition.Builder(listOf(seq)).build()

            var finished = false
            var exportError: String? = null
            val created = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        finished = true
                        exportError = exportException.localizedMessage ?: "تعذر معالجة الفيديو"
                    }
                })
                .build()
            transformer = created
            created.start(composition, intermediateOut.absolutePath)
            val holder = ProgressHolder()
            val hasInterp = enhancementConfig.frameInterpolation != FrameInterpolationTarget.ORIGINAL
            val maxPhase1 = if (hasInterp) 0.55f else 0.99f

            while (!finished && isActive) {
                if (created.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(((holder.progress / 100f) * maxPhase1).coerceIn(0f, maxPhase1))
                }
                delay(140L)
            }

            if (!isActive && !finished) {
                runCatching { created.cancel() }
                runCatching { intermediateOut.delete() }
                return@withContext AppResult.Error("تم إلغاء معالجة الفيديو.")
            }

            if (exportError != null) {
                runCatching { intermediateOut.delete() }
                return@withContext AppResult.Error(exportError!!)
            }

            if (hasInterp) {
                val interpResult = frameInterpolator.interpolateVideo(
                    sourceFile = intermediateOut,
                    targetMode = enhancementConfig.frameInterpolation,
                    outputPrefix = "vlab_interp",
                    onProgress = { p -> onProgress((0.55f + p * 0.45f).coerceIn(0.55f, 1f)) }
                )
                runCatching { intermediateOut.delete() }
                interpResult
            } else {
                onProgress(1f)
                AppResult.Success(intermediateOut)
            }
        } catch (ce: CancellationException) {
            runCatching { transformer?.cancel() }
            runCatching { intermediateOut.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { intermediateOut.delete() }
            AppResult.Error("فشلت معالجة الفيديو: ${t.localizedMessage ?: "خطأ"}", t)
        } finally {
            runCatching { manualMaskBmp?.takeUnless { it.isRecycled }?.recycle() }
            runCatching { customBgBmp?.takeUnless { it.isRecycled }?.recycle() }
        }
    }
}
