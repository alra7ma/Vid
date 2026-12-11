package com.vidiohatak.domain

enum class CameraStudioTab(val labelAr: String, val subtitleAr: String) {
    PRO_CAMERA("1. الكاميرا الاحترافية", "تصوير فيديو وصور مع تحكم يدوي حقيقي"),
    SCREEN_RECORDER("2. مسجل الشاشة", "تسجيل الشاشة والميكروفون والصوت الداخلي الرسمي"),
    TELEPROMPTER("3. الملقن (Teleprompter)", "قراءة النص أثناء التسجيل وتمرير ذكي وحفظ النص"),
    MULTI_CAMERA("4. متعدد الكاميرات", "مزامنة عدة زوايا (صوت/توقيت/يدوي) وبناء متعدد الزوايا"),
    MULTI_CAM_COMPOSITING("5. التركيب والعزل", "طبقات، أقنعة، شفافية، Blend، كروما، PiP وانقسام"),
    PRIVACY_CLEANER("6. منظف الخصوصية", "إزالة GPS وEXIF وتمويه الوجوه واللوحات والهواتف مع تتبع")
}

// ==================== 1. Pro Camera Studio ====================

enum class CameraLensOption(val labelAr: String) {
    BACK("الخلفية"),
    FRONT("الأمامية")
}

enum class CameraCaptureMode(val labelAr: String) {
    VIDEO("فيديو"),
    PHOTO("صورة")
}

enum class CameraResolutionPreset(val labelAr: String, val widthPx: Int, val heightPx: Int) {
    SD_480P("SD (480p)", 720, 480),
    HD_720P("HD (720p)", 1280, 720),
    FHD_1080P("FHD (1080p)", 1920, 1080),
    UHD_4K("4K UHD (2160p)", 3840, 2160)
}

enum class CameraAwbOption(val camera2Value: Int, val labelAr: String) {
    AUTO(1, "تلقائي (AWB)"),
    INCANDESCENT(2, "تنجستن دافئ"),
    FLUORESCENT(3, "فلورسنت"),
    DAYLIGHT(5, "ضوء النهار"),
    CLOUDY(6, "غائم"),
    SHADE(8, "ظل")
}

enum class CameraFocusOption(val camera2Value: Int, val labelAr: String) {
    CONTINUOUS_VIDEO(3, "تلقائي مستمر (فيديو)"),
    CONTINUOUS_PICTURE(4, "تلقائي مستمر (صور)"),
    AUTO(1, "تركيز باللمس (AF)"),
    MACRO(2, "قريب (Macro)")
}

enum class CameraStabilizationOption(val labelAr: String) {
    OFF("إيقاف"),
    STANDARD_VIDEO_EIS("تثبيت رقمي (EIS)"),
    OPTICAL_OIS("تثبيت بصري (OIS)")
}

data class CameraFpsRangeOption(
    val minFps: Int,
    val maxFps: Int
) {
    val label: String get() = if (minFps == maxFps) "${maxFps} FPS" else "${minFps}-${maxFps} FPS"
}

data class CameraHardwareCapabilities(
    val hasBackCamera: Boolean = true,
    val hasFrontCamera: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val supportedResolutions: List<CameraResolutionPreset> = listOf(CameraResolutionPreset.HD_720P),
    val supportedFpsRanges: List<CameraFpsRangeOption> = listOf(CameraFpsRangeOption(30, 30)),
    val supportedAwbModes: List<CameraAwbOption> = listOf(CameraAwbOption.AUTO),
    val supportedFocusModes: List<CameraFocusOption> = listOf(CameraFocusOption.CONTINUOUS_VIDEO),
    val supportedStabilizations: List<CameraStabilizationOption> = listOf(CameraStabilizationOption.OFF),
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 1.0f,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val exposureStepEv: Float = 0f,
    val inspectionSummaryAr: String = ""
)

data class ProCameraSettings(
    val lens: CameraLensOption = CameraLensOption.BACK,
    val captureMode: CameraCaptureMode = CameraCaptureMode.VIDEO,
    val resolution: CameraResolutionPreset = CameraResolutionPreset.FHD_1080P,
    val fpsRange: CameraFpsRangeOption = CameraFpsRangeOption(30, 30),
    val awb: CameraAwbOption = CameraAwbOption.AUTO,
    val focus: CameraFocusOption = CameraFocusOption.CONTINUOUS_VIDEO,
    val stabilization: CameraStabilizationOption = CameraStabilizationOption.OFF,
    val zoomRatio: Float = 1.0f,
    val exposureIndex: Int = 0,
    val timerSeconds: Int = 0,
    val torchEnabled: Boolean = false,
    val recordAudio: Boolean = true
)

data class CameraCapturedItem(
    val id: String,
    val filePath: String,
    val uriString: String,
    val isVideo: Boolean,
    val title: String,
    val resolutionLabel: String,
    val durationMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

// ==================== 2. Screen Recorder ====================

enum class ScreenRecordResolution(val labelAr: String, val maxShortSidePx: Int, val bitrateBps: Int) {
    HD_720P("HD 720p", 720, 6_000_000),
    FHD_1080P("Full HD 1080p", 1080, 10_000_000),
    NATIVE("الدقة الأصلية للشاشة", 0, 14_000_000)
}

enum class ScreenRecordAudioSource(val labelAr: String, val requiresAndroid10: Boolean, val requiresMic: Boolean) {
    NONE("بدون صوت", requiresAndroid10 = false, requiresMic = false),
    MICROPHONE("الميكروفون فقط", requiresAndroid10 = false, requiresMic = true),
    INTERNAL_SYSTEM("الصوت الداخلي للنظام (Android 10+)", requiresAndroid10 = true, requiresMic = false),
    MIC_AND_INTERNAL("الميكروفون + الصوت الداخلي معاً", requiresAndroid10 = true, requiresMic = true)
}

enum class ScreenRecordStatus(val labelAr: String) {
    IDLE("جاهز للتسجيل"),
    RECORDING("جاري التسجيل..."),
    PAUSED("متوقف مؤقتاً"),
    FINALIZING("جاري الحفظ والتجميع...")
}

data class ScreenRecorderConfig(
    val resolution: ScreenRecordResolution = ScreenRecordResolution.FHD_1080P,
    val fps: Int = 30,
    val audioSource: ScreenRecordAudioSource = ScreenRecordAudioSource.MICROPHONE,
    val autoSaveToWorkspace: Boolean = true
)

// ==================== 3. Teleprompter ====================

enum class TeleprompterAlignment(val labelAr: String) {
    RIGHT("يمين (RTL)"),
    CENTER("توسيط"),
    LEFT("يسار")
}

data class TeleprompterConfig(
    val scriptText: String = "",
    val scrollSpeedPxPerSec: Float = 42f, // 12..140
    val fontSizeSp: Float = 26f,         // 16..54
    val alignment: TeleprompterAlignment = TeleprompterAlignment.RIGHT,
    val countdownSeconds: Int = 3,       // 0..10
    val mirrorText: Boolean = false,
    val panelOpacity: Float = 0.62f,     // 0.2..0.9
    val saveScriptWithRecording: Boolean = true
)

// ==================== 4 & 5. Multi-Camera Studio & Compositing ====================

enum class MultiCameraSyncMethod(val labelAr: String, val detailAr: String) {
    AUDIO_CORRELATION("مزامنة الصوت التلقائية", "تطابق بصمة الصوت بين الكاميرات لحساب الفارق الزمني بدقة دون افتراض تزامن الساعات"),
    TIMECODE_METADATA("مزامنة التوقيت (تقديرية)", "محاذاة أولية بالفرق الزمني للملفات مع قابلية التعديل اليدوي دائماً"),
    MANUAL_OFFSET("مزامنة يدوية دقيقة", "إزاحة يدوية بالميلي ثانية (-30ث إلى +30ث) لكل كاميرا مع معاينة فورية")
}

enum class MultiCameraLayoutMode(val labelAr: String) {
    SINGLE_SWITCHER("تبديل الزوايا (Multi-Cam Cut)"),
    PICTURE_IN_PICTURE("صورة داخل صورة (PiP)"),
    SPLIT_HORIZONTAL("انقسام أفقي (يمين / يسار)"),
    SPLIT_VERTICAL("انقسام عمودي (أعلى / أسفل)"),
    GRID_2X2("شبكة 4 كاميرات (2×2)"),
    CUSTOM_LAYERS("طبقات مركّبة مخصصة")
}

data class MultiCameraAngleClip(
    val id: String,
    val angleLabel: String,
    val uriString: String,
    val title: String,
    val durationMs: Long,
    val syncOffsetMs: Long = 0L,
    val syncConfidence: Float? = null,
    val creationTimeMs: Long? = null,
    val layerOrder: Int = 0,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val compositing: ClipCompositingConfig = ClipCompositingConfig()
)

data class MultiCameraSwitchEvent(
    val id: String,
    val atTimelineMs: Long,
    val activeAngleId: String
)

data class MultiCameraProjectConfig(
    val layoutMode: MultiCameraLayoutMode = MultiCameraLayoutMode.SINGLE_SWITCHER,
    val syncMethod: MultiCameraSyncMethod = MultiCameraSyncMethod.AUDIO_CORRELATION,
    val angles: List<MultiCameraAngleClip> = emptyList(),
    val switchEvents: List<MultiCameraSwitchEvent> = emptyList(),
    val usePrimaryAudioOnly: Boolean = true,
    val primaryAudioAngleId: String? = null
)

// ==================== 6. Privacy Media Cleaner ====================

data class ExifCleanResult(
    val originalPathOrUri: String,
    val cleanedFilePath: String,
    val strippedTagNames: List<String>,
    val gpsRemoved: Boolean,
    val sanitizedDimensions: String
)

data class PrivacyCleanerPreviewState(
    val mediaUri: String? = null,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
    val previewTimestampMs: Long = 0L,
    val stripLocationAndMetadata: Boolean = true,
    val regions: List<PrivacyRegionTrack> = emptyList(),
    val lastExifResult: ExifCleanResult? = null,
    val exportedOutputUri: String? = null
)
