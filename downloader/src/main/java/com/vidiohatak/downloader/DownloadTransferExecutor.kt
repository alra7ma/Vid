package com.vidiohatak.downloader

import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.DownloadErrorLogEntry
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed interface TransferOutcome {
    data class Completed(val destFile: File, val totalBytes: Long, val sha256: String?) : TransferOutcome
    data object Paused : TransferOutcome
    data object Cancelled : TransferOutcome
    data class RetryScheduled(val reason: String, val delaySeconds: Long, val nextAttempt: Int) : TransferOutcome
    data class Failed(val reason: String, val httpCode: Int?, val isPermanent: Boolean) : TransferOutcome
}

class DownloadTransferExecutor(
    private val okHttpClient: OkHttpClient,
    private val downloadRepository: DownloadRepository,
    private val availableFreeBytesProvider: () -> Long,
    private val muxer: suspend (File, File, File) -> AppResult<File> = AudioVideoMuxer::muxVideoAndAudio
) {
    suspend fun execute(
        taskId: String,
        tempDir: File,
        schedulerConfig: DownloadSchedulerConfig,
        isStoppedCheck: () -> Boolean
    ): TransferOutcome = withContext(Dispatchers.IO) {
        var initialTask: DownloadTask? = null
        var partFile: File? = null
        return@withContext try {
            val loadedTask = downloadRepository.getDownloadById(taskId)
                ?: return@withContext TransferOutcome.Failed("لم يتم العثور على مهمة التنزيل.", null, true)
            initialTask = loadedTask

            if (loadedTask.status == DownloadStatus.CANCELLED) {
                return@withContext TransferOutcome.Cancelled
            }

            val destPath = loadedTask.destinationPath
                ?: return@withContext TransferOutcome.Failed("مسار الحفظ غير محدد.", null, true)
            val destFile = File(destPath)
            destFile.parentFile?.mkdirs()
            tempDir.mkdirs()

            val localPartFile = loadedTask.tempFilePath?.let { File(it) }
                ?: File(tempDir, "${loadedTask.id}.vhpart")
            localPartFile.parentFile?.mkdirs()
            partFile = localPartFile

            // Verify device storage headroom before starting transfer
            val minRequiredHeadroom = schedulerConfig.minFreeStorageMb.toLong() * 1024L * 1024L
            val remainingEstimate = if (loadedTask.totalBytes > 0L) {
                (loadedTask.totalBytes - localPartFile.length()).coerceAtLeast(0L)
            } else 0L
            val freeBytes = availableFreeBytesProvider()
            if (freeBytes > 0L && freeBytes < (minRequiredHeadroom + remainingEstimate)) {
                val msg = "المساحة التخزينية المتاحة غير كافية (المطلوب هامش ${schedulerConfig.minFreeStorageMb} MB على الأقل)."
                recordError(loadedTask, msg, null, loadedTask.retryCount, isPermanent = true)
                downloadRepository.markFailed(taskId, msg)
                return@withContext TransferOutcome.Failed(msg, null, true)
            }

            downloadRepository.upsertDownload(
                loadedTask.copy(
                    status = DownloadStatus.DOWNLOADING,
                    tempFilePath = localPartFile.absolutePath,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            )

            val isHls = loadedTask.mimeType.contains("mpegurl", ignoreCase = true) ||
                loadedTask.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

            val transferError = if (isHls) {
                downloadHlsStream(
                    task = loadedTask,
                    playlistUrl = loadedTask.url,
                    partFile = localPartFile,
                    schedulerConfig = schedulerConfig,
                    isStoppedCheck = isStoppedCheck
                )
            } else {
                downloadSingleFile(
                    task = loadedTask,
                    targetUrl = loadedTask.url,
                    partFile = localPartFile,
                    reportProgressToDb = true,
                    schedulerConfig = schedulerConfig,
                    isStoppedCheck = isStoppedCheck
                )
            }

            if (transferError != null) {
                return@withContext transferError
            }

            // Optional A/V muxing when a separate audio track URL is provided
            val audioTrackUrl = loadedTask.audioTrackUrl
            val finalCandidateFile = if (loadedTask.requiresMuxing && !audioTrackUrl.isNullOrBlank()) {
                val audioPartFile = File(tempDir, "${loadedTask.id}_audio.vhpart")
                val audioTransfer = downloadSingleFile(
                    task = loadedTask,
                    targetUrl = audioTrackUrl,
                    partFile = audioPartFile,
                    reportProgressToDb = false,
                    schedulerConfig = schedulerConfig,
                    isStoppedCheck = isStoppedCheck
                )
                if (audioTransfer != null) {
                    return@withContext audioTransfer
                }
                val muxedTemp = File(tempDir, "${loadedTask.id}_muxed.vhpart")
                when (val muxResult = muxer(localPartFile, audioPartFile, muxedTemp)) {
                    is AppResult.Success -> {
                        localPartFile.delete()
                        audioPartFile.delete()
                        muxResult.data
                    }
                    is AppResult.Error -> {
                        audioPartFile.delete()
                        muxedTemp.delete()
                        recordError(loadedTask, muxResult.message, null, loadedTask.retryCount, isPermanent = true)
                        downloadRepository.markFailed(taskId, muxResult.message)
                        return@withContext TransferOutcome.Failed(muxResult.message, null, true)
                    }
                }
            } else {
                localPartFile
            }

            // Reload latest expected size (might have been discovered during HTTP response)
            val latestTask = downloadRepository.getDownloadById(taskId) ?: loadedTask
            val expectedVerifyBytes = if (!isHls && !loadedTask.requiresMuxing) latestTask.totalBytes else -1L
            val integrity = DownloadIntegrityVerifier.verify(
                file = finalCandidateFile,
                expectedSizeBytes = expectedVerifyBytes,
                expectedExt = loadedTask.formatExt,
                mimeType = loadedTask.mimeType,
                computeChecksum = true
            )

            if (!integrity.isValid) {
                val msg = integrity.failureReason ?: "فشل التحقق من سلامة الملف المنزّل."
                finalCandidateFile.delete()
                recordError(loadedTask, msg, null, loadedTask.retryCount, isPermanent = false)
                return@withContext handleFailureOrRetry(
                    task = latestTask,
                    classified = ClassifiedDownloadError(msg, null, isRetryable = true),
                    schedulerConfig = schedulerConfig
                )
            }

            // Atomic promote from .vhpart temp file to final destination file
            if (destFile.exists()) destFile.delete()
            val moved = finalCandidateFile.renameTo(destFile)
            if (!moved) {
                finalCandidateFile.copyTo(destFile, overwrite = true)
                finalCandidateFile.delete()
            }

            val finalSize = destFile.length()
            downloadRepository.markCompletedWithIntegrity(
                id = taskId,
                destinationPath = destFile.absolutePath,
                totalBytes = finalSize,
                checksumSha256 = integrity.sha256,
                verified = true
            )
            TransferOutcome.Completed(destFile, finalSize, integrity.sha256)
        } catch (ce: CancellationException) {
            val latest = runCatching { downloadRepository.getDownloadById(taskId) }.getOrNull()
            if (latest?.status == DownloadStatus.CANCELLED) {
                runCatching { partFile?.delete() }
                TransferOutcome.Cancelled
            } else {
                runCatching {
                    downloadRepository.updateDetailedProgress(
                        id = taskId,
                        downloadedBytes = partFile?.length() ?: 0L,
                        totalBytes = latest?.totalBytes ?: initialTask?.totalBytes ?: -1L,
                        speedBytesPerSec = 0L,
                        averageSpeedBytesPerSec = 0L,
                        etaSeconds = null,
                        status = DownloadStatus.PAUSED
                    )
                }
                TransferOutcome.Paused
            }
        } catch (t: Throwable) {
            val latest = runCatching { downloadRepository.getDownloadById(taskId) }.getOrNull() ?: initialTask
            val classified = DownloadErrorClassifier.classifyException(
                (t as? Exception) ?: RuntimeException(t.message ?: "خطأ غير متوقع أثناء التنزيل", t)
            )
            if (latest != null) {
                runCatching { handleFailureOrRetry(latest, classified, schedulerConfig) }
                    .getOrElse { TransferOutcome.Failed(classified.arabicMessage, classified.httpCode, true) }
            } else {
                TransferOutcome.Failed(classified.arabicMessage, classified.httpCode, true)
            }
        }
    }

    private suspend fun downloadSingleFile(
        task: DownloadTask,
        targetUrl: String,
        partFile: File,
        reportProgressToDb: Boolean,
        schedulerConfig: DownloadSchedulerConfig,
        isStoppedCheck: () -> Boolean
    ): TransferOutcome? {
        var existingBytes = if (task.supportsRange && partFile.exists()) partFile.length() else 0L
        var attemptsRangeReset = false

        while (true) {
            val reqBuilder = Request.Builder().url(targetUrl).get()
            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (response.code == 416 && existingBytes > 0L && !attemptsRangeReset) {
                    partFile.delete()
                    existingBytes = 0L
                    attemptsRangeReset = true
                    return@use
                }

                if (!response.isSuccessful && response.code != 206) {
                    val classified = DownloadErrorClassifier.classifyHttpCode(response.code)
                    return handleFailureOrRetry(task, classified, schedulerConfig)
                }

                val body = response.body ?: run {
                    val classified = ClassifiedDownloadError("استجابة فارغة من الخادم.", response.code, isRetryable = true)
                    return handleFailureOrRetry(task, classified, schedulerConfig)
                }

                val isResumed = response.code == 206 && existingBytes > 0L
                val serverSupportsRange = response.code == 206 ||
                    response.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true

                val totalBytes = if (isResumed) {
                    val rangeTotal = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                    rangeTotal ?: (existingBytes + body.contentLength().coerceAtLeast(0L)).takeIf { body.contentLength() >= 0L } ?: task.totalBytes
                } else {
                    body.contentLength().takeIf { it > 0L } ?: task.totalBytes
                }

                if (!isResumed && partFile.exists()) {
                    partFile.delete()
                }

                var downloaded = if (isResumed) existingBytes else 0L
                if (reportProgressToDb) {
                    downloadRepository.upsertDownload(
                        task.copy(
                            status = DownloadStatus.DOWNLOADING,
                            totalBytes = totalBytes,
                            downloadedBytes = downloaded,
                            supportsRange = serverSupportsRange,
                            tempFilePath = partFile.absolutePath,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                }

                val sessionStartMs = System.currentTimeMillis()
                var sessionBytes = 0L
                var lastUiUpdateMs = sessionStartMs
                var bytesSinceUiUpdate = 0L
                var bytesSinceSpaceCheck = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile, isResumed).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val dbTask = if (bytesSinceUiUpdate == 0L) downloadRepository.getDownloadById(task.id) else null
                            if (dbTask?.status == DownloadStatus.CANCELLED) {
                                output.flush()
                                partFile.delete()
                                return TransferOutcome.Cancelled
                            }
                            if (dbTask?.status == DownloadStatus.PAUSED || isStoppedCheck()) {
                                output.flush()
                                if (reportProgressToDb) {
                                    downloadRepository.updateDetailedProgress(
                                        id = task.id,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = 0L,
                                        averageSpeedBytesPerSec = 0L,
                                        etaSeconds = null,
                                        status = DownloadStatus.PAUSED
                                    )
                                }
                                return TransferOutcome.Paused
                            }

                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            sessionBytes += read
                            bytesSinceUiUpdate += read
                            bytesSinceSpaceCheck += read

                            if (bytesSinceSpaceCheck >= 2L * 1024L * 1024L) {
                                bytesSinceSpaceCheck = 0L
                                val minFree = schedulerConfig.minFreeStorageMb.toLong() * 1024L * 1024L
                                val currentFree = availableFreeBytesProvider()
                                if (currentFree in 1 until minFree) {
                                    output.flush()
                                    val msg = "تم إيقاف التنزيل مؤقتاً بسبب انخفاض المساحة التخزينية المتاحة."
                                    downloadRepository.updateDetailedProgress(
                                        id = task.id,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = 0L,
                                        averageSpeedBytesPerSec = 0L,
                                        etaSeconds = null,
                                        status = DownloadStatus.PAUSED
                                    )
                                    recordError(task, msg, null, task.retryCount, isPermanent = false)
                                    return TransferOutcome.Paused
                                }
                            }

                            val now = System.currentTimeMillis()
                            val elapsedUi = now - lastUiUpdateMs
                            if (reportProgressToDb && elapsedUi >= 450L) {
                                val instantSpeed = (bytesSinceUiUpdate * 1000L) / elapsedUi.coerceAtLeast(1L)
                                val totalElapsed = (now - sessionStartMs).coerceAtLeast(1L)
                                val avgSpeed = (sessionBytes * 1000L) / totalElapsed
                                val eta = if (totalBytes > downloaded && avgSpeed > 0L) {
                                    (totalBytes - downloaded) / avgSpeed
                                } else null
                                downloadRepository.updateDetailedProgress(
                                    id = task.id,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = instantSpeed,
                                    averageSpeedBytesPerSec = avgSpeed,
                                    etaSeconds = eta,
                                    status = DownloadStatus.DOWNLOADING
                                )
                                lastUiUpdateMs = now
                                bytesSinceUiUpdate = 0L
                            }
                        }
                        output.flush()
                    }
                }

                if (reportProgressToDb) {
                    val totalElapsed = (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(1L)
                    val avgSpeed = (sessionBytes * 1000L) / totalElapsed
                    downloadRepository.updateDetailedProgress(
                        id = task.id,
                        downloadedBytes = downloaded,
                        totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                        speedBytesPerSec = avgSpeed,
                        averageSpeedBytesPerSec = avgSpeed,
                        etaSeconds = 0L,
                        status = DownloadStatus.DOWNLOADING
                    )
                }
                return null
            }
        }
    }

    private suspend fun downloadHlsStream(
        task: DownloadTask,
        playlistUrl: String,
        partFile: File,
        schedulerConfig: DownloadSchedulerConfig,
        isStoppedCheck: () -> Boolean
    ): TransferOutcome? {
        val playlistText = okHttpClient.newCall(Request.Builder().url(playlistUrl).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                val classified = DownloadErrorClassifier.classifyHttpCode(resp.code)
                return handleFailureOrRetry(task, classified, schedulerConfig)
            }
            resp.body?.string().orEmpty()
        }

        val parsed = HlsPlaylistParser.parse(playlistText, playlistUrl)
        if (parsed.isDrmProtected) {
            val msg = parsed.drmReason ?: "البث محمي بتشفير DRM."
            recordError(task, msg, null, task.retryCount, isPermanent = true)
            downloadRepository.markFailed(task.id, msg)
            return TransferOutcome.Failed(msg, null, true)
        }
        val mediaParsed = if (parsed.isMasterPlaylist && parsed.qualityOptions.isNotEmpty()) {
            val variantUrl = parsed.qualityOptions.first().videoUrl
            val variantText = okHttpClient.newCall(Request.Builder().url(variantUrl).get().build()).execute().use { r ->
                if (!r.isSuccessful) {
                    return handleFailureOrRetry(task, DownloadErrorClassifier.classifyHttpCode(r.code), schedulerConfig)
                }
                r.body?.string().orEmpty()
            }
            HlsPlaylistParser.parse(variantText, variantUrl)
        } else {
            parsed
        }

        val allSegments = buildList {
            mediaParsed.initSegmentUrl?.let(::add)
            addAll(mediaParsed.mediaSegmentUrls)
        }
        if (allSegments.isEmpty()) {
            val msg = "لم يتم العثور على مقاطع قابلة للتنزيل في قائمة HLS."
            recordError(task, msg, null, task.retryCount, isPermanent = true)
            downloadRepository.markFailed(task.id, msg)
            return TransferOutcome.Failed(msg, null, true)
        }

        if (partFile.exists()) partFile.delete()
        var downloadedTotal = 0L
        val sessionStartMs = System.currentTimeMillis()
        val totalSegCount = allSegments.size

        FileOutputStream(partFile, false).use { output ->
            val buffer = ByteArray(16 * 1024)
            allSegments.forEachIndexed { idx, segUrl ->
                val dbTask = downloadRepository.getDownloadById(task.id)
                if (dbTask?.status == DownloadStatus.CANCELLED) {
                    output.flush()
                    partFile.delete()
                    return TransferOutcome.Cancelled
                }
                if (dbTask?.status == DownloadStatus.PAUSED || isStoppedCheck()) {
                    output.flush()
                    downloadRepository.updateDetailedProgress(
                        id = task.id,
                        downloadedBytes = downloadedTotal,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L,
                        averageSpeedBytesPerSec = 0L,
                        etaSeconds = null,
                        status = DownloadStatus.PAUSED
                    )
                    return TransferOutcome.Paused
                }

                okHttpClient.newCall(Request.Builder().url(segUrl).get().build()).execute().use { segResp ->
                    if (!segResp.isSuccessful) {
                        return handleFailureOrRetry(task, DownloadErrorClassifier.classifyHttpCode(segResp.code), schedulerConfig)
                    }
                    val body = segResp.body ?: return@use
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedTotal += read
                        }
                    }
                }

                val elapsed = (System.currentTimeMillis() - sessionStartMs).coerceAtLeast(1L)
                val avgSpeed = (downloadedTotal * 1000L) / elapsed
                val estimatedTotal = if (idx + 1 > 0) (downloadedTotal * totalSegCount) / (idx + 1) else -1L
                val eta = if (estimatedTotal > downloadedTotal && avgSpeed > 0L) (estimatedTotal - downloadedTotal) / avgSpeed else null
                downloadRepository.updateDetailedProgress(
                    id = task.id,
                    downloadedBytes = downloadedTotal,
                    totalBytes = estimatedTotal,
                    speedBytesPerSec = avgSpeed,
                    averageSpeedBytesPerSec = avgSpeed,
                    etaSeconds = eta,
                    status = DownloadStatus.DOWNLOADING
                )
            }
            output.flush()
        }
        return null
    }

    private suspend fun handleFailureOrRetry(
        task: DownloadTask,
        classified: ClassifiedDownloadError,
        schedulerConfig: DownloadSchedulerConfig
    ): TransferOutcome {
        val nextAttempt = task.retryCount + 1
        val canRetry = classified.isRetryable && task.retryCount < schedulerConfig.maxRetryCount
        recordError(
            task = task,
            message = classified.arabicMessage,
            httpCode = classified.httpCode,
            retryAttempt = task.retryCount,
            isPermanent = !canRetry
        )
        return if (canRetry) {
            val delaySeconds = DownloadErrorClassifier.computeRetryDelaySeconds(nextAttempt)
            downloadRepository.upsertDownload(
                task.copy(
                    status = DownloadStatus.QUEUED,
                    retryCount = nextAttempt,
                    maxRetries = schedulerConfig.maxRetryCount,
                    errorMessage = "${classified.arabicMessage} (إعادة محاولة $nextAttempt/${schedulerConfig.maxRetryCount} خلال ${delaySeconds}ث)",
                    speedBytesPerSec = 0L,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            TransferOutcome.RetryScheduled(classified.arabicMessage, delaySeconds, nextAttempt)
        } else {
            downloadRepository.markFailed(task.id, classified.arabicMessage)
            TransferOutcome.Failed(classified.arabicMessage, classified.httpCode, !classified.isRetryable)
        }
    }

    private suspend fun recordError(
        task: DownloadTask,
        message: String,
        httpCode: Int?,
        retryAttempt: Int,
        isPermanent: Boolean
    ) {
        downloadRepository.addErrorLog(
            DownloadErrorLogEntry(
                id = UUID.randomUUID().toString(),
                taskId = task.id,
                taskTitle = task.title,
                url = task.url,
                errorMessage = message,
                httpCode = httpCode,
                retryAttempt = retryAttempt,
                isPermanent = isPermanent,
                timestampMs = System.currentTimeMillis()
            )
        )
    }
}
