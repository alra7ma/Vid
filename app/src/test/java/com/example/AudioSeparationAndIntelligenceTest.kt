package com.example

import com.vidiohatak.audioeditor.AudioIntelligenceAnalyzer
import com.vidiohatak.audioeditor.MixedRadixFft
import com.vidiohatak.audioeditor.OnnxModelManager
import com.vidiohatak.audioeditor.StemMixerAndExporter
import com.vidiohatak.audioeditor.StftProcessor
import com.vidiohatak.audioeditor.WavAndMetadataWriter
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.domain.SeparationStemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioSeparationAndIntelligenceTest {

    @Test
    fun mixedRadixFft_roundTripExactForMdxNetSizes6144And7680() {
        for (n in listOf(1024, 6144, 7680)) {
            val fft = MixedRadixFft(n)
            val real = DoubleArray(n) { i ->
                sin(2.0 * PI * 7.0 * i / n) + 0.35 * sin(2.0 * PI * 43.0 * i / n)
            }
            val imag = DoubleArray(n) { i ->
                0.25 * kotlin.math.cos(2.0 * PI * 19.0 * i / n)
            }
            val origR = real.copyOf()
            val origI = imag.copyOf()

            fft.fft(real, imag, inverse = false)
            fft.fft(real, imag, inverse = true)

            var maxErr = 0.0
            for (i in 0 until n) {
                maxErr = maxOf(maxErr, abs(real[i] - origR[i]), abs(imag[i] - origI[i]))
            }
            assertTrue("FFT roundtrip error too high for n=$n: $maxErr", maxErr < 1e-9)
        }
    }

    @Test
    fun stftAndIstft_reconstructsAudioAccuratelyFor6144And7680() {
        val sampleRate = 44_100
        val len = 24_576
        val signal = FloatArray(len) { i ->
            (0.45 * sin(2.0 * PI * 440.0 * i / sampleRate) +
                0.30 * sin(2.0 * PI * 1320.0 * i / sampleRate)).toFloat()
        }

        for (nFft in listOf(6144, 7680)) {
            val spec = StftProcessor.stft(signal, nFft = nFft, hopLength = 1024)
            val recon = StftProcessor.istft(
                real = spec.real,
                imag = spec.imag,
                nFft = nFft,
                hopLength = 1024,
                originalLength = len
            )
            assertEquals(len, recon.size)
            // Check interior region well away from boundary window taper
            var sumSqErr = 0.0
            val start = nFft
            val end = len - nFft
            for (i in start until end) {
                val e = (signal[i] - recon[i]).toDouble()
                sumSqErr += e * e
            }
            val rmse = sqrt(sumSqErr / (end - start))
            assertTrue("STFT->iSTFT RMSE for nFft=$nFft too high: $rmse", rmse < 1e-4)
        }
    }

    @Test
    fun stemMixer_honorsMuteSoloGainAndWavRoundTrip() {
        val sr = 44_100
        val frames = sr / 2
        val vocalsPcm = ShortArray(frames * 2) { 4000 }
        val drumsPcm = ShortArray(frames * 2) { 2000 }

        val tmpVocals = File.createTempFile("test_vocals_", ".wav")
        val tmpDrums = File.createTempFile("test_drums_", ".wav")
        tmpVocals.deleteOnExit()
        tmpDrums.deleteOnExit()

        WavAndMetadataWriter.writeWavFile(tmpVocals, vocalsPcm, sr)
        WavAndMetadataWriter.writeWavFile(tmpDrums, drumsPcm, sr)

        val readBack = StemMixerAndExporter.readWavPcmIfValid(tmpVocals)
        assertTrue(readBack != null)
        assertEquals(sr, readBack!!.first)
        assertEquals(vocalsPcm.size, readBack.second.size)

        val tracks = listOf(
            SeparatedStemTrack(SeparationStemType.VOCALS, tmpVocals.absolutePath, 500L, sr, emptyList(), -18f, -18f, muted = false, solo = false, gain = 1.0f),
            SeparatedStemTrack(SeparationStemType.DRUMS, tmpDrums.absolutePath, 500L, sr, emptyList(), -24f, -24f, muted = true, solo = false, gain = 1.0f)
        )
        val pcmMap = mapOf(
            tmpVocals.absolutePath to vocalsPcm,
            tmpDrums.absolutePath to drumsPcm
        )

        val mixer = StemMixerAndExporter(
            org.robolectric.RuntimeEnvironment.getApplication(),
            com.vidiohatak.storage.StorageWorkspaceManager(
                org.robolectric.RuntimeEnvironment.getApplication(),
                com.vidiohatak.platform.StorageStatsHelper(org.robolectric.RuntimeEnvironment.getApplication())
            ),
            com.vidiohatak.audioeditor.AudioFormatExporter(
                org.robolectric.RuntimeEnvironment.getApplication(),
                com.vidiohatak.storage.StorageWorkspaceManager(
                    org.robolectric.RuntimeEnvironment.getApplication(),
                    com.vidiohatak.platform.StorageStatsHelper(org.robolectric.RuntimeEnvironment.getApplication())
                )
            )
        )

        // With drums muted, mix amplitude must equal vocals only (4000)
        val mutedMix = mixer.mixStemBuffers(tracks, pcmMap)
        assertTrue(abs(mutedMix[100].toInt() - 4000) <= 5)

        // With drums soloed & unmuted, mix amplitude must equal drums only (2000)
        val soloTracks = listOf(
            tracks[0].copy(muted = false, solo = false),
            tracks[1].copy(muted = false, solo = true, gain = 1.5f)
        )
        val soloMix = mixer.mixStemBuffers(soloTracks, pcmMap)
        assertTrue(abs(soloMix[100].toInt() - 3000) <= 10)
    }

    @Test
    fun audioIntelligence_detectsBpm120AndBeatsOnRhythmicTrack() {
        val sr = 44_100
        val durationSec = 10
        val frames = sr * durationSec
        val pcm = ShortArray(frames * 2)
        // Place sharp drum transients every 0.500s (120 BPM exact)
        val beatIntervalFrames = sr / 2
        for (i in 0 until frames) {
            val local = i % beatIntervalFrames
            val env = if (local < 2200) exp(-local / 450.0) else 0.0
            val tone = sin(2.0 * PI * 110.0 * local / sr) + 0.5 * sin(2.0 * PI * 2400.0 * local / sr)
            val s = (env * tone * 0.65 * 32767.0).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i * 2] = s
            pcm[i * 2 + 1] = s
        }

        val report = AudioIntelligenceAnalyzer.analyze(pcm, sr, "إيقاع تجريبي 120")
        assertTrue("Expected BPM ~120, got ${report.estimatedBpm}", report.estimatedBpm in 116f..124f)
        assertTrue("Expected high BPM confidence, got ${report.bpmConfidence}", report.bpmConfidence > 0.25f)
        assertTrue("Expected multiple beats detected, got ${report.beatTimestampsMs.size}", report.beatTimestampsMs.size >= 12)
    }

    @Test
    fun audioIntelligence_detectsSilenceBoundsSplitsAndRepeatedChorus() {
        val sr = 44_100
        val frames = sr * 18 // 18 seconds
        val pcm = ShortArray(frames * 2)

        fun writeChord(startSec: Double, endSec: Double, f1: Double, f2: Double) {
            val sIdx = (startSec * sr).toInt()
            val eIdx = (endSec * sr).toInt().coerceAtMost(frames)
            for (i in sIdx until eIdx) {
                val t = (i - sIdx).toDouble() / sr.toDouble()
                val v = 0.35 * sin(2.0 * PI * f1 * t) + 0.25 * sin(2.0 * PI * f2 * t)
                val s = (v * 32767.0).roundToInt().toShort()
                pcm[i * 2] = s
                pcm[i * 2 + 1] = s
            }
        }

        // Intro silence 0..1s, Chorus A 1..5s, Silence 5..6s, Verse B 6..10s, Repeated Chorus A 10..14s, Trailing silence 14..18s
        writeChord(1.0, 5.0, 440.0, 660.0)
        writeChord(6.0, 10.0, 180.0, 1950.0)
        writeChord(10.0, 14.0, 440.0, 660.0)

        val report = AudioIntelligenceAnalyzer.analyze(pcm, sr, "مقطع مكرر")
        assertTrue("Intro should be near 1000ms, was ${report.musicIntroStartMs}", report.musicIntroStartMs in 900L..1100L)
        assertTrue("Outro should be near 14000ms, was ${report.musicOutroEndMs}", report.musicOutroEndMs in 13900L..14100L)
        assertTrue("Should detect split segments >= 2, was ${report.splitSegments.size}", report.splitSegments.size >= 2)
        assertTrue("Should detect middle & trailing silences", report.silenceRegions.isNotEmpty())
        assertTrue("Should detect repeated spectral chorus section", report.repeatedSections.isNotEmpty())
        assertTrue(report.suggestedCuts.isNotEmpty())
        assertTrue(report.suggestedTransitions.isNotEmpty())
    }

    @Test
    fun modelCatalog_hasCompleteTransparentMetadataAndHonestCorruptRejection() {
        val catalog = OnnxModelManager.OFFICIAL_MODEL_CATALOG
        assertTrue(catalog.size >= 4)
        assertTrue(catalog.all { it.license.isNotBlank() && it.sourceRepoLabel.isNotBlank() && it.sizeBytes > 0L && it.supportedStems.isNotEmpty() })

        val invalidFile = File.createTempFile("bad_model_", ".onnx").apply {
            writeText("not a valid onnx protobuf")
            deleteOnExit()
        }
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val mgr = OnnxModelManager(
            app,
            com.vidiohatak.storage.StorageWorkspaceManager(app, com.vidiohatak.platform.StorageStatsHelper(app)),
            okhttp3.OkHttpClient()
        )
        assertEquals(null, mgr.verifyAndDescribeOnnxFile(invalidFile))
    }
}
