package com.vidiohatak.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryScope
import com.vidiohatak.domain.LibrarySectionTab
import com.vidiohatak.domain.LibraryViewMode
import com.vidiohatak.domain.MediaType
import com.vidiohatak.ui.components.EmptyStatePanel
import com.vidiohatak.ui.components.FolderEntryCard
import com.vidiohatak.ui.components.LibraryGridMediaCard
import com.vidiohatak.ui.components.LibraryListMediaCard
import com.vidiohatak.ui.components.MediaMetadataEditorDialog
import com.vidiohatak.ui.components.PlaylistEntryCard
import com.vidiohatak.ui.components.PlaylistPickerDialog
import com.vidiohatak.ui.components.SmartSearchFilterDialog
import com.vidiohatak.ui.viewmodel.LibraryAndPlayerViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalMediaLibraryScreen(
    libraryViewModel: LibraryAndPlayerViewModel,
    onPlayMedia: (uri: String, title: String, isAudio: Boolean, playlistId: String?) -> Unit,
    onEditInStudio: (tool: String, uri: String) -> Unit,
    onOpenDuplicates: () -> Unit
) {
    val allEnriched by libraryViewModel.enrichedMedia.collectAsStateWithLifecycle()
    val filtered by libraryViewModel.filteredMedia.collectAsStateWithLifecycle()
    val query by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val viewMode by libraryViewModel.viewMode.collectAsStateWithLifecycle()
    val sectionTab by libraryViewModel.sectionTab.collectAsStateWithLifecycle()
    val categories by libraryViewModel.categories.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val linkedFolders by libraryViewModel.linkedFolders.collectAsStateWithLifecycle()
    val duplicateGroups by libraryViewModel.duplicateGroups.collectAsStateWithLifecycle()
    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val inspection by libraryViewModel.selectedInspection.collectAsStateWithLifecycle()

    var showFilterDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<EnrichedMediaItem?>(null) }
    var playlistTargetItem by remember { mutableStateOf<EnrichedMediaItem?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) libraryViewModel.registerPickedUri(uri, "ملف من المعرض")
    }
    val safDocPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) libraryViewModel.registerPickedUri(uri, "ملف من الجهاز")
    }
    val safTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) libraryViewModel.linkDeviceFolder(treeUri)
    }

    val availableFolders = remember(allEnriched) {
        allEnriched.map { it.metadata.folderName }.distinct().sorted()
    }
    val availableCollections = remember(allEnriched) {
        allEnriched.mapNotNull { it.metadata.collectionName }.distinct().sorted()
    }

    if (showFilterDialog) {
        SmartSearchFilterDialog(
            currentQuery = query,
            categories = categories,
            availableFolders = availableFolders,
            availableCollections = availableCollections,
            onApply = { next -> libraryViewModel.updateSearchQuery { next } },
            onReset = libraryViewModel::resetFilters,
            onDismiss = { showFilterDialog = false }
        )
    }

    editingItem?.let { item ->
        val suggestion = remember(item) { libraryViewModel.suggestCategoryFor(item) }
        MediaMetadataEditorDialog(
            item = item,
            categories = categories,
            suggestedCategory = suggestion,
            onCreateCustomCategory = libraryViewModel::createCustomCategory,
            onSave = { catId, tags, notes, col, transcript, screen, fav, watchLater ->
                libraryViewModel.saveMetadataEdit(item, catId, tags, notes, col, transcript, screen, fav, watchLater)
            },
            onInspectCodec = { libraryViewModel.inspectMedia(item.media.title, Uri.parse(item.media.uriString)) },
            onAddToPlaylist = { playlistTargetItem = item },
            onDismiss = { editingItem = null }
        )
    }

    playlistTargetItem?.let { item ->
        PlaylistPickerDialog(
            mediaUri = item.media.uriString,
            isAudioDefault = item.media.mediaType == MediaType.AUDIO,
            playlists = playlists,
            onSelectPlaylist = { plId -> libraryViewModel.addUriToPlaylist(plId, item.media.uriString) },
            onCreatePlaylist = { name, isAudio -> libraryViewModel.createPlaylist(name, isAudio, item.media.uriString) },
            onDeletePlaylist = libraryViewModel::deletePlaylist,
            onDismiss = { playlistTargetItem = null }
        )
    }

    inspection?.let { (title, report) ->
        AlertDialog(
            onDismissRequest = libraryViewModel::clearInspection,
            title = { Text("تقرير الترميز: $title") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("المدة: ${Formatters.formatDurationMs(report.durationMs)}")
                    Text("الأبعاد: ${Formatters.wrapLtr("${report.width}x${report.height}")}")
                    Text("معدل البت: ${Formatters.wrapLtr("${report.bitrateBps / 1000} kbps")}")
                    report.frameRate?.let { Text("الإطارات: ${Formatters.wrapLtr("${it.toInt()} fps")}") }
                    report.videoMime?.let { Text("الفيديو: ${Formatters.wrapLtr(it)}") }
                    report.audioMime?.let { Text("الصوت: ${Formatters.wrapLtr(it)}") }
                }
            },
            confirmButton = { TextButton(onClick = libraryViewModel::clearInspection) { Text("إغلاق") } }
        )
    }

    val headerBlock: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isRefreshing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            // Smart Search & View Mode Toolbar
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = query.text,
                    onValueChange = { text -> libraryViewModel.updateSearchQuery { it.copy(text = text) } },
                    placeholder = { Text("ابحث بالاسم، المنصة، التصنيف، الملاحظة، الترجمة...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.text.isNotEmpty()) {
                            IconButton(onClick = { libraryViewModel.updateSearchQuery { it.copy(text = "") } }) {
                                Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).testTag("library_search_input")
                )
                IconButton(onClick = { showFilterDialog = true }, modifier = Modifier.testTag("library_filters_button")) {
                    Icon(Icons.Default.FilterList, contentDescription = "الفلاتر والترتيب")
                }
                IconButton(
                    onClick = {
                        libraryViewModel.setViewMode(
                            if (viewMode == LibraryViewMode.GRID) LibraryViewMode.LIST else LibraryViewMode.GRID
                        )
                    },
                    modifier = Modifier.testTag("library_view_mode_toggle")
                ) {
                    Icon(
                        imageVector = if (viewMode == LibraryViewMode.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = viewMode.labelAr
                    )
                }
            }

            // Phone Linkage & Duplicate Intelligence Actions
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = { safTreePicker.launch(null) },
                    modifier = Modifier.testTag("library_link_folder_button")
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ربط مجلد")
                }
                OutlinedButton(
                    onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    modifier = Modifier.testTag("library_photo_picker_button")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("المعرض")
                }
                OutlinedButton(
                    onClick = { safDocPicker.launch(arrayOf("video/*", "audio/*", "image/*", "text/plain")) },
                    modifier = Modifier.testTag("library_saf_picker_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ملف SAF")
                }
                FilledTonalButton(
                    onClick = onOpenDuplicates,
                    modifier = Modifier.testTag("library_duplicates_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (duplicateGroups.isNotEmpty()) {
                                Badge { Text(duplicateGroups.size.toString()) }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("كشف التكرار")
                }
                IconButton(onClick = libraryViewModel::refreshLibrary, modifier = Modifier.testTag("library_refresh_button")) {
                    Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                }
            }

            // Section Tabs (Files, Folders, Collections/Playlists, Favorites, Watch Later, Recent)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LibrarySectionTab.entries.forEach { tab ->
                    FilterChip(
                        selected = sectionTab == tab,
                        onClick = { libraryViewModel.setSectionTab(tab) },
                        label = { Text(tab.labelAr) },
                        modifier = Modifier.testTag("library_tab_${tab.name.lowercase()}")
                    )
                }
            }

            // Scopes (All, Videos, Images, Audios, Subtitles, Extracted Frames, Processed Files, Projects)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LibraryScope.entries.forEach { scope ->
                    FilterChip(
                        selected = query.scope == scope,
                        onClick = { libraryViewModel.updateSearchQuery { it.copy(scope = scope) } },
                        label = { Text(scope.labelAr) },
                        modifier = Modifier.testTag("library_scope_${scope.name.lowercase()}")
                    )
                }
            }

            if (query.folderFilter != null || query.collectionFilter != null || query.categoryId != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    query.folderFilter?.let { f ->
                        AssistChip(
                            onClick = { libraryViewModel.updateSearchQuery { it.copy(folderFilter = null) } },
                            label = { Text("مجلد: $f ✕") }
                        )
                    }
                    query.collectionFilter?.let { c ->
                        AssistChip(
                            onClick = { libraryViewModel.updateSearchQuery { it.copy(collectionFilter = null) } },
                            label = { Text("مجموعة: $c ✕") }
                        )
                    }
                    query.categoryId?.let { cId ->
                        val name = categories.firstOrNull { it.id == cId }?.nameAr ?: cId
                        AssistChip(
                            onClick = { libraryViewModel.updateSearchQuery { it.copy(categoryId = null) } },
                            label = { Text("تصنيف: $name ✕") }
                        )
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        when (sectionTab) {
            LibrarySectionTab.FOLDERS -> {
                val countsByFolder = remember(allEnriched) { allEnriched.groupingBy { it.metadata.folderName }.eachCount() }
                LazyColumn(
                    modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { headerBlock() }
                    if (linkedFolders.isNotEmpty()) {
                        item {
                            Text("المجلدات المرتبطة من الهاتف", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        }
                        items(linkedFolders, key = { it.treeUri }) { lf ->
                            FolderEntryCard(
                                folderName = lf.displayName,
                                fileCount = countsByFolder[lf.displayName] ?: 0,
                                linkedFolder = lf,
                                onSelectFolder = {
                                    libraryViewModel.updateSearchQuery { it.copy(folderFilter = null) }
                                    libraryViewModel.setSectionTab(LibrarySectionTab.FILES)
                                },
                                onUnlinkFolder = { libraryViewModel.unlinkDeviceFolder(lf.treeUri) }
                            )
                        }
                    }
                    item {
                        Text("مجلدات المكتبة المفهرسة", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                    items(countsByFolder.keys.sorted()) { folder ->
                        FolderEntryCard(
                            folderName = folder,
                            fileCount = countsByFolder[folder] ?: 0,
                            linkedFolder = null,
                            onSelectFolder = {
                                libraryViewModel.updateSearchQuery { it.copy(folderFilter = folder) }
                                libraryViewModel.setSectionTab(LibrarySectionTab.FILES)
                            },
                            onUnlinkFolder = null
                        )
                    }
                }
            }

            LibrarySectionTab.COLLECTIONS -> {
                val collectionCounts = remember(allEnriched) {
                    allEnriched.mapNotNull { it.metadata.collectionName }.groupingBy { it }.eachCount()
                }
                LazyColumn(
                    modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { headerBlock() }
                    item {
                        Text("قوائم التشغيل المحلية (${playlists.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                    if (playlists.isEmpty()) {
                        item {
                            Text(
                                "أضف أي فيديو أو ملف صوتي إلى قائمة تشغيل عبر زر «للقائمة» لإنشاء قوائمك الخاصة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(playlists, key = { it.id }) { pl ->
                            PlaylistEntryCard(
                                playlist = pl,
                                onPlayPlaylist = {
                                    val firstUri = pl.itemUris.firstOrNull().orEmpty()
                                    onPlayMedia(firstUri, pl.name, pl.isAudioOnly, pl.id)
                                },
                                onDeletePlaylist = { libraryViewModel.deletePlaylist(pl.id) }
                            )
                        }
                    }
                    if (collectionCounts.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            Text("المجموعات المصنفة (${collectionCounts.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        }
                        items(collectionCounts.keys.sorted()) { col ->
                            ElevatedCard(
                                shape = RoundedCornerShape(16.dp),
                                onClick = {
                                    libraryViewModel.updateSearchQuery { it.copy(collectionFilter = col) }
                                    libraryViewModel.setSectionTab(LibrarySectionTab.FILES)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(col, fontWeight = FontWeight.Bold)
                                    Text("${collectionCounts[col]} ملف", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                if (viewMode == LibraryViewMode.GRID) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 158.dp),
                        modifier = Modifier.widthIn(max = 820.dp).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) { headerBlock() }
                        if (filtered.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                EmptyStatePanel(
                                    icon = Icons.Default.FileOpen,
                                    title = "لا توجد ملفات مطابقة",
                                    message = "نزّل ملفات جديدة أو اربط مجلداً من الهاتف أو أضف ملفات من المعرض وSAF."
                                )
                            }
                        } else {
                            items(filtered, key = { it.media.uriString }) { item ->
                                LibraryGridMediaCard(
                                    item = item,
                                    onPlay = {
                                        onPlayMedia(
                                            item.media.uriString,
                                            item.media.title,
                                            item.media.mediaType == MediaType.AUDIO,
                                            null
                                        )
                                    },
                                    onOpenMetadata = { editingItem = item },
                                    onToggleFavorite = { libraryViewModel.toggleFavorite(item) },
                                    onToggleWatchLater = { libraryViewModel.toggleWatchLater(item) }
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item { headerBlock() }
                        if (filtered.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Default.FileOpen,
                                    title = "لا توجد ملفات مطابقة",
                                    message = "نزّل ملفات جديدة أو اربط مجلداً من الهاتف أو عدّل فلاتر البحث."
                                )
                            }
                        } else {
                            items(filtered, key = { it.media.uriString }) { item ->
                                LibraryListMediaCard(
                                    item = item,
                                    onPlay = {
                                        onPlayMedia(
                                            item.media.uriString,
                                            item.media.title,
                                            item.media.mediaType == MediaType.AUDIO,
                                            null
                                        )
                                    },
                                    onEditInStudio = { tool -> onEditInStudio(tool, item.media.uriString) },
                                    onOpenMetadata = { editingItem = item },
                                    onAddToPlaylist = { playlistTargetItem = item },
                                    onInspect = { libraryViewModel.inspectMedia(item.media.title, Uri.parse(item.media.uriString)) },
                                    onToggleFavorite = { libraryViewModel.toggleFavorite(item) },
                                    onToggleWatchLater = { libraryViewModel.toggleWatchLater(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
