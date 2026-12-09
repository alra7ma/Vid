package com.vidiohatak.data

import com.vidiohatak.domain.AppNotificationRecord
import com.vidiohatak.domain.AutomationRepository
import com.vidiohatak.domain.AutomationRule
import com.vidiohatak.domain.BackupRecord
import com.vidiohatak.domain.BackupRepository
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.LinkHistoryRepository
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.NotificationRepository
import com.vidiohatak.domain.ProjectRepository
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.RecentLink
import com.vidiohatak.domain.StudioProject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomLinkHistoryRepository(private val dao: RecentLinkDao) : LinkHistoryRepository {
    override val recentLinks: Flow<List<RecentLink>> = dao.observeAll().map { list ->
        list.map { e ->
            RecentLink(
                id = e.id,
                url = e.url,
                title = e.title,
                mimeType = e.mimeType,
                mediaType = runCatching { MediaType.valueOf(e.mediaType) }.getOrDefault(MediaType.UNKNOWN),
                contentLengthBytes = e.contentLengthBytes,
                isDirectDownloadable = e.isDirectDownloadable,
                createdAtMs = e.createdAtMs
            )
        }
    }

    override suspend fun saveLink(link: RecentLink) {
        dao.upsert(
            RecentLinkEntity(
                id = link.id,
                url = link.url,
                title = link.title,
                mimeType = link.mimeType,
                mediaType = link.mediaType.name,
                contentLengthBytes = link.contentLengthBytes,
                isDirectDownloadable = link.isDirectDownloadable,
                createdAtMs = link.createdAtMs
            )
        )
    }

    override suspend fun deleteLink(id: String) = dao.deleteById(id)
    override suspend fun clearLinks() = dao.clearAll()
}

class RoomDownloadRepository(
    private val dao: DownloadTaskDao,
    private val errorLogDao: DownloadErrorLogDao
) : DownloadRepository {
    override val downloads: Flow<List<DownloadTask>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    override val errorLogs: Flow<List<com.vidiohatak.domain.DownloadErrorLogEntry>> =
        errorLogDao.observeAll().map { list ->
            list.map {
                com.vidiohatak.domain.DownloadErrorLogEntry(
                    id = it.id,
                    taskId = it.taskId,
                    taskTitle = it.taskTitle,
                    url = it.url,
                    errorMessage = it.errorMessage,
                    httpCode = it.httpCode,
                    retryAttempt = it.retryAttempt,
                    isPermanent = it.isPermanent,
                    timestampMs = it.timestampMs
                )
            }
        }

    override suspend fun getAllDownloadsOnce(): List<DownloadTask> = dao.getAllOnce().map { it.toDomain() }

    override suspend fun getDownloadById(id: String): DownloadTask? = dao.getById(id)?.toDomain()

    override suspend fun findActiveOrQueuedByUrlAndQuality(url: String, qualityLabel: String): DownloadTask? =
        dao.findActiveOrQueued(url, qualityLabel)?.toDomain()

    override suspend fun upsertDownload(task: DownloadTask) {
        dao.upsert(task.toEntity())
    }

    override suspend fun updateProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        status: DownloadStatus
    ) {
        dao.updateProgress(
            id = id,
            downloaded = downloadedBytes,
            total = totalBytes,
            speed = speedBytesPerSec,
            status = status.name,
            updatedAt = System.currentTimeMillis()
        )
    }

    override suspend fun updateDetailedProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        averageSpeedBytesPerSec: Long,
        etaSeconds: Long?,
        status: DownloadStatus
    ) {
        dao.updateDetailedProgress(
            id = id,
            downloaded = downloadedBytes,
            total = totalBytes,
            speed = speedBytesPerSec,
            avgSpeed = averageSpeedBytesPerSec,
            etaSeconds = etaSeconds,
            status = status.name,
            updatedAt = System.currentTimeMillis()
        )
    }

    override suspend fun updatePriority(id: String, priority: com.vidiohatak.domain.DownloadPriority) {
        dao.updatePriority(id, priority.name, System.currentTimeMillis())
    }

    override suspend fun updateQueueOrder(id: String, queueOrder: Int) {
        dao.updateQueueOrder(id, queueOrder, System.currentTimeMillis())
    }

    override suspend fun markFailed(id: String, message: String) {
        dao.markFailed(id, DownloadStatus.FAILED.name, message, System.currentTimeMillis())
    }

    override suspend fun markCancelled(id: String) {
        dao.markCancelled(id, System.currentTimeMillis())
    }

    override suspend fun markCompleted(id: String, destinationPath: String, totalBytes: Long) {
        dao.markCompletedWithIntegrity(
            id = id,
            status = DownloadStatus.COMPLETED.name,
            path = destinationPath,
            total = totalBytes,
            checksum = null,
            verified = true,
            updatedAt = System.currentTimeMillis()
        )
    }

    override suspend fun markCompletedWithIntegrity(
        id: String,
        destinationPath: String,
        totalBytes: Long,
        checksumSha256: String?,
        verified: Boolean
    ) {
        dao.markCompletedWithIntegrity(
            id = id,
            status = DownloadStatus.COMPLETED.name,
            path = destinationPath,
            total = totalBytes,
            checksum = checksumSha256,
            verified = verified,
            updatedAt = System.currentTimeMillis()
        )
    }

    override suspend fun deleteDownload(id: String) = dao.deleteById(id)

    override suspend fun clearHistory() = dao.clearHistory()

    override suspend fun addErrorLog(entry: com.vidiohatak.domain.DownloadErrorLogEntry) {
        errorLogDao.insert(
            DownloadErrorLogEntity(
                id = entry.id,
                taskId = entry.taskId,
                taskTitle = entry.taskTitle,
                url = entry.url,
                errorMessage = entry.errorMessage,
                httpCode = entry.httpCode,
                retryAttempt = entry.retryAttempt,
                isPermanent = entry.isPermanent,
                timestampMs = entry.timestampMs
            )
        )
    }

    override suspend fun clearErrorLogs() = errorLogDao.clearAll()

    private fun DownloadTaskEntity.toDomain() = DownloadTask(
        id = id,
        url = url,
        title = title,
        fileName = fileName,
        mimeType = mimeType,
        mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.UNKNOWN),
        status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED),
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        speedBytesPerSec = speedBytesPerSec,
        destinationPath = destinationPath,
        supportsRange = supportsRange,
        errorMessage = errorMessage,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        platform = runCatching { com.vidiohatak.domain.LinkPlatform.valueOf(platform) }
            .getOrDefault(com.vidiohatak.domain.LinkPlatform.DIRECT_MEDIA),
        thumbnailUrl = thumbnailUrl,
        qualityLabel = qualityLabel,
        formatExt = formatExt,
        priority = runCatching { com.vidiohatak.domain.DownloadPriority.valueOf(priority) }
            .getOrDefault(com.vidiohatak.domain.DownloadPriority.NORMAL),
        queueOrder = queueOrder,
        averageSpeedBytesPerSec = averageSpeedBytesPerSec,
        etaSeconds = etaSeconds,
        retryCount = retryCount,
        maxRetries = maxRetries,
        tempFilePath = tempFilePath,
        audioTrackUrl = audioTrackUrl,
        requiresMuxing = requiresMuxing,
        integrityVerified = integrityVerified,
        checksumSha256 = checksumSha256
    )

    private fun DownloadTask.toEntity() = DownloadTaskEntity(
        id = id,
        url = url,
        title = title,
        fileName = fileName,
        mimeType = mimeType,
        mediaType = mediaType.name,
        status = status.name,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        speedBytesPerSec = speedBytesPerSec,
        destinationPath = destinationPath,
        supportsRange = supportsRange,
        errorMessage = errorMessage,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        platform = platform.name,
        thumbnailUrl = thumbnailUrl,
        qualityLabel = qualityLabel,
        formatExt = formatExt,
        priority = priority.name,
        queueOrder = queueOrder,
        averageSpeedBytesPerSec = averageSpeedBytesPerSec,
        etaSeconds = etaSeconds,
        retryCount = retryCount,
        maxRetries = maxRetries,
        tempFilePath = tempFilePath,
        audioTrackUrl = audioTrackUrl,
        requiresMuxing = requiresMuxing,
        integrityVerified = integrityVerified,
        checksumSha256 = checksumSha256
    )
}

class RoomProjectRepository(private val dao: StudioProjectDao) : ProjectRepository {
    override val projects: Flow<List<StudioProject>> = dao.observeAll().map { list ->
        list.map { e ->
            StudioProject(
                id = e.id,
                name = e.name,
                type = runCatching { ProjectType.valueOf(e.type) }.getOrDefault(ProjectType.VIDEO),
                sourceUri = e.sourceUri,
                outputUri = e.outputUri,
                notes = e.notes,
                metadataJson = e.metadataJson,
                createdAtMs = e.createdAtMs,
                updatedAtMs = e.updatedAtMs
            )
        }
    }

    override suspend fun upsertProject(project: StudioProject) {
        dao.upsert(
            StudioProjectEntity(
                id = project.id,
                name = project.name,
                type = project.type.name,
                sourceUri = project.sourceUri,
                outputUri = project.outputUri,
                notes = project.notes,
                metadataJson = project.metadataJson,
                createdAtMs = project.createdAtMs,
                updatedAtMs = project.updatedAtMs
            )
        )
    }

    override suspend fun deleteProject(id: String) = dao.deleteById(id)
}

class RoomAutomationRepository(private val dao: AutomationRuleDao) : AutomationRepository {
    override val rules: Flow<List<AutomationRule>> = dao.observeAll().map { list ->
        list.map { e ->
            AutomationRule(
                id = e.id,
                title = e.title,
                description = e.description,
                ruleType = e.ruleType,
                enabled = e.enabled,
                intervalHours = e.intervalHours,
                lastRunMs = e.lastRunMs
            )
        }
    }

    override suspend fun upsertRule(rule: AutomationRule) {
        dao.upsert(
            AutomationRuleEntity(
                id = rule.id,
                title = rule.title,
                description = rule.description,
                ruleType = rule.ruleType,
                enabled = rule.enabled,
                intervalHours = rule.intervalHours,
                lastRunMs = rule.lastRunMs
            )
        )
    }

    override suspend fun toggleRule(id: String, enabled: Boolean) = dao.setEnabled(id, enabled)
    override suspend fun markExecuted(id: String, timestampMs: Long) = dao.setLastRun(id, timestampMs)
}

class RoomNotificationRepository(private val dao: NotificationDao) : NotificationRepository {
    override val notifications: Flow<List<AppNotificationRecord>> = dao.observeAll().map { list ->
        list.map { e ->
            AppNotificationRecord(
                id = e.id,
                title = e.title,
                message = e.message,
                category = e.category,
                isRead = e.isRead,
                createdAtMs = e.createdAtMs
            )
        }
    }

    override suspend fun addNotification(record: AppNotificationRecord) {
        dao.insert(
            NotificationEntity(
                id = record.id,
                title = record.title,
                message = record.message,
                category = record.category,
                isRead = record.isRead,
                createdAtMs = record.createdAtMs
            )
        )
    }

    override suspend fun markAllRead() = dao.markAllRead()
    override suspend fun clearAll() = dao.clearAll()
}

class RoomBackupRepository(private val dao: BackupRecordDao) : BackupRepository {
    override val backups: Flow<List<BackupRecord>> = dao.observeAll().map { list ->
        list.map { e ->
            BackupRecord(
                id = e.id,
                fileName = e.fileName,
                encrypted = e.encrypted,
                sizeBytes = e.sizeBytes,
                itemCount = e.itemCount,
                createdAtMs = e.createdAtMs
            )
        }
    }

    override suspend fun recordBackup(record: BackupRecord) {
        dao.insert(
            BackupRecordEntity(
                id = record.id,
                fileName = record.fileName,
                encrypted = record.encrypted,
                sizeBytes = record.sizeBytes,
                itemCount = record.itemCount,
                createdAtMs = record.createdAtMs
            )
        )
    }
}

class RoomSmartLinkInboxRepository(
    private val dao: SmartInboxDao
) : com.vidiohatak.domain.SmartLinkInboxRepository {
    override val inboxItems: Flow<List<com.vidiohatak.domain.SmartInboxItem>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getByCanonicalUrl(canonicalUrl: String): com.vidiohatak.domain.SmartInboxItem? =
        dao.getByCanonicalUrl(canonicalUrl)?.toDomain()

    override suspend fun upsertItem(item: com.vidiohatak.domain.SmartInboxItem) {
        val existing = dao.getByCanonicalUrl(item.canonicalUrl)
        val merged = if (existing != null) {
            item.copy(
                id = existing.id,
                receivedAtMs = existing.receivedAtMs,
                isQueued = existing.isQueued || item.isQueued,
                downloadStatus = item.downloadStatus
                    ?: existing.downloadStatus?.let { runCatching { DownloadStatus.valueOf(it) }.getOrNull() }
            )
        } else {
            item
        }
        dao.upsert(merged.toEntity())
    }

    override suspend fun upsertAll(items: List<com.vidiohatak.domain.SmartInboxItem>): Int {
        if (items.isEmpty()) return 0
        val existingMap = dao.getAllOnce().associateBy { it.canonicalUrl }.toMutableMap()
        val toSave = mutableListOf<SmartInboxEntity>()
        var addedCount = 0
        for (item in items.distinctBy { it.canonicalUrl }) {
            val existing = existingMap[item.canonicalUrl]
            if (existing == null) {
                addedCount++
                val entity = item.toEntity()
                toSave.add(entity)
                existingMap[item.canonicalUrl] = entity
            } else {
                val entity = item.copy(
                    id = existing.id,
                    receivedAtMs = existing.receivedAtMs,
                    isQueued = existing.isQueued || item.isQueued,
                    title = if (item.title.isNotBlank() && item.title != item.url) item.title else existing.title
                ).toEntity()
                toSave.add(entity)
            }
        }
        dao.upsertAll(toSave)
        return addedCount
    }

    override suspend fun setQueued(id: String, queued: Boolean) {
        dao.setQueued(id, queued, System.currentTimeMillis())
    }

    override suspend fun updateDownloadStatus(canonicalUrl: String, status: DownloadStatus?) {
        dao.updateDownloadStatusByCanonicalUrl(canonicalUrl, status?.name, System.currentTimeMillis())
    }

    override suspend fun deleteItem(id: String) = dao.deleteById(id)

    override suspend fun clearAll() = dao.clearAll()

    override suspend fun deduplicate(): Int {
        val all = dao.getAllOnce().sortedByDescending { it.updatedAtMs }
        val seen = HashSet<String>()
        var removed = 0
        for (item in all) {
            if (!seen.add(item.canonicalUrl)) {
                dao.deleteById(item.id)
                removed++
            }
        }
        return removed
    }

    private fun SmartInboxEntity.toDomain() = com.vidiohatak.domain.SmartInboxItem(
        id = id,
        url = url,
        canonicalUrl = canonicalUrl,
        title = title,
        platform = runCatching { com.vidiohatak.domain.LinkPlatform.valueOf(platform) }
            .getOrDefault(com.vidiohatak.domain.LinkPlatform.WEB_GENERIC),
        contentType = runCatching { com.vidiohatak.domain.LinkContentType.valueOf(contentType) }
            .getOrDefault(com.vidiohatak.domain.LinkContentType.UNKNOWN),
        source = runCatching { com.vidiohatak.domain.LinkSource.valueOf(source) }
            .getOrDefault(com.vidiohatak.domain.LinkSource.MANUAL),
        analysisStatus = runCatching { com.vidiohatak.domain.InboxAnalysisStatus.valueOf(analysisStatus) }
            .getOrDefault(com.vidiohatak.domain.InboxAnalysisStatus.PENDING),
        downloadStatus = downloadStatus?.let { runCatching { DownloadStatus.valueOf(it) }.getOrNull() },
        isQueued = isQueued,
        isDirectDownloadable = isDirectDownloadable,
        mimeType = mimeType,
        thumbnailUrl = thumbnailUrl,
        restrictionReason = restrictionReason,
        inspectionJson = inspectionJson,
        receivedAtMs = receivedAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun com.vidiohatak.domain.SmartInboxItem.toEntity() = SmartInboxEntity(
        id = id,
        url = url,
        canonicalUrl = canonicalUrl,
        title = title,
        platform = platform.name,
        contentType = contentType.name,
        source = source.name,
        analysisStatus = analysisStatus.name,
        downloadStatus = downloadStatus?.name,
        isQueued = isQueued,
        isDirectDownloadable = isDirectDownloadable,
        mimeType = mimeType,
        thumbnailUrl = thumbnailUrl,
        restrictionReason = restrictionReason,
        inspectionJson = inspectionJson,
        receivedAtMs = receivedAtMs,
        updatedAtMs = updatedAtMs
    )
}
