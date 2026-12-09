package com.vidiohatak.audioeditor

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact mixed-radix Cooley-Tukey FFT & STFT/iSTFT engine supporting arbitrary composite sizes
 * (including n_fft = 6144 = 3 * 2048 and n_fft = 7680 = 15 * 512 used by UVR MDX-Net ONNX models).
 */
class MixedRadixFft(val size: Int) {

    private val factors: IntArray = factorize(size)

    fun fft(real: DoubleArray, imag: DoubleArray, inverse: Boolean = false) {
        require(real.size == size && imag.size == size) {
            "FFT buffer size mismatch: expected $size, got ${real.size}/${imag.size}"
        }
        val sign = if (inverse) 1.0 else -1.0
        val outReal = DoubleArray(size)
        val outImag = DoubleArray(size)
        System.arraycopy(real, 0, outReal, 0, size)
        System.arraycopy(imag, 0, outImag, 0, size)

        stockham(outReal, outImag, sign)

        if (inverse) {
            val invN = 1.0 / size.toDouble()
            for (i in 0 until size) {
                real[i] = outReal[i] * invN
                imag[i] = outImag[i] * invN
            }
        } else {
            System.arraycopy(outReal, 0, real, 0, size)
            System.arraycopy(outImag, 0, imag, 0, size)
        }
    }

    private fun stockham(real: DoubleArray, imag: DoubleArray, sign: Double) {
        val workReal = DoubleArray(size)
        val workImag = DoubleArray(size)
        var nRemaining = size
        var stride = 1

        var srcR = real
        var srcI = imag
        var dstR = workReal
        var dstI = workImag

        for (radix in factors) {
            nRemaining /= radix
            val angleStep = sign * 2.0 * PI / (radix * nRemaining).toDouble()

            when (radix) {
                2 -> {
                    for (k in 0 until nRemaining) {
                        val angle = angleStep * k
                        val wR = cos(angle)
                        val wI = sin(angle)
                        for (s in 0 until stride) {
                            val i0 = k * stride + s
                            val i1 = i0 + nRemaining * stride
                            val o0 = (k * 2) * stride + s
                            val o1 = o0 + stride

                            val aR = srcR[i0]
                            val aI = srcI[i0]
                            val bR = srcR[i1]
                            val bI = srcI[i1]

                            dstR[o0] = aR + bR
                            dstI[o0] = aI + bI

                            val dR = aR - bR
                            val dI = aI - bI
                            dstR[o1] = dR * wR - dI * wI
                            dstI[o1] = dR * wI + dI * wR
                        }
                    }
                }
                4 -> {
                    val sign4 = sign // -1 for forward, +1 for inverse
                    for (k in 0 until nRemaining) {
                        val a1 = angleStep * k
                        val w1R = cos(a1)
                        val w1I = sin(a1)
                        val a2 = angleStep * 2 * k
                        val w2R = cos(a2)
                        val w2I = sin(a2)
                        val a3 = angleStep * 3 * k
                        val w3R = cos(a3)
                        val w3I = sin(a3)

                        for (s in 0 until stride) {
                            val i0 = k * stride + s
                            val i1 = i0 + nRemaining * stride
                            val i2 = i1 + nRemaining * stride
                            val i3 = i2 + nRemaining * stride

                            val o0 = (k * 4) * stride + s
                            val o1 = o0 + stride
                            val o2 = o1 + stride
                            val o3 = o2 + stride

                            val x0R = srcR[i0]; val x0I = srcI[i0]
                            val x1R = srcR[i1]; val x1I = srcI[i1]
                            val x2R = srcR[i2]; val x2I = srcI[i2]
                            val x3R = srcR[i3]; val x3I = srcI[i3]

                            val t0R = x0R + x2R; val t0I = x0I + x2I
                            val t1R = x0R - x2R; val t1I = x0I - x2I
                            val t2R = x1R + x3R; val t2I = x1I + x3I
                            val t3R = x1R - x3R; val t3I = x1I - x3I

                            // +/- j * t3
                            val jt3R = -sign4 * t3I
                            val jt3I = sign4 * t3R

                            dstR[o0] = t0R + t2R
                            dstI[o0] = t0I + t2I

                            val y1R = t1R + jt3R; val y1I = t1I + jt3I
                            dstR[o1] = y1R * w1R - y1I * w1I
                            dstI[o1] = y1R * w1I + y1I * w1R

                            val y2R = t0R - t2R; val y2I = t0I - t2I
                            dstR[o2] = y2R * w2R - y2I * w2I
                            dstI[o2] = y2R * w2I + y2I * w2R

                            val y3R = t1R - jt3R; val y3I = t1I - jt3I
                            dstR[o3] = y3R * w3R - y3I * w3I
                            dstI[o3] = y3R * w3I + y3I * w3R
                        }
                    }
                }
                else -> {
                    // General small radix (3, 5, 7, ...) butterfly with twiddles
                    val cosTable = Array(radix) { r ->
                        DoubleArray(radix) { j -> cos(sign * 2.0 * PI * r * j / radix) }
                    }
                    val sinTable = Array(radix) { r ->
                        DoubleArray(radix) { j -> sin(sign * 2.0 * PI * r * j / radix) }
                    }
                    val tmpR = DoubleArray(radix)
                    val tmpI = DoubleArray(radix)
                    for (k in 0 until nRemaining) {
                        for (s in 0 until stride) {
                            for (j in 0 until radix) {
                                val idx = (k + j * nRemaining) * stride + s
                                tmpR[j] = srcR[idx]
                                tmpI[j] = srcI[idx]
                            }
                            for (r in 0 until radix) {
                                var sumR = 0.0
                                var sumI = 0.0
                                for (j in 0 until radix) {
                                    val c = cosTable[r][j]
                                    val sn = sinTable[r][j]
                                    sumR += tmpR[j] * c - tmpI[j] * sn
                                    sumI += tmpR[j] * sn + tmpI[j] * c
                                }
                                val outIdx = (k * radix + r) * stride + s
                                if (r == 0) {
                                    dstR[outIdx] = sumR
                                    dstI[outIdx] = sumI
                                } else {
                                    val twAngle = angleStep * r * k
                                    val twR = cos(twAngle)
                                    val twI = sin(twAngle)
                                    dstR[outIdx] = sumR * twR - sumI * twI
                                    dstI[outIdx] = sumR * twI + sumI * twR
                                }
                            }
                        }
                    }
                }
            }

            stride *= radix
            val tR = srcR; srcR = dstR; dstR = tR
            val tI = srcI; srcI = dstI; dstI = tI
        }

        if (srcR !== real) {
            System.arraycopy(srcR, 0, real, 0, size)
            System.arraycopy(srcI, 0, imag, 0, size)
        }
    }

    companion object {
        fun factorize(n: Int): IntArray {
            require(n > 0)
            var rem = n
            val list = ArrayList<Int>(16)
            while (rem % 4 == 0) {
                list.add(4)
                rem /= 4
            }
            while (rem % 2 == 0) {
                list.add(2)
                rem /= 2
            }
            var p = 3
            while (p * p <= rem) {
                while (rem % p == 0) {
                    list.add(p)
                    rem /= p
                }
                p += 2
            }
            if (rem > 1) list.add(rem)
            return list.toIntArray()
        }

        fun periodicHannWindow(length: Int): FloatArray {
            return FloatArray(length) { i ->
                (0.5 * (1.0 - cos(2.0 * PI * i / length.toDouble()))).toFloat()
            }
        }
    }
}

/**
 * Computes STFT and iSTFT with center reflection/zero padding and squared Hann window COLA normalization.
 * Produces complex spectrogram arrays of shape [frames][freqBins] where freqBins = nFft / 2 + 1.
 */
object StftProcessor {

    data class StftSpectrogram(
        val nFft: Int,
        val hopLength: Int,
        val numFrames: Int,
        val numBins: Int,
        val real: Array<FloatArray>,
        val imag: Array<FloatArray>,
        val paddedLength: Int,
        val originalLength: Int
    )

    fun stft(
        signal: FloatArray,
        nFft: Int,
        hopLength: Int,
        window: FloatArray = MixedRadixFft.periodicHannWindow(nFft),
        fft: MixedRadixFft = MixedRadixFft(nFft)
    ): StftSpectrogram {
        val pad = nFft / 2
        val padded = FloatArray(signal.size + 2 * pad)
        System.arraycopy(signal, 0, padded, pad, signal.size)

        val numFrames = ((padded.size - nFft) / hopLength) + 1
        val numBins = nFft / 2 + 1
        val realOut = Array(numFrames) { FloatArray(numBins) }
        val imagOut = Array(numFrames) { FloatArray(numBins) }

        val bufR = DoubleArray(nFft)
        val bufI = DoubleArray(nFft)

        for (f in 0 until numFrames) {
            val offset = f * hopLength
            for (i in 0 until nFft) {
                bufR[i] = (padded[offset + i] * window[i]).toDouble()
                bufI[i] = 0.0
            }
            fft.fft(bufR, bufI, inverse = false)
            for (b in 0 until numBins) {
                realOut[f][b] = bufR[b].toFloat()
                imagOut[f][b] = bufI[b].toFloat()
            }
        }

        return StftSpectrogram(
            nFft = nFft,
            hopLength = hopLength,
            numFrames = numFrames,
            numBins = numBins,
            real = realOut,
            imag = imagOut,
            paddedLength = padded.size,
            originalLength = signal.size
        )
    }

    fun istft(
        real: Array<FloatArray>,
        imag: Array<FloatArray>,
        nFft: Int,
        hopLength: Int,
        originalLength: Int,
        window: FloatArray = MixedRadixFft.periodicHannWindow(nFft),
        fft: MixedRadixFft = MixedRadixFft(nFft)
    ): FloatArray {
        val numFrames = real.size
        if (numFrames == 0) return FloatArray(originalLength)
        val pad = nFft / 2
        val totalPadded = (numFrames - 1) * hopLength + nFft
        val acc = DoubleArray(totalPadded)
        val norm = DoubleArray(totalPadded)

        val bufR = DoubleArray(nFft)
        val bufI = DoubleArray(nFft)
        val numBins = nFft / 2 + 1

        for (f in 0 until numFrames) {
            val rRow = real[f]
            val iRow = imag[f]
            val copyBins = minOf(numBins, rRow.size)
            java.util.Arrays.fill(bufR, 0.0)
            java.util.Arrays.fill(bufI, 0.0)
            for (b in 0 until copyBins) {
                bufR[b] = rRow[b].toDouble()
                bufI[b] = iRow[b].toDouble()
            }
            // Hermitian symmetry for real-valued time-domain output
            for (b in 1 until (nFft / 2)) {
                if (b < copyBins) {
                    bufR[nFft - b] = rRow[b].toDouble()
                    bufI[nFft - b] = -iRow[b].toDouble()
                }
            }
            fft.fft(bufR, bufI, inverse = true)

            val offset = f * hopLength
            for (i in 0 until nFft) {
                val w = window[i].toDouble()
                acc[offset + i] += bufR[i] * w
                norm[offset + i] += w * w
            }
        }

        val out = FloatArray(originalLength)
        for (i in 0 until originalLength) {
            val idx = i + pad
            val n = norm[idx]
            out[i] = if (n > 1e-8) (acc[idx] / n).toFloat() else 0f
        }
        return out
    }
}
