package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.ColorWheelAdjustment
import com.vidiohatak.domain.HdrDeviceStatus
import com.vidiohatak.domain.HdrProcessingMode
import com.vidiohatak.domain.VideoScopesSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object ColorMasterMath {

    fun buildCurveLut256(points: List<Float>): FloatArray {
        val pts = FloatArray(5) { idx -> points.getOrElse(idx) { idx * 0.25f }.coerceIn(0f, 1f) }
        val lut = FloatArray(256)
        for (i in 0 until 256) {
            val x = i / 255f
            val seg = (x * 4f).toInt().coerceIn(0, 3)
            val localT = (x * 4f - seg).coerceIn(0f, 1f)
            val p0 = pts[(seg - 1).coerceIn(0, 4)]
            val p1 = pts[seg]
            val p2 = pts[seg + 1]
            val p3 = pts[(seg + 2).coerceIn(0, 4)]
            // Catmull-Rom smooth spline clamped to [0, 1]
            val t2 = localT * localT
            val t3 = t2 * localT
            val y = 0.5f * (
                (2f * p1) +
                    (-p0 + p2) * localT +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t3
                )
            lut[i] = y.coerceIn(0f, 1f)
        }
        return lut
    }

    fun wheelToRgbOffset(wheel: ColorWheelAdjustment, scale: Float = 0.28f): Triple<Float, Float, Float> {
        val rad = Math.toRadians(wheel.hueAngleDeg.toDouble())
        val str = wheel.strength.coerceIn(0f, 1f) * scale
        // Hue wheel: 0° Red, 120° Green, 240° Blue
        val r = (cos(rad) * str + wheel.luminanceOffset).toFloat()
        val g = (cos(rad - 2.0 * PI / 3.0) * str + wheel.luminanceOffset).toFloat()
        val b = (cos(rad - 4.0 * PI / 3.0) * str + wheel.luminanceOffset).toFloat()
        return Triple(r, g, b)
    }

    fun sampleHueBand6(hueDeg: Float, bands: List<Float>): Float {
        if (bands.size < 6) return 0f
        val h = ((hueDeg % 360f) + 360f) % 360f
        val pos = h / 60f
        val i0 = pos.toInt().coerceIn(0, 5)
        val i1 = (i0 + 1) % 6
        val frac = pos - i0
        return bands[i0] + (bands[i1] - bands[i0]) * frac
    }

    fun acesToneMapChannel(x: Float): Float {
        val v = max(0f, x)
        val a = 2.51f
        val b = 0.03f
        val c = 2.43f
        val d = 0.59f
        val e = 0.14f
        return ((v * (a * v + b)) / (v * (c * v + d) + e)).coerceIn(0f, 1f)
    }

    fun buildCurveAndHueAtlasBitmap(config: ColorMasterConfig): Bitmap {
        val lumaLut = buildCurveLut256(config.lumaCurve)
        val redLut = buildCurveLut256(config.redCurve)
        val greenLut = buildCurveLut256(config.greenCurve)
        val blueLut = buildCurveLut256(config.blueCurve)

        val w = 256
        val h = 4
        val px = IntArray(w * h)
        for (x in 0 until w) {
            val l = (lumaLut[x] * 255f).roundToInt().coerceIn(0, 255)
            px[x] = Color.argb(255, l, l, l)

            val rr = (redLut[x] * 255f).roundToInt().coerceIn(0, 255)
            val gg = (greenLut[x] * 255f).roundToInt().coerceIn(0, 255)
            val bb = (blueLut[x] * 255f).roundToInt().coerceIn(0, 255)
            px[w + x] = Color.argb(255, rr, gg, bb)

            val hueDeg = (x / 255f) * 360f
            val hSat = ((sampleHueBand6(hueDeg, config.hueVsSaturation).coerceIn(-1f, 1f) * 0.5f + 0.5f) * 255f).roundToInt()
            val hHue = ((sampleHueBand6(hueDeg, config.hueVsHue).coerceIn(-1f, 1f) * 0.5f + 0.5f) * 255f).roundToInt()
            px[2 * w + x] = Color.argb(255, hSat, hSat, hSat)
            px[3 * w + x] = Color.argb(255, hHue, hHue, hHue)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun applyColorMasterToBitmap(
        source: Bitmap,
        config: ColorMasterConfig,
        applyToneMapping: Boolean = config.hdrMode == HdrProcessingMode.TONE_MAP_TO_SDR
    ): Bitmap {
        if (!config.isModified && !applyToneMapping) return source
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)

        val lumaLut = buildCurveLut256(config.lumaCurve)
        val redLut = buildCurveLut256(config.redCurve)
        val greenLut = buildCurveLut256(config.greenCurve)
        val blueLut = buildCurveLut256(config.blueCurve)

        val (shR, shG, shB) = wheelToRgbOffset(config.shadowsWheel)
        val (mdR, mdG, mdB) = wheelToRgbOffset(config.midtonesWheel)
        val (hiR, hiG, hiB) = wheelToRgbOffset(config.highlightsWheel)
        val expScale = 2f.pow(config.exposureEv.coerceIn(-2f, 2f))
        val hsv = FloatArray(3)

        for (i in px.indices) {
            val c = px[i]
            val a = Color.alpha(c)
            var r = (Color.red(c) / 255f) * expScale
            var g = (Color.green(c) / 255f) * expScale
            var b = (Color.blue(c) / 255f) * expScale

            if (applyToneMapping) {
                r = acesToneMapChannel(r)
                g = acesToneMapChannel(g)
                b = acesToneMapChannel(b)
            } else {
                r = r.coerceIn(0f, 1f)
                g = g.coerceIn(0f, 1f)
                b = b.coerceIn(0f, 1f)
            }

            // White balance
            r = (r + config.temperature * 0.14f - config.tint * 0.05f).coerceIn(0f, 1f)
            g = (g + config.tint * 0.10f).coerceIn(0f, 1f)
            b = (b - config.temperature * 0.14f - config.tint * 0.05f).coerceIn(0f, 1f)

            // Tonal regions + 3 Color Wheels
            val luma = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            val wShadow = (1f - luma).pow(2f)
            val wHi = luma.pow(2f)
            val wMid = (1f - abs(luma - 0.5f) * 2f).coerceIn(0f, 1f)

            r = (r + (config.shadows * 0.25f + shR) * wShadow + (config.midtones * 0.2f + mdR) * wMid + (config.highlights * 0.25f + hiR) * wHi).coerceIn(0f, 1f)
            g = (g + (config.shadows * 0.25f + shG) * wShadow + (config.midtones * 0.2f + mdG) * wMid + (config.highlights * 0.25f + hiG) * wHi).coerceIn(0f, 1f)
            b = (b + (config.shadows * 0.25f + shB) * wShadow + (config.midtones * 0.2f + mdB) * wMid + (config.highlights * 0.25f + hiB) * wHi).coerceIn(0f, 1f)

            // RGB Curves + Master Luma Curve
            r = lumaLut[(redLut[(r * 255f).roundToInt().coerceIn(0, 255)] * 255f).roundToInt().coerceIn(0, 255)]
            g = lumaLut[(greenLut[(g * 255f).roundToInt().coerceIn(0, 255)] * 255f).roundToInt().coerceIn(0, 255)]
            b = lumaLut[(blueLut[(b * 255f).roundToInt().coerceIn(0, 255)] * 255f).roundToInt().coerceIn(0, 255)]

            // Hue vs Hue & Hue vs Saturation
            if (config.hueVsHue.any { abs(it) > 0.01f } || config.hueVsSaturation.any { abs(it) > 0.01f }) {
                Color.RGBToHSV((r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt(), hsv)
                val hShift = sampleHueBand6(hsv[0], config.hueVsHue) * 45f
                val sShift = sampleHueBand6(hsv[0], config.hueVsSaturation) * 0.65f
                hsv[0] = ((hsv[0] + hShift) % 360f + 360f) % 360f
                hsv[1] = (hsv[1] + sShift * hsv[1]).coerceIn(0f, 1f)
                val rgb = Color.HSVToColor(a, hsv)
                r = Color.red(rgb) / 255f
                g = Color.green(rgb) / 255f
                b = Color.blue(rgb) / 255f
            }

            // Global Saturation & Vibrance
            val gray = 0.299f * r + 0.587f * g + 0.114f * b
            val satLevel = maxOf(r, g, b) - minOf(r, g, b)
            val effSat = (config.saturation + config.vibrance * (1f - satLevel)).coerceIn(0f, 2.5f)
            r = (gray + (r - gray) * effSat).coerceIn(0f, 1f)
            g = (gray + (g - gray) * effSat).coerceIn(0f, 1f)
            b = (gray + (b - gray) * effSat).coerceIn(0f, 1f)

            out[i] = Color.argb(
                a,
                (r * 255f).roundToInt().coerceIn(0, 255),
                (g * 255f).roundToInt().coerceIn(0, 255),
                (b * 255f).roundToInt().coerceIn(0, 255)
            )
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}

object VideoScopesAnalyzer {

    fun analyzeBitmap(bitmap: Bitmap): VideoScopesSnapshot {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val stepX = max(1, w / 96)
        val stepY = max(1, h / 72)

        val lHist = FloatArray(64)
        val rHist = FloatArray(64)
        val gHist = FloatArray(64)
        val bHist = FloatArray(64)

        val wfCols = 64
        val wfRows = 40
        val wf = FloatArray(wfCols * wfRows)

        val pCols = 24
        val pRows = 36
        val pR = FloatArray(pCols * pRows)
        val pG = FloatArray(pCols * pRows)
        val pB = FloatArray(pCols * pRows)

        val vSize = 48
        val vec = FloatArray(vSize * vSize)

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var samples = 0
        for (y in 0 until h step stepY) {
            val row = y * w
            for (x in 0 until w step stepX) {
                val c = pixels[row + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val luma = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)

                lHist[(luma * 63) / 255] += 1f
                rHist[(r * 63) / 255] += 1f
                gHist[(g * 63) / 255] += 1f
                bHist[(b * 63) / 255] += 1f

                val wfX = ((x.toFloat() / w) * wfCols).toInt().coerceIn(0, wfCols - 1)
                val wfY = (wfRows - 1) - ((luma * (wfRows - 1)) / 255)
                wf[wfY * wfCols + wfX] += 1f

                val pX = ((x.toFloat() / w) * pCols).toInt().coerceIn(0, pCols - 1)
                pR[((pRows - 1) - (r * (pRows - 1)) / 255) * pCols + pX] += 1f
                pG[((pRows - 1) - (g * (pRows - 1)) / 255) * pCols + pX] += 1f
                pB[((pRows - 1) - (b * (pRows - 1)) / 255) * pCols + pX] += 1f

                // Cb/Cr [-0.5..+0.5] mapped to Vectorscope grid
                val rf = r / 255f
                val gf = g / 255f
                val bf = b / 255f
                val yf = 0.299f * rf + 0.587f * gf + 0.114f * bf
                val cb = 0.564f * (bf - yf)
                val cr = 0.713f * (rf - yf)
                val vx = ((cb + 0.5f) * (vSize - 1)).roundToInt().coerceIn(0, vSize - 1)
                val vy = ((0.5f - cr) * (vSize - 1)).roundToInt().coerceIn(0, vSize - 1)
                vec[vy * vSize + vx] += 1f

                samples++
            }
        }

        fun normalizePeak(arr: FloatArray) {
            val peak = arr.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            for (i in arr.indices) arr[i] = (arr[i] / peak).coerceIn(0f, 1f)
        }
        normalizePeak(lHist)
        normalizePeak(rHist)
        normalizePeak(gHist)
        normalizePeak(bHist)
        normalizePeak(wf)
        normalizePeak(pR)
        normalizePeak(pG)
        normalizePeak(pB)
        normalizePeak(vec)

        return VideoScopesSnapshot(
            lumaHistogram = lHist,
            redHistogram = rHist,
            greenHistogram = gHist,
            blueHistogram = bHist,
            waveformCols = wfCols,
            waveformRows = wfRows,
            waveformDensity = wf,
            paradeCols = pCols,
            paradeRows = pRows,
            paradeR = pR,
            paradeG = pG,
            paradeB = pB,
            vectorSize = vSize,
            vectorscopeDensity = vec
        )
    }
}

object HdrCapabilitiesInspector {

    fun inspect(context: Context, videoUri: Uri?): HdrDeviceStatus {
        var sourceHdr = false
        var transferLabel = "SDR (BT.709)"
        if (videoUri != null) {
            val extractor = MediaExtractor()
            runCatching {
                extractor.setDataSource(context, videoUri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/")) {
                        val transfer = if (Build.VERSION.SDK_INT >= 24 && fmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                            fmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                        } else 0
                        if (transfer == MediaFormat.COLOR_TRANSFER_ST2084) {
                            sourceHdr = true
                            transferLabel = "HDR10 / PQ (ST.2084)"
                        } else if (transfer == MediaFormat.COLOR_TRANSFER_HLG) {
                            sourceHdr = true
                            transferLabel = "HDR HLG"
                        }
                        break
                    }
                }
            }
            runCatching { extractor.release() }
        }

        val displayHdr = runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                @Suppress("DEPRECATION")
                wm?.defaultDisplay?.isHdr ?: false
            } else false
        }.getOrDefault(false)

        val encoderHdr10 = runCatching {
            if (Build.VERSION.SDK_INT >= 24) {
                val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                codecs.any { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", true) } &&
                        runCatching {
                            info.getCapabilitiesForType("video/hevc").profileLevels.any {
                                it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                    it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                            }
                        }.getOrDefault(false)
                }
            } else false
        }.getOrDefault(false)

        return HdrDeviceStatus(
            sourceHasHdr = sourceHdr,
            sourceTransferLabel = transferLabel,
            displaySupportsHdr = displayHdr,
            deviceEncoderSupportsHdr10 = encoderHdr10
        )
    }
}

@OptIn(UnstableApi::class)
class ColorMasterGlEffect(
    private val config: ColorMasterConfig,
    private val applyToneMapping: Boolean
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return ColorMasterShaderProgram(useHdr, config, applyToneMapping)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !config.isModified && !applyToneMapping
    }
}

@OptIn(UnstableApi::class)
private class ColorMasterShaderProgram(
    useHdr: Boolean,
    private val config: ColorMasterConfig,
    private val applyToneMapping: Boolean
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var atlasTexId = 0

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        if (glProgram == null) {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        }
        if (atlasTexId == 0) {
            val bmp = ColorMasterMath.buildCurveAndHueAtlasBitmap(config)
            atlasTexId = uploadAtlas(bmp)
            bmp.recycle()
        }
        return Size(inputWidth.coerceAtLeast(1), inputHeight.coerceAtLeast(1))
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        val (shR, shG, shB) = ColorMasterMath.wheelToRgbOffset(config.shadowsWheel)
        val (mdR, mdG, mdB) = ColorMasterMath.wheelToRgbOffset(config.midtonesWheel)
        val (hiR, hiG, hiB) = ColorMasterMath.wheelToRgbOffset(config.highlightsWheel)
        val expScale = 2f.pow(config.exposureEv.coerceIn(-2f, 2f))

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setSamplerTexIdUniform("uCurveAtlas", atlasTexId, 1)
            program.setFloatUniform("uExposureScale", expScale)
            program.setFloatUniform("uToneMap", if (applyToneMapping) 1f else 0f)
            program.setFloatUniform("uTemp", config.temperature.coerceIn(-1f, 1f))
            program.setFloatUniform("uTint", config.tint.coerceIn(-1f, 1f))
            program.setFloatsUniform("uShadowWheel", floatArrayOf(config.shadows * 0.25f + shR, config.shadows * 0.25f + shG, config.shadows * 0.25f + shB))
            program.setFloatsUniform("uMidWheel", floatArrayOf(config.midtones * 0.20f + mdR, config.midtones * 0.20f + mdG, config.midtones * 0.20f + mdB))
            program.setFloatsUniform("uHiWheel", floatArrayOf(config.highlights * 0.25f + hiR, config.highlights * 0.25f + hiG, config.highlights * 0.25f + hiB))
            program.setFloatUniform("uSaturation", config.saturation.coerceIn(0f, 2.5f))
            program.setFloatUniform("uVibrance", config.vibrance.coerceIn(-1f, 1f))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun release() {
        super.release()
        if (atlasTexId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(atlasTexId), 0)
            atlasTexId = 0
        }
        runCatching { glProgram?.delete() }
        glProgram = null
    }

    private fun uploadAtlas(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return ids[0]
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform sampler2D uCurveAtlas;
            uniform float uExposureScale;
            uniform float uToneMap;
            uniform float uTemp;
            uniform float uTint;
            uniform vec3 uShadowWheel;
            uniform vec3 uMidWheel;
            uniform vec3 uHiWheel;
            uniform float uSaturation;
            uniform float uVibrance;
            varying vec2 vTexSamplingCoord;

            vec3 aces(vec3 x) {
                vec3 v = max(x, vec3(0.0));
                return clamp((v * (2.51 * v + 0.03)) / (v * (2.43 * v + 0.59) + 0.14), 0.0, 1.0);
            }

            vec3 rgb2hsv(vec3 c) {
                vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
                vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
                vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
                float d = q.x - min(q.w, q.y);
                float e = 1.0e-10;
                return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
            }

            vec3 hsv2rgb(vec3 c) {
                vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
                vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
                return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
            }

            void main() {
                vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
                vec3 col = src.rgb * uExposureScale;
                if (uToneMap > 0.5) {
                    col = aces(col);
                } else {
                    col = clamp(col, 0.0, 1.0);
                }

                col.r += uTemp * 0.14 - uTint * 0.05;
                col.g += uTint * 0.10;
                col.b -= uTemp * 0.14 + uTint * 0.05;
                col = clamp(col, 0.0, 1.0);

                float luma = dot(col, vec3(0.299, 0.587, 0.114));
                float wS = pow(1.0 - luma, 2.0);
                float wH = pow(luma, 2.0);
                float wM = clamp(1.0 - abs(luma - 0.5) * 2.0, 0.0, 1.0);
                col = clamp(col + uShadowWheel * wS + uMidWheel * wM + uHiWheel * wH, 0.0, 1.0);

                // Row 1 (y=0.375): individual R/G/B curves, Row 0 (y=0.125): Master Luma curve
                float rC = texture2D(uCurveAtlas, vec2(col.r, 0.375)).r;
                float gC = texture2D(uCurveAtlas, vec2(col.g, 0.375)).g;
                float bC = texture2D(uCurveAtlas, vec2(col.b, 0.375)).b;
                col.r = texture2D(uCurveAtlas, vec2(rC, 0.125)).r;
                col.g = texture2D(uCurveAtlas, vec2(gC, 0.125)).g;
                col.b = texture2D(uCurveAtlas, vec2(bC, 0.125)).b;

                // Row 2 (y=0.625): Hue vs Sat, Row 3 (y=0.875): Hue vs Hue
                vec3 hsv = rgb2hsv(col);
                float hSatShift = (texture2D(uCurveAtlas, vec2(hsv.x, 0.625)).r - 0.5) * 2.0;
                float hHueShift = (texture2D(uCurveAtlas, vec2(hsv.x, 0.875)).r - 0.5) * 2.0;
                hsv.x = fract(hsv.x + hHueShift * 0.125);
                hsv.y = clamp(hsv.y * (1.0 + hSatShift * 0.65), 0.0, 1.0);
                col = hsv2rgb(hsv);

                float gray = dot(col, vec3(0.299, 0.587, 0.114));
                float satLvl = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));
                float effSat = clamp(uSaturation + uVibrance * (1.0 - satLvl), 0.0, 2.5);
                col = clamp(mix(vec3(gray), col, effSat), 0.0, 1.0);

                gl_FragColor = vec4(col, src.a);
            }
        """
    }
}
