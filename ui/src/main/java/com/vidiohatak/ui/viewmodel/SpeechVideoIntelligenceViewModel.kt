package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.ai.OcrSampledFrame
import com.vidiohatak.ai.SpeechVideoIntelligenceService
import com.vidiohatak.audioeditor.AndroidTtsSynthesizer
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.DubbingProjectState
import com.vidiohatak.domain.DubbingSegment
import com.vidiohatak.domain.DubbingTtsEngine
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.IntelligenceStudioTab
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.OcrFrameHit
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.SpeakerLectureReport
import com.vidiohatak.domain.StudyConcept
import com.vidiohatak.domain.StudyNote
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoIntelligenceIndex
import com.vidiohatak.domain.VideoQaAnswer
import com.vidiohatak.domain.VideoSearchMatch
import com.vidiohatak.domain.VideoStudyBundle
import com.vidiohatak.domain.VideoSummaryResult
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.subtitle.SubtitleProcessor
import com.vidiohatak.videoeditor.DubbingAudioSyncEngine
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.SpeechIntelligenceStore
import com.vidiohatak.videoeditor.SubtitleBurnInProjectBuilder
import com.vidiohatak.videoeditor.VideoContentSearchEngine
import com.vidiohatak.videoeditor.VideoIntelligencePipeline
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class SpeechVideoIntelligenceViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager,
    private val subtitleProcessor: SubtitleProcessor,
    private val audioFormatExporter: AudioFormatExporter,
    private val ttsSynthesizer: AndroidTtsSynthesizer,
    private val multiTrackExporter: MultiTrackVideoExporter,
    private val intelligenceService: SpeechVideoIntelligenceService,
    private val store: SpeechIntelligenceStore,
    private val mediaLibraryRepository: MediaLibraryRepository
) : ViewModel() {

    private val _activeTab = MutableStateFlow(IntelligenceStudioTab.SPEECH_TO_TEXT)
    val activeTab: StateFlow<IntelligenceStudioTab> = _activeTab.asStateFlow()

    private val _selectedVideoUri = MutableStateFlow<String?>(null)
    val selectedVideoUri: StateFlow<String?> = _selectedVideoUri.asStateFlow()

    private val _selectedVideoTitle = MutableStateFlow("")
    val selectedVideoTitle: StateFlow<String> = _selectedVideoTitle.asStateFlow()

    private val _selectedDurationMs = MutableStateFlow(0L)
    val selectedDurationMs: StateFlow<Long> = _selectedDurationMs.asStateFlow()

    private val _cloudConsentGranted = MutableStateFlow(false)
    val cloudConsentGranted: StateFlow<Boolean> = _cloudConsentGranted.asStateFlow()

    private val _sourceLanguage = MutableStateFlow(IntelligenceLanguageOption.AUTO)
    val sourceLanguage: StateFlow<IntelligenceLanguageOption> = _sourceLanguage.asStateFlow()

    private val _includeSpeakerTurns = MutableStateFlow(true)
    val includeSpeakerTurns: StateFlow<Boolean> = _includeSpeakerTurns.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyMessage = MutableStateFlow("")
    val busyMessage: StateFlow<String> = _busyMessage.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _transcriptSegments = MutableStateFlow<List<TranscriptSegment>>(emptyList())
    val transcriptSegments: StateFlow<List<TranscriptSegment>> = _transcriptSegments.asStateFlow()

    private val _transcriptSearchQuery = MutableStateFlow("")
    val transcriptSearchQuery: StateFlow<String> = _transcriptSearchQuery.asStateFlow()

    private val _detectedLanguages = MutableStateFlow<List<String>>(emptyList())
    val detectedLanguages: StateFlow<List<String>> = _detectedLanguages.asStateFlow()

    private val _ocrHits = MutableStateFlow<List<OcrFrameHit>>(emptyList())
    val ocrHits: StateFlow<List<OcrFrameHit>> = _ocrHits.asStateFlow()

    private val _indexedVideos = MutableStateFlow<List<VideoIntelligenceIndex>>(emptyList())
    val indexedVideos: StateFlow<List<VideoIntelligenceIndex>> = _indexedVideos.asStateFlow()

    private val _contentSearchQuery = MutableStateFlow("")
    val contentSearchQuery: StateFlow<String> = _contentSearchQuery.asStateFlow()

    private val _searchMatches = MutableStateFlow<List<VideoSearchMatch>>(emptyList())
    val searchMatches: StateFlow<List<VideoSearchMatch>> = _searchMatches.asStateFlow()

    private val _summaryResult = MutableStateFlow<VideoSummaryResult?>(null)
    val summaryResult: StateFlow<VideoSummaryResult?> = _summaryResult.asStateFlow()

    private val _qaHistory = MutableStateFlow<List<VideoQaAnswer>>(emptyList())
    val qaHistory: StateFlow<List<VideoQaAnswer>> = _qaHistory.asStateFlow()

    private val _subtitleTargetLanguage = MutableStateFlow(IntelligenceLanguageOption.ARABIC)
    val subtitleTargetLanguage: StateFlow<IntelligenceLanguageOption> = _subtitleTargetLanguage.asStateFlow()

    private val _dubbingState = MutableStateFlow(DubbingProjectState())
    val dubbingState: StateFlow<DubbingProjectState> = _dubbingState.asStateFlow()

    private val _lectureReport = MutableStateFlow<SpeakerLectureReport?>(null)
    val lectureReport: StateFlow<SpeakerLectureReport?> = _lectureReport.asStateFlow()

    private val _studyBundlesMap = MutableStateFlow<Map<String, VideoStudyBundle>>(emptyMap())
    private val _studyBundle = MutableStateFlow(VideoStudyBundle())
    val studyBundle: StateFlow<VideoStudyBundle> = _studyBundle.asStateFlow()

    private val _studyCurrentPosMs = MutableStateFlow(0L)
    val studyCurrentPosMs: StateFlow<Long> = _studyCurrentPosMs.asStateFlow()

    private val _studyLoopEnabled = MutableStateFlow(false)
    val studyLoopEnabled: StateFlow<Boolean> = _studyLoopEnabled.asStateFlow()

    private val _studyLoopAMs = MutableStateFlow<Long?>(null)
    val studyLoopAMs: StateFlow<Long?> = _studyLoopAMs.asStateFlow()

    private val _studyLoopBMs = MutableStateFlow<Long?>(null)
    val studyLoopBMs: StateFlow<Long?> = _studyLoopBMs.asStateFlow()

    private val _seekRequest = MutableStateFlow<Pair<Int, Long>?>(null)
    val seekRequest: StateFlow<Pair<Int, Long>?> = _seekRequest.asStateFlow()

    private val _lastExportedOutput = MutableStateFlow<Pair<String, Boolean>?>(null)
    val lastExportedOutput: StateFlow<Pair<String, Boolean>?> = _lastExportedOutput.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        ttsSynthesizer.initialize()
        viewModelScope.launch {
            val loadedIdx = store.loadIndexes()
            val loadedStudy = store.loadStudyBundles()
            _indexedVideos.value = loadedIdx
            _studyBundlesMap.value = loadedStudy
            _selectedVideoUri.value?.let { uri ->
                _studyBundle.value = loadedStudy[uri] ?: VideoStudyBundle(videoUri = uri)
            }
        }
    }

    fun selectTab(tab: IntelligenceStudioTab) {
        _activeTab.value = tab
    }

    fun grantCloudConsent(granted: Boolean) {
        _cloudConsentGranted.value = granted
    }

    fun setSourceLanguage(lang: IntelligenceLanguageOption) {
        _sourceLanguage.value = lang
    }

    fun setIncludeSpeakerTurns(enabled: Boolean) {
        _includeSpeakerTurns.value = enabled
    }

    fun setTranscriptSearchQuery(query: String) {
        _transcriptSearchQuery.value = query
    }

    fun setSubtitleTargetLanguage(lang: IntelligenceLanguageOption) {
        _subtitleTargetLanguage.value = lang
    }

    fun loadVideo(uriString: String) {
        viewModelScope.launch {
            val uri = Uri.parse(uriString)
            val title = storageManager.resolveDisplayName(uri) ?: uri.lastPathSegment ?: "فيديو محلي"
            val report = (mediaInspector.inspectMedia(uri) as? AppResult.Success)?.data
            _selectedVideoUri.value = uriString
            _selectedVideoTitle.value = title
            _selectedDurationMs.value = report?.durationMs ?: 0L
            _summaryResult.value = null
            _qaHistory.value = emptyList()
            _lectureReport.value = null
            _lastExportedOutput.value = null
            _studyLoopAMs.value = null
            _studyLoopBMs.value = null
            _studyLoopEnabled.value = false

            val existingIndex = _indexedVideos.value.firstOrNull { it.videoUri == uriString }
            if (existingIndex != null) {
                _transcriptSegments.value = existingIndex.transcriptSegments
                _ocrHits.value = existingIndex.ocrHits
                _detectedLanguages.value = existingIndex.detectedLanguages
                syncDubbingSegmentsFromTranscript(existingIndex.transcriptSegments)
            } else {
                _transcriptSegments.value = emptyList()
                _ocrHits.value = emptyList()
                _detectedLanguages.value = emptyList()
                _dubbingState.value = _dubbingState.value.copy(segments = emptyList(), syncedDubAudioPath = null, exportedMp4Path = null)
            }
            _studyBundle.value = _studyBundlesMap.value[uriString] ?: VideoStudyBundle(videoUri = uriString)
            _events.tryEmit("تم تحميل: $title")
        }
    }

    fun runSpeechToText() {
        val uriStr = _selectedVideoUri.value ?: run {
            _events.tryEmit("اختر ملف فيديو أولاً.")
            return
        }
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على معالجة الصوت سحابياً عبر Firebase AI Logic أولاً.")
            return
        }
        if (_isBusy.value) return

        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.08f
            _busyMessage.value = "استخراج الصوت المضغوط من الفيديو..."
            try {
                val extractRes = VideoIntelligencePipeline.extractCompactSpeechChunks(
                    context = appContext,
                    sourceUri = Uri.parse(uriStr),
                    storageManager = storageManager,
                    exporter = audioFormatExporter,
                    durationMsHint = _selectedDurationMs.value,
                    onProgress = { p -> _progress.value = (p * 0.45f).coerceIn(0.05f, 0.45f) }
                )
                val (chunks, realDurMs) = when (extractRes) {
                    is AppResult.Success -> extractRes.data
                    is AppResult.Error -> {
                        _events.tryEmit(extractRes.message)
                        return@launch
                    }
                }
                if (_selectedDurationMs.value <= 0L) _selectedDurationMs.value = realDurMs

                val allSegments = mutableListOf<TranscriptSegment>()
                val allLangs = mutableSetOf<String>()
                for ((idx, chunk) in chunks.withIndex()) {
                    _busyMessage.value = "تفريغ الكلام ذكياً (${idx + 1}/${chunks.size})..."
                    val aiRes = intelligenceService.transcribeAudioChunk(
                        audioBytes = chunk.bytes,
                        mimeType = chunk.mimeType,
                        chunkOffsetMs = chunk.offsetMs,
                        language = _sourceLanguage.value,
                        includeSpeakerTurns = _includeSpeakerTurns.value
                    )
                    when (aiRes) {
                        is AppResult.Success -> {
                            allSegments.addAll(aiRes.data.first.map { it.copy(index = allSegments.size + 1) })
                            allLangs.addAll(aiRes.data.second)
                        }
                        is AppResult.Error -> {
                            _events.tryEmit(aiRes.message)
                            if (allSegments.isEmpty()) return@launch
                        }
                    }
                    _progress.value = 0.45f + (0.55f * (idx + 1) / chunks.size.toFloat())
                }

                val reindexed = allSegments.mapIndexed { i, seg -> seg.copy(index = i + 1) }
                _transcriptSegments.value = reindexed
                _detectedLanguages.value = allLangs.toList()
                syncDubbingSegmentsFromTranscript(reindexed)
                persistCurrentVideoIndex()
                _events.tryEmit("تم تفريغ ${reindexed.size} جملة وفهرستها للبحث بنجاح")
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun splitSentencesLocally() {
        val current = _transcriptSegments.value
        if (current.isEmpty()) {
            _events.tryEmit("لا يوجد تفريغ لتقسيمه.")
            return
        }
        val split = SpeechVideoIntelligenceService.splitTranscriptIntoSentences(current)
        _transcriptSegments.value = split
        syncDubbingSegmentsFromTranscript(split)
        viewModelScope.launch { persistCurrentVideoIndex() }
        _events.tryEmit("تم تقسيم النص إلى ${split.size} جملة مستقلة")
    }

    fun updateTranscriptSegment(
        id: String,
        newText: String,
        newStartMs: Long,
        newEndMs: Long,
        newTranslation: String
    ) {
        val updated = _transcriptSegments.value.map { seg ->
            if (seg.id == id) {
                val safeStart = newStartMs.coerceAtLeast(0L)
                val safeEnd = newEndMs.coerceAtLeast(safeStart + 250L)
                seg.copy(text = newText, startMs = safeStart, endMs = safeEnd, translatedText = newTranslation)
            } else seg
        }
        _transcriptSegments.value = updated
        syncDubbingSegmentsFromTranscript(updated)
        viewModelScope.launch { persistCurrentVideoIndex() }
    }

    fun exportTranscriptTxt(useTranslation: Boolean) {
        viewModelScope.launch {
            when (val res = VideoIntelligencePipeline.exportTranscriptTxtFile(
                storageManager = storageManager,
                videoTitle = _selectedVideoTitle.value.ifBlank { "فيديو" },
                segments = _transcriptSegments.value,
                useTranslation = useTranslation
            )) {
                is AppResult.Success -> {
                    projectManager.createProject(
                        name = "تفريغ: ${_selectedVideoTitle.value.take(24)}",
                        type = ProjectType.SUBTITLE,
                        sourceUri = _selectedVideoUri.value,
                        outputUri = Uri.fromFile(res.data).toString(),
                        notes = "${_transcriptSegments.value.size} جملة"
                    )
                    _events.tryEmit("تم حفظ TXT: ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun exportSubtitleFile(asVtt: Boolean, useTranslation: Boolean) {
        viewModelScope.launch {
            val cues = SubtitleBurnInProjectBuilder.toSubtitleCues(_transcriptSegments.value, useTranslation)
            when (val res = subtitleProcessor.exportSubtitleFile(cues, asVtt = asVtt, prefix = "intel_sub")) {
                is AppResult.Success -> {
                    projectManager.createProject(
                        name = "ترجمة ${if (asVtt) "VTT" else "SRT"}: ${_selectedVideoTitle.value.take(20)}",
                        type = ProjectType.SUBTITLE,
                        sourceUri = _selectedVideoUri.value,
                        outputUri = Uri.fromFile(res.data).toString()
                    )
                    _events.tryEmit("تم إنشاء ملف ${if (asVtt) "WebVTT" else "SRT"}: ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun runOcrExtraction(frameCount: Int = 10) {
        val uriStr = _selectedVideoUri.value ?: run {
            _events.tryEmit("اختر ملف فيديو أولاً.")
            return
        }
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على تحليل الإطارات سحابياً عبر Firebase AI Logic أولاً.")
            return
        }
        if (_isBusy.value) return

        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.1f
            _busyMessage.value = "التقاط إطارات ممثلة من الفيديو..."
            var sampled: List<OcrSampledFrame> = emptyList()
            try {
                val frameRes = VideoIntelligencePipeline.sampleFramesForOcr(
                    context = appContext,
                    sourceUri = Uri.parse(uriStr),
                    storageManager = storageManager,
                    durationMsHint = _selectedDurationMs.value,
                    maxFrames = frameCount,
                    onProgress = { p -> _progress.value = (p * 0.45f).coerceIn(0.05f, 0.45f) }
                )
                val frames = when (frameRes) {
                    is AppResult.Success -> frameRes.data
                    is AppResult.Error -> {
                        _events.tryEmit(frameRes.message)
                        return@launch
                    }
                }
                sampled = frames.map { OcrSampledFrame(it.timestampMs, it.bitmap, it.thumbnailPath) }
                _busyMessage.value = "تحليل النصوص الظاهرة على الشاشة (OCR)..."
                _progress.value = 0.65f

                when (val ocrRes = intelligenceService.recognizeFramesOcr(sampled, _sourceLanguage.value)) {
                    is AppResult.Success -> {
                        _ocrHits.value = ocrRes.data
                        persistCurrentVideoIndex()
                        _events.tryEmit("تم استخراج ${ocrRes.data.size} نص مرئي وفهرستها للبحث")
                    }
                    is AppResult.Error -> _events.tryEmit(ocrRes.message)
                }
            } finally {
                sampled.forEach { runCatching { if (!it.bitmap.isRecycled) it.bitmap.recycle() } }
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun searchVideoContent(query: String) {
        _contentSearchQuery.value = query
        _searchMatches.value = VideoContentSearchEngine.search(query, _indexedVideos.value)
    }

    fun generateSummary() {
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على المعالجة السحابية أولاً.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.5f
            _busyMessage.value = "توليد الملخص والفصول والكلمات المفتاحية..."
            try {
                when (val res = intelligenceService.summarizeVideoContent(
                    videoTitle = _selectedVideoTitle.value.ifBlank { "فيديو" },
                    transcriptSegments = _transcriptSegments.value,
                    ocrHits = _ocrHits.value
                )) {
                    is AppResult.Success -> _summaryResult.value = res.data
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun askAboutVideo(question: String) {
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على المعالجة السحابية أولاً.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.5f
            _busyMessage.value = "البحث داخل التفريغ ونصوص الشاشة للإجابة..."
            try {
                when (val res = intelligenceService.askAboutVideo(
                    question = question,
                    videoTitle = _selectedVideoTitle.value.ifBlank { "فيديو" },
                    transcriptSegments = _transcriptSegments.value,
                    ocrHits = _ocrHits.value
                )) {
                    is AppResult.Success -> _qaHistory.value = listOf(res.data) + _qaHistory.value
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun translateSegments(targetLang: IntelligenceLanguageOption) {
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على الترجمة عبر Firebase AI Logic أولاً.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.45f
            _busyMessage.value = "ترجمة الجمل مع الحفاظ على التوقيت..."
            try {
                when (val res = intelligenceService.translateTranscriptSegments(_transcriptSegments.value, targetLang)) {
                    is AppResult.Success -> {
                        val transMap = res.data
                        val updated = _transcriptSegments.value.map { seg ->
                            seg.copy(translatedText = transMap[seg.id] ?: seg.translatedText)
                        }
                        _transcriptSegments.value = updated
                        _dubbingState.value = _dubbingState.value.copy(
                            targetLanguage = targetLang,
                            segments = updated.map { seg ->
                                DubbingSegment(
                                    id = seg.id,
                                    index = seg.index,
                                    startMs = seg.startMs,
                                    endMs = seg.endMs,
                                    originalText = seg.text,
                                    translatedText = seg.translatedText.ifBlank { seg.text }
                                )
                            }
                        )
                        persistCurrentVideoIndex()
                        _events.tryEmit("تمت ترجمة ${transMap.size} جملة")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun burnSubtitlesIntoNewVideo(useTranslation: Boolean) {
        val uriStr = _selectedVideoUri.value ?: return
        if (_transcriptSegments.value.isEmpty() || _isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.1f
            _busyMessage.value = "دمج الترجمة في ملف MP4 جديد (دون تعديل الأصل)..."
            try {
                val project = SubtitleBurnInProjectBuilder.buildBurnInProject(
                    videoUri = uriStr,
                    videoTitle = _selectedVideoTitle.value,
                    durationMs = _selectedDurationMs.value,
                    segments = _transcriptSegments.value,
                    preferTranslation = useTranslation
                )
                when (val res = multiTrackExporter.exportProject(project) { p -> _progress.value = p }) {
                    is AppResult.Success -> {
                        val outUri = Uri.fromFile(res.data).toString()
                        _lastExportedOutput.value = outUri to true
                        projectManager.createProject(
                            name = "ترجمة مدمجة: ${_selectedVideoTitle.value.take(20)}",
                            type = ProjectType.VIDEO,
                            sourceUri = uriStr,
                            outputUri = outUri
                        )
                        _events.tryEmit("تم تصدير الفيديو بالترجمة في ملف جديد: ${res.data.name}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun updateDubbingConfig(transform: (DubbingProjectState) -> DubbingProjectState) {
        _dubbingState.value = transform(_dubbingState.value)
    }

    fun updateDubbingSegmentText(id: String, translatedText: String) {
        _dubbingState.value = _dubbingState.value.copy(
            segments = _dubbingState.value.segments.map {
                if (it.id == id) it.copy(translatedText = translatedText) else it
            }
        )
    }

    fun synthesizeDubbingSegments() {
        val segs = _dubbingState.value.segments
        if (segs.isEmpty()) {
            _events.tryEmit("أفرغ الفيديو وترجمه أولاً قبل توليد صوت الدبلجة.")
            return
        }
        val engine = _dubbingState.value.ttsEngine
        if (engine == DubbingTtsEngine.GEMINI_CLOUD_TTS && !_cloudConsentGranted.value) {
            _events.tryEmit("مطلوب موافقة السحابة لاستخدام Gemini TTS، أو اختر محرك Android TTS المحلي المجاني.")
            return
        }
        if (_isBusy.value) return

        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.05f
            _busyMessage.value = "تحويل النص المترجم إلى كلام (${engine.labelAr})..."
            try {
                val targetLang = _dubbingState.value.targetLanguage
                val voiceTag = if (targetLang == IntelligenceLanguageOption.ENGLISH) "LOCALE_EN" else "LOCALE_AR"
                val updatedSegs = mutableListOf<DubbingSegment>()

                for ((idx, seg) in segs.withIndex()) {
                    _progress.value = ((idx + 1).toFloat() / segs.size.toFloat()).coerceIn(0.05f, 0.95f)
                    val spoken = seg.translatedText.ifBlank { seg.originalText }.trim()
                    if (spoken.isBlank()) {
                        updatedSegs.add(seg)
                        continue
                    }
                    if (engine == DubbingTtsEngine.ANDROID_LOCAL_TTS) {
                        when (val ttsRes = ttsSynthesizer.synthesizeToAudioFile(
                            text = spoken,
                            voiceName = voiceTag,
                            rate = _dubbingState.value.speechRate,
                            pitch = 1.0f,
                            outputFormat = AudioOutputFormat.WAV,
                            outputPrefix = "dub_seg_${seg.index}"
                        )) {
                            is AppResult.Success -> {
                                updatedSegs.add(seg.copy(ttsAudioPath = ttsRes.data.absolutePath, statusNote = "جاهز (TTS محلي)"))
                            }
                            is AppResult.Error -> {
                                updatedSegs.add(seg.copy(statusNote = ttsRes.message))
                            }
                        }
                    } else {
                        when (val cloudRes = intelligenceService.synthesizeSpeechCloudTts(
                            text = spoken,
                            bcp47Language = targetLang.bcp47Tag,
                            voiceName = _dubbingState.value.geminiVoiceName
                        )) {
                            is AppResult.Success -> {
                                val wavFile = storageManager.createExportFile("dub_cloud_${seg.index}", "wav")
                                wavFile.writeBytes(cloudRes.data)
                                updatedSegs.add(seg.copy(ttsAudioPath = wavFile.absolutePath, statusNote = "جاهز (Gemini TTS)"))
                            }
                            is AppResult.Error -> {
                                updatedSegs.add(seg.copy(statusNote = cloudRes.message))
                            }
                        }
                    }
                }
                _dubbingState.value = _dubbingState.value.copy(segments = updatedSegs)
                val readyCount = updatedSegs.count { !it.ttsAudioPath.isNullOrBlank() }
                if (readyCount == 0) {
                    _events.tryEmit("تعذر توليد صوت الدبلجة — تحقق من حزم TTS المثبتة أو الاتصال.")
                } else {
                    _events.tryEmit("تم توليد الصوت لـ $readyCount من ${updatedSegs.size} جملة")
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun syncAndExportDubbedMp4() {
        val uriStr = _selectedVideoUri.value ?: return
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.1f
            _busyMessage.value = "مزامنة المقاطع المدبلجة مع التوقيت..."
            try {
                val syncedRes = DubbingAudioSyncEngine.buildSyncedDubTrack(
                    context = appContext,
                    storageManager = storageManager,
                    exporter = audioFormatExporter,
                    segments = _dubbingState.value.segments,
                    totalDurationMs = _selectedDurationMs.value
                )
                val syncedFile = when (syncedRes) {
                    is AppResult.Success -> syncedRes.data
                    is AppResult.Error -> {
                        _events.tryEmit(syncedRes.message)
                        return@launch
                    }
                }
                val syncedUri = Uri.fromFile(syncedFile).toString()
                _dubbingState.value = _dubbingState.value.copy(syncedDubAudioPath = syncedFile.absolutePath)

                _busyMessage.value = "تصدير الفيديو المدبلج مع إبقاء المسار الأصلي مستقلاً..."
                val project = DubbingAudioSyncEngine.buildDubbedVideoProject(
                    videoUri = uriStr,
                    videoTitle = _selectedVideoTitle.value,
                    durationMs = _selectedDurationMs.value,
                    syncedDubAudioUri = syncedUri,
                    state = _dubbingState.value
                )
                when (val exportRes = multiTrackExporter.exportProject(project) { p -> _progress.value = 0.25f + p * 0.75f }) {
                    is AppResult.Success -> {
                        val outUri = Uri.fromFile(exportRes.data).toString()
                        _dubbingState.value = _dubbingState.value.copy(exportedMp4Path = exportRes.data.absolutePath)
                        _lastExportedOutput.value = outUri to true
                        projectManager.createProject(
                            name = "دبلجة: ${_selectedVideoTitle.value.take(22)}",
                            type = ProjectType.VIDEO,
                            sourceUri = uriStr,
                            outputUri = outUri
                        )
                        _events.tryEmit("تم تصدير الفيديو المدبلج: ${exportRes.data.name}")
                    }
                    is AppResult.Error -> _events.tryEmit(exportRes.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun analyzeSpeakerLecture() {
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على المعالجة السحابية أولاً.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.5f
            _busyMessage.value = "تحليل المتحدثين والمحاور والأسئلة والمهام..."
            try {
                when (val res = intelligenceService.analyzeSpeakerLecture(
                    videoTitle = _selectedVideoTitle.value.ifBlank { "محاضرة" },
                    transcriptSegments = _transcriptSegments.value,
                    ocrHits = _ocrHits.value
                )) {
                    is AppResult.Success -> _lectureReport.value = res.data
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun exportLectureNotes(asMarkdown: Boolean) {
        val report = _lectureReport.value ?: run {
            _events.tryEmit("شغّل تحليل المحاضرة أولاً.")
            return
        }
        viewModelScope.launch {
            when (val res = VideoIntelligencePipeline.exportLectureNotesFile(
                storageManager = storageManager,
                videoTitle = _selectedVideoTitle.value.ifBlank { "محاضرة" },
                report = report,
                segments = _transcriptSegments.value,
                asMarkdown = asMarkdown
            )) {
                is AppResult.Success -> _events.tryEmit("تم تصدير الملاحظات: ${res.data.name}")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    // ==================== Study Mode ====================

    fun updateStudyPlayhead(posMs: Long) {
        _studyCurrentPosMs.value = posMs
    }

    fun setStudyLoopA() {
        _studyLoopAMs.value = _studyCurrentPosMs.value
    }

    fun setStudyLoopB() {
        val pos = _studyCurrentPosMs.value
        val a = _studyLoopAMs.value
        if (a != null && pos > a + 300L) {
            _studyLoopBMs.value = pos
            _studyLoopEnabled.value = true
        } else {
            _events.tryEmit("عيّن النقطة B بعد النقطة A بوضوح.")
        }
    }

    fun toggleStudyLoop(enabled: Boolean) {
        _studyLoopEnabled.value = enabled
    }

    fun clearStudyLoop() {
        _studyLoopEnabled.value = false
        _studyLoopAMs.value = null
        _studyLoopBMs.value = null
    }

    fun requestStudySeek(tsMs: Long) {
        val nextSeq = (_seekRequest.value?.first ?: 0) + 1
        _seekRequest.value = nextSeq to tsMs.coerceAtLeast(0L)
    }

    fun addStudyNote(noteText: String, excerptText: String = "") {
        val uri = _selectedVideoUri.value ?: return
        val clean = noteText.trim()
        if (clean.isBlank() && excerptText.isBlank()) return
        val note = StudyNote(
            id = UUID.randomUUID().toString(),
            videoUri = uri,
            timestampMs = _studyCurrentPosMs.value,
            noteText = clean,
            excerptText = excerptText
        )
        updateStudyBundle(uri) { it.copy(notes = listOf(note) + it.notes) }
    }

    fun extractTranscriptExcerptAtPlayhead() {
        val pos = _studyCurrentPosMs.value
        val match = _transcriptSegments.value.firstOrNull { pos in it.startMs..it.endMs }
            ?: _transcriptSegments.value.minByOrNull { kotlin.math.abs(it.startMs - pos) }
        if (match == null) {
            _events.tryEmit("لا يوجد تفريغ نصي لاقتطاع نص منه عند هذا الموضع.")
            return
        }
        addStudyNote(noteText = "مقتطف تعليمي", excerptText = match.text)
        _events.tryEmit("تم حفظ المقتطف النصي مع الطابع الزمني")
    }

    fun deleteStudyNote(noteId: String) {
        val uri = _selectedVideoUri.value ?: return
        updateStudyBundle(uri) { b -> b.copy(notes = b.notes.filterNot { it.id == noteId }) }
    }

    fun saveStudyConcept(term: String, summary: String) {
        val uri = _selectedVideoUri.value ?: return
        if (term.isBlank()) return
        val concept = StudyConcept(
            id = UUID.randomUUID().toString(),
            videoUri = uri,
            term = term.trim(),
            summary = summary.trim(),
            timestampMs = _studyCurrentPosMs.value
        )
        updateStudyBundle(uri) { it.copy(concepts = listOf(concept) + it.concepts) }
    }

    fun generateStudyKit() {
        val uri = _selectedVideoUri.value ?: return
        if (!_cloudConsentGranted.value) {
            _events.tryEmit("يرجى الموافقة على المعالجة السحابية أولاً.")
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _progress.value = 0.5f
            _busyMessage.value = "توليد أسئلة المراجعة والبطاقات والمفاهيم..."
            try {
                when (val res = intelligenceService.generateStudyKit(
                    videoUri = uri,
                    videoTitle = _selectedVideoTitle.value,
                    transcriptSegments = _transcriptSegments.value,
                    ocrHits = _ocrHits.value
                )) {
                    is AppResult.Success -> {
                        updateStudyBundle(uri) { old ->
                            old.copy(
                                quizQuestions = res.data.quizQuestions,
                                flashcards = res.data.flashcards,
                                concepts = (res.data.concepts + old.concepts).distinctBy { it.term }
                            )
                        }
                        _events.tryEmit("تم توليد أدوات المذاكرة وحفظها لهذا الفيديو")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
                _progress.value = 0f
            }
        }
    }

    fun answerStudyQuiz(questionId: String, selectedOptionIdx: Int) {
        val uri = _selectedVideoUri.value ?: return
        updateStudyBundle(uri) { bundle ->
            bundle.copy(
                quizQuestions = bundle.quizQuestions.map { q ->
                    if (q.id == questionId) q.copy(selectedOptionIndex = selectedOptionIdx) else q
                }
            )
        }
    }

    fun toggleFlashcardMastered(cardId: String) {
        val uri = _selectedVideoUri.value ?: return
        updateStudyBundle(uri) { bundle ->
            bundle.copy(
                flashcards = bundle.flashcards.map { c ->
                    if (c.id == cardId) c.copy(mastered = !c.mastered) else c
                }
            )
        }
    }

    private fun updateStudyBundle(uri: String, transform: (VideoStudyBundle) -> VideoStudyBundle) {
        val current = _studyBundlesMap.value[uri] ?: VideoStudyBundle(videoUri = uri)
        val updated = transform(current.copy(videoUri = uri))
        val newMap = _studyBundlesMap.value.toMutableMap().apply { put(uri, updated) }
        _studyBundlesMap.value = newMap
        _studyBundle.value = updated
        viewModelScope.launch { store.saveStudyBundles(newMap) }
    }

    private fun syncDubbingSegmentsFromTranscript(segments: List<TranscriptSegment>) {
        _dubbingState.value = _dubbingState.value.copy(
            segments = segments.map { seg ->
                DubbingSegment(
                    id = seg.id,
                    index = seg.index,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    originalText = seg.text,
                    translatedText = seg.translatedText.ifBlank { "" }
                )
            }
        )
    }

    private suspend fun persistCurrentVideoIndex() {
        val uriStr = _selectedVideoUri.value ?: return
        val newIndex = VideoIntelligenceIndex(
            videoUri = uriStr,
            videoTitle = _selectedVideoTitle.value.ifBlank { "فيديو" },
            durationMs = _selectedDurationMs.value,
            detectedLanguages = _detectedLanguages.value,
            transcriptSegments = _transcriptSegments.value,
            ocrHits = _ocrHits.value,
            updatedAtMs = System.currentTimeMillis()
        )
        val updatedList = (_indexedVideos.value.filterNot { it.videoUri == uriStr } + newIndex)
            .sortedByDescending { it.updatedAtMs }
        _indexedVideos.value = updatedList
        store.saveIndexes(updatedList)
        store.syncIndexToLibrary(newIndex, mediaLibraryRepository)
        if (_contentSearchQuery.value.isNotBlank()) {
            _searchMatches.value = VideoContentSearchEngine.search(_contentSearchQuery.value, updatedList)
        }
    }
}
