package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import com.vidiohatak.domain.IsolationBackgroundMode
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.TrackedKeyframe
import com.vidiohatak.domain.VisualIsolationConfig
import com.vidiohatak.domain.VisualIsolationMode

@OptIn(UnstableApi::class)
class VisualIsolationGlEffect(
    private val config: VisualIsolationConfig,
    private val manualMaskBitmap: Bitmap? = null,
    private val customBgBitmap: Bitmap? = null,
    private val subjectTrackPath: MotionTrackPath? = null
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return VisualIsolationShaderProgram(useHdr, config, manualMaskBitmap, customBgBitmap, subjectTrackPath)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return config.mode == VisualIsolationMode.NONE && manualMaskBitmap == null
    }
}

@OptIn(UnstableApi::class)
private class VisualIsolationShaderProgram(
    useHdr: Boolean,
    private val config: VisualIsolationConfig,
    private val manualMaskBitmap: Bitmap?,
    private val customBgBitmap: Bitmap?,
    private val subjectTrackPath: MotionTrackPath?
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var texWidth = 1
    private var texHeight = 1
    private var maskTexId = 0
    private var bgTexId = 0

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
        if (manualMaskBitmap != null && !manualMaskBitmap.isRecycled && maskTexId == 0) {
            maskTexId = uploadTexture(manualMaskBitmap)
        }
        if (customBgBitmap != null && !customBgBitmap.isRecycled && bgTexId == 0) {
            bgTexId = uploadTexture(customBgBitmap)
        }
        return Size(texWidth, texHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        val modeCode = when (config.mode) {
            VisualIsolationMode.NONE -> 0f
            VisualIsolationMode.CHROMA_KEY_GREEN, VisualIsolationMode.CHROMA_KEY_CUSTOM -> 1f
            VisualIsolationMode.SUBJECT_SALIENCE -> 2f
            VisualIsolationMode.MANUAL_MASK -> 3f
            VisualIsolationMode.ONNX_SEGMENTATION -> 2f
        }
        val bgModeCode = when (config.backgroundMode) {
            IsolationBackgroundMode.TRANSPARENT_CHECKER -> 0f
            IsolationBackgroundMode.SOLID_COLOR -> 1f
            IsolationBackgroundMode.BLUR_BACKGROUND -> 2f
            IsolationBackgroundMode.CUSTOM_IMAGE -> if (bgTexId != 0) 3f else 1f
        }
        val keyInt = config.keyColorArgb.toInt()
        val bgInt = config.backgroundColorArgb.toInt()
        val trackedSample = subjectTrackPath?.sampleAt(presentationTimeUs / 1000L)
            ?: TrackedKeyframe(0L, 0.5f, 0.5f, 0.55f, 0.78f, 1f, false)

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setSamplerTexIdUniform("uMaskTex", if (maskTexId != 0) maskTexId else inputTexId, 1)
            program.setSamplerTexIdUniform("uBgTex", if (bgTexId != 0) bgTexId else inputTexId, 2)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setFloatUniform("uMode", modeCode)
            program.setFloatUniform("uHasMaskTex", if (maskTexId != 0) 1f else 0f)
            program.setFloatUniform("uBgMode", bgModeCode)
            program.setFloatsUniform(
                "uKeyColor",
                floatArrayOf(Color.red(keyInt) / 255f, Color.green(keyInt) / 255f, Color.blue(keyInt) / 255f)
            )
            program.setFloatsUniform(
                "uBgColor",
                floatArrayOf(Color.red(bgInt) / 255f, Color.green(bgInt) / 255f, Color.blue(bgInt) / 255f)
            )
            program.setFloatsUniform(
                "uChromaParams",
                floatArrayOf(
                    config.keySimilarity.coerceIn(0.04f, 0.85f),
                    config.keySmoothness.coerceIn(0.02f, 0.5f),
                    config.spillSuppression.coerceIn(0f, 1f),
                    config.edgeFeather.coerceIn(0f, 1f)
                )
            )
            program.setFloatsUniform(
                "uMaskParams",
                floatArrayOf(
                    config.edgeChoke.coerceIn(-0.4f, 0.4f),
                    config.foregroundOpacity.coerceIn(0.05f, 1f),
                    if (config.invertMask) 1f else 0f,
                    config.backgroundBlurStrength.coerceIn(0.1f, 1f)
                )
            )
            program.setFloatsUniform(
                "uTrackBox",
                floatArrayOf(
                    trackedSample.centerX.coerceIn(0.05f, 0.95f),
                    1f - trackedSample.centerY.coerceIn(0.05f, 0.95f), // GL bottom-up
                    trackedSample.widthFrac.coerceIn(0.08f, 1f),
                    trackedSample.heightFrac.coerceIn(0.08f, 1f)
                )
            )
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private fun uploadTexture(bitmap: Bitmap): Int {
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
        if (maskTexId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(maskTexId), 0) }
        if (bgTexId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(bgTexId), 0) }
        maskTexId = 0
        bgTexId = 0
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
            uniform sampler2D uMaskTex;
            uniform sampler2D uBgTex;
            uniform vec2 uTexelSize;
            uniform float uMode;
            uniform float uHasMaskTex;
            uniform float uBgMode;
            uniform vec3 uKeyColor;
            uniform vec3 uBgColor;
            uniform vec4 uChromaParams; // sim, smooth, spill, feather
            uniform vec4 uMaskParams;   // choke, fgOpacity, invert, bgBlur
            uniform vec4 uTrackBox;     // cx, cy, w, h
            varying vec2 vUv;

            vec2 rgb2cbcr(vec3 c) {
              float y = 0.299 * c.r + 0.587 * c.g + 0.114 * c.b;
              float cb = 0.564 * (c.b - y);
              float cr = 0.713 * (c.r - y);
              return vec2(cb, cr);
            }

            void main() {
              vec4 fg = texture2D(uTexSampler, vUv);
              vec3 fgRgb = fg.rgb;
              float alpha = 1.0;

              if (uMode > 0.5 && uMode < 1.5) {
                // Chroma key in CbCr perceptual space
                vec2 fgCC = rgb2cbcr(fgRgb);
                vec2 keyCC = rgb2cbcr(uKeyColor);
                float dist = distance(fgCC, keyCC);
                float sim = uChromaParams.x;
                float sm = uChromaParams.y + uChromaParams.w * 0.18;
                alpha = smoothstep(sim, sim + sm, dist);

                // Spill suppression toward luma neutral
                float spill = uChromaParams.z * (1.0 - smoothstep(sim, sim + sm * 2.2, dist));
                float fgLuma = dot(fgRgb, vec3(0.299, 0.587, 0.114));
                fgRgb = mix(fgRgb, vec3(fgLuma), clamp(spill, 0.0, 0.92));
              } else if (uMode >= 1.5 && uMode < 2.5) {
                // Tracked / elliptical foreground salience combined with border contrast
                vec2 d = (vUv - uTrackBox.xy) / max(vec2(0.08), uTrackBox.zw * 0.52);
                float ell = length(d);
                vec3 borderSample = (
                  texture2D(uTexSampler, vec2(0.04, 0.94)).rgb +
                  texture2D(uTexSampler, vec2(0.96, 0.94)).rgb +
                  texture2D(uTexSampler, vec2(0.04, 0.06)).rgb
                ) / 3.0;
                float colDiff = length(fgRgb - borderSample);
                float spatialAlpha = 1.0 - smoothstep(0.65, 1.15 + uChromaParams.w * 0.35, ell);
                float contrastBoost = smoothstep(0.08, 0.28, colDiff) * 0.45;
                alpha = clamp(spatialAlpha + contrastBoost * (1.0 - smoothstep(0.5, 1.4, ell)), 0.0, 1.0);
              } else if (uMode >= 2.5) {
                // Manual mask only
                alpha = 1.0;
              }

              // Blend manual refine mask if present (red = keep, green = erase, blue = weight)
              if (uHasMaskTex > 0.5) {
                vec2 mUv = vec2(vUv.x, 1.0 - vUv.y);
                vec4 m = texture2D(uMaskTex, mUv);
                float manualKeep = m.r;
                float manualErase = m.g;
                if (manualKeep > 0.15 || manualErase > 0.15) {
                  alpha = clamp(alpha + manualKeep - manualErase, 0.0, 1.0);
                } else if (uMode >= 2.5) {
                  alpha = m.a;
                }
              }

              // Choke & invert & opacity
              alpha = clamp(alpha - uMaskParams.x, 0.0, 1.0);
              if (uMaskParams.z > 0.5) {
                alpha = 1.0 - alpha;
              }
              alpha *= uMaskParams.y;

              vec3 bgRgb = vec3(0.0);
              if (uBgMode >= 0.5 && uBgMode < 1.5) {
                bgRgb = uBgColor;
              } else if (uBgMode >= 1.5 && uBgMode < 2.5) {
                float stepPx = 4.0 + uMaskParams.w * 18.0;
                vec2 off = uTexelSize * stepPx;
                bgRgb = fg.rgb * 0.20 +
                  texture2D(uTexSampler, clamp(vUv + vec2(off.x, off.y), 0.0, 1.0)).rgb * 0.20 +
                  texture2D(uTexSampler, clamp(vUv + vec2(-off.x, off.y), 0.0, 1.0)).rgb * 0.20 +
                  texture2D(uTexSampler, clamp(vUv + vec2(off.x, -off.y), 0.0, 1.0)).rgb * 0.20 +
                  texture2D(uTexSampler, clamp(vUv + vec2(-off.x, -off.y), 0.0, 1.0)).rgb * 0.20;
              } else if (uBgMode >= 2.5) {
                bgRgb = texture2D(uBgTex, vec2(vUv.x, 1.0 - vUv.y)).rgb;
              }

              vec3 outRgb = mix(bgRgb, fgRgb, alpha);
              gl_FragColor = vec4(outRgb, 1.0);
            }
        """
    }
}

@OptIn(UnstableApi::class)
class VisualPrivacyAndTrackGlEffect(
    private val privacyRegions: List<PrivacyRegionTrack>
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return VisualPrivacyShaderProgram(useHdr, privacyRegions)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = privacyRegions.isEmpty()
}

@OptIn(UnstableApi::class)
private class VisualPrivacyShaderProgram(
    useHdr: Boolean,
    private val regions: List<PrivacyRegionTrack>
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var texWidth = 1
    private var texHeight = 1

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
        return Size(texWidth, texHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        val timeMs = presentationTimeUs / 1000L
        val active = regions.take(8)
        val boxes = FloatArray(32)
        val styles = FloatArray(8)
        for (i in active.indices) {
            val reg = active[i]
            val kf = if (reg.followMotion) {
                reg.trackPath.sampleAt(timeMs)
            } else {
                reg.trackPath.keyframes.firstOrNull()
            } ?: continue
            boxes[i * 4] = kf.centerX.coerceIn(0f, 1f)
            boxes[i * 4 + 1] = 1f - kf.centerY.coerceIn(0f, 1f) // GL bottom-up
            boxes[i * 4 + 2] = (kf.widthFrac * 0.5f).coerceIn(0.02f, 0.5f)
            boxes[i * 4 + 3] = (kf.heightFrac * 0.5f).coerceIn(0.02f, 0.5f)
            styles[i] = when (reg.style) {
                PrivacyBlurStyle.GAUSSIAN_BLUR -> 1f
                PrivacyBlurStyle.PIXELATE -> 2f
                PrivacyBlurStyle.SOLID_MASK -> 3f
            }
        }

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setIntUniform("uRegionCount", active.size)
            program.setFloatsUniform("uBoxes", boxes)
            program.setFloatsUniform("uStyles", styles)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun release() {
        super.release()
        runCatching { glProgram?.delete() }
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
            uniform vec2 uTexelSize;
            uniform int uRegionCount;
            uniform vec4 uBoxes[8]; // cx, cy, halfW, halfH
            uniform float uStyles[8]; // 1=blur, 2=pixelate, 3=solid
            varying vec2 vUv;

            void main() {
              vec4 base = texture2D(uTexSampler, vUv);
              vec3 outRgb = base.rgb;

              for (int i = 0; i < 8; i++) {
                if (i >= uRegionCount) break;
                vec4 b = uBoxes[i];
                if (abs(vUv.x - b.x) <= b.z && abs(vUv.y - b.y) <= b.w) {
                  float st = uStyles[i];
                  if (st > 2.5) {
                    outRgb = vec3(0.06, 0.08, 0.11);
                  } else if (st > 1.5) {
                    float cell = 18.0;
                    vec2 q = floor(vUv / (uTexelSize * cell)) * (uTexelSize * cell) + (uTexelSize * cell * 0.5);
                    outRgb = texture2D(uTexSampler, clamp(q, 0.0, 1.0)).rgb;
                  } else {
                    vec2 off = uTexelSize * 12.0;
                    vec3 bl = outRgb * 0.20;
                    bl += texture2D(uTexSampler, clamp(vUv + vec2(off.x, off.y), 0.0, 1.0)).rgb * 0.20;
                    bl += texture2D(uTexSampler, clamp(vUv + vec2(-off.x, off.y), 0.0, 1.0)).rgb * 0.20;
                    bl += texture2D(uTexSampler, clamp(vUv + vec2(off.x, -off.y), 0.0, 1.0)).rgb * 0.20;
                    bl += texture2D(uTexSampler, clamp(vUv + vec2(-off.x, -off.y), 0.0, 1.0)).rgb * 0.20;
                    outRgb = bl;
                  }
                }
              }
              gl_FragColor = vec4(outRgb, base.a);
            }
        """
    }
}
