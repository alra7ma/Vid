package com.example

import android.app.Application
import android.content.Context
import com.vidiohatak.ai.AiVideoDirectorService
import com.vidiohatak.ai.AssistantCommandRouter
import com.vidiohatak.ai.SpeechVideoIntelligenceService
import com.vidiohatak.ai.VidiohatakAiService
import com.vidiohatak.audioeditor.AndroidTtsSynthesizer
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.audioeditor.AudioPcmPreviewPlayer
import com.vidiohatak.audioeditor.AudioProcessor
import com.vidiohatak.audioeditor.AudioSeparationEngine
import com.vidiohatak.audioeditor.ExternalAudioSeparationClient
import com.vidiohatak.audioeditor.OnnxModelManager
import com.vidiohatak.audioeditor.ProAudioRecorder
import com.vidiohatak.audioeditor.StemMixerAndExporter
import com.vidiohatak.automation.AutomationDependencies
import com.vidiohatak.automation.AutomationManager
import com.vidiohatak.automation.WorkflowRecipeEngine
import com.vidiohatak.backup.BackupManager
import com.vidiohatak.data.DataStorePreferencesRepository
import com.vidiohatak.data.RoomAutomationRepository
import com.vidiohatak.data.RoomBackupRepository
import com.vidiohatak.data.RoomDownloadRepository
import com.vidiohatak.data.RoomLinkHistoryRepository
import com.vidiohatak.data.RoomMediaLibraryRepository
import com.vidiohatak.data.RoomNotificationRepository
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.RoomSmartLinkInboxRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.downloader.BatchDownloadPlanner
import com.vidiohatak.downloader.DownloadController
import com.vidiohatak.downloader.DownloaderDependencies
import com.vidiohatak.downloader.SmartMediaAnalyzer
import com.vidiohatak.linkresolver.RealLinkResolver
import com.vidiohatak.linkresolver.SmartLinkImportParser
import com.vidiohatak.media.DeviceCapabilityCenter
import com.vidiohatak.media.MediaIndexingEngine
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.network.LanTransferServerManager
import com.vidiohatak.network.NetworkMonitor
import com.vidiohatak.network.OkHttpClientProvider
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.photostudio.PhotoProcessor
import com.vidiohatak.photostudio.PhotoToVideoEngine
import com.vidiohatak.photostudio.VisionOnnxModelManager
import com.vidiohatak.platform.ClipboardHelper
import com.vidiohatak.platform.MediaStorePublisher
import com.vidiohatak.platform.MediaStoreScanner
import com.vidiohatak.platform.ShareAndCastHelper
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.projects.ProjectWorkspaceCoordinator
import com.vidiohatak.security.KeystoreCryptoManager
import com.vidiohatak.security.PrivateVaultManager
import com.vidiohatak.storage.MediaRecoveryManager
import com.vidiohatak.storage.SmartStorageAnalyzer
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.subtitle.SubtitleProcessor
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.camera.ProCameraSessionController
import com.vidiohatak.camera.ScreenRecorderManager
import com.vidiohatak.videoeditor.SpeechIntelligenceStore
import com.vidiohatak.videoeditor.VideoBatchCutProcessor
import com.vidiohatak.videoeditor.VideoEnhancementLabExporter
import com.vidiohatak.videoeditor.VideoMotionAndStabilizationAnalyzer
import com.vidiohatak.videoeditor.VideoReverseAndFreezeProcessor
import com.vidiohatak.videoeditor.VideoStudioEngine
import com.vidiohatak.videoeditor.VideoTrimProcessor
import com.vidiohatak.videoeditor.VoiceoverRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = VidiohatakDatabase.getInstance(appContext)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val preferencesRepository = DataStorePreferencesRepository(appContext)
    val linkHistoryRepository = RoomLinkHistoryRepository(database.recentLinkDao())
    val smartLinkInboxRepository = RoomSmartLinkInboxRepository(database.smartInboxDao())
    val downloadRepository = RoomDownloadRepository(database.downloadTaskDao(), database.downloadErrorLogDao())
    val projectRepository = RoomProjectRepository(database.studioProjectDao())
    val automationRepository = RoomAutomationRepository(database.automationRuleDao())
    val notificationRepository = RoomNotificationRepository(database.notificationDao())
    val backupRepository = RoomBackupRepository(database.backupRecordDao())
    val mediaLibraryRepository = RoomMediaLibraryRepository(
        metadataDao = database.mediaMetadataDao(),
        categoryDao = database.mediaCategoryDao(),
        bookmarkDao = database.mediaBookmarkDao(),
        playlistDao = database.localPlaylistDao(),
        linkedFolderDao = database.linkedFolderDao()
    )

    val okHttpClient = OkHttpClientProvider.sharedClient
    val networkMonitor = NetworkMonitor(appContext)
    val clipboardHelper = ClipboardHelper(appContext)
    val storageStatsHelper = StorageStatsHelper(appContext)
    val mediaStoreScanner = MediaStoreScanner(appContext)
    val mediaStorePublisher = MediaStorePublisher(appContext)
    val shareAndCastHelper = ShareAndCastHelper(appContext)
    val storageManager = StorageWorkspaceManager(appContext, storageStatsHelper)
    val smartStorageAnalyzer = SmartStorageAnalyzer(appContext, storageManager)
    val mediaRecoveryManager = MediaRecoveryManager(appContext, storageManager)
    val cryptoManager = KeystoreCryptoManager(appContext)
    val privateVaultManager = PrivateVaultManager(appContext, cryptoManager)

    val notificationManager = AppNotificationManager(appContext, notificationRepository)
    val linkResolver = RealLinkResolver(okHttpClient)
    val smartLinkImportParser = SmartLinkImportParser()
    val smartMediaAnalyzer = SmartMediaAnalyzer(okHttpClient, linkResolver, downloadRepository)
    val batchDownloadPlanner = BatchDownloadPlanner(smartLinkImportParser, smartMediaAnalyzer)
    val downloadController = DownloadController(
        context = appContext,
        downloadRepository = downloadRepository,
        preferencesRepository = preferencesRepository,
        storageManager = storageManager
    )

    val mediaInspector = MediaInspector(appContext)
    val deviceCapabilityCenter = DeviceCapabilityCenter(appContext)
    val mediaIndexingEngine = MediaIndexingEngine(appContext, mediaLibraryRepository)
    val videoTrimProcessor = VideoTrimProcessor(appContext, storageManager)
    val videoBatchCutProcessor = VideoBatchCutProcessor(appContext, storageManager)
    val videoReverseAndFreezeProcessor = VideoReverseAndFreezeProcessor(appContext, storageManager)
    val videoStudioEngine = VideoStudioEngine(appContext, storageManager)
    val voiceoverRecorder = VoiceoverRecorder(appContext, storageManager)
    val audioProcessor = AudioProcessor(appContext, storageManager)
    val audioFormatExporter = AudioFormatExporter(appContext, storageManager)
    val proAudioRecorder = ProAudioRecorder(storageManager, audioFormatExporter)
    val ttsSynthesizer = AndroidTtsSynthesizer(appContext, storageManager, audioFormatExporter)
    val audioPreviewPlayer = AudioPcmPreviewPlayer()
    val onnxModelManager = OnnxModelManager(appContext, storageManager, okHttpClient)
    val audioSeparationEngine = AudioSeparationEngine(appContext, storageManager, onnxModelManager)
    val stemMixerAndExporter = StemMixerAndExporter(appContext, storageManager, audioFormatExporter)
    val externalAudioSeparationClient = ExternalAudioSeparationClient(appContext, storageManager, okHttpClient)
    val photoProcessor = PhotoProcessor(appContext, storageManager)
    val photoToVideoEngine = PhotoToVideoEngine(appContext, storageManager)
    val videoMotionAnalyzer = VideoMotionAndStabilizationAnalyzer(appContext)
    val videoEnhancementLabExporter = VideoEnhancementLabExporter(appContext, storageManager)
    val multiTrackVideoExporter = MultiTrackVideoExporter(appContext, storageManager)
    val visionOnnxModelManager = VisionOnnxModelManager(appContext, okHttpClient)
    val subtitleProcessor = SubtitleProcessor(storageManager)
    val aiService = VidiohatakAiService()
    val assistantCommandRouter = AssistantCommandRouter()
    val aiVideoDirectorService = AiVideoDirectorService()
    val speechVideoIntelligenceService = SpeechVideoIntelligenceService()
    val speechIntelligenceStore = SpeechIntelligenceStore(appContext)
    val proCameraSessionController = ProCameraSessionController(appContext, storageManager)
    val screenRecorderManager = ScreenRecorderManager(appContext, storageManager)
    val projectManager = ProjectManager(projectRepository)
    val projectWorkspaceCoordinator = ProjectWorkspaceCoordinator(appContext, projectRepository, storageManager)
    val workflowRecipeEngine = WorkflowRecipeEngine(appContext)
    val lanTransferServerManager = LanTransferServerManager {
        java.io.File(storageManager.downloadsDir, "LAN_Received")
    }
    val backupManager = BackupManager(
        context = appContext,
        cryptoManager = cryptoManager,
        storageManager = storageManager,
        preferencesRepository = preferencesRepository,
        linkHistoryRepository = linkHistoryRepository,
        projectRepository = projectRepository,
        backupRepository = backupRepository,
        mediaLibraryRepository = mediaLibraryRepository,
        automationRepository = automationRepository,
        recipesJsonProvider = { workflowRecipeEngine.exportRecipesJson() },
        recipesJsonRestorer = { workflowRecipeEngine.importRecipesJson(it) }
    )
    val automationManager = AutomationManager(appContext, automationRepository, storageManager)

    init {
        DownloaderDependencies.okHttpClient = okHttpClient
        DownloaderDependencies.downloadRepository = downloadRepository
        DownloaderDependencies.preferencesRepository = preferencesRepository
        DownloaderDependencies.storageManager = storageManager
        DownloaderDependencies.notificationManager = notificationManager
        DownloaderDependencies.downloadController = downloadController
        DownloaderDependencies.mediaStorePublisher = mediaStorePublisher

        notificationManager.privacyHideDetailsProvider = {
            privateVaultManager.shouldHideNotificationDetails()
        }

        AutomationDependencies.storageManager = storageManager
        AutomationDependencies.automationRepository = automationRepository
        AutomationDependencies.notificationManager = notificationManager

        appScope.launch {
            runCatching { mediaLibraryRepository.ensureDefaultCategories() }
            runCatching { automationManager.ensureDefaultRules() }
            runCatching { downloadController.recoverPendingDownloads() }
        }
    }
}

class VidiohatakApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
