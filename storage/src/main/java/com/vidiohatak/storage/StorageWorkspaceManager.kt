package com.vidiohatak.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.vidiohatak.domain.StorageSummary
import com.vidiohatak.platform.StorageStatsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class StorageWorkspaceManager(
    private val context: Context,
    private val storageStatsHelper: StorageStatsHelper
) {
    private val baseExternalDir: File
        get() = context.getExternalFilesDir(null) ?: context.filesDir

    val downloadsDir: File
        get() = File(baseExternalDir, "downloads").apply { mkdirs() }

    val exportsDir: File
        get() = File(baseExternalDir, "exports").apply { mkdirs() }

    val subtitlesDir: File
        get() = File(baseExternalDir, "subtitles").apply { mkdirs() }

    val backupsDir: File
        get() = File(baseExternalDir, "backups").apply { mkdirs() }

    val tempDir: File
        get() = File(context.cacheDir, "vidiohatak_temp").apply { mkdirs() }

    fun allWorkspaceMediaDirs(): List<File> = listOf(downloadsDir, exportsDir, subtitlesDir)

    fun createExportFile(prefix: String, extension: String): File {
        val sanitized = prefix.replace(Regex("[^a-zA-Z0-9_\\-\u0600-\u06FF]"), "_").take(32).ifBlank { "media" }
        return File(exportsDir, "${sanitized}_${System.currentTimeMillis()}.$extension")
    }

    fun createDownloadFile(fileName: String): File {
        val cleanName = fileName
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
            .replace("..", "_")
            .trim('.', ' ')
            .ifBlank { "download_${System.currentTimeMillis()}" }
        var candidate = File(downloadsDir, cleanName)
        if (candidate.exists()) {
            val dotIdx = cleanName.lastIndexOf('.')
            val base = if (dotIdx > 0) cleanName.substring(0, dotIdx) else cleanName
            val ext = if (dotIdx > 0) cleanName.substring(dotIdx) else ""
            candidate = File(downloadsDir, "${base}_${System.currentTimeMillis()}$ext")
        }
        return candidate
    }

    suspend fun getStorageSummary(): StorageSummary = withContext(Dispatchers.IO) {
        val (total, free) = storageStatsHelper.getDeviceStorage()
        StorageSummary(
            totalDeviceBytes = total,
            freeDeviceBytes = free,
            appDownloadsBytes = directorySize(downloadsDir),
            appExportsBytes = directorySize(exportsDir) + directorySize(subtitlesDir),
            appCacheBytes = directorySize(tempDir) + directorySize(context.cacheDir)
        )
    }

    fun getAvailableFreeBytes(): Long = storageStatsHelper.getDeviceStorage().second

    suspend fun clearTempCache(): Long = withContext(Dispatchers.IO) {
        val before = directorySize(tempDir)
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
        before
    }

    suspend fun clearOldTempFiles(olderThanMs: Long): Long = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - olderThanMs
        var freed = 0L
        tempDir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                freed += file.length()
                file.deleteRecursively()
            }
        }
        freed
    }

    suspend fun copyUriToTempFile(uri: Uri, fallbackExt: String = "tmp"): File? = withContext(Dispatchers.IO) {
        val rawName = resolveDisplayName(uri) ?: "input_${System.currentTimeMillis()}.$fallbackExt"
        val cleanName = rawName.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim('.')
            .take(80)
            .ifBlank { "input_${System.currentTimeMillis()}.$fallbackExt" }
        val outFile = File(tempDir, "${System.currentTimeMillis()}_$cleanName")
        runCatching {
            outFile.parentFile?.mkdirs()
            val opened = context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
            if (!opened) {
                outFile.delete()
                null
            } else {
                outFile.takeIf { it.exists() && it.length() > 0L }
            }
        }.getOrNull()
    }

    suspend fun copyFileToSafUri(sourceFile: File, targetUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            } != null
        }.getOrDefault(false)
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }
}
