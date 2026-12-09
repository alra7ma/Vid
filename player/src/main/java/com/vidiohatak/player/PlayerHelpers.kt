package com.vidiohatak.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PlaylistTrackItem(
    val uri: String,
    val title: String,
    val subtitleUri: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L
)

data class AudioTrackMetadata(
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val bitrateBps: Int? = null,
    val sampleRateHz: Int? = null,
    val mimeType: String? = null,
    val embeddedArt: ByteArray? = null
)

data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val enabled: Boolean = false
) {
    fun shouldLoopBack(currentPosMs: Long): Long? {
        if (!enabled) return null
        val a = pointAMs ?: return null
        val b = pointBMs ?: return null
        if (b <= a) return null
        return if (currentPosMs >= b) a else null
    }
}

object PlayerTimestampParser {
    fun parseToMs(input: String): Long? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(':')
        return when (parts.size) {
            1 -> parts[0].toLongOrNull()?.takeIf { it >= 0L }?.times(1000L)
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (m < 0L || s < 0L || s >= 60L) return null
                (m * 60L + s) * 1000L
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (h < 0L || m < 0L || m >= 60L || s < 0L || s >= 60L) return null
                (h * 3600L + m * 60L + s) * 1000L
            }
            else -> null
        }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

suspend fun extractAudioMetadata(context: Context, uriString: String, fallbackTitle: String): AudioTrackMetadata =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
            val sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.takeIf { it.isNotBlank() }
            val art = runCatching { retriever.embeddedPicture }.getOrNull()
            AudioTrackMetadata(
                title = title,
                artist = artist,
                album = album,
                bitrateBps = bitrate,
                sampleRateHz = sampleRate,
                mimeType = mime,
                embeddedArt = art
            )
        } catch (_: Throwable) {
            AudioTrackMetadata(title = fallbackTitle)
        } finally {
            runCatching { retriever.release() }
        }
    }
