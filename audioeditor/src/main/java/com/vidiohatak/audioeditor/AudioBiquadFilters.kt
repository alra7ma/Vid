package com.vidiohatak.audioeditor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class BiquadStereoFilter(
    private val b0: Float,
    private val b1: Float,
    private val b2: Float,
    private val a1: Float,
    private val a2: Float
) {
    private var xl1 = 0f
    private var xl2 = 0f
    private var yl1 = 0f
    private var yl2 = 0f

    private var xr1 = 0f
    private var xr2 = 0f
    private var yr1 = 0f
    private var yr2 = 0f

    fun processInPlace(left: FloatArray, right: FloatArray) {
        for (i in left.indices) {
            val xl = left[i]
            val yl = b0 * xl + b1 * xl1 + b2 * xl2 - a1 * yl1 - a2 * yl2
            xl2 = xl1; xl1 = xl; yl2 = yl1; yl1 = yl
            left[i] = yl

            val xr = right[i]
            val yr = b0 * xr + b1 * xr1 + b2 * xr2 - a1 * yr1 - a2 * yr2
            xr2 = xr1; xr1 = xr; yr2 = yr1; yr1 = yr
            right[i] = yr
        }
    }

    fun processMonoSample(x: Float): Float {
        val y = b0 * x + b1 * xl1 + b2 * xl2 - a1 * yl1 - a2 * yl2
        xl2 = xl1; xl1 = x; yl2 = yl1; yl1 = y
        return y
    }

    companion object {
        fun peakingEq(sampleRate: Int, freqHz: Float, q: Float, gainDb: Float): BiquadStereoFilter {
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val alpha = sin(w0) / (2f * q)
            val cosW0 = cos(w0)
            val a0 = 1f + alpha / a
            return BiquadStereoFilter(
                b0 = (1f + alpha * a) / a0,
                b1 = (-2f * cosW0) / a0,
                b2 = (1f - alpha * a) / a0,
                a1 = (-2f * cosW0) / a0,
                a2 = (1f - alpha / a) / a0
            )
        }

        fun notch(sampleRate: Int, freqHz: Float, q: Float = 14f): BiquadStereoFilter {
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val alpha = sin(w0) / (2f * q)
            val cosW0 = cos(w0)
            val a0 = 1f + alpha
            return BiquadStereoFilter(
                b0 = 1f / a0,
                b1 = (-2f * cosW0) / a0,
                b2 = 1f / a0,
                a1 = (-2f * cosW0) / a0,
                a2 = (1f - alpha) / a0
            )
        }

        fun highPass(sampleRate: Int, freqHz: Float, q: Float = 0.707f): BiquadStereoFilter {
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val a0 = 1f + alpha
            return BiquadStereoFilter(
                b0 = ((1f + cosW0) / 2f) / a0,
                b1 = (-(1f + cosW0)) / a0,
                b2 = ((1f + cosW0) / 2f) / a0,
                a1 = (-2f * cosW0) / a0,
                a2 = (1f - alpha) / a0
            )
        }

        fun bandPass(sampleRate: Int, freqHz: Float, q: Float = 2.0f): BiquadStereoFilter {
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val a0 = 1f + alpha
            return BiquadStereoFilter(
                b0 = alpha / a0,
                b1 = 0f,
                b2 = -alpha / a0,
                a1 = (-2f * cosW0) / a0,
                a2 = (1f - alpha) / a0
            )
        }

        fun applyDeEsser(left: FloatArray, right: FloatArray, sampleRate: Int, strength: Float) {
            if (strength <= 0.01f || left.isEmpty()) return
            val sibilanceDetectorL = bandPass(sampleRate, 6500f, q = 1.8f)
            val sibilanceDetectorR = bandPass(sampleRate, 6500f, q = 1.8f)
            var env = 0f
            val threshold = 0.08f * (1.2f - strength * 0.7f)
            val attack = 0.12f
            val release = 0.01f
            for (i in left.indices) {
                val sibL = sibilanceDetectorL.processMonoSample(left[i])
                val sibR = sibilanceDetectorR.processMonoSample(right[i])
                val level = maxOf(abs(sibL), abs(sibR))
                env = if (level > env) env + (level - env) * attack else env + (level - env) * release
                if (env > threshold) {
                    val over = (env - threshold) / (env + 1e-6f)
                    val atten = (1f - over * strength * 0.65f).coerceIn(0.25f, 1f)
                    left[i] = left[i] - sibL * (1f - atten)
                    right[i] = right[i] - sibR * (1f - atten)
                }
            }
        }
    }
}
