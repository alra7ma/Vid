package com.vidiohatak.storage

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.RecoveryIssue
import com.vidiohatak.domain.RecoveryIssueType
import com.vidiohatak.domain.RecoveryScanReport
import com.vidiohatak.domain.StudioProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

class MediaRecoveryManager(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    suspend fun scanForRecoverableIssues(
        projects: List<StudioProject>,
        downloads: List<DownloadTask>
    ): RecoveryScanReport = withContext(Dispatchers.IO) {
        val issues = mutableListOf<RecoveryIssue>()

        // 1. Check projects for missing source/output URIs or files
        projects.forEach { project ->
            val src = project.sourceUri
            if (!src.isNullOrBlank() && !isUriOrFileAccessible(src)) {
                issues.add(
                    RecoveryIssue(
                        id = "missing_proj_${project.id}",
                        type = RecoveryIssueType.MISSING_PROJECT_SOURCE,
                        title = "ملف المصدر مفقود: ${project.name}",
                        description = "المسار المرتبط بالمشروع (${src.takeLast(48)}) غير متاح حالياً. يمكنك إعادة ربطه يدوياً بأي ملف مطابق.",
                        targetPathOrUri = src,
                        projectId = project.id,
                        canAttemptAutoRepair = false
                    )
                )
            }
        }

        // 2. Check incomplete .vhpart downloads in tempDir
        storageManager.tempDir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".vhpart") || it.name.endsWith(".part")) }
            ?.forEach { partFile ->
                val linkedDownload = downloads.firstOrNull { it.tempFilePath == partFile.absolutePath }
                val title = linkedDownload?.title ?: partFile.name
                issues.add(
                    RecoveryIssue(
                        id = "part_${partFile.name.hashCode()}",
                        type = RecoveryIssueType.INCOMPLETE_DOWNLOAD_TEMP,
                        title = "ملف تنزيل غير مكتمل: $title",
                        description = "يحتوي على ${partFile.length() / 1024} كيلوبايت من البيانات المحفوظة مؤقتاً ويمكن استئنافه أو حذفه يدوياً.",
                        targetPathOrUri = partFile.absolutePath,
                        recoverableSizeBytes = partFile.length(),
                        canAttemptAutoRepair = linkedDownload != null && linkedDownload.status != DownloadStatus.COMPLETED
                    )
                )
            }

        // 3. Check 0-byte or unreadable media exports/downloads
        listOf(storageManager.downloadsDir, storageManager.exportsDir).forEach { dir ->
            dir.listFiles()?.filter { it.isFile }?.forEach { file ->
                val ext = file.extension.lowercase()
                if (file.length() == 0L) {
                    issues.add(
                        RecoveryIssue(
                            id = "zero_${file.absolutePath.hashCode()}",
                            type = RecoveryIssueType.ZERO_BYTE_OR_CORRUPTED,
                            title = "ملف فارغ (0 بايت): ${file.name}",
                            description = "تعذر استخدام هذا الملف لأنه فارغ تماماً وغالباً نتج عن انقطاع قبل البدء.",
                            targetPathOrUri = file.absolutePath,
                            recoverableSizeBytes = 0L,
                            canAttemptAutoRepair = false
                        )
                    )
                } else if (ext in listOf("mp4", "m4v", "mov", "m4a")) {
                    val hasValidTrack = quickVerifyMediaTrack(file)
                    if (!hasValidTrack) {
                        issues.add(
                            RecoveryIssue(
                                id = "corrupt_${file.absolutePath.hashCode()}",
                                type = RecoveryIssueType.ZERO_BYTE_OR_CORRUPTED,
                                title = "ملف وسائط يحتاج فحص/إصلاح: ${file.name}",
                                description = "تعذرت قراءة جدول المسارات القياسي. يمكن محاولة إعادة تغليف الحاوية بأمان دون ضمان النجاح إذا كان التلف شديداً.",
                                targetPathOrUri = file.absolutePath,
                                recoverableSizeBytes = file.length(),
                                canAttemptAutoRepair = true
                            )
                        )
                    }
                }
            }
        }

        // 4. Check autosaved Multi-Track project snapshot
        val autosaveFile = File(context.filesDir, "multitrack_autosave.json")
        val hasAutosave = autosaveFile.exists() && autosaveFile.length() > 16L
        if (hasAutosave) {
            issues.add(
                RecoveryIssue(
                    id = "autosave_multitrack",
                    type = RecoveryIssueType.RECOVERABLE_AUTOSAVE,
                    title = "مشروع محرر المسارات المحفوظ تلقائياً",
                    description = "تم العثور على نسخة حفظ تلقائي للخط الزمني متعدد المسارات ويمكن استئناف العمل عليها فوراً.",
                    targetPathOrUri = autosaveFile.absolutePath,
                    recoverableSizeBytes = autosaveFile.length(),
                    canAttemptAutoRepair = true
                )
            )
        }

        RecoveryScanReport(
            issues = issues,
            autosavedTimelineExists = hasAutosave,
            autosavedTimelineUpdatedMs = if (hasAutosave) autosaveFile.lastModified() else null
        )
    }

    fun isUriOrFileAccessible(uriOrPath: String): Boolean {
        val parsed = runCatching { Uri.parse(uriOrPath) }.getOrNull()
        if (parsed == null || parsed.scheme.isNullOrBlank() || parsed.scheme == "file") {
            val filePath = parsed?.path ?: uriOrPath
            val file = File(filePath)
            return file.exists() && file.length() > 0L
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun quickVerifyMediaTrack(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            extractor.trackCount > 0
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Attempts non-destructive MP4 container remuxing into a new file in exportsDir.
     * Explicitly never overwrites the original file and states that severely damaged headers
     * cannot be guaranteed full recovery.
     */
    suspend fun attemptSafeVideoRemuxRepair(sourcePath: String): AppResult<File> = withContext(Dispatchers.IO) {
        val srcFile = File(sourcePath)
        if (!srcFile.exists() || srcFile.length() == 0L) {
            return@withContext AppResult.Error("الملف المحدد مفقود أو فارغ ولا يمكن إصلاحه.")
        }
        val outFile = storageManager.createExportFile("repaired_${srcFile.nameWithoutExtension}", "mp4")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(srcFile.absolutePath)
            if (extractor.trackCount <= 0) {
                return@withContext AppResult.Error(
                    "تعذر استخلاص مسارات صالحة من الترويسة (إصلاح الملفات التالفة بشدة غير مضمون بدون فهارس المسار الأصلية)."
                )
            }
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = mutableMapOf<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val format: MediaFormat = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    trackMap[i] = muxer.addTrack(format)
                    extractor.selectTrack(i)
                }
            }
            if (trackMap.isEmpty()) {
                runCatching { outFile.delete() }
                return@withContext AppResult.Error("لم يتم العثور على مسارات فيديو أو صوت قابلة لإعادة التغليف.")
            }

            muxer.start()
            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = android.media.MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val srcTrack = extractor.sampleTrackIndex
                val dstTrack = trackMap[srcTrack]
                if (dstTrack != null) {
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    @Suppress("DEPRECATION")
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buffer, info)
                }
                extractor.advance()
            }
            muxer.stop()
            AppResult.Success(outFile)
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error(
                "تعذر إصلاح بنية الملف (${t.localizedMessage ?: "تلف شديد في الحاوية"})؛ إصلاح الملفات التالفة غير مضمون ولا يتم تعديل الأصل.",
                t
            )
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun removeTempArtifact(path: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        val canonicalTemp = runCatching { storageManager.tempDir.canonicalPath }.getOrNull() ?: return@withContext false
        val canonicalTarget = runCatching { file.canonicalPath }.getOrNull() ?: return@withContext false
        if (!canonicalTarget.startsWith(canonicalTemp)) return@withContext false
        file.delete()
    }
}
