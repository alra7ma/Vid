package com.vidiohatak.domain

enum class ProcessingCapabilityTier(val labelAr: String, val badgeHintAr: String) {
    LOCAL_IMMEDIATE("معالجة محلية فورية", "يعمل مباشرة على جهازك دون إنترنت أو رفع ملفات"),
    ONNX_OPTIONAL("نموذج ONNX محلي", "يعمل محلياً بالكامل بعد تنزيل أو استيراد نموذج ONNX"),
    CLOUD_CONSENT("خدمة سحابية اختيارية", "يتطلب اتصالا وموافقتك الصريحة قبل رفع الملف")
}

// ==================== 1. Video Enhancement Lab & LUTs ====================

enum class VideoUpscaleTarget(val labelAr: String, val scaleFactor: Float, val maxHeightPx: Int) {
    ORIGINAL("الدقة الأصلية (1x)", 1.0f, 0),
    HD_1080P("رفع دقة تقديري حتى 1080p", 1.5f, 1080),
    UHD_4K("رفع دقة تقديري حتى 4K (2x)", 2.0f, 2160)
}

enum class FrameInterpolationTarget(val labelAr: String, val targetFps: Int) {
    ORIGINAL("الإطارات الأصلية", 0),
    SMOOTH_60("استيفاء سلس إلى 60 إطار/ث", 60),
    DOUBLE_RATE("مضاعفة الإطارات بتوليد بيني (2x)", -2)
}

data class WhiteBalanceConfig(
    val temperature: Float = 0f, // -1f (بارد) .. +1f (دافئ)
    val tint: Float = 0f         // -1f (أخضر) .. +1f (أرجواني)
)

data class ColorGradingConfig(
    val presetId: String = "none",
    val shadowsLift: Float = 0f,     // -0.5..0.5
    val midtonesGamma: Float = 1.0f, // 0.6..1.5
    val highlightsGain: Float = 1.0f // 0.6..1.5
)

data class LutPreset(
    val id: String,
    val nameAr: String,
    val descriptionAr: String,
    val isBuiltIn: Boolean,
    val cubeFilePath: String? = null,
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val vibrance: Float = 0f,
    val whiteBalance: WhiteBalanceConfig = WhiteBalanceConfig(),
    val grading: ColorGradingConfig = ColorGradingConfig(),
    val clarity: Float = 0f
)

data class ParsedCubeLut(
    val title: String,
    val size: Int,
    val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
    val rgbTable: FloatArray // size * size * size * 3
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedCubeLut) return false
        return title == other.title && size == other.size && rgbTable.contentEquals(other.rgbTable)
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + size
        result = 31 * result + rgbTable.contentHashCode()
        return result
    }
}

data class StabilizationSample(
    val timeUs: Long,
    val shiftNormX: Float,
    val shiftNormY: Float
)

data class StabilizationAnalysisResult(
    val sampleCount: Int,
    val averageShakePx: Float,
    val recommendedZoom: Float,
    val samples: List<StabilizationSample>
)

data class VideoEnhancementConfig(
    val denoiseStrength: Float = 0f,          // 0..1
    val brightness: Float = 0f,               // -0.5..0.5
    val contrast: Float = 1.0f,               // 0.5..1.8
    val saturation: Float = 1.0f,             // 0..2.0
    val vibrance: Float = 0f,                 // -0.5..1.0
    val clarity: Float = 0f,                  // 0..1.2
    val compressionCleanup: Float = 0f,       // 0..1 (deblock/deband)
    val stabilizeVideo: Boolean = false,
    val stabilizationStrength: Float = 0.75f, // 0..1
    val whiteBalance: WhiteBalanceConfig = WhiteBalanceConfig(),
    val grading: ColorGradingConfig = ColorGradingConfig(),
    val upscaleTarget: VideoUpscaleTarget = VideoUpscaleTarget.ORIGINAL,
    val frameInterpolation: FrameInterpolationTarget = FrameInterpolationTarget.ORIGINAL,
    val activeLutId: String? = null,
    val lutIntensity: Float = 1.0f            // 0..1
) {
    val hasActiveGpuAdjustments: Boolean
        get() = denoiseStrength > 0.01f ||
            kotlin.math.abs(brightness) > 0.01f ||
            kotlin.math.abs(contrast - 1f) > 0.01f ||
            kotlin.math.abs(saturation - 1f) > 0.01f ||
            kotlin.math.abs(vibrance) > 0.01f ||
            clarity > 0.01f ||
            compressionCleanup > 0.01f ||
            stabilizeVideo ||
            kotlin.math.abs(whiteBalance.temperature) > 0.01f ||
            kotlin.math.abs(whiteBalance.tint) > 0.01f ||
            kotlin.math.abs(grading.shadowsLift) > 0.01f ||
            kotlin.math.abs(grading.midtonesGamma - 1f) > 0.01f ||
            kotlin.math.abs(grading.highlightsGain - 1f) > 0.01f ||
            activeLutId != null
}

// ==================== 2. AI Visual Isolation & Masking ====================

enum class VisualIsolationMode(
    val labelAr: String,
    val tier: ProcessingCapabilityTier
) {
    NONE("بدون عزل", ProcessingCapabilityTier.LOCAL_IMMEDIATE),
    CHROMA_KEY_GREEN("كروما خضراء (Green Screen)", ProcessingCapabilityTier.LOCAL_IMMEDIATE),
    CHROMA_KEY_CUSTOM("مفتاح لوني مخصص (Chroma Key)", ProcessingCapabilityTier.LOCAL_IMMEDIATE),
    SUBJECT_SALIENCE("عزل العنصر/الشخص محلياً", ProcessingCapabilityTier.LOCAL_IMMEDIATE),
    MANUAL_MASK("قناع يدوي حر (Masking)", ProcessingCapabilityTier.LOCAL_IMMEDIATE),
    ONNX_SEGMENTATION("عزل عصبي متقدم (ONNX)", ProcessingCapabilityTier.ONNX_OPTIONAL)
}

enum class IsolationBackgroundMode(val labelAr: String) {
    TRANSPARENT_CHECKER("شفاف / شاشة سوداء أو PNG"),
    SOLID_COLOR("تغيير لون الخلفية"),
    BLUR_BACKGROUND("تمويه الخلفية (Bokeh)"),
    CUSTOM_IMAGE("استبدال الخلفية بصورة")
}

data class ManualMaskStroke(
    val normX: Float,
    val normY: Float,
    val radiusFraction: Float = 0.055f,
    val keepForeground: Boolean = true
)

data class VisualIsolationConfig(
    val mode: VisualIsolationMode = VisualIsolationMode.NONE,
    val backgroundMode: IsolationBackgroundMode = IsolationBackgroundMode.BLUR_BACKGROUND,
    val keyColorArgb: Long = 0xFF00D040L,
    val keySimilarity: Float = 0.28f,      // 0.05..0.75
    val keySmoothness: Float = 0.14f,      // 0.02..0.45
    val spillSuppression: Float = 0.65f,   // 0..1
    val edgeFeather: Float = 0.22f,        // 0..1
    val edgeChoke: Float = 0f,             // -0.5..0.5
    val foregroundOpacity: Float = 1.0f,   // 0.1..1.0
    val invertMask: Boolean = false,
    val backgroundColorArgb: Long = 0xFF0C1B2EL,
    val backgroundBlurStrength: Float = 0.65f, // 0..1
    val backgroundImageUri: String? = null,
    val trackSubjectWithMask: Boolean = false,
    val manualStrokes: List<ManualMaskStroke> = emptyList()
)

// ==================== 3. Smart Motion Tracking & Visual Privacy ====================

enum class MotionTrackTargetType(val labelAr: String) {
    TEXT("نص"),
    LOGO("شعار"),
    SPORTS_OBJECT("جسم رياضي"),
    VEHICLE("سيارة"),
    CUSTOM_REGION("منطقة محددة"),
    FACE_PRIVACY("وجه (للتمويه)"),
    PLATE_PRIVACY("لوحة سيارة (للتمويه)")
}

data class TrackedKeyframe(
    val timeMs: Long,
    val centerX: Float,   // 0..1
    val centerY: Float,   // 0..1
    val widthFrac: Float, // 0..1
    val heightFrac: Float,// 0..1
    val confidence: Float = 1.0f,
    val isManualOverride: Boolean = false
)

data class MotionTrackPath(
    val id: String,
    val label: String,
    val targetType: MotionTrackTargetType,
    val keyframes: List<TrackedKeyframe>,
    val attachOverlayText: String? = null
) {
    fun sampleAt(timeMs: Long): TrackedKeyframe? {
        if (keyframes.isEmpty()) return null
        if (keyframes.size == 1) return keyframes.first()
        val sorted = keyframes.sortedBy { it.timeMs }
        if (timeMs <= sorted.first().timeMs) return sorted.first()
        if (timeMs >= sorted.last().timeMs) return sorted.last()
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (timeMs in a.timeMs..b.timeMs) {
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
                val t = ((timeMs - a.timeMs) / span).coerceIn(0f, 1f)
                return TrackedKeyframe(
                    timeMs = timeMs,
                    centerX = a.centerX + (b.centerX - a.centerX) * t,
                    centerY = a.centerY + (b.centerY - a.centerY) * t,
                    widthFrac = a.widthFrac + (b.widthFrac - a.widthFrac) * t,
                    heightFrac = a.heightFrac + (b.heightFrac - a.heightFrac) * t,
                    confidence = minOf(a.confidence, b.confidence),
                    isManualOverride = a.isManualOverride || b.isManualOverride
                )
            }
        }
        return sorted.last()
    }
}

enum class PrivacyRegionType(val labelAr: String) {
    FACE("الوجوه"),
    LICENSE_PLATE("لوحات السيارات"),
    PHONE_NUMBER("أرقام الهواتف"),
    CUSTOM("منطقة محددة")
}

enum class PrivacyBlurStyle(val labelAr: String) {
    GAUSSIAN_BLUR("تمويه ناعم (Blur)"),
    PIXELATE("مربعات بيكسل (Pixelate)"),
    SOLID_MASK("تغطية صلبة")
}

data class PrivacyRegionTrack(
    val id: String,
    val regionType: PrivacyRegionType,
    val style: PrivacyBlurStyle = PrivacyBlurStyle.PIXELATE,
    val strength: Float = 0.80f, // 0.2..1.0
    val maskColorArgb: Long = 0xFF0A0D14L,
    val followMotion: Boolean = true,
    val trackPath: MotionTrackPath
)

// ==================== 4. Optional Vision ONNX Catalog ====================

enum class VisionModelCategory(val labelAr: String) {
    SEGMENTATION("عزل الخلفية والأشخاص"),
    UPSCALING("تكبير وتحسين التفاصيل"),
    INPAINTING("إزالة العناصر وترميم الصور")
}

data class VisionModelSpec(
    val id: String,
    val nameAr: String,
    val category: VisionModelCategory,
    val sizeMb: Int,
    val downloadUrl: String,
    val descriptionAr: String
)

data class InstalledVisionModel(
    val spec: VisionModelSpec,
    val filePath: String,
    val actualBytes: Long,
    val isValidOnnx: Boolean
)
