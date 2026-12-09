package com.vidiohatak.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LinkedFolder
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaType

@Composable
fun LibraryGridMediaCard(
    item: EnrichedMediaItem,
    onPlay: () -> Unit,
    onOpenMetadata: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatchLater: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (item.media.mediaType == MediaType.VIDEO || item.media.mediaType == MediaType.AUDIO) {
                    onPlay()
                } else {
                    onOpenMetadata()
                }
            }
    ) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().height(112.dp)) {
                MediaThumbnailBox(
                    media = item.media,
                    isProjectLinked = item.linkedProjectId != null,
                    modifier = Modifier.fillMaxWidth().height(112.dp),
                    cornerRadius = 18.dp
                )
                if (item.effectiveDurationMs > 0L) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = Formatters.formatDurationMs(item.effectiveDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                item.resolutionLabel?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = Formatters.wrapLtr(res),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (item.metadata.lastPositionMs > 0L && item.effectiveDurationMs > 0L) {
                val frac = (item.metadata.lastPositionMs.toFloat() / item.effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(3.dp))
            }

            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.media.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.categoryName} • ${Formatters.formatBytes(item.media.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = if (item.metadata.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "مفضلة",
                            tint = if (item.metadata.isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onToggleWatchLater, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = if (item.metadata.watchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                            contentDescription = "المشاهدة لاحقاً",
                            tint = if (item.metadata.watchLater) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onOpenMetadata, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = "تصنيف وتفاصيل", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryListMediaCard(
    item: EnrichedMediaItem,
    onPlay: () -> Unit,
    onEditInStudio: (tool: String) -> Unit,
    onOpenMetadata: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onInspect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatchLater: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaThumbnailBox(
                    media = item.media,
                    isProjectLinked = item.linkedProjectId != null,
                    modifier = Modifier.size(64.dp),
                    cornerRadius = 12.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.media.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    val metaLine = buildList {
                        add(item.categoryName)
                        add(Formatters.formatBytes(item.media.sizeBytes))
                        if (item.effectiveDurationMs > 0L) add(Formatters.formatDurationMs(item.effectiveDurationMs))
                        item.resolutionLabel?.let { add(Formatters.wrapLtr(it)) }
                    }.joinToString(" • ")
                    Text(metaLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.metadata.tags.isNotEmpty() || item.sourcePlatform != null) {
                        val subLine = buildList {
                            item.sourcePlatform?.let { add(it.labelAr) }
                            addAll(item.metadata.tags.take(3).map { "#$it" })
                        }.joinToString("  ")
                        Text(subLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (item.metadata.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "مفضلة",
                        tint = if (item.metadata.isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onToggleWatchLater) {
                    Icon(
                        imageVector = if (item.metadata.watchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                        contentDescription = "المشاهدة لاحقاً",
                        tint = if (item.metadata.watchLater) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (item.metadata.lastPositionMs > 0L && item.effectiveDurationMs > 0L) {
                val frac = (item.metadata.lastPositionMs.toFloat() / item.effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.media.mediaType == MediaType.VIDEO || item.media.mediaType == MediaType.AUDIO) {
                    Button(onClick = onPlay) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (item.metadata.lastPositionMs > 2_000L) "متابعة" else "تشغيل")
                    }
                    OutlinedButton(onClick = onAddToPlaylist) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("للقائمة")
                    }
                    OutlinedButton(onClick = onInspect) {
                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("فحص")
                    }
                }
                OutlinedButton(onClick = onOpenMetadata) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("التصنيف")
                }
                when (item.media.mediaType) {
                    MediaType.VIDEO -> FilledTonalButton(onClick = { onEditInStudio("video") }) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("قص")
                    }
                    MediaType.AUDIO -> FilledTonalButton(onClick = { onEditInStudio("audio") }) {
                        Text("استوديو الصوت")
                    }
                    MediaType.IMAGE -> FilledTonalButton(onClick = { onEditInStudio("photo") }) {
                        Text("تعديل الصورة")
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
fun FolderEntryCard(
    folderName: String,
    fileCount: Int,
    linkedFolder: LinkedFolder?,
    onSelectFolder: () -> Unit,
    onUnlinkFolder: (() -> Unit)?
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelectFolder)
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(folderName, fontWeight = FontWeight.Bold)
                Text(
                    text = if (linkedFolder != null) "مجلد مرتبط من الجهاز • $fileCount ملف" else "مجلد داخلي • $fileCount ملف",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (onUnlinkFolder != null) {
                IconButton(onClick = onUnlinkFolder) {
                    Icon(Icons.Default.FolderOff, contentDescription = "إلغاء الربط", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun PlaylistEntryCard(
    playlist: LocalPlaylist,
    onPlayPlaylist: () -> Unit,
    onDeletePlaylist: () -> Unit
) {
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(playlist.name, fontWeight = FontWeight.Bold)
                Text(
                    "${if (playlist.isAudioOnly) "قائمة صوتية" else "قائمة فيديو"} • ${playlist.itemUris.size} عناصر",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = onPlayPlaylist, enabled = playlist.itemUris.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("تشغيل")
            }
            IconButton(onClick = onDeletePlaylist) {
                Icon(Icons.Default.Delete, contentDescription = "حذف القائمة")
            }
        }
    }
}
