package com.vidiohatak.ui.screens.management

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.screens.SubScreenHeader
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivateVaultScreen(
    viewModel: ManagementEcosystemViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val status by viewModel.vaultStatus.collectAsStateWithLifecycle()
    val entries by viewModel.vaultEntries.collectAsStateWithLifecycle()

    var pinInput by remember { mutableStateOf("") }

    val visualPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.importUriIntoVault(uri)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importUriIntoVault(uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "الخزنة الخاصة المشفرة (AES-256-GCM)", onBack = onBack) }

        if (!status.isPinConfigured || !status.isUnlocked) {
            item {
                SectionCard(
                    title = if (!status.isPinConfigured) "تعيين رمز PIN لحماية الخزنة" else "الخزنة مقفلة",
                    subtitle = "الملفات داخل الخزنة تُشفّر عبر AES-256-GCM وتُخفى تماماً عن المكتبة العامة (.nomedia)",
                    icon = Icons.Default.Lock
                ) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text(if (!status.isPinConfigured) "أدخل رمز PIN (4+ أرقام)" else "أدخل رمز PIN لفتح الخزنة") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_pin_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (!status.isPinConfigured) {
                                    viewModel.setupVaultPin(pinInput)
                                } else {
                                    viewModel.unlockVaultWithPin(pinInput)
                                }
                                pinInput = ""
                            },
                            modifier = Modifier.testTag("vault_pin_submit_button")
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (!status.isPinConfigured) "حفظ الرمز وفتح الخزنة" else "فتح الخزنة")
                        }
                        if (status.isPinConfigured && status.isBiometricEnabled && status.isBiometricAvailableOnDevice && activity != null) {
                            FilledTonalButton(
                                onClick = { viewModel.unlockVaultWithBiometric(activity) },
                                modifier = Modifier.testTag("vault_biometric_button")
                            ) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("فتح بالبصمة")
                            }
                        }
                    }
                }
            }
        } else {
            item {
                SectionCard(
                    title = "الخزنة مفتوحة الآن",
                    subtitle = "إجمالي العناصر: ${Formatters.wrapLtr(status.entriesCount.toString())} • الحجم المشفر: ${Formatters.formatBytes(status.totalEncryptedBytes)}",
                    icon = Icons.Default.LockOpen,
                    headerAction = {
                        OutlinedButton(
                            onClick = viewModel::lockVaultNow,
                            modifier = Modifier.testTag("vault_lock_now_button")
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("قفل الآن")
                        }
                    }
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                visualPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            modifier = Modifier.testTag("vault_add_visual_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إضافة فيديو أو صورة (تشفير)")
                        }
                        FilledTonalButton(
                            onClick = { documentPickerLauncher.launch(arrayOf("audio/*", "video/*", "image/*")) },
                            modifier = Modifier.testTag("vault_add_audio_button")
                        ) {
                            Text("إضافة ملف صوتي / آخر")
                        }
                    }
                }
            }

            item {
                SectionCard(
                    title = "إعدادات الأمان والخصوصية",
                    icon = Icons.Default.VisibilityOff
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل بصمة الإصبع وقفل النظام", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (status.isBiometricAvailableOnDevice) "مستشعر البصمة جاهز على هذا الهاتف"
                                else "غير متاح أو غير مفعّل في إعدادات الهاتف",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = status.isBiometricEnabled,
                            enabled = status.isBiometricAvailableOnDevice,
                            onCheckedChange = viewModel::toggleVaultBiometric
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إخفاء التفاصيل في الإشعارات", fontWeight = FontWeight.SemiBold)
                            Text(
                                "عدم إظهار أسماء أو معاينات الملفات الحساسة في شريط الإشعارات",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = status.hideDetailsInNotifications,
                            onCheckedChange = viewModel::toggleHideNotificationDetails
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("مهلة القفل التلقائي عند الخروج للخلفية:", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "فوري", 1 to "دقيقة", 2 to "دقيقتان", 5 to "5 دقائق").forEach { (min, label) ->
                            FilterChip(
                                selected = status.autoLockMinutes == min,
                                onClick = { viewModel.setVaultAutoLockMinutes(min) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            if (entries.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Lock,
                        title = "الخزنة فارغة",
                        message = "أضف فيديوهات أو صوراً أو صوتيات لتشفيرها محلياً بـ AES-256-GCM وإخفائها عن المعرض العام."
                    )
                }
            } else {
                items(entries, key = { it.id }) { item ->
                    SectionCard(
                        title = item.originalName,
                        subtitle = "${item.originalMediaType.name} • حجم مشفر: ${Formatters.formatBytes(item.encryptedSizeBytes)}",
                        headerAction = {
                            IconButton(onClick = { viewModel.deleteVaultEntry(item.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "حذف من الخزنة")
                            }
                        }
                    ) {
                        OutlinedButton(onClick = { viewModel.exportVaultEntryOut(item.id, item.originalName) }) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("فك التشفير وإخراج للمصدر")
                        }
                    }
                }
            }
        }
    }
}
