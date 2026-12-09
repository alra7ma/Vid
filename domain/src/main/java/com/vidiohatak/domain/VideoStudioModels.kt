package com.vidiohatak.domain

enum class VideoTransitionType(val labelAr: String) {
    NONE("بدون انتقال"),
    FADE_IN("Fade In (تلاشي دخول)"),
    FADE_OUT("Fade Out (تلاشي خروج)"),
    DISSOLVE("Dissolve (ذوبان)"),
    CROSSFADE("Crossfade (مزج متدرج)"),
    SLIDE("Slide (انزلاق)"),
    ZOOM("Zoom (تكبير)"),
    WIPE("Wipe (مسح)"),
    PUSH("Push (دفع)"),
    BLUR_TRANSITION("Blur Transition (تمويه)"),
    SMOOTH_TRANSITION("Smooth Transition (سلس)")
}

enum class SpeedCurvePreset(val labelAr: String) {
    CONSTANT("سرعة ثابتة"),
    RAMP_UP("Speed Ramp (تصاعدي)"),
    RAMP_DOWN("Speed Ramp (تنازلي)"),
    PULSE_FAST("منحنى نبضي (Pulse)"),
    EASE_WAVE("منحنى سلس (Wave)"),
    CUSTOM_CURVE("منحنى مخصص")
}

data class VideoSpeedConfig(
    val speedMultiplier: Float = 1.0f,
    val curvePreset: SpeedCurvePreset = SpeedCurvePreset.CONSTANT,
    val startSpeed: Float = 1.0f,
    val midSpeed: Float = 1.0f,
    val endSpeed: Float = 1.0f,
    val isReversed: Boolean = false,
    val freezeAtLocalMs: Long? = null,
    val freezeDurationMs: Long = 2000L
) {
    val effectiveAverageMultiplier: Float
        get() = when (curvePreset) {
            SpeedCurvePreset.CONSTANT -> speedMultiplier.coerceIn(0.25f, 4.0f)
            SpeedCurvePreset.RAMP_UP -> ((0.6f + speedMultiplier.coerceIn(0.5f, 4.0f)) / 2f)
            SpeedCurvePreset.RAMP_DOWN -> ((speedMultiplier.coerceIn(0.5f, 4.0f) + 0.5f) / 2f)
            SpeedCurvePreset.PULSE_FAST -> ((0.85f + speedMultiplier.coerceIn(1.0f, 4.0f) * 2f + 0.85f) / 4f)
            SpeedCurvePreset.EASE_WAVE -> ((0.7f + speedMultiplier.coerceIn(0.5f, 4.0f)) / 2f)
            SpeedCurvePreset.CUSTOM_CURVE -> ((startSpeed + midSpeed + endSpeed) / 3f).coerceIn(0.25f, 4.0f)
        }
}

enum class VideoAspectPreset(val labelAr: String, val ratio: Float?) {
    ORIGINAL("الأصلي", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_3_4("3:4", 3f / 4f),
    CUSTOM("مقاس مخصص", null)
}

enum class VideoFitMode(val labelAr: String) {
    FIT("Fit (ملاءمة)"),
    FILL("Fill (ملء)"),
    CROP("Crop (اقتصاص)"),
    BLUR_BACKGROUND("Blur Background (خلفية ضبابية)")
}

data class VideoTransformConfig(
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val aspectPreset: VideoAspectPreset = VideoAspectPreset.ORIGINAL,
    val fitMode: VideoFitMode = VideoFitMode.FIT,
    val customWidth: Int = 1080,
    val customHeight: Int = 1920,
    val targetResolutionHeight: Int = 0,
    val targetFps: Int = 30,
    val cropLeft: Float = 0f,
    val cropRight: Float = 1f,
    val cropTop: Float = 0f,
    val cropBottom: Float = 1f,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f
)

enum class CinematicLookPreset(val labelAr: String) {
    NONE("بدون فلتر سينمائي"),
    TEAL_ORANGE("سينمائي Teal & Orange"),
    NOIR("كلاسيكي داكن Noir"),
    GOLDEN_HOUR("الساعة الذهبية"),
    CYBER_NEON("نيون حديث"),
    MATTE_FILM("فيلم مطفأ")
}

data class VideoVisualEffectsConfig(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    val shadows: Float = 0f,
    val sharpness: Float = 0f,
    val opacity: Float = 1f,
    val filmGrain: Float = 0f,
    val vignette: Float = 0f,
    val glow: Float = 0f,
    val lensBlur: Float = 0f,
    val lensFlare: Float = 0f,
    val motionBlur: Float = 0f,
    val vintage: Float = 0f,
    val blackAndWhite: Boolean = false,
    val cinematicLook: CinematicLookPreset = CinematicLookPreset.NONE
) {
    val hasActiveEffects: Boolean
        get() = brightness != 0f ||
            contrast != 1f ||
            saturation != 1f ||
            temperature != 0f ||
            shadows != 0f ||
            sharpness > 0.01f ||
            opacity < 0.99f ||
            filmGrain > 0.01f ||
            vignette > 0.01f ||
            glow > 0.01f ||
            lensBlur > 0.01f ||
            lensFlare > 0.01f ||
            motionBlur > 0.01f ||
            vintage > 0.01f ||
            blackAndWhite ||
            cinematicLook != CinematicLookPreset.NONE
}

enum class TextFontStyle(val labelAr: String) {
    SANS("حديث (Sans)"),
    BOLD("عريض (Bold)"),
    SERIF("كلاسيكي (Serif)"),
    MONO("تقني (Mono)")
}

enum class TextOverlayAnimation(val labelAr: String) {
    NONE("بدون حركة"),
    FADE("تلاشي"),
    SLIDE_UP("صعود"),
    SLIDE_DOWN("هبوط"),
    ZOOM("تكبير"),
    TYPEWRITER("كتابة متتابعة")
}

data class TextOverlayItem(
    val id: String,
    val text: String,
    val fontStyle: TextFontStyle = TextFontStyle.BOLD,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val fontSizeSp: Float = 32f,
    val strokeColorArgb: Long = 0xFF000000L,
    val strokeWidthDp: Float = 3f,
    val shadowEnabled: Boolean = true,
    val shadowColorArgb: Long = 0xCC000000L,
    val backgroundColorArgb: Long = 0xFF101820L,
    val backgroundAlpha: Float = 0.45f,
    val positionX: Float = 0.5f,
    val positionY: Float = 0.80f,
    val startMs: Long = 0L,
    val endMs: Long = 5000L,
    val enterAnimation: TextOverlayAnimation = TextOverlayAnimation.FADE,
    val exitAnimation: TextOverlayAnimation = TextOverlayAnimation.FADE,
    val animationDurationMs: Long = 450L,
    val isRtl: Boolean = true
)

enum class WatermarkKind(val labelAr: String) {
    TEXT("علامة نصية"),
    IMAGE("علامة مصورة")
}

data class WatermarkConfig(
    val enabled: Boolean = false,
    val kind: WatermarkKind = WatermarkKind.TEXT,
    val text: String = "",
    val imageUri: String? = null,
    val positionX: Float = 0.86f,
    val positionY: Float = 0.12f,
    val scaleFraction: Float = 0.18f,
    val opacity: Float = 0.72f,
    val startMs: Long = 0L,
    val endMs: Long? = null
)

data class TimelineAudioTrack(
    val originalVolume: Float = 1.0f,
    val muteOriginal: Boolean = false,
    val musicUri: String? = null,
    val musicTitle: String? = null,
    val musicVolume: Float = 0.50f,
    val loopMusic: Boolean = true,
    val voiceoverUri: String? = null,
    val voiceoverTitle: String? = null,
    val voiceoverVolume: Float = 1.0f,
    val voiceoverStartMs: Long = 0L
)

data class StudioTimelineClip(
    val id: String,
    val sourceUri: String,
    val title: String,
    val isImage: Boolean = false,
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 30f,
    val hasAudio: Boolean = true,
    val speedConfig: VideoSpeedConfig = VideoSpeedConfig(),
    val transitionIn: VideoTransitionType = VideoTransitionType.NONE,
    val transitionInDurationMs: Long = 600L,
    val transitionOut: VideoTransitionType = VideoTransitionType.NONE,
    val transitionOutDurationMs: Long = 600L,
    val isIntroOrOutro: Boolean = false
) {
    val trimmedSourceDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(250L)

    val outputDurationMs: Long
        get() {
            val base = (trimmedSourceDurationMs / speedConfig.effectiveAverageMultiplier).toLong().coerceAtLeast(200L)
            val freezeExtra = if (!isImage && speedConfig.freezeAtLocalMs != null) speedConfig.freezeDurationMs else 0L
            return base + freezeExtra
        }
}

data class VideoStudioProjectState(
    val projectName: String = "مشروع فيديو جديد",
    val clips: List<StudioTimelineClip> = emptyList(),
    val transform: VideoTransformConfig = VideoTransformConfig(),
    val visualEffects: VideoVisualEffectsConfig = VideoVisualEffectsConfig(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val watermark: WatermarkConfig = WatermarkConfig(),
    val audio: TimelineAudioTrack = TimelineAudioTrack()
) {
    val totalDurationMs: Long
        get() = clips.sumOf { it.outputDurationMs }
}

data class MultiTrimRange(
    val id: String,
    val label: String,
    val startMs: Long,
    val endMs: Long
)

enum class SplitMode(val labelAr: String) {
    TWO_PARTS("تقسيم إلى جزأين"),
    EQUAL_PARTS("أجزاء متساوية بالمدة"),
    EXACT_TIMESTAMPS("توقيتات محددة"),
    USER_COUNT("عدد مقاطع محدد")
}
