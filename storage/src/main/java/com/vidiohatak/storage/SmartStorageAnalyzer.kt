package com.vidiohatak.storage

import android.content.Context
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.SmartStorageAudit
import com.vidiohatak.domain.StorageCleanupSuggestion
import com.vidiohatak.domain.StorageFileCategory
import com.vidiohatak.domain.StorageFileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class SmartStorageAnalyzer(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    /**
     * Audits device and app workspace storage cleanly without auto-deleting any file.
     */
    suspend fun analyze(
        minFreeThresholdMb: Int = 200,
        duplicateFilesCount: Int = 0,
        duplicatePotentialSavingsBytes: Long = 0L,
        oldAgeDays: Int = 30
    ): SmartStorageAudit = withContext(Dispatchers.IO) {
        val summary = storageManager.getStorageSummary()
        val allEntries = mutableListOf<StorageFileEntry>()

        collectEntries(storageManager.downloadsDir, "التنزيلات", allEntries, isTempDir = false)
        collectEntries(storageManager.exportsDir, "التصدير", allEntries, isTempDir = false)
        collectEntries(storageManager.subtitlesDir, "الترجمات", allEntries, isTempDir = false)
        collectEntries(storageManager.backupsDir, "النسخ الاحتياطية", allEntries, isTempDir = false)
        collectEntries(storageManager.tempDir, "الملفات المؤقتة", allEntries, isTempDir = true)
        collectEntries(context.cacheDir, "ذاكرة التخزين المؤقت", allEntries, isTempDir = true)

        val uniqueEntries = allEntries.distinctBy { it.path }

        val videosBytes = uniqueEntries.filter { it.category == StorageFileCategory.VIDEO }.sumOf { it.sizeBytes }
        val audiosBytes = uniqueEntries.filter { it.category == StorageFileCategory.AUDIO }.sumOf { it.sizeBytes }
        val imagesBytes = uniqueEntries.filter { it.category == StorageFileCategory.IMAGE }.sumOf { it.sizeBytes }
        val tempFilesBytes = uniqueEntries.filter { it.category == StorageFileCategory.TEMP }.sumOf { it.sizeBytes }

        val largestFiles = uniqueEntries
            .filter { it.sizeBytes > 0L }
            .sortedByDescending { it.sizeBytes }
            .take(25)

        val cutoffMs = System.currentTimeMillis() - (oldAgeDays.toLong() * 24L * 3600L * 1000L)
        val oldFiles = uniqueEntries
            .filter { it.category != StorageFileCategory.TEMP && it.lastModifiedMs in 1L until cutoffMs }
            .sortedByDescending { it.sizeBytes }
            .take(25)

        val thresholdBytes = minFreeThresholdMb.coerceAtLeast(50).toLong() * 1024L * 1024L
        val isLowStorage = summary.freeDeviceBytes in 1L until thresholdBytes

        val suggestions = buildList {
            if (tempFilesBytes > 0L) {
                add(
                    StorageCleanupSuggestion(
                        id = "clean_temp",
                        title = "تنظيف الملفات المؤقتة",
                        description = "يمكن تحرير ${Formatters.formatBytes(tempFilesBytes)} من الكاش ومخلفات التصدير المؤقتة بأمان دون مساس بملفاتك.",
                        potentialBytes = tempFilesBytes,
                        actionKey = "CLEAN_TEMP"
                    )
                )
            }
            if (duplicateFilesCount > 0 && duplicatePotentialSavingsBytes > 0L) {
                add(
                    StorageCleanupSuggestion(
                        id = "review_duplicates",
                        title = "مراجعة الملفات المكررة ($duplicateFilesCount)",
                        description = "يوجد تكرارات يمكن استعراضها يدوياً لتوفير ما يصل إلى ${Formatters.formatBytes(duplicatePotentialSavingsBytes)}.",
                        potentialBytes = duplicatePotentialSavingsBytes,
                        actionKey = "OPEN_DUPLICATES"
                    )
                )
            }
            if (oldFiles.isNotEmpty()) {
                val oldTotal = oldFiles.sumOf { it.sizeBytes }
                add(
                    StorageCleanupSuggestion(
                        id = "review_old_files",
                        title = "مراجعة الملفات القديمة (+$oldAgeDays يوماً)",
                        description = "يوجد ${oldFiles.size} ملفات قديمة بحجم إجمالي ${Formatters.formatBytes(oldTotal)} يمكنك أرشفتها أو نقلها للخزنة أو حذفها يدوياً.",
                        potentialBytes = oldTotal,
                        actionKey = "REVIEW_OLD"
                    )
                )
            }
            val hugeFiles = largestFiles.filter { it.sizeBytes >= 100L * 1024L * 1024L }
            if (hugeFiles.isNotEmpty()) {
                add(
                    StorageCleanupSuggestion(
                        id = "compress_large_videos",
                        title = "ضغط الملفات الضخمة (${hugeFiles.size})",
                        description = "بعض الملفات تتجاوز 100 MB؛ يمكنك ضغطها عبر استوديو الفيديو لتقليل المساحة مع الحفاظ على الأصل.",
                        potentialBytes = hugeFiles.sumOf { it.sizeBytes / 3 },
                        actionKey = "COMPRESS_LARGE"
                    )
                )
            }
        }

        SmartStorageAudit(
            totalDeviceBytes = summary.totalDeviceBytes,
            usedDeviceBytes = summary.usedDeviceBytes,
            freeDeviceBytes = summary.freeDeviceBytes,
            videosBytes = videosBytes,
            audiosBytes = audiosBytes,
            imagesBytes = imagesBytes,
            tempFilesBytes = tempFilesBytes,
            largestFiles = largestFiles,
            oldFiles = oldFiles,
            duplicateFilesCount = duplicateFilesCount,
            duplicatePotentialSavingsBytes = duplicatePotentialSavingsBytes,
            isLowStorageWarning = isLowStorage,
            minFreeThresholdMb = minFreeThresholdMb,
            suggestions = suggestions
        )
    }

    suspend fun cleanTempOnly(): Long = storageManager.clearTempCache()

    private fun collectEntries(
        dir: File,
        locationLabel: String,
        out: MutableList<StorageFileEntry>,
        isTempDir: Boolean
    ) {
        if (!dir.exists()) return
        if (dir.isFile) {
            out.add(toEntry(dir, locationLabel, isTempDir))
            return
        }
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                if (child.name == "private_vault") return@forEach
                collectEntries(child, locationLabel, out, isTempDir)
            } else if (child.isFile) {
                out.add(toEntry(child, locationLabel, isTempDir))
            }
        }
    }

    private fun toEntry(file: File, locationLabel: String, isTempDir: Boolean): StorageFileEntry {
        val ext = file.extension.lowercase()
        val category = when {
            isTempDir || ext in listOf("vhpart", "tmp", "part", "cache") -> StorageFileCategory.TEMP
            ext in listOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts") -> StorageFileCategory.VIDEO
            ext in listOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus") -> StorageFileCategory.AUDIO
            ext in listOf("jpg", "jpeg", "png", "webp", "gif") -> StorageFileCategory.IMAGE
            ext in listOf("srt", "vtt") -> StorageFileCategory.SUBTITLE
            else -> StorageFileCategory.OTHER
        }
        return StorageFileEntry(
            path = file.absolutePath,
            name = file.name,
            category = category,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            locationLabel = locationLabel
        )
    }
}
