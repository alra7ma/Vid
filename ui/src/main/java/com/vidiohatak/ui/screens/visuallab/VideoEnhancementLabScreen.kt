package com.vidiohatak.ui.screens.visuallab

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.VisualLabCanvasTool
import com.vidiohatak.ui.viewmodel.VisualLabViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoEnhancementLabScreen(
    initialUri: String?,
    initialIsVideo: Boolean,
    initialTabIndex: Int = 0,
    viewModel: VisualLabViewModel,
    onPlayExportedMedia: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    LaunchedEffect(initialUri, initialIsVideo) {
        viewModel.loadInitialMediaIfNeeded(initialUri, initialIsVideo)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    val sourceUri by viewModel.sourceUri.collectAsStateWithLifecycle()
    val sourceIsVideo by viewModel.sourceIsVideo.collectAsStateWithLifecycle()
    val sourceTitle by viewModel.sourceTitle.collectAsStateWithLifecycle()
    val sourceDurationMs by viewModel.sourceDurationMs.collectAsStateWithLifecycle()
    val previewTimeMs by viewModel.previewTimeMs.collectAsStateWithLifecycle()
    val sourceBitmap by viewModel.sourceBitmap.collectAsStateWithLifecycle()
    val renderedBitmap by viewModel.renderedBitmap.collectAsStateWithLifecycle()
    val showOriginal by viewModel.showOriginalPreview.collectAsStateWithLifecycle()
    val canvasTool by viewModel.canvasTool.collectAsStateWithLifecycle()
    val seedBox by viewModel.seedBox.collectAsStateWithLifecycle()
    val privacyRegions by viewModel.privacyRegions.collectAsStateWithLifecycle()
    val trackPaths by viewModel.trackPaths.collectAsStateWithLifecycle()
    val selectedTrackId by viewModel.selectedTrackId.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val lastExported by viewModel.lastExportedFile.collectAsStateWithLifecycle()
    val pendingCloudConsent by viewModel.pendingCloudConsent.collectAsStateWithLifecycle()

    var selectedTab by remember(initialTabIndex) { mutableIntStateOf(initialTabIndex.coerceIn(0, 3)) }

    val pickVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.loadSourceMedia(uri, isVideo = true)
    }
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.loadSourceMedia(uri, isVideo = false)
    }

    pendingCloudConsent?.let { req ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCloudConsent,
            title = { Text("موافقة قبل المعالجة السحابية") },
            text = {
                Text("يتطلب «${req.titleAr}» رفع الصورة المحددة إلى خدمة Gemini السحابية لمرة واحدة لتنفيذ الطلب. لن يُرفع أي ملف دون موافقتك.")
            },
            confirmButton = {
                Button(onClick = viewModel::confirmCloudImageAi) { Text("أوافق وأنفّذ") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCloudConsent) { Text("إلغاء") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("مختبر التحسين والعزل والتتبع", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("visual_lab_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
            },
            actions = {
                IconButton(onClick = viewModel::toggleShowOriginal) {
                    Icon(Icons.Default.Compare, contentDescription = "مقارنة بالأصل")
                }
            }
        )

        PrimaryScrollableTabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("تحسين الفيديو وLUTs") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("العزل والخلفية") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("التتبع والخصوصية") })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("الذكاء الصوري والملصقات") })
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { pickVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                            modifier = Modifier.weight(1f).testTag("visual_lab_pick_video_btn")
                        ) {
                            Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("اختر فيديو")
                        }
                        FilledTonalButton(
                            onClick = { pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f).testTag("visual_lab_pick_image_btn")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("اختر صورة")
                        }
                    }
                }

                item {
                    val activeBmp = if (showOriginal) sourceBitmap else (renderedBitmap ?: sourceBitmap)
                    Surface(
                        tonalElevation = 2.dp,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0E141F))
                                    .pointerInput(canvasTool, activeBmp) {
                                        detectTapGestures { offset ->
                                            if (size.width > 0 && size.height > 0) {
                                                viewModel.onCanvasTapOrStroke(
                                                    (offset.x / size.width.toFloat()).coerceIn(0f, 1f),
                                                    (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                                )
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (activeBmp != null && !activeBmp.isRecycled) {
                                    Image(
                                        bitmap = activeBmp.asImageBitmap(),
                                        contentDescription = "معاينة الوسائط",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = "اختر فيديو أو صورة للمعاينة التفاعلية",
                                        color = Color.White.copy(alpha = 0.7f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }

                                // Draw seed tracking/privacy boxes + active tracked path overlay
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    if (selectedTab == 2 || canvasTool == VisualLabCanvasTool.TRACK_BOX) {
                                        val sw = seedBox.widthFrac * size.width
                                        val sh = seedBox.heightFrac * size.height
                                        val sl = seedBox.centerX * size.width - sw / 2f
                                        val st = seedBox.centerY * size.height - sh / 2f
                                        drawRect(
                                            color = Color(0xFF00E5FF),
                                            topLeft = Offset(sl, st),
                                            size = Size(sw, sh),
                                            style = Stroke(width = 4f)
                                        )
                                        val activePath = trackPaths.firstOrNull { it.id == selectedTrackId }
                                        activePath?.sampleAt(previewTimeMs)?.let { kf ->
                                            val kw = kf.widthFrac * size.width
                                            val kh = kf.heightFrac * size.height
                                            drawRect(
                                                color = if (kf.isManualOverride) Color(0xFF69F0AE) else Color(0xFFFFD54F),
                                                topLeft = Offset(kf.centerX * size.width - kw / 2f, kf.centerY * size.height - kh / 2f),
                                                size = Size(kw, kh),
                                                style = Stroke(width = 3.5f)
                                            )
                                        }
                                    }
                                    privacyRegions.forEach { reg ->
                                        reg.trackPath.sampleAt(previewTimeMs)?.let { kf ->
                                            val rw = kf.widthFrac * size.width
                                            val rh = kf.heightFrac * size.height
                                            drawRect(
                                                color = Color(0xFFFF5252),
                                                topLeft = Offset(kf.centerX * size.width - rw / 2f, kf.centerY * size.height - rh / 2f),
                                                size = Size(rw, rh),
                                                style = Stroke(width = 3f)
                                            )
                                        }
                                    }
                                }

                                if (showOriginal) {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                    ) {
                                        Text("الأصل", color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }

                            if (sourceIsVideo && sourceDurationMs > 0L) {
                                val range = 0f..sourceDurationMs.toFloat().coerceAtLeast(1f)
                                val safeTime = SliderSafety.safeSliderValue(previewTimeMs.toFloat(), range)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        Formatters.wrapLtr(Formatters.formatDuration(previewTimeMs)),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Slider(
                                        value = safeTime,
                                        onValueChange = { viewModel.seekPreviewFrame(it.toLong()) },
                                        valueRange = range,
                                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                    )
                                    Text(
                                        Formatters.wrapLtr(Formatters.formatDuration(sourceDurationMs)),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VisualLabCanvasTool.entries.forEach { tool ->
                                    FilterChip(
                                        selected = canvasTool == tool,
                                        onClick = { viewModel.setCanvasTool(tool) },
                                        label = { Text(tool.labelAr, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    if (isBusy) {
                        Surface(tonalElevation = 2.dp, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(statusMessage, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    IconButton(onClick = viewModel::cancelActiveTask) {
                                        Icon(Icons.Default.Close, contentDescription = "إيقاف")
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { SliderSafety.safeProgressFraction(progress) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        Text(
                            text = if (sourceTitle.isNotBlank()) "$sourceTitle — $statusMessage" else statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                when (selectedTab) {
                    0 -> item { VisualLabEnhancementPanel(viewModel = viewModel) }
                    1 -> item { VisualLabIsolationAndMaskPanel(viewModel = viewModel) }
                    2 -> item { VisualLabTrackingAndPrivacyPanel(viewModel = viewModel) }
                    3 -> item { VisualLabImageAiPanel(viewModel = viewModel) }
                }

                item {
                    Surface(tonalElevation = 3.dp, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = viewModel::exportCurrentMedia,
                                enabled = !isBusy && sourceUri != null,
                                modifier = Modifier.fillMaxWidth().testTag("visual_lab_export_button")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (sourceIsVideo) "تصدير الفيديو المحسّن (MP4)" else "حفظ الصورة المعالجة")
                            }
                            lastExported?.let { out ->
                                OutlinedButton(
                                    onClick = { onPlayExportedMedia(Uri.fromFile(out).toString(), out.name, false) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("تشغيل/معاينة الملف الناتج: ${out.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
