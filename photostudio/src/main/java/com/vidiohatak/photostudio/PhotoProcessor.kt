package com.vidiohatak.photostudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.PhotoBackgroundMode
import com.vidiohatak.domain.PhotoFrameStyle
import com.vidiohatak.domain.PhotoStudioEditConfig
import com.vidiohatak.domain.TextFontStyle
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class PhotoEditConfig(
    val rotationDegrees: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val grayscale: Boolean = false
)

class PhotoProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    suspend fun loadPreviewBitmap(uri: Uri, maxDim: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        decodeSampledBitmap(uri, maxDim)
    }

    fun applyPreviewTransform(source: Bitmap, config: PhotoEditConfig): Bitmap {
        val studioCfg = PhotoStudioEditConfig(
            rotationDegrees = config.rotationDegrees,
            brightness = config.brightness,
            contrast = config.contrast,
            saturation = if (config.grayscale) 0f else config.saturation
        )
        return applyStudioTransform(source, studioCfg, isPreview = true)
    }

    fun applyStudioTransform(
        source: Bitmap,
        config: PhotoStudioEditConfig,
        customBgBitmap: Bitmap? = null,
        logoBitmap: Bitmap? = null,
        isPreview: Boolean = false
    ): Bitmap {
        if (source.isRecycled) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        val safeBg = customBgBitmap?.takeUnless { it.isRecycled }
        val safeLogo = logoBitmap?.takeUnless { it.isRecycled }
        // 1. Crop
        val l = (config.cropLeft.coerceIn(0f, 0.85f) * source.width).roundToInt()
        val t = (config.cropTop.coerceIn(0f, 0.85f) * source.height).roundToInt()
        val r = (config.cropRight.coerceIn(0.15f, 1f) * source.width).roundToInt().coerceAtLeast(l + 16)
        val b = (config.cropBottom.coerceIn(0.15f, 1f) * source.height).roundToInt().coerceAtLeast(t + 16)
        var working = if (l > 0 || t > 0 || r < source.width || b < source.height) {
            Bitmap.createBitmap(source, l, t, (r - l).coerceAtMost(source.width - l).coerceAtLeast(1), (b - t).coerceAtMost(source.height - t).coerceAtLeast(1))
        } else {
            source
        }

        // 2. Rotate & Flip
        val needsMatrix = (config.rotationDegrees % 360f != 0f) || config.flipHorizontal || config.flipVertical
        if (needsMatrix) {
            val m = Matrix().apply {
                postRotate(config.rotationDegrees)
                postScale(if (config.flipHorizontal) -1f else 1f, if (config.flipVertical) -1f else 1f)
            }
            val transformed = Bitmap.createBitmap(working, 0, 0, working.width, working.height, m, true)
            if (working != source) working.recycle()
            working = transformed
        }

        // 3. Resize if target dimensions requested (capped in preview mode for responsiveness)
        if (config.targetWidth > 0 && config.targetHeight > 0 && !isPreview) {
            val resized = Bitmap.createScaledBitmap(
                working,
                config.targetWidth.coerceIn(120, 4096),
                config.targetHeight.coerceIn(120, 4096),
                true
            )
            if (working != source) working.recycle()
            working = resized
        }

        // 4. Heal strokes, Denoise, Old Photo Restoration, Background Matting, 2x Upscale
        if (config.healStrokes.isNotEmpty()) {
            val healed = PhotoBackgroundAndEnhanceEngine.applyHealStrokes(working, config.healStrokes)
            if (working != source) working.recycle()
            working = healed
        }
        if (config.restoreOldPhoto) {
            val restored = PhotoBackgroundAndEnhanceEngine.restoreOldPhoto(working)
            if (working != source) working.recycle()
            working = restored
        } else if (config.denoiseStrength > 0.02f) {
            val denoised = PhotoBackgroundAndEnhanceEngine.applyDenoise(working, config.denoiseStrength)
            if (working != source) working.recycle()
            working = denoised
        }

        if (config.backgroundMode != PhotoBackgroundMode.ORIGINAL) {
            val bgProcessed = PhotoBackgroundAndEnhanceEngine.applyBackgroundMode(
                foreground = working,
                mode = config.backgroundMode,
                solidColorArgb = config.backgroundColorArgb.toInt(),
                customBackground = safeBg
            )
            if (working !== source) working.recycle()
            working = bgProcessed
        }

        if (!isPreview && config.upscaleFactor > 1) {
            val upscaled = PhotoBackgroundAndEnhanceEngine.upscaleWithClarity(working, config.upscaleFactor)
            if (working !== source) working.recycle()
            working = upscaled
        }

        // 5. Color adjustments (brightness, contrast, saturation, warmth, auto-enhance)
        val out = Bitmap.createBitmap(working.width.coerceAtLeast(1), working.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val satVal = if (config.autoEnhance) (config.saturation * 1.15f).coerceIn(0f, 2f) else config.saturation
        val cVal = if (config.autoEnhance) (config.contrast * 1.12f).coerceIn(0.5f, 2f) else config.contrast
        val bVal = if (config.autoEnhance) config.brightness + 8f else config.brightness

        val colorMatrix = ColorMatrix().apply { setSaturation(satVal) }
        val offset = (1f - cVal) * 128f + bVal
        val warmR = config.warmth * 22f
        val warmB = -config.warmth * 22f
        val bcWarmMatrix = ColorMatrix(
            floatArrayOf(
                cVal, 0f, 0f, 0f, offset + warmR,
                0f, cVal, 0f, 0f, offset,
                0f, 0f, cVal, 0f, offset + warmB,
                0f, 0f, 0f, 1f, 0f
            )
        )
        colorMatrix.postConcat(bcWarmMatrix)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(working, 0f, 0f, paint)
        if (working !== source) working.recycle()

        // 6. Frame, Stickers, Logo, and Arabic RTL Text Overlays
        drawFrame(canvas, out.width, out.height, config.frameStyle)
        drawStickers(canvas, out.width, out.height, config)
        if (safeLogo != null) {
            val logoW = out.width * config.logoScale.coerceIn(0.06f, 0.45f)
            val aspect = safeLogo.height.toFloat() / safeLogo.width.coerceAtLeast(1).toFloat()
            val logoH = logoW * aspect
            val lx = config.logoPositionX.coerceIn(0.08f, 0.92f) * out.width
            val ly = config.logoPositionY.coerceIn(0.08f, 0.92f) * out.height
            canvas.drawBitmap(
                safeLogo,
                null,
                RectF(lx - logoW / 2f, ly - logoH / 2f, lx + logoW / 2f, ly + logoH / 2f),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
        }
        config.textOverlays.forEach { drawRtlTextOverlay(canvas, out.width, out.height, it) }

        return out
    }

    private fun drawFrame(canvas: Canvas, w: Int, h: Int, style: PhotoFrameStyle) {
        if (style == PhotoFrameStyle.NONE) return
        val border = minOf(w, h) * 0.04f
        when (style) {
            PhotoFrameStyle.CLASSIC_WHITE -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = border
                    color = Color.WHITE
                }
                canvas.drawRect(border / 2f, border / 2f, w - border / 2f, h - border / 2f, p)
            }
            PhotoFrameStyle.GOLD_DOUBLE -> {
                val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = border * 0.55f
                    color = 0xFFFFD54FL.toInt()
                }
                val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = border * 0.25f
                    color = 0xFFFFF8E1L.toInt()
                }
                canvas.drawRect(border * 0.4f, border * 0.4f, w - border * 0.4f, h - border * 0.4f, outer)
                canvas.drawRect(border * 1.1f, border * 1.1f, w - border * 1.1f, h - border * 1.1f, inner)
            }
            PhotoFrameStyle.CINEMA_DARK -> {
                val bar = h * 0.08f
                val p = Paint().apply { color = Color.BLACK }
                canvas.drawRect(0f, 0f, w.toFloat(), bar, p)
                canvas.drawRect(0f, h - bar, w.toFloat(), h.toFloat(), p)
            }
            PhotoFrameStyle.POLAROID -> {
                val side = border * 0.7f
                val bot = h * 0.12f
                val p = Paint().apply { color = Color.WHITE }
                canvas.drawRect(0f, 0f, w.toFloat(), side, p)
                canvas.drawRect(0f, 0f, side, h.toFloat(), p)
                canvas.drawRect(w - side, 0f, w.toFloat(), h.toFloat(), p)
                canvas.drawRect(0f, h - bot, w.toFloat(), h.toFloat(), p)
            }
            PhotoFrameStyle.NONE -> Unit
        }
    }

    private fun drawStickers(canvas: Canvas, w: Int, h: Int, config: PhotoStudioEditConfig) {
        val baseSize = minOf(w, h) * 0.11f
        for (st in config.stickers) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = baseSize * st.scale.coerceIn(0.4f, 2.5f)
                textAlign = Paint.Align.CENTER
                color = when (st.kind.name) {
                    "HEART" -> 0xFFFF3D5AL.toInt()
                    "STAR", "CROWN" -> 0xFFFFD54FL.toInt()
                    else -> Color.WHITE
                }
                setShadowLayer(6f, 2f, 2f, Color.argb(180, 0, 0, 0))
            }
            val cx = st.positionX.coerceIn(0.08f, 0.92f) * w
            val cy = st.positionY.coerceIn(0.08f, 0.92f) * h
            canvas.drawText(st.kind.symbol, cx, cy, paint)
        }
    }

    private fun drawRtlTextOverlay(canvas: Canvas, w: Int, h: Int, item: TextOverlayItem) {
        if (item.text.isBlank()) return
        val scaleRef = minOf(w, h) / 720f
        val textPx = (item.fontSizeSp * 1.4f * scaleRef).coerceIn(20f, 180f)
        val typeface = when (item.fontStyle) {
            TextFontStyle.SANS -> Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            TextFontStyle.BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            TextFontStyle.SERIF -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            TextFontStyle.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val maxW = (w * 0.86f).roundToInt().coerceAtLeast(80)
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = textPx
            color = item.textColorArgb.toInt()
            if (item.shadowEnabled) setShadowLayer(6f * scaleRef, 2f, 3f, item.shadowColorArgb.toInt())
        }
        val layout = StaticLayout.Builder.obtain(item.text, 0, item.text.length, fillPaint, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(if (item.isRtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.LTR)
            .build()

        val cx = item.positionX.coerceIn(0.08f, 0.92f) * w
        val cy = item.positionY.coerceIn(0.08f, 0.92f) * h
        canvas.save()
        canvas.translate(cx - maxW / 2f, cy - layout.height / 2f)
        if (item.backgroundAlpha > 0.02f) {
            var lineW = 0f
            for (i in 0 until layout.lineCount) lineW = maxOf(lineW, layout.getLineWidth(i))
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val base = item.backgroundColorArgb.toInt()
                color = Color.argb((item.backgroundAlpha * 255).roundToInt().coerceIn(0, 255), Color.red(base), Color.green(base), Color.blue(base))
            }
            val left = (maxW - lineW) / 2f - 18f * scaleRef
            val right = (maxW + lineW) / 2f + 18f * scaleRef
            canvas.drawRoundRect(RectF(left, -10f * scaleRef, right, layout.height + 10f * scaleRef), 16f * scaleRef, 16f * scaleRef, bgPaint)
        }
        layout.draw(canvas)
        canvas.restore()
    }

    suspend fun exportProcessedPhoto(
        sourceUri: Uri,
        config: PhotoEditConfig,
        outputPrefix: String = "photo_edit"
    ): AppResult<File> = exportStudioPhoto(
        sourceUri = sourceUri,
        config = PhotoStudioEditConfig(
            rotationDegrees = config.rotationDegrees,
            brightness = config.brightness,
            contrast = config.contrast,
            saturation = if (config.grayscale) 0f else config.saturation
        ),
        outputPrefix = outputPrefix
    )

    suspend fun exportStudioPhoto(
        sourceUri: Uri,
        config: PhotoStudioEditConfig,
        outputPrefix: String = "photo_studio"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        var original: Bitmap? = null
        var bgBmp: Bitmap? = null
        var logoBmp: Bitmap? = null
        var processed: Bitmap? = null
        try {
            original = decodeSampledBitmap(sourceUri, 2048)
                ?: return@withContext AppResult.Error("تعذر قراءة الصورة المحددة")
            bgBmp = config.backgroundImageUri?.let { decodeSampledBitmap(Uri.parse(it), 1920) }
            logoBmp = config.logoUri?.let { decodeSampledBitmap(Uri.parse(it), 640) }
            processed = applyStudioTransform(original, config, bgBmp, logoBmp, isPreview = false)
            val usePng = config.exportAsPng || config.backgroundMode == PhotoBackgroundMode.REMOVE_TRANSPARENT
            val ext = if (usePng) "png" else "jpg"
            val outFile = storageManager.createExportFile(outputPrefix, ext)
            outFile.outputStream().use { stream ->
                if (usePng) {
                    processed.compress(Bitmap.CompressFormat.PNG, 100, stream)
                } else {
                    processed.compress(Bitmap.CompressFormat.JPEG, config.exportQuality.coerceIn(50, 100), stream)
                }
            }
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر حفظ الصورة المعدّلة: ${t.localizedMessage ?: "خطأ غير متوقع"}", t)
        } finally {
            runCatching { original?.takeUnless { it.isRecycled }?.recycle() }
            runCatching { bgBmp?.takeUnless { it.isRecycled }?.recycle() }
            runCatching { logoBmp?.takeUnless { it.isRecycled }?.recycle() }
            runCatching { processed?.takeUnless { it.isRecycled }?.recycle() }
        }
    }

    suspend fun exportBitmapFile(
        bitmap: Bitmap,
        prefix: String,
        asPng: Boolean = false
    ): AppResult<File> = withContext(Dispatchers.IO) {
        try {
            if (bitmap.isRecycled) {
                return@withContext AppResult.Error("الصورة غير صالحة أو تم تحريرها مسبقاً.")
            }
            val outFile = storageManager.createExportFile(prefix, if (asPng) "png" else "jpg")
            outFile.outputStream().use { stream ->
                if (asPng) bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                else bitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)
            }
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر حفظ الملف: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun decodeSampledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxSide / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }
}
