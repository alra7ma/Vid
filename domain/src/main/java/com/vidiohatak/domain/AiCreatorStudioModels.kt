package com.vidiohatak.domain

// ==================== Main Studio Modes (10 Sub-Studios) ====================

enum class AiCreatorSubStudio(val labelAr: String, val subtitleAr: String) {
    AUTOMATIC_CREATOR("1. المنشئ التلقائي", "قوالب + موسيقى + تعليق + معاينة وتصدير"),
    AI_DIRECTOR("2. المخرج الذكي AI", "فهم طلبك واقتراح خطة قابلة للتعديل"),
    AI_GENERATION("3. التوليد بالذكاء الاصطناعي", "نص/صورة إلى فيديو + مشاهد + سيناريو"),
    AUTO_MONTAGE("4. المونتاج التلقائي الذكي", "تحليل اللقطات والاهتزاز والصمت والتكرار"),
    BEAT_SYNC("5. المزامنة الإيقاعية", "تحليل BPM ومطابقة القطع مع الإيقاع"),
    SHORT_VIDEO_MAKER("6. صانع الفيديوهات القصيرة", "قص 9:16، إعادة تمركز، ترجمة وتصدير جماعي"),
    DOCUMENTARY_MAKER("7. صانع الوثائقيات", "فصول، تعليق، موسيقى، مقدمة وخاتمة"),
    AD_CREATOR("8. استوديو الإعلانات", "6 قوالب إعلانية، شعار، سعر وألوان تجارية"),
    PRESENTATION_STUDIO("9. استوديو العروض المرئية", "شرائح، نقاط، رسوم بيانية وملاحظات متحدث"),
    THUMBNAIL_STUDIO("10. استوديو الأغلفة", "أفضل إطار مرشح + قوالب ونصوص وشعار")
}

// ==================== 1. Automatic Video Creator ====================

enum class AutoVideoStyle(
    val labelAr: String,
    val recommendedClipMs: Long,
    val defaultTransition: VideoTransitionType,
    val enterStyle: MotionEnterExitStyle,
    val exposureEv: Float,
    val saturation: Float,
    val temperature: Float
) {
    CINEMATIC("سينمائي", 3600L, VideoTransitionType.CROSSFADE, MotionEnterExitStyle.FADE, -0.05f, 1.08f, -0.08f),
    CALM("هادئ", 4500L, VideoTransitionType.DISSOLVE, MotionEnterExitStyle.FADE, 0.05f, 0.96f, 0.08f),
    FAST("سريع", 1800L, VideoTransitionType.PUSH, MotionEnterExitStyle.KINETIC_SWEEP, 0.08f, 1.22f, 0.0f),
    MEMORIES("ذكريات", 4000L, VideoTransitionType.SMOOTH_TRANSITION, MotionEnterExitStyle.SCALE_POP, 0.05f, 1.04f, 0.16f),
    EDUCATIONAL("تعليمي", 3800L, VideoTransitionType.SLIDE, MotionEnterExitStyle.SLIDE_HORIZONTAL, 0.06f, 1.02f, 0.0f),
    AD("إعلان", 2400L, VideoTransitionType.ZOOM, MotionEnterExitStyle.KINETIC_SWEEP, 0.10f, 1.24f, 0.04f),
    SPORTS("رياضي", 1600L, VideoTransitionType.WIPE, MotionEnterExitStyle.SCALE_POP, 0.05f, 1.28f, -0.04f),
    PHOTO_STORY("قصة مصورة", 3400L, VideoTransitionType.DISSOLVE, MotionEnterExitStyle.SLIDE_VERTICAL, 0.04f, 1.10f, 0.10f)
}

data class CreatorMediaAsset(
    val id: String,
    val uri: String,
    val title: String,
    val isImage: Boolean,
    val sourceDurationMs: Long = 4000L,
    val assignedDurationMs: Long = 3500L,
    val customCaption: String = "",
    val width: Int = 0,
    val height: Int = 0
)

data class CreatorAudioAsset(
    val uri: String,
    val title: String,
    val durationMs: Long = 0L
)

data class AutomaticCreatorConfig(
    val style: AutoVideoStyle = AutoVideoStyle.CINEMATIC,
    val mediaItems: List<CreatorMediaAsset> = emptyList(),
    val musicAsset: CreatorAudioAsset? = null,
    val voiceoverAsset: CreatorAudioAsset? = null,
    val targetTotalDurationSec: Int = 30,
    val transition: VideoTransitionType = VideoTransitionType.CROSSFADE,
    val titleHeadline: String = "فيديو تلقائي احترافي",
    val outroText: String = "شكراً للمشاهدة"
)

// ==================== 2. AI Video Director ====================

data class DirectorSceneDecision(
    val mediaIndex: Int,
    val mediaTitle: String,
    val suggestedTitle: String,
    val suggestedDurationMs: Long,
    val transition: VideoTransitionType,
    val noteAr: String = ""
)

data class AiDirectorPlan(
    val prompt: String = "",
    val style: AutoVideoStyle = AutoVideoStyle.CINEMATIC,
    val targetTotalDurationSec: Int = 60,
    val recommendedMusicIndex: Int? = null,
    val recommendedMusicTitle: String = "",
    val introTitle: String = "",
    val outroTitle: String = "",
    val rationaleAr: String = "",
    val scenes: List<DirectorSceneDecision> = emptyList(),
    val approvedByUser: Boolean = false
)

// ==================== 3. AI Video Generation (Optional / Cloud Disclosed) ====================

enum class AiGenModuleKind(
    val labelAr: String,
    val summaryAr: String,
    val requiresCloudMediaUpload: Boolean,
    val requiresBlazeOrExternalApi: Boolean
) {
    SCRIPT_GENERATOR(
        "توليد السيناريو (Script Generator)",
        "يولّد نصاً منظماً وتقسيم مشاهد بالذكاء الاصطناعي عبر Firebase AI (لا يرفع ملفاتك الشخصية).",
        requiresCloudMediaUpload = false,
        requiresBlazeOrExternalApi = false
    ),
    MULTI_SCENE_GENERATION(
        "توليد متعدد المشاهد (Multi-Scene)",
        "يخطط مشاهد مترابطة، ويسمح بربطها بصورك المحلية أو توليد إطارات سحابية اختيارية.",
        requiresCloudMediaUpload = false,
        requiresBlazeOrExternalApi = false
    ),
    TEXT_TO_VIDEO(
        "تحويل النص إلى فيديو (Text to Video)",
        "يولّد لوحات مشاهد بالذكاء الاصطناعي (يتطلب خطة Firebase Blaze للصور السحابية أو مزوّداً خارجياً) ثم يحولها محلياً إلى فيديو متحرك.",
        requiresCloudMediaUpload = false,
        requiresBlazeOrExternalApi = true
    ),
    IMAGE_TO_VIDEO(
        "تحويل الصورة إلى فيديو (Image to Video)",
        "يحرك صورتك محلياً بحركات كاميرا احترافية، مع خيار إضافي لتحسين/توسيع المشهد سحابياً عند موافقتك.",
        requiresCloudMediaUpload = true,
        requiresBlazeOrExternalApi = true
    )
}

data class GeneratedSceneDraft(
    val id: String,
    val sceneNumber: Int,
    val title: String,
    val narration: String,
    val visualCue: String,
    val durationSec: Int = 4,
    val attachedMediaUri: String? = null
)

// ==================== 4. Auto Montage AI ====================

enum class AutoMontageStyle(
    val labelAr: String,
    val minSharpness: Float,
    val maxShakeScore: Float,
    val preferredClipMs: Long
) {
    AUTO_SHORT_VIDEO("فيديو قصير تلقائي (Auto Short)", 0.30f, 0.60f, 2200L),
    AUTO_FAMILY_MOVIE("فيلم عائلي (Auto Family Movie)", 0.22f, 0.68f, 4000L),
    AUTO_TRAVEL_MOVIE("فيلم سفر (Auto Travel Movie)", 0.28f, 0.62f, 3400L),
    AUTO_PRODUCT_AD("إعلان منتج (Auto Product Ad)", 0.35f, 0.45f, 2000L),
    AUTO_EDUCATIONAL("فيديو تعليمي (Auto Educational)", 0.25f, 0.55f, 4500L),
    AUTO_HIGHLIGHT_REEL("ملخص أبرز اللقطات (Highlight Reel)", 0.32f, 0.65f, 2400L)
}

enum class MontageSegmentTag(val labelAr: String) {
    GOOD_SHOT("لقطة جيدة ومستقرة"),
    HIGHLIGHT("مقطع مهم / ذروة"),
    SCENE_CHANGE("تغير مشهد"),
    SHAKY_SHOT("لقطة مهتزة (مستبعدة افتراضياً)"),
    SILENCE("فترة صمت (مستبعدة افتراضياً)"),
    DUPLICATE_SCENE("مشهد متكرر (مستبعد افتراضياً)")
}

data class AnalyzedMontageSegment(
    val id: String,
    val sourceUri: String,
    val sourceTitle: String,
    val startMs: Long,
    val endMs: Long,
    val sharpnessScore: Float,      // 0..1
    val shakeScore: Float,          // 0..1 (higher = shakier)
    val audioEnergyScore: Float,    // 0..1
    val sceneChangeDelta: Float,    // 0..1
    val duplicateSimilarity: Float, // 0..1 (higher = closer duplicate to previous)
    val tag: MontageSegmentTag,
    val isIncluded: Boolean,
    val exclusionReasonAr: String = ""
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(300L)
}

data class AutoMontageReport(
    val style: AutoMontageStyle = AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
    val segments: List<AnalyzedMontageSegment> = emptyList(),
    val suggestedTransition: VideoTransitionType = VideoTransitionType.CROSSFADE,
    val summaryAr: String = ""
) {
    val includedSegments: List<AnalyzedMontageSegment> get() = segments.filter { it.isIncluded }
    val excludedSegments: List<AnalyzedMontageSegment> get() = segments.filterNot { it.isIncluded }
}

// ==================== 5. Beat Sync ====================

enum class BeatSyncMode(val labelAr: String, val beatsPerCut: Int) {
    AUTO("تلقائية (حسب BPM)", 2),
    CALM("هادئة (كل 4 ضربات)", 4),
    FAST("سريعة (كل ضربة)", 1),
    MANUAL("يدوية (تحكم كامل)", 2)
}

data class BeatSyncAnalysis(
    val audioUri: String = "",
    val audioTitle: String = "",
    val durationMs: Long = 0L,
    val bpm: Float = 0f,
    val bpmConfidence: Float = 0f,
    val beatTimestampsMs: List<Long> = emptyList(),
    val rhythmLabelAr: String = "اختر ملفاً موسيقياً لتحليل الإيقاع",
    val waveformPeaks: List<Float> = emptyList(),
    val syncMode: BeatSyncMode = BeatSyncMode.AUTO,
    val manualBeatsPerCut: Int = 2,
    val manualOffsetMs: Long = 0L
)

// ==================== 6. Short Video Maker (9:16 + Auto Reframe + Batch) ====================

data class ShortClipCandidate(
    val id: String,
    val sourceUri: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val headline: String = "",
    val subtitleText: String = "",
    val focusX: Float = 0.5f, // 0..1 ROI center X
    val focusY: Float = 0.5f, // 0..1 ROI center Y
    val autoReframeApplied: Boolean = false,
    val selectedForBatch: Boolean = true
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(500L)
}

// ==================== 7. Documentary Maker ====================

data class DocumentaryChapter(
    val id: String,
    val chapterTitle: String,
    val narrationScript: String,
    val mediaUri: String? = null,
    val isImage: Boolean = true,
    val durationSec: Int = 6
)

data class DocumentaryConfig(
    val title: String = "فيلم وثائقي",
    val introTitle: String = "مقدمة الوثائقي",
    val outroTitle: String = "نهاية العرض — شكراً للمتابعة",
    val userFactsNotes: String = "",
    val chapters: List<DocumentaryChapter> = emptyList(),
    val voiceoverAsset: CreatorAudioAsset? = null,
    val musicAsset: CreatorAudioAsset? = null
)

// ==================== 8. Ad Creator Studio ====================

enum class AdTemplateStyle(
    val labelAr: String,
    val badgeDefault: String,
    val motionStyle: MotionEnterExitStyle,
    val clipDurationMs: Long
) {
    QUICK_AD("إعلان سريع", "عرض لفترة محدودة", MotionEnterExitStyle.KINETIC_SWEEP, 2200L),
    CINEMATIC_AD("إعلان سينمائي", "جودة استثنائية", MotionEnterExitStyle.FADE, 3800L),
    PRODUCT_SHOWCASE("عرض منتج", "المواصفات الكاملة", MotionEnterExitStyle.SCALE_POP, 3200L),
    SERVICES_AD("إعلان خدمات", "خدمة احترافية", MotionEnterExitStyle.SLIDE_HORIZONTAL, 3400L),
    SEASONAL_AD("إعلان موسمي", "تخفيضات الموسم", MotionEnterExitStyle.SCALE_POP, 2800L),
    INTRO_EXPLAINER("فيديو تعريفي", "تعرّف علينا", MotionEnterExitStyle.SLIDE_VERTICAL, 3600L)
}

data class AdCreatorConfig(
    val template: AdTemplateStyle = AdTemplateStyle.PRODUCT_SHOWCASE,
    val productName: String = "",
    val productDescription: String = "",
    val optionalPrice: String = "",
    val contactInfo: String = "",
    val primaryColorArgb: Long = 0xFF00C2A8L,
    val accentColorArgb: Long = 0xFFFFB300L,
    val logoUri: String? = null,
    val mediaItems: List<CreatorMediaAsset> = emptyList(),
    val musicAsset: CreatorAudioAsset? = null
)

// ==================== 9. Video Presentation Studio ====================

data class ChartBarItem(
    val label: String,
    val value: Float
)

data class PresentationSlide(
    val id: String,
    val title: String,
    val bulletPoints: List<String> = emptyList(),
    val speakerNotes: String = "",
    val mediaUri: String? = null,
    val isImage: Boolean = true,
    val chartItems: List<ChartBarItem> = emptyList(),
    val durationSec: Int = 5,
    val transition: VideoTransitionType = VideoTransitionType.SLIDE,
    val slideVoiceoverUri: String? = null
)

data class PresentationConfig(
    val presentationTitle: String = "عرض مرئي احترافي",
    val accentColorArgb: Long = 0xFF38BDF8L,
    val slides: List<PresentationSlide> = emptyList(),
    val backgroundMusic: CreatorAudioAsset? = null
)

// ==================== 10. Thumbnail Studio ====================

enum class ThumbnailTemplateStyle(val labelAr: String) {
    YOUTUBE_BOLD("يوتيوب بارز (YouTube Bold)"),
    CINEMATIC_MINIMAL("سينمائي أنيق"),
    PODCAST_SPLIT("بودكاست / مقابلة"),
    PRODUCT_PROMO("ترويج منتج وعرض"),
    TUTORIAL_STEP("شرح وتعليم")
}

data class CandidateThumbnailFrame(
    val timestampMs: Long,
    val sharpnessScore: Float,
    val brightnessScore: Float,
    val overallScore: Float
)

data class ThumbnailStudioConfig(
    val sourceVideoUri: String? = null,
    val selectedImageUri: String? = null,
    val selectedTimestampMs: Long = 0L,
    val headline: String = "عنوان الفيديو الجذاب",
    val badgeText: String = "جديد",
    val template: ThumbnailTemplateStyle = ThumbnailTemplateStyle.YOUTUBE_BOLD,
    val aspectMode: PhotoAspectMode = PhotoAspectMode.COVER_16_9,
    val accentColorArgb: Long = 0xFFFFB300L,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val backgroundTintArgb: Long = 0xFF0B132BL,
    val fontSizeScale: Float = 1.0f,
    val logoUri: String? = null
)
