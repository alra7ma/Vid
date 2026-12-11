package com.vidiohatak.ui.screens.management

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.CapabilityAvailabilityStatus
import com.vidiohatak.domain.ExtensionPackSpec
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.screens.SubScreenHeader
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartSharingAndLanScreen(
    viewModel: ManagementEcosystemViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val lanState by viewModel.lanState.collectAsStateWithLifecycle()
    val qrBitmap by viewModel.lanQrBitmap.collectAsStateWithLifecycle()
    val usbItems by viewModel.usbScannedItems.collectAsStateWithLifecycle()

    val addLanFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.addLocalFileToLan(uri)
    }

    val usbTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.scanUsbTree(uri)
    }

    lanState.pendingApproval?.let { req ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("طلب اتصال من الشبكة المحلية") },
            text = {
                Text("يحاول جهاز بعنوان (${Formatters.wrapLtr(req.remoteAddress)}) الاتصال ببوابة النقل (${req.requestedAction}). هل توافق؟")
            },
            confirmButton = {
                Button(onClick = { viewModel.approveLanClient(req.remoteAddress) }) { Text("قبول الجهاز") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.rejectLanClient(req.remoteAddress) }) { Text("رفض") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "المشاركة الذكية، النقل المحلي، والبث", onBack = onBack) }

        item {
            SectionCard(
                title = "نقل الشبكة المحلية عبر Wi-Fi (LAN Transfer)",
                subtitle = "يبدأ فقط عند طلبك ويُغلق فور إنهائه — يتطلب موافقتك لقبول أي جهاز",
                icon = Icons.Default.WifiTethering
            ) {
                Text("اسم الجهاز: ${lanState.deviceName}")
                if (lanState.isRunning && lanState.serverUrl != null) {
                    Text(
                        "رابط الجلسة: ${Formatters.wrapLtr(lanState.serverUrl!!)}",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                    qrBitmap?.let { bmp ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "رمز QR لجلسة النقل المحلي",
                                modifier = Modifier.size(180.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!lanState.isRunning) {
                        Button(
                            onClick = viewModel::startLanSession,
                            modifier = Modifier.testTag("start_lan_session_button")
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إنشاء جلسة نقل")
                        }
                    } else {
                        Button(
                            onClick = viewModel::stopLanSession,
                            modifier = Modifier.testTag("stop_lan_session_button")
                        ) {
                            Text("إنهاء الجلسة فوراً")
                        }
                        FilledTonalButton(onClick = { addLanFileLauncher.launch(arrayOf("video/*", "audio/*", "image/*")) }) {
                            Text("إضافة ملف للمشاركة")
                        }
                    }
                }
                if (lanState.sharedFiles.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("الملفات المعروضة للمشاركة:", fontWeight = FontWeight.SemiBold)
                    lanState.sharedFiles.forEach { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${file.name} (${Formatters.formatBytes(file.sizeBytes)})", modifier = Modifier.weight(1f))
                            IconButton(onClick = { viewModel.removeLanSharedFile(file.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "إزالة")
                            }
                        }
                    }
                }
                if (lanState.receivedFiles.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("الملفات المستلمة (${lanState.receivedFiles.size}):", fontWeight = FontWeight.SemiBold)
                    lanState.receivedFiles.forEach { rec ->
                        Text("• ${rec.name} (${Formatters.formatBytes(rec.sizeBytes)})", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "المشاركة النظامية والبث (Android Sharesheet + Cast)",
                subtitle = "يستخدم قائمة المشاركة الرسمية وFileProvider بدون صلاحيات تخزين إضافية",
                icon = Icons.Default.Cast
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = viewModel::openCastSettings) {
                        Icon(Icons.Default.Cast, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("إعدادات البث والشاشات (Cast)")
                    }
                    OutlinedButton(onClick = {
                        val info = lanState.serverUrl ?: "تطبيق فيديوهاتك لإدارة وتحرير الوسائط"
                        viewModel.shareTextViaSystem("مشاركة من فيديوهاتك", info)
                    }) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("مشاركة رابط / ملخص")
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "الاستيراد من USB / وحدة خارجية (SAF)",
                subtitle = "اختر مجلد USB OTG أو بطاقة خارجية عبر محدد النظام الرسمي دون حذف أو تعديل الأصل",
                icon = Icons.Default.Usb
            ) {
                Button(
                    onClick = { usbTreeLauncher.launch(null) },
                    modifier = Modifier.testTag("pick_usb_saf_tree_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("اختيار مجلد خارجي / USB")
                }
            }
        }

        items(usbItems, key = { it.uriString }) { item ->
            SectionCard(
                title = item.name,
                subtitle = "${item.mimeType} • ${Formatters.formatBytes(item.sizeBytes)}"
            ) {
                FilledTonalButton(onClick = { viewModel.importUsbItemToWorkspace(item) }) {
                    Text("استيراد نسخة للتطبيق")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CapabilityCenterScreen(
    viewModel: ManagementEcosystemViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val hw by viewModel.hardwareCapabilities.collectAsStateWithLifecycle()
    val matrix by viewModel.capabilityMatrix.collectAsStateWithLifecycle()
    val packs by viewModel.extensionPacks.collectAsStateWithLifecycle()

    var inspectPackDialog by remember { mutableStateOf<ExtensionPackSpec?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshCapabilities()
    }

    inspectPackDialog?.let { pack ->
        AlertDialog(
            onDismissRequest = { inspectPackDialog = null },
            title = { Text(pack.titleAr) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الحجم المقدر: ${Formatters.wrapLtr("${pack.estimatedSizeMb} MB")}")
                    Text("المساحة الحرة المطلوبة: ${Formatters.wrapLtr("${pack.requiredFreeMb} MB")}")
                    Text("الذاكرة الموصى بها: ${Formatters.wrapLtr("${pack.minimumRamGb} GB RAM")}")
                    Text("الاتصال: ${if (pack.requiresInternetToDownload) "يحتاج إنترنت للتنزيل ثم يعمل محلياً" else "لا يحتاج إنترنت"}")
                    Text("التكلفة: ${pack.costNoticeAr}")
                    Text("التوافق: ${pack.compatibilityNoteAr}")
                    Text("الميزات المشمولة: ${pack.includedFeatures.joinToString("، ")}")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.installExtensionPack(pack)
                        inspectPackDialog = null
                    },
                    enabled = pack.status != CapabilityAvailabilityStatus.INCOMPATIBLE
                ) {
                    Text(if (pack.installedSizeMb > 0) "تحديث / إعادة تجهيز" else "تأكيد التجهيز")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectPackDialog = null }) { Text("إغلاق") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "مركز الإضافات وفحص قدرات الجهاز", onBack = onBack) }

        hw?.let { caps ->
            item {
                SectionCard(
                    title = "تقرير قدرات الهاتف والتوصية المثلى",
                    subtitle = "${caps.deviceModel} • ${caps.androidVersionLabel}",
                    icon = Icons.Default.DeveloperBoard,
                    headerAction = {
                        OutlinedButton(onClick = viewModel::refreshCapabilities) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("إعادة فحص")
                        }
                    }
                ) {
                    Text("المعالج والمعماريات: ${Formatters.wrapLtr("${caps.cpuCores} Cores • ${caps.supportedAbis.joinToString()}")}")
                    Text("الذاكرة (RAM): متاح ${Formatters.wrapLtr("${caps.availableRamMb} MB")} من أصل ${Formatters.wrapLtr("${caps.totalRamMb} MB")}")
                    Text("المساحة الحرة: ${Formatters.wrapLtr("${caps.freeStorageMb} MB")} / ${Formatters.wrapLtr("${caps.totalStorageMb} MB")}")
                    Text("مشفرات العتاد (Encoders): ${if (caps.hwVideoEncoders.isEmpty()) "قياسي" else Formatters.wrapLtr(caps.hwVideoEncoders.joinToString())}")
                    Text("دعم HEVC / AV1: ${if (caps.supportsHevcEncode) "HEVC مدعوم" else "AVC"} • ${if (caps.supportsAv1Decode) "AV1 مدعوم" else "بدون AV1 عتادي"}")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "الإعدادات الموصى بها لجهازك: ${Formatters.wrapLtr("${caps.recommendedMaxResolution} @ ${caps.recommendedFps}fps")} • ${Formatters.wrapLtr("${caps.recommendedThreads} Threads")} • ${caps.recommendedCodec}",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(caps.processingSummaryAr, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item {
            SectionCard(title = "حالة توفر ميزات النظام", icon = Icons.Default.Extension) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    matrix.forEach { item ->
                        Column {
                            Text("${item.title} — [${item.status.labelAr}]", fontWeight = FontWeight.SemiBold)
                            Text(
                                item.reasonAr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "حزم الإضافات السبعة (تنزيل اختياري عند الطلب):",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        items(packs, key = { it.id }) { pack ->
            SectionCard(
                title = pack.titleAr,
                subtitle = "${pack.status.labelAr} • الحجم: ${Formatters.wrapLtr("${pack.estimatedSizeMb} MB")} • يتطلب ${Formatters.wrapLtr("${pack.minimumRamGb} GB RAM")}",
                icon = Icons.Default.CloudDownload
            ) {
                Text(pack.includedFeatures.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text(pack.costNoticeAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { inspectPackDialog = pack },
                    modifier = Modifier.testTag("pack_inspect_${pack.id}")
                ) {
                    Text(if (pack.status == CapabilityAvailabilityStatus.AVAILABLE) "التفاصيل والحالة" else "عرض المتطلبات والتجهيز")
                }
            }
        }
    }
}
