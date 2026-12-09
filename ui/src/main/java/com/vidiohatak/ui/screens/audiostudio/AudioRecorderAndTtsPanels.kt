package com.vidiohatak.ui.screens.audiostudio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.audioeditor.ProRecorderStatus
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.RecordedTakeItem
import com.vidiohatak.domain.RecorderQualityPreset
import com.vidiohatak.ui.viewmodel.AudioStudioViewModel
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProRecorderPanel(
    viewModel: AudioStudioViewModel,
    onPlayFile: (String, String) -> Unit,
    onSendToEditor: (RecordedTakeItem) -> Unit,
    onInsertIntoVideoProject: (String) -> Unit
) {
    val context = LocalContext.current
    val status by viewModel.recorderStatus.collectAsStateWithLifecycle()
    val elapsedMs by viewModel.recorderElapsedMs.collectAsStateWithLifecycle()
    val liveAmp by viewModel.liveAmplitude.collectAsStateWithLifecycle()
    val liveWave by viewModel.liveWaveform.collectAsStateWithLifecycle()
    val quality by viewModel.recorderQuality.collectAsStateWithLifecycle()
    val takes by viewModel.recordedTakes.collectAsStateWithLifecycle()

    var takeTitle by remember { mutableStateOf("تسجيل صوتي") }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startProRecording()
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("مسجل الصوت الاحترافي (حفظ تلقائي)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

            OutlinedTextField(
                value = takeTitle,
                onValueChange = { takeTitle = it },
                label = { Text("اسم المقطع المسجل") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("جودة التسجيل", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RecorderQualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = quality == preset,
                        enabled = status == ProRecorderStatus.IDLE,
                        onClick = { viewModel.setRecorderQuality(preset) },
                        label = { Text(preset.labelAr) }
                    )
                }
            }

            // Live VU Level & Rolling Waveform
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = when (status) {
                                ProRecorderStatus.IDLE -> "جاهز للتسجيل"
                                ProRecorderStatus.RECORDING -> "جارٍ التسجيل..."
                                ProRecorderStatus.PAUSED -> "متوقف مؤقتاً"
                            },
                            fontWeight = FontWeight.Bold,
                            color = if (status == ProRecorderStatus.RECORDING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        Text(Formatters.wrapLtr(Formatters.formatDurationMs(elapsedMs)), fontWeight = FontWeight.Bold)
                    }
                    WaveformVisualizerCanvas(peaks = liveWave, modifier = Modifier.fillMaxWidth().height(64.dp))
                    Text("مستوى الإشارة (VU): ${Formatters.wrapLtr("${(liveAmp * 100).roundToInt()}%")}", style = MaterialTheme.typography.labelSmall)
                    LinearProgressIndicator(progress = { liveAmp }, modifier = Modifier.fillMaxWidth().height(8.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (status == ProRecorderStatus.IDLE) {
                    Button(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                viewModel.startProRecording()
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("pro_rec_start_button")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("بدء التسجيل")
                    }
                } else {
                    FilledTonalButton(
                        onClick = {
                            if (status == ProRecorderStatus.RECORDING) viewModel.pauseProRecording()
                            else viewModel.resumeProRecording()
                        },
                        modifier = Modifier.weight(1f).testTag("pro_rec_pause_resume_button")
                    ) {
                        Icon(if (status == ProRecorderStatus.RECORDING) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (status == ProRecorderStatus.RECORDING) "إيقاف مؤقت" else "استئناف")
                    }
                    Button(
                        onClick = { viewModel.stopAndAutoSaveRecording(takeTitle) },
                        modifier = Modifier.weight(1f).testTag("pro_rec_stop_save_button")
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("إيقاف وحفظ")
                    }
                }
            }
        }
    }

    if (takes.isNotEmpty()) {
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المقاطع المسجلة (${takes.size})", fontWeight = FontWeight.Bold)
                takes.forEach { take ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(take.title, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${take.quality.labelAr} • ${Formatters.wrapLtr(Formatters.formatDurationMs(take.durationMs))}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteRecordedTake(take.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف")
                                }
                            }
                            WaveformVisualizerCanvas(peaks = take.waveformPeaks, modifier = Modifier.fillMaxWidth().height(36.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { onPlayFile(Uri.fromFile(File(take.filePath)).toString(), take.title) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تشغيل")
                                }
                                OutlinedButton(
                                    onClick = { onSendToEditor(take) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تحرير وماستر")
                                }
                                FilledTonalButton(
                                    onClick = { onInsertIntoVideoProject(take.filePath) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("insert_recording_video_button")
                                ) {
                                    Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إدراج في مشروع فيديو")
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
fun TextToSpeechPanel(viewModel: AudioStudioViewModel) {
    val ready by viewModel.ttsReady.collectAsStateWithLifecycle()
    val voices by viewModel.ttsVoices.collectAsStateWithLifecycle()
    val statusNote by viewModel.ttsStatusNote.collectAsStateWithLifecycle()
    val capabilities by viewModel.formatCapabilities.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var textInput by remember { mutableStateOf("أهلاً بكم في استوديو الصوت المتكامل بتطبيق فيديوهاتك.") }
    var selectedVoiceName by remember(voices) { mutableStateOf(voices.firstOrNull()?.name) }
    var rate by remember { mutableFloatStateOf(1.0f) }
    var pitch by remember { mutableFloatStateOf(1.0f) }
    var format by remember { mutableStateOf(AudioOutputFormat.M4A) }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("تحويل النص إلى كلام (Text-to-Speech)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(statusNote, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }

            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                label = { Text("النص العربي أو الإنجليزي") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("tts_input_field")
            )

            if (voices.isNotEmpty()) {
                Text("الأصوات المتوفرة على الجهاز (${voices.size})", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    voices.take(12).forEach { v ->
                        FilterChip(
                            selected = selectedVoiceName == v.name,
                            onClick = { selectedVoiceName = v.name },
                            label = { Text(v.displayLabel) }
                        )
                    }
                }
            }

            Text("السرعة (${Formatters.wrapLtr("%.2fx".format(rate))})")
            Slider(value = rate, onValueChange = { rate = it }, valueRange = 0.5f..2.0f)

            Text("النبرة Pitch (${Formatters.wrapLtr("%.2fx".format(pitch))})")
            Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.5f..1.8f)

            Text("صيغة الحفظ", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                capabilities.filter { it.supported }.forEach { cap ->
                    FilterChip(selected = format == cap.format, onClick = { format = cap.format }, label = { Text(cap.format.labelAr) })
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    enabled = ready && textInput.isNotBlank(),
                    onClick = { viewModel.speakTtsPreview(textInput, selectedVoiceName, rate, pitch) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استماع")
                }
                OutlinedButton(
                    onClick = { viewModel.stopTtsPreview() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إيقاف")
                }
            }

            Button(
                enabled = ready && textInput.isNotBlank() && !isBusy,
                onClick = { viewModel.saveTtsAsAudioFile(textInput, selectedVoiceName, rate, pitch, format) },
                modifier = Modifier.fillMaxWidth().testTag("tts_save_audio_button")
            ) {
                Icon(Icons.Default.DownloadDone, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("تحويل وحفظ كملف صوتي (${format.extension.uppercase()})")
            }
        }
    }
}
