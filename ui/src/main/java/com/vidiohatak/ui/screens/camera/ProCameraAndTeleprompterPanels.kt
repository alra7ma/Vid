package com.vidiohatak.ui.screens.camera

import android.view.MotionEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CameraCaptureMode
import com.vidiohatak.domain.CameraCapturedItem
import com.vidiohatak.domain.CameraHardwareCapabilities
import com.vidiohatak.domain.CameraLensOption
import com.vidiohatak.domain.ProCameraSettings
import com.vidiohatak.domain.TeleprompterAlignment
import com.vidiohatak.domain.TeleprompterConfig
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.ProCameraViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProCameraPanel(
    viewModel: ProCameraViewModel,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    hasCameraHardware: Boolean,
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    capabilities: CameraHardwareCapabilities,
    settings: ProCameraSettings,
    isRecording: Boolean,
    isPaused: Boolean,
    elapsedMs: Long,
    countdownSec: Int,
    capturedItems: List<CameraCapturedItem>,
    onRequestCameraPermissions: () -> Unit,
    onSendToVideoEditor: (String) -> Unit,
    onSendToMultiTrack: (String) -> Unit,
    onSendToPhotoStudio: (String) -> Unit,
    onPlayCaptured: (String, String, Boolean) -> Unit
) {
    LaunchedEffect(hasCameraPermission, hasCameraHardware, settings.lens) {
        if (hasCameraHardware && hasCameraPermission) {
            viewModel.bindCameraPreview(lifecycleOwner, previewView)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hasCameraHardware) {
            SectionCard(title = "الكاميرا الاحترافية", icon = Icons.Default.CameraAlt) {
                Text(
                    "لا تتوفر كاميرا مادية متصلة على هذا الجهاز. يمكنك استخدام مسجل الشاشة أو استوديو تعدد الكاميرات أو منظف الخصوصية.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            return
        }

        if (!hasCameraPermission) {
            SectionCard(title = "إذن الكاميرا والميكروفون", icon = Icons.Default.CameraAlt) {
                Text(
                    "للتصوير الفعلي من داخل التطبيق (فيديو وصور وتحكم يدوي)، يلزم منح إذن الكاميرا. إذن الميكروفون مطلوب فقط عند تسجيل صوت مع الفيديو.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onRequestCameraPermissions,
                    modifier = Modifier.testTag("grant_camera_permission_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("منح صلاحية الكاميرا")
                }
            }
            return
        }

        // Live Camera Viewfinder
        SectionCard(title = "المعاينة المباشرة (${settings.lens.labelAr})", icon = Icons.Default.Videocam) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("camera_preview_surface"),
                    update = { view ->
                        view.setOnTouchListener { v, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                viewModel.tapToFocus(view, event.x, event.y)
                                v.performClick()
                            }
                            true
                        }
                    }
                )

                // Top status strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = Formatters.wrapLtr("${settings.resolution.widthPx}×${settings.resolution.heightPx} • ${settings.fpsRange.label}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (isRecording) {
                        Surface(
                            color = if (isPaused) Color(0xFFB45309) else Color(0xFFDC2626),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = (if (isPaused) "مؤقت " else "REC ") + Formatters.wrapLtr(Formatters.formatDurationMs(elapsedMs)),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (countdownSec > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = Formatters.wrapLtr(countdownSec.toString()),
                                style = MaterialTheme.typography.displayLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            FilledTonalButton(onClick = viewModel::cancelCountdown) {
                                Text("إلغاء المؤقت")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Primary Capture & Lens Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (capabilities.hasFrontCamera && capabilities.hasBackCamera) {
                    FilledTonalButton(
                        onClick = {
                            val nextLens = if (settings.lens == CameraLensOption.BACK) CameraLensOption.FRONT else CameraLensOption.BACK
                            viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                it.copy(lens = nextLens)
                            }
                        },
                        enabled = !isRecording,
                        modifier = Modifier.testTag("switch_camera_lens_button")
                    ) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "تبديل الكاميرا")
                        Spacer(Modifier.width(4.dp))
                        Text(if (settings.lens == CameraLensOption.BACK) "أمامية" else "خلفية")
                    }
                }

                Button(
                    onClick = { viewModel.triggerCapture(fromTeleprompter = false) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ),
                    shape = CircleShape,
                    modifier = Modifier.testTag("camera_shutter_button")
                ) {
                    Icon(
                        imageVector = when {
                            isRecording -> Icons.Default.Stop
                            settings.captureMode == CameraCaptureMode.PHOTO -> Icons.Default.PhotoCamera
                            else -> Icons.Default.Videocam
                        },
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isRecording -> "إيقاف وحفظ"
                            settings.captureMode == CameraCaptureMode.PHOTO -> "التقاط صورة"
                            else -> "بدء التسجيل"
                        }
                    )
                }

                if (isRecording) {
                    FilledTonalButton(
                        onClick = { viewModel.togglePauseCameraRecording(syncTeleprompter = false) },
                        modifier = Modifier.testTag("camera_pause_resume_button")
                    ) {
                        Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isPaused) "استئناف" else "إيقاف مؤقت")
                    }
                } else if (capabilities.hasFlashUnit) {
                    IconButton(
                        onClick = {
                            viewModel.updateRuntimeCameraControls(torchEnabled = !settings.torchEnabled)
                        },
                        modifier = Modifier.testTag("camera_torch_button")
                    ) {
                        Icon(
                            if (settings.torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "إضاءة الفلاش"
                        )
                    }
                }
            }
        }

        // Hardware-only Settings Panel
        SectionCard(title = "إعدادات الجهاز الفعلية المدعومة", icon = Icons.Default.Tune) {
            Text(
                capabilities.inspectionSummaryAr.ifBlank { "يتم عرض الإعدادات المتوافقة مع مستشعر هذا الجهاز فقط." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            // Mode & Timer & Audio
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CameraCaptureMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.captureMode == mode,
                        onClick = {
                            if (!isRecording) {
                                viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                    it.copy(captureMode = mode)
                                }
                            }
                        },
                        label = { Text(mode.labelAr) }
                    )
                }
                listOf(0, 3, 5, 10).forEach { sec ->
                    FilterChip(
                        selected = settings.timerSeconds == sec,
                        onClick = {
                            viewModel.updateBindingCameraSetting(null, null) { it.copy(timerSeconds = sec) }
                        },
                        leadingIcon = if (sec > 0) {
                            { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(if (sec == 0) "بدون مؤقت" else Formatters.wrapLtr("${sec}s")) }
                    )
                }
                if (settings.captureMode == CameraCaptureMode.VIDEO) {
                    FilterChip(
                        selected = settings.recordAudio && hasAudioPermission,
                        onClick = {
                            if (!hasAudioPermission) {
                                onRequestCameraPermissions()
                            } else {
                                viewModel.updateBindingCameraSetting(null, null) {
                                    it.copy(recordAudio = !it.recordAudio)
                                }
                            }
                        },
                        leadingIcon = {
                            Icon(
                                if (settings.recordAudio && hasAudioPermission) Icons.Default.Mic else Icons.Default.MicOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(if (settings.recordAudio && hasAudioPermission) "مع الصوت" else "صامت") }
                    )
                }
            }

            // Supported Resolutions
            if (capabilities.supportedResolutions.size > 1 || capabilities.supportedResolutions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("الدقة المتاحة فعلياً", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    capabilities.supportedResolutions.forEach { preset ->
                        FilterChip(
                            selected = settings.resolution == preset,
                            onClick = {
                                if (!isRecording) {
                                    viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                        it.copy(resolution = preset)
                                    }
                                }
                            },
                            label = { Text(Formatters.wrapLtr(preset.labelAr)) }
                        )
                    }
                }
            }

            // Supported FPS Ranges
            if (capabilities.supportedFpsRanges.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("معدل الإطارات المدعوم (FPS)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    capabilities.supportedFpsRanges.forEach { fps ->
                        FilterChip(
                            selected = settings.fpsRange == fps,
                            onClick = {
                                if (!isRecording) {
                                    viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                        it.copy(fpsRange = fps)
                                    }
                                }
                            },
                            label = { Text(Formatters.wrapLtr(fps.label)) }
                        )
                    }
                }
            }

            // Supported Stabilization (ONLY when hardware reports EIS or OIS)
            if (capabilities.supportedStabilizations.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text("تثبيت الصورة المدعوم بالجهاز", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    capabilities.supportedStabilizations.forEach { stab ->
                        FilterChip(
                            selected = settings.stabilization == stab,
                            onClick = {
                                if (!isRecording) {
                                    viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                        it.copy(stabilization = stab)
                                    }
                                }
                            },
                            label = { Text(stab.labelAr) }
                        )
                    }
                }
            }

            // Supported AWB
            if (capabilities.supportedAwbModes.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text("توازن اللون الأبيض (AWB)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    capabilities.supportedAwbModes.forEach { awb ->
                        FilterChip(
                            selected = settings.awb == awb,
                            onClick = {
                                if (!isRecording) {
                                    viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                        it.copy(awb = awb)
                                    }
                                }
                            },
                            label = { Text(awb.labelAr) }
                        )
                    }
                }
            }

            // Supported Focus Modes
            if (capabilities.supportedFocusModes.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text("وضع التركيز (Focus)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    capabilities.supportedFocusModes.forEach { focus ->
                        FilterChip(
                            selected = settings.focus == focus,
                            onClick = {
                                if (!isRecording) {
                                    viewModel.updateBindingCameraSetting(lifecycleOwner, previewView) {
                                        it.copy(focus = focus)
                                    }
                                }
                            },
                            leadingIcon = { Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(focus.labelAr) }
                        )
                    }
                }
            }

            // Hardware Zoom (only if max > min)
            if (capabilities.maxZoomRatio > capabilities.minZoomRatio + 0.05f) {
                Spacer(Modifier.height(8.dp))
                val zRange = SliderSafety.safeSliderRange(capabilities.minZoomRatio, capabilities.maxZoomRatio)
                Text("التقريب البصري/الرقمي: ${Formatters.wrapLtr(String.format("%.1fx", settings.zoomRatio))}")
                Slider(
                    value = SliderSafety.safeSliderValue(settings.zoomRatio, zRange),
                    onValueChange = { viewModel.updateRuntimeCameraControls(zoomRatio = it) },
                    valueRange = zRange
                )
            }

            // Hardware Exposure Compensation (only if supported)
            if (capabilities.maxExposureIndex > capabilities.minExposureIndex) {
                Spacer(Modifier.height(6.dp))
                val eRange = SliderSafety.safeSliderRange(
                    capabilities.minExposureIndex.toFloat(),
                    capabilities.maxExposureIndex.toFloat()
                )
                val evText = String.format("%+.1f EV", settings.exposureIndex * capabilities.exposureStepEv)
                Text("تعويض التعريض الضوئي: ${Formatters.wrapLtr(evText)}")
                Slider(
                    value = SliderSafety.safeSliderValue(settings.exposureIndex.toFloat(), eRange),
                    onValueChange = { viewModel.updateRuntimeCameraControls(exposureIndex = it.roundToInt()) },
                    valueRange = eRange
                )
            }
        }

        CapturedMediaHandoffList(
            items = capturedItems,
            onSendToVideoEditor = onSendToVideoEditor,
            onSendToMultiTrack = onSendToMultiTrack,
            onSendToPhotoStudio = onSendToPhotoStudio,
            onSendToMultiCam = { viewModel.addCapturedItemToMultiCam(it) },
            onPlayCaptured = onPlayCaptured
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeleprompterPanel(
    viewModel: ProCameraViewModel,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    hasCameraHardware: Boolean,
    hasCameraPermission: Boolean,
    config: TeleprompterConfig,
    isScrolling: Boolean,
    isRecording: Boolean,
    isPaused: Boolean,
    elapsedMs: Long,
    countdownSec: Int,
    savedScripts: List<String>,
    onRequestCameraPermissions: () -> Unit
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(hasCameraPermission, hasCameraHardware) {
        if (hasCameraHardware && hasCameraPermission) {
            viewModel.bindCameraPreview(lifecycleOwner, previewView)
        }
    }

    LaunchedEffect(isScrolling, config.scrollSpeedPxPerSec) {
        if (!isScrolling) return@LaunchedEffect
        var lastNanos = 0L
        var carryPx = 0f
        while (isScrolling) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dtSec = ((frameNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                lastNanos = frameNanos
                carryPx += config.scrollSpeedPxPerSec * dtSec
                val step = carryPx.toInt()
                if (step >= 1) {
                    carryPx -= step
                    val next = (scrollState.value + step).coerceAtMost(scrollState.maxValue)
                    scrollState.dispatchRawDelta( (next - scrollState.value).toFloat() )
                    if (next >= scrollState.maxValue) {
                        viewModel.setTeleprompterScrolling(false)
                    }
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "الملقن المتكامل فوق التصوير (Teleprompter)", icon = Icons.Default.Videocam) {
            if (!hasCameraPermission && hasCameraHardware) {
                Button(onClick = onRequestCameraPermissions, modifier = Modifier.fillMaxWidth()) {
                    Text("منح صلاحية الكاميرا للتسجيل مع الملقن")
                }
                Spacer(Modifier.height(8.dp))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(330.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black)
            ) {
                if (hasCameraHardware && hasCameraPermission) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Translucent Teleprompter Overlay HUD
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = config.panelOpacity.coerceIn(0.2f, 0.92f)))
                        .padding(horizontal = 16.dp, vertical = 20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .graphicsLayer {
                                scaleX = if (config.mirrorText) -1f else 1f
                            }
                    ) {
                        Spacer(Modifier.height(40.dp))
                        Text(
                            text = config.scriptText.ifBlank { "أدخل نص السكربت بالأسفل لقراءته أثناء التسجيل..." },
                            fontSize = config.fontSizeSp.sp,
                            lineHeight = (config.fontSizeSp * 1.45f).sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            textAlign = when (config.alignment) {
                                TeleprompterAlignment.RIGHT -> TextAlign.Right
                                TeleprompterAlignment.CENTER -> TextAlign.Center
                                TeleprompterAlignment.LEFT -> TextAlign.Left
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(140.dp))
                    }

                    if (isRecording) {
                        Surface(
                            color = if (isPaused) Color(0xFFB45309) else Color(0xFFDC2626),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.align(Alignment.TopEnd)
                        ) {
                            Text(
                                text = (if (isPaused) "مؤقت " else "REC ") + Formatters.wrapLtr(Formatters.formatDurationMs(elapsedMs)),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (countdownSec > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = Formatters.wrapLtr(countdownSec.toString()),
                            style = MaterialTheme.typography.displayLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Teleprompter Live Controls
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasCameraHardware && hasCameraPermission) {
                    Button(
                        onClick = { viewModel.triggerCapture(fromTeleprompter = true) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("teleprompter_record_button")
                    ) {
                        Icon(if (isRecording) Icons.Default.Stop else Icons.Default.Videocam, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isRecording) "إيقاف وحفظ" else "تسجيل فيديو مع القراءة")
                    }
                    if (isRecording) {
                        FilledTonalButton(
                            onClick = { viewModel.togglePauseCameraRecording(syncTeleprompter = true) }
                        ) {
                            Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPaused) "استئناف التسجيل والنص" else "إيقاف مؤقت متزامن")
                        }
                    }
                }

                FilledTonalButton(
                    onClick = { viewModel.setTeleprompterScrolling(!isScrolling) },
                    modifier = Modifier.testTag("teleprompter_scroll_toggle")
                ) {
                    Icon(if (isScrolling) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (isScrolling) "إيقاف التمرير" else "تجربة التمرير")
                }

                OutlinedButton(onClick = { viewModel.saveTeleprompterScriptFile() }) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("حفظ النص TXT")
                }
            }
        }

        SectionCard(title = "إعدادات النص والتمرير", icon = Icons.Default.Tune) {
            OutlinedTextField(
                value = config.scriptText,
                onValueChange = { txt -> viewModel.updateTeleprompterConfig { it.copy(scriptText = txt) } },
                label = { Text("نص الملقن (عربي / إنجليزي)") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teleprompter_script_input")
            )
            Spacer(Modifier.height(10.dp))

            Text("سرعة التمرير: ${Formatters.wrapLtr("${config.scrollSpeedPxPerSec.roundToInt()} px/s")}")
            Slider(
                value = SliderSafety.safeSliderValue(config.scrollSpeedPxPerSec, 12f..140f),
                onValueChange = { v -> viewModel.updateTeleprompterConfig { it.copy(scrollSpeedPxPerSec = v) } },
                valueRange = 12f..140f
            )

            Text("حجم الخط: ${Formatters.wrapLtr("${config.fontSizeSp.roundToInt()} sp")}")
            Slider(
                value = SliderSafety.safeSliderValue(config.fontSizeSp, 16f..54f),
                onValueChange = { v -> viewModel.updateTeleprompterConfig { it.copy(fontSizeSp = v) } },
                valueRange = 16f..54f
            )

            Text("شفافية خلفية النص: ${Formatters.wrapLtr("${(config.panelOpacity * 100).roundToInt()}%")}")
            Slider(
                value = SliderSafety.safeSliderValue(config.panelOpacity, 0.2f..0.9f),
                onValueChange = { v -> viewModel.updateTeleprompterConfig { it.copy(panelOpacity = v) } },
                valueRange = 0.2f..0.9f
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TeleprompterAlignment.entries.forEach { align ->
                    FilterChip(
                        selected = config.alignment == align,
                        onClick = { viewModel.updateTeleprompterConfig { it.copy(alignment = align) } },
                        label = { Text(align.labelAr) }
                    )
                }
                listOf(0, 3, 5).forEach { sec ->
                    FilterChip(
                        selected = config.countdownSeconds == sec,
                        onClick = { viewModel.updateTeleprompterConfig { it.copy(countdownSeconds = sec) } },
                        label = { Text(if (sec == 0) "بدء فوري" else "عد تنازلي ${sec}ث") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("عكس النص أفقيًا (لزجاج الملقن Mirror)")
                Switch(
                    checked = config.mirrorText,
                    onCheckedChange = { m -> viewModel.updateTeleprompterConfig { it.copy(mirrorText = m) } }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("حفظ النص تلقائياً مع التسجيل")
                Switch(
                    checked = config.saveScriptWithRecording,
                    onCheckedChange = { s -> viewModel.updateTeleprompterConfig { it.copy(saveScriptWithRecording = s) } }
                )
            }
            if (savedScripts.isNotEmpty()) {
                Text(
                    "ملفات السكربت المحفوظة: ${savedScripts.joinToString()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CapturedMediaHandoffList(
    items: List<CameraCapturedItem>,
    onSendToVideoEditor: (String) -> Unit,
    onSendToMultiTrack: (String) -> Unit,
    onSendToPhotoStudio: (String) -> Unit,
    onSendToMultiCam: (CameraCapturedItem) -> Unit,
    onPlayCaptured: (String, String, Boolean) -> Unit
) {
    if (items.isEmpty()) return
    SectionCard(title = "الملفات المسجّلة والملتقطة (${items.size})", icon = Icons.Default.Layers) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Text(
                            Formatters.wrapLtr(
                                if (item.isVideo) "${item.resolutionLabel} • ${Formatters.formatDurationMs(item.durationMs)}"
                                else item.resolutionLabel
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(onClick = { onPlayCaptured(item.uriString, item.title, false) }) {
                                Text("معاينة / تشغيل")
                            }
                            if (item.isVideo) {
                                OutlinedButton(onClick = { onSendToVideoEditor(item.uriString) }) {
                                    Text("إرسال لمحرر الفيديو")
                                }
                                OutlinedButton(onClick = { onSendToMultiTrack(item.uriString) }) {
                                    Text("إرسال لمشروع متعدد المسارات")
                                }
                                OutlinedButton(onClick = { onSendToMultiCam(item) }) {
                                    Text("+ لتعدد الكاميرات")
                                }
                            } else {
                                OutlinedButton(onClick = { onSendToPhotoStudio(item.uriString) }) {
                                    Text("إرسال لاستوديو الصور")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
