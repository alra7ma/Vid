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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryDateRangeFilter
import com.vidiohatak.domain.LibraryQualityFilter
import com.vidiohatak.domain.LibrarySortOption
import com.vidiohatak.domain.LibraryStatusFilter
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.SmartSearchQuery
import com.vidiohatak.media.CategorySuggestion

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartSearchFilterDialog(
    currentQuery: SmartSearchQuery,
    categories: List<MediaCategory>,
    availableFolders: List<String>,
    availableCollections: List<String>,
    onApply: (SmartSearchQuery) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(currentQuery) { mutableStateOf(currentQuery) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الفلاتر المتقدمة والترتيب", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("الترتيب حسب:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibrarySortOption.entries.forEach { opt ->
                        FilterChip(
                            selected = draft.sortOption == opt,
                            onClick = { draft = draft.copy(sortOption = opt) },
                            label = { Text(opt.labelAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("التصنيف:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = draft.categoryId == null,
                        onClick = { draft = draft.copy(categoryId = null) },
                        label = { Text("كل التصنيفات") }
                    )
                    categories.forEach { cat ->
                        FilterChip(
                            selected = draft.categoryId == cat.id,
                            onClick = { draft = draft.copy(categoryId = cat.id) },
                            label = { Text(cat.nameAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("التاريخ:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibraryDateRangeFilter.entries.forEach { range ->
                        FilterChip(
                            selected = draft.dateRange == range,
                            onClick = { draft = draft.copy(dateRange = range) },
                            label = { Text(range.labelAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("الحجم:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val mb = 1024L * 1024L
                    val sizePresets = listOf(
                        Triple("الكل", null, null),
                        Triple("أقل من 10 MB", null, 10L * mb),
                        Triple("10 - 100 MB", 10L * mb, 100L * mb),
                        Triple("أكبر من 100 MB", 100L * mb, null)
                    )
                    sizePresets.forEach { (label, minS, maxS) ->
                        FilterChip(
                            selected = draft.minSizeBytes == minS && draft.maxSizeBytes == maxS,
                            onClick = { draft = draft.copy(minSizeBytes = minS, maxSizeBytes = maxS) },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider()
                Text("المدة الزمنية:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val durPresets = listOf(
                        Triple("الكل", null, null),
                        Triple("قصير (< 5 د)", null, 5 * 60_000L),
                        Triple("متوسط (5-30 د)", 5 * 60_000L, 30 * 60_000L),
                        Triple("طويل (> 30 د)", 30 * 60_000L, null)
                    )
                    durPresets.forEach { (label, minD, maxD) ->
                        FilterChip(
                            selected = draft.minDurationMs == minD && draft.maxDurationMs == maxD,
                            onClick = { draft = draft.copy(minDurationMs = minD, maxDurationMs = maxD) },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider()
                Text("الجودة:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibraryQualityFilter.entries.forEach { q ->
                        FilterChip(
                            selected = draft.qualityFilter == q,
                            onClick = { draft = draft.copy(qualityFilter = q) },
                            label = { Text(q.labelAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("المنصة:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = draft.platform == null,
                        onClick = { draft = draft.copy(platform = null) },
                        label = { Text("كل المنصات") }
                    )
                    listOf(
                        LinkPlatform.YOUTUBE,
                        LinkPlatform.FACEBOOK,
                        LinkPlatform.INSTAGRAM,
                        LinkPlatform.TIKTOK,
                        LinkPlatform.X_TWITTER,
                        LinkPlatform.DIRECT_MEDIA
                    ).forEach { platform ->
                        FilterChip(
                            selected = draft.platform == platform,
                            onClick = { draft = draft.copy(platform = platform) },
                            label = { Text(platform.labelAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("الحالة:", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibraryStatusFilter.entries.forEach { status ->
                        FilterChip(
                            selected = draft.statusFilter == status,
                            onClick = { draft = draft.copy(statusFilter = status) },
                            label = { Text(status.labelAr) }
                        )
                    }
                }

                if (availableFolders.isNotEmpty()) {
                    HorizontalDivider()
                    Text("المجلد:", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = draft.folderFilter == null,
                            onClick = { draft = draft.copy(folderFilter = null) },
                            label = { Text("كل المجلدات") }
                        )
                        availableFolders.forEach { folder ->
                            FilterChip(
                                selected = draft.folderFilter == folder,
                                onClick = { draft = draft.copy(folderFilter = folder) },
                                label = { Text(folder) }
                            )
                        }
                    }
                }

                if (availableCollections.isNotEmpty()) {
                    HorizontalDivider()
                    Text("المجموعة:", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = draft.collectionFilter == null,
                            onClick = { draft = draft.copy(collectionFilter = null) },
                            label = { Text("كل المجموعات") }
                        )
                        availableCollections.forEach { col ->
                            FilterChip(
                                selected = draft.collectionFilter == col,
                                onClick = { draft = draft.copy(collectionFilter = col) },
                                label = { Text(col) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onApply(draft)
                onDismiss()
            }) { Text("تطبيق الفلاتر") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    onReset()
                    onDismiss()
                }) { Text("إعادة ضبط") }
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaMetadataEditorDialog(
    item: EnrichedMediaItem,
    categories: List<MediaCategory>,
    suggestedCategory: CategorySuggestion,
    onCreateCustomCategory: (String) -> Unit,
    onSave: (
        categoryId: String,
        tags: List<String>,
        notes: String,
        collectionName: String?,
        transcriptText: String,
        screenText: String,
        isFavorite: Boolean,
        watchLater: Boolean
    ) -> Unit,
    onInspectCodec: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    var categoryId by remember(item) { mutableStateOf(item.metadata.categoryId) }
    var tags by remember(item) { mutableStateOf(item.metadata.tags) }
    var newTagInput by remember { mutableStateOf("") }
    var newCategoryInput by remember { mutableStateOf("") }
    var showNewCatField by remember { mutableStateOf(false) }
    var notes by remember(item) { mutableStateOf(item.metadata.notes) }
    var collectionName by remember(item) { mutableStateOf(item.metadata.collectionName.orEmpty()) }
    var transcriptText by remember(item) { mutableStateOf(item.metadata.indexedTranscriptText) }
    var screenText by remember(item) { mutableStateOf(item.metadata.indexedScreenText) }
    var isFavorite by remember(item) { mutableStateOf(item.metadata.isFavorite) }
    var watchLater by remember(item) { mutableStateOf(item.metadata.watchLater) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إدارة وتصنيف الملف", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(item.media.title, fontWeight = FontWeight.SemiBold)
                val techLine = buildList {
                    add(Formatters.formatBytes(item.media.sizeBytes))
                    if (item.effectiveDurationMs > 0L) add(Formatters.formatDurationMs(item.effectiveDurationMs))
                    item.resolutionLabel?.let { add(Formatters.wrapLtr(it)) }
                    item.sourcePlatform?.let { add(it.labelAr) }
                }.joinToString(" • ")
                Text(techLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onInspectCodec) {
                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("فحص الترميز")
                    }
                    OutlinedButton(onClick = onAddToPlaylist) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة لقائمة")
                    }
                }

                // Local suggestion chip
                if (suggestedCategory.categoryId != categoryId && suggestedCategory.matchedKeyword != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "اقتراح محلي: ${suggestedCategory.categoryNameAr}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            TextButton(onClick = { categoryId = suggestedCategory.categoryId }) {
                                Text("تطبيق")
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("التصنيف:", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { showNewCatField = !showNewCatField }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("تصنيف خاص")
                    }
                }

                if (showNewCatField) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = newCategoryInput,
                            onValueChange = { newCategoryInput = it },
                            label = { Text("اسم التصنيف الجديد") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            if (newCategoryInput.isNotBlank()) {
                                onCreateCustomCategory(newCategoryInput)
                                newCategoryInput = ""
                                showNewCatField = false
                            }
                        }) { Text("إضافة") }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = categoryId == cat.id,
                            onClick = { categoryId = cat.id },
                            label = { Text(cat.nameAr) }
                        )
                    }
                }

                HorizontalDivider()
                Text("العلامات (Tags):", fontWeight = FontWeight.SemiBold)
                if (tags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tag ->
                            InputChip(
                                selected = true,
                                onClick = { tags = tags - tag },
                                label = { Text("#$tag") },
                                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "إزالة", modifier = Modifier.size(14.dp)) }
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newTagInput,
                        onValueChange = { newTagInput = it },
                        label = { Text("أضف علامة") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val clean = newTagInput.trim()
                        if (clean.isNotBlank() && clean !in tags) {
                            tags = tags + clean
                            newTagInput = ""
                        }
                    }) { Text("إضافة") }
                }

                OutlinedTextField(
                    value = collectionName,
                    onValueChange = { collectionName = it },
                    label = { Text("المجموعة (Collection)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("ملاحظات شخصية") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = transcriptText,
                    onValueChange = { transcriptText = it },
                    label = { Text("نصوص الفيديو / الكلمات المنطوقة المفهرسة") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = screenText,
                    onValueChange = { screenText = it },
                    label = { Text("الكلمات الظاهرة على الشاشة المفهرسة") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("في المفضلة")
                    Switch(checked = isFavorite, onCheckedChange = { isFavorite = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("المشاهدة لاحقاً")
                    Switch(checked = watchLater, onCheckedChange = { watchLater = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(categoryId, tags, notes, collectionName, transcriptText, screenText, isFavorite, watchLater)
                    onDismiss()
                },
                modifier = Modifier.testTag("metadata_save_button")
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

@Composable
fun PlaylistPickerDialog(
    mediaUri: String,
    isAudioDefault: Boolean,
    playlists: List<LocalPlaylist>,
    onSelectPlaylist: (playlistId: String) -> Unit,
    onCreatePlaylist: (name: String, isAudioOnly: Boolean) -> Unit,
    onDeletePlaylist: (playlistId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var isAudio by remember { mutableStateOf(isAudioDefault) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قوائم التشغيل المحلية") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("اسم قائمة تشغيل جديدة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("قائمة صوتية فقط")
                    Switch(checked = isAudio, onCheckedChange = { isAudio = it })
                }
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreatePlaylist(newName, isAudio)
                            newName = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إنشاء وإضافة الملف")
                }

                HorizontalDivider()
                if (playlists.isEmpty()) {
                    Text("لا توجد قوائم تشغيل محلية بعد.", style = MaterialTheme.typography.bodySmall)
                } else {
                    playlists.forEach { pl ->
                        val contains = mediaUri in pl.itemUris
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            onClick = {
                                onSelectPlaylist(pl.id)
                                onDismiss()
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (contains) Icons.Default.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                                    contentDescription = null,
                                    tint = if (contains) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${if (pl.isAudioOnly) "صوتية" else "فيديو"} • ${pl.itemUris.size} ملفات",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف القائمة")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}
