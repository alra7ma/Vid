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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoQaAnswer
import com.vidiohatak.domain.VideoSummaryResult
import com.vidiohatak.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoSummarizerPanel(
    hasContent: Boolean,
    isBusy: Boolean,
    summary: VideoSummaryResult?,
    onGenerateSummary: () -> Unit,
    onJumpToMoment: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "تلخيص الفيديو الذكي", icon = Icons.Default.AutoAwesome) {
            Text(
                text = "ينشئ ملخصاً قصيراً ومفصلاً وأهم النقاط والفصول الزمنية والعناوين والكلمات المفتاحية بالاعتماد الحصري على التفريغ أو OCR.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onGenerateSummary,
                enabled = hasContent && !isBusy,
                modifier = Modifier.testTag("intel_summarize_button")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("تلخيص الفيديو")
            }
        }

        if (summary != null) {
            SectionCard(title = "الملخص القصير والمفصل", icon = Icons.Default.AutoAwesome) {
                Text("ملخص قصير:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(summary.shortSummary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Text("ملخص مفصل:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(summary.detailedSummary, style = MaterialTheme.typography.bodyMedium)
                if (summary.keyPoints.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("أهم النقاط:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    summary.keyPoints.forEach { pt ->
                        Text("• $pt", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (summary.mainHeadings.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("العناوين الرئيسية:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    summary.mainHeadings.forEach { hd -> Text("▸ $hd", style = MaterialTheme.typography.bodySmall) }
                }
                if (summary.keywords.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("الكلمات المفتاحية:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        summary.keywords.forEach { kw ->
                            AssistChip(onClick = {}, label = { Text(kw) })
                        }
                    }
                }
            }

            if (summary.chapters.isNotEmpty() || summary.importantTimestamps.isNotEmpty()) {
                SectionCard(title = "فصول الفيديو والطوابع المهمة", icon = Icons.Default.PlayArrow) {
                    (summary.chapters + summary.importantTimestamps).forEach { marker ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(marker.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                if (marker.summary.isNotBlank()) {
                                    Text(marker.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            AssistChip(
                                onClick = { onJumpToMoment(marker.timestampMs) },
                                label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(marker.timestampMs))) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskAboutVideoPanel(
    hasContent: Boolean,
    isBusy: Boolean,
    qaHistory: List<VideoQaAnswer>,
    onAskQuestion: (String) -> Unit,
    onJumpToMoment: (Long) -> Unit
) {
    var questionText by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "اسأل عن هذا الفيديو", icon = Icons.Default.QuestionAnswer) {
            Text(
                text = "تُستمد الإجابات حصراً من تفريغ الفيديو ونصوص الشاشة OCR مع الطوابع الزمنية الداعمة؛ عند غياب المعلومة لا يتم اختلاق أي حقائق.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = questionText,
                    onValueChange = { questionText = it },
                    label = { Text("اكتب سؤالك حول محتوى الفيديو") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("intel_ask_video_input")
                )
                Button(
                    onClick = {
                        if (questionText.isNotBlank()) {
                            onAskQuestion(questionText)
                            questionText = ""
                        }
                    },
                    enabled = hasContent && !isBusy && questionText.isNotBlank(),
                    modifier = Modifier.testTag("intel_ask_video_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال السؤال")
                }
            }
        }

        qaHistory.forEach { qa ->
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("س: ${qa.question}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (qa.groundedInContent) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = if (qa.groundedInContent) "إجابة موثّقة من الفيديو" else "غير مذكور بوضوح في الفيديو",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text("ج: ${qa.answer}", style = MaterialTheme.typography.bodyMedium)
                    qa.insufficientContextNote?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (qa.supportingTimestampsMs.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            qa.supportingTimestampsMs.forEach { ts ->
                                AssistChip(
                                    onClick = { onJumpToMoment(ts) },
                                    label = { Text("انتقال ${Formatters.wrapLtr(Formatters.formatDurationMs(ts))}") },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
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
fun AutoSubtitleStudioPanel(
    hasVideo: Boolean,
    isBusy: Boolean,
    segments: List<TranscriptSegment>,
    targetLanguage: IntelligenceLanguageOption,
    onSelectTargetLanguage: (IntelligenceLanguageOption) -> Unit,
    onTranslateSubtitles: (IntelligenceLanguageOption) -> Unit,
    onUpdateSegment: (id: String, text: String, startMs: Long, endMs: Long, translation: String) -> Unit,
    onExportSrt: (useTranslation: Boolean) -> Unit,
    onExportVtt: (useTranslation: Boolean) -> Unit,
    onBurnInSubtitlesVideo: (useTranslation: Boolean) -> Unit
) {
    var preferTranslation by remember { mutableStateOf(false) }
    var editingSeg by remember { mutableStateOf<TranscriptSegment?>(null) }

    editingSeg?.let { seg ->
        SegmentEditDialog(
            segment = seg,
            onDismiss = { editingSeg = null },
            onSave = { t, s, e, tr ->
                onUpdateSegment(seg.id, t, (s * 1000.0).toLong(), (e * 1000.0).toLong(), tr)
                editingSeg = null
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "الترجمة التلقائية وإنشاء ملفات SRT / WebVTT", icon = Icons.Default.Subtitles) {
            Text(
                text = "توقيت تلقائي للجمل مع إمكانية تعديل النصوص والأزمنة، والترجمة الاختيارية، وتصدير SRT/VTT أو دمجها في نسخة MP4 جديدة عند طلبك فقط.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IntelligenceLanguageOption.entries.filter { it != IntelligenceLanguageOption.AUTO }.forEach { lang ->
                    FilterChip(
                        selected = targetLanguage == lang,
                        onClick = { onSelectTargetLanguage(lang) },
                        label = { Text(lang.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onTranslateSubtitles(targetLanguage) },
                    enabled = segments.isNotEmpty() && !isBusy,
                    modifier = Modifier.testTag("intel_translate_subtitles_button")
                ) {
                    Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ترجمة السطور تلقائياً")
                }
                FilledTonalButton(onClick = { onExportSrt(preferTranslation) }, enabled = segments.isNotEmpty()) {
                    Text("تصدير SRT")
                }
                FilledTonalButton(onClick = { onExportVtt(preferTranslation) }, enabled = segments.isNotEmpty()) {
                    Text("تصدير WebVTT")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("استخدام النص المترجم عند التصدير والدمج", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = preferTranslation, onCheckedChange = { preferTranslation = it })
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = { onBurnInSubtitlesVideo(preferTranslation) },
                enabled = hasVideo && segments.isNotEmpty() && !isBusy,
                modifier = Modifier.testTag("intel_burn_subtitles_button")
            ) {
                Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("حرق/دمج الترجمة في فيديو MP4 جديد (بطلب صريح)")
            }
        }

        segments.forEach { seg ->
            ElevatedCard(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = Formatters.wrapLtr("${Formatters.formatDurationMs(seg.startMs)} --> ${Formatters.formatDurationMs(seg.endMs)}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(seg.text, style = MaterialTheme.typography.bodyMedium)
                        if (seg.translatedText.isNotBlank()) {
                            Text(seg.translatedText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    IconButton(onClick = { editingSeg = seg }) {
                        Icon(Icons.Default.Edit, contentDescription = "تعديل السطر")
                    }
                }
            }
        }
    }
}
