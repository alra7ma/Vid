package com.vidiohatak.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.MediaType
import com.vidiohatak.ui.components.DownloadErrorLogDialog
import com.vidiohatak.ui.components.DownloadSchedulerDialog
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.MainAppViewModel
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(
    viewModel: MainAppViewModel,
    onPlayFile: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onOpenBatchDownload: () -> Unit = {}
) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val errorLogs by viewModel.errorLogs.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()

    var selectedStatusFilter by remember { mutableStateOf<DownloadStatus?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedTaskIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSchedulerDialog by remember { mutableStateOf(false) }
    var showErrorLogDialog by remember { mutableStateOf(false) }
    var pendingExportTask by remember { mutableStateOf<DownloadTask?>(null) }

    val safExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val task = pendingExportTask
        if (uri != null && task != null) {
            viewModel.exportCompletedDownloadToSaf(task, uri)
        }
        pendingExportTask = null
    }

    if (showSchedulerDialog) {
        DownloadSchedulerDialog(
            currentConfig = preferences.schedulerConfig,
            onDismiss = { showSchedulerDialog = false },
            onSave = viewModel::updateSchedulerConfig
        )
    }

    if (showErrorLogDialog) {
        DownloadErrorLogDialog(
            logs = errorLogs,
            onClearLogs = viewModel::clearDownloadErrorLogs,
            onDismiss = { showErrorLogDialog = false }
        )
    }

    val filtered = remember(downloads, selectedStatusFilter) {
        val base = if (selectedStatusFilter == null) {
            downloads
        } else {
            downloads.filter { it.status == selectedStatusFilter }
        }
        base.sortedWith(
            compareBy<DownloadTask> { it.queueOrder }
                .thenByDescending { it.priority.weight }
                .thenByDescending { it.updatedAtMs }
        )
    }

    val statusTabs = remember(downloads) {
        listOf(
            null to "الكل (${downloads.size})",
            DownloadStatus.DOWNLOADING to "قيد التنزيل (${downloads.count { it.status == DownloadStatus.DOWNLOADING }})",
            DownloadStatus.COMPLETED to "مكتمل (${downloads.count { it.status == DownloadStatus.COMPLETED }})",
            DownloadStatus.PAUSED to "متوقف مؤقتاً (${downloads.count { it.status == DownloadStatus.PAUSED }})",
            DownloadStatus.QUEUED to "بانتظار التنفيذ (${downloads.count { it.status == DownloadStatus.QUEUED }})",
            DownloadStatus.FAILED to "فاشل (${downloads.count { it.status == DownloadStatus.FAILED }})",
            DownloadStatus.CANCELLED to "ملغى (${downloads.count { it.status == DownloadStatus.CANCELLED }})"
        )
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Download Center Toolbar
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "مركز التنزيلات (Download Center)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (preferences.schedulerConfig.wifiOnly) "Wi-Fi فقط" else "متزامن: ${preferences.schedulerConfig.maxConcurrentDownloads}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onOpenBatchDownload,
                                modifier = Modifier.testTag("downloads_open_batch_button")
                            ) {
                                Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تنزيل جماعي")
                            }
                            OutlinedButton(
                                onClick = { showSchedulerDialog = true },
                                modifier = Modifier.testTag("downloads_scheduler_button")
                            ) {
                                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("الجدولة")
                            }
                            OutlinedButton(
                                onClick = { showErrorLogDialog = true },
                                modifier = Modifier.testTag("downloads_error_log_button")
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("سجل الأخطاء (${errorLogs.size})")
                            }
                            if (downloads.any { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }) {
                                OutlinedButton(
                                    onClick = viewModel::pauseAllDownloads,
                                    modifier = Modifier.testTag("downloads_pause_all_button")
                                ) {
                                    Icon(Icons.Default.PauseCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إيقاف الكل")
                                }
                            }
                            if (downloads.any { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }) {
                                OutlinedButton(
                                    onClick = viewModel::resumeAllDownloads,
                                    modifier = Modifier.testTag("downloads_resume_all_button")
                                ) {
                                    Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("استئناف الكل")
                                }
                            }
                            if (downloads.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        multiSelectMode = !multiSelectMode
                                        if (!multiSelectMode) selectedTaskIds = emptySet()
                                    },
                                    modifier = Modifier.testTag("downloads_multiselect_button")
                                ) {
                                    Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (multiSelectMode) "إنهاء التحديد" else "تحديد متعدد")
                                }
                            }
                            if (multiSelectMode && selectedTaskIds.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        viewModel.cancelSelectedDownloads(selectedTaskIds)
                                        selectedTaskIds = emptySet()
                                        multiSelectMode = false
                                    },
                                    modifier = Modifier.testTag("downloads_cancel_selected_button")
                                ) {
                                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إلغاء المحدد (${selectedTaskIds.size})")
                                }
                            }
                            if (downloads.any { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }) {
                                TextButton(
                                    onClick = viewModel::clearDownloadHistory,
                                    modifier = Modifier.testTag("downloads_clear_history_button")
                                ) {
                                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("مسح السجل")
                                }
                            }
                        }
                    }
                }
            }

            // 6+ Status Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    statusTabs.forEach { (status, title) ->
                        FilterChip(
                            selected = selectedStatusFilter == status,
                            onClick = { selectedStatusFilter = status },
                            label = { Text(title) },
                            modifier = Modifier.testTag("downloads_tab_${status?.name?.lowercase() ?: "all"}")
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Download,
                        title = "لا توجد مهام في هذا القسم",
                        message = "يمكنك تحليل رابط في الرئيسية أو استخدام التنزيل الجماعي لإضافة مهام جديدة."
                    )
                }
            } else {
                items(filtered, key = { it.id }) { task ->
                    DownloadCenterTaskCard(
                        task = task,
                        multiSelectMode = multiSelectMode,
                        isSelected = task.id in selectedTaskIds,
                        onToggleSelect = {
                            selectedTaskIds = if (task.id in selectedTaskIds) {
                                selectedTaskIds - task.id
                            } else {
                                selectedTaskIds + task.id
                            }
                        },
                        onPause = { viewModel.pauseDownload(task.id) },
                        onResume = { viewModel.resumeDownload(task.id) },
                        onCancel = { viewModel.cancelDownloadTask(task.id) },
                        onDelete = { viewModel.deleteDownload(task.id) },
                        onPlay = {
                            task.destinationPath?.let { path ->
                                val uri = Uri.fromFile(File(path)).toString()
                                onPlayFile(uri, task.title, task.mediaType == MediaType.AUDIO)
                            }
                        },
                        onExportSaf = {
                            pendingExportTask = task
                            safExportLauncher.launch(task.fileName)
                        },
                        onCyclePriority = {
                            val next = when (task.priority) {
                                DownloadPriority.LOW -> DownloadPriority.NORMAL
                                DownloadPriority.NORMAL -> DownloadPriority.HIGH
                                DownloadPriority.HIGH -> DownloadPriority.LOW
                            }
                            viewModel.changeDownloadPriority(task.id, next)
                        },
                        onMoveUp = { viewModel.moveDownloadInQueue(task.id, moveUp = true) },
                        onMoveDown = { viewModel.moveDownloadInQueue(task.id, moveUp = false) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadCenterTaskCard(
    task: DownloadTask,
    multiSelectMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
    onExportSaf: () -> Unit,
    onCyclePriority: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (multiSelectMode) {
                    Checkbox(checked = isSelected, onCheckedChange = { onToggleSelect() })
                }
                if (!task.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = task.thumbnailUrl,
                        contentDescription = "صورة الغلاف",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when (task.mediaType) {
                                    MediaType.AUDIO -> Icons.Default.AudioFile
                                    MediaType.IMAGE -> Icons.Default.Image
                                    else -> Icons.Default.VideoFile
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${task.platform.labelAr} • ${Formatters.wrapLtr(task.qualityLabel)} • ${Formatters.wrapLtr(task.formatExt.uppercase())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.width(6.dp))
                Text(
                    text = when (task.status) {
                        DownloadStatus.QUEUED -> "بانتظار التنفيذ"
                        DownloadStatus.DOWNLOADING -> "قيد التنزيل"
                        DownloadStatus.PAUSED -> "متوقف مؤقتاً"
                        DownloadStatus.COMPLETED -> "مكتمل"
                        DownloadStatus.FAILED -> "فاشل"
                        DownloadStatus.CANCELLED -> "ملغى"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when (task.status) {
                        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> MaterialTheme.colorScheme.error
                        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            val sizeText = "${Formatters.formatBytes(task.downloadedBytes)} / ${if (task.totalBytes > 0L) Formatters.formatBytes(task.totalBytes) else "غير محدد"}"
            val percentText = if (task.totalBytes > 0L) " (${Formatters.wrapLtr("${(task.progressFraction * 100).toInt()}%")})" else ""
            Text(
                text = sizeText + percentText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )

            if (task.status == DownloadStatus.DOWNLOADING) {
                Text(
                    text = "السرعة: ${Formatters.formatSpeed(task.speedBytesPerSec)} • المتوسط: ${Formatters.formatSpeed(task.averageSpeedBytesPerSec)} • ${Formatters.formatEtaArabic(task.etaSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.PAUSED) {
                Spacer(Modifier.height(8.dp))
                if (task.totalBytes > 0L) {
                    LinearProgressIndicator(progress = { SliderSafety.safeProgressFraction(task.progressFraction) }, modifier = Modifier.fillMaxWidth())
                } else if (task.status == DownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(
                    onClick = onCyclePriority,
                    label = { Text("الأولوية: ${task.priority.labelAr}") }
                )
                if (!task.supportsRange && task.status != DownloadStatus.COMPLETED) {
                    AssistChip(onClick = {}, label = { Text("الخادم لا يدعم الاستئناف") })
                }
                if (task.status == DownloadStatus.COMPLETED && task.integrityVerified) {
                    AssistChip(
                        onClick = {},
                        label = { Text("تم التحقق من السلامة") },
                        leadingIcon = { Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    )
                }
                if (task.retryCount > 0 && task.status != DownloadStatus.COMPLETED) {
                    AssistChip(onClick = {}, label = { Text("إعادة: ${task.retryCount}/${task.maxRetries}") })
                }
            }

            task.errorMessage?.let { err ->
                Spacer(Modifier.height(6.dp))
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED) {
                    FilledTonalButton(onClick = onPause) {
                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إيقاف مؤقت")
                    }
                    OutlinedButton(onClick = onCancel) {
                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إلغاء")
                    }
                }
                if (task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.FAILED) {
                    Button(onClick = onResume) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (task.status == DownloadStatus.FAILED) "إعادة محاولة" else "استئناف")
                    }
                    OutlinedButton(onClick = onCancel) {
                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إلغاء")
                    }
                }
                if (task.status == DownloadStatus.COMPLETED && task.destinationPath != null) {
                    Button(onClick = onPlay) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تشغيل")
                    }
                    OutlinedButton(onClick = onExportSaf) {
                        Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ في ملفاتي")
                    }
                }
                if (task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.PAUSED) {
                    IconButton(onClick = onMoveUp) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "تقديم في الطابور")
                    }
                    IconButton(onClick = onMoveDown) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "تأخير في الطابور")
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "حذف المهمة")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    viewModel: MainAppViewModel,
    onPlayMedia: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onEditInStudio: (tool: String, uri: String) -> Unit
) {
    val items by viewModel.libraryMedia.collectAsStateWithLifecycle()
    val inspection by viewModel.selectedInspection.collectAsStateWithLifecycle()
    var selectedType by remember { mutableStateOf<MediaType?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectMedia("ملف مختار", uri)
        }
    }

    val safDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectMedia("ملف من الجهاز", uri)
        }
    }

    val filtered = remember(items, selectedType) {
        if (selectedType == null) items else items.filter { it.mediaType == selectedType }
    }

    inspection?.let { (title, report) ->
        AlertDialog(
            onDismissRequest = viewModel::clearInspection,
            title = { Text("تقرير الترميز والوسائط: $title") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("المدة: ${Formatters.formatDurationMs(report.durationMs)}")
                    Text("الأبعاد: ${Formatters.wrapLtr("${report.width}x${report.height}")}")
                    Text("معدل البت: ${Formatters.wrapLtr("${report.bitrateBps / 1000} kbps")}")
                    report.frameRate?.let { Text("الإطارات: ${Formatters.wrapLtr("${it.toInt()} fps")}") }
                    report.videoMime?.let { Text("مسار الفيديو: ${Formatters.wrapLtr(it)}") }
                    report.audioMime?.let { Text("مسار الصوت: ${Formatters.wrapLtr(it)}") }
                    if (report.hardwareVideoDecoders.isNotEmpty()) {
                        Text("مفككات العتاد: ${Formatters.wrapLtr(report.hardwareVideoDecoders.take(2).joinToString())}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearInspection) { Text("إغلاق") }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        },
                        modifier = Modifier.testTag("library_photo_picker_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فحص من المعرض")
                    }
                    OutlinedButton(
                        onClick = { safDocumentPicker.launch(arrayOf("video/*", "audio/*", "image/*")) },
                        modifier = Modifier.testTag("library_saf_picker_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فتح ملف SAF")
                    }
                    IconButton(onClick = viewModel::refreshEnvironment) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث المكتبة")
                    }
                }
            }

            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = selectedType == null, onClick = { selectedType = null }, label = { Text("الكل") })
                    FilterChip(selected = selectedType == MediaType.VIDEO, onClick = { selectedType = MediaType.VIDEO }, label = { Text("فيديو") })
                    FilterChip(selected = selectedType == MediaType.AUDIO, onClick = { selectedType = MediaType.AUDIO }, label = { Text("صوت") })
                    FilterChip(selected = selectedType == MediaType.IMAGE, onClick = { selectedType = MediaType.IMAGE }, label = { Text("صور") })
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.FileOpen,
                        title = "لا توجد ملفات في هذا التصنيف",
                        message = "نزّل ملفات أو اختر ملفات من جهازك عبر منتقي النظام أو SAF."
                    )
                }
            } else {
                items(filtered, key = { it.id }) { media ->
                    ElevatedCard(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val icon = when (media.mediaType) {
                                    MediaType.VIDEO -> Icons.Default.VideoFile
                                    MediaType.AUDIO -> Icons.Default.AudioFile
                                    MediaType.IMAGE -> Icons.Default.Image
                                    else -> Icons.Default.FileOpen
                                }
                                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(media.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${Formatters.formatBytes(media.sizeBytes)} ${if (media.durationMs > 0) "• ${Formatters.formatDurationMs(media.durationMs)}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (media.mediaType == MediaType.VIDEO || media.mediaType == MediaType.AUDIO) {
                                    Button(onClick = { onPlayMedia(media.uriString, media.title, media.mediaType == MediaType.AUDIO) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("تشغيل")
                                    }
                                    OutlinedButton(onClick = { viewModel.inspectMedia(media.title, Uri.parse(media.uriString)) }) {
                                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("فحص")
                                    }
                                }
                                when (media.mediaType) {
                                    MediaType.VIDEO -> FilledTonalButton(onClick = { onEditInStudio("video", media.uriString) }) {
                                        Text("قص في الاستوديو")
                                    }
                                    MediaType.AUDIO -> FilledTonalButton(onClick = { onEditInStudio("audio", media.uriString) }) {
                                        Text("قص صوتي")
                                    }
                                    MediaType.IMAGE -> FilledTonalButton(onClick = { onEditInStudio("photo", media.uriString) }) {
                                        Text("تعديل الصورة")
                                    }
                                    else -> {}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
