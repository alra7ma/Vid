package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.ai.AiVideoDirectorService
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AdCreatorConfig
import com.vidiohatak.domain.AdTemplateStyle
import com.vidiohatak.domain.AiCreatorSubStudio
import com.vidiohatak.domain.AiDirectorPlan
import com.vidiohatak.domain.AiGenModuleKind
import com.vidiohatak.domain.AutoMontageReport
import com.vidiohatak.domain.AutoMontageStyle
import com.vidiohatak.domain.AutoVideoStyle
import com.vidiohatak.domain.AutomaticCreatorConfig
import com.vidiohatak.domain.BeatSyncAnalysis
import com.vidiohatak.domain.BeatSyncMode
import com.vidiohatak.domain.CandidateThumbnailFrame
import com.vidiohatak.domain.ChartBarItem
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.CreatorAudioAsset
import com.vidiohatak.domain.CreatorMediaAsset
import com.vidiohatak.domain.DirectorSceneDecision
import com.vidiohatak.domain.DocumentaryChapter
import com.vidiohatak.domain.DocumentaryConfig
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.GeneratedSceneDraft
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PresentationConfig
import com.vidiohatak.domain.PresentationSlide
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.ShortClipCandidate
import com.vidiohatak.domain.ThumbnailStudioConfig
import com.vidiohatak.domain.ThumbnailTemplateStyle
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.AiCreatorProjectBuilder
import com.vidiohatak.videoeditor.AutoMontageAnalyzer
import com.vidiohatak.videoeditor.BeatSyncPlanner
import com.vidiohatak.videoeditor.MultiTrackFrameCompositor
import com.vidiohatak.videoeditor.MultiTrackTimelinePlanner
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.ShortVideoReframeAndBatchExporter
import com.vidiohatak.videoeditor.VoiceoverRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.min

class AiVideoCreatorViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager,
    private val aiDirectorService: AiVideoDirectorService,
    private val multiTrackExporter: MultiTrackVideoExporter,
    private val voiceoverRecorder: VoiceoverRecorder
) : ViewModel() {

    private val frameCache = LinkedHashMap<String, Bitmap>(24, 0.75f, true)
    private val retrieverCache = mutableMapOf<String, MediaMetadataRetriever>()

    private var activeJob: Job? = null
    private var playbackJob: Job? = null
    private var previewJob: Job? = null
    private var loadedInitialUri: String? = null
    private var activeVoiceoverTargetSlideId: String? = null

    private val _activeSubStudio = MutableStateFlow(AiCreatorSubStudio.AUTOMATIC_CREATOR)
    val activeSubStudio: StateFlow<AiCreatorSubStudio> = _activeSubStudio.asStateFlow()

    // 1. Automatic Video Creator
    private val _automaticConfig = MutableStateFlow(AutomaticCreatorConfig())
    val automaticConfig: StateFlow<AutomaticCreatorConfig> = _automaticConfig.asStateFlow()

    // 2. AI Video Director
    private val _directorPrompt = MutableStateFlow("")
    val directorPrompt: StateFlow<String> = _directorPrompt.asStateFlow()

    private val _directorPlan = MutableStateFlow<AiDirectorPlan?>(null)
    val directorPlan: StateFlow<AiDirectorPlan?> = _directorPlan.asStateFlow()

    // 3. AI Video Generation
    private val _selectedGenModule = MutableStateFlow(AiGenModuleKind.SCRIPT_GENERATOR)
    val selectedGenModule: StateFlow<AiGenModuleKind> = _selectedGenModule.asStateFlow()

    private val _cloudAiConsentAccepted = MutableStateFlow(false)
    val cloudAiConsentAccepted: StateFlow<Boolean> = _cloudAiConsentAccepted.asStateFlow()

    private val _generatedScenes = MutableStateFlow<List<GeneratedSceneDraft>>(emptyList())
    val generatedScenes: StateFlow<List<GeneratedSceneDraft>> = _generatedScenes.asStateFlow()

    private val _imageToVideoUri = MutableStateFlow<String?>(null)
    val imageToVideoUri: StateFlow<String?> = _imageToVideoUri.asStateFlow()

    // 4. Auto Montage AI
    private val _autoMontageStyle = MutableStateFlow(AutoMontageStyle.AUTO_HIGHLIGHT_REEL)
    val autoMontageStyle: StateFlow<AutoMontageStyle> = _autoMontageStyle.asStateFlow()

    private val _autoMontageReport = MutableStateFlow<AutoMontageReport?>(null)
    val autoMontageReport: StateFlow<AutoMontageReport?> = _autoMontageReport.asStateFlow()

    // 5. Beat Sync
    private val _beatSyncAnalysis = MutableStateFlow(BeatSyncAnalysis())
    val beatSyncAnalysis: StateFlow<BeatSyncAnalysis> = _beatSyncAnalysis.asStateFlow()

    // 6. Short Video Maker
    private val _shortCandidates = MutableStateFlow<List<ShortClipCandidate>>(emptyList())
    val shortCandidates: StateFlow<List<ShortClipCandidate>> = _shortCandidates.asStateFlow()

    private val _selectedShortId = MutableStateFlow<String?>(null)
    val selectedShortId: StateFlow<String?> = _selectedShortId.asStateFlow()

    private val _shortFocusBitmap = MutableStateFlow<Bitmap?>(null)
    val shortFocusBitmap: StateFlow<Bitmap?> = _shortFocusBitmap.asStateFlow()

    // 7. Documentary Maker
    private val _documentaryConfig = MutableStateFlow(DocumentaryConfig())
    val documentaryConfig: StateFlow<DocumentaryConfig> = _documentaryConfig.asStateFlow()

    // 8. Ad Creator Studio
    private val _adConfig = MutableStateFlow(AdCreatorConfig())
    val adConfig: StateFlow<AdCreatorConfig> = _adConfig.asStateFlow()

    // 9. Video Presentation Studio
    private val _presentationConfig = MutableStateFlow(
        PresentationConfig(
            slides = listOf(
                PresentationSlide(
                    id = UUID.randomUUID().toString(),
                    title = "الشريحة الافتتاحية",
                    bulletPoints = listOf("الفكرة الرئيسية للعرض", "النتائج المحققة"),
                    speakerNotes = "ابدأ بتحية الجمهور وتلخيص الهدف.",
                    durationSec = 5
                )
            )
        )
    )
    val presentationConfig: StateFlow<PresentationConfig> = _presentationConfig.asStateFlow()

    // 10. Thumbnail Studio
    private val _thumbnailConfig = MutableStateFlow(ThumbnailStudioConfig())
    val thumbnailConfig: StateFlow<ThumbnailStudioConfig> = _thumbnailConfig.asStateFlow()

    private val _thumbnailCandidates = MutableStateFlow<List<CandidateThumbnailFrame>>(emptyList())
    val thumbnailCandidates: StateFlow<List<CandidateThumbnailFrame>> = _thumbnailCandidates.asStateFlow()

    // Shared Preview & Export States
    private val _previewProject = MutableStateFlow(MultiTrackTimelinePlanner.createDefaultProject("معاينة المنشئ الذكي"))
    val previewProject: StateFlow<MultiTrackProjectState> = _previewProject.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _progressLabel = MutableStateFlow("")
    val progressLabel: StateFlow<String> = _progressLabel.asStateFlow()

    private val _exportProgress = MutableStateFlow(0f)
    val exportProgress: StateFlow<Float> = _exportProgress.asStateFlow()

    private val _lastExportedFile = MutableStateFlow<File?>(null)
    val lastExportedFile: StateFlow<File?> = _lastExportedFile.asStateFlow()

    private val _lastBatchFiles = MutableStateFlow<List<File>>(emptyList())
    val lastBatchFiles: StateFlow<List<File>> = _lastBatchFiles.asStateFlow()

    private val _lastThumbnailFile = MutableStateFlow<File?>(null)
    val lastThumbnailFile: StateFlow<File?> = _lastThumbnailFile.asStateFlow()

    private val _isRecordingVoiceover = MutableStateFlow(false)
    val isRecordingVoiceover: StateFlow<Boolean> = _isRecordingVoiceover.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        _isBusy.value = false
        _isPlaying.value = false
        _progressLabel.value = ""
        _events.tryEmit("حدث خطأ أثناء المعالجة: ${t.localizedMessage ?: "تعذر إكمال العملية"}")
    }

    fun selectSubStudio(studio: AiCreatorSubStudio) {
        _activeSubStudio.value = studio
        _isPlaying.value = false
        playbackJob?.cancel()
        rebuildActivePreview()
    }

    fun loadInitialMediaIfNeeded(uriStr: String?) {
        if (uriStr.isNullOrBlank() || loadedInitialUri == uriStr) return
        loadedInitialUri = uriStr
        addMediaAssets(listOf(Uri.parse(uriStr)))
        if (_thumbnailConfig.value.sourceVideoUri == null) {
            scanThumbnailCandidates(Uri.parse(uriStr))
        }
    }

    // ==================== Shared Media & Audio Pickers ====================

    fun addMediaAssets(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(exceptionHandler) {
            val added = withContext(Dispatchers.IO) {
                uris.map { uri -> inspectToCreatorMedia(uri) }
            }
            val currentAuto = _automaticConfig.value
            val merged = currentAuto.mediaItems + added
            _automaticConfig.value = currentAuto.copy(mediaItems = merged)

            val currentAd = _adConfig.value
            if (currentAd.mediaItems.isEmpty() || _activeSubStudio.value == AiCreatorSubStudio.AD_CREATOR) {
                _adConfig.value = currentAd.copy(mediaItems = currentAd.mediaItems + added)
            }

            if (_thumbnailConfig.value.sourceVideoUri == null) {
                added.firstOrNull { !it.isImage }?.let { vid ->
                    _thumbnailConfig.value = _thumbnailConfig.value.copy(sourceVideoUri = vid.uri)
                }
            }
            rebuildActivePreview()
            _events.tryEmit("تمت إضافة ${added.size} عنصر وسائط بنجاح.")
        }
    }

    fun moveAutomaticMedia(fromIndex: Int, toIndex: Int) {
        val list = _automaticConfig.value.mediaItems.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        _automaticConfig.value = _automaticConfig.value.copy(mediaItems = list)
        rebuildActivePreview()
    }

    fun removeAutomaticMedia(id: String) {
        val list = _automaticConfig.value.mediaItems.filterNot { it.id == id }
        _automaticConfig.value = _automaticConfig.value.copy(mediaItems = list)
        rebuildActivePreview()
    }

    fun updateAutomaticCaption(id: String, caption: String) {
        val list = _automaticConfig.value.mediaItems.map {
            if (it.id == id) it.copy(customCaption = caption) else it
        }
        _automaticConfig.value = _automaticConfig.value.copy(mediaItems = list)
        rebuildActivePreview()
    }

    fun setAutomaticStyle(style: AutoVideoStyle) {
        _automaticConfig.value = _automaticConfig.value.copy(
            style = style,
            transition = style.defaultTransition
        )
        rebuildActivePreview()
    }

    fun setAutomaticDuration(sec: Int) {
        _automaticConfig.value = _automaticConfig.value.copy(
            targetTotalDurationSec = sec.coerceIn(5, 600)
        )
        rebuildActivePreview()
    }

    fun setAutomaticTransition(transition: VideoTransitionType) {
        _automaticConfig.value = _automaticConfig.value.copy(transition = transition)
        rebuildActivePreview()
    }

    fun setAutomaticTitles(intro: String, outro: String) {
        _automaticConfig.value = _automaticConfig.value.copy(
            titleHeadline = intro,
            outroText = outro
        )
        rebuildActivePreview()
    }

    fun setSharedMusic(uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            val audio = withContext(Dispatchers.IO) { inspectToCreatorAudio(uri) }
            _automaticConfig.value = _automaticConfig.value.copy(musicAsset = audio)
            _documentaryConfig.value = _documentaryConfig.value.copy(musicAsset = audio)
            _adConfig.value = _adConfig.value.copy(musicAsset = audio)
            _presentationConfig.value = _presentationConfig.value.copy(backgroundMusic = audio)
            rebuildActivePreview()
            _events.tryEmit("تم تعيين الموسيقى: ${audio.title}")
        }
    }

    fun clearMusic() {
        _automaticConfig.value = _automaticConfig.value.copy(musicAsset = null)
        _documentaryConfig.value = _documentaryConfig.value.copy(musicAsset = null)
        _adConfig.value = _adConfig.value.copy(musicAsset = null)
        _presentationConfig.value = _presentationConfig.value.copy(backgroundMusic = null)
        rebuildActivePreview()
    }

    fun setSharedVoiceover(uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            val audio = withContext(Dispatchers.IO) { inspectToCreatorAudio(uri) }
            _automaticConfig.value = _automaticConfig.value.copy(voiceoverAsset = audio)
            _documentaryConfig.value = _documentaryConfig.value.copy(voiceoverAsset = audio)
            rebuildActivePreview()
            _events.tryEmit("تم تعيين التعليق الصوتي: ${audio.title}")
        }
    }

    fun toggleVoiceoverRecording(targetSlideId: String? = null) {
        if (_isRecordingVoiceover.value) {
            when (val res = voiceoverRecorder.stopRecording()) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    val fileUri = Uri.fromFile(res.data).toString()
                    val asset = CreatorAudioAsset(
                        uri = fileUri,
                        title = res.data.name,
                        durationMs = 0L
                    )
                    val slideTarget = activeVoiceoverTargetSlideId
                    if (slideTarget != null) {
                        val slides = _presentationConfig.value.slides.map {
                            if (it.id == slideTarget) it.copy(slideVoiceoverUri = fileUri) else it
                        }
                        _presentationConfig.value = _presentationConfig.value.copy(slides = slides)
                    } else {
                        _automaticConfig.value = _automaticConfig.value.copy(voiceoverAsset = asset)
                        _documentaryConfig.value = _documentaryConfig.value.copy(voiceoverAsset = asset)
                    }
                    _events.tryEmit("تم تسجيل وحفظ التعليق الصوتي: ${res.data.name}")
                    rebuildActivePreview()
                }
            }
            activeVoiceoverTargetSlideId = null
            _isRecordingVoiceover.value = false
        } else {
            activeVoiceoverTargetSlideId = targetSlideId
            when (val res = voiceoverRecorder.startRecording()) {
                is AppResult.Error -> {
                    activeVoiceoverTargetSlideId = null
                    _events.tryEmit(res.message)
                }
                is AppResult.Success -> {
                    _isRecordingVoiceover.value = true
                    _events.tryEmit("جاري تسجيل التعليق الصوتي من الميكروفون...")
                }
            }
        }
    }

    // ==================== 2. AI Video Director ====================

    fun setDirectorPrompt(text: String) {
        _directorPrompt.value = text
    }

    fun runAiDirector() {
        val items = _automaticConfig.value.mediaItems
        val musicList = listOfNotNull(_automaticConfig.value.musicAsset)
        launchBusyTask("يحلل المخرج الذكي طلبك وملفاتك...") {
            when (val res = aiDirectorService.createDirectorPlan(_directorPrompt.value, items, musicList)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _directorPlan.value = res.data
                    rebuildActivePreview()
                    _events.tryEmit("اقترح المخرج خطة إخراج قابلة للتعديل قبل الموافقة والتصدير.")
                }
            }
        }
    }

    fun updateDirectorPlanMetadata(
        style: AutoVideoStyle? = null,
        introTitle: String? = null,
        outroTitle: String? = null,
        targetSec: Int? = null
    ) {
        val current = _directorPlan.value ?: return
        _directorPlan.value = current.copy(
            style = style ?: current.style,
            introTitle = introTitle ?: current.introTitle,
            outroTitle = outroTitle ?: current.outroTitle,
            targetTotalDurationSec = targetSec?.coerceIn(10, 600) ?: current.targetTotalDurationSec,
            approvedByUser = false
        )
        rebuildActivePreview()
    }

    fun updateDirectorSceneDecision(index: Int, updater: (DirectorSceneDecision) -> DirectorSceneDecision) {
        val current = _directorPlan.value ?: return
        if (index !in current.scenes.indices) return
        val nextScenes = current.scenes.toMutableList()
        nextScenes[index] = updater(nextScenes[index])
        _directorPlan.value = current.copy(scenes = nextScenes, approvedByUser = false)
        rebuildActivePreview()
    }

    fun moveDirectorScene(from: Int, to: Int) {
        val current = _directorPlan.value ?: return
        if (from !in current.scenes.indices || to !in current.scenes.indices || from == to) return
        val list = current.scenes.toMutableList()
        val moved = list.removeAt(from)
        list.add(to, moved)
        _directorPlan.value = current.copy(scenes = list, approvedByUser = false)
        rebuildActivePreview()
    }

    fun approveDirectorPlan() {
        val current = _directorPlan.value ?: return
        _directorPlan.value = current.copy(approvedByUser = true)
        rebuildActivePreview()
        _events.tryEmit("تمت الموافقة على خطة المخرج الذكي. يمكنك المعاينة أو التصدير الآن.")
    }

    // ==================== 3. AI Video Generation Modules ====================

    fun selectGenModule(module: AiGenModuleKind) {
        _selectedGenModule.value = module
    }

    fun setCloudAiConsent(accepted: Boolean) {
        _cloudAiConsentAccepted.value = accepted
    }

    fun generateScriptAndScenes(topicPrompt: String, sceneCount: Int) {
        launchBusyTask("جاري توليد السيناريو والمشاهد...") {
            when (val res = aiDirectorService.generateScriptAndScenes(topicPrompt, sceneCount, strictUserFactsOnly = false)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _generatedScenes.value = res.data
                    rebuildActivePreview()
                    _events.tryEmit("تم إنشاء ${res.data.size} مشاهد بنجاح.")
                }
            }
        }
    }

    fun attachLocalMediaToScene(sceneId: String, uri: Uri) {
        val uriStr = uri.toString()
        _generatedScenes.value = _generatedScenes.value.map {
            if (it.id == sceneId) it.copy(attachedMediaUri = uriStr) else it
        }
        rebuildActivePreview()
    }

    fun generateCloudVisualForScene(sceneId: String) {
        if (!_cloudAiConsentAccepted.value) {
            _events.tryEmit("يرجى الموافقة الصريحة على إشعار التكلفة السحابية والخصوصية قبل التوليد السحابي.")
            return
        }
        val scene = _generatedScenes.value.firstOrNull { it.id == sceneId } ?: return
        launchBusyTask("جاري توليد إطار المشهد سحابياً...") {
            val prompt = "${scene.title}: ${scene.visualCue.ifBlank { scene.narration }}"
            when (val res = aiDirectorService.generateOptionalCloudSceneFrame(prompt)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    val file = withContext(Dispatchers.IO) {
                        val f = File(storageManager.exportsDir, "ai_scene_${scene.sceneNumber}_${System.currentTimeMillis()}.png")
                        FileOutputStream(f).use { fos -> res.data.compress(Bitmap.CompressFormat.PNG, 95, fos) }
                        f
                    }
                    _generatedScenes.value = _generatedScenes.value.map {
                        if (it.id == sceneId) it.copy(attachedMediaUri = Uri.fromFile(file).toString()) else it
                    }
                    rebuildActivePreview()
                    _events.tryEmit("تم توليد إطار المشهد ${scene.sceneNumber} وحفظه محلياً.")
                }
            }
        }
    }

    fun setImageToVideoUri(uri: Uri?) {
        _imageToVideoUri.value = uri?.toString()
    }

    fun exportImageToAnimatedVideo(durationSec: Int, zoomAmount: Float, headline: String) {
        val imgUri = _imageToVideoUri.value
        if (imgUri.isNullOrBlank()) {
            _events.tryEmit("اختر صورة أولاً لتحويلها إلى فيديو متحرك.")
            return
        }
        val durMs = durationSec.coerceIn(2, 20) * 1000L
        val safeZoom = zoomAmount.coerceIn(1.02f, 1.45f)
        var project = MultiTrackTimelinePlanner.createDefaultProject("تحريك صورة إلى فيديو")
        val clip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_main_video",
            title = "مشهد متحرك",
            mediaUri = imgUri,
            isImage = true,
            startTimeMs = 0L,
            durationMs = durMs,
            sourceDurationMs = durMs,
            keyframes = listOf(
                ClipKeyframe(UUID.randomUUID().toString(), KeyframeProperty.ZOOM, 0L, 1.0f, EasingCurveType.EASE_IN_OUT),
                ClipKeyframe(UUID.randomUUID().toString(), KeyframeProperty.ZOOM, durMs, safeZoom, EasingCurveType.EASE_IN_OUT)
            )
        )
        project = MultiTrackTimelinePlanner.addClipToTrack(project, TimelineTrackKind.MAIN_VIDEO, clip)
        if (headline.isNotBlank()) {
            project = MultiTrackTimelinePlanner.addClipToTrack(
                project,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "عنوان",
                    startTimeMs = 0L,
                    durationMs = durMs,
                    textContent = headline,
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.84f)
                )
            )
        }
        exportPreparedProject(project, "تحريك صورة إلى فيديو")
    }

    // ==================== 4. Auto Montage AI ====================

    fun setAutoMontageStyle(style: AutoMontageStyle) {
        _autoMontageStyle.value = style
    }

    fun runAutoMontageAnalysis() {
        val assets = _automaticConfig.value.mediaItems
        val style = _autoMontageStyle.value
        launchBusyTask("يحلل الذكاء الاصطناعي الحدة والاهتزاز والصمت والتكرار...") { p ->
            when (val res = AutoMontageAnalyzer.analyzeVideos(appContext, assets, style, p)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _autoMontageReport.value = res.data
                    rebuildActivePreview()
                    _events.tryEmit(res.data.summaryAr)
                }
            }
        }
    }

    fun toggleMontageSegmentIncluded(segmentId: String) {
        val current = _autoMontageReport.value ?: return
        val nextSegments = current.segments.map { seg ->
            if (seg.id == segmentId) seg.copy(isIncluded = !seg.isIncluded) else seg
        }
        val inc = nextSegments.count { it.isIncluded }
        val exc = nextSegments.size - inc
        _autoMontageReport.value = current.copy(
            segments = nextSegments,
            summaryAr = "المقبولة ($inc) • المستبعدة ($exc) — يمكنك استعادة أو استبعاد أي مقطع."
        )
        rebuildActivePreview()
    }

    // ==================== 5. Beat Sync ====================

    fun analyzeBeatSyncAudio(uri: Uri) {
        launchBusyTask("جاري تحليل الإيقاع ومواضع الضربات (BPM)...") {
            val title = resolveDisplayName(uri)
            when (val res = BeatSyncPlanner.analyzeAudio(appContext, uri, title)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _beatSyncAnalysis.value = res.data
                    val audioAsset = CreatorAudioAsset(res.data.audioUri, title, res.data.durationMs)
                    _automaticConfig.value = _automaticConfig.value.copy(musicAsset = audioAsset)
                    rebuildActivePreview()
                    _events.tryEmit("تم تحليل الإيقاع: ${res.data.bpm.toInt()} BPM (${res.data.beatTimestampsMs.size} ضربة)")
                }
            }
        }
    }

    fun setBeatSyncMode(mode: BeatSyncMode) {
        _beatSyncAnalysis.value = _beatSyncAnalysis.value.copy(syncMode = mode)
        rebuildActivePreview()
    }

    fun setManualBeatSettings(beatsPerCut: Int, offsetMs: Long) {
        _beatSyncAnalysis.value = _beatSyncAnalysis.value.copy(
            syncMode = BeatSyncMode.MANUAL,
            manualBeatsPerCut = beatsPerCut.coerceIn(1, 16),
            manualOffsetMs = offsetMs.coerceIn(-1000L, 1000L)
        )
        rebuildActivePreview()
    }

    // ==================== 6. Short Video Maker ====================

    fun extractShortCandidatesFromVideos(clipDurationSec: Int = 8) {
        val videos = _automaticConfig.value.mediaItems.filter { !it.isImage }
        if (videos.isEmpty()) {
            _events.tryEmit("أضف فيديو طويلاً واحداً على الأقل لاستخراج المقاطع القصيرة منه.")
            return
        }
        val clipMs = clipDurationSec.coerceIn(3, 30) * 1000L
        launchBusyTask("جاري استخراج مقاطع 9:16 وتحديد نقطة التركيز...") {
            val generated = mutableListOf<ShortClipCandidate>()
            for (vid in videos) {
                val dur = vid.sourceDurationMs.coerceAtLeast(clipMs)
                val count = min(4, (dur / clipMs).toInt().coerceAtLeast(1))
                for (i in 0 until count) {
                    val start = i * clipMs
                    val end = min(dur, start + clipMs)
                    if (end - start < 1500L) continue
                    val focus = ShortVideoReframeAndBatchExporter.detectFocusPoint(
                        appContext,
                        Uri.parse(vid.uri),
                        (start + end) / 2L
                    )
                    generated.add(
                        ShortClipCandidate(
                            id = UUID.randomUUID().toString(),
                            sourceUri = vid.uri,
                            title = "${vid.title} #${i + 1}",
                            startMs = start,
                            endMs = end,
                            headline = vid.title.take(28),
                            focusX = focus.first,
                            focusY = focus.second,
                            autoReframeApplied = true,
                            selectedForBatch = true
                        )
                    )
                }
            }
            _shortCandidates.value = generated
            _selectedShortId.value = generated.firstOrNull()?.id
            loadSelectedShortFocusFrame()
            rebuildActivePreview()
            _events.tryEmit("تم استخراج ${generated.size} مقاطع عمودية 9:16 جاهزة للمعاينة والتصدير الجماعي.")
        }
    }

    fun selectShortCandidate(id: String) {
        _selectedShortId.value = id
        loadSelectedShortFocusFrame()
        rebuildActivePreview()
    }

    fun applyAutoReframeSelectedShort() {
        val target = _shortCandidates.value.firstOrNull { it.id == _selectedShortId.value } ?: return
        launchBusyTask("جاري الكشف التلقائي عن الهدف لإعادة التمركز...") {
            val (fx, fy) = ShortVideoReframeAndBatchExporter.detectFocusPoint(
                appContext,
                Uri.parse(target.sourceUri),
                (target.startMs + target.endMs) / 2L
            )
            _shortCandidates.value = _shortCandidates.value.map {
                if (it.id == target.id) it.copy(focusX = fx, focusY = fy, autoReframeApplied = true) else it
            }
            rebuildActivePreview()
            _events.tryEmit("تم تحديث التمركز الذكي للمقطع: X=${(fx * 100).toInt()}%, Y=${(fy * 100).toInt()}%")
        }
    }

    fun setShortManualRoi(id: String, focusX: Float, focusY: Float) {
        _shortCandidates.value = _shortCandidates.value.map {
            if (it.id == id) {
                it.copy(
                    focusX = focusX.coerceIn(0.1f, 0.9f),
                    focusY = focusY.coerceIn(0.1f, 0.9f),
                    autoReframeApplied = false
                )
            } else it
        }
        rebuildActivePreview()
    }

    fun updateShortTexts(id: String, headline: String, subtitle: String) {
        _shortCandidates.value = _shortCandidates.value.map {
            if (it.id == id) it.copy(headline = headline, subtitleText = subtitle) else it
        }
        rebuildActivePreview()
    }

    fun toggleShortSelectedForBatch(id: String) {
        _shortCandidates.value = _shortCandidates.value.map {
            if (it.id == id) it.copy(selectedForBatch = !it.selectedForBatch) else it
        }
    }

    fun exportShortBatch() {
        val list = _shortCandidates.value
        val music = _automaticConfig.value.musicAsset
        launchBusyTask("تصدير المقاطع القصيرة 9:16...") { progressCb ->
            when (val res = ShortVideoReframeAndBatchExporter.exportShortBatch(
                candidates = list,
                musicAsset = music,
                exporter = multiTrackExporter
            ) { idx, total, title, itemP ->
                val overall = ((idx - 1 + itemP) / total.coerceAtLeast(1)).coerceIn(0f, 1f)
                progressCb(overall)
                _progressLabel.value = "تصدير ($idx/$total): $title"
            }) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _lastBatchFiles.value = res.data
                    _lastExportedFile.value = res.data.lastOrNull()
                    res.data.forEach { f ->
                        projectManager.createProject(
                            name = f.nameWithoutExtension,
                            type = ProjectType.VIDEO,
                            outputUri = Uri.fromFile(f).toString(),
                            notes = "تصدير جماعي فيديو قصير 9:16"
                        )
                    }
                    _events.tryEmit("تم تصدير ${res.data.size} مقاطع قصيرة 9:16 بنجاح.")
                }
            }
        }
    }

    // ==================== 7. Documentary Maker ====================

    fun updateDocumentaryMeta(title: String, intro: String, outro: String, notes: String) {
        _documentaryConfig.value = _documentaryConfig.value.copy(
            title = title,
            introTitle = intro,
            outroTitle = outro,
            userFactsNotes = notes
        )
        rebuildActivePreview()
    }

    fun addManualDocumentaryChapter() {
        val nextNum = _documentaryConfig.value.chapters.size + 1
        val media = _automaticConfig.value.mediaItems.getOrNull(nextNum - 1)
        val ch = DocumentaryChapter(
            id = UUID.randomUUID().toString(),
            chapterTitle = "الفصل $nextNum",
            narrationScript = "",
            mediaUri = media?.uri,
            isImage = media?.isImage ?: true,
            durationSec = 6
        )
        _documentaryConfig.value = _documentaryConfig.value.copy(
            chapters = _documentaryConfig.value.chapters + ch
        )
        rebuildActivePreview()
    }

    fun updateDocumentaryChapter(id: String, updater: (DocumentaryChapter) -> DocumentaryChapter) {
        val list = _documentaryConfig.value.chapters.map { if (it.id == id) updater(it) else it }
        _documentaryConfig.value = _documentaryConfig.value.copy(chapters = list)
        rebuildActivePreview()
    }

    fun attachMediaToDocChapter(chapterId: String, uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            val asset = withContext(Dispatchers.IO) { inspectToCreatorMedia(uri) }
            updateDocumentaryChapter(chapterId) {
                it.copy(mediaUri = asset.uri, isImage = asset.isImage)
            }
        }
    }

    fun generateDocChaptersFromUserNotes(chaptersCount: Int = 4) {
        val notes = _documentaryConfig.value.userFactsNotes
        launchBusyTask("جاري تقسيم ملاحظاتك إلى فصول وثائقية دون اختلاق وقائع...") {
            when (val res = aiDirectorService.generateDocumentaryChaptersFromNotes(notes, chaptersCount)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    val userMedia = _automaticConfig.value.mediaItems
                    val mapped = res.data.mapIndexed { idx, ch ->
                        val asset = userMedia.getOrNull(idx)
                        ch.copy(mediaUri = asset?.uri, isImage = asset?.isImage ?: true)
                    }
                    _documentaryConfig.value = _documentaryConfig.value.copy(chapters = mapped)
                    rebuildActivePreview()
                    _events.tryEmit("تم إنشاء ${mapped.size} فصول بناءً على ملاحظاتك فقط.")
                }
            }
        }
    }

    // ==================== 8. Ad Creator Studio ====================

    fun updateAdConfig(updater: (AdCreatorConfig) -> AdCreatorConfig) {
        _adConfig.value = updater(_adConfig.value)
        rebuildActivePreview()
    }

    fun setAdTemplate(template: AdTemplateStyle) {
        _adConfig.value = _adConfig.value.copy(template = template)
        rebuildActivePreview()
    }

    fun setAdLogo(uri: Uri) {
        _adConfig.value = _adConfig.value.copy(logoUri = uri.toString())
        rebuildActivePreview()
    }

    // ==================== 9. Video Presentation Studio ====================

    fun setPresentationTitle(title: String) {
        _presentationConfig.value = _presentationConfig.value.copy(presentationTitle = title)
    }

    fun addPresentationSlide() {
        val idx = _presentationConfig.value.slides.size + 1
        val slide = PresentationSlide(
            id = UUID.randomUUID().toString(),
            title = "شريحة $idx",
            bulletPoints = listOf("نقطة أولى", "نقطة ثانية"),
            durationSec = 5
        )
        _presentationConfig.value = _presentationConfig.value.copy(
            slides = _presentationConfig.value.slides + slide
        )
        rebuildActivePreview()
    }

    fun updatePresentationSlide(slideId: String, updater: (PresentationSlide) -> PresentationSlide) {
        val slides = _presentationConfig.value.slides.map {
            if (it.id == slideId) updater(it) else it
        }
        _presentationConfig.value = _presentationConfig.value.copy(slides = slides)
        rebuildActivePreview()
    }

    fun addChartItemToSlide(slideId: String, label: String, value: Float) {
        if (label.isBlank() || !value.isFinite()) return
        updatePresentationSlide(slideId) { slide ->
            slide.copy(chartItems = slide.chartItems + ChartBarItem(label.trim(), value.coerceAtLeast(0f)))
        }
    }

    fun attachMediaToSlide(slideId: String, uri: Uri) {
        updatePresentationSlide(slideId) { it.copy(mediaUri = uri.toString(), isImage = true) }
    }

    // ==================== 10. Thumbnail Studio ====================

    fun scanThumbnailCandidates(videoUri: Uri) {
        launchBusyTask("جاري فحص أفضل الإطارات للغلاف...") {
            val ranked = AiCreatorProjectBuilder.rankCandidateThumbnailFrames(appContext, videoUri, sampleCount = 8)
            _thumbnailCandidates.value = ranked
            val bestTs = ranked.firstOrNull()?.timestampMs ?: 0L
            _thumbnailConfig.value = _thumbnailConfig.value.copy(
                sourceVideoUri = videoUri.toString(),
                selectedImageUri = null,
                selectedTimestampMs = bestTs
            )
            rebuildActivePreview()
            if (ranked.isNotEmpty()) {
                _events.tryEmit("تم ترشيح ${ranked.size} إطارات مرتبة حسب الحدة والإضاءة.")
            }
        }
    }

    fun setThumbnailBackdropImage(uri: Uri) {
        _thumbnailConfig.value = _thumbnailConfig.value.copy(selectedImageUri = uri.toString())
        rebuildActivePreview()
    }

    fun setThumbnailLogo(uri: Uri) {
        _thumbnailConfig.value = _thumbnailConfig.value.copy(logoUri = uri.toString())
        rebuildActivePreview()
    }

    fun updateThumbnailConfig(updater: (ThumbnailStudioConfig) -> ThumbnailStudioConfig) {
        _thumbnailConfig.value = updater(_thumbnailConfig.value)
        rebuildActivePreview()
    }

    fun saveThumbnailPng() {
        launchBusyTask("جاري حفظ الغلاف بدقة عالية (PNG)...") {
            val cfg = _thumbnailConfig.value
            val (backdrop, logo) = withContext(Dispatchers.IO) {
                loadThumbnailBackdropAndLogo(cfg, sampleSize = 1)
            }
            val rendered = withContext(Dispatchers.Default) {
                AiCreatorProjectBuilder.renderThumbnailStudioBitmap(backdrop, logo, cfg)
            }
            backdrop?.recycle()
            logo?.recycle()
            when (val res = AiCreatorProjectBuilder.saveThumbnailToDisk(storageManager, rendered)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _lastThumbnailFile.value = res.data
                    projectManager.createProject(
                        name = "غلاف: ${cfg.headline.take(24)}",
                        type = ProjectType.PHOTO,
                        outputUri = Uri.fromFile(res.data).toString(),
                        notes = "استوديو الأغلفة — ${cfg.template.labelAr}"
                    )
                    _events.tryEmit("تم حفظ الغلاف بنجاح: ${res.data.name}")
                }
            }
            rendered.recycle()
        }
    }

    // ==================== Unified Preview, Playback, Handoff & MP4 Export ====================

    fun buildCurrentProjectState(): MultiTrackProjectState {
        return when (_activeSubStudio.value) {
            AiCreatorSubStudio.AUTOMATIC_CREATOR -> {
                val cfg = _automaticConfig.value
                AiCreatorProjectBuilder.buildAutomaticProject(cfg, null)
            }
            AiCreatorSubStudio.AI_DIRECTOR -> {
                val plan = _directorPlan.value
                if (plan != null) {
                    AiCreatorProjectBuilder.buildFromDirectorPlan(
                        plan = plan,
                        mediaItems = _automaticConfig.value.mediaItems,
                        musicList = listOfNotNull(_automaticConfig.value.musicAsset),
                        voiceover = _automaticConfig.value.voiceoverAsset
                    )
                } else {
                    AiCreatorProjectBuilder.buildAutomaticProject(_automaticConfig.value, null)
                }
            }
            AiCreatorSubStudio.AI_GENERATION -> {
                val scenes = _generatedScenes.value
                val map = scenes.mapNotNull { sc -> sc.attachedMediaUri?.let { sc.id to it } }.toMap()
                AiCreatorProjectBuilder.buildMultiSceneProject("مشاهد مولدة بالذكاء", scenes, map)
            }
            AiCreatorSubStudio.AUTO_MONTAGE -> {
                val report = _autoMontageReport.value
                if (report != null) {
                    AiCreatorProjectBuilder.buildFromAutoMontage(report, _automaticConfig.value.musicAsset)
                } else {
                    AiCreatorProjectBuilder.buildAutomaticProject(_automaticConfig.value, null)
                }
            }
            AiCreatorSubStudio.BEAT_SYNC -> {
                val beat = _beatSyncAnalysis.value
                AiCreatorProjectBuilder.buildAutomaticProject(_automaticConfig.value, beat)
            }
            AiCreatorSubStudio.SHORT_VIDEO_MAKER -> {
                val selected = _shortCandidates.value.firstOrNull { it.id == _selectedShortId.value }
                    ?: _shortCandidates.value.firstOrNull()
                if (selected != null) {
                    ShortVideoReframeAndBatchExporter.buildSingleShortProject(selected, _automaticConfig.value.musicAsset)
                } else {
                    MultiTrackTimelinePlanner.createDefaultProject("فيديوهات قصيرة 9:16")
                        .copy(canvasWidth = 1080, canvasHeight = 1920)
                }
            }
            AiCreatorSubStudio.DOCUMENTARY_MAKER -> AiCreatorProjectBuilder.buildDocumentaryProject(_documentaryConfig.value)
            AiCreatorSubStudio.AD_CREATOR -> AiCreatorProjectBuilder.buildAdProject(_adConfig.value)
            AiCreatorSubStudio.PRESENTATION_STUDIO -> AiCreatorProjectBuilder.buildPresentationProject(appContext, _presentationConfig.value)
            AiCreatorSubStudio.THUMBNAIL_STUDIO -> MultiTrackTimelinePlanner.createDefaultProject("استوديو الأغلفة")
        }
    }

    fun seekPreview(ms: Long) {
        val total = _previewProject.value.totalDurationMs.coerceAtLeast(1000L)
        _playheadMs.value = ms.coerceIn(0L, total)
        renderPreviewFrameAtPlayhead()
    }

    fun togglePlayback() {
        if (_activeSubStudio.value == AiCreatorSubStudio.THUMBNAIL_STUDIO) return
        if (_isPlaying.value) {
            _isPlaying.value = false
            playbackJob?.cancel()
            return
        }
        _isPlaying.value = true
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(exceptionHandler) {
            val total = _previewProject.value.totalDurationMs.coerceAtLeast(1000L)
            if (_playheadMs.value >= total - 80L) _playheadMs.value = 0L
            while (isActive && _isPlaying.value) {
                delay(75L)
                val next = _playheadMs.value + 75L
                if (next >= _previewProject.value.totalDurationMs) {
                    _playheadMs.value = 0L
                    _isPlaying.value = false
                    renderPreviewFrameAtPlayhead()
                    break
                } else {
                    _playheadMs.value = next
                    renderPreviewFrameAtPlayhead(fastRes = true)
                }
            }
        }
    }

    fun exportActiveProject() {
        val studio = _activeSubStudio.value
        if (studio == AiCreatorSubStudio.THUMBNAIL_STUDIO) {
            saveThumbnailPng()
            return
        }
        if (studio == AiCreatorSubStudio.AI_DIRECTOR) {
            val plan = _directorPlan.value
            if (plan == null) {
                _events.tryEmit("أنشئ خطة المخرج الذكي أولاً ثم راجعها ووافق عليها.")
                return
            }
            if (!plan.approvedByUser) {
                _events.tryEmit("اضغط على \"اعتماد الخطة\" أولاً لتأكيد موافقتك قبل التصدير.")
                return
            }
        }
        val project = buildCurrentProjectState()
        exportPreparedProject(project, studio.labelAr)
    }

    private fun exportPreparedProject(project: MultiTrackProjectState, label: String) {
        val allClips = project.tracks.flatMap { it.clips }
        if (allClips.isEmpty()) {
            _events.tryEmit("لا توجد وسائط أو شرائح كافية للتصدير في هذا الوضع.")
            return
        }
        launchBusyTask("جاري تصدير الفيديو ($label)...") { onProgress ->
            when (val res = multiTrackExporter.exportProject(project, onProgress)) {
                is AppResult.Error -> _events.tryEmit(res.message)
                is AppResult.Success -> {
                    _lastExportedFile.value = res.data
                    projectManager.createProject(
                        name = project.projectName,
                        type = ProjectType.VIDEO,
                        outputUri = Uri.fromFile(res.data).toString(),
                        notes = "صناعة الفيديو الذكي — $label"
                    )
                    _events.tryEmit("تم التصدير بنجاح: ${res.data.name}")
                }
            }
        }
    }

    fun rebuildActivePreview() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch(exceptionHandler) {
            if (_activeSubStudio.value == AiCreatorSubStudio.THUMBNAIL_STUDIO) {
                val cfg = _thumbnailConfig.value
                val bmp = withContext(Dispatchers.IO) {
                    val (bg, lg) = loadThumbnailBackdropAndLogo(cfg, sampleSize = 2)
                    val out = AiCreatorProjectBuilder.renderThumbnailStudioBitmap(bg, lg, cfg)
                    bg?.recycle()
                    lg?.recycle()
                    out
                }
                _previewBitmap.value = bmp
                return@launch
            }
            val built = withContext(Dispatchers.Default) { buildCurrentProjectState() }
            _previewProject.value = built
            val total = built.totalDurationMs.coerceAtLeast(1000L)
            if (_playheadMs.value > total) _playheadMs.value = 0L
            renderPreviewFrameAtPlayhead()
        }
    }

    private fun renderPreviewFrameAtPlayhead(fastRes: Boolean = false) {
        viewModelScope.launch(exceptionHandler) {
            val snap = _previewProject.value
            val tMs = _playheadMs.value
            val isPortrait = snap.canvasHeight > snap.canvasWidth
            val outW = if (fastRes) (if (isPortrait) 270 else 480) else (if (isPortrait) 360 else 640)
            val outH = if (fastRes) (if (isPortrait) 480 else 270) else (if (isPortrait) 640 else 360)
            val bmp = withContext(Dispatchers.Default) {
                MultiTrackFrameCompositor.renderFrameAt(
                    project = snap,
                    playheadMs = tMs,
                    outWidth = outW,
                    outHeight = outH,
                    includeMainTrackMedia = true,
                    applyColorMaster = true
                ) { clip, localMs -> sampleClipBitmap(clip, localMs) }
            }
            _previewBitmap.value = bmp
        }
    }

    private fun loadSelectedShortFocusFrame() {
        val candidate = _shortCandidates.value.firstOrNull { it.id == _selectedShortId.value } ?: return
        viewModelScope.launch(exceptionHandler) {
            val bmp = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, Uri.parse(candidate.sourceUri))
                    val ts = (candidate.startMs + candidate.endMs) / 2L
                    retriever.getFrameAtTime(ts * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } catch (_: Throwable) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
            _shortFocusBitmap.value = bmp
        }
    }

    private fun loadThumbnailBackdropAndLogo(cfg: ThumbnailStudioConfig, sampleSize: Int): Pair<Bitmap?, Bitmap?> {
        val bg: Bitmap? = when {
            !cfg.selectedImageUri.isNullOrBlank() -> decodeSampledImage(Uri.parse(cfg.selectedImageUri), sampleSize)
            !cfg.sourceVideoUri.isNullOrBlank() -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(appContext, Uri.parse(cfg.sourceVideoUri))
                    r.getFrameAtTime(cfg.selectedTimestampMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } catch (_: Throwable) {
                    null
                } finally {
                    runCatching { r.release() }
                }
            }
            else -> null
        }
        val lg = cfg.logoUri?.let { decodeSampledImage(Uri.parse(it), 2) }
        return bg to lg
    }

    private fun decodeSampledImage(uri: Uri, sampleSize: Int): Bitmap? = runCatching {
        appContext.contentResolver.openInputStream(uri)?.use { stream ->
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize.coerceAtLeast(1) }
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull()

    private fun sampleClipBitmap(clip: MultiTrackClip, localMs: Long): Bitmap? {
        val uriStr = clip.mediaUri ?: return null
        if (clip.isImage) {
            return frameCache.getOrPut("img_$uriStr") {
                decodeSampledImage(Uri.parse(uriStr), 2) ?: return null
            }
        }
        val bucketMs = ((clip.trimStartMs + localMs) / 300L) * 300L
        val key = "${uriStr}_$bucketMs"
        return frameCache.getOrPut(key) {
            val retriever = retrieverCache.getOrPut(uriStr) {
                MediaMetadataRetriever().apply { runCatching { setDataSource(appContext, Uri.parse(uriStr)) } }
            }
            runCatching {
                retriever.getFrameAtTime(bucketMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull() ?: return null
        }
    }

    private suspend fun inspectToCreatorMedia(uri: Uri): CreatorMediaAsset {
        val mime = appContext.contentResolver.getType(uri).orEmpty()
        val uriLower = uri.toString().lowercase()
        val isImage = mime.startsWith("image/") ||
            listOf(".jpg", ".jpeg", ".png", ".webp").any { uriLower.endsWith(it) }
        val name = resolveDisplayName(uri)
        return if (isImage) {
            CreatorMediaAsset(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                title = name,
                isImage = true,
                sourceDurationMs = 3500L,
                assignedDurationMs = 3500L
            )
        } else {
            val rep = (mediaInspector.inspectMedia(uri) as? AppResult.Success)?.data
            val dur = (rep?.durationMs ?: 5000L).coerceAtLeast(1500L)
            CreatorMediaAsset(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                title = name,
                isImage = false,
                sourceDurationMs = dur,
                assignedDurationMs = min(dur, 4000L),
                width = rep?.width ?: 0,
                height = rep?.height ?: 0
            )
        }
    }

    private suspend fun inspectToCreatorAudio(uri: Uri): CreatorAudioAsset {
        val title = resolveDisplayName(uri)
        val rep = (mediaInspector.inspectMedia(uri) as? AppResult.Success)?.data
        return CreatorAudioAsset(
            uri = uri.toString(),
            title = title,
            durationMs = rep?.durationMs ?: 0L
        )
    }

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return File(uri.path.orEmpty()).nameWithoutExtension.ifBlank { "ملف" }
        }
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx) ?: "وسائط"
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "وسائط" } ?: "وسائط"
    }

    private fun launchBusyTask(
        initialLabel: String,
        block: suspend (onProgress: (Float) -> Unit) -> Unit
    ) {
        activeJob?.cancel()
        _isBusy.value = true
        _progressLabel.value = initialLabel
        _exportProgress.value = 0f
        activeJob = viewModelScope.launch(exceptionHandler) {
            try {
                block { p -> _exportProgress.value = p.coerceIn(0f, 1f) }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isBusy.value = false
                _progressLabel.value = ""
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeJob?.cancel()
        playbackJob?.cancel()
        previewJob?.cancel()
        voiceoverRecorder.release()
        retrieverCache.values.forEach { runCatching { it.release() } }
        retrieverCache.clear()
        frameCache.values.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
        frameCache.clear()
    }
}
