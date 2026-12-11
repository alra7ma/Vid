package com.vidiohatak.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.settings.SettingsViewModel
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.MainAppViewModel
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectsScreen(
    viewModel: MainAppViewModel,
    onPlayOutput: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val projects by viewModel.projects.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "المشروعات", onBack = onBack) }
        if (projects.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.FolderCopy,
                    title = "لا توجد مشروعات محفوظة",
                    message = "كل عملية قص فيديو أو صوت أو تعديل صورة أو خطة AI تُحفظ هنا تلقائياً."
                )
            }
        } else {
            items(projects, key = { it.id }) { project ->
                SectionCard(
                    title = project.name,
                    subtitle = "${project.type.labelAr} • ${Formatters.formatRelativeArabic(project.updatedAtMs)}",
                    icon = Icons.Default.FolderCopy,
                    headerAction = {
                        IconButton(onClick = { viewModel.deleteProject(project.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف المشروع")
                        }
                    }
                ) {
                    if (project.notes.isNotBlank()) {
                        Text(
                            text = project.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4
                        )
                    }
                    project.outputUri?.let { outUri ->
                        if (project.type == ProjectType.VIDEO || project.type == ProjectType.AUDIO) {
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { onPlayOutput(outUri, project.name, project.type == ProjectType.AUDIO) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("تشغيل المخرجات")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatsScreen(
    viewModel: MainAppViewModel,
    mediaInspector: MediaInspector,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val links by viewModel.recentLinks.collectAsStateWithLifecycle()
    val media by viewModel.libraryMedia.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val storage by viewModel.storageSummary.collectAsStateWithLifecycle()
    val codecs = remember(mediaInspector) { mediaInspector.inspectHardwareCodecs() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "الإحصاءات والتخزين والعتاد", onBack = onBack) }
        item {
            SectionCard(title = "ملخص النشاط الفعلي", icon = Icons.Default.Analytics) {
                Text("إجمالي الروابط المحللة: ${Formatters.wrapLtr(links.size.toString())}")
                Text("التنزيلات المكتملة: ${Formatters.wrapLtr(downloads.count { it.status == DownloadStatus.COMPLETED }.toString())}")
                Text("ملفات المكتبة المكتشفة: ${Formatters.wrapLtr(media.size.toString())}")
                Text("المشروعات المحفوظة: ${Formatters.wrapLtr(projects.size.toString())}")
            }
        }
        storage?.let { sum ->
            item {
                SectionCard(title = "تحليل المساحة", icon = Icons.Default.Analytics) {
                    Text("المساحة الكلية: ${Formatters.formatBytes(sum.totalDeviceBytes)}")
                    Text("المساحة المتاحة: ${Formatters.formatBytes(sum.freeDeviceBytes)}")
                    Text("مجلد التنزيلات: ${Formatters.formatBytes(sum.appDownloadsBytes)}")
                    Text("مجلد التصدير والترجمات: ${Formatters.formatBytes(sum.appExportsBytes)}")
                    Text("الملفات المؤقتة: ${Formatters.formatBytes(sum.appCacheBytes)}")
                }
            }
        }
        item {
            SectionCard(title = "قدرات ترميز العتاد (MediaCodec)", icon = Icons.Default.Analytics) {
                Text("مفككات الفيديو المتاحة: ${if (codecs.first.isEmpty()) "قياسية" else Formatters.wrapLtr(codecs.first.joinToString())}")
                Spacer(Modifier.height(6.dp))
                Text("مشغلات ترميز الفيديو المتاحة: ${if (codecs.second.isEmpty()) "قياسية" else Formatters.wrapLtr(codecs.second.joinToString())}")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupAndSecurityScreen(
    viewModel: MainAppViewModel,
    managementViewModel: ManagementEcosystemViewModel? = null,
    onOpenPrivateVault: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val backups by viewModel.backups.collectAsStateWithLifecycle()
    var encryptWithKeystore by remember { mutableStateOf(true) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) viewModel.createBackup(uri, encryptWithKeystore)
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.restoreBackup(uri)
    }

    val syncFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            managementViewModel?.backupToSafFolder(treeUri, encryptWithKeystore)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "النسخ الاحتياطي والأمان", onBack = onBack) }
        item {
            SectionCard(
                title = "نطاق النسخ والاستعادة (بيانات المكتبة مقابل الوسائط)",
                subtitle = "توضيح مهم قبل الاستعادة",
                icon = Icons.Default.Backup
            ) {
                Text(
                    com.vidiohatak.backup.BackupManager.RESTORE_SCOPE_EXPLANATION_AR,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard(
                title = "حماية Android Keystore AES-256-GCM",
                subtitle = if (viewModel.isKeystoreReady()) "مفتاح التشفير العتادي جاهز للعمل" else "التشفير المحلي مفعل",
                icon = Icons.Default.Security
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تشفير النسخة الاحتياطية عبر Keystore")
                    Switch(checked = encryptWithKeystore, onCheckedChange = { encryptWithKeystore = it })
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val ext = if (encryptWithKeystore) "vhbak" else "json"
                            createBackupLauncher.launch("vidiohatak_backup_${System.currentTimeMillis()}.$ext")
                        },
                        modifier = Modifier.testTag("export_backup_saf_button")
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تصدير نسخة عبر SAF")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.createBackup(null, encryptWithKeystore) },
                        modifier = Modifier.testTag("save_local_backup_button")
                    ) {
                        Text("حفظ نسخة محلية")
                    }
                    if (managementViewModel != null) {
                        FilledTonalButton(onClick = { syncFolderLauncher.launch(null) }) {
                            Text("حفظ لمجلد سحابي/خارجي (SAF)")
                        }
                    }
                    OutlinedButton(
                        onClick = { restoreBackupLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.testTag("restore_backup_button")
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("استعادة من ملف")
                    }
                    OutlinedButton(onClick = onOpenPrivateVault) {
                        Text("فتح الخزنة الخاصة (Vault)")
                    }
                }
            }
        }
        items(backups, key = { it.id }) { rec ->
            SectionCard(
                title = rec.fileName,
                subtitle = "${if (rec.encrypted) "مشفرة AES-GCM" else "JSON"} • ${Formatters.formatBytes(rec.sizeBytes)} • ${rec.itemCount} عنصر"
            ) {
                Text(Formatters.formatRelativeArabic(rec.createdAtMs), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun AutomationScreen(
    viewModel: MainAppViewModel,
    onOpenWorkflowRecipes: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val rules by viewModel.automationRules.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "الأتمتة والمهام المجدولة", onBack = onBack) }
        item {
            SectionCard(
                title = "وصفات سير العمل الجماعية (Workflow Recipes)",
                subtitle = "سلاسل خطوات قابلة للتشغيل على عدة ملفات بعد تأكيدك",
                icon = Icons.Default.Tune
            ) {
                Button(onClick = onOpenWorkflowRecipes) {
                    Text("فتح وصفات سير العمل")
                }
            }
        }
        items(rules, key = { it.id }) { rule ->
            SectionCard(title = rule.title, subtitle = rule.description, icon = Icons.Default.Schedule) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = rule.lastRunMs?.let { "آخر تشغيل: ${Formatters.formatRelativeArabic(it)}" } ?: "لم يُشغّل بعد",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = { viewModel.toggleAutomationRule(rule.id, it) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { viewModel.runAutomationRuleNow(rule.id) }) {
                    Text("تشغيل الآن")
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(
    viewModel: MainAppViewModel,
    notificationManager: AppNotificationManager,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    var hasPermission by remember { mutableStateOf(notificationManager.hasNotificationPermission()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "الإشعارات", onBack = onBack) }
        if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                SectionCard(title = "تفعيل إشعارات النظام", icon = Icons.Default.Notifications) {
                    Text("اسمح بالإشعارات لتنبيهك فور اكتمال التنزيلات أو معالجة الاستوديو.")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("السماح بالإشعارات")
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = viewModel::markAllNotificationsRead) { Text("تحديد الكل كمقروء") }
                TextButton(onClick = viewModel::clearNotifications) { Text("مسح السجل") }
            }
        }
        if (notifications.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.Notifications,
                    title = "لا توجد إشعارات",
                    message = "ستظهر هنا تنبيهات التنزيل والمعالجة والأتمتة."
                )
            }
        } else {
            items(notifications, key = { it.id }) { item ->
                SectionCard(
                    title = item.title,
                    subtitle = "${item.category} • ${Formatters.formatRelativeArabic(item.createdAtMs)}"
                ) {
                    Text(item.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val prefs by settingsViewModel.preferences.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { SubScreenHeader(title = "إعدادات المظهر والتطبيق", onBack = onBack) }

        item {
            SectionCard(title = "وضع السطوع", icon = Icons.Default.Palette) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.LIGHT,
                        onClick = { settingsViewModel.setThemeMode(ThemeMode.LIGHT) },
                        label = { Text("الوضع الفاتح") },
                        modifier = Modifier.testTag("theme_light_chip")
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.DARK,
                        onClick = { settingsViewModel.setThemeMode(ThemeMode.DARK) },
                        label = { Text("الوضع الداكن") },
                        modifier = Modifier.testTag("theme_dark_chip")
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.SYSTEM,
                        onClick = { settingsViewModel.setThemeMode(ThemeMode.SYSTEM) },
                        label = { Text("تلقائي حسب النظام") },
                        modifier = Modifier.testTag("theme_system_chip")
                    )
                }
            }
        }

        item {
            SectionCard(title = "لوحة الألوان", icon = Icons.Default.Palette) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorPaletteId.entries.forEach { palette ->
                        FilterChip(
                            selected = prefs.paletteId == palette,
                            onClick = { settingsViewModel.setColorPalette(palette) },
                            label = { Text(palette.displayNameAr) }
                        )
                    }
                }
            }
        }

        item {
            SectionCard(title = "حجم الخط وإمكانية الوصول", icon = Icons.Default.Tune) {
                Text("مقياس الخط الحالي: ${Formatters.wrapLtr("${(prefs.fontScale * 100).toInt()}%")}")
                Slider(
                    value = prefs.fontScale.takeIf { it.isFinite() }?.coerceIn(0.85f, 1.35f) ?: 1.0f,
                    onValueChange = settingsViewModel::setFontScale,
                    valueRange = 0.85f..1.35f,
                    modifier = Modifier.testTag("font_scale_slider")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تعزيز قارئ الشاشة (TalkBack)", fontWeight = FontWeight.SemiBold)
                        Text(
                            "إظهار وصف صوتي وإرشادات وصول أوضح للعناصر التفاعلية",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.screenReaderBoost,
                        onCheckedChange = settingsViewModel::setScreenReaderBoost
                    )
                }
            }
        }

        item {
            SectionCard(
                title = "تخصيص الصفحة الرئيسية",
                subtitle = "إظهار وإخفاء البطاقات وترتيبها",
                icon = Icons.Default.Tune,
                headerAction = {
                    TextButton(onClick = settingsViewModel::resetHomeLayout) { Text("استعادة الافتراضي") }
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    prefs.homeCardOrder.forEachIndexed { idx, card ->
                        val isVisible = card in prefs.visibleHomeCards
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(card.titleAr, modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = { settingsViewModel.moveHomeCard(card, moveUp = true) },
                                enabled = idx > 0
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "تحريك للأعلى")
                            }
                            IconButton(
                                onClick = { settingsViewModel.moveHomeCard(card, moveUp = false) },
                                enabled = idx < prefs.homeCardOrder.lastIndex
                            ) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "تحريك للأسفل")
                            }
                            Switch(
                                checked = isVisible,
                                onCheckedChange = { settingsViewModel.toggleHomeCard(card, it) }
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "ذكاء الحافظة والروابط (Clipboard Intelligence)",
                subtitle = "يعمل عند فتح التطبيق أو العودة إليه دون مراقبة سرية في الخلفية",
                icon = Icons.Default.ContentPaste
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ClipboardMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.clipboardMode == mode,
                            onClick = { settingsViewModel.setClipboardMode(mode) },
                            label = { Text(mode.labelAr) },
                            modifier = Modifier.testTag("clipboard_mode_${mode.name}")
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = prefs.clipboardMode.descriptionAr,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("موافقة مسبقة للتنزيل التلقائي", fontWeight = FontWeight.SemiBold)
                        Text(
                            "تسمح بالتنزيل التلقائي فقط للروابط المباشرة الآمنة عند تفعيل وضع التنزيل التلقائي",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.autoDownloadConsentGranted,
                        onCheckedChange = settingsViewModel::setAutoDownloadConsent,
                        modifier = Modifier.testTag("auto_download_consent_switch")
                    )
                }
            }
        }

        item {
            val scheduler = prefs.schedulerConfig
            SectionCard(
                title = "جدولة التنزيلات والشبكة (Download Scheduler)",
                subtitle = "التحكم في Wi-Fi والبيانات والتنفيذ المتزامن وإعادة المحاولة",
                icon = Icons.Default.Schedule
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("التنزيل عبر Wi-Fi فقط")
                    Switch(
                        checked = scheduler.wifiOnly,
                        onCheckedChange = { checked ->
                            settingsViewModel.setDownloadSchedulerConfig(
                                scheduler.copy(
                                    wifiOnly = checked,
                                    allowCellular = if (checked) false else scheduler.allowCellular
                                )
                            )
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("السماح ببيانات الهاتف")
                    Switch(
                        checked = scheduler.allowCellular && !scheduler.wifiOnly,
                        onCheckedChange = { checked ->
                            settingsViewModel.setDownloadSchedulerConfig(
                                scheduler.copy(
                                    allowCellular = checked,
                                    wifiOnly = if (checked) false else scheduler.wifiOnly
                                )
                            )
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("طلب الموافقة قبل استهلاك البيانات")
                    Switch(
                        checked = scheduler.askBeforeCellular,
                        enabled = !scheduler.wifiOnly && scheduler.allowCellular,
                        onCheckedChange = {
                            settingsViewModel.setDownloadSchedulerConfig(scheduler.copy(askBeforeCellular = it))
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تأجيل المهام عند انخفاض البطارية")
                    Switch(
                        checked = scheduler.deferOnLowBattery,
                        onCheckedChange = {
                            settingsViewModel.setDownloadSchedulerConfig(scheduler.copy(deferOnLowBattery = it))
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "الحد الأقصى للتنزيلات المتزامنة: ${Formatters.wrapLtr(scheduler.maxConcurrentDownloads.toString())}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..4).forEach { count ->
                        FilterChip(
                            selected = scheduler.maxConcurrentDownloads == count,
                            onClick = {
                                settingsViewModel.setDownloadSchedulerConfig(
                                    scheduler.copy(maxConcurrentDownloads = count)
                                )
                            },
                            label = { Text(Formatters.wrapLtr(count.toString())) }
                        )
                    }
                }
            }
        }
    }
}
