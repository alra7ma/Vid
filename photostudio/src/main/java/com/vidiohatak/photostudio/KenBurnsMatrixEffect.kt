package com.vidiohatak.photostudio

import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import com.vidiohatak.domain.KenBurnsConfig
import com.vidiohatak.domain.KenBurnsEffectType

data class KenBurnsFrameTransform(
    val scale: Float,
    val translateX: Float,
    val translateY: Float
)

object KenBurnsMath {

    fun endpointsFor(config: KenBurnsConfig): Pair<Triple<Float, Float, Float>, Triple<Float, Float, Float>> {
        return when (config.type) {
            KenBurnsEffectType.NONE -> Triple(1.0f, 0.5f, 0.5f) to Triple(1.0f, 0.5f, 0.5f)
            KenBurnsEffectType.ZOOM_IN -> Triple(1.0f, 0.5f, 0.5f) to Triple(1.22f, 0.5f, 0.5f)
            KenBurnsEffectType.ZOOM_OUT -> Triple(1.22f, 0.5f, 0.5f) to Triple(1.0f, 0.5f, 0.5f)
            KenBurnsEffectType.PAN_RIGHT -> Triple(1.16f, 0.38f, 0.5f) to Triple(1.16f, 0.62f, 0.5f)
            KenBurnsEffectType.PAN_LEFT -> Triple(1.16f, 0.62f, 0.5f) to Triple(1.16f, 0.38f, 0.5f)
            KenBurnsEffectType.PAN_UP -> Triple(1.16f, 0.5f, 0.62f) to Triple(1.16f, 0.5f, 0.38f)
            KenBurnsEffectType.PAN_DOWN -> Triple(1.16f, 0.5f, 0.38f) to Triple(1.16f, 0.5f, 0.62f)
            KenBurnsEffectType.CUSTOM -> {
                Triple(config.startScale.coerceIn(1f, 2f), config.startX.coerceIn(0f, 1f), config.startY.coerceIn(0f, 1f)) to
                    Triple(config.endScale.coerceIn(1f, 2f), config.endX.coerceIn(0f, 1f), config.endY.coerceIn(0f, 1f))
            }
        }
    }

    fun evaluateAtFraction(config: KenBurnsConfig, fraction: Float): KenBurnsFrameTransform {
        val t = fraction.coerceIn(0f, 1f)
        val (start, end) = endpointsFor(config)
        val scale = start.first + (end.first - start.first) * t
        val focusX = start.second + (end.second - start.second) * t
        val focusY = start.third + (end.third - start.third) * t
        // Convert [0..1] focus offset into NDC translation scaled safely inside zoom headroom
        val maxShift = (scale - 1f).coerceAtLeast(0f)
        val tx = ((0.5f - focusX) * 2f) * maxShift
        val ty = ((focusY - 0.5f) * 2f) * maxShift
        return KenBurnsFrameTransform(scale = scale, translateX = tx, translateY = ty)
    }
}

@OptIn(UnstableApi::class)
class KenBurnsMatrixEffect(
    private val config: KenBurnsConfig,
    private val slideDurationUs: Long
) : MatrixTransformation {

    private val matrix = Matrix()
    private val safeDurUs = slideDurationUs.coerceAtLeast(250_000L)

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        matrix.reset()
        if (config.type == KenBurnsEffectType.NONE) return matrix
        val t = (presentationTimeUs.toFloat() / safeDurUs.toFloat()).coerceIn(0f, 1f)
        val frame = KenBurnsMath.evaluateAtFraction(config, t)
        matrix.postScale(frame.scale, frame.scale)
        matrix.postTranslate(frame.translateX, frame.translateY)
        return matrix
    }
}
