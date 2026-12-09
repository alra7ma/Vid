package com.vidiohatak.domain

enum class AudioOutputFormat(
    val extension: String,
    val mimeType: String,
    val labelAr: String,
    val supportsCoverArt: Boolean,
    val supportsMetadata: Boolean
) {
    M4A("m4a", "audio/mp4a-latm", "M4A (AAC)", true, true),
    AAC("aac", "audio/mp4a-latm", "AAC (ADTS)", false, false),
    WAV("wav", "audio/raw", "WAV (Lossless PCM)", false, true),
    MP3("mp3", "audio/mpeg", "MP3", false, false),
    FLAC("flac", "audio/flac", "FLAC (Lossless)", false, false)
}

data class AudioFormatCapability(
    val format: AudioOutputFormat,
    val supported: Boolean,
    val supportedBitratesKbps: List<Int> = emptyList(),
    val statusNoteAr: String = ""
)

data class AudioMetadataConfig(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val comment: String = "",
    val coverArtUri: String? = null
)

data class VideoToAudioJobSpec(
    val sourceUris: List<String> = emptyList(),
    val format: AudioOutputFormat = AudioOutputFormat.M4A,
    val bitrateKbps: Int = 192,
    val extractFullAudio: Boolean = true,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,
    val outputNamePrefix: String = "audio_extract",
    val metadata: AudioMetadataConfig = AudioMetadataConfig()
)

data class AudioTimelineClip(
    val id: String,
    val sourceUri: String,
    val title: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val crossfadeWithNextMs: Long = 0L,
    val volume: Float = 1.0f,
    val waveformPeaks: List<Float> = emptyList()
) {
    val effectiveDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(100L)
}

data class AudioEqualizerBands(
    val subBass60HzDb: Float = 0f,
    val bass230HzDb: Float = 0f,
    val mid910HzDb: Float = 0f,
    val presence3600HzDb: Float = 0f,
    val treble14kHzDb: Float = 0f
) {
    val isNeutral: Boolean
        get() = subBass60HzDb == 0f && bass230HzDb == 0f && mid910HzDb == 0f && presence3600HzDb == 0f && treble14kHzDb == 0f
}

data class AudioDspConfig(
    val volumeGain: Float = 1.0f,            // 0.0..2.5
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val equalizer: AudioEqualizerBands = AudioEqualizerBands(),
    val pitchSemitones: Float = 0f,          // -12..+12
    val timeStretch: Float = 1.0f,           // 0.5..2.0
    val removeSilence: Boolean = false,
    val silenceThresholdDb: Float = -42f,
    val minSilenceDurationMs: Long = 450L,
    val normalizeEnabled: Boolean = false,
    val normalizePeakDb: Float = -1.0f,
    val noiseReduction: Float = 0f,          // 0..1
    val humReductionEnabled: Boolean = false,
    val humFrequencyHz: Int = 50,            // 50 or 60
    val speechEnhance: Float = 0f,           // 0..1
    val noiseGateEnabled: Boolean = false,
    val noiseGateThresholdDb: Float = -45f,
    val deEsserStrength: Float = 0f,         // 0..1
    val compressorEnabled: Boolean = false,
    val compThresholdDb: Float = -18f,
    val compRatio: Float = 3.5f,
    val limiterEnabled: Boolean = false,
    val limiterCeilingDb: Float = -0.8f,
    val reverbMix: Float = 0f,               // 0..1
    val echoDelayMs: Int = 240,
    val echoFeedback: Float = 0.35f,
    val echoMix: Float = 0f,                 // 0..1
    val chorusMix: Float = 0f,               // 0..1
    val stereoWidth: Float = 1.0f            // 0.0 (mono) .. 2.0 (wide)
) {
    val hasActiveProcessing: Boolean
        get() = volumeGain != 1.0f ||
            fadeInMs > 0L ||
            fadeOutMs > 0L ||
            !equalizer.isNeutral ||
            pitchSemitones != 0f ||
            timeStretch != 1.0f ||
            removeSilence ||
            normalizeEnabled ||
            noiseReduction > 0.01f ||
            humReductionEnabled ||
            speechEnhance > 0.01f ||
            noiseGateEnabled ||
            deEsserStrength > 0.01f ||
            compressorEnabled ||
            limiterEnabled ||
            reverbMix > 0.01f ||
            echoMix > 0.01f ||
            chorusMix > 0.01f ||
            stereoWidth != 1.0f
}

enum class AudioMasteringPreset(val labelAr: String, val targetLufs: Float) {
    PODCAST_VOICE("بودكاست وحوار واضح", -16f),
    MUSIC_PUNCH("ماسترنج موسيقى متوازن", -14f),
    SOCIAL_LOUD("بث عالي الوضوح", -11f),
    CLEAN_SPEECH("تنظيف وإبراز الصوت", -16f)
}

data class AudioMasteringConfig(
    val preset: AudioMasteringPreset = AudioMasteringPreset.PODCAST_VOICE,
    val noiseReduction: Float = 0.25f,
    val noiseGateThresholdDb: Float = -46f,
    val noiseGateEnabled: Boolean = true,
    val compressorThresholdDb: Float = -16f,
    val compressorRatio: Float = 3.2f,
    val limiterCeilingDb: Float = -1.0f,
    val targetLufs: Float = -14f,
    val clarityBoost: Float = 0.35f,
    val deReverbStrength: Float = 0f,        // 0..1 envelope tail reduction
    val pitchCorrectionStrength: Float = 0f, // 0..1 optional chromatic correction
    val equalizer: AudioEqualizerBands = AudioEqualizerBands(
        subBass60HzDb = 1.5f,
        bass230HzDb = 0.5f,
        mid910HzDb = 0f,
        presence3600HzDb = 2.5f,
        treble14kHzDb = 1.5f
    )
)

enum class RecorderQualityPreset(
    val labelAr: String,
    val sampleRateHz: Int,
    val stereo: Boolean,
    val encodeToM4a: Boolean,
    val bitrateBps: Int
) {
    VOICE_COMPACT("مكالمات / حجم صغير (16 kHz)", 16_000, false, true, 64_000),
    PODCAST_M4A("بودكاست قياسي (44.1 kHz M4A)", 44_100, false, true, 128_000),
    STUDIO_M4A("استوديو عالي (48 kHz Stereo M4A)", 48_000, true, true, 256_000),
    MASTER_WAV("ماستر غير مضغوط (48 kHz WAV)", 48_000, true, false, 1_536_000)
}

data class RecordedTakeItem(
    val id: String,
    val filePath: String,
    val title: String,
    val durationMs: Long,
    val quality: RecorderQualityPreset,
    val createdAtMs: Long,
    val waveformPeaks: List<Float> = emptyList()
)

data class TtsVoiceInfo(
    val name: String,
    val displayLabel: String,
    val languageTag: String,
    val isArabic: Boolean,
    val requiresNetwork: Boolean
)

data class AudioAnalysisMetrics(
    val peakDb: Float,
    val rmsDb: Float,
    val estimatedLufs: Float,
    val clippingSamples: Int
)
