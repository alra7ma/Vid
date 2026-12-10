package com.vidiohatak.ui.screens.videostudio

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.PlayerView
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.ui.components.MediaThumbnailBox
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.VideoStudioViewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class StudioToolTab(val labelAr: String, val icon: ImageVector) {
    BASICS("القص والمقاطع", Icons.Default.ContentCut),
    MULTI_SPLIT("التقسيم والمتعدد", Icons.AutoMirrored.Filled.CallSplit),
    TRANSITIONS("الانتقالات", Icons.Default.MovieFilter),
    SPEED("السرعة والعكس", Icons.Default.Speed),
    TRANSFORM("الصورة والأبعاد", Icons.Default.AspectRatio),
    EFFECTS("المؤثرات (16)", Icons.Default.AutoFixHigh),
    TEXT("النصوص", Icons.Default.TextFields),
    WATERMARK("العلامة المائية", Icons.Default.BrandingWatermark),
    AUDIO("الصوت والموسيقى", Icons.Default.GraphicEq)
}

@OptIn(UnstableApi::class)
@Composable
fun VideoStudioScreen(
    initialUri: String?,
    viewModel: VideoStudioViewModel,
    onPlayExportedVideo: (String, String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val project by viewModel.project.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val selectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val multiTrimRanges by viewModel.multiTrimRanges.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoiceover.collectAsStateWithLifecycle()
    val previewRevision by viewModel.previewRevision.collectAsStateWithLifecycle()

    var activeTool by remember { mutableStateOf(StudioToolTab.BASICS) }
    var showIntroOutroDialogForIntro by remember { mutableStateOf<Boolean?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addMediaUris(uris)
        }
    }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialUriIfNeeded(initialUri)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg -> onShowMessage(msg) }
    }

    // Live CompositionPlayer for unified preview of clips, transitions, effects, speed, transforms & RTL overlays
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }
    var previewError by remember { mutableStateOf<String?>(null) }

    val compositionPlayer = remember(context) {
        runCatching { CompositionPlayer.Builder(context).build() }.getOrNull()
    }

    DisposableEffect(compositionPlayer) {
        val player = compositionPlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                previewError = error.localizedMessage ?: "تعذر معاينة التعديل على هذا الجهاز"
            }
        }
        runCatching { player.addListener(listener) }
        onDispose {
            runCatching { player.removeListener(listener) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(previewRevision, project.clips.size, compositionPlayer) {
        val player = compositionPlayer
        if (player == null) {
            previewError = "المعاينة الحية غير متاحة على هذا الجهاز — يمكنك التصدير مباشرة."
            return@LaunchedEffect
        }
        if (project.clips.isEmpty()) {
            runCatching { player.stop() }
            isPlaying = false
            currentPosMs = 0L
            totalDurationMs = 0L
            previewError = null
            return@LaunchedEffect
        }
        delay(280L)
        previewError = null
        val comp = viewModel.buildPreviewComposition()
        if (comp != null) {
            runCatching {
                val prevPos = currentPosMs
                val wasPlaying = isPlaying
                player.setComposition(comp)
                player.prepare()
                if (prevPos > 0L) {
                    player.seekTo(prevPos.coerceAtMost(project.totalDurationMs.coerceAtLeast(0L)))
                }
                if (wasPlaying) player.play()
                totalDurationMs = project.totalDurationMs
            }.onFailure { err ->
                previewError = err.localizedMessage ?: "تعذر معاينة التعديل على هذا الجهاز"
            }
        }
    }

    LaunchedEffect(isPlaying, project.totalDurationMs, compositionPlayer) {
        val player = compositionPlayer ?: return@LaunchedEffect
        totalDurationMs = project.totalDurationMs
        while (isPlaying) {
            runCatching {
                currentPosMs = player.currentPosition.coerceAtLeast(0L)
                totalDurationMs = player.duration.takeIf { it > 0L } ?: project.totalDurationMs
            }
            delay(200L)
        }
    }

    showIntroOutroDialogForIntro?.let { isIntro ->
        IntroOutroCardDialog(
            isIntro = isIntro,
            onDismiss = { showIntroOutroDialogForIntro = null },
            onConfirm = { title, sub, durMs ->
                showIntroOutroDialogForIntro = null
                viewModel.insertIntroOrOutroCard(isIntro, title, sub, durMs, 0xFF0E1726.toInt())
            }
        )
    }

    val selectedClip = remember(project.clips, selectedClipId) {
        project.clips.firstOrNull { it.id == selectedClipId } ?: project.clips.firstOrNull()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Header Bar
        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("studio_back_btn")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "استوديو تحرير الفيديو",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${Formatters.wrapLtr("${project.clips.size}")} مقاطع • ${Formatters.wrapLtr(Formatters.formatDuration(project.totalDurationMs))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = viewModel::undo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("studio_undo_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع")
                }
                IconButton(
                    onClick = viewModel::redo,
                    enabled = canRedo,
                    modifier = Modifier.testTag("studio_redo_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "إعادة")
                }
                Button(
                    onClick = { viewModel.exportFullProject(mergeOnly = false) },
                    enabled = project.clips.isNotEmpty() && !exportState.isProcessing,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("studio_export_btn")
                ) {
                    Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تصدير")
                }
            }
        }

        // Export Progress / Result Banner
        if (exportState.isProcessing) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${exportState.label} ${Formatters.wrapLtr("${(exportState.progress * 100).roundToInt()}%")}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = viewModel::cancelActiveExport, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "إلغاء", modifier = Modifier.size(18.dp))
                        }
                    }
                    LinearProgressIndicator(
                        progress = { SliderSafety.safeProgressFraction(exportState.progress) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else if (exportState.lastExportedFiles.isNotEmpty()) {
            val firstFile = exportState.lastExportedFiles.first()
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (exportState.lastExportedFiles.size == 1) "جاهز: ${firstFile.name}"
                        else "تم تصدير ${Formatters.wrapLtr("${exportState.lastExportedFiles.size}")} ملفات MP4",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = {
                        onPlayExportedVideo(Uri.fromFile(firstFile).toString(), firstFile.name)
                    }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تشغيل")
                    }
                }
            }
        }

        // Scrollable Body: Preview + Timeline + Tool Dock + Active Panel
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Video Preview Card
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF0B101A))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (project.clips.isEmpty()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("أضف فيديو أو صور للبدء", color = Color.White, style = MaterialTheme.typography.titleSmall)
                                Button(
                                    onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                                    modifier = Modifier.testTag("studio_pick_initial_media_btn")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("إضافة وسائط")
                                }
                            }
                        } else {
                            if (compositionPlayer != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = false
                                            player = compositionPlayer
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = "المعاينة الحية غير مدعومة — التصدير يعمل بشكل طبيعي",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            previewError?.let { err ->
                                Surface(
                                    color = Color.Black.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        text = err,
                                        color = Color(0xFFFF8A80),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Transport Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                val player = compositionPlayer ?: return@IconButton
                                if (project.clips.isEmpty()) return@IconButton
                                runCatching {
                                    if (player.isPlaying) {
                                        player.pause()
                                    } else {
                                        if (player.playbackState == Player.STATE_ENDED) {
                                            player.seekTo(0L)
                                        }
                                        player.play()
                                    }
                                }.onFailure { err ->
                                    previewError = err.localizedMessage ?: "تعذر تشغيل المعاينة"
                                }
                            },
                            enabled = compositionPlayer != null,
                            modifier = Modifier.testTag("studio_preview_play_btn")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "إيقاف مؤقت" else "معاينة",
                                tint = Color.White
                            )
                        }
                        val sliderRange = SliderSafety.safeSliderRange(0f, totalDurationMs.coerceAtLeast(1000L).toFloat())
                        Slider(
                            value = SliderSafety.safeSliderValue(currentPosMs.toFloat(), sliderRange),
                            onValueChange = { pos ->
                                currentPosMs = pos.roundToLong()
                                runCatching { compositionPlayer?.seekTo(currentPosMs) }
                            },
                            valueRange = sliderRange,
                            enabled = compositionPlayer != null,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${Formatters.wrapLtr(Formatters.formatDuration(currentPosMs))} / ${Formatters.wrapLtr(Formatters.formatDuration(totalDurationMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            // Timeline Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الخط الزمني (${Formatters.wrapLtr(project.clips.size.toString())})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FilledTonalButton(
                    onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("studio_add_clip_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة مقطع")
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(project.clips, key = { it.id }) { clip ->
                    TimelineClipCard(
                        clip = clip,
                        selected = clip.id == selectedClip?.id,
                        onClick = { viewModel.selectClip(clip.id) }
                    )
                }
            }

            // Tool Category Dock
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(StudioToolTab.entries) { tab ->
                    FilterChip(
                        selected = activeTool == tab,
                        onClick = { activeTool = tab },
                        leadingIcon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(tab.labelAr) },
                        modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                    )
                }
            }

            // Active Tool Panel
            when (activeTool) {
                StudioToolTab.BASICS -> ClipBasicsAndMergePanel(
                    clip = selectedClip,
                    totalClipCount = project.clips.size,
                    onUpdateTrim = { id, s, e -> viewModel.updateClipTrim(id, s, e) },
                    onSplitClipAt = viewModel::splitActiveClipAt,
                    onMoveClip = viewModel::moveClip,
                    onDuplicateClip = viewModel::duplicateClip,
                    onDeleteClip = viewModel::deleteClip,
                    onOpenIntroOutroDialog = { isIntro -> showIntroOutroDialogForIntro = isIntro },
                    onMergeAllClips = { viewModel.exportFullProject(mergeOnly = true) }
                )
                StudioToolTab.MULTI_SPLIT -> MultiTrimAndSplitterPanel(
                    clip = selectedClip,
                    multiTrimRanges = multiTrimRanges,
                    onAddRange = viewModel::addMultiTrimRange,
                    onRemoveRange = viewModel::removeMultiTrimRange,
                    onExportMultiTrim = viewModel::exportMultiTrimBatch,
                    onExportSplit = viewModel::exportSplitVideo
                )
                StudioToolTab.TRANSITIONS -> TransitionsPanel(
                    clip = selectedClip,
                    onUpdateTransition = viewModel::updateClipTransition
                )
                StudioToolTab.SPEED -> SpeedAndReversePanel(
                    clip = selectedClip,
                    onUpdateSpeed = viewModel::updateClipSpeed,
                    onInsertFreezeFrame = viewModel::insertFreezeFrameAt,
                    onReverseClip = viewModel::reverseSelectedClip
                )
                StudioToolTab.TRANSFORM -> TransformAndAspectPanel(
                    transform = project.transform,
                    onUpdateTransform = viewModel::updateTransform
                )
                StudioToolTab.EFFECTS -> VisualEffects16Panel(
                    effects = project.visualEffects,
                    onUpdateEffects = viewModel::updateVisualEffects
                )
                StudioToolTab.TEXT -> TextTitlesPanel(
                    totalDurationMs = project.totalDurationMs,
                    overlays = project.textOverlays,
                    onUpsertOverlay = viewModel::upsertTextOverlay,
                    onDeleteOverlay = viewModel::deleteTextOverlay
                )
                StudioToolTab.WATERMARK -> WatermarkPanel(
                    watermark = project.watermark,
                    onUpdateWatermark = viewModel::updateWatermark
                )
                StudioToolTab.AUDIO -> AudioMusicVoiceoverPanel(
                    audio = project.audio,
                    totalDurationMs = project.totalDurationMs,
                    isRecordingVoiceover = isRecordingVoice,
                    onUpdateAudio = viewModel::updateAudio,
                    onToggleVoiceoverRecording = viewModel::toggleVoiceoverRecording,
                    onShowMessage = onShowMessage
                )
            }
        }
    }
}

@Composable
private fun TimelineClipCard(
    clip: StudioTimelineClip,
    selected: Boolean,
    onClick: () -> Unit
) {
    val thumbMedia = remember(clip.id, clip.sourceUri, clip.isImage) {
        MediaItem(
            id = clip.id,
            title = clip.title,
            uriString = clip.sourceUri,
            filePath = Uri.parse(clip.sourceUri).takeIf { it.scheme == "file" }?.path,
            mediaType = if (clip.isImage) MediaType.IMAGE else MediaType.VIDEO,
            mimeType = if (clip.isImage) "image/png" else "video/mp4",
            sizeBytes = 0L,
            durationMs = clip.sourceDurationMs
        )
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = if (selected) 6.dp else 2.dp,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .width(142.dp)
            .clickable(onClick = onClick)
            .testTag("timeline_clip_${clip.id}")
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MediaThumbnailBox(
                media = thumbMedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Text(
                text = clip.title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = Formatters.wrapLtr(Formatters.formatDuration(clip.outputDurationMs)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (clip.transitionIn != VideoTransitionType.NONE || clip.transitionOut != VideoTransitionType.NONE) {
                    Text("انتقال", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                } else if (kotlin.math.abs(clip.speedConfig.speedMultiplier - 1f) > 0.05f) {
                    Text(Formatters.wrapLtr("${String.format("%.1f", clip.speedConfig.speedMultiplier)}x"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun IntroOutroCardDialog(
    isIntro: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Long) -> Unit
) {
    var title by remember { mutableStateOf(if (isIntro) "أهلاً بكم في الفيديو" else "شكراً للمشاهدة") }
    var subtitle by remember { mutableStateOf(if (isIntro) "إنتاج استوديو فيديوهاتك" else "لا تنسَ الاشتراك والمشاركة") }
    var seconds by remember { mutableFloatStateOf(3f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isIntro) "إضافة مقدمة احترافية" else "إضافة خاتمة احترافية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("العنوان الرئيسي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("العنوان الفرعي (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("المدة: ${Formatters.wrapLtr("${seconds.roundToInt()} ثوانٍ")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = seconds, onValueChange = { seconds = it }, valueRange = 1f..10f)
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title.ifBlank { "عنوان" }, subtitle, seconds.roundToLong() * 1000L) }
            ) {
                Text("إضافة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}
