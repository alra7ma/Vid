package com.vidiohatak.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "recent_links")
data class RecentLinkEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val mimeType: String,
    val mediaType: String,
    val contentLengthBytes: Long,
    val isDirectDownloadable: Boolean,
    val createdAtMs: Long
)

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val mediaType: String,
    val status: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val speedBytesPerSec: Long,
    val destinationPath: String?,
    val supportsRange: Boolean,
    val errorMessage: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val platform: String = "DIRECT_MEDIA",
    val thumbnailUrl: String? = null,
    val qualityLabel: String = "الأصل",
    val formatExt: String = "mp4",
    val priority: String = "NORMAL",
    val queueOrder: Int = 0,
    val averageSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    val tempFilePath: String? = null,
    val audioTrackUrl: String? = null,
    val requiresMuxing: Boolean = false,
    val integrityVerified: Boolean = false,
    val checksumSha256: String? = null
)

@Entity(tableName = "download_error_logs")
data class DownloadErrorLogEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val taskTitle: String,
    val url: String,
    val errorMessage: String,
    val httpCode: Int?,
    val retryAttempt: Int,
    val isPermanent: Boolean,
    val timestampMs: Long
)

@Entity(tableName = "studio_projects")
data class StudioProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val sourceUri: String?,
    val outputUri: String?,
    val notes: String,
    val metadataJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val ruleType: String,
    val enabled: Boolean,
    val intervalHours: Int,
    val lastRunMs: Long?
)

@Entity(tableName = "app_notifications")
data class NotificationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val message: String,
    val category: String,
    val isRead: Boolean,
    val createdAtMs: Long
)

@Entity(tableName = "backup_records")
data class BackupRecordEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val encrypted: Boolean,
    val sizeBytes: Long,
    val itemCount: Int,
    val createdAtMs: Long
)

@Entity(tableName = "smart_link_inbox")
data class SmartInboxEntity(
    @PrimaryKey val id: String,
    val url: String,
    val canonicalUrl: String,
    val title: String,
    val platform: String,
    val contentType: String,
    val source: String,
    val analysisStatus: String,
    val downloadStatus: String?,
    val isQueued: Boolean,
    val isDirectDownloadable: Boolean,
    val mimeType: String,
    val thumbnailUrl: String?,
    val restrictionReason: String?,
    val inspectionJson: String?,
    val receivedAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "media_metadata")
data class MediaMetadataEntity(
    @PrimaryKey val uriString: String,
    val categoryId: String,
    val isCategoryAutoSuggested: Boolean,
    val tagsJson: String,
    val notes: String,
    val isFavorite: Boolean,
    val watchLater: Boolean,
    val collectionName: String?,
    val folderName: String,
    val lastOpenedAtMs: Long?,
    val openCount: Int,
    val lastPositionMs: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val platformHint: String?,
    val qualityHint: String?,
    val fingerprintSha256: String?,
    val visualHashHex: String?,
    val codecSummary: String?,
    val indexedTranscriptText: String,
    val indexedScreenText: String,
    val subtitleText: String,
    val updatedAtMs: Long
)

@Entity(tableName = "media_categories")
data class MediaCategoryEntity(
    @PrimaryKey val id: String,
    val nameAr: String,
    val isDefault: Boolean,
    val createdAtMs: Long
)

@Entity(tableName = "media_bookmarks")
data class MediaBookmarkEntity(
    @PrimaryKey val id: String,
    val mediaUri: String,
    val label: String,
    val positionMs: Long,
    val createdAtMs: Long
)

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isAudioOnly: Boolean,
    val itemUrisJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "linked_folders")
data class LinkedFolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val addedAtMs: Long
)

@Dao
interface RecentLinkDao {
    @Query("SELECT * FROM recent_links ORDER BY createdAtMs DESC LIMIT 50")
    fun observeAll(): Flow<List<RecentLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentLinkEntity)

    @Query("DELETE FROM recent_links WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM recent_links")
    suspend fun clearAll()
}

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY queueOrder ASC, updatedAtMs DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks ORDER BY queueOrder ASC, updatedAtMs DESC")
    suspend fun getAllOnce(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE url = :url AND qualityLabel = :qualityLabel AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED') LIMIT 1")
    suspend fun findActiveOrQueued(url: String, qualityLabel: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadTaskEntity)

    @Query("UPDATE download_tasks SET downloadedBytes = :downloaded, totalBytes = :total, speedBytesPerSec = :speed, status = :status, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: String, downloaded: Long, total: Long, speed: Long, status: String, updatedAt: Long)

    @Query("UPDATE download_tasks SET downloadedBytes = :downloaded, totalBytes = :total, speedBytesPerSec = :speed, averageSpeedBytesPerSec = :avgSpeed, etaSeconds = :etaSeconds, status = :status, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun updateDetailedProgress(
        id: String,
        downloaded: Long,
        total: Long,
        speed: Long,
        avgSpeed: Long,
        etaSeconds: Long?,
        status: String,
        updatedAt: Long
    )

    @Query("UPDATE download_tasks SET priority = :priority, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun updatePriority(id: String, priority: String, updatedAt: Long)

    @Query("UPDATE download_tasks SET queueOrder = :queueOrder, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun updateQueueOrder(id: String, queueOrder: Int, updatedAt: Long)

    @Query("UPDATE download_tasks SET status = :status, errorMessage = :errorMessage, speedBytesPerSec = 0, averageSpeedBytesPerSec = 0, etaSeconds = NULL, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun markFailed(id: String, status: String, errorMessage: String, updatedAt: Long)

    @Query("UPDATE download_tasks SET status = 'CANCELLED', speedBytesPerSec = 0, averageSpeedBytesPerSec = 0, etaSeconds = NULL, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun markCancelled(id: String, updatedAt: Long)

    @Query("UPDATE download_tasks SET status = :status, destinationPath = :path, totalBytes = :total, downloadedBytes = :total, speedBytesPerSec = 0, etaSeconds = 0, errorMessage = NULL, checksumSha256 = :checksum, integrityVerified = :verified, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun markCompletedWithIntegrity(
        id: String,
        status: String,
        path: String,
        total: Long,
        checksum: String?,
        verified: Boolean,
        updatedAt: Long
    )

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearHistory()
}

@Dao
interface DownloadErrorLogDao {
    @Query("SELECT * FROM download_error_logs ORDER BY timestampMs DESC LIMIT 150")
    fun observeAll(): Flow<List<DownloadErrorLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadErrorLogEntity)

    @Query("DELETE FROM download_error_logs")
    suspend fun clearAll()
}

@Dao
interface StudioProjectDao {
    @Query("SELECT * FROM studio_projects ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<StudioProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: StudioProjectEntity)

    @Query("DELETE FROM studio_projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AutomationRuleDao {
    @Query("SELECT * FROM automation_rules ORDER BY id ASC")
    fun observeAll(): Flow<List<AutomationRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AutomationRuleEntity)

    @Query("UPDATE automation_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE automation_rules SET lastRunMs = :timestampMs WHERE id = :id")
    suspend fun setLastRun(id: String, timestampMs: Long)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM app_notifications ORDER BY createdAtMs DESC LIMIT 100")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: NotificationEntity)

    @Query("UPDATE app_notifications SET isRead = 1")
    suspend fun markAllRead()

    @Query("DELETE FROM app_notifications")
    suspend fun clearAll()
}

@Dao
interface BackupRecordDao {
    @Query("SELECT * FROM backup_records ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<BackupRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BackupRecordEntity)
}

@Dao
interface SmartInboxDao {
    @Query("SELECT * FROM smart_link_inbox ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<SmartInboxEntity>>

    @Query("SELECT * FROM smart_link_inbox")
    suspend fun getAllOnce(): List<SmartInboxEntity>

    @Query("SELECT * FROM smart_link_inbox WHERE canonicalUrl = :canonicalUrl LIMIT 1")
    suspend fun getByCanonicalUrl(canonicalUrl: String): SmartInboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SmartInboxEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SmartInboxEntity>)

    @Query("UPDATE smart_link_inbox SET isQueued = :queued, updatedAtMs = :updatedAt WHERE id = :id")
    suspend fun setQueued(id: String, queued: Boolean, updatedAt: Long)

    @Query("UPDATE smart_link_inbox SET downloadStatus = :status, updatedAtMs = :updatedAt WHERE canonicalUrl = :canonicalUrl")
    suspend fun updateDownloadStatusByCanonicalUrl(canonicalUrl: String, status: String?, updatedAt: Long)

    @Query("DELETE FROM smart_link_inbox WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM smart_link_inbox")
    suspend fun clearAll()
}

@Dao
interface MediaMetadataDao {
    @Query("SELECT * FROM media_metadata ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<MediaMetadataEntity>>

    @Query("SELECT * FROM media_metadata WHERE uriString = :uriString LIMIT 1")
    suspend fun getByUri(uriString: String): MediaMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<MediaMetadataEntity>)

    @Query("UPDATE media_metadata SET lastPositionMs = :positionMs, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, updatedAtMs = :updatedAt WHERE uriString = :uriString")
    suspend fun updatePlaybackPosition(uriString: String, positionMs: Long, durationMs: Long, updatedAt: Long)

    @Query("UPDATE media_metadata SET lastOpenedAtMs = :openedAt, openCount = openCount + 1, updatedAtMs = :openedAt WHERE uriString = :uriString")
    suspend fun markOpened(uriString: String, openedAt: Long)

    @Query("UPDATE media_metadata SET isFavorite = :isFavorite, updatedAtMs = :updatedAt WHERE uriString = :uriString")
    suspend fun setFavorite(uriString: String, isFavorite: Boolean, updatedAt: Long)

    @Query("UPDATE media_metadata SET watchLater = :watchLater, updatedAtMs = :updatedAt WHERE uriString = :uriString")
    suspend fun setWatchLater(uriString: String, watchLater: Boolean, updatedAt: Long)

    @Query("DELETE FROM media_metadata WHERE uriString = :uriString")
    suspend fun deleteByUri(uriString: String)
}

@Dao
interface MediaCategoryDao {
    @Query("SELECT * FROM media_categories ORDER BY isDefault DESC, createdAtMs ASC")
    fun observeAll(): Flow<List<MediaCategoryEntity>>

    @Query("SELECT COUNT(*) FROM media_categories")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<MediaCategoryEntity>)

    @Query("DELETE FROM media_categories WHERE id = :id AND isDefault = 0")
    suspend fun deleteCustomById(id: String)
}

@Dao
interface MediaBookmarkDao {
    @Query("SELECT * FROM media_bookmarks ORDER BY positionMs ASC")
    fun observeAll(): Flow<List<MediaBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaBookmarkEntity)

    @Query("DELETE FROM media_bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface LocalPlaylistDao {
    @Query("SELECT * FROM local_playlists ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<LocalPlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalPlaylistEntity)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface LinkedFolderDao {
    @Query("SELECT * FROM linked_folders ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<LinkedFolderEntity>>

    @Query("SELECT * FROM linked_folders ORDER BY addedAtMs DESC")
    suspend fun getAllOnce(): List<LinkedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LinkedFolderEntity)

    @Query("DELETE FROM linked_folders WHERE treeUri = :treeUri")
    suspend fun deleteByUri(treeUri: String)
}

