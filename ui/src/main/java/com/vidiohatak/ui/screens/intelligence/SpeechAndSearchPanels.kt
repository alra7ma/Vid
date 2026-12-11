package com.vidiohatak.ui.screens.intelligence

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
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.OcrFrameHit
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoIntelligenceIndex
import com.vidiohatak.domain.VideoSearchMatch
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.videoeditor.VideoContentSearchEngine
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeechToTextPanel(
    hasVideo: Boolean,
    isBusy: Boolean,
    sourceLanguage: IntelligenceLanguageOption,
    includeSpeakerTurns: Boolean,
    detectedLanguages: List<String>,
    segments: List<TranscriptSegment>,
    transcriptSearchQuery: String,
    onSelectLanguage: (IntelligenceLanguageOption) -> Unit,
    onToggleSpeakerTurns: (Boolean) -> Unit,
    onStartTranscribe: () -> Unit,
    onSplitSentences: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onUpdateSegment: (id: String, text: String, startMs: Long, endMs: Long, translation: String) -> Unit,
    onExportTxt: () -> Unit,
    onExportSrt: () -> Unit,
    onExportVtt: () -> Unit,
    onJumpToMoment: (Long) -> Unit
) {
    var editingSegment by remember { mutableStateOf<TranscriptSegment?>(null) }

    editingSegment?.let { seg ->
        SegmentEditDialog(
            segment = seg,
            onDismiss = { editingSegment = null },
            onSave = { newText, startSec, endSec, trans ->
                onUpdateSegment(seg.id, newText, (startSec * 1000.0).toLong(), (endSec * 1000.0).toLong(), trans)
                editingSegment = null
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "تحويل الكلام إلى نص (Speech-to-Text)", icon = Icons.Default.GraphicEq) {
            Text(
                text = "يدعم العربية والإنجليزية واللغات المدعومة في Gemini مع كشف تلقائي وطوابع زمنية دقيقة.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IntelligenceLanguageOption.entries.forEach { lang ->
                    FilterChip(
                        selected = sourceLanguage == lang,
                        onClick = { onSelectLanguage(lang) },
                        label = { Text(lang.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تسمية تقريبية للمتحدثين عند تغيّر النبرة",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = includeSpeakerTurns, onCheckedChange = onToggleSpeakerTurns)
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStartTranscribe,
                    enabled = hasVideo && !isBusy,
                    modifier = Modifier.testTag("intel_transcribe_button")
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("بدء التفريغ النصي")
                }
                FilledTonalButton(
                    onClick = onSplitSentences,
                    enabled = segments.isNotEmpty() && !isBusy,
                    modifier = Modifier.testTag("intel_split_sentences_button")
                ) {
                    Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تقسيم الجمل")
                }
            }
            if (detectedLanguages.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "اللغات المكتشفة: ${Formatters.wrapLtr(detectedLanguages.joinToString(", "))}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (segments.isNotEmpty()) {
            SectionCard(title = "مراجعة النص والتصدير (${segments.size})", icon = Icons.Default.ClosedCaption) {
                OutlinedTextField(
                    value = transcriptSearchQuery,
                    onValueChange = onSearchQueryChange,
                    label = { Text("ابحث داخل هذا التفريغ") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("intel_transcript_search_input")
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = onExportTxt, modifier = Modifier.testTag("intel_export_txt_button")) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تصدير TXT")
                    }
                    FilledTonalButton(onClick = onExportSrt, modifier = Modifier.testTag("intel_export_srt_button")) {
                        Text("إنشاء SRT")
                    }
                    FilledTonalButton(onClick = onExportVtt, modifier = Modifier.testTag("intel_export_vtt_button")) {
                        Text("إنشاء WebVTT")
                    }
                }
                Spacer(Modifier.height(10.dp))
                val normQ = VideoContentSearchEngine.normalizeText(transcriptSearchQuery)
                val visible = if (normQ.isBlank()) segments else segments.filter {
                    VideoContentSearchEngine.normalizeText("${it.text} ${it.translatedText}").contains(normQ)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visible.forEach { seg ->
                        ElevatedCard(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AssistChip(
                                        onClick = { onJumpToMoment(seg.startMs) },
                                        label = {
                                            Text(
                                                Formatters.wrapLtr(
                                                    "${Formatters.formatDurationMs(seg.startMs)} - ${Formatters.formatDurationMs(seg.endMs)}"
                                                )
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = "انتقال", modifier = Modifier.size(16.dp)) }
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        seg.speakerLabel?.let { spk ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = spk,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        IconButton(onClick = { editingSegment = seg }) {
                                            Icon(Icons.Default.Edit, contentDescription = "تعديل الجملة")
                                        }
                                    }
                                }
                                Text(seg.text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VideoContentSearchPanel(
    indexedVideos: List<VideoIntelligenceIndex>,
    query: String,
    matches: List<VideoSearchMatch>,
    onQueryChange: (String) -> Unit,
    onExecuteSearch: (String) -> Unit,
    onJumpToMatch: (uri: String, title: String, timestampMs: Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "البحث الذكي داخل محتوى الفيديوهات", icon = Icons.Default.FindInPage) {
            Text(
                text = "ابحث عن أي كلمة أو عبارة منطوقة أو ظاهرة على الشاشة (OCR) عبر ${indexedVideos.size} فيديو مفهرس (مثال: الصلاة، الدرس، API).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        onQueryChange(it)
                        onExecuteSearch(it)
                    },
                    label = { Text("كلمة البحث في الكلام والشاشة") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("intel_content_search_input")
                )
                Button(
                    onClick = { onExecuteSearch(query) },
                    modifier = Modifier.testTag("intel_content_search_button")
                ) {
                    Icon(Icons.Default.Search, contentDescription = "بحث")
                }
            }
        }

        if (query.isNotBlank() && matches.isEmpty()) {
            SectionCard(title = "لا توجد نتائج مطابقة", icon = Icons.Default.Info) {
                Text(
                    text = "لم يتم العثور على «$query» في التفريغ أو نصوص OCR المفهرسة. تأكد من تشغيل التفريغ أو OCR على الفيديوهات المستهدفة أولاً.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        matches.forEach { match ->
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("intel_search_match_card")
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val thumbFile = match.thumbnailPath?.let(::File)?.takeIf { it.exists() }
                    if (thumbFile != null) {
                        AsyncImage(
                            model = thumbFile,
                            contentDescription = "لقطة الإطار المطابق",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(92.dp, 64.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(match.videoTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = match.source.labelAr,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = Formatters.wrapLtr(Formatters.formatDurationMs(match.timestampMs)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(match.snippet, style = MaterialTheme.typography.bodySmall)
                        FilledTonalButton(
                            onClick = { onJumpToMatch(match.videoUri, match.videoTitle, match.timestampMs) },
                            modifier = Modifier.testTag("intel_jump_to_match_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("انتقال إلى اللحظة")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OcrVideoSearchPanel(
    hasVideo: Boolean,
    isBusy: Boolean,
    ocrHits: List<OcrFrameHit>,
    onExtractOcr: (Int) -> Unit,
    onJumpToMoment: (Long) -> Unit
) {
    var frameCount by remember { mutableStateOf(10) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "استخراج النصوص الظاهرة على الشاشة (OCR)", icon = Icons.Default.TextSnippet) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "توضيح الدقة: تعتمد نتائج OCR على وضوح الإطار ودقة الفيديو وتباين الألوان؛ قد تتأثر بالضبابية أو الحركة السريعة أو الخطوط اليدوية والمزخرفة.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(6, 10, 16).forEach { count ->
                    FilterChip(
                        selected = frameCount == count,
                        onClick = { frameCount = count },
                        label = { Text("${Formatters.wrapLtr(count.toString())} إطارات") }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onExtractOcr(frameCount) },
                enabled = hasVideo && !isBusy,
                modifier = Modifier.testTag("intel_extract_ocr_button")
            ) {
                Icon(Icons.Default.TextSnippet, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("استخراج وفهرسة النصوص المرئية")
            }
        }

        ocrHits.forEach { hit ->
            ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val thumbFile = hit.thumbnailPath?.let(::File)?.takeIf { it.exists() }
                    if (thumbFile != null) {
                        AsyncImage(
                            model = thumbFile,
                            contentDescription = "صورة الإطار المستخرج",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(86.dp, 60.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AssistChip(
                                onClick = { onJumpToMoment(hit.timestampMs) },
                                label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(hit.timestampMs))) }
                            )
                            Text(hit.category.labelAr, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(hit.detectedText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun SegmentEditDialog(
    segment: TranscriptSegment,
    onDismiss: () -> Unit,
    onSave: (text: String, startSec: Double, endSec: Double, translation: String) -> Unit
) {
    var text by remember { mutableStateOf(segment.text) }
    var translation by remember { mutableStateOf(segment.translatedText) }
    var startSecText by remember { mutableStateOf((segment.startMs / 1000.0).toString()) }
    var endSecText by remember { mutableStateOf((segment.endMs / 1000.0).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل النص والتوقيت (#${segment.index})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("النص الأصلي") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    label = { Text("الترجمة (اختياري)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startSecText,
                        onValueChange = { startSecText = it },
                        label = { Text("البداية (ث)") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endSecText,
                        onValueChange = { endSecText = it },
                        label = { Text("النهاية (ث)") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val s = startSecText.toDoubleOrNull() ?: (segment.startMs / 1000.0)
                val e = endSecText.toDoubleOrNull() ?: (segment.endMs / 1000.0)
                onSave(text, s, e, translation)
            }) { Text("حفظ") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}
