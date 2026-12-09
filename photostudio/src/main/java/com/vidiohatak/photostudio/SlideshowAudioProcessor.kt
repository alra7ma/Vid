package com.vidiohatak.photostudio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.vidiohatak.domain.VoiceoverTrackItem
import java.nio.ByteBuffer
import kotlin.math.roundToInt

object AudioDuckingEnvelope {

    /**
     * Computes music gain multiplier at timeline position `timeMs`, honoring:
     * 1. Music Fade In (`fadeInMs`)
     * 2. Music Fade Out (`fadeOutMs`)
     * 3. Automatic speech ducking (`duckMusicDuringSpeech`) with smooth 250ms ramp-down & ramp-up.
     */
    fun computeMusicGain(
        timeMs: Long,
        totalTimelineMs: Long,
        baseVolume: Float,
        fadeInMs: Long,
        fadeOutMs: Long,
        voiceovers: List<VoiceoverTrackItem>,
        duckFactor: Float = 0.28f,
        rampMs: Long = 250L
    ): Float {
        var gain = baseVolume.coerceIn(0f, 1.5f)
        if (fadeInMs > 0L && timeMs < fadeInMs) {
            gain *= (timeMs.toFloat() / fadeInMs.toFloat()).coerceIn(0f, 1f)
        }
        if (fadeOutMs > 0L && totalTimelineMs > 0L && timeMs > totalTimelineMs - fadeOutMs) {
            val rem = (totalTimelineMs - timeMs).coerceAtLeast(0L)
            gain *= (rem.toFloat() / fadeOutMs.toFloat()).coerceIn(0f, 1f)
        }

        var speechDuck = 1.0f
        for (vo in voiceovers) {
            if (!vo.duckMusicDuringSpeech) continue
            val start = vo.startMs
            val end = vo.startMs + vo.durationMs.coerceAtLeast(300L)
            val currentFactor = when {
                timeMs in start..end -> duckFactor
                timeMs in (start - rampMs) until start -> {
                    val t = (timeMs - (start - rampMs)).toFloat() / rampMs.toFloat()
                    1f - (1f - duckFactor) * t.coerceIn(0f, 1f)
                }
                timeMs in end..(end + rampMs) -> {
                    val t = (timeMs - end).toFloat() / rampMs.toFloat()
                    duckFactor + (1f - duckFactor) * t.coerceIn(0f, 1f)
                }
                else -> 1.0f
            }
            speechDuck = minOf(speechDuck, currentFactor)
        }
        return (gain * speechDuck).coerceIn(0f, 1.5f)
    }
}

@OptIn(UnstableApi::class)
class SlideshowMusicAudioProcessor(
    private val totalTimelineMs: Long,
    private val baseVolume: Float,
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
    private val voiceovers: List<VoiceoverTrackItem>
) : BaseAudioProcessor() {

    private var processedFrames: Long = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
    }

    override fun onFlush() {
        processedFrames = 0L
    }

    override fun onReset() {
        processedFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val bytes = limit - pos
        if (bytes <= 0) return

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val out = replaceOutputBuffer(bytes)

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frameBytes = channels * 2
                var i = pos
                while (i + frameBytes <= limit) {
                    val timeMs = (processedFrames * 1000L) / sampleRate
                    val g = AudioDuckingEnvelope.computeMusicGain(
                        timeMs = timeMs,
                        totalTimelineMs = totalTimelineMs,
                        baseVolume = baseVolume,
                        fadeInMs = fadeInMs,
                        fadeOutMs = fadeOutMs,
                        voiceovers = voiceovers
                    )
                    for (ch in 0 until channels) {
                        val s = inputBuffer.getShort(i + ch * 2)
                        val scaled = (s.toFloat() * g)
                            .roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                        out.putShort(scaled)
                    }
                    i += frameBytes
                    processedFrames++
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frameBytes = channels * 4
                var i = pos
                while (i + frameBytes <= limit) {
                    val timeMs = (processedFrames * 1000L) / sampleRate
                    val g = AudioDuckingEnvelope.computeMusicGain(
                        timeMs = timeMs,
                        totalTimelineMs = totalTimelineMs,
                        baseVolume = baseVolume,
                        fadeInMs = fadeInMs,
                        fadeOutMs = fadeOutMs,
                        voiceovers = voiceovers
                    )
                    for (ch in 0 until channels) {
                        val s = inputBuffer.getFloat(i + ch * 4)
                        out.putFloat((s * g).coerceIn(-1f, 1f))
                    }
                    i += frameBytes
                    processedFrames++
                }
            }
        }
        inputBuffer.position(limit)
        out.flip()
    }
}
