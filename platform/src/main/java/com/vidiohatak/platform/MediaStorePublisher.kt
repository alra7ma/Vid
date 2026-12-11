package com.vidiohatak.platform

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.vidiohatak.domain.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PublishedMediaLocation(
    val contentUri: Uri?,
    val displayPath: String,
    val publishedToMediaStore: Boolean
)

/**
 * Publishes finalized downloads and exports into standard shared collections
 * (e.g. Movies/Vidiohatak, Music/Vidiohatak, Pictures/Vidiohatak) using scoped
 * MediaStore APIs with IS_PENDING — requiring zero broad storage permissions.
 */
class MediaStorePublisher(private val context: Context) {

    suspend fun publishFile(
        sourceFile: File,
        mediaType: MediaType,
        mimeType: String,
        subFolderName: String = "Vidiohatak"
    ): PublishedMediaLocation = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return@withContext PublishedMediaLocation(null, sourceFile.absolutePath, false)
        }

        val (collectionUri, baseDir, resolvedMime) = when (mediaType) {
            MediaType.AUDIO -> Triple(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                },
                Environment.DIRECTORY_MUSIC,
                mimeType.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
            )
            MediaType.IMAGE -> Triple(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                },
                Environment.DIRECTORY_PICTURES,
                mimeType.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            )
            else -> Triple(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                },
                Environment.DIRECTORY_MOVIES,
                mimeType.takeIf { it.startsWith("video/") } ?: "video/mp4"
            )
        }

        val relativePath = "$baseDir/$subFolderName"
        val insertedUri = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(collectionUri, values) ?: return@runCatching null
            val copied = resolver.openOutputStream(itemUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
                true
            } ?: false

            if (!copied) {
                runCatching { resolver.delete(itemUri, null, null) }
                return@runCatching null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalized = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, finalized, null, null)
            }
            itemUri
        }.getOrNull()

        PublishedMediaLocation(
            contentUri = insertedUri,
            displayPath = "$relativePath/${sourceFile.name}",
            publishedToMediaStore = insertedUri != null
        )
    }
}
