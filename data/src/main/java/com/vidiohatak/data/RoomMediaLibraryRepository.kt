package com.vidiohatak.data

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.domain.DefaultMediaCategories
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LinkedFolder
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaMetadataRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomMediaLibraryRepository(
    private val metadataDao: MediaMetadataDao,
    private val categoryDao: MediaCategoryDao,
    private val bookmarkDao: MediaBookmarkDao,
    private val playlistDao: LocalPlaylistDao,
    private val linkedFolderDao: LinkedFolderDao
) : MediaLibraryRepository {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )

    override val metadataRecords: Flow<List<MediaMetadataRecord>> = metadataDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    override val categories: Flow<List<MediaCategory>> = categoryDao.observeAll().map { list ->
        if (list.isEmpty()) DefaultMediaCategories.ALL else list.map {
            MediaCategory(id = it.id, nameAr = it.nameAr, isDefault = it.isDefault, createdAtMs = it.createdAtMs)
        }
    }

    override val bookmarks: Flow<List<MediaBookmark>> = bookmarkDao.observeAll().map { list ->
        list.map {
            MediaBookmark(
                id = it.id,
                mediaUri = it.mediaUri,
                label = it.label,
                positionMs = it.positionMs,
                createdAtMs = it.createdAtMs
            )
        }
    }

    override val playlists: Flow<List<LocalPlaylist>> = playlistDao.observeAll().map { list ->
        list.map { e ->
            LocalPlaylist(
                id = e.id,
                name = e.name,
                isAudioOnly = e.isAudioOnly,
                itemUris = decodeStringList(e.itemUrisJson),
                createdAtMs = e.createdAtMs,
                updatedAtMs = e.updatedAtMs
            )
        }
    }

    override val linkedFolders: Flow<List<LinkedFolder>> = linkedFolderDao.observeAll().map { list ->
        list.map { LinkedFolder(treeUri = it.treeUri, displayName = it.displayName, addedAtMs = it.addedAtMs) }
    }

    override suspend fun ensureDefaultCategories() {
        val defaults = DefaultMediaCategories.ALL.map {
            MediaCategoryEntity(
                id = it.id,
                nameAr = it.nameAr,
                isDefault = true,
                createdAtMs = it.createdAtMs
            )
        }
        categoryDao.insertAllIgnore(defaults)
    }

    override suspend fun upsertCategory(category: MediaCategory) {
        categoryDao.upsert(
            MediaCategoryEntity(
                id = category.id,
                nameAr = category.nameAr,
                isDefault = category.isDefault,
                createdAtMs = category.createdAtMs
            )
        )
    }

    override suspend fun deleteCustomCategory(categoryId: String) {
        categoryDao.deleteCustomById(categoryId)
    }

    override suspend fun getMetadata(uriString: String): MediaMetadataRecord? {
        return metadataDao.getByUri(uriString)?.toDomain()
    }

    override suspend fun upsertMetadata(record: MediaMetadataRecord) {
        metadataDao.upsert(record.toEntity())
    }

    override suspend fun upsertMetadataBatch(records: List<MediaMetadataRecord>) {
        if (records.isNotEmpty()) {
            metadataDao.upsertAll(records.map { it.toEntity() })
        }
    }

    override suspend fun updatePlaybackPosition(uriString: String, positionMs: Long, durationMs: Long) {
        val now = System.currentTimeMillis()
        val existing = metadataDao.getByUri(uriString)
        if (existing == null) {
            metadataDao.upsert(
                MediaMetadataRecord(
                    uriString = uriString,
                    lastPositionMs = positionMs,
                    durationMs = durationMs.coerceAtLeast(0L),
                    lastOpenedAtMs = now,
                    openCount = 1,
                    updatedAtMs = now
                ).toEntity()
            )
        } else {
            metadataDao.updatePlaybackPosition(uriString, positionMs.coerceAtLeast(0L), durationMs, now)
        }
    }

    override suspend fun markOpened(uriString: String) {
        val now = System.currentTimeMillis()
        val existing = metadataDao.getByUri(uriString)
        if (existing == null) {
            metadataDao.upsert(
                MediaMetadataRecord(
                    uriString = uriString,
                    lastOpenedAtMs = now,
                    openCount = 1,
                    updatedAtMs = now
                ).toEntity()
            )
        } else {
            metadataDao.markOpened(uriString, now)
        }
    }

    override suspend fun toggleFavorite(uriString: String, isFavorite: Boolean) {
        val now = System.currentTimeMillis()
        val existing = metadataDao.getByUri(uriString)
        if (existing == null) {
            metadataDao.upsert(MediaMetadataRecord(uriString = uriString, isFavorite = isFavorite, updatedAtMs = now).toEntity())
        } else {
            metadataDao.setFavorite(uriString, isFavorite, now)
        }
    }

    override suspend fun toggleWatchLater(uriString: String, watchLater: Boolean) {
        val now = System.currentTimeMillis()
        val existing = metadataDao.getByUri(uriString)
        if (existing == null) {
            metadataDao.upsert(MediaMetadataRecord(uriString = uriString, watchLater = watchLater, updatedAtMs = now).toEntity())
        } else {
            metadataDao.setWatchLater(uriString, watchLater, now)
        }
    }

    override suspend fun deleteMetadata(uriString: String) {
        metadataDao.deleteByUri(uriString)
    }

    override suspend fun addBookmark(bookmark: MediaBookmark) {
        bookmarkDao.upsert(
            MediaBookmarkEntity(
                id = bookmark.id,
                mediaUri = bookmark.mediaUri,
                label = bookmark.label,
                positionMs = bookmark.positionMs,
                createdAtMs = bookmark.createdAtMs
            )
        )
    }

    override suspend fun deleteBookmark(bookmarkId: String) {
        bookmarkDao.deleteById(bookmarkId)
    }

    override suspend fun upsertPlaylist(playlist: LocalPlaylist) {
        playlistDao.upsert(
            LocalPlaylistEntity(
                id = playlist.id,
                name = playlist.name,
                isAudioOnly = playlist.isAudioOnly,
                itemUrisJson = encodeStringList(playlist.itemUris),
                createdAtMs = playlist.createdAtMs,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deletePlaylist(playlistId: String) {
        playlistDao.deleteById(playlistId)
    }

    override suspend fun addLinkedFolder(folder: LinkedFolder) {
        linkedFolderDao.upsert(
            LinkedFolderEntity(
                treeUri = folder.treeUri,
                displayName = folder.displayName,
                addedAtMs = folder.addedAtMs
            )
        )
    }

    override suspend fun removeLinkedFolder(treeUri: String) {
        linkedFolderDao.deleteByUri(treeUri)
    }

    override suspend fun getLinkedFoldersOnce(): List<LinkedFolder> {
        return linkedFolderDao.getAllOnce().map {
            LinkedFolder(treeUri = it.treeUri, displayName = it.displayName, addedAtMs = it.addedAtMs)
        }
    }

    private fun encodeStringList(values: List<String>): String =
        runCatching { stringListAdapter.toJson(values) }.getOrDefault("[]")

    private fun decodeStringList(json: String): List<String> =
        runCatching { stringListAdapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())

    private fun MediaMetadataEntity.toDomain() = MediaMetadataRecord(
        uriString = uriString,
        categoryId = categoryId,
        isCategoryAutoSuggested = isCategoryAutoSuggested,
        tags = decodeStringList(tagsJson),
        notes = notes,
        isFavorite = isFavorite,
        watchLater = watchLater,
        collectionName = collectionName,
        folderName = folderName,
        lastOpenedAtMs = lastOpenedAtMs,
        openCount = openCount,
        lastPositionMs = lastPositionMs,
        durationMs = durationMs,
        width = width,
        height = height,
        bitrateBps = bitrateBps,
        platformHint = platformHint?.let { runCatching { LinkPlatform.valueOf(it) }.getOrNull() },
        qualityHint = qualityHint,
        fingerprintSha256 = fingerprintSha256,
        visualHashHex = visualHashHex,
        codecSummary = codecSummary,
        indexedTranscriptText = indexedTranscriptText,
        indexedScreenText = indexedScreenText,
        subtitleText = subtitleText,
        updatedAtMs = updatedAtMs
    )

    private fun MediaMetadataRecord.toEntity() = MediaMetadataEntity(
        uriString = uriString,
        categoryId = categoryId,
        isCategoryAutoSuggested = isCategoryAutoSuggested,
        tagsJson = encodeStringList(tags),
        notes = notes,
        isFavorite = isFavorite,
        watchLater = watchLater,
        collectionName = collectionName,
        folderName = folderName,
        lastOpenedAtMs = lastOpenedAtMs,
        openCount = openCount,
        lastPositionMs = lastPositionMs,
        durationMs = durationMs,
        width = width,
        height = height,
        bitrateBps = bitrateBps,
        platformHint = platformHint?.name,
        qualityHint = qualityHint,
        fingerprintSha256 = fingerprintSha256,
        visualHashHex = visualHashHex,
        codecSummary = codecSummary,
        indexedTranscriptText = indexedTranscriptText,
        indexedScreenText = indexedScreenText,
        subtitleText = subtitleText,
        updatedAtMs = updatedAtMs
    )
}
