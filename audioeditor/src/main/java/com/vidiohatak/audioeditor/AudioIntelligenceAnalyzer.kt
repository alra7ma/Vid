package com.vidiohatak.audioeditor

import com.vidiohatak.domain.AudioIntelligenceReport
import com.vidiohatak.domain.RecordingSplitSegment
import com.vidiohatak.domain.RepeatedAudioSection
import com.vidiohatak.domain.SilenceRegion
import com.vidiohatak.domain.SuggestedCutPoint
import com.vidiohatak.domain.SuggestedTransitionPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Real Music Information Retrieval (MIR) & DSP Audio Intelligence Analyzer.
 * Computes BPM, beat grid, silence regions, recording auto-splits, repeated chorus/section similarity,
 * music intro/outro bounds, and beat/silence-aligned cut & transition suggestions.
 */
object AudioIntelligenceAnalyzer {

    fun analyze(
        stereoPcm: ShortArray,
        sampleRate: Int,
        sourceTitle: String
    ): AudioIntelligenceReport {
        val framesCount = stereoPcm.size / 2
        val durationMs = ((framesCount.toLong() * 1000L) / sampleRate.coerceAtLeast(1))
        if (framesCount < sampleRate / 4) {
            return AudioIntelligenceReport(
                sourceTitle = sourceTitle,
                durationMs = durationMs,
                estimatedBpm = 0f,
                bpmConfidence = 0f,
                beatTimestampsMs = emptyList(),
                rhythmMeterLabel = "المقطع قصير جداً لتحليل الإيقاع",
                musicIntroStartMs = 0L,
                musicOutroEndMs = durationMs,
                silenceRegions = emptyList(),
                splitSegments = emptyList(),
                repeatedSections = emptyList(),
                suggestedCuts = emptyList(),
                suggestedTransitions = emptyList()
            )
        }

        // Convert to normalized mono float
        val mono = FloatArray(framesCount) { i ->
            ((stereoPcm[i * 2].toInt() + stereoPcm[i * 2 + 1].toInt()) * 0.5f) / 32768f
        }

        // 1. Silence Regions + Music Start / End (25 ms frame step)
        val winFrames = (sampleRate * 25) / 1000
        val numEnvFrames = framesCount / winFrames
        val frameRmsDb = FloatArray(numEnvFrames) { idx ->
            val start = idx * winFrames
            var sumSq = 0.0
            for (k in start until (start + winFrames)) {
                val v = mono[k].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / winFrames.toDouble()).coerceAtLeast(1e-6)
            (20.0 * log10(rms)).toFloat()
        }

        val silenceRegions = detectSilenceRegions(frameRmsDb, stepMs = 25L, thresholdDb = -40f, minSilenceMs = 350L, totalDurationMs = durationMs)
        val (musicStartMs, musicEndMs) = detectMusicBounds(frameRmsDb, stepMs = 25L, durationMs = durationMs)

        // 2. Recording Auto-Split Segments around silence regions
        val splitSegments = buildSplitSegments(silenceRegions, musicStartMs, musicEndMs, durationMs)

        // 3. BPM & Beat Detection via FFT Spectral Flux + Tempo Autocorrelation + Beat DP
        val (bpm, bpmConfidence, beatsMs) = detectTempoAndBeats(mono, sampleRate)
        val rhythmLabel = when {
            bpm <= 0f || bpmConfidence < 0.14f -> "كلامي / حر بدون نبض موسيقي منتظم"
            bpm < 85f -> "إيقاع هادئ / بطيء (${bpm.roundToInt()} BPM)"
            bpm <= 125f -> "إيقاع متوسط متوازن (${bpm.roundToInt()} BPM)"
            else -> "إيقاع سريع / نشط (${bpm.roundToInt()} BPM)"
        }

        // 4. Repeated Sections via 24-band spectral cosine self-similarity
        val repeatedSections = detectRepeatedSections(mono, sampleRate, durationMs)

        // 5. Cut & Transition Suggestions aligned to silences, intros/outros, and phrase downbeats
        val cuts = buildSuggestedCuts(silenceRegions, musicStartMs, musicEndMs, beatsMs, repeatedSections, durationMs)
        val transitions = buildSuggestedTransitions(silenceRegions, musicStartMs, musicEndMs, repeatedSections, beatsMs)

        return AudioIntelligenceReport(
            sourceTitle = sourceTitle,
            durationMs = durationMs,
            estimatedBpm = bpm,
            bpmConfidence = bpmConfidence,
            beatTimestampsMs = beatsMs,
            rhythmMeterLabel = rhythmLabel,
            musicIntroStartMs = musicStartMs,
            musicOutroEndMs = musicEndMs,
            silenceRegions = silenceRegions,
            splitSegments = splitSegments,
            repeatedSections = repeatedSections,
            suggestedCuts = cuts,
            suggestedTransitions = transitions
        )
    }

    private fun detectSilenceRegions(
        frameRmsDb: FloatArray,
        stepMs: Long,
        thresholdDb: Float,
        minSilenceMs: Long,
        totalDurationMs: Long
    ): List<SilenceRegion> {
        val out = ArrayList<SilenceRegion>()
        var silentStart = -1L
        for (i in frameRmsDb.indices) {
            val isSilent = frameRmsDb[i] < thresholdDb
            if (isSilent && silentStart < 0L) {
                silentStart = i * stepMs
            } else if (!isSilent && silentStart >= 0L) {
                val endMs = i * stepMs
                val dur = endMs - silentStart
                if (dur >= minSilenceMs) {
                    out.add(SilenceRegion(silentStart, endMs, dur))
                }
                silentStart = -1L
            }
        }
        if (silentStart >= 0L) {
            val dur = totalDurationMs - silentStart
            if (dur >= minSilenceMs) {
                out.add(SilenceRegion(silentStart, totalDurationMs, dur))
            }
        }
        return out
    }

    private fun detectMusicBounds(
        frameRmsDb: FloatArray,
        stepMs: Long,
        durationMs: Long
    ): Pair<Long, Long> {
        if (frameRmsDb.isEmpty()) return 0L to durationMs
        val firstActive = frameRmsDb.indexOfFirst { it > -36f }
        val lastActive = frameRmsDb.indexOfLast { it > -38f }
        val startMs = if (firstActive >= 0) firstActive * stepMs else 0L
        val endMs = if (lastActive >= 0) ((lastActive + 1) * stepMs).coerceAtMost(durationMs) else durationMs
        return startMs to max(startMs, endMs)
    }

    private fun buildSplitSegments(
        silences: List<SilenceRegion>,
        musicStartMs: Long,
        musicEndMs: Long,
        durationMs: Long
    ): List<RecordingSplitSegment> {
        if (durationMs <= 0L) return emptyList()
        val internalSilences = silences.filter { it.startMs > 250L && it.endMs < durationMs - 250L }
        if (internalSilences.isEmpty()) {
            val end = if (musicEndMs > musicStartMs + 500L) musicEndMs else durationMs
            return listOf(
                RecordingSplitSegment(
                    index = 1,
                    label = "المقطع الرئيسي 1",
                    startMs = musicStartMs,
                    endMs = end,
                    durationMs = end - musicStartMs
                )
            )
        }
        val segments = ArrayList<RecordingSplitSegment>()
        var cursor = musicStartMs
        var idx = 1
        for (s in internalSilences) {
            if (s.startMs - cursor >= 400L) {
                segments.add(
                    RecordingSplitSegment(
                        index = idx,
                        label = "مقطع $idx",
                        startMs = cursor,
                        endMs = s.startMs,
                        durationMs = s.startMs - cursor
                    )
                )
                idx++
            }
            cursor = max(cursor, s.endMs)
        }
        val finalEnd = max(cursor, musicEndMs)
        if (finalEnd - cursor >= 400L) {
            segments.add(
                RecordingSplitSegment(
                    index = idx,
                    label = "مقطع $idx",
                    startMs = cursor,
                    endMs = finalEnd,
                    durationMs = finalEnd - cursor
                )
            )
        }
        return segments
    }

    private fun detectTempoAndBeats(
        mono: FloatArray,
        sampleRate: Int
    ): Triple<Float, Float, List<Long>> {
        val nFft = 1024
        val hop = 512
        if (mono.size < nFft * 4) return Triple(0f, 0f, emptyList())

        val numFrames = ((mono.size - nFft) / hop) + 1
        val window = MixedRadixFft.periodicHannWindow(nFft)
        val fft = MixedRadixFft(nFft)
        val bins = nFft / 2 + 1

        val prevMag = FloatArray(bins)
        val onsetEnv = FloatArray(numFrames)
        val real = DoubleArray(nFft)
        val imag = DoubleArray(nFft)

        for (f in 0 until numFrames) {
            val offset = f * hop
            for (i in 0 until nFft) {
                real[i] = (mono[offset + i] * window[i]).toDouble()
                imag[i] = 0.0
            }
            fft.fft(real, imag, inverse = false)
            var flux = 0.0
            for (b in 1 until bins) {
                val mag = ln(1.0 + 10.0 * sqrt(real[b] * real[b] + imag[b] * imag[b])).toFloat()
                val diff = mag - prevMag[b]
                if (diff > 0f) flux += diff
                prevMag[b] = mag
            }
            onsetEnv[f] = flux.toFloat()
        }

        // Remove local moving average & rectify onset strength
        val smooth = FloatArray(numFrames)
        val halfWin = 6
        for (i in 0 until numFrames) {
            var sum = 0f
            var cnt = 0
            for (j in max(0, i - halfWin)..minOf(numFrames - 1, i + halfWin)) {
                sum += onsetEnv[j]
                cnt++
            }
            val mean = sum / cnt.coerceAtLeast(1)
            smooth[i] = (onsetEnv[i] - mean).coerceAtLeast(0f)
        }

        // Check total onset variance so flat/silent tracks report low rhythm confidence
        val totalOnset = smooth.sum()
        if (totalOnset < 1e-3f) return Triple(0f, 0f, emptyList())

        val framesPerSec = sampleRate.toDouble() / hop.toDouble()
        val minLag = ((60.0 / 190.0) * framesPerSec).roundToInt().coerceAtLeast(4)
        val maxLag = ((60.0 / 60.0) * framesPerSec).roundToInt().coerceAtMost(numFrames / 2)
        if (maxLag <= minLag) return Triple(0f, 0f, emptyList())

        val acf = DoubleArray(maxLag + 1)
        var zeroLagEnergy = 0.0
        for (i in 0 until numFrames) zeroLagEnergy += smooth[i] * smooth[i]
        if (zeroLagEnergy <= 1e-6) return Triple(0f, 0f, emptyList())

        var bestLag = minLag
        var bestScore = -1.0
        var bestRawNorm = 0.0

        for (lag in minLag..maxLag) {
            var sum = 0.0
            val count = numFrames - lag
            for (i in 0 until count) {
                sum += smooth[i] * smooth[i + lag]
            }
            // Normalized correlation + soft Gaussian tempo prior around 115 BPM
            val rawNorm = sum / (zeroLagEnergy * (count.toDouble() / numFrames.toDouble())).coerceAtLeast(1e-6)
            val candBpm = (60.0 * framesPerSec) / lag.toDouble()
            val logDiff = ln(candBpm / 115.0) / 0.55
            val prior = exp(-0.5 * logDiff * logDiff)
            val weighted = rawNorm * (0.7 + 0.3 * prior)
            acf[lag] = weighted
            if (weighted > bestScore) {
                bestScore = weighted
                bestLag = lag
                bestRawNorm = rawNorm
            }
        }

        // Parabolic refinement around bestLag
        val refinedLag = if (bestLag in (minLag + 1) until maxLag) {
            val y1 = acf[bestLag - 1]
            val y2 = acf[bestLag]
            val y3 = acf[bestLag + 1]
            val denom = 2.0 * (2.0 * y2 - y1 - y3)
            if (abs(denom) > 1e-9) bestLag + ((y3 - y1) / denom).coerceIn(-0.5, 0.5) else bestLag.toDouble()
        } else {
            bestLag.toDouble()
        }

        val estimatedBpm = ((60.0 * framesPerSec) / refinedLag).toFloat()
        val confidence = bestRawNorm.toFloat().coerceIn(0f, 1f)

        // Dynamic programming beat tracker along smooth onset curve
        val periodFrames = refinedLag.roundToInt().coerceAtLeast(minLag)
        val dpScore = DoubleArray(numFrames)
        val backPtr = IntArray(numFrames) { -1 }
        val lambda = 1.6

        for (t in 0 until numFrames) {
            var bestPrevScore = 0.0
            var bestPrev = -1
            val startP = (t - (periodFrames * 1.45).roundToInt()).coerceAtLeast(0)
            val endP = (t - (periodFrames * 0.55).roundToInt()).coerceAtLeast(-1)
            for (p in startP..endP) {
                val dt = (t - p).toDouble()
                val ratio = ln(dt / refinedLag)
                val penalty = lambda * ratio * ratio
                val cand = dpScore[p] - penalty
                if (cand > bestPrevScore) {
                    bestPrevScore = cand
                    bestPrev = p
                }
            }
            dpScore[t] = smooth[t].toDouble() + bestPrevScore
            backPtr[t] = bestPrev
        }

        var endIdx = 0
        for (t in max(0, numFrames - periodFrames * 2) until numFrames) {
            if (dpScore[t] > dpScore[endIdx]) endIdx = t
        }
        val beatFrames = ArrayList<Int>()
        var cur = endIdx
        while (cur >= 0) {
            beatFrames.add(cur)
            cur = backPtr[cur]
        }
        beatFrames.reverse()

        val beatsMs = beatFrames.map { f ->
            ((f.toLong() * hop.toLong() * 1000L) / sampleRate.toLong())
        }
        return Triple(estimatedBpm, confidence, beatsMs)
    }

    private fun detectRepeatedSections(
        mono: FloatArray,
        sampleRate: Int,
        durationMs: Long
    ): List<RepeatedAudioSection> {
        // Compute 24-band spectral energy vectors every 0.5s, group into 2.0s blocks
        if (durationMs < 8_000L) return emptyList()
        val stepFrames = sampleRate / 2 // 0.5s
        val numSteps = mono.size / stepFrames
        if (numSteps < 16) return emptyList()

        val nFft = 2048
        val fft = MixedRadixFft(nFft)
        val window = MixedRadixFft.periodicHannWindow(nFft)
        val bands = 24
        val stepVecs = Array(numSteps) { FloatArray(bands) }
        val real = DoubleArray(nFft)
        val imag = DoubleArray(nFft)

        for (s in 0 until numSteps) {
            val start = (s * stepFrames).coerceAtMost(mono.size - nFft)
            for (i in 0 until nFft) {
                real[i] = (mono[start + i] * window[i]).toDouble()
                imag[i] = 0.0
            }
            fft.fft(real, imag, inverse = false)
            val maxBin = nFft / 2
            for (b in 0 until bands) {
                val bStart = 1 + (b * (maxBin - 1)) / bands
                val bEnd = 1 + ((b + 1) * (maxBin - 1)) / bands
                var e = 0.0
                for (k in bStart until bEnd) {
                    e += real[k] * real[k] + imag[k] * imag[k]
                }
                stepVecs[s][b] = ln(1.0 + e).toFloat()
            }
        }

        // Group into 4-step (2.0s) normalized feature vectors
        val blockLen = 4
        val numBlocks = numSteps - blockLen + 1
        val blockVecs = Array(numBlocks) { b ->
            val v = FloatArray(bands)
            for (k in 0 until blockLen) {
                for (d in 0 until bands) v[d] += stepVecs[b + k][d]
            }
            var normSq = 0.0
            for (d in 0 until bands) normSq += v[d] * v[d]
            val norm = sqrt(normSq).toFloat().coerceAtLeast(1e-6f)
            for (d in 0 until bands) v[d] /= norm
            v
        }

        // Look for non-overlapping blocks >= 4.0s apart (8 steps) with cosine sim >= 0.90
        val minGapSteps = 8
        val pairs = ArrayList<Pair<Int, Int>>()
        val pairSims = HashMap<Long, Float>()
        for (i in 0 until numBlocks - minGapSteps) {
            var bestJ = -1
            var bestSim = 0.90f
            for (j in (i + minGapSteps) until numBlocks) {
                var dot = 0f
                for (d in 0 until bands) dot += blockVecs[i][d] * blockVecs[j][d]
                if (dot > bestSim) {
                    bestSim = dot
                    bestJ = j
                }
            }
            if (bestJ >= 0) {
                pairs.add(i to bestJ)
                pairSims[(i.toLong() shl 20) or bestJ.toLong()] = bestSim
            }
        }
        if (pairs.isEmpty()) return emptyList()

        // Merge contiguous matching blocks
        val sections = ArrayList<RepeatedAudioSection>()
        var grpIdx = 1
        var runStartI = pairs[0].first
        var runStartJ = pairs[0].second
        var prevI = runStartI
        var prevJ = runStartJ
        var simSum = pairSims[(runStartI.toLong() shl 20) or runStartJ.toLong()] ?: 0.9f
        var simCount = 1

        fun flushRun() {
            val stepsCount = (prevI - runStartI) + blockLen
            if (stepsCount >= 6) { // >= 3.0 seconds
                sections.add(
                    RepeatedAudioSection(
                        groupLabel = "مقطع متكرر $grpIdx",
                        firstStartMs = runStartI * 500L,
                        firstEndMs = (runStartI + stepsCount) * 500L,
                        matchStartMs = runStartJ * 500L,
                        matchEndMs = (runStartJ + stepsCount) * 500L,
                        similarityScore = (simSum / simCount).coerceIn(0f, 1f)
                    )
                )
                grpIdx++
            }
        }

        for (idx in 1 until pairs.size) {
            val (ci, cj) = pairs[idx]
            val sim = pairSims[(ci.toLong() shl 20) or cj.toLong()] ?: 0.9f
            if (ci <= prevI + 2 && abs(cj - prevJ) <= 2) {
                prevI = ci
                prevJ = cj
                simSum += sim
                simCount++
            } else {
                flushRun()
                runStartI = ci
                runStartJ = cj
                prevI = ci
                prevJ = cj
                simSum = sim
                simCount = 1
            }
        }
        flushRun()
        return sections.take(6)
    }

    private fun buildSuggestedCuts(
        silences: List<SilenceRegion>,
        musicStartMs: Long,
        musicEndMs: Long,
        beatsMs: List<Long>,
        repeated: List<RepeatedAudioSection>,
        durationMs: Long
    ): List<SuggestedCutPoint> {
        val cuts = ArrayList<SuggestedCutPoint>()
        if (musicStartMs > 250L) {
            cuts.add(SuggestedCutPoint(musicStartMs, "إزالة الصمت الابتدائي عند بداية الصوت", 0.95f))
        }
        silences.filter { it.startMs > 500L && it.endMs < durationMs - 500L }
            .take(5)
            .forEach { s ->
                val mid = (s.startMs + s.endMs) / 2L
                cuts.add(SuggestedCutPoint(mid, "نقطة قص نظيفة وسط فترة صمت (${s.durationMs} مللي ثانية)", 0.92f))
            }
        // Musical phrase boundaries every 16 beats
        beatsMs.filterIndexed { index, _ -> index > 0 && index % 16 == 0 }
            .take(4)
            .forEach { beatMs ->
                cuts.add(SuggestedCutPoint(beatMs, "رأس جملة إيقاعية (كل 16 نبضة)", 0.80f))
            }
        repeated.firstOrNull()?.let { rep ->
            cuts.add(SuggestedCutPoint(rep.matchStartMs, "بداية المقطع المتكرر (${rep.groupLabel})", 0.85f))
        }
        if (musicEndMs in 1000L until (durationMs - 300L)) {
            cuts.add(SuggestedCutPoint(musicEndMs, "قص ذيل الصمت بعد نهاية الموسيقى", 0.94f))
        }
        return cuts.distinctBy { it.timestampMs / 300L }.sortedBy { it.timestampMs }
    }

    private fun buildSuggestedTransitions(
        silences: List<SilenceRegion>,
        musicStartMs: Long,
        musicEndMs: Long,
        repeated: List<RepeatedAudioSection>,
        beatsMs: List<Long>
    ): List<SuggestedTransitionPoint> {
        val out = ArrayList<SuggestedTransitionPoint>()
        if (musicStartMs > 0L) {
            out.add(SuggestedTransitionPoint(musicStartMs, "تدرج دخول (Fade In 500ms)", "تمهيد ناعم عند دخول الصوت"))
        }
        silences.take(3).forEach { s ->
            out.add(SuggestedTransitionPoint(s.startMs, "تلاشي متداخل قصير (Crossfade 350ms)", "وصل طبيعي بين جملتين يفصل بينهما صمت"))
        }
        repeated.take(2).forEach { rep ->
            out.add(SuggestedTransitionPoint(rep.matchStartMs, "انتقال إيقاعي عند التكرار (Beat Whip / Crossfade)", "مزامنة الانتقال مع بداية ${rep.groupLabel}"))
        }
        if (beatsMs.size >= 8) {
            out.add(SuggestedTransitionPoint(beatsMs[8], "قطع على النبضة (Beat Cut)", "مزامنة المشهد أو اللقطة مع الضربة الثامنة"))
        }
        if (musicEndMs > 500L) {
            out.add(SuggestedTransitionPoint((musicEndMs - 800L).coerceAtLeast(0L), "تدرج خروج (Fade Out 800ms)", "خاتمة هادئة عند نهاية المسار"))
        }
        return out.sortedBy { it.timestampMs }
    }
}
