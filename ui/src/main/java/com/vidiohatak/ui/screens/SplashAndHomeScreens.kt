package com.vidiohatak.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.HomeCardId
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.UserPreferences
import com.vidiohatak.ui.R
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.VidiohatakLogoMark
import com.vidiohatak.ui.viewmodel.MainAppViewModel
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.8f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        scale.animateTo(1.0f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        alpha.animateTo(1f, animationSpec = tween(450))
        delay(650L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.24f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                        )
                    )
                )
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .scale(scale.value)
                .padding(24.dp)
        ) {
            VidiohatakLogoMark(size = 96.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                text = "فيديوهاتك",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = Formatters.wrapLtr("Vidiohatak ULTRA MAX – INFINITY"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(20.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: MainAppViewModel,
    preferences: UserPreferences,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlayer: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onOpenTool: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val linkInput by viewModel.linkInput.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboardState.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzingLink.collectAsStateWithLifecycle()
    val analysisResult by viewModel.analysisResult.collectAsStateWithLifecycle()
    val activeInspectionReport by viewModel.activeInspectionReport.collectAsStateWithLifecycle()
    val inboxItems by viewModel.inboxItems.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val recentLinks by viewModel.recentLinks.collectAsStateWithLifecycle()
    val libraryMedia by viewModel.libraryMedia.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val storage by viewModel.storageSummary.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                val extracted = Formatters.extractFirstUrl(spoken)
                if (extracted != null) {
                    viewModel.updateLinkInput(extracted)
                    viewModel.analyzeCurrentLink()
                } else {
                    viewModel.updateLinkInput(spoken)
                    onShowMessage("تم التقاط الأمر الصوتي: $spoken")
                }
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isOnline) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "لا يوجد اتصال بالإنترنت حالياً — الأدوات المحلية والمكتبة تعمل بشكل كامل.",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            val orderedVisible = preferences.homeCardOrder.filter { it in preferences.visibleHomeCards }
            orderedVisible.forEach { cardId ->
                when (cardId) {
                    HomeCardId.LINK_BAR -> item(key = cardId.name) {
                        SectionCard(
                            title = "Smart Link Intelligence",
                            subtitle = "تحليل المنصات، فحص الأمان، والتنزيل المصرح به",
                            icon = Icons.Default.Link,
                            headerAction = {
                                TextButton(
                                    onClick = { onOpenTool("inbox") },
                                    modifier = Modifier.testTag("home_open_inbox_button")
                                ) {
                                    Icon(Icons.Default.Inbox, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("الصندوق (${inboxItems.size})")
                                }
                            }
                        ) {
                            OutlinedTextField(
                                value = linkInput,
                                onValueChange = viewModel::updateLinkInput,
                                placeholder = { Text("https://youtube.com/... أو رابط فيديو مباشر") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_link_input")
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.analyzeCurrentLink(openInspector = false) },
                                    enabled = !isAnalyzing && linkInput.isNotBlank(),
                                    modifier = Modifier.testTag("analyze_link_button")
                                ) {
                                    if (isAnalyzing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("تحليل")
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.analyzeCurrentLink(openInspector = true) },
                                    enabled = !isAnalyzing && linkInput.isNotBlank(),
                                    modifier = Modifier.testTag("inspect_link_button")
                                ) {
                                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("فحص مفصل")
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.pasteFromClipboardAndFill(analyzeImmediately = false) },
                                    modifier = Modifier.testTag("paste_link_button")
                                ) {
                                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("لصق")
                                }

                                OutlinedButton(
                                    onClick = {
                                        val target = linkInput.trim()
                                        if (target.isBlank()) {
                                            onShowMessage("لا يوجد رابط لمشاركته.")
                                        } else {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, target)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "مشاركة الرابط"))
                                        }
                                    },
                                    modifier = Modifier.testTag("share_link_button")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("مشاركة")
                                }

                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدث الآن لإدخال رابط أو أمر")
                                        }
                                        runCatching { voiceLauncher.launch(intent) }.onFailure {
                                            onShowMessage("خدمة الإدخال الصوتي غير متوفرة على هذا الجهاز.")
                                        }
                                    },
                                    modifier = Modifier.testTag("voice_command_button")
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("أمر صوتي")
                                }
                            }

                            AnimatedVisibility(visible = analysisResult != null || activeInspectionReport != null) {
                                val rep = activeInspectionReport
                                val res = analysisResult
                                Spacer(Modifier.height(12.dp))
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        if (rep != null) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                AssistChip(onClick = {}, label = { Text(rep.platform.labelAr) })
                                                AssistChip(onClick = {}, label = { Text(rep.contentType.labelAr) })
                                                if (rep.isShortLink) {
                                                    AssistChip(onClick = {}, label = { Text("رابط محوّل") })
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                        }
                                        Text(
                                            text = rep?.title ?: res?.title.orEmpty(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        val detailLine = if (res != null) {
                                            "${Formatters.wrapLtr(res.mimeType)} • ${if (res.contentLengthBytes > 0) Formatters.formatBytes(res.contentLengthBytes) else "حجم غير محدد"} • ${if (res.isDirectDownloadable) "تنزيل مباشر متاح" else "معاينة / تشغيل رسمي"}"
                                        } else {
                                            rep?.restrictions?.firstOrNull().orEmpty()
                                        }
                                        Text(
                                            text = detailLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (res != null && res.isDirectDownloadable) {
                                                Button(
                                                    onClick = {
                                                        if (rep != null) {
                                                            viewModel.openSmartMediaAnalyzerFromReport(rep)
                                                        } else {
                                                            viewModel.openSmartMediaAnalyzer(res.resolvedUrl)
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("start_download_button")
                                                ) {
                                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("اختيار الجودة والتنزيل")
                                                }
                                            }
                                            if (res != null && res.isDirectDownloadable &&
                                                (res.mediaType == MediaType.VIDEO || res.mediaType == MediaType.AUDIO)
                                            ) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        onOpenPlayer(res.resolvedUrl, res.title, res.mediaType == MediaType.AUDIO)
                                                    },
                                                    modifier = Modifier.testTag("stream_resolved_button")
                                                ) {
                                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("تشغيل")
                                                }
                                            }
                                            if (rep != null && (!rep.isDirectDownloadable) && (rep.officialPlaybackUrl ?: rep.finalUrl).startsWith("http")) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rep.officialPlaybackUrl ?: rep.finalUrl)))
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("open_official_home_button")
                                                ) {
                                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("فتح رسمياً")
                                                }
                                            }
                                            if (rep != null) {
                                                OutlinedButton(
                                                    onClick = { viewModel.openInspectorForUrl(rep.originalUrl) },
                                                    modifier = Modifier.testTag("open_full_inspector_button")
                                                ) {
                                                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("تقرير الفحص")
                                                }
                                            }
                                            if (res != null) {
                                                OutlinedButton(
                                                    onClick = {
                                                        viewModel.runAiQuery(
                                                            "حلل تفاصيل هذا الرابط واقترح أفضل أسلوب معالجة واستفادة منه:\nالعنوان: ${res.title}\nالرابط: ${res.resolvedUrl}\nالنوع: ${res.mimeType}",
                                                            deepThinking = true
                                                        )
                                                        onOpenTool("ai")
                                                    }
                                                ) {
                                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("تحليل ذكي")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeCardId.CLIPBOARD_STATUS -> item(key = cardId.name) {
                        SectionCard(
                            title = "ذكاء الحافظة",
                            subtitle = "الوضع الحالي: ${preferences.clipboardMode.labelAr}",
                            icon = Icons.Default.ContentPaste,
                            headerAction = {
                                IconButton(
                                    onClick = { viewModel.checkClipboardExplicitly(analyzeImmediately = false) },
                                    modifier = Modifier.testTag("refresh_clipboard_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "فحص الحافظة الآن")
                                }
                            }
                        ) {
                            if (clipboard.detectedUrls.isNotEmpty()) {
                                val count = clipboard.detectedUrls.size
                                Text(
                                    text = if (count > 1) "تم رصد $count روابط جاهزة في الحافظة:" else "تم رصد رابط جاهز في الحافظة:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(4.dp))
                                clipboard.detectedUrls.take(2).forEach { detected ->
                                    Text(
                                        text = Formatters.wrapLtr(detected),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { viewModel.pasteFromClipboardAndFill(analyzeImmediately = true) },
                                        modifier = Modifier.testTag("clipboard_quick_analyze_button")
                                    ) {
                                        Text("تأكيد وتحليل")
                                    }
                                    OutlinedButton(
                                        onClick = { onOpenTool("inbox") },
                                        modifier = Modifier.testTag("clipboard_open_inbox_button")
                                    ) {
                                        Text("فتح الصندوق")
                                    }
                                }
                            } else {
                                Text(
                                    text = if (clipboard.hasText) "يوجد نص في الحافظة لكنه لا يحتوي على رابط HTTP/HTTPS."
                                    else "الحافظة لا تحتوي على روابط حالياً.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    HomeCardId.QUICK_STATS -> item(key = cardId.name) {
                        val completedCount = downloads.count { it.status == DownloadStatus.COMPLETED }
                        val activeCount = downloads.count {
                            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                        }
                        SectionCard(
                            title = "إحصاءات مختصرة",
                            icon = Icons.Default.Analytics,
                            headerAction = {
                                TextButton(onClick = { onOpenTool("stats") }) {
                                    Text("التفاصيل")
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatPill("مكتملة", completedCount.toString(), Modifier.weight(1f))
                                StatPill("جارية", activeCount.toString(), Modifier.weight(1f))
                                StatPill("مكتبتي", libraryMedia.size.toString(), Modifier.weight(1f))
                                StatPill("مشروعات", projects.size.toString(), Modifier.weight(1f))
                            }
                        }
                    }

                    HomeCardId.STORAGE_SUMMARY -> item(key = cardId.name) {
                        SectionCard(
                            title = "مساحة التخزين",
                            icon = Icons.Default.Storage,
                            headerAction = {
                                TextButton(
                                    onClick = viewModel::clearTempCache,
                                    modifier = Modifier.testTag("clear_temp_cache_button")
                                ) {
                                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تنظيف المؤقت")
                                }
                            }
                        ) {
                            val summary = storage
                            if (summary == null) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(
                                    progress = { summary.usedFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "المتاح على الجهاز: ${Formatters.formatBytes(summary.freeDeviceBytes)} من أصل ${Formatters.formatBytes(summary.totalDeviceBytes)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "التنزيلات: ${Formatters.formatBytes(summary.appDownloadsBytes)} • التصدير: ${Formatters.formatBytes(summary.appExportsBytes)} • المؤقت: ${Formatters.formatBytes(summary.appCacheBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    HomeCardId.ACTIVE_DOWNLOADS -> item(key = cardId.name) {
                        val activeList = downloads.filter {
                            it.status == DownloadStatus.DOWNLOADING ||
                                it.status == DownloadStatus.QUEUED ||
                                it.status == DownloadStatus.PAUSED
                        }
                        SectionCard(
                            title = "التنزيلات الجارية",
                            icon = Icons.Default.Download,
                            headerAction = {
                                TextButton(onClick = onOpenDownloads) { Text("عرض الكل") }
                            }
                        ) {
                            if (activeList.isEmpty()) {
                                EmptyStatePanel(
                                    icon = Icons.Default.Download,
                                    title = "لا توجد تنزيلات جارية",
                                    message = "حلّل رابطاً مباشراً لبدء التنزيل في الخلفية."
                                )
                            } else {
                                activeList.take(3).forEach { task ->
                                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = task.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = if (task.status == DownloadStatus.DOWNLOADING) Formatters.formatSpeed(task.speedBytesPerSec) else "متوقف/في الانتظار",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        if (task.totalBytes > 0L) {
                                            LinearProgressIndicator(
                                                progress = { task.progressFraction },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        } else {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeCardId.RECENT_LINKS -> item(key = cardId.name) {
                        SectionCard(
                            title = "الروابط الحديثة",
                            icon = Icons.Default.History,
                            headerAction = {
                                if (recentLinks.isNotEmpty()) {
                                    TextButton(onClick = viewModel::clearRecentLinks) { Text("مسح") }
                                }
                            }
                        ) {
                            if (recentLinks.isEmpty()) {
                                Text(
                                    text = "لم يتم تحليل روابط بعد.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                recentLinks.take(4).forEach { link ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                viewModel.updateLinkInput(link.url)
                                                viewModel.analyzeCurrentLink()
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(link.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                text = "${Formatters.wrapLtr(link.url)} • ${Formatters.formatRelativeArabic(link.createdAtMs)}",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { viewModel.deleteRecentLink(link.id) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الرابط")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeCardId.RECENT_VIDEOS -> item(key = cardId.name) {
                        val videos = libraryMedia.filter { it.mediaType == MediaType.VIDEO }.take(4)
                        SectionCard(
                            title = "آخر الفيديوهات",
                            icon = Icons.Default.PlayCircle,
                            headerAction = {
                                TextButton(onClick = onOpenLibrary) { Text("المكتبة") }
                            }
                        ) {
                            if (videos.isEmpty()) {
                                Text(
                                    text = "لا توجد فيديوهات مكتشفة في مساحة العمل حتى الآن.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                videos.forEach { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenPlayer(item.uriString, item.title, false) }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                text = "${Formatters.formatBytes(item.sizeBytes)} ${if (item.durationMs > 0) "• ${Formatters.formatDurationMs(item.durationMs)}" else ""}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeCardId.TOOL_SHORTCUTS -> item(key = cardId.name) {
                        SectionCard(
                            title = "اختصارات الأدوات",
                            icon = Icons.Default.AutoAwesome
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AssistChip(
                                    onClick = { onOpenTool("inbox") },
                                    label = { Text("صندوق الروابط الذكي") },
                                    leadingIcon = { Icon(Icons.Default.Inbox, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("batch") },
                                    label = { Text("التنزيل الجماعي") },
                                    leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("video") },
                                    label = { Text("قص الفيديو") },
                                    leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("audio") },
                                    label = { Text("استوديو الصوت") },
                                    leadingIcon = { Icon(Icons.Default.GraphicEq, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("photo") },
                                    label = { Text("استوديو الصور") },
                                    leadingIcon = { Icon(Icons.Default.PhotoFilter, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("subtitle") },
                                    label = { Text("الترجمات") },
                                    leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("ai") },
                                    label = { Text("التفكير العميق AI") },
                                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) }
                                )
                                AssistChip(
                                    onClick = { onOpenTool("projects") },
                                    label = { Text("المشروعات") },
                                    leadingIcon = { Icon(Icons.Default.FolderCopy, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = Formatters.wrapLtr(value),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
