package com.vidiohatak.ui.screens.photostudio

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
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
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.KenBurnsEffectType
import com.vidiohatak.domain.PhotoSlideItem
import com.vidiohatak.domain.PhotoTransitionType
import com.vidiohatak.domain.SlideshowProjectState
import com.vidiohatak.domain.SlideshowTemplate
import com.vidiohatak.domain.VideoAspectPreset
import com.vidiohatak.domain.VoiceoverPurpose
import com.vidiohatak.photostudio.ResolutionSupportInfo
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.PhotoStudioViewModel
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimingAndKenBurnsPanel(
    project: SlideshowProjectState,
    selectedSlide: PhotoSlideItem?,
    viewModel: PhotoStudioViewModel
) {
    val activeDurMs = if (project.useUnifiedDuration) project.unifiedDurationMs else (selectedSlide?.durationMs ?: 3000L)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("مدة موحدة لجميع الصور", fontWeight = FontWeight.Bold)
                Switch(
                    checked = project.useUnifiedDuration,
                    onCheckedChange = { unified -> viewModel.updateSlideshow { it.copy(useUnifiedDuration = unified) } }
                )
            }

            Text("المدة (${Formatters.wrapLtr("${(activeDurMs / 1000f)} ثانية")})")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(2000L, 3000L, 5000L, 7000L, 10000L).forEach { ms ->
                    FilterChip(
                        selected = activeDurMs == ms,
                        onClick = {
                            if (project.useUnifiedDuration) {
                                viewModel.updateSlideshow { it.copy(unifiedDurationMs = ms) }
                            } else if (selectedSlide != null) {
                                viewModel.updateSlide(selectedSlide.id) { it.copy(durationMs = ms) }
                            }
                        },
                        label = { Text(Formatters.wrapLtr("${ms / 1000}s")) }
                    )
                }
            }
            Slider(
                value = SliderSafety.safeSliderValue(activeDurMs / 1000f, 1f..15f),
                onValueChange = { secs ->
                    val ms = (secs * 1000f).roundToLong()
                    if (project.useUnifiedDuration) {
                        viewModel.updateSlideshow { it.copy(unifiedDurationMs = ms) }
                    } else if (selectedSlide != null) {
                        viewModel.updateSlide(selectedSlide.id) { it.copy(durationMs = ms) }
                    }
                },
                valueRange = 1f..15f
            )

            if (selectedSlide != null) {
                Text("تأثير Ken Burns للصورة المحددة (${selectedSlide.title})", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KenBurnsEffectType.entries.forEach { kbType ->
                        FilterChip(
                            selected = selectedSlide.kenBurns.type == kbType,
                            onClick = {
                                viewModel.updateSlide(selectedSlide.id) {
                                    it.copy(kenBurns = PhotoStudioViewModel.defaultKenBurnsFor(kbType))
                                }
                            },
                            label = { Text(kbType.labelAr) }
                        )
                    }
                }
                if (selectedSlide.kenBurns.type == KenBurnsEffectType.CUSTOM) {
                    Text("التكبير البدائي (${Formatters.wrapLtr("%.2fx".format(selectedSlide.kenBurns.startScale))})")
                    Slider(
                        value = SliderSafety.safeSliderValue(selectedSlide.kenBurns.startScale, 1.0f..1.6f),
                        onValueChange = { s ->
                            viewModel.updateSlide(selectedSlide.id) { it.copy(kenBurns = it.kenBurns.copy(startScale = s)) }
                        },
                        valueRange = 1.0f..1.6f
                    )
                    Text("التكبير النهائي (${Formatters.wrapLtr("%.2fx".format(selectedSlide.kenBurns.endScale))})")
                    Slider(
                        value = SliderSafety.safeSliderValue(selectedSlide.kenBurns.endScale, 1.0f..1.6f),
                        onValueChange = { e ->
                            viewModel.updateSlide(selectedSlide.id) { it.copy(kenBurns = it.kenBurns.copy(endScale = e)) }
                        },
                        valueRange = 1.0f..1.6f
                    )
                    Text("نقطة النهاية أفقياً (${Formatters.wrapLtr("${(selectedSlide.kenBurns.endX * 100).roundToInt()}%")})")
                    Slider(
                        value = SliderSafety.safeSliderValue(selectedSlide.kenBurns.endX, 0.1f..0.9f),
                        onValueChange = { ex ->
                            viewModel.updateSlide(selectedSlide.id) { it.copy(kenBurns = it.kenBurns.copy(endX = ex)) }
                        },
                        valueRange = 0.1f..0.9f
                    )
                }

                OutlinedTextField(
                    value = selectedSlide.captionText,
                    onValueChange = { txt -> viewModel.updateSlide(selectedSlide.id) { it.copy(captionText = txt) } },
                    label = { Text("نص توضيحي فوق هذه الصورة (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransitionsPanel(
    project: SlideshowProjectState,
    selectedSlide: PhotoSlideItem?,
    viewModel: PhotoStudioViewModel
) {
    val activeTrans = if (project.useUnifiedTransition) project.unifiedTransition else (selectedSlide?.transitionToNext ?: PhotoTransitionType.FADE)
    val activeDur = if (project.useUnifiedTransition) project.unifiedTransitionDurationMs else (selectedSlide?.transitionDurationMs ?: 650L)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تطبيق نفس الانتقال على جميع الصور", fontWeight = FontWeight.Bold)
                Switch(
                    checked = project.useUnifiedTransition,
                    onCheckedChange = { unified -> viewModel.updateSlideshow { it.copy(useUnifiedTransition = unified) } }
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PhotoTransitionType.entries.forEach { t ->
                    FilterChip(
                        selected = activeTrans == t,
                        onClick = {
                            if (project.useUnifiedTransition) {
                                viewModel.updateSlideshow { it.copy(unifiedTransition = t) }
                            } else if (selectedSlide != null) {
                                viewModel.updateSlide(selectedSlide.id) { it.copy(transitionToNext = t) }
                            }
                        },
                        label = { Text(t.labelAr) }
                    )
                }
            }
            Text("مدة الانتقال (${Formatters.wrapLtr("${activeDur} ms")})")
            Slider(
                value = SliderSafety.safeSliderValue(activeDur.toFloat(), 250f..2000f),
                onValueChange = { ms ->
                    if (project.useUnifiedTransition) {
                        viewModel.updateSlideshow { it.copy(unifiedTransitionDurationMs = ms.roundToLong()) }
                    } else if (selectedSlide != null) {
                        viewModel.updateSlide(selectedSlide.id) { it.copy(transitionDurationMs = ms.roundToLong()) }
                    }
                },
                valueRange = 250f..2000f
            )
        }
    }
}

@Composable
fun TemplatesPanel(project: SlideshowProjectState, viewModel: PhotoStudioViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SlideshowTemplate.entries.forEach { tpl ->
            val selected = project.template == tpl
            ElevatedCard(
                colors = CardDefaults.elevatedCardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ),
                onClick = { viewModel.applyTemplate(tpl) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tpl.labelAr, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(tpl.subtitleAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        text = Formatters.wrapLtr("${tpl.defaultPhotoDurationMs / 1000}s"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun MusicAndSyncPanel(project: SlideshowProjectState, viewModel: PhotoStudioViewModel) {
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.attachMusic(uri)
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("الموسيقى الخلفية الاحترافية", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { musicPicker.launch(arrayOf("audio/*")) },
                    modifier = Modifier.testTag("pick_slideshow_music_button")
                ) {
                    Icon(Icons.Default.AudioFile, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (project.music.uri == null) "اختيار ملف صوتي (MP3/M4A/WAV)" else "تغيير الموسيقى")
                }
                if (project.music.uri != null) {
                    OutlinedButton(onClick = {
                        viewModel.updateSlideshow { it.copy(music = com.vidiohatak.domain.SlideshowMusicConfig()) }
                    }) { Text("إزالة") }
                }
            }

            if (project.music.uri != null) {
                Text("الملف: ${project.music.title ?: "مقطع موسيقي"} (${Formatters.wrapLtr(Formatters.formatDurationMs(project.music.sourceDurationMs))})")
                val maxDur = project.music.sourceDurationMs.coerceAtLeast(2000L).toFloat()
                val musicBounds = SliderSafety.safeSliderRange(0f, maxDur)
                val safeRange = SliderSafety.safeClosedRange(
                    project.music.trimStartMs.toFloat(),
                    if (project.music.trimEndMs > 0L) project.music.trimEndMs.toFloat() else maxDur,
                    musicBounds
                )

                Text("قص الصوت: ${Formatters.wrapLtr("${Formatters.formatDurationMs(safeRange.start.toLong())} - ${Formatters.formatDurationMs(safeRange.endInclusive.toLong())}")}")
                RangeSlider(
                    value = safeRange,
                    onValueChange = { r ->
                        viewModel.updateSlideshow {
                            it.copy(music = it.music.copy(trimStartMs = r.start.toLong(), trimEndMs = r.endInclusive.toLong()))
                        }
                    },
                    valueRange = musicBounds
                )

                Text("مستوى صوت الموسيقى (${Formatters.wrapLtr("${(project.music.volume * 100).roundToInt()}%")})")
                Slider(
                    value = SliderSafety.safeSliderValue(project.music.volume, 0f..1.2f),
                    onValueChange = { v -> viewModel.updateSlideshow { it.copy(music = it.music.copy(volume = v)) } },
                    valueRange = 0f..1.2f
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("تكرار تلقائي إذا انتهى المقطع قبل الصور")
                    Switch(checked = project.music.loop, onCheckedChange = { l -> viewModel.updateSlideshow { it.copy(music = it.music.copy(loop = l)) } })
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("مزامنة مدة الصور مع طول الصوت تلقائياً")
                    Switch(checked = project.music.autoSyncPhotosToAudio, onCheckedChange = { viewModel.syncPhotoDurationsToMusic(it) })
                }

                FilledTonalButton(onClick = { viewModel.syncPhotoDurationsToMusic(true) }) {
                    Icon(Icons.Default.Sync, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("توزيع الصور على مدة الصوت الآن")
                }

                Text("دخول وخروج تدريجي (${Formatters.wrapLtr("${project.music.fadeInMs}ms / ${project.music.fadeOutMs}ms")})")
                Slider(
                    value = SliderSafety.safeSliderValue(project.music.fadeInMs.toFloat(), 0f..3000f),
                    onValueChange = { f -> viewModel.updateSlideshow { it.copy(music = it.music.copy(fadeInMs = f.toLong(), fadeOutMs = f.toLong())) } },
                    valueRange = 0f..3000f
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceoverMultiTrackPanel(
    project: SlideshowProjectState,
    isRecording: Boolean,
    viewModel: PhotoStudioViewModel
) {
    val context = LocalContext.current
    var purpose by remember { mutableStateOf(VoiceoverPurpose.STORYTELLING) }
    var startOffsetMs by remember { mutableFloatStateOf(0f) }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startVoiceoverRecording()
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.addImportedVoiceover(uri, purpose, startOffsetMs.toLong())
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("التعليق الصوتي متعدد المسارات (Voiceover)", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VoiceoverPurpose.entries.forEach { p ->
                    FilterChip(
                        selected = purpose == p,
                        onClick = { purpose = p },
                        label = { Text(p.labelAr) }
                    )
                }
            }
            val voStartRange = SliderSafety.safeSliderRange(0f, project.totalDurationMs.coerceAtLeast(5000L).toFloat())
            Text("زمن البدء (${Formatters.wrapLtr(Formatters.formatDurationMs(startOffsetMs.toLong()))})")
            Slider(
                value = SliderSafety.safeSliderValue(startOffsetMs, voStartRange),
                onValueChange = { startOffsetMs = it },
                valueRange = voStartRange
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (isRecording) {
                            viewModel.stopAndAddVoiceover(purpose, startOffsetMs.toLong())
                        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            viewModel.startVoiceoverRecording()
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.testTag("record_slideshow_voiceover_button")
                ) {
                    Icon(if (isRecording) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (isRecording) "إيقاف وحفظ التعليق" else "تسجيل تعليق صوتي")
                }
                OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                    Text("استيراد ملف تعليق")
                }
            }

            project.voiceovers.forEach { vo ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${vo.title} • بدء ${Formatters.wrapLtr(Formatters.formatDurationMs(vo.startMs))}", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = {
                                viewModel.updateSlideshow { s -> s.copy(voiceovers = s.voiceovers.filterNot { it.id == vo.id }) }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف التعليق")
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("خفض الموسيقى تلقائياً أثناء الكلام", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = vo.duckMusicDuringSpeech,
                                onCheckedChange = { duck ->
                                    viewModel.updateSlideshow { s ->
                                        s.copy(voiceovers = s.voiceovers.map { if (it.id == vo.id) it.copy(duckMusicDuringSpeech = duck) else it })
                                    }
                                }
                            )
                        }
                        Text("مستوى الصوت (${Formatters.wrapLtr("${(vo.volume * 100).roundToInt()}%")})", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = SliderSafety.safeSliderValue(vo.volume, 0.2f..2.0f),
                            onValueChange = { v ->
                                viewModel.updateSlideshow { s ->
                                    s.copy(voiceovers = s.voiceovers.map { if (it.id == vo.id) it.copy(volume = v) else it })
                                }
                            },
                            valueRange = 0.2f..2.0f
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportSettingsPanel(
    project: SlideshowProjectState,
    supportedResolutions: List<ResolutionSupportInfo>,
    viewModel: PhotoStudioViewModel
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = project.projectName,
                onValueChange = { name -> viewModel.updateSlideshow { it.copy(projectName = name) } },
                label = { Text("اسم مشروع الفيديو") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("نسبة العرض والارتفاع", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VideoAspectPreset.entries.filter { it != VideoAspectPreset.ORIGINAL }.forEach { preset ->
                    FilterChip(
                        selected = project.aspectPreset == preset,
                        onClick = { viewModel.updateSlideshow { it.copy(aspectPreset = preset) } },
                        label = { Text(preset.labelAr) }
                    )
                }
            }
            Text("دقة تصدير MP4 (حسب قدرة معالج الجهاز)", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                supportedResolutions.forEach { info ->
                    FilterChip(
                        selected = project.resolution == info.resolution,
                        enabled = info.supported,
                        onClick = { viewModel.updateSlideshow { it.copy(resolution = info.resolution) } },
                        label = {
                            Text(
                                if (info.supported) Formatters.wrapLtr("${info.resolution.labelAr} (${info.widthPx}×${info.heightPx})")
                                else "${info.resolution.labelAr} (غير مدعوم)"
                            )
                        }
                    )
                }
            }
            Text(
                text = "الحجم المتوقع لملف MP4: ${Formatters.wrapLtr(Formatters.formatBytes(viewModel.estimateExportSizeBytes()))}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
