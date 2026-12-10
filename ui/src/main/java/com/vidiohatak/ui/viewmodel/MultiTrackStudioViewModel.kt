package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.CompositingLayoutPreset
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.HdrDeviceStatus
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MotionGraphicTemplate
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.SavedMultiTrackProjectSummary
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoScopesSnapshot
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.HdrCapabilitiesInspector
import com.vidiohatak.videoeditor.MotionGraphicEvaluator
import com.vidiohatak.videoeditor.MultiTrackFrameCompositor
import com.vidiohatak.videoeditor.MultiTrackProjectStore
import com.vidiohatak.videoeditor.MultiTrackTimelinePlanner
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.TimelineAudioWaveformDecoder
import com.vidiohatak.videoeditor.TimelineHistoryStack
import com.vidiohatak.videoeditor.VideoScopesAnalyzer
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
import java.util.UUID
import kotlin.math.roundToInt

class MultiTrackStudioViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager,
    private val exporter: MultiTrackVideoExporter
) : ViewModel() {

    private val history = TimelineHistoryStack()
    private val projectStore = MultiTrackProjectStore(storageManager)

    private var activeJob: Job? = null
    private var autosaveJob: Job? = null
    private var playbackJob: Job? = null
    private var previewJob: Job? = null

    private val frameCache = LinkedHashMap<String, Bitmap>(24, 0.75f, true)
    private val retrieverCache = mutableMapOf<String, MediaMetadataRetriever>()

    private val _project = MutableStateFlow(history.currentState)
    val project: StateFlow<MultiTrackProjectState> = _project.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<String?>("track_main_video")
    val selectedTrackId: StateFlow<String?> = _selectedTrackId.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _timelinePxPerSec = MutableStateFlow(56f)
    val timelinePxPerSec: StateFlow<Float> = _timelinePxPerSec.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _scopesSnapshot = MutableStateFlow(VideoScopesSnapshot())
    val scopesSnapshot: StateFlow<VideoScopesSnapshot> = _scopesSnapshot.asStateFlow()

    private val _hdrStatus = MutableStateFlow(HdrDeviceStatus())
    val hdrStatus: StateFlow<HdrDeviceStatus> = _hdrStatus.asStateFlow()

    private val _savedProjects = MutableStateFlow<List<SavedMultiTrackProjectSummary>>(emptyList())
    val savedProjects: StateFlow<List<SavedMultiTrackProjectSummary>> = _savedProjects.asStateFlow()

    private val _autosaveLabel = MutableStateFlow("جاهز")
    val autosaveLabel: StateFlow<String> = _autosaveLabel.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportProgress = MutableStateFlow(0f)
    val exportProgress: StateFlow<Float> = _exportProgress.asStateFlow()

    private val _lastExportedFile = MutableStateFlow<File?>(null)
    val lastExportedFile: StateFlow<File?> = _lastExportedFile.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val motionLibrary: List<MotionGraphicTemplate> = MotionGraphicEvaluator.libraryTemplates()

    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        _isExporting.value = false
        _isPlaying.value = false
        _events.tryEmit("حدث خطأ أثناء المعالجة: ${t.localizedMessage ?: "تعذر إكمال العملية"}")
    }

    init {
        viewModelScope.launch(exceptionHandler) {
            val (autosaved, list, hdr) = withContext(Dispatchers.IO) {
                val auto = projectStore.loadAutosaveIfExists()
                val saved = projectStore.listSavedProjects()
                val devHdr = HdrCapabilitiesInspector.inspect(appContext, null)
                Triple(auto, saved, devHdr)
            }
            _savedProjects.value = list
            _hdrStatus.value = hdr
            if (autosaved != null && autosaved.tracks.any { it.clips.isNotEmpty() }) {
                history.reset(autosaved)
                _project.value = autosaved
                _selectedClipId.value = autosaved.tracks.flatMap { it.clips }.firstOrNull()?.id
                _autosaveLabel.value = "تمت استعادة آخر مسودة تلقائياً"
                syncUndoRedo()
            }
            refreshPreviewAndScopes()
        }
    }

    fun loadInitialMediaIfNeeded(uriStr: String?) {
        if (uriStr.isNullOrBlank()) return
        val existing = _project.value.tracks.flatMap { it.clips }.any { it.mediaUri == uriStr }
        if (!existing) {
            addMediaToTrack(Uri.parse(uriStr), TimelineTrackKind.MAIN_VIDEO)
        }
    }

    fun setTimelineZoom(pxPerSec: Float) {
        _timelinePxPerSec.value = pxPerSec.coerceIn(18f, 220f)
    }

    fun selectTrack(trackId: String) {
        _selectedTrackId.value = trackId
    }

    fun selectClip(clipId: String?) {
        _selectedClipId.value = clipId
        if (clipId != null) {
            val owner = _project.value.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } }
            if (owner != null) _selectedTrackId.value = owner.id
        }
    }

    fun seekPlayhead(ms: Long) {
        val clamped = ms.coerceIn(0L, _project.value.totalDurationMs.coerceAtLeast(1000L))
        _playheadMs.value = clamped
        refreshPreviewAndScopes()
    }

    fun togglePlayback() {
        if (_isPlaying.value) {
            _isPlaying.value = false
            playbackJob?.cancel()
            return
        }
        _isPlaying.value = true
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(exceptionHandler) {
            val total = _project.value.totalDurationMs.coerceAtLeast(1000L)
            if (_playheadMs.value >= total - 50L) _playheadMs.value = 0L
            while (isActive && _isPlaying.value) {
                delay(66L) // ~15fps live software compositing preview on mobile
                val next = _playheadMs.value + 66L
                if (next >= _project.value.totalDurationMs) {
                    _playheadMs.value = 0L
                    _isPlaying.value = false
                    refreshPreviewAndScopes()
                    break
                } else {
                    _playheadMs.value = next
                    refreshPreviewOnly()
                }
            }
        }
    }

    fun createNewProject(name: String) {
        _isPlaying.value = false
        playbackJob?.cancel()
        val fresh = MultiTrackTimelinePlanner.createDefaultProject(name.ifBlank { "مشروع متعدد المسارات" })
        history.reset(fresh)
        _project.value = fresh
        _selectedClipId.value = null
        _playheadMs.value = 0L
        syncUndoRedo()
        scheduleAutosave()
        refreshPreviewAndScopes()
    }

    fun loadExternalProject(externalState: MultiTrackProjectState) {
        _isPlaying.value = false
        playbackJob?.cancel()
        history.reset(externalState)
        _project.value = externalState
        _selectedClipId.value = externalState.tracks.flatMap { it.clips }.firstOrNull()?.id
        _playheadMs.value = 0L
        syncUndoRedo()
        scheduleAutosave()
        refreshPreviewAndScopes()
        _events.tryEmit("تم فتح المشروع في المحرر متعدد المسارات للتعديل التفصيلي.")
    }

    fun renameProject(name: String) {
        if (name.isBlank()) return
        commitChange(_project.value.copy(projectName = name.trim(), updatedAtMs = System.currentTimeMillis()))
    }

    fun undo() {
        history.undo()?.let { restored ->
            _project.value = restored
            syncUndoRedo()
            scheduleAutosave()
            refreshPreviewAndScopes()
        }
    }

    fun redo() {
        history.redo()?.let { restored ->
            _project.value = restored
            syncUndoRedo()
            scheduleAutosave()
            refreshPreviewAndScopes()
        }
    }

    fun addMediaToTrack(uri: Uri, trackKind: TimelineTrackKind) {
        viewModelScope.launch(exceptionHandler) {
            val targetTrack = _project.value.tracks.firstOrNull { it.kind == trackKind }
            if (targetTrack?.isLocked == true) {
                _events.tryEmit("المسار مقفل؛ افتح قفل المسار أولاً.")
                return@launch
            }
            val inspectRes = withContext(Dispatchers.IO) { mediaInspector.inspectMedia(uri) }
            val report = (inspectRes as? AppResult.Success)?.data
            val crMime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
            val isImage = crMime?.startsWith("image/") == true || trackKind == TimelineTrackKind.IMAGES
            val isAudioOnly = trackKind in listOf(
                TimelineTrackKind.ORIGINAL_AUDIO,
                TimelineTrackKind.MUSIC,
                TimelineTrackKind.VOICEOVER
            ) || crMime?.startsWith("audio/") == true || (report?.videoMime == null && report?.audioMime != null)

            val durMs = when {
                isImage -> 4000L
                (report?.durationMs ?: 0L) > 300L -> report!!.durationMs
                else -> 5000L
            }
            val peaks = if (!isImage && (isAudioOnly || (report?.durationMs ?: 0L) > 0L)) {
                TimelineAudioWaveformDecoder.extractPeaks(appContext, uri, 56)
            } else emptyList()

            val hdr = if (!isImage && !isAudioOnly) {
                withContext(Dispatchers.IO) { HdrCapabilitiesInspector.inspect(appContext, uri) }
            } else null

            if (hdr != null && hdr.sourceHasHdr) {
                _hdrStatus.value = hdr
            }

            val clip = MultiTrackClip(
                id = UUID.randomUUID().toString(),
                trackId = targetTrack?.id ?: "track_main_video",
                title = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: trackKind.labelAr,
                mediaUri = uri.toString(),
                isImage = isImage,
                startTimeMs = 0L,
                durationMs = durMs,
                sourceDurationMs = durMs,
                trimStartMs = 0L,
                trimEndMs = durMs,
                hasAudio = !isImage && (isAudioOnly || trackKind == TimelineTrackKind.MAIN_VIDEO || trackKind == TimelineTrackKind.OVERLAY_VIDEO),
                width = report?.width ?: 0,
                height = report?.height ?: 0,
                isHdr = hdr?.sourceHasHdr == true,
                waveformPeaks = peaks,
                compositing = if (trackKind == TimelineTrackKind.LOGOS_AND_EFFECTS) {
                    ClipCompositingConfig(posX = 0.85f, posY = 0.14f, scale = 0.25f)
                } else ClipCompositingConfig()
            )
            commitChange(MultiTrackTimelinePlanner.addClipToTrack(_project.value, trackKind, clip))
            _selectedClipId.value = clip.id
            _selectedTrackId.value = clip.trackId
            _events.tryEmit("تمت إضافة ${clip.title} إلى ${trackKind.labelAr}")
        }
    }

    fun addTextOrSubtitleClip(
        text: String,
        isSubtitle: Boolean,
        shapeKind: CompositingShapeKind = CompositingShapeKind.NONE
    ) {
        val kind = if (isSubtitle) TimelineTrackKind.SUBTITLES else TimelineTrackKind.TEXTS
        val clean = text.trim().ifBlank { if (isSubtitle) "نص الترجمة العربية" else "عنوان جديد" }
        val clip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_${kind.name.lowercase()}",
            title = clean.take(20),
            isImage = false,
            startTimeMs = _playheadMs.value,
            durationMs = 4000L,
            sourceDurationMs = 15_000L,
            textContent = clean,
            compositing = ClipCompositingConfig(
                posX = 0.5f,
                posY = if (isSubtitle) 0.86f else 0.5f,
                shapeKind = shapeKind,
                fontSizeSp = if (isSubtitle) 26f else 36f
            )
        )
        commitChange(MultiTrackTimelinePlanner.addClipToTrack(_project.value, kind, clip))
        _selectedClipId.value = clip.id
        _selectedTrackId.value = clip.trackId
    }

    fun addMotionGraphicFromTemplate(template: MotionGraphicTemplate, customText: String? = null) {
        val kind = if (template.shapeKind == CompositingShapeKind.FRAME_BORDER ||
            template.shapeKind == CompositingShapeKind.ARROW_RIGHT ||
            template.shapeKind == CompositingShapeKind.POINTER_RING
        ) TimelineTrackKind.LOGOS_AND_EFFECTS else TimelineTrackKind.TEXTS

        val clip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_${kind.name.lowercase()}",
            title = template.nameAr,
            startTimeMs = _playheadMs.value,
            durationMs = template.recommendedDurationMs,
            sourceDurationMs = 30_000L,
            textContent = customText?.takeIf { it.isNotBlank() } ?: template.defaultText,
            motionGraphic = MotionGraphicConfig(
                templateId = template.id,
                category = template.category,
                enterStyle = template.enterStyle,
                exitStyle = template.exitStyle,
                animDurationMs = 600L,
                pulseLoopIntensity = if (template.category == com.vidiohatak.domain.MotionGraphicCategory.ANIMATED_STICKERS ||
                    template.category == com.vidiohatak.domain.MotionGraphicCategory.POINTERS
                ) 0.8f else 0f
            ),
            compositing = ClipCompositingConfig(
                posX = 0.5f,
                posY = if (template.category == com.vidiohatak.domain.MotionGraphicCategory.LOWER_THIRD) 0.82f else 0.5f,
                shapeKind = template.shapeKind,
                shapeColorArgb = template.accentColorArgb,
                backgroundColorArgb = template.backgroundColorArgb,
                fontSizeSp = 30f
            )
        )
        commitChange(MultiTrackTimelinePlanner.addClipToTrack(_project.value, kind, clip))
        _selectedClipId.value = clip.id
        _selectedTrackId.value = clip.trackId
        _events.tryEmit("تم إدراج ${template.nameAr} في الخط الزمني")
    }

    fun moveClip(clipId: String, newStartMs: Long) {
        commitChange(
            MultiTrackTimelinePlanner.moveClip(
                state = _project.value,
                clipId = clipId,
                newStartMs = newStartMs,
                playheadMs = _playheadMs.value
            )
        )
    }

    fun splitSelectedClip() {
        val clipId = _selectedClipId.value ?: return
        val next = MultiTrackTimelinePlanner.splitClipAtPlayhead(_project.value, clipId, _playheadMs.value)
        if (next == _project.value) {
            _events.tryEmit("حرّك مؤشر التشغيل داخل المقطع (بعيداً عن الحواف) لتقسيمه.")
            return
        }
        commitChange(next)
    }

    fun trimSelectedClip(startDeltaMs: Long, newDurationMs: Long) {
        val clipId = _selectedClipId.value ?: return
        commitChange(MultiTrackTimelinePlanner.trimClip(_project.value, clipId, startDeltaMs, newDurationMs))
    }

    fun deleteSelectedClip() {
        val clipId = _selectedClipId.value ?: return
        commitChange(MultiTrackTimelinePlanner.deleteClip(_project.value, clipId))
        _selectedClipId.value = null
    }

    fun updateSelectedClip(transform: (MultiTrackClip) -> MultiTrackClip) {
        val clipId = _selectedClipId.value ?: return
        commitChange(MultiTrackTimelinePlanner.updateClip(_project.value, clipId, transform))
    }

    fun addOrUpdateKeyframe(property: KeyframeProperty, value: Float, easing: EasingCurveType) {
        val clipId = _selectedClipId.value ?: return
        val clip = _project.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return
        val localMs = (_playheadMs.value - clip.startTimeMs).coerceIn(0L, clip.durationMs)
        val filtered = clip.keyframes.filterNot { it.property == property && kotlin.math.abs(it.localTimeMs - localMs) < 120L }
        val nextKf = ClipKeyframe(
            id = UUID.randomUUID().toString(),
            property = property,
            localTimeMs = localMs,
            value = value.coerceIn(property.minValue, property.maxValue),
            easing = easing
        )
        updateSelectedClip { it.copy(keyframes = (filtered + nextKf).sortedBy { k -> k.localTimeMs }) }
    }

    fun removeKeyframe(kfId: String) {
        updateSelectedClip { c -> c.copy(keyframes = c.keyframes.filterNot { it.id == kfId }) }
    }

    fun reorderTrack(trackId: String, moveUp: Boolean) {
        commitChange(MultiTrackTimelinePlanner.reorderTrack(_project.value, trackId, moveUp))
    }

    fun toggleTrackLock(trackId: String) {
        commitChange(
            _project.value.copy(
                tracks = _project.value.tracks.map { if (it.id == trackId) it.copy(isLocked = !it.isLocked) else it }
            )
        )
    }

    fun toggleTrackVisibility(trackId: String) {
        commitChange(
            _project.value.copy(
                tracks = _project.value.tracks.map { if (it.id == trackId) it.copy(isVisible = !it.isVisible) else it }
            )
        )
    }

    fun toggleTrackMute(trackId: String) {
        commitChange(
            _project.value.copy(
                tracks = _project.value.tracks.map { if (it.id == trackId) it.copy(isMuted = !it.isMuted) else it }
            )
        )
    }

    fun setTrackVolume(trackId: String, volume: Float) {
        commitChange(
            _project.value.copy(
                tracks = _project.value.tracks.map { if (it.id == trackId) it.copy(volume = volume.coerceIn(0f, 2f)) else it }
            )
        )
    }

    fun applyLayoutPreset(preset: CompositingLayoutPreset) {
        commitChange(MultiTrackTimelinePlanner.applyLayoutPreset(_project.value, preset))
    }

    fun updateColorMaster(transform: (ColorMasterConfig) -> ColorMasterConfig) {
        commitChange(_project.value.copy(colorMaster = transform(_project.value.colorMaster)))
    }

    fun resetColorMaster() {
        commitChange(_project.value.copy(colorMaster = ColorMasterConfig()))
    }

    fun saveProjectExplicitly() {
        viewModelScope.launch(exceptionHandler) {
            val savedFile = withContext(Dispatchers.IO) {
                projectStore.saveProject(_project.value, isAutosave = false)
            }
            projectStore.saveProject(_project.value, isAutosave = true)
            projectManager.createProject(
                name = _project.value.projectName,
                type = ProjectType.VIDEO,
                sourceUri = savedFile.absolutePath,
                outputUri = null,
                notes = "مشروع متعدد المسارات (${_project.value.tracks.sumOf { it.clips.size }} مقاطع)"
            )
            _savedProjects.value = withContext(Dispatchers.IO) { projectStore.listSavedProjects() }
            _autosaveLabel.value = "تم حفظ المشروع: ${savedFile.name}"
            _events.tryEmit("تم حفظ المشروع بنجاح ويمكنك استعادته في أي وقت.")
        }
    }

    fun restoreSavedProject(summary: SavedMultiTrackProjectSummary) {
        viewModelScope.launch(exceptionHandler) {
            val loaded = withContext(Dispatchers.IO) { projectStore.loadProjectFromFile(summary.filePath) }
            if (loaded == null) {
                _events.tryEmit("تعذر قراءة ملف المشروع.")
                return@launch
            }
            history.reset(loaded)
            _project.value = loaded
            _selectedClipId.value = loaded.tracks.flatMap { it.clips }.firstOrNull()?.id
            _playheadMs.value = 0L
            syncUndoRedo()
            refreshPreviewAndScopes()
            _events.tryEmit("تمت استعادة مشروع: ${loaded.projectName}")
        }
    }

    fun exportProjectVideo() {
        if (_isExporting.value) return
        _isPlaying.value = false
        playbackJob?.cancel()
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isExporting.value = true
            _exportProgress.value = 0f
            try {
                when (val res = exporter.exportProject(_project.value) { _exportProgress.value = it }) {
                    is AppResult.Success -> {
                        _lastExportedFile.value = res.data
                        projectManager.createProject(
                            name = "تصدير متعدد المسارات: ${_project.value.projectName}",
                            type = ProjectType.VIDEO,
                            sourceUri = null,
                            outputUri = Uri.fromFile(res.data).toString(),
                            notes = "تصدير ${res.data.name} (${_project.value.canvasWidth}×${_project.value.canvasHeight})"
                        )
                        _events.tryEmit("اكتمل تصدير الفيديو النهائي: ${res.data.name}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isExporting.value = false
                _exportProgress.value = 0f
            }
        }
    }

    fun cancelExport() {
        activeJob?.cancel()
        _isExporting.value = false
        _exportProgress.value = 0f
    }

    private fun commitChange(next: MultiTrackProjectState) {
        val committed = history.commit(next)
        _project.value = committed
        syncUndoRedo()
        scheduleAutosave()
        refreshPreviewAndScopes()
    }

    private fun syncUndoRedo() {
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
    }

    private fun scheduleAutosave() {
        _autosaveLabel.value = "جاري الحفظ التلقائي..."
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(1000L)
            runCatching { projectStore.saveProject(_project.value, isAutosave = true) }
            _autosaveLabel.value = "محفوظ تلقائياً"
        }
    }

    private fun refreshPreviewAndScopes() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch(exceptionHandler) {
            val snap = _project.value
            val tMs = _playheadMs.value
            val (bmp, scopes) = withContext(Dispatchers.Default) {
                val frame = MultiTrackFrameCompositor.renderFrameAt(
                    project = snap,
                    playheadMs = tMs,
                    outWidth = 640,
                    outHeight = 360,
                    includeMainTrackMedia = true,
                    applyColorMaster = true
                ) { clip, localMs -> sampleClipBitmap(clip, localMs) }
                val sc = VideoScopesAnalyzer.analyzeBitmap(frame)
                frame to sc
            }
            _previewBitmap.value = bmp
            _scopesSnapshot.value = scopes
        }
    }

    private fun refreshPreviewOnly() {
        if (previewJob?.isActive == true) return
        previewJob = viewModelScope.launch(exceptionHandler) {
            val snap = _project.value
            val tMs = _playheadMs.value
            val bmp = withContext(Dispatchers.Default) {
                MultiTrackFrameCompositor.renderFrameAt(
                    project = snap,
                    playheadMs = tMs,
                    outWidth = 480,
                    outHeight = 270,
                    includeMainTrackMedia = true,
                    applyColorMaster = true
                ) { clip, localMs -> sampleClipBitmap(clip, localMs) }
            }
            _previewBitmap.value = bmp
        }
    }

    private fun sampleClipBitmap(clip: MultiTrackClip, localMs: Long): Bitmap? {
        val uriStr = clip.mediaUri ?: return null
        if (clip.isImage) {
            return frameCache.getOrPut("img_$uriStr") {
                runCatching {
                    appContext.contentResolver.openInputStream(Uri.parse(uriStr))?.use { s ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        BitmapFactory.decodeStream(s, null, opts)
                    }
                }.getOrNull() ?: return null
            }
        }
        val bucketMs = ((clip.trimStartMs + localMs) / 250L) * 250L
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

    override fun onCleared() {
        super.onCleared()
        playbackJob?.cancel()
        activeJob?.cancel()
        retrieverCache.values.forEach { runCatching { it.release() } }
        retrieverCache.clear()
        frameCache.values.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
        frameCache.clear()
    }
}
