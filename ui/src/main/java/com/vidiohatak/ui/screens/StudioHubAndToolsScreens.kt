package com.vidiohatak.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.photostudio.PhotoEditConfig
import com.vidiohatak.photostudio.PhotoProcessor
import com.vidiohatak.player.VidiohatakMediaPlayer
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.R
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.MainAppViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioHubScreen(
    onOpenTool: (String) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(24.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_studio_hero),
                        contentDescription = "استوديو فيديوهاتك",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp)
                    ) {
                        Text(
                            text = "استوديو فيديوهاتك المتكامل",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "أدوات معالجة حقيقية غير مدمّرة للفيديو والصوت والصور والترجمات والذكاء الاصطناعي",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            item {
                SectionCard(title = "أدوات الإنتاج والمعالجة", icon = Icons.Default.AutoFixHigh) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudioToolRow(
                            icon = Icons.Default.AutoAwesome,
                            title = "المساعد الذكي (وضع التفكير العميق)",
                            subtitle = "تحليل عميق وتخطيط مونتاج وكتابة نصوص وترجمات عبر Gemini 4 Carbon",
                            tag = "tool_ai_card",
                            onClick = { onOpenTool("ai") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.AutoAwesome,
                            title = "صناعة الفيديو الذكي والمونتاج التلقائي (AI Creator)",
                            subtitle = "منشئ تلقائي، المخرج الذكي، Beat Sync، فيديوهات قصيرة 9:16، وثائقي، إعلانات، عروض وأغلفة",
                            tag = "tool_ai_creator_card",
                            onClick = { onOpenTool("aicreator") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.CameraAlt,
                            title = "الكاميرا الاحترافية، الملقن، وتعدد الكاميرات",
                            subtitle = "تصوير فيديو/صور بإعدادات الجهاز الفعلية، Teleprompter، مزامنة وتركيب الكاميرات، كروما وأقنعة",
                            tag = "tool_pro_camera_card",
                            onClick = { onOpenTool("procamera") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.ScreenShare,
                            title = "مسجل الشاشة الرسمي (Screen Recorder)",
                            subtitle = "تسجيل الشاشة مع الميكروفون أو الصوت الداخلي للنظام (Android 10+) وإرسال التسجيل للمحرر",
                            tag = "tool_screen_recorder_card",
                            onClick = { onOpenTool("screenrecorder") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.PrivacyTip,
                            title = "منظف الخصوصية الذكي (EXIF + التمويه والتتبع)",
                            subtitle = "حذف GPS وEXIF، رصد وتمويه الوجوه واللوحات وأرقام الهواتف مع معاينة فورية وتتبع عبر المشاهد",
                            tag = "tool_privacy_cleaner_card",
                            onClick = { onOpenTool("privacycleaner") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.Translate,
                            title = "استوديو التفريغ والترجمة والدبلجة والبحث الذكي",
                            subtitle = "Speech-to-Text، بحث بالكلام وOCR، تلخيص، اسأل عن الفيديو، ترجمة تلقائية، دبلجة، محاضرات ومذاكرة",
                            tag = "tool_speech_intelligence_card",
                            onClick = { onOpenTool("speechintelligence") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.Layers,
                            title = "المحرر الاحترافي متعدد المسارات (Multi-Track)",
                            subtitle = "9 مسارات مستقلة، Keyframes و6 منحنيات، Motion Graphics، تركيب وطبقات، Color Master وScopes وHDR",
                            tag = "tool_multitrack_card",
                            onClick = { onOpenTool("multitrack") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.ContentCut,
                            title = "استوديو تحرير الفيديو (ULTRA MEDIA STUDIO)",
                            subtitle = "قص متعدد، تقسيم، دمج، 10 انتقالات، سرعة ومنحنيات، عكس، 16 مؤثراً، نصوص عربية وعلامة مائية",
                            tag = "tool_video_card",
                            onClick = { onOpenTool("video") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.GraphicEq,
                            title = "استوديو الصوت الاحترافي (Audio Studio)",
                            subtitle = "استخراج من الفيديو، تحويل M4A/MP3/WAV/AAC/FLAC، تحرير +26 مؤثراً، مسجل احترافي، ماسترنج، وTTS",
                            tag = "tool_audio_card",
                            onClick = { onOpenTool("audio") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.AutoAwesome,
                            title = "فصل الغناء والذكاء الصوتي (AI Separation)",
                            subtitle = "فصل الغناء والآلات عبر نماذج ONNX، مازج المسارات، وAudio Intelligence (BPM والصمت والتكرارات)",
                            tag = "tool_audio_separation_card",
                            onClick = { onOpenTool("audioseparation") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.PhotoFilter,
                            title = "استوديو الصور المتقدم",
                            subtitle = "قص، تدوير، قلب، تحسين وتلوين، إزالة وتغيير الخلفية، كولاج، أغلفة فيديو، وذكاء اصطناعي",
                            tag = "tool_photo_card",
                            onClick = { onOpenTool("photo") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.PlayCircle,
                            title = "إنشاء فيديو من الصور (Photo to Video)",
                            subtitle = "تحويل الصور إلى فيديو احترافي مع Ken Burns، انتقالات، 9 قوالب، موسيقى ومزامنة وتعليق صوتي حتى 4K",
                            tag = "tool_photo_to_video_card",
                            onClick = { onOpenTool("phototovideo") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.AutoFixHigh,
                            title = "مختبر تحسين الفيديو وLUTs (Enhancement Lab)",
                            subtitle = "تثبيت الاهتزاز، تقليل التشويش، معالجة الضغط، توازن الأبيض، LUTs .cube، رفع الدقة واستيفاء الإطارات",
                            tag = "tool_visual_lab_card",
                            onClick = { onOpenTool("visuallab") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.Layers,
                            title = "العزل البصري وكروما (AI Visual Isolation)",
                            subtitle = "إزالة وتغيير وتمويه الخلفية، Green Screen، فرشاة القناع اليدوي، ونماذج ONNX",
                            tag = "tool_visual_isolation_card",
                            onClick = { onOpenTool("visualisolation") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.VisibilityOff,
                            title = "التتبع الذكي والخصوصية البصرية",
                            subtitle = "تتبع الأهداف والشعارات وتصحيح المسار يدوياً، وطمس الوجوه واللوحات وأرقام الهواتف تلقائياً",
                            tag = "tool_motion_privacy_card",
                            onClick = { onOpenTool("motionprivacy") }
                        )
                        StudioToolRow(
                            icon = Icons.Default.Subtitles,
                            title = "محرر الترجمات (SRT / VTT)",
                            subtitle = "استيراد وتعديل النصوص وضبط الإزاحة الزمنية وتصدير SRT/VTT",
                            tag = "tool_subtitle_card",
                            onClick = { onOpenTool("subtitle") }
                        )
                    }
                }
            }

            item {
                SectionCard(title = "الإدارة والتخزين والحماية والاتصال", icon = Icons.Default.FolderCopy) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = { onOpenTool("smartstorage") }) {
                            Icon(Icons.Default.SdStorage, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("التخزين الذكي")
                        }
                        FilledTonalButton(onClick = { onOpenTool("vault") }) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("الخزنة الخاصة")
                        }
                        FilledTonalButton(onClick = { onOpenTool("recovery") }) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("استعادة الوسائط")
                        }
                        FilledTonalButton(onClick = { onOpenTool("projects") }) {
                            Icon(Icons.Default.FolderCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("مشاريعي والإصدارات")
                        }
                        FilledTonalButton(onClick = { onOpenTool("voiceassistant") }) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("الأوامر الصوتية")
                        }
                        FilledTonalButton(onClick = { onOpenTool("recipes") }) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("وصفات سير العمل")
                        }
                        FilledTonalButton(onClick = { onOpenTool("sharing") }) {
                            Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("النقل المحلي والبث")
                        }
                        FilledTonalButton(onClick = { onOpenTool("capabilities") }) {
                            Icon(Icons.Default.DeveloperBoard, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("القدرات والإضافات")
                        }
                        FilledTonalButton(onClick = { onOpenTool("duplicates") }) {
                            Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ذكاء التكرار")
                        }
                        FilledTonalButton(onClick = { onOpenTool("stats") }) {
                            Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("الإحصاءات")
                        }
                        FilledTonalButton(onClick = { onOpenTool("backup") }) {
                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("النسخ الاحتياطي")
                        }
                        FilledTonalButton(onClick = { onOpenTool("automation") }) {
                            Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("الأتمتة")
                        }
                        FilledTonalButton(onClick = { onOpenTool("notifications") }) {
                            Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("الإشعارات")
                        }
                        OutlinedButton(onClick = { onOpenTool("settings") }) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("المظهر والإعدادات")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SubScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("subscreen_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
        }
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MediaPlayerScreen(
    mediaUri: String,
    title: String,
    isAudioOnly: Boolean,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        SubScreenHeader(title = title, onBack = onBack)
        Spacer(Modifier.height(10.dp))
        VidiohatakMediaPlayer(
            mediaUri = mediaUri,
            title = title,
            isAudioOnly = isAudioOnly
        )
    }
}

@Composable
fun VideoEditorScreen(
    initialUri: String?,
    viewModel: MainAppViewModel,
    mediaInspector: MediaInspector,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val isBusy by viewModel.isBusyStudio.collectAsStateWithLifecycle()
    var selectedUri by remember { mutableStateOf(initialUri?.let { Uri.parse(it) }) }
    var durationMs by remember { mutableStateOf(15_000L) }
    var range by remember { mutableStateOf(0f..15_000f) }
    var projectName by remember { mutableStateOf("قص فيديو جديد") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) selectedUri = uri
    }

    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect
        val res = mediaInspector.inspectMedia(uri)
        if (res is AppResult.Success && res.data.durationMs > 0L) {
            durationMs = res.data.durationMs
            range = 0f..res.data.durationMs.toFloat()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        SubScreenHeader(title = "محرر وقص الفيديو", onBack = onBack)
        Spacer(Modifier.height(12.dp))
        SectionCard(title = "اختيار ونطاق القص", icon = Icons.Default.ContentCut) {
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                modifier = Modifier.testTag("pick_video_trim_button")
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (selectedUri == null) "اختيار فيديو من الجهاز" else "تغيير الفيديو")
            }
            if (selectedUri != null) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("اسم المشروع") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                val trimBounds = SliderSafety.safeSliderRange(0f, durationMs.toFloat().coerceAtLeast(1000f))
                val safeRange = SliderSafety.safeClosedRange(range.start, range.endInclusive, trimBounds)
                Text(
                    text = "من ${Formatters.formatDurationMs(safeRange.start.toLong())} إلى ${Formatters.formatDurationMs(safeRange.endInclusive.toLong())}",
                    style = MaterialTheme.typography.bodyMedium
                )
                RangeSlider(
                    value = safeRange,
                    onValueChange = { range = it },
                    valueRange = trimBounds
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        selectedUri?.let { uri ->
                            viewModel.trimVideo(uri, range.start.toLong(), range.endInclusive.toLong(), projectName)
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("execute_trim_video_button")
                ) {
                    if (isBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.PlayCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isBusy) "جارٍ القص..." else "تنفيذ القص وحفظ ملف جديد")
                }
            }
        }
    }
}

@Composable
fun AudioEditorScreen(
    initialUri: String?,
    viewModel: MainAppViewModel,
    mediaInspector: MediaInspector,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val isBusy by viewModel.isBusyStudio.collectAsStateWithLifecycle()
    var selectedUri by remember { mutableStateOf(initialUri?.let { Uri.parse(it) }) }
    var durationMs by remember { mutableStateOf(15_000L) }
    var range by remember { mutableStateOf(0f..15_000f) }
    var fullExtract by remember { mutableStateOf(true) }
    var projectName by remember { mutableStateOf("ملف صوتي جديد") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectedUri = uri
    }

    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect
        val res = mediaInspector.inspectMedia(uri)
        if (res is AppResult.Success && res.data.durationMs > 0L) {
            durationMs = res.data.durationMs
            range = 0f..res.data.durationMs.toFloat()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        SubScreenHeader(title = "استوديو الصوت", onBack = onBack)
        Spacer(Modifier.height(12.dp))
        SectionCard(title = "استخراج أو قص المسار الصوتي", icon = Icons.Default.GraphicEq) {
            Button(
                onClick = { picker.launch(arrayOf("audio/*", "video/*")) },
                modifier = Modifier.testTag("pick_audio_source_button")
            ) {
                Text(if (selectedUri == null) "اختيار ملف صوتي أو فيديو" else "تغيير الملف المصدر")
            }
            if (selectedUri != null) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("اسم المقطع الصوتي") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("استخراج كامل المسار الصوتي")
                    Switch(checked = fullExtract, onCheckedChange = { fullExtract = it })
                }
                if (!fullExtract) {
                    val audioBounds = SliderSafety.safeSliderRange(0f, durationMs.toFloat().coerceAtLeast(1000f))
                    val safeRange = SliderSafety.safeClosedRange(range.start, range.endInclusive, audioBounds)
                    Spacer(Modifier.height(8.dp))
                    Text("النطاق: ${Formatters.formatDurationMs(safeRange.start.toLong())} - ${Formatters.formatDurationMs(safeRange.endInclusive.toLong())}")
                    RangeSlider(
                        value = safeRange,
                        onValueChange = { range = it },
                        valueRange = audioBounds
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        selectedUri?.let { uri ->
                            viewModel.extractOrTrimAudio(
                                sourceUri = uri,
                                startMs = if (fullExtract) 0L else range.start.toLong(),
                                endMs = if (fullExtract) null else range.endInclusive.toLong(),
                                projectName = projectName
                            )
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("execute_audio_export_button")
                ) {
                    if (isBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isBusy) "جارٍ المعالجة..." else "حفظ بصيغة M4A")
                }
            }
        }
    }
}

@Composable
fun PhotoStudioScreen(
    initialUri: String?,
    viewModel: MainAppViewModel,
    storageManager: StorageWorkspaceManager,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val processor = remember(context, storageManager) { PhotoProcessor(context, storageManager) }
    val isBusy by viewModel.isBusyStudio.collectAsStateWithLifecycle()

    var selectedUri by remember { mutableStateOf(initialUri?.let { Uri.parse(it) }) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rotation by remember { mutableFloatStateOf(0f) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var grayscale by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) selectedUri = uri
    }

    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect
        sourceBitmap = processor.loadPreviewBitmap(uri, maxDim = 900)
    }

    val config = PhotoEditConfig(rotation, brightness, contrast, saturation, grayscale)
    val previewBitmap = remember(sourceBitmap, config) {
        sourceBitmap?.let { processor.applyPreviewTransform(it, config) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "استوديو الصور", onBack = onBack) }
        item {
            SectionCard(title = "معالجة غير مدمّرة للصور", icon = Icons.Default.PhotoFilter) {
                Button(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.testTag("pick_photo_edit_button")
                ) {
                    Text(if (selectedUri == null) "اختيار صورة" else "تغيير الصورة")
                }

                previewBitmap?.let { bmp ->
                    Spacer(Modifier.height(12.dp))
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "معاينة الصورة",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(onClick = { rotation = (rotation + 90f) % 360f }) {
                            Icon(Icons.Default.RotateRight, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("تدوير 90°")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("أبيض وأسود")
                            Spacer(Modifier.width(6.dp))
                            Switch(checked = grayscale, onCheckedChange = { grayscale = it })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("السطوع")
                    Slider(value = SliderSafety.safeSliderValue(brightness, -80f..80f), onValueChange = { brightness = it }, valueRange = -80f..80f)
                    Text("التباين")
                    Slider(value = SliderSafety.safeSliderValue(contrast, 0.5f..1.8f), onValueChange = { contrast = it }, valueRange = 0.5f..1.8f)
                    Text("التشبع اللوني")
                    Slider(value = SliderSafety.safeSliderValue(saturation, 0f..2f), onValueChange = { saturation = it }, valueRange = 0f..2f)

                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            selectedUri?.let { uri -> viewModel.exportPhoto(uri, config, "صورة معدّلة") }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("export_photo_button")
                    ) {
                        if (isBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("حفظ نسخة جديدة JPEG")
                    }
                }
            }
        }
    }
}
