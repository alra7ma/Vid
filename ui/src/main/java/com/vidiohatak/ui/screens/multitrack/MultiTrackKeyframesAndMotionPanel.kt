package com.vidiohatak.ui.screens.multitrack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionEnterExitStyle
import com.vidiohatak.domain.MotionGraphicCategory
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MotionGraphicTemplate
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTrackKeyframesAndMotionPanel(
    selectedClip: MultiTrackClip?,
    playheadMs: Long,
    motionLibrary: List<MotionGraphicTemplate>,
    onAddKeyframe: (KeyframeProperty, Float, EasingCurveType) -> Unit,
    onRemoveKeyframe: (String) -> Unit,
    onUpdateClip: ((MultiTrackClip) -> MultiTrackClip) -> Unit,
    onInsertTemplate: (MotionGraphicTemplate, String?) -> Unit
) {
    var activeProp by remember { mutableStateOf(KeyframeProperty.SCALE) }
    var activeEasing by remember { mutableStateOf(EasingCurveType.EASE_IN_OUT) }
    var kfValue by remember(activeProp) { mutableFloatStateOf(activeProp.defaultValue) }

    var activeCategory by remember { mutableStateOf(MotionGraphicCategory.INTROS) }
    var customMotionText by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Keyframe Animation + Easing Curves
        SectionCard(title = "تحريك النقاط المفتاحية (Keyframe Animation)", icon = Icons.Default.Timeline) {
            if (selectedClip == null) {
                Text(
                    "اختر مقطعاً من الخط الزمني لإضافة أو تعديل نقاط Keyframe للحجم والموضع والدوران والشفافية واللون والصوت والتقريب.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val localMs = (playheadMs - selectedClip.startTimeMs).coerceIn(0L, selectedClip.durationMs)
                Text(
                    "المقطع: ${selectedClip.title} | الموضع المحلي: ${Formatters.wrapLtr(Formatters.formatDuration(localMs))}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyframeProperty.entries.forEach { prop ->
                        FilterChip(
                            selected = activeProp == prop,
                            onClick = { activeProp = prop },
                            label = { Text(prop.labelAr) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${activeProp.labelAr}: ${Formatters.wrapLtr(String.format(java.util.Locale.US, "%.2f", kfValue))}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = SliderSafety.safeSliderValue(kfValue, activeProp.minValue..activeProp.maxValue),
                    onValueChange = { kfValue = it },
                    valueRange = SliderSafety.safeSliderRange(activeProp.minValue, activeProp.maxValue)
                )
                Text("منحنى التسارع (Easing Curve):", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EasingCurveType.entries.forEach { curve ->
                        FilterChip(
                            selected = activeEasing == curve,
                            onClick = { activeEasing = curve },
                            label = { Text(curve.labelAr) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onAddKeyframe(activeProp, kfValue, activeEasing) },
                    modifier = Modifier.fillMaxWidth().testTag("add_keyframe_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("إضافة نقطة Keyframe عند المؤشر")
                }

                if (selectedClip.keyframes.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("النقاط المسجلة (${selectedClip.keyframes.size}):", style = MaterialTheme.typography.labelMedium)
                    selectedClip.keyframes.forEach { kf ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${kf.property.labelAr} = ${Formatters.wrapLtr(String.format(java.util.Locale.US, "%.2f", kf.value))} @ ${Formatters.wrapLtr("${kf.localTimeMs}ms")} (${kf.easing.labelAr})",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onRemoveKeyframe(kf.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف نقطة")
                            }
                        }
                    }
                }

                // Enter/Exit Motion controls for selected clip
                Spacer(Modifier.height(10.dp))
                val mg = selectedClip.motionGraphic ?: MotionGraphicConfig()
                Text("حركة الدخول والخروج للمقطع:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MotionEnterExitStyle.entries.forEach { style ->
                        FilterChip(
                            selected = mg.enterStyle == style,
                            onClick = { onUpdateClip { it.copy(motionGraphic = mg.copy(enterStyle = style)) } },
                            label = { Text("دخول: ${style.labelAr}") }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MotionEnterExitStyle.entries.forEach { style ->
                        FilterChip(
                            selected = mg.exitStyle == style,
                            onClick = { onUpdateClip { it.copy(motionGraphic = mg.copy(exitStyle = style)) } },
                            label = { Text("خروج: ${style.labelAr}") }
                        )
                    }
                }
            }
        }

        // 2. 9-Category Motion Graphics Library
        SectionCard(title = "مكتبة Motion Graphics (9 فئات جاهزة)", icon = Icons.Default.Animation) {
            OutlinedTextField(
                value = customMotionText,
                onValueChange = { customMotionText = it },
                label = { Text("نص مخصص للقالب (اختياري)") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MotionGraphicCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = activeCategory == cat,
                        onClick = { activeCategory = cat },
                        label = { Text(cat.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val items = motionLibrary.filter { it.category == activeCategory }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { tpl ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.nameAr, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "دخول: ${tpl.enterStyle.labelAr} • المدة: ${Formatters.wrapLtr("${tpl.recommendedDurationMs / 1000.0}s")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = { onInsertTemplate(tpl, customMotionText) }) {
                                Text("إدراج")
                            }
                        }
                    }
                }
            }
        }
    }
}
