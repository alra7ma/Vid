package com.vidiohatak.media

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.MediaInspectionReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaInspector(private val context: Context) {

    suspend fun inspectMedia(uri: Uri): AppResult<MediaInspectionReport> = withContext(Dispatchers.IO) {
        if (uri.scheme == "file") {
            val filePath = uri.path
            if (filePath.isNullOrBlank() || !java.io.File(filePath).exists()) {
                return@withContext AppResult.Error("ملف الوسائط غير موجود على الجهاز.")
            }
        }
        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0

            var videoMime: String? = null
            var audioMime: String? = null
            var frameRate: Float? = null

            runCatching {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoMime == null) {
                        videoMime = mime
                        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            frameRate = runCatching {
                                format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                            }.getOrElse {
                                runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                            }
                        }
                    } else if (mime.startsWith("audio/") && audioMime == null) {
                        audioMime = mime
                    }
                }
            }

            val codecs = inspectHardwareCodecs()
            AppResult.Success(
                MediaInspectionReport(
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    bitrateBps = bitrate,
                    frameRate = frameRate,
                    videoMime = videoMime,
                    audioMime = audioMime,
                    hardwareVideoDecoders = codecs.first,
                    hardwareVideoEncoders = codecs.second
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر فحص ملف الوسائط: ${t.localizedMessage ?: "صيغة غير مدعومة"}", t)
        } finally {
            runCatching { retriever.release() }
            runCatching { extractor.release() }
        }
    }

    fun inspectHardwareCodecs(): Pair<List<String>, List<String>> {
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val decoders = mutableListOf<String>()
            val encoders = mutableListOf<String>()
            for (info in codecList.codecInfos) {
                val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")
                }
                if (!isHardware) continue
                val hasVideo = info.supportedTypes.any { it.startsWith("video/") }
                if (!hasVideo) continue
                if (info.isEncoder) encoders.add(info.name) else decoders.add(info.name)
            }
            decoders.distinct().take(6) to encoders.distinct().take(6)
        }.getOrDefault(emptyList<String>() to emptyList())
    }
}
