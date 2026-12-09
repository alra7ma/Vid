package com.vidiohatak.ui.screens.audiostudio

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioAnalysisMetrics
import com.vidiohatak.ui.viewmodel.AudioStudioViewModel

enum class AudioStudioSection(val labelAr: String, val icon: ImageVector) {
    VIDEO_TO_AUDIO("تحويل فيديو لصوت", Icons.Default.AudioFile),
    EDITOR_DSP("تحرير الصوت (26+)", Icons.Default.GraphicEq),
    RECORDER("المسجل الاحترافي", Icons.Default.Mic),
    MASTERING("الماسترنج", Icons.Default.AutoFixHigh),
    TTS("النص إلى كلام (TTS)", Icons.Default.RecordVoiceOver)
}

@Composable
fun AudioStudioScreen(
    initialUri: String?,
    viewModel: AudioStudioViewModel,
    onPlayExportedAudio: (String, String) -> Unit,
    onInsertRecordingIntoVideo: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val busyLabel by viewModel.busyLabel.collectAsStateWithLifecycle()
    val exportedFiles by viewModel.lastExportedFiles.collectAsStateWithLifecycle()

    var activeSection by remember { mutableStateOf(AudioStudioSection.VIDEO_TO_AUDIO) }

    LaunchedEffect(initialUri) {
        viewModel.loadInitialUriIfNeeded(initialUri)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("audio_studio_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Icon(
                Icons.Default.Equalizer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "استوديو الصوت الاحترافي",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }

        // Section Chips
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            items(AudioStudioSection.entries) { section ->
                FilterChip(
                    selected = activeSection == section,
                    onClick = { activeSection = section },
                    leadingIcon = { Icon(section.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(section.labelAr) },
                    modifier = Modifier.testTag("audio_tab_${section.name.lowercase()}")
                )
            }
        }

        if (isBusy) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(busyLabel.ifBlank { "جارٍ معالجة الصوت..." }, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        } else if (exportedFiles.isNotEmpty()) {
            val latest = exportedFiles.last()
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (exportedFiles.size > 1) {
                            "جاهز (${exportedFiles.size} ملفات): ${latest.name}"
                        } else "جاهز: ${latest.name} (${Formatters.formatBytes(latest.length())})",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { onPlayExportedAudio(Uri.fromFile(latest).toString(), latest.name) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تشغيل")
                    }
                }
            }
        }

        // Active Content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (activeSection) {
                AudioStudioSection.VIDEO_TO_AUDIO -> VideoToAudioPanel(viewModel)
                AudioStudioSection.EDITOR_DSP -> AudioEditorPanel(viewModel)
                AudioStudioSection.RECORDER -> ProRecorderPanel(
                    viewModel = viewModel,
                    onPlayFile = onPlayExportedAudio,
                    onSendToEditor = { take ->
                        viewModel.sendRecordedTakeToEditor(take)
                        activeSection = AudioStudioSection.EDITOR_DSP
                    },
                    onInsertIntoVideoProject = { filePath ->
                        onInsertRecordingIntoVideo(Uri.fromFile(java.io.File(filePath)).toString())
                    }
                )
                AudioStudioSection.MASTERING -> AudioMasteringPanel(viewModel)
                AudioStudioSection.TTS -> TextToSpeechPanel(viewModel)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun WaveformVisualizerCanvas(
    peaks: List<Float>,
    progressFraction: Float = 0f,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        if (peaks.isEmpty()) {
            Text("لا توجد موجة صوتية للعرض", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = peaks.size
                val slotW = size.width / count.toFloat()
                val barW = (slotW * 0.62f).coerceAtLeast(2f)
                val midY = size.height / 2f
                for (i in peaks.indices) {
                    val norm = peaks[i].coerceIn(0.05f, 1f)
                    val barH = (norm * size.height * 0.9f).coerceAtLeast(4f)
                    val x = i * slotW + (slotW - barW) / 2f
                    val frac = i.toFloat() / count.toFloat()
                    val color = if (frac <= progressFraction || progressFraction <= 0f) activeColor else inactiveColor
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, midY - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
        }
    }
}

@Composable
fun AudioMetricsSummaryRow(
    label: String,
    metrics: AudioAnalysisMetrics?,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            if (metrics != null) {
                Text(
                    text = Formatters.wrapLtr(
                        "Peak %.1fdB • RMS %.1fdB • %.1f LUFS".format(
                            metrics.peakDb, metrics.rmsDb, metrics.estimatedLufs
                        )
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text("--", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
