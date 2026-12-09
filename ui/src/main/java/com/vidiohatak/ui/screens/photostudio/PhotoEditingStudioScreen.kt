package com.vidiohatak.ui.screens.photostudio

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.PhotoBackgroundMode
import com.vidiohatak.domain.PhotoFrameStyle
import com.vidiohatak.domain.PhotoStickerKind
import com.vidiohatak.ui.viewmodel.PhotoEditorUiState
import com.vidiohatak.ui.viewmodel.PhotoStudioViewModel
import kotlin.math.roundToInt

private enum class PhotoStudioMode(val labelAr: String) {
    EDITOR("محرر الصور"),
    COLLAGE("الكولاج (Collage)"),
    VIDEO_COVER("أغلفة الفيديو")
}

private enum class PhotoEditorTool(val labelAr: String, val icon: ImageVector) {
    CROP_RESIZE("القص والأبعاد", Icons.Default.Crop),
    COLOR_ENHANCE("الألوان والتحسين", Icons.Default.Palette),
    BACKGROUND_HEAL("الخلفية والعناصر", Icons.Default.Layers),
    TEXT_FRAME_STICKER("النصوص والشعار", Icons.Default.TextFields),
    AI_MAGIC("الذكاء الاصطناعي", Icons.Default.AutoAwesome)
}

@Composable
fun PhotoEditingStudioScreen(
    initialUri: String?,
    viewModel: PhotoStudioViewModel,
    onOpenPhotoToVideo: (List<String>) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val state by viewModel.photoState.collectAsStateWithLifecycle()
    val previewBmp by viewModel.previewBitmap.collectAsStateWithLifecycle()

    var activeMode by remember { mutableStateOf(PhotoStudioMode.EDITOR) }
    var activeTool by remember { mutableStateOf(PhotoEditorTool.CROP_RESIZE) }
    var healTapMode by remember { mutableStateOf(false) }

    val singlePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.loadPhotoUri(uri.toString(), forceReload = true) }

    LaunchedEffect(initialUri) {
        if (!initialUri.isNullOrBlank()) viewModel.loadPhotoUri(initialUri)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { onShowMessage(it) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Top Action Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("photo_studio_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Text(
                text = "استوديو الصور المتقدم",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (activeMode == PhotoStudioMode.EDITOR) {
                IconButton(
                    onClick = { viewModel.undoPhotoEdit() },
                    enabled = state.canUndo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع")
                }
                IconButton(
                    onClick = {
                        val list = state.sourceUri?.let { listOf(it) } ?: emptyList()
                        onOpenPhotoToVideo(list)
                    },
                    modifier = Modifier.testTag("photo_to_video_shortcut_button")
                ) {
                    Icon(Icons.Default.MovieCreation, contentDescription = "تحويل لفيديو صور")
                }
                Button(
                    onClick = { viewModel.exportCurrentPhoto() },
                    enabled = state.sourceUri != null && !state.isExporting,
                    modifier = Modifier.testTag("export_photo_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (state.isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("حفظ")
                }
            }
        }

        // Studio Mode Selector
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            items(PhotoStudioMode.entries) { mode ->
                FilterChip(
                    selected = activeMode == mode,
                    onClick = { activeMode = mode },
                    label = { Text(mode.labelAr) }
                )
            }
        }

        if (state.isRunningAi || state.isExporting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }

        when (activeMode) {
            PhotoStudioMode.COLLAGE -> PhotoCollagePanel(viewModel = viewModel)
            PhotoStudioMode.VIDEO_COVER -> VideoCoverMakerPanel(
                viewModel = viewModel,
                defaultBackdropUri = state.sourceUri?.let { Uri.parse(it) }
            )
            PhotoStudioMode.EDITOR -> {
                var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = if (healTapMode) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(235.dp)
                        .onSizeChanged { boxSize = it }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val bmp = previewBmp
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "معاينة الصورة",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .pointerInput(healTapMode, boxSize) {
                                        if (healTapMode) {
                                            detectTapGestures { offset ->
                                                val nx = (offset.x / boxSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (offset.y / boxSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                viewModel.addHealStroke(nx, ny)
                                            }
                                        }
                                    }
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    modifier = Modifier.testTag("pick_photo_edit_button")
                                ) {
                                    Text("اختيار صورة للتحرير")
                                }
                            }
                        }

                        if (state.sourceUri != null) {
                            FilledTonalButton(
                                onClick = {
                                    singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("تغيير الصورة", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (healTapMode) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    "انقر فوق أي عنصر أو شائبة على الصورة لإزالتها",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Tool Tabs
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PhotoEditorTool.entries) { tool ->
                        FilterChip(
                            selected = activeTool == tool,
                            onClick = {
                                activeTool = tool
                                if (tool != PhotoEditorTool.BACKGROUND_HEAL) healTapMode = false
                            },
                            leadingIcon = { Icon(tool.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(tool.labelAr) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (activeTool) {
                        PhotoEditorTool.CROP_RESIZE -> CropAndDimensionPanel(state, viewModel)
                        PhotoEditorTool.COLOR_ENHANCE -> ColorAndEnhancePanel(state, viewModel)
                        PhotoEditorTool.BACKGROUND_HEAL -> BackgroundAndHealPanel(
                            state = state,
                            viewModel = viewModel,
                            healTapMode = healTapMode,
                            onToggleHealTap = { healTapMode = it }
                        )
                        PhotoEditorTool.TEXT_FRAME_STICKER -> OverlayFrameLogoPanel(state, viewModel)
                        PhotoEditorTool.AI_MAGIC -> AiPhotoMagicPanel(state, viewModel)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CropAndDimensionPanel(state: PhotoEditorUiState, viewModel: PhotoStudioViewModel) {
    val cfg = state.config
    var widthInput by remember(cfg.targetWidth) { mutableStateOf(if (cfg.targetWidth > 0) cfg.targetWidth.toString() else "") }
    var heightInput by remember(cfg.targetHeight) { mutableStateOf(if (cfg.targetHeight > 0) cfg.targetHeight.toString() else "") }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("التدوير والقلب والقص", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    viewModel.updatePhotoConfig { it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) }
                }) {
                    Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تدوير ${Formatters.wrapLtr("90°")}")
                }
                FilledTonalButton(onClick = {
                    viewModel.updatePhotoConfig { it.copy(flipHorizontal = !it.flipHorizontal) }
                }) {
                    Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("قلب أفقي")
                }
                FilledTonalButton(onClick = {
                    viewModel.updatePhotoConfig { it.copy(flipVertical = !it.flipVertical) }
                }) {
                    Text("قلب رأسي")
                }
                OutlinedButton(onClick = {
                    viewModel.updatePhotoConfig { it.copy(cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f) }
                }) {
                    Text("إعادة ضبط القص")
                }
            }

            Text("القص الأفقي (${Formatters.wrapLtr("${(cfg.cropLeft * 100).roundToInt()}% - ${(cfg.cropRight * 100).roundToInt()}%")})")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Slider(
                    value = cfg.cropLeft,
                    onValueChange = { v -> viewModel.updatePhotoConfig(recordUndo = false) { it.copy(cropLeft = v.coerceAtMost(it.cropRight - 0.15f)) } },
                    valueRange = 0f..0.75f,
                    modifier = Modifier.weight(1f)
                )
                Slider(
                    value = cfg.cropRight,
                    onValueChange = { v -> viewModel.updatePhotoConfig(recordUndo = false) { it.copy(cropRight = v.coerceAtLeast(it.cropLeft + 0.15f)) } },
                    valueRange = 0.25f..1f,
                    modifier = Modifier.weight(1f)
                )
            }

            Text("تغيير الأبعاد والضغط عند الحفظ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = widthInput,
                    onValueChange = {
                        widthInput = it.filter(Char::isDigit)
                        val w = widthInput.toIntOrNull() ?: 0
                        viewModel.updatePhotoConfig(recordUndo = false) { c -> c.copy(targetWidth = w) }
                    },
                    label = { Text("العرض (px)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = heightInput,
                    onValueChange = {
                        heightInput = it.filter(Char::isDigit)
                        val h = heightInput.toIntOrNull() ?: 0
                        viewModel.updatePhotoConfig(recordUndo = false) { c -> c.copy(targetHeight = h) }
                    },
                    label = { Text("الارتفاع (px)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Text("حجم ملف التصدير (الجودة): ${Formatters.wrapLtr("${cfg.exportQuality}%")}")
            Slider(
                value = cfg.exportQuality.toFloat(),
                onValueChange = { q -> viewModel.updatePhotoConfig(recordUndo = false) { it.copy(exportQuality = q.roundToInt()) } },
                valueRange = 50f..100f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("حفظ بصيغة PNG بدلاً من JPEG")
                Switch(
                    checked = cfg.exportAsPng,
                    onCheckedChange = { png -> viewModel.updatePhotoConfig { it.copy(exportAsPng = png) } }
                )
            }
        }
    }
}

@Composable
private fun ColorAndEnhancePanel(state: PhotoEditorUiState, viewModel: PhotoStudioViewModel) {
    val cfg = state.config
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تحسين تلقائي فوري", fontWeight = FontWeight.Bold)
                Switch(
                    checked = cfg.autoEnhance,
                    onCheckedChange = { on -> viewModel.updatePhotoConfig { it.copy(autoEnhance = on) } }
                )
            }

            Text("السطوع (${Formatters.wrapLtr("${cfg.brightness.roundToInt()}")})")
            Slider(value = cfg.brightness, onValueChange = { v -> viewModel.updatePhotoConfig(false) { it.copy(brightness = v) } }, valueRange = -100f..100f)

            Text("التباين (${Formatters.wrapLtr("%.2f".format(cfg.contrast))})")
            Slider(value = cfg.contrast, onValueChange = { v -> viewModel.updatePhotoConfig(false) { it.copy(contrast = v) } }, valueRange = 0.5f..2.0f)

            Text("تشبع الألوان (${Formatters.wrapLtr("%.2f".format(cfg.saturation))})")
            Slider(value = cfg.saturation, onValueChange = { v -> viewModel.updatePhotoConfig(false) { it.copy(saturation = v) } }, valueRange = 0f..2.0f)

            Text("دفء الألوان (${Formatters.wrapLtr("%.2f".format(cfg.warmth))})")
            Slider(value = cfg.warmth, onValueChange = { v -> viewModel.updatePhotoConfig(false) { it.copy(warmth = v) } }, valueRange = -1f..1f)

            Text("تقليل التشويش والضوضاء (${Formatters.wrapLtr("${(cfg.denoiseStrength * 100).roundToInt()}%")})")
            Slider(value = cfg.denoiseStrength, onValueChange = { v -> viewModel.updatePhotoConfig(false) { it.copy(denoiseStrength = v) } }, valueRange = 0f..1f)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تحسين الصور القديمة (استعادة التباين والوضوح)")
                Switch(checked = cfg.restoreOldPhoto, onCheckedChange = { on -> viewModel.updatePhotoConfig { it.copy(restoreOldPhoto = on) } })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("مضاعفة الدقة عند التصدير (${Formatters.wrapLtr("2x Upscale")})")
                Switch(
                    checked = cfg.upscaleFactor == 2,
                    onCheckedChange = { on -> viewModel.updatePhotoConfig { it.copy(upscaleFactor = if (on) 2 else 1) } }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackgroundAndHealPanel(
    state: PhotoEditorUiState,
    viewModel: PhotoStudioViewModel,
    healTapMode: Boolean,
    onToggleHealTap: (Boolean) -> Unit
) {
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setCustomBackgroundUri(uri)
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("إزالة وتغيير الخلفية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhotoBackgroundMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.config.backgroundMode == mode,
                        onClick = {
                            if (mode == PhotoBackgroundMode.CUSTOM_IMAGE) {
                                bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } else {
                                viewModel.updatePhotoConfig { it.copy(backgroundMode = mode) }
                            }
                        },
                        label = { Text(mode.labelAr) }
                    )
                }
            }

            if (state.config.backgroundMode == PhotoBackgroundMode.SOLID_COLOR) {
                val colors = listOf(0xFF102A43L, 0xFFFFFFFFL, 0xFF000000L, 0xFF1D4ED8L, 0xFF065F46L, 0xFF831843L)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { argb ->
                        Surface(
                            color = Color(argb.toInt()),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                if (state.config.backgroundColorArgb == argb) 3.dp else 1.dp,
                                MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.size(36.dp),
                            onClick = { viewModel.updatePhotoConfig { it.copy(backgroundColorArgb = argb) } }
                        ) {}
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text("إزالة العناصر والشوائب (تلميع موضعي)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { onToggleHealTap(!healTapMode) }) {
                    Icon(Icons.Default.Healing, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (healTapMode) "إيقاف وضع الإزالة" else "تفعيل النقرة لإزالة عنصر")
                }
                if (state.config.healStrokes.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.updatePhotoConfig { it.copy(healStrokes = emptyList()) } }) {
                        Text("مسح (${state.config.healStrokes.size})")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlayFrameLogoPanel(state: PhotoEditorUiState, viewModel: PhotoStudioViewModel) {
    var textDraft by remember { mutableStateOf("") }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setLogoUri(uri)
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("إضافة نص عربي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    label = { Text("اكتب النص هنا") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    viewModel.addPhotoTextOverlay(textDraft)
                    textDraft = ""
                }) { Text("إضافة") }
            }

            Text("إضافة شعار (Logo) وإطار", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(if (state.config.logoUri == null) "اختيار شعار PNG" else "تغيير الشعار") }
                if (state.config.logoUri != null) {
                    OutlinedButton(onClick = { viewModel.updatePhotoConfig { it.copy(logoUri = null) } }) {
                        Text("إزالة الشعار")
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PhotoFrameStyle.entries.forEach { frame ->
                    FilterChip(
                        selected = state.config.frameStyle == frame,
                        onClick = { viewModel.updatePhotoConfig { it.copy(frameStyle = frame) } },
                        label = { Text(frame.labelAr) }
                    )
                }
            }

            Text("الملصقات", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PhotoStickerKind.entries.forEach { st ->
                    FilledTonalButton(onClick = { viewModel.addSticker(st) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("${st.symbol} ${st.labelAr}")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiPhotoMagicPanel(state: PhotoEditorUiState, viewModel: PhotoStudioViewModel) {
    var prompt by remember { mutableStateOf("") }
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("المعالجة السحابية الذكية بالذكاء الاصطناعي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "تستخدم هذه الأدوات نموذج تحرير الصور بالذكاء الاصطناعي وتعمل عند توفر اتصال بالشبكة وتفعيل الخدمة السحابية.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = !state.isRunningAi, onClick = {
                    viewModel.applyAiPhotoEdit("أزل الخلفية تماماً واجعلها نظيفة واحترافية مع الحفاظ على العنصر الرئيسي بدقة.")
                }) { Text("إزالة الخلفية بالذكاء الاصطناعي") }
                FilledTonalButton(enabled = !state.isRunningAi, onClick = {
                    viewModel.applyAiPhotoEdit("رمّم هذه الصورة القديمة وأزل الخدوش والتشويش وعزّز الإضاءة والألوان بشكل طبيعي.")
                }) { Text("ترميم صورة قديمة بالذكاء الاصطناعي") }
                FilledTonalButton(enabled = !state.isRunningAi, onClick = {
                    viewModel.applyAiPhotoEdit("ارفع حدة ووضوح الصورة بدقة فائقة مع إزالة التشويش والحفاظ على التفاصيل.")
                }) { Text("تحسين الدقة فائقاً (AI Upscale)") }
            }
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("أو اكتب طلب تعديل مخصص (مثلاً: أزل الشخص في الخلفية)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { if (prompt.isNotBlank()) viewModel.applyAiPhotoEdit(prompt) },
                enabled = !state.isRunningAi && prompt.isNotBlank(),
                modifier = Modifier.testTag("run_ai_photo_edit_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("تنفيذ التعديل الذكي")
            }
        }
    }
}
