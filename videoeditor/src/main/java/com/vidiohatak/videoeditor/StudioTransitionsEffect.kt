package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Matrix
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.MatrixTransformation
import com.vidiohatak.domain.VideoTransitionType
import kotlin.math.PI
import kotlin.math.cos

/**
 * Computes normalized progress [0..1] for in/out transitions at a given clip timestamp.
 * Exposed as a pure helper so it can also be unit tested directly.
 */
object TransitionMath {
    fun computeInProgress(timeUs: Long, transitionInDurationUs: Long): Float {
        if (transitionInDurationUs <= 0L) return 1f
        return (timeUs.toFloat() / transitionInDurationUs.toFloat()).coerceIn(0f, 1f)
    }

    fun computeOutProgress(timeUs: Long, clipDurationUs: Long, transitionOutDurationUs: Long): Float {
        if (transitionOutDurationUs <= 0L || clipDurationUs <= 0L) return 0f
        val startOutUs = (clipDurationUs - transitionOutDurationUs).coerceAtLeast(0L)
        if (timeUs <= startOutUs) return 0f
        return ((timeUs - startOutUs).toFloat() / transitionOutDurationUs.toFloat()).coerceIn(0f, 1f)
    }

    fun easeInOut(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return (1f - cos(c * PI).toFloat()) * 0.5f
    }
}

@OptIn(UnstableApi::class)
class TransitionMatrixEffect(
    private val clipDurationUs: Long,
    private val inType: VideoTransitionType,
    private val inDurationUs: Long,
    private val outType: VideoTransitionType,
    private val outDurationUs: Long
) : MatrixTransformation {

    private val matrix = Matrix()

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        matrix.reset()

        var tx = 0f
        var ty = 0f
        var scale = 1f

        if (inType != VideoTransitionType.NONE && inDurationUs > 0L) {
            val raw = TransitionMath.computeInProgress(presentationTimeUs, inDurationUs)
            if (raw < 1f) {
                val e = TransitionMath.easeInOut(raw)
                when (inType) {
                    VideoTransitionType.SLIDE -> tx += (1f - e) * 2.0f
                    VideoTransitionType.PUSH -> tx += (1f - e) * 1.6f
                    VideoTransitionType.ZOOM -> scale *= (0.65f + 0.35f * e)
                    VideoTransitionType.SMOOTH_TRANSITION -> {
                        scale *= (0.90f + 0.10f * e)
                        ty -= (1f - e) * 0.12f
                    }
                    else -> Unit
                }
            }
        }

        if (outType != VideoTransitionType.NONE && outDurationUs > 0L) {
            val raw = TransitionMath.computeOutProgress(presentationTimeUs, clipDurationUs, outDurationUs)
            if (raw > 0f) {
                val e = TransitionMath.easeInOut(raw)
                when (outType) {
                    VideoTransitionType.SLIDE -> tx -= e * 2.0f
                    VideoTransitionType.PUSH -> tx -= e * 1.6f
                    VideoTransitionType.ZOOM -> scale *= (1f + 0.45f * e)
                    VideoTransitionType.SMOOTH_TRANSITION -> {
                        scale *= (1f + 0.10f * e)
                        ty += e * 0.12f
                    }
                    else -> Unit
                }
            }
        }

        if (scale != 1f) {
            matrix.postScale(scale, scale)
        }
        if (tx != 0f || ty != 0f) {
            matrix.postTranslate(tx, ty)
        }
        return matrix
    }
}

@OptIn(UnstableApi::class)
class TransitionShaderEffect(
    private val clipDurationUs: Long,
    private val inType: VideoTransitionType,
    private val inDurationUs: Long,
    private val outType: VideoTransitionType,
    private val outDurationUs: Long
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return TransitionGlShaderProgram(
            useHdr = useHdr,
            clipDurationUs = clipDurationUs,
            inType = inType,
            inDurationUs = inDurationUs,
            outType = outType,
            outDurationUs = outDurationUs
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val hasShaderIn = inType in SHADER_TYPES && inDurationUs > 0L
        val hasShaderOut = outType in SHADER_TYPES && outDurationUs > 0L
        return !hasShaderIn && !hasShaderOut
    }

    companion object {
        private val SHADER_TYPES = setOf(
            VideoTransitionType.FADE_IN,
            VideoTransitionType.FADE_OUT,
            VideoTransitionType.DISSOLVE,
            VideoTransitionType.CROSSFADE,
            VideoTransitionType.WIPE,
            VideoTransitionType.BLUR_TRANSITION,
            VideoTransitionType.SMOOTH_TRANSITION,
            VideoTransitionType.PUSH
        )
    }
}

@OptIn(UnstableApi::class)
private class TransitionGlShaderProgram(
    useHdr: Boolean,
    private val clipDurationUs: Long,
    private val inType: VideoTransitionType,
    private val inDurationUs: Long,
    private val outType: VideoTransitionType,
    private val outDurationUs: Long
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
        var fadeFactor = 1f
        var wipeCutoff = 1f // < 1 masks right->left or left->right
        var wipeDir = 0f    // 0 = none, 1 = reveal left->right, -1 = hide left->right
        var blurAmount = 0f
        var dissolveStrength = 0f

        if (inType != VideoTransitionType.NONE && inDurationUs > 0L) {
            val raw = TransitionMath.computeInProgress(presentationTimeUs, inDurationUs)
            if (raw < 1f) {
                val e = TransitionMath.easeInOut(raw)
                when (inType) {
                    VideoTransitionType.FADE_IN,
                    VideoTransitionType.CROSSFADE -> fadeFactor *= e
                    VideoTransitionType.DISSOLVE -> {
                        fadeFactor *= e
                        dissolveStrength = maxOf(dissolveStrength, (1f - e))
                    }
                    VideoTransitionType.WIPE -> {
                        wipeDir = 1f
                        wipeCutoff = e
                    }
                    VideoTransitionType.BLUR_TRANSITION -> {
                        blurAmount = maxOf(blurAmount, (1f - e) * 1.8f)
                        fadeFactor *= (0.35f + 0.65f * e)
                    }
                    VideoTransitionType.SMOOTH_TRANSITION -> {
                        blurAmount = maxOf(blurAmount, (1f - e) * 0.8f)
                        fadeFactor *= e
                    }
                    VideoTransitionType.PUSH -> fadeFactor *= (0.5f + 0.5f * e)
                    else -> Unit
                }
            }
        }

        if (outType != VideoTransitionType.NONE && outDurationUs > 0L) {
            val raw = TransitionMath.computeOutProgress(presentationTimeUs, clipDurationUs, outDurationUs)
            if (raw > 0f) {
                val e = TransitionMath.easeInOut(raw)
                when (outType) {
                    VideoTransitionType.FADE_OUT,
                    VideoTransitionType.CROSSFADE -> fadeFactor *= (1f - e)
                    VideoTransitionType.DISSOLVE -> {
                        fadeFactor *= (1f - e)
                        dissolveStrength = maxOf(dissolveStrength, e)
                    }
                    VideoTransitionType.WIPE -> {
                        wipeDir = -1f
                        wipeCutoff = 1f - e
                    }
                    VideoTransitionType.BLUR_TRANSITION -> {
                        blurAmount = maxOf(blurAmount, e * 1.8f)
                        fadeFactor *= (1f - 0.65f * e)
                    }
                    VideoTransitionType.SMOOTH_TRANSITION -> {
                        blurAmount = maxOf(blurAmount, e * 0.8f)
                        fadeFactor *= (1f - e)
                    }
                    VideoTransitionType.PUSH -> fadeFactor *= (1f - 0.5f * e)
                    else -> Unit
                }
            }
        }

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setFloatUniform("uFade", fadeFactor.coerceIn(0f, 1f))
            program.setFloatUniform("uWipeCutoff", wipeCutoff.coerceIn(0f, 1f))
            program.setFloatUniform("uWipeDir", wipeDir)
            program.setFloatUniform("uBlur", blurAmount.coerceIn(0f, 2.5f))
            program.setFloatUniform("uDissolve", dissolveStrength.coerceIn(0f, 1f))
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
            varying vec2 vTexSamplingCoord;
            void main() {
              gl_Position = aFramePosition;
              vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 100
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform float uFade;
            uniform float uWipeCutoff;
            uniform float uWipeDir;
            uniform float uBlur;
            uniform float uDissolve;
            varying vec2 vTexSamplingCoord;

            float hash12(vec2 p) {
              vec3 p3 = fract(vec3(p.xyx) * 0.1031);
              p3 += dot(p3, p3.yzx + 33.33);
              return fract((p3.x + p3.y) * p3.z);
            }

            void main() {
              vec2 uv = vTexSamplingCoord;
              vec4 color = texture2D(uTexSampler, uv);

              if (uBlur > 0.01) {
                vec2 off = uTexelSize * (4.0 * uBlur);
                vec4 sum = color * 0.28;
                sum += texture2D(uTexSampler, clamp(uv + vec2(off.x, 0.0), 0.0, 1.0)) * 0.18;
                sum += texture2D(uTexSampler, clamp(uv - vec2(off.x, 0.0), 0.0, 1.0)) * 0.18;
                sum += texture2D(uTexSampler, clamp(uv + vec2(0.0, off.y), 0.0, 1.0)) * 0.18;
                sum += texture2D(uTexSampler, clamp(uv - vec2(0.0, off.y), 0.0, 1.0)) * 0.18;
                color = sum;
              }

              float mask = uFade;
              if (uDissolve > 0.01) {
                float noise = hash12(floor(uv * 240.0));
                float dMask = step(uDissolve, noise);
                mask = mix(uFade, uFade * dMask, 0.55);
              }

              if (uWipeDir > 0.5) {
                float edge = smoothstep(uWipeCutoff - 0.03, uWipeCutoff + 0.03, uv.x);
                mask *= (1.0 - edge);
              } else if (uWipeDir < -0.5) {
                float edge = smoothstep(uWipeCutoff - 0.03, uWipeCutoff + 0.03, uv.x);
                mask *= (1.0 - edge);
              }

              gl_FragColor = vec4(color.rgb * mask, color.a);
            }
        """
    }
}
