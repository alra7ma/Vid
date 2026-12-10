package com.vidiohatak.ui.screens.visuallab

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.domain.FrameInterpolationTarget
import com.vidiohatak.domain.VideoUpscaleTarget
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.VisualLabViewModel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualLabEnhancementPanel(viewModel: VisualLabViewModel) {
    val config by viewModel.enhancementConfig.collectAsStateWithLifecycle()
    val lutPresets by viewModel.lutPresets.collectAsStateWithLifecycle()
    val stabilization by viewModel.stabilizationResult.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val sourceIsVideo by viewModel.sourceIsVideo.collectAsStateWithLifecycle()

    var customLutName by remember { mutableStateOf("نمط لوني مخصص") }

    val importCubeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCubeLut(uri)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "تحسين الجودة والوضوح والضغط (محلي GPU)", icon = Icons.Default.AutoFixHigh) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabSliderRow(
                    label = "تقليل التشويش البصري",
                    value = config.denoiseStrength,
                    range = 0f..1f,
                    valueText = "${(config.denoiseStrength * 100).toInt()}%"
                ) { v -> viewModel.updateEnhancement { it.copy(denoiseStrength = v) } }

                LabSliderRow(
                    label = "معالجة عيوب الضغط (Deblock)",
                    value = config.compressionCleanup,
                    range = 0f..1f,
                    valueText = "${(config.compressionCleanup * 100).toInt()}%"
                ) { v -> viewModel.updateEnhancement { it.copy(compressionCleanup = v) } }

                LabSliderRow(
                    label = "تحسين الوضوح (Clarity)",
                    value = config.clarity,
                    range = 0f..1.2f,
                    valueText = "${(config.clarity * 100).toInt()}%"
                ) { v -> viewModel.updateEnhancement { it.copy(clarity = v) } }

                LabSliderRow(
                    label = "تحسين الإضاءة",
                    value = config.brightness,
                    range = -0.5f..0.5f,
                    valueText = String.format(Locale.US, "%+.2f", config.brightness)
                ) { v -> viewModel.updateEnhancement { it.copy(brightness = v) } }

                LabSliderRow(
                    label = "تحسين التباين",
                    value = config.contrast,
                    range = 0.5f..1.8f,
                    valueText = String.format(Locale.US, "%.2fx", config.contrast)
                ) { v -> viewModel.updateEnhancement { it.copy(contrast = v) } }

                LabSliderRow(
                    label = "تشبّع الألوان",
                    value = config.saturation,
                    range = 0f..2f,
                    valueText = String.format(Locale.US, "%.2fx", config.saturation)
                ) { v -> viewModel.updateEnhancement { it.copy(saturation = v) } }

                LabSliderRow(
                    label = "حيوية الألوان الذكية (Vibrance)",
                    value = config.vibrance,
                    range = -0.5f..1f,
                    valueText = String.format(Locale.US, "%+.2f", config.vibrance)
                ) { v -> viewModel.updateEnhancement { it.copy(vibrance = v) } }
            }
        }

        SectionCard(title = "تصحيح اللون الأبيض وColor Grading", icon = Icons.Default.Tune) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabSliderRow(
                    label = "توازن اللون الأبيض (حرارة)",
                    value = config.whiteBalance.temperature,
                    range = -1f..1f,
                    valueText = String.format(Locale.US, "%+.2f", config.whiteBalance.temperature)
                ) { v -> viewModel.updateEnhancement { it.copy(whiteBalance = it.whiteBalance.copy(temperature = v)) } }

                LabSliderRow(
                    label = "صبغة اللون الأبيض (Tint)",
                    value = config.whiteBalance.tint,
                    range = -1f..1f,
                    valueText = String.format(Locale.US, "%+.2f", config.whiteBalance.tint)
                ) { v -> viewModel.updateEnhancement { it.copy(whiteBalance = it.whiteBalance.copy(tint = v)) } }

                LabSliderRow(
                    label = "رفع الظلال (Shadows Lift)",
                    value = config.grading.shadowsLift,
                    range = -0.5f..0.5f,
                    valueText = String.format(Locale.US, "%+.2f", config.grading.shadowsLift)
                ) { v -> viewModel.updateEnhancement { it.copy(grading = it.grading.copy(shadowsLift = v)) } }

                LabSliderRow(
                    label = "الدرجات الوسطى (Midtones Gamma)",
                    value = config.grading.midtonesGamma,
                    range = 0.6f..1.5f,
                    valueText = String.format(Locale.US, "%.2f", config.grading.midtonesGamma)
                ) { v -> viewModel.updateEnhancement { it.copy(grading = it.grading.copy(midtonesGamma = v)) } }

                LabSliderRow(
                    label = "الإضاءات الساطعة (Highlights Gain)",
                    value = config.grading.highlightsGain,
                    range = 0.6f..1.5f,
                    valueText = String.format(Locale.US, "%.2f", config.grading.highlightsGain)
                ) { v -> viewModel.updateEnhancement { it.copy(grading = it.grading.copy(highlightsGain = v)) } }
            }
        }

        SectionCard(title = "Color Presets وملفات LUT (.cube)", icon = Icons.Default.ColorLens) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    lutPresets.forEach { preset ->
                        FilterChip(
                            selected = config.activeLutId == preset.id || (config.activeLutId == null && preset.id == "none"),
                            onClick = { viewModel.applyLutPreset(preset) },
                            label = { Text(preset.nameAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (config.activeLutId != null) {
                    LabSliderRow(
                        label = "قوة تطبيق LUT",
                        value = config.lutIntensity,
                        range = 0f..1f,
                        valueText = "${(config.lutIntensity * 100).toInt()}%"
                    ) { v -> viewModel.updateEnhancement { it.copy(lutIntensity = v) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { importCubeLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("استيراد .cube")
                    }
                }
                OutlinedTextField(
                    value = customLutName,
                    onValueChange = { customLutName = it },
                    label = { Text("اسم النمط لحفظه كـ LUT") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = { viewModel.saveCurrentAsCubeLut(customLutName) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("حفظ الإعدادات الحالية كملف .cube LUT")
                }
            }
        }

        if (sourceIsVideo) {
            SectionCard(title = "تثبيت الفيديو المهتز", icon = Icons.Default.Videocam) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabSliderRow(
                        label = "قوة التثبيت السلس",
                        value = config.stabilizationStrength,
                        range = 0.1f..1f,
                        valueText = "${(config.stabilizationStrength * 100).toInt()}%"
                    ) { v -> viewModel.updateEnhancement { it.copy(stabilizationStrength = v) } }

                    Button(
                        onClick = viewModel::analyzeStabilization,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تحليل اهتزاز الفيديو وتفعيل التثبيت")
                    }
                    stabilization?.let { st ->
                        Text(
                            text = "العينات: ${st.sampleCount} | متوسط الاهتزاز: ${String.format(Locale.US, "%.1f px", st.averageShakePx)} | تكبير أمان الحواف: ${String.format(Locale.US, "%.2fx", st.recommendedZoom)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            SectionCard(title = "Video Upscaling واستيفاء الإطارات", icon = Icons.Default.Speed) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("رفع الدقة التقديري:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        VideoUpscaleTarget.entries.forEach { target ->
                            FilterChip(
                                selected = config.upscaleTarget == target,
                                onClick = { viewModel.updateEnhancement { it.copy(upscaleTarget = target) } },
                                label = { Text(target.labelAr, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("استيفاء الإطارات (Frame Interpolation):", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FrameInterpolationTarget.entries.forEach { interp ->
                            FilterChip(
                                selected = config.frameInterpolation == interp,
                                onClick = { viewModel.updateEnhancement { it.copy(frameInterpolation = interp) } },
                                label = { Text(interp.labelAr, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "تنويه شفافية تقنية: التحسين ورفع الدقة (Upscaling) واستيفاء الإطارات تعتمد على حساب تفاصيل تقديرية وإطارات بينية لتعزيز السلاسة والوضوح، ولا تعني استعادة المعلومات الأصلية المفقودة أثناء الضغط أو التصوير.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LabSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit
) {
    val safeRange = SliderSafety.safeSliderRange(range.start, range.endInclusive)
    val safeValue = SliderSafety.safeSliderValue(value, safeRange)
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = safeValue,
            onValueChange = onValueChange,
            valueRange = safeRange
        )
    }
}
