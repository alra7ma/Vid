package com.example

import com.vidiohatak.domain.DefaultMediaCategories
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DuplicateMatchType
import com.vidiohatak.domain.EnrichedMediaItem
import com.vidiohatak.domain.LibraryDateRangeFilter
import com.vidiohatak.domain.LibraryQualityFilter
import com.vidiohatak.domain.LibraryScope
import com.vidiohatak.domain.LibrarySortOption
import com.vidiohatak.domain.LibraryStatusFilter
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LinkedFolder
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaMetadataRecord
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.PlayerSpeedPresets
import com.vidiohatak.domain.SmartSearchQuery
import com.vidiohatak.media.DuplicateIntelligenceEngine
import com.vidiohatak.media.SmartCategoryClassifier
import com.vidiohatak.media.SmartMediaSearchEngine
import com.vidiohatak.player.AbLoopState
import com.vidiohatak.player.PlayerTimestampParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryAndPlayerEngineTest {

    private class InMemoryMediaLibraryRepository : MediaLibraryRepository {
        private val metaFlow = MutableStateFlow<List<MediaMetadataRecord>>(emptyList())
        private val catFlow = MutableStateFlow<List<MediaCategory>>(DefaultMediaCategories.ALL)
        private val bookmarkFlow = MutableStateFlow<List<MediaBookmark>>(emptyList())
        private val playlistFlow = MutableStateFlow<List<LocalPlaylist>>(emptyList())
        private val folderFlow = MutableStateFlow<List<LinkedFolder>>(emptyList())

        override val metadataRecords: Flow<List<MediaMetadataRecord>> = metaFlow
        override val categories: Flow<List<MediaCategory>> = catFlow
        override val bookmarks: Flow<List<MediaBookmark>> = bookmarkFlow
        override val playlists: Flow<List<LocalPlaylist>> = playlistFlow
        override val linkedFolders: Flow<List<LinkedFolder>> = folderFlow

        override suspend fun ensureDefaultCategories() {
            val existingIds = catFlow.value.map { it.id }.toSet()
            val missing = DefaultMediaCategories.ALL.filterNot { it.id in existingIds }
            if (missing.isNotEmpty()) catFlow.value = catFlow.value + missing
        }

        override suspend fun upsertCategory(category: MediaCategory) {
            catFlow.value = catFlow.value.filterNot { it.id == category.id } + category
        }

        override suspend fun deleteCustomCategory(categoryId: String) {
            catFlow.value = catFlow.value.filterNot { it.id == categoryId && !it.isDefault }
        }

        override suspend fun getMetadata(uriString: String): MediaMetadataRecord? =
            metaFlow.value.firstOrNull { it.uriString == uriString }

        override suspend fun upsertMetadata(record: MediaMetadataRecord) {
            metaFlow.value = metaFlow.value.filterNot { it.uriString == record.uriString } + record
        }

        override suspend fun upsertMetadataBatch(records: List<MediaMetadataRecord>) {
            val map = metaFlow.value.associateBy { it.uriString }.toMutableMap()
            records.forEach { map[it.uriString] = it }
            metaFlow.value = map.values.toList()
        }

        override suspend fun updatePlaybackPosition(uriString: String, positionMs: Long, durationMs: Long) {
            val current = getMetadata(uriString) ?: MediaMetadataRecord(uriString = uriString)
            upsertMetadata(
                current.copy(
                    lastPositionMs = positionMs.coerceAtLeast(0L),
                    durationMs = if (durationMs > 0L) durationMs else current.durationMs
                )
            )
        }

        override suspend fun markOpened(uriString: String) {
            val current = getMetadata(uriString) ?: MediaMetadataRecord(uriString = uriString)
            upsertMetadata(
                current.copy(
                    openCount = current.openCount + 1,
                    lastOpenedAtMs = System.currentTimeMillis()
                )
            )
        }

        override suspend fun toggleFavorite(uriString: String, isFavorite: Boolean) {
            val current = getMetadata(uriString) ?: MediaMetadataRecord(uriString = uriString)
            upsertMetadata(current.copy(isFavorite = isFavorite))
        }

        override suspend fun toggleWatchLater(uriString: String, watchLater: Boolean) {
            val current = getMetadata(uriString) ?: MediaMetadataRecord(uriString = uriString)
            upsertMetadata(current.copy(watchLater = watchLater))
        }

        override suspend fun deleteMetadata(uriString: String) {
            metaFlow.value = metaFlow.value.filterNot { it.uriString == uriString }
        }

        override suspend fun addBookmark(bookmark: MediaBookmark) {
            bookmarkFlow.value = bookmarkFlow.value.filterNot { it.id == bookmark.id } + bookmark
        }

        override suspend fun deleteBookmark(bookmarkId: String) {
            bookmarkFlow.value = bookmarkFlow.value.filterNot { it.id == bookmarkId }
        }

        override suspend fun upsertPlaylist(playlist: LocalPlaylist) {
            playlistFlow.value = playlistFlow.value.filterNot { it.id == playlist.id } + playlist
        }

        override suspend fun deletePlaylist(playlistId: String) {
            playlistFlow.value = playlistFlow.value.filterNot { it.id == playlistId }
        }

        override suspend fun addLinkedFolder(folder: LinkedFolder) {
            folderFlow.value = folderFlow.value.filterNot { it.treeUri == folder.treeUri } + folder
        }

        override suspend fun removeLinkedFolder(treeUri: String) {
            folderFlow.value = folderFlow.value.filterNot { it.treeUri == treeUri }
        }

        override suspend fun getLinkedFoldersOnce(): List<LinkedFolder> = folderFlow.value
    }

    private fun buildItem(
        id: String,
        title: String,
        type: MediaType = MediaType.VIDEO,
        scope: LibraryScope = LibraryScope.VIDEOS,
        sizeBytes: Long = 10_000_000L,
        durationMs: Long = 120_000L,
        width: Int = 1920,
        height: Int = 1080,
        dateAddedMs: Long = 1_700_000_000_000L,
        categoryId: String = "cat_edu",
        categoryName: String = "تعليم",
        platform: LinkPlatform? = LinkPlatform.YOUTUBE,
        qualityHint: String? = "1080p",
        tags: List<String> = emptyList(),
        notes: String = "",
        subtitleText: String = "",
        transcriptText: String = "",
        screenText: String = "",
        isFavorite: Boolean = false,
        watchLater: Boolean = false,
        lastPositionMs: Long = 0L,
        openCount: Int = 0,
        folderName: String = "التنزيلات",
        collectionName: String? = null,
        isDownloaded: Boolean = true,
        isProcessed: Boolean = false,
        isExtractedFrame: Boolean = false,
        linkedProjectId: String? = null,
        sha256: String? = null,
        visualHashHex: String? = null,
        bitrateBps: Int = 3_500_000,
        codecSummary: String? = "h264"
    ): EnrichedMediaItem {
        val uri = "file:///storage/emulated/0/$id"
        return EnrichedMediaItem(
            media = MediaItem(
                id = id,
                title = title,
                uriString = uri,
                filePath = "/storage/emulated/0/$id",
                mediaType = type,
                mimeType = when (type) {
                    MediaType.VIDEO -> "video/mp4"
                    MediaType.AUDIO -> "audio/mp4"
                    MediaType.IMAGE -> "image/jpeg"
                    MediaType.SUBTITLE -> "text/plain"
                    MediaType.UNKNOWN -> "application/octet-stream"
                },
                sizeBytes = sizeBytes,
                durationMs = durationMs,
                width = width,
                height = height,
                dateAddedMs = dateAddedMs,
                isAppOwned = true
            ),
            metadata = MediaMetadataRecord(
                uriString = uri,
                categoryId = categoryId,
                tags = tags,
                notes = notes,
                isFavorite = isFavorite,
                watchLater = watchLater,
                collectionName = collectionName,
                folderName = folderName,
                openCount = openCount,
                lastPositionMs = lastPositionMs,
                durationMs = durationMs,
                width = width,
                height = height,
                bitrateBps = bitrateBps,
                platformHint = platform,
                qualityHint = qualityHint,
                fingerprintSha256 = sha256,
                visualHashHex = visualHashHex,
                codecSummary = codecSummary,
                indexedTranscriptText = transcriptText,
                indexedScreenText = screenText,
                subtitleText = subtitleText
            ),
            categoryName = categoryName,
            scope = scope,
            isDownloaded = isDownloaded,
            isProcessed = isProcessed,
            isExtractedFrame = isExtractedFrame,
            linkedProjectId = linkedProjectId,
            downloadStatus = if (isDownloaded) DownloadStatus.COMPLETED else null,
            sourcePlatform = platform,
            qualityLabel = qualityHint
        )
    }

    @Test
    fun smartCategoryClassifier_suggestsExpectedArabicCategoriesFromMultipleSignals() {
        assertEquals("cat_edu", SmartCategoryClassifier.suggestCategory("شرح برمجة كوتلن للمبتدئين").categoryId)
        assertEquals("cat_sports", SmartCategoryClassifier.suggestCategory("ملخص أهداف المباراة").categoryId)
        assertEquals("cat_news", SmartCategoryClassifier.suggestCategory("نشرة أخبار الاقتصاد").categoryId)
        assertEquals("cat_religious", SmartCategoryClassifier.suggestCategory("تلاوة خاشعة من سورة الكهف").categoryId)
        assertEquals("cat_family", SmartCategoryClassifier.suggestCategory("حفل زفاف العائلة").categoryId)
        assertEquals("cat_travel", SmartCategoryClassifier.suggestCategory("فلوغ رحلة إلى جبال الألب").categoryId)
        assertEquals("cat_business", SmartCategoryClassifier.suggestCategory("اجتماع خطة تسويق المشروع").categoryId)
        assertEquals("cat_ent", SmartCategoryClassifier.suggestCategory("أغنية وموسيقى هادئة").categoryId)
        assertEquals("cat_other", SmartCategoryClassifier.suggestCategory("ملف رقم 99812").categoryId)

        // Subtitles + transcript boost should classify an ambiguously named file
        val fromTranscript = SmartCategoryClassifier.suggestCategory(
            title = "clip_004.mp4",
            transcriptText = "أهلاً بكم في هذا الدرس التعليمي حول تطوير تطبيقات أندرويد"
        )
        assertEquals("cat_edu", fromTranscript.categoryId)
    }

    @Test
    fun smartSearchEngine_searchesAllIndexedFieldsAndAppliesFiltersAndSorting() {
        val now = 1_750_000_000_000L
        val v1 = buildItem(
            id = "v1.mp4",
            title = "kotlin_lesson_01.mp4",
            sizeBytes = 150_000_000L,
            durationMs = 2_400_000L, // 40 min
            width = 3840,
            height = 2160,
            qualityHint = "2160p",
            dateAddedMs = now - 3_600_000L, // today
            platform = LinkPlatform.YOUTUBE,
            tags = listOf("compose", "coroutines"),
            notes = "مراجعة مهمة قبل المشروع",
            subtitleText = "نتعلم اليوم إدارة الحالة",
            transcriptText = "الكلمات المنطوقة عن Flow",
            screenText = "StateFlow Example",
            isFavorite = true,
            lastPositionMs = 45_000L,
            openCount = 12,
            codecSummary = "hevc_h265"
        )
        val a1 = buildItem(
            id = "a1.m4a",
            title = "podcast_finance.m4a",
            type = MediaType.AUDIO,
            scope = LibraryScope.AUDIOS,
            sizeBytes = 8_000_000L,
            durationMs = 600_000L,
            width = 0,
            height = 0,
            qualityHint = null,
            dateAddedMs = now - 5 * 86_400_000L,
            categoryId = "cat_business",
            categoryName = "أعمال",
            platform = LinkPlatform.X_TWITTER,
            watchLater = true,
            isProcessed = true,
            linkedProjectId = "proj_1",
            openCount = 3
        )
        val frame1 = buildItem(
            id = "frame_01.jpg",
            title = "frame_01.jpg",
            type = MediaType.IMAGE,
            scope = LibraryScope.EXTRACTED_FRAMES,
            sizeBytes = 600_000L,
            durationMs = 0L,
            width = 1280,
            height = 720,
            qualityHint = "720p",
            dateAddedMs = now - 20 * 86_400_000L,
            categoryId = "cat_travel",
            categoryName = "رحلات",
            platform = LinkPlatform.INSTAGRAM,
            isDownloaded = false,
            isExtractedFrame = true
        )
        val corpus = listOf(v1, a1, frame1)

        // Multi-field search checks (transcript, subtitle, screen text, notes, tags, codec, platform)
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "Flow"), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "إدارة الحالة"), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "StateFlow"), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "hevc_h265"), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "coroutines"), now))
        assertEquals(listOf(a1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "أعمال"), now))
        assertEquals(listOf(frame1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(text = "Instagram"), now))

        // Scope filters
        assertEquals(listOf(a1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(scope = LibraryScope.PROJECTS), now))
        assertEquals(listOf(frame1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(scope = LibraryScope.EXTRACTED_FRAMES), now))

        // Quality, Date, Status filters
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(qualityFilter = LibraryQualityFilter.UHD_4K), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(dateRange = LibraryDateRangeFilter.TODAY), now))
        assertEquals(listOf(v1, a1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(dateRange = LibraryDateRangeFilter.LAST_7_DAYS), now))
        assertEquals(listOf(a1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(statusFilter = LibraryStatusFilter.WATCH_LATER), now))
        assertEquals(listOf(v1), SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(statusFilter = LibraryStatusFilter.RESUMABLE), now))

        // Sorting
        val bySize = SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(sortOption = LibrarySortOption.SIZE_DESC), now)
        assertEquals(listOf(v1, a1, frame1), bySize)
        val byName = SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(sortOption = LibrarySortOption.NAME_ASC), now)
        assertEquals(listOf(frame1, v1, a1), byName)
        val byMostPlayed = SmartMediaSearchEngine.searchAndFilter(corpus, SmartSearchQuery(sortOption = LibrarySortOption.MOST_PLAYED), now)
        assertEquals(listOf(v1, a1, frame1), byMostPlayed)
    }

    @Test
    fun duplicateIntelligenceEngine_detectsExactSimilarDifferentQualityAndRecommendsHighestQuality() {
        val exactA = buildItem(
            id = "copyA.mp4",
            title = "lecture.mp4",
            sizeBytes = 50_000_000L,
            sha256 = "abcdef1234567890",
            width = 1920,
            height = 1080,
            bitrateBps = 4_000_000
        )
        val exactB = buildItem(
            id = "copyB.mp4",
            title = "lecture_backup.mp4",
            sizeBytes = 50_000_000L,
            sha256 = "abcdef1234567890",
            width = 1920,
            height = 1080,
            bitrateBps = 4_000_000
        )

        val visHigh = buildItem(
            id = "match_4k.mp4",
            title = "goal_reel_2160p.mp4",
            sizeBytes = 120_000_000L,
            durationMs = 60_000L,
            width = 3840,
            height = 2160,
            qualityHint = "2160p",
            bitrateBps = 12_000_000,
            sha256 = "111111",
            visualHashHex = "ff00ff00ff00ff00"
        )
        val visLow = buildItem(
            id = "match_480.mp4",
            title = "goal_reel_480p.mp4",
            sizeBytes = 18_000_000L,
            durationMs = 61_000L,
            width = 854,
            height = 480,
            qualityHint = "480p",
            bitrateBps = 1_200_000,
            sha256 = "222222",
            visualHashHex = "ff00ff00ff00ff03" // Hamming distance 2 <= 8
        )

        val unique = buildItem(
            id = "unique_audio.mp3",
            title = "completely_unrelated_track.mp3",
            type = MediaType.AUDIO,
            scope = LibraryScope.AUDIOS,
            sizeBytes = 4_500_000L,
            sha256 = "999999"
        )

        val groups = DuplicateIntelligenceEngine.detectDuplicates(listOf(exactA, exactB, visLow, visHigh, unique))
        assertEquals(2, groups.size)

        val exactGroup = groups.first { it.matchType == DuplicateMatchType.EXACT }
        assertEquals(2, exactGroup.items.size)
        assertEquals(50_000_000L, exactGroup.potentialSavingsBytes)

        val diffQualityGroup = groups.first { it.matchType == DuplicateMatchType.DIFFERENT_QUALITY }
        assertEquals(visHigh.media.uriString, diffQualityGroup.recommendedKeepUri)
        assertEquals(18_000_000L, diffQualityGroup.potentialSavingsBytes)
    }

    @Test
    fun playerHelpers_timestampParsingAbLoopAndSpeedPresetsWorkAccurately() {
        assertEquals(45_000L, PlayerTimestampParser.parseToMs("45"))
        assertEquals(150_000L, PlayerTimestampParser.parseToMs("02:30"))
        assertEquals(3_723_000L, PlayerTimestampParser.parseToMs("01:02:03"))
        assertNull(PlayerTimestampParser.parseToMs(""))
        assertNull(PlayerTimestampParser.parseToMs("01:99"))
        assertNull(PlayerTimestampParser.parseToMs("abc"))

        val activeLoop = AbLoopState(pointAMs = 10_000L, pointBMs = 20_000L, enabled = true)
        assertNull(activeLoop.shouldLoopBack(15_000L))
        assertEquals(10_000L, activeLoop.shouldLoopBack(20_500L))
        val disabledLoop = activeLoop.copy(enabled = false)
        assertNull(disabledLoop.shouldLoopBack(25_000L))

        assertEquals(listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f, 4.0f), PlayerSpeedPresets.ALL)
    }

    @Test
    fun mediaLibraryRepository_persistsPlaybackPositionsBookmarksPlaylistsAndCustomCategories() = runTest {
        val repo = InMemoryMediaLibraryRepository()
        repo.ensureDefaultCategories()
        assertEquals(9, repo.categories.first().size)

        val customCat = MediaCategory(id = "cat_custom_doc", nameAr = "وثائقيات", isDefault = false)
        repo.upsertCategory(customCat)
        assertTrue(repo.categories.first().any { it.nameAr == "وثائقيات" })

        val uri = "file:///storage/emulated/0/demo_video.mp4"
        repo.updatePlaybackPosition(uri, positionMs = 42_500L, durationMs = 120_000L)
        repo.markOpened(uri)
        repo.toggleFavorite(uri, true)
        repo.toggleWatchLater(uri, true)

        val savedMeta = repo.getMetadata(uri)
        assertNotNull(savedMeta)
        assertEquals(42_500L, savedMeta?.lastPositionMs)
        assertEquals(120_000L, savedMeta?.durationMs)
        assertEquals(1, savedMeta?.openCount)
        assertTrue(savedMeta?.isFavorite == true)
        assertTrue(savedMeta?.watchLater == true)

        val bm = MediaBookmark(id = "bm_1", mediaUri = uri, label = "نقطة مهمة", positionMs = 42_500L)
        repo.addBookmark(bm)
        assertEquals(1, repo.bookmarks.first().size)
        repo.deleteBookmark("bm_1")
        assertTrue(repo.bookmarks.first().isEmpty())

        val playlist = LocalPlaylist(id = "pl_1", name = "مفضلات الشرح", isAudioOnly = false, itemUris = listOf(uri))
        repo.upsertPlaylist(playlist)
        assertEquals(listOf(uri), repo.playlists.first().first().itemUris)

        repo.deleteCustomCategory("cat_edu") // Default cannot be deleted
        assertTrue(repo.categories.first().any { it.id == "cat_edu" })
        repo.deleteCustomCategory("cat_custom_doc")
        assertFalse(repo.categories.first().any { it.id == "cat_custom_doc" })
    }
}
