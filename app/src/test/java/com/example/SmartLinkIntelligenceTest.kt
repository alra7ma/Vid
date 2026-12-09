package com.example

import com.sun.net.httpserver.HttpServer
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.LinkContentType
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.domain.YouTubeMetadata
import com.vidiohatak.domain.YouTubeWatchState
import com.vidiohatak.linkresolver.LinkInspectorEngine
import com.vidiohatak.linkresolver.LinkSecurityValidator
import com.vidiohatak.linkresolver.PlatformAdapter
import com.vidiohatak.linkresolver.PlatformAdapterRegistry
import com.vidiohatak.linkresolver.PlatformCapabilityRegistry
import com.vidiohatak.linkresolver.PlatformMatch
import com.vidiohatak.linkresolver.SmartLinkImportParser
import com.vidiohatak.linkresolver.youtube.GoogleTakeoutParser
import com.vidiohatak.linkresolver.youtube.YouTubeIntelligenceEngine
import com.vidiohatak.platform.ShareIntentParser
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class SmartLinkIntelligenceTest {

    private val registry = PlatformAdapterRegistry()
    private val validator = LinkSecurityValidator()

    @Test
    fun youtubeAdapter_recognizesAllSubTypesAndMultiParams() {
        val watch = registry.resolve("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL12345&t=42s&si=abc")
        assertEquals(LinkPlatform.YOUTUBE, watch.platform)
        assertEquals(LinkContentType.VIDEO, watch.contentType)
        assertEquals("dQw4w9WgXcQ", watch.extractedId)
        assertFalse(watch.isShortLink)

        val shortUrl = registry.resolve("https://youtu.be/dQw4w9WgXcQ?si=xyz")
        assertEquals(LinkPlatform.YOUTUBE, shortUrl.platform)
        assertEquals(LinkContentType.SHORT_LINK, shortUrl.contentType)
        assertTrue(shortUrl.isShortLink)

        val shorts = registry.resolve("https://youtube.com/shorts/abc12345678?feature=share")
        assertEquals(LinkPlatform.YOUTUBE, shorts.platform)
        assertEquals(LinkContentType.SHORT_VIDEO, shorts.contentType)

        val live = registry.resolve("https://www.youtube.com/live/live98765")
        assertEquals(LinkPlatform.YOUTUBE, live.platform)
        assertEquals(LinkContentType.LIVE_STREAM, live.contentType)

        val playlist = registry.resolve("https://www.youtube.com/playlist?list=PL99999")
        assertEquals(LinkPlatform.YOUTUBE, playlist.platform)
        assertEquals(LinkContentType.PLAYLIST, playlist.contentType)

        val channel = registry.resolve("https://www.youtube.com/@GoogleDevelopers")
        assertEquals(LinkPlatform.YOUTUBE, channel.platform)
        assertEquals(LinkContentType.CHANNEL_OR_PROFILE, channel.contentType)
    }

    @Test
    fun socialAdapters_recognizeFacebookInstagramTikTokAndX() {
        val fbReel = registry.resolve("https://www.facebook.com/reel/123456789?mibextid=abc")
        assertEquals(LinkPlatform.FACEBOOK, fbReel.platform)
        assertEquals(LinkContentType.REEL, fbReel.contentType)

        val fbShort = registry.resolve("https://fb.watch/abcXYZ/")
        assertEquals(LinkPlatform.FACEBOOK, fbShort.platform)
        assertTrue(fbShort.isShortLink)

        val igReel = registry.resolve("https://www.instagram.com/reel/CxYz123/?igsh=123")
        assertEquals(LinkPlatform.INSTAGRAM, igReel.platform)
        assertEquals(LinkContentType.REEL, igReel.contentType)

        val igShort = registry.resolve("https://instagr.am/p/CxYz123/")
        assertEquals(LinkPlatform.INSTAGRAM, igShort.platform)
        assertTrue(igShort.isShortLink)

        val ttShort = registry.resolve("https://vt.tiktok.com/ZS812345/")
        assertEquals(LinkPlatform.TIKTOK, ttShort.platform)
        assertTrue(ttShort.isShortLink)

        val ttVideo = registry.resolve("https://www.tiktok.com/@creator/video/7123456789012345678")
        assertEquals(LinkPlatform.TIKTOK, ttVideo.platform)
        assertEquals(LinkContentType.SHORT_VIDEO, ttVideo.contentType)

        val xStatus = registry.resolve("https://x.com/AndroidDev/status/1800000000000?s=20")
        assertEquals(LinkPlatform.X_TWITTER, xStatus.platform)
        assertEquals(LinkContentType.POST_WITH_MEDIA, xStatus.contentType)

        val xShort = registry.resolve("https://t.co/abcdEFGH")
        assertEquals(LinkPlatform.X_TWITTER, xShort.platform)
        assertTrue(xShort.isShortLink)
    }

    @Test
    fun adapterRegistry_supportsAddingCustomFuturePlatform() {
        val customRegistry = PlatformAdapterRegistry()
        customRegistry.registerAdapter(object : PlatformAdapter {
            override val platform = LinkPlatform.WEB_GENERIC
            override fun matches(url: HttpUrl) = url.host.equals("vimeo.com", ignoreCase = true)
            override fun analyze(url: HttpUrl) = PlatformMatch(
                platform = LinkPlatform.WEB_GENERIC,
                contentType = LinkContentType.VIDEO,
                isShortLink = false,
                extractedId = url.pathSegments.lastOrNull(),
                canonicalUrl = url.toString(),
                officialPlaybackUrl = url.toString(),
                adapterName = "CustomVimeoAdapter"
            )
        })
        val res = customRegistry.resolve("https://vimeo.com/76979871")
        assertEquals("CustomVimeoAdapter", res.adapterName)
        assertEquals(LinkContentType.VIDEO, res.contentType)
    }

    @Test
    fun capabilityRegistry_neverTreatsSocialRecognitionAsDownloadPermission() {
        val nonDirectPlatforms = listOf(
            LinkPlatform.YOUTUBE,
            LinkPlatform.FACEBOOK,
            LinkPlatform.INSTAGRAM,
            LinkPlatform.TIKTOK,
            LinkPlatform.X_TWITTER
        )
        nonDirectPlatforms.forEach { platform ->
            val cap = PlatformCapabilityRegistry.getCapability(platform)
            assertTrue(cap.canRecognizeLink)
            assertTrue(cap.canPlayOfficially)
            assertFalse("Platform $platform must not default to direct download", cap.canDirectDownload)
        }
        assertTrue(PlatformCapabilityRegistry.getCapability(LinkPlatform.DIRECT_MEDIA).canDirectDownload)
    }

    @Test
    fun securityValidator_blocksUnsafeSchemesPrivateIpsAndEmbeddedCredentials() {
        val unsafeUrls = listOf(
            "javascript:alert(1)",
            "file:///etc/passwd",
            "data:text/html,<script>alert(1)</script>",
            "https://user:secret@example.com/video.mp4",
            "http://localhost:8080/video.mp4",
            "http://127.0.0.1/stream.mp4",
            "http://192.168.1.50/private.mp4",
            "http://10.0.0.5/internal.mp4",
            "http://169.254.169.254/latest/meta-data/"
        )
        unsafeUrls.forEach { url ->
            val res = validator.validate(url)
            assertFalse("Expected $url to be rejected", res.isSafe)
        }

        val safe = validator.validate("https://cdn.example.com/media/clip.mp4?utm_source=test&hd=1")
        assertTrue(safe.isValidSyntax)
        assertTrue(safe.isSafe)
        assertEquals("cdn.example.com", safe.domain)

        val canonical = validator.canonicalizeUrl("https://cdn.example.com/media/clip.mp4?utm_source=test&fbclid=xyz&hd=1#top")
        assertEquals("https://cdn.example.com/media/clip.mp4?hd=1", canonical)
    }

    @Test
    fun clipboardAndShareExtraction_extractsMultipleCleanDeduplicatedUrls() {
        val raw = """
            شاهد الفيديو الأول (https://youtu.be/abc12345678)،
            وهذا رابط آخر: https://cdn.example.com/clip.mp4?quality=1080!
            وتكرار للأول: https://youtu.be/abc12345678.
        """.trimIndent()

        val urls = ShareIntentParser.extractUrlsFromRawText(raw)
        assertEquals(
            listOf(
                "https://youtu.be/abc12345678",
                "https://cdn.example.com/clip.mp4?quality=1080"
            ),
            urls
        )
        assertEquals(3665L, Formatters.parseIso8601DurationSeconds("PT1H1M5S"))
    }

    @Test
    fun googleTakeoutAndInboxImportParser_parsesJsonCsvTxtAndExports() {
        val takeoutJson = """
            [
              {"title": "Watched Kotlin Conf Keynote", "titleUrl": "https://www.youtube.com/watch?v=k1234567890", "time": "2026-01-10T12:00:00Z"},
              {"title": "Duplicate", "titleUrl": "https://www.youtube.com/watch?v=k1234567890&utm_source=share"},
              {"title": "Unsafe", "titleUrl": "file:///sdcard/secret.mp4"}
            ]
        """.trimIndent()

        val takeoutParser = GoogleTakeoutParser()
        val parsedTakeout = takeoutParser.parse(takeoutJson, "watch-history.json")
        assertEquals(2, parsedTakeout.size)
        assertEquals("Kotlin Conf Keynote", parsedTakeout.first().title)

        val csv = """
            Video Id,Time Added
            dQw4w9WgXcQ,2026-01-01
        """.trimIndent()
        val csvItems = takeoutParser.parse(csv, "Favorites.csv")
        assertEquals(1, csvItems.size)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", csvItems.first().url)

        val importParser = SmartLinkImportParser()
        val inboxItems = importParser.parseTextOrJson(takeoutJson, LinkSource.JSON_IMPORT, "watch-history.json")
        // Unsafe file:/// rejected, duplicate canonical URL collapsed to 1
        assertEquals(1, inboxItems.size)
        assertEquals(LinkPlatform.YOUTUBE, inboxItems.first().platform)

        val exportedTxt = importParser.exportAsTxt(inboxItems)
        assertTrue(exportedTxt.contains("https://www.youtube.com/watch?v=k1234567890"))
        val exportedJson = importParser.exportAsJson(inboxItems)
        assertTrue(exportedJson.contains("YOUTUBE"))
    }

    @Test
    fun youtubeEngine_extractsMicrodataDurationAndLiveState() {
        val engine = YouTubeIntelligenceEngine(OkHttpClient())
        val base = YouTubeMetadata(
            videoId = "liveXYZ",
            sourceUrl = "https://www.youtube.com/watch?v=liveXYZ",
            officialPlaybackUrl = "https://www.youtube.com/watch?v=liveXYZ"
        )
        val html = """
            <html><head>
            <meta property="og:title" content="بث مباشر تقني">
            <meta property="og:description" content="شرح مباشر لتطوير أندرويد">
            <meta itemprop="duration" content="PT15M30S">
            <meta itemprop="publishDate" content="2026-05-01">
            <meta itemprop="isLiveBroadcast" content="true">
            <link itemprop="name" content="قناة المطورين">
            </head></html>
        """.trimIndent()

        val merged = engine.mergeHtmlMetadata(base, html)
        assertEquals("بث مباشر تقني", merged.title)
        assertEquals("قناة المطورين", merged.channelName)
        assertEquals(930L, merged.durationSeconds)
        assertEquals("2026-05-01", merged.publishDate)
        assertEquals(YouTubeWatchState.LIVE, merged.watchState)
    }

    @Test
    fun linkInspectorEngine_followsRedirectsAndDetectsDirectMedia() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/short") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/media/demo.mp4")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/media/demo.mp4") { exchange ->
            val bytes = ByteArray(1024) { 1 }
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            exchange.responseHeaders.add("Content-Length", bytes.size.toString())
            if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                exchange.sendResponseHeaders(200, -1)
            } else {
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            exchange.close()
        }
        server.createContext("/evil-redirect") { exchange ->
            exchange.responseHeaders.add("Location", "http://192.168.1.99/admin")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()

        try {
            val testInspector = LinkInspectorEngine(
                okHttpClient = OkHttpClient(),
                securityValidator = LinkSecurityValidator(allowLoopbackForTesting = true)
            )
            val report = testInspector.inspect("http://127.0.0.1:$port/short")
            assertTrue(report.isValidSyntax)
            assertTrue(report.isSecuritySafe)
            assertTrue(report.isReachable)
            assertTrue(report.isDirectDownloadable)
            assertEquals(2, report.redirectChain.size)
            assertEquals("video/mp4", report.mimeType)
            assertEquals(LinkPlatform.DIRECT_MEDIA, report.platform)

            // Now test strict production validator blocks redirect to private IP
            val strictInspector = LinkInspectorEngine(
                okHttpClient = OkHttpClient(),
                securityValidator = LinkSecurityValidator(allowLoopbackForTesting = false)
            )
            val blocked = strictInspector.inspect("http://127.0.0.1:$port/evil-redirect")
            assertFalse(blocked.isSecuritySafe)
            assertNotNull(blocked.securityNote)
        } finally {
            server.stop(0)
        }
    }
}
