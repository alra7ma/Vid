package com.vidiohatak.ui.screens.visuallab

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
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.VisualLabCanvasTool
import com.vidiohatak.ui.viewmodel.VisualLabViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualLabTrackingAndPrivacyPanel(viewModel: VisualLabViewModel) {
    val seedBox by viewModel.seedBox.collectAsStateWithLifecycle()
    val trackPaths by viewModel.trackPaths.collectAsStateWithLifecycle()
    val selectedTrackId by viewModel.selectedTrackId.collectAsStateWithLifecycle()
    val privacyRegions by viewModel.privacyRegions.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val sourceIsVideo by viewModel.sourceIsVideo.collectAsStateWithLifecycle()

    var selectedTargetType by remember { mutableStateOf(MotionTrackTargetType.CUSTOM_REGION) }
    var trackLabel by remember { mutableStateOf("هدف التتبع") }
    var calloutText by remember { mutableStateOf("") }

    var selectedPrivacyType by remember { mutableStateOf(PrivacyRegionType.FACE) }
    var selectedPrivacyStyle by remember { mutableStateOf(PrivacyBlurStyle.PIXELATE) }
    var followMotion by remember { mutableStateOf(true) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Smart Motion Tracking — التتبع الذكي للأهداف", icon = Icons.Default.CenterFocusStrong) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "حدّد موضع المربع السماوي بالنقر على المعاينة بعد تفعيل «تحديد هدف التتبع»، واضبط أبعاده:",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { viewModel.setCanvasTool(VisualLabCanvasTool.TRACK_BOX) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تفعيل النقر لتحديد موقع المربع على المعاينة")
                }

                LabSliderRow("عرض منطقة التتبع", seedBox.widthFrac, 0.06f..0.75f, "${(seedBox.widthFrac * 100).toInt()}%") { w ->
                    viewModel.updateSeedBoxSize(w, seedBox.heightFrac)
                }
                LabSliderRow("ارتفاع منطقة التتبع", seedBox.heightFrac, 0.06f..0.75f, "${(seedBox.heightFrac * 100).toInt()}%") { h ->
                    viewModel.updateSeedBoxSize(seedBox.widthFrac, h)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MotionTrackTargetType.entries.forEach { tType ->
                        FilterChip(
                            selected = selectedTargetType == tType,
                            onClick = { selectedTargetType = tType },
                            label = { Text(tType.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                OutlinedTextField(
                    value = trackLabel,
                    onValueChange = { trackLabel = it },
                    label = { Text("اسم المسار") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = calloutText,
                    onValueChange = { calloutText = it },
                    label = { Text("نص/شارة مرفقة بالمسار (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.runSmartMotionTracking(trackLabel, selectedTargetType, calloutText) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("بدء التتبع التلقائي عبر الإطارات")
                }

                val activeTrack = trackPaths.firstOrNull { it.id == selectedTrackId } ?: trackPaths.lastOrNull()
                if (activeTrack != null) {
                    Surface(
                        tonalElevation = 1.dp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "المسار: ${activeTrack.label} (${activeTrack.keyframes.size} نقطة) — تعديل المسار يدوياً عند فقدانه:",
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodySmall
                            )
                            activeTrack.keyframes.take(8).forEach { kf ->
                                val lowConf = kf.confidence < 0.62f
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${Formatters.wrapLtr(Formatters.formatDuration(kf.timeMs))} • ثقة ${(kf.confidence * 100).toInt()}%" +
                                            when {
                                                kf.isManualOverride -> " (مصحح يدوياً)"
                                                lowConf -> " (منخفضة - يُنصح بالتعديل)"
                                                else -> ""
                                            },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (lowConf) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            viewModel.seekPreviewFrame(kf.timeMs)
                                            viewModel.correctTrackKeyframeManually(activeTrack.id, kf.timeMs)
                                        }
                                    ) {
                                        Text("تثبيت بالمربع", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SectionCard(title = "الخصوصية البصرية (الوجوه واللوحات والهواتف)", icon = Icons.Default.PrivacyTip) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PrivacyRegionType.entries.forEach { pt ->
                        FilterChip(
                            selected = selectedPrivacyType == pt,
                            onClick = { selectedPrivacyType = pt },
                            label = { Text(pt.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PrivacyBlurStyle.entries.forEach { st ->
                        FilterChip(
                            selected = selectedPrivacyStyle == st,
                            onClick = { selectedPrivacyStyle = st },
                            label = { Text(st.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (sourceIsVideo) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("تتبع المنطقة المتحركة خلال الفيديو", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = followMotion, onCheckedChange = { followMotion = it })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { viewModel.detectAndAddPrivacyRegions(selectedPrivacyStyle, followMotion) },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("اكتشاف الوجوه/اللوحات")
                    }
                    Button(
                        onClick = { viewModel.addManualPrivacyRegion(selectedPrivacyType, selectedPrivacyStyle, followMotion) },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تمويه المربع الحالي")
                    }
                }

                privacyRegions.forEach { reg ->
                    Surface(
                        tonalElevation = 1.dp,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${reg.regionType.labelAr} (${reg.style.labelAr})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (reg.followMotion) "تتبع حركي (${reg.trackPath.keyframes.size} نقطة)" else "موضع ثابت",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            IconButton(onClick = { viewModel.removePrivacyRegion(reg.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف منطقة الخصوصية")
                            }
                        }
                    }
                }
            }
        }
    }
}
