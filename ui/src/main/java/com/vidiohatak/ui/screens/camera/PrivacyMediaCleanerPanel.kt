package com.vidiohatak.ui.screens.camera

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FaceRetouchingOff
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CameraCapturedItem
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyCleanerPreviewState
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.ProCameraViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivacyMediaCleanerPanel(
    viewModel: ProCameraViewModel,
    state: PrivacyCleanerPreviewState,
    selectedRegionId: String?,
    detectedExifTags: List<String>,
    previewBitmap: Bitmap?,
    capturedItems: List<CameraCapturedItem>,
    onPlayExportedMedia: (String, String, Boolean) -> Unit
) {
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.loadMediaIntoPrivacyCleaner(uri)
    }

    var tapAddsRegion by remember { mutableStateOf(false) }
    val selectedRegion = state.regions.firstOrNull { it.id == selectedRegionId } ?: state.regions.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "منظف الخصوصية الذكي (EXIF + التمويه والتتبع)", icon = Icons.Default.PrivacyTip) {
            Text(
                "تتم كل عمليات فحص EXIF والكشف عن الوجوه واللوحات وأرقام الهواتف والتمويه محلياً على الجهاز دون تعديل الملف الأصلي أو رفع أي بيانات.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    modifier = Modifier.testTag("pick_privacy_media_button")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.mediaUri == null) "اختيار صورة أو فيديو" else "تغيير الملف")
                }

                capturedItems.firstOrNull()?.let { latest ->
                    FilledTonalButton(
                        onClick = {
                            viewModel.loadMediaIntoPrivacyCleaner(Uri.parse(latest.uriString), forceIsVideo = latest.isVideo)
                        }
                    ) {
                        Text("استخدام آخر لقطة (${latest.title.take(18)})")
                    }
                }
            }

            if (state.mediaUri != null) {
                Spacer(Modifier.height(10.dp))
                // Live Masked Preview BEFORE Export
                Text("المعاينة المباشرة قبل التصدير (اضغط أو عدّل بالمنزلقات)", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0A0F1A)),
                    contentAlignment = Alignment.Center
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "معاينة حماية الخصوصية قبل التصدير",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(selectedRegion?.id, tapAddsRegion) {
                                    detectTapGestures { offset ->
                                        val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                        val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                        if (tapAddsRegion || selectedRegion == null) {
                                            viewModel.addManualPrivacyRegion(PrivacyRegionType.CUSTOM, nx, ny)
                                            tapAddsRegion = false
                                        } else {
                                            viewModel.updateSelectedPrivacyRegion(centerX = nx, centerY = ny)
                                        }
                                    }
                                }
                        )
                    }
                }

                if (state.isVideo && state.durationMs > 0L) {
                    Spacer(Modifier.height(6.dp))
                    val tRange = SliderSafety.safeSliderRange(0f, state.durationMs.toFloat().coerceAtLeast(500f))
                    Text("موضع المعاينة في الفيديو: ${Formatters.wrapLtr(Formatters.formatDurationMs(state.previewTimestampMs))}")
                    Slider(
                        value = SliderSafety.safeSliderValue(state.previewTimestampMs.toFloat(), tRange),
                        onValueChange = { viewModel.seekPrivacyPreviewTime(it.toLong()) },
                        valueRange = tRange
                    )
                }

                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = viewModel::detectPrivacyRegionsOnCurrentFrame,
                        modifier = Modifier.testTag("detect_privacy_regions_button")
                    ) {
                        Icon(Icons.Default.FaceRetouchingOff, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("رصد تلقائي (وجوه/لوحات/هواتف)")
                    }
                    OutlinedButton(
                        onClick = { viewModel.addManualPrivacyRegion(PrivacyRegionType.CUSTOM) }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة منطقة مخصصة")
                    }
                    FilterChip(
                        selected = tapAddsRegion,
                        onClick = { tapAddsRegion = !tapAddsRegion },
                        label = { Text(if (tapAddsRegion) "اللمسة التالية تُضيف منطقة" else "اللمس يضبط المنطقة المحددة") }
                    )
                }

                if (state.isVideo && state.regions.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = viewModel::trackPrivacyRegionsAcrossVideo,
                        modifier = Modifier.testTag("track_privacy_video_button")
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تتبع المناطق عبر مشاهد الفيديو")
                    }
                }
            }
        }

        // EXIF Location & Metadata Cleaning Card (for Photos)
        if (state.mediaUri != null && !state.isVideo) {
            SectionCard(title = "إزالة الموقع وبيانات EXIF الحساسة", icon = Icons.Default.LocationOff) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("حذف GPS وكل بيانات EXIF غير الضرورية", fontWeight = FontWeight.Bold)
                    Switch(
                        checked = state.stripLocationAndMetadata,
                        onCheckedChange = viewModel::toggleStripExifMetadata
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (detectedExifTags.isEmpty()) {
                    Text(
                        "لم تُكتشف وسوم GPS أو طراز كاميرا حساسة في الصورة الأصلية (وسيتم التحقق مجدداً عند التصدير).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "الوسوم الحساسة المكتشفة (${detectedExifTags.size}): ${detectedExifTags.joinToString()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // Regions List & Selected Region Inspector
        if (state.regions.isNotEmpty()) {
            SectionCard(title = "المناطق المحمية (${state.regions.size})", icon = Icons.Default.VisibilityOff) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.regions.forEachIndexed { idx, reg ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = selectedRegion?.id == reg.id,
                                onClick = { viewModel.selectPrivacyRegion(reg.id) },
                                label = { Text("${idx + 1}. ${reg.regionType.labelAr} (${reg.trackPath.keyframes.size})") }
                            )
                            IconButton(onClick = { viewModel.removePrivacyRegion(reg.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف المنطقة")
                            }
                        }
                    }
                }

                selectedRegion?.let { sel ->
                    val kf = sel.trackPath.sampleAt(state.previewTimestampMs) ?: sel.trackPath.keyframes.firstOrNull()
                    Spacer(Modifier.height(8.dp))
                    Text("نمط الإخفاء للمنطقة المحددة:", fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrivacyBlurStyle.entries.forEach { style ->
                            FilterChip(
                                selected = sel.style == style,
                                onClick = { viewModel.updateSelectedPrivacyRegion(style = style) },
                                label = { Text(style.labelAr) }
                            )
                        }
                    }
                    Text("قوة التمويه: ${Formatters.wrapLtr("${(sel.strength * 100).roundToInt()}%")}")
                    Slider(
                        value = SliderSafety.safeSliderValue(sel.strength, 0.2f..1.0f),
                        onValueChange = { viewModel.updateSelectedPrivacyRegion(strength = it) },
                        valueRange = 0.2f..1.0f
                    )
                    if (kf != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("أفقي X: ${Formatters.wrapLtr("${(kf.centerX * 100).roundToInt()}%")}")
                                Slider(
                                    value = SliderSafety.safeSliderValue(kf.centerX, 0.05f..0.95f),
                                    onValueChange = { viewModel.updateSelectedPrivacyRegion(centerX = it) },
                                    valueRange = 0.05f..0.95f
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("رأسي Y: ${Formatters.wrapLtr("${(kf.centerY * 100).roundToInt()}%")}")
                                Slider(
                                    value = SliderSafety.safeSliderValue(kf.centerY, 0.05f..0.95f),
                                    onValueChange = { viewModel.updateSelectedPrivacyRegion(centerY = it) },
                                    valueRange = 0.05f..0.95f
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("العرض: ${Formatters.wrapLtr("${(kf.widthFrac * 100).roundToInt()}%")}")
                                Slider(
                                    value = SliderSafety.safeSliderValue(kf.widthFrac, 0.06f..0.85f),
                                    onValueChange = { viewModel.updateSelectedPrivacyRegion(widthFrac = it) },
                                    valueRange = 0.06f..0.85f
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("الارتفاع: ${Formatters.wrapLtr("${(kf.heightFrac * 100).roundToInt()}%")}")
                                Slider(
                                    value = SliderSafety.safeSliderValue(kf.heightFrac, 0.05f..0.85f),
                                    onValueChange = { viewModel.updateSelectedPrivacyRegion(heightFrac = it) },
                                    valueRange = 0.05f..0.85f
                                )
                            }
                        }
                    }
                }
            }
        }

        // Export Clean Media Action + Verification Result
        if (state.mediaUri != null) {
            SectionCard(title = "تصدير نسخة نظيفة وآمنة (دون تعديل الأصل)", icon = Icons.Default.Save) {
                Button(
                    onClick = viewModel::exportCleanedPrivacyMedia,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_privacy_clean_button")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.isVideo) "تصدير فيديو محمي الخصوصية MP4" else "تصدير صورة نظيفة بلا GPS/EXIF")
                }

                state.lastExifResult?.let { exifRes ->
                    Spacer(Modifier.height(10.dp))
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text("تم التنظيف والتحقق من الملف الجديد", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "الأبعاد: ${Formatters.wrapLtr(exifRes.sanitizedDimensions)} • إزالة GPS: ${if (exifRes.gpsRemoved) "تم التحقق" else "غير مفعّل"}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "الوسوم المزالة: ${if (exifRes.strippedTagNames.isEmpty()) "لا توجد وسوم حساسة إضافية" else exifRes.strippedTagNames.joinToString()}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                state.exportedOutputUri?.let { outUri ->
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            if (state.isVideo) {
                                onPlayExportedMedia(outUri, "فيديو منظّف الخصوصية", false)
                            } else {
                                viewModel.loadMediaIntoPrivacyCleaner(Uri.parse(outUri), forceIsVideo = false)
                            }
                        }
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isVideo) "تشغيل الفيديو النظيف" else "فتح الصورة النظيفة وفحص EXIF مجدداً")
                    }
                }
            }
        }
    }
}
