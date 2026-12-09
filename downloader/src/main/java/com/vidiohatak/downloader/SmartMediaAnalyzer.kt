package com.vidiohatak.downloader

import android.media.MediaMetadataRetriever
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.LinkInspectionReport
import com.vidiohatak.domain.MediaAudioOption
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.SmartMediaAnalysis
import com.vidiohatak.linkresolver.LinkInspectorEngine
import com.vidiohatak.linkresolver.LinkSecurityValidator
import com.vidiohatak.linkresolver.RealLinkResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class RemoteProbeInfo(
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val fps: Float? = null,
    val author: String? = null
)

interface RemoteMediaMetadataProbe {
    suspend fun probe(url: String): RemoteProbeInfo?
}

class AndroidRemoteMediaProbe : RemoteMediaMetadataProbe {
    override suspend fun probe(url: String): RemoteProbeInfo? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(url, emptyMap())
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            val author = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            RemoteProbeInfo(
                width = w?.takeIf { it > 0 },
                height = h?.takeIf { it > 0 },
                durationMs = dur?.takeIf { it > 0L },
                fps = fps?.takeIf { it > 0f },
                author = author?.takeIf { it.isNotBlank() }
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}

class SmartMediaAnalyzer(
    private val okHttpClient: OkHttpClient,
    private val linkResolver: RealLinkResolver,
    private val downloadRepository: DownloadRepository,
    private val metadataProbe: RemoteMediaMetadataProbe = AndroidRemoteMediaProbe(),
    private val securityValidator: LinkSecurityValidator = LinkSecurityValidator()
) {
    suspend fun analyze(rawUrl: String): SmartMediaAnalysis = withContext(Dispatchers.IO) {
        val report = linkResolver.inspectUrl(rawUrl)
        analyzeFromInspection(report)
    }

    suspend fun analyzeWithCustomInspector(
        rawUrl: String,
        inspectorEngine: LinkInspectorEngine
    ): SmartMediaAnalysis = withContext(Dispatchers.IO) {
        val report = inspectorEngine.inspect(rawUrl)
        analyzeFromInspection(report)
    }

    suspend fun analyzeFromInspection(report: LinkInspectionReport): SmartMediaAnalysis = withContext(Dispatchers.IO) {
        val targetUrl = report.youtubeMetadata?.authorizedDirectMediaUrl ?: report.finalUrl
        val canonicalUrl = securityValidator.canonicalizeUrl(targetUrl)

        val existingTasks = downloadRepository.getAllDownloadsOnce()
            .filter { it.url == targetUrl || securityValidator.canonicalizeUrl(it.url) == canonicalUrl }
        val existingStatusLabel = when (existingTasks.firstOrNull()?.status) {
            DownloadStatus.COMPLETED -> "مكتمل في التنزيلات"
            DownloadStatus.DOWNLOADING -> "جارٍ التنزيل حالياً"
            DownloadStatus.PAUSED -> "متوقف مؤقتاً"
            DownloadStatus.QUEUED -> "مضاف إلى الطابور"
            DownloadStatus.FAILED -> "فشل مسبقاً (قابل للإعادة)"
            DownloadStatus.CANCELLED -> "ملغى سابقاً"
            null -> if (report.isDirectDownloadable) "جاهز للتنزيل" else "غير متاح للتنزيل المباشر"
        }

        val ext = inferExt(report.suggestedFileName, report.mimeType, targetUrl)
        val isHls = report.mimeType.contains("mpegurl", ignoreCase = true) ||
            targetUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

        if (!report.isValidSyntax || !report.isSecuritySafe || !report.isDirectDownloadable) {
            return@withContext SmartMediaAnalysis(
                sourceUrl = report.originalUrl,
                resolvedUrl = targetUrl,
                title = report.title,
                platform = report.platform,
                thumbnailUrl = report.thumbnailUrl,
                durationMs = report.youtubeMetadata?.durationSeconds?.times(1000L),
                authorName = report.youtubeMetadata?.channelName,
                width = null,
                height = null,
                resolutionLabel = null,
                fps = null,
                fileFormat = ext.takeIf { it.isNotBlank() && it != "bin" }?.uppercase(),
                mimeType = report.mimeType,
                expectedSizeBytes = null,
                audioOptions = emptyList(),
                qualityOptions = emptyList(),
                supportsRange = false,
                downloadStatusLabel = existingStatusLabel,
                isDownloadable = false,
                isHlsStream = false,
                restrictionNote = report.securityNote
                    ?: report.errors.firstOrNull()
                    ?: report.restrictions.firstOrNull()
                    ?: report.capability.knownRestrictions,
                inspectionReport = report
            )
        }

        // Case 1: Unencrypted HLS (.m3u8) playlist analysis
        if (isHls) {
            val playlistText = fetchSmallText(targetUrl)
            if (!playlistText.isNullOrBlank()) {
                val hlsParsed = HlsPlaylistParser.parse(playlistText, targetUrl)
                if (hlsParsed.isDrmProtected) {
                    return@withContext SmartMediaAnalysis(
                        sourceUrl = report.originalUrl,
                        resolvedUrl = targetUrl,
                        title = report.title,
                        platform = report.platform,
                        thumbnailUrl = report.thumbnailUrl,
                        durationMs = report.youtubeMetadata?.durationSeconds?.times(1000L),
                        authorName = report.youtubeMetadata?.channelName,
                        fileFormat = "HLS",
                        mimeType = report.mimeType,
                        downloadStatusLabel = "بث محمي (DRM)",
                        isDownloadable = false,
                        isHlsStream = true,
                        restrictionNote = hlsParsed.drmReason,
                        inspectionReport = report
                    )
                }

                if (hlsParsed.isMasterPlaylist && hlsParsed.qualityOptions.isNotEmpty()) {
                    val top = hlsParsed.qualityOptions.first()
                    return@withContext SmartMediaAnalysis(
                        sourceUrl = report.originalUrl,
                        resolvedUrl = targetUrl,
                        title = report.title,
                        platform = report.platform,
                        thumbnailUrl = report.thumbnailUrl,
                        durationMs = report.youtubeMetadata?.durationSeconds?.times(1000L),
                        authorName = report.youtubeMetadata?.channelName,
                        width = top.width,
                        height = top.height,
                        resolutionLabel = top.label,
                        fps = top.fps,
                        fileFormat = "HLS / MP4",
                        mimeType = report.mimeType,
                        expectedSizeBytes = null,
                        audioOptions = hlsParsed.audioOptions,
                        qualityOptions = hlsParsed.qualityOptions,
                        supportsRange = false,
                        downloadStatusLabel = existingStatusLabel,
                        isDownloadable = true,
                        isHlsStream = true,
                        restrictionNote = null,
                        inspectionReport = report
                    )
                }

                // Single media playlist (non-master .m3u8)
                val singleOpt = MediaQualityOption(
                    id = "hls_direct",
                    label = "البث المتاح",
                    formatExt = "mp4",
                    mimeType = report.mimeType,
                    videoUrl = targetUrl,
                    audioInfo = "مدمج في التدفق",
                    hasVideo = true,
                    hasAudio = true,
                    isHlsVariant = true
                )
                return@withContext SmartMediaAnalysis(
                    sourceUrl = report.originalUrl,
                    resolvedUrl = targetUrl,
                    title = report.title,
                    platform = report.platform,
                    thumbnailUrl = report.thumbnailUrl,
                    durationMs = hlsParsed.totalDurationSeconds?.times(1000.0)?.toLong()
                        ?: report.youtubeMetadata?.durationSeconds?.times(1000L),
                    authorName = report.youtubeMetadata?.channelName,
                    fileFormat = "HLS / MP4",
                    mimeType = report.mimeType,
                    audioOptions = hlsParsed.audioOptions,
                    qualityOptions = listOf(singleOpt),
                    supportsRange = false,
                    downloadStatusLabel = existingStatusLabel,
                    isDownloadable = true,
                    isHlsStream = true,
                    inspectionReport = report
                )
            }
        }

        // Case 2: Direct file (MP4, WebM, MKV, MP3, M4A, JPG, PNG, etc.)
        val probe = if (report.mediaType == MediaType.VIDEO || report.mediaType == MediaType.AUDIO) {
            metadataProbe.probe(targetUrl)
        } else null

        val realWidth = probe?.width
        val realHeight = probe?.height
        val resLabel = when {
            realHeight != null && realHeight > 0 -> "${realHeight}p"
            report.mediaType == MediaType.AUDIO -> "ملف صوتي"
            report.mediaType == MediaType.IMAGE -> "صورة أصلية"
            else -> "الصيغة الأصلية"
        }
        val realDuration = probe?.durationMs ?: report.youtubeMetadata?.durationSeconds?.times(1000L)
        val realAuthor = probe?.author ?: report.youtubeMetadata?.channelName
        val sizeKnown = report.contentLengthBytes.takeIf { it > 0L }

        val audioOption = if (report.mediaType != MediaType.IMAGE) {
            listOf(
                MediaAudioOption(
                    id = "audio_default",
                    label = if (report.mediaType == MediaType.AUDIO) "المسار الصوتي الكامل" else "صوت مدمج أصلي",
                    url = targetUrl,
                    isDefault = true
                )
            )
        } else emptyList()

        val singleQuality = MediaQualityOption(
            id = "direct_original",
            label = resLabel,
            width = realWidth,
            height = realHeight,
            fps = probe?.fps,
            expectedSizeBytes = sizeKnown,
            formatExt = ext,
            mimeType = report.mimeType,
            videoUrl = targetUrl,
            audioUrl = null,
            audioInfo = audioOption.firstOrNull()?.label ?: "بدون صوت",
            hasVideo = report.mediaType == MediaType.VIDEO || report.mediaType == MediaType.IMAGE,
            hasAudio = report.mediaType != MediaType.IMAGE,
            requiresMuxing = false,
            bitrateBps = if (sizeKnown != null && realDuration != null && realDuration > 0L) {
                (sizeKnown * 8L * 1000L) / realDuration
            } else null,
            isHlsVariant = false
        )

        SmartMediaAnalysis(
            sourceUrl = report.originalUrl,
            resolvedUrl = targetUrl,
            title = report.title,
            platform = report.platform,
            thumbnailUrl = report.thumbnailUrl,
            durationMs = realDuration,
            authorName = realAuthor,
            width = realWidth,
            height = realHeight,
            resolutionLabel = realHeight?.let { "${it}p" },
            fps = probe?.fps,
            fileFormat = ext.uppercase(),
            mimeType = report.mimeType,
            expectedSizeBytes = sizeKnown,
            audioOptions = audioOption,
            qualityOptions = listOf(singleQuality),
            supportsRange = report.supportsRange,
            downloadStatusLabel = existingStatusLabel,
            isDownloadable = true,
            isHlsStream = false,
            restrictionNote = null,
            inspectionReport = report
        )
    }

    private fun fetchSmallText(url: String): String? {
        return runCatching {
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val source = resp.body?.source() ?: return@use null
                source.request(512 * 1024L)
                source.buffer.clone().readUtf8()
            }
        }.getOrNull()
    }

    private fun inferExt(suggestedFileName: String, mimeType: String, url: String): String {
        val fromName = suggestedFileName.substringAfterLast('.', "").lowercase()
        if (fromName.isNotBlank() && fromName.length <= 5 && fromName != "bin") return fromName
        val fromUrl = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (fromUrl.isNotBlank() && fromUrl.length <= 5) return fromUrl
        val m = mimeType.lowercase()
        return when {
            m.contains("mp4") -> "mp4"
            m.contains("webm") -> "webm"
            m.contains("matroska") -> "mkv"
            m.contains("mpegurl") -> "mp4"
            m.contains("mpeg") -> "mp3"
            m.contains("aac") || m.contains("mp4a") -> "m4a"
            m.contains("png") -> "png"
            m.contains("jpeg") || m.contains("jpg") -> "jpg"
            m.contains("webp") -> "webp"
            else -> "mp4"
        }
    }
}
