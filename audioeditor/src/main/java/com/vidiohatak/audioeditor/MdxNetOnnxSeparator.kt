package com.vidiohatak.audioeditor

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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
 * Genuine ONNX Runtime inference engine for UVR MDX-Net STFT complex-spectrogram models
 * (e.g., Kim_Vocal_2.onnx [n_fft=7680], UVR-MDX-NET-Inst_HQ_3.onnx [n_fft=6144]).
 */
object MdxNetOnnxSeparator {

    suspend fun separate(
        stereoPcm: ShortArray,
        sampleRate: Int,
        model: InstalledSeparationModel,
        qualityMode: SeparationQualityMode,
        onProgress: (Float, String) -> Unit
    ): Map<SeparationStemType, ShortArray> {
        val spec = model.spec
        val nFft = spec.mdxNfft.takeIf { it > 0 } ?: 6144
        val hop = spec.mdxHop.takeIf { it > 0 } ?: 1024
        val dimF = spec.mdxDimF.takeIf { it > 0 } ?: 3072
        val dimT = spec.mdxDimT.takeIf { it > 0 } ?: 256
        val compensate = spec.mdxCompensate.takeIf { it > 0f } ?: 1.01f

        val framesCount = stereoPcm.size / 2
        val leftIn = FloatArray(framesCount) { stereoPcm[it * 2] / 32768f }
        val rightIn = FloatArray(framesCount) { stereoPcm[it * 2 + 1] / 32768f }

        onProgress(0.08f, "تحليل الطيف الترددي المعقد STFT (n_fft=$nFft)...")
        val window = MixedRadixFft.periodicHannWindow(nFft)
        val fft = MixedRadixFft(nFft)

        val stftL = StftProcessor.stft(leftIn, nFft, hop, window, fft)
        currentCoroutineContext().ensureActive()
        onProgress(0.18f, "تحليل القناة اليمنى STFT...")
        val stftR = StftProcessor.stft(rightIn, nFft, hop, window, fft)

        val totalStftFrames = stftL.numFrames
        val numBins = stftL.numBins
        val copyBins = minOf(dimF, numBins)

        // Accumulators for primary stem STFT
        val primRealL = Array(totalStftFrames) { FloatArray(numBins) }
        val primImagL = Array(totalStftFrames) { FloatArray(numBins) }
        val primRealR = Array(totalStftFrames) { FloatArray(numBins) }
        val primImagR = Array(totalStftFrames) { FloatArray(numBins) }
        val weightSum = FloatArray(totalStftFrames)

        val stepFrames = (dimT * (1f - qualityMode.overlapFraction)).roundToInt()
            .coerceIn(max(16, dimT / 4), dimT)

        val chunkStarts = buildList {
            var s = 0
            while (s < totalStftFrames) {
                add(s)
                if (s + dimT >= totalStftFrames) break
                s += stepFrames
            }
        }

        val chunkWindow = FloatArray(dimT) { t ->
            if (chunkStarts.size == 1) 1f
            else (0.5 * (1.0 - cos(2.0 * PI * t / (dimT - 1).toDouble()))).toFloat().coerceAtLeast(0.05f)
        }

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        }

        env.createSession(model.filePath, opts).use { session ->
            val inputName = session.inputNames.firstOrNull() ?: "input"
            val tensorPlaneSize = dimF * dimT
            val inputArray = FloatArray(4 * tensorPlaneSize)

            chunkStarts.forEachIndexed { chunkIdx, startFrame ->
                currentCoroutineContext().ensureActive()
                java.util.Arrays.fill(inputArray, 0f)

                for (t in 0 until dimT) {
                    val srcF = startFrame + t
                    if (srcF >= totalStftFrames) break
                    for (b in 0 until copyBins) {
                        val idx = b * dimT + t
                        inputArray[0 * tensorPlaneSize + idx] = stftL.real[srcF][b]
                        inputArray[1 * tensorPlaneSize + idx] = stftL.imag[srcF][b]
                        inputArray[2 * tensorPlaneSize + idx] = stftR.real[srcF][b]
                        inputArray[3 * tensorPlaneSize + idx] = stftR.imag[srcF][b]
                    }
                }

                val shape = longArrayOf(1L, 4L, dimF.toLong(), dimT.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(inputArray), shape).use { inTensor ->
                    session.run(mapOf(inputName to inTensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val outBuf = outTensor.floatBuffer
                        val outFloats = FloatArray(outBuf.remaining())
                        outBuf.get(outFloats)

                        for (t in 0 until dimT) {
                            val dstF = startFrame + t
                            if (dstF >= totalStftFrames) break
                            val w = chunkWindow[t]
                            weightSum[dstF] += w
                            for (b in 0 until copyBins) {
                                val idx = b * dimT + t
                                primRealL[dstF][b] += outFloats[0 * tensorPlaneSize + idx] * w
                                primImagL[dstF][b] += outFloats[1 * tensorPlaneSize + idx] * w
                                primRealR[dstF][b] += outFloats[2 * tensorPlaneSize + idx] * w
                                primImagR[dstF][b] += outFloats[3 * tensorPlaneSize + idx] * w
                            }
                        }
                    }
                }

                val frac = 0.22f + 0.63f * ((chunkIdx + 1).toFloat() / chunkStarts.size.toFloat())
                onProgress(frac, "استدلال الشبكة العصبية ONNX (${chunkIdx + 1}/${chunkStarts.size})...")
            }
        }

        // Normalize overlap-added spectrogram bins + apply model compensation gain
        for (f in 0 until totalStftFrames) {
            val w = weightSum[f].takeIf { it > 1e-6f } ?: 1f
            val scale = compensate / w
            for (b in 0 until copyBins) {
                primRealL[f][b] *= scale
                primImagL[f][b] *= scale
                primRealR[f][b] *= scale
                primImagR[f][b] *= scale
            }
        }

        onProgress(0.88f, "إعادة بناء الموجة الصوتية iSTFT...")
        val primLeft = StftProcessor.istft(primRealL, primImagL, nFft, hop, framesCount, window, fft)
        val primRight = StftProcessor.istft(primRealR, primImagR, nFft, hop, framesCount, window, fft)

        val primPcm = ShortArray(framesCount * 2)
        val secPcm = ShortArray(framesCount * 2)
        for (i in 0 until framesCount) {
            val pL = primLeft[i]
            val pR = primRight[i]
            val sL = leftIn[i] - pL
            val sR = rightIn[i] - pR

            primPcm[i * 2] = (pL * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            primPcm[i * 2 + 1] = (pR * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            secPcm[i * 2] = (sL * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            secPcm[i * 2 + 1] = (sR * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        onProgress(0.98f, "اكتمل فصل الغناء والموسيقى عبر ONNX")
        val primaryType = spec.mdxPrimaryStem
        val secondaryType = if (primaryType == SeparationStemType.VOCALS) {
            SeparationStemType.INSTRUMENTAL
        } else {
            SeparationStemType.VOCALS
        }
        return linkedMapOf(
            SeparationStemType.VOCALS to (if (primaryType == SeparationStemType.VOCALS) primPcm else secPcm),
            SeparationStemType.INSTRUMENTAL to (if (primaryType == SeparationStemType.INSTRUMENTAL) primPcm else secPcm)
        ).also {
            if (secondaryType !in it) Unit
        }
    }
}
