package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.vidiohatak.platform.ShareIntentParser
import com.vidiohatak.platform.SharedLinkPayload
import com.vidiohatak.platform.ShortcutAction
import com.vidiohatak.settings.SettingsViewModel
import com.vidiohatak.ui.VidiohatakAppRoot
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel
import com.vidiohatak.ui.viewmodel.AudioSeparationViewModel
import com.vidiohatak.ui.viewmodel.AudioStudioViewModel
import com.vidiohatak.ui.viewmodel.LibraryAndPlayerViewModel
import com.vidiohatak.ui.viewmodel.MainAppViewModel
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel
import com.vidiohatak.ui.viewmodel.MultiTrackStudioViewModel
import com.vidiohatak.ui.viewmodel.PhotoStudioViewModel
import com.vidiohatak.ui.viewmodel.ProCameraViewModel
import com.vidiohatak.ui.viewmodel.SpeechVideoIntelligenceViewModel
import com.vidiohatak.ui.viewmodel.VideoStudioViewModel
import com.vidiohatak.ui.viewmodel.VisualLabViewModel

class MainActivity : FragmentActivity() {
    private var incomingSharedPayload by mutableStateOf<SharedLinkPayload?>(null)
    private var incomingShortcutAction by mutableStateOf<ShortcutAction?>(null)
    private var launchEventSeq by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before setContent, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        consumeIntent(intent)

        val container = (application as VidiohatakApplication).container

        val mainViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainAppViewModel(
                        linkResolver = container.linkResolver,
                        linkHistoryRepository = container.linkHistoryRepository,
                        smartLinkInboxRepository = container.smartLinkInboxRepository,
                        smartLinkImportParser = container.smartLinkImportParser,
                        smartMediaAnalyzer = container.smartMediaAnalyzer,
                        batchDownloadPlanner = container.batchDownloadPlanner,
                        preferencesRepository = container.preferencesRepository,
                        downloadRepository = container.downloadRepository,
                        downloadController = container.downloadController,
                        clipboardHelper = container.clipboardHelper,
                        mediaStoreScanner = container.mediaStoreScanner,
                        storageManager = container.storageManager,
                        networkMonitor = container.networkMonitor,
                        mediaInspector = container.mediaInspector,
                        videoTrimProcessor = container.videoTrimProcessor,
                        audioProcessor = container.audioProcessor,
                        photoProcessor = container.photoProcessor,
                        subtitleProcessor = container.subtitleProcessor,
                        aiService = container.aiService,
                        projectManager = container.projectManager,
                        backupManager = container.backupManager,
                        automationManager = container.automationManager,
                        automationRepository = container.automationRepository,
                        notificationRepository = container.notificationRepository,
                        backupRepository = container.backupRepository,
                        notificationManager = container.notificationManager,
                        cryptoManager = container.cryptoManager
                    ) as T
                }
            }
        )[MainAppViewModel::class.java]

        val libraryViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LibraryAndPlayerViewModel(
                        appContext = applicationContext,
                        mediaLibraryRepository = container.mediaLibraryRepository,
                        mediaIndexingEngine = container.mediaIndexingEngine,
                        mediaStoreScanner = container.mediaStoreScanner,
                        storageManager = container.storageManager,
                        downloadRepository = container.downloadRepository,
                        projectManager = container.projectManager,
                        mediaInspector = container.mediaInspector
                    ) as T
                }
            }
        )[LibraryAndPlayerViewModel::class.java]

        val settingsViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(container.preferencesRepository) as T
                }
            }
        )[SettingsViewModel::class.java]

        val videoStudioViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return VideoStudioViewModel(
                        appContext = applicationContext,
                        mediaInspector = container.mediaInspector,
                        storageManager = container.storageManager,
                        projectManager = container.projectManager,
                        batchCutProcessor = container.videoBatchCutProcessor,
                        reverseAndFreezeProcessor = container.videoReverseAndFreezeProcessor,
                        studioEngine = container.videoStudioEngine,
                        voiceoverRecorder = container.voiceoverRecorder
                    ) as T
                }
            }
        )[VideoStudioViewModel::class.java]

        val photoStudioViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PhotoStudioViewModel(
                        appContext = applicationContext,
                        photoProcessor = container.photoProcessor,
                        photoToVideoEngine = container.photoToVideoEngine,
                        storageManager = container.storageManager,
                        projectManager = container.projectManager,
                        mediaInspector = container.mediaInspector,
                        aiService = container.aiService,
                        voiceoverRecorder = container.voiceoverRecorder
                    ) as T
                }
            }
        )[PhotoStudioViewModel::class.java]

        val audioStudioViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AudioStudioViewModel(
                        appContext = applicationContext,
                        formatExporter = container.audioFormatExporter,
                        proRecorder = container.proAudioRecorder,
                        ttsSynthesizer = container.ttsSynthesizer,
                        previewPlayer = container.audioPreviewPlayer,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager
                    ) as T
                }
            }
        )[AudioStudioViewModel::class.java]

        val audioSeparationViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AudioSeparationViewModel(
                        appContext = applicationContext,
                        modelManager = container.onnxModelManager,
                        separationEngine = container.audioSeparationEngine,
                        stemMixer = container.stemMixerAndExporter,
                        externalClient = container.externalAudioSeparationClient,
                        previewPlayer = container.audioPreviewPlayer,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager
                    ) as T
                }
            }
        )[AudioSeparationViewModel::class.java]

        val visualLabViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return VisualLabViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager,
                        photoProcessor = container.photoProcessor,
                        motionAnalyzer = container.videoMotionAnalyzer,
                        labExporter = container.videoEnhancementLabExporter,
                        visionModelManager = container.visionOnnxModelManager,
                        aiService = container.aiService
                    ) as T
                }
            }
        )[VisualLabViewModel::class.java]

        val multiTrackViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MultiTrackStudioViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager,
                        exporter = container.multiTrackVideoExporter
                    ) as T
                }
            }
        )[MultiTrackStudioViewModel::class.java]

        val aiVideoCreatorViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AiVideoCreatorViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager,
                        aiDirectorService = container.aiVideoDirectorService,
                        multiTrackExporter = container.multiTrackVideoExporter,
                        voiceoverRecorder = container.voiceoverRecorder
                    ) as T
                }
            }
        )[AiVideoCreatorViewModel::class.java]

        val speechIntelligenceViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SpeechVideoIntelligenceViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager,
                        subtitleProcessor = container.subtitleProcessor,
                        audioFormatExporter = container.audioFormatExporter,
                        ttsSynthesizer = container.ttsSynthesizer,
                        multiTrackExporter = container.multiTrackVideoExporter,
                        intelligenceService = container.speechVideoIntelligenceService,
                        store = container.speechIntelligenceStore,
                        mediaLibraryRepository = container.mediaLibraryRepository
                    ) as T
                }
            }
        )[SpeechVideoIntelligenceViewModel::class.java]

        val proCameraViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ProCameraViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        mediaInspector = container.mediaInspector,
                        projectManager = container.projectManager,
                        multiTrackExporter = container.multiTrackVideoExporter,
                        motionAnalyzer = container.videoMotionAnalyzer,
                        cameraController = container.proCameraSessionController,
                        screenRecorderManager = container.screenRecorderManager
                    ) as T
                }
            }
        )[ProCameraViewModel::class.java]

        val managementViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ManagementEcosystemViewModel(
                        appContext = applicationContext,
                        storageManager = container.storageManager,
                        smartStorageAnalyzer = container.smartStorageAnalyzer,
                        mediaRecoveryManager = container.mediaRecoveryManager,
                        vaultManager = container.privateVaultManager,
                        projectRepository = container.projectRepository,
                        projectCoordinator = container.projectWorkspaceCoordinator,
                        downloadRepository = container.downloadRepository,
                        preferencesRepository = container.preferencesRepository,
                        mediaLibraryRepository = container.mediaLibraryRepository,
                        workflowRecipeEngine = container.workflowRecipeEngine,
                        assistantCommandRouter = container.assistantCommandRouter,
                        aiService = container.aiService,
                        lanServerManager = container.lanTransferServerManager,
                        shareAndCastHelper = container.shareAndCastHelper,
                        capabilityCenter = container.deviceCapabilityCenter,
                        onnxModelManager = container.onnxModelManager,
                        visionOnnxModelManager = container.visionOnnxModelManager,
                        audioFormatExporter = container.audioFormatExporter,
                        audioProcessor = container.audioProcessor,
                        backupManager = container.backupManager,
                        notificationManager = container.notificationManager,
                        networkMonitor = container.networkMonitor
                    ) as T
                }
            }
        )[ManagementEcosystemViewModel::class.java]

        setContent {
            VidiohatakAppRoot(
                mainViewModel = mainViewModel,
                libraryViewModel = libraryViewModel,
                videoStudioViewModel = videoStudioViewModel,
                photoStudioViewModel = photoStudioViewModel,
                audioStudioViewModel = audioStudioViewModel,
                audioSeparationViewModel = audioSeparationViewModel,
                visualLabViewModel = visualLabViewModel,
                multiTrackViewModel = multiTrackViewModel,
                aiVideoCreatorViewModel = aiVideoCreatorViewModel,
                speechIntelligenceViewModel = speechIntelligenceViewModel,
                proCameraViewModel = proCameraViewModel,
                managementViewModel = managementViewModel,
                settingsViewModel = settingsViewModel,
                mediaInspector = container.mediaInspector,
                storageManager = container.storageManager,
                notificationManager = container.notificationManager,
                incomingSharedPayload = incomingSharedPayload,
                incomingShortcutAction = incomingShortcutAction,
                launchEventSeq = launchEventSeq
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        incomingSharedPayload = ShareIntentParser.extractSharedPayload(intent)
        incomingShortcutAction = ShortcutAction.fromIntent(intent)
        launchEventSeq++
    }
}
