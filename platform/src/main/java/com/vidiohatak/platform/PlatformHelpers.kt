package com.vidiohatak.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ClipboardState(
    val hasText: Boolean,
    val rawText: String,
    val detectedUrl: String?,
    val detectedUrls: List<String> = emptyList()
)

data class SharedLinkPayload(
    val primaryUrl: String,
    val allUrls: List<String>,
    val suggestedTitle: String? = null
)

enum class ShortcutAction(val intentAction: String) {
    PASTE_AND_DOWNLOAD("com.vidiohatak.action.PASTE_AND_DOWNLOAD"),
    CHECK_CLIPBOARD("com.vidiohatak.action.CHECK_CLIPBOARD"),
    OPEN_DOWNLOADS("com.vidiohatak.action.OPEN_DOWNLOADS"),
    OPEN_LIBRARY("com.vidiohatak.action.OPEN_LIBRARY"),
    OPEN_STUDIO("com.vidiohatak.action.OPEN_STUDIO");

    companion object {
        fun fromIntent(intent: Intent?): ShortcutAction? {
            val action = intent?.action ?: return null
            return entries.firstOrNull { it.intentAction == action }
        }
    }
}

class ClipboardHelper(private val context: Context) {
    private val clipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun readClipboard(): ClipboardState {
        if (!clipboardManager.hasPrimaryClip()) {
            return ClipboardState(hasText = false, rawText = "", detectedUrl = null, detectedUrls = emptyList())
        }
        val clip = clipboardManager.primaryClip
        val rawSegments = buildList {
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    val t = clip.getItemAt(i)?.coerceToText(context)?.toString()?.trim().orEmpty()
                    if (t.isNotBlank()) add(t)
                }
            }
        }
        val text = rawSegments.joinToString("\n").trim()
        val urls = Formatters.extractAllUrls(text)
        return ClipboardState(
            hasText = text.isNotBlank(),
            rawText = text,
            detectedUrl = urls.firstOrNull(),
            detectedUrls = urls
        )
    }

    fun copyText(label: String, text: String) {
        clipboardManager.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

object ShareIntentParser {
    fun extractSharedUrl(intent: Intent?): String? = extractSharedPayload(intent)?.primaryUrl

    fun extractSharedPayload(intent: Intent?): SharedLinkPayload? {
        if (intent == null) return null
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()?.takeIf { it.isNotBlank() }
        val collectedText = buildList {
            when (intent.action) {
                Intent.ACTION_SEND -> {
                    intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::add)
                    intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let(::add)
                    intent.dataString?.let(::add)
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.forEach(::add)
                }
                Intent.ACTION_VIEW -> {
                    intent.dataString?.let(::add)
                }
            }
            val clip = intent.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.text?.toString()?.let(::add)
                    clip.getItemAt(i)?.uri?.toString()?.let(::add)
                }
            }
        }.joinToString("\n")

        val urls = extractUrlsFromRawText(collectedText)
        val primary = urls.firstOrNull() ?: return null
        return SharedLinkPayload(
            primaryUrl = primary,
            allUrls = urls,
            suggestedTitle = subject
        )
    }

    fun extractUrlsFromRawText(text: String?): List<String> {
        return Formatters.extractAllUrls(text)
    }
}

class StorageStatsHelper(private val context: Context) {
    fun getDeviceStorage(): Pair<Long, Long> {
        val dir = context.getExternalFilesDir(null) ?: Environment.getDataDirectory()
        val statFs = StatFs(dir.absolutePath)
        return statFs.totalBytes to statFs.availableBytes
    }
}

class MediaStoreScanner(private val context: Context) {
    suspend fun scanWorkspaceAndMediaStore(
        workspaceDirs: List<File>,
        linkedFolderUris: List<String> = emptyList()
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<MediaItem>()

        // 1. Scan app workspace files recursively (downloads, exports, extracted frames, subtitles)
        workspaceDirs.forEach { dir ->
            scanLocalDirectoryRecursive(dir, items, maxFiles = 250)
        }

        // 2. Scan user-linked SAF DocumentFile trees (real phone folders authorized via SAF)
        linkedFolderUris.forEach { treeUriStr ->
            runCatching {
                val treeUri = Uri.parse(treeUriStr)
                val rootDoc = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
                if (rootDoc != null && rootDoc.exists() && rootDoc.isDirectory) {
                    scanDocumentTree(rootDoc, items, depth = 0, maxDepth = 2)
                }
            }
        }

        // 3. Query MediaStore entries visible to the app (no broad storage permission required)
        queryMediaCollection(
            uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            mediaType = MediaType.VIDEO,
            defaultMime = "video/mp4",
            includeDuration = true,
            includeDimensions = true,
            out = items
        )
        queryMediaCollection(
            uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            mediaType = MediaType.AUDIO,
            defaultMime = "audio/mpeg",
            includeDuration = true,
            includeDimensions = false,
            out = items
        )
        queryMediaCollection(
            uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaType = MediaType.IMAGE,
            defaultMime = "image/jpeg",
            includeDuration = false,
            includeDimensions = true,
            out = items
        )

        items.distinctBy { it.uriString }.sortedByDescending { it.dateAddedMs }
    }

    private fun scanLocalDirectoryRecursive(
        dir: File,
        out: MutableList<MediaItem>,
        maxFiles: Int
    ) {
        if (!dir.exists() || !dir.isDirectory || out.size >= maxFiles) return
        dir.listFiles()?.forEach { entry ->
            if (out.size >= maxFiles) return
            if (entry.isDirectory) {
                scanLocalDirectoryRecursive(entry, out, maxFiles)
            } else if (entry.isFile && entry.length() > 0L) {
                val ext = entry.extension.lowercase()
                val (type, mime) = inferTypeAndMime(ext)
                out.add(
                    MediaItem(
                        id = "local_${entry.absolutePath.hashCode()}",
                        title = entry.name,
                        uriString = Uri.fromFile(entry).toString(),
                        filePath = entry.absolutePath,
                        mediaType = type,
                        mimeType = mime,
                        sizeBytes = entry.length(),
                        dateAddedMs = entry.lastModified(),
                        isAppOwned = true
                    )
                )
            }
        }
    }

    private fun scanDocumentTree(
        doc: androidx.documentfile.provider.DocumentFile,
        out: MutableList<MediaItem>,
        depth: Int,
        maxDepth: Int
    ) {
        if (depth > maxDepth || out.size >= 350) return
        doc.listFiles().forEach { child ->
            if (out.size >= 350) return
            if (child.isDirectory) {
                scanDocumentTree(child, out, depth + 1, maxDepth)
            } else if (child.isFile) {
                val name = child.name ?: return@forEach
                val ext = name.substringAfterLast('.', "").lowercase()
                val (inferredType, inferredMime) = inferTypeAndMime(ext)
                val mime = child.type?.takeIf { it.isNotBlank() } ?: inferredMime
                val mediaType = when {
                    mime.startsWith("video/") -> MediaType.VIDEO
                    mime.startsWith("audio/") -> MediaType.AUDIO
                    mime.startsWith("image/") -> MediaType.IMAGE
                    ext in listOf("srt", "vtt") -> MediaType.SUBTITLE
                    else -> inferredType
                }
                if (mediaType != MediaType.UNKNOWN) {
                    out.add(
                        MediaItem(
                            id = "saf_${child.uri.toString().hashCode()}",
                            title = name,
                            uriString = child.uri.toString(),
                            filePath = null,
                            mediaType = mediaType,
                            mimeType = mime,
                            sizeBytes = child.length(),
                            dateAddedMs = child.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                            isAppOwned = false
                        )
                    )
                }
            }
        }
    }

    private fun queryMediaCollection(
        uri: Uri,
        mediaType: MediaType,
        defaultMime: String,
        includeDuration: Boolean,
        includeDimensions: Boolean,
        out: MutableList<MediaItem>
    ) {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            if (includeDuration) add(MediaStore.MediaColumns.DURATION)
            if (includeDimensions) {
                add(MediaStore.MediaColumns.WIDTH)
                add(MediaStore.MediaColumns.HEIGHT)
            }
        }.toTypedArray()

        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val durIdx = if (includeDuration) cursor.getColumnIndex(MediaStore.MediaColumns.DURATION) else -1
                val widthIdx = if (includeDimensions) cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH) else -1
                val heightIdx = if (includeDimensions) cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT) else -1

                var count = 0
                while (cursor.moveToNext() && count < 60) {
                    val id = cursor.getLong(idIdx)
                    val contentUri = Uri.withAppendedPath(uri, id.toString())
                    val name = cursor.getString(nameIdx) ?: "ملف وسائط"
                    val mime = cursor.getString(mimeIdx) ?: defaultMime
                    val size = cursor.getLong(sizeIdx)
                    val dateSec = cursor.getLong(dateIdx)
                    val duration = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                    val width = if (widthIdx >= 0) cursor.getInt(widthIdx) else 0
                    val height = if (heightIdx >= 0) cursor.getInt(heightIdx) else 0
                    out.add(
                        MediaItem(
                            id = "ms_${mediaType.name}_$id",
                            title = name,
                            uriString = contentUri.toString(),
                            mediaType = mediaType,
                            mimeType = mime,
                            sizeBytes = size,
                            durationMs = duration,
                            width = width,
                            height = height,
                            dateAddedMs = dateSec * 1000L,
                            isAppOwned = false
                        )
                    )
                    count++
                }
            }
        }
    }

    private fun inferTypeAndMime(ext: String): Pair<MediaType, String> = when (ext) {
        "mp4", "mkv", "webm", "mov", "avi", "m4v" -> MediaType.VIDEO to "video/$ext"
        "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus" -> MediaType.AUDIO to "audio/$ext"
        "jpg", "jpeg", "png", "webp", "gif" -> MediaType.IMAGE to "image/$ext"
        "srt", "vtt" -> MediaType.SUBTITLE to "text/plain"
        else -> MediaType.UNKNOWN to "application/octet-stream"
    }
}
