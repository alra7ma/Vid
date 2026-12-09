package com.vidiohatak.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.domain.QualityPreset
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.MainAppViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchDownloadProScreen(
    viewModel: MainAppViewModel,
    onOpenDownloads: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val entries by viewModel.batchEntries.collectAsStateWithLifecycle()
    val report by viewModel.batchReport.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBatchBusy.collectAsStateWithLifecycle()

    var rawPasteInput by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf(QualityPreset.HIGHEST) }
    var selectedPriority by remember { mutableStateOf(DownloadPriority.NORMAL) }

    val txtPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                }
            }.getOrNull() ?: "links.txt"
            viewModel.importBatchFromSafUri(uri, LinkSource.TXT_IMPORT, name, context.contentResolver)
        }
    }

    val jsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                }
            }.getOrNull() ?: "links.json"
            viewModel.importBatchFromSafUri(uri, LinkSource.JSON_IMPORT, name, context.contentResolver)
        }
    }

    val selectedCount = remember(entries) { entries.count { it.isSelected } }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { SubScreenHeader(title = "التنزيل الجماعي الاحترافي (Batch Pro)", onBack = onBack) }

            item {
                SectionCard(
                    title = "إدخال واستخراج الروابط",
                    subtitle = "لصق متعدد، استيراد TXT / JSON، استخراج الروابط وإزالة التكرار تلقائياً",
                    icon = Icons.Default.PlaylistAdd
                ) {
                    OutlinedTextField(
                        value = rawPasteInput,
                        onValueChange = { rawPasteInput = it },
                        placeholder = { Text("الصق عدة روابط أو نصاً مختلطاً لاستخراج الروابط تلقائياً...") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_raw_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.importBatchText(rawPasteInput, LinkSource.MANUAL)
                                rawPasteInput = ""
                            },
                            enabled = rawPasteInput.isNotBlank() && !isBusy,
                            modifier = Modifier.testTag("batch_extract_button")
                        ) {
                            Text("استخراج وإضافة")
                        }
                        OutlinedButton(
                            onClick = { txtPicker.launch(arrayOf("text/plain", "text/*")) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("batch_import_txt_button")
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استيراد TXT")
                        }
                        OutlinedButton(
                            onClick = { jsonPicker.launch(arrayOf("application/json", "*/*")) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("batch_import_json_button")
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("استيراد JSON")
                        }
                        OutlinedButton(
                            onClick = viewModel::deduplicateBatchEntries,
                            enabled = entries.isNotEmpty()
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إزالة المكرر")
                        }
                    }
                }
            }

            item {
                SectionCard(
                    title = "إعدادات الجودة والأولوية للتنزيل الجماعي",
                    icon = Icons.Default.Checklist
                ) {
                    Text("استراتيجية الجودة للمجموعة:", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QualityPreset.entries.filter { it != QualityPreset.MANUAL }.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.labelAr) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("أولوية المهام:", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadPriority.entries.forEach { pri ->
                            FilterChip(
                                selected = selectedPriority == pri,
                                onClick = { selectedPriority = pri },
                                label = { Text(pri.labelAr) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.analyzeBatchEntries(selectedPreset) },
                            enabled = selectedCount > 0 && !isBusy,
                            modifier = Modifier.testTag("batch_analyze_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("فحص المحدد ($selectedCount)")
                        }

                        Button(
                            onClick = { viewModel.executeBatchEntries(selectedPreset, selectedPriority) },
                            enabled = selectedCount > 0 && !isBusy,
                            modifier = Modifier.testTag("batch_execute_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("بدء التنزيل الجماعي ($selectedCount)")
                        }

                        if (entries.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    val allSelected = entries.all { it.isSelected }
                                    viewModel.setAllBatchSelection(!allSelected)
                                }
                            ) {
                                Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (entries.all { it.isSelected }) "إلغاء الكل" else "تحديد الكل")
                            }
                            TextButton(onClick = viewModel::clearBatchEntries) {
                                Text("مسح القائمة", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            report?.let { rep ->
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("تقرير نتائج التنزيل الجماعي", fontWeight = FontWeight.Bold)
                                TextButton(onClick = onOpenDownloads) { Text("فتح مركز التنزيلات") }
                            }
                            Text(
                                text = "المطلوب: ${rep.totalRequested} • أُضيف للتنزيل: ${rep.enqueuedCount} • مقيّد: ${rep.skippedRestrictedCount} • مكرر: ${rep.duplicateSkippedCount} • فشل فحصه: ${rep.failedAnalysisCount}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            rep.details.take(8).forEach { line ->
                                Text("• $line", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            if (entries.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.PlaylistAdd,
                        title = "قائمة التنزيل الجماعي فارغة",
                        message = "الصق عدة روابط أو استورد ملف TXT / JSON لبدء الفحص الجماعي وتطبيق الجودة المختارة."
                    )
                }
            } else {
                items(entries, key = { it.id }) { entry ->
                    ElevatedCard(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = entry.isSelected,
                                onCheckedChange = { viewModel.toggleBatchEntrySelection(entry.id) }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = Formatters.wrapLtr(entry.rawUrl),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AssistChip(onClick = {}, label = { Text(entry.platform.labelAr) })
                                    AssistChip(onClick = {}, label = { Text(entry.statusLabel) })
                                }
                                entry.restrictionReason?.let { reason ->
                                    Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            IconButton(onClick = { viewModel.removeBatchEntry(entry.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "إزالة من القائمة")
                            }
                        }
                    }
                }
            }
        }
    }
}
