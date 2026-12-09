package com.example

import com.vidiohatak.audioeditor.AudioDspEngine
import com.vidiohatak.audioeditor.AudioWaveformAndMetrics
import com.vidiohatak.audioeditor.DecodedPcmAudio
import com.vidiohatak.audioeditor.WavAndMetadataWriter
import com.vidiohatak.domain.AudioDspConfig
import com.vidiohatak.domain.AudioEqualizerBands
import com.vidiohatak.domain.AudioMasteringConfig
import com.vidiohatak.domain.AudioMasteringPreset
import com.vidiohatak.domain.AudioMetadataConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class AudioStudioEngineTest {

    private fun generateStereoSine(
        sampleRate: Int = 44_100,
        durationMs: Long = 500L,
        freqLeftHz: Double = 440.0,
        freqRightHz: Double = 440.0,
        ampLeft: Float = 0.5f,
        ampRight: Float = 0.5f
    ): ShortArray {
        val frames = ((sampleRate * durationMs) / 1000L).toInt()
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sampleRate.toDouble()
            val l = (sin(2.0 * PI * freqLeftHz * t) * ampLeft * 32767.0).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            val r = (sin(2.0 * PI * freqRightHz * t) * ampRight * 32767.0).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2] = l
            out[i * 2 + 1] = r
        }
        return out
    }

    @Test
    fun wavWriter_producesValidRiffHeaderDataAndInfoMetadata() {
        val pcm = generateStereoSine(durationMs = 200L)
        val meta = AudioMetadataConfig(
            title = "بودكاست تجريبي",
            artist = "فيديوهاتك",
            album = "استوديو الصوت",
            comment = "تصدير احترافي"
        )
        val bytes = WavAndMetadataWriter.buildWavBytes(pcm, 44_100, meta)

        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val channels = buf.getShort(22).toInt()
        val sampleRate = buf.getInt(24)
        val bitsPerSample = buf.getShort(34).toInt()
        val dataSize = buf.getInt(40)

        assertEquals(2, channels)
        assertEquals(44_100, sampleRate)
        assertEquals(16, bitsPerSample)
        assertEquals(pcm.size * 2, dataSize)

        // Verify PCM payload integrity
        val firstSampleRead = buf.getShort(44)
        val midSampleIdx = pcm.size / 2
        val midSampleRead = buf.getShort(44 + midSampleIdx * 2)
        assertEquals(pcm[0], firstSampleRead)
        assertEquals(pcm[midSampleIdx], midSampleRead)

        // Verify LIST INFO metadata appended after data chunk
        val infoOffset = 44 + dataSize
        assertTrue(bytes.size > infoOffset + 12)
        assertEquals("LIST", String(bytes, infoOffset, 4, Charsets.US_ASCII))
        assertEquals("INFO", String(bytes, infoOffset + 8, 4, Charsets.US_ASCII))
    }

    @Test
    fun mergeClipsWithCrossfade_computesExactLengthAndSmoothBlend() {
        val sr = 44_100
        val clipA = DecodedPcmAudio(generateStereoSine(sr, durationMs = 500L, freqLeftHz = 330.0, freqRightHz = 330.0), sr, 500L)
        val clipB = DecodedPcmAudio(generateStereoSine(sr, durationMs = 500L, freqLeftHz = 660.0, freqRightHz = 660.0), sr, 500L)

        val crossfadeMs = 100L
        val merged = AudioDspEngine.mergeClipsWithCrossfade(listOf(clipA, clipB), listOf(crossfadeMs))

        val expectedFrames = (sr * 500L / 1000L) + (sr * 500L / 1000L) - (sr * crossfadeMs / 1000L)
        assertEquals(expectedFrames.toInt(), merged.samplesStereo.size / 2)
        val metrics = AudioWaveformAndMetrics.analyzeMetrics(merged.samplesStereo)
        assertEquals(0, metrics.clippingSamples)
    }

    @Test
    fun dspStereoWidthZero_mixesAsymmetricChannelsIntoMono() {
        val asymmetric = generateStereoSine(durationMs = 250L, ampLeft = 0.8f, ampRight = 0.1f)
        val out = AudioDspEngine.processStereoPcm(
            stereoPcm = asymmetric,
            sampleRate = 44_100,
            config = AudioDspConfig(stereoWidth = 0f)
        )
        assertEquals(asymmetric.size, out.size)
        for (f in 0 until out.size / 2) {
            assertEquals("Frame $f L/R must match in mono mode", out[f * 2], out[f * 2 + 1])
        }
    }

    @Test
    fun dspLimiter_capsOverdrivenSignalBelowCeiling() {
        val loud = generateStereoSine(durationMs = 300L, ampLeft = 0.8f, ampRight = 0.8f)
        val out = AudioDspEngine.processStereoPcm(
            stereoPcm = loud,
            sampleRate = 44_100,
            config = AudioDspConfig(
                volumeGain = 2.0f,
                limiterEnabled = true,
                limiterCeilingDb = -3.0f
            )
        )
        val metrics = AudioWaveformAndMetrics.analyzeMetrics(out)
        assertEquals(0, metrics.clippingSamples)
        assertTrue("Expected peak <= -2.7 dBFS, was ${metrics.peakDb}", metrics.peakDb <= -2.7f)
    }

    @Test
    fun dspNoiseGate_attenuatesLowNoiseWhilePreservingSpeechSignal() {
        val sr = 44_100
        val frames = sr // 1.0 sec
        val combined = ShortArray(frames * 2)
        // First 0.5s: quiet noise around -60 dBFS (amp ~ 0.001)
        val halfFrames = frames / 2
        for (i in 0 until halfFrames) {
            val s = (sin(2.0 * PI * 120.0 * i / sr) * 0.001 * 32767.0).roundToInt().toShort()
            combined[i * 2] = s
            combined[i * 2 + 1] = s
        }
        // Second 0.5s: loud speech/tone around -6 dBFS (amp ~ 0.5)
        for (i in halfFrames until frames) {
            val s = (sin(2.0 * PI * 440.0 * i / sr) * 0.5 * 32767.0).roundToInt().toShort()
            combined[i * 2] = s
            combined[i * 2 + 1] = s
        }

        val gated = AudioDspEngine.processStereoPcm(
            stereoPcm = combined,
            sampleRate = sr,
            config = AudioDspConfig(
                noiseGateEnabled = true,
                noiseGateThresholdDb = -35f
            )
        )
        // Check middle of quiet section vs middle of loud section
        var quietMax = 0
        for (i in (halfFrames / 3) until (2 * halfFrames / 3)) {
            quietMax = maxOf(quietMax, abs(gated[i * 2].toInt()))
        }
        var loudMax = 0
        for (i in (halfFrames + halfFrames / 3) until (frames - 100)) {
            loudMax = maxOf(loudMax, abs(gated[i * 2].toInt()))
        }
        assertTrue("Noise floor should be heavily gated, quietMax=$quietMax", quietMax < 15)
        assertTrue("Speech section must pass cleanly, loudMax=$loudMax", loudMax > 12_000)
    }

    @Test
    fun dspSilenceRemoval_shortensTrackWithLongSilentGap() {
        val sr = 44_100
        val toneA = generateStereoSine(sr, durationMs = 300L, ampLeft = 0.4f, ampRight = 0.4f)
        val silenceFrames = (sr * 0.8).toInt() // 800 ms digital silence
        val silence = ShortArray(silenceFrames * 2)
        val toneB = generateStereoSine(sr, durationMs = 300L, ampLeft = 0.4f, ampRight = 0.4f)
        val combined = toneA + silence + toneB

        val trimmed = AudioDspEngine.processStereoPcm(
            stereoPcm = combined,
            sampleRate = sr,
            config = AudioDspConfig(
                removeSilence = true,
                silenceThresholdDb = -40f,
                minSilenceDurationMs = 300L
            )
        )
        assertTrue(
            "Expected silence removal to reduce total samples: before=${combined.size}, after=${trimmed.size}",
            trimmed.size < combined.size - (sr * 0.4).toInt()
        )
    }

    @Test
    fun dspMastering_raisesQuietAudioTowardTargetLufsWithoutClipping() {
        // Quiet speech-level input (~ -30 dBFS)
        val quiet = generateStereoSine(durationMs = 800L, freqLeftHz = 350.0, freqRightHz = 350.0, ampLeft = 0.03f, ampRight = 0.03f)
        val before = AudioWaveformAndMetrics.analyzeMetrics(quiet)

        val masterConfig = AudioMasteringConfig(
            preset = AudioMasteringPreset.MUSIC_PUNCH,
            noiseReduction = 0.1f,
            noiseGateEnabled = false,
            compressorThresholdDb = -20f,
            compressorRatio = 3.0f,
            limiterCeilingDb = -1.0f,
            targetLufs = -14.0f,
            clarityBoost = 0.3f,
            deReverbStrength = 0.25f,
            equalizer = AudioEqualizerBands(presence3600HzDb = 2.0f)
        )
        val mastered = AudioDspEngine.applyMastering(quiet, 44_100, masterConfig)
        val after = AudioWaveformAndMetrics.analyzeMetrics(mastered)

        assertTrue("Mastering must boost LUFS from ${before.estimatedLufs} -> ${after.estimatedLufs}", after.estimatedLufs > before.estimatedLufs + 8f)
        assertTrue("Peak must respect limiter ceiling (-1.0 dBFS), was ${after.peakDb}", after.peakDb <= -0.7f)
        assertEquals(0, after.clippingSamples)
    }

    @Test
    fun waveformAndMetrics_reportAccurateSineAmplitudeAndBucketCount() {
        val amp = 0.5f
        val pcm = generateStereoSine(durationMs = 400L, ampLeft = amp, ampRight = amp)
        val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(pcm, bucketCount = 40)
        assertEquals(40, peaks.size)
        assertTrue(peaks.all { it in 0.4f..0.55f })

        val metrics = AudioWaveformAndMetrics.analyzeMetrics(pcm)
        val expectedPeakDb = (20.0 * kotlin.math.log10(amp.toDouble())).toFloat()
        assertTrue(abs(metrics.peakDb - expectedPeakDb) < 0.2f)
        // Sine RMS = amp / sqrt(2) -> ~ -9.03 dBFS
        val expectedRmsDb = (20.0 * kotlin.math.log10((amp / kotlin.math.sqrt(2.0)))).toFloat()
        assertTrue(abs(metrics.rmsDb - expectedRmsDb) < 0.3f)
    }
}
