package com.vidiohatak.ui.screens.videostudio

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CinematicLookPreset
import com.vidiohatak.domain.SpeedCurvePreset
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.domain.VideoAspectPreset
import com.vidiohatak.domain.VideoFitMode
import com.vidiohatak.domain.VideoSpeedConfig
import com.vidiohatak.domain.VideoTransformConfig
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.domain.VideoVisualEffectsConfig
import com.vidiohatak.ui.components.SliderSafety
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransitionsPanel(
    clip: StudioTimelineClip?,
    onUpdateTransition: (String, VideoTransitionType, Long, VideoTransitionType, Long) -> Unit
) {
    if (clip == null) {
        Text("اختر مقطعاً لإضافة الانتقالات.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    var inDur by remember(clip.id, clip.transitionInDurationMs) {
        mutableFloatStateOf(clip.transitionInDurationMs.toFloat())
    }
    var outDur by remember(clip.id, clip.transitionOutDurationMs) {
        mutableFloatStateOf(clip.transitionOutDurationMs.toFloat())
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("انتقال الدخول (Transition In)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoTransitionType.entries.forEach { t ->
                        FilterChip(
                            selected = clip.transitionIn == t,
                            onClick = { onUpdateTransition(clip.id, t, inDur.roundToLong(), clip.transitionOut, outDur.roundToLong()) },
                            label = { Text(t.labelAr) }
                        )
                    }
                }
                Text("مدة انتقال الدخول: ${Formatters.wrapLtr("${inDur.roundToInt()} ms")}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = SliderSafety.safeSliderValue(inDur, 250f..3000f),
                    onValueChange = { inDur = it },
                    valueRange = 250f..3000f,
                    onValueChangeFinished = {
                        onUpdateTransition(clip.id, clip.transitionIn, inDur.roundToLong(), clip.transitionOut, outDur.roundToLong())
                    }
                )
            }
        }

        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("انتقال الخروج (Transition Out)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoTransitionType.entries.forEach { t ->
                        FilterChip(
                            selected = clip.transitionOut == t,
                            onClick = { onUpdateTransition(clip.id, clip.transitionIn, inDur.roundToLong(), t, outDur.roundToLong()) },
                            label = { Text(t.labelAr) }
                        )
                    }
                }
                Text("مدة انتقال الخروج: ${Formatters.wrapLtr("${outDur.roundToInt()} ms")}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = SliderSafety.safeSliderValue(outDur, 250f..3000f),
                    onValueChange = { outDur = it },
                    valueRange = 250f..3000f,
                    onValueChangeFinished = {
                        onUpdateTransition(clip.id, clip.transitionIn, inDur.roundToLong(), clip.transitionOut, outDur.roundToLong())
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeedAndReversePanel(
    clip: StudioTimelineClip?,
    onUpdateSpeed: (String, VideoSpeedConfig) -> Unit,
    onInsertFreezeFrame: (Long, Long) -> Unit,
    onReverseClip: () -> Unit
) {
    if (clip == null || clip.isImage) {
        Text("اختر مقطع فيديو لضبط السرعة أو التجميد أو العكس.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    var speed by remember(clip.id, clip.speedConfig.speedMultiplier) {
        mutableFloatStateOf(clip.speedConfig.speedMultiplier)
    }
    var freezePosMs by remember(clip.id, clip.trimmedSourceDurationMs) {
        mutableFloatStateOf(clip.trimmedSourceDurationMs / 2f)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "السرعة: ${Formatters.wrapLtr("${String.format("%.2f", speed)}x")}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Slider(
                    value = SliderSafety.safeSliderValue(speed, 0.25f..4.0f),
                    onValueChange = { speed = it },
                    valueRange = 0.25f..4.0f,
                    onValueChangeFinished = {
                        onUpdateSpeed(clip.id, clip.speedConfig.copy(speedMultiplier = speed))
                    },
                    modifier = Modifier.testTag("studio_speed_slider")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(speed - preset) < 0.05f,
                            onClick = {
                                speed = preset
                                onUpdateSpeed(clip.id, clip.speedConfig.copy(speedMultiplier = preset))
                            },
                            label = { Text(Formatters.wrapLtr("${preset}x")) }
                        )
                    }
                }

                Text("منحنيات السرعة (Speed Ramping & Curves)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpeedCurvePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = clip.speedConfig.curvePreset == preset,
                            onClick = { onUpdateSpeed(clip.id, clip.speedConfig.copy(curvePreset = preset)) },
                            label = { Text(preset.labelAr) }
                        )
                    }
                }

                if (clip.speedConfig.curvePreset == SpeedCurvePreset.CUSTOM_CURVE) {
                    var s0 by remember(clip.id) { mutableFloatStateOf(clip.speedConfig.startSpeed) }
                    var s1 by remember(clip.id) { mutableFloatStateOf(clip.speedConfig.midSpeed) }
                    var s2 by remember(clip.id) { mutableFloatStateOf(clip.speedConfig.endSpeed) }
                    LabeledSlider("سرعة البداية", s0, 0.25f..4.0f, { s0 = it }, {
                        onUpdateSpeed(clip.id, clip.speedConfig.copy(startSpeed = s0))
                    }, Formatters.wrapLtr("${String.format("%.1f", s0)}x"))
                    LabeledSlider("سرعة المنتصف", s1, 0.25f..4.0f, { s1 = it }, {
                        onUpdateSpeed(clip.id, clip.speedConfig.copy(midSpeed = s1))
                    }, Formatters.wrapLtr("${String.format("%.1f", s1)}x"))
                    LabeledSlider("سرعة النهاية", s2, 0.25f..4.0f, { s2 = it }, {
                        onUpdateSpeed(clip.id, clip.speedConfig.copy(endSpeed = s2))
                    }, Formatters.wrapLtr("${String.format("%.1f", s2)}x"))
                }
            }
        }

        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val freezeRange = SliderSafety.safeSliderRange(100f, clip.trimmedSourceDurationMs.toFloat().coerceAtLeast(200f))
                Text("تجميد الإطار وعكس الفيديو", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("موضع تجميد الإطار: ${Formatters.wrapLtr(Formatters.formatDuration(freezePosMs.roundToLong()))}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = SliderSafety.safeSliderValue(freezePosMs, freezeRange),
                    onValueChange = { freezePosMs = it },
                    valueRange = freezeRange
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onInsertFreezeFrame(freezePosMs.roundToLong(), 2000L) },
                        modifier = Modifier.weight(1f).testTag("studio_freeze_frame_btn")
                    ) {
                        Icon(Icons.Default.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تجميد إطار (2ث)")
                    }
                    Button(
                        onClick = onReverseClip,
                        modifier = Modifier.weight(1f).testTag("studio_reverse_video_btn")
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("عكس المقطع")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransformAndAspectPanel(
    transform: VideoTransformConfig,
    onUpdateTransform: ((VideoTransformConfig) -> VideoTransformConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("التدوير والانعكاس", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = {
                        onUpdateTransform { it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) }
                    }) {
                        Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تدوير ${Formatters.wrapLtr("${transform.rotationDegrees.roundToInt()}°")}")
                    }
                    FilterChip(
                        selected = transform.flipHorizontal,
                        onClick = { onUpdateTransform { it.copy(flipHorizontal = !it.flipHorizontal) } },
                        leadingIcon = { Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("قلب أفقي") }
                    )
                    FilterChip(
                        selected = transform.flipVertical,
                        onClick = { onUpdateTransform { it.copy(flipVertical = !it.flipVertical) } },
                        label = { Text("قلب رأسي") }
                    )
                }

                Text("نسب العرض إلى الارتفاع (Aspect Ratio)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoAspectPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = transform.aspectPreset == preset,
                            onClick = { onUpdateTransform { it.copy(aspectPreset = preset) } },
                            label = { Text(Formatters.wrapLtr(preset.labelAr)) }
                        )
                    }
                }

                if (transform.aspectPreset == VideoAspectPreset.CUSTOM) {
                    var wStr by remember(transform.customWidth) { mutableStateOf(transform.customWidth.toString()) }
                    var hStr by remember(transform.customHeight) { mutableStateOf(transform.customHeight.toString()) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wStr,
                            onValueChange = {
                                wStr = it
                                it.toIntOrNull()?.takeIf { v -> v in 240..3840 }?.let { w ->
                                    onUpdateTransform { cfg -> cfg.copy(customWidth = w) }
                                }
                            },
                            label = { Text("العرض (px)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = hStr,
                            onValueChange = {
                                hStr = it
                                it.toIntOrNull()?.takeIf { v -> v in 240..3840 }?.let { h ->
                                    onUpdateTransform { cfg -> cfg.copy(customHeight = h) }
                                }
                            },
                            label = { Text("الارتفاع (px)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text("أسلوب الاحتواء (Fit Mode)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoFitMode.entries.forEach { mode ->
                        FilterChip(
                            selected = transform.fitMode == mode,
                            onClick = { onUpdateTransform { it.copy(fitMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                var cropL by remember(transform.cropLeft) { mutableFloatStateOf(transform.cropLeft) }
                var cropR by remember(transform.cropRight) { mutableFloatStateOf(transform.cropRight) }
                var focusX by remember(transform.focusX) { mutableFloatStateOf(transform.focusX) }
                var focusY by remember(transform.focusY) { mutableFloatStateOf(transform.focusY) }

                LabeledSlider("القص من اليسار", cropL, 0f..0.4f, { cropL = it }, {
                    onUpdateTransform { cfg -> cfg.copy(cropLeft = cropL) }
                }, Formatters.wrapLtr("${(cropL * 100).roundToInt()}%"))
                LabeledSlider("القص من اليمين", cropR, 0.6f..1f, { cropR = it }, {
                    onUpdateTransform { cfg -> cfg.copy(cropRight = cropR) }
                }, Formatters.wrapLtr("${(cropR * 100).roundToInt()}%"))
                LabeledSlider("نقطة التركيز أفقياً", focusX, 0f..1f, { focusX = it }, {
                    onUpdateTransform { cfg -> cfg.copy(focusX = focusX) }
                }, Formatters.wrapLtr("${(focusX * 100).roundToInt()}%"))
                LabeledSlider("نقطة التركيز رأسياً", focusY, 0f..1f, { focusY = it }, {
                    onUpdateTransform { cfg -> cfg.copy(focusY = focusY) }
                }, Formatters.wrapLtr("${(focusY * 100).roundToInt()}%"))

                Text("الدقة النهائية ومعدل الإطارات", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "تلقائي", 480 to "480p", 720 to "720p", 1080 to "1080p").forEach { (h, label) ->
                        FilterChip(
                            selected = transform.targetResolutionHeight == h,
                            onClick = { onUpdateTransform { it.copy(targetResolutionHeight = h) } },
                            label = { Text(Formatters.wrapLtr(label)) }
                        )
                    }
                    listOf(24, 30, 60).forEach { fps ->
                        FilterChip(
                            selected = transform.targetFps == fps,
                            onClick = { onUpdateTransform { it.copy(targetFps = fps) } },
                            label = { Text(Formatters.wrapLtr("$fps FPS")) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualEffects16Panel(
    effects: VideoVisualEffectsConfig,
    onUpdateEffects: ((VideoVisualEffectsConfig) -> VideoVisualEffectsConfig) -> Unit
) {
    ElevatedCard(shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("المؤثرات البصرية الـ 16 والألوان", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { onUpdateEffects { VideoVisualEffectsConfig() } }) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إعادة ضبط")
                }
            }

            Text("مظهر سينمائي (Cinematic Looks)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CinematicLookPreset.entries.forEach { look ->
                    FilterChip(
                        selected = effects.cinematicLook == look,
                        onClick = { onUpdateEffects { it.copy(cinematicLook = look) } },
                        label = { Text(look.labelAr) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("أبيض وأسود (Black & White)", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = effects.blackAndWhite,
                    onCheckedChange = { checked -> onUpdateEffects { it.copy(blackAndWhite = checked) } }
                )
            }

            EffectSliderRow("السطوع (Brightness)", effects.brightness, -0.5f..0.5f) { v ->
                onUpdateEffects { it.copy(brightness = v) }
            }
            EffectSliderRow("التباين (Contrast)", effects.contrast, 0.5f..1.8f) { v ->
                onUpdateEffects { it.copy(contrast = v) }
            }
            EffectSliderRow("التشبع (Saturation)", effects.saturation, 0f..2.0f) { v ->
                onUpdateEffects { it.copy(saturation = v) }
            }
            EffectSliderRow("حرارة اللون (Temperature)", effects.temperature, -1f..1f) { v ->
                onUpdateEffects { it.copy(temperature = v) }
            }
            EffectSliderRow("الظلال (Shadows)", effects.shadows, -1f..1f) { v ->
                onUpdateEffects { it.copy(shadows = v) }
            }
            EffectSliderRow("الحدة (Sharpness)", effects.sharpness, 0f..1.5f) { v ->
                onUpdateEffects { it.copy(sharpness = v) }
            }
            EffectSliderRow("الشفافية/الإعتام (Opacity)", effects.opacity, 0.1f..1f) { v ->
                onUpdateEffects { it.copy(opacity = v) }
            }
            EffectSliderRow("التحبب السينمائي (Film Grain)", effects.filmGrain, 0f..1f) { v ->
                onUpdateEffects { it.copy(filmGrain = v) }
            }
            EffectSliderRow("تغميق الحواف (Vignette)", effects.vignette, 0f..1f) { v ->
                onUpdateEffects { it.copy(vignette = v) }
            }
            EffectSliderRow("التوهج (Glow)", effects.glow, 0f..1f) { v ->
                onUpdateEffects { it.copy(glow = v) }
            }
            EffectSliderRow("تمويه العدسة (Lens Blur)", effects.lensBlur, 0f..1f) { v ->
                onUpdateEffects { it.copy(lensBlur = v) }
            }
            EffectSliderRow("توهج العدسة (Lens Flare)", effects.lensFlare, 0f..1f) { v ->
                onUpdateEffects { it.copy(lensFlare = v) }
            }
            EffectSliderRow("تمويه الحركة (Motion Blur)", effects.motionBlur, 0f..1f) { v ->
                onUpdateEffects { it.copy(motionBlur = v) }
            }
            EffectSliderRow("كلاسيكي (Vintage)", effects.vintage, 0f..1f) { v ->
                onUpdateEffects { it.copy(vintage = v) }
            }
        }
    }
}

@Composable
private fun EffectSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    LabeledSlider(
        label = label,
        value = local,
        range = range,
        onValueChange = { local = it },
        onValueChangeFinished = { onCommit(local) },
        valueLabel = Formatters.wrapLtr(String.format("%.2f", local))
    )
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueLabel: String
) {
    val safeRange = SliderSafety.safeSliderRange(range.start, range.endInclusive)
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = SliderSafety.safeSliderValue(value, safeRange),
            onValueChange = onValueChange,
            valueRange = safeRange,
            onValueChangeFinished = onValueChangeFinished
        )
    }
}
