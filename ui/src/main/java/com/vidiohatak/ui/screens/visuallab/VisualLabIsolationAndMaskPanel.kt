package com.vidiohatak.ui.screens.visuallab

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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.domain.IsolationBackgroundMode
import com.vidiohatak.domain.VisualIsolationMode
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.VisualLabCanvasTool
import com.vidiohatak.ui.viewmodel.VisualLabViewModel
import androidx.compose.runtime.getValue

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualLabIsolationAndMaskPanel(viewModel: VisualLabViewModel) {
    val iso by viewModel.isolationConfig.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedVisionModels.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val pickBgImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setIsolationBackgroundImage(uri)
    }
    val importOnnxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importVisionModel(uri)
    }

    val keyColors = listOf(
        0xFF00D040L to "أخضر",
        0xFF0055FFL to "أزرق",
        0xFF00C2B8L to "فيروزي",
        0xFFE53935L to "أحمر"
    )
    val bgColors = listOf(
        0xFF0C1B2EL,
        0xFF102A43L,
        0xFFFFFFFFL,
        0xFF00C2FFL,
        0xFF1B4332L,
        0xFF4A154BL
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "AI Visual Isolation — عزل الخلفية والعناصر", icon = Icons.Default.Layers) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VisualIsolationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = iso.mode == mode,
                            onClick = { viewModel.updateIsolation { it.copy(mode = mode) } },
                            label = { Text(mode.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                AssistChip(
                    onClick = {},
                    label = { Text("${iso.mode.tier.labelAr}: ${iso.mode.tier.badgeHintAr}", style = MaterialTheme.typography.labelSmall) }
                )

                if (iso.mode == VisualIsolationMode.CHROMA_KEY_GREEN || iso.mode == VisualIsolationMode.CHROMA_KEY_CUSTOM) {
                    Text("لون الكروما المستهدف:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        keyColors.forEach { (argb, label) ->
                            FilterChip(
                                selected = iso.keyColorArgb == argb,
                                onClick = { viewModel.updateIsolation { it.copy(keyColorArgb = argb) } },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.setCanvasTool(VisualLabCanvasTool.EYEDROPPER_KEY) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("التقاط لون الكروما مباشرة بالنقر على المعاينة")
                    }
                    LabSliderRow("حساسية التقاط اللون", iso.keySimilarity, 0.05f..0.75f, "${(iso.keySimilarity * 100).toInt()}%") { v ->
                        viewModel.updateIsolation { it.copy(keySimilarity = v) }
                    }
                    LabSliderRow("نعومة انتقال الحواف", iso.keySmoothness, 0.02f..0.45f, "${(iso.keySmoothness * 100).toInt()}%") { v ->
                        viewModel.updateIsolation { it.copy(keySmoothness = v) }
                    }
                    LabSliderRow("إزالة الانعكاس اللوني (Spill)", iso.spillSuppression, 0f..1f, "${(iso.spillSuppression * 100).toInt()}%") { v ->
                        viewModel.updateIsolation { it.copy(spillSuppression = v) }
                    }
                }

                LabSliderRow("تنعيم الحواف (Edge Feather)", iso.edgeFeather, 0f..1f, "${(iso.edgeFeather * 100).toInt()}%") { v ->
                    viewModel.updateIsolation { it.copy(edgeFeather = v) }
                }
                LabSliderRow("تضييق/توسيع الحواف (Choke)", iso.edgeChoke, -0.35f..0.35f, String.format(java.util.Locale.US, "%+.2f", iso.edgeChoke)) { v ->
                    viewModel.updateIsolation { it.copy(edgeChoke = v) }
                }
                LabSliderRow("شفافية العنصر المعزول", iso.foregroundOpacity, 0.1f..1f, "${(iso.foregroundOpacity * 100).toInt()}%") { v ->
                    viewModel.updateIsolation { it.copy(foregroundOpacity = v) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("عكس القناع (Invert Mask)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = iso.invertMask,
                        onCheckedChange = { inv -> viewModel.updateIsolation { it.copy(invertMask = inv) } }
                    )
                }
            }
        }

        SectionCard(title = "الخلفية البديلة والتمويه", icon = Icons.Default.Image) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    IsolationBackgroundMode.entries.forEach { bgMode ->
                        FilterChip(
                            selected = iso.backgroundMode == bgMode,
                            onClick = { viewModel.updateIsolation { it.copy(backgroundMode = bgMode) } },
                            label = { Text(bgMode.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (iso.backgroundMode == IsolationBackgroundMode.SOLID_COLOR) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        bgColors.forEach { argb ->
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (iso.backgroundColorArgb == argb) 3.dp else 1.dp,
                                        color = if (iso.backgroundColorArgb == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                        shape = CircleShape
                                    )
                                    .clickable { viewModel.updateIsolation { it.copy(backgroundColorArgb = argb) } }
                            )
                        }
                    }
                } else if (iso.backgroundMode == IsolationBackgroundMode.BLUR_BACKGROUND) {
                    LabSliderRow("قوة تمويه الخلفية", iso.backgroundBlurStrength, 0.1f..1f, "${(iso.backgroundBlurStrength * 100).toInt()}%") { v ->
                        viewModel.updateIsolation { it.copy(backgroundBlurStrength = v) }
                    }
                } else if (iso.backgroundMode == IsolationBackgroundMode.CUSTOM_IMAGE) {
                    FilledTonalButton(
                        onClick = { pickBgImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("اختيار صورة خلفية بديلة")
                    }
                }
            }
        }

        SectionCard(title = "تعديل القناع يدوياً (Manual Masking)", icon = Icons.Default.Brush) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "اختر «فرشاة القناع (+ إبقاء)» أو «(- مسح)» من شريط الأدوات أسفل المعاينة، ثم انقر على المناطق التي تريد إضافتها أو إزالتها. اللمسات الحالية: ${iso.manualStrokes.size}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { viewModel.setCanvasTool(VisualLabCanvasTool.MASK_KEEP) },
                        modifier = Modifier.weight(1f)
                    ) { Text("+ إبقاء") }
                    FilledTonalButton(
                        onClick = { viewModel.setCanvasTool(VisualLabCanvasTool.MASK_ERASE) },
                        modifier = Modifier.weight(1f)
                    ) { Text("- مسح") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = viewModel::undoLastMaskStroke,
                        enabled = iso.manualStrokes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تراجع")
                    }
                    OutlinedButton(
                        onClick = viewModel::clearManualMaskStrokes,
                        enabled = iso.manualStrokes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("مسح القناع")
                    }
                }
            }
        }

        SectionCard(title = "نماذج ONNX الاختيارية للعزل العصبي (محلياً)", icon = Icons.Default.Memory) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "تنزيل النماذج اختياري ويتم بمبادرتك فقط. بعد التثبيت تعمل المعالجة على جهازك دون إنترنت.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                viewModel.visionCatalog.forEach { spec ->
                    val installed = installedModels.firstOrNull { it.spec.id == spec.id && it.isValidOnnx }
                    Surface(
                        tonalElevation = 1.dp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spec.nameAr, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text("${spec.sizeMb} MB — ${spec.descriptionAr}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (installed != null) {
                                Button(onClick = viewModel::runOnnxSegmentationOnCurrentFrame, enabled = !isBusy) {
                                    Text("تشغيل")
                                }
                            } else {
                                FilledTonalButton(onClick = { viewModel.downloadVisionModel(spec) }, enabled = !isBusy) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تنزيل")
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { importOnnxLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("استيراد ملف نموذج .onnx من الجهاز")
                }
            }
        }
    }
}
