package com.vidiohatak.ui.screens.aicreator

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AiCreatorSubStudio
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiVideoCreatorScreen(
    initialUri: String?,
    viewModel: AiVideoCreatorViewModel,
    onOpenInMultiTrack: (MultiTrackProjectState) -> Unit,
    onPlayExportedMedia: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current

    LaunchedEffect(initialUri) {
        viewModel.loadInitialMediaIfNeeded(initialUri)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    val activeStudio by viewModel.activeSubStudio.collectAsStateWithLifecycle()
    val automaticConfig by viewModel.automaticConfig.collectAsStateWithLifecycle()
    val directorPrompt by viewModel.directorPrompt.collectAsStateWithLifecycle()
    val directorPlan by viewModel.directorPlan.collectAsStateWithLifecycle()
    val selectedGenModule by viewModel.selectedGenModule.collectAsStateWithLifecycle()
    val cloudConsentAccepted by viewModel.cloudAiConsentAccepted.collectAsStateWithLifecycle()
    val generatedScenes by viewModel.generatedScenes.collectAsStateWithLifecycle()
    val imageToVideoUri by viewModel.imageToVideoUri.collectAsStateWithLifecycle()
    val autoMontageStyle by viewModel.autoMontageStyle.collectAsStateWithLifecycle()
    val autoMontageReport by viewModel.autoMontageReport.collectAsStateWithLifecycle()
    val beatSyncAnalysis by viewModel.beatSyncAnalysis.collectAsStateWithLifecycle()
    val shortCandidates by viewModel.shortCandidates.collectAsStateWithLifecycle()
    val selectedShortId by viewModel.selectedShortId.collectAsStateWithLifecycle()
    val shortFocusBitmap by viewModel.shortFocusBitmap.collectAsStateWithLifecycle()
    val documentaryConfig by viewModel.documentaryConfig.collectAsStateWithLifecycle()
    val adConfig by viewModel.adConfig.collectAsStateWithLifecycle()
    val presentationConfig by viewModel.presentationConfig.collectAsStateWithLifecycle()
    val thumbnailConfig by viewModel.thumbnailConfig.collectAsStateWithLifecycle()
    val thumbnailCandidates by viewModel.thumbnailCandidates.collectAsStateWithLifecycle()

    val previewProject by viewModel.previewProject.collectAsStateWithLifecycle()
    val previewBitmap by viewModel.previewBitmap.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val progressLabel by viewModel.progressLabel.collectAsStateWithLifecycle()
    val exportProgress by viewModel.exportProgress.collectAsStateWithLifecycle()
    val lastExportedFile by viewModel.lastExportedFile.collectAsStateWithLifecycle()
    val lastBatchFiles by viewModel.lastBatchFiles.collectAsStateWithLifecycle()
    val lastThumbnailFile by viewModel.lastThumbnailFile.collectAsStateWithLifecycle()
    val isRecordingVoiceover by viewModel.isRecordingVoiceover.collectAsStateWithLifecycle()

    // Photo/Video Pickers (Zero-Permission Android Photo Picker + OpenDocument for audio)
    var pendingSingleImageTarget by remember { mutableStateOf<((Uri) -> Unit)?>(null) }
    var pendingSingleVideoTarget by remember { mutableStateOf<((Uri) -> Unit)?>(null) }
    var pendingAudioTarget by remember { mutableStateOf<((Uri) -> Unit)?>(null) }
    var pendingVoiceoverSlideId by remember { mutableStateOf<String?>(null) }

    val multiMediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addMediaAssets(uris)
    }

    val singleImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingSingleImageTarget?.invoke(uri)
        pendingSingleImageTarget = null
    }

    val singleVideoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingSingleVideoTarget?.invoke(uri)
        pendingSingleVideoTarget = null
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingAudioTarget?.invoke(uri)
        pendingAudioTarget = null
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleVoiceoverRecording(pendingVoiceoverSlideId)
        } else {
            onShowMessage("إذن الميكروفون مطلوب لتسجيل التعليق الصوتي.")
        }
        pendingVoiceoverSlideId = null
    }

    fun requestMicVoiceover(slideId: String?) {
        if (isRecordingVoiceover) {
            viewModel.toggleVoiceoverRecording(null)
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.toggleVoiceoverRecording(slideId)
        } else {
            pendingVoiceoverSlideId = slideId
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun launchMultiMediaPicker() {
        multiMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    fun launchSingleImagePicker(onResult: (Uri) -> Unit) {
        pendingSingleImageTarget = onResult
        singleImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun launchSingleVideoPicker(onResult: (Uri) -> Unit) {
        pendingSingleVideoTarget = onResult
        singleVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    fun launchAudioPicker(onResult: (Uri) -> Unit) {
        pendingAudioTarget = onResult
        audioPicker.launch(arrayOf("audio/*"))
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxSize()
        ) {
            TopAppBar(
                title = {
                    Column {
                        Text("صناعة الفيديو الذكي والمونتاج التلقائي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(activeStudio.labelAr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ai_creator_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    if (activeStudio != AiCreatorSubStudio.THUMBNAIL_STUDIO) {
                        FilledTonalButton(
                            onClick = { onOpenInMultiTrack(viewModel.buildCurrentProjectState()) },
                            modifier = Modifier.padding(end = 8.dp).testTag("ai_creator_open_multitrack")
                        ) {
                            Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تعديل متعدد المسارات")
                        }
                    }
                }
            )

            // 10 Sub-Studio Mode Selector Strip
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(AiCreatorSubStudio.entries, key = { it.name }) { studio ->
                    FilterChip(
                        selected = activeStudio == studio,
                        onClick = { viewModel.selectSubStudio(studio) },
                        label = { Text(studio.labelAr) },
                        modifier = Modifier.testTag("ai_creator_tab_${studio.name.lowercase()}")
                    )
                }
            }

            if (isBusy) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(progressLabel.ifBlank { "جاري المعالجة..." }, style = MaterialTheme.typography.labelLarge)
                        LinearProgressIndicator(
                            progress = { SliderSafety.safeProgressFraction(exportProgress) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Preview Stage Card
                item {
                    ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val isPortrait = activeStudio == AiCreatorSubStudio.SHORT_VIDEO_MAKER ||
                                (activeStudio == AiCreatorSubStudio.THUMBNAIL_STUDIO && previewBitmap != null && previewBitmap!!.height > previewBitmap!!.width)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(if (isPortrait) 9f / 16f else 16f / 9f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0A0F1C)),
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = previewBitmap
                                if (bmp != null && !bmp.isRecycled) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "معاينة المشروع المباشرة",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text("أضف وسائط أو أنشئ مشروعاً للمعاينة المباشرة", color = Color.White.copy(alpha = 0.7f))
                                }
                            }

                            if (activeStudio != AiCreatorSubStudio.THUMBNAIL_STUDIO) {
                                val totalMs = previewProject.totalDurationMs.coerceAtLeast(1000L)
                                val sliderRange = SliderSafety.safeSliderRange(0f, totalMs.toFloat())
                                val sliderVal = SliderSafety.safeSliderValue(playheadMs.toFloat(), sliderRange)
                                Slider(
                                    value = sliderVal,
                                    onValueChange = { viewModel.seekPreview(it.toLong()) },
                                    valueRange = sliderRange
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${Formatters.formatDurationMs(playheadMs)} / ${Formatters.formatDurationMs(totalMs)}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { viewModel.togglePlayback() },
                                            modifier = Modifier.testTag("ai_creator_preview_play_btn")
                                        ) {
                                            Icon(
                                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = if (isPlaying) "إيقاف" else "معاينة"
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (isPlaying) "إيقاف" else "معاينة")
                                        }
                                        Button(
                                            onClick = { viewModel.exportActiveProject() },
                                            enabled = !isBusy,
                                            modifier = Modifier.testTag("ai_creator_export_mp4_btn")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("تصدير MP4")
                                        }
                                    }
                                }
                            }

                            // Quick playback of last exported file or batch / thumbnail
                            lastExportedFile?.let { file ->
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        onPlayExportedMedia(Uri.fromFile(file).toString(), file.name, false)
                                    }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("تشغيل أحدث فيديو: ${file.name}")
                                    }
                                }
                            }
                            if (lastBatchFiles.isNotEmpty()) {
                                Text("تم تصدير ${lastBatchFiles.size} مقاطع قصيرة في مجلد التصدير.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            lastThumbnailFile?.let { thumb ->
                                Text("أحدث غلاف محفوظ: ${thumb.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Active Sub-Studio Controls
                item {
                    when (activeStudio) {
                        AiCreatorSubStudio.AUTOMATIC_CREATOR -> AutomaticVideoCreatorPanel(
                            config = automaticConfig,
                            isRecordingVoiceover = isRecordingVoiceover,
                            onPickMedia = ::launchMultiMediaPicker,
                            onPickMusic = { launchAudioPicker(viewModel::setSharedMusic) },
                            onPickVoiceover = { launchAudioPicker(viewModel::setSharedVoiceover) },
                            onRequestMicVoiceover = { requestMicVoiceover(null) },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.AI_DIRECTOR -> AiVideoDirectorPanel(
                            prompt = directorPrompt,
                            plan = directorPlan,
                            mediaCount = automaticConfig.mediaItems.size,
                            onPickMedia = ::launchMultiMediaPicker,
                            onPickMusic = { launchAudioPicker(viewModel::setSharedMusic) },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.AI_GENERATION -> AiVideoGenerationPanel(
                            selectedModule = selectedGenModule,
                            cloudConsentAccepted = cloudConsentAccepted,
                            scenes = generatedScenes,
                            imageToVideoUri = imageToVideoUri,
                            onPickImageForAnim = { launchSingleImagePicker(viewModel::setImageToVideoUri) },
                            onPickSceneLocalImage = { sceneId ->
                                launchSingleImagePicker { uri -> viewModel.attachLocalMediaToScene(sceneId, uri) }
                            },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.AUTO_MONTAGE -> AutoMontageAiPanel(
                            selectedStyle = autoMontageStyle,
                            report = autoMontageReport,
                            mediaCount = automaticConfig.mediaItems.size,
                            onPickMedia = ::launchMultiMediaPicker,
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.BEAT_SYNC -> BeatSyncPanel(
                            analysis = beatSyncAnalysis,
                            mediaCount = automaticConfig.mediaItems.size,
                            onPickMedia = ::launchMultiMediaPicker,
                            onPickMusicForBeat = { launchAudioPicker(viewModel::analyzeBeatSyncAudio) },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.SHORT_VIDEO_MAKER -> ShortVideoMakerPanel(
                            candidates = shortCandidates,
                            selectedShortId = selectedShortId,
                            focusFrameBitmap = shortFocusBitmap,
                            mediaCount = automaticConfig.mediaItems.count { !it.isImage },
                            onPickVideos = ::launchMultiMediaPicker,
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.DOCUMENTARY_MAKER -> DocumentaryMakerPanel(
                            config = documentaryConfig,
                            isRecordingVoiceover = isRecordingVoiceover,
                            onPickVoiceover = { launchAudioPicker(viewModel::setSharedVoiceover) },
                            onPickMusic = { launchAudioPicker(viewModel::setSharedMusic) },
                            onRequestMicVoiceover = { requestMicVoiceover(null) },
                            onPickChapterMedia = { chapterId ->
                                launchSingleImagePicker { uri -> viewModel.attachMediaToDocChapter(chapterId, uri) }
                            },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.AD_CREATOR -> AdCreatorPanel(
                            config = adConfig,
                            onPickMedia = ::launchMultiMediaPicker,
                            onPickLogo = { launchSingleImagePicker(viewModel::setAdLogo) },
                            onPickMusic = { launchAudioPicker(viewModel::setSharedMusic) },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.PRESENTATION_STUDIO -> PresentationStudioPanel(
                            config = presentationConfig,
                            isRecordingVoiceover = isRecordingVoiceover,
                            onPickMusic = { launchAudioPicker(viewModel::setSharedMusic) },
                            onPickSlideMedia = { slideId ->
                                launchSingleImagePicker { uri -> viewModel.attachMediaToSlide(slideId, uri) }
                            },
                            onRequestSlideMicVoiceover = { slideId -> requestMicVoiceover(slideId) },
                            viewModel = viewModel
                        )

                        AiCreatorSubStudio.THUMBNAIL_STUDIO -> ThumbnailStudioPanel(
                            config = thumbnailConfig,
                            candidates = thumbnailCandidates,
                            onPickVideoForThumbnail = { launchSingleVideoPicker(viewModel::scanThumbnailCandidates) },
                            onPickBackdropImage = { launchSingleImagePicker(viewModel::setThumbnailBackdropImage) },
                            onPickLogo = { launchSingleImagePicker(viewModel::setThumbnailLogo) },
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
    }
}
