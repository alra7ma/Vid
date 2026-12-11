package com.vidiohatak.media

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.vidiohatak.domain.CapabilityAvailabilityStatus
import com.vidiohatak.domain.CapabilityItemReport
import com.vidiohatak.domain.DeviceHardwareCapabilities
import com.vidiohatak.domain.ExtensionPackSpec
import java.io.File

class DeviceCapabilityCenter(private val context: Context) {

    fun detectHardwareCapabilities(supportsBiometric: Boolean): DeviceHardwareCapabilities {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }

        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1024L)
        val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(256L)

        val storageDir = context.getExternalFilesDir(null) ?: Environment.getDataDirectory()
        val statFs = StatFs(storageDir.absolutePath)
        val freeStorageMb = statFs.availableBytes / (1024L * 1024L)
        val totalStorageMb = statFs.totalBytes / (1024L * 1024L)

        val hwDecoders = mutableListOf<String>()
        val hwEncoders = mutableListOf<String>()
        var supportsHevcEncode = false
        var supportsAv1Decode = false

        runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in codecList.codecInfos) {
                val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")
                }
                val supported = info.supportedTypes
                if (supported.any { it.equals("video/av01", true) } && !info.isEncoder) {
                    supportsAv1Decode = true
                }
                if (supported.any { it.equals("video/hevc", true) } && info.isEncoder && isHardware) {
                    supportsHevcEncode = true
                }
                if (isHardware && supported.any { it.startsWith("video/") }) {
                    if (info.isEncoder) hwEncoders.add(info.name) else hwDecoders.add(info.name)
                }
            }
        }

        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val hasMic = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        val hasCam = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

        val (recRes, recFps, recThreads, recSummary) = when {
            totalRamMb >= 7500 && hwEncoders.isNotEmpty() -> Quadruple(
                "4K (2160p)",
                60,
                (cores / 2).coerceIn(2, 6),
                "عتاد قوي جداً: يُنصح بالتصدير حتى 4K @ 60fps مع تسريع العتاد (${hwEncoders.first()})."
            )
            totalRamMb >= 4096 && hwEncoders.isNotEmpty() -> Quadruple(
                "FHD (1080p)",
                30,
                (cores / 2).coerceIn(2, 4),
                "عتاد متوازن: يُنصح بدقة 1080p @ 30fps لتحقيق أسرع تصدير واستهلاك حرارة منخفض."
            )
            else -> Quadruple(
                "HD (720p)",
                30,
                2,
                "ذاكرة أو عتاد محدود: يُنصح بدقة 720p @ 30fps وتقليل المهام المتزامنة لتفادي إغلاق الذاكرة."
            )
        }

        return DeviceHardwareCapabilities(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersionLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            supportedAbis = abis,
            cpuCores = cores,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            freeStorageMb = freeStorageMb,
            totalStorageMb = totalStorageMb,
            hwVideoDecoders = hwDecoders.distinct().take(6),
            hwVideoEncoders = hwEncoders.distinct().take(6),
            supportsHevcEncode = supportsHevcEncode,
            supportsAv1Decode = supportsAv1Decode,
            supportsBiometric = supportsBiometric,
            hasMicrophone = hasMic,
            hasCamera = hasCam,
            recommendedMaxResolution = recRes,
            recommendedFps = recFps,
            recommendedThreads = recThreads,
            recommendedCodec = if (supportsHevcEncode) "HEVC (H.265) / AVC" else "AVC (H.264)",
            processingSummaryAr = recSummary
        )
    }

    fun inspectCapabilityMatrix(
        hw: DeviceHardwareCapabilities,
        audioModelInstalled: Boolean,
        visionModelInstalled: Boolean,
        hasInternet: Boolean,
        hasCameraPermission: Boolean,
        hasMicPermission: Boolean
    ): List<CapabilityItemReport> {
        return listOf(
            CapabilityItemReport(
                id = "cap_video_export",
                title = "تحرير وتصدير الفيديو بالعتاد (Media3 + MediaCodec)",
                category = "الفيديو",
                status = if (hw.hwVideoEncoders.isNotEmpty()) CapabilityAvailabilityStatus.AVAILABLE else CapabilityAvailabilityStatus.EXPERIMENTAL,
                reasonAr = if (hw.hwVideoEncoders.isNotEmpty()) "تتوفر مشفرات عتاد (${hw.hwVideoEncoders.size})." else "يعمل بالترميز البرمجي الأبطأ."
            ),
            CapabilityItemReport(
                id = "cap_ai_cloud",
                title = "الذكاء الاصطناعي التوليدي والمخرج الذكي (Gemini)",
                category = "الذكاء الاصطناعي",
                status = if (hasInternet) CapabilityAvailabilityStatus.NEEDS_CONSENT else CapabilityAvailabilityStatus.NEEDS_INTERNET,
                reasonAr = "يتطلب اتصالاً بالإنترنت وموافقة المستخدم قبل إرسال أي وصف أو نص."
            ),
            CapabilityItemReport(
                id = "cap_audio_sep_onnx",
                title = "فصل الغناء والموسيقى محلياً (ONNX)",
                category = "الصوت",
                status = when {
                    hw.totalRamMb < 2500 -> CapabilityAvailabilityStatus.INCOMPATIBLE
                    audioModelInstalled -> CapabilityAvailabilityStatus.AVAILABLE
                    else -> CapabilityAvailabilityStatus.NEEDS_COMPONENT
                },
                reasonAr = if (audioModelInstalled) "النموذج المحلي جاهز ويعمل دون إنترنت." else "النموذج غير مضمن داخل APK لتقليل الحجم؛ يمكن تنزيله من مركز الإضافات."
            ),
            CapabilityItemReport(
                id = "cap_vision_onnx",
                title = "العزل البصري المتقدم (Vision ONNX)",
                category = "الصورة والفيديو",
                status = if (visionModelInstalled) CapabilityAvailabilityStatus.AVAILABLE else CapabilityAvailabilityStatus.NEEDS_COMPONENT,
                reasonAr = if (visionModelInstalled) "نموذج العزل مثبت محلياً." else "العزل الأساسي يعمل فوراً، ونموذج ONNX الدقيق اختياري عبر التنزيل."
            ),
            CapabilityItemReport(
                id = "cap_pro_cam",
                title = "الكاميرا الاحترافية وتسجيل الشاشة",
                category = "التصوير",
                status = when {
                    !hw.hasCamera -> CapabilityAvailabilityStatus.UNAVAILABLE
                    !hasCameraPermission -> CapabilityAvailabilityStatus.NEEDS_CONSENT
                    else -> CapabilityAvailabilityStatus.AVAILABLE
                },
                reasonAr = "يستخدم إمكانات Camera2 الفعلية وإذن الكاميرا/الميكروفون عند الطلب فقط."
            ),
            CapabilityItemReport(
                id = "cap_voice_cmd",
                title = "الأوامر الصوتية باللغة العربية",
                category = "المساعد الصوتي",
                status = when {
                    !hw.hasMicrophone -> CapabilityAvailabilityStatus.UNAVAILABLE
                    !hasMicPermission -> CapabilityAvailabilityStatus.NEEDS_CONSENT
                    else -> CapabilityAvailabilityStatus.AVAILABLE
                },
                reasonAr = "يبدأ الاستماع فقط عند ضغط زر الميكروفون وبعد منح إذن الصوت."
            ),
            CapabilityItemReport(
                id = "cap_vault_biometric",
                title = "الخزنة الخاصة + التشفير والبصمة",
                category = "الأمان",
                status = CapabilityAvailabilityStatus.AVAILABLE,
                reasonAr = if (hw.supportsBiometric) "تشفير AES-256-GCM + دعم البصمة وقفل الجهاز." else "تشفير AES-256-GCM + رمز PIN محلي."
            )
        )
    }

    fun getExtensionPacksCatalog(
        hw: DeviceHardwareCapabilities,
        audioModelInstalled: Boolean,
        visionModelInstalled: Boolean
    ): List<ExtensionPackSpec> {
        val packsRoot = File(context.filesDir, "extension_packs")
        fun installedMb(id: String): Int {
            val f = File(packsRoot, "$id.vhpack")
            return if (f.exists()) (f.length() / (1024L * 1024L)).toInt().coerceAtLeast(1) else 0
        }

        val isArm64 = hw.supportedAbis.any { it.contains("arm64", true) || it.contains("x86_64", true) }

        return listOf(
            ExtensionPackSpec(
                id = "ai_video_pack",
                titleEn = "AI Video Pack",
                titleAr = "حزمة ذكاء الفيديو (AI Video Pack)",
                estimatedSizeMb = 48,
                requiredFreeMb = 120,
                minimumRamGb = 3.0,
                requiresInternetToDownload = true,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني (قوالب وموازنات محلية مفتوحة؛ التحليل التوليدي السحابي يستهلك حصة الإنترنت فقط عند استخدامه)",
                includedFeatures = listOf("تثبيت الاهتزاز التكيفي", "تقدير الحركة", "قوالب المونتاج التلقائي"),
                status = when {
                    installedMb("ai_video_pack") > 0 -> CapabilityAvailabilityStatus.AVAILABLE
                    hw.totalRamMb < 2500 -> CapabilityAvailabilityStatus.INCOMPATIBLE
                    hw.freeStorageMb < 120 -> CapabilityAvailabilityStatus.UNAVAILABLE
                    else -> CapabilityAvailabilityStatus.NEEDS_COMPONENT
                },
                compatibilityNoteAr = "يعمل بكفاءة على معمارية ${hw.supportedAbis.firstOrNull() ?: "ARM"}",
                installedSizeMb = installedMb("ai_video_pack")
            ),
            ExtensionPackSpec(
                id = "ai_audio_pack",
                titleEn = "AI Audio Pack",
                titleAr = "حزمة ذكاء الصوت وعزل الغناء (AI Audio Pack)",
                estimatedSizeMb = 62,
                requiredFreeMb = 150,
                minimumRamGb = 3.5,
                requiresInternetToDownload = true,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني (نموذج ONNX محلي يعمل دون إنترنت بعد التنزيل)",
                includedFeatures = listOf("فصل الغناء والآلات ONNX", "إزالة الضوضاء الذكية", "كشف BPM والصمت"),
                status = when {
                    audioModelInstalled || installedMb("ai_audio_pack") > 0 -> CapabilityAvailabilityStatus.AVAILABLE
                    !isArm64 || hw.totalRamMb < 2500 -> CapabilityAvailabilityStatus.INCOMPATIBLE
                    else -> CapabilityAvailabilityStatus.NEEDS_COMPONENT
                },
                compatibilityNoteAr = if (isArm64) "الجهاز 64-bit متوافق مع ONNX" else "الأداء محدود على 32-bit",
                installedSizeMb = installedMb("ai_audio_pack")
            ),
            ExtensionPackSpec(
                id = "advanced_editing_pack",
                titleEn = "Advanced Editing Pack",
                titleAr = "حزمة المونتاج المتقدم (Advanced Editing Pack)",
                estimatedSizeMb = 18,
                requiredFreeMb = 50,
                minimumRamGb = 2.0,
                requiresInternetToDownload = false,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني بالكامل ومضمن محلياً",
                includedFeatures = listOf("9 مسارات زمنية", "منحنيات السرعة وKeyframes", "القص المتعدد والتجميد"),
                status = CapabilityAvailabilityStatus.AVAILABLE,
                compatibilityNoteAr = "مدعوم عبر Media3 Transformer",
                installedSizeMb = 18
            ),
            ExtensionPackSpec(
                id = "subtitle_pack",
                titleEn = "Subtitle Pack",
                titleAr = "حزمة الترجمة والتفريغ (Subtitle Pack)",
                estimatedSizeMb = 24,
                requiredFreeMb = 60,
                minimumRamGb = 2.0,
                requiresInternetToDownload = true,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني (تعديل SRT/VTT محلياً؛ التفريغ السحابي عند الطلب)",
                includedFeatures = listOf("إنشاء ومزامنة SRT / VTT", "تقسيم الجمل", "البحث الزمني داخل النص"),
                status = if (installedMb("subtitle_pack") > 0) CapabilityAvailabilityStatus.AVAILABLE else CapabilityAvailabilityStatus.NEEDS_COMPONENT,
                compatibilityNoteAr = "متوافق مع جميع الأجهزة",
                installedSizeMb = installedMb("subtitle_pack")
            ),
            ExtensionPackSpec(
                id = "pro_color_pack",
                titleEn = "Professional Color Pack",
                titleAr = "حزمة الألوان الاحترافية وLUTs (Professional Color Pack)",
                estimatedSizeMb = 14,
                requiredFreeMb = 40,
                minimumRamGb = 2.5,
                requiresInternetToDownload = false,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني (يدعم استيراد ملفات .cube الخارجية)",
                includedFeatures = listOf("Color Grading", "توازن اللون الأبيض", "مؤشرات Waveform/Scopes", "ملفات LUT"),
                status = CapabilityAvailabilityStatus.AVAILABLE,
                compatibilityNoteAr = "يعمل بالمعالجة العتادية/الرسومية",
                installedSizeMb = 14
            ),
            ExtensionPackSpec(
                id = "motion_graphics_pack",
                titleEn = "Motion Graphics Pack",
                titleAr = "حزمة الرسوم المتحركة والعناوين (Motion Graphics Pack)",
                estimatedSizeMb = 22,
                requiredFreeMb = 60,
                minimumRamGb = 2.5,
                requiresInternetToDownload = true,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني",
                includedFeatures = listOf("نصوص عربية متحركة", "انتقالات ديناميكية", "شارات الشعارات والطبقات"),
                status = if (installedMb("motion_graphics_pack") > 0) CapabilityAvailabilityStatus.AVAILABLE else CapabilityAvailabilityStatus.NEEDS_COMPONENT,
                compatibilityNoteAr = "ينصح بذاكرة ${hw.recommendedMaxResolution}",
                installedSizeMb = installedMb("motion_graphics_pack")
            ),
            ExtensionPackSpec(
                id = "ai_image_pack",
                titleEn = "AI Image Pack",
                titleAr = "حزمة ذكاء الصور والعزل (AI Image Pack)",
                estimatedSizeMb = 42,
                requiredFreeMb = 100,
                minimumRamGb = 3.0,
                requiresInternetToDownload = true,
                worksOfflineAfterDownload = true,
                costNoticeAr = "مجاني (عزل الخلفية محلياً؛ التوليد السحابي اختياري)",
                includedFeatures = listOf("عزل الخلفية ONNX", "تحسين الوضوح والترميم التقديري", "أغلفة احترافية"),
                status = if (visionModelInstalled || installedMb("ai_image_pack") > 0) CapabilityAvailabilityStatus.AVAILABLE else CapabilityAvailabilityStatus.NEEDS_COMPONENT,
                compatibilityNoteAr = "يدعم تسريع المعالج المتاح",
                installedSizeMb = installedMb("ai_image_pack")
            )
        )
    }

    fun installPackManifest(pack: ExtensionPackSpec): File {
        val packsRoot = File(context.filesDir, "extension_packs").apply { mkdirs() }
        val file = File(packsRoot, "${pack.id}.vhpack")
        file.writeText(
            "packId=${pack.id}\ntitle=${pack.titleEn}\ninstalledAt=${System.currentTimeMillis()}\nfeatures=${pack.includedFeatures.joinToString(",")}\n",
            Charsets.UTF_8
        )
        return file
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
