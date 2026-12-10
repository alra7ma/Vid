package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.audioeditor.AudioIntelligenceAnalyzer
import com.vidiohatak.audioeditor.AudioPcmPreviewPlayer
import com.vidiohatak.audioeditor.AudioSeparationEngine
import com.vidiohatak.audioeditor.ExternalAudioSeparationClient
import com.vidiohatak.audioeditor.OnnxModelManager
import com.vidiohatak.audioeditor.StemMixerAndExporter
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioIntelligenceReport
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.DeviceMlCapabilities
import com.vidiohatak.domain.ExternalSeparationServiceConfig
import com.vidiohatak.domain.InstalledSeparationModel
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.domain.SeparationModelSpec
import com.vidiohatak.domain.SeparationQualityMode
import com.vidiohatak.domain.SeparationStemType
import com.vidiohatak.domain.SeparationTaskMode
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

data class PendingExternalUploadConsent(
    val fileName: String,
    val fileSizeDisplay: String,
    val durationDisplay: String,
    val config: ExternalSeparationServiceConfig
)

class AudioSeparationViewModel(
    private val appContext: Context,
    private val modelManager: OnnxModelManager,
    private val separationEngine: AudioSeparationEngine,
    private val stemMixer: StemMixerAndExporter,
    private val externalClient: ExternalAudioSeparationClient,
    private val previewPlayer: AudioPcmPreviewPlayer,
    private val mediaInspector: MediaInspector,
    private val projectManager: ProjectManager
) : ViewModel() {

    private var loadedInitialUri: String? = null
    private var activeJob: Job? = null
    private var downloadJob: Job? = null
    private var cachedStemSampleRate = 44_100
    private var cachedStemPcmMap: Map<String, ShortArray> = emptyMap()

    // ---- Source Audio ----
    private val _sourceUri = MutableStateFlow<String?>(null)
    val sourceUri: StateFlow<String?> = _sourceUri.asStateFlow()

    private val _sourceTitle = MutableStateFlow("")
    val sourceTitle: StateFlow<String> = _sourceTitle.asStateFlow()

    private val _sourceDurationMs = MutableStateFlow(0L)
    val sourceDurationMs: StateFlow<Long> = _sourceDurationMs.asStateFlow()

    private val _sourceSizeBytes = MutableStateFlow(0L)
    val sourceSizeBytes: StateFlow<Long> = _sourceSizeBytes.asStateFlow()

    // ---- Model Catalog & Installed Models ----
    val catalogModels: List<SeparationModelSpec> = modelManager.getCatalog()

    private val _deviceCapabilities = MutableStateFlow(
        runCatching { modelManager.inspectDeviceCapabilities() }
            .getOrDefault(
                DeviceMlCapabilities(
                    supportedAbis = emptyList(),
                    is64Bit = false,
                    totalRamMb = 0L,
                    availableRamMb = 0L,
                    freeStorageMb = 0L,
                    onnxRuntimeVersion = "غير متاح"
                )
            )
    )
    val deviceCapabilities: StateFlow<DeviceMlCapabilities> = _deviceCapabilities.asStateFlow()

    private val _installedModels = MutableStateFlow<List<InstalledSeparationModel>>(emptyList())
    val installedModels: StateFlow<List<InstalledSeparationModel>> = _installedModels.asStateFlow()

    private val _selectedModelId = MutableStateFlow<String?>(null)
    val selectedModelId: StateFlow<String?> = _selectedModelId.asStateFlow()

    private val _downloadingModelId = MutableStateFlow<String?>(null)
    val downloadingModelId: StateFlow<String?> = _downloadingModelId.asStateFlow()

    private val _downloadProgress = MutableStateFlow(0f)
    val downloadProgress: StateFlow<Float> = _downloadProgress.asStateFlow()

    private val _downloadSizeNote = MutableStateFlow("")
    val downloadSizeNote: StateFlow<String> = _downloadSizeNote.asStateFlow()

    // ---- Separation Mode & Quality ----
    private val _taskMode = MutableStateFlow(SeparationTaskMode.VOCAL_REMOVER)
    val taskMode: StateFlow<SeparationTaskMode> = _taskMode.asStateFlow()

    private val _qualityMode = MutableStateFlow(SeparationQualityMode.BALANCED)
    val qualityMode: StateFlow<SeparationQualityMode> = _qualityMode.asStateFlow()

    // ---- Optional External Service ----
    private val _externalConfig = MutableStateFlow(ExternalSeparationServiceConfig())
    val externalConfig: StateFlow<ExternalSeparationServiceConfig> = _externalConfig.asStateFlow()

    private val _useExternalExecution = MutableStateFlow(false)
    val useExternalExecution: StateFlow<Boolean> = _useExternalExecution.asStateFlow()

    private val _pendingUploadConsent = MutableStateFlow<PendingExternalUploadConsent?>(null)
    val pendingUploadConsent: StateFlow<PendingExternalUploadConsent?> = _pendingUploadConsent.asStateFlow()

    // ---- Separated Stems & Mixer ----
    private val _stems = MutableStateFlow<List<SeparatedStemTrack>>(emptyList())
    val stems: StateFlow<List<SeparatedStemTrack>> = _stems.asStateFlow()

    private val _mixerExportFormat = MutableStateFlow(AudioOutputFormat.WAV)
    val mixerExportFormat: StateFlow<AudioOutputFormat> = _mixerExportFormat.asStateFlow()

    private val _activePreviewLabel = MutableStateFlow<String?>(null)
    val activePreviewLabel: StateFlow<String?> = _activePreviewLabel.asStateFlow()

    val isPreviewPlaying: StateFlow<Boolean> = previewPlayer.isPlaying
    val previewProgress: StateFlow<Float> = previewPlayer.playbackProgress

    // ---- Audio Intelligence ----
    private val _intelligenceReport = MutableStateFlow<AudioIntelligenceReport?>(null)
    val intelligenceReport: StateFlow<AudioIntelligenceReport?> = _intelligenceReport.asStateFlow()

    // ---- Status & Exports ----
    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyProgress = MutableStateFlow(0f)
    val busyProgress: StateFlow<Float> = _busyProgress.asStateFlow()

    private val _busyLabel = MutableStateFlow("")
    val busyLabel: StateFlow<String> = _busyLabel.asStateFlow()

    private val _exportedFiles = MutableStateFlow<List<File>>(emptyList())
    val exportedFiles: StateFlow<List<File>> = _exportedFiles.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _isBusy.value = false
        _busyProgress.value = 0f
        _busyLabel.value = ""
        _downloadingModelId.value = null
        _downloadProgress.value = 0f
        _downloadSizeNote.value = ""
        _events.tryEmit("حدث خطأ أثناء العملية: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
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
            _events.tryEmit("تعذر تنفيذ العملية: ${t.localizedMessage ?: t.javaClass.simpleName}")
        } finally {
            if (resetBusyOnFinish) {
                _isBusy.value = false
                _busyProgress.value = 0f
                _busyLabel.value = ""
            }
        }
    }

    init {
        refreshInstalledModels()
    }

    fun loadInitialUriIfNeeded(uriStr: String?) {
        if (uriStr.isNullOrBlank() || uriStr == loadedInitialUri) return
        loadedInitialUri = uriStr
        selectSourceUri(Uri.parse(uriStr))
    }

    fun refreshInstalledModels() {
        launchSafely {
            _deviceCapabilities.value = withContext(Dispatchers.IO) {
                modelManager.inspectDeviceCapabilities()
            }
            val found = modelManager.scanInstalledModels()
            _installedModels.value = found
            val curId = _selectedModelId.value
            if (curId == null || found.none { it.spec.id == curId }) {
                _selectedModelId.value = found.firstOrNull()?.spec?.id
            }
        }
    }

    fun selectSourceUri(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        _sourceUri.value = uri.toString()
        _stems.value = emptyList()
        cachedStemPcmMap = emptyMap()
        _intelligenceReport.value = null
        previewPlayer.stop()

        launchSafely {
            val resolvedName = resolveDisplayName(uri)
            val resolvedSize = resolveFileSize(uri)
            _sourceTitle.value = resolvedName
            _sourceSizeBytes.value = resolvedSize
            val report = mediaInspector.inspectMedia(uri)
            if (report is AppResult.Success) {
                _sourceDurationMs.value = report.data.durationMs
            }
        }
    }

    fun selectInstalledModel(modelId: String) {
        _selectedModelId.value = modelId
    }

    fun setTaskMode(mode: SeparationTaskMode) {
        _taskMode.value = mode
    }

    fun setQualityMode(mode: SeparationQualityMode) {
        _qualityMode.value = mode
    }

    fun setMixerExportFormat(format: AudioOutputFormat) {
        _mixerExportFormat.value = format
    }

    fun setUseExternalExecution(useExternal: Boolean) {
        _useExternalExecution.value = useExternal
    }

    fun updateExternalConfig(transform: (ExternalSeparationServiceConfig) -> ExternalSeparationServiceConfig) {
        _externalConfig.value = transform(_externalConfig.value)
    }

    // ==================== MODEL MANAGEMENT ====================

    fun downloadCatalogModel(spec: SeparationModelSpec) {
        if (_downloadingModelId.value != null) {
            _events.tryEmit("يوجد تنزيل نموذج قيد التقدم بالفعل.")
            return
        }
        downloadJob = launchSafely {
            _downloadingModelId.value = spec.id
            _downloadProgress.value = 0f
            _downloadSizeNote.value = "جارٍ التحضير لتنزيل ${spec.fileName}..."
            try {
                when (
                    val res = modelManager.downloadModel(spec) { downloaded, total ->
                        val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        _downloadProgress.value = frac
                        _downloadSizeNote.value = "${Formatters.formatBytes(downloaded)} / ${Formatters.formatBytes(total)}"
                    }
                ) {
                    is AppResult.Success -> {
                        refreshInstalledModels()
                        _selectedModelId.value = res.data.spec.id
                        _events.tryEmit("تم تثبيت والتحقق من النموذج: ${res.data.spec.displayName}")
                    }
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } finally {
                _downloadingModelId.value = null
                _downloadProgress.value = 0f
                _downloadSizeNote.value = ""
            }
        }
    }

    fun cancelModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadingModelId.value = null
        _downloadProgress.value = 0f
        _downloadSizeNote.value = ""
        _events.tryEmit("تم إلغاء تنزيل النموذج.")
    }

    fun importLocalOnnxModel(uri: Uri) {
        launchSafely(resetBusyOnFinish = true) {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            _isBusy.value = true
            _busyProgress.value = 0.4f
            _busyLabel.value = "فحص ملف ONNX ومصفوفات الإدخال والإخراج..."
            val name = resolveDisplayName(uri)
            when (val res = modelManager.importLocalOnnxModel(uri, name)) {
                is AppResult.Success -> {
                    refreshInstalledModels()
                    _selectedModelId.value = res.data.spec.id
                    _events.tryEmit("تم استيراد والتحقق من النموذج المحلي: ${res.data.spec.fileName}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun deleteInstalledModel(model: InstalledSeparationModel) {
        launchSafely {
            withContext(Dispatchers.IO) {
                modelManager.deleteModel(model)
            }
            refreshInstalledModels()
            _events.tryEmit("تم حذف ملف النموذج ${model.spec.fileName}")
        }
    }

    // ==================== AUDIO SEPARATION ====================

    fun requestSeparationExecution() {
        val uriStr = _sourceUri.value
        if (uriStr.isNullOrBlank()) {
            _events.tryEmit("اختر ملفاً صوتياً أو فيديو أولاً.")
            return
        }

        if (_useExternalExecution.value) {
            val cfg = _externalConfig.value
            val url = cfg.endpointUrl.trim()
            if (!cfg.enabled || (!url.startsWith("https://") && !url.startsWith("http://"))) {
                _events.tryEmit("الخدمة الخارجية غير مهيأة؛ أدخل عنوان الخادم وفعّلها من تبويب النماذج والخادم.")
                return
            }
            _pendingUploadConsent.value = PendingExternalUploadConsent(
                fileName = _sourceTitle.value.ifBlank { "audio_file" },
                fileSizeDisplay = Formatters.formatBytes(_sourceSizeBytes.value),
                durationDisplay = Formatters.formatDuration(_sourceDurationMs.value),
                config = cfg
            )
            return
        }

        val model = _installedModels.value.firstOrNull { it.spec.id == _selectedModelId.value }
            ?: _installedModels.value.firstOrNull()
        if (model == null || !model.isVerifiedOnnx) {
            _events.tryEmit("لا يوجد نموذج فصل مثبت محلياً. هذه الميزة غير متاحة حتى تنزيل أو استيراد نموذج ONNX.")
            return
        }

        executeLocalOnnxSeparation(Uri.parse(uriStr), model)
    }

    fun dismissExternalConsent() {
        _pendingUploadConsent.value = null
    }

    fun confirmAndExecuteExternalSeparation() {
        val consent = _pendingUploadConsent.value ?: return
        _pendingUploadConsent.value = null
        val uriStr = _sourceUri.value ?: return

        activeJob?.cancel()
        activeJob = launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyProgress.value = 0.05f
            _busyLabel.value = "بدء الإرسال للخدمة الخارجية بموافقتك..."
            when (
                val res = externalClient.separateViaExternalEndpoint(
                    config = consent.config,
                    sourceUri = Uri.parse(uriStr),
                    sourceTitle = consent.fileName,
                    taskMode = _taskMode.value,
                    qualityMode = _qualityMode.value,
                    userApprovedUpload = true
                ) { p, msg ->
                    _busyProgress.value = p
                    _busyLabel.value = msg
                }
            ) {
                is AppResult.Success -> onSeparationCompleted(res.data)
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    private fun executeLocalOnnxSeparation(uri: Uri, model: InstalledSeparationModel) {
        activeJob?.cancel()
        previewPlayer.stop()
        activeJob = launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyProgress.value = 0.02f
            _busyLabel.value = "بدء الفصل الصوتي المحلي عبر ${model.spec.displayName}..."
            try {
                when (
                    val res = separationEngine.separateAudio(
                        sourceUri = uri,
                        sourceTitle = _sourceTitle.value.ifBlank { "مقطع صوتي" },
                        installedModel = model,
                        taskMode = _taskMode.value,
                        qualityMode = _qualityMode.value
                    ) { p, msg ->
                        _busyProgress.value = p
                        _busyLabel.value = msg
                    }
                ) {
                    is AppResult.Success -> onSeparationCompleted(res.data)
                    is AppResult.Error -> _events.tryEmit(res.message)
                }
            } catch (_: CancellationException) {
                _events.tryEmit("تم إلغاء عملية الفصل الصوتي.")
            }
        }
    }

    private suspend fun onSeparationCompleted(result: com.vidiohatak.audioeditor.SeparationExecutionResult) {
        _stems.value = result.stems
        val (sr, pcmMap) = stemMixer.loadTrackPcmMap(result.stems)
        cachedStemSampleRate = sr
        cachedStemPcmMap = pcmMap
        _events.tryEmit("تم فصل ${result.stems.size} مسارات بنجاح عبر ${result.modelUsed.spec.displayName}")
    }

    fun cancelActiveOperation() {
        activeJob?.cancel()
        activeJob = null
        _isBusy.value = false
        _busyProgress.value = 0f
        _busyLabel.value = ""
    }

    // ==================== STEM MIXER & EXPORT ====================

    fun updateStemTrack(stemType: SeparationStemType, transform: (SeparatedStemTrack) -> SeparatedStemTrack) {
        _stems.value = _stems.value.map { if (it.stemType == stemType) transform(it) else it }
    }

    fun playSingleStem(track: SeparatedStemTrack) {
        val pcm = cachedStemPcmMap[track.filePath]
        if (pcm == null || pcm.isEmpty()) {
            _events.tryEmit("تعذر تحميل بيانات الصوت لهذا المسار.")
            return
        }
        _activePreviewLabel.value = track.stemType.labelAr
        previewPlayer.playStereoPcm(pcm, cachedStemSampleRate)
    }

    fun playActiveMixedStems() {
        val current = _stems.value
        if (current.isEmpty()) return
        val mixed = stemMixer.mixStemBuffers(current, cachedStemPcmMap)
        if (mixed.isEmpty()) {
            _events.tryEmit("جميع المسارات مكتومة حالياً.")
            return
        }
        _activePreviewLabel.value = "مزيج المسارات النشطة"
        previewPlayer.playStereoPcm(mixed, cachedStemSampleRate)
    }

    fun stopPreviewPlayback() {
        previewPlayer.stop()
        _activePreviewLabel.value = null
    }

    fun exportSingleStem(track: SeparatedStemTrack) {
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ حفظ مسار ${track.stemType.labelAr}..."
            when (val res = stemMixer.saveSingleStem(track, _mixerExportFormat.value)) {
                is AppResult.Success -> {
                    _exportedFiles.value = listOf(res.data) + _exportedFiles.value
                    projectManager.createProject(
                        name = "${track.stemType.labelAr} - ${_sourceTitle.value}",
                        type = ProjectType.AUDIO,
                        sourceUri = _sourceUri.value,
                        outputUri = Uri.fromFile(res.data).toString()
                    )
                    _events.tryEmit("تم حفظ ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun exportMergedStemMix() {
        val current = _stems.value
        if (current.isEmpty()) return
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ دمج المسارات وتصدير المزيج النهائي..."
            when (val res = stemMixer.exportMergedMix(current, _mixerExportFormat.value, title = "مزيج ${_sourceTitle.value}")) {
                is AppResult.Success -> {
                    _exportedFiles.value = listOf(res.data) + _exportedFiles.value
                    projectManager.createProject(
                        name = "مزيج مفصول - ${_sourceTitle.value}",
                        type = ProjectType.AUDIO,
                        sourceUri = _sourceUri.value,
                        outputUri = Uri.fromFile(res.data).toString()
                    )
                    _events.tryEmit("تم تصدير المزيج المدمج: ${res.data.name}")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun exportAllStemsBatch() {
        val current = _stems.value
        if (current.isEmpty()) return
        launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyLabel.value = "جارٍ تصدير جميع المسارات دفعة واحدة..."
            when (val res = stemMixer.exportAllStemsBatch(current, _mixerExportFormat.value)) {
                is AppResult.Success -> {
                    _exportedFiles.value = res.data + _exportedFiles.value
                    res.data.firstOrNull()?.let { first ->
                        projectManager.createProject(
                            name = "تصدير دفعة (${res.data.size} مسارات) - ${_sourceTitle.value}",
                            type = ProjectType.AUDIO,
                            sourceUri = _sourceUri.value,
                            outputUri = Uri.fromFile(first).toString()
                        )
                    }
                    _events.tryEmit("تم تصدير ${res.data.size} مسارات بنجاح دفعة واحدة.")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    // ==================== AUDIO INTELLIGENCE ====================

    fun runAudioIntelligenceAnalysis() {
        val uriStr = _sourceUri.value
        if (uriStr.isNullOrBlank()) {
            _events.tryEmit("اختر ملفاً صوتياً أو فيديو أولاً لتحليل الإيقاع والقص.")
            return
        }
        activeJob?.cancel()
        activeJob = launchSafely(resetBusyOnFinish = true) {
            _isBusy.value = true
            _busyProgress.value = 0.25f
            _busyLabel.value = "تحليل BPM، الإيقاع، الصمت، والتكرارات الموسيقية..."
            try {
                val decoded = withContext(Dispatchers.IO) {
                    AudioCapabilityInspector.decodeToStereoPcm(
                        context = appContext,
                        sourceUri = Uri.parse(uriStr),
                        targetSampleRate = 44_100
                    )
                }
                _busyProgress.value = 0.65f
                val report = withContext(Dispatchers.Default) {
                    AudioIntelligenceAnalyzer.analyze(
                        stereoPcm = decoded.samplesStereo,
                        sampleRate = decoded.sampleRate,
                        sourceTitle = _sourceTitle.value.ifBlank { "ملف صوتي" }
                    )
                }
                _intelligenceReport.value = report
                _events.tryEmit("اكتمل تحليل الذكاء الصوتي (${report.splitSegments.size} أجزاء، ${report.suggestedCuts.size} نقاط قص مقترحة)")
            } catch (_: CancellationException) {
                _events.tryEmit("تم إلغاء تحليل الذكاء الصوتي.")
            } catch (t: Throwable) {
                _events.tryEmit("فشل تحليل الذكاء الصوتي: ${t.localizedMessage ?: "خطأ"}")
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).nameWithoutExtension } ?: "ملف صوتي"
        }
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "ملف وسائط"
    }

    private fun resolveFileSize(uri: Uri): Long {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() } ?: 0L
        }
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        }.getOrNull() ?: 0L
    }

    override fun onCleared() {
        super.onCleared()
        previewPlayer.stop()
        activeJob?.cancel()
        downloadJob?.cancel()
    }
}
