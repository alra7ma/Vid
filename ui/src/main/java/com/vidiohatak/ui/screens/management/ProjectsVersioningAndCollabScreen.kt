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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.vidiohatak.domain.ProjectLifecycleStatus
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.domain.SuggestionStatus
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.screens.SubScreenHeader
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnhancedProjectsScreen(
    viewModel: ManagementEcosystemViewModel,
    onPlayOutput: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val metaMap by viewModel.projectExtendedMeta.collectAsStateWithLifecycle()
    val versionsMap by viewModel.versionsByProject.collectAsStateWithLifecycle()
    val commentsMap by viewModel.commentsByProject.collectAsStateWithLifecycle()
    val suggestionsMap by viewModel.suggestionsByProject.collectAsStateWithLifecycle()
    val lastDiff by viewModel.lastVersionDiff.collectAsStateWithLifecycle()
    val lastBundle by viewModel.lastPackagedBundle.collectAsStateWithLifecycle()

    var selectedStatusFilter by remember { mutableStateOf<ProjectLifecycleStatus?>(null) }
    var selectedProjectForDetail by remember { mutableStateOf<StudioProject?>(null) }
    var detailTabIndex by remember { mutableIntStateOf(0) }
    var renameTarget by remember { mutableStateOf<StudioProject?>(null) }
    var renameText by remember { mutableStateOf("") }
    var relinkTarget by remember { mutableStateOf<StudioProject?>(null) }

    val relinkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val p = relinkTarget
        if (uri != null && p != null) {
            viewModel.relinkProjectFile(p, uri)
        }
        relinkTarget = null
    }

    renameTarget?.let { proj ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("إعادة تسمية المشروع") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("الاسم الجديد") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameProject(proj, renameText)
                    renameTarget = null
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("إلغاء") }
            }
        )
    }

    val activeDetail = selectedProjectForDetail?.let { sel ->
        projects.firstOrNull { it.id == sel.id }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "مشاريعي، الإصدارات والتعاون", onBack = onBack) }

        if (activeDetail != null) {
            item {
                val versions = versionsMap[activeDetail.id].orEmpty()
                val comments = commentsMap[activeDetail.id].orEmpty()
                val suggestions = suggestionsMap[activeDetail.id].orEmpty()
                var versionTagInput by remember(activeDetail.id) { mutableStateOf("v${versions.size + 1}") }
                var versionNoteInput by remember(activeDetail.id) { mutableStateOf("") }
                var commentAuthor by remember { mutableStateOf("مراجع") }
                var commentTimeSec by remember { mutableStateOf("10") }
                var commentBody by remember { mutableStateOf("") }
                var suggestionBody by remember { mutableStateOf("") }

                SectionCard(
                    title = "إدارة: ${activeDetail.name}",
                    subtitle = "${activeDetail.type.labelAr} • ${Formatters.formatRelativeArabic(activeDetail.updatedAtMs)}",
                    icon = Icons.Default.FolderCopy,
                    headerAction = {
                        TextButton(onClick = { selectedProjectForDetail = null }) {
                            Text("إغلاق التفاصيل")
                        }
                    }
                ) {
                    ScrollableTabRow(selectedTabIndex = detailTabIndex, edgePadding = 0.dp) {
                        Tab(selected = detailTabIndex == 0, onClick = { detailTabIndex = 0 }, text = { Text("النسخ والمقارنة") })
                        Tab(selected = detailTabIndex == 1, onClick = { detailTabIndex = 1 }, text = { Text("المراجعة والتعاون") })
                        Tab(selected = detailTabIndex == 2, onClick = { detailTabIndex = 2 }, text = { Text("الحزمة والحالة") })
                    }
                    Spacer(Modifier.height(10.dp))

                    when (detailTabIndex) {
                        0 -> {
                            OutlinedTextField(
                                value = versionTagInput,
                                onValueChange = { versionTagInput = it },
                                label = { Text("وسم الإصدار (مثلاً First أو v2)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = versionNoteInput,
                                onValueChange = { versionNoteInput = it },
                                label = { Text("ملخص التغييرات") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    viewModel.saveProjectVersion(activeDetail, versionTagInput, versionNoteInput)
                                    versionNoteInput = ""
                                },
                                modifier = Modifier.testTag("save_project_version_button")
                            ) {
                                Icon(Icons.Default.History, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("حفظ نسخة إصدار حالية")
                            }
                            if (versions.size >= 2) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = {
                                    viewModel.compareProjectVersions(versions.last(), versions.first())
                                }) {
                                    Icon(Icons.Default.CompareArrows, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("مقارنة أول نسخة بآخر نسخة")
                                }
                            }
                            lastDiff?.takeIf { it.projectId == activeDetail.id }?.let { diff ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "سجل الفروقات (${diff.olderVersion.versionTag} ⇄ ${diff.newerVersion.versionTag}):",
                                    fontWeight = FontWeight.Bold
                                )
                                diff.changes.forEach { line ->
                                    Text("• $line", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            versions.forEach { ver ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${ver.versionTag} • ${Formatters.formatRelativeArabic(ver.createdAtMs)}", fontWeight = FontWeight.SemiBold)
                                        Text(ver.summaryNotes, style = MaterialTheme.typography.bodySmall)
                                    }
                                    FilledTonalButton(onClick = { viewModel.restoreVersionSafeCopy(activeDetail, ver) }) {
                                        Text("استعادة كنسخة")
                                    }
                                }
                            }
                        }
                        1 -> {
                            Text("التعليقات الزمنية (${comments.size}):", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = commentAuthor,
                                    onValueChange = { commentAuthor = it },
                                    label = { Text("الاسم") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = commentTimeSec,
                                    onValueChange = { commentTimeSec = it.filter(Char::isDigit) },
                                    label = { Text("الثانية") },
                                    modifier = Modifier.weight(0.6f),
                                    singleLine = true
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = commentBody,
                                onValueChange = { commentBody = it },
                                label = { Text("تعليق مرتبط بالوقت") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            Button(onClick = {
                                viewModel.addCollaborationComment(
                                    activeDetail.id,
                                    commentAuthor,
                                    commentTimeSec.toLongOrNull() ?: 0L,
                                    commentBody
                                )
                                commentBody = ""
                            }) {
                                Icon(Icons.Default.Comment, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("إضافة تعليق")
                            }
                            comments.forEach { c ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "[${Formatters.formatDuration(c.timestampMs)}] ${c.author}: ${c.text}",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    IconButton(onClick = { viewModel.deleteCollaborationComment(c.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف التعليق")
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("اقتراحات التعديل (${suggestions.size}):", fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = suggestionBody,
                                onValueChange = { suggestionBody = it },
                                label = { Text("اقترح تعديلاً على المشروع") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            FilledTonalButton(onClick = {
                                viewModel.addCollaborationSuggestion(
                                    activeDetail.id,
                                    commentAuthor,
                                    commentTimeSec.toLongOrNull() ?: 0L,
                                    suggestionBody
                                )
                                suggestionBody = ""
                            }) {
                                Text("إضافة اقتراح")
                            }
                            suggestions.forEach { s ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${s.author}: ${s.proposal}", style = MaterialTheme.typography.bodySmall)
                                        Text("الحالة: ${s.status.labelAr}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(onClick = { viewModel.updateSuggestionStatus(s.id, SuggestionStatus.ACCEPTED) }) {
                                        Icon(Icons.Default.Check, contentDescription = "قبول")
                                    }
                                    IconButton(onClick = { viewModel.updateSuggestionStatus(s.id, SuggestionStatus.REJECTED) }) {
                                        Icon(Icons.Default.Close, contentDescription = "رفض")
                                    }
                                }
                            }
                        }
                        2 -> {
                            Text("حالة المشروع:", fontWeight = FontWeight.Bold)
                            val curStatus = metaMap[activeDetail.id]?.status ?: ProjectLifecycleStatus.DRAFT
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ProjectLifecycleStatus.entries.forEach { st ->
                                    FilterChip(
                                        selected = curStatus == st,
                                        onClick = { viewModel.setProjectStatus(activeDetail.id, st) },
                                        label = { Text(st.labelAr) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.packageProject(activeDetail) },
                                    modifier = Modifier.testTag("package_project_button")
                                ) {
                                    Icon(Icons.Default.Archive, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("تجميع حزمة المشروع (ZIP)")
                                }
                                lastBundle?.let { bundle ->
                                    FilledTonalButton(onClick = {
                                        viewModel.shareFileViaSystem(bundle.zipFile, "application/zip")
                                    }) {
                                        Icon(Icons.Default.Share, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("مشاركة الحزمة")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedStatusFilter == null,
                    onClick = { selectedStatusFilter = null },
                    label = { Text("الكل (${projects.size})") }
                )
                ProjectLifecycleStatus.entries.forEach { st ->
                    val count = projects.count { (metaMap[it.id]?.status ?: ProjectLifecycleStatus.DRAFT) == st }
                    FilterChip(
                        selected = selectedStatusFilter == st,
                        onClick = { selectedStatusFilter = st },
                        label = { Text("${st.labelAr} ($count)") }
                    )
                }
            }
        }

        val filteredProjects = projects.filter { proj ->
            selectedStatusFilter == null || (metaMap[proj.id]?.status ?: ProjectLifecycleStatus.DRAFT) == selectedStatusFilter
        }

        if (filteredProjects.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.FolderCopy,
                    title = "لا توجد مشروعات في هذا التبويب",
                    message = "كل عمليات التحرير والاستوديو تحفظ مشروعاتها هنا مع الحفاظ الكامل على ملفاتك الأصلية."
                )
            }
        } else {
            items(filteredProjects, key = { it.id }) { project ->
                val meta = metaMap[project.id]
                val statusLabel = meta?.status?.labelAr ?: ProjectLifecycleStatus.DRAFT.labelAr
                SectionCard(
                    title = project.name,
                    subtitle = "$statusLabel • ${project.type.labelAr} • ${Formatters.formatRelativeArabic(project.updatedAtMs)}",
                    icon = Icons.Default.FolderCopy,
                    headerAction = {
                        IconButton(onClick = { viewModel.deleteProjectKeepOriginalMedia(project.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف المشروع دون مساس بالأصل")
                        }
                    }
                ) {
                    if (meta?.hasMissingAssets == true) {
                        Text(
                            "تنبيه: أحد الملفات المرتبطة غير متاح في مساره السابق",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (project.notes.isNotBlank()) {
                        Text(
                            project.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { selectedProjectForDetail = project }) {
                            Text("الإصدارات والتعاون والحزمة")
                        }
                        FilledTonalButton(onClick = {
                            renameTarget = project
                            renameText = project.name
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("تسمية")
                        }
                        OutlinedButton(onClick = { viewModel.duplicateProject(project) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("نسخ")
                        }
                        OutlinedButton(onClick = {
                            relinkTarget = project
                            relinkLauncher.launch(arrayOf("video/*", "audio/*", "image/*"))
                        }) {
                            Icon(Icons.Default.Link, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("ربط ملف")
                        }
                        project.outputUri?.let { outUri ->
                            if (project.type == ProjectType.VIDEO || project.type == ProjectType.AUDIO) {
                                FilledTonalButton(onClick = {
                                    onPlayOutput(outUri, project.name, project.type == ProjectType.AUDIO)
                                }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("تشغيل")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
