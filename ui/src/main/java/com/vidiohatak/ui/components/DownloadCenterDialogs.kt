package com.vidiohatak.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadErrorLogEntry
import com.vidiohatak.domain.DownloadSchedulerConfig

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadSchedulerDialog(
    currentConfig: DownloadSchedulerConfig,
    onDismiss: () -> Unit,
    onSave: (DownloadSchedulerConfig) -> Unit
) {
    var draft by remember(currentConfig) { mutableStateOf(currentConfig) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Schedule, contentDescription = null) },
        title = { Text("مجدول وقواعد التنزيلات") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Wifi, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Wi-Fi فقط", fontWeight = FontWeight.SemiBold)
                            Text("تأجيل التنزيل حتى الاتصال بشبكة Wi-Fi", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Switch(
                        checked = draft.wifiOnly,
                        onCheckedChange = {
                            draft = draft.copy(
                                wifiOnly = it,
                                allowCellular = if (it) false else draft.allowCellular
                            )
                        },
                        modifier = Modifier.testTag("scheduler_wifi_only_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CellTower, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("السماح ببيانات الهاتف", fontWeight = FontWeight.SemiBold)
                            Text("السماح بالتنزيل عبر شبكة الجوال", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Switch(
                        checked = draft.allowCellular && !draft.wifiOnly,
                        onCheckedChange = {
                            draft = draft.copy(
                                allowCellular = it,
                                wifiOnly = if (it) false else draft.wifiOnly
                            )
                        },
                        modifier = Modifier.testTag("scheduler_allow_cellular_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("طلب الموافقة قبل استهلاك البيانات", fontWeight = FontWeight.SemiBold)
                        Text("تنبيهك عند بدء التنزيل على شبكة مقيدة", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = draft.askBeforeCellular,
                        enabled = !draft.wifiOnly && draft.allowCellular,
                        onCheckedChange = { draft = draft.copy(askBeforeCellular = it) },
                        modifier = Modifier.testTag("scheduler_ask_cellular_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("تأجيل عند انخفاض البطارية", fontWeight = FontWeight.SemiBold)
                            Text("حماية البطارية بإيقاف الجدولة عند الانخفاض", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Switch(
                        checked = draft.deferOnLowBattery,
                        onCheckedChange = { draft = draft.copy(deferOnLowBattery = it) },
                        modifier = Modifier.testTag("scheduler_low_battery_switch")
                    )
                }

                HorizontalDivider()

                Text("عدد المهام المتزامنة", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { count ->
                        FilterChip(
                            selected = draft.maxConcurrentDownloads == count,
                            onClick = { draft = draft.copy(maxConcurrentDownloads = count) },
                            label = { Text(Formatters.wrapLtr("$count")) }
                        )
                    }
                }

                Text("الحد الأدنى للمساحة الحرة الآمنة", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 200, 500, 1024).forEach { mb ->
                        FilterChip(
                            selected = draft.minFreeStorageMb == mb,
                            onClick = { draft = draft.copy(minFreeStorageMb = mb) },
                            label = { Text(Formatters.wrapLtr("$mb MB")) }
                        )
                    }
                }

                Text("عدد محاولات إعادة المحاولة الذكية", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 1, 3, 5).forEach { retries ->
                        FilterChip(
                            selected = draft.maxRetryCount == retries,
                            onClick = { draft = draft.copy(maxRetryCount = retries) },
                            label = { Text(if (retries == 0) "بدون" else Formatters.wrapLtr("$retries")) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(draft)
                    onDismiss()
                },
                modifier = Modifier.testTag("scheduler_save_button")
            ) {
                Text("حفظ القواعد")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
fun DownloadErrorLogDialog(
    logs: List<DownloadErrorLogEntry>,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("سجل أخطاء التنزيل (${logs.size})") },
        text = {
            if (logs.isEmpty()) {
                Text("لا توجد أخطاء مسجلة حالياً.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs, key = { it.id }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(entry.taskTitle, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = entry.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    entry.httpCode?.let { code ->
                                        AssistChip(onClick = {}, label = { Text(Formatters.wrapLtr("HTTP $code")) })
                                    }
                                    AssistChip(
                                        onClick = {},
                                        label = { Text(if (entry.isPermanent) "خطأ دائم" else "محاولة ${entry.retryAttempt}") }
                                    )
                                    AssistChip(
                                        onClick = {},
                                        label = { Text(Formatters.formatRelativeArabic(entry.timestampMs)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClearLogs) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("مسح السجل")
                }
            }
        }
    )
}

@Composable
fun CellularConsentDialog(
    actionDescription: String,
    onProceedCellular: () -> Unit,
    onSwitchToWifiOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CellTower, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("تنبيه استهلاك بيانات الهاتف") },
        text = {
            Text(
                "أنت متصل حالياً بشبكة بيانات الهاتف المقيدة.\n\nالعملية المطلوبة: $actionDescription.\nهل ترغب في المتابعة الآن أم تأجيل المهام حتى يتصل الجهاز بشبكة Wi-Fi؟"
            )
        },
        confirmButton = {
            Button(
                onClick = onProceedCellular,
                modifier = Modifier.testTag("cellular_proceed_button")
            ) {
                Text("المتابعة الآن")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onSwitchToWifiOnly,
                    modifier = Modifier.testTag("cellular_defer_wifi_button")
                ) {
                    Text("Wi-Fi فقط")
                }
                TextButton(onClick = onDismiss) {
                    Text("إلغاء")
                }
            }
        }
    )
}
