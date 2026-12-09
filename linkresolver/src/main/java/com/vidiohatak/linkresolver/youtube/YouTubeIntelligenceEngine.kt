package com.vidiohatak.linkresolver.youtube

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.LinkContentType
import com.vidiohatak.domain.YouTubeMetadata
import com.vidiohatak.domain.YouTubeWatchState
import com.vidiohatak.linkresolver.PlatformMatch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Independent YouTube Intelligence unit.
 * Uses only publicly available official endpoints (oEmbed) and public HTML metadata tags.
 * Never bypasses DRM, never scrapes private auth endpoints, and never asks for cookies/tokens.
 */
class YouTubeIntelligenceEngine(
    private val okHttpClient: OkHttpClient
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun buildBaselineMetadata(match: PlatformMatch, rawUrl: String): YouTubeMetadata {
        val videoId = when (match.contentType) {
            LinkContentType.VIDEO, LinkContentType.SHORT_VIDEO, LinkContentType.LIVE_STREAM, LinkContentType.SHORT_LINK ->
                match.extractedId
            else -> null
        }
        val playlistId = if (match.contentType == LinkContentType.PLAYLIST) match.extractedId else null
        val channelId = if (match.contentType == LinkContentType.CHANNEL_OR_PROFILE) match.extractedId else null

        val watchState = when (match.contentType) {
            LinkContentType.LIVE_STREAM -> YouTubeWatchState.LIVE
            LinkContentType.PLAYLIST, LinkContentType.CHANNEL_OR_PROFILE -> YouTubeWatchState.PLAYLIST_OR_CHANNEL
            LinkContentType.VIDEO, LinkContentType.SHORT_VIDEO, LinkContentType.SHORT_LINK -> YouTubeWatchState.RECORDED
            else -> YouTubeWatchState.UNKNOWN
        }

        val fallbackThumb = videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
        val officialUrl = match.officialPlaybackUrl.ifBlank { rawUrl }

        return YouTubeMetadata(
            videoId = videoId,
            channelId = channelId,
            playlistId = playlistId,
            thumbnailUrl = fallbackThumb,
            sourceUrl = rawUrl,
            officialPlaybackUrl = officialUrl,
            watchState = watchState
        )
    }

    fun enrichFromPublicSources(
        baseline: YouTubeMetadata,
        htmlSnippet: String?
    ): YouTubeMetadata {
        var result = baseline

        // 1. Parse official YouTube oEmbed JSON if this is a video/short/playlist URL
        if (baseline.videoId != null || baseline.playlistId != null) {
            runCatching {
                val encoded = URLEncoder.encode(baseline.officialPlaybackUrl, "UTF-8")
                val oembedUrl = "https://www.youtube.com/oembed?url=$encoded&format=json"
                val req = Request.Builder().url(oembedUrl).get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        if (body.startsWith("{")) {
                            val jsonMap = mapAdapter.fromJson(body)
                            val title = (jsonMap?.get("title") as? String)?.takeIf { it.isNotBlank() }
                            val author = (jsonMap?.get("author_name") as? String)?.takeIf { it.isNotBlank() }
                            val thumb = (jsonMap?.get("thumbnail_url") as? String)?.takeIf { it.isNotBlank() }
                            result = result.copy(
                                title = title ?: result.title,
                                channelName = author ?: result.channelName,
                                thumbnailUrl = thumb ?: result.thumbnailUrl
                            )
                        }
                    }
                }
            }
        }

        // 2. Parse public HTML microdata / OpenGraph tags (duration, publishDate, live flag, description)
        if (!htmlSnippet.isNullOrBlank()) {
            result = mergeHtmlMetadata(result, htmlSnippet)
        }

        return result
    }

    fun mergeHtmlMetadata(current: YouTubeMetadata, html: String): YouTubeMetadata {
        val titleTag = extractMeta(html, "og:title") ?: extractMeta(html, "title")
        val descTag = extractMeta(html, "og:description") ?: extractMeta(html, "description")
        val imageTag = extractMeta(html, "og:image")
        val durationIso = extractItemProp(html, "duration")
        val durationSec = Formatters.parseIso8601DurationSeconds(durationIso)
        val publishDate = extractItemProp(html, "publishDate") ?: extractItemProp(html, "datePublished")
        val isLive = extractItemProp(html, "isLiveBroadcast")?.equals("true", ignoreCase = true) == true ||
            html.contains("\"isLiveContent\":true", ignoreCase = true)
        val channelName = extractLinkOrItemPropName(html) ?: current.channelName

        val watchState = when {
            isLive -> YouTubeWatchState.LIVE
            html.contains("\"isUpcoming\":true", ignoreCase = true) -> YouTubeWatchState.UPCOMING
            else -> current.watchState
        }

        return current.copy(
            title = titleTag?.takeIf { it.isNotBlank() } ?: current.title,
            description = descTag?.takeIf { it.isNotBlank() } ?: current.description,
            thumbnailUrl = imageTag?.takeIf { it.startsWith("http") } ?: current.thumbnailUrl,
            channelName = channelName,
            durationSeconds = durationSec ?: current.durationSeconds,
            publishDate = publishDate?.takeIf { it.isNotBlank() } ?: current.publishDate,
            watchState = watchState
        )
    }

    private fun extractMeta(html: String, key: String): String? {
        val p1 = Regex(
            """<meta\s+[^>]*(?:property|name)\s*=\s*["']${Regex.escape(key)}["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val p2 = Regex(
            """<meta\s+[^>]*content\s*=\s*["']([^"']+)["'][^>]*(?:property|name)\s*=\s*["']${Regex.escape(key)}["']""",
            RegexOption.IGNORE_CASE
        )
        return (p1.find(html) ?: p2.find(html))?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractItemProp(html: String, prop: String): String? {
        val p = Regex(
            """<meta\s+[^>]*itemprop\s*=\s*["']${Regex.escape(prop)}["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        return p.find(html)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractLinkOrItemPropName(html: String): String? {
        val p = Regex(
            """<link\s+[^>]*itemprop\s*=\s*["']name["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        return p.find(html)?.groupValues?.getOrNull(1)?.trim()
    }
}
