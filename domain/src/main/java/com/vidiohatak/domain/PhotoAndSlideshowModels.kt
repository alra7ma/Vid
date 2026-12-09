package com.vidiohatak.domain

enum class PhotoAspectMode(val labelAr: String, val ratio: Float?) {
    FREE("حر", null),
    SQUARE_1_1("1:1", 1f),
    COVER_16_9("غلاف 16:9", 16f / 9f),
    REEL_9_16("ستوري/ريلز 9:16", 9f / 16f),
    PORTRAIT_4_5("4:5", 4f / 5f)
}

enum class PhotoFrameStyle(val labelAr: String) {
    NONE("بدون إطار"),
    CLASSIC_WHITE("إطار أبيض كلاسيكي"),
    GOLD_DOUBLE("إطار ذهبي مزدوج"),
    CINEMA_DARK("إطار سينمائي داكن"),
    POLAROID("إطار بولارويد")
}

enum class PhotoStickerKind(val labelAr: String, val symbol: String) {
    HEART("قلب", "❤"),
    STAR("نجمة", "★"),
    SPARKLE("لمعان", "✦"),
    CROWN("تاج", "♛"),
    CAMERA("كاميرا", "📷"),
    MUSIC("موسيقى", "♫"),
    CELEBRATE("احتفال", "🎉"),
    BADGE_HD("شارة HD", "HD")
}

data class PhotoStickerItem(
    val id: String,
    val kind: PhotoStickerKind,
    val positionX: Float = 0.5f,
    val positionY: Float = 0.25f,
    val scale: Float = 1.0f
)

enum class PhotoBackgroundMode(val labelAr: String) {
    ORIGINAL("الأصلية"),
    REMOVE_TRANSPARENT("إزالة الخلفية (شفافة)"),
    SOLID_COLOR("تغيير الخلفية إلى لون"),
    BLUR_BG("خلفية ضبابية (Portrait)"),
    CUSTOM_IMAGE("تغيير الخلفية لصورة")
}

enum class PhotoCollageLayout(val labelAr: String, val maxPhotos: Int) {
    TWO_HORIZONTAL("صورتان أفقياً", 2),
    TWO_VERTICAL("صورتان رأسياً", 2),
    THREE_FEATURED("3 صور (رئيسية + 2)", 3),
    FOUR_GRID("شبكة 2×2", 4),
    SIX_GRID("شبكة 3×2", 6)
}

data class PhotoHealStroke(
    val normX: Float,
    val normY: Float,
    val radiusFraction: Float = 0.045f
)

data class PhotoStudioEditConfig(
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val targetWidth: Int = 0,
    val targetHeight: Int = 0,
    val exportQuality: Int = 92,
    val exportAsPng: Boolean = false,
    val brightness: Float = 0f,         // -100..100
    val contrast: Float = 1.0f,         // 0.5..2.0
    val saturation: Float = 1.0f,       // 0..2.0
    val warmth: Float = 0f,             // -1..1
    val autoEnhance: Boolean = false,
    val denoiseStrength: Float = 0f,    // 0..1
    val restoreOldPhoto: Boolean = false,
    val upscaleFactor: Int = 1,         // 1, 2
    val backgroundMode: PhotoBackgroundMode = PhotoBackgroundMode.ORIGINAL,
    val backgroundColorArgb: Long = 0xFF102A43L,
    val backgroundImageUri: String? = null,
    val frameStyle: PhotoFrameStyle = PhotoFrameStyle.NONE,
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val stickers: List<PhotoStickerItem> = emptyList(),
    val logoUri: String? = null,
    val logoPositionX: Float = 0.85f,
    val logoPositionY: Float = 0.14f,
    val logoScale: Float = 0.16f,
    val healStrokes: List<PhotoHealStroke> = emptyList()
)

// ==================== PHOTO TO VIDEO STUDIO MODELS ====================

enum class KenBurnsEffectType(val labelAr: String) {
    NONE("ثابت"),
    ZOOM_IN("تقريب تدريجي (Zoom In)"),
    ZOOM_OUT("إبعاد تدريجي (Zoom Out)"),
    PAN_RIGHT("حركة يمين"),
    PAN_LEFT("حركة يسار"),
    PAN_UP("حركة لأعلى"),
    PAN_DOWN("حركة لأسفل"),
    CUSTOM("حركة مخصصة")
}

data class KenBurnsConfig(
    val type: KenBurnsEffectType = KenBurnsEffectType.ZOOM_IN,
    val startScale: Float = 1.0f,
    val startX: Float = 0.5f,
    val startY: Float = 0.5f,
    val endScale: Float = 1.18f,
    val endX: Float = 0.5f,
    val endY: Float = 0.5f
)

enum class PhotoTransitionType(val labelAr: String) {
    NONE("بدون انتقال"),
    FADE("Fade (تلاشي)"),
    DISSOLVE("Dissolve (ذوبان)"),
    ZOOM("Zoom (تكبير)"),
    SLIDE("Slide (انزلاق)"),
    PAN("Pan (تمرير أفقي)"),
    BLUR("Blur (تمويه)"),
    SMOOTH_TRANSITION("Smooth Transition (سلس)")
}

enum class VoiceoverPurpose(val labelAr: String) {
    EXPLANATION("الشرح"),
    MESSAGES("الرسائل"),
    STORYTELLING("سرد القصص")
}

data class VoiceoverTrackItem(
    val id: String,
    val uri: String,
    val title: String,
    val purpose: VoiceoverPurpose = VoiceoverPurpose.EXPLANATION,
    val startMs: Long = 0L,
    val durationMs: Long = 5000L,
    val volume: Float = 1.0f,
    val duckMusicDuringSpeech: Boolean = true
)

data class SlideshowMusicConfig(
    val uri: String? = null,
    val title: String? = null,
    val sourceDurationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val volume: Float = 0.60f,
    val loop: Boolean = true,
    val fadeInMs: Long = 800L,
    val fadeOutMs: Long = 1000L,
    val autoSyncPhotosToAudio: Boolean = false
) {
    val effectiveDurationMs: Long
        get() = if (trimEndMs > trimStartMs) (trimEndMs - trimStartMs) else sourceDurationMs
}

enum class SlideshowTemplate(
    val labelAr: String,
    val subtitleAr: String,
    val defaultPhotoDurationMs: Long,
    val kenBurnsType: KenBurnsEffectType,
    val transitionType: PhotoTransitionType,
    val visualLook: CinematicLookPreset
) {
    FAMILY_MEMORIES("ذكريات عائلية", "دفء ولطافة مع تلاشي هادئ", 4000L, KenBurnsEffectType.ZOOM_IN, PhotoTransitionType.FADE, CinematicLookPreset.GOLDEN_HOUR),
    BIRTHDAY("عيد ميلاد", "حركة حيوية وانتقالات مبهجة", 3000L, KenBurnsEffectType.ZOOM_OUT, PhotoTransitionType.ZOOM, CinematicLookPreset.NONE),
    EVENTS("مناسبات", "انتقالات ناعمة وإيقاع متزن", 3500L, KenBurnsEffectType.PAN_RIGHT, PhotoTransitionType.DISSOLVE, CinematicLookPreset.MATTE_FILM),
    TRAVEL("رحلات", "لقطات بانورامية واسعة", 4000L, KenBurnsEffectType.PAN_LEFT, PhotoTransitionType.PAN, CinematicLookPreset.TEAL_ORANGE),
    EDUCATION("تعليم", "عرض واضح ومدة مريحة للشرح", 5000L, KenBurnsEffectType.NONE, PhotoTransitionType.SLIDE, CinematicLookPreset.NONE),
    ADS("إعلانات", "إيقاع سريع وجذاب", 2000L, KenBurnsEffectType.ZOOM_IN, PhotoTransitionType.SLIDE, CinematicLookPreset.CYBER_NEON),
    PRODUCT_SHOWCASE("عروض منتجات", "تركيز دقيق على التفاصيل", 3000L, KenBurnsEffectType.ZOOM_IN, PhotoTransitionType.SMOOTH_TRANSITION, CinematicLookPreset.NONE),
    MEMORIAL("فيديو تذكاري", "هدوء ووقار بأسلوب كلاسيكي", 5000L, KenBurnsEffectType.ZOOM_OUT, PhotoTransitionType.BLUR, CinematicLookPreset.NOIR),
    PRESENTATION("شرائح تقديمية", "تمرير منظم للشرائح", 5000L, KenBurnsEffectType.PAN_DOWN, PhotoTransitionType.SMOOTH_TRANSITION, CinematicLookPreset.NONE)
}

enum class SlideshowResolution(val labelAr: String, val heightPx: Int, val bitrateBps: Long) {
    RES_720P("720p HD", 720, 4_000_000L),
    RES_1080P("1080p FHD", 1080, 8_000_000L),
    RES_1440P("1440p 2K", 1440, 14_000_000L),
    RES_2160P("2160p 4K", 2160, 24_000_000L)
}

data class PhotoSlideItem(
    val id: String,
    val sourceUri: String,
    val title: String,
    val durationMs: Long = 3000L,
    val kenBurns: KenBurnsConfig = KenBurnsConfig(),
    val transitionToNext: PhotoTransitionType = PhotoTransitionType.FADE,
    val transitionDurationMs: Long = 650L,
    val captionText: String = ""
)

data class SlideshowProjectState(
    val projectName: String = "فيديو صور جديد",
    val slides: List<PhotoSlideItem> = emptyList(),
    val useUnifiedDuration: Boolean = true,
    val unifiedDurationMs: Long = 3000L,
    val useUnifiedTransition: Boolean = true,
    val unifiedTransition: PhotoTransitionType = PhotoTransitionType.FADE,
    val unifiedTransitionDurationMs: Long = 650L,
    val template: SlideshowTemplate = SlideshowTemplate.FAMILY_MEMORIES,
    val aspectPreset: VideoAspectPreset = VideoAspectPreset.RATIO_9_16,
    val resolution: SlideshowResolution = SlideshowResolution.RES_1080P,
    val music: SlideshowMusicConfig = SlideshowMusicConfig(),
    val voiceovers: List<VoiceoverTrackItem> = emptyList()
) {
    val totalDurationMs: Long
        get() = slides.sumOf { if (useUnifiedDuration) unifiedDurationMs else it.durationMs }
}
