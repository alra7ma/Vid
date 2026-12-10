package com.vidiohatak.ui.screens.audiostudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.vidiohatak.domain.AudioMasteringPreset
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AudioStudioViewModel
import kotlin.math.roundToInt

private enum class DspToolGroup(val labelAr: String) {
    BASICS_FADE("الأساسيات والـFade"),
    EQ_5_BAND("المعادل 5-Band EQ"),
    PITCH_TIME_SILENCE("النبرة والسرعة والصمت"),
    CLEANUP_SPEECH("تنظيف الصوت والكلام"),
    DYNAMICS_FX("الضغط والـLimiter والصدى")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioEditorPanel(viewModel: AudioStudioViewModel) {
    val clips by viewModel.editorClips.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val dsp by viewModel.dspConfig.collectAsStateWithLifecycle()
    val beforeWave by viewModel.beforeWaveform.collectAsStateWithLifecycle()
    val afterWave by viewModel.afterWaveform.collectAsStateWithLifecycle()
    val beforeMetrics by viewModel.beforeMetrics.collectAsStateWithLifecycle()
    val afterMetrics by viewModel.afterMetrics.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPreviewPlaying.collectAsStateWithLifecycle()
    val isAfterMode by viewModel.previewIsAfterMode.collectAsStateWithLifecycle()
    val progress by viewModel.previewProgress.collectAsStateWithLifecycle()
    val exportFmt by viewModel.editorExportFormat.collectAsStateWithLifecycle()
    val capabilities by viewModel.formatCapabilities.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var activeGroup by remember { mutableStateOf(DspToolGroup.BASICS_FADE) }

    val clipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addEditorClips(uris)
    }

    // Clip Timeline & Controls
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("مقاطع الخط الزمني (${clips.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                FilledTonalButton(
                    onClick = { clipPicker.launch(arrayOf("audio/*", "video/*")) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("audio_editor_add_clips_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة مقاطع")
                }
            }

            if (clips.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(clips, key = { _, c -> c.id }) { idx, clip ->
                        val selected = clip.id == selectedId
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .width(156.dp)
                                .clickable { viewModel.selectEditorClip(clip.id) }
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(clip.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                WaveformVisualizerCanvas(peaks = clip.waveformPeaks, modifier = Modifier.fillMaxWidth().height(34.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { viewModel.moveEditorClip(idx, idx - 1) }, enabled = idx > 0, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "تقديم", modifier = Modifier.size(16.dp))
                                    }
                                    Text(Formatters.wrapLtr(Formatters.formatDurationMs(clip.effectiveDurationMs)), style = MaterialTheme.typography.labelSmall)
                                    IconButton(onClick = { viewModel.moveEditorClip(idx, idx + 1) }, enabled = idx < clips.lastIndex, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "تأخير", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                val selectedClip = clips.firstOrNull { it.id == selectedId } ?: clips.first()
                val clipRangeBounds = SliderSafety.safeSliderRange(0f, selectedClip.sourceDurationMs.coerceAtLeast(500L).toFloat())
                Text("قص المقطع المحدد: ${Formatters.wrapLtr("${Formatters.formatDurationMs(selectedClip.trimStartMs)} - ${Formatters.formatDurationMs(selectedClip.trimEndMs)}")}")
                RangeSlider(
                    value = SliderSafety.safeClosedRange(selectedClip.trimStartMs.toFloat(), selectedClip.trimEndMs.toFloat(), clipRangeBounds),
                    onValueChange = { r ->
                        viewModel.updateEditorClip(selectedClip.id) {
                            it.copy(trimStartMs = r.start.toLong(), trimEndMs = r.endInclusive.toLong())
                        }
                    },
                    valueRange = clipRangeBounds
                )
                Text("Crossfade مع المقطع التالي (${Formatters.wrapLtr("${selectedClip.crossfadeWithNextMs}ms")})")
                Slider(
                    value = SliderSafety.safeSliderValue(selectedClip.crossfadeWithNextMs.toFloat(), 0f..3000f),
                    onValueChange = { ms -> viewModel.updateEditorClip(selectedClip.id) { it.copy(crossfadeWithNextMs = ms.toLong()) } },
                    valueRange = 0f..3000f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.splitSelectedClipAtMidpoint() }) {
                        Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تقسيم")
                    }
                    OutlinedButton(onClick = { viewModel.deleteEditorClip(selectedClip.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حذف المقطع")
                    }
                }
            }
        }
    }

    // Before vs After Preview Card
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("معاينة قبل وبعد المعالجة (A/B)", fontWeight = FontWeight.Bold)
            WaveformVisualizerCanvas(
                peaks = if (isAfterMode) afterWave else beforeWave,
                progressFraction = if (isPlaying) progress else 0f,
                modifier = Modifier.fillMaxWidth().height(54.dp)
            )
            AudioMetricsSummaryRow("قبل", beforeMetrics)
            AudioMetricsSummaryRow("بعد", afterMetrics)
            if (isPlaying) LinearProgressIndicator(progress = { SliderSafety.safeProgressFraction(progress) }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = clips.isNotEmpty(),
                    onClick = { viewModel.toggleABPreview(afterEffects = false) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(if (isPlaying && !isAfterMode) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("قبل المعالجة")
                }
                Button(
                    enabled = clips.isNotEmpty(),
                    onClick = { viewModel.toggleABPreview(afterEffects = true) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(if (isPlaying && isAfterMode) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("بعد المعالجة")
                }
            }
        }
    }

    // DSP Groups Tabs
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(DspToolGroup.entries) { _, g ->
            FilterChip(selected = activeGroup == g, onClick = { activeGroup = g }, label = { Text(g.labelAr) })
        }
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(activeGroup.labelAr, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { viewModel.resetDspConfig() }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إعادة ضبط")
                }
            }

            when (activeGroup) {
                DspToolGroup.BASICS_FADE -> {
                    Text("مستوى الصوت العام (${Formatters.wrapLtr("${(dsp.volumeGain * 100).roundToInt()}%")})")
                    Slider(value = SliderSafety.safeSliderValue(dsp.volumeGain, 0f..2.2f), onValueChange = { v -> viewModel.updateDspConfig { it.copy(volumeGain = v) } }, valueRange = 0f..2.2f)
                    Text("Fade In (${Formatters.wrapLtr("${dsp.fadeInMs}ms")}) / Fade Out (${Formatters.wrapLtr("${dsp.fadeOutMs}ms")})")
                    Slider(value = SliderSafety.safeSliderValue(dsp.fadeInMs.toFloat(), 0f..4000f), onValueChange = { v -> viewModel.updateDspConfig { it.copy(fadeInMs = v.toLong()) } }, valueRange = 0f..4000f)
                    Slider(value = SliderSafety.safeSliderValue(dsp.fadeOutMs.toFloat(), 0f..4000f), onValueChange = { v -> viewModel.updateDspConfig { it.copy(fadeOutMs = v.toLong()) } }, valueRange = 0f..4000f)
                    Text("اتساع الستيريو Stereo Width (${Formatters.wrapLtr("%.2fx".format(dsp.stereoWidth))})")
                    Slider(value = SliderSafety.safeSliderValue(dsp.stereoWidth, 0f..2.0f), onValueChange = { v -> viewModel.updateDspConfig { it.copy(stereoWidth = v) } }, valueRange = 0f..2.0f)
                }
                DspToolGroup.EQ_5_BAND -> {
                    EqSliderRow("60 Hz (Sub)", dsp.equalizer.subBass60HzDb) { db -> viewModel.updateDspConfig { it.copy(equalizer = it.equalizer.copy(subBass60HzDb = db)) } }
                    EqSliderRow("230 Hz (Bass)", dsp.equalizer.bass230HzDb) { db -> viewModel.updateDspConfig { it.copy(equalizer = it.equalizer.copy(bass230HzDb = db)) } }
                    EqSliderRow("910 Hz (Mid)", dsp.equalizer.mid910HzDb) { db -> viewModel.updateDspConfig { it.copy(equalizer = it.equalizer.copy(mid910HzDb = db)) } }
                    EqSliderRow("3.6 kHz (Presence)", dsp.equalizer.presence3600HzDb) { db -> viewModel.updateDspConfig { it.copy(equalizer = it.equalizer.copy(presence3600HzDb = db)) } }
                    EqSliderRow("14 kHz (Treble)", dsp.equalizer.treble14kHzDb) { db -> viewModel.updateDspConfig { it.copy(equalizer = it.equalizer.copy(treble14kHzDb = db)) } }
                }
                DspToolGroup.PITCH_TIME_SILENCE -> {
                    Text("تغيير النبرة Pitch Shift (${Formatters.wrapLtr("%.1f st".format(dsp.pitchSemitones))})")
                    Slider(value = dsp.pitchSemitones, onValueChange = { v -> viewModel.updateDspConfig { it.copy(pitchSemitones = v) } }, valueRange = -12f..12f)
                    Text("تغيير السرعة دون النبرة Time Stretch (${Formatters.wrapLtr("%.2fx".format(dsp.timeStretch))})")
                    Slider(value = dsp.timeStretch, onValueChange = { v -> viewModel.updateDspConfig { it.copy(timeStretch = v) } }, valueRange = 0.5f..2.0f)
                    SwitchRow("إزالة الصمت تلقائياً (Silence Removal)", dsp.removeSilence) { on -> viewModel.updateDspConfig { it.copy(removeSilence = on) } }
                    SwitchRow("تطبيع مستوى الصوت (Normalize Peak -1dB)", dsp.normalizeEnabled) { on -> viewModel.updateDspConfig { it.copy(normalizeEnabled = on) } }
                }
                DspToolGroup.CLEANUP_SPEECH -> {
                    Text("تقليل التشويش (${Formatters.wrapLtr("${(dsp.noiseReduction * 100).roundToInt()}%")})")
                    Slider(value = dsp.noiseReduction, onValueChange = { v -> viewModel.updateDspConfig { it.copy(noiseReduction = v) } }, valueRange = 0f..1f)
                    SwitchRow("تقليل طنين الكهرباء (${Formatters.wrapLtr("${dsp.humFrequencyHz}Hz Hum Reduction")})", dsp.humReductionEnabled) { on -> viewModel.updateDspConfig { it.copy(humReductionEnabled = on) } }
                    Text("تحسين الكلام ووضوح الصوت (${Formatters.wrapLtr("${(dsp.speechEnhance * 100).roundToInt()}%")})")
                    Slider(value = dsp.speechEnhance, onValueChange = { v -> viewModel.updateDspConfig { it.copy(speechEnhance = v) } }, valueRange = 0f..1f)
                    SwitchRow("بوابة الضوضاء (Noise Gate)", dsp.noiseGateEnabled) { on -> viewModel.updateDspConfig { it.copy(noiseGateEnabled = on) } }
                    Text("تقليل حدة السين والتاء De-Esser (${Formatters.wrapLtr("${(dsp.deEsserStrength * 100).roundToInt()}%")})")
                    Slider(value = dsp.deEsserStrength, onValueChange = { v -> viewModel.updateDspConfig { it.copy(deEsserStrength = v) } }, valueRange = 0f..1f)
                }
                DspToolGroup.DYNAMICS_FX -> {
                    SwitchRow("ضغط المدى الديناميكي (Compressor / DRC)", dsp.compressorEnabled) { on -> viewModel.updateDspConfig { it.copy(compressorEnabled = on) } }
                    if (dsp.compressorEnabled) {
                        Text("نسبة الضغط Ratio (${Formatters.wrapLtr("%.1f:1".format(dsp.compRatio))})")
                        Slider(value = dsp.compRatio, onValueChange = { v -> viewModel.updateDspConfig { it.copy(compRatio = v) } }, valueRange = 1.5f..10f)
                    }
                    SwitchRow("محدد القمم (Peak Limiter)", dsp.limiterEnabled) { on -> viewModel.updateDspConfig { it.copy(limiterEnabled = on) } }
                    Text("صدى قاعة (Reverb: ${Formatters.wrapLtr("${(dsp.reverbMix * 100).roundToInt()}%")})")
                    Slider(value = dsp.reverbMix, onValueChange = { v -> viewModel.updateDspConfig { it.copy(reverbMix = v) } }, valueRange = 0f..1f)
                    Text("تكرار صدى (Echo: ${Formatters.wrapLtr("${(dsp.echoMix * 100).roundToInt()}%")})")
                    Slider(value = dsp.echoMix, onValueChange = { v -> viewModel.updateDspConfig { it.copy(echoMix = v) } }, valueRange = 0f..1f)
                    Text("تأثير الكورس (Chorus: ${Formatters.wrapLtr("${(dsp.chorusMix * 100).roundToInt()}%")})")
                    Slider(value = dsp.chorusMix, onValueChange = { v -> viewModel.updateDspConfig { it.copy(chorusMix = v) } }, valueRange = 0f..1f)
                }
            }

            Spacer(Modifier.height(4.dp))
            Text("صيغة التصدير", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                capabilities.filter { it.supported }.forEach { cap ->
                    FilterChip(selected = exportFmt == cap.format, onClick = { viewModel.setEditorExportFormat(cap.format) }, label = { Text(cap.format.labelAr) })
                }
            }
            Button(
                onClick = { viewModel.exportEditedAudio(useMastered = false) },
                enabled = clips.isNotEmpty() && !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("audio_editor_export_button")
            ) {
                Icon(Icons.Default.DownloadDone, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("حفظ الصوت المعدّل")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioMasteringPanel(viewModel: AudioStudioViewModel) {
    val clips by viewModel.editorClips.collectAsStateWithLifecycle()
    val cfg by viewModel.masteringConfig.collectAsStateWithLifecycle()
    val beforeMetrics by viewModel.beforeMetrics.collectAsStateWithLifecycle()
    val masterMetrics by viewModel.masterAfterMetrics.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("استوديو الماسترنج الاحترافي (Audio Mastering)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (clips.isEmpty()) {
                Text("أضف مقطعاً في تبويب «تحرير الصوت» أو «المسجل» لتطبيق الماسترنج عليه ومقارنة مستويات LUFS والقمم.", style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AudioMasteringPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = cfg.preset == preset,
                        onClick = { viewModel.selectMasteringPreset(preset) },
                        label = { Text(preset.labelAr) }
                    )
                }
            }

            AudioMetricsSummaryRow("الأصل", beforeMetrics)
            AudioMetricsSummaryRow("بعد الماسترنج", masterMetrics)

            Text("تطبيع الجهورية المستهدف (${Formatters.wrapLtr("%.1f LUFS".format(cfg.targetLufs))})")
            Slider(value = cfg.targetLufs, onValueChange = { l -> viewModel.updateMasteringConfig { it.copy(targetLufs = l) } }, valueRange = -23f..-8f)

            Text("سقف القمم Peak Control (${Formatters.wrapLtr("%.1f dBTP".format(cfg.limiterCeilingDb))})")
            Slider(value = cfg.limiterCeilingDb, onValueChange = { c -> viewModel.updateMasteringConfig { it.copy(limiterCeilingDb = c) } }, valueRange = -3.0f..-0.1f)

            Text("إزالة الضوضاء Noise Reduction (${Formatters.wrapLtr("${(cfg.noiseReduction * 100).roundToInt()}%")})")
            Slider(value = cfg.noiseReduction, onValueChange = { n -> viewModel.updateMasteringConfig { it.copy(noiseReduction = n) } }, valueRange = 0f..1f)

            Text("تحسين الوضوح Clarity (${Formatters.wrapLtr("${(cfg.clarityBoost * 100).roundToInt()}%")})")
            Slider(value = cfg.clarityBoost, onValueChange = { c -> viewModel.updateMasteringConfig { it.copy(clarityBoost = c) } }, valueRange = 0f..1f)

            Text("تقليل ذيل الصدى De-Reverb DSP (${Formatters.wrapLtr("${(cfg.deReverbStrength * 100).roundToInt()}%")})")
            Slider(value = cfg.deReverbStrength, onValueChange = { d -> viewModel.updateMasteringConfig { it.copy(deReverbStrength = d) } }, valueRange = 0f..1f)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = clips.isNotEmpty(),
                    onClick = { viewModel.toggleABPreview(afterEffects = false, useMasteringBuffer = true) },
                    modifier = Modifier.weight(1f)
                ) { Text("معاينة قبل") }
                FilledTonalButton(
                    enabled = clips.isNotEmpty(),
                    onClick = { viewModel.toggleABPreview(afterEffects = true, useMasteringBuffer = true) },
                    modifier = Modifier.weight(1f)
                ) { Text("معاينة الماستر") }
            }

            Button(
                onClick = { viewModel.exportEditedAudio(useMastered = true, prefix = "mastered_audio") },
                enabled = clips.isNotEmpty() && !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("export_mastered_audio_button")
            ) {
                Icon(Icons.Default.DownloadDone, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("حفظ نسخة الماستر النهائية")
            }
        }
    }
}

@Composable
private fun EqSliderRow(label: String, valueDb: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Formatters.wrapLtr(label), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(110.dp))
        Slider(value = SliderSafety.safeSliderValue(valueDb, -12f..12f), onValueChange = onChange, valueRange = -12f..12f, modifier = Modifier.weight(1f))
        Text(Formatters.wrapLtr("%+.0fdB".format(valueDb)), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
