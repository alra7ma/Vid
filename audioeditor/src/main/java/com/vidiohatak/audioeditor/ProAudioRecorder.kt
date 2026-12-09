package com.vidiohatak.audioeditor

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.RecordedTakeItem
import com.vidiohatak.domain.RecorderQualityPreset
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs

enum class ProRecorderStatus {
    IDLE,
    RECORDING,
    PAUSED
}

class ProAudioRecorder(
    private val storageManager: StorageWorkspaceManager,
    private val exporter: AudioFormatExporter
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var currentQuality = RecorderQualityPreset.PODCAST_M4A
    private var pcmBuffer = ByteArrayOutputStream(128 * 1024)

    @Volatile
    private var paused = false

    private val _status = MutableStateFlow(ProRecorderStatus.IDLE)
    val status: StateFlow<ProRecorderStatus> = _status.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _liveWaveform = MutableStateFlow<List<Float>>(emptyList())
    val liveWaveform: StateFlow<List<Float>> = _liveWaveform.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(quality: RecorderQualityPreset): AppResult<Unit> {
        if (_status.value != ProRecorderStatus.IDLE) {
            return AppResult.Error("يوجد تسجيل نشط بالفعل.")
        }
        val channelCfg = if (quality.stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(quality.sampleRateHz, channelCfg, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            return AppResult.Error("جودة التسجيل المحددة غير مدعومة بالميكروفون.")
        }

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                quality.sampleRateHz,
                channelCfg,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (se: SecurityException) {
            return AppResult.Error("يرجى منح صلاحية الميكروفون للتسجيل.", se)
        } catch (t: Throwable) {
            return AppResult.Error("تعذر فتح الميكروفون: ${t.localizedMessage ?: "خطأ"}", t)
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return AppResult.Error("فشل تهيئة مسجل الميكروفون.")
        }

        currentQuality = quality
        pcmBuffer = ByteArrayOutputStream(256 * 1024)
        paused = false
        audioRecord = recorder
        _elapsedMs.value = 0L
        _liveAmplitude.value = 0f
        _liveWaveform.value = emptyList()
        _status.value = ProRecorderStatus.RECORDING

        try {
            recorder.startRecording()
        } catch (t: Throwable) {
            runCatching { recorder.release() }
            audioRecord = null
            _status.value = ProRecorderStatus.IDLE
            return AppResult.Error("تعذر بدء التسجيل من الميكروفون: ${t.localizedMessage ?: "خطأ"}", t)
        }

        captureJob = scope.launch {
            try {
                val readBuf = ShortArray((minBuf / 2).coerceAtLeast(1024))
                val channels = if (quality.stereo) 2 else 1
                var capturedFrames = 0L
                val bars = ArrayDeque<Float>(80)
                val maxCaptureBytes = 48 * 1024 * 1024

                while (isActive && _status.value != ProRecorderStatus.IDLE) {
                    val readCount = recorder.read(readBuf, 0, readBuf.size)
                    if (readCount > 0 && !paused) {
                        val bb = ByteBuffer.allocate(readCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                        var peak = 0
                        for (i in 0 until readCount) {
                            val s = readBuf[i]
                            bb.putShort(s)
                            val a = abs(s.toInt())
                            if (a > peak) peak = a
                        }
                        val withinCap = synchronized(pcmBuffer) {
                            if (pcmBuffer.size() + bb.capacity() <= maxCaptureBytes) {
                                pcmBuffer.write(bb.array())
                                true
                            } else false
                        }
                        if (!withinCap) break

                        capturedFrames += (readCount / channels).toLong()
                        _elapsedMs.value = (capturedFrames * 1000L) / quality.sampleRateHz.toLong()
                        val norm = (peak / 32768f).coerceIn(0f, 1f)
                        _liveAmplitude.value = norm
                        if (bars.size >= 72) bars.removeFirst()
                        bars.addLast(norm)
                        _liveWaveform.value = bars.toList()
                    } else if (paused) {
                        _liveAmplitude.value = 0f
                    }
                }
            } catch (_: Throwable) {
                // Keep UI intact even if microphone stream stops unexpectedly
            }
        }
        return AppResult.Success(Unit)
    }

    fun pauseRecording() {
        if (_status.value == ProRecorderStatus.RECORDING) {
            paused = true
            _status.value = ProRecorderStatus.PAUSED
        }
    }

    fun resumeRecording() {
        if (_status.value == ProRecorderStatus.PAUSED) {
            paused = false
            _status.value = ProRecorderStatus.RECORDING
        }
    }

    suspend fun stopAndAutoSave(title: String = "تسجيل صوتي"): AppResult<RecordedTakeItem> = withContext(Dispatchers.IO) {
        if (_status.value == ProRecorderStatus.IDLE) {
            return@withContext AppResult.Error("لا يوجد تسجيل نشط لإيقافه.")
        }
        _status.value = ProRecorderStatus.IDLE
        captureJob?.cancel()
        captureJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        try {
            val rawBytes = synchronized(pcmBuffer) {
                val bytes = pcmBuffer.toByteArray()
                pcmBuffer.reset()
                bytes
            }
            if (rawBytes.size < 512) {
                return@withContext AppResult.Error("مدة التسجيل قصيرة جداً أو لم يتم التقاط صوت.")
            }

            val sb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val rawShorts = ShortArray(sb.remaining())
            sb.get(rawShorts)

            val channels = if (currentQuality.stereo) 2 else 1
            val stereo = AudioCapabilityInspector.toStereoShorts(rawShorts, channels)
            val durationMs = ((stereo.size / 2L) * 1000L) / currentQuality.sampleRateHz.toLong()
            val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(stereo, bucketCount = 60)

            val format = if (currentQuality.encodeToM4a) AudioOutputFormat.M4A else AudioOutputFormat.WAV
            val cleanTitle = title.ifBlank { "تسجيل_${System.currentTimeMillis() % 10000}" }
            when (val exportRes = exporter.exportStereoPcm(
                stereoPcm = stereo,
                sampleRate = currentQuality.sampleRateHz,
                format = format,
                bitrateKbps = currentQuality.bitrateBps / 1000,
                outputPrefix = "rec_${cleanTitle.replace(" ", "_")}"
            )) {
                is AppResult.Success -> AppResult.Success(
                    RecordedTakeItem(
                        id = UUID.randomUUID().toString(),
                        filePath = exportRes.data.absolutePath,
                        title = cleanTitle,
                        durationMs = durationMs,
                        quality = currentQuality,
                        createdAtMs = System.currentTimeMillis(),
                        waveformPeaks = peaks
                    )
                )
                is AppResult.Error -> exportRes
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("فشل حفظ التسجيل الصوتي: ${t.localizedMessage ?: "خطأ غير متوقع"}", t)
        }
    }

    fun release() {
        _status.value = ProRecorderStatus.IDLE
        captureJob?.cancel()
        captureJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
    }
}
