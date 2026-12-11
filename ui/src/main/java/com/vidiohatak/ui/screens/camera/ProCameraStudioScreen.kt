package com.vidiohatak.ui.screens.camera

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CameraStudioTab
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.ProCameraViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProCameraStudioScreen(
    initialTabIndex: Int = 0,
    initialUri: String? = null,
    viewModel: ProCameraViewModel,
    onOpenInVideoEditor: (String) -> Unit,
    onOpenInPhotoStudio: (String) -> Unit,
    onOpenUriInMultiTrack: (String) -> Unit,
    onOpenProjectInMultiTrack: (MultiTrackProjectState) -> Unit,
    onPlayMedia: (String, String, Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val hasCameraHardware by viewModel.hasCameraHardware.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val cameraSettings by viewModel.cameraSettings.collectAsStateWithLifecycle()
    val isCameraRecording by viewModel.isCameraRecording.collectAsStateWithLifecycle()
    val isCameraPaused by viewModel.isCameraPaused.collectAsStateWithLifecycle()
    val cameraElapsedMs by viewModel.cameraRecordingElapsedMs.collectAsStateWithLifecycle()
    val countdownSec by viewModel.timerCountdownSec.collectAsStateWithLifecycle()
    val capturedItems by viewModel.capturedItems.collectAsStateWithLifecycle()

    val screenConfig by viewModel.screenConfig.collectAsStateWithLifecycle()
    val screenStatus by viewModel.screenStatus.collectAsStateWithLifecycle()
    val screenElapsedMs by viewModel.screenElapsedMs.collectAsStateWithLifecycle()

    val teleprompterConfig by viewModel.teleprompterConfig.collectAsStateWithLifecycle()
    val isTeleprompterScrolling by viewModel.isTeleprompterScrolling.collectAsStateWithLifecycle()
    val savedScripts by viewModel.savedScripts.collectAsStateWithLifecycle()

    val multiCamConfig by viewModel.multiCamConfig.collectAsStateWithLifecycle()
    val selectedAngleId by viewModel.selectedAngleId.collectAsStateWithLifecycle()
    val multiCamPreviewTimeMs by viewModel.multiCamPreviewTimeMs.collectAsStateWithLifecycle()
    val multiCamTotalDurationMs by viewModel.multiCamTotalDurationMs.collectAsStateWithLifecycle()
    val isMultiCamPlaying by viewModel.isMultiCamPlaying.collectAsStateWithLifecycle()
    val multiCamPreviewBitmap by viewModel.multiCamPreviewBitmap.collectAsStateWithLifecycle()
    val lastMultiCamExportedUri by viewModel.lastMultiCamExportedUri.collectAsStateWithLifecycle()

    val privacyState by viewModel.privacyState.collectAsStateWithLifecycle()
    val selectedPrivacyRegionId by viewModel.selectedPrivacyRegionId.collectAsStateWithLifecycle()
    val detectedExifTags by viewModel.detectedExifTags.collectAsStateWithLifecycle()
    val privacyPreviewBitmap by viewModel.privacyPreviewBitmap.collectAsStateWithLifecycle()

    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val busyMessage by viewModel.busyMessage.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraAndAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraPermission = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    val audioOnlyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPermission) {
            onShowMessage("تم رفض إذن الميكروفون؛ يمكنك تسجيل الشاشة بدون صوت أو منح الإذن.")
        }
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(initialTabIndex, initialUri) {
        viewModel.selectTabIndex(initialTabIndex)
        if (!initialUri.isNullOrBlank()) {
            val uri = Uri.parse(initialUri)
            when (CameraStudioTab.entries.getOrNull(initialTabIndex)) {
                CameraStudioTab.MULTI_CAMERA,
                CameraStudioTab.MULTI_CAM_COMPOSITING -> viewModel.addMultiCameraVideos(listOf(uri))
                CameraStudioTab.PRIVACY_CLEANER -> viewModel.loadMediaIntoPrivacyCleaner(uri)
                else -> Unit
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "استوديو الكاميرا والتصوير الاحترافي",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            activeTab.subtitleAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("pro_camera_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = activeTab.ordinal,
                edgePadding = 12.dp
            ) {
                CameraStudioTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(tab.labelAr, maxLines = 1) },
                        modifier = Modifier.testTag("camera_tab_${tab.name.lowercase()}")
                    )
                }
            }

            if (isBusy) {
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                busyMessage ?: "جاري المعالجة...",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = viewModel::cancelActiveTask) {
                                Text("إلغاء")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        val safeProg = SliderSafety.safeProgressFraction(progress)
                        if (safeProg > 0.01f) {
                            LinearProgressIndicator(progress = { safeProg }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text(
                                Formatters.wrapLtr("${(safeProg * 100).toInt()}%"),
                                style = MaterialTheme.typography.labelSmall
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTab) {
                        CameraStudioTab.PRO_CAMERA -> ProCameraPanel(
                            viewModel = viewModel,
                            lifecycleOwner = lifecycleOwner,
                            previewView = previewView,
                            hasCameraHardware = hasCameraHardware,
                            hasCameraPermission = hasCameraPermission,
                            hasAudioPermission = hasAudioPermission,
                            capabilities = capabilities,
                            settings = cameraSettings,
                            isRecording = isCameraRecording,
                            isPaused = isCameraPaused,
                            elapsedMs = cameraElapsedMs,
                            countdownSec = countdownSec,
                            capturedItems = capturedItems,
                            onRequestCameraPermissions = {
                                cameraAndAudioLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            },
                            onSendToVideoEditor = onOpenInVideoEditor,
                            onSendToMultiTrack = onOpenUriInMultiTrack,
                            onSendToPhotoStudio = onOpenInPhotoStudio,
                            onPlayCaptured = onPlayMedia
                        )

                        CameraStudioTab.SCREEN_RECORDER -> ScreenRecorderPanel(
                            viewModel = viewModel,
                            config = screenConfig,
                            supportedAudioSources = viewModel.supportedScreenAudioSources,
                            supportedFps = viewModel.supportedScreenFps,
                            status = screenStatus,
                            elapsedMs = screenElapsedMs,
                            hasAudioPermission = hasAudioPermission,
                            capturedItems = capturedItems,
                            onRequestAudioPermission = { audioOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onSendToVideoEditor = onOpenInVideoEditor,
                            onSendToMultiTrack = onOpenUriInMultiTrack,
                            onPlayCaptured = onPlayMedia
                        )

                        CameraStudioTab.TELEPROMPTER -> TeleprompterPanel(
                            viewModel = viewModel,
                            lifecycleOwner = lifecycleOwner,
                            previewView = previewView,
                            hasCameraHardware = hasCameraHardware,
                            hasCameraPermission = hasCameraPermission,
                            config = teleprompterConfig,
                            isScrolling = isTeleprompterScrolling,
                            isRecording = isCameraRecording,
                            isPaused = isCameraPaused,
                            elapsedMs = cameraElapsedMs,
                            countdownSec = countdownSec,
                            savedScripts = savedScripts,
                            onRequestCameraPermissions = {
                                cameraAndAudioLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        )

                        CameraStudioTab.MULTI_CAMERA -> MultiCameraStudioAndCompositingPanel(
                            viewModel = viewModel,
                            showCompositingFocus = false,
                            config = multiCamConfig,
                            selectedAngleId = selectedAngleId,
                            previewBitmap = multiCamPreviewBitmap,
                            previewTimeMs = multiCamPreviewTimeMs,
                            totalDurationMs = multiCamTotalDurationMs,
                            isPlaying = isMultiCamPlaying,
                            lastExportedUri = lastMultiCamExportedUri,
                            capturedVideos = capturedItems.filter { it.isVideo },
                            onOpenProjectInMultiTrack = onOpenProjectInMultiTrack,
                            onPlayExportedVideo = { uri, title -> onPlayMedia(uri, title, false) }
                        )

                        CameraStudioTab.MULTI_CAM_COMPOSITING -> MultiCameraStudioAndCompositingPanel(
                            viewModel = viewModel,
                            showCompositingFocus = true,
                            config = multiCamConfig,
                            selectedAngleId = selectedAngleId,
                            previewBitmap = multiCamPreviewBitmap,
                            previewTimeMs = multiCamPreviewTimeMs,
                            totalDurationMs = multiCamTotalDurationMs,
                            isPlaying = isMultiCamPlaying,
                            lastExportedUri = lastMultiCamExportedUri,
                            capturedVideos = capturedItems.filter { it.isVideo },
                            onOpenProjectInMultiTrack = onOpenProjectInMultiTrack,
                            onPlayExportedVideo = { uri, title -> onPlayMedia(uri, title, false) }
                        )

                        CameraStudioTab.PRIVACY_CLEANER -> PrivacyMediaCleanerPanel(
                            viewModel = viewModel,
                            state = privacyState,
                            selectedRegionId = selectedPrivacyRegionId,
                            detectedExifTags = detectedExifTags,
                            previewBitmap = privacyPreviewBitmap,
                            capturedItems = capturedItems,
                            onPlayExportedMedia = onPlayMedia
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
