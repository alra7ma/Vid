package com.vidiohatak.ui.screens.multitrack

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.MultiTrackStudioViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MultiTrackStudioScreen(
    initialUri: String?,
    viewModel: MultiTrackStudioViewModel,
    onPlayExportedVideo: (uri: String, title: String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialMediaIfNeeded(initialUri)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    val project by viewModel.project.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val selectedTrackId by viewModel.selectedTrackId.collectAsStateWithLifecycle()
    val selectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val pxPerSec by viewModel.timelinePxPerSec.collectAsStateWithLifecycle()
    val previewBitmap by viewModel.previewBitmap.collectAsStateWithLifecycle()
    val scopesSnapshot by viewModel.scopesSnapshot.collectAsStateWithLifecycle()
    val hdrStatus by viewModel.hdrStatus.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val autosaveLabel by viewModel.autosaveLabel.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val exportProgress by viewModel.exportProgress.collectAsStateWithLifecycle()
    val lastExportedFile by viewModel.lastExportedFile.collectAsStateWithLifecycle()

    var activeTab by remember { mutableIntStateOf(0) }
    var pendingTrackKind by remember { mutableStateOf(TimelineTrackKind.MAIN_VIDEO) }
    var showProjectsDialog by remember { mutableStateOf(false) }
    var showQuickTextDialog by remember { mutableStateOf<TimelineTrackKind?>(null) }
    var quickTextValue by remember { mutableStateOf("") }
    var newProjectTitle by remember(project.projectName) { mutableStateOf(project.projectName) }

    val visualPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.addMediaToTrack(uri, pendingTrackKind)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            viewModel.addMediaToTrack(uri, pendingTrackKind)
        }
    }

    fun launchPickerForTrack(kind: TimelineTrackKind) {
        pendingTrackKind = kind
        when (kind) {
            TimelineTrackKind.MAIN_VIDEO, TimelineTrackKind.OVERLAY_VIDEO ->
                visualPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            TimelineTrackKind.IMAGES, TimelineTrackKind.LOGOS_AND_EFFECTS ->
                visualPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            TimelineTrackKind.ORIGINAL_AUDIO, TimelineTrackKind.MUSIC, TimelineTrackKind.VOICEOVER ->
                audioPicker.launch("audio/*")
            TimelineTrackKind.TEXTS, TimelineTrackKind.SUBTITLES -> {
                quickTextValue = ""
                showQuickTextDialog = kind
            }
        }
    }

    showQuickTextDialog?.let { targetKind ->
        AlertDialog(
            onDismissRequest = { showQuickTextDialog = null },
            title = { Text("إضافة إلى ${targetKind.labelAr}") },
            text = {
                OutlinedTextField(
                    value = quickTextValue,
                    onValueChange = { quickTextValue = it },
                    label = { Text("اكتب النص هنا") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addTextOrSubtitleClip(
                        text = quickTextValue,
                        isSubtitle = targetKind == TimelineTrackKind.SUBTITLES,
                        shapeKind = CompositingShapeKind.NONE
                    )
                    showQuickTextDialog = null
                }) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showQuickTextDialog = null }) { Text("إلغاء") }
            }
        )
    }

    if (showProjectsDialog) {
        AlertDialog(
            onDismissRequest = { showProjectsDialog = false },
            title = { Text("حفظ واستعادة مشاريع المحرر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newProjectTitle,
                        onValueChange = { newProjectTitle = it },
                        label = { Text("اسم المشروع") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            viewModel.renameProject(newProjectTitle)
                            viewModel.saveProjectExplicitly()
                        }) {
                            Text("حفظ الآن")
                        }
                        OutlinedButton(onClick = {
                            viewModel.createNewProject("مشروع جديد")
                            showProjectsDialog = false
                        }) {
                            Text("مشروع فارغ")
                        }
                    }
                    if (savedProjects.isEmpty()) {
                        Text("لا توجد مشاريع محفوظة يدوياً بعد (الحفظ التلقائي مفعل دائماً).", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("المشاريع المحفوظة:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        savedProjects.take(6).forEach { sum ->
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sum.projectName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${sum.clipCount} مقاطع • ${Formatters.wrapLtr(Formatters.formatDuration(sum.totalDurationMs))}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    FilledTonalButton(onClick = {
                                        viewModel.restoreSavedProject(sum)
                                        showProjectsDialog = false
                                    }) {
                                        Text("استعادة")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProjectsDialog = false }) { Text("إغلاق") }
            }
        )
    }

    val selectedClip = remember(project, selectedClipId) {
        project.tracks.flatMap { it.clips }.firstOrNull { it.id == selectedClipId }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("Multi-Track Timeline Studio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${project.projectName} • $autosaveLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("multitrack_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
            },
            actions = {
                IconButton(onClick = viewModel::undo, enabled = canUndo, modifier = Modifier.testTag("multitrack_undo")) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع")
                }
                IconButton(onClick = viewModel::redo, enabled = canRedo, modifier = Modifier.testTag("multitrack_redo")) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "إعادة")
                }
                IconButton(onClick = { showProjectsDialog = true }, modifier = Modifier.testTag("multitrack_projects_btn")) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "المشاريع والحفظ")
                }
                IconButton(onClick = viewModel::saveProjectExplicitly, modifier = Modifier.testTag("multitrack_save_btn")) {
                    Icon(Icons.Default.Save, contentDescription = "حفظ المشروع")
                }
                IconButton(onClick = viewModel::exportProjectVideo, enabled = !isExporting, modifier = Modifier.testTag("multitrack_export_btn")) {
                    Icon(Icons.Default.Download, contentDescription = "تصدير MP4")
                }
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 820.dp).fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Multi-Track Preview Stage + Transport
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0A0E16)),
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = previewBitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "معاينة المحرر متعدد المسارات",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                // Quick Add buttons when timeline empty
                                if (project.tracks.all { it.clips.isEmpty() }) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("أضف فيديو أو صورة أو صوتاً للبدء في التحرير متعدد المسارات", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilledTonalButton(onClick = { launchPickerForTrack(TimelineTrackKind.MAIN_VIDEO) }) {
                                                Icon(Icons.Default.Add, contentDescription = null)
                                                Spacer(Modifier.width(4.dp))
                                                Text("فيديو رئيسي")
                                            }
                                            OutlinedButton(onClick = { launchPickerForTrack(TimelineTrackKind.IMAGES) }) {
                                                Text("صورة")
                                            }
                                            OutlinedButton(onClick = { launchPickerForTrack(TimelineTrackKind.MUSIC) }) {
                                                Text("موسيقى")
                                            }
                                        }
                                    }
                                }
                            }

                            // Transport Playhead Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = viewModel::togglePlayback,
                                    modifier = Modifier.testTag("multitrack_play_pause")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "إيقاف" else "تشغيل"
                                    )
                                }
                                Text(
                                    text = Formatters.wrapLtr(Formatters.formatDuration(playheadMs)),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                val maxDur = project.totalDurationMs.coerceAtLeast(1000L).toFloat()
                                Slider(
                                    value = SliderSafety.safeSliderValue(playheadMs.toFloat(), 0f..maxDur),
                                    onValueChange = { viewModel.seekPlayhead(it.toLong()) },
                                    valueRange = SliderSafety.safeSliderRange(0f, maxDur),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = Formatters.wrapLtr(Formatters.formatDuration(project.totalDurationMs)),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }

                            if (isExporting) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LinearProgressIndicator(
                                        progress = { SliderSafety.safeProgressFraction(exportProgress) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(Formatters.wrapLtr("${(exportProgress * 100).roundToInt()}%"))
                                    IconButton(onClick = viewModel::cancelExport) {
                                        Icon(Icons.Default.Close, contentDescription = "إلغاء التصدير")
                                    }
                                }
                            }

                            lastExportedFile?.let { file ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "تم تصدير: ${file.name}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    FilledTonalButton(onClick = {
                                        onPlayExportedVideo(Uri.fromFile(file).toString(), file.name)
                                    }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                                        Text(" تشغيل النتيجة")
                                    }
                                }
                            }
                        }
                    }
                }

                // Studio Sub-Tabs
                item {
                    val tabTitles = listOf("الخط الزمني (9 مسارات)", "Keyframes وMotion", "التركيب والطبقات", "Color Master وScopes")
                    PrimaryScrollableTabRow(selectedTabIndex = activeTab, edgePadding = 4.dp) {
                        tabTitles.forEachIndexed { idx, label ->
                            Tab(
                                selected = activeTab == idx,
                                onClick = { activeTab = idx },
                                text = { Text(label) }
                            )
                        }
                    }
                }

                item {
                    when (activeTab) {
                        0 -> MultiTrackTimelinePanel(
                            project = project,
                            selectedTrackId = selectedTrackId,
                            selectedClipId = selectedClipId,
                            playheadMs = playheadMs,
                            pxPerSec = pxPerSec,
                            onZoomChange = viewModel::setTimelineZoom,
                            onSelectTrack = viewModel::selectTrack,
                            onSelectClip = viewModel::selectClip,
                            onMoveClip = viewModel::moveClip,
                            onSplitSelectedClip = viewModel::splitSelectedClip,
                            onTrimSelectedClip = viewModel::trimSelectedClip,
                            onDeleteSelectedClip = viewModel::deleteSelectedClip,
                            onUpdateSelectedClip = viewModel::updateSelectedClip,
                            onReorderTrack = viewModel::reorderTrack,
                            onToggleLock = viewModel::toggleTrackLock,
                            onToggleVisible = viewModel::toggleTrackVisibility,
                            onToggleMute = viewModel::toggleTrackMute,
                            onSetTrackVolume = viewModel::setTrackVolume,
                            onAddClipForTrack = ::launchPickerForTrack
                        )
                        1 -> MultiTrackKeyframesAndMotionPanel(
                            selectedClip = selectedClip,
                            playheadMs = playheadMs,
                            motionLibrary = viewModel.motionLibrary,
                            onAddKeyframe = viewModel::addOrUpdateKeyframe,
                            onRemoveKeyframe = viewModel::removeKeyframe,
                            onUpdateClip = viewModel::updateSelectedClip,
                            onInsertTemplate = viewModel::addMotionGraphicFromTemplate
                        )
                        2 -> MultiTrackCompositingPanel(
                            layoutPreset = project.layoutPreset,
                            selectedClip = selectedClip,
                            onApplyLayoutPreset = viewModel::applyLayoutPreset,
                            onUpdateClip = viewModel::updateSelectedClip,
                            onAddTextOrShape = viewModel::addTextOrSubtitleClip
                        )
                        else -> ColorMasterAndScopesPanel(
                            colorMaster = project.colorMaster,
                            scopes = scopesSnapshot,
                            hdrStatus = hdrStatus,
                            onUpdateColorMaster = viewModel::updateColorMaster,
                            onResetColorMaster = viewModel::resetColorMaster
                        )
                    }
                }
            }
        }
    }
}
