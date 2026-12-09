package com.vidiohatak.media

import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryQualityFilter
import com.vidiohatak.domain.LibraryScope
import com.vidiohatak.domain.LibrarySortOption
import com.vidiohatak.domain.LibraryStatusFilter
import com.vidiohatak.domain.SmartSearchQuery

object SmartMediaSearchEngine {

    fun searchAndFilter(
        items: List<EnrichedMediaItem>,
        query: SmartSearchQuery,
        nowMs: Long = System.currentTimeMillis()
    ): List<EnrichedMediaItem> {
        val tokens = query.text.trim().lowercase()
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }

        val minDateMs = query.dateRange.maxAgeDays?.let { days ->
            nowMs - days * 86_400_000L
        }

        val filtered = items.filter { item ->
            // 1. Scope filter
            val matchesScope = when (query.scope) {
                LibraryScope.ALL -> true
                LibraryScope.VIDEOS -> item.scope == LibraryScope.VIDEOS
                LibraryScope.IMAGES -> item.scope == LibraryScope.IMAGES
                LibraryScope.AUDIOS -> item.scope == LibraryScope.AUDIOS
                LibraryScope.SUBTITLES -> item.scope == LibraryScope.SUBTITLES
                LibraryScope.EXTRACTED_FRAMES -> item.isExtractedFrame || item.scope == LibraryScope.EXTRACTED_FRAMES
                LibraryScope.PROCESSED_FILES -> item.isProcessed || item.scope == LibraryScope.PROCESSED_FILES
                LibraryScope.PROJECTS -> item.linkedProjectId != null
            }
            if (!matchesScope) return@filter false

            // 2. Category filter
            if (!query.categoryId.isNullOrBlank() && item.metadata.categoryId != query.categoryId) {
                return@filter false
            }

            // 3. Platform filter
            if (query.platform != null) {
                val p = item.sourcePlatform ?: item.metadata.platformHint
                if (p != query.platform) return@filter false
            }

            // 4. Folder & Collection filter
            if (!query.folderFilter.isNullOrBlank() && item.metadata.folderName != query.folderFilter) {
                return@filter false
            }
            if (!query.collectionFilter.isNullOrBlank() && item.metadata.collectionName != query.collectionFilter) {
                return@filter false
            }

            // 5. Status filter
            val matchesStatus = when (query.statusFilter) {
                LibraryStatusFilter.ALL -> true
                LibraryStatusFilter.FAVORITE -> item.metadata.isFavorite
                LibraryStatusFilter.WATCH_LATER -> item.metadata.watchLater
                LibraryStatusFilter.RESUMABLE -> item.metadata.lastPositionMs > 0L
                LibraryStatusFilter.DOWNLOADED -> item.isDownloaded
                LibraryStatusFilter.PROCESSED -> item.isProcessed
            }
            if (!matchesStatus) return@filter false

            // 6. Date range filter
            if (minDateMs != null && item.media.dateAddedMs < minDateMs) {
                return@filter false
            }

            // 7. Size range filter
            if (query.minSizeBytes != null && item.media.sizeBytes < query.minSizeBytes!!) return@filter false
            if (query.maxSizeBytes != null && item.media.sizeBytes > query.maxSizeBytes!!) return@filter false

            // 8. Duration range filter
            val dur = item.effectiveDurationMs
            if (query.minDurationMs != null && dur < query.minDurationMs!!) return@filter false
            if (query.maxDurationMs != null && dur > query.maxDurationMs!!) return@filter false

            // 9. Quality filter
            val matchesQuality = when (query.qualityFilter) {
                LibraryQualityFilter.ANY -> true
                LibraryQualityFilter.UHD_4K -> parseQualityHeight(item) >= 2160
                LibraryQualityFilter.FHD_1080 -> parseQualityHeight(item) in 1080..2159
                LibraryQualityFilter.HD_720 -> parseQualityHeight(item) in 720..1079
                LibraryQualityFilter.SD -> {
                    val h = parseQualityHeight(item)
                    h in 1..719
                }
            }
            if (!matchesQuality) return@filter false

            // 10. Multi-field text search (filename, platform, category, notes, tags,
            // download history, video codec metadata, transcript/spoken words, subtitles, screen text)
            if (tokens.isNotEmpty()) {
                val searchableCorpus = buildSearchableCorpus(item)
                if (!tokens.all { token -> searchableCorpus.contains(token) }) {
                    return@filter false
                }
            }

            true
        }

        return when (query.sortOption) {
            LibrarySortOption.NEWEST -> filtered.sortedByDescending { it.media.dateAddedMs }
            LibrarySortOption.OLDEST -> filtered.sortedBy { it.media.dateAddedMs }
            LibrarySortOption.NAME_ASC -> filtered.sortedBy { it.media.title.lowercase() }
            LibrarySortOption.SIZE_DESC -> filtered.sortedByDescending { it.media.sizeBytes }
            LibrarySortOption.DURATION_DESC -> filtered.sortedByDescending { it.effectiveDurationMs }
            LibrarySortOption.MOST_PLAYED -> filtered.sortedWith(
                compareByDescending<EnrichedMediaItem> { it.metadata.openCount }
                    .thenByDescending { it.metadata.lastOpenedAtMs ?: 0L }
            )
        }
    }

    fun buildSearchableCorpus(item: EnrichedMediaItem): String {
        val m = item.media
        val meta = item.metadata
        return buildString {
            append(m.title).append(' ')
            append(m.mimeType).append(' ')
            append(m.filePath.orEmpty()).append(' ')
            append(item.categoryName).append(' ')
            append(meta.notes).append(' ')
            append(meta.tags.joinToString(" ")).append(' ')
            append(meta.collectionName.orEmpty()).append(' ')
            append(meta.folderName).append(' ')
            append(item.sourcePlatform?.labelAr.orEmpty()).append(' ')
            append(item.sourcePlatform?.brandKey.orEmpty()).append(' ')
            append(meta.platformHint?.labelAr.orEmpty()).append(' ')
            append(item.qualityLabel.orEmpty()).append(' ')
            append(meta.qualityHint.orEmpty()).append(' ')
            append(meta.codecSummary.orEmpty()).append(' ')
            if (item.effectiveWidth > 0 && item.effectiveHeight > 0) {
                append("${item.effectiveWidth}x${item.effectiveHeight} ${item.effectiveHeight}p ")
            }
            append(meta.indexedTranscriptText).append(' ')
            append(meta.subtitleText).append(' ')
            append(meta.indexedScreenText)
        }.lowercase()
    }

    private fun parseQualityHeight(item: EnrichedMediaItem): Int {
        if (item.effectiveHeight > 0) return item.effectiveHeight
        val label = item.resolutionLabel ?: return 0
        return Regex("""(\d{3,4})p""").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
