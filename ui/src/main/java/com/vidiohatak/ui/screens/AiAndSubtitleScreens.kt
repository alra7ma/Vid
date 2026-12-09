package com.vidiohatak.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.AiUiState
import com.vidiohatak.ui.viewmodel.MainAppViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiStudioScreen(
    viewModel: MainAppViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    var prompt by remember { mutableStateOf("") }
    var deepThinking by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "المساعد الذكي – التفكير العميق", onBack = onBack) }

        item {
            SectionCard(
                title = "استوديو التفكير العميق",
                subtitle = if (deepThinking) "نموذج Gemini 4 Carbon • مستوى تفكير عالٍ (HIGH)" else "نموذج سريع للاستفسارات اليومية",
                icon = Icons.Default.Psychology
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل وضع التفكير العميق", fontWeight = FontWeight.SemiBold)
                        Text(
                            "مناسب للاستفسارات المعقدة وخطط المونتاج والترجمات الكاملة",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = deepThinking,
                        onCheckedChange = { deepThinking = it },
                        modifier = Modifier.testTag("ai_deep_thinking_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = { prompt = "اكتب سكريبت فيديو احترافي مدته 60 ثانية مع تقسيم اللقطات والمؤثرات الصوتية لمحتوى تقني عربي." },
                        label = { Text("خطة فيديو 60ث") }
                    )
                    AssistChip(
                        onClick = { prompt = "أنشئ ملف ترجمة SRT قصير متزامن زمنياً لمقدمة قناة تقنية باللغة العربية." },
                        label = { Text("توليد ترجمة SRT") }
                    )
                    AssistChip(
                        onClick = { prompt = "اقترح أفضل إعدادات ضغط H.264/H.265 ومعدل البت والصوت لنشر فيديو 1080p بجودة عالية وحجم متوازن." },
                        label = { Text("هندسة الترميز") }
                    )
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("اكتب طلبك أو سؤالك المعقد هنا...") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_prompt_input")
                )

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { viewModel.runAiQuery(prompt, deepThinking) },
                    enabled = prompt.isNotBlank() && aiState !is AiUiState.Loading,
                    modifier = Modifier.testTag("ai_send_button")
                ) {
                    if (aiState is AiUiState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (aiState is AiUiState.Loading) "جارٍ التفكير العميق..." else "إرسال")
                }
            }
        }

        item {
            when (val state = aiState) {
                AiUiState.Idle -> EmptyStatePanel(
                    icon = Icons.Default.AutoAwesome,
                    title = "جاهز لمساعدتك",
                    message = "اكتب وصف مشروعك أو استفسارك واضغط إرسال للحصول على استجابة مباشرة."
                )
                AiUiState.Loading -> Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("يعمل النموذج الآن على تحليل طلبك...")
                    }
                }
                is AiUiState.Streaming -> SectionCard(title = "الاستجابة المباشرة...", icon = Icons.Default.AutoAwesome) {
                    Text(state.text, style = MaterialTheme.typography.bodyLarge)
                }
                is AiUiState.Success -> SectionCard(
                    title = if (state.usedDeepThinking) "نتيجة التفكير العميق" else "النتيجة",
                    icon = Icons.Default.AutoAwesome,
                    headerAction = {
                        FilledTonalButton(
                            onClick = { viewModel.saveAiResultAsProject("خطة AI: ${prompt.take(24)}", state.text) }
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("حفظ كمشروع")
                        }
                    }
                ) {
                    Text(state.text, style = MaterialTheme.typography.bodyLarge)
                }
                is AiUiState.Error -> Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleStudioScreen(
    viewModel: MainAppViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val cues by viewModel.subtitleCues.collectAsStateWithLifecycle()
    var rawInput by remember { mutableStateOf("") }

    val openSubLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text ->
                rawInput = text
                viewModel.loadSubtitleText(text)
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "محرر الترجمات (SRT / VTT)", onBack = onBack) }

        item {
            SectionCard(title = "استيراد أو لصق الترجمة", icon = Icons.Default.Subtitles) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { openSubLauncher.launch(arrayOf("text/*", "application/x-subrip")) },
                        modifier = Modifier.testTag("import_subtitle_button")
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استيراد ملف SRT/VTT")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = { rawInput = it },
                    label = { Text("أو الصق نص SRT/VTT هنا") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { viewModel.loadSubtitleText(rawInput) },
                    enabled = rawInput.isNotBlank(),
                    modifier = Modifier.testTag("parse_subtitle_button")
                ) {
                    Text("تحليل السطور")
                }
            }
        }

        if (cues.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.shiftSubtitles(-500L) }) { Text("-500ms") }
                    OutlinedButton(onClick = { viewModel.shiftSubtitles(500L) }) { Text("+500ms") }
                    Button(onClick = { viewModel.exportSubtitles(asVtt = false) }) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير SRT")
                    }
                    FilledTonalButton(onClick = { viewModel.exportSubtitles(asVtt = true) }) {
                        Text("تصدير VTT")
                    }
                }
            }

            items(cues, key = { it.index }) { cue ->
                SectionCard(
                    title = "#${cue.index} • ${Formatters.formatDurationMs(cue.startMs)} → ${Formatters.formatDurationMs(cue.endMs)}"
                ) {
                    OutlinedTextField(
                        value = cue.text,
                        onValueChange = { viewModel.updateSubtitleCue(cue.index, it) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
