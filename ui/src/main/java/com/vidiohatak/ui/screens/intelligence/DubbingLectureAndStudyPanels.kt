package com.vidiohatak.ui.screens.intelligence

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.School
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DubbingProjectState
import com.vidiohatak.domain.DubbingTtsEngine
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.SpeakerLectureReport
import com.vidiohatak.domain.VideoStudyBundle
import com.vidiohatak.player.VidiohatakMediaPlayer
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiDubbingStudioPanel(
    hasVideo: Boolean,
    isBusy: Boolean,
    dubbingState: DubbingProjectState,
    onUpdateConfig: ((DubbingProjectState) -> DubbingProjectState) -> Unit,
    onTranscribeFirst: () -> Unit,
    onTranslateForDubbing: (IntelligenceLanguageOption) -> Unit,
    onEditSegmentText: (id: String, translated: String) -> Unit,
    onSynthesizeSegments: () -> Unit,
    onSyncAndExportMp4: () -> Unit,
    onPlayExportedVideo: (String, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "الدبلجة بالذكاء الاصطناعي (AI Dubbing Studio)", icon = Icons.Default.RecordVoiceOver) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "التزام الخصوصية والأمان: لا يقلّد التطبيق صوت أي شخص حقيقي دون موافقة، ويستخدم أصواتاً اصطناعية قياسية محايدة، مع إبقاء المسار الصوتي الأصلي مستقلاً وقابلاً للضبط.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text("1 و2. استخراج وتفريغ الكلام: ${dubbingState.segments.size} جملة جاهزة", style = MaterialTheme.typography.labelLarge)
            if (dubbingState.segments.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                FilledTonalButton(onClick = onTranscribeFirst, enabled = hasVideo && !isBusy) {
                    Text("استخراج الكلام وتفريغه الآن")
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("3. لغة الدبلجة المستهدفة:", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IntelligenceLanguageOption.entries.filter { it != IntelligenceLanguageOption.AUTO }.forEach { lang ->
                    FilterChip(
                        selected = dubbingState.targetLanguage == lang,
                        onClick = { onUpdateConfig { it.copy(targetLanguage = lang) } },
                        label = { Text(lang.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onTranslateForDubbing(dubbingState.targetLanguage) },
                enabled = dubbingState.segments.isNotEmpty() && !isBusy,
                modifier = Modifier.testTag("intel_dub_translate_button")
            ) {
                Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("ترجمة النص للدبلجة")
            }
        }

        if (dubbingState.segments.isNotEmpty()) {
            SectionCard(title = "4 و5. مراجعة الترجمة ومحرك النطق", icon = Icons.Default.RecordVoiceOver) {
                DubbingTtsEngine.entries.forEach { engine ->
                    FilterChip(
                        selected = dubbingState.ttsEngine == engine,
                        onClick = { onUpdateConfig { it.copy(ttsEngine = engine) } },
                        label = { Text(engine.labelAr) },
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Text(
                        text = engine.detailAr,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Text("سرعة النطق: ${Formatters.wrapLtr("${(dubbingState.speechRate * 100).roundToInt()}%")}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = SliderSafety.safeSliderValue(dubbingState.speechRate, 0.7f..1.4f),
                    onValueChange = { v -> onUpdateConfig { it.copy(speechRate = v) } },
                    valueRange = 0.7f..1.4f
                )
                dubbingState.segments.forEach { seg ->
                    OutlinedTextField(
                        value = seg.translatedText,
                        onValueChange = { onEditSegmentText(seg.id, it) },
                        label = {
                            Text(
                                "${Formatters.wrapLtr(Formatters.formatDurationMs(seg.startMs))} • ${seg.statusNote.ifBlank { "مراجعة الترجمة" }}"
                            )
                        },
                        supportingText = { Text("الأصل: ${seg.originalText}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onSynthesizeSegments,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("intel_dub_synthesize_button")
                ) {
                    Text("5. تحويل الترجمة إلى كلام")
                }
            }

            SectionCard(title = "6 و7 و8. مزامنة الصوت والمسار الأصلي وتصدير MP4", icon = Icons.Default.MovieCreation) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("كتم الصوت الأصلي (إبقاء المسار مستقلاً)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = dubbingState.muteOriginalAudio,
                        onCheckedChange = { m -> onUpdateConfig { it.copy(muteOriginalAudio = m) } }
                    )
                }
                Text("مستوى الصوت الأصلي: ${Formatters.wrapLtr("${(dubbingState.originalAudioVolume * 100).roundToInt()}%")}")
                Slider(
                    value = SliderSafety.safeSliderValue(dubbingState.originalAudioVolume, 0f..1.2f),
                    onValueChange = { v -> onUpdateConfig { it.copy(originalAudioVolume = v) } },
                    valueRange = 0f..1.2f,
                    enabled = !dubbingState.muteOriginalAudio
                )
                Text("مستوى صوت الدبلجة: ${Formatters.wrapLtr("${(dubbingState.dubbedAudioVolume * 100).roundToInt()}%")}")
                Slider(
                    value = SliderSafety.safeSliderValue(dubbingState.dubbedAudioVolume, 0.2f..1.5f),
                    onValueChange = { v -> onUpdateConfig { it.copy(dubbedAudioVolume = v) } },
                    valueRange = 0.2f..1.5f
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onSyncAndExportMp4,
                    enabled = hasVideo && !isBusy && dubbingState.segments.any { !it.ttsAudioPath.isNullOrBlank() },
                    modifier = Modifier.testTag("intel_dub_export_mp4_button")
                ) {
                    Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("مزامنة الصوت وتصدير فيديو مدبلج MP4")
                }
                dubbingState.exportedMp4Path?.let { path ->
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { onPlayExportedVideo("file://$path", "فيديو مدبلج") }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تشغيل الفيديو المدبلج")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeakerAndLecturePanel(
    hasContent: Boolean,
    isBusy: Boolean,
    report: SpeakerLectureReport?,
    onAnalyzeLecture: () -> Unit,
    onExportNotes: (asMarkdown: Boolean) -> Unit,
    onJumpToMoment: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "وضع المتحدثين والمحاضرات", icon = Icons.Default.School) {
            Text(
                text = "استخراج الكلام مع تمييز تقريبي للمتحدثين («متحدث 1 / متحدث 2» دون نسب الكلام لشخص حقيقي دون موثوقية)، وتلخيص النقاط وفصل الأسئلة والمهام وفهرس المحاضرة.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAnalyzeLecture,
                    enabled = hasContent && !isBusy,
                    modifier = Modifier.testTag("intel_lecture_analyze_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تحليل المحاضرة والمتحدثين")
                }
                if (report != null) {
                    FilledTonalButton(onClick = { onExportNotes(true) }) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تصدير Markdown")
                    }
                    OutlinedButton(onClick = { onExportNotes(false) }) {
                        Text("تصدير TXT")
                    }
                }
            }
        }

        if (report != null) {
            SectionCard(title = "نتائج تحليل المحاضرة", icon = Icons.Default.School) {
                Text(report.speakerModeDisclosure, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (report.topics.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("النقاط والموضوعات:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    report.topics.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (report.qaItems.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("الأسئلة والأجوبة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    report.qaItems.forEach { qa ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("س: ${qa.question}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text("ج: ${qa.answer}", style = MaterialTheme.typography.bodySmall)
                            }
                            AssistChip(
                                onClick = { onJumpToMoment(qa.timestampMs) },
                                label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(qa.timestampMs))) }
                            )
                        }
                    }
                }
                if (report.actionItems.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("المهام المستخرجة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    report.actionItems.forEach { Text("☑ $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (report.timelineIndex.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("فهرس المحاضرة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    report.timelineIndex.forEach { ch ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(ch.title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            AssistChip(
                                onClick = { onJumpToMoment(ch.timestampMs) },
                                label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(ch.timestampMs))) }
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
fun StudyModePanel(
    videoUri: String?,
    videoTitle: String,
    hasContent: Boolean,
    isBusy: Boolean,
    studyBundle: VideoStudyBundle,
    currentPosMs: Long,
    loopEnabled: Boolean,
    loopAMs: Long?,
    loopBMs: Long?,
    seekRequest: Pair<Int, Long>?,
    onPositionChanged: (Long) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onToggleLoop: (Boolean) -> Unit,
    onClearLoop: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onAddNote: (String) -> Unit,
    onExtractExcerpt: () -> Unit,
    onDeleteNote: (String) -> Unit,
    onSaveConcept: (term: String, summary: String) -> Unit,
    onGenerateStudyKit: () -> Unit,
    onAnswerQuiz: (qId: String, optionIdx: Int) -> Unit,
    onToggleCardMastered: (cardId: String) -> Unit
) {
    var noteInput by remember { mutableStateOf("") }
    var conceptTerm by remember { mutableStateOf("") }
    var conceptSummary by remember { mutableStateOf("") }
    val flippedCards = remember { mutableStateMapOf<String, Boolean>() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!videoUri.isNullOrBlank()) {
            SectionCard(title = "مشغل المذاكرة التفاعلي (السرعة وتكرار A-B)", icon = Icons.Default.Loop) {
                VidiohatakMediaPlayer(
                    mediaUri = videoUri,
                    title = videoTitle,
                    isAudioOnly = false,
                    seekRequest = seekRequest,
                    loopEnabled = loopEnabled,
                    loopStartMs = loopAMs,
                    loopEndMs = loopBMs,
                    onPositionChanged = onPositionChanged
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onSetLoopA, modifier = Modifier.testTag("study_set_a_button")) {
                        Text("تعيين A (${loopAMs?.let { Formatters.wrapLtr(Formatters.formatDurationMs(it)) } ?: "—"})")
                    }
                    FilledTonalButton(onClick = onSetLoopB, modifier = Modifier.testTag("study_set_b_button")) {
                        Text("تعيين B (${loopBMs?.let { Formatters.wrapLtr(Formatters.formatDurationMs(it)) } ?: "—"})")
                    }
                    OutlinedButton(onClick = onClearLoop) { Text("مسح A-B") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تفعيل تكرار المقطع A-B تلقائياً", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = loopEnabled, onCheckedChange = onToggleLoop)
                }
            }
        }

        SectionCard(title = "ملاحظات مرتبطة بالزمن واقتطاع النصوص", icon = Icons.Default.BookmarkAdd) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("ملاحظة عند ${Formatters.wrapLtr(Formatters.formatDurationMs(currentPosMs))}") },
                    modifier = Modifier.weight(1f).testTag("study_note_input")
                )
                Button(
                    onClick = {
                        if (noteInput.isNotBlank()) {
                            onAddNote(noteInput)
                            noteInput = ""
                        }
                    },
                    enabled = videoUri != null && noteInput.isNotBlank(),
                    modifier = Modifier.testTag("study_add_note_button")
                ) { Text("حفظ") }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onExtractExcerpt, enabled = hasContent) {
                    Text("اقتطاع النص المنطوق الآن")
                }
                Button(
                    onClick = onGenerateStudyKit,
                    enabled = hasContent && !isBusy,
                    modifier = Modifier.testTag("study_generate_kit_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("توليد أسئلة مراجعة وبطاقات")
                }
            }

            studyBundle.notes.forEach { note ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        AssistChip(
                            onClick = { onSeekTo(note.timestampMs) },
                            label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(note.timestampMs))) }
                        )
                        if (note.noteText.isNotBlank()) Text(note.noteText, style = MaterialTheme.typography.bodyMedium)
                        if (note.excerptText.isNotBlank()) Text("«${note.excerptText}»", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClick = { onDeleteNote(note.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "حذف الملاحظة")
                    }
                }
            }
        }

        if (studyBundle.flashcards.isNotEmpty()) {
            SectionCard(title = "البطاقات التعليمية (${studyBundle.flashcards.size})", icon = Icons.Default.School) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    studyBundle.flashcards.forEach { card ->
                        val showBack = flippedCards[card.id] == true
                        ElevatedCard(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = if (card.mastered) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { flippedCards[card.id] = !showBack }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (showBack) "الإجابة:" else "السؤال / المصطلح (اضغط للقلب):",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    IconButton(onClick = { onToggleCardMastered(card.id) }) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "تحديد كمُتقَن",
                                            tint = if (card.mastered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                                Text(
                                    text = if (showBack) card.backAnswer else card.frontPrompt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                card.timestampMs?.let { ts ->
                                    AssistChip(onClick = { onSeekTo(ts) }, label = { Text("رجوع للحظة ${Formatters.wrapLtr(Formatters.formatDurationMs(ts))}") })
                                }
                            }
                        }
                    }
                }
            }
        }

        if (studyBundle.quizQuestions.isNotEmpty()) {
            SectionCard(title = "أسئلة المراجعة والاختبار", icon = Icons.Default.School) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    studyBundle.quizQuestions.forEachIndexed { qIdx, q ->
                        Text("${qIdx + 1}. ${q.question}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        q.options.forEachIndexed { optIdx, opt ->
                            FilterChip(
                                selected = q.selectedOptionIndex == optIdx,
                                onClick = { onAnswerQuiz(q.id, optIdx) },
                                label = { Text(opt) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (q.selectedOptionIndex != null) {
                            val correct = q.selectedOptionIndex == q.correctIndex
                            Text(
                                text = (if (correct) "✔ إجابة صحيحة: " else "✖ الإجابة الصحيحة: ${q.options.getOrNull(q.correctIndex).orEmpty()} — ") + q.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (correct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        SectionCard(title = "حفظ أهم المفاهيم (${studyBundle.concepts.size})", icon = Icons.Default.AddCircle) {
            OutlinedTextField(
                value = conceptTerm,
                onValueChange = { conceptTerm = it },
                label = { Text("المفهوم / المصطلح") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = conceptSummary,
                onValueChange = { conceptSummary = it },
                label = { Text("التعريف أو الشرح المختصر") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    if (conceptTerm.isNotBlank()) {
                        onSaveConcept(conceptTerm, conceptSummary)
                        conceptTerm = ""
                        conceptSummary = ""
                    }
                },
                enabled = videoUri != null && conceptTerm.isNotBlank(),
                modifier = Modifier.testTag("study_save_concept_button")
            ) { Text("حفظ المفهوم") }
            studyBundle.concepts.forEach { c ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(c.term, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (c.summary.isNotBlank()) Text(c.summary, style = MaterialTheme.typography.bodySmall)
                    }
                    c.timestampMs?.let { ts ->
                        AssistChip(onClick = { onSeekTo(ts) }, label = { Text(Formatters.wrapLtr(Formatters.formatDurationMs(ts))) })
                    }
                }
            }
        }
    }
}
