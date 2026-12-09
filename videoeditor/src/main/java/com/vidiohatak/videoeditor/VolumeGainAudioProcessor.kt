package com.vidiohatak.videoeditor

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class VolumeGainAudioProcessor(
    gain: Float
) : BaseAudioProcessor() {

    private val clampedGain = gain.coerceIn(0f, 2.5f)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (clampedGain == 1.0f) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - position
        if (size <= 0) return

        val outputBuffer = replaceOutputBuffer(size)
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                var i = position
                while (i + 1 < limit) {
                    val sample = inputBuffer.getShort(i)
                    val scaled = (sample.toFloat() * clampedGain)
                        .roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                    outputBuffer.putShort(scaled)
                    i += 2
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                var i = position
                while (i + 3 < limit) {
                    val sample = inputBuffer.getFloat(i)
                    val scaled = (sample * clampedGain).coerceIn(-1f, 1f)
                    outputBuffer.putFloat(scaled)
                    i += 4
                }
            }
        }
        inputBuffer.position(limit)
        outputBuffer.flip()
    }
}
