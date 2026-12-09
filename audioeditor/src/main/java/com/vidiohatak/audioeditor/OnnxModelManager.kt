package com.vidiohatak.audioeditor

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.DeviceMlCapabilities
import com.vidiohatak.domain.InstalledSeparationModel
import com.vidiohatak.domain.SeparationModelArchitecture
import com.vidiohatak.domain.SeparationModelSpec
import com.vidiohatak.domain.SeparationStemType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class OnnxModelManager(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager,
    private val okHttpClient: OkHttpClient
) {
    private val modelsDir: File
        get() = File(context.filesDir, "ai_models/audio_separation").apply { mkdirs() }

    fun getCatalog(): List<SeparationModelSpec> = OFFICIAL_MODEL_CATALOG

    fun inspectDeviceCapabilities(): DeviceMlCapabilities {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val is64Bit = Build.SUPPORTED_64_BIT_ABIS?.isNotEmpty() == true
        val memInfo = ActivityManager.MemoryInfo()
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getMemoryInfo(memInfo)
        }

        val freeMb = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)

        val ortVer = runCatching {
            OrtEnvironment.getEnvironment().version ?: "1.22.0"
        }.getOrDefault("1.22.0")

        return DeviceMlCapabilities(
            supportedAbis = abis,
            is64Bit = is64Bit,
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            availableRamMb = memInfo.availMem / (1024L * 1024L),
            freeStorageMb = freeMb,
            onnxRuntimeVersion = ortVer
        )
    }

    suspend fun scanInstalledModels(): List<InstalledSeparationModel> = withContext(Dispatchers.IO) {
        val files = modelsDir.listFiles { f -> f.isFile && f.extension.equals("onnx", ignoreCase = true) }
            ?.toList().orEmpty()

        files.mapNotNull { file ->
            verifyAndDescribeOnnxFile(file)
        }
    }

    fun verifyAndDescribeOnnxFile(file: File): InstalledSeparationModel? {
        if (!file.exists() || file.length() < 1024L) return null
        val matchedCatalog = OFFICIAL_MODEL_CATALOG.firstOrNull {
            it.fileName.equals(file.name, ignoreCase = true)
        }

        return runCatching {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            }
            env.createSession(file.absolutePath, opts).use { session ->
                val inputEntry = session.inputInfo.entries.firstOrNull()
                val outputEntry = session.outputInfo.entries.firstOrNull()
                val inTensor = inputEntry?.value?.info as? TensorInfo
                val outTensor = outputEntry?.value?.info as? TensorInfo
                val inShape = inTensor?.shape?.toList().orEmpty()
                val outShape = outTensor?.shape?.toList().orEmpty()

                val inDesc = "${inputEntry?.key ?: "input"} ${inShape.joinToString(prefix = "[", postfix = "]")}"
                val outDesc = "${outputEntry?.key ?: "output"} ${outShape.joinToString(prefix = "[", postfix = "]")}"

                val resolvedSpec = resolveSpecFromShapes(matchedCatalog, file, inShape, outShape)
                    ?: return@use null

                InstalledSeparationModel(
                    spec = resolvedSpec,
                    filePath = file.absolutePath,
                    actualBytes = file.length(),
                    isVerifiedOnnx = true,
                    inputSummary = inDesc,
                    outputSummary = outDesc,
                    detectedStems = resolvedSpec.supportedStems
                )
            }
        }.getOrNull()
    }

    private fun resolveSpecFromShapes(
        catalog: SeparationModelSpec?,
        file: File,
        inShape: List<Long>,
        outShape: List<Long>
    ): SeparationModelSpec? {
        if (catalog != null) return catalog

        // Custom imported ONNX signature inspection:
        // Case 1: MDX-Net STFT [batch, 4, dimF, dimT]
        if (inShape.size == 4 && inShape[1] == 4L && outShape.size == 4 && outShape[1] == 4L) {
            val dimF = inShape[2].toInt().takeIf { it > 0 } ?: 3072
            val dimT = inShape[3].toInt().takeIf { it > 0 } ?: 256
            val isInstPrimary = file.name.contains("inst", ignoreCase = true)
            return SeparationModelSpec(
                id = "custom_${file.nameWithoutExtension}",
                displayName = "نموذج MDX-Net مخصص (${file.name})",
                fileName = file.name,
                architecture = SeparationModelArchitecture.MDX_NET_STFT,
                downloadUrl = "",
                sourceRepoLabel = "استيراد محلي من الجهاز",
                sizeBytes = file.length(),
                sizeDisplay = "${file.length() / (1024 * 1024)} MB",
                license = "حسب رخصة الملف المستورد",
                supportedStems = listOf(SeparationStemType.VOCALS, SeparationStemType.INSTRUMENTAL),
                minRamGb = 2,
                recommendedAbis = listOf("arm64-v8a"),
                languagesNoteAr = "يعمل على كافة اللغات (تحليل طيفي مستقل عن اللغة)",
                limitationsAr = "نموذج مخصص مستورد محلياً؛ قد يختلف توازن الجهارة إذا اختلف n_fft عن 6144/7680.",
                mdxNfft = if (dimF <= 2048) 4096 else 6144,
                mdxHop = 1024,
                mdxDimF = dimF,
                mdxDimT = dimT,
                mdxCompensate = 1.01f,
                mdxPrimaryStem = if (isInstPrimary) SeparationStemType.INSTRUMENTAL else SeparationStemType.VOCALS
            )
        }

        // Case 2: HTDemucs 4-stem or 6-stem [1, 2, 343980] -> [1, 4|6, 2, 343980]
        if (inShape.size == 3 && inShape[1] == 2L && outShape.size == 4 && outShape[2] == 2L) {
            val stemsCount = outShape[1].toInt()
            if (stemsCount == 6) {
                return SeparationModelSpec(
                    id = "custom_${file.nameWithoutExtension}",
                    displayName = "نموذج HTDemucs 6-Stem مخصص (${file.name})",
                    fileName = file.name,
                    architecture = SeparationModelArchitecture.HTDEMUCS_6S,
                    downloadUrl = "",
                    sourceRepoLabel = "استيراد محلي من الجهاز",
                    sizeBytes = file.length(),
                    sizeDisplay = "${file.length() / (1024 * 1024)} MB",
                    license = "حسب رخصة الملف المستورد",
                    supportedStems = listOf(
                        SeparationStemType.DRUMS,
                        SeparationStemType.BASS,
                        SeparationStemType.OTHER,
                        SeparationStemType.VOCALS,
                        SeparationStemType.GUITAR,
                        SeparationStemType.PIANO
                    ),
                    minRamGb = 4,
                    recommendedAbis = listOf("arm64-v8a"),
                    languagesNoteAr = "مستقل عن اللغة (6 مسارات صوتية وآلات)",
                    limitationsAr = "يحتاج ذاكرة RAM لا تقل عن 4 جيجابايت ومعالجة CPU قد تستغرق عدة دقائق."
                )
            } else if (stemsCount == 4) {
                return SeparationModelSpec(
                    id = "custom_${file.nameWithoutExtension}",
                    displayName = "نموذج HTDemucs 4-Stem مخصص (${file.name})",
                    fileName = file.name,
                    architecture = SeparationModelArchitecture.HTDEMUCS_4S,
                    downloadUrl = "",
                    sourceRepoLabel = "استيراد محلي من الجهاز",
                    sizeBytes = file.length(),
                    sizeDisplay = "${file.length() / (1024 * 1024)} MB",
                    license = "حسب رخصة الملف المستورد",
                    supportedStems = listOf(
                        SeparationStemType.DRUMS,
                        SeparationStemType.BASS,
                        SeparationStemType.OTHER,
                        SeparationStemType.VOCALS
                    ),
                    minRamGb = 3,
                    recommendedAbis = listOf("arm64-v8a"),
                    languagesNoteAr = "مستقل عن اللغة (4 مسارات صوتية وآلات)",
                    limitationsAr = "لا يعزل البيانو والجيتار منفصلين بل يضعهما في Other."
                )
            }
        }
        return null
    }

    suspend fun downloadModel(
        spec: SeparationModelSpec,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): AppResult<InstalledSeparationModel> = withContext(Dispatchers.IO) {
        if (spec.downloadUrl.isBlank()) {
            return@withContext AppResult.Error("لا يوجد رابط تنزيل لهذا النموذج.")
        }
        val caps = inspectDeviceCapabilities()
        val requiredMb = (spec.sizeBytes / (1024L * 1024L)) + 150L
        if (caps.freeStorageMb < requiredMb) {
            return@withContext AppResult.Error("المساحة الحرة (${caps.freeStorageMb} MB) أقل من المطلوب (${requiredMb} MB).")
        }

        val tmpFile = File(modelsDir, "${spec.fileName}.downloading")
        val targetFile = File(modelsDir, spec.fileName)
        try {
            val request = Request.Builder().url(spec.downloadUrl).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext AppResult.Error("تعذر تنزيل النموذج (HTTP ${response.code}). تحقق من الاتصال بالإنترنت.")
                }
                val body = response.body ?: return@withContext AppResult.Error("استجابة فارغة من خادم النموذج.")
                val total = body.contentLength().takeIf { it > 0L } ?: spec.sizeBytes
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, total)
                        }
                        output.flush()
                    }
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            val verified = verifyAndDescribeOnnxFile(targetFile)
                ?: run {
                    targetFile.delete()
                    return@withContext AppResult.Error("اكتمل التنزيل لكن فحص ONNX Runtime فشل؛ قد يكون الملف غير مكتمل.")
                }
            AppResult.Success(verified)
        } catch (ce: CancellationException) {
            tmpFile.delete()
            throw ce
        } catch (t: Throwable) {
            tmpFile.delete()
            AppResult.Error("فشل تنزيل النموذج: ${t.localizedMessage ?: "خطأ شبكة"}")
        }
    }

    suspend fun importLocalOnnxModel(uri: Uri, displayName: String?): AppResult<InstalledSeparationModel> =
        withContext(Dispatchers.IO) {
            val rawName = displayName?.takeIf { it.isNotBlank() }
                ?.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
                ?.trim('.')
                ?.take(80)
                ?.ifBlank { null }
                ?: "custom_sep_${System.currentTimeMillis()}.onnx"
            val safeName = if (rawName.endsWith(".onnx", ignoreCase = true)) rawName else "$rawName.onnx"
            val target = File(modelsDir, safeName)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext AppResult.Error("تعذر قراءة ملف النموذج المحدد.")

                val verified = verifyAndDescribeOnnxFile(target)
                if (verified == null) {
                    target.delete()
                    return@withContext AppResult.Error(
                        "ملف ONNX المحدد غير متوافق مع بنية MDX-Net [*,4,dimF,dimT] أو HTDemucs [1,2,343980]."
                    )
                }
                AppResult.Success(verified)
            } catch (t: Throwable) {
                target.delete()
                AppResult.Error("تعذر استيراد النموذج: ${t.localizedMessage ?: "خطأ"}")
            }
        }

    fun deleteModel(installed: InstalledSeparationModel): Boolean {
        val f = File(installed.filePath)
        return !f.exists() || f.delete()
    }

    companion object {
        val OFFICIAL_MODEL_CATALOG = listOf(
            SeparationModelSpec(
                id = "kim_vocal_2",
                displayName = "Kim Vocal 2 (UVR MDX-Net)",
                fileName = "Kim_Vocal_2.onnx",
                architecture = SeparationModelArchitecture.MDX_NET_STFT,
                downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/Kim_Vocal_2.onnx",
                sourceRepoLabel = "github.com/TRvlvr/model_repo (UVR5 Public Models)",
                sizeBytes = 66_759_214L,
                sizeDisplay = "66.8 MB",
                license = "MIT License (Anjok07 / UVR / Kuielab MDX-Net)",
                supportedStems = listOf(SeparationStemType.VOCALS, SeparationStemType.INSTRUMENTAL),
                minRamGb = 2,
                recommendedAbis = listOf("arm64-v8a"),
                languagesNoteAr = "يعمل مع الأغاني العربية والإنجليزية وكل اللغات (يعالج الطيف الترددي لا الكلمات).",
                limitationsAr = "يفصل الغناء والموسيقى فقط (مساران)، وقد يترك أثراً طفيفاً للكورال أو الترددات المتداخلة.",
                mdxNfft = 7680,
                mdxHop = 1024,
                mdxDimF = 3072,
                mdxDimT = 256,
                mdxCompensate = 1.009f,
                mdxPrimaryStem = SeparationStemType.VOCALS
            ),
            SeparationModelSpec(
                id = "inst_hq_3",
                displayName = "UVR MDX-NET Inst HQ 3",
                fileName = "UVR-MDX-NET-Inst_HQ_3.onnx",
                architecture = SeparationModelArchitecture.MDX_NET_STFT,
                downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR-MDX-NET-Inst_HQ_3.onnx",
                sourceRepoLabel = "github.com/TRvlvr/model_repo (UVR5 Public Models)",
                sizeBytes = 66_759_214L,
                sizeDisplay = "66.8 MB",
                license = "MIT License (Anjok07 / UVR)",
                supportedStems = listOf(SeparationStemType.INSTRUMENTAL, SeparationStemType.VOCALS),
                minRamGb = 2,
                recommendedAbis = listOf("arm64-v8a"),
                languagesNoteAr = "مثالي لإزالة الغناء والحصول على موسيقى نقية في كافة اللغات.",
                limitationsAr = "مخصص لعزل الآلات الموسيقية أساساً ويستنتج الغناء بالطرح العكسي؛ قد يبقى صدى خفيف.",
                mdxNfft = 6144,
                mdxHop = 1024,
                mdxDimF = 3072,
                mdxDimT = 256,
                mdxCompensate = 1.022f,
                mdxPrimaryStem = SeparationStemType.INSTRUMENTAL
            ),
            SeparationModelSpec(
                id = "htdemucs_4s",
                displayName = "HTDemucs v4 (4-Stem FP16 Weights)",
                fileName = "htdemucs_fp16weights.onnx",
                architecture = SeparationModelArchitecture.HTDEMUCS_4S,
                downloadUrl = "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx",
                sourceRepoLabel = "huggingface.co/StemSplitio/htdemucs-onnx (Meta HTDemucs v4)",
                sizeBytes = 174_000_000L,
                sizeDisplay = "166 MB",
                license = "MIT License (Meta Research - Demucs v4)",
                supportedStems = listOf(
                    SeparationStemType.DRUMS,
                    SeparationStemType.BASS,
                    SeparationStemType.OTHER,
                    SeparationStemType.VOCALS
                ),
                minRamGb = 3,
                recommendedAbis = listOf("arm64-v8a"),
                languagesNoteAr = "مستقل عن اللغة — يفصل الطبول، الباص، الغناء، وبقية الآلات.",
                limitationsAr = "حجم كبير وزمن معالجة CPU أطول على الهواتف؛ يتطلب 3 GB RAM على الأقل."
            ),
            SeparationModelSpec(
                id = "htdemucs_6s",
                displayName = "HTDemucs v4 (6-Stem + Guitar & Piano)",
                fileName = "htdemucs_6s_fp16weights.onnx",
                architecture = SeparationModelArchitecture.HTDEMUCS_6S,
                downloadUrl = "https://huggingface.co/StemSplitio/htdemucs-6s-onnx/resolve/main/htdemucs_6s_fp16weights.onnx",
                sourceRepoLabel = "huggingface.co/StemSplitio/htdemucs-6s-onnx (Meta HTDemucs 6s)",
                sizeBytes = 178_000_000L,
                sizeDisplay = "170 MB",
                license = "MIT License (Meta Research - Demucs 6-Stem)",
                supportedStems = listOf(
                    SeparationStemType.DRUMS,
                    SeparationStemType.BASS,
                    SeparationStemType.OTHER,
                    SeparationStemType.VOCALS,
                    SeparationStemType.GUITAR,
                    SeparationStemType.PIANO
                ),
                minRamGb = 4,
                recommendedAbis = listOf("arm64-v8a"),
                languagesNoteAr = "مستقل عن اللغة — يفصل الغناء والطبول والباص والبيانو والجيتار والآلات الأخرى.",
                limitationsAr = "نموذج ثقيل يتطلب 4 GB RAM؛ فصل البيانو والجيتار قد يحمل تداخلاً أعلى في المقاطع المزدحمة."
            )
        )
    }
}
