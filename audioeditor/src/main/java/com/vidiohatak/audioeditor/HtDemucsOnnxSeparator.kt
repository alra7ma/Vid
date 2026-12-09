package com.vidiohatak.audioeditor

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.vidiohatak.domain.InstalledSeparationModel
import com.vidiohatak.domain.SeparationQualityMode
import com.vidiohatak.domain.SeparationStemType
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Genuine ONNX Runtime inference engine for Meta HTDemucs 4-stem and 6-stem ONNX exports
 * (mix [1, 2, 343980] @ 44.1kHz -> stems [1, 4|6, 2, 343980]).
 */
object HtDemucsOnnxSeparator {

    private const val DEFAULT_SEGMENT_FRAMES = 343_980 // 7.8 sec at 44.1 kHz

    private val DEMUCS_4S_ORDER = listOf(
        SeparationStemType.DRUMS,
        SeparationStemType.BASS,
        SeparationStemType.OTHER,
        SeparationStemType.VOCALS
    )

    private val DEMUCS_6S_ORDER = listOf(
        SeparationStemType.DRUMS,
        SeparationStemType.BASS,
        SeparationStemType.OTHER,
        SeparationStemType.VOCALS,
        SeparationStemType.GUITAR,
        SeparationStemType.PIANO
    )

    suspend fun separate(
        stereoPcm: ShortArray,
        model: InstalledSeparationModel,
        qualityMode: SeparationQualityMode,
        onProgress: (Float, String) -> Unit
    ): Map<SeparationStemType, ShortArray> {
        val totalFrames = stereoPcm.size / 2
        val left = FloatArray(totalFrames) { stereoPcm[it * 2] / 32768f }
        val right = FloatArray(totalFrames) { stereoPcm[it * 2 + 1] / 32768f }

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        }

        return env.createSession(model.filePath, opts).use { session ->
            val inputEntry = session.inputInfo.entries.first()
            val outputEntry = session.outputInfo.entries.first()
            val inputName = inputEntry.key
            val inShape = (inputEntry.value.info as? TensorInfo)?.shape
            val outShape = (outputEntry.value.info as? TensorInfo)?.shape

            val segmentFrames = inShape?.getOrNull(2)?.toInt()?.takeIf { it > 1000 } ?: DEFAULT_SEGMENT_FRAMES
            val stemCount = outShape?.getOrNull(1)?.toInt()?.takeIf { it == 4 || it == 6 }
                ?: model.detectedStems.size.coerceIn(4, 6)

            val stemOrder = if (stemCount >= 6) DEMUCS_6S_ORDER else DEMUCS_4S_ORDER

            val outLeft = Array(stemCount) { FloatArray(totalFrames) }
            val outRight = Array(stemCount) { FloatArray(totalFrames) }
            val weightSum = FloatArray(totalFrames)

            val step = (segmentFrames * (1f - qualityMode.overlapFraction)).roundToInt()
                .coerceIn(max(16_384, segmentFrames / 4), segmentFrames)

            val fadeWindow = FloatArray(segmentFrames) { i ->
                (0.5 * (1.0 - cos(2.0 * PI * i / (segmentFrames - 1).toDouble()))).toFloat().coerceAtLeast(0.05f)
            }

            val passes = qualityMode.passes.coerceIn(1, 2)
            val passOffsets = if (passes == 2) listOf(0, step / 2) else listOf(0)

            val allJobs = ArrayList<Int>()
            for (offset in passOffsets) {
                var pos = -offset
                while (pos < totalFrames) {
                    allJobs.add(pos)
                    if (pos + segmentFrames >= totalFrames) break
                    pos += step
                }
            }

            val chunkInput = FloatArray(2 * segmentFrames)
            val shape = longArrayOf(1L, 2L, segmentFrames.toLong())

            allJobs.forEachIndexed { jobIdx, startFrame ->
                currentCoroutineContext().ensureActive()
                java.util.Arrays.fill(chunkInput, 0f)
                for (i in 0 until segmentFrames) {
                    val src = startFrame + i
                    if (src in 0 until totalFrames) {
                        chunkInput[i] = left[src]
                        chunkInput[segmentFrames + i] = right[src]
                    }
                }

                OnnxTensor.createTensor(env, FloatBuffer.wrap(chunkInput), shape).use { inTensor ->
                    session.run(mapOf(inputName to inTensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val buf = outTensor.floatBuffer
                        val flat = FloatArray(buf.remaining())
                        buf.get(flat)

                        for (s in 0 until stemCount) {
                            val stemBase = s * 2 * segmentFrames
                            for (i in 0 until segmentFrames) {
                                val dst = startFrame + i
                                if (dst in 0 until totalFrames) {
                                    val w = fadeWindow[i]
                                    outLeft[s][dst] += flat[stemBase + i] * w
                                    outRight[s][dst] += flat[stemBase + segmentFrames + i] * w
                                    if (s == 0) weightSum[dst] += w
                                }
                            }
                        }
                    }
                }
                val frac = 0.12f + 0.80f * ((jobIdx + 1).toFloat() / allJobs.size.toFloat())
                onProgress(frac, "فصل الآلات HTDemucs (${jobIdx + 1}/${allJobs.size})...")
            }

            val resultMap = LinkedHashMap<SeparationStemType, ShortArray>(stemCount)
            for (s in 0 until stemCount) {
                val pcm = ShortArray(totalFrames * 2)
                for (i in 0 until totalFrames) {
                    val w = weightSum[i].takeIf { it > 1e-6f } ?: 1f
                    pcm[i * 2] = ((outLeft[s][i] / w) * 32767f).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    pcm[i * 2 + 1] = ((outRight[s][i] / w) * 32767f).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                resultMap[stemOrder[s]] = pcm
            }
            onProgress(0.98f, "تم فصل $stemCount مسارات عبر HTDemucs")
            resultMap
        }
    }
}
