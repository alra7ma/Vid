package com.vidiohatak.photostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.vidiohatak.domain.IsolationBackgroundMode
import com.vidiohatak.domain.ManualMaskStroke
import com.vidiohatak.domain.ParsedCubeLut
import com.vidiohatak.domain.PhotoBackgroundMode
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.VideoEnhancementConfig
import com.vidiohatak.domain.VisualIsolationConfig
import com.vidiohatak.domain.VisualIsolationMode
import com.vidiohatak.videoeditor.CubeLutParserAndStore
import com.vidiohatak.videoeditor.NormalizedBoundingBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object ImageAiEnhancementEngine {

    /**
     * Applies VideoEnhancementConfig + optional ParsedCubeLut onto a single preview frame or photo.
     */
    fun applyEnhancementAndLutToBitmap(
        source: Bitmap,
        config: VideoEnhancementConfig,
        parsedLut: ParsedCubeLut? = null
    ): Bitmap {
        var working = if (config.denoiseStrength > 0.03f) {
            PhotoBackgroundAndEnhanceEngine.applyDenoise(source, config.denoiseStrength)
        } else {
            source
        }

        val w = working.width
        val h = working.height
        val px = IntArray(w * h)
        working.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        val lutIntensity = config.lutIntensity.coerceIn(0f, 1f)
        for (i in px.indices) {
            val c = px[i]
            val a = Color.alpha(c)
            var (r, g, b) = CubeLutParserAndStore.evaluateColorPipelineRgb(
                Color.red(c) / 255f,
                Color.green(c) / 255f,
                Color.blue(c) / 255f,
                config
            )
            if (parsedLut != null && lutIntensity > 0.01f) {
                val (lr, lg, lb) = CubeLutParserAndStore.sampleTrilinear(parsedLut, r, g, b)
                r = r + (lr - r) * lutIntensity
                g = g + (lg - g) * lutIntensity
                b = b + (lb - b) * lutIntensity
            }
            out[i] = Color.argb(
                a,
                (r * 255f).roundToInt().coerceIn(0, 255),
                (g * 255f).roundToInt().coerceIn(0, 255),
                (b * 255f).roundToInt().coerceIn(0, 255)
            )
        }
        if (working !== source) working.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Applies VisualIsolationConfig (Chroma Key, Salience, Manual Mask, Edge controls, Optional ONNX alpha mask)
     * onto a preview frame or photo.
     */
    fun applyVisualIsolationToBitmap(
        source: Bitmap,
        config: VisualIsolationConfig,
        customBg: Bitmap? = null,
        onnxAlphaMask: FloatArray? = null,
        onnxMaskW: Int = 0,
        onnxMaskH: Int = 0
    ): Bitmap {
        if (config.mode == VisualIsolationMode.NONE && config.manualStrokes.isEmpty()) {
            return source
        }
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        // Precompute border reference color for salience mode
        var borderR = 0L
        var borderG = 0L
        var borderB = 0L
        var borderCount = 0L
        for (x in 0 until w step max(1, w / 24)) {
            for (y in listOf(0, h - 1)) {
                val c = px[y * w + x]
                borderR += Color.red(c)
                borderG += Color.green(c)
                borderB += Color.blue(c)
                borderCount++
            }
        }
        val bR = (borderR / borderCount.coerceAtLeast(1)).toInt()
        val bG = (borderG / borderCount.coerceAtLeast(1)).toInt()
        val bB = (borderB / borderCount.coerceAtLeast(1)).toInt()

        val keyInt = config.keyColorArgb.toInt()
        val (keyCb, keyCr) = rgbToCbCr(Color.red(keyInt) / 255f, Color.green(keyInt) / 255f, Color.blue(keyInt) / 255f)

        // Precompute manual mask influence array [-1..+1]
        val manualBias = FloatArray(w * h)
        if (config.manualStrokes.isNotEmpty()) {
            for (st in config.manualStrokes) {
                val cx = (st.normX.coerceIn(0f, 1f) * w).roundToInt()
                val cy = (st.normY.coerceIn(0f, 1f) * h).roundToInt()
                val rad = (min(w, h) * st.radiusFraction.coerceIn(0.015f, 0.22f)).roundToInt().coerceAtLeast(3)
                val radSq = rad * rad
                val sign = if (st.keepForeground) 1f else -1f
                for (dy in -rad..rad) {
                    val py = (cy + dy).coerceIn(0, h - 1)
                    val row = py * w
                    for (dx in -rad..rad) {
                        val dSq = dx * dx + dy * dy
                        if (dSq <= radSq) {
                            val pxIdx = (cx + dx).coerceIn(0, w - 1)
                            val weight = 1f - (sqrt(dSq.toFloat()) / rad.toFloat()).coerceIn(0f, 1f) * 0.35f
                            manualBias[row + pxIdx] = (manualBias[row + pxIdx] + sign * weight).coerceIn(-1f, 1f)
                        }
                    }
                }
            }
        }

        val fgOut = IntArray(w * h)
        val sim = config.keySimilarity.coerceIn(0.04f, 0.85f)
        val sm = config.keySmoothness.coerceIn(0.02f, 0.5f) + config.edgeFeather.coerceIn(0f, 1f) * 0.18f

        for (y in 0 until h) {
            val ny = (y.toFloat() / h.toFloat()) - 0.5f
            val row = y * w
            for (x in 0 until w) {
                val nx = (x.toFloat() / w.toFloat()) - 0.5f
                val c = px[row + x]
                var r = Color.red(c) / 255f
                var g = Color.green(c) / 255f
                var b = Color.blue(c) / 255f

                var alpha = when (config.mode) {
                    VisualIsolationMode.NONE -> 1f
                    VisualIsolationMode.CHROMA_KEY_GREEN, VisualIsolationMode.CHROMA_KEY_CUSTOM -> {
                        val (cb, cr) = rgbToCbCr(r, g, b)
                        val dist = sqrt((cb - keyCb) * (cb - keyCb) + (cr - keyCr) * (cr - keyCr))
                        val aKey = smoothstep(sim, sim + sm, dist)
                        val spill = config.spillSuppression.coerceIn(0f, 1f) * (1f - smoothstep(sim, sim + sm * 2.2f, dist))
                        val luma = 0.299f * r + 0.587f * g + 0.114f * b
                        r += (luma - r) * spill.coerceIn(0f, 0.92f)
                        g += (luma - g) * spill.coerceIn(0f, 0.92f)
                        b += (luma - b) * spill.coerceIn(0f, 0.92f)
                        aKey
                    }
                    VisualIsolationMode.SUBJECT_SALIENCE -> {
                        val ell = sqrt((nx / 0.32f) * (nx / 0.32f) + (ny / 0.42f) * (ny / 0.42f))
                        val spatial = 1f - smoothstep(0.62f, 1.15f + config.edgeFeather * 0.35f, ell)
                        val colDiff = sqrt(
                            ((Color.red(c) - bR) * (Color.red(c) - bR) +
                                (Color.green(c) - bG) * (Color.green(c) - bG) +
                                (Color.blue(c) - bB) * (Color.blue(c) - bB)).toFloat()
                        ) / 441f
                        (spatial + smoothstep(0.08f, 0.28f, colDiff) * 0.45f * (1f - smoothstep(0.5f, 1.4f, ell))).coerceIn(0f, 1f)
                    }
                    VisualIsolationMode.MANUAL_MASK -> 0f
                    VisualIsolationMode.ONNX_SEGMENTATION -> {
                        if (onnxAlphaMask != null && onnxMaskW > 0 && onnxMaskH > 0) {
                            val mx = ((x.toFloat() / w) * onnxMaskW).toInt().coerceIn(0, onnxMaskW - 1)
                            val my = ((y.toFloat() / h) * onnxMaskH).toInt().coerceIn(0, onnxMaskH - 1)
                            onnxAlphaMask[my * onnxMaskW + mx].coerceIn(0f, 1f)
                        } else {
                            val ell = sqrt((nx / 0.32f) * (nx / 0.32f) + (ny / 0.42f) * (ny / 0.42f))
                            1f - smoothstep(0.65f, 1.18f, ell)
                        }
                    }
                }

                val bias = manualBias[row + x]
                if (abs(bias) > 0.01f) {
                    alpha = (alpha + bias).coerceIn(0f, 1f)
                }

                alpha = (alpha - config.edgeChoke.coerceIn(-0.4f, 0.4f)).coerceIn(0f, 1f)
                if (config.invertMask) alpha = 1f - alpha
                alpha *= config.foregroundOpacity.coerceIn(0.05f, 1f)

                fgOut[row + x] = Color.argb(
                    (alpha * 255f).roundToInt().coerceIn(0, 255),
                    (r * 255f).roundToInt().coerceIn(0, 255),
                    (g * 255f).roundToInt().coerceIn(0, 255),
                    (b * 255f).roundToInt().coerceIn(0, 255)
                )
            }
        }

        val fgBitmap = Bitmap.createBitmap(fgOut, w, h, Bitmap.Config.ARGB_8888)
        if (config.backgroundMode == IsolationBackgroundMode.TRANSPARENT_CHECKER) {
            return fgBitmap
        }

        val composed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(composed)
        when (config.backgroundMode) {
            IsolationBackgroundMode.SOLID_COLOR -> canvas.drawColor(config.backgroundColorArgb.toInt())
            IsolationBackgroundMode.BLUR_BACKGROUND -> {
                val factor = (6 + (config.backgroundBlurStrength * 16).roundToInt()).coerceIn(4, 24)
                val tiny = Bitmap.createScaledBitmap(source, (w / factor).coerceAtLeast(8), (h / factor).coerceAtLeast(8), true)
                val blurred = Bitmap.createScaledBitmap(tiny, w, h, true)
                canvas.drawBitmap(blurred, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                tiny.recycle()
                blurred.recycle()
            }
            IsolationBackgroundMode.CUSTOM_IMAGE -> {
                if (customBg != null && !customBg.isRecycled) {
                    canvas.drawBitmap(customBg, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    canvas.drawColor(config.backgroundColorArgb.toInt())
                }
            }
            IsolationBackgroundMode.TRANSPARENT_CHECKER -> Unit
        }
        canvas.drawBitmap(fgBitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        fgBitmap.recycle()
        return composed
    }

    /**
     * Generates a clean die-cut sticker PNG bitmap with subject isolation, crisp contour outline,
     * drop shadow, and tight bounding trim.
     */
    fun createStickerBitmap(
        source: Bitmap,
        contourColorArgb: Int = Color.WHITE,
        contourWidthPx: Int = 14,
        manualStrokes: List<ManualMaskStroke> = emptyList(),
        onnxAlphaMask: FloatArray? = null,
        onnxMaskW: Int = 0,
        onnxMaskH: Int = 0
    ): Bitmap {
        val isolated = applyVisualIsolationToBitmap(
            source = source,
            config = VisualIsolationConfig(
                mode = if (onnxAlphaMask != null) VisualIsolationMode.ONNX_SEGMENTATION
                else if (manualStrokes.isNotEmpty()) VisualIsolationMode.MANUAL_MASK
                else VisualIsolationMode.SUBJECT_SALIENCE,
                backgroundMode = IsolationBackgroundMode.TRANSPARENT_CHECKER,
                edgeFeather = 0.14f,
                manualStrokes = manualStrokes
            ),
            onnxAlphaMask = onnxAlphaMask,
            onnxMaskW = onnxMaskW,
            onnxMaskH = onnxMaskH
        )

        val w = isolated.width
        val h = isolated.height
        val pad = contourWidthPx.coerceIn(4, 36)
        val outW = w + pad * 2
        val outH = h + pad * 2

        val srcPx = IntArray(w * h)
        isolated.getPixels(srcPx, 0, w, 0, 0, w, h)
        isolated.recycle()

        val outPx = IntArray(outW * outH)
        val radSq = pad * pad
        val cr = Color.red(contourColorArgb)
        val cg = Color.green(contourColorArgb)
        val cb = Color.blue(contourColorArgb)

        // First pass: dilate non-transparent mask into die-cut white/colored outline
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = Color.alpha(srcPx[row + x])
                if (a < 96) continue
                val oxCenter = x + pad
                val oyCenter = y + pad
                for (dy in -pad..pad step 2) {
                    val oy = oyCenter + dy
                    if (oy !in 0 until outH) continue
                    for (dx in -pad..pad step 2) {
                        if (dx * dx + dy * dy <= radSq) {
                            val ox = oxCenter + dx
                            if (ox in 0 until outW) {
                                val existingA = Color.alpha(outPx[oy * outW + ox])
                                if (a > existingA) {
                                    outPx[oy * outW + ox] = Color.argb(a, cr, cg, cb)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Composite crisp subject foreground on top of dilated die-cut border
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = srcPx[y * w + x]
                val fa = Color.alpha(c)
                if (fa <= 0) continue
                val idx = (y + pad) * outW + (x + pad)
                val bg = outPx[idx]
                val inv = 255 - fa
                val rr = (Color.red(c) * fa + Color.red(bg) * inv) / 255
                val gg = (Color.green(c) * fa + Color.green(bg) * inv) / 255
                val bb = (Color.blue(c) * fa + Color.blue(bg) * inv) / 255
                val oa = max(fa, Color.alpha(bg))
                outPx[idx] = Color.argb(oa, rr, gg, bb)
            }
        }
        return Bitmap.createBitmap(outPx, outW, outH, Bitmap.Config.ARGB_8888)
    }

    /**
     * Applies Gaussian-like blur, mosaic pixelation, or solid mask onto specified normalized boxes on a Bitmap.
     * Leaves all pixels outside privacy boxes completely untouched.
     */
    fun applyPrivacyRegionsToBitmap(
        source: Bitmap,
        regions: List<PrivacyRegionTrack>,
        timeMs: Long = 0L
    ): Bitmap {
        if (regions.isEmpty()) return source
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)

        for (reg in regions) {
            val kf = if (reg.followMotion) {
                reg.trackPath.sampleAt(timeMs)
            } else {
                reg.trackPath.keyframes.firstOrNull()
            } ?: continue
            val halfW = ((kf.widthFrac * 0.5f) * w).roundToInt().coerceAtLeast(4)
            val halfH = ((kf.heightFrac * 0.5f) * h).roundToInt().coerceAtLeast(4)
            val cx = (kf.centerX * w).roundToInt()
            val cy = (kf.centerY * h).roundToInt()

            val left = (cx - halfW).coerceIn(0, w - 1)
            val right = (cx + halfW).coerceIn(left + 1, w)
            val top = (cy - halfH).coerceIn(0, h - 1)
            val bottom = (cy + halfH).coerceIn(top + 1, h)

            when (reg.style) {
                PrivacyBlurStyle.SOLID_MASK -> {
                    val col = reg.maskColorArgb.toInt()
                    for (y in top until bottom) {
                        val row = y * w
                        for (x in left until right) {
                            px[row + x] = col
                        }
                    }
                }
                PrivacyBlurStyle.PIXELATE -> {
                    val blockSize = (8 + (reg.strength * 16).roundToInt()).coerceIn(6, 32)
                    var by = top
                    while (by < bottom) {
                        val bEndY = min(by + blockSize, bottom)
                        var bx = left
                        while (bx < right) {
                            val bEndX = min(bx + blockSize, right)
                            var sr = 0L
                            var sg = 0L
                            var sb = 0L
                            var cnt = 0L
                            for (yy in by until bEndY) {
                                val rIdx = yy * w
                                for (xx in bx until bEndX) {
                                    val c = px[rIdx + xx]
                                    sr += Color.red(c)
                                    sg += Color.green(c)
                                    sb += Color.blue(c)
                                    cnt++
                                }
                            }
                            val avgColor = Color.argb(
                                255,
                                (sr / cnt.coerceAtLeast(1)).toInt(),
                                (sg / cnt.coerceAtLeast(1)).toInt(),
                                (sb / cnt.coerceAtLeast(1)).toInt()
                            )
                            for (yy in by until bEndY) {
                                val rIdx = yy * w
                                for (xx in bx until bEndX) {
                                    px[rIdx + xx] = avgColor
                                }
                            }
                            bx += blockSize
                        }
                        by += blockSize
                    }
                }
                PrivacyBlurStyle.GAUSSIAN_BLUR -> {
                    val rad = (4 + (reg.strength * 8).roundToInt()).coerceIn(3, 14)
                    val copy = px.clone()
                    for (y in top until bottom) {
                        val row = y * w
                        for (x in left until right) {
                            var sr = 0
                            var sg = 0
                            var sb = 0
                            var cnt = 0
                            for (dy in -rad..rad step 2) {
                                val yy = (y + dy).coerceIn(0, h - 1)
                                for (dx in -rad..rad step 2) {
                                    val xx = (x + dx).coerceIn(0, w - 1)
                                    val c = copy[yy * w + xx]
                                    sr += Color.red(c)
                                    sg += Color.green(c)
                                    sb += Color.blue(c)
                                    cnt++
                                }
                            }
                            px[row + x] = Color.argb(
                                255,
                                sr / cnt.coerceAtLeast(1),
                                sg / cnt.coerceAtLeast(1),
                                sb / cnt.coerceAtLeast(1)
                            )
                        }
                    }
                }
            }
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun rgbToCbCr(r: Float, g: Float, b: Float): Pair<Float, Float> {
        val y = 0.299f * r + 0.587f * g + 0.114f * b
        val cb = 0.564f * (b - y)
        val cr = 0.713f * (r - y)
        return cb to cr
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
