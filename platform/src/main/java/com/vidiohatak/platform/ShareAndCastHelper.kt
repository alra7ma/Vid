package com.vidiohatak.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.vidiohatak.domain.LocalPlaylist
import java.io.File

data class UsbImportedItem(
    val uriString: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String
)

class ShareAndCastHelper(private val context: Context) {

    fun uriForFile(file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrElse {
            Uri.fromFile(file)
        }
    }

    fun buildShareFileIntent(file: File, mimeType: String = "*/*", title: String = "مشاركة ملف"): Intent {
        val shareUri = uriForFile(file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildShareMultipleIntent(files: List<File>, title: String = "مشاركة ملفات متعددة"): Intent {
        val uris = ArrayList(files.filter { it.exists() }.map { uriForFile(it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildShareTextIntent(subject: String, text: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildSharePlaylistIntent(playlist: LocalPlaylist, exportDir: File): Intent {
        val m3uFile = File(exportDir, "playlist_${playlist.name.replace(Regex("[^a-zA-Z0-9_\\-\u0600-\u06FF]"), "_")}.m3u8")
        val content = buildString {
            appendLine("#EXTM3U")
            appendLine("#PLAYLIST:${playlist.name}")
            playlist.itemUris.forEach { appendLine(it) }
        }
        m3uFile.writeText(content, Charsets.UTF_8)
        return buildShareFileIntent(m3uFile, "audio/x-mpegurl", "مشاركة قائمة: ${playlist.name}")
    }

    fun openSystemCastSettings(): Boolean {
        val castIntent = Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(castIntent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
    }

    fun buildCastToExternalPlayerIntent(uriString: String, mimeType: String): Intent {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriString), mimeType.ifBlank { "video/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(viewIntent, "البث أو التشغيل عبر جهاز خارجي").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun scanExternalSafTreeForMedia(treeUri: Uri): List<UsbImportedItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        if (!root.exists() || !root.isDirectory) return emptyList()
        val found = mutableListOf<UsbImportedItem>()
        collectSafMedia(root, found, depth = 0)
        return found
    }

    private fun collectSafMedia(doc: DocumentFile, out: MutableList<UsbImportedItem>, depth: Int) {
        if (depth > 3 || out.size >= 150) return
        doc.listFiles().forEach { child ->
            if (out.size >= 150) return
            if (child.isDirectory) {
                collectSafMedia(child, out, depth + 1)
            } else if (child.isFile) {
                val name = child.name ?: return@forEach
                val mime = child.type.orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase()
                val isMedia = mime.startsWith("video/") ||
                    mime.startsWith("audio/") ||
                    mime.startsWith("image/") ||
                    ext in listOf("mp4", "mkv", "mov", "mp3", "m4a", "wav", "jpg", "png")
                if (isMedia) {
                    out.add(
                        UsbImportedItem(
                            uriString = child.uri.toString(),
                            name = name,
                            sizeBytes = child.length(),
                            mimeType = mime.ifBlank { "application/octet-stream" }
                        )
                    )
                }
            }
        }
    }
}
