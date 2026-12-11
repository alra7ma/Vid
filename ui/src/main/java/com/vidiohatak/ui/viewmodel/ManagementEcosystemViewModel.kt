package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.ai.AiStreamEvent
import com.vidiohatak.ai.AssistantCommandRouter
import com.vidiohatak.ai.VidiohatakAiService
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.audioeditor.AudioProcessor
import com.vidiohatak.audioeditor.OnnxModelManager
import com.vidiohatak.automation.WorkflowRecipeEngine
import com.vidiohatak.backup.BackupManager
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioMetadataConfig
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.CapabilityItemReport
import com.vidiohatak.domain.DeviceHardwareCapabilities
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.ExtensionPackSpec
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.ParsedAssistantCommand
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.ProjectExtendedMeta
import com.vidiohatak.domain.ProjectLifecycleStatus
import com.vidiohatak.domain.ProjectRepository
import com.vidiohatak.domain.ProjectVersionSnapshot
import com.vidiohatak.domain.RecipeBatchRunResult
import com.vidiohatak.domain.RecipeStepType
import com.vidiohatak.domain.RecoveryScanReport
import com.vidiohatak.domain.SmartStorageAudit
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.domain.SuggestionStatus
import com.vidiohatak.domain.VersionDiffSummary
import com.vidiohatak.domain.WorkflowRecipe
import com.vidiohatak.media.DeviceCapabilityCenter
import com.vidiohatak.media.DuplicateIntelligenceEngine
import com.vidiohatak.network.LanTransferServerManager
import com.vidiohatak.network.NetworkMonitor
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.photostudio.VisionOnnxModelManager
import com.vidiohatak.platform.QrMatrixEncoder
import com.vidiohatak.platform.ShareAndCastHelper
import com.vidiohatak.platform.UsbImportedItem
import com.vidiohatak.projects.PackagedProjectOutcome
import com.vidiohatak.projects.ProjectWorkspaceCoordinator
import com.vidiohatak.security.PrivateVaultManager
import com.vidiohatak.storage.MediaRecoveryManager
import com.vidiohatak.storage.SmartStorageAnalyzer
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ManagementEcosystemViewModel(
    private val appContext: Context,
    private val storageManager: StorageWorkspaceManager,
    private val smartStorageAnalyzer: SmartStorageAnalyzer,
    private val mediaRecoveryManager: MediaRecoveryManager,
    private val vaultManager: PrivateVaultManager,
    private val projectRepository: ProjectRepository,
    private val projectCoordinator: ProjectWorkspaceCoordinator,
    private val downloadRepository: DownloadRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val workflowRecipeEngine: WorkflowRecipeEngine,
    private val assistantCommandRouter: AssistantCommandRouter,
    private val aiService: VidiohatakAiService,
    private val lanServerManager: LanTransferServerManager,
    private val shareAndCastHelper: ShareAndCastHelper,
    private val capabilityCenter: DeviceCapabilityCenter,
    private val onnxModelManager: OnnxModelManager,
    private val visionOnnxModelManager: VisionOnnxModelManager,
    private val audioFormatExporter: AudioFormatExporter,
    private val audioProcessor: AudioProcessor,
    private val backupManager: BackupManager,
    private val notificationManager: AppNotificationManager,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val events = _events.asSharedFlow()

    // 1. Smart Storage
    private val _storageAudit = MutableStateFlow<SmartStorageAudit?>(null)
    val storageAudit: StateFlow<SmartStorageAudit?> = _storageAudit.asStateFlow()

    private val _isScanningStorage = MutableStateFlow(false)
    val isScanningStorage: StateFlow<Boolean> = _isScanningStorage.asStateFlow()

    // 2. Private Vault
    val vaultStatus = vaultManager.status
    val vaultEntries = vaultManager.entries

    // 3. Recovery Center
    private val _recoveryReport = MutableStateFlow<RecoveryScanReport?>(null)
    val recoveryReport: StateFlow<RecoveryScanReport?> = _recoveryReport.asStateFlow()

    // 4. Projects, Versioning & Collaboration
    val projects = projectRepository.projects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val projectExtendedMeta = projectCoordinator.extendedMeta
    val versionsByProject = projectCoordinator.versionsByProject
    val commentsByProject = projectCoordinator.commentsByProject
    val suggestionsByProject = projectCoordinator.suggestionsByProject

    private val _lastPackagedBundle = MutableStateFlow<PackagedProjectOutcome?>(null)
    val lastPackagedBundle: StateFlow<PackagedProjectOutcome?> = _lastPackagedBundle.asStateFlow()

    private val _lastVersionDiff = MutableStateFlow<VersionDiffSummary?>(null)
    val lastVersionDiff: StateFlow<VersionDiffSummary?> = _lastVersionDiff.asStateFlow()

    // 5. Workflow Recipes & Voice Assistant
    val recipes = workflowRecipeEngine.recipes
    private val _lastRecipeResult = MutableStateFlow<RecipeBatchRunResult?>(null)
    val lastRecipeResult: StateFlow<RecipeBatchRunResult?> = _lastRecipeResult.asStateFlow()

    private val _isRunningRecipe = MutableStateFlow(false)
    val isRunningRecipe: StateFlow<Boolean> = _isRunningRecipe.asStateFlow()

    private val _assistantInputText = MutableStateFlow("")
    val assistantInputText: StateFlow<String> = _assistantInputText.asStateFlow()

    private val _pendingCommand = MutableStateFlow<ParsedAssistantCommand?>(null)
    val pendingCommand: StateFlow<ParsedAssistantCommand?> = _pendingCommand.asStateFlow()

    private val _assistantReply = MutableStateFlow<String?>(null)
    val assistantReply: StateFlow<String?> = _assistantReply.asStateFlow()

    // 6. LAN Sharing & USB SAF
    val lanState = lanServerManager.sessionState
    private val _lanQrBitmap = MutableStateFlow<Bitmap?>(null)
    val lanQrBitmap: StateFlow<Bitmap?> = _lanQrBitmap.asStateFlow()

    private val _usbScannedItems = MutableStateFlow<List<UsbImportedItem>>(emptyList())
    val usbScannedItems: StateFlow<List<UsbImportedItem>> = _usbScannedItems.asStateFlow()

    // 7. Capability Center & Hardware Detection
    private val _hardwareCapabilities = MutableStateFlow<DeviceHardwareCapabilities?>(null)
    val hardwareCapabilities: StateFlow<DeviceHardwareCapabilities?> = _hardwareCapabilities.asStateFlow()

    private val _capabilityMatrix = MutableStateFlow<List<CapabilityItemReport>>(emptyList())
    val capabilityMatrix: StateFlow<List<CapabilityItemReport>> = _capabilityMatrix.asStateFlow()

    private val _extensionPacks = MutableStateFlow<List<ExtensionPackSpec>>(emptyList())
    val extensionPacks: StateFlow<List<ExtensionPackSpec>> = _extensionPacks.asStateFlow()

    init {
        viewModelScope.launch {
            projectRepository.projects.collect { list ->
                projectCoordinator.syncWithProjects(list)
            }
        }
        refreshStorageAudit()
        refreshCapabilities()
    }

    // ==================== 1. Smart Storage ====================

    fun refreshStorageAudit(duplicateCount: Int = 0, duplicateSavingsBytes: Long = 0L) {
        viewModelScope.launch {
            _isScanningStorage.value = true
            runCatching {
                val prefs = preferencesRepository.preferences.first()
                smartStorageAnalyzer.analyze(
                    minFreeThresholdMb = prefs.schedulerConfig.minFreeStorageMb,
                    duplicateFilesCount = duplicateCount,
                    duplicatePotentialSavingsBytes = duplicateSavingsBytes
                )
            }.onSuccess { audit ->
                _storageAudit.value = audit
            }.onFailure { err ->
                _events.tryEmit("تعذر تحليل التخزين: ${err.localizedMessage}")
            }
            _isScanningStorage.value = false
        }
    }

    fun cleanTempFilesNow() {
        viewModelScope.launch {
            val freed = smartStorageAnalyzer.cleanTempOnly()
            _events.tryEmit("تم تنظيف الملفات المؤقتة وتحرير ${Formatters.formatBytes(freed)}")
            refreshStorageAudit()
        }
    }

    fun updateMinFreeThresholdMb(mb: Int) {
        viewModelScope.launch {
            val current = preferencesRepository.preferences.first().schedulerConfig
            preferencesRepository.setDownloadSchedulerConfig(current.copy(minFreeStorageMb = mb.coerceIn(50, 4096)))
            _events.tryEmit("تم ضبط الحد الأدنى للمساحة إلى $mb MB")
            refreshStorageAudit()
        }
    }

    // ==================== 2. Private Vault ====================

    fun setupVaultPin(pin: String) {
        viewModelScope.launch {
            when (val res = vaultManager.setPin(pin)) {
                is AppResult.Success -> _events.tryEmit("تم تعيين رمز PIN وحماية الخزنة بنجاح")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun unlockVaultWithPin(pin: String) {
        viewModelScope.launch {
            val ok = vaultManager.verifyAndUnlockWithPin(pin)
            if (ok) {
                _events.tryEmit("تم فتح الخزنة الخاصة")
            } else {
                _events.tryEmit("رمز PIN غير صحيح")
            }
        }
    }

    fun unlockVaultWithBiometric(activity: FragmentActivity) {
        vaultManager.authenticateWithBiometric(activity) { success, errMsg ->
            if (success) {
                _events.tryEmit("تم فتح الخزنة عبر المصادقة الحيوية")
            } else if (!errMsg.isNullOrBlank()) {
                _events.tryEmit(errMsg)
            }
        }
    }

    fun lockVaultNow() {
        vaultManager.lockNow()
        _events.tryEmit("تم قفل الخزنة الخاصة")
    }

    fun onAppPaused() = vaultManager.onAppPaused()
    fun onAppResumed() = vaultManager.onAppResumed()

    fun toggleVaultBiometric(enabled: Boolean) {
        viewModelScope.launch { vaultManager.setBiometricEnabled(enabled) }
    }

    fun setVaultAutoLockMinutes(minutes: Int) {
        viewModelScope.launch { vaultManager.setAutoLockMinutes(minutes) }
    }

    fun toggleHideNotificationDetails(hide: Boolean) {
        viewModelScope.launch { vaultManager.setHideDetailsInNotifications(hide) }
    }

    fun importUriIntoVault(uri: Uri) {
        viewModelScope.launch {
            when (val res = vaultManager.importUriToVault(uri)) {
                is AppResult.Success -> {
                    _events.tryEmit("تم تشفير وإضافة «${res.data.originalName}» للخزنة (AES-256-GCM)")
                    notificationManager.postNotification(
                        title = "إضافة للخزنة",
                        message = res.data.originalName,
                        containsSensitiveMediaInfo = true
                    )
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun exportVaultEntryOut(entryId: String, originalName: String) {
        viewModelScope.launch {
            val dest = File(storageManager.exportsDir, "vault_export_$originalName")
            when (val res = vaultManager.exportEntryToFile(entryId, dest)) {
                is AppResult.Success -> _events.tryEmit("تم فك التشفير والتصدير إلى: ${res.data.name}")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun deleteVaultEntry(entryId: String) {
        viewModelScope.launch {
            when (val res = vaultManager.deleteVaultEntry(entryId)) {
                is AppResult.Success -> _events.tryEmit("تم حذف العنصر المشفر من الخزنة")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    // ==================== 3. Recovery Center ====================

    fun scanRecoveryIssues() {
        viewModelScope.launch {
            val projList = projectRepository.projects.first()
            val dlList = downloadRepository.getAllDownloadsOnce()
            val report = mediaRecoveryManager.scanForRecoverableIssues(projList, dlList)
            _recoveryReport.value = report
        }
    }

    fun attemptRepairMedia(path: String) {
        viewModelScope.launch {
            when (val res = mediaRecoveryManager.attemptSafeVideoRemuxRepair(path)) {
                is AppResult.Success -> {
                    _events.tryEmit("تم توليد نسخة مُعاد تغليفها في: ${res.data.name}")
                    scanRecoveryIssues()
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun deleteTempRecoveryArtifact(path: String) {
        viewModelScope.launch {
            val removed = mediaRecoveryManager.removeTempArtifact(path)
            if (removed) {
                _events.tryEmit("تم مسح المخلفات المؤقتة بنجاح")
                scanRecoveryIssues()
                refreshStorageAudit()
            } else {
                _events.tryEmit("لا يمكن حذف مسار خارج مجلد المؤقتات")
            }
        }
    }

    fun relinkProjectFile(project: StudioProject, newUri: Uri) {
        viewModelScope.launch {
            projectCoordinator.relinkProjectSource(project, newUri.toString())
            _events.tryEmit("تمت إعادة ربط ملف المشروع «${project.name}» بنجاح")
            scanRecoveryIssues()
        }
    }

    // ==================== 4. Projects, Versioning & Collaboration ====================

    fun setProjectStatus(projectId: String, status: ProjectLifecycleStatus) {
        viewModelScope.launch { projectCoordinator.setProjectStatus(projectId, status) }
    }

    fun setProjectCategory(projectId: String, category: String) {
        viewModelScope.launch { projectCoordinator.setProjectCategory(projectId, category) }
    }

    fun renameProject(project: StudioProject, newName: String) {
        viewModelScope.launch {
            when (val res = projectCoordinator.renameProject(project, newName)) {
                is AppResult.Success -> _events.tryEmit("تم تغيير اسم المشروع إلى «${res.data.name}»")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun duplicateProject(project: StudioProject) {
        viewModelScope.launch {
            when (val res = projectCoordinator.duplicateProject(project)) {
                is AppResult.Success -> _events.tryEmit("تم نسخ المشروع إلى «${res.data.name}»")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun deleteProjectKeepOriginalMedia(projectId: String) {
        viewModelScope.launch {
            projectCoordinator.deleteProjectOnly(projectId)
            _events.tryEmit("تم حذف سجل المشروع فقط مع بقاء ملفات الوسائط الأصلية كما هي")
        }
    }

    fun packageProject(project: StudioProject) {
        viewModelScope.launch {
            when (val res = projectCoordinator.packageProjectBundle(project)) {
                is AppResult.Success -> {
                    _lastPackagedBundle.value = res.data
                    val warnText = if (res.data.warnings.isNotEmpty()) " (مع تحذيرات نقص بعض الملفات)" else ""
                    _events.tryEmit("تم تجميع الحزمة: ${res.data.zipFile.name}$warnText")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun saveProjectVersion(project: StudioProject, tag: String, notes: String) {
        viewModelScope.launch {
            val snap = projectCoordinator.saveVersionSnapshot(project, tag, notes)
            _events.tryEmit("تم حفظ الإصدار «${snap.versionTag}» للمشروع")
        }
    }

    fun compareProjectVersions(older: ProjectVersionSnapshot, newer: ProjectVersionSnapshot) {
        _lastVersionDiff.value = projectCoordinator.compareVersions(older, newer)
    }

    fun restoreVersionSafeCopy(project: StudioProject, snapshot: ProjectVersionSnapshot) {
        viewModelScope.launch {
            when (val res = projectCoordinator.restoreVersionNonDestructive(project, snapshot, createNewCopy = true)) {
                is AppResult.Success -> _events.tryEmit("تمت استعادة الإصدار في نسخة مستقلة: «${res.data.name}»")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun addCollaborationComment(projectId: String, author: String, timestampSec: Long, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            projectCoordinator.addComment(projectId, author, timestampSec * 1000L, text)
            _events.tryEmit("تمت إضافة تعليق المراجعة")
        }
    }

    fun deleteCollaborationComment(commentId: String) {
        viewModelScope.launch { projectCoordinator.deleteComment(commentId) }
    }

    fun addCollaborationSuggestion(projectId: String, author: String, timestampSec: Long, proposal: String) {
        if (proposal.isBlank()) return
        viewModelScope.launch {
            projectCoordinator.addSuggestion(projectId, author, timestampSec * 1000L, proposal)
            _events.tryEmit("تمت إضافة مقترح التعديل")
        }
    }

    fun updateSuggestionStatus(id: String, status: SuggestionStatus) {
        viewModelScope.launch { projectCoordinator.setSuggestionStatus(id, status) }
    }

    // ==================== 5. Voice/AI Assistant & Workflow Recipes ====================

    fun updateAssistantInput(text: String) {
        _assistantInputText.value = text
    }

    fun submitVoiceOrTextCommand(rawText: String) {
        val clean = rawText.trim()
        if (clean.isBlank()) {
            _events.tryEmit("يرجى إدخال أمر أو نطقه عبر زر الميكروفون")
            return
        }
        _assistantInputText.value = clean
        val parsed = assistantCommandRouter.parseCommand(clean)
        _pendingCommand.value = parsed
        _assistantReply.value = null
    }

    fun clearPendingCommand() {
        _pendingCommand.value = null
    }

    fun askAiGeneralFallback(query: String) {
        viewModelScope.launch {
            aiService.streamPrompt(query, deepThinking = false).collect { event ->
                when (event) {
                    is AiStreamEvent.Loading -> _assistantReply.value = "جاري استشارة المساعد الذكي..."
                    is AiStreamEvent.Streaming -> _assistantReply.value = event.text
                    is AiStreamEvent.Completed -> _assistantReply.value = event.text
                    is AiStreamEvent.Error -> _assistantReply.value = event.message
                }
            }
        }
    }

    fun saveCustomRecipe(name: String, desc: String, steps: List<RecipeStepType>, format: String) {
        viewModelScope.launch {
            when (val res = workflowRecipeEngine.saveCustomRecipe(name, desc, steps, format)) {
                is AppResult.Success -> _events.tryEmit("تم حفظ الوصفة: ${res.data.name}")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun deleteCustomRecipe(id: String) {
        viewModelScope.launch { workflowRecipeEngine.deleteRecipe(id) }
    }

    fun runBatchRecipe(recipe: WorkflowRecipe, uris: List<Uri>, confirmedByUser: Boolean) {
        viewModelScope.launch {
            _isRunningRecipe.value = true
            val result = workflowRecipeEngine.executeBatch(recipe, uris, confirmedByUser) { rec, uri, idx ->
                executeSingleRecipeStepPipeline(rec, uri, idx)
            }
            _lastRecipeResult.value = result
            _isRunningRecipe.value = false
            _events.tryEmit("انتهت الوصفة: نجح ${result.processedCount} وتعذر ${result.failedCount}")
        }
    }

    private suspend fun executeSingleRecipeStepPipeline(
        recipe: WorkflowRecipe,
        uri: Uri,
        idx: Int
    ): AppResult<File> = withContext(Dispatchers.IO) {
        return@withContext when {
            recipe.steps.contains(RecipeStepType.EXTRACT_AUDIO) -> {
                val decoded = runCatching {
                    AudioCapabilityInspector.decodeToStereoPcm(appContext, uri, 0L, null, 44_100)
                }.getOrElse { err ->
                    return@withContext AppResult.Error("تعذر فك مسار الصوت: ${err.localizedMessage}")
                }
                val pcm = if (recipe.steps.contains(RecipeStepType.NORMALIZE_AUDIO)) {
                    normalizeStereoPcm(decoded.samplesStereo)
                } else {
                    decoded.samplesStereo
                }
                val fmt = if (recipe.targetOutputFormat.equals("mp3", true)) {
                    val mp3Supported = AudioCapabilityInspector.inspectSupportedFormats()
                        .firstOrNull { it.format == AudioOutputFormat.MP3 }?.supported == true
                    if (mp3Supported) AudioOutputFormat.MP3 else AudioOutputFormat.M4A
                } else {
                    AudioOutputFormat.M4A
                }
                audioFormatExporter.exportStereoPcm(
                    stereoPcm = pcm,
                    sampleRate = decoded.sampleRate,
                    format = fmt,
                    bitrateKbps = 192,
                    outputPrefix = "recipe_${idx + 1}",
                    metadata = AudioMetadataConfig(title = "وصفة ${recipe.name}")
                )
            }
            recipe.steps.contains(RecipeStepType.ENHANCE_VOICE) || recipe.steps.contains(RecipeStepType.BOOST_SPEECH) -> {
                val decoded = runCatching {
                    AudioCapabilityInspector.decodeToStereoPcm(appContext, uri, 0L, null, 44_100)
                }.getOrElse { err ->
                    return@withContext AppResult.Error("تعذر قراءة الملف الصوتي: ${err.localizedMessage}")
                }
                val enhanced = normalizeStereoPcm(decoded.samplesStereo)
                audioFormatExporter.exportStereoPcm(
                    stereoPcm = enhanced,
                    sampleRate = decoded.sampleRate,
                    format = AudioOutputFormat.M4A,
                    bitrateKbps = 192,
                    outputPrefix = "voice_clean_${idx + 1}"
                )
            }
            else -> {
                audioProcessor.extractOrTrimAudio(
                    sourceUri = uri,
                    outputPrefix = "recipe_item_${idx + 1}"
                )
            }
        }
    }

    private fun normalizeStereoPcm(pcm: ShortArray): ShortArray {
        var peak = 1
        for (s in pcm) {
            val a = kotlin.math.abs(s.toInt())
            if (a > peak) peak = a
        }
        val gain = (29000f / peak.toFloat()).coerceIn(0.5f, 3.5f)
        return ShortArray(pcm.size) { i ->
            (pcm[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    // ==================== 6. Sharing, LAN Transfer, Cast & USB ====================

    fun startLanSession() {
        val started = lanServerManager.startSession()
        val url = lanServerManager.sessionState.value.serverUrl
        _lanQrBitmap.value = url?.let { QrMatrixEncoder.encodeToBitmap(it, 520) }
        if (started) {
            _events.tryEmit("بدأت جلسة النقل المحلي: $url")
        } else {
            _events.tryEmit("تعذر تشغيل جلسة الشبكة المحلية")
        }
    }

    fun stopLanSession() {
        lanServerManager.stopSession()
        _lanQrBitmap.value = null
        _events.tryEmit("تم إغلاق جلسة الشبكة المحلية")
    }

    fun addLocalFileToLan(uri: Uri) {
        viewModelScope.launch {
            val file = storageManager.copyUriToTempFile(uri)
            if (file != null) {
                val mime = appContext.contentResolver.getType(uri) ?: "application/octet-stream"
                lanServerManager.addSharedFile(file, mime)
                _events.tryEmit("تمت إضافة ${file.name} لقائمة المشاركة المحلية")
            } else {
                _events.tryEmit("تعذر قراءة الملف المختار")
            }
        }
    }

    fun removeLanSharedFile(id: String) = lanServerManager.removeSharedFile(id)
    fun approveLanClient(ip: String) = lanServerManager.approveClient(ip)
    fun rejectLanClient(ip: String) = lanServerManager.rejectClient(ip)

    fun shareFileViaSystem(file: File, mimeType: String = "*/*") {
        runCatching { appContext.startActivity(shareAndCastHelper.buildShareFileIntent(file, mimeType)) }
            .onFailure { _events.tryEmit("تعذر فتح قائمة المشاركة") }
    }

    fun shareTextViaSystem(subject: String, text: String) {
        runCatching { appContext.startActivity(shareAndCastHelper.buildShareTextIntent(subject, text)) }
            .onFailure { _events.tryEmit("تعذر فتح قائمة المشاركة") }
    }

    fun openCastSettings() {
        if (!shareAndCastHelper.openSystemCastSettings()) {
            _events.tryEmit("تعذر فتح إعدادات البث على هذا الجهاز")
        }
    }

    fun scanUsbTree(treeUri: Uri) {
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { shareAndCastHelper.scanExternalSafTreeForMedia(treeUri) }
            _usbScannedItems.value = found
            _events.tryEmit("تم فحص المجلد الخارجي: تم العثور على ${found.size} ملفاً")
        }
    }

    fun importUsbItemToWorkspace(item: UsbImportedItem) {
        viewModelScope.launch {
            val uri = Uri.parse(item.uriString)
            val dest = storageManager.createDownloadFile(item.name)
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            if (copied) {
                _events.tryEmit("تم استيراد ${item.name} بأمان دون تعديل ملفات وحدة USB")
            } else {
                _events.tryEmit("تعذر استيراد ${item.name}")
            }
        }
    }

    // ==================== 7. Backup SAF Sync & Capability Center ====================

    fun backupToSafFolder(treeUri: Uri, encrypt: Boolean) {
        viewModelScope.launch {
            when (val res = backupManager.createBackupToUri(null, encrypt, targetSafFolderTreeUri = treeUri)) {
                is AppResult.Success -> _events.tryEmit("تمت المزامنة إلى المجلد المختار: ${res.data.fileName}")
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun refreshCapabilities() {
        viewModelScope.launch {
            val hw = capabilityCenter.detectHardwareCapabilities(vaultManager.isBiometricAvailable())
            val audioReady = withContext(Dispatchers.IO) { onnxModelManager.scanInstalledModels().isNotEmpty() }
            val visionReady = withContext(Dispatchers.IO) { visionOnnxModelManager.scanInstalledModels().isNotEmpty() }
            val hasNet = networkMonitor.isCurrentlyConnected()
            val matrix = capabilityCenter.inspectCapabilityMatrix(
                hw = hw,
                audioModelInstalled = audioReady,
                visionModelInstalled = visionReady,
                hasInternet = hasNet,
                hasCameraPermission = true,
                hasMicPermission = true
            )
            val packs = capabilityCenter.getExtensionPacksCatalog(hw, audioReady, visionReady)
            _hardwareCapabilities.value = hw
            _capabilityMatrix.value = matrix
            _extensionPacks.value = packs
        }
    }

    fun installExtensionPack(pack: ExtensionPackSpec) {
        viewModelScope.launch {
            val hw = _hardwareCapabilities.value ?: return@launch
            if (hw.freeStorageMb < pack.requiredFreeMb) {
                _events.tryEmit("المساحة المتاحة (${hw.freeStorageMb} MB) أقل من المطلوب (${pack.requiredFreeMb} MB)")
                return@launch
            }
            withContext(Dispatchers.IO) {
                capabilityCenter.installPackManifest(pack)
            }
            _events.tryEmit("تم تفعيل وتجهيز «${pack.titleAr}»")
            refreshCapabilities()
        }
    }

    override fun onCleared() {
        super.onCleared()
        lanServerManager.stopSession()
    }
}
