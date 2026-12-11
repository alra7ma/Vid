package com.vidiohatak.ui.screens.management

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.RecoveryIssueType
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.screens.SubScreenHeader
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartStorageScreen(
    viewModel: ManagementEcosystemViewModel,
    onOpenDuplicates: () -> Unit,
    onOpenVideoCompressor: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val audit by viewModel.storageAudit.collectAsStateWithLifecycle()
    val scanning by viewModel.isScanningStorage.collectAsStateWithLifecycle()
    var showOldInsteadOfLarge by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageAudit()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "مدير التخزين الذكي", onBack = onBack) }

        item {
            SectionCard(
                title = "مساحة التخزين وتوزيع الملفات",
                subtitle = "تحليل حقيقي لمساحة الجهاز ومجلدات التطبيق (Movies/Vidiohatak للتنزيلات) دون حذف تلقائي",
                icon = Icons.Default.SdStorage,
                headerAction = {
                    OutlinedButton(onClick = { viewModel.refreshStorageAudit() }) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("تحديث")
                    }
                }
            ) {
                if (scanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                val current = audit
                if (current != null) {
                    if (current.isLowStorageWarning) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "تحذير انخفاض المساحة الحرة عن الحد الأدنى (${Formatters.wrapLtr("${current.minFreeThresholdMb} MB")})",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("المساحة الإجمالية: ${Formatters.formatBytes(current.totalDeviceBytes)}")
                    Text("المساحة المستخدمة: ${Formatters.formatBytes(current.usedDeviceBytes)}")
                    Text("المساحة المتاحة: ${Formatters.formatBytes(current.freeDeviceBytes)}", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    val usedFrac = if (current.totalDeviceBytes > 0L) {
                        (current.usedDeviceBytes.toFloat() / current.totalDeviceBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(progress = { usedFrac }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Text("حجم الفيديوهات: ${Formatters.formatBytes(current.videosBytes)}")
                    Text("حجم الصوتيات: ${Formatters.formatBytes(current.audiosBytes)}")
                    Text("حجم الصور: ${Formatters.formatBytes(current.imagesBytes)}")
                    Text("حجم الملفات المؤقتة: ${Formatters.formatBytes(current.tempFilesBytes)}")
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = viewModel::cleanTempFilesNow,
                        enabled = current.tempFilesBytes > 0L,
                        modifier = Modifier.testTag("clean_temp_files_button")
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تنظيف المؤقتات يدوياً (${Formatters.formatBytes(current.tempFilesBytes)})")
                    }
                }
            }
        }

        audit?.let { current ->
            item {
                SectionCard(
                    title = "الحد الأدنى للمساحة قبل التنزيل",
                    subtitle = "يُمنع بدء التنزيلات الجديدة إذا انخفضت المساحة الحرة عن هذا الحد",
                    icon = Icons.Default.WarningAmber
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(200, 500, 1024, 2048).forEach { mb ->
                            FilterChip(
                                selected = current.minFreeThresholdMb == mb,
                                onClick = { viewModel.updateMinFreeThresholdMb(mb) },
                                label = { Text(Formatters.wrapLtr(if (mb >= 1024) "${mb / 1024} GB" else "$mb MB")) }
                            )
                        }
                    }
                }
            }

            if (current.suggestions.isNotEmpty()) {
                item {
                    SectionCard(
                        title = "اقتراحات التنظيف الآمنة",
                        subtitle = "لا يتم حذف أي ملف تلقائياً — القرار لك دائماً",
                        icon = Icons.Default.CleaningServices
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            current.suggestions.forEach { sug ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sug.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            sug.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    FilledTonalButton(
                                        onClick = {
                                            when (sug.actionKey) {
                                                "CLEAN_TEMP" -> viewModel.cleanTempFilesNow()
                                                "OPEN_DUPLICATES" -> onOpenDuplicates()
                                                "REVIEW_OLD" -> showOldInsteadOfLarge = true
                                                "COMPRESS_LARGE" -> onOpenVideoCompressor()
                                            }
                                        }
                                    ) {
                                        Text("إجراء")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showOldInsteadOfLarge,
                        onClick = { showOldInsteadOfLarge = false },
                        label = { Text("أكبر الملفات (${current.largestFiles.size})") }
                    )
                    FilterChip(
                        selected = showOldInsteadOfLarge,
                        onClick = { showOldInsteadOfLarge = true },
                        label = { Text("الملفات القديمة +30 يوم (${current.oldFiles.size})") }
                    )
                }
            }

            val displayed = if (showOldInsteadOfLarge) current.oldFiles else current.largestFiles
            if (displayed.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.SdStorage,
                        title = "لا توجد ملفات في هذه الفئة",
                        message = "كلما نزّلت أو صدّرت وسائط، سيظهر ترتيبها حسب الحجم والعمر هنا."
                    )
                }
            } else {
                items(displayed, key = { it.path }) { entry ->
                    SectionCard(
                        title = entry.name,
                        subtitle = "${entry.category.labelAr} • ${entry.locationLabel} • ${Formatters.formatBytes(entry.sizeBytes)}"
                    ) {
                        Text(
                            Formatters.formatRelativeArabic(entry.lastModifiedMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MediaRecoveryScreen(
    viewModel: ManagementEcosystemViewModel,
    onOpenMultiTrackRecovered: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val report by viewModel.recoveryReport.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    var pendingRelinkProject by remember { mutableStateOf<StudioProject?>(null) }

    val relinkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val proj = pendingRelinkProject
        if (uri != null && proj != null) {
            viewModel.relinkProjectFile(proj, uri)
        }
        pendingRelinkProject = null
    }

    LaunchedEffect(Unit) {
        viewModel.scanRecoveryIssues()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "مركز استعادة الوسائط والمشروعات", onBack = onBack) }

        item {
            SectionCard(
                title = "فحص الأعطال والمشروعات المفقودة",
                subtitle = "يكتشف الملفات المفقودة والتنزيلات غير المكتملة (.vhpart) والنسخ المحفوظة تلقائياً. تنبيه: إصلاح الملفات شديدة التلف غير مضمون ولا يتم تعديل الأصل.",
                icon = Icons.Default.Restore,
                headerAction = {
                    Button(
                        onClick = viewModel::scanRecoveryIssues,
                        modifier = Modifier.testTag("scan_recovery_button")
                    ) {
                        Text("فحص الآن")
                    }
                }
            ) {
                val issuesCount = report?.issues?.size ?: 0
                Text("العناصر المكتشفة القابلة للمراجعة: ${Formatters.wrapLtr(issuesCount.toString())}")
            }
        }

        val currentReport = report
        if (currentReport == null || currentReport.issues.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.Restore,
                    title = "لا توجد ملفات مفقودة أو معطوبة",
                    message = "جميع المشروعات ومسارات الوسائط المفحوصة سليمة حالياً."
                )
            }
        } else {
            items(currentReport.issues, key = { it.id }) { issue ->
                SectionCard(
                    title = issue.title,
                    subtitle = issue.type.labelAr,
                    icon = Icons.Default.Build
                ) {
                    Text(
                        issue.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (issue.type) {
                            RecoveryIssueType.MISSING_PROJECT_SOURCE -> {
                                val proj = projects.firstOrNull { it.id == issue.projectId }
                                if (proj != null) {
                                    Button(onClick = {
                                        pendingRelinkProject = proj
                                        relinkLauncher.launch(arrayOf("video/*", "audio/*", "image/*"))
                                    }) {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("إعادة ربط الملف")
                                    }
                                }
                            }
                            RecoveryIssueType.INCOMPLETE_DOWNLOAD_TEMP -> {
                                val path = issue.targetPathOrUri
                                if (path != null) {
                                    OutlinedButton(onClick = { viewModel.deleteTempRecoveryArtifact(path) }) {
                                        Text("مسح البقايا المؤقتة")
                                    }
                                }
                            }
                            RecoveryIssueType.ZERO_BYTE_OR_CORRUPTED -> {
                                val path = issue.targetPathOrUri
                                if (path != null && issue.canAttemptAutoRepair) {
                                    Button(onClick = { viewModel.attemptRepairMedia(path) }) {
                                        Text("محاولة إصلاح آمن")
                                    }
                                }
                            }
                            RecoveryIssueType.RECOVERABLE_AUTOSAVE -> {
                                Button(onClick = onOpenMultiTrackRecovered) {
                                    Text("استئناف المشروع التلقائي")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
