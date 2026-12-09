package com.vidiohatak.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.MediaAudioOption
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.QualityPreset
import com.vidiohatak.domain.SmartMediaAnalysis
import com.vidiohatak.downloader.UltimateQualitySelector

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartMediaAnalyzerSheet(
    analysis: SmartMediaAnalysis?,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onStartDownload: (SmartMediaAnalysis, MediaQualityOption, MediaAudioOption?, DownloadPriority) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedPreset by remember(analysis?.resolvedUrl) { mutableStateOf(QualityPreset.HIGHEST) }
    var selectedQuality by remember(analysis?.resolvedUrl) {
        mutableStateOf(
            analysis?.qualityOptions?.let { UltimateQualitySelector.selectQuality(it, QualityPreset.HIGHEST) }
        )
    }
    var selectedAudio by remember(analysis?.resolvedUrl) {
        mutableStateOf(analysis?.audioOptions?.firstOrNull { it.isDefault } ?: analysis?.audioOptions?.firstOrNull())
    }
    var selectedPriority by remember { mutableStateOf(DownloadPriority.NORMAL) }

    LaunchedEffect(analysis, selectedPreset) {
        if (analysis != null && selectedPreset != QualityPreset.MANUAL) {
            selectedQuality = UltimateQualitySelector.selectQuality(analysis.qualityOptions, selectedPreset)
        } else if (analysis != null && selectedQuality == null) {
            selectedQuality = analysis.qualityOptions.firstOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.HighQuality, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "محلل الوسائط ومحدد الجودة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "عرض البيانات المتاحة فعلياً دون أي معلومات مختلقة",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isLoading && analysis == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("جاري فحص ترويسات الوسائط وقوائم الجودة المتاحة...", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(16.dp))
                return@ModalBottomSheet
            }

            if (analysis == null) {
                Text("تعذر تحميل بيانات الوسائط.", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                return@ModalBottomSheet
            }

            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (!analysis.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = analysis.thumbnailUrl,
                    contentDescription = "غلاف الفيديو",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            Text(
                text = analysis.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(onClick = {}, label = { Text(analysis.platform.labelAr) })
                AssistChip(onClick = {}, label = { Text(analysis.downloadStatusLabel) })
                analysis.fileFormat?.let { fmt ->
                    AssistChip(onClick = {}, label = { Text(Formatters.wrapLtr(fmt)) })
                }
                if (analysis.isDownloadable) {
                    AssistChip(
                        onClick = {},
                        label = { Text(if (analysis.supportsRange) "يدعم الاستئناف" else "تنزيل متصل") },
                        leadingIcon = {
                            Icon(
                                if (analysis.supportsRange) Icons.Default.CheckCircle else Icons.Default.Info,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            // Genuine metadata card — strictly omitting unavailable fields
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("معلومات الوسائط المتاحة (Smart Media Analyzer)", fontWeight = FontWeight.SemiBold)
                    analysis.authorName?.let {
                        Text("صاحب المحتوى: $it", style = MaterialTheme.typography.bodySmall)
                    }
                    analysis.durationMs?.takeIf { it > 0L }?.let { dur ->
                        Text("المدة: ${Formatters.formatDurationMs(dur)}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (analysis.width != null && analysis.height != null) {
                        Text(
                            "الأبعاد: ${Formatters.wrapLtr("${analysis.width}x${analysis.height}")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    analysis.resolutionLabel?.let {
                        Text("الدقة: ${Formatters.wrapLtr(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                    analysis.fps?.let {
                        Text("معدل الإطارات: ${Formatters.wrapLtr("${it.toInt()} FPS")}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "الصيغة: ${Formatters.wrapLtr(analysis.mimeType)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "الحجم المتوقع: ${analysis.expectedSizeBytes?.let { Formatters.formatBytes(it) } ?: "غير محدد من الخادم"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "خيارات الصوت: ${if (analysis.audioOptions.isEmpty()) "غير متاحة" else analysis.audioOptions.joinToString(" • ") { it.label }}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (!analysis.isDownloadable) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(6.dp))
                            Text("التنزيل المباشر غير متاح", fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = analysis.restrictionNote ?: "لا يسمح المصدر أو المنصة بتنزيل هذا المحتوى مباشرة.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val officialUrl = analysis.inspectionReport.officialPlaybackUrl ?: analysis.resolvedUrl
                        if (officialUrl.startsWith("http")) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(officialUrl)))
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("فتح في المنصة الرسمية")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                return@ModalBottomSheet
            }

            HorizontalDivider()

            Text("وضع اختيار الجودة (Ultimate Quality Selector)", fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = { selectedPreset = preset },
                        label = { Text(preset.labelAr) },
                        modifier = Modifier.testTag("quality_preset_${preset.name.lowercase()}")
                    )
                }
            }

            if (analysis.qualityOptions.isNotEmpty()) {
                Text("الجودات المتاحة فعلياً (${analysis.qualityOptions.size})", fontWeight = FontWeight.SemiBold)
                analysis.qualityOptions.forEach { option ->
                    val isSelected = selectedQuality?.id == option.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedPreset = QualityPreset.MANUAL
                                selectedQuality = option
                            }
                            .testTag("quality_option_${option.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    selectedPreset = QualityPreset.MANUAL
                                    selectedQuality = option
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                if (option.hasVideo) Icons.Default.Movie else Icons.Default.AudioFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(option.label)
                                        if (option.width != null && option.height != null) {
                                            append(" (${Formatters.wrapLtr("${option.width}x${option.height}")})")
                                        }
                                        option.fps?.let { append(" • ${Formatters.wrapLtr("${it.toInt()} FPS")}") }
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = buildString {
                                        append(Formatters.wrapLtr(option.formatExt.uppercase()))
                                        append(" • ")
                                        append(option.expectedSizeBytes?.let { Formatters.formatBytes(it) } ?: "حجم متدفق")
                                        option.audioInfo?.let { append(" • $it") }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (analysis.audioOptions.size > 1) {
                Text("مسار الصوت", fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    analysis.audioOptions.forEach { aud ->
                        FilterChip(
                            selected = selectedAudio?.id == aud.id,
                            onClick = { selectedAudio = aud },
                            label = { Text(aud.label) }
                        )
                    }
                }
            }

            Text("أولوية التنزيل", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DownloadPriority.entries.forEach { p ->
                    FilterChip(
                        selected = selectedPriority == p,
                        onClick = { selectedPriority = p },
                        label = { Text(p.labelAr) }
                    )
                }
            }

            val chosen = selectedQuality
            Button(
                onClick = {
                    if (chosen != null) {
                        onStartDownload(analysis, chosen, selectedAudio, selectedPriority)
                    }
                },
                enabled = chosen != null && !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_analyzer_confirm_download_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (chosen != null) "بدء التنزيل (${chosen.label})" else "اختر جودة متاحة"
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
