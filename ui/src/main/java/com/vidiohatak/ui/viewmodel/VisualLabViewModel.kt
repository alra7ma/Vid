package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.ai.VidiohatakAiService
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.FrameInterpolationTarget
import com.vidiohatak.domain.InstalledVisionModel
import com.vidiohatak.domain.IsolationBackgroundMode
import com.vidiohatak.domain.LutPreset
import com.vidiohatak.domain.ManualMaskStroke
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.ParsedCubeLut
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PhotoHealStroke
import com.vidiohatak.domain.PhotoStudioEditConfig
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.StabilizationAnalysisResult
import com.vidiohatak.domain.TrackedKeyframe
import com.vidiohatak.domain.VideoEnhancementConfig
import com.vidiohatak.domain.VideoUpscaleTarget
import com.vidiohatak.domain.VisionModelSpec
import com.vidiohatak.domain.VisualIsolationConfig
import com.vidiohatak.domain.VisualIsolationMode
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.photostudio.ImageAiEnhancementEngine
import com.vidiohatak.photostudio.PhotoCollageAndCoverEngine
import com.vidiohatak.photostudio.PhotoProcessor
import com.vidiohatak.photostudio.VisionOnnxModelManager
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.CubeLutParserAndStore
import com.vidiohatak.videoeditor.NormalizedBoundingBox
import com.vidiohatak.videoeditor.VideoEnhancementLabExporter
import com.vidiohatak.videoeditor.VideoMotionAndStabilizationAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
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

enum class VisualLabCanvasTool(val labelAr: String) {
    PREVIEW_ONLY("معاينة فقط"),
    EYEDROPPER_KEY("التقاط لون الكروما"),
    MASK_KEEP("فرشاة القناع (+ إبقاء)"),
    MASK_ERASE("فرشاة القناع (- مسح)"),
    TRACK_BOX("تحديد هدف التتبع"),
    HEAL_OBJECT("إزالة عنصر من الصورة")
}

data class PendingCloudImageAiConsent(
    val instruction: String,
    val titleAr: String
)

class VisualLabViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager,
    private val photoProcessor: PhotoProcessor,
    private val motionAnalyzer: VideoMotionAndStabilizationAnalyzer,
    private val labExporter: VideoEnhancementLabExporter,
    private val visionModelManager: VisionOnnxModelManager,
    private val aiService: VidiohatakAiService
) : ViewModel() {

    private var activeJob: Job? = null
    private var loadedInitialKey: String? = null

    private val _sourceUri = MutableStateFlow<String?>(null)
    val sourceUri: StateFlow<String?> = _sourceUri.asStateFlow()

    private val _sourceIsVideo = MutableStateFlow(true)
    val sourceIsVideo: StateFlow<Boolean> = _sourceIsVideo.asStateFlow()

    private val _sourceTitle = MutableStateFlow("")
    val sourceTitle: StateFlow<String> = _sourceTitle.asStateFlow()

    private val _sourceDurationMs = MutableStateFlow(0L)
    val sourceDurationMs: StateFlow<Long> = _sourceDurationMs.asStateFlow()

    private val _previewTimeMs = MutableStateFlow(0L)
    val previewTimeMs: StateFlow<Long> = _previewTimeMs.asStateFlow()

    private val _sourceBitmap = MutableStateFlow<Bitmap?>(null)
    val sourceBitmap: StateFlow<Bitmap?> = _sourceBitmap.asStateFlow()

    private val _renderedBitmap = MutableStateFlow<Bitmap?>(null)
    val renderedBitmap: StateFlow<Bitmap?> = _renderedBitmap.asStateFlow()

    private val _showOriginalPreview = MutableStateFlow(false)
    val showOriginalPreview: StateFlow<Boolean> = _showOriginalPreview.asStateFlow()

    private val _canvasTool = MutableStateFlow(VisualLabCanvasTool.PREVIEW_ONLY)
    val canvasTool: StateFlow<VisualLabCanvasTool> = _canvasTool.asStateFlow()

    // ---- 1. Video Enhancement & LUTs ----
    private val _enhancementConfig = MutableStateFlow(VideoEnhancementConfig())
    val enhancementConfig: StateFlow<VideoEnhancementConfig> = _enhancementConfig.asStateFlow()

    private val _lutPresets = MutableStateFlow(
        CubeLutParserAndStore.builtInPresets() + CubeLutParserAndStore.listSavedCubePresets(storageManager)
    )
    val lutPresets: StateFlow<List<LutPreset>> = _lutPresets.asStateFlow()

    private val _activeParsedLut = MutableStateFlow<ParsedCubeLut?>(null)

    private val _stabilizationResult = MutableStateFlow<StabilizationAnalysisResult?>(null)
    val stabilizationResult: StateFlow<StabilizationAnalysisResult?> = _stabilizationResult.asStateFlow()

    // ---- 2. AI Visual Isolation & ONNX ----
    private val _isolationConfig = MutableStateFlow(VisualIsolationConfig())
    val isolationConfig: StateFlow<VisualIsolationConfig> = _isolationConfig.asStateFlow()

    val visionCatalog: List<VisionModelSpec> = visionModelManager.getCatalog()

    private val _installedVisionModels = MutableStateFlow<List<InstalledVisionModel>>(emptyList())
    val installedVisionModels: StateFlow<List<InstalledVisionModel>> = _installedVisionModels.asStateFlow()

    private val _selectedVisionModelId = MutableStateFlow<String?>(null)
    val selectedVisionModelId: StateFlow<String?> = _selectedVisionModelId.asStateFlow()

    private var onnxMaskTriple: Triple<FloatArray, Int, Int>? = null
    private var customBgBitmap: Bitmap? = null

    // ---- 3. Smart Motion Tracking & Visual Privacy ----
    private val _seedBox = MutableStateFlow(NormalizedBoundingBox(0.5f, 0.45f, 0.22f, 0.22f, 1.0f))
    val seedBox: StateFlow<NormalizedBoundingBox> = _seedBox.asStateFlow()

    private val _trackPaths = MutableStateFlow<List<MotionTrackPath>>(emptyList())
    val trackPaths: StateFlow<List<MotionTrackPath>> = _trackPaths.asStateFlow()

    private val _selectedTrackId = MutableStateFlow<String?>(null)
    val selectedTrackId: StateFlow<String?> = _selectedTrackId.asStateFlow()

    private val _privacyRegions = MutableStateFlow<List<PrivacyRegionTrack>>(emptyList())
    val privacyRegions: StateFlow<List<PrivacyRegionTrack>> = _privacyRegions.asStateFlow()

    // ---- 4. Image AI & Sticker State ----
    private val _imageHealStrokes = MutableStateFlow<List<PhotoHealStroke>>(emptyList())
    val imageHealStrokes: StateFlow<List<PhotoHealStroke>> = _imageHealStrokes.asStateFlow()

    private val _restoreOldPhoto = MutableStateFlow(false)
    val restoreOldPhoto: StateFlow<Boolean> = _restoreOldPhoto.asStateFlow()

    private val _imageUpscaleFactor = MutableStateFlow(1)
    val imageUpscaleFactor: StateFlow<Int> = _imageUpscaleFactor.asStateFlow()

    private val _pendingCloudConsent = MutableStateFlow<PendingCloudImageAiConsent?>(null)
    val pendingCloudConsent: StateFlow<PendingCloudImageAiConsent?> = _pendingCloudConsent.asStateFlow()

    // ---- Processing & Output ----
    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _statusMessage = MutableStateFlow("اختر فيديو أو صورة لبدء التحسين والعزل والتتبع.")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _lastExportedFile = MutableStateFlow<File?>(null)
    val lastExportedFile: StateFlow<File?> = _lastExportedFile.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _isBusy.value = false
        _progress.value = 0f
        val msg = "تعذر إكمال العملية: ${throwable.localizedMessage ?: "خطأ غير متوقع"}"
        _statusMessage.value = msg
        _events.tryEmit(msg)
    }

    init {
        refreshInstalledVisionModels()
    }

    fun refreshInstalledVisionModels() {
        viewModelScope.launch(exceptionHandler) {
            val scanned = visionModelManager.scanInstalledModels()
            _installedVisionModels.value = scanned
            if (_selectedVisionModelId.value == null) {
                _selectedVisionModelId.value = scanned.firstOrNull { it.isValidOnnx }?.spec?.id
            }
        }
    }

    fun loadInitialMediaIfNeeded(uri: String?, isVideo: Boolean) {
        if (uri.isNullOrBlank()) return
        val key = "$isVideo:$uri"
        if (loadedInitialKey == key) return
        loadedInitialKey = key
        loadSourceMedia(Uri.parse(uri), isVideo)
    }

    fun loadSourceMedia(uri: Uri, isVideo: Boolean) {
        runCatching { appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _sourceUri.value = uri.toString()
            _sourceIsVideo.value = isVideo
            _sourceTitle.value = resolveTitle(uri)
            _stabilizationResult.value = null
            _trackPaths.value = emptyList()
            _privacyRegions.value = emptyList()
            _imageHealStrokes.value = emptyList()
            onnxMaskTriple = null
            _previewTimeMs.value = 0L

            if (isVideo) {
                val report = mediaInspector.inspectMedia(uri)
                val dur = (report as? AppResult.Success)?.data?.durationMs ?: 0L
                _sourceDurationMs.value = dur
                val frame = extractVideoFrame(uri, 0L)
                _sourceBitmap.value = frame
                if (frame != null) {
                    _statusMessage.value = "تم تحميل الفيديو: ${_sourceTitle.value} (${Formatters.formatDuration(dur)})"
                } else {
                    _statusMessage.value = "تعذر استخراج إطار معاينة، يمكنك متابعة المعالجة أو اختيار ملف آخر."
                }
            } else {
                _sourceDurationMs.value = 0L
                val bmp = withContext(Dispatchers.IO) { photoProcessor.loadPreviewBitmap(uri, 1080) }
                _sourceBitmap.value = bmp
                _statusMessage.value = if (bmp != null) {
                    "تم تحميل الصورة (${bmp.width}×${bmp.height})"
                } else {
                    "تعذر قراءة الصورة المحددة."
                }
            }
            _isBusy.value = false
            reRenderPreview()
        }
    }

    fun seekPreviewFrame(timeMs: Long) {
        val uriStr = _sourceUri.value ?: return
        if (!_sourceIsVideo.value) return
        val safeTime = timeMs.coerceIn(0L, _sourceDurationMs.value.coerceAtLeast(0L))
        _previewTimeMs.value = safeTime
        viewModelScope.launch(exceptionHandler) {
            val frame = extractVideoFrame(Uri.parse(uriStr), safeTime)
            if (frame != null) {
                _sourceBitmap.value = frame
                reRenderPreview()
            }
        }
    }

    fun setCanvasTool(tool: VisualLabCanvasTool) {
        _canvasTool.value = tool
    }

    fun toggleShowOriginal() {
        _showOriginalPreview.value = !_showOriginalPreview.value
    }

    fun updateEnhancement(transform: (VideoEnhancementConfig) -> VideoEnhancementConfig) {
        _enhancementConfig.value = transform(_enhancementConfig.value)
        reRenderPreview()
    }

    fun applyLutPreset(preset: LutPreset) {
        viewModelScope.launch(exceptionHandler) {
            val cubePath = preset.cubeFilePath
            if (cubePath != null) {
                val parsed = withContext(Dispatchers.IO) {
                    runCatching {
                        CubeLutParserAndStore.parseCubeText(File(cubePath).readText(), preset.nameAr)
                    }.getOrNull()
                }
                _activeParsedLut.value = parsed
                _enhancementConfig.value = _enhancementConfig.value.copy(
                    activeLutId = preset.id,
                    lutIntensity = 1.0f
                )
                _statusMessage.value = if (parsed != null) "تم تطبيق LUT: ${preset.nameAr}" else "تعذر قراءة ملف LUT."
            } else {
                _activeParsedLut.value = null
                _enhancementConfig.value = _enhancementConfig.value.copy(
                    brightness = preset.brightness,
                    contrast = preset.contrast,
                    saturation = preset.saturation,
                    vibrance = preset.vibrance,
                    whiteBalance = preset.whiteBalance,
                    grading = preset.grading,
                    clarity = preset.clarity,
                    activeLutId = preset.id.takeIf { it != "none" }
                )
                _statusMessage.value = "تم تطبيق نمط الألوان: ${preset.nameAr}"
            }
            reRenderPreview()
        }
    }

    fun importCubeLut(uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            val res = withContext(Dispatchers.IO) {
                CubeLutParserAndStore.importCubeFromUri(appContext, storageManager, uri, resolveTitle(uri))
            }
            when (res) {
                is AppResult.Success -> {
                    _lutPresets.value = CubeLutParserAndStore.builtInPresets() +
                        CubeLutParserAndStore.listSavedCubePresets(storageManager)
                    applyLutPreset(res.data)
                    _events.tryEmit("تم استيراد LUT بنجاح: ${res.data.nameAr}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun saveCurrentAsCubeLut(name: String) {
        viewModelScope.launch(exceptionHandler) {
            val res = withContext(Dispatchers.IO) {
                CubeLutParserAndStore.saveConfigAsCubeLut(storageManager, name, _enhancementConfig.value)
            }
            when (res) {
                is AppResult.Success -> {
                    _lutPresets.value = CubeLutParserAndStore.builtInPresets() +
                        CubeLutParserAndStore.listSavedCubePresets(storageManager)
                    _events.tryEmit("تم حفظ النمط كملف .cube محلياً: ${res.data.nameAr}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun analyzeStabilization() {
        val uriStr = _sourceUri.value ?: return
        if (!_sourceIsVideo.value) {
            _events.tryEmit("التثبيت متاح لملفات الفيديو فقط.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري تحليل اهتزاز الفيديو وحساب المسار السلس..."
            try {
                val res = motionAnalyzer.analyzeStabilization(
                    Uri.parse(uriStr),
                    _enhancementConfig.value.stabilizationStrength
                )
                _stabilizationResult.value = res
                _enhancementConfig.value = _enhancementConfig.value.copy(stabilizeVideo = res.sampleCount > 0)
                _statusMessage.value = if (res.sampleCount > 0) {
                    "اكتمل تحليل التثبيت (${res.sampleCount} عينة، تكبير أمان ${String.format(java.util.Locale.US, "%.2fx", res.recommendedZoom)})"
                } else {
                    "تعذر تحليل التثبيت لهذا الملف."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    // ---- 2. Isolation & Canvas Touch Handlers ----
    fun updateIsolation(transform: (VisualIsolationConfig) -> VisualIsolationConfig) {
        val updated = transform(_isolationConfig.value)
        _isolationConfig.value = updated
        if (updated.mode == VisualIsolationMode.ONNX_SEGMENTATION && onnxMaskTriple == null) {
            runOnnxSegmentationOnCurrentFrame()
        } else {
            reRenderPreview()
        }
    }

    fun setIsolationBackgroundImage(uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            customBgBitmap = withContext(Dispatchers.IO) { photoProcessor.loadPreviewBitmap(uri, 1080) }
            _isolationConfig.value = _isolationConfig.value.copy(
                backgroundMode = IsolationBackgroundMode.CUSTOM_IMAGE,
                backgroundImageUri = uri.toString()
            )
            reRenderPreview()
        }
    }

    fun onCanvasTapOrStroke(normX: Float, normY: Float) {
        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)
        when (_canvasTool.value) {
            VisualLabCanvasTool.PREVIEW_ONLY -> Unit
            VisualLabCanvasTool.EYEDROPPER_KEY -> {
                val bmp = _sourceBitmap.value ?: return
                val px = (nx * (bmp.width - 1)).toInt().coerceIn(0, bmp.width - 1)
                val py = (ny * (bmp.height - 1)).toInt().coerceIn(0, bmp.height - 1)
                val sampled = bmp.getPixel(px, py)
                _isolationConfig.value = _isolationConfig.value.copy(
                    mode = VisualIsolationMode.CHROMA_KEY_CUSTOM,
                    keyColorArgb = (sampled.toLong() and 0xFFFFFFFFL)
                )
                _statusMessage.value = "تم التقاط لون الكروما من النقطة المحددة."
                reRenderPreview()
            }
            VisualLabCanvasTool.MASK_KEEP -> {
                _isolationConfig.value = _isolationConfig.value.copy(
                    mode = if (_isolationConfig.value.mode == VisualIsolationMode.NONE) VisualIsolationMode.MANUAL_MASK else _isolationConfig.value.mode,
                    manualStrokes = _isolationConfig.value.manualStrokes + ManualMaskStroke(nx, ny, 0.06f, keepForeground = true)
                )
                reRenderPreview()
            }
            VisualLabCanvasTool.MASK_ERASE -> {
                _isolationConfig.value = _isolationConfig.value.copy(
                    mode = if (_isolationConfig.value.mode == VisualIsolationMode.NONE) VisualIsolationMode.MANUAL_MASK else _isolationConfig.value.mode,
                    manualStrokes = _isolationConfig.value.manualStrokes + ManualMaskStroke(nx, ny, 0.06f, keepForeground = false)
                )
                reRenderPreview()
            }
            VisualLabCanvasTool.TRACK_BOX -> {
                _seedBox.value = _seedBox.value.copy(centerX = nx, centerY = ny)
                _statusMessage.value = "تم تحديد موضع الهدف للتتبع أو الخصوصية."
            }
            VisualLabCanvasTool.HEAL_OBJECT -> {
                _imageHealStrokes.value = _imageHealStrokes.value + PhotoHealStroke(nx, ny, 0.05f)
                reRenderPreview()
            }
        }
    }

    fun undoLastMaskStroke() {
        val list = _isolationConfig.value.manualStrokes
        if (list.isNotEmpty()) {
            _isolationConfig.value = _isolationConfig.value.copy(manualStrokes = list.dropLast(1))
            reRenderPreview()
        }
    }

    fun clearManualMaskStrokes() {
        _isolationConfig.value = _isolationConfig.value.copy(manualStrokes = emptyList())
        reRenderPreview()
    }

    fun downloadVisionModel(spec: VisionModelSpec) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري تنزيل نموذج ${spec.nameAr}..."
            try {
                when (val res = visionModelManager.downloadModel(spec) { _progress.value = it }) {
                    is AppResult.Success -> {
                        refreshInstalledVisionModels()
                        _selectedVisionModelId.value = res.data.spec.id
                        _statusMessage.value = "تم تثبيت النموذج محلياً: ${res.data.spec.nameAr}"
                        _events.tryEmit(_statusMessage.value)
                    }
                    is AppResult.Error -> {
                        _statusMessage.value = res.message
                        _events.tryEmit(res.message)
                    }
                }
            } finally {
                _isBusy.value = false
                _progress.value = 0f
            }
        }
    }

    fun importVisionModel(uri: Uri) {
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            try {
                when (val res = visionModelManager.importLocalOnnx(uri, resolveTitle(uri))) {
                    is AppResult.Success -> {
                        refreshInstalledVisionModels()
                        _selectedVisionModelId.value = res.data.spec.id
                        _events.tryEmit("تم استيراد نموذج ONNX صالح: ${res.data.spec.nameAr}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun runOnnxSegmentationOnCurrentFrame() {
        val bmp = _sourceBitmap.value ?: return
        val model = _installedVisionModels.value.firstOrNull {
            it.isValidOnnx && (_selectedVisionModelId.value == null || it.spec.id == _selectedVisionModelId.value)
        }
        if (model == null) {
            _events.tryEmit("لا يوجد نموذج ONNX مثبّت للعزل؛ يمكنك تنزيله أو استخدام العزل/الكروما المحليين فوراً.")
            return
        }
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري تشغيل نموذج ${model.spec.nameAr} محلياً..."
            try {
                when (val res = visionModelManager.runSegmentationMask(bmp, model.filePath)) {
                    is AppResult.Success -> {
                        onnxMaskTriple = res.data
                        _isolationConfig.value = _isolationConfig.value.copy(mode = VisualIsolationMode.ONNX_SEGMENTATION)
                        _statusMessage.value = "تم العزل بنموذج ONNX المحلي (${res.data.second}×${res.data.third})."
                        reRenderPreview()
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    // ---- 3. Smart Motion Tracking & Visual Privacy ----
    fun updateSeedBoxSize(widthFrac: Float, heightFrac: Float) {
        _seedBox.value = _seedBox.value.copy(
            widthFrac = widthFrac.coerceIn(0.06f, 0.75f),
            heightFrac = heightFrac.coerceIn(0.06f, 0.75f)
        )
    }

    fun runSmartMotionTracking(label: String, targetType: MotionTrackTargetType, overlayText: String? = null) {
        val uriStr = _sourceUri.value ?: return
        if (!_sourceIsVideo.value) {
            val path = MotionTrackPath(
                id = UUID.randomUUID().toString(),
                label = label.ifBlank { targetType.labelAr },
                targetType = targetType,
                keyframes = listOf(
                    TrackedKeyframe(0L, _seedBox.value.centerX, _seedBox.value.centerY, _seedBox.value.widthFrac, _seedBox.value.heightFrac, 1f, true)
                ),
                attachOverlayText = overlayText
            )
            _trackPaths.value = _trackPaths.value + path
            _selectedTrackId.value = path.id
            _events.tryEmit("تم تثبيت موضع التتبع على الصورة.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري تتبع الهدف (${targetType.labelAr}) عبر إطارات الفيديو..."
            try {
                val tracked = motionAnalyzer.trackTargetAcrossVideo(
                    uri = Uri.parse(uriStr),
                    label = label.ifBlank { targetType.labelAr },
                    targetType = targetType,
                    seedBox = _seedBox.value
                ).copy(attachOverlayText = overlayText?.takeIf { it.isNotBlank() })
                _trackPaths.value = _trackPaths.value + tracked
                _selectedTrackId.value = tracked.id
                val lowConf = tracked.keyframes.count { it.confidence < 0.62f }
                _statusMessage.value = if (lowConf > 0) {
                    "اكتمل التتبع (${tracked.keyframes.size} نقطة)، يُنصح بمراجعة $lowConf نقاط منخفضة الثقة وتعديلها يدوياً."
                } else {
                    "اكتمل التتبع بنجاح (${tracked.keyframes.size} نقطة ثقة عالية)."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun correctTrackKeyframeManually(trackId: String, keyframeTimeMs: Long) {
        val box = _seedBox.value
        _trackPaths.value = _trackPaths.value.map { path ->
            if (path.id != trackId) path
            else {
                val updatedKfs = path.keyframes.map { kf ->
                    if (kf.timeMs == keyframeTimeMs) {
                        kf.copy(
                            centerX = box.centerX,
                            centerY = box.centerY,
                            widthFrac = box.widthFrac,
                            heightFrac = box.heightFrac,
                            confidence = 1.0f,
                            isManualOverride = true
                        )
                    } else kf
                }
                path.copy(keyframes = updatedKfs)
            }
        }
        // Also sync any matching privacy region
        _privacyRegions.value = _privacyRegions.value.map { reg ->
            val updated = _trackPaths.value.firstOrNull { it.id == reg.trackPath.id }
            if (updated != null) reg.copy(trackPath = updated) else reg
        }
        _events.tryEmit("تم تصحيح موضع المسار يدوياً عند هذا التوقيت.")
        reRenderPreview()
    }

    fun detectAndAddPrivacyRegions(style: PrivacyBlurStyle, followMotion: Boolean) {
        val bmp = _sourceBitmap.value ?: return
        val uriStr = _sourceUri.value ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري فحص الوجوه ولوحات السيارات في الإطار..."
            try {
                val detected = withContext(Dispatchers.Default) {
                    motionAnalyzer.detectPrivacyCandidates(bmp)
                }
                if (detected.isEmpty()) {
                    _statusMessage.value = "لم يُكتشف وجه أو لوحة تلقائياً في هذا الإطار؛ يمكنك التحديد يدوياً."
                    _events.tryEmit(_statusMessage.value)
                    return@launch
                }
                val newTracks = mutableListOf<PrivacyRegionTrack>()
                for ((type, box) in detected) {
                    val path = if (_sourceIsVideo.value && followMotion) {
                        motionAnalyzer.trackTargetAcrossVideo(
                            uri = Uri.parse(uriStr),
                            label = type.labelAr,
                            targetType = if (type == PrivacyRegionType.FACE) MotionTrackTargetType.FACE_PRIVACY else MotionTrackTargetType.PLATE_PRIVACY,
                            seedBox = box,
                            sampleCount = 24
                        )
                    } else {
                        MotionTrackPath(
                            id = UUID.randomUUID().toString(),
                            label = type.labelAr,
                            targetType = MotionTrackTargetType.CUSTOM_REGION,
                            keyframes = listOf(TrackedKeyframe(0L, box.centerX, box.centerY, box.widthFrac, box.heightFrac, box.confidence, false))
                        )
                    }
                    newTracks.add(PrivacyRegionTrack(UUID.randomUUID().toString(), type, style, followMotion = followMotion, trackPath = path))
                }
                _privacyRegions.value = _privacyRegions.value + newTracks
                _trackPaths.value = _trackPaths.value + newTracks.map { it.trackPath }
                _statusMessage.value = "تمت إضافة ${newTracks.size} مناطق خصوصية (${detected.joinToString("، ") { it.first.labelAr }})."
                reRenderPreview()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addManualPrivacyRegion(type: PrivacyRegionType, style: PrivacyBlurStyle, followMotion: Boolean) {
        val uriStr = _sourceUri.value
        val box = _seedBox.value
        if (_sourceIsVideo.value && followMotion && uriStr != null) {
            activeJob?.cancel()
            activeJob = viewModelScope.launch(exceptionHandler) {
                _isBusy.value = true
                try {
                    val path = motionAnalyzer.trackTargetAcrossVideo(
                        uri = Uri.parse(uriStr),
                        label = type.labelAr,
                        targetType = MotionTrackTargetType.CUSTOM_REGION,
                        seedBox = box,
                        sampleCount = 24
                    )
                    val reg = PrivacyRegionTrack(UUID.randomUUID().toString(), type, style, followMotion = true, trackPath = path)
                    _privacyRegions.value = _privacyRegions.value + reg
                    _trackPaths.value = _trackPaths.value + path
                    reRenderPreview()
                } finally {
                    _isBusy.value = false
                }
            }
        } else {
            val reg = motionAnalyzer.buildPrivacyTrackFromBox(type, style, box, followMotion = false)
            _privacyRegions.value = _privacyRegions.value + reg
            _trackPaths.value = _trackPaths.value + reg.trackPath
            reRenderPreview()
        }
    }

    fun removePrivacyRegion(id: String) {
        _privacyRegions.value = _privacyRegions.value.filterNot { it.id == id }
        reRenderPreview()
    }

    // ---- 4. Image AI & Stickers ----
    fun toggleRestoreOldPhoto(enabled: Boolean) {
        _restoreOldPhoto.value = enabled
        reRenderPreview()
    }

    fun setImageUpscaleFactor(factor: Int) {
        _imageUpscaleFactor.value = factor.coerceIn(1, 2)
    }

    fun undoHealStroke() {
        _imageHealStrokes.value = _imageHealStrokes.value.dropLast(1)
        reRenderPreview()
    }

    fun requestCloudImageAi(instruction: String, titleAr: String) {
        if (_sourceBitmap.value == null) {
            _events.tryEmit("اختر صورة أو إطاراً أولاً.")
            return
        }
        _pendingCloudConsent.value = PendingCloudImageAiConsent(instruction, titleAr)
    }

    fun dismissCloudConsent() {
        _pendingCloudConsent.value = null
    }

    fun confirmCloudImageAi() {
        val req = _pendingCloudConsent.value ?: return
        val bmp = _sourceBitmap.value ?: return
        _pendingCloudConsent.value = null
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري معالجة الصورة سحابياً (${req.titleAr})..."
            try {
                when (val res = aiService.editImageWithAi(bmp, req.instruction)) {
                    is AppResult.Success -> {
                        val saved = photoProcessor.exportBitmapFile(res.data, "cloud_ai", asPng = false)
                        if (saved is AppResult.Success) {
                            _lastExportedFile.value = saved.data
                            _sourceBitmap.value = res.data
                            _sourceIsVideo.value = false
                            _sourceUri.value = Uri.fromFile(saved.data).toString()
                            reRenderPreview()
                            _events.tryEmit("تم إكمال التعديل السحابي وحفظه محلياً.")
                        }
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportStickerPng(contourColorArgb: Int, contourWidthPx: Int) {
        val bmp = _sourceBitmap.value ?: run {
            _events.tryEmit("اختر صورة أولاً لصنع الملصق.")
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري إنشاء الملصق بحواف شفافة (PNG)..."
            try {
                val sticker = withContext(Dispatchers.Default) {
                    ImageAiEnhancementEngine.createStickerBitmap(
                        source = bmp,
                        contourColorArgb = contourColorArgb,
                        contourWidthPx = contourWidthPx,
                        manualStrokes = _isolationConfig.value.manualStrokes,
                        onnxAlphaMask = onnxMaskTriple?.first,
                        onnxMaskW = onnxMaskTriple?.second ?: 0,
                        onnxMaskH = onnxMaskTriple?.third ?: 0
                    )
                }
                when (val saved = photoProcessor.exportBitmapFile(sticker, "sticker", asPng = true)) {
                    is AppResult.Success -> {
                        _lastExportedFile.value = saved.data
                        _renderedBitmap.value = sticker
                        projectManager.createProject(
                            name = "ملصق PNG: ${_sourceTitle.value}",
                            type = ProjectType.PHOTO,
                            sourceUri = _sourceUri.value,
                            outputUri = Uri.fromFile(saved.data).toString(),
                            notes = "ملصق شفاف بحدود مقصوصة جاهز للمشاركة"
                        )
                        _statusMessage.value = "تم إنشاء وحفظ الملصق: ${saved.data.name}"
                        _events.tryEmit(_statusMessage.value)
                    }
                    is AppResult.Error -> _events.tryEmit(saved.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportCoverImage(headline: String, badgeText: String, aspectMode: PhotoAspectMode) {
        val bmp = _renderedBitmap.value ?: _sourceBitmap.value
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            try {
                val cover = withContext(Dispatchers.Default) {
                    PhotoCollageAndCoverEngine.renderVideoCover(
                        backdrop = bmp,
                        headline = headline,
                        badgeText = badgeText,
                        aspectMode = aspectMode
                    )
                }
                when (val saved = photoProcessor.exportBitmapFile(cover, "cover_ai", asPng = false)) {
                    is AppResult.Success -> {
                        _lastExportedFile.value = saved.data
                        _renderedBitmap.value = cover
                        projectManager.createProject(
                            name = "غلاف احترافي: $headline",
                            type = ProjectType.PHOTO,
                            sourceUri = _sourceUri.value,
                            outputUri = Uri.fromFile(saved.data).toString(),
                            notes = "غلاف مصمم بدقة ${cover.width}×${cover.height}"
                        )
                        _statusMessage.value = "تم تصدير الغلاف: ${saved.data.name}"
                        _events.tryEmit(_statusMessage.value)
                    }
                    is AppResult.Error -> _events.tryEmit(saved.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportCurrentMedia() {
        val uriStr = _sourceUri.value ?: run {
            _events.tryEmit("اختر فيديو أو صورة أولاً.")
            return
        }
        if (!_sourceIsVideo.value) {
            exportProcessedPhoto()
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _progress.value = 0f
            _statusMessage.value = "جاري تصدير الفيديو المحسّن والمعزول..."
            try {
                val res = labExporter.exportVideo(
                    sourceUri = Uri.parse(uriStr),
                    enhancementConfig = _enhancementConfig.value,
                    stabilization = _stabilizationResult.value,
                    parsedLut = _activeParsedLut.value,
                    isolationConfig = _isolationConfig.value,
                    subjectTrackPath = _trackPaths.value.firstOrNull { it.id == _selectedTrackId.value } ?: _trackPaths.value.firstOrNull(),
                    privacyRegions = _privacyRegions.value,
                    trackedCallouts = _trackPaths.value.filter { !it.attachOverlayText.isNullOrBlank() },
                    onProgress = { _progress.value = it }
                )
                when (res) {
                    is AppResult.Success -> {
                        _lastExportedFile.value = res.data
                        projectManager.createProject(
                            name = "تحسين/عزل فيديو: ${_sourceTitle.value}",
                            type = ProjectType.VIDEO,
                            sourceUri = uriStr,
                            outputUri = Uri.fromFile(res.data).toString(),
                            notes = buildSummaryNote()
                        )
                        _statusMessage.value = "اكتمل تصدير الفيديو: ${res.data.name}"
                        _events.tryEmit(_statusMessage.value)
                    }
                    is AppResult.Error -> {
                        _statusMessage.value = res.message
                        _events.tryEmit(res.message)
                    }
                }
            } finally {
                _isBusy.value = false
                _progress.value = 0f
            }
        }
    }

    private fun exportProcessedPhoto() {
        val bmp = _sourceBitmap.value ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _statusMessage.value = "جاري تطبيق التحسينات وحفظ الصورة..."
            try {
                val fullRes = withContext(Dispatchers.IO) {
                    _sourceUri.value?.let { photoProcessor.loadPreviewBitmap(Uri.parse(it), 2048) } ?: bmp
                }
                val resultBmp = withContext(Dispatchers.Default) {
                    renderCompositeBitmap(fullRes, applyUpscale = true)
                }
                if (fullRes !== bmp && !fullRes.isRecycled) fullRes.recycle()
                val asPng = _isolationConfig.value.mode != VisualIsolationMode.NONE &&
                    _isolationConfig.value.backgroundMode == IsolationBackgroundMode.TRANSPARENT_CHECKER
                when (val saved = photoProcessor.exportBitmapFile(resultBmp, "visual_lab_photo", asPng = asPng)) {
                    is AppResult.Success -> {
                        _lastExportedFile.value = saved.data
                        projectManager.createProject(
                            name = "صورة محسّنة: ${_sourceTitle.value}",
                            type = ProjectType.PHOTO,
                            sourceUri = _sourceUri.value,
                            outputUri = Uri.fromFile(saved.data).toString(),
                            notes = "معالجة محلية بالذكاء الصوري والخصوصية البصرية"
                        )
                        _statusMessage.value = "تم حفظ الصورة النهائية: ${saved.data.name}"
                        _events.tryEmit(_statusMessage.value)
                    }
                    is AppResult.Error -> _events.tryEmit(saved.message)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun cancelActiveTask() {
        activeJob?.cancel()
        _isBusy.value = false
        _progress.value = 0f
        _statusMessage.value = "تم إيقاف العملية."
    }

    private fun reRenderPreview() {
        val src = _sourceBitmap.value ?: return
        viewModelScope.launch(exceptionHandler) {
            val out = withContext(Dispatchers.Default) {
                renderCompositeBitmap(src, applyUpscale = false)
            }
            _renderedBitmap.value = out
        }
    }

    private fun renderCompositeBitmap(src: Bitmap, applyUpscale: Boolean): Bitmap {
        var working = src
        if (_imageHealStrokes.value.isNotEmpty() || _restoreOldPhoto.value || (applyUpscale && _imageUpscaleFactor.value > 1)) {
            working = photoProcessor.applyStudioTransform(
                source = working,
                config = PhotoStudioEditConfig(
                    healStrokes = _imageHealStrokes.value,
                    restoreOldPhoto = _restoreOldPhoto.value,
                    upscaleFactor = if (applyUpscale) _imageUpscaleFactor.value else 1
                ),
                isPreview = !applyUpscale
            )
        }
        val enhanced = ImageAiEnhancementEngine.applyEnhancementAndLutToBitmap(
            source = working,
            config = _enhancementConfig.value,
            parsedLut = _activeParsedLut.value
        )
        if (working !== src && !working.isRecycled) working.recycle()

        val isolated = ImageAiEnhancementEngine.applyVisualIsolationToBitmap(
            source = enhanced,
            config = _isolationConfig.value,
            customBg = customBgBitmap,
            onnxAlphaMask = onnxMaskTriple?.first,
            onnxMaskW = onnxMaskTriple?.second ?: 0,
            onnxMaskH = onnxMaskTriple?.third ?: 0
        )
        if (isolated !== enhanced && !enhanced.isRecycled) enhanced.recycle()

        val withPrivacy = ImageAiEnhancementEngine.applyPrivacyRegionsToBitmap(
            source = isolated,
            regions = _privacyRegions.value,
            timeMs = _previewTimeMs.value
        )
        if (withPrivacy !== isolated && !isolated.isRecycled) isolated.recycle()
        return withPrivacy
    }

    private fun buildSummaryNote(): String {
        val parts = mutableListOf<String>()
        if (_enhancementConfig.value.stabilizeVideo) parts.add("تثبيت")
        if (_enhancementConfig.value.upscaleTarget != VideoUpscaleTarget.ORIGINAL) parts.add(_enhancementConfig.value.upscaleTarget.labelAr)
        if (_enhancementConfig.value.frameInterpolation != FrameInterpolationTarget.ORIGINAL) parts.add(_enhancementConfig.value.frameInterpolation.labelAr)
        if (_isolationConfig.value.mode != VisualIsolationMode.NONE) parts.add(_isolationConfig.value.mode.labelAr)
        if (_privacyRegions.value.isNotEmpty()) parts.add("تمويه خصوصية (${_privacyRegions.value.size})")
        return parts.ifEmpty { listOf("تحسين لوني ووضوح") }.joinToString(" • ")
    }

    private suspend fun extractVideoFrame(uri: Uri, timeMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            val raw = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return@withContext null
            val maxDim = 960
            if (maxOf(raw.width, raw.height) <= maxDim) raw else {
                val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).toFloat()
                val scaled = Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(16), (raw.height * scale).toInt().coerceAtLeast(16), true)
                raw.recycle()
                scaled
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveTitle(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "ملف وسائط"
    }

    override fun onCleared() {
        super.onCleared()
        activeJob?.cancel()
    }
}
