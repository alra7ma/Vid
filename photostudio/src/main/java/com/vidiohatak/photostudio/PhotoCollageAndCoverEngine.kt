package com.vidiohatak.photostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PhotoCollageLayout
import kotlin.math.max
import kotlin.math.roundToInt

data class CollageCellRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

object PhotoCollageAndCoverEngine {

    fun computeCollageCells(
        layout: PhotoCollageLayout,
        canvasW: Int,
        canvasH: Int,
        gapPx: Float
    ): List<CollageCellRect> {
        val w = canvasW.toFloat()
        val h = canvasH.toFloat()
        val g = gapPx.coerceAtLeast(0f)
        return when (layout) {
            PhotoCollageLayout.TWO_HORIZONTAL -> {
                val cellW = (w - g * 3f) / 2f
                listOf(
                    CollageCellRect(g, g, g + cellW, h - g),
                    CollageCellRect(g * 2f + cellW, g, w - g, h - g)
                )
            }
            PhotoCollageLayout.TWO_VERTICAL -> {
                val cellH = (h - g * 3f) / 2f
                listOf(
                    CollageCellRect(g, g, w - g, g + cellH),
                    CollageCellRect(g, g * 2f + cellH, w - g, h - g)
                )
            }
            PhotoCollageLayout.THREE_FEATURED -> {
                val topH = (h - g * 3f) * 0.56f
                val botTop = g * 2f + topH
                val halfW = (w - g * 3f) / 2f
                listOf(
                    CollageCellRect(g, g, w - g, g + topH),
                    CollageCellRect(g, botTop, g + halfW, h - g),
                    CollageCellRect(g * 2f + halfW, botTop, w - g, h - g)
                )
            }
            PhotoCollageLayout.FOUR_GRID -> {
                val cellW = (w - g * 3f) / 2f
                val cellH = (h - g * 3f) / 2f
                listOf(
                    CollageCellRect(g, g, g + cellW, g + cellH),
                    CollageCellRect(g * 2f + cellW, g, w - g, g + cellH),
                    CollageCellRect(g, g * 2f + cellH, g + cellW, h - g),
                    CollageCellRect(g * 2f + cellW, g * 2f + cellH, w - g, h - g)
                )
            }
            PhotoCollageLayout.SIX_GRID -> {
                val cellW = (w - g * 4f) / 3f
                val cellH = (h - g * 3f) / 2f
                val list = mutableListOf<CollageCellRect>()
                for (row in 0..1) {
                    val top = g + row * (cellH + g)
                    for (col in 0..2) {
                        val left = g + col * (cellW + g)
                        list.add(CollageCellRect(left, top, left + cellW, top + cellH))
                    }
                }
                list
            }
        }
    }

    fun renderCollage(
        photos: List<Bitmap>,
        layout: PhotoCollageLayout,
        outputSize: Int = 1440,
        gapDp: Float = 14f,
        cornerRadiusDp: Float = 18f,
        backgroundColorArgb: Int = 0xFF0E1726.toInt()
    ): Bitmap {
        val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColorArgb)

        val cells = computeCollageCells(layout, outputSize, outputSize, gapDp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        cells.forEachIndexed { idx, cell ->
            val bmp = photos.getOrNull(idx % photos.size.coerceAtLeast(1)) ?: return@forEachIndexed
            val rect = RectF(cell.left, cell.top, cell.right, cell.bottom)
            val path = Path().apply { addRoundRect(rect, cornerRadiusDp, cornerRadiusDp, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(path)
            drawCenterCroppedBitmap(canvas, bmp, rect, paint)
            canvas.restore()
        }
        return out
    }

    fun renderVideoCover(
        backdrop: Bitmap?,
        headline: String,
        badgeText: String,
        aspectMode: PhotoAspectMode = PhotoAspectMode.COVER_16_9,
        accentColorArgb: Int = 0xFF00C2FF.toInt(),
        bgFallbackArgb: Int = 0xFF0B132B.toInt()
    ): Bitmap {
        val (w, h) = when (aspectMode) {
            PhotoAspectMode.REEL_9_16 -> 1080 to 1920
            PhotoAspectMode.SQUARE_1_1 -> 1080 to 1080
            PhotoAspectMode.PORTRAIT_4_5 -> 1080 to 1350
            else -> 1280 to 720
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (backdrop != null) {
            drawCenterCroppedBitmap(canvas, backdrop, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            val scrim = Paint().apply {
                shader = android.graphics.LinearGradient(
                    0f, h * 0.25f, 0f, h.toFloat(),
                    Color.argb(40, 0, 0, 0),
                    Color.argb(220, 6, 10, 20),
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), scrim)
        } else {
            canvas.drawColor(bgFallbackArgb)
        }

        // Accent border strip
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            color = accentColorArgb
        }
        canvas.drawRoundRect(RectF(20f, 20f, w - 20f, h - 20f), 28f, 28f, borderPaint)

        // Optional badge pill
        if (badgeText.isNotBlank()) {
            val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = (minOf(w, h) * 0.044f).coerceIn(26f, 52f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bw = badgePaint.measureText(badgeText) + 48f
            val bh = badgePaint.textSize * 1.65f
            val bx = (w - bw) / 2f
            val by = h * 0.56f
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorArgb }
            canvas.drawRoundRect(RectF(bx, by, bx + bw, by + bh), 22f, 22f, pillPaint)
            canvas.drawText(badgeText, bx + 24f, by + bh * 0.68f, badgePaint)
        }

        if (headline.isNotBlank()) {
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (minOf(w, h) * 0.088f).coerceIn(42f, 98f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(10f, 2f, 4f, Color.argb(210, 0, 0, 0))
            }
            val maxW = (w * 0.86f).roundToInt()
            val layout = StaticLayout.Builder
                .obtain(headline, 0, headline.length, titlePaint, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                .build()
            canvas.save()
            canvas.translate(w * 0.07f, h * 0.68f)
            layout.draw(canvas)
            canvas.restore()
        }
        return out
    }

    private fun drawCenterCroppedBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
        val srcRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
        val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRect = if (srcRatio > dstRatio) {
            val keepW = (bmp.height * dstRatio).roundToInt().coerceIn(1, bmp.width)
            val left = (bmp.width - keepW) / 2
            android.graphics.Rect(left, 0, left + keepW, bmp.height)
        } else {
            val keepH = (bmp.width / dstRatio).roundToInt().coerceIn(1, bmp.height)
            val top = (bmp.height - keepH) / 2
            android.graphics.Rect(0, top, bmp.width, top + keepH)
        }
        canvas.drawBitmap(bmp, srcRect, dst, paint)
    }
}
