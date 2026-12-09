package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import com.vidiohatak.domain.TextFontStyle
import com.vidiohatak.domain.TextOverlayAnimation
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.WatermarkConfig
import com.vidiohatak.domain.WatermarkKind
import kotlin.math.roundToInt

/**
 * Pure helper computing animation alpha, scale, translation, and typewriter prefix for timed overlays.
 */
object OverlayAnimationMath {

    data class AnimatedOverlayFrame(
        val alpha: Float,
        val scale: Float,
        val translateYPx: Float,
        val visibleCharCount: Int
    )

    fun evaluate(
        item: TextOverlayItem,
        timeMs: Long,
        canvasHeightPx: Int
    ): AnimatedOverlayFrame? {
        if (timeMs < item.startMs || timeMs > item.endMs) return null
        val duration = (item.endMs - item.startMs).coerceAtLeast(100L)
        val animDur = item.animationDurationMs.coerceIn(100L, duration / 2L)
        val elapsed = timeMs - item.startMs
        val remaining = item.endMs - timeMs

        var alpha = 1f
        var scale = 1f
        var translateY = 0f
        var charCount = item.text.length

        if (elapsed < animDur) {
            val t = (elapsed.toFloat() / animDur.toFloat()).coerceIn(0f, 1f)
            when (item.enterAnimation) {
                TextOverlayAnimation.NONE -> Unit
                TextOverlayAnimation.FADE -> alpha *= t
                TextOverlayAnimation.SLIDE_UP -> {
                    alpha *= t
                    translateY += (1f - t) * (canvasHeightPx * 0.08f)
                }
                TextOverlayAnimation.SLIDE_DOWN -> {
                    alpha *= t
                    translateY -= (1f - t) * (canvasHeightPx * 0.08f)
                }
                TextOverlayAnimation.ZOOM -> {
                    alpha *= t
                    scale *= (0.65f + 0.35f * t)
                }
                TextOverlayAnimation.TYPEWRITER -> {
                    charCount = ((item.text.length * t).roundToInt()).coerceIn(1, item.text.length.coerceAtLeast(1))
                }
            }
        }

        if (remaining < animDur) {
            val t = (remaining.toFloat() / animDur.toFloat()).coerceIn(0f, 1f)
            when (item.exitAnimation) {
                TextOverlayAnimation.NONE -> Unit
                TextOverlayAnimation.FADE, TextOverlayAnimation.TYPEWRITER -> alpha *= t
                TextOverlayAnimation.SLIDE_UP -> {
                    alpha *= t
                    translateY -= (1f - t) * (canvasHeightPx * 0.08f)
                }
                TextOverlayAnimation.SLIDE_DOWN -> {
                    alpha *= t
                    translateY += (1f - t) * (canvasHeightPx * 0.08f)
                }
                TextOverlayAnimation.ZOOM -> {
                    alpha *= t
                    scale *= (0.75f + 0.25f * t)
                }
            }
        }

        return AnimatedOverlayFrame(
            alpha = alpha.coerceIn(0f, 1f),
            scale = scale.coerceIn(0.3f, 2f),
            translateYPx = translateY,
            visibleCharCount = charCount
        )
    }
}

@OptIn(UnstableApi::class)
object StudioOverlayBuilder {

    fun buildOverlayEffectOrNull(
        context: Context,
        canvasWidth: Int,
        canvasHeight: Int,
        textOverlays: List<TextOverlayItem>,
        watermark: WatermarkConfig
    ): OverlayEffect? {
        val activeTexts = textOverlays.filter { it.text.isNotBlank() && it.endMs > it.startMs }
        val activeWatermark = watermark.enabled && (
            (watermark.kind == WatermarkKind.TEXT && watermark.text.isNotBlank()) ||
                (watermark.kind == WatermarkKind.IMAGE && !watermark.imageUri.isNullOrBlank())
            )
        if (activeTexts.isEmpty() && !activeWatermark) {
            return null
        }
        val watermarkUri = watermark.imageUri
        val watermarkBitmap = if (activeWatermark && watermark.kind == WatermarkKind.IMAGE && !watermarkUri.isNullOrBlank()) {
            loadScaledWatermarkBitmap(context, watermarkUri, (canvasWidth * 0.45f).roundToInt().coerceIn(120, 512))
        } else {
            null
        }
        val overlay = StudioCanvasOverlay(
            canvasWidth = canvasWidth.coerceIn(320, 1920),
            canvasHeight = canvasHeight.coerceIn(240, 1920),
            textOverlays = activeTexts,
            watermark = watermark,
            watermarkBitmap = watermarkBitmap
        )
        return OverlayEffect(listOf(overlay))
    }

    private fun loadScaledWatermarkBitmap(context: Context, uriStr: String, maxDim: Int): Bitmap? {
        return runCatching {
            val uri = Uri.parse(uriStr)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val raw = BitmapFactory.decodeStream(stream) ?: return@use null
                val maxSide = maxOf(raw.width, raw.height).coerceAtLeast(1)
                if (maxSide <= maxDim) {
                    raw
                } else {
                    val scale = maxDim.toFloat() / maxSide.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).roundToInt().coerceAtLeast(1),
                        (raw.height * scale).roundToInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled != raw) raw.recycle()
                    scaled
                }
            }
        }.getOrNull()
    }
}

@OptIn(UnstableApi::class)
private class StudioCanvasOverlay(
    private val canvasWidth: Int,
    private val canvasHeight: Int,
    private val textOverlays: List<TextOverlayItem>,
    private val watermark: WatermarkConfig,
    private val watermarkBitmap: Bitmap?
) : BitmapOverlay() {

    private val bitmap: Bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private var lastBucketTimeMs = Long.MIN_VALUE

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        // Quantize to ~30fps steps (33ms) so paused frames reuse the same bitmap without extra redraws
        val bucket = timeMs / 33L
        if (bucket == lastBucketTimeMs) return bitmap
        lastBucketTimeMs = bucket

        runCatching {
            canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            val scaleReference = minOf(canvasWidth, canvasHeight) / 720f

            for (item in textOverlays) {
                val frame = OverlayAnimationMath.evaluate(item, timeMs, canvasHeight) ?: continue
                if (frame.alpha <= 0.01f) continue
                drawTextOverlay(item, frame, scaleReference)
            }

            if (watermark.enabled) {
                val endMs = watermark.endMs
                val inStart = timeMs >= watermark.startMs
                val inEnd = endMs == null || timeMs <= endMs
                if (inStart && inEnd) {
                    drawWatermark(scaleReference)
                }
            }
        }
        return bitmap
    }

    private fun drawTextOverlay(
        item: TextOverlayItem,
        frame: OverlayAnimationMath.AnimatedOverlayFrame,
        scaleRef: Float
    ) {
        val displayStr = item.text.take(frame.visibleCharCount).ifEmpty { return }
        val textSizePx = (item.fontSizeSp * 1.45f * scaleRef).coerceIn(18f, 160f)
        val typeface = when (item.fontStyle) {
            TextFontStyle.SANS -> Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            TextFontStyle.BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            TextFontStyle.SERIF -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            TextFontStyle.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val maxLayoutWidth = (canvasWidth * 0.86f).roundToInt().coerceAtLeast(100)
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSizePx
            this.color = applyAlpha(item.textColorArgb.toInt(), frame.alpha)
            if (item.shadowEnabled) {
                setShadowLayer(
                    6f * scaleRef,
                    2f * scaleRef,
                    3f * scaleRef,
                    applyAlpha(item.shadowColorArgb.toInt(), frame.alpha)
                )
            }
        }

        val layout = StaticLayout.Builder
            .obtain(displayStr, 0, displayStr.length, fillPaint, maxLayoutWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(
                if (item.isRtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.LTR
            )
            .build()

        var maxLineW = 0f
        for (line in 0 until layout.lineCount) {
            maxLineW = maxOf(maxLineW, layout.getLineWidth(line))
        }
        val boxW = (maxLineW + 32f * scaleRef).coerceAtMost(maxLayoutWidth.toFloat())
        val boxH = layout.height.toFloat()
        val cx = item.positionX.coerceIn(0.08f, 0.92f) * canvasWidth
        val cy = item.positionY.coerceIn(0.08f, 0.92f) * canvasHeight + frame.translateYPx

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(frame.scale, frame.scale)

        if (item.backgroundAlpha > 0.02f) {
            val padH = 14f * scaleRef
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = applyAlpha(item.backgroundColorArgb.toInt(), item.backgroundAlpha * frame.alpha)
            }
            val rect = RectF(-boxW / 2f, -boxH / 2f - padH, boxW / 2f, boxH / 2f + padH)
            canvas.drawRoundRect(rect, 18f * scaleRef, 18f * scaleRef, bgPaint)
        }

        canvas.translate(-maxLayoutWidth / 2f, -boxH / 2f)

        if (item.strokeWidthDp > 0.2f) {
            val strokePaint = TextPaint(fillPaint).apply {
                style = Paint.Style.STROKE
                strokeWidth = item.strokeWidthDp * 1.4f * scaleRef
                strokeJoin = Paint.Join.ROUND
                color = applyAlpha(item.strokeColorArgb.toInt(), frame.alpha)
                clearShadowLayer()
            }
            val strokeLayout = StaticLayout.Builder
                .obtain(displayStr, 0, displayStr.length, strokePaint, maxLayoutWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(
                    if (item.isRtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.LTR
                )
                .build()
            strokeLayout.draw(canvas)
        }

        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawWatermark(scaleRef: Float) {
        val cx = watermark.positionX.coerceIn(0.08f, 0.92f) * canvasWidth
        val cy = watermark.positionY.coerceIn(0.08f, 0.92f) * canvasHeight
        val alphaInt = (watermark.opacity.coerceIn(0.05f, 1f) * 255f).roundToInt()

        when (watermark.kind) {
            WatermarkKind.TEXT -> {
                val wmText = watermark.text.takeIf { it.isNotBlank() } ?: return
                val wmPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alphaInt, 255, 255, 255)
                    textSize = (canvasWidth * watermark.scaleFraction.coerceIn(0.06f, 0.45f) * 0.28f).coerceIn(18f, 96f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    setShadowLayer(4f * scaleRef, 1.5f * scaleRef, 1.5f * scaleRef, Color.argb((alphaInt * 0.8f).roundToInt(), 0, 0, 0))
                }
                val layoutW = (canvasWidth * 0.55f).roundToInt().coerceAtLeast(80)
                val layout = StaticLayout.Builder
                    .obtain(wmText, 0, wmText.length, wmPaint, layoutW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                    .build()
                canvas.save()
                canvas.translate(cx - layoutW / 2f, cy - layout.height / 2f)
                layout.draw(canvas)
                canvas.restore()
            }
            WatermarkKind.IMAGE -> {
                val bmp = watermarkBitmap?.takeUnless { it.isRecycled } ?: return
                val targetW = (canvasWidth * watermark.scaleFraction.coerceIn(0.06f, 0.5f))
                val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1).toFloat()
                val targetH = targetW * aspect
                val dst = RectF(cx - targetW / 2f, cy - targetH / 2f, cx + targetW / 2f, cy + targetH / 2f)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = alphaInt
                }
                canvas.drawBitmap(bmp, null, dst, imgPaint)
            }
        }
    }

    private fun applyAlpha(argb: Int, alphaMultiplier: Float): Int {
        val baseA = Color.alpha(argb)
        val outA = (baseA * alphaMultiplier.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(outA, Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}
