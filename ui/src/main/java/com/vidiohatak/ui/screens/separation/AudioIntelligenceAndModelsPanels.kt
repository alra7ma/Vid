package com.vidiohatak.ui.screens.separation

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AudioSeparationViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioIntelligencePanel(
    viewModel: AudioSeparationViewModel,
    onOpenInAudioStudio: (String) -> Unit
) {
    val sourceUri by viewModel.sourceUri.collectAsStateWithLifecycle()
    val report by viewModel.intelligenceReport.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    SectionCard(title = "الذكاء الصوتي المحلي (Audio Intelligence)", icon = Icons.Default.Insights) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "تحليل إشاري ورياضي مباشر (DSP/MIR) يعمل محلياً دون إنترنت أو نموذج خارجي لاكتشاف الإيقاع والنبضات والصمت والتكرارات ونقاط القص المثالية.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = viewModel::runAudioIntelligenceAnalysis,
                enabled = !isBusy && !sourceUri.isNullOrBlank(),
                modifier = Modifier.fillMaxWidth().testTag("sep_run_intelligence_button")
            ) {
                Icon(Icons.Default.Analytics, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("تحليل الذكاء الصوتي الآن")
            }
        }
    }

    report?.let { r ->
        SectionCard(title = "الإيقاع (BPM) والحدود الموسيقية", icon = Icons.Default.MusicNote) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IntelMetricBadge(
                        label = "سرعة الإيقاع",
                        value = if (r.estimatedBpm > 0f) Formatters.wrapLtr("${r.estimatedBpm.roundToInt()} BPM") else "غير منتظم"
                    )
                    IntelMetricBadge(
                        label = "ثقة الإيقاع",
                        value = Formatters.wrapLtr("${(r.bpmConfidence * 100f).roundToInt()}%")
                    )
                    IntelMetricBadge(
                        label = "النبضات المكتشفة",
                        value = Formatters.wrapLtr("${r.beatTimestampsMs.size}")
                    )
                    IntelMetricBadge(
                        label = "بداية الموسيقى",
                        value = Formatters.wrapLtr(Formatters.formatDuration(r.musicIntroStartMs))
                    )
                    IntelMetricBadge(
                        label = "نهاية الموسيقى",
                        value = Formatters.wrapLtr(Formatters.formatDuration(r.musicOutroEndMs))
                    )
                }
                Text(r.rhythmMeterLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)

                if (r.beatTimestampsMs.isNotEmpty()) {
                    Text(
                        text = "عينة من مواضع الضربات الأولى: " +
                            r.beatTimestampsMs.take(10).joinToString(" • ") { Formatters.wrapLtr(Formatters.formatDuration(it)) },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        SectionCard(title = "الصمت وتقسيم التسجيل (${r.splitSegments.size} أجزاء)", icon = Icons.Default.ContentCut) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (r.silenceRegions.isEmpty()) "لم يُرصد صمت طويل (أكثر من 350 مللي ثانية)."
                    else "مناطق الصمت المكتشفة (${r.silenceRegions.size}):",
                    style = MaterialTheme.typography.labelLarge
                )
                r.silenceRegions.take(6).forEach { s ->
                    Text(
                        text = "• صمت من ${Formatters.wrapLtr(Formatters.formatDuration(s.startMs))} إلى ${Formatters.wrapLtr(Formatters.formatDuration(s.endMs))} (المدة ${Formatters.wrapLtr("${s.durationMs} ms")})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(Modifier.height(4.dp))
                Text("تقسيم التسجيل المقترح:", style = MaterialTheme.typography.labelLarge)
                r.splitSegments.forEach { seg ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(seg.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(
                                text = Formatters.wrapLtr("${Formatters.formatDuration(seg.startMs)} → ${Formatters.formatDuration(seg.endMs)}"),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        SectionCard(title = "المقاطع المتكررة واقتراحات القص والانتقالات", icon = Icons.Default.Repeat) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (r.repeatedSections.isEmpty()) "لم تُكتشف مقاطع موسيقية متكررة بتشابه طيفي ≥ 90%."
                    else "المقاطع المتشابهة المكتشفة (${r.repeatedSections.size}):",
                    style = MaterialTheme.typography.labelLarge
                )
                r.repeatedSections.forEach { rep ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "${rep.groupLabel} (تشابه ${Formatters.wrapLtr("${(rep.similarityScore * 100).roundToInt()}%")})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "الموضع الأول: ${Formatters.wrapLtr("${Formatters.formatDuration(rep.firstStartMs)}–${Formatters.formatDuration(rep.firstEndMs)}")} ↔ التكرار: ${Formatters.wrapLtr("${Formatters.formatDuration(rep.matchStartMs)}–${Formatters.formatDuration(rep.matchEndMs)}")}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                if (r.suggestedCuts.isNotEmpty()) {
                    Text("نقاط القص المقترحة:", style = MaterialTheme.typography.labelLarge)
                    r.suggestedCuts.forEach { cut ->
                        Text(
                            text = "• ${Formatters.wrapLtr(Formatters.formatDuration(cut.timestampMs))}: ${cut.reasonAr}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (r.suggestedTransitions.isNotEmpty()) {
                    Text("الانتقالات المقترحة:", style = MaterialTheme.typography.labelLarge)
                    r.suggestedTransitions.forEach { tr ->
                        Text(
                            text = "• ${Formatters.wrapLtr(Formatters.formatDuration(tr.timestampMs))} — ${tr.suggestedTransitionAr} (${tr.reasonAr})",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                sourceUri?.let { uri ->
                    FilledTonalButton(
                        onClick = { onOpenInAudioStudio(uri) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تطبيق القص في استوديو الصوت")
                    }
                }
            }
        }
    }
}

@Composable
private fun IntelMetricBadge(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsAndExternalCloudPanel(
    viewModel: AudioSeparationViewModel,
    onPickLocalOnnx: () -> Unit
) {
    val deviceCaps by viewModel.deviceCapabilities.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val downloadingId by viewModel.downloadingModelId.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val downloadSizeNote by viewModel.downloadSizeNote.collectAsStateWithLifecycle()
    val externalConfig by viewModel.externalConfig.collectAsStateWithLifecycle()
    val useExternal by viewModel.useExternalExecution.collectAsStateWithLifecycle()

    // 1. Hardware & Device Compatibility Card
    SectionCard(title = "توافق الجهاز ومحرك ONNX Runtime", icon = Icons.Default.Memory) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "المعماريات: ${Formatters.wrapLtr(deviceCaps.supportedAbis.joinToString(", "))} • 64-bit: ${if (deviceCaps.is64Bit) "مدعوم" else "لا"}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "الذاكرة RAM الكلية: ${Formatters.wrapLtr("${deviceCaps.totalRamMb} MB")} (المتاحة: ${Formatters.wrapLtr("${deviceCaps.availableRamMb} MB")}) • التخزين الحر: ${Formatters.wrapLtr("${deviceCaps.freeStorageMb} MB")}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "إصدار محرك التشغيل المحلي: ${Formatters.wrapLtr("ONNX Runtime Android ${deviceCaps.onnxRuntimeVersion}")}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    // 2. Installed Models
    SectionCard(title = "النماذج المثبتة والمفحوصة محلياً (${installedModels.size})", icon = Icons.Default.CheckCircle) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (installedModels.isEmpty()) {
                Text(
                    text = "لا يوجد أي نموذج فصل مثبت حالياً. نزّل نموذجاً من القائمة أدناه أو استورد ملف .onnx محلياً.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                installedModels.forEach { m ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.spec.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "الإدخال: ${Formatters.wrapLtr(m.inputSummary)} • الإخراج: ${Formatters.wrapLtr(m.outputSummary)}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = "المسارات: ${m.detectedStems.joinToString(" • ") { it.labelAr }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { viewModel.deleteInstalledModel(m) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف النموذج ${m.spec.fileName}")
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onPickLocalOnnx,
                modifier = Modifier.fillMaxWidth().testTag("sep_import_onnx_button")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("استيراد ملف نموذج (.onnx) من الجهاز وفحصه")
            }
        }
    }

    // 3. Official Open-Source Model Catalog with full required disclosures
    SectionCard(title = "كتالوج النماذج الحقيقية مفتوحة المصدر", icon = Icons.Default.Download) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            viewModel.catalogModels.forEach { spec ->
                val isInstalled = installedModels.any { it.spec.id == spec.id }
                val isDownloadingThis = downloadingId == spec.id
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(spec.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(Formatters.wrapLtr(spec.sizeDisplay), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text("المصدر: ${Formatters.wrapLtr(spec.sourceRepoLabel)}", style = MaterialTheme.typography.labelSmall)
                        Text("الترخيص: ${Formatters.wrapLtr(spec.license)}", style = MaterialTheme.typography.labelSmall)
                        Text("المسارات المدعومة: ${spec.supportedStems.joinToString("، ") { it.labelAr }}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        Text("متطلبات الجهاز: ${Formatters.wrapLtr("RAM ≥ ${spec.minRamGb} GB • ABI: ${spec.recommendedAbis.joinToString()}")}", style = MaterialTheme.typography.labelSmall)
                        Text("اللغات: ${spec.languagesNoteAr}", style = MaterialTheme.typography.labelSmall)
                        Text("القيود: ${spec.limitationsAr}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Spacer(Modifier.height(4.dp))
                        if (isDownloadingThis) {
                            LinearProgressIndicator(progress = { SliderSafety.safeProgressFraction(downloadProgress) }, modifier = Modifier.fillMaxWidth())
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(downloadSizeNote, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = viewModel::cancelModelDownload) {
                                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إلغاء")
                                }
                            }
                        } else if (isInstalled) {
                            Text("مثبت ومفحوص وجاهز للتشغيل المحلي ✓", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        } else {
                            Button(
                                onClick = { viewModel.downloadCatalogModel(spec) },
                                enabled = downloadingId == null,
                                modifier = Modifier.fillMaxWidth().testTag("sep_download_${spec.id}")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("تنزيل النموذج بموافقتي (${Formatters.wrapLtr(spec.sizeDisplay)})")
                            }
                        }
                    }
                }
            }
        }
    }

    // 4. Local Priority vs Optional External Service (#7)
    SectionCard(title = "التشغيل المحلي والخدمة الخارجية الاختيارية", icon = Icons.Default.Cloud) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "الأولوية الافتراضية دائماً للتشغيل المحلي على جهازك. يمكنك ربط خادم فصل خارجي اختياري خاص بك عند الحاجة، ولن يتم رفع أي ملف إلا بعد موافقتك الصريحة على تفاصيل الرفع.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الوضع الحالي:", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useExternal,
                        onClick = { viewModel.setUseExternalExecution(false) },
                        label = { Text("محلي (الأولوية)") }
                    )
                    FilterChip(
                        selected = useExternal,
                        onClick = { viewModel.setUseExternalExecution(true) },
                        label = { Text("خادم خارجي") }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تفعيل الخادم الخارجي الاختياري", modifier = Modifier.weight(1f))
                Switch(
                    checked = externalConfig.enabled,
                    onCheckedChange = { enabled ->
                        viewModel.updateExternalConfig { it.copy(enabled = enabled) }
                    }
                )
            }

            OutlinedTextField(
                value = externalConfig.serviceName,
                onValueChange = { s -> viewModel.updateExternalConfig { it.copy(serviceName = s) } },
                label = { Text("اسم الخدمة الخارجية") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = externalConfig.endpointUrl,
                onValueChange = { u -> viewModel.updateExternalConfig { it.copy(endpointUrl = u) } },
                label = { Text("رابط خادم الفصل (HTTPS Multipart Endpoint)") },
                placeholder = { Text(Formatters.wrapLtr("https://your-server.example/separate")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = externalConfig.authHeaderToken,
                onValueChange = { t -> viewModel.updateExternalConfig { it.copy(authHeaderToken = t) } },
                label = { Text("رمز التفويض (Bearer Token اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = externalConfig.pricingDisclosure,
                onValueChange = { p -> viewModel.updateExternalConfig { it.copy(pricingDisclosure = p) } },
                label = { Text("توضيح التكلفة للمستخدم") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = externalConfig.retentionPolicyDisclosure,
                onValueChange = { r -> viewModel.updateExternalConfig { it.copy(retentionPolicyDisclosure = r) } },
                label = { Text("سياسة التعامل مع الملف والاحتفاظ به") },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
