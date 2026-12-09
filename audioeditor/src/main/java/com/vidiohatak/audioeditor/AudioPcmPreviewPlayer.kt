package com.vidiohatak.audioeditor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioPcmPreviewPlayer {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private var playJob: Job? = null
    private var activeTrack: AudioTrack? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    fun playStereoPcm(stereoPcm: ShortArray, sampleRate: Int, startFraction: Float = 0f) {
        stop()
        if (stereoPcm.isEmpty()) return
        val safeRate = sampleRate.coerceIn(8_000, 192_000)

        playJob = scope.launch {
            var track: AudioTrack? = null
            try {
                val minBufBytes = AudioTrack.getMinBufferSize(
                    safeRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(8192)

                val created = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(safeRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                if (created.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { created.release() }
                    return@launch
                }

                track = created
                activeTrack = created
                _isPlaying.value = true
                created.play()
                val totalShorts = stereoPcm.size
                var offset = ((startFraction.coerceIn(0f, 0.99f) * (totalShorts / 2)).toInt()) * 2
                val chunkShorts = (minBufBytes / 2).and(1.inv()).coerceAtLeast(1024)

                while (isActive && offset < totalShorts) {
                    val toWrite = minOf(chunkShorts, totalShorts - offset)
                    val written = created.write(stereoPcm, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                    _playbackProgress.value = (offset.toFloat() / totalShorts.toFloat()).coerceIn(0f, 1f)
                }
            } catch (_: Throwable) {
                // Prevent preview audio errors from crashing the app
            } finally {
                _isPlaying.value = false
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
                if (activeTrack === track) activeTrack = null
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        val t = activeTrack
        activeTrack = null
        _isPlaying.value = false
        _playbackProgress.value = 0f
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.release() }
        }
    }
}
