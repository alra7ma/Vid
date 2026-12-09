package com.vidiohatak.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vidiohatak.domain.DefaultMediaCategories
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryScope
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaMetadataRecord
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.StudioProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class MediaIndexingEngine(
    private val context: Context,
    private val libraryRepository: MediaLibraryRepository
) {
    fun enrichItems(
        rawItems: List<MediaItem>,
        storedMetadata: List<MediaMetadataRecord>,
        categories: List<MediaCategory>,
        downloads: List<DownloadTask>,
        projects: List<StudioProject>,
        subtitleFilesContent: Map<String, String> = emptyMap()
    ): List<EnrichedMediaItem> {
        val metaMap = storedMetadata.associateBy { it.uriString }
        val categoryMap = (DefaultMediaCategories.ALL + categories).associate { it.id to it.nameAr }
        val downloadsByPath = downloads
            .mapNotNull { dl -> dl.destinationPath?.takeIf { it.isNotBlank() }?.let { path -> Uri.fromFile(File(path)).toString() to dl } }
            .toMap()
        val projectsByOutput = projects
            .mapNotNull { proj -> proj.outputUri?.takeIf { it.isNotBlank() }?.let { out -> out to proj } }
            .toMap()

        return rawItems.map { item ->
            val existing = metaMap[item.uriString]
            val dl = downloadsByPath[item.uriString]
            val proj = projectsByOutput[item.uriString]
            val folderName = existing?.folderName?.takeIf { it.isNotBlank() } ?: inferFolderName(item)

            val sidecarSubText = existing?.subtitleText?.takeIf { it.isNotBlank() }
                ?: findMatchingSubtitleText(item, subtitleFilesContent)

            val suggestedCat = if (existing == null || existing.categoryId.isBlank()) {
                SmartCategoryClassifier.suggestCategory(
                    title = item.title,
                    folderName = folderName,
                    notes = existing?.notes ?: proj?.notes.orEmpty(),
                    tags = existing?.tags.orEmpty(),
                    subtitleText = sidecarSubText,
                    transcriptText = existing?.indexedTranscriptText.orEmpty()
                )
            } else null

            val resolvedCategoryId = existing?.categoryId ?: suggestedCat?.categoryId ?: "cat_other"
            val categoryName = categoryMap[resolvedCategoryId] ?: "أخرى"

            val resolvedMeta = (existing ?: MediaMetadataRecord(
                uriString = item.uriString,
                categoryId = resolvedCategoryId,
                isCategoryAutoSuggested = true,
                folderName = folderName,
                durationMs = item.durationMs,
                width = item.width,
                height = item.height,
                platformHint = dl?.platform,
                qualityHint = dl?.qualityLabel,
                fingerprintSha256 = dl?.checksumSha256,
                subtitleText = sidecarSubText
            )).let { base ->
                base.copy(
                    platformHint = base.platformHint ?: dl?.platform,
                    qualityHint = base.qualityHint ?: dl?.qualityLabel,
                    fingerprintSha256 = base.fingerprintSha256 ?: dl?.checksumSha256,
                    durationMs = base.durationMs.takeIf { it > 0L } ?: item.durationMs,
                    width = base.width.takeIf { it > 0 } ?: item.width,
                    height = base.height.takeIf { it > 0 } ?: item.height,
                    subtitleText = base.subtitleText.ifBlank { sidecarSubText },
                    notes = base.notes.ifBlank { proj?.notes.orEmpty() }
                )
            }

            val isExtractedFrame = item.filePath?.contains("/frames", ignoreCase = true) == true ||
                item.title.startsWith("frame_", ignoreCase = true)
            val isProcessed = item.filePath?.contains("/exports/", ignoreCase = true) == true ||
                item.filePath?.contains("/subtitles/", ignoreCase = true) == true ||
                proj != null

            val scope = when {
                isExtractedFrame -> LibraryScope.EXTRACTED_FRAMES
                item.mediaType == MediaType.SUBTITLE -> LibraryScope.SUBTITLES
                item.mediaType == MediaType.VIDEO -> LibraryScope.VIDEOS
                item.mediaType == MediaType.AUDIO -> LibraryScope.AUDIOS
                item.mediaType == MediaType.IMAGE -> LibraryScope.IMAGES
                else -> LibraryScope.PROCESSED_FILES
            }

            EnrichedMediaItem(
                media = item,
                metadata = resolvedMeta,
                categoryName = categoryName,
                scope = scope,
                isDownloaded = dl != null || item.filePath?.contains("/downloads/", ignoreCase = true) == true,
                isProcessed = isProcessed,
                isExtractedFrame = isExtractedFrame,
                linkedProjectId = proj?.id,
                downloadStatus = dl?.status ?: if (item.filePath?.contains("/downloads/", ignoreCase = true) == true) DownloadStatus.COMPLETED else null,
                sourcePlatform = resolvedMeta.platformHint,
                qualityLabel = resolvedMeta.qualityHint
            )
        }
    }

    suspend fun computeFingerprintsForDuplicates(items: List<EnrichedMediaItem>): List<MediaMetadataRecord> =
        withContext(Dispatchers.IO) {
            val updated = mutableListOf<MediaMetadataRecord>()
            for (item in items.take(120)) {
                val current = item.metadata
                if (!current.fingerprintSha256.isNullOrBlank() &&
                    (!current.visualHashHex.isNullOrBlank() || item.media.mediaType == MediaType.AUDIO || item.media.mediaType == MediaType.SUBTITLE)
                ) {
                    continue
                }
                val uri = Uri.parse(item.media.uriString)
                val sha = current.fingerprintSha256 ?: computeSha256ForUri(uri, item.media.filePath)
                var w = current.width
                var h = current.height
                var dur = current.durationMs
                var br = current.bitrateBps
                var vHash = current.visualHashHex

                if (item.media.mediaType == MediaType.VIDEO || item.media.mediaType == MediaType.AUDIO) {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        retriever.setDataSource(context, uri)
                        if (w <= 0) w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        if (h <= 0) h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        if (dur <= 0L) dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        if (br <= 0) br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                        if (vHash == null && item.media.mediaType == MediaType.VIDEO) {
                            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                ?: retriever.getFrameAtTime(0L)
                            if (frame != null) {
                                vHash = computeDHashHex(frame)
                                frame.recycle()
                            }
                        }
                    }
                    runCatching { retriever.release() }
                } else if (item.media.mediaType == MediaType.IMAGE && vHash == null) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val bmp = BitmapFactory.decodeStream(stream, null, opts)
                            if (bmp != null) {
                                if (w <= 0) w = bmp.width
                                if (h <= 0) h = bmp.height
                                vHash = computeDHashHex(bmp)
                                bmp.recycle()
                            }
                        }
                    }
                }

                val next = current.copy(
                    fingerprintSha256 = sha,
                    visualHashHex = vHash,
                    width = w,
                    height = h,
                    durationMs = dur,
                    bitrateBps = br,
                    updatedAtMs = System.currentTimeMillis()
                )
                updated.add(next)
            }
            if (updated.isNotEmpty()) {
                libraryRepository.upsertMetadataBatch(updated)
            }
            updated
        }

    fun loadWorkspaceSubtitlesText(subtitlesDir: File): Map<String, String> {
        if (!subtitlesDir.exists() || !subtitlesDir.isDirectory) return emptyMap()
        val result = linkedMapOf<String, String>()
        subtitlesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.lowercase() in listOf("srt", "vtt") && file.length() <= 512 * 1024L) {
                runCatching {
                    val plain = stripSubtitleTimecodes(file.readText(Charsets.UTF_8))
                    result[file.nameWithoutExtension.lowercase()] = plain
                }
            }
        }
        return result
    }

    private fun findMatchingSubtitleText(item: MediaItem, subtitleMap: Map<String, String>): String {
        val fp = item.filePath
        if (item.mediaType == MediaType.SUBTITLE && !fp.isNullOrBlank()) {
            return runCatching {
                stripSubtitleTimecodes(File(fp).readText(Charsets.UTF_8).take(16_000))
            }.getOrDefault("")
        }
        val stem = item.title.substringBeforeLast('.').lowercase()
        return subtitleMap[stem].orEmpty()
    }

    private fun stripSubtitleTimecodes(raw: String): String {
        return raw.lines()
            .filterNot { line ->
                val t = line.trim()
                t.isEmpty() ||
                    t == "WEBVTT" ||
                    t.all { it.isDigit() } ||
                    t.contains("-->")
            }
            .joinToString(" ")
            .take(4000)
    }

    private fun inferFolderName(item: MediaItem): String {
        val path = item.filePath ?: return if (item.uriString.startsWith("content://")) "مجلد الجهاز" else "مساحة التطبيق"
        return when {
            path.contains("/downloads/", ignoreCase = true) -> "التنزيلات"
            path.contains("/exports/", ignoreCase = true) -> "ملفات الاستوديو"
            path.contains("/subtitles/", ignoreCase = true) -> "الترجمات"
            else -> File(path).parentFile?.name ?: "مساحة التطبيق"
        }
    }

    private fun computeSha256ForUri(uri: Uri, filePath: String?): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            val stream = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                FileInputStream(File(filePath))
            } else {
                context.contentResolver.openInputStream(uri)
            } ?: return null

            stream.use { input ->
                var totalRead = 0L
                val maxHashBytes = 16L * 1024L * 1024L // Cap at 16 MB for fast UI responsiveness on huge 4K videos
                while (totalRead < maxHashBytes) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                    totalRead += read
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    companion object {
        fun computeDHashHex(bitmap: Bitmap): String {
            val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            var hash = 0UL
            var bit = 0
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    val left = luma(scaled.getPixel(x, y))
                    val right = luma(scaled.getPixel(x + 1, y))
                    if (left > right) {
                        hash = hash or (1UL shl bit)
                    }
                    bit++
                }
            }
            if (scaled !== bitmap) scaled.recycle()
            return hash.toString(16).padStart(16, '0')
        }

        private fun luma(pixel: Int): Int {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            return (299 * r + 587 * g + 114 * b) / 1000
        }
    }
}
