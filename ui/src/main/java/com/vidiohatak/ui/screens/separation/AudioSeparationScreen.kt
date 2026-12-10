package com.vidiohatak.ui.screens.separation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AudioSeparationViewModel
import com.vidiohatak.ui.viewmodel.PendingExternalUploadConsent

enum class SeparationStudioTab(val labelAr: String) {
    SEPARATE_AND_MIX("الفصل والمازج"),
    AUDIO_INTELLIGENCE("الذكاء الصوتي (Audio Intelligence)"),
    MODELS_AND_CLOUD("النماذج والخادم")
}

@Composable
fun AudioSeparationScreen(
    initialUri: String?,
    viewModel: AudioSeparationViewModel,
    onPlayMedia: (String, String, Boolean) -> Unit,
    onOpenInAudioStudio: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val sourceUri by viewModel.sourceUri.collectAsStateWithLifecycle()
    val sourceTitle by viewModel.sourceTitle.collectAsStateWithLifecycle()
    val sourceDurationMs by viewModel.sourceDurationMs.collectAsStateWithLifecycle()
    val sourceSizeBytes by viewModel.sourceSizeBytes.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val busyProgress by viewModel.busyProgress.collectAsStateWithLifecycle()
    val busyLabel by viewModel.busyLabel.collectAsStateWithLifecycle()
    val exportedFiles by viewModel.exportedFiles.collectAsStateWithLifecycle()
    val pendingConsent by viewModel.pendingUploadConsent.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(SeparationStudioTab.SEPARATE_AND_MIX) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.selectSourceUri(uri)
    }

    val onnxFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importLocalOnnxModel(uri)
    }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialUriIfNeeded(initialUri)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    pendingConsent?.let { consent ->
        ExternalUploadConsentDialog(
            consent = consent,
            onApprove = viewModel::confirmAndExecuteExternalSeparation,
            onDismiss = viewModel::dismissExternalConsent
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("sep_studio_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Icon(
                Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "استوديو فصل الغناء والذكاء الصوتي",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Source Selection Banner
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.AudioFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sourceTitle.ifBlank { "لم يتم اختيار ملف صوتي أو فيديو" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sourceUri != null) {
                        val metaLine = buildString {
                            if (sourceDurationMs > 0L) append(Formatters.wrapLtr(Formatters.formatDuration(sourceDurationMs)))
                            if (sourceSizeBytes > 0L) {
                                if (isNotEmpty()) append(" • ")
                                append(Formatters.formatBytes(sourceSizeBytes))
                            }
                        }
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = "اختر ملفاً تملكه أو تملك حق معالجته للتحليل أو الفصل",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { audioPicker.launch(arrayOf("audio/*", "video/*")) },
                    modifier = Modifier.testTag("sep_pick_source_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("اختيار")
                }
            }
        }

        if (isBusy) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = busyLabel.ifBlank { "جارٍ المعالجة..." },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = viewModel::cancelActiveOperation,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = "إلغاء العملية")
                        }
                    }
                    LinearProgressIndicator(
                        progress = { SliderSafety.safeProgressFraction(busyProgress) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Section Tabs
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(SeparationStudioTab.entries) { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text(tab.labelAr) },
                    leadingIcon = {
                        Icon(
                            imageVector = when (tab) {
                                SeparationStudioTab.SEPARATE_AND_MIX -> Icons.Default.GraphicEq
                                SeparationStudioTab.AUDIO_INTELLIGENCE -> Icons.Default.Insights
                                SeparationStudioTab.MODELS_AND_CLOUD -> Icons.Default.Memory
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("sep_tab_${tab.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (exportedFiles.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val latest = exportedFiles.first()
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "آخر ملف مصدّر (${exportedFiles.size} إجمالاً): ${latest.name}",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onPlayMedia(Uri.fromFile(latest).toString(), latest.nameWithoutExtension, true)
                        }
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تشغيل")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeTab) {
                SeparationStudioTab.SEPARATE_AND_MIX -> AudioSeparationAndMixerPanel(
                    viewModel = viewModel,
                    onOpenModelsTab = { activeTab = SeparationStudioTab.MODELS_AND_CLOUD },
                    onPlayFile = onPlayMedia
                )
                SeparationStudioTab.AUDIO_INTELLIGENCE -> AudioIntelligencePanel(
                    viewModel = viewModel,
                    onOpenInAudioStudio = onOpenInAudioStudio
                )
                SeparationStudioTab.MODELS_AND_CLOUD -> ModelsAndExternalCloudPanel(
                    viewModel = viewModel,
                    onPickLocalOnnx = { onnxFilePicker.launch(arrayOf("*/*")) }
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ExternalUploadConsentDialog(
    consent: PendingExternalUploadConsent,
    onApprove: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CloudUpload, contentDescription = null) },
        title = { Text("موافقة صريحة قبل رفع الملف") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "بإتمام هذه العملية، سيتم إرسال ملفك خارج الجهاز وفق التفاصيل التالية:",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text("1. اسم الخدمة: ${consent.config.serviceName.ifBlank { "خادم خارجي مخصص" }}", style = MaterialTheme.typography.bodySmall)
                Text("   العنوان: ${Formatters.wrapLtr(consent.config.endpointUrl)}", style = MaterialTheme.typography.labelSmall)
                Text("2. الملف الذي سيُرسل: ${consent.fileName} (${Formatters.wrapLtr(consent.fileSizeDisplay)} • ${Formatters.wrapLtr(consent.durationDisplay)})", style = MaterialTheme.typography.bodySmall)
                Text("3. البيانات المرسلة: الملف الصوتي المحدد + نمط الفصل والجودة فقط.", style = MaterialTheme.typography.bodySmall)
                Text("4. التكلفة: ${consent.config.pricingDisclosure}", style = MaterialTheme.typography.bodySmall)
                Text("5. سياسة التعامل مع الملف: ${consent.config.retentionPolicyDisclosure}", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = onApprove,
                modifier = Modifier.testTag("sep_external_consent_approve")
            ) {
                Text("أوافق وأرسل الملف")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
