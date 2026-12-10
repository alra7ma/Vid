package com.vidiohatak.ui.screens.separation

import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.domain.SeparationQualityMode
import com.vidiohatak.domain.SeparationTaskMode
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AudioSeparationViewModel
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioSeparationAndMixerPanel(
    viewModel: AudioSeparationViewModel,
    onOpenModelsTab: () -> Unit,
    onPlayFile: (String, String, Boolean) -> Unit
) {
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val selectedModelId by viewModel.selectedModelId.collectAsStateWithLifecycle()
    val taskMode by viewModel.taskMode.collectAsStateWithLifecycle()
    val qualityMode by viewModel.qualityMode.collectAsStateWithLifecycle()
    val externalConfig by viewModel.externalConfig.collectAsStateWithLifecycle()
    val useExternal by viewModel.useExternalExecution.collectAsStateWithLifecycle()
    val stems by viewModel.stems.collectAsStateWithLifecycle()
    val mixerFormat by viewModel.mixerExportFormat.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPreviewPlaying.collectAsStateWithLifecycle()
    val previewProgress by viewModel.previewProgress.collectAsStateWithLifecycle()
    val activePreviewLabel by viewModel.activePreviewLabel.collectAsStateWithLifecycle()

    val activeModel = installedModels.firstOrNull { it.spec.id == selectedModelId } ?: installedModels.firstOrNull()
    val canExternal = useExternal && externalConfig.enabled &&
        (externalConfig.endpointUrl.trim().startsWith("https://") || externalConfig.endpointUrl.trim().startsWith("http://"))
    val isSeparationExecutable = (!useExternal && activeModel?.isVerifiedOnnx == true) || canExternal

    // Honest Model Gate: Never show a fake separation button when no verified model is available
    if (!isSeparationExecutable) {
        SectionCard(title = "فصل الغناء والآلات بالذكاء الاصطناعي (غير متاح حالياً)", icon = Icons.Default.Warning) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (useExternal) {
                        "اخترت المعالجة عبر الخدمة الخارجية، لكن لم يتم إعداد رابط خادم صالح وتفعيله بعد."
                    } else {
                        "لا يوجد نموذج فصل مصادر صوتية (ONNX) مثبت ومفحوص على الجهاز حالياً.\n" +
                            "لا يستخدم التطبيق أي خدع خفض ترددات أو طرح قنوات كبديل عن الفصل الحقيقي."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "لإتاحة ميزة الفصل الحقيقي (Vocal Remover / Isolate Vocals / Multi-Stem)، نزّل أحد النماذج المفتوحة المصدر المعتمدة (مثل Kim Vocal 2 أو HTDemucs 4/6 Stems) أو استورد ملف .onnx محلياً من جهازك.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onOpenModelsTab,
                    modifier = Modifier.fillMaxWidth().testTag("sep_go_to_models_button")
                ) {
                    Icon(Icons.Default.Memory, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إدارة وتنزيل نماذج الفصل الحقيقية")
                }
            }
        }
        return
    }

    // Active Model Summary + Supported Stems Disclosure
    SectionCard(title = "المحرك العصبي النشط والعملية المطلوبة", icon = Icons.Default.AutoAwesome) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!useExternal && activeModel != null) {
                Text(
                    text = "النموذج المحلي: ${activeModel.spec.displayName} (${Formatters.wrapLtr(activeModel.spec.sizeDisplay)})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "المسارات المدعومة فعلياً: ${activeModel.detectedStems.joinToString(" • ") { it.labelAr }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (installedModels.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        installedModels.forEach { m ->
                            FilterChip(
                                selected = m.spec.id == activeModel.spec.id,
                                onClick = { viewModel.selectInstalledModel(m.spec.id) },
                                label = { Text(m.spec.displayName) }
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "المسار النشط: الخدمة الخارجية الاختيارية (${externalConfig.serviceName.ifBlank { externalConfig.endpointUrl }})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // Task Mode Selector (Vocal Remover / Isolate Vocals / Multi-Stem)
            Text("نوع الفصل المطلوب:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SeparationTaskMode.entries.forEach { mode ->
                    FilterChip(
                        selected = taskMode == mode,
                        onClick = { viewModel.setTaskMode(mode) },
                        label = {
                            Column {
                                Text(mode.labelAr, fontWeight = FontWeight.SemiBold)
                                Text(mode.subtitleAr, style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Processing Mode (Fast / Balanced / High Quality)
            Text("نمط الجودة والمعالجة:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SeparationQualityMode.entries.forEach { q ->
                    FilterChip(
                        selected = qualityMode == q,
                        onClick = { viewModel.setQualityMode(q) },
                        label = { Text(q.labelAr) }
                    )
                }
            }
            Text(
                text = qualityMode.descriptionAr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Mandatory Quality & Bleed Artifact Disclosure (#6)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "تنبيه جودة الفصل: الفصل الصوتي قد يترك آثاراً طيفية أو تداخلاً خفيفاً للأصوات المتداخلة في الترددات المشتركة حسب كثافة التوزيع الموسيقي.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Button(
                onClick = viewModel::requestSeparationExecution,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("sep_execute_button")
            ) {
                Icon(
                    if (useExternal) Icons.Default.Cloud else Icons.Default.GraphicEq,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(if (useExternal) "بدء الفصل عبر الخدمة الخارجية (يتطلب موافقة)" else "بدء الفصل الحقيقي محلياً عبر ONNX")
            }
        }
    }

    // Stem Mixer (#5)
    if (stems.isNotEmpty()) {
        SectionCard(title = "المازج الاحترافي (Stem Mixer)", icon = Icons.Default.Tune) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Playback Transport for Mix / Stem preview
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = viewModel::playActiveMixedStems,
                                modifier = Modifier.weight(1f).testTag("sep_play_mix_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تشغيل المزيج النشط")
                            }
                            if (isPlaying) {
                                FilledTonalButton(onClick = viewModel::stopPreviewPlayback) {
                                    Icon(Icons.Default.Stop, contentDescription = "إيقاف", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إيقاف")
                                }
                            }
                        }
                        if (isPlaying || activePreviewLabel != null) {
                            Text(
                                text = "المشغّل الآن: ${activePreviewLabel ?: "—"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val safeProg = SliderSafety.safeProgressFraction(previewProgress)
                            LinearProgressIndicator(progress = { safeProg }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                // Individual Stem Strips (only actual separated stems)
                stems.forEach { track ->
                    StemMixerTrackRow(
                        track = track,
                        onPlayStem = { viewModel.playSingleStem(track) },
                        onToggleMute = {
                            viewModel.updateStemTrack(track.stemType) { it.copy(muted = !it.muted) }
                        },
                        onToggleSolo = {
                            viewModel.updateStemTrack(track.stemType) { it.copy(solo = !it.solo) }
                        },
                        onGainChange = { g ->
                            viewModel.updateStemTrack(track.stemType) { it.copy(gain = g) }
                        },
                        onSaveStem = { viewModel.exportSingleStem(track) },
                        onOpenPlayer = {
                            onPlayFile(
                                Uri.fromFile(File(track.filePath)).toString(),
                                track.stemType.labelAr,
                                true
                            )
                        }
                    )
                }

                // Export format & Mix / Batch buttons
                Text("صيغة تصدير المسارات والمزيج:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AudioOutputFormat.WAV, AudioOutputFormat.M4A, AudioOutputFormat.AAC).forEach { fmt ->
                        FilterChip(
                            selected = mixerFormat == fmt,
                            onClick = { viewModel.setMixerExportFormat(fmt) },
                            label = { Text(fmt.labelAr) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = viewModel::exportMergedStemMix,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("sep_export_mix_button")
                    ) {
                        Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("دمج وحفظ المزيج")
                    }
                    FilledTonalButton(
                        onClick = viewModel::exportAllStemsBatch,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("sep_export_batch_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير دفعة (${stems.size})")
                    }
                }
            }
        }
    }
}

@Composable
private fun StemMixerTrackRow(
    track: SeparatedStemTrack,
    onPlayStem: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    onGainChange: (Float) -> Unit,
    onSaveStem: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.stemType.labelAr, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = Formatters.wrapLtr("RMS ${track.rmsDb.roundToInt()} dBFS • Peak ${track.peakDb.roundToInt()} dBFS"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onPlayStem) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "الاستماع لمسار ${track.stemType.labelAr}")
                }
                IconButton(onClick = onSaveStem) {
                    Icon(Icons.Default.Save, contentDescription = "حفظ مسار ${track.stemType.labelAr}")
                }
            }

            // Mini Waveform Strip
            val barColor = if (track.muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
            ) {
                val peaks = track.waveformPeaks
                if (peaks.isEmpty()) return@Canvas
                val barW = (size.width / peaks.size.toFloat()).coerceAtLeast(2f)
                val midY = size.height / 2f
                peaks.forEachIndexed { idx, p ->
                    val h = (p * size.height * 0.9f).coerceAtLeast(3f)
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(idx * barW, midY - h / 2f),
                        size = Size((barW * 0.7f).coerceAtLeast(1.5f), h),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = track.muted,
                    onClick = onToggleMute,
                    label = { Text(if (track.muted) "مكتوم" else "كتم") },
                    leadingIcon = {
                        Icon(
                            if (track.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                FilterChip(
                    selected = track.solo,
                    onClick = onToggleSolo,
                    label = { Text("فردي Solo") }
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = onOpenPlayer) {
                    Text("فتح بالمشغل")
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "المستوى: ${Formatters.wrapLtr("${(track.gain * 100).roundToInt()}%")}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(96.dp)
                )
                Slider(
                    value = SliderSafety.safeSliderValue(track.gain, 0f..2f),
                    onValueChange = onGainChange,
                    valueRange = 0f..2f,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
