package com.vidiohatak.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.LinkInspectionReport
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.PlatformCapability

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LinkInspectorModal(
    report: LinkInspectionReport,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onDownload: (LinkInspectionReport) -> Unit,
    onOpenQualitySelector: (LinkInspectionReport) -> Unit = onDownload,
    onPlayDirect: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onAnalyzeWithAi: (LinkInspectionReport) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (report.isSecuritySafe) Icons.Default.Shield else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (report.isSecuritySafe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "فاحص الروابط الذكي (Link Inspector)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isLoading) "جاري التحقق من التحويلات والبيانات المتاحة..." else "${report.platform.labelAr} • ${report.contentType.labelAr}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!report.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = report.thumbnailUrl,
                    contentDescription = "صورة الغلاف",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            Text(
                text = report.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            val reportDescription = report.description
            if (!reportDescription.isNullOrBlank()) {
                Text(
                    text = reportDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(onClick = {}, label = { Text(report.platform.labelAr) })
                AssistChip(onClick = {}, label = { Text(report.contentType.labelAr) })
                if (report.isShortLink) {
                    AssistChip(onClick = {}, label = { Text("رابط مختصر / محوّل") })
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(if (report.isSecuritySafe) "نطاق موثوق" else "مرفوض أمنياً")
                    },
                    leadingIcon = {
                        Icon(
                            if (report.isSecuritySafe) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                report.httpStatusCode?.let { code ->
                    AssistChip(onClick = {}, label = { Text(Formatters.wrapLtr("HTTP $code")) })
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("التفاصيل التقنية والأمنية", fontWeight = FontWeight.SemiBold)
                    Text("النطاق: ${Formatters.wrapLtr(report.domain.ifBlank { "غير متاح" })}", style = MaterialTheme.typography.bodySmall)
                    Text("الرابط النهائي: ${Formatters.wrapLtr(report.finalUrl)}", style = MaterialTheme.typography.bodySmall)
                    Text("الصلاحية: ${if (report.isValidSyntax && report.isSecuritySafe) "صالح وآمن" else (report.securityNote ?: "غير صالح")}", style = MaterialTheme.typography.bodySmall)
                    Text("قابلية الوصول: ${if (report.isReachable) "متاح" else "غير متاح أو محجوب"}", style = MaterialTheme.typography.bodySmall)
                    Text("التنزيل المباشر: ${if (report.isDirectDownloadable) "مسموح (${Formatters.wrapLtr(report.mimeType)})" else "غير متاح مباشرة"}", style = MaterialTheme.typography.bodySmall)
                    if (report.contentLengthBytes > 0L) {
                        Text("الحجم: ${Formatters.formatBytes(report.contentLengthBytes)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (report.redirectChain.size > 1) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("سلسلة التحويلات (${report.redirectChain.size})", fontWeight = FontWeight.SemiBold)
                        report.redirectChain.forEachIndexed { index, hop ->
                            Text(
                                text = "${Formatters.wrapLtr("${index + 1}. $hop")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            report.youtubeMetadata?.let { yt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("وحدة ذكاء YouTube الرسمية", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("حالة المشاهدة: ${yt.watchState.labelAr}", style = MaterialTheme.typography.bodySmall)
                        yt.channelName?.let {
                            Text("القناة: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        yt.durationSeconds?.let { sec ->
                            Text("المدة: ${Formatters.formatDurationMs(sec * 1000L)}", style = MaterialTheme.typography.bodySmall)
                        }
                        yt.publishDate?.let { date ->
                            Text("تاريخ النشر: ${Formatters.wrapLtr(date)}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("الجودة: ${yt.availableQualitiesSummary}", style = MaterialTheme.typography.bodySmall)
                        Text("المشاهدة دون اتصال: ${yt.officialOfflineGuidance}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            CapabilitySummaryBox(capability = report.capability)

            if (report.restrictions.isNotEmpty() || report.errors.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("القيود والأخطاء المرصودة", fontWeight = FontWeight.SemiBold)
                        }
                        report.errors.forEach { err ->
                            Text("• $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        report.restrictions.forEach { res ->
                            Text("• $res", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            HorizontalDivider()

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (report.isSecuritySafe && report.isDirectDownloadable) {
                    Button(
                        onClick = { onOpenQualitySelector(report) },
                        modifier = Modifier.testTag("inspector_download_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("اختيار الجودة والتنزيل")
                    }
                }
                if (report.isSecuritySafe && report.isDirectDownloadable &&
                    (report.mediaType == MediaType.VIDEO || report.mediaType == MediaType.AUDIO)
                ) {
                    FilledTonalButton(
                        onClick = {
                            onPlayDirect(
                                report.youtubeMetadata?.authorizedDirectMediaUrl ?: report.finalUrl,
                                report.title,
                                report.mediaType == MediaType.AUDIO
                            )
                        },
                        modifier = Modifier.testTag("inspector_play_direct_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تشغيل في المشغل")
                    }
                }
                val officialUrl = report.officialPlaybackUrl ?: report.finalUrl
                if (report.isSecuritySafe && officialUrl.startsWith("http")) {
                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(officialUrl))
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.testTag("inspector_open_official_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فتح رسمياً (${report.platform.labelAr})")
                    }
                }
                if (report.isSecuritySafe) {
                    OutlinedButton(
                        onClick = { onAnalyzeWithAi(report) },
                        modifier = Modifier.testTag("inspector_ai_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تحليل بالذكاء")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
fun CapabilitySummaryBox(capability: PlatformCapability) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("سجل إمكانات ${capability.platform.labelAr}", fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = "التعرف: ${boolAr(capability.canRecognizeLink)} • البيانات العامة: ${boolAr(capability.canFetchPublicMetadata)} • الغلاف: ${boolAr(capability.canShowThumbnail)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "التشغيل الرسمي: ${boolAr(capability.canPlayOfficially)} • التنزيل المباشر الافتراضي: ${boolAr(capability.canDirectDownload)}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "الجودات: ${capability.availableQualitiesDescription}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun boolAr(flag: Boolean): String = if (flag) "متاح" else "مقيّد"
