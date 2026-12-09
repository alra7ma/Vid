package com.vidiohatak.audioeditor

import android.content.Context
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.InstalledSeparationModel
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.domain.SeparationModelArchitecture
import com.vidiohatak.domain.SeparationQualityMode
import com.vidiohatak.domain.SeparationStemType
import com.vidiohatak.domain.SeparationTaskMode
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class SeparationExecutionResult(
    val sourceTitle: String,
    val modelUsed: InstalledSeparationModel,
    val taskMode: SeparationTaskMode,
    val qualityMode: SeparationQualityMode,
    val stems: List<SeparatedStemTrack>,
    val sourceDurationMs: Long
)

/**
 * Coordinates honest local ONNX source separation. Does NOT provide any EQ/phase fake fallback;
 * requires a verified ONNX Runtime model installed on device.
 */
class AudioSeparationEngine(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager,
    private val modelManager: OnnxModelManager
) {
    suspend fun separateAudio(
        sourceUri: Uri,
        sourceTitle: String,
        installedModel: InstalledSeparationModel,
        taskMode: SeparationTaskMode,
        qualityMode: SeparationQualityMode,
        onProgress: (Float, String) -> Unit
    ): AppResult<SeparationExecutionResult> = withContext(Dispatchers.IO) {
        if (!installedModel.isVerifiedOnnx || !File(installedModel.filePath).exists()) {
            return@withContext AppResult.Error("النموذج المحدد غير مثبت أو غير صالح؛ يرجى تنزيل النموذج أولاً.")
        }

        try {
            onProgress(0.03f, "فك ترميز الصوت إلى PCM ستيريو 44.1 kHz...")
            val decoded = AudioCapabilityInspector.decodeToStereoPcm(
                context = context,
                sourceUri = sourceUri,
                targetSampleRate = 44_100
            )
            if (decoded.samplesStereo.isEmpty()) {
                return@withContext AppResult.Error("تعذر استخراج عينات صوتية صالحة من الملف المحدد.")
            }

            val rawStems: Map<SeparationStemType, ShortArray> = when (installedModel.spec.architecture) {
                SeparationModelArchitecture.MDX_NET_STFT -> {
                    MdxNetOnnxSeparator.separate(
                        stereoPcm = decoded.samplesStereo,
                        sampleRate = decoded.sampleRate,
                        model = installedModel,
                        qualityMode = qualityMode,
                        onProgress = onProgress
                    )
                }
                SeparationModelArchitecture.HTDEMUCS_4S,
                SeparationModelArchitecture.HTDEMUCS_6S -> {
                    HtDemucsOnnxSeparator.separate(
                        stereoPcm = decoded.samplesStereo,
                        model = installedModel,
                        qualityMode = qualityMode,
                        onProgress = onProgress
                    )
                }
            }

            // Build exact stem list matching taskMode & supported model outputs (never inventing unsupported stems)
            val finalStemsMap = LinkedHashMap<SeparationStemType, ShortArray>()
            when (taskMode) {
                SeparationTaskMode.VOCAL_REMOVER -> {
                    val instrumental = rawStems[SeparationStemType.INSTRUMENTAL]
                        ?: mixAllExcept(rawStems, exclude = SeparationStemType.VOCALS, length = decoded.samplesStereo.size)
                    finalStemsMap[SeparationStemType.INSTRUMENTAL] = instrumental
                    rawStems[SeparationStemType.VOCALS]?.let {
                        finalStemsMap[SeparationStemType.VOCALS] = it
                    }
                }
                SeparationTaskMode.ISOLATE_VOCALS -> {
                    rawStems[SeparationStemType.VOCALS]?.let {
                        finalStemsMap[SeparationStemType.VOCALS] = it
                    }
                    val accompaniment = rawStems[SeparationStemType.INSTRUMENTAL]
                        ?: mixAllExcept(rawStems, exclude = SeparationStemType.VOCALS, length = decoded.samplesStereo.size)
                    finalStemsMap[SeparationStemType.INSTRUMENTAL] = accompaniment
                }
                SeparationTaskMode.INSTRUMENT_SEPARATION -> {
                    rawStems.forEach { (stemType, pcm) ->
                        finalStemsMap[stemType] = pcm
                    }
                }
            }

            onProgress(0.99f, "حفظ المسارات المفصولة وحساب المؤشرات الصوتية...")
            val tracks = finalStemsMap.map { (stemType, pcm) ->
                val outFile = storageManager.createExportFile(
                    prefix = "sep_${stemType.key}",
                    extension = "wav"
                )
                WavAndMetadataWriter.writeWavFile(outFile, pcm, decoded.sampleRate)
                val metrics = AudioWaveformAndMetrics.analyzeMetrics(pcm)
                val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(pcm, bucketCount = 72)
                SeparatedStemTrack(
                    stemType = stemType,
                    filePath = outFile.absolutePath,
                    durationMs = decoded.durationMs,
                    sampleRate = decoded.sampleRate,
                    waveformPeaks = peaks,
                    rmsDb = metrics.rmsDb,
                    peakDb = metrics.peakDb
                )
            }

            AppResult.Success(
                SeparationExecutionResult(
                    sourceTitle = sourceTitle,
                    modelUsed = installedModel,
                    taskMode = taskMode,
                    qualityMode = qualityMode,
                    stems = tracks,
                    sourceDurationMs = decoded.durationMs
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Error("ذاكرة الجهاز غير كافية لتشغيل هذا النموذج الثقيل؛ جرّب نموذج MDX-Net الأصغر أو وضع Fast.")
        } catch (t: Throwable) {
            AppResult.Error("فشل الفصل الصوتي عبر ONNX: ${t.localizedMessage ?: "خطأ غير متوقع"}")
        }
    }

    private fun mixAllExcept(
        stems: Map<SeparationStemType, ShortArray>,
        exclude: SeparationStemType,
        length: Int
    ): ShortArray {
        val acc = IntArray(length)
        for ((type, pcm) in stems) {
            if (type == exclude) continue
            val count = minOf(length, pcm.size)
            for (i in 0 until count) {
                acc[i] += pcm[i].toInt()
            }
        }
        return ShortArray(length) { idx ->
            acc[idx].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
