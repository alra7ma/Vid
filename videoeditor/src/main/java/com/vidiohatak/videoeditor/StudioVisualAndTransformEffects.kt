package com.vidiohatak.videoeditor

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.Crop
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import com.vidiohatak.domain.CinematicLookPreset
import com.vidiohatak.domain.VideoAspectPreset
import com.vidiohatak.domain.VideoFitMode
import com.vidiohatak.domain.VideoTransformConfig
import com.vidiohatak.domain.VideoVisualEffectsConfig
import kotlin.math.roundToInt

/**
 * Pure helper functions for transform / aspect ratio / focal crop calculations, unit-testable without OpenGL.
 */
object TransformMath {

    fun resolveTargetAspectRatio(config: VideoTransformConfig): Float? {
        return when (config.aspectPreset) {
            VideoAspectPreset.ORIGINAL -> null
            VideoAspectPreset.CUSTOM -> {
                val w = config.customWidth.coerceAtLeast(160).toFloat()
                val h = config.customHeight.coerceAtLeast(160).toFloat()
                (w / h).coerceIn(0.25f, 4.0f)
            }
            else -> config.aspectPreset.ratio
        }
    }

    fun computeOutputDimensions(
        config: VideoTransformConfig,
        fallbackWidth: Int = 1280,
        fallbackHeight: Int = 720
    ): Pair<Int, Int> {
        if (config.aspectPreset == VideoAspectPreset.CUSTOM) {
            val w = evenDimension(config.customWidth.coerceIn(240, 3840))
            val h = evenDimension(config.customHeight.coerceIn(240, 3840))
            return w to h
        }
        val baseH = when {
            config.targetResolutionHeight > 0 -> config.targetResolutionHeight.coerceIn(240, 2160)
            fallbackHeight > 0 -> fallbackHeight.coerceIn(240, 2160)
            else -> 720
        }
        val ratio = resolveTargetAspectRatio(config)
            ?: (fallbackWidth.coerceAtLeast(16).toFloat() / fallbackHeight.coerceAtLeast(16).toFloat())
        val width = evenDimension((baseH * ratio).roundToInt().coerceIn(240, 3840))
        val height = evenDimension(baseH)
        return width to height
    }

    /**
     * Computes normalized Crop bounds [-1f..1f] shifting center toward (focusX, focusY)
     * when manual crop or CROP/FILL fit mode is selected.
     */
    fun computeFocalCropBounds(
        sourceRatio: Float,
        targetRatio: Float,
        focusX: Float,
        focusY: Float
    ): FloatArray {
        val fx = focusX.coerceIn(0f, 1f)
        val fy = focusY.coerceIn(0f, 1f)
        if (kotlin.math.abs(sourceRatio - targetRatio) < 0.01f) {
            return floatArrayOf(-1f, 1f, -1f, 1f) // left, right, bottom, top
        }
        return if (sourceRatio > targetRatio) {
            // Source is wider: crop horizontally around fx
            val keptWidthFraction = (targetRatio / sourceRatio).coerceIn(0.15f, 1f)
            val centerNdc = (fx * 2f - 1f).coerceIn(-1f + keptWidthFraction, 1f - keptWidthFraction)
            floatArrayOf(centerNdc - keptWidthFraction, centerNdc + keptWidthFraction, -1f, 1f)
        } else {
            // Source is taller: crop vertically around fy
            val keptHeightFraction = (sourceRatio / targetRatio).coerceIn(0.15f, 1f)
            val centerNdc = ((1f - fy) * 2f - 1f).coerceIn(-1f + keptHeightFraction, 1f - keptHeightFraction)
            floatArrayOf(-1f, 1f, centerNdc - keptHeightFraction, centerNdc + keptHeightFraction)
        }
    }

    private fun evenDimension(v: Int): Int = if (v % 2 == 0) v else v + 1
}

@OptIn(UnstableApi::class)
object StudioTransformEffectBuilder {

    fun buildClipTransformEffects(
        transform: VideoTransformConfig,
        clipWidth: Int,
        clipHeight: Int
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 1. Manual Crop [0..1] -> Media3 Crop NDC [-1..1]
        val l = (transform.cropLeft.coerceIn(0f, 0.85f) * 2f - 1f)
        val r = (transform.cropRight.coerceIn(0.15f, 1f) * 2f - 1f)
        val t = ((1f - transform.cropTop.coerceIn(0f, 0.85f)) * 2f - 1f)
        val b = ((1f - transform.cropBottom.coerceIn(0.15f, 1f)) * 2f - 1f)
        if (r - l > 0.1f && t - b > 0.1f &&
            (transform.cropLeft > 0.005f || transform.cropRight < 0.995f ||
                transform.cropTop > 0.005f || transform.cropBottom < 0.995f)
        ) {
            effects.add(Crop(l, r, b, t))
        }

        // 2. Rotation & Flip H/V
        val hasRotation = kotlin.math.abs(transform.rotationDegrees % 360f) > 0.5f
        if (hasRotation || transform.flipHorizontal || transform.flipVertical) {
            effects.add(
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(-transform.rotationDegrees)
                    .setScale(
                        if (transform.flipHorizontal) -1f else 1f,
                        if (transform.flipVertical) -1f else 1f
                    )
                    .build()
            )
        }

        // 3. Aspect Ratio + Fit Mode + Focal Crop + Blur Background
        val targetRatio = TransformMath.resolveTargetAspectRatio(transform)
        val safeW = clipWidth.coerceAtLeast(16)
        val safeH = clipHeight.coerceAtLeast(16)
        val rotated = (kotlin.math.abs(transform.rotationDegrees % 180f) > 45f && kotlin.math.abs(transform.rotationDegrees % 180f) < 135f)
        val effectiveW = if (rotated) safeH else safeW
        val effectiveH = if (rotated) safeW else safeH
        val croppedRatio = (effectiveW * (transform.cropRight - transform.cropLeft).coerceAtLeast(0.1f)) /
            (effectiveH * (transform.cropBottom - transform.cropTop).coerceAtLeast(0.1f))

        if (targetRatio != null) {
            when (transform.fitMode) {
                VideoFitMode.FIT -> {
                    effects.add(Presentation.createForAspectRatio(targetRatio, Presentation.LAYOUT_SCALE_TO_FIT))
                }
                VideoFitMode.FILL -> {
                    effects.add(Presentation.createForAspectRatio(targetRatio, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                }
                VideoFitMode.CROP -> {
                    val bounds = TransformMath.computeFocalCropBounds(
                        sourceRatio = croppedRatio,
                        targetRatio = targetRatio,
                        focusX = transform.focusX,
                        focusY = transform.focusY
                    )
                    effects.add(Crop(bounds[0], bounds[1], bounds[2], bounds[3]))
                    effects.add(Presentation.createForAspectRatio(targetRatio, Presentation.LAYOUT_STRETCH_TO_FIT))
                }
                VideoFitMode.BLUR_BACKGROUND -> {
                    effects.add(
                        BlurBackgroundGlEffect(
                            targetAspectRatio = targetRatio,
                            targetResolutionHeight = transform.targetResolutionHeight
                        )
                    )
                }
            }
        }

        if (transform.targetResolutionHeight > 0 && transform.fitMode != VideoFitMode.BLUR_BACKGROUND) {
            effects.add(Presentation.createForHeight(transform.targetResolutionHeight))
        }
        return effects
    }
}

/**
 * Renders a blurred full-bleed copy of the frame behind the centered aspect-fitted crisp frame
 * so Aspect Ratio changes with Blur Background fit mode work cleanly in one pass.
 */
@OptIn(UnstableApi::class)
class BlurBackgroundGlEffect(
    private val targetAspectRatio: Float,
    private val targetResolutionHeight: Int
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return BlurBackgroundShaderProgram(useHdr, targetAspectRatio, targetResolutionHeight)
    }
}

@OptIn(UnstableApi::class)
private class BlurBackgroundShaderProgram(
    useHdr: Boolean,
    private val targetRatio: Float,
    private val targetHeightOverride: Int
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var inRatio = 16f / 9f
    private var outWidth = 1280
    private var outHeight = 720

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val safeW = inputWidth.coerceAtLeast(16)
        val safeH = inputHeight.coerceAtLeast(16)
        inRatio = safeW.toFloat() / safeH.toFloat()

        val h = if (targetHeightOverride > 0) targetHeightOverride.coerceIn(360, 2160) else safeH.coerceIn(480, 1440)
        val w = (h * targetRatio).roundToInt().coerceIn(320, 2560)
        outWidth = if (w % 2 == 0) w else w + 1
        outHeight = if (h % 2 == 0) h else h + 1

        if (glProgram == null) {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        }
        return Size(outWidth, outHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatUniform("uInRatio", inRatio)
            program.setFloatUniform("uOutRatio", outWidth.toFloat() / outHeight.toFloat())
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / outWidth, 1f / outHeight))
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
            uniform float uInRatio;
            uniform float uOutRatio;
            uniform vec2 uTexelSize;
            varying vec2 vUv;

            vec2 fitUv(vec2 uv) {
              if (uInRatio > uOutRatio) {
                float scaleY = uOutRatio / uInRatio;
                return vec2(uv.x, (uv.y - 0.5) / scaleY + 0.5);
              } else {
                float scaleX = uInRatio / uOutRatio;
                return vec2((uv.x - 0.5) / scaleX + 0.5, uv.y);
              }
            }

            vec2 coverUv(vec2 uv) {
              if (uInRatio > uOutRatio) {
                float scaleX = uOutRatio / uInRatio;
                return vec2((uv.x - 0.5) * scaleX + 0.5, uv.y);
              } else {
                float scaleY = uInRatio / uOutRatio;
                return vec2(uv.x, (uv.y - 0.5) * scaleY + 0.5);
              }
            }

            void main() {
              vec2 fgUv = fitUv(vUv);
              if (fgUv.x >= 0.0 && fgUv.x <= 1.0 && fgUv.y >= 0.0 && fgUv.y <= 1.0) {
                gl_FragColor = texture2D(uTexSampler, fgUv);
              } else {
                vec2 bgUv = clamp(coverUv(vUv), 0.0, 1.0);
                vec2 stepOff = uTexelSize * 10.0;
                vec4 blur = texture2D(uTexSampler, bgUv) * 0.24;
                blur += texture2D(uTexSampler, clamp(bgUv + vec2(stepOff.x, stepOff.y), 0.0, 1.0)) * 0.19;
                blur += texture2D(uTexSampler, clamp(bgUv + vec2(-stepOff.x, stepOff.y), 0.0, 1.0)) * 0.19;
                blur += texture2D(uTexSampler, clamp(bgUv + vec2(stepOff.x, -stepOff.y), 0.0, 1.0)) * 0.19;
                blur += texture2D(uTexSampler, clamp(bgUv + vec2(-stepOff.x, -stepOff.y), 0.0, 1.0)) * 0.19;
                gl_FragColor = vec4(blur.rgb * 0.68, blur.a);
              }
            }
        """
    }
}

/**
 * Single-pass GPU shader implementing all 16 visual effects:
 * Brightness, Contrast, Saturation, Temperature, Shadows, Sharpness, Opacity,
 * Film Grain, Vignette, Glow, Lens Blur, Lens Flare, Motion Blur, Vintage,
 * Black & White, and 5 Cinematic Looks.
 */
@OptIn(UnstableApi::class)
class StudioVisualGlEffect(
    private val config: VideoVisualEffectsConfig
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return StudioVisualShaderProgram(useHdr, config)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !config.hasActiveEffects
    }
}

@OptIn(UnstableApi::class)
private class StudioVisualShaderProgram(
    useHdr: Boolean,
    private val config: VideoVisualEffectsConfig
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
        val lookId = when (config.cinematicLook) {
            CinematicLookPreset.NONE -> 0f
            CinematicLookPreset.TEAL_ORANGE -> 1f
            CinematicLookPreset.NOIR -> 2f
            CinematicLookPreset.GOLDEN_HOUR -> 3f
            CinematicLookPreset.CYBER_NEON -> 4f
            CinematicLookPreset.MATTE_FILM -> 5f
        }
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setFloatUniform("uTime", (presentationTimeUs % 10_000_000L) / 1_000_000f)
            program.setFloatUniform("uBrightness", config.brightness.coerceIn(-0.6f, 0.6f))
            program.setFloatUniform("uContrast", config.contrast.coerceIn(0.4f, 2.0f))
            program.setFloatUniform("uSaturation", config.saturation.coerceIn(0f, 2.0f))
            program.setFloatUniform("uTemperature", config.temperature.coerceIn(-1f, 1f))
            program.setFloatUniform("uShadows", config.shadows.coerceIn(-1f, 1f))
            program.setFloatUniform("uSharpness", config.sharpness.coerceIn(0f, 1.5f))
            program.setFloatUniform("uOpacity", config.opacity.coerceIn(0.05f, 1f))
            program.setFloatUniform("uFilmGrain", config.filmGrain.coerceIn(0f, 1f))
            program.setFloatUniform("uVignette", config.vignette.coerceIn(0f, 1f))
            program.setFloatUniform("uGlow", config.glow.coerceIn(0f, 1f))
            program.setFloatUniform("uLensBlur", config.lensBlur.coerceIn(0f, 1f))
            program.setFloatUniform("uLensFlare", config.lensFlare.coerceIn(0f, 1f))
            program.setFloatUniform("uMotionBlur", config.motionBlur.coerceIn(0f, 1f))
            program.setFloatUniform("uVintage", config.vintage.coerceIn(0f, 1f))
            program.setFloatUniform("uBw", if (config.blackAndWhite) 1f else 0f)
            program.setFloatUniform("uCinematicLook", lookId)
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
            uniform float uTime;
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uShadows;
            uniform float uSharpness;
            uniform float uOpacity;
            uniform float uFilmGrain;
            uniform float uVignette;
            uniform float uGlow;
            uniform float uLensBlur;
            uniform float uLensFlare;
            uniform float uMotionBlur;
            uniform float uVintage;
            uniform float uBw;
            uniform float uCinematicLook;
            varying vec2 vUv;

            float rand(vec2 co) {
              return fract(sin(dot(co.xy, vec2(12.9898, 78.233)) + uTime * 17.0) * 43758.5453);
            }

            void main() {
              vec4 base = texture2D(uTexSampler, vUv);
              vec3 rgb = base.rgb;

              // Motion blur (directional horizontal taps)
              if (uMotionBlur > 0.01) {
                vec2 dir = vec2(uTexelSize.x * (12.0 * uMotionBlur), 0.0);
                vec3 m = rgb * 0.25;
                m += texture2D(uTexSampler, clamp(vUv + dir, 0.0, 1.0)).rgb * 0.20;
                m += texture2D(uTexSampler, clamp(vUv - dir, 0.0, 1.0)).rgb * 0.20;
                m += texture2D(uTexSampler, clamp(vUv + dir * 2.0, 0.0, 1.0)).rgb * 0.175;
                m += texture2D(uTexSampler, clamp(vUv - dir * 2.0, 0.0, 1.0)).rgb * 0.175;
                rgb = mix(rgb, m, uMotionBlur);
              }

              // Lens blur (edge-weighted bokeh)
              if (uLensBlur > 0.01) {
                float rad = uLensBlur * 7.5;
                vec2 off = uTexelSize * rad;
                vec3 blur = rgb * 0.2;
                blur += texture2D(uTexSampler, clamp(vUv + vec2(off.x, 0.0), 0.0, 1.0)).rgb * 0.2;
                blur += texture2D(uTexSampler, clamp(vUv - vec2(off.x, 0.0), 0.0, 1.0)).rgb * 0.2;
                blur += texture2D(uTexSampler, clamp(vUv + vec2(0.0, off.y), 0.0, 1.0)).rgb * 0.2;
                blur += texture2D(uTexSampler, clamp(vUv - vec2(0.0, off.y), 0.0, 1.0)).rgb * 0.2;
                float edgeDist = smoothstep(0.12, 0.65, length(vUv - vec2(0.5)));
                rgb = mix(rgb, blur, clamp(uLensBlur * (0.4 + 0.6 * edgeDist), 0.0, 1.0));
              }

              // Sharpness (unsharp kernel)
              if (uSharpness > 0.01) {
                vec3 neighbors = (
                  texture2D(uTexSampler, clamp(vUv + vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv - vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv + vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv - vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb
                ) * 0.25;
                rgb += (rgb - neighbors) * (uSharpness * 1.4);
              }

              // Glow (soft highlight bloom)
              if (uGlow > 0.01) {
                vec2 gOff = uTexelSize * 6.0;
                vec3 bloom = (
                  texture2D(uTexSampler, clamp(vUv + gOff, 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv - gOff, 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv + vec2(gOff.x, -gOff.y), 0.0, 1.0)).rgb +
                  texture2D(uTexSampler, clamp(vUv + vec2(-gOff.x, gOff.y), 0.0, 1.0)).rgb
                ) * 0.25;
                float hi = smoothstep(0.45, 1.0, dot(bloom, vec3(0.299, 0.587, 0.114)));
                rgb += bloom * hi * (uGlow * 0.85);
              }

              // Shadows lift / crush
              float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
              float shadowMask = 1.0 - smoothstep(0.0, 0.55, luma);
              rgb += vec3(uShadows * 0.24 * shadowMask);

              // Brightness & Contrast
              rgb += vec3(uBrightness);
              rgb = (rgb - 0.5) * uContrast + 0.5;

              // Temperature (warm / cool)
              rgb.r += uTemperature * 0.12;
              rgb.b -= uTemperature * 0.12;

              // Saturation & Black/White
              float gray = dot(rgb, vec3(0.299, 0.587, 0.114));
              rgb = mix(vec3(gray), rgb, uSaturation);
              if (uBw > 0.5) {
                float bw = dot(clamp(rgb, 0.0, 1.0), vec3(0.299, 0.587, 0.114));
                rgb = vec3((bw - 0.5) * 1.12 + 0.5);
              }

              // Vintage sepia fade
              if (uVintage > 0.01) {
                vec3 sepia = vec3(
                  dot(rgb, vec3(0.393, 0.769, 0.189)),
                  dot(rgb, vec3(0.349, 0.686, 0.168)),
                  dot(rgb, vec3(0.272, 0.534, 0.131))
                );
                rgb = mix(rgb, sepia * 0.94 + vec3(0.03, 0.02, 0.01), uVintage * 0.85);
              }

              // Cinematic looks (1=Teal&Orange, 2=Noir, 3=Golden Hour, 4=Cyber Neon, 5=Matte Film)
              if (uCinematicLook > 0.5 && uCinematicLook < 1.5) {
                float l = dot(clamp(rgb, 0.0, 1.0), vec3(0.299, 0.587, 0.114));
                vec3 teal = vec3(0.06, 0.24, 0.30);
                vec3 orange = vec3(1.05, 0.76, 0.48);
                vec3 graded = mix(rgb + teal * (1.0 - l) * 0.45, rgb * orange, l * 0.32);
                rgb = mix(rgb, graded, 0.72);
              } else if (uCinematicLook >= 1.5 && uCinematicLook < 2.5) {
                float n = dot(clamp(rgb, 0.0, 1.0), vec3(0.299, 0.587, 0.114));
                rgb = vec3(smoothstep(0.08, 0.92, n));
              } else if (uCinematicLook >= 2.5 && uCinematicLook < 3.5) {
                rgb = rgb * vec3(1.12, 1.01, 0.84) + vec3(0.04, 0.02, -0.02);
              } else if (uCinematicLook >= 3.5 && uCinematicLook < 4.5) {
                rgb = rgb * vec3(1.08, 0.88, 1.22) + vec3(0.02, -0.02, 0.08);
              } else if (uCinematicLook >= 4.5) {
                rgb = clamp(rgb, 0.0, 1.0) * 0.88 + vec3(0.06, 0.055, 0.065);
              }

              // Procedural Lens Flare
              if (uLensFlare > 0.01) {
                vec2 lightPos = vec2(0.78, 0.78);
                float d = length(vUv - lightPos);
                float halo = exp(-d * 4.5) * 0.9;
                float streak = exp(-abs(vUv.y - lightPos.y) * 28.0) * exp(-abs(vUv.x - lightPos.x) * 2.2) * 0.65;
                float ghost = exp(-length(vUv - vec2(0.32, 0.32)) * 9.0) * 0.35;
                rgb += (vec3(1.0, 0.85, 0.62) * (halo + streak) + vec3(0.45, 0.80, 1.0) * ghost) * uLensFlare;
              }

              // Film Grain
              if (uFilmGrain > 0.01) {
                float noise = (rand(vUv * 512.0) - 0.5) * (0.24 * uFilmGrain);
                rgb += vec3(noise);
              }

              // Vignette
              if (uVignette > 0.01) {
                float dist = distance(vUv, vec2(0.5));
                float vig = smoothstep(0.85, 0.25, dist);
                rgb *= mix(1.0, vig, uVignette * 0.85);
              }

              rgb = clamp(rgb, 0.0, 1.0) * uOpacity;
              gl_FragColor = vec4(rgb, base.a);
            }
        """
    }
}
