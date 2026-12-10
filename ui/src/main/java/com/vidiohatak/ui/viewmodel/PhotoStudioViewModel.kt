package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import com.vidiohatak.ai.VidiohatakAiService
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.KenBurnsConfig
import com.vidiohatak.domain.KenBurnsEffectType
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PhotoBackgroundMode
import com.vidiohatak.domain.PhotoCollageLayout
import com.vidiohatak.domain.PhotoFrameStyle
import com.vidiohatak.domain.PhotoHealStroke
import com.vidiohatak.domain.PhotoSlideItem
import com.vidiohatak.domain.PhotoStickerItem
import com.vidiohatak.domain.PhotoStickerKind
import com.vidiohatak.domain.PhotoStudioEditConfig
import com.vidiohatak.domain.PhotoTransitionType
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.SlideshowProjectState
import com.vidiohatak.domain.SlideshowResolution
import com.vidiohatak.domain.SlideshowTemplate
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.VideoAspectPreset
import com.vidiohatak.domain.VoiceoverPurpose
import com.vidiohatak.domain.VoiceoverTrackItem
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.photostudio.DeviceCapabilityInspector
import com.vidiohatak.photostudio.PhotoCollageAndCoverEngine
import com.vidiohatak.photostudio.PhotoProcessor
import com.vidiohatak.photostudio.PhotoToVideoEngine
import com.vidiohatak.photostudio.ResolutionSupportInfo
import com.vidiohatak.photostudio.SlideshowSyncMath
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.VoiceoverRecorder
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

data class PhotoEditorUiState(
    val sourceUri: String? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val config: PhotoStudioEditConfig = PhotoStudioEditConfig(),
    val canUndo: Boolean = false,
    val isRenderingPreview: Boolean = false,
    val isExporting: Boolean = false,
    val isRunningAi: Boolean = false,
    val lastExportedFile: File? = null
)

@OptIn(UnstableApi::class)
class PhotoStudioViewModel(
    private val appContext: Context,
    private val photoProcessor: PhotoProcessor,
    private val photoToVideoEngine: PhotoToVideoEngine,
    private val storageManager: StorageWorkspaceManager,
    private val projectManager: ProjectManager,
    private val mediaInspector: MediaInspector,
    private val aiService: VidiohatakAiService,
    private val voiceoverRecorder: VoiceoverRecorder
) : ViewModel() {

    // ---- Photo Editor State ----
    private val photoUndoStack = ArrayDeque<PhotoStudioEditConfig>()
    private var sourcePreviewBitmap: Bitmap? = null
    private var customBgPreviewBitmap: Bitmap? = null
    private var logoPreviewBitmap: Bitmap? = null
    private var loadedPhotoUri: String? = null

    private val _photoState = MutableStateFlow(PhotoEditorUiState())
    val photoState: StateFlow<PhotoEditorUiState> = _photoState.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _collagePreview = MutableStateFlow<Bitmap?>(null)
    val collagePreview: StateFlow<Bitmap?> = _collagePreview.asStateFlow()

    private val _coverPreview = MutableStateFlow<Bitmap?>(null)
    val coverPreview: StateFlow<Bitmap?> = _coverPreview.asStateFlow()

    // ---- Photo-to-Video Studio State ----
    private val _slideshow = MutableStateFlow(SlideshowProjectState())
    val slideshow: StateFlow<SlideshowProjectState> = _slideshow.asStateFlow()

    private val _selectedSlideId = MutableStateFlow<String?>(null)
    val selectedSlideId: StateFlow<String?> = _selectedSlideId.asStateFlow()

    private val _supportedResolutions = MutableStateFlow(
        runCatching { DeviceCapabilityInspector.inspectSupportedResolutions(VideoAspectPreset.RATIO_9_16) }
            .getOrDefault(emptyList())
    )
    val supportedResolutions: StateFlow<List<ResolutionSupportInfo>> = _supportedResolutions.asStateFlow()

    private val _previewRevision = MutableStateFlow(0)
    val previewRevision: StateFlow<Int> = _previewRevision.asStateFlow()

    private val _exportState = MutableStateFlow(StudioExportState())
    val exportState: StateFlow<StudioExportState> = _exportState.asStateFlow()

    private val _isRecordingVoiceover = MutableStateFlow(false)
    val isRecordingVoiceover: StateFlow<Boolean> = _isRecordingVoiceover.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var previewRenderJob: Job? = null
    private var slideshowExportJob: Job? = null
    private var loadedInitialSlidesUri: String? = null

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _photoState.value = _photoState.value.copy(
            isRenderingPreview = false,
            isExporting = false,
            isRunningAi = false
        )
        _exportState.value = StudioExportState()
        _events.tryEmit("حدث خطأ أثناء العملية: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
    }

    private fun launchSafely(block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(exceptionHandler) {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit("تعذر إتمام العملية: ${t.localizedMessage ?: t.javaClass.simpleName}")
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

    // ==================== PHOTO EDITOR OPERATIONS ====================

    fun loadPhotoUri(uriStr: String?, forceReload: Boolean = false) {
        if (uriStr.isNullOrBlank()) return
        if (!forceReload && uriStr == loadedPhotoUri && sourcePreviewBitmap != null) return
        loadedPhotoUri = uriStr
        launchSafely {
            val uri = Uri.parse(uriStr)
            takeReadPermission(uri)
            val bmp = photoProcessor.loadPreviewBitmap(uri, maxDim = 1080)
            if (bmp == null) {
                _events.tryEmit("تعذر قراءة الصورة المختارة.")
                return@launchSafely
            }
            sourcePreviewBitmap = bmp
            photoUndoStack.clear()
            _photoState.value = PhotoEditorUiState(
                sourceUri = uriStr,
                sourceWidth = bmp.width,
                sourceHeight = bmp.height,
                config = PhotoStudioEditConfig()
            )
            renderPhotoPreview()
        }
    }

    fun updatePhotoConfig(recordUndo: Boolean = true, transform: (PhotoStudioEditConfig) -> PhotoStudioEditConfig) {
        val current = _photoState.value
        val nextCfg = transform(current.config)
        if (recordUndo && nextCfg != current.config) {
            if (photoUndoStack.size >= 20) photoUndoStack.removeFirst()
            photoUndoStack.addLast(current.config)
        }
        _photoState.value = current.copy(
            config = nextCfg,
            canUndo = photoUndoStack.isNotEmpty()
        )
        renderPhotoPreview()
    }

    fun undoPhotoEdit() {
        val prev = photoUndoStack.removeLastOrNull() ?: return
        _photoState.value = _photoState.value.copy(
            config = prev,
            canUndo = photoUndoStack.isNotEmpty()
        )
        renderPhotoPreview()
    }

    fun setCustomBackgroundUri(uri: Uri) {
        launchSafely {
            takeReadPermission(uri)
            customBgPreviewBitmap = photoProcessor.loadPreviewBitmap(uri, maxDim = 960)
            updatePhotoConfig {
                it.copy(
                    backgroundMode = PhotoBackgroundMode.CUSTOM_IMAGE,
                    backgroundImageUri = uri.toString()
                )
            }
        }
    }

    fun setLogoUri(uri: Uri) {
        launchSafely {
            takeReadPermission(uri)
            logoPreviewBitmap = photoProcessor.loadPreviewBitmap(uri, maxDim = 480)
            updatePhotoConfig { it.copy(logoUri = uri.toString()) }
        }
    }

    fun addHealStroke(normX: Float, normY: Float) {
        updatePhotoConfig {
            it.copy(healStrokes = it.healStrokes + PhotoHealStroke(normX.coerceIn(0f, 1f), normY.coerceIn(0f, 1f)))
        }
    }

    fun addSticker(kind: PhotoStickerKind) {
        val item = PhotoStickerItem(
            id = UUID.randomUUID().toString(),
            kind = kind,
            positionX = 0.5f,
            positionY = 0.25f,
            scale = 1.0f
        )
        updatePhotoConfig { it.copy(stickers = it.stickers + item) }
    }

    fun addPhotoTextOverlay(text: String, colorArgb: Long = 0xFFFFFFFFL, fontSizeSp: Float = 30f) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val item = TextOverlayItem(
            id = UUID.randomUUID().toString(),
            text = trimmed,
            fontSizeSp = fontSizeSp,
            textColorArgb = colorArgb,
            backgroundAlpha = 0.45f,
            positionX = 0.5f,
            positionY = 0.78f,
            isRtl = true
        )
        updatePhotoConfig { it.copy(textOverlays = it.textOverlays + item) }
    }

    fun applyAiPhotoEdit(instruction: String) {
        val uriStr = _photoState.value.sourceUri ?: run {
            _events.tryEmit("اختر صورة أولاً.")
            return
        }
        launchSafely {
            _photoState.value = _photoState.value.copy(isRunningAi = true)
            try {
                val inputBmp = withContext(Dispatchers.IO) {
                    photoProcessor.loadPreviewBitmap(Uri.parse(uriStr), maxDim = 1280)
                }
                if (inputBmp == null) {
                    _events.tryEmit("تعذر تحميل الصورة للمعالجة الذكية.")
                    return@launchSafely
                }
                when (val aiRes = aiService.editImageWithAi(inputBmp, instruction)) {
                    is AppResult.Success -> {
                        val savedRes = photoProcessor.exportBitmapFile(aiRes.data, prefix = "ai_photo_edit", asPng = true)
                        if (savedRes is AppResult.Success) {
                            val fileUri = Uri.fromFile(savedRes.data).toString()
                            loadPhotoUri(fileUri, forceReload = true)
                            _events.tryEmit("تم تنفيذ التعديل بالذكاء الاصطناعي.")
                        } else if (savedRes is AppResult.Error) {
                            _events.tryEmit(savedRes.message)
                        }
                    }
                    is AppResult.Error -> _events.tryEmit(aiRes.message)
                }
            } finally {
                _photoState.value = _photoState.value.copy(isRunningAi = false)
            }
        }
    }

    fun exportCurrentPhoto(projectName: String = "صورة معدّلة") {
        val uriStr = _photoState.value.sourceUri ?: run {
            _events.tryEmit("اختر صورة أولاً.")
            return
        }
        launchSafely {
            _photoState.value = _photoState.value.copy(isExporting = true)
            try {
                val res = photoProcessor.exportStudioPhoto(
                    sourceUri = Uri.parse(uriStr),
                    config = _photoState.value.config,
                    outputPrefix = "photo_studio"
                )
                when (res) {
                    is AppResult.Success -> {
                        projectManager.createProject(
                            name = projectName.ifBlank { "صورة معدّلة" },
                            type = ProjectType.PHOTO,
                            sourceUri = uriStr,
                            outputUri = Uri.fromFile(res.data).toString()
                        )
                        _photoState.value = _photoState.value.copy(lastExportedFile = res.data)
                        _events.tryEmit("تم حفظ الصورة: ${res.data.name}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _photoState.value = _photoState.value.copy(isExporting = false)
            }
        }
    }

    fun renderCollagePreviewAndSave(
        uris: List<Uri>,
        layout: PhotoCollageLayout,
        gapDp: Float,
        cornerRadiusDp: Float,
        bgColorArgb: Int,
        saveToDisk: Boolean
    ) {
        if (uris.isEmpty()) return
        launchSafely {
            _photoState.value = _photoState.value.copy(isExporting = saveToDisk)
            try {
                val outBmp = withContext(Dispatchers.Default) {
                    val decoded = uris.take(layout.maxPhotos).mapNotNull {
                        takeReadPermission(it)
                        photoProcessor.decodeSampledBitmap(it, if (saveToDisk) 1280 else 640)
                    }
                    if (decoded.isEmpty()) null
                    else PhotoCollageAndCoverEngine.renderCollage(
                        photos = decoded,
                        layout = layout,
                        outputSize = if (saveToDisk) 1440 else 720,
                        gapDp = gapDp,
                        cornerRadiusDp = cornerRadiusDp,
                        backgroundColorArgb = bgColorArgb
                    )
                }
                if (outBmp != null) {
                    _collagePreview.value = outBmp
                    if (saveToDisk) {
                        val saved = photoProcessor.exportBitmapFile(outBmp, prefix = "collage", asPng = false)
                        when (saved) {
                            is AppResult.Success -> {
                                projectManager.createProject(
                                    name = "كولاج (${layout.labelAr})",
                                    type = ProjectType.PHOTO,
                                    sourceUri = uris.first().toString(),
                                    outputUri = Uri.fromFile(saved.data).toString()
                                )
                                _photoState.value = _photoState.value.copy(lastExportedFile = saved.data)
                                _events.tryEmit("تم حفظ الكولاج: ${saved.data.name}")
                            }
                            is AppResult.Error -> _events.tryEmit(saved.message)
                        }
                    }
                } else {
                    _events.tryEmit("تعذر قراءة الصور المختارة للكولاج.")
                }
            } finally {
                _photoState.value = _photoState.value.copy(isExporting = false)
            }
        }
    }

    fun renderVideoCoverPreviewAndSave(
        backdropUri: Uri?,
        headline: String,
        badgeText: String,
        aspectMode: PhotoAspectMode,
        accentColorArgb: Int,
        saveToDisk: Boolean
    ) {
        launchSafely {
            _photoState.value = _photoState.value.copy(isExporting = saveToDisk)
            try {
                val coverBmp = withContext(Dispatchers.Default) {
                    val bg = backdropUri?.let {
                        takeReadPermission(it)
                        photoProcessor.decodeSampledBitmap(it, if (saveToDisk) 1440 else 720)
                    }
                    PhotoCollageAndCoverEngine.renderVideoCover(
                        backdrop = bg,
                        headline = headline,
                        badgeText = badgeText,
                        aspectMode = aspectMode,
                        accentColorArgb = accentColorArgb
                    )
                }
                _coverPreview.value = coverBmp
                if (saveToDisk) {
                    val saved = photoProcessor.exportBitmapFile(coverBmp, prefix = "video_cover", asPng = false)
                    when (saved) {
                        is AppResult.Success -> {
                            projectManager.createProject(
                                name = headline.ifBlank { "غلاف فيديو" },
                                type = ProjectType.PHOTO,
                                sourceUri = backdropUri?.toString() ?: "",
                                outputUri = Uri.fromFile(saved.data).toString()
                            )
                            _photoState.value = _photoState.value.copy(lastExportedFile = saved.data)
                            _events.tryEmit("تم حفظ غلاف الفيديو: ${saved.data.name}")
                        }
                        is AppResult.Error -> _events.tryEmit(saved.message)
                    }
                }
            } finally {
                _photoState.value = _photoState.value.copy(isExporting = false)
            }
        }
    }

    private fun renderPhotoPreview() {
        val src = sourcePreviewBitmap ?: return
        if (src.isRecycled) return
        val cfg = _photoState.value.config
        previewRenderJob?.cancel()
        previewRenderJob = launchSafely {
            _photoState.value = _photoState.value.copy(isRenderingPreview = true)
            try {
                val bmp = withContext(Dispatchers.Default) {
                    photoProcessor.applyStudioTransform(
                        source = src,
                        config = cfg,
                        customBgBitmap = customBgPreviewBitmap,
                        logoBitmap = logoPreviewBitmap,
                        isPreview = true
                    )
                }
                _previewBitmap.value = bmp
            } finally {
                _photoState.value = _photoState.value.copy(isRenderingPreview = false)
            }
        }
    }

    // ==================== PHOTO TO VIDEO STUDIO OPERATIONS ====================

    fun loadInitialSlideshowUrisIfNeeded(uris: List<String>) {
        val valid = uris.filter { it.isNotBlank() }
        if (valid.isEmpty()) return
        val key = valid.joinToString("|")
        if (key == loadedInitialSlidesUri) return
        loadedInitialSlidesUri = key
        addSlideshowPhotos(valid.map { Uri.parse(it) })
    }

    fun addSlideshowPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::takeReadPermission)
        val tpl = _slideshow.value.template
        val newSlides = uris.mapIndexed { i, uri ->
            PhotoSlideItem(
                id = UUID.randomUUID().toString(),
                sourceUri = uri.toString(),
                title = "صورة ${_slideshow.value.slides.size + i + 1}",
                durationMs = _slideshow.value.unifiedDurationMs,
                kenBurns = defaultKenBurnsFor(tpl.kenBurnsType),
                transitionToNext = tpl.transitionType
            )
        }
        updateSlideshow { state ->
            state.copy(slides = state.slides + newSlides)
        }
        if (_selectedSlideId.value == null) _selectedSlideId.value = newSlides.first().id
        _events.tryEmit("تمت إضافة ${newSlides.size} صورة إلى عرض الفيديو")
    }

    fun selectSlide(id: String) {
        _selectedSlideId.value = id
    }

    fun reorderSlide(fromIndex: Int, toIndex: Int) {
        val list = _slideshow.value.slides.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        updateSlideshow { it.copy(slides = list) }
    }

    fun duplicateSlide(slideId: String) {
        val list = _slideshow.value.slides.toMutableList()
        val idx = list.indexOfFirst { it.id == slideId }
        if (idx < 0) return
        val copy = list[idx].copy(id = UUID.randomUUID().toString(), title = "${list[idx].title} (نسخة)")
        list.add(idx + 1, copy)
        updateSlideshow { it.copy(slides = list) }
        _selectedSlideId.value = copy.id
    }

    fun deleteSlide(slideId: String) {
        val remaining = _slideshow.value.slides.filterNot { it.id == slideId }
        updateSlideshow { it.copy(slides = remaining) }
        if (_selectedSlideId.value == slideId) {
            _selectedSlideId.value = remaining.firstOrNull()?.id
        }
    }

    fun updateSlide(slideId: String, transform: (PhotoSlideItem) -> PhotoSlideItem) {
        updateSlideshow { state ->
            state.copy(slides = state.slides.map { if (it.id == slideId) transform(it) else it })
        }
    }

    fun updateSlideshow(transform: (SlideshowProjectState) -> SlideshowProjectState) {
        val prev = _slideshow.value
        val next = transform(prev)
        _slideshow.value = next
        if (next.aspectPreset != prev.aspectPreset) {
            _supportedResolutions.value = DeviceCapabilityInspector.inspectSupportedResolutions(next.aspectPreset)
            val supportedSelected = _supportedResolutions.value.firstOrNull { it.resolution == next.resolution }?.supported == true
            if (!supportedSelected) {
                _slideshow.value = next.copy(resolution = SlideshowResolution.RES_1080P)
            }
        }
        _previewRevision.value += 1
    }

    fun applyTemplate(template: SlideshowTemplate) {
        updateSlideshow { state ->
            state.copy(
                template = template,
                useUnifiedDuration = true,
                unifiedDurationMs = template.defaultPhotoDurationMs,
                useUnifiedTransition = true,
                unifiedTransition = template.transitionType,
                slides = state.slides.map {
                    it.copy(
                        durationMs = template.defaultPhotoDurationMs,
                        kenBurns = defaultKenBurnsFor(template.kenBurnsType),
                        transitionToNext = template.transitionType
                    )
                }
            )
        }
        _events.tryEmit("تم تطبيق قالب: ${template.labelAr}")
    }

    fun attachMusic(uri: Uri) {
        launchSafely {
            takeReadPermission(uri)
            val inspected = mediaInspector.inspectMedia(uri)
            val durMs = if (inspected is AppResult.Success && inspected.data.durationMs > 0L) inspected.data.durationMs else 30_000L
            val title = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "موسيقى خلفية"
            updateSlideshow { state ->
                val updatedMusic = state.music.copy(
                    uri = uri.toString(),
                    title = title,
                    sourceDurationMs = durMs,
                    trimStartMs = 0L,
                    trimEndMs = durMs
                )
                val syncedDuration = if (updatedMusic.autoSyncPhotosToAudio && state.slides.isNotEmpty()) {
                    SlideshowSyncMath.computeSyncedPhotoDurationMs(updatedMusic.effectiveDurationMs, state.slides.size)
                } else state.unifiedDurationMs
                state.copy(
                    music = updatedMusic,
                    unifiedDurationMs = syncedDuration
                )
            }
            _events.tryEmit("تمت إضافة الموسيقى: $title")
        }
    }

    fun syncPhotoDurationsToMusic(enabled: Boolean) {
        updateSlideshow { state ->
            val music = state.music.copy(autoSyncPhotosToAudio = enabled)
            if (enabled && state.slides.isNotEmpty() && music.effectiveDurationMs > 0L) {
                val perPhotoMs = SlideshowSyncMath.computeSyncedPhotoDurationMs(music.effectiveDurationMs, state.slides.size)
                state.copy(
                    music = music,
                    useUnifiedDuration = true,
                    unifiedDurationMs = perPhotoMs
                )
            } else {
                state.copy(music = music)
            }
        }
    }

    fun startVoiceoverRecording() {
        when (val res = voiceoverRecorder.startRecording()) {
            is AppResult.Success -> _isRecordingVoiceover.value = true
            is AppResult.Error -> _events.tryEmit(res.message)
        }
    }

    fun stopAndAddVoiceover(purpose: VoiceoverPurpose, startMs: Long) {
        _isRecordingVoiceover.value = false
        when (val res = voiceoverRecorder.stopRecording()) {
            is AppResult.Success -> {
                val file = res.data
                launchSafely {
                    val uri = Uri.fromFile(file)
                    val dur = when (val info = mediaInspector.inspectMedia(uri)) {
                        is AppResult.Success -> info.data.durationMs.coerceAtLeast(1000L)
                        else -> 5000L
                    }
                    val item = VoiceoverTrackItem(
                        id = UUID.randomUUID().toString(),
                        uri = uri.toString(),
                        title = "تعليق (${purpose.labelAr})",
                        purpose = purpose,
                        startMs = startMs.coerceAtLeast(0L),
                        durationMs = dur,
                        volume = 1.0f,
                        duckMusicDuringSpeech = true
                    )
                    updateSlideshow { it.copy(voiceovers = it.voiceovers + item) }
                    _events.tryEmit("تم تسجيل وإضافة التعليق الصوتي (${Formatters.formatDurationMs(dur)})")
                }
            }
            is AppResult.Error -> _events.tryEmit(res.message)
        }
    }

    fun addImportedVoiceover(uri: Uri, purpose: VoiceoverPurpose, startMs: Long) {
        launchSafely {
            takeReadPermission(uri)
            val info = mediaInspector.inspectMedia(uri)
            val dur = if (info is AppResult.Success && info.data.durationMs > 0L) info.data.durationMs else 5000L
            val title = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "تعليق صوتي (${purpose.labelAr})"
            val item = VoiceoverTrackItem(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                title = title,
                purpose = purpose,
                startMs = startMs.coerceAtLeast(0L),
                durationMs = dur,
                volume = 1.0f,
                duckMusicDuringSpeech = true
            )
            updateSlideshow { it.copy(voiceovers = it.voiceovers + item) }
            _events.tryEmit("تمت إضافة التعليق الصوتي: $title")
        }
    }

    fun estimateExportSizeBytes(): Long {
        val state = _slideshow.value
        val hasAudio = !state.music.uri.isNullOrBlank() || state.voiceovers.isNotEmpty()
        return DeviceCapabilityInspector.estimateExportSizeBytes(state.totalDurationMs, state.resolution, hasAudio)
    }

    fun buildSlideshowComposition(): Composition? {
        if (_slideshow.value.slides.isEmpty()) return null
        return runCatching { photoToVideoEngine.buildComposition(_slideshow.value) }.getOrNull()
    }

    fun exportSlideshowMp4() {
        val state = _slideshow.value
        if (state.slides.isEmpty()) {
            _events.tryEmit("أضف صورة واحدة على الأقل قبل التصدير.")
            return
        }
        slideshowExportJob?.cancel()
        slideshowExportJob = launchSafely {
            _exportState.value = StudioExportState(isProcessing = true, label = "جارٍ إنشاء فيديو الصور (${state.resolution.labelAr})...")
            try {
                val res = photoToVideoEngine.exportSlideshow(
                    project = state,
                    outputPrefix = "vidiohatak_slideshow",
                    onProgress = { p -> _exportState.value = _exportState.value.copy(progress = p) }
                )
                when (res) {
                    is AppResult.Success -> {
                        projectManager.createProject(
                            name = state.projectName.ifBlank { "فيديو صور" },
                            type = ProjectType.VIDEO,
                            sourceUri = state.slides.first().sourceUri,
                            outputUri = Uri.fromFile(res.data).toString()
                        )
                        _exportState.value = StudioExportState(lastExportedFiles = listOf(res.data))
                        _events.tryEmit("تم إنشاء وتصدير فيديو الصور: ${res.data.name}")
                    }
                    is AppResult.Error -> {
                        _exportState.value = StudioExportState()
                        _events.tryEmit(res.message)
                    }
                }
            } catch (_: CancellationException) {
                _exportState.value = StudioExportState()
                _events.tryEmit("تم إلغاء تصدير فيديو الصور")
            } catch (t: Throwable) {
                _exportState.value = StudioExportState()
                _events.tryEmit("تعذر تصدير فيديو الصور: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }
    }

    fun cancelSlideshowExport() {
        slideshowExportJob?.cancel()
    }

    override fun onCleared() {
        super.onCleared()
        voiceoverRecorder.release()
    }

    companion object {
        fun defaultKenBurnsFor(type: KenBurnsEffectType): KenBurnsConfig = when (type) {
            KenBurnsEffectType.NONE -> KenBurnsConfig(type, 1f, 0.5f, 0.5f, 1f, 0.5f, 0.5f)
            KenBurnsEffectType.ZOOM_IN -> KenBurnsConfig(type, 1.0f, 0.5f, 0.5f, 1.22f, 0.5f, 0.5f)
            KenBurnsEffectType.ZOOM_OUT -> KenBurnsConfig(type, 1.24f, 0.5f, 0.5f, 1.0f, 0.5f, 0.5f)
            KenBurnsEffectType.PAN_RIGHT -> KenBurnsConfig(type, 1.15f, 0.3f, 0.5f, 1.15f, 0.7f, 0.5f)
            KenBurnsEffectType.PAN_LEFT -> KenBurnsConfig(type, 1.15f, 0.7f, 0.5f, 1.15f, 0.3f, 0.5f)
            KenBurnsEffectType.PAN_UP -> KenBurnsConfig(type, 1.15f, 0.5f, 0.7f, 1.15f, 0.5f, 0.3f)
            KenBurnsEffectType.PAN_DOWN -> KenBurnsConfig(type, 1.15f, 0.5f, 0.3f, 1.15f, 0.5f, 0.7f)
            KenBurnsEffectType.CUSTOM -> KenBurnsConfig(type, 1.0f, 0.45f, 0.45f, 1.25f, 0.55f, 0.55f)
        }
    }
}
