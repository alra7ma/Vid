package com.example

import com.sun.net.httpserver.HttpServer
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.DownloadErrorLogEntry
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.domain.MediaAudioOption
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.QualityPreset
import com.vidiohatak.downloader.BatchDownloadPlanner
import com.vidiohatak.downloader.DownloadErrorClassifier
import com.vidiohatak.downloader.DownloadIntegrityVerifier
import com.vidiohatak.downloader.DownloadTransferExecutor
import com.vidiohatak.downloader.HlsPlaylistParser
import com.vidiohatak.downloader.RemoteMediaMetadataProbe
import com.vidiohatak.downloader.RemoteProbeInfo
import com.vidiohatak.downloader.SmartMediaAnalyzer
import com.vidiohatak.downloader.TransferOutcome
import com.vidiohatak.downloader.UltimateQualitySelector
import com.vidiohatak.linkresolver.LinkInspectorEngine
import com.vidiohatak.linkresolver.LinkSecurityValidator
import com.vidiohatak.linkresolver.RealLinkResolver
import com.vidiohatak.linkresolver.SmartLinkImportParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class UltimateDownloadEngineTest {

    private class InMemoryDownloadRepository : DownloadRepository {
        private val tasksFlow = MutableStateFlow<List<DownloadTask>>(emptyList())
        private val logsFlow = MutableStateFlow<List<DownloadErrorLogEntry>>(emptyList())

        override val downloads: Flow<List<DownloadTask>> = tasksFlow.map { list ->
            list.sortedWith(compareByDescending<DownloadTask> { it.priority.weight }.thenBy { it.queueOrder })
        }
        override val errorLogs: Flow<List<DownloadErrorLogEntry>> = logsFlow

        override suspend fun getAllDownloadsOnce(): List<DownloadTask> = tasksFlow.value

        override suspend fun getDownloadById(id: String): DownloadTask? =
            tasksFlow.value.firstOrNull { it.id == id }

        override suspend fun findActiveOrQueuedByUrlAndQuality(url: String, qualityLabel: String): DownloadTask? =
            tasksFlow.value.firstOrNull {
                it.url == url &&
                    it.qualityLabel == qualityLabel &&
                    it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED)
            }

        override suspend fun upsertDownload(task: DownloadTask) {
            tasksFlow.value = tasksFlow.value.filterNot { it.id == task.id } + task
        }

        override suspend fun updateProgress(
            id: String,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            status: DownloadStatus
        ) {
            updateDetailedProgress(id, downloadedBytes, totalBytes, speedBytesPerSec, speedBytesPerSec, null, status)
        }

        override suspend fun updateDetailedProgress(
            id: String,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            averageSpeedBytesPerSec: Long,
            etaSeconds: Long?,
            status: DownloadStatus
        ) {
            tasksFlow.value = tasksFlow.value.map {
                if (it.id == id) {
                    it.copy(
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                        speedBytesPerSec = speedBytesPerSec,
                        averageSpeedBytesPerSec = averageSpeedBytesPerSec,
                        etaSeconds = etaSeconds,
                        status = status
                    )
                } else it
            }
        }

        override suspend fun updatePriority(id: String, priority: DownloadPriority) {
            tasksFlow.value = tasksFlow.value.map { if (it.id == id) it.copy(priority = priority) else it }
        }

        override suspend fun updateQueueOrder(id: String, queueOrder: Int) {
            tasksFlow.value = tasksFlow.value.map { if (it.id == id) it.copy(queueOrder = queueOrder) else it }
        }

        override suspend fun markFailed(id: String, message: String) {
            tasksFlow.value = tasksFlow.value.map {
                if (it.id == id) it.copy(status = DownloadStatus.FAILED, errorMessage = message, speedBytesPerSec = 0L) else it
            }
        }

        override suspend fun markCancelled(id: String) {
            tasksFlow.value = tasksFlow.value.map {
                if (it.id == id) it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L) else it
            }
        }

        override suspend fun markCompleted(id: String, destinationPath: String, totalBytes: Long) {
            markCompletedWithIntegrity(id, destinationPath, totalBytes, null, false)
        }

        override suspend fun markCompletedWithIntegrity(
            id: String,
            destinationPath: String,
            totalBytes: Long,
            checksumSha256: String?,
            verified: Boolean
        ) {
            tasksFlow.value = tasksFlow.value.map {
                if (it.id == id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        destinationPath = destinationPath,
                        downloadedBytes = totalBytes,
                        totalBytes = totalBytes,
                        checksumSha256 = checksumSha256,
                        integrityVerified = verified,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L
                    )
                } else it
            }
        }

        override suspend fun deleteDownload(id: String) {
            tasksFlow.value = tasksFlow.value.filterNot { it.id == id }
        }

        override suspend fun clearHistory() {
            tasksFlow.value = tasksFlow.value.filter {
                it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PAUSED
            }
        }

        override suspend fun addErrorLog(entry: DownloadErrorLogEntry) {
            logsFlow.value = listOf(entry) + logsFlow.value
        }

        override suspend fun clearErrorLogs() {
            logsFlow.value = emptyList()
        }
    }

    private fun buildValidMp4Bytes(sizeBytes: Int = 64 * 1024): ByteArray {
        val bytes = ByteArray(sizeBytes) { ((it * 31) and 0xFF).toByte() }
        // ISO BMFF 'ftypmp42' header so DownloadIntegrityVerifier recognizes genuine MP4 container
        val header = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
        )
        System.arraycopy(header, 0, bytes, 0, header.size)
        return bytes
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun hlsPlaylistParser_parsesMultiQualityVariantsAndAudioGroups_andBlocksDrm() {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_aac",NAME="Arabic",LANGUAGE="ar",DEFAULT=YES,URI="audio_ar.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud_aac",NAME="English",LANGUAGE="en",DEFAULT=NO,URI="audio_en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,FRAME-RATE=30.0,CODECS="avc1.4d401e,mp4a.40.2",AUDIO="aud_aac"
            stream_360p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5500000,RESOLUTION=1920x1080,FRAME-RATE=60.0,CODECS="avc1.64002a",AUDIO="aud_aac"
            stream_1080p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=250000,RESOLUTION=256x144,FRAME-RATE=24.0,CODECS="avc1.4d400c,mp4a.40.2"
            stream_144p.m3u8
        """.trimIndent()

        val parsed = HlsPlaylistParser.parse(masterPlaylist, "https://cdn.example.com/live/master.m3u8")
        assertTrue(parsed.isMasterPlaylist)
        assertFalse(parsed.isDrmProtected)
        assertEquals(2, parsed.audioOptions.size)
        assertEquals(3, parsed.qualityOptions.size)

        // Sorted descending by height
        val top = parsed.qualityOptions[0]
        assertEquals("1080p", top.label)
        assertEquals(1920, top.width)
        assertEquals(1080, top.height)
        assertEquals(60f, top.fps)
        assertEquals("https://cdn.example.com/live/stream_1080p.m3u8", top.videoUrl)
        assertEquals("https://cdn.example.com/live/audio_ar.m3u8", top.audioUrl)
        assertTrue(top.requiresMuxing)

        val drmPlaylist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://license.example.com/key"
            #EXTINF:6.0,
            seg1.ts
        """.trimIndent()
        val drmParsed = HlsPlaylistParser.parse(drmPlaylist, "https://cdn.example.com/drm/stream.m3u8")
        assertTrue(drmParsed.isDrmProtected)
        assertNotNull(drmParsed.drmReason)
    }

    @Test
    fun qualitySelector_appliesAllSevenPresetsAccurately() {
        val options = listOf(
            MediaQualityOption(id = "q2160", label = "2160p", width = 3840, height = 2160, fps = 60f, expectedSizeBytes = 500_000_000, formatExt = "mp4", mimeType = "video/mp4", videoUrl = "https://ex/2160", hasVideo = true, hasAudio = false, bitrateBps = 18_000_000),
            MediaQualityOption(id = "q1080", label = "1080p", width = 1920, height = 1080, fps = 60f, expectedSizeBytes = 150_000_000, formatExt = "mp4", mimeType = "video/mp4", videoUrl = "https://ex/1080", hasVideo = true, hasAudio = true, bitrateBps = 6_000_000),
            MediaQualityOption(id = "q720", label = "720p", width = 1280, height = 720, fps = 30f, expectedSizeBytes = 75_000_000, formatExt = "mp4", mimeType = "video/mp4", videoUrl = "https://ex/720", hasVideo = true, hasAudio = true, bitrateBps = 3_000_000),
            MediaQualityOption(id = "q480", label = "480p", width = 854, height = 480, fps = 30f, expectedSizeBytes = 35_000_000, formatExt = "mp4", mimeType = "video/mp4", videoUrl = "https://ex/480", hasVideo = true, hasAudio = true, bitrateBps = 1_500_000),
            MediaQualityOption(id = "q144", label = "144p", width = 256, height = 144, fps = 24f, expectedSizeBytes = 8_000_000, formatExt = "mp4", mimeType = "video/mp4", videoUrl = "https://ex/144", hasVideo = true, hasAudio = true, bitrateBps = 300_000)
        )

        assertEquals("q2160", UltimateQualitySelector.selectQuality(options, QualityPreset.HIGHEST)?.id)
        assertEquals("q144", UltimateQualitySelector.selectQuality(options, QualityPreset.SMALLEST)?.id)
        assertEquals("q720", UltimateQualitySelector.selectQuality(options, QualityPreset.BALANCED)?.id)
        assertEquals("q1080", UltimateQualitySelector.selectQuality(options, QualityPreset.MOBILE_OPTIMIZED)?.id)
        assertEquals("q480", UltimateQualitySelector.selectQuality(options, QualityPreset.DATA_SAVER)?.id)
        assertEquals("q1080", UltimateQualitySelector.selectQuality(options, QualityPreset.BEST_AV)?.id)
        assertEquals("q720", UltimateQualitySelector.selectQuality(options, QualityPreset.MANUAL, manualOptionId = "q720")?.id)

        val muxed = UltimateQualitySelector.attachAudioOption(
            options.first(),
            MediaAudioOption(id = "a1", label = "العربية AAC", url = "https://ex/audio.m4a")
        )
        assertTrue(muxed.requiresMuxing)
        assertTrue(muxed.hasAudio)
        assertEquals("https://ex/audio.m4a", muxed.audioUrl)
    }

    @Test
    fun smartMediaAnalyzer_neverFabricatesUnavailableFields_andParsesRealHls() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val mp4Payload = buildValidMp4Bytes(24 * 1024)

        server.createContext("/video/clip.mp4") { ex ->
            ex.responseHeaders.add("Content-Type", "video/mp4")
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            ex.responseHeaders.add("Content-Length", mp4Payload.size.toString())
            if (ex.requestMethod.equals("HEAD", ignoreCase = true)) {
                ex.sendResponseHeaders(200, -1)
            } else {
                ex.sendResponseHeaders(200, mp4Payload.size.toLong())
                ex.responseBody.use { it.write(mp4Payload) }
            }
            ex.close()
        }
        server.createContext("/hls/master.m3u8") { ex ->
            val hls = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,FRAME-RATE=60
                v1080.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,FRAME-RATE=30
                v720.m3u8
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            ex.responseHeaders.add("Content-Length", hls.size.toString())
            if (ex.requestMethod.equals("HEAD", ignoreCase = true)) {
                ex.sendResponseHeaders(200, -1)
            } else {
                ex.sendResponseHeaders(200, hls.size.toLong())
                ex.responseBody.use { it.write(hls) }
            }
            ex.close()
        }
        server.start()

        try {
            val repo = InMemoryDownloadRepository()
            val loopbackValidator = LinkSecurityValidator(allowLoopbackForTesting = true)
            val customInspector = LinkInspectorEngine(OkHttpClient(), loopbackValidator)
            val resolver = RealLinkResolver(OkHttpClient(), customInspector)

            // 1. Direct MP4 with unknown metadata probe (must stay null, NEVER fabricated!)
            val nullProbeAnalyzer = SmartMediaAnalyzer(
                okHttpClient = OkHttpClient(),
                linkResolver = resolver,
                downloadRepository = repo,
                metadataProbe = object : RemoteMediaMetadataProbe {
                    override suspend fun probe(url: String): RemoteProbeInfo? = null
                },
                securityValidator = loopbackValidator
            )
            val directNoProbe = nullProbeAnalyzer.analyze("http://127.0.0.1:$port/video/clip.mp4")
            assertTrue(directNoProbe.isDownloadable)
            assertTrue(directNoProbe.supportsRange)
            assertEquals(mp4Payload.size.toLong(), directNoProbe.expectedSizeBytes)
            assertNull(directNoProbe.width)
            assertNull(directNoProbe.height)
            assertNull(directNoProbe.fps)
            assertNull(directNoProbe.durationMs)
            assertNull(directNoProbe.authorName)

            // 2. Direct MP4 with real probe results
            val realProbeAnalyzer = SmartMediaAnalyzer(
                okHttpClient = OkHttpClient(),
                linkResolver = resolver,
                downloadRepository = repo,
                metadataProbe = object : RemoteMediaMetadataProbe {
                    override suspend fun probe(url: String) = RemoteProbeInfo(
                        width = 1920,
                        height = 1080,
                        durationMs = 45_000L,
                        fps = 30f,
                        author = "استوديو فيديوهاتك"
                    )
                },
                securityValidator = loopbackValidator
            )
            val directProbed = realProbeAnalyzer.analyze("http://127.0.0.1:$port/video/clip.mp4")
            assertEquals("1080p", directProbed.resolutionLabel)
            assertEquals(1920, directProbed.width)
            assertEquals(1080, directProbed.height)
            assertEquals(30f, directProbed.fps)
            assertEquals(45_000L, directProbed.durationMs)
            assertEquals("استوديو فيديوهاتك", directProbed.authorName)

            // 3. Real HLS multi-quality parsing
            val hlsResult = nullProbeAnalyzer.analyze("http://127.0.0.1:$port/hls/master.m3u8")
            assertTrue(hlsResult.isDownloadable)
            assertTrue(hlsResult.isHlsStream)
            assertEquals(2, hlsResult.qualityOptions.size)
            assertEquals("1080p", hlsResult.qualityOptions[0].label)
            assertEquals("720p", hlsResult.qualityOptions[1].label)

            // 4. Restricted social platform link stays non-downloadable with zero fabricated qualities
            val ytResult = nullProbeAnalyzer.analyze("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            assertFalse(ytResult.isDownloadable)
            assertEquals(LinkPlatform.YOUTUBE, ytResult.platform)
            assertTrue(ytResult.qualityOptions.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun downloadTransferExecutor_supportsPauseResumeRange206_andIntegrityVerification() = runTest {
        val fullPayload = buildValidMp4Bytes(128 * 1024)
        val expectedSha256 = sha256Hex(fullPayload)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val rangeHeadersSeen = mutableListOf<String?>()

        server.createContext("/movie.mp4") { ex ->
            val rangeHeader = ex.requestHeaders.getFirst("Range")
            rangeHeadersSeen.add(rangeHeader)
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val start = rangeHeader.removePrefix("bytes=").substringBefore('-').toIntOrNull() ?: 0
                val slice = fullPayload.copyOfRange(start, fullPayload.size)
                ex.responseHeaders.add("Content-Type", "video/mp4")
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.responseHeaders.add("Content-Range", "bytes $start-${fullPayload.size - 1}/${fullPayload.size}")
                ex.responseHeaders.add("Content-Length", slice.size.toString())
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.use { it.write(slice) }
            } else {
                ex.responseHeaders.add("Content-Type", "video/mp4")
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.responseHeaders.add("Content-Length", fullPayload.size.toString())
                ex.sendResponseHeaders(200, fullPayload.size.toLong())
                // Stream slowly enough if needed; caller controls pause cleanly via chunk count or pre-seed
                ex.responseBody.use { out ->
                    var offset = 0
                    val step = 16 * 1024
                    while (offset < fullPayload.size) {
                        val len = minOf(step, fullPayload.size - offset)
                        out.write(fullPayload, offset, len)
                        out.flush()
                        offset += len
                        Thread.sleep(10)
                    }
                }
            }
            ex.close()
        }
        server.start()

        val rootDir = Files.createTempDirectory("vh_dl_test_resume").toFile()
        try {
            val tempDir = File(rootDir, "temp").apply { mkdirs() }
            val destFile = File(rootDir, "downloads/movie.mp4")
            val partFile = File(tempDir, "task_resume.vhpart")
            val repo = InMemoryDownloadRepository()

            val task = DownloadTask(
                id = "task_resume",
                url = "http://127.0.0.1:$port/movie.mp4",
                title = "اختبار الاستئناف",
                fileName = "movie.mp4",
                mimeType = "video/mp4",
                mediaType = MediaType.VIDEO,
                status = DownloadStatus.QUEUED,
                totalBytes = fullPayload.size.toLong(),
                downloadedBytes = 0L,
                destinationPath = destFile.absolutePath,
                supportsRange = true,
                formatExt = "mp4",
                tempFilePath = partFile.absolutePath
            )
            repo.upsertDownload(task)

            val executor = DownloadTransferExecutor(
                okHttpClient = OkHttpClient(),
                downloadRepository = repo,
                availableFreeBytesProvider = { 2L * 1024L * 1024L * 1024L }
            )

            // Pause after 2 reads on first run
            val stopTrigger = AtomicInteger(0)
            val pausedOutcome = executor.execute(
                taskId = task.id,
                tempDir = tempDir,
                schedulerConfig = DownloadSchedulerConfig(),
                isStoppedCheck = { stopTrigger.incrementAndGet() >= 3 }
            )
            assertEquals(TransferOutcome.Paused, pausedOutcome)
            assertTrue("Temp .vhpart file must survive pause", partFile.exists() && partFile.length() > 0L)
            assertFalse("Final destination file must not exist until completed", destFile.exists())

            // Resume now: server must receive Range header and answer 206 Partial Content
            val completedOutcome = executor.execute(
                taskId = task.id,
                tempDir = tempDir,
                schedulerConfig = DownloadSchedulerConfig(),
                isStoppedCheck = { false }
            )
            assertTrue("Expected Completed outcome, got $completedOutcome", completedOutcome is TransferOutcome.Completed)
            assertTrue("Second request must send Range header", rangeHeadersSeen.any { it != null && it.startsWith("bytes=") })
            assertFalse("Temp .vhpart file must be removed after promotion", partFile.exists())
            assertTrue("Final file must exist", destFile.exists())
            assertArrayEquals(fullPayload, destFile.readBytes())
            val savedTask = repo.getDownloadById(task.id)!!
            assertEquals(DownloadStatus.COMPLETED, savedTask.status)
            assertTrue(savedTask.integrityVerified)
            assertEquals(expectedSha256, savedTask.checksumSha256)
        } finally {
            server.stop(0)
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun downloadTransferExecutor_restartsCleanlyWhenServerIgnoresRange_andSupportsMuxingAndCancellation() = runTest {
        val fullPayload = buildValidMp4Bytes(48 * 1024)
        val audioPayload = ByteArray(16 * 1024) { 0x55 }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/no_range.mp4") { ex ->
            // Intentionally ignore Range header and always answer 200
            ex.responseHeaders.add("Content-Type", "video/mp4")
            ex.responseHeaders.add("Content-Length", fullPayload.size.toString())
            ex.sendResponseHeaders(200, fullPayload.size.toLong())
            ex.responseBody.use { it.write(fullPayload) }
            ex.close()
        }
        server.createContext("/audio.m4a") { ex ->
            ex.responseHeaders.add("Content-Type", "audio/mp4")
            ex.responseHeaders.add("Content-Length", audioPayload.size.toString())
            ex.sendResponseHeaders(200, audioPayload.size.toLong())
            ex.responseBody.use { it.write(audioPayload) }
            ex.close()
        }
        server.start()

        val rootDir = Files.createTempDirectory("vh_dl_test_mux").toFile()
        try {
            val tempDir = File(rootDir, "temp").apply { mkdirs() }
            val repo = InMemoryDownloadRepository()

            // Test 1: Pre-existing partial file when server returns 200 instead of 206 -> restarts cleanly + updates supportsRange=false
            val part1 = File(tempDir, "t_norange.vhpart").apply { writeBytes(ByteArray(1000) { 0x7F }) }
            val dest1 = File(rootDir, "out/no_range.mp4")
            repo.upsertDownload(
                DownloadTask(
                    id = "t_norange",
                    url = "http://127.0.0.1:$port/no_range.mp4",
                    title = "بدون استئناف",
                    fileName = "no_range.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.PAUSED,
                    totalBytes = fullPayload.size.toLong(),
                    downloadedBytes = 1000L,
                    destinationPath = dest1.absolutePath,
                    supportsRange = true,
                    formatExt = "mp4",
                    tempFilePath = part1.absolutePath
                )
            )
            val executor = DownloadTransferExecutor(
                okHttpClient = OkHttpClient(),
                downloadRepository = repo,
                availableFreeBytesProvider = { 1024L * 1024L * 1024L },
                muxer = { videoFile, audioFile, outputFile ->
                    outputFile.writeBytes(videoFile.readBytes())
                    assertTrue(audioFile.readBytes().isNotEmpty())
                    AppResult.Success(outputFile)
                }
            )
            val outcome1 = executor.execute("t_norange", tempDir, DownloadSchedulerConfig()) { false }
            assertTrue(outcome1 is TransferOutcome.Completed)
            assertArrayEquals(fullPayload, dest1.readBytes())
            assertFalse(repo.getDownloadById("t_norange")!!.supportsRange)

            // Test 2: Video + Separate Audio Muxing pipeline
            val destMux = File(rootDir, "out/muxed.mp4")
            val partMux = File(tempDir, "t_mux.vhpart")
            repo.upsertDownload(
                DownloadTask(
                    id = "t_mux",
                    url = "http://127.0.0.1:$port/no_range.mp4",
                    title = "فيديو مع صوت منفصل",
                    fileName = "muxed.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.QUEUED,
                    totalBytes = fullPayload.size.toLong(),
                    destinationPath = destMux.absolutePath,
                    supportsRange = false,
                    formatExt = "mp4",
                    tempFilePath = partMux.absolutePath,
                    audioTrackUrl = "http://127.0.0.1:$port/audio.m4a",
                    requiresMuxing = true
                )
            )
            val outcomeMux = executor.execute("t_mux", tempDir, DownloadSchedulerConfig()) { false }
            assertTrue(outcomeMux is TransferOutcome.Completed)
            assertTrue(destMux.exists())
            assertFalse(File(tempDir, "t_mux_audio.vhpart").exists())

            // Test 3: Cancellation immediately removes temp file
            val partCancel = File(tempDir, "t_cancel.vhpart").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            repo.upsertDownload(
                DownloadTask(
                    id = "t_cancel",
                    url = "http://127.0.0.1:$port/no_range.mp4",
                    title = "ملغى",
                    fileName = "cancel.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.CANCELLED,
                    destinationPath = File(rootDir, "out/cancel.mp4").absolutePath,
                    tempFilePath = partCancel.absolutePath
                )
            )
            val outcomeCancel = executor.execute("t_cancel", tempDir, DownloadSchedulerConfig()) { false }
            assertEquals(TransferOutcome.Cancelled, outcomeCancel)
        } finally {
            server.stop(0)
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun downloadTransferExecutor_handlesExpiredLinksTransientRetriesHtmlRejectionAndLowDiskSpace() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/expired.mp4") { ex ->
            ex.sendResponseHeaders(410, -1)
            ex.close()
        }
        server.createContext("/busy.mp4") { ex ->
            ex.sendResponseHeaders(503, -1)
            ex.close()
        }
        server.createContext("/fake_html.mp4") { ex ->
            val html = "<!DOCTYPE html><html><body>Error 403</body></html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "video/mp4")
            ex.responseHeaders.add("Content-Length", html.size.toString())
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
            ex.close()
        }
        server.start()

        val rootDir = Files.createTempDirectory("vh_dl_test_err").toFile()
        try {
            val tempDir = File(rootDir, "temp").apply { mkdirs() }
            val repo = InMemoryDownloadRepository()

            // Verify exponential backoff formula
            assertEquals(5L, DownloadErrorClassifier.computeRetryDelaySeconds(1))
            assertEquals(15L, DownloadErrorClassifier.computeRetryDelaySeconds(2))
            assertEquals(45L, DownloadErrorClassifier.computeRetryDelaySeconds(3))

            val executor = DownloadTransferExecutor(
                okHttpClient = OkHttpClient(),
                downloadRepository = repo,
                availableFreeBytesProvider = { 1024L * 1024L * 1024L }
            )

            // 1. Expired 410 link -> permanent failure + log
            repo.upsertDownload(
                DownloadTask(
                    id = "t_expired",
                    url = "http://127.0.0.1:$port/expired.mp4",
                    title = "منتهي الصلاحية",
                    fileName = "expired.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.QUEUED,
                    destinationPath = File(rootDir, "out/expired.mp4").absolutePath
                )
            )
            val expiredRes = executor.execute("t_expired", tempDir, DownloadSchedulerConfig()) { false }
            assertTrue(expiredRes is TransferOutcome.Failed && expiredRes.isPermanent && expiredRes.httpCode == 410)
            assertEquals(DownloadStatus.FAILED, repo.getDownloadById("t_expired")?.status)

            // 2. Transient 503 -> RetryScheduled with 5s delay
            repo.upsertDownload(
                DownloadTask(
                    id = "t_busy",
                    url = "http://127.0.0.1:$port/busy.mp4",
                    title = "خادم مشغول",
                    fileName = "busy.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.QUEUED,
                    destinationPath = File(rootDir, "out/busy.mp4").absolutePath
                )
            )
            val retryRes = executor.execute("t_busy", tempDir, DownloadSchedulerConfig(maxRetryCount = 3)) { false }
            assertTrue(retryRes is TransferOutcome.RetryScheduled && retryRes.delaySeconds == 5L && retryRes.nextAttempt == 1)
            assertEquals(DownloadStatus.QUEUED, repo.getDownloadById("t_busy")?.status)

            // 3. Disguised HTML error page rejected by integrity verifier
            repo.upsertDownload(
                DownloadTask(
                    id = "t_html",
                    url = "http://127.0.0.1:$port/fake_html.mp4",
                    title = "ملف مزيف",
                    fileName = "fake_html.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.QUEUED,
                    formatExt = "mp4",
                    destinationPath = File(rootDir, "out/fake_html.mp4").absolutePath
                )
            )
            val htmlRes = executor.execute("t_html", tempDir, DownloadSchedulerConfig(maxRetryCount = 0)) { false }
            assertTrue(htmlRes is TransferOutcome.Failed)
            assertFalse(File(rootDir, "out/fake_html.mp4").exists())

            // 4. Low disk space fails safely before transfer
            val lowDiskExecutor = DownloadTransferExecutor(
                okHttpClient = OkHttpClient(),
                downloadRepository = repo,
                availableFreeBytesProvider = { 5L * 1024L * 1024L } // Only 5 MB free
            )
            repo.upsertDownload(
                DownloadTask(
                    id = "t_lowdisk",
                    url = "http://127.0.0.1:$port/busy.mp4",
                    title = "مساحة غير كافية",
                    fileName = "low.mp4",
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO,
                    status = DownloadStatus.QUEUED,
                    totalBytes = 100L * 1024L * 1024L,
                    destinationPath = File(rootDir, "out/low.mp4").absolutePath
                )
            )
            val lowDiskRes = lowDiskExecutor.execute("t_lowdisk", tempDir, DownloadSchedulerConfig(minFreeStorageMb = 150)) { false }
            assertTrue(lowDiskRes is TransferOutcome.Failed && lowDiskRes.isPermanent)

            // Integrity verifier direct test
            val badFile = File(tempDir, "zero.mp4").apply { writeBytes(byteArrayOf()) }
            assertFalse(DownloadIntegrityVerifier.verify(badFile, 100L, "mp4", "video/mp4").isValid)
        } finally {
            server.stop(0)
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun batchDownloadPlanner_extractsDeduplicatesAndAnalyzesMixedLinks() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val mp4Payload = buildValidMp4Bytes(8192)
        server.createContext("/batch1.mp4") { ex ->
            ex.responseHeaders.add("Content-Type", "video/mp4")
            ex.responseHeaders.add("Content-Length", mp4Payload.size.toString())
            if (ex.requestMethod.equals("HEAD", ignoreCase = true)) ex.sendResponseHeaders(200, -1)
            else {
                ex.sendResponseHeaders(200, mp4Payload.size.toLong())
                ex.responseBody.use { it.write(mp4Payload) }
            }
            ex.close()
        }
        server.start()

        try {
            val repo = InMemoryDownloadRepository()
            val loopbackValidator = LinkSecurityValidator(allowLoopbackForTesting = true)
            val importParser = SmartLinkImportParser(loopbackValidator)
            val resolver = RealLinkResolver(OkHttpClient(), LinkInspectorEngine(OkHttpClient(), loopbackValidator))
            val analyzer = SmartMediaAnalyzer(
                okHttpClient = OkHttpClient(),
                linkResolver = resolver,
                downloadRepository = repo,
                metadataProbe = object : RemoteMediaMetadataProbe {
                    override suspend fun probe(url: String) = RemoteProbeInfo(1280, 720, 10_000L, 30f, "Batch")
                },
                securityValidator = loopbackValidator
            )
            val planner = BatchDownloadPlanner(importParser, analyzer)

            val rawBatch = """
                http://127.0.0.1:$port/batch1.mp4
                http://127.0.0.1:$port/batch1.mp4?utm_source=dup
                https://www.youtube.com/watch?v=dQw4w9WgXcQ
            """.trimIndent()

            val extracted = planner.extractEntries(rawBatch, LinkSource.TXT_IMPORT, "batch.txt")
            // Duplicate canonical URL removed -> 2 unique entries
            assertEquals(2, extracted.size)

            val analyzed = planner.analyzeBatch(extracted, QualityPreset.HIGHEST)
            val directEntry = analyzed.first { it.platform == LinkPlatform.DIRECT_MEDIA }
            val ytEntry = analyzed.first { it.platform == LinkPlatform.YOUTUBE }
            assertTrue(directEntry.canDownload)
            assertEquals("720p", directEntry.selectedQuality?.label)
            assertFalse(ytEntry.canDownload)
            assertNotNull(Formatters.formatEtaArabic(125L))
        } finally {
            server.stop(0)
        }
    }
}
