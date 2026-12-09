package com.vidiohatak.videoeditor

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import com.vidiohatak.domain.SpeedCurvePreset
import com.vidiohatak.domain.VideoSpeedConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

object SpeedCurveEvaluator {

    fun computeSpeedAtFraction(config: VideoSpeedConfig, fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        val target = config.speedMultiplier.coerceIn(0.25f, 4.0f)
        val raw = when (config.curvePreset) {
            SpeedCurvePreset.CONSTANT -> target
            SpeedCurvePreset.RAMP_UP -> lerp(0.55f, target, t * t)
            SpeedCurvePreset.RAMP_DOWN -> lerp(target, 0.50f, t)
            SpeedCurvePreset.PULSE_FAST -> {
                val bell = sin(t * PI).toFloat()
                lerp(0.85f, maxOf(1.25f, target), bell)
            }
            SpeedCurvePreset.EASE_WAVE -> {
                val smooth = (1f - kotlin.math.cos(t * 2f * PI).toFloat()) * 0.5f
                lerp(0.75f, target, smooth)
            }
            SpeedCurvePreset.CUSTOM_CURVE -> {
                val s0 = config.startSpeed.coerceIn(0.25f, 4.0f)
                val s1 = config.midSpeed.coerceIn(0.25f, 4.0f)
                val s2 = config.endSpeed.coerceIn(0.25f, 4.0f)
                if (t < 0.5f) lerp(s0, s1, t * 2f) else lerp(s1, s2, (t - 0.5f) * 2f)
            }
        }
        return raw.coerceIn(0.25f, 4.0f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

@OptIn(UnstableApi::class)
class CurveSpeedProvider(
    private val config: VideoSpeedConfig,
    clipDurationUs: Long
) : SpeedProvider {

    private val durationUs = clipDurationUs.coerceAtLeast(100_000L)
    private val stepUs = (durationUs / 16L).coerceIn(50_000L, 500_000L)

    override fun getSpeed(timeUs: Long): Float {
        val fraction = (timeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
        return SpeedCurveEvaluator.computeSpeedAtFraction(config, fraction)
    }

    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
        if (config.curvePreset == SpeedCurvePreset.CONSTANT) return C.TIME_UNSET
        val next = ((timeUs / stepUs) + 1L) * stepUs
        return if (next >= durationUs) C.TIME_UNSET else next
    }

    fun isIdentity(): Boolean {
        return config.curvePreset == SpeedCurvePreset.CONSTANT &&
            abs(config.speedMultiplier - 1.0f) < 0.02f
    }
}
