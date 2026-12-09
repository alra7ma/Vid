package com.vidiohatak.domain

import kotlinx.coroutines.flow.Flow

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setColorPalette(paletteId: ColorPaletteId)
    suspend fun setFontScale(scale: Float)
    suspend fun setScreenReaderBoost(enabled: Boolean)
    suspend fun setHomeCardVisibility(cardId: HomeCardId, visible: Boolean)
    suspend fun moveHomeCard(cardId: HomeCardId, moveUp: Boolean)
    suspend fun resetHomeLayout()
    suspend fun setClipboardMode(mode: ClipboardMode)
    suspend fun setAutoDownloadConsent(granted: Boolean)
    suspend fun setDownloadSchedulerConfig(config: DownloadSchedulerConfig)
}

interface LinkHistoryRepository {
    val recentLinks: Flow<List<RecentLink>>
    suspend fun saveLink(link: RecentLink)
    suspend fun deleteLink(id: String)
    suspend fun clearLinks()
}

interface SmartLinkInboxRepository {
    val inboxItems: Flow<List<SmartInboxItem>>
    suspend fun getByCanonicalUrl(canonicalUrl: String): SmartInboxItem?
    suspend fun upsertItem(item: SmartInboxItem)
    suspend fun upsertAll(items: List<SmartInboxItem>): Int
    suspend fun setQueued(id: String, queued: Boolean)
    suspend fun updateDownloadStatus(canonicalUrl: String, status: DownloadStatus?)
    suspend fun deleteItem(id: String)
    suspend fun clearAll()
    suspend fun deduplicate(): Int
}

interface DownloadRepository {
    val downloads: Flow<List<DownloadTask>>
    val errorLogs: Flow<List<DownloadErrorLogEntry>>
    suspend fun getAllDownloadsOnce(): List<DownloadTask>
    suspend fun getDownloadById(id: String): DownloadTask?
    suspend fun findActiveOrQueuedByUrlAndQuality(url: String, qualityLabel: String): DownloadTask?
    suspend fun upsertDownload(task: DownloadTask)
    suspend fun updateProgress(id: String, downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long, status: DownloadStatus)
    suspend fun updateDetailedProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        averageSpeedBytesPerSec: Long,
        etaSeconds: Long?,
        status: DownloadStatus
    )
    suspend fun updatePriority(id: String, priority: DownloadPriority)
    suspend fun updateQueueOrder(id: String, queueOrder: Int)
    suspend fun markFailed(id: String, message: String)
    suspend fun markCancelled(id: String)
    suspend fun markCompleted(id: String, destinationPath: String, totalBytes: Long)
    suspend fun markCompletedWithIntegrity(
        id: String,
        destinationPath: String,
        totalBytes: Long,
        checksumSha256: String?,
        verified: Boolean
    )
    suspend fun deleteDownload(id: String)
    suspend fun clearHistory()
    suspend fun addErrorLog(entry: DownloadErrorLogEntry)
    suspend fun clearErrorLogs()
}

interface ProjectRepository {
    val projects: Flow<List<StudioProject>>
    suspend fun upsertProject(project: StudioProject)
    suspend fun deleteProject(id: String)
}

interface NotificationRepository {
    val notifications: Flow<List<AppNotificationRecord>>
    suspend fun addNotification(record: AppNotificationRecord)
    suspend fun markAllRead()
    suspend fun clearAll()
}

interface AutomationRepository {
    val rules: Flow<List<AutomationRule>>
    suspend fun upsertRule(rule: AutomationRule)
    suspend fun toggleRule(id: String, enabled: Boolean)
    suspend fun markExecuted(id: String, timestampMs: Long)
}

interface BackupRepository {
    val backups: Flow<List<BackupRecord>>
    suspend fun recordBackup(record: BackupRecord)
}

interface MediaLibraryRepository {
    val metadataRecords: Flow<List<MediaMetadataRecord>>
    val categories: Flow<List<MediaCategory>>
    val bookmarks: Flow<List<MediaBookmark>>
    val playlists: Flow<List<LocalPlaylist>>
    val linkedFolders: Flow<List<LinkedFolder>>

    suspend fun ensureDefaultCategories()
    suspend fun upsertCategory(category: MediaCategory)
    suspend fun deleteCustomCategory(categoryId: String)

    suspend fun getMetadata(uriString: String): MediaMetadataRecord?
    suspend fun upsertMetadata(record: MediaMetadataRecord)
    suspend fun upsertMetadataBatch(records: List<MediaMetadataRecord>)
    suspend fun updatePlaybackPosition(uriString: String, positionMs: Long, durationMs: Long)
    suspend fun markOpened(uriString: String)
    suspend fun toggleFavorite(uriString: String, isFavorite: Boolean)
    suspend fun toggleWatchLater(uriString: String, watchLater: Boolean)
    suspend fun deleteMetadata(uriString: String)

    suspend fun addBookmark(bookmark: MediaBookmark)
    suspend fun deleteBookmark(bookmarkId: String)

    suspend fun upsertPlaylist(playlist: LocalPlaylist)
    suspend fun deletePlaylist(playlistId: String)

    suspend fun addLinkedFolder(folder: LinkedFolder)
    suspend fun removeLinkedFolder(treeUri: String)
    suspend fun getLinkedFoldersOnce(): List<LinkedFolder>
}

