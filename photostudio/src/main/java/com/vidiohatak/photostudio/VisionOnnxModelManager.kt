package com.vidiohatak.photostudio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.InstalledVisionModel
import com.vidiohatak.domain.VisionModelCategory
import com.vidiohatak.domain.VisionModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.exp

class VisionOnnxModelManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val modelsDir: File
        get() = File(context.filesDir, "ai_models/vision").apply { mkdirs() }

    fun getCatalog(): List<VisionModelSpec> = CATALOG

    suspend fun scanInstalledModels(): List<InstalledVisionModel> = withContext(Dispatchers.IO) {
        val files = modelsDir.listFiles { f -> f.isFile && f.extension.equals("onnx", ignoreCase = true) }
            ?.toList().orEmpty()
        files.mapNotNull { verifyOnnx(it) }
    }

    private fun verifyOnnx(file: File): InstalledVisionModel? {
        if (!file.exists() || file.length() < 1024L) return null
        val matched = CATALOG.firstOrNull { file.name.startsWith(it.id) }
            ?: VisionModelSpec(
                id = file.nameWithoutExtension,
                nameAr = file.nameWithoutExtension,
                category = VisionModelCategory.SEGMENTATION,
                sizeMb = (file.length() / (1024L * 1024L)).toInt().coerceAtLeast(1),
                downloadUrl = "",
                descriptionAr = "نموذج رؤية مستورد من جهازك"
            )
        val valid = runCatching {
            val env = OrtEnvironment.getEnvironment()
            env.createSession(file.absolutePath, OrtSession.SessionOptions()).use { session ->
                session.inputInfo.isNotEmpty() && session.outputInfo.isNotEmpty()
            }
        }.getOrDefault(false)
        return InstalledVisionModel(
            spec = matched,
            filePath = file.absolutePath,
            actualBytes = file.length(),
            isValidOnnx = valid
        )
    }

    suspend fun downloadModel(
        spec: VisionModelSpec,
        onProgress: (Float) -> Unit = {}
    ): AppResult<InstalledVisionModel> = withContext(Dispatchers.IO) {
        if (spec.downloadUrl.isBlank()) {
            return@withContext AppResult.Error("لا يوجد رابط تنزيل لهذا النموذج.")
        }
        val destFile = File(modelsDir, "${spec.id}.onnx")
        val tmpFile = File(modelsDir, "${spec.id}.onnx.tmp")
        try {
            val req = Request.Builder().url(spec.downloadUrl).build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext AppResult.Error("تعذر تنزيل النموذج (HTTP ${resp.code}).")
                }
                val body = resp.body ?: return@withContext AppResult.Error("الاستجابة فارغة.")
                val total = body.contentLength().coerceAtLeast(1L)
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            copied += read
                            onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 0.98f))
                        }
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            tmpFile.renameTo(destFile)
            val verified = verifyOnnx(destFile)
            if (verified == null || !verified.isValidOnnx) {
                runCatching { destFile.delete() }
                return@withContext AppResult.Error("الملف المنزل ليس نموذج ONNX صالحاً.")
            }
            onProgress(1f)
            AppResult.Success(verified)
        } catch (ce: CancellationException) {
            runCatching { tmpFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            AppResult.Error("تعذر تنزيل نموذج الرؤية: ${t.localizedMessage ?: "خطأ شبكة"}", t)
        }
    }

    suspend fun importLocalOnnx(uri: Uri, displayName: String?): AppResult<InstalledVisionModel> = withContext(Dispatchers.IO) {
        val base = (displayName?.substringBeforeLast('.') ?: "custom_vision")
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(36)
            .ifBlank { "custom_vision" }
        val dest = File(modelsDir, "${base}_${System.currentTimeMillis()}.onnx")
        try {
            val ok = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
                true
            } ?: false
            if (!ok) {
                runCatching { dest.delete() }
                return@withContext AppResult.Error("تعذر قراءة ملف النموذج المحدد.")
            }
            val verified = verifyOnnx(dest)
            if (verified == null || !verified.isValidOnnx) {
                runCatching { dest.delete() }
                return@withContext AppResult.Error("الملف المحدد لا يفتح كجلسة ONNX صالحة.")
            }
            AppResult.Success(verified)
        } catch (t: Throwable) {
            runCatching { dest.delete() }
            AppResult.Error("تعذر استيراد النموذج: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    /**
     * Runs real ONNX neural foreground segmentation when an installed ONNX segmentation model is available.
     */
    suspend fun runSegmentationMask(
        bitmap: Bitmap,
        modelPath: String
    ): AppResult<Triple<FloatArray, Int, Int>> = withContext(Dispatchers.IO) {
        try {
            val file = File(modelPath)
            if (!file.exists()) {
                return@withContext AppResult.Error("ملف النموذج غير موجود.")
            }
            val env = OrtEnvironment.getEnvironment()
            env.createSession(file.absolutePath, OrtSession.SessionOptions()).use { session ->
                val inEntry = session.inputInfo.entries.firstOrNull()
                    ?: return@withContext AppResult.Error("النموذج لا يحتوي على مدخلات معرفة.")
                val tensorInfo = inEntry.value.info as? TensorInfo
                    ?: return@withContext AppResult.Error("نوع مدخلات النموذج غير متوافق.")
                val shape = tensorInfo.shape // typically [1, 3, H, W]
                val h = shape.getOrNull(2)?.toInt()?.takeIf { it in 64..1024 } ?: 320
                val w = shape.getOrNull(3)?.toInt()?.takeIf { it in 64..1024 } ?: 320

                val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
                val px = IntArray(w * h)
                scaled.getPixels(px, 0, w, 0, 0, w, h)
                scaled.recycle()

                val floatInput = FloatArray(3 * w * h)
                val planeSize = w * h
                for (i in 0 until planeSize) {
                    val c = px[i]
                    floatInput[i] = ((Color.red(c) / 255f) - 0.485f) / 0.229f
                    floatInput[planeSize + i] = ((Color.green(c) / 255f) - 0.456f) / 0.224f
                    floatInput[planeSize * 2 + i] = ((Color.blue(c) / 255f) - 0.406f) / 0.225f
                }

                val tensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(floatInput),
                    longArrayOf(1L, 3L, h.toLong(), w.toLong())
                )
                tensor.use { inTensor ->
                    session.run(mapOf(inEntry.key to inTensor)).use { outputs ->
                        val outVal = outputs.firstOrNull()?.value
                        val outTensor = outVal as? OnnxTensor
                            ?: return@withContext AppResult.Error("تنسيق مخرجات النموذج غير مدعوم.")
                        val outShape = outTensor.info.shape
                        val outH = outShape.getOrNull(outShape.lastIndex - 1)?.toInt()?.coerceIn(32, 1024) ?: h
                        val outW = outShape.getOrNull(outShape.lastIndex)?.toInt()?.coerceIn(32, 1024) ?: w
                        val buf = outTensor.floatBuffer
                        val arr = FloatArray(minOf(buf.remaining(), outW * outH))
                        buf.get(arr)
                        val normalized = FloatArray(outW * outH) { idx ->
                            val v = arr.getOrElse(idx) { 0f }
                            if (v in 0f..1f) v else (1f / (1f + exp(-v)))
                        }
                        AppResult.Success(Triple(normalized, outW, outH))
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر تشغيل نموذج ONNX للرؤية: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    companion object {
        private val CATALOG = listOf(
            VisionModelSpec(
                id = "u2netp_matting",
                nameAr = "U2Net-P (عزل الخلفية والعناصر)",
                category = VisionModelCategory.SEGMENTATION,
                sizeMb = 5,
                downloadUrl = "https://huggingface.co/danielgatis/rembg/resolve/main/u2netp.onnx",
                descriptionAr = "نموذج خفيف وسريع لعزل الأشخاص والعناصر على الهاتف محلياً"
            ),
            VisionModelSpec(
                id = "modnet_portrait",
                nameAr = "MODNet (عزل الأشخاص بدقة عالية)",
                category = VisionModelCategory.SEGMENTATION,
                sizeMb = 25,
                downloadUrl = "https://huggingface.co/onnx-community/modnet-webnn/resolve/main/onnx/model.onnx",
                descriptionAr = "مخصص لعزل حواف الشعر والأشخاص بدقة متقدمة محلياً"
            )
        )
    }
}
