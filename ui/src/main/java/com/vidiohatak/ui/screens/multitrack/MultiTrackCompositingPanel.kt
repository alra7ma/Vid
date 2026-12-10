package com.vidiohatak.ui.screens.multitrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingLayoutPreset
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTrackCompositingPanel(
    layoutPreset: CompositingLayoutPreset,
    selectedClip: MultiTrackClip?,
    onApplyLayoutPreset: (CompositingLayoutPreset) -> Unit,
    onUpdateClip: ((MultiTrackClip) -> MultiTrackClip) -> Unit,
    onAddTextOrShape: (text: String, isSubtitle: Boolean, shapeKind: CompositingShapeKind) -> Unit
) {
    var quickText by remember { mutableStateOf("") }
    var quickShape by remember { mutableStateOf(CompositingShapeKind.PILL_BADGE) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Multi-layer Layout Presets (PiP, Split Screen, Multi-Window)
        SectionCard(title = "تخطيط الطبقات (PiP / Split Screen / Multi-Window)", icon = Icons.Default.PictureInPictureAlt) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompositingLayoutPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = layoutPreset == preset,
                        onClick = { onApplyLayoutPreset(preset) },
                        label = { Text(preset.labelAr) }
                    )
                }
            }
        }

        // 2. Quick Add Text, Subtitle, or Geometric Shape
        SectionCard(title = "إضافة نص أو ترجمة أو شكل هندسي", icon = Icons.Default.Add) {
            OutlinedTextField(
                value = quickText,
                onValueChange = { quickText = it },
                label = { Text("النص أو العنوان أو نص الترجمة") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompositingShapeKind.entries.forEach { shape ->
                    FilterChip(
                        selected = quickShape == shape,
                        onClick = { quickShape = shape },
                        label = { Text(shape.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onAddTextOrShape(quickText, false, quickShape) },
                    modifier = Modifier.testTag("add_compositing_text_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة إلى مسار النصوص")
                }
                FilledTonalButton(onClick = { onAddTextOrShape(quickText, true, CompositingShapeKind.NONE) }) {
                    Text("إضافة كترجمة")
                }
            }
        }

        // 3. Selected Layer Compositing (Position, Scale, Rotation, Opacity, Blend Modes, Masks, Feathering)
        SectionCard(title = "خصائص التركيب والقناع والـ Blend Mode", icon = Icons.Default.Layers) {
            if (selectedClip == null) {
                Text(
                    "اختر طبقة/مقطعاً من الخط الزمني لضبط الشفافية، القناع، Feathering، Blend Mode، أو الشكل الهندسي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val c = selectedClip.compositing
                Text("الطبقة: ${selectedClip.title}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))

                Text("الموضع X: ${Formatters.wrapLtr("${(c.posX * 100).roundToInt()}%")} | Y: ${Formatters.wrapLtr("${(c.posY * 100).roundToInt()}%")}", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = SliderSafety.safeSliderValue(c.posX, 0f..1f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(posX = v)) } },
                    valueRange = 0f..1f
                )
                Slider(
                    value = SliderSafety.safeSliderValue(c.posY, 0f..1f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(posY = v)) } },
                    valueRange = 0f..1f
                )

                Text("الحجم: ${Formatters.wrapLtr("${(c.scale * 100).roundToInt()}%")} | الدوران: ${Formatters.wrapLtr("${c.rotationDeg.roundToInt()}°")}", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = SliderSafety.safeSliderValue(c.scale, 0.1f..2.5f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(scale = v)) } },
                    valueRange = 0.1f..2.5f
                )
                Slider(
                    value = SliderSafety.safeSliderValue(c.rotationDeg, -180f..180f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(rotationDeg = v)) } },
                    valueRange = -180f..180f
                )

                Text("الشفافية: ${Formatters.wrapLtr("${(c.opacity * 100).roundToInt()}%")} | نعومة الحواف (Feathering): ${Formatters.wrapLtr("${(c.feathering * 100).roundToInt()}%")}", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = SliderSafety.safeSliderValue(c.opacity, 0f..1f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(opacity = v)) } },
                    valueRange = 0f..1f
                )
                Slider(
                    value = SliderSafety.safeSliderValue(c.feathering, 0f..1f),
                    onValueChange = { v -> onUpdateClip { it.copy(compositing = it.compositing.copy(feathering = v)) } },
                    valueRange = 0f..1f
                )

                Spacer(Modifier.height(6.dp))
                Text("Blend Mode:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompositingBlendMode.entries.forEach { mode ->
                        FilterChip(
                            selected = c.blendMode == mode,
                            onClick = { onUpdateClip { it.copy(compositing = it.compositing.copy(blendMode = mode)) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("القناع (Masking):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompositingMaskShape.entries.forEach { mask ->
                        FilterChip(
                            selected = c.maskShape == mask,
                            onClick = { onUpdateClip { it.copy(compositing = it.compositing.copy(maskShape = mask)) } },
                            label = { Text(mask.labelAr) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("الشكل الهندسي للطبقة:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompositingShapeKind.entries.forEach { shape ->
                        FilterChip(
                            selected = c.shapeKind == shape,
                            onClick = { onUpdateClip { it.copy(compositing = it.compositing.copy(shapeKind = shape)) } },
                            label = { Text(shape.labelAr) }
                        )
                    }
                }
            }
        }
    }
}
