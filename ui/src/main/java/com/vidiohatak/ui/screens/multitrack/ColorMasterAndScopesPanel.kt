package com.vidiohatak.ui.screens.multitrack

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.HdrOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.ColorWheelAdjustment
import com.vidiohatak.domain.HdrDeviceStatus
import com.vidiohatak.domain.HdrProcessingMode
import com.vidiohatak.domain.VideoScopesSnapshot
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.videoeditor.ColorMasterMath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ScopeViewMode(val labelAr: String) {
    HISTOGRAM("Histogram"),
    WAVEFORM("Waveform Monitor"),
    RGB_PARADE("RGB Parade"),
    VECTORSCOPE("Vectorscope")
}

private enum class CurveChannelMode(val labelAr: String) {
    LUMA("الرئيسي (Luma)"),
    RED("أحمر (R)"),
    GREEN("أخضر (G)"),
    BLUE("أزرق (B)")
}

private val hueBandLabels = listOf("أحمر", "أصفر", "أخضر", "سماوي", "أزرق", "أرجواني")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorMasterAndScopesPanel(
    colorMaster: ColorMasterConfig,
    scopes: VideoScopesSnapshot,
    hdrStatus: HdrDeviceStatus,
    onUpdateColorMaster: ((ColorMasterConfig) -> ColorMasterConfig) -> Unit,
    onResetColorMaster: () -> Unit
) {
    var activeScope by remember { mutableIntStateOf(0) }
    var activeCurveChannel by remember { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Live Video Scopes
        SectionCard(title = "أجهزة القياس البصري (Video Scopes)", icon = Icons.Default.Analytics) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScopeViewMode.entries.forEachIndexed { idx, mode ->
                    FilterChip(
                        selected = activeScope == idx,
                        onClick = { activeScope = idx },
                        label = { Text(mode.labelAr) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            ScopeCanvas(
                mode = ScopeViewMode.entries[activeScope],
                scopes = scopes,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF070A10))
            )
        }

        // 2. HDR & Tone Mapping
        SectionCard(title = "دعم HDR والتحويل إلى SDR (Tone Mapping)", icon = Icons.Default.HdrOn) {
            Text(
                text = "المصدر: ${hdrStatus.sourceTransferLabel} • الشاشة: ${if (hdrStatus.displaySupportsHdr) "تدعم HDR" else "SDR"} • مشفّر الجهاز HEVC Main10: ${if (hdrStatus.deviceEncoderSupportsHdr10) "متاح" else "غير متاح"}",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HdrProcessingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = colorMaster.hdrMode == mode,
                        onClick = { onUpdateColorMaster { it.copy(hdrMode = mode) } },
                        label = { Text(mode.labelAr) }
                    )
                }
            }
        }

        // 3. Basic & Tonal Controls
        SectionCard(title = "التعريض والإضاءة وتوازن الأبيض والتشبع", icon = Icons.Default.Tune) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onResetColorMaster) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" إرجاع الافتراضي")
                }
            }
            ColorSliderRow("التعريض (Exposure EV)", colorMaster.exposureEv, -2f..2f) { v ->
                onUpdateColorMaster { it.copy(exposureEv = v) }
            }
            ColorSliderRow("الإبرازات (Highlights)", colorMaster.highlights, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(highlights = v) }
            }
            ColorSliderRow("الدرجات المتوسطة (Midtones)", colorMaster.midtones, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(midtones = v) }
            }
            ColorSliderRow("الظلال (Shadows)", colorMaster.shadows, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(shadows = v) }
            }
            ColorSliderRow("حرارة الأبيض (Temperature)", colorMaster.temperature, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(temperature = v) }
            }
            ColorSliderRow("الميل اللوني (Tint)", colorMaster.tint, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(tint = v) }
            }
            ColorSliderRow("الحيوية (Vibrance)", colorMaster.vibrance, -1f..1f) { v ->
                onUpdateColorMaster { it.copy(vibrance = v) }
            }
            ColorSliderRow("التشبع (Saturation)", colorMaster.saturation, 0f..2f) { v ->
                onUpdateColorMaster { it.copy(saturation = v) }
            }
        }

        // 4. 3-Way Color Wheels (Shadows / Midtones / Highlights)
        SectionCard(title = "عجلات الألوان الثلاثية (Color Wheels)", icon = Icons.Default.ColorLens) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                InteractiveColorWheel(
                    label = "الظلال",
                    wheel = colorMaster.shadowsWheel,
                    onChange = { w -> onUpdateColorMaster { it.copy(shadowsWheel = w) } }
                )
                InteractiveColorWheel(
                    label = "المتوسط",
                    wheel = colorMaster.midtonesWheel,
                    onChange = { w -> onUpdateColorMaster { it.copy(midtonesWheel = w) } }
                )
                InteractiveColorWheel(
                    label = "الإضاءة",
                    wheel = colorMaster.highlightsWheel,
                    onChange = { w -> onUpdateColorMaster { it.copy(highlightsWheel = w) } }
                )
            }
        }

        // 5. RGB Curves
        SectionCard(title = "منحنيات RGB (RGB Curves)", icon = Icons.Default.Tune) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CurveChannelMode.entries.forEachIndexed { idx, ch ->
                    FilterChip(
                        selected = activeCurveChannel == idx,
                        onClick = { activeCurveChannel = idx },
                        label = { Text(ch.labelAr) }
                    )
                }
            }
            val currentPoints = when (activeCurveChannel) {
                1 -> colorMaster.redCurve
                2 -> colorMaster.greenCurve
                3 -> colorMaster.blueCurve
                else -> colorMaster.lumaCurve
            }
            val curveColor = when (activeCurveChannel) {
                1 -> Color(0xFFFF5252)
                2 -> Color(0xFF4ADE80)
                3 -> Color(0xFF60A5FA)
                else -> Color.White
            }
            Spacer(Modifier.height(8.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0D111A))
            ) {
                val lut = ColorMasterMath.buildCurveLut256(currentPoints)
                drawLine(Color.Gray.copy(alpha = 0.35f), Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 2f)
                val path = Path()
                for (i in 0 until 256 step 4) {
                    val x = (i / 255f) * size.width
                    val y = (1f - lut[i]) * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, curveColor, style = Stroke(width = 4f))
            }
            Spacer(Modifier.height(6.dp))
            val pointLabels = listOf("أسود 0%", "ظلال 25%", "وسط 50%", "إضاءة 75%", "أبيض 100%")
            currentPoints.forEachIndexed { ptIdx, ptVal ->
                ColorSliderRow(pointLabels[ptIdx], ptVal, 0f..1f) { nextVal ->
                    val updated = currentPoints.toMutableList().apply { this[ptIdx] = nextVal }
                    onUpdateColorMaster {
                        when (activeCurveChannel) {
                            1 -> it.copy(redCurve = updated)
                            2 -> it.copy(greenCurve = updated)
                            3 -> it.copy(blueCurve = updated)
                            else -> it.copy(lumaCurve = updated)
                        }
                    }
                }
            }
        }

        // 6. Hue vs Saturation & Hue vs Hue
        SectionCard(title = "Hue vs Saturation & Hue vs Hue", icon = Icons.Default.ColorLens) {
            Text("Hue vs Saturation (تشبع كل درجة لونية):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            hueBandLabels.forEachIndexed { idx, name ->
                val v = colorMaster.hueVsSaturation.getOrElse(idx) { 0f }
                ColorSliderRow("تشبع $name", v, -1f..1f) { nv ->
                    val arr = colorMaster.hueVsSaturation.toMutableList()
                    while (arr.size < 6) arr.add(0f)
                    arr[idx] = nv
                    onUpdateColorMaster { it.copy(hueVsSaturation = arr) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Hue vs Hue (إزاحة درجة كل لون):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            hueBandLabels.forEachIndexed { idx, name ->
                val v = colorMaster.hueVsHue.getOrElse(idx) { 0f }
                ColorSliderRow("إزاحة $name", v, -1f..1f) { nv ->
                    val arr = colorMaster.hueVsHue.toMutableList()
                    while (arr.size < 6) arr.add(0f)
                    arr[idx] = nv
                    onUpdateColorMaster { it.copy(hueVsHue = arr) }
                }
            }
        }
    }
}

@Composable
private fun ScopeCanvas(
    mode: ScopeViewMode,
    scopes: VideoScopesSnapshot,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        when (mode) {
            ScopeViewMode.HISTOGRAM -> {
                val bins = scopes.lumaHistogram.size.coerceAtLeast(1)
                val bw = size.width / bins
                for (i in 0 until bins) {
                    val x = i * bw
                    val lh = scopes.lumaHistogram[i] * size.height * 0.9f
                    val rh = scopes.redHistogram[i] * size.height * 0.85f
                    val gh = scopes.greenHistogram[i] * size.height * 0.85f
                    val bh = scopes.blueHistogram[i] * size.height * 0.85f
                    drawRect(Color.White.copy(alpha = 0.22f), Offset(x, size.height - lh), Size(bw, lh))
                    drawRect(Color(0x88FF4D4D), Offset(x, size.height - rh), Size(bw, rh))
                    drawRect(Color(0x884ADE80), Offset(x, size.height - gh), Size(bw, gh))
                    drawRect(Color(0x8860A5FA), Offset(x, size.height - bh), Size(bw, bh))
                }
            }
            ScopeViewMode.WAVEFORM -> {
                val cols = scopes.waveformCols
                val rows = scopes.waveformRows
                val cw = size.width / cols
                val rh = size.height / rows
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val d = scopes.waveformDensity[r * cols + c]
                        if (d > 0.04f) {
                            drawRect(
                                Color(0xFF34D399).copy(alpha = (0.2f + d * 0.8f).coerceIn(0f, 1f)),
                                Offset(c * cw, r * rh),
                                Size(cw + 1f, rh + 1f)
                            )
                        }
                    }
                }
            }
            ScopeViewMode.RGB_PARADE -> {
                val cols = scopes.paradeCols
                val rows = scopes.paradeRows
                val segW = size.width / 3f
                val cw = segW / cols
                val rh = size.height / rows
                val arrays = listOf(scopes.paradeR to Color(0xFFFF5252), scopes.paradeG to Color(0xFF4ADE80), scopes.paradeB to Color(0xFF60A5FA))
                arrays.forEachIndexed { seg, (arr, col) ->
                    val baseX = seg * segW
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            val d = arr[r * cols + c]
                            if (d > 0.04f) {
                                drawRect(col.copy(alpha = (0.2f + d * 0.8f).coerceIn(0f, 1f)), Offset(baseX + c * cw, r * rh), Size(cw + 1f, rh + 1f))
                            }
                        }
                    }
                }
            }
            ScopeViewMode.VECTORSCOPE -> {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = minOf(size.width, size.height) * 0.44f
                drawCircle(Color.Gray.copy(alpha = 0.4f), radius, center, style = Stroke(width = 2f))
                drawLine(Color.Gray.copy(alpha = 0.25f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y))
                drawLine(Color.Gray.copy(alpha = 0.25f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius))
                val vSize = scopes.vectorSize
                val cellW = (radius * 2f) / vSize
                val cellH = (radius * 2f) / vSize
                for (y in 0 until vSize) {
                    for (x in 0 until vSize) {
                        val d = scopes.vectorscopeDensity[y * vSize + x]
                        if (d > 0.04f) {
                            val px = center.x - radius + x * cellW
                            val py = center.y - radius + y * cellH
                            drawRect(Color(0xFF22D3EE).copy(alpha = (0.25f + d * 0.75f).coerceIn(0f, 1f)), Offset(px, py), Size(cellW + 1f, cellH + 1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveColorWheel(
    label: String,
    wheel: ColorWheelAdjustment,
    onChange: (ColorWheelAdjustment) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(84.dp)
                .pointerInput(wheel) {
                    detectTapGestures { offset ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val r = minOf(cx, cy).coerceAtLeast(1f)
                        val dx = offset.x - cx
                        val dy = offset.y - cy
                        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat()
                        val str = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                        onChange(wheel.copy(hueAngleDeg = (angle + 360f) % 360f, strength = str))
                    }
                }
                .pointerInput(wheel) {
                    detectDragGestures { change, _ ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val r = minOf(cx, cy).coerceAtLeast(1f)
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat()
                        val str = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                        onChange(wheel.copy(hueAngleDeg = (angle + 360f) % 360f, strength = str))
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = minOf(size.width, size.height) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                    ),
                    radius = r,
                    center = center,
                    alpha = 0.72f
                )
                drawCircle(Color(0xAA0F172A), radius = r * 0.75f, center = center)
                val rad = Math.toRadians(wheel.hueAngleDeg.toDouble())
                val px = center.x + (cos(rad) * wheel.strength * r * 0.85f).toFloat()
                val py = center.y - (sin(rad) * wheel.strength * r * 0.85f).toFloat()
                drawCircle(Color.White, radius = 6f, center = Offset(px, py))
            }
        }
        Slider(
            value = SliderSafety.safeSliderValue(wheel.luminanceOffset, -0.35f..0.35f),
            onValueChange = { onChange(wheel.copy(luminanceOffset = it)) },
            valueRange = -0.35f..0.35f,
            modifier = Modifier.size(width = 92.dp, height = 28.dp)
        )
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(
                Formatters.wrapLtr(String.format(java.util.Locale.US, "%.2f", value)),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = SliderSafety.safeSliderValue(value, range),
            onValueChange = onChange,
            valueRange = SliderSafety.safeSliderRange(range.start, range.endInclusive)
        )
    }
}
