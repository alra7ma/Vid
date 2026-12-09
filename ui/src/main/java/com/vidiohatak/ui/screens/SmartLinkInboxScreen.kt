package com.vidiohatak.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.InboxAnalysisStatus
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.ui.components.CapabilitySummaryBox
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.MainAppViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartLinkInboxScreen(
    viewModel: MainAppViewModel,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val items by viewModel.inboxItems.collectAsStateWithLifecycle()
    val isProcessingQueue by viewModel.isProcessingQueue.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf<LinkPlatform?>(null) }
    var selectedStatusFilter by remember { mutableStateOf<String>("ALL") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showCapabilitiesDialog by remember { mutableStateOf(false) }
    var manualBatchText by remember { mutableStateOf("") }

    val filteredItems = remember(items, searchQuery, selectedPlatform, selectedStatusFilter) {
        items.filter { item ->
            val matchQuery = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.url.contains(searchQuery, ignoreCase = true)
            val matchPlatform = selectedPlatform == null || item.platform == selectedPlatform
            val matchStatus = when (selectedStatusFilter) {
                "QUEUED" -> item.isQueued
                "DOWNLOADABLE" -> item.isDirectDownloadable
                "OFFICIAL" -> item.analysisStatus == InboxAnalysisStatus.OFFICIAL_PLAYBACK_ONLY
                "RESTRICTED" -> item.analysisStatus == InboxAnalysisStatus.RESTRICTED || item.analysisStatus == InboxAnalysisStatus.ERROR
                else -> true
            }
            matchQuery && matchPlatform && matchStatus
        }
    }

    val queuedCount = remember(items) { items.count { it.isQueued } }

    val importTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryFileDisplayName(context, uri) ?: "links.txt"
            viewModel.importLinksFromSafUri(uri, LinkSource.TXT_IMPORT, name, context.contentResolver)
        }
    }

    val importJsonTakeoutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryFileDisplayName(context, uri) ?: "takeout.json"
            viewModel.importLinksFromSafUri(uri, LinkSource.JSON_IMPORT, name, context.contentResolver)
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) viewModel.exportInboxToSafUri(uri, asJson = false, filteredItems, context.contentResolver)
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportInboxToSafUri(uri, asJson = true, filteredItems, context.contentResolver)
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("إضافة رابط أو عدة روابط") },
            text = {
                OutlinedTextField(
                    value = manualBatchText,
                    onValueChange = { manualBatchText = it },
                    placeholder = { Text("الصق رابطاً أو نصاً يحتوي على عدة روابط...") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("inbox_batch_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addManualLinksToInbox(manualBatchText)
                        manualBatchText = ""
                        showAddDialog = false
                    },
                    enabled = manualBatchText.isNotBlank()
                ) { Text("إضافة للصندوق") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("إلغاء") }
            }
        )
    }

    if (showCapabilitiesDialog) {
        val allCaps = remember { viewModel.getAllPlatformCapabilities() }
        AlertDialog(
            onDismissRequest = { showCapabilitiesDialog = false },
            title = { Text("سجل إمكانات المنصات (Capabilities)") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(420.dp)) {
                    items(allCaps, key = { it.platform.name }) { cap ->
                        CapabilitySummaryBox(cap)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCapabilitiesDialog = false }) { Text("إغلاق") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "صندوق الروابط الذكي", onBack = onBack) }

        item {
            SectionCard(
                title = "استيراد وفحص وتصدير الروابط",
                subtitle = "يدعم الحافظة، المشاركة، TXT، JSON، Google Takeout، ورمز QR",
                icon = Icons.Default.Inbox,
                headerAction = {
                    TextButton(
                        onClick = { showCapabilitiesDialog = true },
                        modifier = Modifier.testTag("inbox_capabilities_button")
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إمكانات المنصات")
                    }
                }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("inbox_add_manual_button")
                    ) {
                        Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إضافة روابط")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.checkClipboardExplicitly(analyzeImmediately = false) },
                        modifier = Modifier.testTag("inbox_clipboard_button")
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("من الحافظة")
                    }
                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                val options = GmsBarcodeScannerOptions.Builder()
                                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                                    .build()
                                val scanner = GmsBarcodeScanning.getClient(context, options)
                                scanner.startScan()
                                    .addOnSuccessListener { barcode ->
                                        val raw = barcode.rawValue
                                        if (!raw.isNullOrBlank()) {
                                            viewModel.addQrResultToInbox(raw)
                                        } else {
                                            onShowMessage("لم يتم العثور على نص داخل رمز QR.")
                                        }
                                    }
                                    .addOnFailureListener {
                                        onShowMessage("خدمة ماسح QR غير متوفرة أو تم الإلغاء.")
                                    }
                            }.onFailure {
                                onShowMessage("ماسح رمز QR غير متاح على هذا الجهاز.")
                            }
                        },
                        modifier = Modifier.testTag("inbox_qr_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("مسح QR")
                    }
                    OutlinedButton(
                        onClick = { importTxtLauncher.launch(arrayOf("text/plain", "text/*")) },
                        modifier = Modifier.testTag("inbox_import_txt_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استيراد TXT")
                    }
                    OutlinedButton(
                        onClick = { importJsonTakeoutLauncher.launch(arrayOf("application/json", "text/csv", "text/comma-separated-values", "*/*")) },
                        modifier = Modifier.testTag("inbox_import_json_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Takeout / JSON")
                    }
                }

                Spacer(Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = viewModel::processQueuedInboxItems,
                        enabled = queuedCount > 0 && !isProcessingQueue,
                        modifier = Modifier.testTag("inbox_process_queue_button")
                    ) {
                        if (isProcessingQueue) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("تشغيل الطابور ($queuedCount)")
                    }
                    OutlinedButton(
                        onClick = viewModel::deduplicateInbox,
                        modifier = Modifier.testTag("inbox_dedup_button")
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إزالة المكرر")
                    }
                    OutlinedButton(
                        onClick = { exportTxtLauncher.launch("vidiohatak_links_${System.currentTimeMillis()}.txt") },
                        enabled = filteredItems.isNotEmpty()
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير TXT")
                    }
                    OutlinedButton(
                        onClick = { exportJsonLauncher.launch("vidiohatak_links_${System.currentTimeMillis()}.json") },
                        enabled = filteredItems.isNotEmpty()
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير JSON")
                    }
                    if (items.isNotEmpty()) {
                        TextButton(onClick = viewModel::clearInbox) {
                            Text("مسح الكل", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "البحث والتصفية", icon = Icons.Default.FilterList) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("ابحث في العناوين أو الروابط...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("inbox_search_input")
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedPlatform == null,
                        onClick = { selectedPlatform = null },
                        label = { Text("كل المنصات (${items.size})") }
                    )
                    LinkPlatform.entries.forEach { p ->
                        val count = items.count { it.platform == p }
                        if (count > 0 || p in listOf(LinkPlatform.YOUTUBE, LinkPlatform.FACEBOOK, LinkPlatform.INSTAGRAM, LinkPlatform.TIKTOK, LinkPlatform.X_TWITTER)) {
                            FilterChip(
                                selected = selectedPlatform == p,
                                onClick = { selectedPlatform = if (selectedPlatform == p) null else p },
                                label = { Text("${p.labelAr} ($count)") }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "ALL" to "الكل",
                        "QUEUED" to "في الطابور",
                        "DOWNLOADABLE" to "تنزيل مباشر",
                        "OFFICIAL" to "تشغيل رسمي",
                        "RESTRICTED" to "مقيّد / خطأ"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = selectedStatusFilter == key,
                            onClick = { selectedStatusFilter = key },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        if (filteredItems.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.Inbox,
                    title = "لا توجد روابط مطابقة",
                    message = "أضف روابط من الحافظة أو المشاركة أو ملفات TXT / JSON / Google Takeout أو عبر مسح QR."
                )
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
                SectionCard(
                    title = item.title,
                    subtitle = "${item.platform.labelAr} • ${item.contentType.labelAr} • ${item.source.labelAr}",
                    headerAction = {
                        IconButton(onClick = { viewModel.deleteInboxItem(item.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف من الصندوق")
                        }
                    }
                ) {
                    Text(
                        text = Formatters.wrapLtr(item.url),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(onClick = {}, label = { Text(item.analysisStatus.labelAr) })
                        item.downloadStatus?.let { ds ->
                            AssistChip(onClick = {}, label = { Text("التنزيل: ${ds.name}") })
                        }
                        AssistChip(
                            onClick = {},
                            label = { Text(Formatters.formatRelativeArabic(item.receivedAtMs)) }
                        )
                    }
                    val restriction = item.restrictionReason
                    if (!restriction.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = restriction,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.openInspectorForUrl(item.url) },
                            modifier = Modifier.testTag("inbox_inspect_${item.id}")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("فحص مفصل")
                        }
                        FilterChip(
                            selected = item.isQueued,
                            onClick = { viewModel.toggleInboxQueue(item) },
                            leadingIcon = { Icon(Icons.Default.Queue, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (item.isQueued) "في الطابور" else "أضف للطابور") }
                        )
                        if (item.isDirectDownloadable) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.updateLinkInput(item.url)
                                    viewModel.analyzeCurrentLink(openInspector = true)
                                }
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تنزيل")
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("فتح رسمياً")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun queryFileDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
}
