package com.vidiohatak.ui.screens.videostudio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.TextFontStyle
import com.vidiohatak.domain.TextOverlayAnimation
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.TimelineAudioTrack
import com.vidiohatak.domain.WatermarkConfig
import com.vidiohatak.domain.WatermarkKind
import com.vidiohatak.ui.components.SliderSafety
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val STUDIO_SWATCHES = listOf(
    0xFFFFFFFFL,
    0xFFFFD54FL,
    0xFF00E5FFL,
    0xFFFF5252L,
    0xFF69F0AEL,
    0xFF101820L
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextTitlesPanel(
    totalDurationMs: Long,
    overlays: List<TextOverlayItem>,
    onUpsertOverlay: (TextOverlayItem) -> Unit,
    onDeleteOverlay: (String) -> Unit
) {
    val safeMaxMs = totalDurationMs.coerceAtLeast(3000L)
    var editingId by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("عنوان رئيسي أنيق") }
    var fontStyle by remember { mutableStateOf(TextFontStyle.BOLD) }
    var textColor by remember { mutableLongStateOf(0xFFFFFFFFL) }
    var fontSizeSp by remember { mutableFloatStateOf(32f) }
    var strokeWidth by remember { mutableFloatStateOf(3f) }
    var shadowEnabled by remember { mutableStateOf(true) }
    var bgAlpha by remember { mutableFloatStateOf(0.45f) }
    var posX by remember { mutableFloatStateOf(0.5f) }
    var posY by remember { mutableFloatStateOf(0.8f) }
    var startMs by remember { mutableFloatStateOf(0f) }
    var endMs by remember(safeMaxMs) { mutableFloatStateOf(minOf(5000f, safeMaxMs.toFloat())) }
    var enterAnim by remember { mutableStateOf(TextOverlayAnimation.FADE) }
    var exitAnim by remember { mutableStateOf(TextOverlayAnimation.FADE) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("العناوين والنصوص (دعم عربي RTL كامل)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("نص العنوان") },
                    modifier = Modifier.fillMaxWidth().testTag("studio_text_overlay_input")
                )

                Text("نوع الخط", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextFontStyle.entries.forEach { f ->
                        FilterChip(selected = fontStyle == f, onClick = { fontStyle = f }, label = { Text(f.labelAr) })
                    }
                }

                Text("لون النص", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    STUDIO_SWATCHES.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (textColor == argb) 3.dp else 1.dp,
                                    color = if (textColor == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { textColor = argb }
                        )
                    }
                }

                Text("حجم الخط: ${Formatters.wrapLtr("${fontSizeSp.roundToInt()} sp")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = SliderSafety.safeSliderValue(fontSizeSp, 16f..72f), onValueChange = { fontSizeSp = it }, valueRange = 16f..72f)

                Text("سُمك الإطار الخارجي: ${Formatters.wrapLtr("${strokeWidth.roundToInt()}")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = SliderSafety.safeSliderValue(strokeWidth, 0f..10f), onValueChange = { strokeWidth = it }, valueRange = 0f..10f)

                Text("شفافية الخلفية خلف النص: ${Formatters.wrapLtr("${(bgAlpha * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = SliderSafety.safeSliderValue(bgAlpha, 0f..0.9f), onValueChange = { bgAlpha = it }, valueRange = 0f..0.9f)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("ظل النص (Shadow)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = shadowEnabled, onCheckedChange = { shadowEnabled = it })
                }

                Text("الموضع أفقياً / رأسياً: ${Formatters.wrapLtr("${(posX * 100).roundToInt()}% , ${(posY * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = SliderSafety.safeSliderValue(posX, 0.1f..0.9f), onValueChange = { posX = it }, valueRange = 0.1f..0.9f)
                Slider(value = SliderSafety.safeSliderValue(posY, 0.1f..0.9f), onValueChange = { posY = it }, valueRange = 0.1f..0.9f)

                val startRange = SliderSafety.safeSliderRange(0f, (safeMaxMs - 400L).toFloat().coerceAtLeast(100f))
                val endRange = SliderSafety.safeSliderRange(300f, safeMaxMs.toFloat())
                Text("الظهور من ${Formatters.wrapLtr(Formatters.formatDuration(startMs.roundToLong()))} إلى ${Formatters.wrapLtr(Formatters.formatDuration(endMs.roundToLong()))}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = SliderSafety.safeSliderValue(startMs, startRange),
                    onValueChange = {
                        startMs = it
                        if (endMs <= it + 300f) endMs = (it + 500f).coerceAtMost(endRange.endInclusive)
                    },
                    valueRange = startRange
                )
                Slider(
                    value = SliderSafety.safeSliderValue(endMs, endRange),
                    onValueChange = {
                        if (it >= startMs + 300f) endMs = it
                    },
                    valueRange = endRange
                )

                Text("حركة الدخول", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextOverlayAnimation.entries.forEach { a ->
                        FilterChip(selected = enterAnim == a, onClick = { enterAnim = a }, label = { Text(a.labelAr) })
                    }
                }
                Text("حركة الخروج", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextOverlayAnimation.entries.forEach { a ->
                        FilterChip(selected = exitAnim == a, onClick = { exitAnim = a }, label = { Text(a.labelAr) })
                    }
                }

                Button(
                    onClick = {
                        if (text.isNotBlank()) {
                            onUpsertOverlay(
                                TextOverlayItem(
                                    id = editingId ?: UUID.randomUUID().toString(),
                                    text = text.trim(),
                                    fontStyle = fontStyle,
                                    textColorArgb = textColor,
                                    fontSizeSp = fontSizeSp,
                                    strokeWidthDp = strokeWidth,
                                    shadowEnabled = shadowEnabled,
                                    backgroundAlpha = bgAlpha,
                                    positionX = posX,
                                    positionY = posY,
                                    startMs = startMs.roundToLong(),
                                    endMs = endMs.roundToLong().coerceAtLeast(startMs.roundToLong() + 300L),
                                    enterAnimation = enterAnim,
                                    exitAnimation = exitAnim,
                                    isRtl = true
                                )
                            )
                            editingId = null
                        }
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("studio_save_text_overlay_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (editingId == null) "إضافة النص للخط الزمني" else "تحديث النص")
                }
            }
        }

        if (overlays.isNotEmpty()) {
            ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("النصوص المضافة (${Formatters.wrapLtr(overlays.size.toString())})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    overlays.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingId = item.id
                                    text = item.text
                                    fontStyle = item.fontStyle
                                    textColor = item.textColorArgb
                                    fontSizeSp = item.fontSizeSp
                                    strokeWidth = item.strokeWidthDp
                                    shadowEnabled = item.shadowEnabled
                                    bgAlpha = item.backgroundAlpha
                                    posX = item.positionX
                                    posY = item.positionY
                                    startMs = item.startMs.toFloat()
                                    endMs = item.endMs.toFloat()
                                    enterAnim = item.enterAnimation
                                    exitAnim = item.exitAnimation
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.text, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${Formatters.wrapLtr(Formatters.formatDuration(item.startMs))} - ${Formatters.wrapLtr(Formatters.formatDuration(item.endMs))} • ${item.enterAnimation.labelAr}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteOverlay(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف النص")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
fun WatermarkPanel(
    watermark: WatermarkConfig,
    onUpdateWatermark: ((WatermarkConfig) -> WatermarkConfig) -> Unit
) {
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            onUpdateWatermark { it.copy(kind = WatermarkKind.IMAGE, imageUri = uri.toString(), enabled = true) }
        }
    }

    ElevatedCard(shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("العلامة المائية (اختيارية)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "معطلة افتراضياً ولا تُضاف إلا بطلبك وتفعيلك الصريح.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = watermark.enabled,
                    onCheckedChange = { enabled -> onUpdateWatermark { it.copy(enabled = enabled) } },
                    modifier = Modifier.testTag("studio_watermark_switch")
                )
            }

            if (watermark.enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WatermarkKind.entries.forEach { k ->
                        FilterChip(
                            selected = watermark.kind == k,
                            onClick = { onUpdateWatermark { it.copy(kind = k) } },
                            label = { Text(k.labelAr) }
                        )
                    }
                }

                if (watermark.kind == WatermarkKind.TEXT) {
                    OutlinedTextField(
                        value = watermark.text,
                        onValueChange = { txt -> onUpdateWatermark { it.copy(text = txt) } },
                        label = { Text("نص العلامة المائية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    FilledTonalButton(
                        onClick = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (watermark.imageUri == null) "اختيار صورة شعار" else "تغيير صورة الشعار")
                    }
                }

                var sizeFrac by remember(watermark.scaleFraction) { mutableFloatStateOf(watermark.scaleFraction) }
                var opacity by remember(watermark.opacity) { mutableFloatStateOf(watermark.opacity) }
                var posX by remember(watermark.positionX) { mutableFloatStateOf(watermark.positionX) }
                var posY by remember(watermark.positionY) { mutableFloatStateOf(watermark.positionY) }

                Text("الحجم: ${Formatters.wrapLtr("${(sizeFrac * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = sizeFrac, onValueChange = { sizeFrac = it }, valueRange = 0.08f..0.45f, onValueChangeFinished = {
                    onUpdateWatermark { it.copy(scaleFraction = sizeFrac) }
                })

                Text("الشفافية: ${Formatters.wrapLtr("${(opacity * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.1f..1f, onValueChangeFinished = {
                    onUpdateWatermark { it.copy(opacity = opacity) }
                })

                Text("الموضع أفقياً / رأسياً", style = MaterialTheme.typography.bodySmall)
                Slider(value = posX, onValueChange = { posX = it }, valueRange = 0.1f..0.9f, onValueChangeFinished = {
                    onUpdateWatermark { it.copy(positionX = posX) }
                })
                Slider(value = posY, onValueChange = { posY = it }, valueRange = 0.1f..0.9f, onValueChangeFinished = {
                    onUpdateWatermark { it.copy(positionY = posY) }
                })
            }
        }
    }
}

@Composable
fun AudioMusicVoiceoverPanel(
    audio: TimelineAudioTrack,
    totalDurationMs: Long,
    isRecordingVoiceover: Boolean,
    onUpdateAudio: ((TimelineAudioTrack) -> TimelineAudioTrack) -> Unit,
    onToggleVoiceoverRecording: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            onUpdateAudio { it.copy(musicUri = uri.toString(), musicTitle = uri.lastPathSegment ?: "موسيقى خلفية") }
        }
    }
    val voiceFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            onUpdateAudio { it.copy(voiceoverUri = uri.toString(), voiceoverTitle = uri.lastPathSegment ?: "تعليق صوتي") }
        }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            onToggleVoiceoverRecording()
        } else {
            onShowMessage("يرجى منح إذن الميكروفون لتسجيل التعليق الصوتي، أو استيراد ملف صوتي جاهز.")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Original Audio
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("الصوت الأصلي للفيديو", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("كتم", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = audio.muteOriginal,
                            onCheckedChange = { m -> onUpdateAudio { it.copy(muteOriginal = m) } }
                        )
                    }
                }
                var origVol by remember(audio.originalVolume) { mutableFloatStateOf(audio.originalVolume) }
                Text("مستوى الصوت الأصلي: ${Formatters.wrapLtr("${(origVol * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = origVol,
                    onValueChange = { origVol = it },
                    valueRange = 0f..2f,
                    enabled = !audio.muteOriginal,
                    onValueChangeFinished = { onUpdateAudio { it.copy(originalVolume = origVol) } }
                )
            }
        }

        // Background Music
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الموسيقى الخلفية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = { musicPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f).testTag("studio_pick_music_btn")
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(audio.musicTitle ?: "اختيار موسيقى")
                    }
                    if (!audio.musicUri.isNullOrBlank()) {
                        IconButton(onClick = { onUpdateAudio { it.copy(musicUri = null, musicTitle = null) } }) {
                            Icon(Icons.Default.Clear, contentDescription = "إزالة الموسيقى")
                        }
                    }
                }
                if (!audio.musicUri.isNullOrBlank()) {
                    var musVol by remember(audio.musicVolume) { mutableFloatStateOf(audio.musicVolume) }
                    Text("مستوى الموسيقى: ${Formatters.wrapLtr("${(musVol * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = musVol,
                        onValueChange = { musVol = it },
                        valueRange = 0f..1.5f,
                        onValueChangeFinished = { onUpdateAudio { it.copy(musicVolume = musVol) } }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("تكرار تلقائي للموسيقى طوال الفيديو", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = audio.loopMusic, onCheckedChange = { l -> onUpdateAudio { it.copy(loopMusic = l) } })
                    }
                }
            }
        }

        // Voiceover
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("التعليق الصوتي (Voiceover)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isRecordingVoiceover) {
                                onToggleVoiceoverRecording()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (granted) onToggleVoiceoverRecording()
                                else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        colors = if (isRecordingVoiceover) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        else ButtonDefaults.buttonColors(),
                        modifier = Modifier.weight(1f).testTag("studio_record_voiceover_btn")
                    ) {
                        Icon(if (isRecordingVoiceover) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isRecordingVoiceover) "إيقاف وحفظ التسجيل" else "تسجيل صوتي")
                    }
                    OutlinedButton(
                        onClick = { voiceFilePicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استيراد ملف")
                    }
                }
                if (!audio.voiceoverUri.isNullOrBlank()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(audio.voiceoverTitle ?: "ملف التعليق الصوتي", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onUpdateAudio { it.copy(voiceoverUri = null, voiceoverTitle = null) } }) {
                            Icon(Icons.Default.Clear, contentDescription = "إزالة التعليق الصوتي")
                        }
                    }
                    var vVol by remember(audio.voiceoverVolume) { mutableFloatStateOf(audio.voiceoverVolume) }
                    var vStart by remember(audio.voiceoverStartMs) { mutableFloatStateOf(audio.voiceoverStartMs.toFloat()) }
                    val vStartRange = SliderSafety.safeSliderRange(0f, totalDurationMs.toFloat().coerceAtLeast(1000f))
                    Text("مستوى التعليق: ${Formatters.wrapLtr("${(vVol * 100).roundToInt()}%")}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = SliderSafety.safeSliderValue(vVol, 0f..2f), onValueChange = { vVol = it }, valueRange = 0f..2f, onValueChangeFinished = {
                        onUpdateAudio { it.copy(voiceoverVolume = vVol) }
                    })
                    Text("يبدأ عند: ${Formatters.wrapLtr(Formatters.formatDuration(vStart.roundToLong()))}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = SliderSafety.safeSliderValue(vStart, vStartRange),
                        onValueChange = { vStart = it },
                        valueRange = vStartRange,
                        onValueChangeFinished = { onUpdateAudio { it.copy(voiceoverStartMs = vStart.roundToLong()) } }
                    )
                }
            }
        }
    }
}
