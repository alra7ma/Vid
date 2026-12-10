package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.vidiohatak.domain.ParsedCubeLut
import com.vidiohatak.domain.StabilizationAnalysisResult
import com.vidiohatak.domain.VideoEnhancementConfig
import kotlin.math.abs

@OptIn(UnstableApi::class)
class VideoEnhancementGlEffect(
    private val config: VideoEnhancementConfig,
    private val stabilization: StabilizationAnalysisResult? = null,
    private val parsedLut: ParsedCubeLut? = null
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return VideoEnhancementShaderProgram(useHdr, config, stabilization, parsedLut)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !config.hasActiveGpuAdjustments && stabilization == null && parsedLut == null
    }
}

@OptIn(UnstableApi::class)
private class VideoEnhancementShaderProgram(
    useHdr: Boolean,
    private val config: VideoEnhancementConfig,
    private val stabilization: StabilizationAnalysisResult?,
    private val parsedLut: ParsedCubeLut?
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var texWidth = 1
    private var texHeight = 1
    private var lutTexId = 0
    private var lutSize = 0f

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texWidth = inputWidth.coerceAtLeast(1)
        texHeight = inputHeight.coerceAtLeast(1)
        if (glProgram == null) {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        }
        if (parsedLut != null && lutTexId == 0) {
            val atlas = CubeLutParserAndStore.lutTo2dAtlasBitmap(parsedLut)
            lutTexId = uploadBitmapTexture(atlas)
            lutSize = parsedLut.size.toFloat()
            atlas.recycle()
        }
        return Size(texWidth, texHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        val (shiftX, shiftY, stabZoom) = sampleStabilizationShift(presentationTimeUs)
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            if (lutTexId != 0) {
                program.setSamplerTexIdUniform("uLutTex", lutTexId, 1)
            } else {
                program.setSamplerTexIdUniform("uLutTex", inputTexId, 1)
            }
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setFloatsUniform("uStabShiftZoom", floatArrayOf(shiftX, shiftY, stabZoom))
            program.setFloatUniform("uDenoise", config.denoiseStrength.coerceIn(0f, 1f))
            program.setFloatUniform("uCompressionCleanup", config.compressionCleanup.coerceIn(0f, 1f))
            program.setFloatUniform("uClarity", config.clarity.coerceIn(0f, 1.5f))
            program.setFloatUniform("uBrightness", config.brightness.coerceIn(-0.6f, 0.6f))
            program.setFloatUniform("uContrast", config.contrast.coerceIn(0.4f, 2.0f))
            program.setFloatUniform("uSaturation", config.saturation.coerceIn(0f, 2.5f))
            program.setFloatUniform("uVibrance", config.vibrance.coerceIn(-0.8f, 1.2f))
            program.setFloatUniform("uTemp", config.whiteBalance.temperature.coerceIn(-1f, 1f))
            program.setFloatUniform("uTint", config.whiteBalance.tint.coerceIn(-1f, 1f))
            program.setFloatUniform("uShadowsLift", config.grading.shadowsLift.coerceIn(-0.6f, 0.6f))
            program.setFloatUniform("uMidtonesGamma", config.grading.midtonesGamma.coerceIn(0.5f, 1.6f))
            program.setFloatUniform("uHighlightsGain", config.grading.highlightsGain.coerceIn(0.5f, 1.6f))
            program.setFloatUniform("uLutSize", if (lutTexId != 0) lutSize else 0f)
            program.setFloatUniform("uLutIntensity", config.lutIntensity.coerceIn(0f, 1f))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private fun sampleStabilizationShift(timeUs: Long): Triple<Float, Float, Float> {
        val analysis = stabilization ?: return Triple(0f, 0f, 1.0f)
        if (!config.stabilizeVideo || analysis.samples.isEmpty()) return Triple(0f, 0f, 1.0f)
        val samples = analysis.samples
        val zoom = analysis.recommendedZoom.coerceIn(1.0f, 1.25f)
        if (timeUs <= samples.first().timeUs) {
            val s = samples.first()
            return Triple(s.shiftNormX, s.shiftNormY, zoom)
        }
        if (timeUs >= samples.last().timeUs) {
            val s = samples.last()
            return Triple(s.shiftNormX, s.shiftNormY, zoom)
        }
        for (i in 0 until samples.lastIndex) {
            val a = samples[i]
            val b = samples[i + 1]
            if (timeUs in a.timeUs..b.timeUs) {
                val span = (b.timeUs - a.timeUs).coerceAtLeast(1L).toFloat()
                val t = ((timeUs - a.timeUs) / span).coerceIn(0f, 1f)
                return Triple(
                    a.shiftNormX + (b.shiftNormX - a.shiftNormX) * t,
                    a.shiftNormY + (b.shiftNormY - a.shiftNormY) * t,
                    zoom
                )
            }
        }
        return Triple(0f, 0f, zoom)
    }

    private fun uploadBitmapTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return texId
    }

    override fun release() {
        super.release()
        runCatching { glProgram?.delete() }
        if (lutTexId != 0) {
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(lutTexId), 0) }
            lutTexId = 0
        }
        glProgram = null
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 100
            attribute vec4 aFramePosition;
            varying vec2 vUv;
            void main() {
              gl_Position = aFramePosition;
              vUv = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 100
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform sampler2D uLutTex;
            uniform vec2 uTexelSize;
            uniform vec3 uStabShiftZoom;
            uniform float uDenoise;
            uniform float uCompressionCleanup;
            uniform float uClarity;
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uVibrance;
            uniform float uTemp;
            uniform float uTint;
            uniform float uShadowsLift;
            uniform float uMidtonesGamma;
            uniform float uHighlightsGain;
            uniform float uLutSize;
            uniform float uLutIntensity;
            varying vec2 vUv;

            vec3 applyCubeLut(vec3 c, float n) {
              vec3 clamped = clamp(c, 0.0, 1.0);
              float maxIdx = n - 1.0;
              float bSlice = clamped.b * maxIdx;
              float b0 = floor(bSlice);
              float b1 = min(b0 + 1.0, maxIdx);
              float fb = bSlice - b0;

              float rCoord = (clamped.r * maxIdx + 0.5) / n;
              float gCoord = (clamped.g * maxIdx + 0.5) / n;
              float u0 = (b0 + rCoord) / n;
              float u1 = (b1 + rCoord) / n;
              vec3 s0 = texture2D(uLutTex, vec2(u0, gCoord)).rgb;
              vec3 s1 = texture2D(uLutTex, vec2(u1, gCoord)).rgb;
              return mix(s0, s1, fb);
            }

            void main() {
              // 1. Stabilization crop-safe UV transform
              vec2 uv = (vUv - vec2(0.5)) / uStabShiftZoom.z + vec2(0.5) + uStabShiftZoom.xy;
              uv = clamp(uv, 0.0, 1.0);

              vec4 base = texture2D(uTexSampler, uv);
              vec3 rgb = base.rgb;

              // 2. Compression Artifact Cleanup + Bilateral Edge-Preserving Denoise
              if (uCompressionCleanup > 0.01 || uDenoise > 0.01) {
                float rad = 1.0 + uCompressionCleanup * 2.0 + uDenoise * 1.4;
                vec2 off = uTexelSize * rad;
                vec3 n1 = texture2D(uTexSampler, clamp(uv + vec2(off.x, 0.0), 0.0, 1.0)).rgb;
                vec3 n2 = texture2D(uTexSampler, clamp(uv - vec2(off.x, 0.0), 0.0, 1.0)).rgb;
                vec3 n3 = texture2D(uTexSampler, clamp(uv + vec2(0.0, off.y), 0.0, 1.0)).rgb;
                vec3 n4 = texture2D(uTexSampler, clamp(uv - vec2(0.0, off.y), 0.0, 1.0)).rgb;

                float edgeThresh = mix(0.04, 0.22, max(uDenoise, uCompressionCleanup));
                float w1 = exp(-dot(rgb - n1, rgb - n1) / (edgeThresh * edgeThresh));
                float w2 = exp(-dot(rgb - n2, rgb - n2) / (edgeThresh * edgeThresh));
                float w3 = exp(-dot(rgb - n3, rgb - n3) / (edgeThresh * edgeThresh));
                float w4 = exp(-dot(rgb - n4, rgb - n4) / (edgeThresh * edgeThresh));
                float wSum = 1.0 + w1 + w2 + w3 + w4;
                vec3 smoothRgb = (rgb + n1 * w1 + n2 * w2 + n3 * w3 + n4 * w4) / wSum;
                float blendAmt = clamp(max(uDenoise * 0.85, uCompressionCleanup * 0.72), 0.0, 0.92);
                rgb = mix(rgb, smoothRgb, blendAmt);
              }

              // 3. Clarity / Unsharp Detail Enhancement
              if (uClarity > 0.01) {
                vec3 blur = (
                  texture2D(uTexSampler, clamp(uv + vec2(uTexelSize.x * 1.5, 0.0), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(uv - vec2(uTexelSize.x * 1.5, 0.0), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(uv + vec2(0.0, uTexelSize.y * 1.5), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(uv - vec2(0.0, uTexelSize.y * 1.5), 0.0, 1.0)).rgb
                ) * 0.25;
                rgb += (rgb - blur) * (uClarity * 1.25);
              }

              // 4. White Balance (Temperature & Tint)
              rgb.r += uTemp * 0.12 - uTint * 0.04;
              rgb.g += uTint * 0.09;
              rgb.b -= uTemp * 0.12 + uTint * 0.04;
              rgb = clamp(rgb, 0.0, 1.0);

              // 5. Color Grading (Shadows Lift / Midtones Gamma / Highlights Gain)
              float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
              float shadowW = pow(clamp(1.0 - luma, 0.0, 1.0), 1.6);
              float hiW = pow(clamp(luma, 0.0, 1.0), 1.6);
              rgb = clamp(rgb + vec3(uShadowsLift * 0.35 * shadowW), 0.0, 1.0);
              rgb = pow(max(rgb, vec3(0.0001)), vec3(1.0 / clamp(uMidtonesGamma, 0.5, 1.6)));
              rgb *= (1.0 + (uHighlightsGain - 1.0) * hiW);

              // 6. Brightness & Contrast
              rgb = (rgb + vec3(uBrightness) - 0.5) * uContrast + 0.5;
              rgb = clamp(rgb, 0.0, 1.0);

              // 7. Saturation + Selective Vibrance
              float gray = dot(rgb, vec3(0.299, 0.587, 0.114));
              float satSpan = max(rgb.r, max(rgb.g, rgb.b)) - min(rgb.r, min(rgb.g, rgb.b));
              float effSat = clamp(uSaturation + uVibrance * (1.0 - satSpan), 0.0, 2.5);
              rgb = clamp(mix(vec3(gray), rgb, effSat), 0.0, 1.0);

              // 8. Optional Imported/Saved 3D .cube LUT
              if (uLutSize > 1.5 && uLutIntensity > 0.01) {
                vec3 lutCol = applyCubeLut(rgb, uLutSize);
                rgb = mix(rgb, lutCol, uLutIntensity);
              }

              gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), base.a);
            }
        """
    }
}
