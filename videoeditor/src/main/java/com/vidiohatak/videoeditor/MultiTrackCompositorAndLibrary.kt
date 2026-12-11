package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.ColorWheelAdjustment
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingLayoutPreset
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.HdrProcessingMode
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionEnterExitStyle
import com.vidiohatak.domain.MotionGraphicCategory
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.SavedMultiTrackProjectSummary
import com.vidiohatak.domain.TimelineTrack
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object MultiTrackFrameCompositor {

    /**
     * Composites all visible layers (videos, images, shapes, masks, blend modes, feathering,
     * keyframes, motion graphics, texts, subtitles) at [playheadMs].
     * When [includeMainTrackMedia] is false (used inside Media3 OverlayEffect where main track is already in GL),
     * MAIN_VIDEO / primary base is skipped and only overlay layers are drawn on transparent canvas.
     */
    fun renderFrameAt(
        project: MultiTrackProjectState,
        playheadMs: Long,
        outWidth: Int,
        outHeight: Int,
        includeMainTrackMedia: Boolean = true,
        applyColorMaster: Boolean = true,
        frameProvider: (MultiTrackClip, Long) -> Bitmap?
    ): Bitmap {
        val w = outWidth.coerceIn(160, 1920)
        val h = outHeight.coerceIn(90, 1920)
        val canvasBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        if (includeMainTrackMedia) {
            canvas.drawColor(Color.rgb(10, 14, 22))
        }

        val orderedTracks = project.tracks
            .filter { it.isVisible && it.kind.isVisualCapable }
            .sortedBy { it.orderIndex }

        for (track in orderedTracks) {
            val activeClips = track.clips.filter { playheadMs in it.startTimeMs..it.endTimeMs }
            for (clip in activeClips) {
                if (!includeMainTrackMedia && track.kind == TimelineTrackKind.MAIN_VIDEO) {
                    continue
                }
                val localMs = (playheadMs - clip.startTimeMs).coerceAtLeast(0L)
                val eval = KeyframeEvaluator.evaluateClipAt(clip, localMs)
                if (eval.opacity <= 0.01f) continue

                val mediaBmp = if (!clip.mediaUri.isNullOrBlank()) {
                    frameProvider(clip, localMs)
                } else null

                if (mediaBmp != null) {
                    val keyed = applyChromaKeyIfNeeded(
                        source = mediaBmp,
                        comp = clip.compositing
                    )
                    val prepared = applyMaskAndFeatherIfNeeded(
                        source = keyed,
                        maskShape = clip.compositing.maskShape,
                        feathering = clip.compositing.feathering
                    )
                    drawTransformedBitmapWithBlend(
                        dstBitmap = canvasBitmap,
                        dstCanvas = canvas,
                        src = prepared,
                        eval = eval,
                        comp = clip.compositing,
                        canvasW = w,
                        canvasH = h
                    )
                    if (prepared !== keyed) prepared.recycle()
                    if (keyed !== mediaBmp) keyed.recycle()
                }

                if (clip.compositing.shapeKind != CompositingShapeKind.NONE || clip.textContent.isNotBlank()) {
                    drawShapeAndTextLayer(
                        canvas = canvas,
                        clip = clip,
                        eval = eval,
                        canvasW = w,
                        canvasH = h,
                        isSubtitle = track.kind == TimelineTrackKind.SUBTITLES
                    )
                }
            }
        }

        if (applyColorMaster && includeMainTrackMedia && project.colorMaster.isModified) {
            val graded = ColorMasterMath.applyColorMasterToBitmap(canvasBitmap, project.colorMaster)
            if (graded !== canvasBitmap) {
                canvasBitmap.recycle()
                return graded
            }
        }
        return canvasBitmap
    }

    fun applyChromaKeyIfNeeded(
        source: Bitmap,
        comp: ClipCompositingConfig
    ): Bitmap {
        if (!comp.chromaKeyEnabled) return source
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        val keyInt = comp.chromaKeyColorArgb.toInt()
        val kr = Color.red(keyInt) / 255f
        val kg = Color.green(keyInt) / 255f
        val kb = Color.blue(keyInt) / 255f
        val ky = 0.299f * kr + 0.587f * kg + 0.114f * kb
        val kcb = 0.564f * (kb - ky)
        val kcr = 0.713f * (kr - ky)

        val sim = comp.chromaKeySimilarity.coerceIn(0.04f, 0.85f)
        val sm = comp.chromaKeySmoothness.coerceIn(0.02f, 0.5f)

        for (i in px.indices) {
            val c = px[i]
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            val cb = 0.564f * (b - y)
            val cr = 0.713f * (r - y)
            val dist = sqrt((cb - kcb) * (cb - kcb) + (cr - kcr) * (cr - kcr))
            val alphaMult = smoothstep(sim, sim + sm, dist)
            val a = (Color.alpha(c) * alphaMult).roundToInt().coerceIn(0, 255)
            px[i] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun applyMaskAndFeatherIfNeeded(
        source: Bitmap,
        maskShape: CompositingMaskShape,
        feathering: Float
    ): Bitmap {
        if (maskShape == CompositingMaskShape.NONE && feathering <= 0.01f) return source
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        val f = feathering.coerceIn(0f, 1f)
        val edgeSoft = max(0.02f, f * 0.35f)

        for (y in 0 until h) {
            val ny = y.toFloat() / h.toFloat()
            val cy = abs(ny - 0.5f) * 2f // 0 at center .. 1 at border
            val row = y * w
            for (x in 0 until w) {
                val nx = x.toFloat() / w.toFloat()
                val cx = abs(nx - 0.5f) * 2f

                val maskAlpha = when (maskShape) {
                    CompositingMaskShape.NONE -> {
                        val d = max(cx, cy)
                        if (f <= 0.01f) 1f else 1f - smoothstep(1f - edgeSoft, 1f, d)
                    }
                    CompositingMaskShape.RECTANGLE -> {
                        val d = max(cx, cy)
                        1f - smoothstep(0.92f - edgeSoft, 0.98f, d)
                    }
                    CompositingMaskShape.ROUNDED_CARD -> {
                        val rx = max(0f, cx - 0.72f) / 0.28f
                        val ry = max(0f, cy - 0.72f) / 0.28f
                        val corner = sqrt(rx * rx + ry * ry)
                        val d = if (cx > 0.72f && cy > 0.72f) corner else max(cx, cy)
                        1f - smoothstep(0.95f - edgeSoft, 1.0f, d)
                    }
                    CompositingMaskShape.CIRCLE -> {
                        val dist = sqrt(cx * cx + cy * cy)
                        1f - smoothstep(0.96f - edgeSoft, 1.0f, dist)
                    }
                    CompositingMaskShape.SPLIT_LEFT -> {
                        if (nx <= 0.5f) 1f else 1f - smoothstep(0.5f, 0.5f + edgeSoft * 0.5f, nx)
                    }
                    CompositingMaskShape.SPLIT_RIGHT -> {
                        if (nx >= 0.5f) 1f else smoothstep(0.5f - edgeSoft * 0.5f, 0.5f, nx)
                    }
                }
                val c = px[row + x]
                val a = (Color.alpha(c) * maskAlpha.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
                px[row + x] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun drawTransformedBitmapWithBlend(
        dstBitmap: Bitmap,
        dstCanvas: Canvas,
        src: Bitmap,
        eval: EvaluatedClipTransform,
        comp: ClipCompositingConfig,
        canvasW: Int,
        canvasH: Int
    ) {
        val totalScale = (eval.scale * eval.zoom).coerceIn(0.08f, 4.0f)
        val fitScale = min(canvasW.toFloat() / src.width.coerceAtLeast(1), canvasH.toFloat() / src.height.coerceAtLeast(1))
        val targetW = (src.width * fitScale * totalScale).roundToInt().coerceAtLeast(8)
        val targetH = (src.height * fitScale * totalScale).roundToInt().coerceAtLeast(8)

        if (abs(eval.rotationDeg) < 0.5f) {
            val left = (eval.posX * canvasW - targetW * 0.5f).roundToInt()
            val top = (eval.posY * canvasH - targetH * 0.5f).roundToInt()
            val scaled = if (src.width == targetW && src.height == targetH) src else Bitmap.createScaledBitmap(src, targetW, targetH, true)
            blendPixelsInto(dstBitmap, scaled, left, top, eval.opacity, comp.blendMode)
            if (scaled !== src) scaled.recycle()
            return
        }

        // Render rotated/scaled layer to temporary canvas buffer, then apply pixel blend mode deterministically
        val layerBuf = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val layerCanvas = Canvas(layerBuf)
        val matrix = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postScale(fitScale * totalScale, fitScale * totalScale)
            postRotate(eval.rotationDeg)
            postTranslate(eval.posX * canvasW, eval.posY * canvasH)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        layerCanvas.drawBitmap(src, matrix, paint)
        if (comp.blendMode == CompositingBlendMode.NORMAL) {
            blendPixelsInto(dstBitmap, layerBuf, 0, 0, eval.opacity, CompositingBlendMode.NORMAL)
        } else {
            blendPixelsInto(dstBitmap, layerBuf, 0, 0, eval.opacity, comp.blendMode)
        }
        layerBuf.recycle()
        // Keep dstCanvas synced (dstBitmap holds the underlying pixel buffer)
        if (dstCanvas.width != canvasW) Unit
    }

    fun blendPixelsInto(
        dst: Bitmap,
        src: Bitmap,
        offsetX: Int,
        offsetY: Int,
        opacity: Float,
        mode: CompositingBlendMode
    ) {
        val dw = dst.width
        val dh = dst.height
        val sw = src.width
        val sh = src.height
        val dstPx = IntArray(dw * dh)
        val srcPx = IntArray(sw * sh)
        dst.getPixels(dstPx, 0, dw, 0, 0, dw, dh)
        src.getPixels(srcPx, 0, sw, 0, 0, sw, sh)
        val op = opacity.coerceIn(0f, 1f)

        val startY = max(0, offsetY)
        val endY = min(dh, offsetY + sh)
        val startX = max(0, offsetX)
        val endX = min(dw, offsetX + sw)

        for (y in startY until endY) {
            val sy = y - offsetY
            val dRow = y * dw
            val sRow = sy * sw
            for (x in startX until endX) {
                val sx = x - offsetX
                val sc = srcPx[sRow + sx]
                val sa = (Color.alpha(sc) / 255f) * op
                if (sa <= 0.004f) continue

                val dc = dstPx[dRow + x]
                val sr = Color.red(sc) / 255f
                val sg = Color.green(sc) / 255f
                val sb = Color.blue(sc) / 255f
                val dr = Color.red(dc) / 255f
                val dg = Color.green(dc) / 255f
                val db = Color.blue(dc) / 255f

                val (br, bg, bb) = when (mode) {
                    CompositingBlendMode.NORMAL -> Triple(sr, sg, sb)
                    CompositingBlendMode.MULTIPLY -> Triple(dr * sr, dg * sg, db * sb)
                    CompositingBlendMode.SCREEN -> Triple(1f - (1f - dr) * (1f - sr), 1f - (1f - dg) * (1f - sg), 1f - (1f - db) * (1f - sb))
                    CompositingBlendMode.OVERLAY -> Triple(overlayCh(dr, sr), overlayCh(dg, sg), overlayCh(db, sb))
                    CompositingBlendMode.DARKEN -> Triple(min(dr, sr), min(dg, sg), min(db, sb))
                    CompositingBlendMode.LIGHTEN -> Triple(max(dr, sr), max(dg, sg), max(db, sb))
                    CompositingBlendMode.ADD -> Triple(min(1f, dr + sr), min(1f, dg + sg), min(1f, db + sb))
                }

                val outR = (dr * (1f - sa) + br * sa).coerceIn(0f, 1f)
                val outG = (dg * (1f - sa) + bg * sa).coerceIn(0f, 1f)
                val outB = (db * (1f - sa) + bb * sa).coerceIn(0f, 1f)
                val outA = max(Color.alpha(dc), (sa * 255f).roundToInt()).coerceIn(0, 255)
                dstPx[dRow + x] = Color.argb(
                    outA,
                    (outR * 255f).roundToInt(),
                    (outG * 255f).roundToInt(),
                    (outB * 255f).roundToInt()
                )
            }
        }
        dst.setPixels(dstPx, 0, dw, 0, 0, dw, dh)
    }

    private fun overlayCh(d: Float, s: Float): Float {
        return if (d < 0.5f) 2f * d * s else 1f - 2f * (1f - d) * (1f - s)
    }

    private fun drawShapeAndTextLayer(
        canvas: Canvas,
        clip: MultiTrackClip,
        eval: EvaluatedClipTransform,
        canvasW: Int,
        canvasH: Int,
        isSubtitle: Boolean
    ) {
        val comp = clip.compositing
        val cx = eval.posX * canvasW
        val cy = eval.posY * canvasH
        val alphaInt = (eval.opacity * 255f).roundToInt().coerceIn(0, 255)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(eval.rotationDeg)
        canvas.scale(eval.scale, eval.scale)

        val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = comp.shapeColorArgb.toInt()
            alpha = alphaInt
        }
        val boxW = canvasW * 0.44f
        val boxH = canvasH * 0.16f

        when (comp.shapeKind) {
            CompositingShapeKind.NONE -> Unit
            CompositingShapeKind.RECTANGLE -> {
                shapePaint.style = Paint.Style.FILL
                canvas.drawRoundRect(RectF(-boxW / 2f, -boxH / 2f, boxW / 2f, boxH / 2f), 14f, 14f, shapePaint)
            }
            CompositingShapeKind.CIRCLE -> {
                shapePaint.style = Paint.Style.FILL
                val r = min(boxW, boxH) * 0.55f
                canvas.drawCircle(0f, 0f, r, shapePaint)
            }
            CompositingShapeKind.PILL_BADGE -> {
                shapePaint.style = Paint.Style.FILL
                canvas.drawRoundRect(RectF(-boxW / 2f, -boxH / 2f, boxW / 2f, boxH / 2f), boxH / 2f, boxH / 2f, shapePaint)
            }
            CompositingShapeKind.FRAME_BORDER -> {
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = max(6f, comp.borderWidthDp * (canvasW / 360f))
                val fw = canvasW * 0.88f
                val fh = canvasH * 0.84f
                canvas.drawRoundRect(RectF(-fw / 2f, -fh / 2f, fw / 2f, fh / 2f), 20f, 20f, shapePaint)
            }
            CompositingShapeKind.POINTER_RING -> {
                shapePaint.style = Paint.Style.STROKE
                shapePaint.strokeWidth = max(6f, canvasW * 0.008f)
                val r = min(canvasW, canvasH) * 0.10f
                canvas.drawCircle(0f, 0f, r, shapePaint)
                canvas.drawCircle(0f, 0f, r * 0.35f, shapePaint)
            }
            CompositingShapeKind.ARROW_RIGHT -> {
                shapePaint.style = Paint.Style.FILL
                val path = Path().apply {
                    moveTo(-boxW * 0.25f, -boxH * 0.18f)
                    lineTo(boxW * 0.08f, -boxH * 0.18f)
                    lineTo(boxW * 0.08f, -boxH * 0.42f)
                    lineTo(boxW * 0.32f, 0f)
                    lineTo(boxW * 0.08f, boxH * 0.42f)
                    lineTo(boxW * 0.08f, boxH * 0.18f)
                    lineTo(-boxW * 0.25f, boxH * 0.18f)
                    close()
                }
                canvas.drawPath(path, shapePaint)
            }
            CompositingShapeKind.TRIANGLE -> {
                shapePaint.style = Paint.Style.FILL
                val r = min(boxW, boxH) * 0.55f
                val path = Path().apply {
                    moveTo(0f, -r)
                    lineTo(r * 0.9f, r * 0.8f)
                    lineTo(-r * 0.9f, r * 0.8f)
                    close()
                }
                canvas.drawPath(path, shapePaint)
            }
        }

        if (clip.textContent.isNotBlank()) {
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = comp.textColorArgb.toInt()
                alpha = alphaInt
                textSize = (comp.fontSizeSp * (canvasH / 720f)).coerceIn(14f, 120f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
            }
            val maxTextW = (canvasW * 0.82f).roundToInt().coerceAtLeast(80)
            val layout = StaticLayout.Builder
                .obtain(clip.textContent, 0, clip.textContent.length, textPaint, maxTextW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
                .build()

            val lw = layout.width.toFloat()
            val lh = layout.height.toFloat()
            if (isSubtitle || comp.shapeKind == CompositingShapeKind.NONE) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = comp.backgroundColorArgb.toInt()
                    alpha = ((Color.alpha(comp.backgroundColorArgb.toInt()) / 255f) * alphaInt).roundToInt()
                }
                canvas.drawRoundRect(
                    RectF(-lw * 0.54f - 14f, -lh * 0.5f - 10f, lw * 0.54f + 14f, lh * 0.5f + 10f),
                    14f,
                    14f,
                    bgPaint
                )
            }
            canvas.translate(-lw / 2f, -lh / 2f)
            layout.draw(canvas)
        }
        canvas.restore()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

object TimelineAudioWaveformDecoder {

    suspend fun extractPeaks(context: Context, uri: Uri, bucketCount: Int = 56): List<Float> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return@withContext try {
            extractor.setDataSource(context, uri, null)
            var audioIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    format = fmt
                    break
                }
            }
            if (audioIdx < 0 || format == null) return@withContext emptyList()
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            extractor.selectTrack(audioIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext emptyList()
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            val buckets = FloatArray(bucketCount.coerceIn(12, 128))
            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var decodedFrames = 0

            // Fast seek-sampled waveform extraction so long clips decode in < 400ms
            while (!sawOutputEos && decodedFrames < 140) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(4000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            if (durationUs > 2_000_000L) {
                                val nextStep = extractor.sampleTime + (durationUs / (buckets.size * 2L)).coerceAtLeast(40_000L)
                                extractor.seekTo(nextStep, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            } else {
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 4000)
                if (outIdx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true
                    }
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        var peak = 0f
                        while (shortBuf.hasRemaining()) {
                            val v = abs(shortBuf.get().toInt()) / 32768f
                            if (v > peak) peak = v
                        }
                        val bIdx = if (durationUs > 0L) {
                            ((info.presentationTimeUs.toDouble() / durationUs.toDouble()) * (buckets.size - 1)).roundToInt()
                                .coerceIn(0, buckets.size - 1)
                        } else {
                            decodedFrames % buckets.size
                        }
                        if (peak > buckets[bIdx]) buckets[bIdx] = peak
                        decodedFrames++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
            val maxPeak = buckets.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
            buckets.map { (it / maxPeak).coerceIn(0.06f, 1.0f) }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

class MultiTrackProjectStore(private val storageManager: StorageWorkspaceManager) {

    private val projectsDir: File
        get() = File(storageManager.exportsDir.parentFile ?: storageManager.exportsDir, "multitrack_projects").apply { mkdirs() }

    private val autosaveFile: File
        get() = File(projectsDir, "autosave_latest.json")

    fun saveProject(state: MultiTrackProjectState, isAutosave: Boolean = false): File {
        val json = toJson(state).toString(2)
        val out = if (isAutosave) {
            autosaveFile
        } else {
            val safeId = state.projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36)
            File(projectsDir, "mt_$safeId.json")
        }
        out.writeText(json)
        return out
    }

    fun loadAutosaveIfExists(): MultiTrackProjectState? {
        if (!autosaveFile.exists() || autosaveFile.length() == 0L) return null
        return runCatching { fromJson(JSONObject(autosaveFile.readText())) }.getOrNull()
    }

    fun loadProjectFromFile(path: String): MultiTrackProjectState? {
        val file = File(path)
        if (!file.exists()) return null
        return runCatching { fromJson(JSONObject(file.readText())) }.getOrNull()
    }

    fun listSavedProjects(): List<SavedMultiTrackProjectSummary> {
        return projectsDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("mt_") && it.extension == "json" }
            ?.mapNotNull { file ->
                val state = runCatching { fromJson(JSONObject(file.readText())) }.getOrNull() ?: return@mapNotNull null
                SavedMultiTrackProjectSummary(
                    projectId = state.projectId,
                    projectName = state.projectName,
                    filePath = file.absolutePath,
                    updatedAtMs = state.updatedAtMs,
                    clipCount = state.tracks.sumOf { it.clips.size },
                    totalDurationMs = state.totalDurationMs
                )
            }
            ?.sortedByDescending { it.updatedAtMs }
            ?: emptyList()
    }

    fun toJson(state: MultiTrackProjectState): JSONObject {
        val root = JSONObject()
        root.put("projectId", state.projectId)
        root.put("projectName", state.projectName)
        root.put("canvasWidth", state.canvasWidth)
        root.put("canvasHeight", state.canvasHeight)
        root.put("fps", state.fps)
        root.put("layoutPreset", state.layoutPreset.name)
        root.put("updatedAtMs", state.updatedAtMs)
        root.put("colorMaster", colorMasterToJson(state.colorMaster))

        val tracksArr = JSONArray()
        for (track in state.tracks.sortedBy { it.orderIndex }) {
            val tObj = JSONObject()
            tObj.put("id", track.id)
            tObj.put("kind", track.kind.name)
            tObj.put("orderIndex", track.orderIndex)
            tObj.put("isLocked", track.isLocked)
            tObj.put("isVisible", track.isVisible)
            tObj.put("isMuted", track.isMuted)
            tObj.put("volume", track.volume.toDouble())
            val clipsArr = JSONArray()
            for (clip in track.clips) clipsArr.put(clipToJson(clip))
            tObj.put("clips", clipsArr)
            tracksArr.put(tObj)
        }
        root.put("tracks", tracksArr)
        return root
    }

    fun fromJson(root: JSONObject): MultiTrackProjectState {
        val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
        val tracks = mutableListOf<TimelineTrack>()
        for (i in 0 until tracksArr.length()) {
            val tObj = tracksArr.getJSONObject(i)
            val kind = runCatching { TimelineTrackKind.valueOf(tObj.getString("kind")) }
                .getOrDefault(TimelineTrackKind.MAIN_VIDEO)
            val clipsArr = tObj.optJSONArray("clips") ?: JSONArray()
            val clips = (0 until clipsArr.length()).map { idx -> clipFromJson(clipsArr.getJSONObject(idx)) }
            tracks.add(
                TimelineTrack(
                    id = tObj.getString("id"),
                    kind = kind,
                    orderIndex = tObj.optInt("orderIndex", i),
                    isLocked = tObj.optBoolean("isLocked", false),
                    isVisible = tObj.optBoolean("isVisible", true),
                    isMuted = tObj.optBoolean("isMuted", false),
                    volume = tObj.optDouble("volume", 1.0).toFloat(),
                    clips = clips
                )
            )
        }
        // Ensure all 9 track kinds exist even if loading an older project
        val finalTracks = TimelineTrackKind.entries.mapIndexed { idx, kind ->
            tracks.firstOrNull { it.kind == kind }
                ?: TimelineTrack("track_${kind.name.lowercase()}", kind, idx)
        }.sortedBy { it.orderIndex }

        return MultiTrackProjectState(
            projectId = root.optString("projectId", "default"),
            projectName = root.optString("projectName", "مشروع متعدد المسارات"),
            canvasWidth = root.optInt("canvasWidth", 1280),
            canvasHeight = root.optInt("canvasHeight", 720),
            fps = root.optInt("fps", 30),
            layoutPreset = runCatching { CompositingLayoutPreset.valueOf(root.optString("layoutPreset", "CUSTOM")) }
                .getOrDefault(CompositingLayoutPreset.CUSTOM),
            tracks = finalTracks,
            colorMaster = root.optJSONObject("colorMaster")?.let(::colorMasterFromJson) ?: ColorMasterConfig(),
            updatedAtMs = root.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }

    private fun clipToJson(c: MultiTrackClip): JSONObject = JSONObject().apply {
        put("id", c.id)
        put("trackId", c.trackId)
        put("title", c.title)
        put("mediaUri", c.mediaUri ?: "")
        put("isImage", c.isImage)
        put("startTimeMs", c.startTimeMs)
        put("durationMs", c.durationMs)
        put("sourceDurationMs", c.sourceDurationMs)
        put("trimStartMs", c.trimStartMs)
        put("trimEndMs", c.trimEndMs)
        put("volume", c.volume.toDouble())
        put("fadeInMs", c.fadeInMs)
        put("fadeOutMs", c.fadeOutMs)
        put("transitionIn", c.transitionIn.name)
        put("transitionOut", c.transitionOut.name)
        put("transitionDurationMs", c.transitionDurationMs)
        put("textContent", c.textContent)
        put("hasAudio", c.hasAudio)
        put("width", c.width)
        put("height", c.height)
        put("isHdr", c.isHdr)
        put("waveformPeaks", JSONArray(c.waveformPeaks.map { it.toDouble() }))
        put("keyframes", JSONArray(c.keyframes.map { kf ->
            JSONObject().apply {
                put("id", kf.id)
                put("property", kf.property.name)
                put("localTimeMs", kf.localTimeMs)
                put("value", kf.value.toDouble())
                put("easing", kf.easing.name)
            }
        }))
        c.motionGraphic?.let { mg ->
            put("motionGraphic", JSONObject().apply {
                put("templateId", mg.templateId ?: "")
                put("category", mg.category.name)
                put("enterStyle", mg.enterStyle.name)
                put("exitStyle", mg.exitStyle.name)
                put("animDurationMs", mg.animDurationMs)
                put("pulseLoopIntensity", mg.pulseLoopIntensity.toDouble())
            })
        }
        put("compositing", JSONObject().apply {
            val cp = c.compositing
            put("posX", cp.posX.toDouble())
            put("posY", cp.posY.toDouble())
            put("scale", cp.scale.toDouble())
            put("rotationDeg", cp.rotationDeg.toDouble())
            put("opacity", cp.opacity.toDouble())
            put("blendMode", cp.blendMode.name)
            put("maskShape", cp.maskShape.name)
            put("feathering", cp.feathering.toDouble())
            put("shapeKind", cp.shapeKind.name)
            put("shapeColorArgb", cp.shapeColorArgb)
            put("textColorArgb", cp.textColorArgb)
            put("backgroundColorArgb", cp.backgroundColorArgb)
            put("fontSizeSp", cp.fontSizeSp.toDouble())
            put("borderWidthDp", cp.borderWidthDp.toDouble())
        })
    }

    private fun clipFromJson(o: JSONObject): MultiTrackClip {
        val wfArr = o.optJSONArray("waveformPeaks") ?: JSONArray()
        val peaks = (0 until wfArr.length()).map { wfArr.getDouble(it).toFloat() }
        val kfArr = o.optJSONArray("keyframes") ?: JSONArray()
        val kfs = (0 until kfArr.length()).map { idx ->
            val ko = kfArr.getJSONObject(idx)
            ClipKeyframe(
                id = ko.optString("id", "kf_$idx"),
                property = runCatching { KeyframeProperty.valueOf(ko.getString("property")) }.getOrDefault(KeyframeProperty.OPACITY),
                localTimeMs = ko.optLong("localTimeMs", 0L),
                value = ko.optDouble("value", 1.0).toFloat(),
                easing = runCatching { EasingCurveType.valueOf(ko.optString("easing", "EASE_IN_OUT")) }.getOrDefault(EasingCurveType.EASE_IN_OUT)
            )
        }
        val mgObj = o.optJSONObject("motionGraphic")
        val mg = mgObj?.let {
            MotionGraphicConfig(
                templateId = it.optString("templateId").ifBlank { null },
                category = runCatching { MotionGraphicCategory.valueOf(it.optString("category")) }.getOrDefault(MotionGraphicCategory.CINEMATIC_TITLES),
                enterStyle = runCatching { MotionEnterExitStyle.valueOf(it.optString("enterStyle")) }.getOrDefault(MotionEnterExitStyle.FADE),
                exitStyle = runCatching { MotionEnterExitStyle.valueOf(it.optString("exitStyle")) }.getOrDefault(MotionEnterExitStyle.FADE),
                animDurationMs = it.optLong("animDurationMs", 600L),
                pulseLoopIntensity = it.optDouble("pulseLoopIntensity", 0.0).toFloat()
            )
        }
        val cpObj = o.optJSONObject("compositing") ?: JSONObject()
        val comp = ClipCompositingConfig(
            posX = cpObj.optDouble("posX", 0.5).toFloat(),
            posY = cpObj.optDouble("posY", 0.5).toFloat(),
            scale = cpObj.optDouble("scale", 1.0).toFloat(),
            rotationDeg = cpObj.optDouble("rotationDeg", 0.0).toFloat(),
            opacity = cpObj.optDouble("opacity", 1.0).toFloat(),
            blendMode = runCatching { CompositingBlendMode.valueOf(cpObj.optString("blendMode", "NORMAL")) }.getOrDefault(CompositingBlendMode.NORMAL),
            maskShape = runCatching { CompositingMaskShape.valueOf(cpObj.optString("maskShape", "NONE")) }.getOrDefault(CompositingMaskShape.NONE),
            feathering = cpObj.optDouble("feathering", 0.0).toFloat(),
            shapeKind = runCatching { CompositingShapeKind.valueOf(cpObj.optString("shapeKind", "NONE")) }.getOrDefault(CompositingShapeKind.NONE),
            shapeColorArgb = cpObj.optLong("shapeColorArgb", 0xFF00C2A8L),
            textColorArgb = cpObj.optLong("textColorArgb", 0xFFFFFFFFL),
            backgroundColorArgb = cpObj.optLong("backgroundColorArgb", 0xCC0F172AL),
            fontSizeSp = cpObj.optDouble("fontSizeSp", 30.0).toFloat(),
            borderWidthDp = cpObj.optDouble("borderWidthDp", 3.0).toFloat()
        )
        return MultiTrackClip(
            id = o.getString("id"),
            trackId = o.getString("trackId"),
            title = o.optString("title", "مقطع"),
            mediaUri = o.optString("mediaUri").ifBlank { null },
            isImage = o.optBoolean("isImage", false),
            startTimeMs = o.optLong("startTimeMs", 0L),
            durationMs = o.optLong("durationMs", 4000L),
            sourceDurationMs = o.optLong("sourceDurationMs", 4000L),
            trimStartMs = o.optLong("trimStartMs", 0L),
            trimEndMs = o.optLong("trimEndMs", 4000L),
            volume = o.optDouble("volume", 1.0).toFloat(),
            fadeInMs = o.optLong("fadeInMs", 0L),
            fadeOutMs = o.optLong("fadeOutMs", 0L),
            transitionIn = runCatching { VideoTransitionType.valueOf(o.optString("transitionIn", "NONE")) }.getOrDefault(VideoTransitionType.NONE),
            transitionOut = runCatching { VideoTransitionType.valueOf(o.optString("transitionOut", "NONE")) }.getOrDefault(VideoTransitionType.NONE),
            transitionDurationMs = o.optLong("transitionDurationMs", 500L),
            textContent = o.optString("textContent", ""),
            hasAudio = o.optBoolean("hasAudio", false),
            width = o.optInt("width", 0),
            height = o.optInt("height", 0),
            isHdr = o.optBoolean("isHdr", false),
            waveformPeaks = peaks,
            keyframes = kfs,
            motionGraphic = mg,
            compositing = comp
        )
    }

    private fun colorMasterToJson(cm: ColorMasterConfig): JSONObject = JSONObject().apply {
        put("lumaCurve", JSONArray(cm.lumaCurve.map { it.toDouble() }))
        put("redCurve", JSONArray(cm.redCurve.map { it.toDouble() }))
        put("greenCurve", JSONArray(cm.greenCurve.map { it.toDouble() }))
        put("blueCurve", JSONArray(cm.blueCurve.map { it.toDouble() }))
        put("hueVsSaturation", JSONArray(cm.hueVsSaturation.map { it.toDouble() }))
        put("hueVsHue", JSONArray(cm.hueVsHue.map { it.toDouble() }))
        put("shadowsWheel", wheelToJson(cm.shadowsWheel))
        put("midtonesWheel", wheelToJson(cm.midtonesWheel))
        put("highlightsWheel", wheelToJson(cm.highlightsWheel))
        put("exposureEv", cm.exposureEv.toDouble())
        put("highlights", cm.highlights.toDouble())
        put("midtones", cm.midtones.toDouble())
        put("shadows", cm.shadows.toDouble())
        put("temperature", cm.temperature.toDouble())
        put("tint", cm.tint.toDouble())
        put("vibrance", cm.vibrance.toDouble())
        put("saturation", cm.saturation.toDouble())
        put("hdrMode", cm.hdrMode.name)
    }

    private fun colorMasterFromJson(o: JSONObject): ColorMasterConfig {
        fun readFloats(key: String, fallback: List<Float>): List<Float> {
            val arr = o.optJSONArray(key) ?: return fallback
            return (0 until arr.length()).map { arr.getDouble(it).toFloat() }.ifEmpty { fallback }
        }
        return ColorMasterConfig(
            lumaCurve = readFloats("lumaCurve", listOf(0f, 0.25f, 0.5f, 0.75f, 1f)),
            redCurve = readFloats("redCurve", listOf(0f, 0.25f, 0.5f, 0.75f, 1f)),
            greenCurve = readFloats("greenCurve", listOf(0f, 0.25f, 0.5f, 0.75f, 1f)),
            blueCurve = readFloats("blueCurve", listOf(0f, 0.25f, 0.5f, 0.75f, 1f)),
            hueVsSaturation = readFloats("hueVsSaturation", listOf(0f, 0f, 0f, 0f, 0f, 0f)),
            hueVsHue = readFloats("hueVsHue", listOf(0f, 0f, 0f, 0f, 0f, 0f)),
            shadowsWheel = o.optJSONObject("shadowsWheel")?.let(::wheelFromJson) ?: ColorWheelAdjustment(),
            midtonesWheel = o.optJSONObject("midtonesWheel")?.let(::wheelFromJson) ?: ColorWheelAdjustment(),
            highlightsWheel = o.optJSONObject("highlightsWheel")?.let(::wheelFromJson) ?: ColorWheelAdjustment(),
            exposureEv = o.optDouble("exposureEv", 0.0).toFloat(),
            highlights = o.optDouble("highlights", 0.0).toFloat(),
            midtones = o.optDouble("midtones", 0.0).toFloat(),
            shadows = o.optDouble("shadows", 0.0).toFloat(),
            temperature = o.optDouble("temperature", 0.0).toFloat(),
            tint = o.optDouble("tint", 0.0).toFloat(),
            vibrance = o.optDouble("vibrance", 0.0).toFloat(),
            saturation = o.optDouble("saturation", 1.0).toFloat(),
            hdrMode = runCatching { HdrProcessingMode.valueOf(o.optString("hdrMode", "AUTO_DETECT")) }
                .getOrDefault(HdrProcessingMode.AUTO_DETECT)
        )
    }

    private fun wheelToJson(w: ColorWheelAdjustment) = JSONObject().apply {
        put("hue", w.hueAngleDeg.toDouble())
        put("str", w.strength.toDouble())
        put("lum", w.luminanceOffset.toDouble())
    }

    private fun wheelFromJson(o: JSONObject) = ColorWheelAdjustment(
        hueAngleDeg = o.optDouble("hue", 0.0).toFloat(),
        strength = o.optDouble("str", 0.0).toFloat(),
        luminanceOffset = o.optDouble("lum", 0.0).toFloat()
    )
}
