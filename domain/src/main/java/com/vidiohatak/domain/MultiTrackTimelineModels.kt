package com.vidiohatak.domain

// ==================== 1. Multi-Track Timeline (9 Independent Tracks) ====================

enum class TimelineTrackKind(
    val labelAr: String,
    val isAudioCapable: Boolean,
    val isVisualCapable: Boolean,
    val defaultOrder: Int
) {
    MAIN_VIDEO("1. فيديو رئيسي", isAudioCapable = true, isVisualCapable = true, defaultOrder = 0),
    OVERLAY_VIDEO("2. فيديوهات إضافية", isAudioCapable = true, isVisualCapable = true, defaultOrder = 1),
    IMAGES("3. صور", isAudioCapable = false, isVisualCapable = true, defaultOrder = 2),
    ORIGINAL_AUDIO("4. الصوت الأصلي", isAudioCapable = true, isVisualCapable = false, defaultOrder = 3),
    MUSIC("5. الموسيقى", isAudioCapable = true, isVisualCapable = false, defaultOrder = 4),
    VOICEOVER("6. التعليق الصوتي", isAudioCapable = true, isVisualCapable = false, defaultOrder = 5),
    TEXTS("7. النصوص", isAudioCapable = false, isVisualCapable = true, defaultOrder = 6),
    SUBTITLES("8. الترجمة", isAudioCapable = false, isVisualCapable = true, defaultOrder = 7),
    LOGOS_AND_EFFECTS("9. الشعارات والمؤثرات", isAudioCapable = false, isVisualCapable = true, defaultOrder = 8)
}

// ==================== 2. Keyframe Animation & Easing Curves ====================

enum class KeyframeProperty(
    val labelAr: String,
    val defaultValue: Float,
    val minValue: Float,
    val maxValue: Float
) {
    SCALE("الحجم", 1.0f, 0.15f, 3.0f),
    POSITION_X("الموضع الأفقي (X)", 0.5f, 0.0f, 1.0f),
    POSITION_Y("الموضع الرأسي (Y)", 0.5f, 0.0f, 1.0f),
    ROTATION("الدوران (°)", 0.0f, -180f, 180f),
    OPACITY("الشفافية", 1.0f, 0.0f, 1.0f),
    COLOR_INTENSITY("اللون والتشبع", 1.0f, 0.0f, 2.0f),
    AUDIO_VOLUME("الصوت", 1.0f, 0.0f, 2.0f),
    EFFECT_LEVEL("مستوى التأثير", 0.0f, 0.0f, 1.0f),
    ZOOM("التقريب (Zoom)", 1.0f, 1.0f, 2.5f)
}

enum class EasingCurveType(val labelAr: String) {
    LINEAR("خطي (Linear)"),
    EASE_IN("دخول متدرج (Ease In)"),
    EASE_OUT("خروج متدرج (Ease Out)"),
    EASE_IN_OUT("سلس من الطرفين (Ease In-Out)"),
    BEZIER_SNAP("سريع الوسط (Bezier Snap)"),
    SPRING_OVERSHOOT("مرن نابض (Spring)")
}

data class ClipKeyframe(
    val id: String,
    val property: KeyframeProperty,
    val localTimeMs: Long,
    val value: Float,
    val easing: EasingCurveType = EasingCurveType.EASE_IN_OUT
)

// ==================== 3. Motion Graphics Library (9 Categories) ====================

enum class MotionGraphicCategory(val labelAr: String) {
    INTROS("مقدمات"),
    OUTROS("خواتيم"),
    CINEMATIC_TITLES("عناوين سينمائية"),
    LOWER_THIRD("Lower Third"),
    ANIMATED_STICKERS("ملصقات متحركة"),
    FRAMES("إطارات"),
    POINTERS("مؤشرات"),
    ARROWS("أسهم"),
    TEXT_EFFECTS("تأثيرات نصية")
}

enum class MotionEnterExitStyle(val labelAr: String) {
    NONE("ثابت"),
    FADE("تلاشي"),
    SLIDE_HORIZONTAL("حركة أفقية"),
    SLIDE_VERTICAL("حركة رأسية"),
    SCALE_POP("تغير الحجم (تكبير/تصغير)"),
    KINETIC_SWEEP("انزلاق سينمائي مع إضاءة")
}

data class MotionGraphicTemplate(
    val id: String,
    val category: MotionGraphicCategory,
    val nameAr: String,
    val defaultText: String,
    val accentColorArgb: Long,
    val backgroundColorArgb: Long,
    val enterStyle: MotionEnterExitStyle,
    val exitStyle: MotionEnterExitStyle,
    val recommendedDurationMs: Long = 3500L,
    val shapeKind: CompositingShapeKind = CompositingShapeKind.PILL_BADGE
)

data class MotionGraphicConfig(
    val templateId: String? = null,
    val category: MotionGraphicCategory = MotionGraphicCategory.CINEMATIC_TITLES,
    val enterStyle: MotionEnterExitStyle = MotionEnterExitStyle.FADE,
    val exitStyle: MotionEnterExitStyle = MotionEnterExitStyle.FADE,
    val animDurationMs: Long = 600L,
    val pulseLoopIntensity: Float = 0.0f
)

// ==================== 4. Compositing, Shapes, Masks, Blend Modes & Layouts ====================

enum class CompositingBlendMode(val labelAr: String) {
    NORMAL("عادي (Normal)"),
    MULTIPLY("مضاعفة (Multiply)"),
    SCREEN("إضاءة الشاشة (Screen)"),
    OVERLAY("تراكب (Overlay)"),
    DARKEN("تعتيم (Darken)"),
    LIGHTEN("تفتيح (Lighten)"),
    ADD("إضافة ضوئية (Add)")
}

enum class CompositingMaskShape(val labelAr: String) {
    NONE("بدون قناع"),
    RECTANGLE("قناع مستطيل"),
    ROUNDED_CARD("قناع بحواف ناعمة"),
    CIRCLE("قناع دائري / بيضاوي"),
    SPLIT_LEFT("نصف أيسر"),
    SPLIT_RIGHT("نصف أيمن")
}

enum class CompositingShapeKind(val labelAr: String) {
    NONE("بدون شكل"),
    RECTANGLE("مستطيل"),
    CIRCLE("دائرة"),
    PILL_BADGE("شريط كبسولة"),
    FRAME_BORDER("إطار حدودي"),
    ARROW_RIGHT("سهم توجيه"),
    POINTER_RING("مؤشر دائري"),
    TRIANGLE("مثلث")
}

enum class CompositingLayoutPreset(val labelAr: String) {
    CUSTOM("حر (حسب المواضع)"),
    FULL_FRAME("ملء الإطار"),
    PICTURE_IN_PICTURE("صورة داخل صورة (PiP)"),
    SPLIT_SCREEN_HORIZONTAL("انقسام شاشة أفقي"),
    SPLIT_SCREEN_VERTICAL("انقسام شاشة عمودي"),
    MULTI_WINDOW_GRID("تعدد النوافذ (Multi-Window)")
}

data class ClipCompositingConfig(
    val posX: Float = 0.5f,          // 0..1 normalized canvas center
    val posY: Float = 0.5f,          // 0..1 normalized canvas center
    val scale: Float = 1.0f,         // 0.1..3.0
    val rotationDeg: Float = 0.0f,   // -180..180
    val opacity: Float = 1.0f,       // 0..1
    val blendMode: CompositingBlendMode = CompositingBlendMode.NORMAL,
    val maskShape: CompositingMaskShape = CompositingMaskShape.NONE,
    val feathering: Float = 0.0f,    // 0..1 edge softness
    val shapeKind: CompositingShapeKind = CompositingShapeKind.NONE,
    val shapeColorArgb: Long = 0xFF00C2A8L,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val backgroundColorArgb: Long = 0xCC0F172AL,
    val fontSizeSp: Float = 30f,
    val borderWidthDp: Float = 3f,
    val pipCorner: Int = 1,          // 0=TL, 1=TR, 2=BL, 3=BR
    val chromaKeyEnabled: Boolean = false,
    val chromaKeyColorArgb: Long = 0xFF00D040L,
    val chromaKeySimilarity: Float = 0.28f,
    val chromaKeySmoothness: Float = 0.14f
)

// ==================== 5. Clips, Tracks & Project State ====================

data class MultiTrackClip(
    val id: String,
    val trackId: String,
    val title: String,
    val mediaUri: String? = null,
    val isImage: Boolean = false,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 4000L,
    val sourceDurationMs: Long = 4000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 4000L,
    val volume: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val transitionIn: VideoTransitionType = VideoTransitionType.NONE,
    val transitionOut: VideoTransitionType = VideoTransitionType.NONE,
    val transitionDurationMs: Long = 500L,
    val textContent: String = "",
    val hasAudio: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val isHdr: Boolean = false,
    val waveformPeaks: List<Float> = emptyList(),
    val keyframes: List<ClipKeyframe> = emptyList(),
    val motionGraphic: MotionGraphicConfig? = null,
    val compositing: ClipCompositingConfig = ClipCompositingConfig()
) {
    val endTimeMs: Long
        get() = startTimeMs + durationMs.coerceAtLeast(250L)
}

data class TimelineTrack(
    val id: String,
    val kind: TimelineTrackKind,
    val orderIndex: Int,
    val isLocked: Boolean = false,
    val isVisible: Boolean = true,
    val isMuted: Boolean = false,
    val volume: Float = 1.0f,
    val clips: List<MultiTrackClip> = emptyList()
)

// ==================== 6. Color Master Studio, Scopes & HDR ====================

data class ColorWheelAdjustment(
    val hueAngleDeg: Float = 0f,     // 0..360
    val strength: Float = 0f,        // 0..1 radial offset from wheel center
    val luminanceOffset: Float = 0f  // -0.4..+0.4
)

enum class HdrProcessingMode(val labelAr: String) {
    AUTO_DETECT("تلقائي حسب الشاشة والمصدر"),
    TONE_MAP_TO_SDR("تحويل HDR إلى SDR (Tone Mapping)"),
    PRESERVE_HDR("إبقاء HDR عند دعم الجهاز")
}

data class HdrDeviceStatus(
    val sourceHasHdr: Boolean = false,
    val sourceTransferLabel: String = "SDR (BT.709)",
    val displaySupportsHdr: Boolean = false,
    val deviceEncoderSupportsHdr10: Boolean = false
)

data class ColorMasterConfig(
    // 5-point normalized curves at X = [0.0, 0.25, 0.50, 0.75, 1.0]
    val lumaCurve: List<Float> = listOf(0f, 0.25f, 0.50f, 0.75f, 1f),
    val redCurve: List<Float> = listOf(0f, 0.25f, 0.50f, 0.75f, 1f),
    val greenCurve: List<Float> = listOf(0f, 0.25f, 0.50f, 0.75f, 1f),
    val blueCurve: List<Float> = listOf(0f, 0.25f, 0.50f, 0.75f, 1f),
    // 6-band hue adjustments: Red, Yellow, Green, Cyan, Blue, Magenta (-1..+1)
    val hueVsSaturation: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f),
    val hueVsHue: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f),
    // 3 Color Wheels
    val shadowsWheel: ColorWheelAdjustment = ColorWheelAdjustment(),
    val midtonesWheel: ColorWheelAdjustment = ColorWheelAdjustment(),
    val highlightsWheel: ColorWheelAdjustment = ColorWheelAdjustment(),
    // Basic & Tonal
    val exposureEv: Float = 0.0f,     // -2.0..+2.0
    val highlights: Float = 0.0f,     // -1.0..+1.0
    val midtones: Float = 0.0f,       // -1.0..+1.0
    val shadows: Float = 0.0f,        // -1.0..+1.0
    val temperature: Float = 0.0f,    // -1.0..+1.0
    val tint: Float = 0.0f,           // -1.0..+1.0
    val vibrance: Float = 0.0f,       // -1.0..+1.0
    val saturation: Float = 1.0f,     // 0.0..2.0
    val hdrMode: HdrProcessingMode = HdrProcessingMode.AUTO_DETECT
) {
    val isModified: Boolean
        get() = exposureEv != 0f || highlights != 0f || midtones != 0f || shadows != 0f ||
            temperature != 0f || tint != 0f || vibrance != 0f || saturation != 1f ||
            shadowsWheel.strength > 0.01f || shadowsWheel.luminanceOffset != 0f ||
            midtonesWheel.strength > 0.01f || midtonesWheel.luminanceOffset != 0f ||
            highlightsWheel.strength > 0.01f || highlightsWheel.luminanceOffset != 0f ||
            hueVsSaturation.any { kotlin.math.abs(it) > 0.01f } ||
            hueVsHue.any { kotlin.math.abs(it) > 0.01f } ||
            lumaCurve != listOf(0f, 0.25f, 0.50f, 0.75f, 1f) ||
            redCurve != listOf(0f, 0.25f, 0.50f, 0.75f, 1f) ||
            greenCurve != listOf(0f, 0.25f, 0.50f, 0.75f, 1f) ||
            blueCurve != listOf(0f, 0.25f, 0.50f, 0.75f, 1f) ||
            hdrMode == HdrProcessingMode.TONE_MAP_TO_SDR
}

data class VideoScopesSnapshot(
    val lumaHistogram: FloatArray = FloatArray(64),
    val redHistogram: FloatArray = FloatArray(64),
    val greenHistogram: FloatArray = FloatArray(64),
    val blueHistogram: FloatArray = FloatArray(64),
    val waveformCols: Int = 64,
    val waveformRows: Int = 40,
    val waveformDensity: FloatArray = FloatArray(64 * 40),
    val paradeCols: Int = 24,
    val paradeRows: Int = 36,
    val paradeR: FloatArray = FloatArray(24 * 36),
    val paradeG: FloatArray = FloatArray(24 * 36),
    val paradeB: FloatArray = FloatArray(24 * 36),
    val vectorSize: Int = 48,
    val vectorscopeDensity: FloatArray = FloatArray(48 * 48)
)

data class MultiTrackProjectState(
    val projectId: String,
    val projectName: String = "مشروع متعدد المسارات",
    val canvasWidth: Int = 1280,
    val canvasHeight: Int = 720,
    val fps: Int = 30,
    val layoutPreset: CompositingLayoutPreset = CompositingLayoutPreset.CUSTOM,
    val tracks: List<TimelineTrack> = emptyList(),
    val colorMaster: ColorMasterConfig = ColorMasterConfig(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val totalDurationMs: Long
        get() = tracks.flatMap { it.clips }.maxOfOrNull { it.endTimeMs }?.coerceAtLeast(4000L) ?: 4000L
}

data class SavedMultiTrackProjectSummary(
    val projectId: String,
    val projectName: String,
    val filePath: String,
    val updatedAtMs: Long,
    val clipCount: Int,
    val totalDurationMs: Long
)
