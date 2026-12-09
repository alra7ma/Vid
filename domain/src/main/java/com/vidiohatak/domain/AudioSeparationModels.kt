package com.vidiohatak.domain

enum class SeparationStemType(
    val key: String,
    val labelAr: String,
    val labelEn: String
) {
    VOCALS("vocals", "الغناء / الصوت البشري", "Vocals"),
    INSTRUMENTAL("instrumental", "الموسيقى والآلات", "Instrumental"),
    DRUMS("drums", "الطبول والإيقاع", "Drums"),
    BASS("bass", "الباص (Bass)", "Bass"),
    OTHER("other", "آلات أخرى", "Other Instruments"),
    PIANO("piano", "البيانو", "Piano"),
    GUITAR("guitar", "الجيتار", "Guitar")
}

enum class SeparationTaskMode(
    val labelAr: String,
    val subtitleAr: String
) {
    VOCAL_REMOVER(
        labelAr = "إزالة الغناء (Vocal Remover)",
        subtitleAr = "فصل مسار الغناء عن الموسيقى لإنتاج نسخة موسيقية مستقلة"
    ),
    ISOLATE_VOCALS(
        labelAr = "عزل الغناء (Isolate Vocals)",
        subtitleAr = "استخراج صوت المغني بوضوح مع خفض المصاحبة الموسيقية"
    ),
    INSTRUMENT_SEPARATION(
        labelAr = "فصل الآلات المتعدد (Multi-Stem)",
        subtitleAr = "فصل المسارات والآلات التي يدعمها النموذج المثبت فعلياً فقط"
    )
}

enum class SeparationQualityMode(
    val labelAr: String,
    val overlapFraction: Float,
    val passes: Int,
    val descriptionAr: String
) {
    FAST(
        labelAr = "سريع (Fast)",
        overlapFraction = 0.10f,
        passes = 1,
        descriptionAr = "تداخل 10% وممر واحد — أسرع معالجة وأقل استهلاكاً للبطارية"
    ),
    BALANCED(
        labelAr = "متوازن (Balanced)",
        overlapFraction = 0.25f,
        passes = 1,
        descriptionAr = "تداخل 25% — توازن عملي بين الدقة وزمن المعالجة"
    ),
    HIGH_QUALITY(
        labelAr = "جودة عالية (High Quality)",
        overlapFraction = 0.50f,
        passes = 2,
        descriptionAr = "تداخل 50% + مزج إزاحة الطور — أعلى عزل وأطول وقت معالجة"
    )
}

enum class SeparationModelArchitecture {
    MDX_NET_STFT,
    HTDEMUCS_4S,
    HTDEMUCS_6S
}

data class SeparationModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val architecture: SeparationModelArchitecture,
    val downloadUrl: String,
    val sourceRepoLabel: String,
    val sizeBytes: Long,
    val sizeDisplay: String,
    val license: String,
    val supportedStems: List<SeparationStemType>,
    val minRamGb: Int,
    val recommendedAbis: List<String>,
    val languagesNoteAr: String,
    val limitationsAr: String,
    val mdxNfft: Int = 0,
    val mdxHop: Int = 1024,
    val mdxDimF: Int = 3072,
    val mdxDimT: Int = 256,
    val mdxCompensate: Float = 1.0f,
    val mdxPrimaryStem: SeparationStemType = SeparationStemType.VOCALS
)

data class InstalledSeparationModel(
    val spec: SeparationModelSpec,
    val filePath: String,
    val actualBytes: Long,
    val isVerifiedOnnx: Boolean,
    val inputSummary: String,
    val outputSummary: String,
    val detectedStems: List<SeparationStemType>
)

data class DeviceMlCapabilities(
    val supportedAbis: List<String>,
    val is64Bit: Boolean,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val onnxRuntimeVersion: String
)

data class SeparatedStemTrack(
    val stemType: SeparationStemType,
    val filePath: String,
    val durationMs: Long,
    val sampleRate: Int,
    val waveformPeaks: List<Float>,
    val rmsDb: Float,
    val peakDb: Float,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val gain: Float = 1.0f
)

data class ExternalSeparationServiceConfig(
    val enabled: Boolean = false,
    val serviceName: String = "",
    val endpointUrl: String = "",
    val authHeaderToken: String = "",
    val pricingDisclosure: String = "حسب تسعيرة الخادم الذي يحدده المستخدم (أو مجاني للخادم الذاتي)",
    val retentionPolicyDisclosure: String = "يُرفع الملف الصوتي المحدد لمرة واحدة فقط بعد موافقتك الصريحة؛ تأكد من سياسة الخصوصية لدى مزوّد الخادم."
)

data class SilenceRegion(
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long
)

data class RecordingSplitSegment(
    val index: Int,
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long
)

data class RepeatedAudioSection(
    val groupLabel: String,
    val firstStartMs: Long,
    val firstEndMs: Long,
    val matchStartMs: Long,
    val matchEndMs: Long,
    val similarityScore: Float
)

data class SuggestedCutPoint(
    val timestampMs: Long,
    val reasonAr: String,
    val confidence: Float
)

data class SuggestedTransitionPoint(
    val timestampMs: Long,
    val suggestedTransitionAr: String,
    val reasonAr: String
)

data class AudioIntelligenceReport(
    val sourceTitle: String,
    val durationMs: Long,
    val estimatedBpm: Float,
    val bpmConfidence: Float,
    val beatTimestampsMs: List<Long>,
    val rhythmMeterLabel: String,
    val musicIntroStartMs: Long,
    val musicOutroEndMs: Long,
    val silenceRegions: List<SilenceRegion>,
    val splitSegments: List<RecordingSplitSegment>,
    val repeatedSections: List<RepeatedAudioSection>,
    val suggestedCuts: List<SuggestedCutPoint>,
    val suggestedTransitions: List<SuggestedTransitionPoint>
)
