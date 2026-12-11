package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.camera.CameraCapabilitiesProbe
import com.vidiohatak.camera.ProCameraSessionController
import com.vidiohatak.camera.ScreenRecorderManager
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.CameraAwbOption
import com.vidiohatak.domain.CameraCaptureMode
import com.vidiohatak.domain.CameraCapturedItem
import com.vidiohatak.domain.CameraFocusOption
import com.vidiohatak.domain.CameraFpsRangeOption
import com.vidiohatak.domain.CameraHardwareCapabilities
import com.vidiohatak.domain.CameraLensOption
import com.vidiohatak.domain.CameraResolutionPreset
import com.vidiohatak.domain.CameraStabilizationOption
import com.vidiohatak.domain.CameraStudioTab
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.MultiCameraAngleClip
import com.vidiohatak.domain.MultiCameraLayoutMode
import com.vidiohatak.domain.MultiCameraProjectConfig
import com.vidiohatak.domain.MultiCameraSwitchEvent
import com.vidiohatak.domain.MultiCameraSyncMethod
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyCleanerPreviewState
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.domain.ProCameraSettings
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.ScreenRecordAudioSource
import com.vidiohatak.domain.ScreenRecordResolution
import com.vidiohatak.domain.ScreenRecordStatus
import com.vidiohatak.domain.ScreenRecorderConfig
import com.vidiohatak.domain.TeleprompterConfig
import com.vidiohatak.domain.TrackedKeyframe
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.MultiCameraEngine
import com.vidiohatak.videoeditor.MultiTrackFrameCompositor
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.NormalizedBoundingBox
import com.vidiohatak.videoeditor.PrivacyMediaCleanerEngine
import com.vidiohatak.videoeditor.VideoMotionAndStabilizationAnalyzer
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

class ProCameraViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager,
    private val multiTrackExporter: MultiTrackVideoExporter,
    private val motionAnalyzer: VideoMotionAndStabilizationAnalyzer,
    val cameraController: ProCameraSessionController,
    val screenRecorderManager: ScreenRecorderManager
) : ViewModel() {

    private var activeTaskJob: Job? = null
    private var countdownJob: Job? = null
    private var screenTimerJob: Job? = null
    private var multiCamPreviewJob: Job? = null
    private var multiCamPlayJob: Job? = null
    private var privacyPreviewJob: Job? = null

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        _isBusy.value = false
        _busyMessage.value = null
        _events.tryEmit(throwable.localizedMessage ?: "حدث خطأ غير متوقع أثناء المعالجة")
    }

    private val _activeTab = MutableStateFlow(CameraStudioTab.PRO_CAMERA)
    val activeTab: StateFlow<CameraStudioTab> = _activeTab.asStateFlow()

    private val _hasCameraHardware = MutableStateFlow(CameraCapabilitiesProbe.hasCameraHardware(appContext))
    val hasCameraHardware: StateFlow<Boolean> = _hasCameraHardware.asStateFlow()

    private val _capabilities = MutableStateFlow(CameraHardwareCapabilities())
    val capabilities: StateFlow<CameraHardwareCapabilities> = _capabilities.asStateFlow()

    private val _cameraSettings = MutableStateFlow(ProCameraSettings())
    val cameraSettings: StateFlow<ProCameraSettings> = _cameraSettings.asStateFlow()

    private val _isCameraBound = MutableStateFlow(false)
    val isCameraBound: StateFlow<Boolean> = _isCameraBound.asStateFlow()

    private val _isCameraRecording = MutableStateFlow(false)
    val isCameraRecording: StateFlow<Boolean> = _isCameraRecording.asStateFlow()

    private val _isCameraPaused = MutableStateFlow(false)
    val isCameraPaused: StateFlow<Boolean> = _isCameraPaused.asStateFlow()

    private val _cameraRecordingElapsedMs = MutableStateFlow(0L)
    val cameraRecordingElapsedMs: StateFlow<Long> = _cameraRecordingElapsedMs.asStateFlow()

    private val _timerCountdownSec = MutableStateFlow(0)
    val timerCountdownSec: StateFlow<Int> = _timerCountdownSec.asStateFlow()

    private val _capturedItems = MutableStateFlow<List<CameraCapturedItem>>(emptyList())
    val capturedItems: StateFlow<List<CameraCapturedItem>> = _capturedItems.asStateFlow()

    // Screen Recorder state
    private val _screenConfig = MutableStateFlow(
        ScreenRecorderConfig(
            fps = screenRecorderManager.probeSupportedFps().firstOrNull { it == 30 }
                ?: screenRecorderManager.probeSupportedFps().firstOrNull()
                ?: 30,
            audioSource = if (screenRecorderManager.resolveSupportedAudioSources()
                    .contains(ScreenRecordAudioSource.MICROPHONE)
            ) ScreenRecordAudioSource.MICROPHONE else ScreenRecordAudioSource.NONE
        )
    )
    val screenConfig: StateFlow<ScreenRecorderConfig> = _screenConfig.asStateFlow()

    val supportedScreenAudioSources: List<ScreenRecordAudioSource> =
        screenRecorderManager.resolveSupportedAudioSources()

    val supportedScreenFps: List<Int> = screenRecorderManager.probeSupportedFps()

    private val _screenStatus = MutableStateFlow(ScreenRecordStatus.IDLE)
    val screenStatus: StateFlow<ScreenRecordStatus> = _screenStatus.asStateFlow()

    private val _screenElapsedMs = MutableStateFlow(0L)
    val screenElapsedMs: StateFlow<Long> = _screenElapsedMs.asStateFlow()

    // Teleprompter state
    private val _teleprompterConfig = MutableStateFlow(
        TeleprompterConfig(
            scriptText = "مرحباً بكم في هذا الفيديو.\nتأكد من ضبط الإضاءة وسرعة التمرير قبل بدء التسجيل."
        )
    )
    val teleprompterConfig: StateFlow<TeleprompterConfig> = _teleprompterConfig.asStateFlow()

    private val _isTeleprompterScrolling = MutableStateFlow(false)
    val isTeleprompterScrolling: StateFlow<Boolean> = _isTeleprompterScrolling.asStateFlow()

    private val _savedScripts = MutableStateFlow<List<String>>(emptyList())
    val savedScripts: StateFlow<List<String>> = _savedScripts.asStateFlow()

    // Multi-Camera Studio & Compositing state
    private val _multiCamConfig = MutableStateFlow(MultiCameraProjectConfig())
    val multiCamConfig: StateFlow<MultiCameraProjectConfig> = _multiCamConfig.asStateFlow()

    private val _selectedAngleId = MutableStateFlow<String?>(null)
    val selectedAngleId: StateFlow<String?> = _selectedAngleId.asStateFlow()

    private val _multiCamPreviewTimeMs = MutableStateFlow(0L)
    val multiCamPreviewTimeMs: StateFlow<Long> = _multiCamPreviewTimeMs.asStateFlow()

    private val _multiCamTotalDurationMs = MutableStateFlow(10_000L)
    val multiCamTotalDurationMs: StateFlow<Long> = _multiCamTotalDurationMs.asStateFlow()

    private val _isMultiCamPlaying = MutableStateFlow(false)
    val isMultiCamPlaying: StateFlow<Boolean> = _isMultiCamPlaying.asStateFlow()

    private val _multiCamPreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val multiCamPreviewBitmap: StateFlow<Bitmap?> = _multiCamPreviewBitmap.asStateFlow()

    private val _lastMultiCamExportedUri = MutableStateFlow<String?>(null)
    val lastMultiCamExportedUri: StateFlow<String?> = _lastMultiCamExportedUri.asStateFlow()

    // Privacy Media Cleaner state
    private val _privacyState = MutableStateFlow(PrivacyCleanerPreviewState())
    val privacyState: StateFlow<PrivacyCleanerPreviewState> = _privacyState.asStateFlow()

    private val _selectedPrivacyRegionId = MutableStateFlow<String?>(null)
    val selectedPrivacyRegionId: StateFlow<String?> = _selectedPrivacyRegionId.asStateFlow()

    private val _detectedExifTags = MutableStateFlow<List<String>>(emptyList())
    val detectedExifTags: StateFlow<List<String>> = _detectedExifTags.asStateFlow()

    private var cachedPrivacySourceBitmap: Bitmap? = null
    private var cachedPrivacyVideoTimeMs: Long = -1L

    private val _privacyPreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val privacyPreviewBitmap: StateFlow<Bitmap?> = _privacyPreviewBitmap.asStateFlow()

    // Shared feedback/progress state
    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _busyMessage = MutableStateFlow<String?>(null)
    val busyMessage: StateFlow<String?> = _busyMessage.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun selectTab(tab: CameraStudioTab) {
        _activeTab.value = tab
    }

    fun selectTabIndex(index: Int) {
        val entries = CameraStudioTab.entries
        _activeTab.value = entries[index.coerceIn(0, entries.lastIndex)]
    }

    // ==================== 1. Pro Camera Actions ====================

    fun bindCameraPreview(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        settingsOverride: ProCameraSettings? = null
    ) {
        _hasCameraHardware.value = CameraCapabilitiesProbe.hasCameraHardware(appContext)
        if (!_hasCameraHardware.value) {
            _isCameraBound.value = false
            return
        }
        val targetSettings = settingsOverride ?: _cameraSettings.value
        cameraController.obtainProviderAsync(
            onReady = { provider ->
                viewModelScope.launch(exceptionHandler) {
                    val caps = CameraCapabilitiesProbe.inspectLensCapabilities(
                        context = appContext,
                        cameraProvider = provider,
                        requestedLens = targetSettings.lens
                    )
                    _capabilities.value = caps
                    val clamped = clampSettingsToCapabilities(targetSettings, caps)
                    _cameraSettings.value = clamped
                    val res = cameraController.bindCameraSession(
                        lifecycleOwner = lifecycleOwner,
                        previewView = previewView,
                        settings = clamped,
                        bindVideoCapture = true,
                        bindImageCapture = true
                    )
                    when (res) {
                        is AppResult.Success -> _isCameraBound.value = true
                        is AppResult.Error -> {
                            _isCameraBound.value = false
                            _events.tryEmit(res.message)
                        }
                    }
                }
            },
            onError = { err ->
                _isCameraBound.value = false
                _events.tryEmit("تعذر تشغيل مزود الكاميرا: ${err.localizedMessage ?: "غير مدعوم"}")
            }
        )
    }

    private fun clampSettingsToCapabilities(
        s: ProCameraSettings,
        caps: CameraHardwareCapabilities
    ): ProCameraSettings {
        val lens = when {
            s.lens == CameraLensOption.FRONT && !caps.hasFrontCamera && caps.hasBackCamera -> CameraLensOption.BACK
            s.lens == CameraLensOption.BACK && !caps.hasBackCamera && caps.hasFrontCamera -> CameraLensOption.FRONT
            else -> s.lens
        }
        val res = if (s.resolution in caps.supportedResolutions) s.resolution else caps.supportedResolutions.first()
        val fps = if (s.fpsRange in caps.supportedFpsRanges) s.fpsRange else caps.supportedFpsRanges.first()
        val awb = if (s.awb in caps.supportedAwbModes) s.awb else caps.supportedAwbModes.first()
        val focus = if (s.focus in caps.supportedFocusModes) s.focus else caps.supportedFocusModes.first()
        val stab = if (s.stabilization in caps.supportedStabilizations) s.stabilization else CameraStabilizationOption.OFF
        val zoom = s.zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio.coerceAtLeast(caps.minZoomRatio))
        val exp = s.exposureIndex.coerceIn(caps.minExposureIndex, caps.maxExposureIndex.coerceAtLeast(caps.minExposureIndex))
        val torch = if (caps.hasFlashUnit) s.torchEnabled else false
        return s.copy(
            lens = lens,
            resolution = res,
            fpsRange = fps,
            awb = awb,
            focus = focus,
            stabilization = stab,
            zoomRatio = zoom,
            exposureIndex = exp,
            torchEnabled = torch
        )
    }

    fun updateRuntimeCameraControls(
        zoomRatio: Float = _cameraSettings.value.zoomRatio,
        exposureIndex: Int = _cameraSettings.value.exposureIndex,
        torchEnabled: Boolean = _cameraSettings.value.torchEnabled
    ) {
        val caps = _capabilities.value
        val updated = _cameraSettings.value.copy(
            zoomRatio = zoomRatio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio.coerceAtLeast(caps.minZoomRatio)),
            exposureIndex = exposureIndex.coerceIn(caps.minExposureIndex, caps.maxExposureIndex.coerceAtLeast(caps.minExposureIndex)),
            torchEnabled = if (caps.hasFlashUnit) torchEnabled else false
        )
        _cameraSettings.value = updated
        cameraController.applyRuntimeControls(updated)
    }

    fun updateBindingCameraSetting(
        lifecycleOwner: LifecycleOwner?,
        previewView: PreviewView?,
        transform: (ProCameraSettings) -> ProCameraSettings
    ) {
        val updated = clampSettingsToCapabilities(transform(_cameraSettings.value), _capabilities.value)
        _cameraSettings.value = updated
        if (lifecycleOwner != null && previewView != null && !_isCameraRecording.value) {
            bindCameraPreview(lifecycleOwner, previewView, updated)
        }
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float) {
        cameraController.focusAtTap(previewView, x, y)
    }

    fun triggerCapture(
        fromTeleprompter: Boolean = false
    ) {
        if (_isCameraRecording.value) {
            stopCameraRecording()
            return
        }
        val waitSec = if (fromTeleprompter) {
            _teleprompterConfig.value.countdownSeconds
        } else {
            _cameraSettings.value.timerSeconds
        }
        countdownJob?.cancel()
        if (waitSec > 0) {
            countdownJob = viewModelScope.launch {
                for (sec in waitSec downTo 1) {
                    _timerCountdownSec.value = sec
                    delay(1_000L)
                }
                _timerCountdownSec.value = 0
                executeImmediateCapture(fromTeleprompter)
            }
        } else {
            executeImmediateCapture(fromTeleprompter)
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        _timerCountdownSec.value = 0
    }

    private fun executeImmediateCapture(fromTeleprompter: Boolean) {
        val settings = _cameraSettings.value
        if (!fromTeleprompter && settings.captureMode == CameraCaptureMode.PHOTO) {
            cameraController.capturePhoto(
                onSaved = { file, uri ->
                    val item = CameraCapturedItem(
                        id = UUID.randomUUID().toString(),
                        filePath = file.absolutePath,
                        uriString = uri.toString(),
                        isVideo = false,
                        title = file.name,
                        resolutionLabel = settings.resolution.labelAr
                    )
                    _capturedItems.value = listOf(item) + _capturedItems.value
                    viewModelScope.launch(Dispatchers.IO) {
                        projectManager.createProject(
                            name = "صورة كاميرا: ${file.nameWithoutExtension}",
                            type = ProjectType.PHOTO,
                            sourceUri = uri.toString(),
                            outputUri = uri.toString(),
                            notes = "التقاط من الكاميرا الاحترافية (${settings.lens.labelAr})"
                        )
                    }
                    _events.tryEmit("تم التقاط الصورة وحفظها: ${file.name}")
                },
                onError = { _events.tryEmit(it) }
            )
            return
        }

        if (fromTeleprompter) {
            _isTeleprompterScrolling.value = true
            if (_teleprompterConfig.value.saveScriptWithRecording && _teleprompterConfig.value.scriptText.isNotBlank()) {
                saveTeleprompterScriptFile()
            }
        }

        val started = cameraController.startVideoRecording(
            withAudio = settings.recordAudio,
            onStarted = {
                _isCameraRecording.value = true
                _isCameraPaused.value = false
                _cameraRecordingElapsedMs.value = 0L
            },
            onDurationTickMs = { ms ->
                _cameraRecordingElapsedMs.value = ms
            },
            onPaused = {
                _isCameraPaused.value = true
                if (fromTeleprompter) _isTeleprompterScrolling.value = false
            },
            onResumed = {
                _isCameraPaused.value = false
                if (fromTeleprompter) _isTeleprompterScrolling.value = true
            },
            onFinalized = { file, uri, durMs ->
                _isCameraRecording.value = false
                _isCameraPaused.value = false
                _cameraRecordingElapsedMs.value = 0L
                if (fromTeleprompter) _isTeleprompterScrolling.value = false
                val item = CameraCapturedItem(
                    id = UUID.randomUUID().toString(),
                    filePath = file.absolutePath,
                    uriString = uri.toString(),
                    isVideo = true,
                    title = if (fromTeleprompter) "ملقن: ${file.name}" else file.name,
                    resolutionLabel = "${settings.resolution.labelAr} • ${settings.fpsRange.label}",
                    durationMs = durMs
                )
                _capturedItems.value = listOf(item) + _capturedItems.value
                viewModelScope.launch(Dispatchers.IO) {
                    projectManager.createProject(
                        name = if (fromTeleprompter) "تصوير بالملقن: ${file.nameWithoutExtension}" else "تصوير كاميرا: ${file.nameWithoutExtension}",
                        type = ProjectType.VIDEO,
                        sourceUri = uri.toString(),
                        outputUri = uri.toString(),
                        notes = "تسجيل ${settings.resolution.labelAr} (${settings.fpsRange.label})"
                    )
                }
                _events.tryEmit("تم حفظ الفيديو في مساحة العمل والمشروعات: ${file.name}")
            },
            onError = { err ->
                _isCameraRecording.value = false
                _isCameraPaused.value = false
                _cameraRecordingElapsedMs.value = 0L
                if (fromTeleprompter) _isTeleprompterScrolling.value = false
                _events.tryEmit(err)
            }
        )
        if (!started && fromTeleprompter) {
            _isTeleprompterScrolling.value = false
        }
    }

    fun togglePauseCameraRecording(syncTeleprompter: Boolean = false) {
        if (!_isCameraRecording.value) return
        if (_isCameraPaused.value) {
            cameraController.resumeRecording()
            if (syncTeleprompter) _isTeleprompterScrolling.value = true
        } else {
            cameraController.pauseRecording()
            if (syncTeleprompter) _isTeleprompterScrolling.value = false
        }
    }

    fun stopCameraRecording() {
        countdownJob?.cancel()
        _timerCountdownSec.value = 0
        cameraController.stopRecording()
        _isTeleprompterScrolling.value = false
    }

    // ==================== 2. Screen Recorder Actions ====================

    fun updateScreenConfig(transform: (ScreenRecorderConfig) -> ScreenRecorderConfig) {
        val next = transform(_screenConfig.value)
        _screenConfig.value = next.copy(
            audioSource = if (next.audioSource in supportedScreenAudioSources) next.audioSource else ScreenRecordAudioSource.NONE,
            fps = if (next.fps in supportedScreenFps) next.fps else (supportedScreenFps.firstOrNull() ?: 30)
        )
    }

    fun startScreenRecordingWithResult(resultCode: Int, data: Intent?) {
        if (data == null) {
            _events.tryEmit("تم إلغاء إذن تسجيل الشاشة.")
            return
        }
        val cfg = _screenConfig.value
        screenRecorderManager.startWithProjectionResult(
            resultCode = resultCode,
            resultData = data,
            config = cfg,
            onStarted = {
                _screenStatus.value = ScreenRecordStatus.RECORDING
                _screenElapsedMs.value = 0L
                startScreenElapsedLoop()
                _events.tryEmit("بدأ تسجيل الشاشة (${cfg.resolution.labelAr})")
            },
            onError = { err ->
                _screenStatus.value = ScreenRecordStatus.IDLE
                _events.tryEmit(err)
            },
            onSystemProjectionStopped = {
                stopAndSaveScreenRecording()
            }
        )
    }

    private fun startScreenElapsedLoop() {
        screenTimerJob?.cancel()
        screenTimerJob = viewModelScope.launch {
            while (isActive && (_screenStatus.value == ScreenRecordStatus.RECORDING || _screenStatus.value == ScreenRecordStatus.PAUSED)) {
                delay(500L)
                if (_screenStatus.value == ScreenRecordStatus.RECORDING) {
                    _screenElapsedMs.value += 500L
                }
            }
        }
    }

    fun togglePauseScreenRecording() {
        when (_screenStatus.value) {
            ScreenRecordStatus.RECORDING -> {
                if (screenRecorderManager.pauseRecording()) {
                    _screenStatus.value = ScreenRecordStatus.PAUSED
                }
            }
            ScreenRecordStatus.PAUSED -> {
                if (screenRecorderManager.resumeRecording()) {
                    _screenStatus.value = ScreenRecordStatus.RECORDING
                }
            }
            else -> Unit
        }
    }

    fun stopAndSaveScreenRecording() {
        if (_screenStatus.value == ScreenRecordStatus.IDLE || _screenStatus.value == ScreenRecordStatus.FINALIZING) return
        _screenStatus.value = ScreenRecordStatus.FINALIZING
        screenTimerJob?.cancel()
        viewModelScope.launch(exceptionHandler) {
            when (val res = screenRecorderManager.stopAndSaveRecording()) {
                is AppResult.Success -> {
                    val file = res.data
                    val uri = Uri.fromFile(file).toString()
                    val durMs = (mediaInspector.inspectMedia(Uri.fromFile(file)) as? AppResult.Success)?.data?.durationMs ?: _screenElapsedMs.value
                    val item = CameraCapturedItem(
                        id = UUID.randomUUID().toString(),
                        filePath = file.absolutePath,
                        uriString = uri,
                        isVideo = true,
                        title = "شاشة: ${file.name}",
                        resolutionLabel = "${_screenConfig.value.resolution.labelAr} • ${_screenConfig.value.fps} FPS",
                        durationMs = durMs
                    )
                    _capturedItems.value = listOf(item) + _capturedItems.value
                    if (_screenConfig.value.autoSaveToWorkspace) {
                        projectManager.createProject(
                            name = "تسجيل شاشة: ${file.nameWithoutExtension}",
                            type = ProjectType.VIDEO,
                            sourceUri = uri,
                            outputUri = uri,
                            notes = "الصوت: ${_screenConfig.value.audioSource.labelAr}"
                        )
                    }
                    _events.tryEmit("تم حفظ تسجيل الشاشة: ${file.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
            _screenStatus.value = ScreenRecordStatus.IDLE
            _screenElapsedMs.value = 0L
        }
    }

    // ==================== 3. Teleprompter Actions ====================

    fun updateTeleprompterConfig(transform: (TeleprompterConfig) -> TeleprompterConfig) {
        _teleprompterConfig.value = transform(_teleprompterConfig.value)
    }

    fun setTeleprompterScrolling(scrolling: Boolean) {
        _isTeleprompterScrolling.value = scrolling
    }

    fun saveTeleprompterScriptFile(): File? {
        val text = _teleprompterConfig.value.scriptText.trim()
        if (text.isEmpty()) {
            _events.tryEmit("اكتب نص الملقن أولاً قبل الحفظ.")
            return null
        }
        return runCatching {
            val f = storageManager.createExportFile("teleprompter_script", "txt")
            f.writeText(text, Charsets.UTF_8)
            _savedScripts.value = listOf(f.name) + _savedScripts.value
            _events.tryEmit("تم حفظ نص الملقن: ${f.name}")
            f
        }.onFailure {
            _events.tryEmit("تعذر حفظ ملف النص.")
        }.getOrNull()
    }

    // ==================== 4 & 5. Multi-Camera Sync & Compositing ====================

    fun addMultiCameraVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _busyMessage.value = "جاري فحص الزوايا المستوردة..."
            try {
                val existing = _multiCamConfig.value.angles.toMutableList()
                for (uri in uris) {
                    if (existing.any { it.uriString == uri.toString() }) continue
                    val report = (mediaInspector.inspectMedia(uri) as? AppResult.Success)?.data
                    val dur = (report?.durationMs ?: 6_000L).coerceAtLeast(800L)
                    val idx = existing.size
                    val name = queryDisplayName(uri) ?: "كاميرا ${idx + 1}"
                    val creationTime = extractVideoCreationTimestampMs(uri)
                    existing.add(
                        MultiCameraAngleClip(
                            id = UUID.randomUUID().toString(),
                            angleLabel = "زاوية ${idx + 1}",
                            uriString = uri.toString(),
                            title = name,
                            durationMs = dur,
                            creationTimeMs = creationTime,
                            layerOrder = idx
                        )
                    )
                }
                val primaryId = _multiCamConfig.value.primaryAudioAngleId ?: existing.firstOrNull()?.id
                _multiCamConfig.value = _multiCamConfig.value.copy(
                    angles = existing,
                    primaryAudioAngleId = primaryId
                )
                if (_selectedAngleId.value == null) _selectedAngleId.value = existing.firstOrNull()?.id
                recomputeMultiCamDurationAndPreview()
                _events.tryEmit("أُضيفت ${uris.size} زاوية إلى استوديو تعدد الكاميرات")
            } finally {
                _isBusy.value = false
                _busyMessage.value = null
            }
        }
    }

    fun addCapturedItemToMultiCam(item: CameraCapturedItem) {
        if (!item.isVideo) {
            _events.tryEmit("يمكن إضافة مقاطع الفيديو فقط إلى تعدد الكاميرات.")
            return
        }
        addMultiCameraVideos(listOf(Uri.parse(item.uriString)))
    }

    fun removeMultiCamAngle(angleId: String) {
        val next = _multiCamConfig.value.angles.filterNot { it.id == angleId }
            .mapIndexed { idx, a -> a.copy(layerOrder = idx) }
        _multiCamConfig.value = _multiCamConfig.value.copy(
            angles = next,
            switchEvents = _multiCamConfig.value.switchEvents.filterNot { it.activeAngleId == angleId },
            primaryAudioAngleId = if (_multiCamConfig.value.primaryAudioAngleId == angleId) next.firstOrNull()?.id else _multiCamConfig.value.primaryAudioAngleId
        )
        if (_selectedAngleId.value == angleId) _selectedAngleId.value = next.firstOrNull()?.id
        recomputeMultiCamDurationAndPreview()
    }

    fun selectMultiCamAngle(angleId: String) {
        _selectedAngleId.value = angleId
    }

    fun setMultiCamLayoutMode(mode: MultiCameraLayoutMode) {
        _multiCamConfig.value = _multiCamConfig.value.copy(layoutMode = mode)
        refreshMultiCamPreviewFrame()
    }

    fun setMultiCamSyncMethod(method: MultiCameraSyncMethod) {
        _multiCamConfig.value = _multiCamConfig.value.copy(syncMethod = method)
    }

    fun runMultiCameraAutoSync() {
        val angles = _multiCamConfig.value.angles
        if (angles.size < 2) {
            _events.tryEmit("استورد زاويتين على الأقل لإجراء المزامنة.")
            return
        }
        when (_multiCamConfig.value.syncMethod) {
            MultiCameraSyncMethod.TIMECODE_METADATA -> {
                val aligned = MultiCameraEngine.estimateOffsetsByCreationTime(angles)
                _multiCamConfig.value = _multiCamConfig.value.copy(angles = aligned)
                recomputeMultiCamDurationAndPreview()
                _events.tryEmit("تمت المزامنة التقديرية بالتوقيت. يمكنك الضبط اليدوي عند الحاجة.")
            }
            MultiCameraSyncMethod.MANUAL_OFFSET -> {
                _events.tryEmit("استخدم منزلق الإزاحة الدقيقة (+/- ms) لكل زاوية.")
            }
            MultiCameraSyncMethod.AUDIO_CORRELATION -> {
                activeTaskJob?.cancel()
                activeTaskJob = viewModelScope.launch(exceptionHandler) {
                    _isBusy.value = true
                    _progress.value = 0.05f
                    _busyMessage.value = "تحليل بصمة الصوت بين الكاميرات..."
                    try {
                        val ref = angles.first()
                        val updated = mutableListOf(ref.copy(syncOffsetMs = 0L, syncConfidence = 1.0f))
                        for (i in 1 until angles.size) {
                            val cand = angles[i]
                            _progress.value = i.toFloat() / angles.size.toFloat()
                            val (offsetMs, conf) = MultiCameraEngine.synchronizeByAudioCrossCorrelation(
                                context = appContext,
                                referenceUri = Uri.parse(ref.uriString),
                                candidateUri = Uri.parse(cand.uriString)
                            )
                            updated.add(cand.copy(syncOffsetMs = offsetMs, syncConfidence = conf))
                        }
                        _multiCamConfig.value = _multiCamConfig.value.copy(angles = updated)
                        recomputeMultiCamDurationAndPreview()
                        _events.tryEmit("تم حساب إزاحة المزامنة الصوتية بنجاح.")
                    } finally {
                        _isBusy.value = false
                        _progress.value = 0f
                        _busyMessage.value = null
                    }
                }
            }
        }
    }

    fun adjustAngleSyncOffset(angleId: String, offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-30_000L, 30_000L)
        _multiCamConfig.value = _multiCamConfig.value.copy(
            angles = _multiCamConfig.value.angles.map {
                if (it.id == angleId) it.copy(syncOffsetMs = clamped) else it
            }
        )
        recomputeMultiCamDurationAndPreview()
    }

    fun moveAngleLayerOrder(angleId: String, moveUp: Boolean) {
        val sorted = _multiCamConfig.value.angles.sortedBy { it.layerOrder }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == angleId }
        if (idx < 0) return
        val target = if (moveUp) idx - 1 else idx + 1
        if (target !in sorted.indices) return
        val item = sorted.removeAt(idx)
        sorted.add(target, item)
        _multiCamConfig.value = _multiCamConfig.value.copy(
            angles = sorted.mapIndexed { newIdx, a -> a.copy(layerOrder = newIdx) }
        )
        refreshMultiCamPreviewFrame()
    }

    fun updateAngleCompositing(angleId: String, transform: (ClipCompositingConfig) -> ClipCompositingConfig) {
        _multiCamConfig.value = _multiCamConfig.value.copy(
            angles = _multiCamConfig.value.angles.map {
                if (it.id == angleId) it.copy(compositing = transform(it.compositing)) else it
            }
        )
        refreshMultiCamPreviewFrame()
    }

    fun toggleAngleMute(angleId: String) {
        _multiCamConfig.value = _multiCamConfig.value.copy(
            angles = _multiCamConfig.value.angles.map {
                if (it.id == angleId) it.copy(isMuted = !it.isMuted) else it
            }
        )
    }

    fun setPrimaryAudioAngle(angleId: String) {
        _multiCamConfig.value = _multiCamConfig.value.copy(primaryAudioAngleId = angleId)
    }

    fun addSwitchCutAtCurrentTime(angleId: String) {
        val t = _multiCamPreviewTimeMs.value.coerceAtLeast(0L)
        val filtered = _multiCamConfig.value.switchEvents
            .filterNot { kotlin.math.abs(it.atTimelineMs - t) < 250L }
            .toMutableList()
        filtered.add(
            MultiCameraSwitchEvent(
                id = UUID.randomUUID().toString(),
                atTimelineMs = t,
                activeAngleId = angleId
            )
        )
        _multiCamConfig.value = _multiCamConfig.value.copy(
            layoutMode = MultiCameraLayoutMode.SINGLE_SWITCHER,
            switchEvents = filtered.sortedBy { it.atTimelineMs }
        )
        refreshMultiCamPreviewFrame()
        _events.tryEmit("تم تسجيل قطع تبديل إلى الزاوية عند ${t}ms")
    }

    fun removeSwitchCut(eventId: String) {
        _multiCamConfig.value = _multiCamConfig.value.copy(
            switchEvents = _multiCamConfig.value.switchEvents.filterNot { it.id == eventId }
        )
        refreshMultiCamPreviewFrame()
    }

    fun seekMultiCamPreview(timeMs: Long) {
        _multiCamPreviewTimeMs.value = timeMs.coerceIn(0L, _multiCamTotalDurationMs.value)
        refreshMultiCamPreviewFrame()
    }

    fun toggleMultiCamPlayback() {
        if (_isMultiCamPlaying.value) {
            _isMultiCamPlaying.value = false
            multiCamPlayJob?.cancel()
            return
        }
        if (_multiCamConfig.value.angles.isEmpty()) return
        _isMultiCamPlaying.value = true
        multiCamPlayJob?.cancel()
        multiCamPlayJob = viewModelScope.launch {
            while (isActive && _isMultiCamPlaying.value) {
                val next = _multiCamPreviewTimeMs.value + 350L
                val maxDur = _multiCamTotalDurationMs.value.coerceAtLeast(1000L)
                _multiCamPreviewTimeMs.value = if (next >= maxDur) 0L else next
                refreshMultiCamPreviewFrame()
                delay(350L)
            }
        }
    }

    private fun recomputeMultiCamDurationAndPreview() {
        val angles = _multiCamConfig.value.angles
        val dur = if (angles.isEmpty()) 10_000L else angles.maxOf { (it.durationMs + it.syncOffsetMs).coerceAtLeast(2_000L) }
        _multiCamTotalDurationMs.value = dur.coerceIn(2_000L, 600_000L)
        if (_multiCamPreviewTimeMs.value > _multiCamTotalDurationMs.value) {
            _multiCamPreviewTimeMs.value = 0L
        }
        refreshMultiCamPreviewFrame()
    }

    fun refreshMultiCamPreviewFrame() {
        val cfg = _multiCamConfig.value
        val playMs = _multiCamPreviewTimeMs.value
        if (cfg.angles.isEmpty()) {
            _multiCamPreviewBitmap.value = null
            return
        }
        multiCamPreviewJob?.cancel()
        multiCamPreviewJob = viewModelScope.launch(Dispatchers.Default) {
            val project = MultiCameraEngine.buildMultiCameraProject(cfg)
            val retrievers = mutableMapOf<String, MediaMetadataRetriever>()
            try {
                val bmp = MultiTrackFrameCompositor.renderFrameAt(
                    project = project,
                    playheadMs = playMs,
                    outWidth = 640,
                    outHeight = 360,
                    includeMainTrackMedia = true,
                    applyColorMaster = false
                ) { clip, localMs ->
                    val uriStr = clip.mediaUri ?: return@renderFrameAt null
                    val r = retrievers.getOrPut(uriStr) {
                        MediaMetadataRetriever().apply {
                            runCatching { setDataSource(appContext, Uri.parse(uriStr)) }
                        }
                    }
                    val srcUs = (clip.trimStartMs + localMs).coerceAtLeast(0L) * 1000L
                    runCatching {
                        val raw = r.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching null
                        if (raw.width > 480) {
                            val s = 480f / raw.width
                            Bitmap.createScaledBitmap(raw, 480, (raw.height * s).roundToInt().coerceAtLeast(48), true)
                                .also { if (it !== raw) raw.recycle() }
                        } else raw
                    }.getOrNull()
                }
                _multiCamPreviewBitmap.value = bmp
            } finally {
                retrievers.values.forEach { runCatching { it.release() } }
            }
        }
    }

    fun buildMultiTrackProjectFromMultiCam(): MultiTrackProjectState {
        return MultiCameraEngine.buildMultiCameraProject(_multiCamConfig.value)
    }

    fun exportMultiCameraVideo() {
        if (_multiCamConfig.value.angles.isEmpty()) {
            _events.tryEmit("استورد زوايا فيديو أولاً قبل التصدير.")
            return
        }
        if (_isBusy.value) return
        _isMultiCamPlaying.value = false
        multiCamPlayJob?.cancel()
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _progress.value = 0f
            _busyMessage.value = "جاري تصدير مشروع تعدد الكاميرات (${_multiCamConfig.value.layoutMode.labelAr})..."
            try {
                val project = MultiCameraEngine.buildMultiCameraProject(_multiCamConfig.value)
                when (val res = multiTrackExporter.exportProject(project) { _progress.value = it }) {
                    is AppResult.Success -> {
                        val outUri = Uri.fromFile(res.data).toString()
                        _lastMultiCamExportedUri.value = outUri
                        projectManager.createProject(
                            name = "تعدد الكاميرات: ${res.data.nameWithoutExtension}",
                            type = ProjectType.VIDEO,
                            sourceUri = _multiCamConfig.value.angles.firstOrNull()?.uriString,
                            outputUri = outUri,
                            notes = "${_multiCamConfig.value.angles.size} كاميرات • ${_multiCamConfig.value.layoutMode.labelAr}"
                        )
                        _events.tryEmit("تم تصدير فيديو تعدد الكاميرات: ${res.data.name}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _isBusy.value = false
                _progress.value = 0f
                _busyMessage.value = null
            }
        }
    }

    // ==================== 6. Privacy Media Cleaner ====================

    fun loadMediaIntoPrivacyCleaner(uri: Uri, forceIsVideo: Boolean? = null) {
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _busyMessage.value = "جاري فحص بيانات EXIF والخصوصية..."
            try {
                val mime = appContext.contentResolver.getType(uri).orEmpty()
                val isVid = forceIsVideo ?: (mime.startsWith("video/") || uri.toString().endsWith(".mp4", true))
                val durMs = if (isVid) {
                    (mediaInspector.inspectMedia(uri) as? AppResult.Success)?.data?.durationMs ?: 5_000L
                } else 0L

                val tags = if (!isVid) {
                    PrivacyMediaCleanerEngine.inspectExifSensitiveTags(appContext, uri)
                } else emptyList()
                _detectedExifTags.value = tags

                cachedPrivacySourceBitmap?.recycle()
                cachedPrivacySourceBitmap = if (isVid) {
                    PrivacyMediaCleanerEngine.extractVideoPreviewFrame(appContext, uri, 0L)
                } else {
                    withContext(Dispatchers.IO) {
                        PrivacyMediaCleanerEngine.decodeBitmapRespectingExif(appContext, uri, maxDimPx = 1200)
                    }
                }
                cachedPrivacyVideoTimeMs = 0L

                _privacyState.value = PrivacyCleanerPreviewState(
                    mediaUri = uri.toString(),
                    isVideo = isVid,
                    durationMs = durMs,
                    previewTimestampMs = 0L,
                    stripLocationAndMetadata = true,
                    regions = emptyList(),
                    lastExifResult = null,
                    exportedOutputUri = null
                )
                _selectedPrivacyRegionId.value = null
                refreshPrivacyLivePreview()
            } finally {
                _isBusy.value = false
                _busyMessage.value = null
            }
        }
    }

    fun toggleStripExifMetadata(strip: Boolean) {
        _privacyState.value = _privacyState.value.copy(stripLocationAndMetadata = strip)
    }

    fun seekPrivacyPreviewTime(timeMs: Long) {
        val state = _privacyState.value
        val uriStr = state.mediaUri ?: return
        if (!state.isVideo) return
        val clamped = timeMs.coerceIn(0L, state.durationMs.coerceAtLeast(0L))
        _privacyState.value = state.copy(previewTimestampMs = clamped)
        privacyPreviewJob?.cancel()
        privacyPreviewJob = viewModelScope.launch(Dispatchers.Default) {
            if (kotlin.math.abs(cachedPrivacyVideoTimeMs - clamped) > 150L || cachedPrivacySourceBitmap == null) {
                val frame = PrivacyMediaCleanerEngine.extractVideoPreviewFrame(appContext, Uri.parse(uriStr), clamped)
                if (frame != null) {
                    cachedPrivacySourceBitmap = frame
                    cachedPrivacyVideoTimeMs = clamped
                }
            }
            val src = cachedPrivacySourceBitmap ?: return@launch
            _privacyPreviewBitmap.value = PrivacyMediaCleanerEngine.renderPrivacyPreviewBitmap(
                source = src,
                regions = _privacyState.value.regions,
                timeMs = clamped
            )
        }
    }

    fun detectPrivacyRegionsOnCurrentFrame() {
        val src = cachedPrivacySourceBitmap
        if (src == null) {
            _events.tryEmit("اختر صورة أو فيديو أولاً.")
            return
        }
        viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _busyMessage.value = "جاري الكشف المحلي عن الوجوه واللوحات وأرقام الهواتف..."
            try {
                val tMs = _privacyState.value.previewTimestampMs
                val detected = withContext(Dispatchers.Default) {
                    PrivacyMediaCleanerEngine.detectAllPrivacyCandidates(appContext, src)
                }
                if (detected.isEmpty()) {
                    _events.tryEmit("لم يتم رصد وجوه أو لوحات تلقائياً في هذه اللقطة؛ يمكنك إضافة منطقة خصوصية يدوياً.")
                    return@launch
                }
                val newRegions = detected.map { (type, box) ->
                    PrivacyRegionTrack(
                        id = UUID.randomUUID().toString(),
                        regionType = type,
                        style = PrivacyBlurStyle.PIXELATE,
                        strength = 0.82f,
                        followMotion = _privacyState.value.isVideo,
                        trackPath = MotionTrackPath(
                            id = UUID.randomUUID().toString(),
                            label = type.labelAr,
                            targetType = when (type) {
                                PrivacyRegionType.FACE -> MotionTrackTargetType.FACE_PRIVACY
                                PrivacyRegionType.LICENSE_PLATE -> MotionTrackTargetType.PLATE_PRIVACY
                                else -> MotionTrackTargetType.CUSTOM_REGION
                            },
                            keyframes = listOf(
                                TrackedKeyframe(
                                    timeMs = tMs,
                                    centerX = box.centerX,
                                    centerY = box.centerY,
                                    widthFrac = box.widthFrac,
                                    heightFrac = box.heightFrac,
                                    confidence = box.confidence,
                                    isManualOverride = true
                                )
                            )
                        )
                    )
                }
                val merged = _privacyState.value.regions + newRegions
                _privacyState.value = _privacyState.value.copy(regions = merged)
                _selectedPrivacyRegionId.value = newRegions.firstOrNull()?.id
                refreshPrivacyLivePreview()
                _events.tryEmit("تم اكتشاف ${newRegions.size} منطقة حساسة (وجوه/لوحات/أرقام).")
            } finally {
                _isBusy.value = false
                _busyMessage.value = null
            }
        }
    }

    fun addManualPrivacyRegion(
        type: PrivacyRegionType = PrivacyRegionType.CUSTOM,
        centerX: Float = 0.5f,
        centerY: Float = 0.5f
    ) {
        if (_privacyState.value.mediaUri == null) {
            _events.tryEmit("اختر صورة أو فيديو أولاً.")
            return
        }
        val region = PrivacyRegionTrack(
            id = UUID.randomUUID().toString(),
            regionType = type,
            style = PrivacyBlurStyle.PIXELATE,
            strength = 0.85f,
            followMotion = _privacyState.value.isVideo,
            trackPath = MotionTrackPath(
                id = UUID.randomUUID().toString(),
                label = type.labelAr,
                targetType = MotionTrackTargetType.CUSTOM_REGION,
                keyframes = listOf(
                    TrackedKeyframe(
                        timeMs = _privacyState.value.previewTimestampMs,
                        centerX = centerX.coerceIn(0.08f, 0.92f),
                        centerY = centerY.coerceIn(0.08f, 0.92f),
                        widthFrac = if (type == PrivacyRegionType.PHONE_NUMBER) 0.34f else 0.24f,
                        heightFrac = if (type == PrivacyRegionType.PHONE_NUMBER) 0.12f else 0.22f,
                        confidence = 1f,
                        isManualOverride = true
                    )
                )
            )
        )
        _privacyState.value = _privacyState.value.copy(regions = _privacyState.value.regions + region)
        _selectedPrivacyRegionId.value = region.id
        refreshPrivacyLivePreview()
    }

    fun selectPrivacyRegion(regionId: String) {
        _selectedPrivacyRegionId.value = regionId
    }

    fun updateSelectedPrivacyRegion(
        style: PrivacyBlurStyle? = null,
        strength: Float? = null,
        centerX: Float? = null,
        centerY: Float? = null,
        widthFrac: Float? = null,
        heightFrac: Float? = null,
        followMotion: Boolean? = null
    ) {
        val targetId = _selectedPrivacyRegionId.value ?: return
        val tMs = _privacyState.value.previewTimestampMs
        _privacyState.value = _privacyState.value.copy(
            regions = _privacyState.value.regions.map { reg ->
                if (reg.id != targetId) return@map reg
                val baseKf = reg.trackPath.sampleAt(tMs) ?: reg.trackPath.keyframes.firstOrNull()
                    ?: TrackedKeyframe(tMs, 0.5f, 0.5f, 0.24f, 0.22f)
                val updatedKf = baseKf.copy(
                    timeMs = if (reg.trackPath.keyframes.size <= 1) tMs else baseKf.timeMs,
                    centerX = (centerX ?: baseKf.centerX).coerceIn(0.05f, 0.95f),
                    centerY = (centerY ?: baseKf.centerY).coerceIn(0.05f, 0.95f),
                    widthFrac = (widthFrac ?: baseKf.widthFrac).coerceIn(0.06f, 0.85f),
                    heightFrac = (heightFrac ?: baseKf.heightFrac).coerceIn(0.05f, 0.85f),
                    isManualOverride = true
                )
                val nextKeyframes = if (reg.trackPath.keyframes.size <= 1) {
                    listOf(updatedKf)
                } else {
                    reg.trackPath.keyframes.map { k ->
                        if (kotlin.math.abs(k.timeMs - tMs) <= 150L) updatedKf.copy(timeMs = k.timeMs) else k
                    }
                }
                reg.copy(
                    style = style ?: reg.style,
                    strength = (strength ?: reg.strength).coerceIn(0.2f, 1.0f),
                    followMotion = followMotion ?: reg.followMotion,
                    trackPath = reg.trackPath.copy(keyframes = nextKeyframes)
                )
            }
        )
        refreshPrivacyLivePreview()
    }

    fun removePrivacyRegion(regionId: String) {
        val remaining = _privacyState.value.regions.filterNot { it.id == regionId }
        _privacyState.value = _privacyState.value.copy(regions = remaining)
        if (_selectedPrivacyRegionId.value == regionId) {
            _selectedPrivacyRegionId.value = remaining.firstOrNull()?.id
        }
        refreshPrivacyLivePreview()
    }

    fun trackPrivacyRegionsAcrossVideo() {
        val state = _privacyState.value
        val uriStr = state.mediaUri ?: return
        if (!state.isVideo || state.regions.isEmpty()) {
            _events.tryEmit("التتبع عبر المشاهد متاح للفيديوهات بعد تحديد منطقة واحدة على الأقل.")
            return
        }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _progress.value = 0.05f
            _busyMessage.value = "جاري تتبع المناطق الحساسة عبر مشاهد الفيديو..."
            try {
                val uri = Uri.parse(uriStr)
                val trackedList = state.regions.mapIndexed { idx, reg ->
                    _progress.value = idx.toFloat() / state.regions.size.toFloat()
                    if (!reg.followMotion) {
                        reg
                    } else {
                        val seed = reg.trackPath.sampleAt(state.previewTimestampMs)
                            ?: reg.trackPath.keyframes.first()
                        val seedBox = NormalizedBoundingBox(
                            centerX = seed.centerX,
                            centerY = seed.centerY,
                            widthFrac = seed.widthFrac,
                            heightFrac = seed.heightFrac
                        )
                        val newPath = motionAnalyzer.trackTargetAcrossVideo(
                            uri = uri,
                            label = reg.regionType.labelAr,
                            targetType = reg.trackPath.targetType,
                            seedBox = seedBox,
                            sampleCount = 30
                        )
                        reg.copy(trackPath = newPath)
                    }
                }
                _privacyState.value = _privacyState.value.copy(regions = trackedList)
                refreshPrivacyLivePreview()
                _events.tryEmit("تم تتبع ${trackedList.size} منطقة بنجاح عبر مشاهد الفيديو — عاينها قبل التصدير!")
            } finally {
                _isBusy.value = false
                _progress.value = 0f
                _busyMessage.value = null
            }
        }
    }

    fun refreshPrivacyLivePreview() {
        val src = cachedPrivacySourceBitmap ?: run {
            _privacyPreviewBitmap.value = null
            return
        }
        val state = _privacyState.value
        privacyPreviewJob?.cancel()
        privacyPreviewJob = viewModelScope.launch(Dispatchers.Default) {
            _privacyPreviewBitmap.value = PrivacyMediaCleanerEngine.renderPrivacyPreviewBitmap(
                source = src,
                regions = state.regions,
                timeMs = state.previewTimestampMs
            )
        }
    }

    fun exportCleanedPrivacyMedia() {
        val state = _privacyState.value
        val uriStr = state.mediaUri ?: run {
            _events.tryEmit("اختر صورة أو فيديو أولاً.")
            return
        }
        if (_isBusy.value) return
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch(exceptionHandler) {
            _isBusy.value = true
            _progress.value = 0f
            _busyMessage.value = if (state.isVideo) "جاري تصدير الفيديو بعد تمويه الخصوصية..." else "جاري تنظيف بيانات GPS/EXIF وحفظ نسخة جديدة..."
            try {
                if (!state.isVideo) {
                    when (
                        val res = PrivacyMediaCleanerEngine.exportCleanPhotoWithStrippedExif(
                            context = appContext,
                            sourceUri = Uri.parse(uriStr),
                            regions = state.regions,
                            stripMetadata = state.stripLocationAndMetadata,
                            storageManager = storageManager
                        )
                    ) {
                        is AppResult.Success -> {
                            val outUri = Uri.fromFile(File(res.data.cleanedFilePath)).toString()
                            _privacyState.value = _privacyState.value.copy(
                                lastExifResult = res.data,
                                exportedOutputUri = outUri
                            )
                            projectManager.createProject(
                                name = "تنظيف خصوصية صورة: ${File(res.data.cleanedFilePath).nameWithoutExtension}",
                                type = ProjectType.PHOTO,
                                sourceUri = uriStr,
                                outputUri = outUri,
                                notes = "إزالة EXIF=${res.data.strippedTagNames.size} • GPS منزوع=${res.data.gpsRemoved}"
                            )
                            _events.tryEmit("تم تصدير صورة نظيفة (${res.data.sanitizedDimensions}) وإزالة ${res.data.strippedTagNames.size} وسم EXIF")
                        }
                        is AppResult.Error -> _events.tryEmit(res.message)
                    }
                } else {
                    when (
                        val res = PrivacyMediaCleanerEngine.exportCleanedVideo(
                            context = appContext,
                            sourceUri = Uri.parse(uriStr),
                            regions = state.regions,
                            onProgress = { _progress.value = it },
                            storageManager = storageManager
                        )
                    ) {
                        is AppResult.Success -> {
                            val outUri = Uri.fromFile(res.data).toString()
                            _privacyState.value = _privacyState.value.copy(exportedOutputUri = outUri)
                            projectManager.createProject(
                                name = "فيديو محمي الخصوصية: ${res.data.nameWithoutExtension}",
                                type = ProjectType.VIDEO,
                                sourceUri = uriStr,
                                outputUri = outUri,
                                notes = "تمويه ${state.regions.size} منطقة حساسة محلياً"
                            )
                            _events.tryEmit("تم تصدير الفيديو بعد تطبيق حماية الخصوصية: ${res.data.name}")
                        }
                        is AppResult.Error -> _events.tryEmit(res.message)
                    }
                }
            } finally {
                _isBusy.value = false
                _progress.value = 0f
                _busyMessage.value = null
            }
        }
    }

    fun cancelActiveTask() {
        activeTaskJob?.cancel()
        _isBusy.value = false
        _progress.value = 0f
        _busyMessage.value = null
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun extractVideoCreationTimestampMs(uri: Uri): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val dateStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) ?: return null
            // MediaMetadataRetriever DATE format is typically yyyyMMdd'T'HHmmss.SSS'Z'
            val clean = dateStr.trim()
            val sdf = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            val base = clean.substringBefore(".").substringBefore("Z")
            sdf.parse(base)?.time
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        countdownJob?.cancel()
        screenTimerJob?.cancel()
        multiCamPlayJob?.cancel()
        multiCamPreviewJob?.cancel()
        privacyPreviewJob?.cancel()
        activeTaskJob?.cancel()
        cameraController.release()
        cachedPrivacySourceBitmap?.recycle()
        cachedPrivacySourceBitmap = null
    }
}
