package com.vidiohatak.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DuplicateGroup
import com.vidiohatak.domain.DuplicateMatchType
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.MediaType
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.MediaThumbnailBox
import com.vidiohatak.ui.viewmodel.LibraryAndPlayerViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DuplicateIntelligenceScreen(
    libraryViewModel: LibraryAndPlayerViewModel,
    onPlayMedia: (uri: String, title: String, isAudio: Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val groups by libraryViewModel.duplicateGroups.collectAsStateWithLifecycle()
    val isScanning by libraryViewModel.isScanningDuplicates.collectAsStateWithLifecycle()
    var pendingDeleteItem by remember { mutableStateOf<EnrichedMediaItem?>(null) }

    LaunchedEffect(Unit) {
        if (groups.isEmpty() && !isScanning) {
            libraryViewModel.scanDuplicates()
        }
    }

    pendingDeleteItem?.let { candidate ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            title = { Text("تأكيد حذف النسخة المكررة", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("هل تريد حذف هذا الملف نهائياً؟ لا يقوم التطبيق بالحذف التلقائي أبداً.")
                    Text("الاسم: ${candidate.media.title}", fontWeight = FontWeight.SemiBold)
                    Text("الحجم: ${Formatters.formatBytes(candidate.media.sizeBytes)}")
                    Text("المجلد: ${candidate.metadata.folderName}")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        libraryViewModel.deleteDuplicateCopy(candidate)
                        pendingDeleteItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_duplicate_button")
                ) {
                    Text("حذف نهائي")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }) { Text("تراجع") }
            }
        )
    }

    val totalSavings = remember(groups) { groups.sumOf { it.potentialSavingsBytes } }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SubScreenHeader(title = "ذكاء التكرار (Duplicate Intelligence)", onBack = onBack)
            }

            item {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("فحص البصمة الرقمية والتشابه البصري", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "المجموعات المكتشفة: ${groups.size} • مساحة قابلة للتوفير: ${Formatters.formatBytes(totalSavings)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Button(
                                onClick = libraryViewModel::scanDuplicates,
                                enabled = !isScanning,
                                modifier = Modifier.testTag("duplicates_rescan_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isScanning) "جارٍ الفحص..." else "إعادة الفحص")
                            }
                        }
                        if (isScanning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = "تنبيه أمان: لا يتم حذف أي ملف تلقائياً. نعرض المقارنة والتوصية بالإبقاء على النسخة الأعلى جودة والأدق ثم ننتظر تأكيدك.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!isScanning && groups.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.VerifiedUser,
                        title = "لا توجد ملفات مكررة أو متشابهة",
                        message = "كل الملفات المفهرسة حالياً فريدة من حيث البصمة الرقمية والخصائص البصرية."
                    )
                }
            } else {
                items(groups, key = { it.id }) { group ->
                    DuplicateGroupCard(
                        group = group,
                        onPlay = { item ->
                            onPlayMedia(item.media.uriString, item.media.title, item.media.mediaType == MediaType.AUDIO)
                        },
                        onRequestDelete = { item -> pendingDeleteItem = item }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    onPlay: (EnrichedMediaItem) -> Unit,
    onRequestDelete: (EnrichedMediaItem) -> Unit
) {
    ElevatedCard(shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Compare, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(group.matchType.labelAr, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(group.reasonAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when (group.matchType) {
                        DuplicateMatchType.EXACT -> MaterialTheme.colorScheme.errorContainer
                        DuplicateMatchType.DIFFERENT_QUALITY -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = "توفير ${Formatters.formatBytes(group.potentialSavingsBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider()

            group.items.forEach { item ->
                val isKeep = item.media.uriString == group.recommendedKeepUri
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isKeep) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    }
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MediaThumbnailBox(
                                media = item.media,
                                isProjectLinked = item.linkedProjectId != null,
                                modifier = Modifier.size(56.dp),
                                cornerRadius = 10.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.media.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                val details = buildList {
                                    add(Formatters.formatBytes(item.media.sizeBytes))
                                    if (item.effectiveWidth > 0 && item.effectiveHeight > 0) {
                                        add(Formatters.wrapLtr("${item.effectiveWidth}x${item.effectiveHeight}"))
                                    }
                                    if (item.effectiveDurationMs > 0L) add(Formatters.formatDurationMs(item.effectiveDurationMs))
                                    if (item.metadata.bitrateBps > 0) add(Formatters.wrapLtr("${item.metadata.bitrateBps / 1000} kbps"))
                                    add(item.metadata.folderName)
                                }.joinToString(" • ")
                                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isKeep) {
                                AssistChip(
                                    onClick = {},
                                    leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("الأعلى جودة (موصى بالإبقاء)") }
                                )
                            }
                            if (item.media.mediaType == MediaType.VIDEO || item.media.mediaType == MediaType.AUDIO) {
                                OutlinedButton(onClick = { onPlay(item) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("معاينة")
                                }
                            }
                            if (!isKeep) {
                                OutlinedButton(
                                    onClick = { onRequestDelete(item) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("حذف النسخة")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
