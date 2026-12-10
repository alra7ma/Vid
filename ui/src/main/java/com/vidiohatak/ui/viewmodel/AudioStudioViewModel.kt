package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.audioeditor.AndroidTtsSynthesizer
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.audioeditor.AudioDspEngine
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.audioeditor.AudioPcmPreviewPlayer
import com.vidiohatak.audioeditor.AudioWaveformAndMetrics
import com.vidiohatak.audioeditor.DecodedPcmAudio
import com.vidiohatak.audioeditor.ProAudioRecorder
import com.vidiohatak.audioeditor.ProRecorderStatus
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioAnalysisMetrics
import com.vidiohatak.domain.AudioDspConfig
import com.vidiohatak.domain.AudioFormatCapability
import com.vidiohatak.domain.AudioMasteringConfig
import com.vidiohatak.domain.AudioMasteringPreset
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.AudioTimelineClip
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.RecordedTakeItem
import com.vidiohatak.domain.RecorderQualityPreset
import com.vidiohatak.domain.TtsVoiceInfo
import com.vidiohatak.domain.VideoToAudioJobSpec
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class AudioStudioViewModel(
    private val appContext: Context,
    private val formatExporter: AudioFormatExporter,
    private val proRecorder: ProAudioRecorder,
    private val ttsSynthesizer: AndroidTtsSynthesizer,
    private val previewPlayer: AudioPcmPreviewPlayer,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager
) : ViewModel() {

    private var loadedInitialUri: String? = null
    private var cachedRawPcm: DecodedPcmAudio? = null
    private var cachedProcessedPcm: DecodedPcmAudio? = null
    private var cachedMasteredPcm: DecodedPcmAudio? = null
    private var dspJob: Job? = null

    private val _formatCapabilities = MutableStateFlow(
        runCatching { AudioCapabilityInspector.inspectSupportedFormats() }.getOrDefault(emptyList())
    )
    val formatCapabilities: StateFlow<List<AudioFormatCapability>> = _formatCapabilities.asStateFlow()

    // ---- 1. Video to Audio State ----
    private val _videoToAudioSpec = MutableStateFlow(VideoToAudioJobSpec())
    val videoToAudioSpec: StateFlow<VideoToAudioJobSpec> = _videoToAudioSpec.asStateFlow()

    private val _firstSourceDurationMs = MutableStateFlow(30_000L)
    val firstSourceDurationMs: StateFlow<Long> = _firstSourceDurationMs.asStateFlow()

    // ---- 2. Audio Editor + DSP State ----
    private val _editorClips = MutableStateFlow<List<AudioTimelineClip>>(emptyList())
    val editorClips: StateFlow<List<AudioTimelineClip>> = _editorClips.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _dspConfig = MutableStateFlow(AudioDspConfig())
    val dspConfig: StateFlow<AudioDspConfig> = _dspConfig.asStateFlow()

    private val _beforeWaveform = MutableStateFlow<List<Float>>(emptyList())
    val beforeWaveform: StateFlow<List<Float>> = _beforeWaveform.asStateFlow()

    private val _afterWaveform = MutableStateFlow<List<Float>>(emptyList())
    val afterWaveform: StateFlow<List<Float>> = _afterWaveform.asStateFlow()

    private val _beforeMetrics = MutableStateFlow<AudioAnalysisMetrics?>(null)
    val beforeMetrics: StateFlow<AudioAnalysisMetrics?> = _beforeMetrics.asStateFlow()

    private val _afterMetrics = MutableStateFlow<AudioAnalysisMetrics?>(null)
    val afterMetrics: StateFlow<AudioAnalysisMetrics?> = _afterMetrics.asStateFlow()

    private val _editorExportFormat = MutableStateFlow(AudioOutputFormat.M4A)
    val editorExportFormat: StateFlow<AudioOutputFormat> = _editorExportFormat.asStateFlow()

    // ---- 3. Pro Recorder State ----
    val recorderStatus: StateFlow<ProRecorderStatus> = proRecorder.status
    val recorderElapsedMs: StateFlow<Long> = proRecorder.elapsedMs
    val liveAmplitude: StateFlow<Float> = proRecorder.liveAmplitude
    val liveWaveform: StateFlow<List<Float>> = proRecorder.liveWaveform

    private val _recorderQuality = MutableStateFlow(RecorderQualityPreset.PODCAST_M4A)
    val recorderQuality: StateFlow<RecorderQualityPreset> = _recorderQuality.asStateFlow()

    private val _recordedTakes = MutableStateFlow<List<RecordedTakeItem>>(emptyList())
    val recordedTakes: StateFlow<List<RecordedTakeItem>> = _recordedTakes.asStateFlow()

    // ---- 4. Mastering State ----
    private val _masteringConfig = MutableStateFlow(AudioMasteringConfig())
    val masteringConfig: StateFlow<AudioMasteringConfig> = _masteringConfig.asStateFlow()

    private val _masterAfterMetrics = MutableStateFlow<AudioAnalysisMetrics?>(null)
    val masterAfterMetrics: StateFlow<AudioAnalysisMetrics?> = _masterAfterMetrics.asStateFlow()

    // ---- 5. Text-to-Speech State ----
    val ttsReady: StateFlow<Boolean> = ttsSynthesizer.isReady
    val ttsVoices: StateFlow<List<TtsVoiceInfo>> = ttsSynthesizer.availableVoices
    val hasArabicTts: StateFlow<Boolean> = ttsSynthesizer.hasArabicVoice
    val ttsStatusNote: StateFlow<String> = ttsSynthesizer.statusNote

    // ---- Shared Preview & Busy State ----
    val isPreviewPlaying: StateFlow<Boolean> = previewPlayer.isPlaying
    val previewProgress: StateFlow<Float> = previewPlayer.playbackProgress

    private val _previewIsAfterMode = MutableStateFlow(true)
    val previewIsAfterMode: StateFlow<Boolean> = _previewIsAfterMode.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyLabel = MutableStateFlow("")
    val busyLabel: StateFlow<String> = _busyLabel.asStateFlow()

    private val _lastExportedFiles = MutableStateFlow<List<File>>(emptyList())
    val lastExportedFiles: StateFlow<List<File>> = _lastExportedFiles.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _isBusy.value = false
        _busyLabel.value = ""
        _events.tryEmit("حدث خطأ أثناء العملية الصوتية: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
    }

    private fun launchSafely(
        resetBusyOnFinish: Boolean = false,
        block: suspend CoroutineScope.() -> Unit
    ): Job = viewModelScope.launch(exceptionHandler) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _events.tryEmit("تعذر تنفيذ العملية الصوتية: ${t.localizedMessage ?: t.javaClass.simpleName}")
        } finally {
            if (resetBusyOnFinish) {
                _isBusy.value = false
                _busyLabel.value = ""
            }
        }
    }

    private fun takeReadPermission(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    init {
        runCatching { ttsSynthesizer.initialize() }
    }

    fun loadInitialUriIfNeeded(uriStr: String?) {
        if (uriStr.isNullOrBlank() || uriStr == loadedInitialUri) return
        loadedInitialUri = uriStr
        val uri = Uri.parse(uriStr)
        setVideoToAudioSources(listOf(uri))
        addEditorClips(listOf(uri))
    }

    // ==================== 1. VIDEO TO AUDIO STUDIO ====================

    fun setVideoToAudioSources(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::takeReadPermission)
        val strings = uris.map { it.toString() }
        _videoToAudioSpec.value = _videoToAudioSpec.value.copy(sourceUris = strings)
        launchSafely {
            val res = mediaInspector.inspectMedia(uris.first())
            if (res is AppResult.Success && res.data.durationMs > 0L) {
                val dur = res.data.durationMs
                _firstSourceDurationMs.value = dur
                _videoToAudioSpec.value = _videoToAudioSpec.value.copy(
                    trimStartMs = 0L,
                    trimEndMs = dur
                )
            }
        }
    }

    fun updateVideoToAudioSpec(transform: (VideoToAudioJobSpec) -> VideoToAudioJobSpec) {
        _videoToAudioSpec.value = transform(_videoToAudioSpec.value)
    }

    fun executeVideoToAudioExtraction() {
        val spec = _videoToAudioSpec.value
        if (spec.sourceUris.isEmpty()) {
            _events.tryEmit("اختر ملف فيديو أو صوت واحد على الأقل.")
            return
        }
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ استخراج الصوت بصيغة ${spec.format.labelAr}..."
            val result = formatExporter.extractBatchFromMedia(spec) { idx, total, name ->
                _busyLabel.value = "استخراج ${Formatters.wrapLtr("$idx/$total")}: $name"
            }
            when (result) {
                is AppResult.Success -> {
                    _lastExportedFiles.value = result.data
                    result.data.forEachIndexed { i, f ->
                        projectManager.createProject(
                            name = spec.metadata.title.ifBlank { f.nameWithoutExtension },
                            type = ProjectType.AUDIO,
                            sourceUri = spec.sourceUris.getOrElse(i) { spec.sourceUris.first() },
                            outputUri = Uri.fromFile(f).toString()
                        )
                    }
                    _events.tryEmit("تم استخراج ${result.data.size} ملف صوتي بنجاح.")
                }
                is AppResult.Error -> _events.tryEmit(result.message)
            }
        }
    }

    // ==================== 2. AUDIO EDITING & DSP STUDIO ====================

    fun addEditorClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::takeReadPermission)
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ تحليل الموجة الصوتية للمقاطع..."
            val added = mutableListOf<AudioTimelineClip>()
            for (uri in uris) {
                val decoded = runCatching {
                    AudioCapabilityInspector.decodeToStereoPcm(appContext, uri, targetSampleRate = 44_100)
                }.getOrNull()
                if (decoded != null && decoded.samplesStereo.isNotEmpty()) {
                    val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(decoded.samplesStereo, bucketCount = 60)
                    val title = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "مقطع صوتي"
                    added.add(
                        AudioTimelineClip(
                            id = UUID.randomUUID().toString(),
                            sourceUri = uri.toString(),
                            title = title,
                            sourceDurationMs = decoded.durationMs.coerceAtLeast(200L),
                            trimStartMs = 0L,
                            trimEndMs = decoded.durationMs.coerceAtLeast(200L),
                            waveformPeaks = peaks
                        )
                    )
                }
            }
            if (added.isEmpty()) {
                _events.tryEmit("تعذر فك ترميز الملفات الصوتية المحددة.")
            } else {
                _editorClips.value = _editorClips.value + added
                if (_selectedClipId.value == null) _selectedClipId.value = added.first().id
                rebuildAudioTimelineAndDsp()
                _events.tryEmit("تمت إضافة ${added.size} مقطع إلى المحرر الصوتي.")
            }
        }
    }

    fun selectEditorClip(id: String) {
        _selectedClipId.value = id
    }

    fun updateEditorClip(id: String, transform: (AudioTimelineClip) -> AudioTimelineClip) {
        _editorClips.value = _editorClips.value.map { if (it.id == id) transform(it) else it }
        rebuildAudioTimelineAndDsp()
    }

    fun moveEditorClip(from: Int, to: Int) {
        val list = _editorClips.value.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val item = list.removeAt(from)
        list.add(to, item)
        _editorClips.value = list
        rebuildAudioTimelineAndDsp()
    }

    fun splitSelectedClipAtMidpoint() {
        val id = _selectedClipId.value ?: return
        val list = _editorClips.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val c = list[idx]
        if (c.effectiveDurationMs < 600L) {
            _events.tryEmit("المقطع قصير جداً للتقسيم.")
            return
        }
        val midMs = (c.trimStartMs + c.trimEndMs) / 2L
        val firstHalf = c.copy(trimEndMs = midMs, title = "${c.title} (1)")
        val secondHalf = c.copy(id = UUID.randomUUID().toString(), trimStartMs = midMs, title = "${c.title} (2)")
        list[idx] = firstHalf
        list.add(idx + 1, secondHalf)
        _editorClips.value = list
        rebuildAudioTimelineAndDsp()
        _events.tryEmit("تم تقسيم المقطع عند ${Formatters.wrapLtr(Formatters.formatDurationMs(midMs))}")
    }

    fun deleteEditorClip(id: String) {
        val remaining = _editorClips.value.filterNot { it.id == id }
        _editorClips.value = remaining
        if (_selectedClipId.value == id) _selectedClipId.value = remaining.firstOrNull()?.id
        rebuildAudioTimelineAndDsp()
    }

    fun updateDspConfig(transform: (AudioDspConfig) -> AudioDspConfig) {
        _dspConfig.value = transform(_dspConfig.value)
        recomputeDspOnly()
    }

    fun resetDspConfig() {
        _dspConfig.value = AudioDspConfig()
        recomputeDspOnly()
    }

    fun setEditorExportFormat(format: AudioOutputFormat) {
        _editorExportFormat.value = format
    }

    private fun rebuildAudioTimelineAndDsp() {
        val clips = _editorClips.value
        dspJob?.cancel()
        if (clips.isEmpty()) {
            cachedRawPcm = null
            cachedProcessedPcm = null
            cachedMasteredPcm = null
            _beforeWaveform.value = emptyList()
            _afterWaveform.value = emptyList()
            _beforeMetrics.value = null
            _afterMetrics.value = null
            _masterAfterMetrics.value = null
            return
        }
        dspJob = launchSafely {
            val raw = withContext(Dispatchers.IO) {
                val decodedList = clips.mapNotNull { clip ->
                    runCatching {
                        val dec = AudioCapabilityInspector.decodeToStereoPcm(
                            context = appContext,
                            sourceUri = Uri.parse(clip.sourceUri),
                            trimStartMs = clip.trimStartMs,
                            trimEndMs = clip.trimEndMs,
                            targetSampleRate = 44_100
                        )
                        if (kotlin.math.abs(clip.volume - 1f) > 0.02f) {
                            val scaled = ShortArray(dec.samplesStereo.size) { i ->
                                (dec.samplesStereo[i] * clip.volume).toInt().coerceIn(-32768, 32767).toShort()
                            }
                            dec.copy(samplesStereo = scaled)
                        } else dec
                    }.getOrNull()
                }
                AudioDspEngine.mergeClipsWithCrossfade(decodedList, clips.map { it.crossfadeWithNextMs })
            }
            cachedRawPcm = raw
            _beforeWaveform.value = AudioWaveformAndMetrics.extractWaveformPeaks(raw.samplesStereo, 100)
            _beforeMetrics.value = AudioWaveformAndMetrics.analyzeMetrics(raw.samplesStereo)
            applyDspAndMasteringInMemory()
        }
    }

    private fun recomputeDspOnly() {
        if (cachedRawPcm == null) return
        dspJob?.cancel()
        dspJob = launchSafely {
            applyDspAndMasteringInMemory()
        }
    }

    private suspend fun applyDspAndMasteringInMemory() {
        val raw = cachedRawPcm ?: return
        val dspCfg = _dspConfig.value
        val masterCfg = _masteringConfig.value

        val (processed, mastered) = withContext(Dispatchers.Default) {
            val procSamples = AudioDspEngine.processStereoPcm(raw.samplesStereo, raw.sampleRate, dspCfg)
            val procPcm = DecodedPcmAudio(procSamples, raw.sampleRate, ((procSamples.size / 2L) * 1000L) / raw.sampleRate)
            val masterSamples = AudioDspEngine.applyMastering(raw.samplesStereo, raw.sampleRate, masterCfg)
            val masterPcm = DecodedPcmAudio(masterSamples, raw.sampleRate, ((masterSamples.size / 2L) * 1000L) / raw.sampleRate)
            procPcm to masterPcm
        }

        cachedProcessedPcm = processed
        cachedMasteredPcm = mastered
        _afterWaveform.value = AudioWaveformAndMetrics.extractWaveformPeaks(processed.samplesStereo, 100)
        _afterMetrics.value = AudioWaveformAndMetrics.analyzeMetrics(processed.samplesStereo)
        _masterAfterMetrics.value = AudioWaveformAndMetrics.analyzeMetrics(mastered.samplesStereo)
    }

    fun toggleABPreview(afterEffects: Boolean, useMasteringBuffer: Boolean = false) {
        if (previewPlayer.isPlaying.value && _previewIsAfterMode.value == afterEffects) {
            previewPlayer.stop()
            return
        }
        val target = when {
            !afterEffects -> cachedRawPcm
            useMasteringBuffer -> cachedMasteredPcm
            else -> cachedProcessedPcm
        } ?: run {
            _events.tryEmit("أضف مقطعاً صوتياً أولاً للمعاينة.")
            return
        }
        _previewIsAfterMode.value = afterEffects
        previewPlayer.playStereoPcm(target.samplesStereo, target.sampleRate)
    }

    fun stopPreview() = previewPlayer.stop()

    fun exportEditedAudio(useMastered: Boolean = false, prefix: String = "audio_edited") {
        val target = if (useMastered) cachedMasteredPcm else cachedProcessedPcm
        if (target == null || target.samplesStereo.isEmpty()) {
            _events.tryEmit("لا يوجد صوت جاهز للتصدير.")
            return
        }
        val fmt = _editorExportFormat.value
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ تصدير الصوت المعالج (${fmt.labelAr})..."
            when (val res = formatExporter.exportStereoPcm(
                stereoPcm = target.samplesStereo,
                sampleRate = target.sampleRate,
                format = fmt,
                bitrateKbps = 192,
                outputPrefix = prefix
            )) {
                is AppResult.Success -> {
                    _lastExportedFiles.value = listOf(res.data)
                    projectManager.createProject(
                        name = res.data.nameWithoutExtension,
                        type = ProjectType.AUDIO,
                        sourceUri = _editorClips.value.firstOrNull()?.sourceUri ?: "",
                        outputUri = Uri.fromFile(res.data).toString()
                    )
                    _events.tryEmit("تم تصدير الملف الصوتي بنجاح: ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    // ==================== 3. PRO RECORDER ====================

    fun setRecorderQuality(q: RecorderQualityPreset) {
        _recorderQuality.value = q
    }

    fun startProRecording() {
        previewPlayer.stop()
        when (val res = proRecorder.startRecording(_recorderQuality.value)) {
            is AppResult.Success -> Unit
            is AppResult.Error -> _events.tryEmit(res.message)
        }
    }

    fun pauseProRecording() = proRecorder.pauseRecording()
    fun resumeProRecording() = proRecorder.resumeRecording()

    fun stopAndAutoSaveRecording(title: String = "تسجيل استوديو") {
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ حفظ التسجيل تلقائياً..."
            when (val res = proRecorder.stopAndAutoSave(title)) {
                is AppResult.Success -> {
                    _recordedTakes.value = listOf(res.data) + _recordedTakes.value
                    projectManager.createProject(
                        name = res.data.title,
                        type = ProjectType.AUDIO,
                        sourceUri = "",
                        outputUri = Uri.fromFile(File(res.data.filePath)).toString()
                    )
                    _events.tryEmit("تم حفظ التسجيل: ${File(res.data.filePath).name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun sendRecordedTakeToEditor(take: RecordedTakeItem) {
        addEditorClips(listOf(Uri.fromFile(File(take.filePath))))
    }

    fun deleteRecordedTake(id: String) {
        _recordedTakes.value = _recordedTakes.value.filterNot { it.id == id }
    }

    // ==================== 4. MASTERING ====================

    fun selectMasteringPreset(preset: AudioMasteringPreset) {
        _masteringConfig.value = when (preset) {
            AudioMasteringPreset.PODCAST_VOICE -> AudioMasteringConfig(
                preset = preset, noiseReduction = 0.35f, noiseGateEnabled = true,
                compressorThresholdDb = -16f, compressorRatio = 3.2f, targetLufs = -16f,
                clarityBoost = 0.45f, deReverbStrength = 0.25f
            )
            AudioMasteringPreset.MUSIC_PUNCH -> AudioMasteringConfig(
                preset = preset, noiseReduction = 0.1f, noiseGateEnabled = false,
                compressorThresholdDb = -14f, compressorRatio = 2.8f, targetLufs = -14f,
                clarityBoost = 0.2f, deReverbStrength = 0f
            )
            AudioMasteringPreset.SOCIAL_LOUD -> AudioMasteringConfig(
                preset = preset, noiseReduction = 0.2f, noiseGateEnabled = true,
                compressorThresholdDb = -12f, compressorRatio = 4.2f, targetLufs = -11f,
                clarityBoost = 0.35f, deReverbStrength = 0.15f
            )
            AudioMasteringPreset.CLEAN_SPEECH -> AudioMasteringConfig(
                preset = preset, noiseReduction = 0.55f, noiseGateEnabled = true,
                compressorThresholdDb = -18f, compressorRatio = 3.5f, targetLufs = -16f,
                clarityBoost = 0.65f, deReverbStrength = 0.4f
            )
        }
        recomputeDspOnly()
    }

    fun updateMasteringConfig(transform: (AudioMasteringConfig) -> AudioMasteringConfig) {
        _masteringConfig.value = transform(_masteringConfig.value)
        recomputeDspOnly()
    }

    // ==================== 5. TEXT TO SPEECH ====================

    fun speakTtsPreview(text: String, voiceName: String?, rate: Float, pitch: Float) {
        when (val res = ttsSynthesizer.speakPreview(text, voiceName, rate, pitch)) {
            is AppResult.Error -> _events.tryEmit(res.message)
            is AppResult.Success -> Unit
        }
    }

    fun stopTtsPreview() = ttsSynthesizer.stopSpeaking()

    fun saveTtsAsAudioFile(
        text: String,
        voiceName: String?,
        rate: Float,
        pitch: Float,
        format: AudioOutputFormat
    ) {
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ تحويل النص إلى ملف صوتي (${format.labelAr})..."
            when (val res = ttsSynthesizer.synthesizeToAudioFile(text, voiceName, rate, pitch, format)) {
                is AppResult.Success -> {
                    _lastExportedFiles.value = listOf(res.data)
                    projectManager.createProject(
                        name = "نطق آلي - ${text.trim().take(24)}",
                        type = ProjectType.AUDIO,
                        sourceUri = "",
                        outputUri = Uri.fromFile(res.data).toString()
                    )
                    _events.tryEmit("تم حفظ النطق كملف صوتي: ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        previewPlayer.stop()
        proRecorder.release()
        ttsSynthesizer.release()
    }
}
