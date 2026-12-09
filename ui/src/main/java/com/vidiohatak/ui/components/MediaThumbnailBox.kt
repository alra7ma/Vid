package com.vidiohatak.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vidiohatak.domain.MediaItem
import com.vidiohatak.domain.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object ThumbnailCache {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 16L).toInt().coerceIn(2048, 16384)
    val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
}

@Composable
fun MediaThumbnailBox(
    media: MediaItem,
    isProjectLinked: Boolean = false,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp
) {
    val context = LocalContext.current
    val bitmapState = produceState<Bitmap?>(initialValue = ThumbnailCache.cache.get(media.uriString), media.uriString) {
        if (value == null && (media.mediaType == MediaType.VIDEO || media.mediaType == MediaType.IMAGE || media.mediaType == MediaType.AUDIO)) {
            val loaded = withContext(Dispatchers.IO) {
                loadThumbnailBitmap(context, media)
            }
            if (loaded != null) {
                ThumbnailCache.cache.put(media.uriString, loaded)
                value = loaded
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmapState.value
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val icon = when {
                isProjectLinked && media.mediaType == MediaType.UNKNOWN -> Icons.Default.FolderCopy
                media.mediaType == MediaType.VIDEO -> Icons.Default.VideoFile
                media.mediaType == MediaType.AUDIO -> Icons.Default.AudioFile
                media.mediaType == MediaType.IMAGE -> Icons.Default.Image
                media.mediaType == MediaType.SUBTITLE -> Icons.Default.Subtitles
                else -> Icons.Default.Description
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}

private fun loadThumbnailBitmap(context: Context, media: MediaItem): Bitmap? {
    val uri = Uri.parse(media.uriString)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && media.uriString.startsWith("content://")) {
        val fast = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(280, 280), null)
        }.getOrNull()
        if (fast != null) return fast
    }

    return when (media.mediaType) {
        MediaType.IMAGE -> runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (!media.filePath.isNullOrBlank() && File(media.filePath!!).exists()) {
                BitmapFactory.decodeFile(media.filePath, bounds)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            }
            val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 280, 280)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            if (!media.filePath.isNullOrBlank() && File(media.filePath!!).exists()) {
                BitmapFactory.decodeFile(media.filePath, opts)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        }.getOrNull()

        MediaType.VIDEO -> {
            val retriever = MediaMetadataRetriever()
            try {
                if (!media.filePath.isNullOrBlank() && File(media.filePath!!).exists()) {
                    retriever.setDataSource(media.filePath)
                } else {
                    retriever.setDataSource(context, uri)
                }
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        MediaType.AUDIO -> {
            val retriever = MediaMetadataRetriever()
            try {
                if (!media.filePath.isNullOrBlank() && File(media.filePath!!).exists()) {
                    retriever.setDataSource(media.filePath)
                } else {
                    retriever.setDataSource(context, uri)
                }
                val pic = retriever.embeddedPicture ?: return null
                BitmapFactory.decodeByteArray(pic, 0, pic.size)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        else -> null
    }
}

private fun calculateSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
    var inSampleSize = 1
    if (height > reqH || width > reqW) {
        val halfH = height / 2
        val halfW = width / 2
        while ((halfH / inSampleSize) >= reqH && (halfW / inSampleSize) >= reqW) {
            inSampleSize *= 2
        }
    }
    return inSampleSize.coerceAtLeast(1)
}
