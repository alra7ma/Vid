package com.vidiohatak.ui.screens.photostudio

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
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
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
import com.vidiohatak.domain.PhotoSlideItem
import com.vidiohatak.ui.components.MediaThumbnailBox
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.PhotoStudioViewModel
import kotlinx.coroutines.delay

enum class PhotoVideoTab(val labelAr: String, val icon: ImageVector) {
    TIMING_MOTION("المدة والحركة", Icons.Default.Timer),
    TRANSITIONS("الانتقالات", Icons.Default.MovieFilter),
    TEMPLATES("القوالب (9)", Icons.Default.AutoAwesomeMosaic),
    MUSIC("الموسيقى والمزامنة", Icons.Default.MusicNote),
    VOICEOVER("التعليق الصوتي", Icons.Default.Mic),
    EXPORT("التصدير والدقة", Icons.Default.HighQuality)
}

@OptIn(UnstableApi::class)
@Composable
fun PhotoToVideoStudioScreen(
    initialUris: List<String>,
    viewModel: PhotoStudioViewModel,
    onPlayExportedVideo: (String, String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val slideshow by viewModel.slideshow.collectAsStateWithLifecycle()
    val selectedSlideId by viewModel.selectedSlideId.collectAsStateWithLifecycle()
    val supportedResolutions by viewModel.supportedResolutions.collectAsStateWithLifecycle()
    val previewRevision by viewModel.previewRevision.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoiceover.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(PhotoVideoTab.TIMING_MOTION) }

    val photosPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addSlideshowPhotos(uris)
    }

    LaunchedEffect(initialUris) {
        if (initialUris.isNotEmpty()) viewModel.loadInitialSlideshowUrisIfNeeded(initialUris)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var totalDurMs by remember { mutableLongStateOf(0L) }
    var previewError by remember { mutableStateOf<String?>(null) }

    val compositionPlayer = remember(context) {
        runCatching {
            CompositionPlayer.Builder(context).build()
        }.getOrNull()
    }

    DisposableEffect(compositionPlayer) {
        val player = compositionPlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlayerError(error: PlaybackException) {
                previewError = error.localizedMessage ?: "تعذر تشغيل المعاينة"
            }
        }
        runCatching { player.addListener(listener) }
        onDispose {
            runCatching { player.removeListener(listener) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(previewRevision, slideshow.slides.size, compositionPlayer) {
        previewError = null
        val player = compositionPlayer
        if (player == null) {
            previewError = "المعاينة الحية غير متاحة على هذا الجهاز — يمكنك التصدير مباشرة."
            return@LaunchedEffect
        }
        if (slideshow.slides.isEmpty()) {
            runCatching {
                player.stop()
                player.clearMediaItems()
            }
            totalDurMs = 0L
            currentPosMs = 0L
            return@LaunchedEffect
        }
        val comp = viewModel.buildSlideshowComposition()
        if (comp != null) {
            runCatching {
                player.setComposition(comp)
                player.prepare()
                totalDurMs = slideshow.totalDurationMs.coerceAtLeast(1000L)
            }.onFailure {
                previewError = it.localizedMessage ?: "تعذر تجهيز المعاينة الحية"
            }
        }
    }

    LaunchedEffect(isPlaying, previewRevision, compositionPlayer) {
        val player = compositionPlayer ?: return@LaunchedEffect
        while (true) {
            runCatching {
                if (player.playbackState == Player.STATE_READY) {
                    currentPosMs = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration
                    if (dur > 0L) totalDurMs = dur
                }
            }
            delay(200L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("photo_to_video_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "إنشاء فيديو من الصور",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${slideshow.slides.size} صورة • ${Formatters.wrapLtr(Formatters.formatDurationMs(slideshow.totalDurationMs))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { viewModel.exportSlideshowMp4() },
                enabled = slideshow.slides.isNotEmpty() && !exportState.isProcessing,
                modifier = Modifier.testTag("export_slideshow_mp4_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إنشاء MP4")
            }
        }

        // Export Progress / Last Result
        if (exportState.isProcessing) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${exportState.label} ${Formatters.wrapLtr("${(exportState.progress * 100).toInt()}%")}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { viewModel.cancelSlideshowExport() }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                            Text("إلغاء")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(progress = { SliderSafety.safeProgressFraction(exportState.progress) }, modifier = Modifier.fillMaxWidth())
                }
            }
        } else if (exportState.lastExportedFiles.isNotEmpty()) {
            val f = exportState.lastExportedFiles.first()
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "جاهز: ${f.name}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = {
                        onPlayExportedVideo(Uri.fromFile(f).toString(), f.name)
                    }) {
                        Text("تشغيل")
                    }
                }
            }
        }

        // Live Composition Preview
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (slideshow.slides.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = { photosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.testTag("pick_slideshow_photos_button")
                        ) {
                            Text("اختيار صور لإنشاء الفيديو")
                        }
                    }
                } else {
                    if (compositionPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    player = compositionPlayer
                                }
                            },
                            update = { pv -> if (pv.player !== compositionPlayer) pv.player = compositionPlayer },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = "المعاينة الحية غير متاحة على هذا الجهاز — يمكنك إنشاء MP4 مباشرة",
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    previewError?.let { err ->
                        Text(err, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(8.dp))
                    }
                }
            }
        }

        if (slideshow.slides.isNotEmpty()) {
            val sliderRange = SliderSafety.safeSliderRange(0f, totalDurMs.toFloat().coerceAtLeast(1000f))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = {
                        val player = compositionPlayer ?: return@IconButton
                        runCatching { if (isPlaying) player.pause() else player.play() }
                    },
                    enabled = compositionPlayer != null
                ) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (isPlaying) "إيقاف" else "تشغيل")
                }
                Text(Formatters.wrapLtr(Formatters.formatDurationMs(currentPosMs)), style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = SliderSafety.safeSliderValue(currentPosMs.toFloat(), sliderRange),
                    onValueChange = { pos -> runCatching { compositionPlayer?.seekTo(pos.toLong()) } },
                    valueRange = sliderRange,
                    enabled = compositionPlayer != null,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                Text(Formatters.wrapLtr(Formatters.formatDurationMs(totalDurMs)), style = MaterialTheme.typography.labelSmall)
            }
        }

        // Draggable Photo Timeline
        SlideshowTimelineStrip(
            slides = slideshow.slides,
            useUnifiedDuration = slideshow.useUnifiedDuration,
            unifiedDurationMs = slideshow.unifiedDurationMs,
            selectedSlideId = selectedSlideId,
            onSelect = viewModel::selectSlide,
            onReorder = viewModel::reorderSlide,
            onDuplicate = viewModel::duplicateSlide,
            onDelete = viewModel::deleteSlide,
            onAddPhotos = { photosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        )

        Spacer(Modifier.height(6.dp))

        // Tool Tabs
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(PhotoVideoTab.entries) { _, tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    leadingIcon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(tab.labelAr) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Active Tab Panel
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val selectedSlide = slideshow.slides.firstOrNull { it.id == selectedSlideId } ?: slideshow.slides.firstOrNull()
            when (activeTab) {
                PhotoVideoTab.TIMING_MOTION -> TimingAndKenBurnsPanel(slideshow, selectedSlide, viewModel)
                PhotoVideoTab.TRANSITIONS -> TransitionsPanel(slideshow, selectedSlide, viewModel)
                PhotoVideoTab.TEMPLATES -> TemplatesPanel(slideshow, viewModel)
                PhotoVideoTab.MUSIC -> MusicAndSyncPanel(slideshow, viewModel)
                PhotoVideoTab.VOICEOVER -> VoiceoverMultiTrackPanel(slideshow, isRecordingVoice, viewModel)
                PhotoVideoTab.EXPORT -> ExportSettingsPanel(slideshow, supportedResolutions, viewModel)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SlideshowTimelineStrip(
    slides: List<PhotoSlideItem>,
    useUnifiedDuration: Boolean,
    unifiedDurationMs: Long,
    selectedSlideId: String?,
    onSelect: (String) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAddPhotos: () -> Unit
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val stepPx = with(LocalDensity.current) { 78.dp.toPx() }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(
            onClick = onAddPhotos,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("timeline_add_photos_button")
        ) {
            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("إضافة صور")
        }
        Spacer(Modifier.width(8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(slides, key = { _, item -> item.id }) { idx, slide ->
                val selected = slide.id == selectedSlideId
                var accumDragX by remember(slide.id) { mutableFloatStateOf(0f) }

                ElevatedCard(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier
                        .width(126.dp)
                        .clickable { onSelect(slide.id) }
                        .pointerInput(slides.size, slide.id, idx) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { accumDragX = 0f },
                                onDrag = { _, dragAmount ->
                                    val logicalDelta = if (isRtl) -dragAmount.x else dragAmount.x
                                    accumDragX += logicalDelta
                                    if (accumDragX > stepPx && idx < slides.lastIndex) {
                                        onReorder(idx, idx + 1)
                                        accumDragX = 0f
                                    } else if (accumDragX < -stepPx && idx > 0) {
                                        onReorder(idx, idx - 1)
                                        accumDragX = 0f
                                    }
                                }
                            )
                        }
                ) {
                    Column(modifier = Modifier.padding(6.dp)) {
                        Box(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                            MediaThumbnailBox(
                                media = MediaItem(
                                    id = slide.id,
                                    title = slide.title,
                                    uriString = slide.sourceUri,
                                    filePath = Uri.parse(slide.sourceUri).takeIf { it.scheme == "file" }?.path,
                                    mediaType = MediaType.IMAGE,
                                    mimeType = "image/*",
                                    sizeBytes = 0L,
                                    durationMs = 0L
                                ),
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))
                            )
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.align(Alignment.TopStart).padding(3.dp)
                            ) {
                                Text(
                                    text = Formatters.wrapLtr("#${idx + 1} • ${((if (useUnifiedDuration) unifiedDurationMs else slide.durationMs) / 1000f)}s"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Icon(
                                Icons.Default.DragIndicator,
                                contentDescription = "اسحب لإعادة الترتيب",
                                tint = Color.White,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).size(16.dp)
                            )
                        }
                        if (selected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = { onReorder(idx, idx - 1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "تقديم", modifier = Modifier.size(16.dp)) }

                                IconButton(onClick = { onDuplicate(slide.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "تكرار", modifier = Modifier.size(14.dp))
                                }
                                IconButton(onClick = { onDelete(slide.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف", modifier = Modifier.size(14.dp))
                                }

                                IconButton(
                                    onClick = { onReorder(idx, idx + 1) },
                                    enabled = idx < slides.lastIndex,
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "تأخير", modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
