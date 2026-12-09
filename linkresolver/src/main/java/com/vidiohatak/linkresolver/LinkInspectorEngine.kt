package com.vidiohatak.linkresolver

import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.LinkContentType
import com.vidiohatak.domain.LinkInspectionReport
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.YouTubeMetadata
import com.vidiohatak.linkresolver.youtube.YouTubeIntelligenceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder

class LinkInspectorEngine(
    private val okHttpClient: OkHttpClient,
    val securityValidator: LinkSecurityValidator = LinkSecurityValidator(),
    val adapterRegistry: PlatformAdapterRegistry = PlatformAdapterRegistry(),
    private val youtubeEngine: YouTubeIntelligenceEngine = YouTubeIntelligenceEngine(okHttpClient)
) {
    private val noRedirectClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun quickClassify(rawUrl: String): LinkInspectionReport {
        val sec = securityValidator.validate(rawUrl)
        if (!sec.isValidSyntax || !sec.isSafe) {
            val cap = PlatformCapabilityRegistry.getCapability(LinkPlatform.WEB_GENERIC)
            return LinkInspectionReport(
                originalUrl = rawUrl,
                normalizedUrl = sec.normalizedUrl,
                finalUrl = sec.normalizedUrl,
                isValidSyntax = sec.isValidSyntax,
                isSecuritySafe = false,
                securityNote = sec.reason,
                domain = sec.domain,
                platform = LinkPlatform.WEB_GENERIC,
                contentType = LinkContentType.UNKNOWN,
                isShortLink = false,
                isReachable = false,
                isDirectDownloadable = false,
                capability = cap,
                title = sec.domain.ifBlank { "رابط غير صالح" },
                errors = listOfNotNull(sec.reason),
                restrictions = listOf(cap.knownRestrictions)
            )
        }

        val match = adapterRegistry.resolve(sec.normalizedUrl, securityValidator)
        val cap = PlatformCapabilityRegistry.getCapability(match.platform)
        val ytMeta = if (match.platform == LinkPlatform.YOUTUBE) {
            youtubeEngine.buildBaselineMetadata(match, sec.normalizedUrl)
        } else null

        val restrictions = buildList {
            if (!cap.canDirectDownload) add(cap.knownRestrictions)
        }

        return LinkInspectionReport(
            originalUrl = rawUrl,
            normalizedUrl = sec.normalizedUrl,
            finalUrl = sec.normalizedUrl,
            isValidSyntax = true,
            isSecuritySafe = true,
            domain = sec.domain,
            platform = match.platform,
            contentType = match.contentType,
            isShortLink = match.isShortLink,
            isReachable = false,
            isDirectDownloadable = cap.canDirectDownload,
            capability = cap,
            redirectChain = listOf(sec.normalizedUrl),
            title = match.extractedId?.let { "${match.platform.labelAr} • $it" } ?: sec.domain,
            thumbnailUrl = ytMeta?.thumbnailUrl,
            officialPlaybackUrl = match.officialPlaybackUrl,
            youtubeMetadata = ytMeta,
            restrictions = restrictions
        )
    }

    suspend fun inspect(rawUrl: String): LinkInspectionReport = withContext(Dispatchers.IO) {
        val sec = securityValidator.validate(rawUrl)
        if (!sec.isValidSyntax || !sec.isSafe) {
            return@withContext quickClassify(rawUrl)
        }

        val initialMatch = adapterRegistry.resolve(sec.normalizedUrl, securityValidator)
        val initialCap = PlatformCapabilityRegistry.getCapability(initialMatch.platform)
        val redirectChain = mutableListOf(sec.normalizedUrl)
        val errors = mutableListOf<String>()
        val restrictions = mutableListOf<String>()

        var currentUrl = sec.normalizedUrl
        var httpCode: Int? = null
        var mime = ""
        var contentLength = -1L
        var supportsRange = false
        var disposition: String? = null
        var htmlSnippet: String? = null
        var reachable = false

        try {
            // Manually follow redirects (max 6) validating every single hop against security rules
            var hop = 0
            var resolved = false
            while (!resolved && hop < 6) {
                val headReq = Request.Builder().url(currentUrl).head().build()
                var nextRedirect: String? = null
                var needGetFallback = false

                runCatching {
                    noRedirectClient.newCall(headReq).execute().use { resp ->
                        httpCode = resp.code
                        if (resp.isRedirect) {
                            val loc = resp.header("Location")
                            nextRedirect = resolveRedirectTarget(currentUrl, loc)
                        } else if (resp.code in listOf(403, 405, 501)) {
                            needGetFallback = true
                        } else {
                            reachable = resp.isSuccessful
                            mime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                            contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                            supportsRange = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                            disposition = resp.header("Content-Disposition")
                            if (mime.contains("text/html") || mime.isBlank()) {
                                needGetFallback = true
                            } else {
                                resolved = true
                            }
                        }
                    }
                }.onFailure {
                    needGetFallback = true
                }

                val redirectTarget = nextRedirect
                if (redirectTarget != null) {
                    val hopSecurity = securityValidator.validate(redirectTarget)
                    if (!hopSecurity.isValidSyntax || !hopSecurity.isSafe) {
                        return@withContext quickClassify(rawUrl).copy(
                            finalUrl = redirectTarget,
                            isSecuritySafe = false,
                            securityNote = hopSecurity.reason ?: "إعادة التوجيه تشير إلى عنوان غير موثوق.",
                            redirectChain = redirectChain + redirectTarget,
                            errors = listOfNotNull(hopSecurity.reason)
                        )
                    }
                    redirectChain.add(hopSecurity.normalizedUrl)
                    currentUrl = hopSecurity.normalizedUrl
                    hop++
                    continue
                }

                if (needGetFallback || !resolved) {
                    val getReq = Request.Builder()
                        .url(currentUrl)
                        .header("Range", "bytes=0-65535")
                        .get()
                        .build()
                    noRedirectClient.newCall(getReq).execute().use { resp ->
                        httpCode = resp.code
                        if (resp.isRedirect) {
                            val loc = resp.header("Location")
                            nextRedirect = resolveRedirectTarget(currentUrl, loc)
                        } else {
                            reachable = resp.isSuccessful || resp.code == 206
                            mime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                            val rangeTotal = resp.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                            contentLength = rangeTotal ?: (resp.header("Content-Length")?.toLongOrNull() ?: -1L)
                            supportsRange = resp.code == 206 ||
                                resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                            disposition = resp.header("Content-Disposition")

                            if (!reachable) {
                                errors.add("تعذر الوصول الكامل إلى الصفحة أو الملف (HTTP ${resp.code})")
                            }
                            if (mime.contains("text/html") || mime.isBlank()) {
                                htmlSnippet = runCatching {
                                    resp.body?.source()?.let { source ->
                                        source.request(65_536)
                                        source.buffer.clone().readUtf8()
                                    }
                                }.getOrNull()
                            }
                            resolved = true
                        }
                    }

                    val redirectTarget2 = nextRedirect
                    if (redirectTarget2 != null) {
                        val hopSecurity = securityValidator.validate(redirectTarget2)
                        if (!hopSecurity.isValidSyntax || !hopSecurity.isSafe) {
                            return@withContext quickClassify(rawUrl).copy(
                                finalUrl = redirectTarget2,
                                isSecuritySafe = false,
                                securityNote = hopSecurity.reason,
                                redirectChain = redirectChain + redirectTarget2,
                                errors = listOfNotNull(hopSecurity.reason)
                            )
                        }
                        redirectChain.add(hopSecurity.normalizedUrl)
                        currentUrl = hopSecurity.normalizedUrl
                        hop++
                        continue
                    }
                }
            }
        } catch (e: Exception) {
            errors.add("خطأ شبكة أثناء الفحص: ${e.localizedMessage ?: "تعذر الاتصال"}")
        }

        val finalParsed = currentUrl.toHttpUrlOrNull()
        val finalDomain = finalParsed?.host?.lowercase() ?: sec.domain
        val finalMatch = adapterRegistry.resolve(currentUrl, securityValidator)
        val capability = PlatformCapabilityRegistry.getCapability(finalMatch.platform)
        val isShort = initialMatch.isShortLink || finalMatch.isShortLink || redirectChain.size > 1

        val snippet = htmlSnippet.orEmpty()
        val ogTitle = extractMeta(snippet, "og:title") ?: extractHtmlTitle(snippet)
        val ogDesc = extractMeta(snippet, "og:description") ?: extractMeta(snippet, "description")
        val ogImage = extractMeta(snippet, "og:image")?.takeIf { it.startsWith("http") }
        val ogVideoRaw = (extractMeta(snippet, "og:video:secure_url") ?: extractMeta(snippet, "og:video"))
            ?.takeIf { it.startsWith("http") }
        val ogVideoSafe = ogVideoRaw?.takeIf {
            val v = securityValidator.validate(it)
            v.isValidSyntax && v.isSafe && looksLikeDirectMediaUrl(it)
        }

        val isHtml = mime.contains("text/html")
        val directFileResponse = reachable && !isHtml && (
            classifyMedia(mime, currentUrl) != MediaType.UNKNOWN || contentLength > 0L
        )

        var ytMeta: YouTubeMetadata? = null
        if (finalMatch.platform == LinkPlatform.YOUTUBE) {
            val baseline = youtubeEngine.buildBaselineMetadata(finalMatch, currentUrl)
            ytMeta = youtubeEngine.enrichFromPublicSources(baseline, htmlSnippet).let { meta ->
                if (directFileResponse) meta.copy(authorizedDirectMediaUrl = currentUrl) else meta
            }
        }

        val mediaTargetUrl = when {
            directFileResponse -> currentUrl
            finalMatch.platform != LinkPlatform.YOUTUBE && ogVideoSafe != null -> ogVideoSafe
            else -> currentUrl
        }
        val effectiveMime = when {
            directFileResponse && mime.isNotBlank() -> mime
            ogVideoSafe != null -> "video/mp4"
            mime.isNotBlank() -> mime
            else -> "text/html"
        }
        val mediaType = when {
            directFileResponse -> classifyMedia(effectiveMime, mediaTargetUrl)
            ogVideoSafe != null -> MediaType.VIDEO
            else -> MediaType.UNKNOWN
        }

        val isDirectDownloadable = when {
            directFileResponse -> true
            finalMatch.platform == LinkPlatform.YOUTUBE -> false
            ogVideoSafe != null -> true
            else -> false
        }

        if (!isDirectDownloadable) {
            restrictions.add(capability.knownRestrictions)
            if (finalMatch.platform == LinkPlatform.WEB_GENERIC && isHtml) {
                restrictions.add("الصفحة لا تحتوي على ملف وسائط مباشر قابل للتنزيل في ترويسات OpenGraph العامة.")
            }
        }

        val fileName = extractFileName(disposition, mediaTargetUrl, effectiveMime)
        val resolvedTitle = ytMeta?.title
            ?: ogTitle?.takeIf { it.isNotBlank() }
            ?: if (directFileResponse) fileName else "${finalMatch.platform.labelAr} • $finalDomain"

        LinkInspectionReport(
            originalUrl = rawUrl,
            normalizedUrl = sec.normalizedUrl,
            finalUrl = mediaTargetUrl,
            isValidSyntax = true,
            isSecuritySafe = true,
            domain = finalDomain,
            platform = finalMatch.platform,
            contentType = finalMatch.contentType,
            isShortLink = isShort,
            isReachable = reachable,
            httpStatusCode = httpCode,
            isDirectDownloadable = isDirectDownloadable,
            capability = capability,
            redirectChain = redirectChain,
            title = resolvedTitle,
            description = ytMeta?.description ?: ogDesc,
            thumbnailUrl = ytMeta?.thumbnailUrl ?: ogImage,
            mimeType = effectiveMime,
            mediaType = mediaType,
            contentLengthBytes = if (directFileResponse) contentLength else -1L,
            supportsRange = if (directFileResponse) supportsRange else false,
            suggestedFileName = fileName,
            officialPlaybackUrl = ytMeta?.officialPlaybackUrl ?: finalMatch.officialPlaybackUrl,
            youtubeMetadata = ytMeta,
            errors = errors,
            restrictions = restrictions.distinct()
        )
    }

    private fun resolveRedirectTarget(baseUrl: String, location: String?): String? {
        if (location.isNullOrBlank()) return null
        val base = baseUrl.toHttpUrlOrNull() ?: return Formatters.cleanUrl(location)
        return base.resolve(location.trim())?.toString() ?: Formatters.cleanUrl(location)
    }

    private fun looksLikeDirectMediaUrl(url: String): Boolean {
        val clean = url.substringBefore('?').lowercase()
        return clean.endsWith(".mp4") || clean.endsWith(".webm") || clean.endsWith(".mov") ||
            clean.endsWith(".m4v") || clean.endsWith(".mp3") || clean.endsWith(".m4a") ||
            clean.endsWith(".m3u8")
    }

    private fun classifyMedia(mime: String, url: String): MediaType {
        val lowerUrl = url.substringBefore('?').lowercase()
        return when {
            mime.startsWith("video/") || lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".mkv") ||
                lowerUrl.endsWith(".webm") || lowerUrl.endsWith(".mov") || mime.contains("mpegurl") -> MediaType.VIDEO
            mime.startsWith("audio/") || lowerUrl.endsWith(".mp3") || lowerUrl.endsWith(".m4a") ||
                lowerUrl.endsWith(".wav") || lowerUrl.endsWith(".aac") || lowerUrl.endsWith(".ogg") -> MediaType.AUDIO
            mime.startsWith("image/") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg") ||
                lowerUrl.endsWith(".png") || lowerUrl.endsWith(".webp") -> MediaType.IMAGE
            lowerUrl.endsWith(".srt") || lowerUrl.endsWith(".vtt") -> MediaType.SUBTITLE
            else -> MediaType.UNKNOWN
        }
    }

    private fun extractFileName(disposition: String?, url: String, mime: String): String {
        if (!disposition.isNullOrBlank()) {
            val match = Regex("""filename\*?=(?:UTF-8''|")?([^";\r\n"]+)""", RegexOption.IGNORE_CASE)
                .find(disposition)
            val raw = match?.groupValues?.getOrNull(1)?.trim()
            if (!raw.isNullOrBlank()) {
                return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        val pathSegment = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.takeIf { it.isNotBlank() }
        if (!pathSegment.isNullOrBlank() && pathSegment.contains('.')) {
            return pathSegment
        }
        val ext = when {
            mime.contains("mp4") -> "mp4"
            mime.contains("webm") -> "webm"
            mime.contains("mpeg") -> "mp3"
            mime.contains("aac") || mime.contains("mp4a") -> "m4a"
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            else -> "bin"
        }
        return "vidiohatak_${System.currentTimeMillis()}.$ext"
    }

    private fun extractMeta(html: String, property: String): String? {
        if (html.isBlank()) return null
        val p1 = Regex(
            """<meta\s+[^>]*(?:property|name)\s*=\s*["']${Regex.escape(property)}["'][^>]*content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val p2 = Regex(
            """<meta\s+[^>]*content\s*=\s*["']([^"']+)["'][^>]*(?:property|name)\s*=\s*["']${Regex.escape(property)}["']""",
            RegexOption.IGNORE_CASE
        )
        return (p1.find(html) ?: p2.find(html))?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractHtmlTitle(html: String): String? {
        if (html.isBlank()) return null
        return Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim()
    }
}
