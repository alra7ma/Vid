package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.DefaultMediaCategories
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DuplicateGroup
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryScope
import com.vidiohatak.domain.LibrarySectionTab
import com.vidiohatak.domain.LibrarySortOption
import com.vidiohatak.domain.LibraryStatusFilter
import com.vidiohatak.domain.LibraryViewMode
import com.vidiohatak.domain.LinkedFolder
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaInspectionReport
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaMetadataRecord
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.SmartSearchQuery
import com.vidiohatak.media.CategorySuggestion
import com.vidiohatak.media.DuplicateIntelligenceEngine
import com.vidiohatak.media.MediaIndexingEngine
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.media.SmartCategoryClassifier
import com.vidiohatak.media.SmartMediaSearchEngine
import com.vidiohatak.platform.MediaStoreScanner
import com.vidiohatak.player.PlaylistTrackItem
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class LibraryAndPlayerViewModel(
    appContext: Context,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val mediaIndexingEngine: MediaIndexingEngine,
    private val mediaStoreScanner: MediaStoreScanner,
    private val storageManager: StorageWorkspaceManager,
    private val downloadRepository: DownloadRepository,
    private val projectManager: ProjectManager,
    private val mediaInspector: MediaInspector
) : ViewModel() {

    private val context = appContext.applicationContext

    private val _rawMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    private val _subtitleContents = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _pickedExternalItems = MutableStateFlow<List<MediaItem>>(emptyList())

    private val _searchQuery = MutableStateFlow(SmartSearchQuery())
    val searchQuery: StateFlow<SmartSearchQuery> = _searchQuery.asStateFlow()

    private val _viewMode = MutableStateFlow(LibraryViewMode.GRID)
    val viewMode: StateFlow<LibraryViewMode> = _viewMode.asStateFlow()

    private val _sectionTab = MutableStateFlow(LibrarySectionTab.FILES)
    val sectionTab: StateFlow<LibrarySectionTab> = _sectionTab.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isScanningDuplicates = MutableStateFlow(false)
    val isScanningDuplicates: StateFlow<Boolean> = _isScanningDuplicates.asStateFlow()

    private val _duplicateGroups = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    val duplicateGroups: StateFlow<List<DuplicateGroup>> = _duplicateGroups.asStateFlow()

    private val _selectedInspection = MutableStateFlow<Pair<String, MediaInspectionReport>?>(null)
    val selectedInspection: StateFlow<Pair<String, MediaInspectionReport>?> = _selectedInspection.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _isRefreshing.value = false
        _isScanningDuplicates.value = false
        _events.tryEmit("حدث خطأ أثناء العملية: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
    }

    private fun launchSafely(block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(exceptionHandler) {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit("تعذر تنفيذ العملية: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }

    val categories: StateFlow<List<MediaCategory>> = mediaLibraryRepository.categories.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), DefaultMediaCategories.ALL
    )

    val metadataRecords: StateFlow<List<MediaMetadataRecord>> = mediaLibraryRepository.metadataRecords.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val bookmarks: StateFlow<List<MediaBookmark>> = mediaLibraryRepository.bookmarks.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val playlists: StateFlow<List<LocalPlaylist>> = mediaLibraryRepository.playlists.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val linkedFolders: StateFlow<List<LinkedFolder>> = mediaLibraryRepository.linkedFolders.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    private val combinedSourceItems = combine(_rawMedia, _pickedExternalItems) { scanned, picked ->
        (scanned + picked).distinctBy { it.uriString }
    }

    val enrichedMedia: StateFlow<List<EnrichedMediaItem>> = combine(
        combinedSourceItems,
        metadataRecords,
        categories,
        downloadRepository.downloads,
        projectManager.projects
    ) { raw, meta, cats, downloads, projects ->
        mediaIndexingEngine.enrichItems(
            rawItems = raw,
            storedMetadata = meta,
            categories = cats,
            downloads = downloads,
            projects = projects,
            subtitleFilesContent = _subtitleContents.value
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredMedia: StateFlow<List<EnrichedMediaItem>> = combine(
        enrichedMedia,
        _searchQuery,
        _sectionTab
    ) { items, query, tab ->
        val tabAdjustedQuery = when (tab) {
            LibrarySectionTab.FAVORITES -> query.copy(statusFilter = LibraryStatusFilter.FAVORITE)
            LibrarySectionTab.WATCH_LATER -> query.copy(statusFilter = LibraryStatusFilter.WATCH_LATER)
            LibrarySectionTab.RECENT -> query.copy(sortOption = LibrarySortOption.NEWEST)
            else -> query
        }
        val result = SmartMediaSearchEngine.searchAndFilter(items, tabAdjustedQuery)
        if (tab == LibrarySectionTab.RECENT) {
            result.sortedByDescending { it.metadata.lastOpenedAtMs ?: it.media.dateAddedMs }.take(40)
        } else {
            result
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        refreshLibrary()
    }

    fun refreshLibrary() {
        launchSafely {
            _isRefreshing.value = true
            try {
                mediaLibraryRepository.ensureDefaultCategories()
                val folders = mediaLibraryRepository.getLinkedFoldersOnce().map { it.treeUri }
                val scanned = mediaStoreScanner.scanWorkspaceAndMediaStore(
                    workspaceDirs = storageManager.allWorkspaceMediaDirs(),
                    linkedFolderUris = folders
                )
                val subs = withContext(Dispatchers.IO) {
                    mediaIndexingEngine.loadWorkspaceSubtitlesText(storageManager.subtitlesDir)
                }
                _subtitleContents.value = subs
                _rawMedia.value = scanned
            } catch (t: Throwable) {
                emitEvent("تعذر تحديث مكتبة الوسائط: ${t.localizedMessage ?: "خطأ غير معروف"}")
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun registerPickedUri(uri: Uri, fallbackTitle: String) {
        launchSafely {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val metaInfo = withContext(Dispatchers.IO) {
                var title = fallbackTitle
                var size = 0L
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        title = c.getString(0) ?: title
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
                val type = when {
                    mime.startsWith("video/") -> MediaType.VIDEO
                    mime.startsWith("audio/") -> MediaType.AUDIO
                    mime.startsWith("image/") -> MediaType.IMAGE
                    title.endsWith(".srt", true) || title.endsWith(".vtt", true) -> MediaType.SUBTITLE
                    else -> MediaType.UNKNOWN
                }
                MediaItem(
                    id = "picked_${uri.toString().hashCode()}",
                    title = title,
                    uriString = uri.toString(),
                    mediaType = type,
                    mimeType = mime,
                    sizeBytes = size,
                    dateAddedMs = System.currentTimeMillis(),
                    isAppOwned = false
                )
            }
            _pickedExternalItems.value = (_pickedExternalItems.value + metaInfo).distinctBy { it.uriString }
            emitEvent("تمت إضافة \"${metaInfo.title}\" إلى المكتبة.")
        }
    }

    fun linkDeviceFolder(treeUri: Uri) {
        launchSafely {
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }.isSuccess
            val folderName = withContext(Dispatchers.IO) {
                DocumentFile.fromTreeUri(context, treeUri)?.name ?: treeUri.lastPathSegment ?: "مجلد الجهاز"
            }
            mediaLibraryRepository.addLinkedFolder(
                LinkedFolder(treeUri = treeUri.toString(), displayName = folderName)
            )
            refreshLibrary()
            emitEvent(
                if (granted) "تم ربط المجلد \"$folderName\" بنجاح."
                else "تم ربط المجلد \"$folderName\" للجلسة الحالية."
            )
        }
    }

    fun unlinkDeviceFolder(treeUri: String) {
        launchSafely {
            mediaLibraryRepository.removeLinkedFolder(treeUri)
            if (_searchQuery.value.folderFilter != null) {
                _searchQuery.value = _searchQuery.value.copy(folderFilter = null)
            }
            refreshLibrary()
            emitEvent("تم إلغاء ربط المجلد من المكتبة.")
        }
    }

    fun updateSearchQuery(transform: (SmartSearchQuery) -> SmartSearchQuery) {
        _searchQuery.value = transform(_searchQuery.value)
    }

    fun resetFilters() {
        _searchQuery.value = SmartSearchQuery(scope = _searchQuery.value.scope)
    }

    fun setViewMode(mode: LibraryViewMode) {
        _viewMode.value = mode
    }

    fun setSectionTab(tab: LibrarySectionTab) {
        _sectionTab.value = tab
    }

    fun toggleFavorite(item: EnrichedMediaItem) {
        viewModelScope.launch {
            val next = !item.metadata.isFavorite
            mediaLibraryRepository.upsertMetadata(item.metadata.copy(isFavorite = next))
            emitEvent(if (next) "أُضيف إلى المفضلة" else "أُزيل من المفضلة")
        }
    }

    fun toggleWatchLater(item: EnrichedMediaItem) {
        viewModelScope.launch {
            val next = !item.metadata.watchLater
            mediaLibraryRepository.upsertMetadata(item.metadata.copy(watchLater = next))
            emitEvent(if (next) "أُضيف إلى المشاهدة لاحقاً" else "أُزيل من المشاهدة لاحقاً")
        }
    }

    fun createCustomCategory(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            mediaLibraryRepository.upsertCategory(
                MediaCategory(
                    id = "cat_custom_${UUID.randomUUID().toString().take(8)}",
                    nameAr = clean,
                    isDefault = false
                )
            )
            emitEvent("تم إنشاء التصنيف \"$clean\".")
        }
    }

    fun deleteCustomCategory(categoryId: String) {
        viewModelScope.launch {
            mediaLibraryRepository.deleteCustomCategory(categoryId)
            emitEvent("تم حذف التصنيف المخصص.")
        }
    }

    fun saveMetadataEdit(
        item: EnrichedMediaItem,
        categoryId: String,
        tags: List<String>,
        notes: String,
        collectionName: String?,
        transcriptText: String,
        screenText: String,
        isFavorite: Boolean,
        watchLater: Boolean
    ) {
        viewModelScope.launch {
            val updated = item.metadata.copy(
                categoryId = categoryId,
                isCategoryAutoSuggested = false,
                tags = tags.map { it.trim() }.filter { it.isNotBlank() }.distinct(),
                notes = notes.trim(),
                collectionName = collectionName?.trim()?.takeIf { it.isNotBlank() },
                indexedTranscriptText = transcriptText.trim(),
                indexedScreenText = screenText.trim(),
                isFavorite = isFavorite,
                watchLater = watchLater,
                updatedAtMs = System.currentTimeMillis()
            )
            mediaLibraryRepository.upsertMetadata(updated)
            emitEvent("تم حفظ بيانات وتصنيف الملف.")
        }
    }

    fun suggestCategoryFor(item: EnrichedMediaItem): CategorySuggestion {
        return SmartCategoryClassifier.suggestCategory(
            title = item.media.title,
            folderName = item.metadata.folderName,
            notes = item.metadata.notes,
            tags = item.metadata.tags,
            subtitleText = item.metadata.subtitleText,
            transcriptText = item.metadata.indexedTranscriptText
        )
    }

    fun scanDuplicates() {
        if (_isScanningDuplicates.value) return
        launchSafely {
            _isScanningDuplicates.value = true
            try {
                val snapshot = enrichedMedia.value
                val computed = mediaIndexingEngine.computeFingerprintsForDuplicates(snapshot)
                val updatedMap = computed.associateBy { it.uriString }
                val merged = snapshot.map { entry ->
                    val nextMeta = updatedMap[entry.media.uriString]
                    if (nextMeta != null) entry.copy(metadata = nextMeta) else entry
                }
                _duplicateGroups.value = withContext(Dispatchers.Default) {
                    DuplicateIntelligenceEngine.detectDuplicates(merged)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                emitEvent("تعذر فحص التكرارات: ${t.localizedMessage ?: t.javaClass.simpleName}")
            } finally {
                _isScanningDuplicates.value = false
            }
        }
    }

    fun deleteDuplicateCopy(item: EnrichedMediaItem) {
        launchSafely {
            val deleted = withContext(Dispatchers.IO) {
                val path = item.media.filePath
                when {
                    !path.isNullOrBlank() && File(path).exists() -> File(path).delete()
                    item.media.uriString.startsWith("content://") -> {
                        val doc = DocumentFile.fromSingleUri(context, Uri.parse(item.media.uriString))
                        if (doc != null && doc.canWrite()) {
                            doc.delete()
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
            if (deleted) {
                mediaLibraryRepository.deleteMetadata(item.media.uriString)
                _rawMedia.value = _rawMedia.value.filterNot { it.uriString == item.media.uriString }
                _pickedExternalItems.value = _pickedExternalItems.value.filterNot { it.uriString == item.media.uriString }
                emitEvent("تم حذف النسخة المكررة \"${item.media.title}\" بنجاح.")
                scanDuplicates()
            } else {
                emitEvent("يتعذر حذف هذا الملف مباشرة بسبب قيود حماية النظام على ملفات الجهاز الخارجية.")
            }
        }
    }

    fun inspectMedia(title: String, uri: Uri) {
        launchSafely {
            when (val res = mediaInspector.inspectMedia(uri)) {
                is AppResult.Success -> _selectedInspection.value = title to res.data
                is AppResult.Error -> emitEvent(res.message)
            }
        }
    }

    fun clearInspection() {
        _selectedInspection.value = null
    }

    fun savePlaybackPosition(uriString: String, positionMs: Long, durationMs: Long) {
        if (uriString.isBlank()) return
        viewModelScope.launch {
            mediaLibraryRepository.updatePlaybackPosition(uriString, positionMs, durationMs)
        }
    }

    fun markOpened(uriString: String) {
        if (uriString.isBlank()) return
        viewModelScope.launch {
            mediaLibraryRepository.markOpened(uriString)
        }
    }

    fun getSavedPositionMs(uriString: String): Long {
        return metadataRecords.value.firstOrNull { it.uriString == uriString }?.lastPositionMs ?: 0L
    }

    fun getBookmarksForUri(uriString: String): List<MediaBookmark> {
        return bookmarks.value.filter { it.mediaUri == uriString }.sortedBy { it.positionMs }
    }

    fun addBookmark(uriString: String, label: String, positionMs: Long) {
        viewModelScope.launch {
            mediaLibraryRepository.addBookmark(
                MediaBookmark(
                    id = "bm_${UUID.randomUUID().toString().take(8)}",
                    mediaUri = uriString,
                    label = label,
                    positionMs = positionMs
                )
            )
            emitEvent("تم حفظ الإشارة المرجعية.")
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            mediaLibraryRepository.deleteBookmark(bookmarkId)
        }
    }

    fun createPlaylist(name: String, isAudioOnly: Boolean, initialUri: String? = null) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val playlist = LocalPlaylist(
                id = "pl_${UUID.randomUUID().toString().take(8)}",
                name = clean,
                isAudioOnly = isAudioOnly,
                itemUris = listOfNotNull(initialUri).distinct()
            )
            mediaLibraryRepository.upsertPlaylist(playlist)
            emitEvent("تم إنشاء قائمة التشغيل \"$clean\".")
        }
    }

    fun addUriToPlaylist(playlistId: String, uriString: String) {
        viewModelScope.launch {
            val pl = playlists.value.firstOrNull { it.id == playlistId } ?: return@launch
            if (uriString in pl.itemUris) {
                emitEvent("الملف موجود بالفعل في القائمة \"${pl.name}\".")
                return@launch
            }
            mediaLibraryRepository.upsertPlaylist(pl.copy(itemUris = pl.itemUris + uriString))
            emitEvent("أُضيف الملف إلى قائمة \"${pl.name}\".")
        }
    }

    fun removeUriFromPlaylist(playlistId: String, uriString: String) {
        viewModelScope.launch {
            val pl = playlists.value.firstOrNull { it.id == playlistId } ?: return@launch
            mediaLibraryRepository.upsertPlaylist(pl.copy(itemUris = pl.itemUris.filterNot { it == uriString }))
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            mediaLibraryRepository.deletePlaylist(playlistId)
            emitEvent("تم حذف قائمة التشغيل.")
        }
    }

    fun resolvePlaybackQueue(
        targetUri: String,
        targetTitle: String,
        isAudio: Boolean,
        playlistId: String? = null
    ): Pair<List<PlaylistTrackItem>, Int> {
        val subtitleFilesByStem = enrichedMedia.value
            .filter { it.media.mediaType == MediaType.SUBTITLE }
            .associateBy { it.media.title.substringBeforeLast('.').lowercase() }

        fun toTrack(item: EnrichedMediaItem): PlaylistTrackItem {
            val stem = item.media.title.substringBeforeLast('.').lowercase()
            val subUri = subtitleFilesByStem[stem]?.media?.uriString
            return PlaylistTrackItem(
                uri = item.media.uriString,
                title = item.media.title,
                subtitleUri = subUri,
                durationMs = item.effectiveDurationMs
            )
        }

        if (!playlistId.isNullOrBlank()) {
            val pl = playlists.value.firstOrNull { it.id == playlistId }
            if (pl != null && pl.itemUris.isNotEmpty()) {
                val byUri = enrichedMedia.value.associateBy { it.media.uriString }
                val tracks = pl.itemUris.map { uri ->
                    byUri[uri]?.let(::toTrack) ?: PlaylistTrackItem(
                        uri = uri,
                        title = uri.substringAfterLast('/')
                    )
                }
                val idx = tracks.indexOfFirst { it.uri == targetUri }.takeIf { it >= 0 } ?: 0
                return tracks to idx
            }
        }

        val matchingMedia = enrichedMedia.value.filter {
            it.media.mediaType == if (isAudio) MediaType.AUDIO else MediaType.VIDEO
        }.map(::toTrack)

        val existingIdx = matchingMedia.indexOfFirst { it.uri == targetUri }
        return if (existingIdx >= 0) {
            matchingMedia to existingIdx
        } else {
            val single = PlaylistTrackItem(uri = targetUri, title = targetTitle)
            (listOf(single) + matchingMedia) to 0
        }
    }

    private fun emitEvent(msg: String) {
        _events.tryEmit(msg)
    }
}
