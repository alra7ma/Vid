package com.vidiohatak.ui.components

import kotlin.math.max

object SliderSafety {

    fun safeSliderRange(
        start: Float,
        end: Float,
        fallbackStart: Float = 0f,
        fallbackEnd: Float = 1f
    ): ClosedFloatingPointRange<Float> {
        val s = if (start.isFinite()) start else fallbackStart
        val e = if (end.isFinite()) end else fallbackEnd
        return if (e > s) s..e else s..(s + 1f)
    }

    fun safeSliderValue(
        value: Float,
        range: ClosedFloatingPointRange<Float>
    ): Float {
        val clean = if (value.isFinite()) value else range.start
        return clean.coerceIn(range.start, range.endInclusive)
    }

    fun safeClosedRange(
        start: Float,
        end: Float,
        bounds: ClosedFloatingPointRange<Float>
    ): ClosedFloatingPointRange<Float> {
        val minB = if (bounds.start.isFinite()) bounds.start else 0f
        val maxB = if (bounds.endInclusive.isFinite() && bounds.endInclusive > minB) bounds.endInclusive else minB + 1f
        val s = (if (start.isFinite()) start else minB).coerceIn(minB, maxB)
        val e = max(s, (if (end.isFinite()) end else maxB).coerceIn(minB, maxB))
        return s..e
    }

    fun safeProgressFraction(value: Float): Float {
        if (!value.isFinite()) return 0f
        return value.coerceIn(0f, 1f)
    }

    fun safeProgressFraction(numerator: Number, denominator: Number): Float {
        val den = denominator.toFloat()
        if (!den.isFinite() || den <= 0f) return 0f
        val num = numerator.toFloat()
        if (!num.isFinite()) return 0f
        return (num / den).coerceIn(0f, 1f)
    }
}
