package com.vidiohatak.audioeditor

import com.vidiohatak.domain.AudioAnalysisMetrics
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

object AudioWaveformAndMetrics {

    fun extractWaveformPeaks(stereoPcm: ShortArray, bucketCount: Int = 100): List<Float> {
        val frames = stereoPcm.size / 2
        if (frames <= 0 || bucketCount <= 0) return emptyList()
        val actualBuckets = minOf(bucketCount, frames)
        val out = ArrayList<Float>(actualBuckets)
        val step = frames.toFloat() / actualBuckets.toFloat()
        for (b in 0 until actualBuckets) {
            val start = (b * step).toInt().coerceIn(0, frames - 1)
            val end = ((b + 1) * step).toInt().coerceIn(start + 1, frames)
            var maxAbs = 0
            val stride = maxOf(1, (end - start) / 64)
            var i = start
            while (i < end) {
                val l = abs(stereoPcm[i * 2].toInt())
                val r = abs(stereoPcm[i * 2 + 1].toInt())
                val m = maxOf(l, r)
                if (m > maxAbs) maxAbs = m
                i += stride
            }
            out.add((maxAbs / 32768f).coerceIn(0f, 1f))
        }
        return out
    }

    fun analyzeMetrics(stereoPcm: ShortArray): AudioAnalysisMetrics {
        if (stereoPcm.isEmpty()) {
            return AudioAnalysisMetrics(peakDb = -90f, rmsDb = -90f, estimatedLufs = -70f, clippingSamples = 0)
        }
        var maxSample = 0f
        var sumSq = 0.0
        var clips = 0
        for (s in stereoPcm) {
            val f = s / 32768f
            val af = abs(f)
            if (af > maxSample) maxSample = af
            if (abs(s.toInt()) >= 32765) clips++
            sumSq += (f * f).toDouble()
        }
        val rms = sqrt(sumSq / stereoPcm.size.toDouble()).toFloat().coerceAtLeast(1e-5f)
        val peakDb = (20.0 * log10(maxSample.coerceAtLeast(1e-5f).toDouble())).toFloat()
        val rmsDb = (20.0 * log10(rms.toDouble())).toFloat()
        // Approximate K-weighted LUFS offset for typical program material
        val lufs = (rmsDb - 0.691f).coerceIn(-70f, 0f)
        return AudioAnalysisMetrics(
            peakDb = peakDb,
            rmsDb = rmsDb,
            estimatedLufs = lufs,
            clippingSamples = clips
        )
    }
}
