package com.vidiohatak.audioeditor

import com.vidiohatak.domain.AudioDspConfig
import com.vidiohatak.domain.AudioEqualizerBands
import com.vidiohatak.domain.AudioMasteringConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object AudioDspEngine {

    fun mergeClipsWithCrossfade(
        clips: List<DecodedPcmAudio>,
        crossfadeMsList: List<Long>
    ): DecodedPcmAudio {
        if (clips.isEmpty()) return DecodedPcmAudio(ShortArray(0), 44_100, 0L)
        if (clips.size == 1) return clips.first()
        val sr = clips.first().sampleRate

        var acc = clips.first().samplesStereo
        for (idx in 0 until clips.lastIndex) {
            val next = clips[idx + 1].samplesStereo
            val xfMs = crossfadeMsList.getOrNull(idx) ?: 0L
            val xfFrames = ((xfMs.coerceIn(0L, 4000L) * sr) / 1000L).toInt()
                .coerceAtMost(acc.size / 2)
                .coerceAtMost(next.size / 2)
            if (xfFrames <= 16) {
                acc = acc + next
            } else {
                val accFrames = acc.size / 2
                val nextFrames = next.size / 2
                val outFrames = accFrames + nextFrames - xfFrames
                val merged = ShortArray(outFrames * 2)
                val keepAcc = accFrames - xfFrames
                System.arraycopy(acc, 0, merged, 0, keepAcc * 2)

                for (f in 0 until xfFrames) {
                    val t = f.toFloat() / xfFrames.toFloat()
                    // Equal-power crossfade curves
                    val fadeOut = cos(t * PI * 0.5).toFloat()
                    val fadeIn = sin(t * PI * 0.5).toFloat()
                    val aIdx = (keepAcc + f) * 2
                    val bIdx = f * 2
                    val oIdx = aIdx
                    merged[oIdx] = ((acc[aIdx] * fadeOut) + (next[bIdx] * fadeIn)).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    merged[oIdx + 1] = ((acc[aIdx + 1] * fadeOut) + (next[bIdx + 1] * fadeIn)).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                val remNext = (nextFrames - xfFrames) * 2
                if (remNext > 0) {
                    System.arraycopy(next, xfFrames * 2, merged, accFrames * 2, remNext)
                }
                acc = merged
            }
        }
        val durMs = ((acc.size / 2L) * 1000L) / sr
        return DecodedPcmAudio(acc, sr, durMs)
    }

    fun processStereoPcm(
        stereoPcm: ShortArray,
        sampleRate: Int,
        config: AudioDspConfig
    ): ShortArray {
        if (stereoPcm.isEmpty() || !config.hasActiveProcessing) return stereoPcm

        var frames = stereoPcm.size / 2
        var left = FloatArray(frames) { stereoPcm[it * 2] / 32768f }
        var right = FloatArray(frames) { stereoPcm[it * 2 + 1] / 32768f }

        // 1. Silence Removal
        if (config.removeSilence) {
            val trimmed = removeSilenceSegments(left, right, sampleRate, config.silenceThresholdDb, config.minSilenceDurationMs)
            left = trimmed.first
            right = trimmed.second
            frames = left.size
        }

        // 2. Time Stretch & Pitch Shift (OLA time-scaler + resampler)
        if (abs(config.timeStretch - 1f) > 0.02f || abs(config.pitchSemitones) > 0.05f) {
            val pitchFactor = 2.0.pow(config.pitchSemitones / 12.0).toFloat()
            val timeFactor = (1f / config.timeStretch.coerceIn(0.5f, 2.0f)) * pitchFactor
            if (abs(timeFactor - 1f) > 0.01f) {
                left = overlapAddTimeScale(left, sampleRate, timeFactor)
                right = overlapAddTimeScale(right, sampleRate, timeFactor)
            }
            if (abs(pitchFactor - 1f) > 0.01f) {
                left = resampleChannel(left, pitchFactor)
                right = resampleChannel(right, pitchFactor)
            }
            frames = minOf(left.size, right.size)
        }

        // 3. Hum Reduction (50Hz/60Hz notch + 2nd harmonic)
        if (config.humReductionEnabled) {
            val f0 = config.humFrequencyHz.toFloat()
            BiquadStereoFilter.notch(sampleRate, f0, q = 14f).processInPlace(left, right)
            BiquadStereoFilter.notch(sampleRate, f0 * 2f, q = 14f).processInPlace(left, right)
        }

        // 4. Noise Reduction (adaptive floor suppression)
        if (config.noiseReduction > 0.01f) {
            applyAdaptiveNoiseReduction(left, right, sampleRate, config.noiseReduction)
        }

        // 5. Noise Gate
        if (config.noiseGateEnabled) {
            applyNoiseGate(left, right, sampleRate, config.noiseGateThresholdDb)
        }

        // 6. Speech Enhancement
        if (config.speechEnhance > 0.01f) {
            BiquadStereoFilter.highPass(sampleRate, 85f).processInPlace(left, right)
            BiquadStereoFilter.peakingEq(sampleRate, 3200f, q = 1.0f, gainDb = 5.5f * config.speechEnhance)
                .processInPlace(left, right)
        }

        // 7. 5-Band Equalizer
        applyFiveBandEq(left, right, sampleRate, config.equalizer)

        // 8. De-Esser
        if (config.deEsserStrength > 0.01f) {
            BiquadStereoFilter.applyDeEsser(left, right, sampleRate, config.deEsserStrength)
        }

        // 9. Dynamic Range Compressor
        if (config.compressorEnabled) {
            applyCompressor(left, right, sampleRate, config.compThresholdDb, config.compRatio)
        }

        // 10. Stereo Width (Mid-Side matrix)
        if (abs(config.stereoWidth - 1f) > 0.01f) {
            val w = config.stereoWidth.coerceIn(0f, 2.0f)
            for (i in 0 until frames) {
                val m = (left[i] + right[i]) * 0.5f
                val s = (left[i] - right[i]) * 0.5f * w
                left[i] = m + s
                right[i] = m - s
            }
        }

        // 11. Chorus, Echo, Reverb
        if (config.chorusMix > 0.01f) applyChorus(left, right, sampleRate, config.chorusMix)
        if (config.echoMix > 0.01f) applyEcho(left, right, sampleRate, config.echoDelayMs, config.echoFeedback, config.echoMix)
        if (config.reverbMix > 0.01f) applyReverb(left, right, sampleRate, config.reverbMix)

        // 12. Master Volume Gain + Normalization + Fade In/Out + Limiter
        if (abs(config.volumeGain - 1f) > 0.01f) {
            val g = config.volumeGain.coerceIn(0f, 3.0f)
            for (i in 0 until frames) {
                left[i] *= g
                right[i] *= g
            }
        }

        if (config.normalizeEnabled) {
            var peak = 0f
            for (i in 0 until frames) {
                peak = maxOf(peak, abs(left[i]), abs(right[i]))
            }
            if (peak > 1e-4f) {
                val targetLinear = 10.0.pow(config.normalizePeakDb.coerceIn(-12f, -0.1f) / 20.0).toFloat()
                val scale = (targetLinear / peak).coerceAtMost(8f)
                for (i in 0 until frames) {
                    left[i] *= scale
                    right[i] *= scale
                }
            }
        }

        applyFadeInOut(left, right, sampleRate, config.fadeInMs, config.fadeOutMs)

        if (config.limiterEnabled) {
            val ceiling = 10.0.pow(config.limiterCeilingDb.coerceIn(-6f, -0.05f) / 20.0).toFloat()
            for (i in 0 until frames) {
                if (abs(left[i]) > ceiling) left[i] = if (left[i] >= 0f) ceiling else -ceiling
                if (abs(right[i]) > ceiling) right[i] = if (right[i] >= 0f) ceiling else -ceiling
            }
        }

        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            out[i * 2] = (left[i] * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2 + 1] = (right[i] * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun applyMastering(
        stereoPcm: ShortArray,
        sampleRate: Int,
        config: AudioMasteringConfig
    ): ShortArray {
        val dspCfg = AudioDspConfig(
            equalizer = config.equalizer,
            noiseReduction = config.noiseReduction,
            noiseGateEnabled = config.noiseGateEnabled,
            noiseGateThresholdDb = config.noiseGateThresholdDb,
            speechEnhance = config.clarityBoost,
            compressorEnabled = true,
            compThresholdDb = config.compressorThresholdDb,
            compRatio = config.compressorRatio,
            limiterEnabled = true,
            limiterCeilingDb = config.limiterCeilingDb
        )
        var processed = processStereoPcm(stereoPcm, sampleRate, dspCfg)
        if (config.deReverbStrength > 0.02f) {
            processed = attenuateDiffuseTail(processed, sampleRate, config.deReverbStrength)
        }
        // Integrated Loudness (LUFS) match + peak safety ceiling
        val metrics = AudioWaveformAndMetrics.analyzeMetrics(processed)
        val deltaDb = (config.targetLufs - metrics.estimatedLufs).coerceIn(-12f, 16f)
        val lufsGain = 10.0.pow(deltaDb / 20.0).toFloat()
        val ceiling = 10.0.pow(config.limiterCeilingDb.coerceIn(-6f, -0.05f) / 20.0).toFloat()
        val finalOut = ShortArray(processed.size)
        for (i in processed.indices) {
            val f = ((processed[i] / 32768f) * lufsGain).coerceIn(-ceiling, ceiling)
            finalOut[i] = (f * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return finalOut
    }

    private fun applyFiveBandEq(left: FloatArray, right: FloatArray, sr: Int, eq: AudioEqualizerBands) {
        if (eq.isNeutral) return
        val bands = listOf(
            60f to eq.subBass60HzDb,
            230f to eq.bass230HzDb,
            910f to eq.mid910HzDb,
            3600f to eq.presence3600HzDb,
            14000f to eq.treble14kHzDb
        )
        for ((freq, gain) in bands) {
            if (abs(gain) > 0.05f && freq < sr * 0.45f) {
                BiquadStereoFilter.peakingEq(sr, freq, q = 1.0f, gainDb = gain).processInPlace(left, right)
            }
        }
    }

    private fun removeSilenceSegments(
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int,
        thresholdDb: Float,
        minSilenceMs: Long
    ): Pair<FloatArray, FloatArray> {
        val frames = left.size
        val threshLin = 10.0.pow(thresholdDb.coerceIn(-70f, -15f) / 20.0).toFloat()
        val blockFrames = (sampleRate / 50).coerceAtLeast(64) // 20ms windows
        val minSilentBlocks = ((minSilenceMs / 20L).toInt()).coerceAtLeast(3)
        val totalBlocks = (frames + blockFrames - 1) / blockFrames
        val isSilent = BooleanArray(totalBlocks)

        for (b in 0 until totalBlocks) {
            val start = b * blockFrames
            val end = minOf(frames, start + blockFrames)
            var peak = 0f
            for (i in start until end) {
                val p = maxOf(abs(left[i]), abs(right[i]))
                if (p > peak) peak = p
            }
            isSilent[b] = peak < threshLin
        }

        // Keep blocks unless part of a sustained silent run >= minSilentBlocks
        val keepBlock = BooleanArray(totalBlocks) { true }
        var runStart = -1
        for (b in 0..totalBlocks) {
            val silent = b < totalBlocks && isSilent[b]
            if (silent && runStart == -1) runStart = b
            else if (!silent && runStart != -1) {
                val len = b - runStart
                if (len >= minSilentBlocks) {
                    // Keep 1 leading and 1 trailing block for natural breathing
                    for (k in (runStart + 1) until (b - 1)) keepBlock[k] = false
                }
                runStart = -1
            }
        }

        val outCount = (0 until totalBlocks).sumOf { b ->
            if (keepBlock[b]) minOf(frames, (b + 1) * blockFrames) - b * blockFrames else 0
        }.coerceAtLeast(1)

        val outL = FloatArray(outCount)
        val outR = FloatArray(outCount)
        var cursor = 0
        for (b in 0 until totalBlocks) {
            if (!keepBlock[b]) continue
            val start = b * blockFrames
            val end = minOf(frames, start + blockFrames)
            for (i in start until end) {
                outL[cursor] = left[i]
                outR[cursor] = right[i]
                cursor++
            }
        }
        return outL to outR
    }

    private fun applyAdaptiveNoiseReduction(left: FloatArray, right: FloatArray, sr: Int, strength: Float) {
        val win = (sr / 40).coerceAtLeast(128)
        var noiseFloor = 0.025f
        for (start in left.indices step win) {
            val end = minOf(left.size, start + win)
            var sumSq = 0f
            for (i in start until end) {
                val m = (left[i] + right[i]) * 0.5f
                sumSq += m * m
            }
            val rms = sqrt(sumSq / (end - start).coerceAtLeast(1))
            if (rms < noiseFloor * 1.4f) {
                noiseFloor = noiseFloor * 0.9f + rms * 0.1f
            }
            val gateThresh = noiseFloor * (1.2f + strength * 2.2f)
            if (rms < gateThresh) {
                val ratio = (rms / (gateThresh + 1e-6f)).coerceIn(0f, 1f)
                val gain = (1f - strength * 0.78f * (1f - ratio)).coerceIn(0.12f, 1f)
                for (i in start until end) {
                    left[i] *= gain
                    right[i] *= gain
                }
            }
        }
    }

    private fun applyNoiseGate(left: FloatArray, right: FloatArray, sr: Int, thresholdDb: Float) {
        val thresh = 10.0.pow(thresholdDb.coerceIn(-75f, -12f) / 20.0).toFloat()
        var env = 0f
        var gain = 1f
        val rel = 1f / (sr * 0.04f).coerceAtLeast(1f)
        for (i in left.indices) {
            val level = maxOf(abs(left[i]), abs(right[i]))
            env = if (level > env) level else max(0f, env - (env - level) * rel)
            val targetGain = if (env >= thresh) 1f else (env / (thresh + 1e-6f)).pow(2f).coerceIn(0.05f, 1f)
            gain = gain * 0.96f + targetGain * 0.04f
            left[i] *= gain
            right[i] *= gain
        }
    }

    private fun applyCompressor(left: FloatArray, right: FloatArray, sr: Int, threshDb: Float, ratio: Float) {
        val thresh = 10.0.pow(threshDb.coerceIn(-40f, -2f) / 20.0).toFloat()
        val safeRatio = ratio.coerceIn(1f, 12f)
        var env = 0f
        val attack = 1f / (sr * 0.01f).coerceAtLeast(1f)
        val release = 1f / (sr * 0.12f).coerceAtLeast(1f)
        val makeup = (1f + (1f - 1f / safeRatio) * 0.35f).coerceAtMost(2.2f)

        for (i in left.indices) {
            val peak = maxOf(abs(left[i]), abs(right[i]))
            env += if (peak > env) (peak - env) * attack else (peak - env) * release
            val gain = if (env > thresh) {
                val targetLevel = thresh + (env - thresh) / safeRatio
                targetLevel / (env + 1e-6f)
            } else 1f
            left[i] *= gain * makeup
            right[i] *= gain * makeup
        }
    }

    private fun applyChorus(left: FloatArray, right: FloatArray, sr: Int, mix: Float) {
        val maxDelay = (sr * 0.04f).toInt().coerceAtLeast(64)
        val dry = 1f - mix * 0.35f
        val wet = mix * 0.65f
        val outL = FloatArray(left.size)
        val outR = FloatArray(right.size)
        val rate = 1.6f
        for (i in left.indices) {
            val lfo = sin(2.0 * PI * rate * i / sr).toFloat()
            val dL = (maxDelay * 0.45f + maxDelay * 0.25f * lfo).roundToInt()
            val dR = (maxDelay * 0.45f - maxDelay * 0.25f * lfo).roundToInt()
            val delayedL = if (i >= dL) left[i - dL] else 0f
            val delayedR = if (i >= dR) right[i - dR] else 0f
            outL[i] = left[i] * dry + delayedL * wet
            outR[i] = right[i] * dry + delayedR * wet
        }
        System.arraycopy(outL, 0, left, 0, left.size)
        System.arraycopy(outR, 0, right, 0, right.size)
    }

    private fun applyEcho(left: FloatArray, right: FloatArray, sr: Int, delayMs: Int, feedback: Float, mix: Float) {
        val delaySamples = ((delayMs.coerceIn(60, 800) * sr) / 1000).coerceAtLeast(128)
        val fb = feedback.coerceIn(0f, 0.72f)
        val bufL = FloatArray(left.size)
        val bufR = FloatArray(right.size)
        for (i in left.indices) {
            val fbL = if (i >= delaySamples) bufL[i - delaySamples] * fb else 0f
            val fbR = if (i >= delaySamples) bufR[i - delaySamples] * fb else 0f
            bufL[i] = left[i] + fbR * 0.85f + fbL * 0.15f
            bufR[i] = right[i] + fbL * 0.85f + fbR * 0.15f
            left[i] = left[i] * (1f - mix * 0.3f) + fbL * mix
            right[i] = right[i] * (1f - mix * 0.3f) + fbR * mix
        }
    }

    private fun applyReverb(left: FloatArray, right: FloatArray, sr: Int, mix: Float) {
        val taps = intArrayOf(
            (sr * 0.0297).toInt(),
            (sr * 0.0371).toInt(),
            (sr * 0.0411).toInt(),
            (sr * 0.0437).toInt()
        )
        val wetL = FloatArray(left.size)
        val wetR = FloatArray(right.size)
        val decay = 0.52f
        for (tap in taps) {
            val cL = FloatArray(left.size)
            val cR = FloatArray(right.size)
            for (i in left.indices) {
                val prevL = if (i >= tap) cL[i - tap] else 0f
                val prevR = if (i >= tap) cR[i - tap] else 0f
                cL[i] = left[i] + prevL * decay
                cR[i] = right[i] + prevR * decay
                wetL[i] += cL[i] * 0.25f
                wetR[i] += cR[i] * 0.25f
            }
        }
        val dry = 1f - mix * 0.35f
        val wet = mix * 0.6f
        for (i in left.indices) {
            left[i] = left[i] * dry + wetL[i] * wet
            right[i] = right[i] * dry + wetR[i] * wet
        }
    }

    private fun attenuateDiffuseTail(pcm: ShortArray, sr: Int, strength: Float): ShortArray {
        val frames = pcm.size / 2
        val out = ShortArray(pcm.size)
        var fastEnv = 0f
        var slowEnv = 0f
        val slowDecay = 1f / (sr * 0.14f).coerceAtLeast(1f)
        val fastDecay = 1f / (sr * 0.015f).coerceAtLeast(1f)
        for (i in 0 until frames) {
            val l = pcm[i * 2] / 32768f
            val r = pcm[i * 2 + 1] / 32768f
            val level = maxOf(abs(l), abs(r))
            fastEnv = if (level > fastEnv) level else fastEnv - (fastEnv - level) * fastDecay
            slowEnv = if (level > slowEnv) level else slowEnv - (slowEnv - level) * slowDecay
            val isDecayTail = slowEnv > fastEnv * 1.15f
            val gain = if (isDecayTail) (1f - strength * 0.55f * ((slowEnv - fastEnv) / (slowEnv + 1e-5f))).coerceIn(0.35f, 1f) else 1f
            out[i * 2] = (l * gain * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2 + 1] = (r * gain * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun applyFadeInOut(left: FloatArray, right: FloatArray, sr: Int, fadeInMs: Long, fadeOutMs: Long) {
        val frames = left.size
        val inFrames = ((fadeInMs * sr) / 1000L).toInt().coerceIn(0, frames / 2)
        val outFrames = ((fadeOutMs * sr) / 1000L).toInt().coerceIn(0, frames / 2)
        for (i in 0 until inFrames) {
            val g = i.toFloat() / inFrames.coerceAtLeast(1).toFloat()
            left[i] *= g
            right[i] *= g
        }
        for (i in 0 until outFrames) {
            val idx = frames - 1 - i
            val g = i.toFloat() / outFrames.coerceAtLeast(1).toFloat()
            left[idx] *= g
            right[idx] *= g
        }
    }

    private fun overlapAddTimeScale(input: FloatArray, sr: Int, timeFactor: Float): FloatArray {
        val winSize = (sr * 0.04f).toInt().coerceAtLeast(512).and(1.inv())
        val synHop = winSize / 2
        val anaHop = (synHop / timeFactor).roundToInt().coerceAtLeast(32)
        val outLen = ((input.size * timeFactor).roundToInt()).coerceAtLeast(winSize)
        val out = FloatArray(outLen + winSize)
        val hann = FloatArray(winSize) { idx -> (0.5 * (1.0 - cos(2.0 * PI * idx / (winSize - 1)))).toFloat() }
        var inPos = 0
        var outPos = 0
        while (inPos + winSize <= input.size && outPos + winSize < out.size) {
            for (k in 0 until winSize) {
                out[outPos + k] += input[inPos + k] * hann[k]
            }
            inPos += anaHop
            outPos += synHop
        }
        return out.copyOf(outPos.coerceAtLeast(1))
    }

    private fun resampleChannel(input: FloatArray, speedFactor: Float): FloatArray {
        val dstLen = (input.size / speedFactor).roundToInt().coerceAtLeast(1)
        val out = FloatArray(dstLen)
        val ratio = (input.size - 1).toFloat() / (dstLen - 1).coerceAtLeast(1).toFloat()
        for (i in 0 until dstLen) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, input.size - 1)
            val i1 = (i0 + 1).coerceAtMost(input.size - 1)
            val frac = pos - i0
            out[i] = input[i0] + (input[i1] - input[i0]) * frac
        }
        return out
    }
}
