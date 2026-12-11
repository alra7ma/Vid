package com.vidiohatak.ui.screens.camera

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CameraCapturedItem
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.MultiCameraLayoutMode
import com.vidiohatak.domain.MultiCameraProjectConfig
import com.vidiohatak.domain.MultiCameraSyncMethod
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.ScreenRecordAudioSource
import com.vidiohatak.domain.ScreenRecordResolution
import com.vidiohatak.domain.ScreenRecordStatus
import com.vidiohatak.domain.ScreenRecorderConfig
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.ProCameraViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScreenRecorderPanel(
    viewModel: ProCameraViewModel,
    config: ScreenRecorderConfig,
    supportedAudioSources: List<ScreenRecordAudioSource>,
    supportedFps: List<Int>,
    status: ScreenRecordStatus,
    elapsedMs: Long,
    hasAudioPermission: Boolean,
    capturedItems: List<CameraCapturedItem>,
    onRequestAudioPermission: () -> Unit,
    onSendToVideoEditor: (String) -> Unit,
    onSendToMultiTrack: (String) -> Unit,
    onPlayCaptured: (String, String, Boolean) -> Unit
) {
    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.startScreenRecordingWithResult(result.resultCode, result.data)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "مسجل الشاشة الرسمي (MediaProjection)", icon = Icons.Default.ScreenShare) {
            ElevatedCard(
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "يلتزم مسجل الشاشة بنظام أندرويد الرسمي: يظهر طلب موافقة صريح وإشعار مستمر، ويحترم حماية النوافذ المحمية (FLAG_SECURE) ومنع الالتقاط دون أي تجاوز.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text("دقة التسجيل", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenRecordResolution.entries.forEach { res ->
                    FilterChip(
                        selected = config.resolution == res,
                        onClick = {
                            if (status == ScreenRecordStatus.IDLE) {
                                viewModel.updateScreenConfig { it.copy(resolution = res) }
                            }
                        },
                        label = { Text(Formatters.wrapLtr(res.labelAr)) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("معدل الإطارات المدعوم (FPS)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                supportedFps.forEach { fps ->
                    FilterChip(
                        selected = config.fps == fps,
                        onClick = {
                            if (status == ScreenRecordStatus.IDLE) {
                                viewModel.updateScreenConfig { it.copy(fps = fps) }
                            }
                        },
                        label = { Text(Formatters.wrapLtr("$fps FPS")) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("مصدر الصوت", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                supportedAudioSources.forEach { src ->
                    FilterChip(
                        selected = config.audioSource == src,
                        onClick = {
                            if (status == ScreenRecordStatus.IDLE) {
                                viewModel.updateScreenConfig { it.copy(audioSource = src) }
                            }
                        },
                        label = { Text(src.labelAr) }
                    )
                }
            }

            if ((config.audioSource.requiresMic || config.audioSource.requiresAndroid10) && !hasAudioPermission) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onRequestAudioPermission, modifier = Modifier.fillMaxWidth()) {
                    Text("منح إذن الصوت/الميكروفون قبل بدء تسجيل الشاشة")
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("حفظ تلقائي في المشروعات عند الانتهاء")
                Switch(
                    checked = config.autoSaveToWorkspace,
                    onCheckedChange = { auto -> viewModel.updateScreenConfig { it.copy(autoSaveToWorkspace = auto) } }
                )
            }

            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(status.labelAr, fontWeight = FontWeight.Bold)
                        if (status != ScreenRecordStatus.IDLE) {
                            Text(
                                Formatters.wrapLtr(Formatters.formatDurationMs(elapsedMs)),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (status) {
                            ScreenRecordStatus.IDLE -> {
                                Button(
                                    onClick = {
                                        if ((config.audioSource.requiresMic || config.audioSource.requiresAndroid10) && !hasAudioPermission) {
                                            onRequestAudioPermission()
                                        } else {
                                            projectionLauncher.launch(viewModel.screenRecorderManager.createCaptureApprovalIntent())
                                        }
                                    },
                                    modifier = Modifier.testTag("start_screen_record_button")
                                ) {
                                    Icon(Icons.Default.RadioButtonChecked, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("بدء تسجيل الشاشة")
                                }
                            }
                            ScreenRecordStatus.RECORDING, ScreenRecordStatus.PAUSED -> {
                                FilledTonalButton(
                                    onClick = viewModel::togglePauseScreenRecording,
                                    modifier = Modifier.testTag("pause_screen_record_button")
                                ) {
                                    Icon(
                                        if (status == ScreenRecordStatus.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (status == ScreenRecordStatus.PAUSED) "استئناف" else "مؤقت")
                                }
                                Button(
                                    onClick = viewModel::stopAndSaveScreenRecording,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.testTag("stop_screen_record_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("إنهاء وحفظ")
                                }
                            }
                            ScreenRecordStatus.FINALIZING -> {
                                Text("جاري التجميع والحفظ...", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        val screenCaptures = capturedItems.filter { it.title.startsWith("شاشة:") || it.isVideo }
        CapturedMediaHandoffList(
            items = screenCaptures,
            onSendToVideoEditor = onSendToVideoEditor,
            onSendToMultiTrack = onSendToMultiTrack,
            onSendToPhotoStudio = {},
            onSendToMultiCam = { viewModel.addCapturedItemToMultiCam(it) },
            onPlayCaptured = onPlayCaptured
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiCameraStudioAndCompositingPanel(
    viewModel: ProCameraViewModel,
    showCompositingFocus: Boolean,
    config: MultiCameraProjectConfig,
    selectedAngleId: String?,
    previewBitmap: Bitmap?,
    previewTimeMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    lastExportedUri: String?,
    capturedVideos: List<CameraCapturedItem>,
    onOpenProjectInMultiTrack: (MultiTrackProjectState) -> Unit,
    onPlayExportedVideo: (String, String) -> Unit
) {
    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addMultiCameraVideos(uris)
    }

    val selectedAngle = config.angles.firstOrNull { it.id == selectedAngleId } ?: config.angles.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Preview Canvas
        SectionCard(
            title = if (showCompositingFocus) "معاينة التركيب والطبقات والعزل (Compositing)" else "معاينة الزوايا المتزامنة",
            icon = Icons.Default.Movie
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A0F1A)),
                contentAlignment = Alignment.Center
            ) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "معاينة تعدد الكاميرات",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        "استورد مقطعين أو أكثر لنفس الحدث لمعاينتها ومزامنتها هنا",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            if (config.angles.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val range = SliderSafety.safeSliderRange(0f, totalDurationMs.toFloat().coerceAtLeast(1000f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = viewModel::toggleMultiCamPlayback) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "تشغيل المعاينة")
                    }
                    Slider(
                        value = SliderSafety.safeSliderValue(previewTimeMs.toFloat(), range),
                        onValueChange = { viewModel.seekMultiCamPreview(it.toLong()) },
                        valueRange = range,
                        modifier = Modifier.weight(1f)
                    )
                    Text(Formatters.wrapLtr(Formatters.formatDurationMs(previewTimeMs)), style = MaterialTheme.typography.labelMedium)
                }

                // Switcher angle quick-cut bar
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    config.angles.forEach { angle ->
                        FilledTonalButton(
                            onClick = { viewModel.addSwitchCutAtCurrentTime(angle.id) }
                        ) {
                            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تبديل إلى ${angle.angleLabel}")
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.testTag("import_multicam_videos_button")
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("استيراد زوايا الكاميرات")
                }

                if (capturedVideos.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.addMultiCameraVideos(capturedVideos.map { Uri.parse(it.uriString) })
                        }
                    ) {
                        Text("+ إضافة تسجيلات الجلسة (${capturedVideos.size})")
                    }
                }
            }
        }

        // Layout Mode + Export Bar
        SectionCard(title = "نمط العرض والتوزيع (PiP / Split / Grid / Switcher)", icon = Icons.Default.Layers) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MultiCameraLayoutMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.layoutMode == mode,
                        onClick = { viewModel.setMultiCamLayoutMode(mode) },
                        label = { Text(mode.labelAr) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::exportMultiCameraVideo,
                    enabled = config.angles.isNotEmpty(),
                    modifier = Modifier.testTag("export_multicam_button")
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("تصدير فيديو متعدد الكاميرات MP4")
                }
                OutlinedButton(
                    onClick = { onOpenProjectInMultiTrack(viewModel.buildMultiTrackProjectFromMultiCam()) },
                    enabled = config.angles.isNotEmpty()
                ) {
                    Text("فتح في محرر 9 مسارات")
                }
                if (!lastExportedUri.isNullOrBlank()) {
                    FilledTonalButton(onClick = { onPlayExportedVideo(lastExportedUri, "مونتاج متعدد الكاميرات") }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("تشغيل التصدير")
                    }
                }
            }
        }

        // Sync Controls (Tab 4 focus, always accessible)
        if (!showCompositingFocus || config.angles.isNotEmpty()) {
            SectionCard(title = "مزامنة الكاميرات (صوت / توقيت / يدوي)", icon = Icons.Default.Sync) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MultiCameraSyncMethod.entries.forEach { method ->
                        FilterChip(
                            selected = config.syncMethod == method,
                            onClick = { viewModel.setMultiCamSyncMethod(method) },
                            label = { Text(method.labelAr) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    config.syncMethod.detailAr,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::runMultiCameraAutoSync,
                    enabled = config.angles.size >= 2,
                    modifier = Modifier.testTag("run_multicam_sync_button")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("تنفيذ المزامنة الآن")
                }

                if (config.angles.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        config.angles.sortedBy { it.layerOrder }.forEachIndexed { idx, angle ->
                            val isSelected = selectedAngle?.id == angle.id
                            ElevatedCard(
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${angle.angleLabel} (طبقة ${idx + 1}): ${angle.title}", fontWeight = FontWeight.Bold)
                                            val confText = angle.syncConfidence?.let { " • تطابق ${(it * 100).roundToInt()}%" }.orEmpty()
                                            Text(
                                                Formatters.wrapLtr("إزاحة: ${angle.syncOffsetMs} ms • مدة: ${Formatters.formatDurationMs(angle.durationMs)}$confText"),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        Row {
                                            IconButton(onClick = { viewModel.moveAngleLayerOrder(angle.id, moveUp = true) }) {
                                                Icon(Icons.Default.ArrowUpward, contentDescription = "رفع الطبقة")
                                            }
                                            IconButton(onClick = { viewModel.moveAngleLayerOrder(angle.id, moveUp = false) }) {
                                                Icon(Icons.Default.ArrowDownward, contentDescription = "خفض الطبقة")
                                            }
                                            IconButton(onClick = { viewModel.toggleAngleMute(angle.id) }) {
                                                Icon(
                                                    if (angle.isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                                    contentDescription = "كتم الصوت"
                                                )
                                            }
                                            IconButton(onClick = { viewModel.removeMultiCamAngle(angle.id) }) {
                                                Icon(Icons.Default.Delete, contentDescription = "حذف الزاوية")
                                            }
                                        }
                                    }

                                    // Manual offset fine-tuning (-15s..+15s)
                                    val offRange = SliderSafety.safeSliderRange(-15000f, 15000f)
                                    Slider(
                                        value = SliderSafety.safeSliderValue(angle.syncOffsetMs.toFloat(), offRange),
                                        onValueChange = { viewModel.adjustAngleSyncOffset(angle.id, it.toLong()) },
                                        valueRange = offRange
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { viewModel.selectMultiCamAngle(angle.id) }) {
                                            Text(if (isSelected) "طبقة محددة للتركيب" else "تحرير التركيب والكروما")
                                        }
                                        OutlinedButton(onClick = { viewModel.adjustAngleSyncOffset(angle.id, angle.syncOffsetMs - 250L) }) {
                                            Text(Formatters.wrapLtr("-250ms"))
                                        }
                                        OutlinedButton(onClick = { viewModel.adjustAngleSyncOffset(angle.id, angle.syncOffsetMs + 250L) }) {
                                            Text(Formatters.wrapLtr("+250ms"))
                                        }
                                        FilterChip(
                                            selected = config.primaryAudioAngleId == angle.id,
                                            onClick = { viewModel.setPrimaryAudioAngle(angle.id) },
                                            label = { Text("مصدر الصوت الرئيسي") }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (config.switchEvents.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("نقاط تبديل الكاميرات (${config.switchEvents.size})", fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        config.switchEvents.forEach { ev ->
                            val lbl = config.angles.firstOrNull { it.id == ev.activeAngleId }?.angleLabel ?: "كاميرا"
                            FilterChip(
                                selected = true,
                                onClick = { viewModel.removeSwitchCut(ev.id) },
                                label = { Text("${lbl} @ ${Formatters.wrapLtr(Formatters.formatDurationMs(ev.atTimelineMs))} (حذف)") }
                            )
                        }
                    }
                }
            }
        }

        // Layer Compositing, Masking, Alpha, Blend, Chroma Key Inspector
        if (selectedAngle != null && (showCompositingFocus || config.layoutMode == MultiCameraLayoutMode.CUSTOM_LAYERS || config.angles.isNotEmpty())) {
            val comp = selectedAngle.compositing
            SectionCard(title = "التركيب والأقنعة والكروما: ${selectedAngle.angleLabel}", icon = Icons.Default.AutoFixHigh) {
                Text("الشفافية (Alpha): ${Formatters.wrapLtr("${(comp.opacity * 100).roundToInt()}%")}")
                Slider(
                    value = SliderSafety.safeSliderValue(comp.opacity, 0f..1f),
                    onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(opacity = v) } },
                    valueRange = 0f..1f
                )

                Text("الحجم (Scale): ${Formatters.wrapLtr(String.format("%.2fx", comp.scale))}")
                Slider(
                    value = SliderSafety.safeSliderValue(comp.scale, 0.2f..2.0f),
                    onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(scale = v) } },
                    valueRange = 0.2f..2.0f
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("الموضع X: ${Formatters.wrapLtr("${(comp.posX * 100).roundToInt()}%")}")
                        Slider(
                            value = SliderSafety.safeSliderValue(comp.posX, 0.05f..0.95f),
                            onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(posX = v) } },
                            valueRange = 0.05f..0.95f
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("الموضع Y: ${Formatters.wrapLtr("${(comp.posY * 100).roundToInt()}%")}")
                        Slider(
                            value = SliderSafety.safeSliderValue(comp.posY, 0.05f..0.95f),
                            onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(posY = v) } },
                            valueRange = 0.05f..0.95f
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("القناع (Masking) ونعومة الحواف", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompositingMaskShape.entries.forEach { mask ->
                        FilterChip(
                            selected = comp.maskShape == mask,
                            onClick = { viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(maskShape = mask) } },
                            label = { Text(mask.labelAr) }
                        )
                    }
                }
                Text("نعومة القناع (Feathering): ${Formatters.wrapLtr("${(comp.feathering * 100).roundToInt()}%")}")
                Slider(
                    value = SliderSafety.safeSliderValue(comp.feathering, 0f..1f),
                    onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(feathering = v) } },
                    valueRange = 0f..1f
                )

                Spacer(Modifier.height(6.dp))
                Text("وضع المزج (Blend Modes)", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompositingBlendMode.entries.forEach { bm ->
                        FilterChip(
                            selected = comp.blendMode == bm,
                            onClick = { viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(blendMode = bm) } },
                            label = { Text(bm.labelAr) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("مفتاح الكروما (Chroma Key / عزل اللون)", fontWeight = FontWeight.Bold)
                    Switch(
                        checked = comp.chromaKeyEnabled,
                        onCheckedChange = { en ->
                            viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(chromaKeyEnabled = en) }
                        }
                    )
                }

                if (comp.chromaKeyEnabled) {
                    val keyPresets = listOf(
                        "أخضر" to 0xFF00B140L,
                        "أزرق" to 0xFF0047ABL,
                        "أخضر فاتح" to 0xFF00FF44L
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        keyPresets.forEach { (name, argb) ->
                            FilterChip(
                                selected = comp.chromaKeyColorArgb == argb,
                                onClick = {
                                    viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(chromaKeyColorArgb = argb) }
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb.toInt()))
                                            .border(1.dp, Color.White, CircleShape)
                                    )
                                },
                                label = { Text(name) }
                            )
                        }
                    }
                    Text("تشابه اللون (Similarity): ${Formatters.wrapLtr(String.format("%.2f", comp.chromaKeySimilarity))}")
                    Slider(
                        value = SliderSafety.safeSliderValue(comp.chromaKeySimilarity, 0.05f..0.75f),
                        onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(chromaKeySimilarity = v) } },
                        valueRange = 0.05f..0.75f
                    )
                    Text("تنعيم الحواف (Smoothness): ${Formatters.wrapLtr(String.format("%.2f", comp.chromaKeySmoothness))}")
                    Slider(
                        value = SliderSafety.safeSliderValue(comp.chromaKeySmoothness, 0.02f..0.4f),
                        onValueChange = { v -> viewModel.updateAngleCompositing(selectedAngle.id) { it.copy(chromaKeySmoothness = v) } },
                        valueRange = 0.02f..0.4f
                    )
                }
            }
        }
    }
}
