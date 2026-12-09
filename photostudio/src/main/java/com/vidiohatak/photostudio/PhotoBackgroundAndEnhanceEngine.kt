package com.vidiohatak.photostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.vidiohatak.domain.PhotoBackgroundMode
import com.vidiohatak.domain.PhotoHealStroke
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object PhotoBackgroundAndEnhanceEngine {

    /**
     * Edge-aware fast bilateral spatial denoise reducing sensor noise while preserving detail edges.
     */
    fun applyDenoise(source: Bitmap, strength: Float): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.02f) return source

        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val outPixels = IntArray(w * h)
        val sigmaColor = 18f + s * 42f
        val invTwoSigmaSq = 1f / (2f * sigmaColor * sigmaColor)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val center = srcPixels[y * w + x]
                val a = Color.alpha(center)
                val cr = Color.red(center)
                val cg = Color.green(center)
                val cb = Color.blue(center)

                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var sumW = 0f

                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val p = srcPixels[ny * w + nx]
                        val pr = Color.red(p)
                        val pg = Color.green(p)
                        val pb = Color.blue(p)
                        val distSq = ((cr - pr) * (cr - pr) + (cg - pg) * (cg - pg) + (cb - pb) * (cb - pb)).toFloat()
                        val spatialW = if (dx == 0 && dy == 0) 1.0f else 0.72f
                        val weight = spatialW * exp(-distSq * invTwoSigmaSq)
                        sumR += pr * weight
                        sumG += pg * weight
                        sumB += pb * weight
                        sumW += weight
                    }
                }
                val nr = (sumR / sumW).roundToInt().coerceIn(0, 255)
                val ng = (sumG / sumW).roundToInt().coerceIn(0, 255)
                val nb = (sumB / sumW).roundToInt().coerceIn(0, 255)
                outPixels[y * w + x] = Color.argb(
                    a,
                    (cr + (nr - cr) * s).roundToInt().coerceIn(0, 255),
                    (cg + (ng - cg) * s).roundToInt().coerceIn(0, 255),
                    (cb + (nb - cb) * s).roundToInt().coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Auto-contrast + mild unsharp clarity restoration for faded or old photos.
     */
    fun restoreOldPhoto(source: Bitmap): Bitmap {
        val smoothed = applyDenoise(source, 0.42f)
        val w = smoothed.width
        val h = smoothed.height
        val pixels = IntArray(w * h)
        smoothed.getPixels(pixels, 0, w, 0, 0, w, h)

        var minLum = 255
        var maxLum = 0
        for (i in pixels.indices step 2) {
            val c = pixels[i]
            val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum
        }
        val span = (maxLum - minLum).coerceAtLeast(32)
        val scale = 235f / span.toFloat()

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = Color.alpha(c)
            val r = (((Color.red(c) - minLum) * scale) + 10f).roundToInt().coerceIn(0, 255)
            val g = (((Color.green(c) - minLum) * scale) + 10f).roundToInt().coerceIn(0, 255)
            val b = (((Color.blue(c) - minLum) * scale) + 10f).roundToInt().coerceIn(0, 255)
            pixels[i] = Color.argb(a, r, g, b)
        }
        if (smoothed != source) smoothed.recycle()
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Detail-preserving 2x upscaler (filtered bilinear enlargement + unsharp edge clarity).
     */
    fun upscaleWithClarity(source: Bitmap, factor: Int): Bitmap {
        val safeFactor = factor.coerceIn(1, 2)
        if (safeFactor <= 1) return source
        val targetW = (source.width * safeFactor).coerceAtMost(3840)
        val targetH = (source.height * safeFactor).coerceAtMost(3840)
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        val w = scaled.width
        val h = scaled.height
        val src = IntArray(w * h)
        scaled.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        for (y in 0 until h) {
            val yPrev = (y - 1).coerceAtLeast(0)
            val yNext = (y + 1).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val xPrev = (x - 1).coerceAtLeast(0)
                val xNext = (x + 1).coerceAtMost(w - 1)
                val c = src[y * w + x]
                val n1 = src[yPrev * w + x]
                val n2 = src[yNext * w + x]
                val n3 = src[y * w + xPrev]
                val n4 = src[y * w + xNext]

                val avgR = (Color.red(n1) + Color.red(n2) + Color.red(n3) + Color.red(n4)) * 0.25f
                val avgG = (Color.green(n1) + Color.green(n2) + Color.green(n3) + Color.green(n4)) * 0.25f
                val avgB = (Color.blue(n1) + Color.blue(n2) + Color.blue(n3) + Color.blue(n4)) * 0.25f

                val r = (Color.red(c) + (Color.red(c) - avgR) * 0.45f).roundToInt().coerceIn(0, 255)
                val g = (Color.green(c) + (Color.green(c) - avgG) * 0.45f).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(c) + (Color.blue(c) - avgB) * 0.45f).roundToInt().coerceIn(0, 255)
                out[y * w + x] = Color.argb(Color.alpha(c), r, g, b)
            }
        }
        scaled.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Local patch-diffusion healing for removing unwanted spots/blemishes at user-tapped coordinates.
     */
    fun applyHealStrokes(source: Bitmap, strokes: List<PhotoHealStroke>): Bitmap {
        if (strokes.isEmpty()) return source
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        for (stroke in strokes) {
            val cx = (stroke.normX.coerceIn(0f, 1f) * w).roundToInt()
            val cy = (stroke.normY.coerceIn(0f, 1f) * h).roundToInt()
            val rad = (min(w, h) * stroke.radiusFraction.coerceIn(0.015f, 0.14f)).roundToInt().coerceAtLeast(4)
            val radSq = rad * rad

            for (dy in -rad..rad) {
                val py = (cy + dy).coerceIn(0, h - 1)
                for (dx in -rad..rad) {
                    val distSq = dx * dx + dy * dy
                    if (distSq > radSq) continue
                    val px = (cx + dx).coerceIn(0, w - 1)
                    val ringSampleX = (cx + (dx * 1.45f).roundToInt()).coerceIn(0, w - 1)
                    val ringSampleY = (cy + (dy * 1.45f).roundToInt()).coerceIn(0, h - 1)
                    val ringColor = pixels[ringSampleY * w + ringSampleX]
                    val oppX = (cx - (dx * 1.35f).roundToInt()).coerceIn(0, w - 1)
                    val oppY = (cy - (dy * 1.35f).roundToInt()).coerceIn(0, h - 1)
                    val oppColor = pixels[oppY * w + oppX]

                    val blend = 1f - (sqrt(distSq.toFloat()) / rad.toFloat()).coerceIn(0f, 1f)
                    val targetR = (Color.red(ringColor) * 0.65f + Color.red(oppColor) * 0.35f)
                    val targetG = (Color.green(ringColor) * 0.65f + Color.green(oppColor) * 0.35f)
                    val targetB = (Color.blue(ringColor) * 0.65f + Color.blue(oppColor) * 0.35f)

                    val orig = pixels[py * w + px]
                    pixels[py * w + px] = Color.argb(
                        Color.alpha(orig),
                        (Color.red(orig) + (targetR - Color.red(orig)) * blend).roundToInt().coerceIn(0, 255),
                        (Color.green(orig) + (targetG - Color.green(orig)) * blend).roundToInt().coerceIn(0, 255),
                        (Color.blue(orig) + (targetB - Color.blue(orig)) * blend).roundToInt().coerceIn(0, 255)
                    )
                }
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Edge-border salience background matting + replacement (transparent, solid color, blur, or custom bitmap).
     */
    fun applyBackgroundMode(
        foreground: Bitmap,
        mode: PhotoBackgroundMode,
        solidColorArgb: Int,
        customBackground: Bitmap?
    ): Bitmap {
        if (mode == PhotoBackgroundMode.ORIGINAL) return foreground

        val w = foreground.width
        val h = foreground.height
        val pixels = IntArray(w * h)
        foreground.getPixels(pixels, 0, w, 0, 0, w, h)

        // Sample average border color along top, left, and right edges
        var borderR = 0L
        var borderG = 0L
        var borderB = 0L
        var count = 0L
        for (x in 0 until w step max(1, w / 32)) {
            for (y in listOf(0, 1, h - 2, h - 1)) {
                val c = pixels[y.coerceIn(0, h - 1) * w + x]
                borderR += Color.red(c)
                borderG += Color.green(c)
                borderB += Color.blue(c)
                count++
            }
        }
        for (y in 0 until h step max(1, h / 32)) {
            for (x in listOf(0, 1, w - 2, w - 1)) {
                val c = pixels[y * w + x.coerceIn(0, w - 1)]
                borderR += Color.red(c)
                borderG += Color.green(c)
                borderB += Color.blue(c)
                count++
            }
        }
        val bgR = (borderR / count.coerceAtLeast(1)).toInt()
        val bgG = (borderG / count.coerceAtLeast(1)).toInt()
        val bgB = (borderB / count.coerceAtLeast(1)).toInt()

        val matted = IntArray(w * h)
        for (y in 0 until h) {
            val ny = (y.toFloat() / h.toFloat()) - 0.5f
            for (x in 0 until w) {
                val nx = (x.toFloat() / w.toFloat()) - 0.5f
                val radialBias = (1f - sqrt(nx * nx + ny * ny) * 1.15f).coerceIn(0f, 0.55f)
                val c = pixels[y * w + x]
                val dr = Color.red(c) - bgR
                val dg = Color.green(c) - bgG
                val db = Color.blue(c) - bgB
                val colorDist = sqrt((dr * dr + dg * dg + db * db).toFloat()) / 441f
                val alphaFactor = ((colorDist + radialBias * 0.48f - 0.16f) / 0.24f).coerceIn(0f, 1f)
                val outAlpha = (Color.alpha(c) * alphaFactor).roundToInt().coerceIn(0, 255)
                matted[y * w + x] = Color.argb(outAlpha, Color.red(c), Color.green(c), Color.blue(c))
            }
        }
        val fgBitmap = Bitmap.createBitmap(matted, w, h, Bitmap.Config.ARGB_8888)
        if (mode == PhotoBackgroundMode.REMOVE_TRANSPARENT) {
            return fgBitmap
        }

        val composed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composed)
        when (mode) {
            PhotoBackgroundMode.SOLID_COLOR -> {
                canvas.drawColor(solidColorArgb)
            }
            PhotoBackgroundMode.BLUR_BG -> {
                val tiny = Bitmap.createScaledBitmap(foreground, (w / 14).coerceAtLeast(12), (h / 14).coerceAtLeast(12), true)
                val blurred = Bitmap.createScaledBitmap(tiny, w, h, true)
                canvas.drawBitmap(blurred, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                tiny.recycle()
                blurred.recycle()
            }
            PhotoBackgroundMode.CUSTOM_IMAGE -> {
                if (customBackground != null) {
                    canvas.drawBitmap(
                        customBackground,
                        null,
                        android.graphics.Rect(0, 0, w, h),
                        Paint(Paint.FILTER_BITMAP_FLAG)
                    )
                } else {
                    canvas.drawColor(solidColorArgb)
                }
            }
            else -> Unit
        }
        canvas.drawBitmap(fgBitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        fgBitmap.recycle()
        return composed
    }
}
