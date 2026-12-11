package com.vidiohatak.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.LinkAnalysisResult
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.SmartMediaAnalysis
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.platform.MediaStorePublisher
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

object DownloaderDependencies {
    lateinit var okHttpClient: OkHttpClient
    lateinit var downloadRepository: DownloadRepository
    lateinit var preferencesRepository: PreferencesRepository
    lateinit var storageManager: StorageWorkspaceManager
    lateinit var notificationManager: AppNotificationManager
    lateinit var downloadController: DownloadController
    var mediaStorePublisher: MediaStorePublisher? = null

    fun isInitialized(): Boolean =
        ::okHttpClient.isInitialized &&
            ::downloadRepository.isInitialized &&
            ::preferencesRepository.isInitialized &&
            ::storageManager.isInitialized &&
            ::notificationManager.isInitialized &&
            ::downloadController.isInitialized
}

class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!DownloaderDependencies.isInitialized()) {
            return@withContext Result.failure()
        }
        val taskId = inputData.getString(KEY_TASK_ID) ?: return@withContext Result.failure()
        try {
            val config = runCatching {
                DownloaderDependencies.preferencesRepository.preferences.first().schedulerConfig
            }.getOrDefault(DownloadSchedulerConfig())

            val executor = DownloadTransferExecutor(
                okHttpClient = DownloaderDependencies.okHttpClient,
                downloadRepository = DownloaderDependencies.downloadRepository,
                availableFreeBytesProvider = { DownloaderDependencies.storageManager.getAvailableFreeBytes() }
            )

            val outcome = executor.execute(
                taskId = taskId,
                tempDir = DownloaderDependencies.storageManager.tempDir,
                schedulerConfig = config,
                isStoppedCheck = { isStopped }
            )

            when (outcome) {
                is TransferOutcome.Completed -> {
                    val completedTask = runCatching {
                        DownloaderDependencies.downloadRepository.getDownloadById(taskId)
                    }.getOrNull()
                    if (completedTask != null) {
                        runCatching {
                            DownloaderDependencies.mediaStorePublisher?.publishFile(
                                sourceFile = outcome.destFile,
                                mediaType = completedTask.mediaType,
                                mimeType = completedTask.mimeType,
                                subFolderName = "Vidiohatak"
                            )
                        }
                    }
                    runCatching {
                        DownloaderDependencies.notificationManager.postNotification(
                            title = "اكتمل التنزيل بنجاح",
                            message = "تم حفظ ${outcome.destFile.name} في Movies/Vidiohatak والتحقق من سلامته.",
                            channelId = AppNotificationManager.CHANNEL_DOWNLOADS,
                            category = "التنزيلات"
                        )
                    }
                    runCatching { DownloaderDependencies.downloadController.dispatchNextQueuedTasks() }
                    Result.success()
                }
                is TransferOutcome.RetryScheduled -> {
                    runCatching {
                        DownloaderDependencies.downloadController.scheduleRetryWorker(taskId, outcome.delaySeconds, config)
                    }
                    Result.success()
                }
                is TransferOutcome.Paused, TransferOutcome.Cancelled -> {
                    runCatching { DownloaderDependencies.downloadController.dispatchNextQueuedTasks() }
                    Result.success()
                }
                is TransferOutcome.Failed -> {
                    val taskTitle = runCatching {
                        DownloaderDependencies.downloadRepository.getDownloadById(taskId)?.title
                    }.getOrNull() ?: "مهمة تنزيل"
                    runCatching {
                        DownloaderDependencies.notificationManager.postNotification(
                            title = "تعذر إكمال التنزيل",
                            message = "$taskTitle: ${outcome.reason}",
                            channelId = AppNotificationManager.CHANNEL_DOWNLOADS,
                            category = "التنزيلات"
                        )
                    }
                    runCatching { DownloaderDependencies.downloadController.dispatchNextQueuedTasks() }
                    Result.failure()
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.failure()
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
    }
}

sealed interface EnqueueOutcome {
    data class Enqueued(val task: DownloadTask) : EnqueueOutcome
    data class DuplicateSkipped(val existingTask: DownloadTask) : EnqueueOutcome
    data class Rejected(val reason: String) : EnqueueOutcome
}

class DownloadController(
    private val context: Context,
    private val downloadRepository: DownloadRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageManager: StorageWorkspaceManager
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val dispatchMutex = Mutex()

    suspend fun enqueueDownloadOutcome(analysis: LinkAnalysisResult): EnqueueOutcome {
        return runCatching {
            enqueueFromDetails(
                url = analysis.resolvedUrl,
                title = analysis.title,
                suggestedFileName = analysis.suggestedFileName,
                mimeType = analysis.mimeType,
                mediaType = analysis.mediaType,
                totalBytes = analysis.contentLengthBytes,
                supportsRange = analysis.supportsRange,
                platform = LinkPlatform.DIRECT_MEDIA,
                thumbnailUrl = analysis.previewImageUrl,
                qualityLabel = "الأصل",
                formatExt = analysis.suggestedFileName.substringAfterLast('.', "mp4").lowercase().ifBlank { "mp4" },
                priority = DownloadPriority.NORMAL,
                audioTrackUrl = null,
                requiresMuxing = false
            )
        }.getOrElse { err ->
            EnqueueOutcome.Rejected(err.localizedMessage ?: "تعذر إضافة مهمة التنزيل.")
        }
    }

    suspend fun enqueueDownload(analysis: LinkAnalysisResult): DownloadTask {
        return when (val outcome = enqueueDownloadOutcome(analysis)) {
            is EnqueueOutcome.Enqueued -> outcome.task
            is EnqueueOutcome.DuplicateSkipped -> outcome.existingTask
            is EnqueueOutcome.Rejected -> throw IllegalStateException(outcome.reason)
        }
    }

    suspend fun enqueueSmartDownload(
        analysis: SmartMediaAnalysis,
        selectedQuality: MediaQualityOption,
        priority: DownloadPriority = DownloadPriority.NORMAL
    ): EnqueueOutcome {
        if (!analysis.isDownloadable) {
            return EnqueueOutcome.Rejected(analysis.restrictionNote ?: "هذا المحتوى غير متاح للتنزيل المباشر.")
        }
        val baseName = sanitizeBaseName(analysis.title)
        val ext = selectedQuality.formatExt.ifBlank { "mp4" }
        val suggestedName = "${baseName}_${selectedQuality.label.replace(" ", "_")}.$ext"
        val mediaType = when {
            !selectedQuality.hasVideo && selectedQuality.hasAudio -> MediaType.AUDIO
            analysis.inspectionReport.mediaType == MediaType.IMAGE -> MediaType.IMAGE
            else -> MediaType.VIDEO
        }
        return enqueueFromDetails(
            url = selectedQuality.videoUrl,
            title = analysis.title,
            suggestedFileName = suggestedName,
            mimeType = selectedQuality.mimeType,
            mediaType = mediaType,
            totalBytes = selectedQuality.expectedSizeBytes ?: -1L,
            supportsRange = analysis.supportsRange && !selectedQuality.isHlsVariant,
            platform = analysis.platform,
            thumbnailUrl = analysis.thumbnailUrl,
            qualityLabel = selectedQuality.label,
            formatExt = ext,
            priority = priority,
            audioTrackUrl = selectedQuality.audioUrl,
            requiresMuxing = selectedQuality.requiresMuxing
        )
    }

    private suspend fun enqueueFromDetails(
        url: String,
        title: String,
        suggestedFileName: String,
        mimeType: String,
        mediaType: MediaType,
        totalBytes: Long,
        supportsRange: Boolean,
        platform: LinkPlatform,
        thumbnailUrl: String?,
        qualityLabel: String,
        formatExt: String,
        priority: DownloadPriority,
        audioTrackUrl: String?,
        requiresMuxing: Boolean
    ): EnqueueOutcome {
        // Deduplication against existing active/queued/paused downloads with same URL + quality
        val duplicate = downloadRepository.findActiveOrQueuedByUrlAndQuality(url, qualityLabel)
        if (duplicate != null) {
            return EnqueueOutcome.DuplicateSkipped(duplicate)
        }

        val config = preferencesRepository.preferences.first().schedulerConfig
        val existingAll = downloadRepository.getAllDownloadsOnce()
        val nextOrder = (existingAll.maxOfOrNull { it.queueOrder } ?: 0) + 1
        val id = UUID.randomUUID().toString()
        val destFile = storageManager.createDownloadFile(suggestedFileName)
        val tempFile = File(storageManager.tempDir, "$id.vhpart")

        val task = DownloadTask(
            id = id,
            url = url,
            title = title,
            fileName = destFile.name,
            mimeType = mimeType,
            mediaType = mediaType,
            status = DownloadStatus.QUEUED,
            totalBytes = totalBytes,
            downloadedBytes = 0L,
            destinationPath = destFile.absolutePath,
            supportsRange = supportsRange,
            platform = platform,
            thumbnailUrl = thumbnailUrl,
            qualityLabel = qualityLabel,
            formatExt = formatExt,
            priority = priority,
            queueOrder = nextOrder,
            maxRetries = config.maxRetryCount,
            tempFilePath = tempFile.absolutePath,
            audioTrackUrl = audioTrackUrl,
            requiresMuxing = requiresMuxing
        )
        downloadRepository.upsertDownload(task)
        dispatchNextQueuedTasks()
        return EnqueueOutcome.Enqueued(task)
    }

    suspend fun dispatchNextQueuedTasks() = dispatchMutex.withLock {
        val config = preferencesRepository.preferences.first().schedulerConfig
        val all = downloadRepository.getAllDownloadsOnce()
        val activeCount = all.count { it.status == DownloadStatus.DOWNLOADING }
        val slotsAvailable = (config.maxConcurrentDownloads - activeCount).coerceAtLeast(0)
        if (slotsAvailable <= 0) return@withLock

        val candidates = all
            .filter { it.status == DownloadStatus.QUEUED }
            .sortedWith(
                compareByDescending<DownloadTask> { it.priority.weight }
                    .thenBy { it.queueOrder }
                    .thenBy { it.createdAtMs }
            )
            .take(slotsAvailable)

        candidates.forEach { task ->
            enqueueWorker(task.id, config, delaySeconds = 0L)
        }
    }

    fun scheduleRetryWorker(taskId: String, delaySeconds: Long, config: DownloadSchedulerConfig) {
        enqueueWorker(taskId, config, delaySeconds = delaySeconds)
    }

    suspend fun recoverPendingDownloads() {
        val all = downloadRepository.getAllDownloadsOnce()
        var recovered = false
        for (task in all) {
            if (task.status == DownloadStatus.DOWNLOADING) {
                downloadRepository.upsertDownload(
                    task.copy(
                        status = DownloadStatus.QUEUED,
                        speedBytesPerSec = 0L,
                        averageSpeedBytesPerSec = 0L,
                        etaSeconds = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                recovered = true
            } else if (task.status == DownloadStatus.QUEUED) {
                recovered = true
            }
        }
        if (recovered) {
            dispatchNextQueuedTasks()
        }
    }

    suspend fun pauseDownload(id: String) {
        runCatching { workManager.cancelUniqueWork(uniqueWorkName(id)) }
        val current = downloadRepository.getDownloadById(id) ?: return
        downloadRepository.updateDetailedProgress(
            id = id,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            speedBytesPerSec = 0L,
            averageSpeedBytesPerSec = 0L,
            etaSeconds = null,
            status = DownloadStatus.PAUSED
        )
        dispatchNextQueuedTasks()
    }

    suspend fun pauseAllActive() {
        val all = downloadRepository.getAllDownloadsOnce()
        all.filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
            .forEach { task ->
                runCatching { workManager.cancelUniqueWork(uniqueWorkName(task.id)) }
                downloadRepository.updateDetailedProgress(
                    id = task.id,
                    downloadedBytes = task.downloadedBytes,
                    totalBytes = task.totalBytes,
                    speedBytesPerSec = 0L,
                    averageSpeedBytesPerSec = 0L,
                    etaSeconds = null,
                    status = DownloadStatus.PAUSED
                )
            }
    }

    suspend fun resumeOrRetry(id: String) {
        val current = downloadRepository.getDownloadById(id) ?: return
        val config = preferencesRepository.preferences.first().schedulerConfig
        downloadRepository.upsertDownload(
            current.copy(
                status = DownloadStatus.QUEUED,
                retryCount = 0,
                maxRetries = config.maxRetryCount,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        dispatchNextQueuedTasks()
    }

    suspend fun resumeAllPausedAndFailed() {
        val config = preferencesRepository.preferences.first().schedulerConfig
        val all = downloadRepository.getAllDownloadsOnce()
        all.filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            .forEach { task ->
                downloadRepository.upsertDownload(
                    task.copy(
                        status = DownloadStatus.QUEUED,
                        retryCount = 0,
                        maxRetries = config.maxRetryCount,
                        errorMessage = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        dispatchNextQueuedTasks()
    }

    suspend fun cancelTask(id: String) {
        runCatching { workManager.cancelUniqueWork(uniqueWorkName(id)) }
        val current = downloadRepository.getDownloadById(id)
        cleanupTempFiles(current)
        downloadRepository.markCancelled(id)
        dispatchNextQueuedTasks()
    }

    suspend fun cancelSelected(ids: Set<String>) {
        ids.forEach { id ->
            runCatching { workManager.cancelUniqueWork(uniqueWorkName(id)) }
            val current = downloadRepository.getDownloadById(id)
            cleanupTempFiles(current)
            downloadRepository.markCancelled(id)
        }
        dispatchNextQueuedTasks()
    }

    suspend fun cancelAndDelete(id: String) {
        runCatching { workManager.cancelUniqueWork(uniqueWorkName(id)) }
        val current = downloadRepository.getDownloadById(id)
        cleanupTempFiles(current)
        current?.destinationPath?.let { path ->
            runCatching { File(path).delete() }
        }
        downloadRepository.deleteDownload(id)
        dispatchNextQueuedTasks()
    }

    suspend fun updatePriority(id: String, priority: DownloadPriority) {
        downloadRepository.updatePriority(id, priority)
        dispatchNextQueuedTasks()
    }

    suspend fun moveTaskInQueue(id: String, moveUp: Boolean) {
        val ordered = downloadRepository.getAllDownloadsOnce()
            .sortedWith(compareBy<DownloadTask> { it.queueOrder }.thenByDescending { it.updatedAtMs })
            .toMutableList()
        val index = ordered.indexOfFirst { it.id == id }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in ordered.indices) return
        val item = ordered.removeAt(index)
        ordered.add(targetIndex, item)
        ordered.forEachIndexed { idx, task ->
            downloadRepository.updateQueueOrder(task.id, idx)
        }
    }

    suspend fun clearHistory() {
        downloadRepository.clearHistory()
    }

    suspend fun clearErrorLogs() {
        downloadRepository.clearErrorLogs()
    }

    private fun cleanupTempFiles(task: DownloadTask?) {
        if (task == null) return
        runCatching {
            task.tempFilePath?.let { File(it).delete() }
            task.destinationPath?.let { File("$it.part").delete() }
            File(storageManager.tempDir, "${task.id}.vhpart").delete()
            File(storageManager.tempDir, "${task.id}_audio.vhpart").delete()
            File(storageManager.tempDir, "${task.id}_muxed.vhpart").delete()
        }
    }

    private fun enqueueWorker(
        taskId: String,
        config: DownloadSchedulerConfig,
        delaySeconds: Long
    ) {
        val networkType = if (config.wifiOnly || !config.allowCellular) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(config.deferOnLowBattery)
            .build()

        val builder = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(Data.Builder().putString(DownloadWorker.KEY_TASK_ID, taskId).build())
            .setConstraints(constraints)
        if (delaySeconds > 0L) {
            builder.setInitialDelay(delaySeconds, TimeUnit.SECONDS)
        }

        runCatching {
            workManager.enqueueUniqueWork(
                uniqueWorkName(taskId),
                ExistingWorkPolicy.REPLACE,
                builder.build()
            )
        }
    }

    private fun uniqueWorkName(taskId: String) = "vidiohatak_dl_$taskId"

    private fun sanitizeBaseName(title: String): String {
        val clean = title.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_").trim().take(48)
        return clean.ifBlank { "vidiohatak_${System.currentTimeMillis()}" }
    }
}
