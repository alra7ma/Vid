package com.vidiohatak.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.platform.SharedLinkPayload
import com.vidiohatak.platform.ShortcutAction
import com.vidiohatak.settings.SettingsViewModel
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.components.CellularConsentDialog
import com.vidiohatak.ui.components.LinkInspectorModal
import com.vidiohatak.ui.components.SmartMediaAnalyzerSheet
import com.vidiohatak.ui.components.VidiohatakLogoMark
import com.vidiohatak.ui.screens.AiStudioScreen
import com.vidiohatak.ui.screens.AutomationScreen
import com.vidiohatak.ui.screens.BackupAndSecurityScreen
import com.vidiohatak.ui.screens.BatchDownloadProScreen
import com.vidiohatak.ui.screens.DownloadsScreen
import com.vidiohatak.ui.screens.DuplicateIntelligenceScreen
import com.vidiohatak.ui.screens.HomeScreen
import com.vidiohatak.ui.screens.NotificationsScreen
import com.vidiohatak.ui.screens.PersonalMediaLibraryScreen
import com.vidiohatak.ui.screens.ProjectsScreen
import com.vidiohatak.ui.screens.SettingsScreen
import com.vidiohatak.ui.screens.SmartLinkInboxScreen
import com.vidiohatak.ui.screens.SplashScreen
import com.vidiohatak.ui.screens.StatsScreen
import com.vidiohatak.ui.screens.StudioHubScreen
import com.vidiohatak.ui.screens.SubtitleStudioScreen
import com.vidiohatak.ui.screens.UltimatePlayerScreen
import com.vidiohatak.ui.screens.aicreator.AiVideoCreatorScreen
import com.vidiohatak.ui.screens.audiostudio.AudioStudioScreen
import com.vidiohatak.ui.screens.camera.ProCameraStudioScreen
import com.vidiohatak.ui.screens.intelligence.SpeechVideoIntelligenceScreen
import com.vidiohatak.ui.screens.multitrack.MultiTrackStudioScreen
import com.vidiohatak.ui.screens.photostudio.PhotoEditingStudioScreen
import com.vidiohatak.ui.screens.photostudio.PhotoToVideoStudioScreen
import com.vidiohatak.ui.screens.separation.AudioSeparationScreen
import com.vidiohatak.ui.screens.videostudio.VideoStudioScreen
import com.vidiohatak.ui.screens.visuallab.VideoEnhancementLabScreen
import com.vidiohatak.ui.theme.VidiohatakTheme
import com.vidiohatak.domain.AssistantActionType
import com.vidiohatak.domain.MediaType
import com.vidiohatak.ui.screens.management.CapabilityCenterScreen
import com.vidiohatak.ui.screens.management.EnhancedProjectsScreen
import com.vidiohatak.ui.screens.management.MediaRecoveryScreen
import com.vidiohatak.ui.screens.management.PrivateVaultScreen
import com.vidiohatak.ui.screens.management.SmartSharingAndLanScreen
import com.vidiohatak.ui.screens.management.SmartStorageScreen
import com.vidiohatak.ui.screens.management.VoiceCommandAndAiAssistantScreen
import com.vidiohatak.ui.screens.management.WorkflowRecipesScreen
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
import kotlinx.coroutines.launch

enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    HOME("الرئيسية", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    DOWNLOADS("التنزيلات", Icons.Filled.Download, Icons.Outlined.Download, "nav_downloads"),
    LIBRARY("مكتبتي", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_library"),
    STUDIO("الاستوديو", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_studio")
}

sealed interface SubRoute {
    data object None : SubRoute
    data object SmartLinkInbox : SubRoute
    data object BatchDownloadPro : SubRoute
    data object Duplicates : SubRoute
    data class Player(
        val uri: String,
        val title: String,
        val isAudio: Boolean,
        val playlistId: String? = null,
        val initialSeekMs: Long? = null
    ) : SubRoute
    data class VideoEditor(val uri: String? = null) : SubRoute
    data class AudioEditor(val uri: String? = null) : SubRoute
    data class AudioSeparation(val uri: String? = null) : SubRoute
    data class PhotoStudio(val uri: String? = null) : SubRoute
    data class PhotoToVideo(val initialUris: List<String> = emptyList()) : SubRoute
    data class VisualLab(
        val uri: String? = null,
        val isVideo: Boolean = true,
        val initialTabIndex: Int = 0
    ) : SubRoute
    data class MultiTrackStudio(val uri: String? = null) : SubRoute
    data class AiVideoCreator(val uri: String? = null) : SubRoute
    data class SpeechVideoIntelligence(val uri: String? = null) : SubRoute
    data class ProCameraStudio(
        val uri: String? = null,
        val initialTabIndex: Int = 0
    ) : SubRoute
    data object SubtitleStudio : SubRoute
    data object AiStudio : SubRoute
    data object Projects : SubRoute
    data object SmartStorage : SubRoute
    data object PrivateVault : SubRoute
    data object MediaRecovery : SubRoute
    data object VoiceAssistant : SubRoute
    data object WorkflowRecipes : SubRoute
    data object SmartSharingLan : SubRoute
    data object CapabilityCenter : SubRoute
    data object Stats : SubRoute
    data object Backup : SubRoute
    data object Automation : SubRoute
    data object Notifications : SubRoute
    data object Settings : SubRoute
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VidiohatakAppRoot(
    mainViewModel: MainAppViewModel,
    libraryViewModel: LibraryAndPlayerViewModel,
    videoStudioViewModel: VideoStudioViewModel,
    photoStudioViewModel: PhotoStudioViewModel,
    audioStudioViewModel: AudioStudioViewModel,
    audioSeparationViewModel: AudioSeparationViewModel,
    visualLabViewModel: VisualLabViewModel,
    multiTrackViewModel: MultiTrackStudioViewModel,
    aiVideoCreatorViewModel: AiVideoCreatorViewModel,
    speechIntelligenceViewModel: SpeechVideoIntelligenceViewModel,
    proCameraViewModel: ProCameraViewModel,
    managementViewModel: ManagementEcosystemViewModel,
    settingsViewModel: SettingsViewModel,
    mediaInspector: MediaInspector,
    storageManager: StorageWorkspaceManager,
    notificationManager: AppNotificationManager,
    incomingSharedPayload: SharedLinkPayload? = null,
    incomingShortcutAction: ShortcutAction? = null,
    launchEventSeq: Int = 0
) {
    val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()
    val notifications by mainViewModel.notifications.collectAsStateWithLifecycle()
    val inboxItems by mainViewModel.inboxItems.collectAsStateWithLifecycle()
    val showInspector by mainViewModel.showInspectorSheet.collectAsStateWithLifecycle()
    val activeReport by mainViewModel.activeInspectionReport.collectAsStateWithLifecycle()
    val isAnalyzingLink by mainViewModel.isAnalyzingLink.collectAsStateWithLifecycle()
    val showMediaAnalyzer by mainViewModel.showMediaAnalyzerSheet.collectAsStateWithLifecycle()
    val activeMediaAnalysis by mainViewModel.activeMediaAnalysis.collectAsStateWithLifecycle()
    val isAnalyzingMedia by mainViewModel.isAnalyzingMedia.collectAsStateWithLifecycle()
    val pendingCellularPrompt by mainViewModel.pendingCellularConfirmation.collectAsStateWithLifecycle()

    val unreadCount = remember(notifications) { notifications.count { !it.isRead } }
    val inboxPendingCount = remember(inboxItems) { inboxItems.count { it.isQueued } }

    var showSplash by remember { mutableStateOf(incomingSharedPayload == null && incomingShortcutAction == null) }
    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var subRoute by remember { mutableStateOf<SubRoute>(SubRoute.None) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mainViewModel.onAppForegroundResume()
                libraryViewModel.refreshLibrary()
                managementViewModel.onAppResumed()
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                managementViewModel.onAppPaused()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(launchEventSeq) {
        if (incomingSharedPayload != null) {
            showSplash = false
            mainViewModel.applyIncomingSharedPayload(incomingSharedPayload)
            currentTab = MainTab.HOME
            subRoute = SubRoute.None
        } else if (incomingShortcutAction != null) {
            showSplash = false
            when (incomingShortcutAction) {
                ShortcutAction.PASTE_AND_DOWNLOAD -> {
                    currentTab = MainTab.HOME
                    subRoute = SubRoute.None
                    mainViewModel.checkClipboardExplicitly(analyzeImmediately = true, downloadIfDirect = true)
                }
                ShortcutAction.CHECK_CLIPBOARD -> {
                    currentTab = MainTab.HOME
                    subRoute = SubRoute.None
                    mainViewModel.checkClipboardExplicitly(analyzeImmediately = true, downloadIfDirect = false)
                }
                ShortcutAction.OPEN_DOWNLOADS -> {
                    currentTab = MainTab.DOWNLOADS
                    subRoute = SubRoute.None
                }
                ShortcutAction.OPEN_LIBRARY -> {
                    currentTab = MainTab.LIBRARY
                    subRoute = SubRoute.None
                }
                ShortcutAction.OPEN_STUDIO -> {
                    currentTab = MainTab.STUDIO
                    subRoute = SubRoute.None
                }
            }
        }
    }

    LaunchedEffect(mainViewModel) {
        mainViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(libraryViewModel) {
        libraryViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(managementViewModel) {
        managementViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun openToolByKey(key: String, uri: String? = null) {
        subRoute = when (key) {
            "inbox" -> SubRoute.SmartLinkInbox
            "batch" -> SubRoute.BatchDownloadPro
            "duplicates" -> SubRoute.Duplicates
            "video" -> SubRoute.VideoEditor(uri)
            "audio" -> SubRoute.AudioEditor(uri)
            "audioseparation" -> SubRoute.AudioSeparation(uri)
            "photo" -> SubRoute.PhotoStudio(uri)
            "phototovideo" -> SubRoute.PhotoToVideo(if (uri != null) listOf(uri) else emptyList())
            "visuallab" -> SubRoute.VisualLab(uri, isVideo = true, initialTabIndex = 0)
            "visualisolation" -> SubRoute.VisualLab(uri, isVideo = true, initialTabIndex = 1)
            "motionprivacy" -> SubRoute.VisualLab(uri, isVideo = true, initialTabIndex = 2)
            "imageai" -> SubRoute.VisualLab(uri, isVideo = false, initialTabIndex = 3)
            "multitrack" -> SubRoute.MultiTrackStudio(uri)
            "aicreator" -> SubRoute.AiVideoCreator(uri)
            "speechintelligence" -> SubRoute.SpeechVideoIntelligence(uri)
            "procamera" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 0)
            "screenrecorder" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 1)
            "teleprompter" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 2)
            "multicamera" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 3)
            "compositing" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 4)
            "privacycleaner" -> SubRoute.ProCameraStudio(uri, initialTabIndex = 5)
            "subtitle" -> SubRoute.SubtitleStudio
            "ai" -> SubRoute.AiStudio
            "projects" -> SubRoute.Projects
            "smartstorage" -> SubRoute.SmartStorage
            "vault" -> SubRoute.PrivateVault
            "recovery" -> SubRoute.MediaRecovery
            "voiceassistant" -> SubRoute.VoiceAssistant
            "recipes" -> SubRoute.WorkflowRecipes
            "sharing" -> SubRoute.SmartSharingLan
            "capabilities" -> SubRoute.CapabilityCenter
            "stats" -> SubRoute.Stats
            "backup" -> SubRoute.Backup
            "automation" -> SubRoute.Automation
            "notifications" -> SubRoute.Notifications
            "settings" -> SubRoute.Settings
            else -> SubRoute.None
        }
    }

    VidiohatakTheme(preferences = preferences) {
        if (showSplash) {
            SplashScreen(onFinished = { showSplash = false })
            return@VidiohatakTheme
        }

        pendingCellularPrompt?.let { actionDesc ->
            CellularConsentDialog(
                actionDescription = actionDesc,
                onProceedCellular = { mainViewModel.confirmCellularDownload(proceedNowOnCellular = true) },
                onSwitchToWifiOnly = { mainViewModel.confirmCellularDownload(proceedNowOnCellular = false) },
                onDismiss = mainViewModel::dismissCellularPrompt
            )
        }

        if (showMediaAnalyzer) {
            SmartMediaAnalyzerSheet(
                analysis = activeMediaAnalysis,
                isLoading = isAnalyzingMedia,
                onDismiss = mainViewModel::dismissMediaAnalyzerSheet,
                onStartDownload = { analysis, quality, audio, priority ->
                    mainViewModel.startSmartDownload(analysis, quality, audio, priority)
                    currentTab = MainTab.DOWNLOADS
                    subRoute = SubRoute.None
                }
            )
        }

        if (showInspector) {
            activeReport?.let { currentReport ->
                LinkInspectorModal(
                    report = currentReport,
                    isLoading = isAnalyzingLink,
                onDismiss = mainViewModel::dismissInspectorSheet,
                onDownload = { report ->
                    mainViewModel.dismissInspectorSheet()
                    mainViewModel.openSmartMediaAnalyzerFromReport(report)
                },
                onOpenQualitySelector = { report ->
                    mainViewModel.dismissInspectorSheet()
                    mainViewModel.openSmartMediaAnalyzerFromReport(report)
                },
                onPlayDirect = { uri, title, isAudio ->
                    mainViewModel.dismissInspectorSheet()
                    subRoute = SubRoute.Player(uri, title, isAudio)
                },
                onAnalyzeWithAi = { report ->
                    mainViewModel.dismissInspectorSheet()
                    mainViewModel.runAiQuery(
                        "حلل تفاصيل هذا الرابط واقترح أفضل أسلوب تعامل قانوني واحترافي معه:\nالعنوان: ${report.title}\nالمنصة: ${report.platform.labelAr}\nالنوع: ${report.contentType.labelAr}\nالرابط: ${report.finalUrl}",
                        deepThinking = true
                    )
                    subRoute = SubRoute.AiStudio
                }
            )
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 700.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (subRoute == SubRoute.None) {
                        TopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    VidiohatakLogoMark(size = 32.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "فيديوهاتك",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { subRoute = SubRoute.VoiceAssistant },
                                    modifier = Modifier.testTag("topbar_voice_button")
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = "الأوامر الصوتية والمساعد")
                                }
                                IconButton(
                                    onClick = { subRoute = SubRoute.SmartLinkInbox },
                                    modifier = Modifier.testTag("topbar_inbox_button")
                                ) {
                                    BadgedBox(
                                        badge = {
                                            if (inboxPendingCount > 0) {
                                                Badge { Text(inboxPendingCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Inbox, contentDescription = "صندوق الروابط الذكي")
                                    }
                                }
                                IconButton(
                                    onClick = { subRoute = SubRoute.Projects },
                                    modifier = Modifier.testTag("topbar_projects_button")
                                ) {
                                    Icon(Icons.Default.FolderCopy, contentDescription = "المشروعات")
                                }
                                IconButton(
                                    onClick = { subRoute = SubRoute.Notifications },
                                    modifier = Modifier.testTag("topbar_notifications_button")
                                ) {
                                    BadgedBox(
                                        badge = {
                                            if (unreadCount > 0) {
                                                Badge { Text(unreadCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Notifications, contentDescription = "الإشعارات")
                                    }
                                }
                                IconButton(
                                    onClick = { subRoute = SubRoute.Settings },
                                    modifier = Modifier.testTag("topbar_settings_button")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = "الإعدادات")
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    }
                },
                bottomBar = {
                    if (subRoute == SubRoute.None && !useNavigationRail) {
                        NavigationBar {
                            MainTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (subRoute == SubRoute.None && useNavigationRail) {
                        NavigationRail {
                            MainTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (val route = subRoute) {
                            SubRoute.None -> when (currentTab) {
                                MainTab.HOME -> HomeScreen(
                                    viewModel = mainViewModel,
                                    preferences = preferences,
                                    onOpenDownloads = { currentTab = MainTab.DOWNLOADS },
                                    onOpenLibrary = { currentTab = MainTab.LIBRARY },
                                    onOpenPlayer = { uri, title, isAudio ->
                                        subRoute = SubRoute.Player(uri, title, isAudio)
                                    },
                                    onOpenTool = { key -> openToolByKey(key) },
                                    onShowMessage = { msg ->
                                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                                MainTab.DOWNLOADS -> DownloadsScreen(
                                    viewModel = mainViewModel,
                                    onPlayFile = { uri, title, isAudio ->
                                        subRoute = SubRoute.Player(uri, title, isAudio)
                                    },
                                    onOpenBatchDownload = { subRoute = SubRoute.BatchDownloadPro }
                                )
                                MainTab.LIBRARY -> PersonalMediaLibraryScreen(
                                    libraryViewModel = libraryViewModel,
                                    onPlayMedia = { uri, title, isAudio, playlistId ->
                                        subRoute = SubRoute.Player(uri, title, isAudio, playlistId)
                                    },
                                    onEditInStudio = { tool, uri -> openToolByKey(tool, uri) },
                                    onOpenDuplicates = { subRoute = SubRoute.Duplicates }
                                )
                                MainTab.STUDIO -> StudioHubScreen(
                                    onOpenTool = { key -> openToolByKey(key) }
                                )
                            }
                            SubRoute.SmartLinkInbox -> SmartLinkInboxScreen(
                                viewModel = mainViewModel,
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.BatchDownloadPro -> BatchDownloadProScreen(
                                viewModel = mainViewModel,
                                onOpenDownloads = {
                                    currentTab = MainTab.DOWNLOADS
                                    subRoute = SubRoute.None
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Duplicates -> DuplicateIntelligenceScreen(
                                libraryViewModel = libraryViewModel,
                                onPlayMedia = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.Player -> UltimatePlayerScreen(
                                mediaUri = route.uri,
                                title = route.title,
                                isAudioOnly = route.isAudio,
                                playlistId = route.playlistId,
                                initialSeekMs = route.initialSeekMs,
                                libraryViewModel = libraryViewModel,
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.VideoEditor -> VideoStudioScreen(
                                initialUri = route.uri,
                                viewModel = videoStudioViewModel,
                                onPlayExportedVideo = { uri, title ->
                                    subRoute = SubRoute.Player(uri, title, false)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.AudioEditor -> AudioStudioScreen(
                                initialUri = route.uri,
                                viewModel = audioStudioViewModel,
                                onPlayExportedAudio = { uri, title ->
                                    subRoute = SubRoute.Player(uri, title, true)
                                },
                                onInsertRecordingIntoVideo = { uri ->
                                    videoStudioViewModel.updateAudio { track ->
                                        track.copy(
                                            voiceoverUri = uri,
                                            voiceoverTitle = "تسجيل استوديو الصوت"
                                        )
                                    }
                                    subRoute = SubRoute.VideoEditor()
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("تم إدراج التسجيل الصوتي في مسار التعليق باستوديو الفيديو")
                                    }
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.AudioSeparation -> AudioSeparationScreen(
                                initialUri = route.uri,
                                viewModel = audioSeparationViewModel,
                                onPlayMedia = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onOpenInAudioStudio = { uri ->
                                    subRoute = SubRoute.AudioEditor(uri)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.PhotoStudio -> PhotoEditingStudioScreen(
                                initialUri = route.uri,
                                viewModel = photoStudioViewModel,
                                onOpenPhotoToVideo = { uris -> subRoute = SubRoute.PhotoToVideo(uris) },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.PhotoToVideo -> PhotoToVideoStudioScreen(
                                initialUris = route.initialUris,
                                viewModel = photoStudioViewModel,
                                onPlayExportedVideo = { uri, title ->
                                    subRoute = SubRoute.Player(uri, title, false)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.VisualLab -> VideoEnhancementLabScreen(
                                initialUri = route.uri,
                                initialIsVideo = route.isVideo,
                                initialTabIndex = route.initialTabIndex,
                                viewModel = visualLabViewModel,
                                onPlayExportedMedia = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.MultiTrackStudio -> MultiTrackStudioScreen(
                                initialUri = route.uri,
                                viewModel = multiTrackViewModel,
                                onPlayExportedVideo = { uri, title ->
                                    subRoute = SubRoute.Player(uri, title, false)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.AiVideoCreator -> AiVideoCreatorScreen(
                                initialUri = route.uri,
                                viewModel = aiVideoCreatorViewModel,
                                onOpenInMultiTrack = { projectState ->
                                    multiTrackViewModel.loadExternalProject(projectState)
                                    subRoute = SubRoute.MultiTrackStudio()
                                },
                                onPlayExportedMedia = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.SpeechVideoIntelligence -> SpeechVideoIntelligenceScreen(
                                initialUri = route.uri,
                                viewModel = speechIntelligenceViewModel,
                                onJumpToPlayer = { uri, title, isAudio, seekMs ->
                                    subRoute = SubRoute.Player(
                                        uri = uri,
                                        title = title,
                                        isAudio = isAudio,
                                        initialSeekMs = seekMs
                                    )
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            is SubRoute.ProCameraStudio -> ProCameraStudioScreen(
                                initialTabIndex = route.initialTabIndex,
                                initialUri = route.uri,
                                viewModel = proCameraViewModel,
                                onOpenInVideoEditor = { uri -> subRoute = SubRoute.VideoEditor(uri) },
                                onOpenInPhotoStudio = { uri -> subRoute = SubRoute.PhotoStudio(uri) },
                                onOpenUriInMultiTrack = { uri -> subRoute = SubRoute.MultiTrackStudio(uri) },
                                onOpenProjectInMultiTrack = { projectState ->
                                    multiTrackViewModel.loadExternalProject(projectState)
                                    subRoute = SubRoute.MultiTrackStudio()
                                },
                                onPlayMedia = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onShowMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.SubtitleStudio -> SubtitleStudioScreen(
                                viewModel = mainViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.AiStudio -> AiStudioScreen(
                                viewModel = mainViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Projects -> EnhancedProjectsScreen(
                                viewModel = managementViewModel,
                                onPlayOutput = { uri, title, isAudio ->
                                    subRoute = SubRoute.Player(uri, title, isAudio)
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.SmartStorage -> SmartStorageScreen(
                                viewModel = managementViewModel,
                                onOpenDuplicates = { subRoute = SubRoute.Duplicates },
                                onOpenVideoCompressor = { subRoute = SubRoute.VideoEditor() },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.PrivateVault -> PrivateVaultScreen(
                                viewModel = managementViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.MediaRecovery -> MediaRecoveryScreen(
                                viewModel = managementViewModel,
                                onOpenMultiTrackRecovered = { subRoute = SubRoute.MultiTrackStudio() },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.VoiceAssistant -> VoiceCommandAndAiAssistantScreen(
                                viewModel = managementViewModel,
                                onExecuteParsedCommand = { cmd ->
                                    val latestVideo = mainViewModel.libraryMedia.value
                                        .firstOrNull { it.mediaType == MediaType.VIDEO }
                                    when (cmd.actionType) {
                                        AssistantActionType.OPEN_LIBRARY -> {
                                            currentTab = MainTab.LIBRARY
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.OPEN_PROJECTS -> {
                                            subRoute = SubRoute.Projects
                                        }
                                        AssistantActionType.CHECK_CLIPBOARD -> {
                                            mainViewModel.checkClipboardExplicitly(analyzeImmediately = true, downloadIfDirect = false)
                                            currentTab = MainTab.HOME
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.ANALYZE_LINK -> {
                                            if (!cmd.parameter.isNullOrBlank()) {
                                                mainViewModel.updateLinkInput(cmd.parameter!!)
                                            }
                                            mainViewModel.analyzeCurrentLink(openInspector = true)
                                            currentTab = MainTab.HOME
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.OPEN_LAST_VIDEO, AssistantActionType.PLAY_LAST_VIDEO -> {
                                            if (latestVideo != null) {
                                                subRoute = SubRoute.Player(latestVideo.uriString, latestVideo.title, false)
                                            } else {
                                                coroutineScope.launch { snackbarHostState.showSnackbar("لا توجد فيديوهات في المكتبة حالياً") }
                                            }
                                        }
                                        AssistantActionType.SEARCH_VIDEO -> {
                                            if (!cmd.parameter.isNullOrBlank()) {
                                                libraryViewModel.updateSearchQuery { it.copy(text = cmd.parameter!!) }
                                            }
                                            currentTab = MainTab.LIBRARY
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.SHOW_LARGE_FILES -> {
                                            subRoute = SubRoute.SmartStorage
                                        }
                                        AssistantActionType.START_ALLOWED_DOWNLOADS -> {
                                            mainViewModel.resumeAllDownloads()
                                            currentTab = MainTab.DOWNLOADS
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.PAUSE_DOWNLOADS -> {
                                            mainViewModel.pauseAllDownloads()
                                            currentTab = MainTab.DOWNLOADS
                                            subRoute = SubRoute.None
                                        }
                                        AssistantActionType.EXTRACT_AUDIO, AssistantActionType.CLEAN_RECORDING -> {
                                            subRoute = SubRoute.AudioEditor(latestVideo?.uriString)
                                        }
                                        AssistantActionType.CREATE_PHOTO_VIDEO -> {
                                            subRoute = SubRoute.PhotoToVideo()
                                        }
                                        AssistantActionType.SEPARATE_VOCALS -> {
                                            subRoute = SubRoute.AudioSeparation(latestVideo?.uriString)
                                        }
                                        AssistantActionType.CREATE_SUBTITLES -> {
                                            subRoute = SubRoute.SpeechVideoIntelligence(latestVideo?.uriString)
                                        }
                                        AssistantActionType.COMPRESS_VIDEO -> {
                                            subRoute = SubRoute.VideoEditor(latestVideo?.uriString)
                                        }
                                        AssistantActionType.UNKNOWN -> {
                                            subRoute = SubRoute.AiStudio
                                        }
                                    }
                                },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.WorkflowRecipes -> WorkflowRecipesScreen(
                                viewModel = managementViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.SmartSharingLan -> SmartSharingAndLanScreen(
                                viewModel = managementViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.CapabilityCenter -> CapabilityCenterScreen(
                                viewModel = managementViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Stats -> StatsScreen(
                                viewModel = mainViewModel,
                                mediaInspector = mediaInspector,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Backup -> BackupAndSecurityScreen(
                                viewModel = mainViewModel,
                                managementViewModel = managementViewModel,
                                onOpenPrivateVault = { subRoute = SubRoute.PrivateVault },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Automation -> AutomationScreen(
                                viewModel = mainViewModel,
                                onOpenWorkflowRecipes = { subRoute = SubRoute.WorkflowRecipes },
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Notifications -> NotificationsScreen(
                                viewModel = mainViewModel,
                                notificationManager = notificationManager,
                                onBack = { subRoute = SubRoute.None }
                            )
                            SubRoute.Settings -> SettingsScreen(
                                settingsViewModel = settingsViewModel,
                                onBack = { subRoute = SubRoute.None }
                            )
                        }
                    }
                }
            }
        }
    }
}
