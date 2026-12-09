package com.vidiohatak.linkresolver

import com.vidiohatak.domain.LinkContentType
import com.vidiohatak.domain.LinkPlatform
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class PlatformMatch(
    val platform: LinkPlatform,
    val contentType: LinkContentType,
    val isShortLink: Boolean,
    val extractedId: String? = null,
    val canonicalUrl: String,
    val officialPlaybackUrl: String,
    val adapterName: String
)

interface PlatformAdapter {
    val platform: LinkPlatform
    fun matches(url: HttpUrl): Boolean
    fun analyze(url: HttpUrl): PlatformMatch
}

class YouTubePlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.YOUTUBE

    private val hosts = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
        "studio.youtube.com", "youtu.be", "www.youtu.be", "youtube-nocookie.com", "www.youtube-nocookie.com"
    )

    override fun matches(url: HttpUrl): Boolean {
        val h = url.host.lowercase()
        return h in hosts || h.endsWith(".youtube.com")
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val host = url.host.lowercase()
        val segments = url.pathSegments.filter { it.isNotBlank() }
        val first = segments.firstOrNull()?.lowercase().orEmpty()
        val queryV = url.queryParameter("v")?.takeIf { it.isNotBlank() }
        val queryList = url.queryParameter("list")?.takeIf { it.isNotBlank() }

        val isShort = host.contains("youtu.be")
        val contentType: LinkContentType
        val id: String?

        when {
            isShort -> {
                id = segments.firstOrNull()
                contentType = LinkContentType.SHORT_LINK
            }
            first == "shorts" -> {
                id = segments.getOrNull(1)
                contentType = LinkContentType.SHORT_VIDEO
            }
            first == "live" -> {
                id = segments.getOrNull(1) ?: queryV
                contentType = LinkContentType.LIVE_STREAM
            }
            first == "playlist" || (queryList != null && queryV == null) -> {
                id = queryList ?: segments.getOrNull(1)
                contentType = LinkContentType.PLAYLIST
            }
            first.startsWith("@") || first in setOf("channel", "c", "user") -> {
                id = if (first.startsWith("@")) first else segments.getOrNull(1) ?: first
                contentType = LinkContentType.CHANNEL_OR_PROFILE
            }
            first == "watch" || queryV != null || first == "embed" -> {
                id = queryV ?: segments.getOrNull(1)
                contentType = LinkContentType.VIDEO
            }
            else -> {
                id = queryV ?: segments.lastOrNull()
                contentType = LinkContentType.WEBPAGE
            }
        }

        val canonical = when {
            contentType == LinkContentType.VIDEO && !id.isNullOrBlank() ->
                "https://www.youtube.com/watch?v=$id" + (queryList?.let { "&list=$it" } ?: "")
            contentType == LinkContentType.SHORT_VIDEO && !id.isNullOrBlank() ->
                "https://www.youtube.com/shorts/$id"
            contentType == LinkContentType.PLAYLIST && !id.isNullOrBlank() ->
                "https://www.youtube.com/playlist?list=$id"
            else -> url.toString()
        }

        return PlatformMatch(
            platform = LinkPlatform.YOUTUBE,
            contentType = contentType,
            isShortLink = isShort,
            extractedId = id,
            canonicalUrl = canonical,
            officialPlaybackUrl = canonical,
            adapterName = "YouTubePlatformAdapter"
        )
    }
}

class FacebookPlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.FACEBOOK

    override fun matches(url: HttpUrl): Boolean {
        val h = url.host.lowercase()
        return h == "fb.watch" || h == "www.fb.watch" || h == "fb.me" ||
            h == "facebook.com" || h.endsWith(".facebook.com")
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val host = url.host.lowercase()
        val path = url.encodedPath.lowercase()
        val segments = url.pathSegments.filter { it.isNotBlank() }

        // Handle Facebook outbound redirector l.facebook.com/l.php?u=...
        val unwrapped = if (host.startsWith("l.facebook.com")) {
            url.queryParameter("u")?.toHttpUrlOrNull()
        } else null
        if (unwrapped != null && !matches(unwrapped)) {
            return PlatformMatch(
                platform = LinkPlatform.FACEBOOK,
                contentType = LinkContentType.SHORT_LINK,
                isShortLink = true,
                canonicalUrl = url.toString(),
                officialPlaybackUrl = unwrapped.toString(),
                adapterName = "FacebookPlatformAdapter"
            )
        }

        val isShort = host.contains("fb.watch") || host == "fb.me" || path.startsWith("/share/")
        val contentType = when {
            path.contains("/reel") || path.startsWith("/share/r") -> LinkContentType.REEL
            path.contains("/live") -> LinkContentType.LIVE_STREAM
            path.contains("/videos") || path.startsWith("/watch") || isShort || url.queryParameter("v") != null ->
                LinkContentType.VIDEO
            path.contains("/posts") || path.contains("/permalink") || path.contains("/story.php") ->
                LinkContentType.POST_WITH_MEDIA
            segments.size == 1 -> LinkContentType.CHANNEL_OR_PROFILE
            else -> LinkContentType.POST_WITH_MEDIA
        }

        val id = url.queryParameter("v") ?: segments.lastOrNull()
        return PlatformMatch(
            platform = LinkPlatform.FACEBOOK,
            contentType = contentType,
            isShortLink = isShort,
            extractedId = id,
            canonicalUrl = url.toString(),
            officialPlaybackUrl = url.toString(),
            adapterName = "FacebookPlatformAdapter"
        )
    }
}

class InstagramPlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.INSTAGRAM

    override fun matches(url: HttpUrl): Boolean {
        val h = url.host.lowercase()
        return h == "instagr.am" || h == "instagram.com" || h.endsWith(".instagram.com")
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val host = url.host.lowercase()
        val segments = url.pathSegments.filter { it.isNotBlank() }
        val first = segments.firstOrNull()?.lowercase().orEmpty()
        val isShort = host == "instagr.am" || first == "share"

        val contentType = when (first) {
            "reel", "reels" -> LinkContentType.REEL
            "p", "tv" -> LinkContentType.POST_WITH_MEDIA
            "stories" -> LinkContentType.SHORT_VIDEO
            "live" -> LinkContentType.LIVE_STREAM
            "share" -> LinkContentType.SHORT_LINK
            "" -> LinkContentType.WEBPAGE
            else -> LinkContentType.CHANNEL_OR_PROFILE
        }

        val id = segments.getOrNull(1) ?: segments.firstOrNull()
        return PlatformMatch(
            platform = LinkPlatform.INSTAGRAM,
            contentType = contentType,
            isShortLink = isShort,
            extractedId = id,
            canonicalUrl = url.toString(),
            officialPlaybackUrl = url.toString(),
            adapterName = "InstagramPlatformAdapter"
        )
    }
}

class TikTokPlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.TIKTOK

    override fun matches(url: HttpUrl): Boolean {
        val h = url.host.lowercase()
        return h == "tiktok.com" || h.endsWith(".tiktok.com")
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val host = url.host.lowercase()
        val segments = url.pathSegments.filter { it.isNotBlank() }
        val first = segments.firstOrNull()?.lowercase().orEmpty()
        val isShort = host.startsWith("vt.") || host.startsWith("vm.") || first == "t"

        val contentType = when {
            isShort -> LinkContentType.SHORT_LINK
            segments.any { it.equals("live", ignoreCase = true) } -> LinkContentType.LIVE_STREAM
            segments.any { it.equals("video", ignoreCase = true) } -> LinkContentType.SHORT_VIDEO
            first.startsWith("@") && segments.size == 1 -> LinkContentType.CHANNEL_OR_PROFILE
            else -> LinkContentType.POST_WITH_MEDIA
        }

        val id = segments.lastOrNull()
        return PlatformMatch(
            platform = LinkPlatform.TIKTOK,
            contentType = contentType,
            isShortLink = isShort,
            extractedId = id,
            canonicalUrl = url.toString(),
            officialPlaybackUrl = url.toString(),
            adapterName = "TikTokPlatformAdapter"
        )
    }
}

class XTwitterPlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.X_TWITTER

    override fun matches(url: HttpUrl): Boolean {
        val h = url.host.lowercase()
        return h == "x.com" || h.endsWith(".x.com") ||
            h == "twitter.com" || h.endsWith(".twitter.com") ||
            h == "t.co" || h == "video.twimg.com"
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val host = url.host.lowercase()
        val segments = url.pathSegments.filter { it.isNotBlank() }
        val path = url.encodedPath.lowercase()
        val isShort = host == "t.co"

        val contentType = when {
            isShort -> LinkContentType.SHORT_LINK
            host == "video.twimg.com" -> LinkContentType.VIDEO
            path.contains("/broadcasts") || path.contains("/spaces") -> LinkContentType.LIVE_STREAM
            segments.any { it.equals("status", ignoreCase = true) } -> LinkContentType.POST_WITH_MEDIA
            segments.size == 1 -> LinkContentType.CHANNEL_OR_PROFILE
            else -> LinkContentType.WEBPAGE
        }

        val id = segments.lastOrNull()
        return PlatformMatch(
            platform = LinkPlatform.X_TWITTER,
            contentType = contentType,
            isShortLink = isShort,
            extractedId = id,
            canonicalUrl = url.toString(),
            officialPlaybackUrl = url.toString(),
            adapterName = "XTwitterPlatformAdapter"
        )
    }
}

class DirectMediaPlatformAdapter : PlatformAdapter {
    override val platform = LinkPlatform.DIRECT_MEDIA

    private val videoExts = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "m3u8")
    private val audioExts = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif")

    override fun matches(url: HttpUrl): Boolean {
        val last = url.pathSegments.lastOrNull()?.lowercase().orEmpty()
        val ext = last.substringAfterLast('.', "")
        return ext in videoExts || ext in audioExts || ext in imageExts || ext in setOf("srt", "vtt")
    }

    override fun analyze(url: HttpUrl): PlatformMatch {
        val ext = url.pathSegments.lastOrNull()?.lowercase()?.substringAfterLast('.', "").orEmpty()
        val contentType = when (ext) {
            in videoExts -> LinkContentType.VIDEO
            in audioExts -> LinkContentType.AUDIO
            in imageExts -> LinkContentType.IMAGE
            else -> LinkContentType.WEBPAGE
        }
        return PlatformMatch(
            platform = LinkPlatform.DIRECT_MEDIA,
            contentType = contentType,
            isShortLink = false,
            extractedId = url.pathSegments.lastOrNull(),
            canonicalUrl = url.toString(),
            officialPlaybackUrl = url.toString(),
            adapterName = "DirectMediaPlatformAdapter"
        )
    }
}

class PlatformAdapterRegistry(
    initialAdapters: List<PlatformAdapter> = listOf(
        YouTubePlatformAdapter(),
        FacebookPlatformAdapter(),
        InstagramPlatformAdapter(),
        TikTokPlatformAdapter(),
        XTwitterPlatformAdapter(),
        DirectMediaPlatformAdapter()
    )
) {
    private val adapters = initialAdapters.toMutableList()

    fun registerAdapter(adapter: PlatformAdapter) {
        adapters.removeAll { it.platform == adapter.platform && it::class == adapter::class }
        adapters.add(0, adapter)
    }

    fun resolve(urlString: String, securityValidator: LinkSecurityValidator = LinkSecurityValidator()): PlatformMatch {
        val parsed = urlString.toHttpUrlOrNull()
        if (parsed == null) {
            return PlatformMatch(
                platform = LinkPlatform.WEB_GENERIC,
                contentType = LinkContentType.UNKNOWN,
                isShortLink = false,
                canonicalUrl = urlString,
                officialPlaybackUrl = urlString,
                adapterName = "FallbackAdapter"
            )
        }
        val matched = adapters.firstOrNull { it.matches(parsed) }?.analyze(parsed)
        if (matched != null) return matched

        val isGenericShort = securityValidator.isShortenerHost(parsed)
        return PlatformMatch(
            platform = LinkPlatform.WEB_GENERIC,
            contentType = if (isGenericShort) LinkContentType.SHORT_LINK else LinkContentType.WEBPAGE,
            isShortLink = isGenericShort,
            extractedId = parsed.pathSegments.lastOrNull(),
            canonicalUrl = securityValidator.canonicalizeUrl(urlString),
            officialPlaybackUrl = urlString,
            adapterName = "GenericWebAdapter"
        )
    }
}
