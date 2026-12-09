package com.vidiohatak.audioeditor

import android.content.Context
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.DeviceMlCapabilities
import com.vidiohatak.domain.ExternalSeparationServiceConfig
import com.vidiohatak.domain.InstalledSeparationModel
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.domain.SeparationModelArchitecture
import com.vidiohatak.domain.SeparationModelSpec
import com.vidiohatak.domain.SeparationQualityMode
import com.vidiohatak.domain.SeparationStemType
import com.vidiohatak.domain.SeparationTaskMode
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Optional external HTTP multipart audio separation client.
 * Never pre-populated with fake endpoints: only executes when the user explicitly configures a server URL
 * AND approves the full 6-point upload consent disclosure.
 */
class ExternalAudioSeparationClient(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager,
    private val okHttpClient: OkHttpClient
) {
    suspend fun separateViaExternalEndpoint(
        config: ExternalSeparationServiceConfig,
        sourceUri: Uri,
        sourceTitle: String,
        taskMode: SeparationTaskMode,
        qualityMode: SeparationQualityMode,
        userApprovedUpload: Boolean,
        onProgress: (Float, String) -> Unit
    ): AppResult<SeparationExecutionResult> = withContext(Dispatchers.IO) {
        if (!userApprovedUpload) {
            return@withContext AppResult.Error("مطلوب موافقة المستخدم الصريحة قبل رفع أي ملف خارج الجهاز.")
        }
        val url = config.endpointUrl.trim()
        if (!config.enabled || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            return@withContext AppResult.Error("الخدمة الخارجية غير مفعلة أو عنوان الخادم غير صالح.")
        }

        val tempUpload = File(context.cacheDir, "ext_sep_upload_${System.currentTimeMillis()}.audio")
        try {
            onProgress(0.10f, "تجهيز الملف للإرسال الآمن...")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempUpload).use { output -> input.copyTo(output, 64 * 1024) }
            } ?: return@withContext AppResult.Error("تعذر قراءة الملف المختار للرفع.")

            onProgress(0.28f, "رفع الملف إلى ${config.serviceName.ifBlank { "الخادم الخارجي" }}...")
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    tempUpload.name,
                    tempUpload.asRequestBody("application/octet-stream".toMediaType())
                )
                .addFormDataPart("task_mode", taskMode.name)
                .addFormDataPart("quality_mode", qualityMode.name)
                .build()

            val reqBuilder = Request.Builder().url(url).post(body)
            if (config.authHeaderToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.authHeaderToken.trim()}")
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext AppResult.Error("فشل الخادم الخارجي (HTTP ${response.code}).")
                }
                val contentType = response.header("Content-Type").orEmpty()
                val respBody = response.body ?: return@withContext AppResult.Error("استجابة فارغة من الخادم.")

                val tracks = ArrayList<SeparatedStemTrack>()
                if (contentType.contains("application/json", ignoreCase = true)) {
                    val json = JSONObject(respBody.string())
                    val stemsObj = json.optJSONObject("stems")
                        ?: return@withContext AppResult.Error("لم يرجع الخادم كائن stems متوقع في JSON.")

                    val keys = stemsObj.keys().asSequence().toList()
                    keys.forEachIndexed { idx, key ->
                        val stemUrl = stemsObj.optString(key)
                        if (stemUrl.startsWith("http")) {
                            val stemType = SeparationStemType.entries.firstOrNull {
                                it.key.equals(key, ignoreCase = true)
                            } ?: SeparationStemType.OTHER
                            val outFile = storageManager.createExportFile("ext_${stemType.key}", "wav")
                            val dlReq = Request.Builder().url(stemUrl).build()
                            okHttpClient.newCall(dlReq).execute().use { dlResp ->
                                if (dlResp.isSuccessful) {
                                    dlResp.body?.byteStream()?.use { ins ->
                                        FileOutputStream(outFile).use { outs -> ins.copyTo(outs) }
                                    }
                                    val dec = runCatching {
                                        AudioCapabilityInspector.decodeToStereoPcm(context, Uri.fromFile(outFile))
                                    }.getOrNull()
                                    if (dec != null) {
                                        val m = AudioWaveformAndMetrics.analyzeMetrics(dec.samplesStereo)
                                        val p = AudioWaveformAndMetrics.extractWaveformPeaks(dec.samplesStereo, 72)
                                        tracks.add(
                                            SeparatedStemTrack(
                                                stemType = stemType,
                                                filePath = outFile.absolutePath,
                                                durationMs = dec.durationMs,
                                                sampleRate = dec.sampleRate,
                                                waveformPeaks = p,
                                                rmsDb = m.rmsDb,
                                                peakDb = m.peakDb
                                            )
                                        )
                                    }
                                }
                            }
                            onProgress(0.45f + 0.50f * ((idx + 1).toFloat() / keys.size.coerceAtLeast(1)), "تنزيل المسارات المفصولة...")
                        }
                    }
                } else {
                    // Direct audio binary response
                    val outFile = storageManager.createExportFile("ext_separated", "wav")
                    respBody.byteStream().use { ins -> FileOutputStream(outFile).use { outs -> ins.copyTo(outs) } }
                    val dec = AudioCapabilityInspector.decodeToStereoPcm(context, Uri.fromFile(outFile))
                    val m = AudioWaveformAndMetrics.analyzeMetrics(dec.samplesStereo)
                    val p = AudioWaveformAndMetrics.extractWaveformPeaks(dec.samplesStereo, 72)
                    val stemType = if (taskMode == SeparationTaskMode.ISOLATE_VOCALS) {
                        SeparationStemType.VOCALS
                    } else {
                        SeparationStemType.INSTRUMENTAL
                    }
                    tracks.add(
                        SeparatedStemTrack(
                            stemType = stemType,
                            filePath = outFile.absolutePath,
                            durationMs = dec.durationMs,
                            sampleRate = dec.sampleRate,
                            waveformPeaks = p,
                            rmsDb = m.rmsDb,
                            peakDb = m.peakDb
                        )
                    )
                }

                if (tracks.isEmpty()) {
                    return@withContext AppResult.Error("لم يتم استلام مسارات صوتية صالحة من الخادم الخارجي.")
                }

                val remoteSpec = SeparationModelSpec(
                    id = "external_endpoint",
                    displayName = config.serviceName.ifBlank { "خادم فصل خارجي" },
                    fileName = url,
                    architecture = SeparationModelArchitecture.HTDEMUCS_4S,
                    downloadUrl = url,
                    sourceRepoLabel = url,
                    sizeBytes = 0L,
                    sizeDisplay = "معالجة سحابية خارجية",
                    license = "سياسة الخادم المحدد",
                    supportedStems = tracks.map { it.stemType },
                    minRamGb = 0,
                    recommendedAbis = emptyList(),
                    languagesNoteAr = "حسب النموذج العامل على الخادم الخارجي.",
                    limitationsAr = config.retentionPolicyDisclosure
                )

                val fakeInstalledRef = InstalledSeparationModel(
                    spec = remoteSpec,
                    filePath = url,
                    actualBytes = 0L,
                    isVerifiedOnnx = true,
                    inputSummary = "HTTP Multipart Upload",
                    outputSummary = "${tracks.size} stems",
                    detectedStems = tracks.map { it.stemType }
                )

                AppResult.Success(
                    SeparationExecutionResult(
                        sourceTitle = sourceTitle,
                        modelUsed = fakeInstalledRef,
                        taskMode = taskMode,
                        qualityMode = qualityMode,
                        stems = tracks,
                        sourceDurationMs = tracks.first().durationMs
                    )
                )
            }
        } catch (t: Throwable) {
            AppResult.Error("خطأ في الاتصال بالخدمة الخارجية: ${t.localizedMessage ?: "فشل الطلب"}")
        } finally {
            tempUpload.delete()
        }
    }
}
