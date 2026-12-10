package com.vidiohatak.ui.screens.audiostudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AudioStudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoToAudioPanel(viewModel: AudioStudioViewModel) {
    val spec by viewModel.videoToAudioSpec.collectAsStateWithLifecycle()
    val capabilities by viewModel.formatCapabilities.collectAsStateWithLifecycle()
    val firstDurMs by viewModel.firstSourceDurationMs.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.setVideoToAudioSources(uris)
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.updateVideoToAudioSpec {
                it.copy(metadata = it.metadata.copy(coverArtUri = uri.toString()))
            }
        }
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("استوديو تحويل الفيديو إلى صوت", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                    modifier = Modifier.testTag("v2a_pick_sources_button")
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (spec.sourceUris.isEmpty()) "اختيار فيديو أو عدة ملفات"
                        else "تم تحديد ${spec.sourceUris.size} ملف"
                    )
                }
                if (spec.sourceUris.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.updateVideoToAudioSpec { it.copy(sourceUris = emptyList()) } }) {
                        Text("مسح")
                    }
                }
            }

            Text("صيغة الإخراج المدعومة على الجهاز", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                capabilities.forEach { cap ->
                    FilterChip(
                        selected = spec.format == cap.format,
                        enabled = cap.supported,
                        onClick = {
                            val defaultBr = if (cap.supportedBitratesKbps.contains(192)) 192
                            else cap.supportedBitratesKbps.firstOrNull() ?: 192
                            viewModel.updateVideoToAudioSpec { it.copy(format = cap.format, bitrateKbps = defaultBr) }
                        },
                        label = {
                            Text(
                                if (cap.supported) cap.format.labelAr
                                else "${cap.format.labelAr} (غير مدعوم)"
                            )
                        }
                    )
                }
            }

            val activeCap = capabilities.firstOrNull { it.format == spec.format }
            if (activeCap != null && activeCap.statusNoteAr.isNotBlank()) {
                Text(
                    text = activeCap.statusNoteAr,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (activeCap != null && activeCap.supportedBitratesKbps.isNotEmpty()) {
                Text("معدل البت (kbps)", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeCap.supportedBitratesKbps.forEach { br ->
                        FilterChip(
                            selected = spec.bitrateKbps == br,
                            onClick = { viewModel.updateVideoToAudioSpec { it.copy(bitrateKbps = br) } },
                            label = { Text(Formatters.wrapLtr("$br kbps")) }
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "ملاحظة فنية: تحويل الصيغة إلى WAV أو FLAC أو معدل بت أعلى يغيّر الترميز والحاوية فقط ولا يستعيد تفاصيل جودة مفقودة من الفيديو المصدر.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("استخراج المسار الصوتي بالكامل")
                Switch(
                    checked = spec.extractFullAudio,
                    onCheckedChange = { full -> viewModel.updateVideoToAudioSpec { it.copy(extractFullAudio = full) } }
                )
            }

            if (!spec.extractFullAudio) {
                val maxF = firstDurMs.coerceAtLeast(2000L).toFloat()
                val trimBounds = SliderSafety.safeSliderRange(0f, maxF)
                val safeRange = SliderSafety.safeClosedRange(
                    spec.trimStartMs.toFloat(),
                    spec.trimEndMs?.toFloat() ?: maxF,
                    trimBounds
                )
                Text(
                    "الجزء المحدد: ${Formatters.wrapLtr("${Formatters.formatDurationMs(safeRange.start.toLong())} - ${Formatters.formatDurationMs(safeRange.endInclusive.toLong())}")}"
                )
                RangeSlider(
                    value = safeRange,
                    onValueChange = { r ->
                        viewModel.updateVideoToAudioSpec {
                            it.copy(trimStartMs = r.start.toLong(), trimEndMs = r.endInclusive.toLong())
                        }
                    },
                    valueRange = trimBounds
                )
            }

            OutlinedTextField(
                value = spec.outputNamePrefix,
                onValueChange = { name -> viewModel.updateVideoToAudioSpec { it.copy(outputNamePrefix = name) } },
                label = { Text("حفظ باسم جديد") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (spec.format.supportsMetadata) {
                Text("البيانات الوصفية وصورة الغلاف", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = spec.metadata.title,
                    onValueChange = { v -> viewModel.updateVideoToAudioSpec { it.copy(metadata = it.metadata.copy(title = v)) } },
                    label = { Text("العنوان (Title)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = spec.metadata.artist,
                        onValueChange = { v -> viewModel.updateVideoToAudioSpec { it.copy(metadata = it.metadata.copy(artist = v)) } },
                        label = { Text("الفنان") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = spec.metadata.album,
                        onValueChange = { v -> viewModel.updateVideoToAudioSpec { it.copy(metadata = it.metadata.copy(album = v)) } },
                        label = { Text("الألبوم") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (spec.format.supportsCoverArt) {
                    FilledTonalButton(onClick = {
                        coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (spec.metadata.coverArtUri == null) "تضمين صورة غلاف (M4A)" else "تم اختيار صورة الغلاف (تغيير)")
                    }
                }
            }

            Button(
                onClick = { viewModel.executeVideoToAudioExtraction() },
                enabled = spec.sourceUris.isNotEmpty() && !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("v2a_extract_button")
            ) {
                Icon(Icons.Default.DownloadDone, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (spec.sourceUris.size > 1) "استخراج ${spec.sourceUris.size} ملفات (${spec.format.extension.uppercase()})"
                    else "استخراج وحفظ (${spec.format.extension.uppercase()})"
                )
            }
        }
    }
}
