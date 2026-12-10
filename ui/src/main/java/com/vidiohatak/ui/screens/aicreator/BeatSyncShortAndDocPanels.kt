package com.vidiohatak.ui.screens.aicreator

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.BeatSyncAnalysis
import com.vidiohatak.domain.BeatSyncMode
import com.vidiohatak.domain.DocumentaryConfig
import com.vidiohatak.domain.ShortClipCandidate
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BeatSyncPanel(
    analysis: BeatSyncAnalysis,
    mediaCount: Int,
    onPickMedia: () -> Unit,
    onPickMusicForBeat: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "مزامنة الموسيقى والإيقاع (Beat Sync)", icon = Icons.Default.GraphicEq) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickMusicForBeat, modifier = Modifier.testTag("beat_sync_pick_audio")) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(analysis.audioTitle.ifBlank { "اختيار موسيقى وتحليل BPM" })
                    }
                    OutlinedButton(onClick = onPickMedia) {
                        Text("الوسائط ($mediaCount)")
                    }
                }

                if (analysis.bpm > 0f) {
                    Text(
                        "الإيقاع المكتشف: ${Formatters.wrapLtr("${analysis.bpm.roundToInt()} BPM")} • عدد الضربات: ${analysis.beatTimestampsMs.size} • ${analysis.rhythmLabelAr}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(analysis.rhythmLabelAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (analysis.waveformPeaks.isNotEmpty()) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    ) {
                        val peaks = analysis.waveformPeaks
                        val barW = size.width / peaks.size.coerceAtLeast(1)
                        peaks.forEachIndexed { idx, peak ->
                            val bh = (peak.coerceIn(0.05f, 1f) * size.height * 0.85f)
                            val x = idx * barW + barW * 0.5f
                            drawLine(
                                color = primary,
                                start = Offset(x, size.height - bh),
                                end = Offset(x, size.height),
                                strokeWidth = (barW * 0.6f).coerceAtLeast(2f)
                            )
                        }
                        val dur = analysis.durationMs.coerceAtLeast(1L).toFloat()
                        analysis.beatTimestampsMs.take(64).forEach { beatMs ->
                            val bx = (beatMs / dur).coerceIn(0f, 1f) * size.width
                            drawLine(
                                color = secondary,
                                start = Offset(bx, 0f),
                                end = Offset(bx, size.height * 0.45f),
                                strokeWidth = 2f
                            )
                        }
                    }
                }

                Text("سرعة القطع والمزامنة:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BeatSyncMode.entries.forEach { mode ->
                        FilterChip(
                            selected = analysis.syncMode == mode,
                            onClick = { viewModel.setBeatSyncMode(mode) },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                if (analysis.syncMode == BeatSyncMode.MANUAL) {
                    val beatRange = SliderSafety.safeSliderRange(1f, 8f)
                    Text("عدد الضربات لكل مقطع: ${analysis.manualBeatsPerCut}")
                    Slider(
                        value = SliderSafety.safeSliderValue(analysis.manualBeatsPerCut.toFloat(), beatRange),
                        onValueChange = { viewModel.setManualBeatSettings(it.roundToInt(), analysis.manualOffsetMs) },
                        valueRange = beatRange
                    )
                    val offsetRange = SliderSafety.safeSliderRange(-500f, 500f)
                    Text("إزاحة التوقيت: ${Formatters.wrapLtr("${analysis.manualOffsetMs}ms")}")
                    Slider(
                        value = SliderSafety.safeSliderValue(analysis.manualOffsetMs.toFloat(), offsetRange),
                        onValueChange = { viewModel.setManualBeatSettings(analysis.manualBeatsPerCut, it.roundToInt().toLong()) },
                        valueRange = offsetRange
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShortVideoMakerPanel(
    candidates: List<ShortClipCandidate>,
    selectedShortId: String?,
    focusFrameBitmap: Bitmap?,
    mediaCount: Int,
    onPickVideos: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    var clipSec by remember { mutableIntStateOf(8) }
    val selected = candidates.firstOrNull { it.id == selectedShortId } ?: candidates.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "صانع الفيديوهات القصيرة (9:16 + Auto Reframe)", icon = Icons.Default.ContentCut) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickVideos) {
                        Text("إضافة فيديوهات طويلة ($mediaCount)")
                    }
                }
                val secRange = SliderSafety.safeSliderRange(3f, 25f)
                Text("مدة كل مقطع قصير: ${Formatters.wrapLtr("${clipSec}s")}")
                Slider(
                    value = SliderSafety.safeSliderValue(clipSec.toFloat(), secRange),
                    onValueChange = { clipSec = it.roundToInt() },
                    valueRange = secRange
                )
                Button(
                    onClick = { viewModel.extractShortCandidatesFromVideos(clipSec) },
                    modifier = Modifier.fillMaxWidth().testTag("short_maker_extract_btn")
                ) {
                    Text("استخراج مقاطع قصيرة 9:16 مع تحديد التركيز")
                }
            }
        }

        if (selected != null) {
            SectionCard(title = "تحديد موضع التركيز يدوياً أو تلقائياً (ROI)", icon = Icons.Default.CenterFocusStrong) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "انقر على الإطار لتحديد نقطة التركيز التي تبقى في منتصف فيديو 9:16، أو استخدم Auto Reframe:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black)
                            .pointerInput(selected.id) {
                                detectTapGestures { offset ->
                                    val fx = (offset.x / size.width.toFloat()).coerceIn(0.1f, 0.9f)
                                    val fy = (offset.y / size.height.toFloat()).coerceIn(0.1f, 0.9f)
                                    viewModel.setShortManualRoi(selected.id, fx, fy)
                                }
                            }
                    ) {
                        if (focusFrameBitmap != null) {
                            Image(
                                bitmap = focusFrameBitmap.asImageBitmap(),
                                contentDescription = "إطار المقطع المختار لتحديد موضع التركيز",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = selected.focusX * size.width
                            val cy = selected.focusY * size.height
                            drawCircle(Color.Yellow, radius = 26f, center = Offset(cx, cy), style = Stroke(width = 4f))
                            drawLine(Color.Yellow, Offset(cx - 34f, cy), Offset(cx + 34f, cy), strokeWidth = 2f)
                            drawLine(Color.Yellow, Offset(cx, cy - 34f), Offset(cx, cy + 34f), strokeWidth = 2f)
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { viewModel.applyAutoReframeSelectedShort() }) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto Reframe تلقائي")
                        }
                        Button(
                            onClick = { viewModel.exportShortBatch() },
                            modifier = Modifier.testTag("short_batch_export_btn")
                        ) {
                            Text("تصدير المحدد جماعياً (${candidates.count { it.selectedForBatch }})")
                        }
                    }

                    OutlinedTextField(
                        value = selected.headline,
                        onValueChange = { viewModel.updateShortTexts(selected.id, it, selected.subtitleText) },
                        label = { Text("عنوان أعلى المقطع") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = selected.subtitleText,
                        onValueChange = { viewModel.updateShortTexts(selected.id, selected.headline, it) },
                        label = { Text("ترجمة أسفل المقطع") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (candidates.isNotEmpty()) {
            SectionCard(title = "المقاطع القصيرة (${candidates.size})") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (item.id == selected?.id) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.selectedForBatch,
                                    onCheckedChange = { viewModel.toggleShortSelectedForBatch(item.id) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${Formatters.formatDurationMs(item.startMs)} → ${Formatters.formatDurationMs(item.endMs)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                OutlinedButton(onClick = { viewModel.selectShortCandidate(item.id) }) {
                                    Text("تعديل")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentaryMakerPanel(
    config: DocumentaryConfig,
    isRecordingVoiceover: Boolean,
    onPickVoiceover: () -> Unit,
    onPickMusic: () -> Unit,
    onRequestMicVoiceover: () -> Unit,
    onPickChapterMedia: (chapterId: String) -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "صانع الأفلام الوثائقية (Documentary Maker)", icon = Icons.AutoMirrored.Filled.MenuBook) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "اجمع موادك وقسّم المشروع إلى فصول مع تعليق صوتي وموسيقى مرخصة. يعتمد تقسيم الفصول الذكي حصراً على ملاحظاتك دون اختلاق وقائع تاريخية.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = config.title,
                    onValueChange = { viewModel.updateDocumentaryMeta(it, config.introTitle, config.outroTitle, config.userFactsNotes) },
                    label = { Text("اسم الفيلم الوثائقي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.introTitle,
                    onValueChange = { viewModel.updateDocumentaryMeta(config.title, it, config.outroTitle, config.userFactsNotes) },
                    label = { Text("نص المقدمة (Intro)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.outroTitle,
                    onValueChange = { viewModel.updateDocumentaryMeta(config.title, config.introTitle, it, config.userFactsNotes) },
                    label = { Text("نص الخاتمة (Outro)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.userFactsNotes,
                    onValueChange = { viewModel.updateDocumentaryMeta(config.title, config.introTitle, config.outroTitle, it) },
                    label = { Text("حقائق وملاحظات المشروع (لتوليد الفصول منها فقط)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.generateDocChaptersFromUserNotes(4) }) {
                        Text("تقسيم الفصول من ملاحظاتي")
                    }
                    FilledTonalButton(onClick = { viewModel.addManualDocumentaryChapter() }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة فصل يدوياً")
                    }
                    OutlinedButton(onClick = onPickMusic) {
                        Text(config.musicAsset?.title ?: "موسيقى مرخصة")
                    }
                    OutlinedButton(onClick = onPickVoiceover) {
                        Text(config.voiceoverAsset?.title ?: "ملف تعليق")
                    }
                    FilledTonalButton(onClick = onRequestMicVoiceover) {
                        Icon(if (isRecordingVoiceover) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isRecordingVoiceover) "إيقاف التسجيل" else "تسجيل تعليق")
                    }
                }
            }
        }

        if (config.chapters.isNotEmpty()) {
            SectionCard(title = "فصول الوثائقي (${config.chapters.size})") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    config.chapters.forEachIndexed { idx, ch ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("الفصل ${idx + 1}", fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = ch.chapterTitle,
                                    onValueChange = { t -> viewModel.updateDocumentaryChapter(ch.id) { it.copy(chapterTitle = t) } },
                                    label = { Text("عنوان الفصل") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ch.narrationScript,
                                    onValueChange = { s -> viewModel.updateDocumentaryChapter(ch.id) { it.copy(narrationScript = s) } },
                                    label = { Text("نص التعليق والترجمة") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = { onPickChapterMedia(ch.id) }) {
                                        Text(if (ch.mediaUri != null) "تغيير وسائط الفصل" else "اختيار صورة/فيديو للفصل")
                                    }
                                    Text("${ch.durationSec} ث", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
