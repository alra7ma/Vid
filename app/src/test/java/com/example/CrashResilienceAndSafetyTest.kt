package com.example

import android.net.Uri
import com.vidiohatak.automation.AutomationDependencies
import com.vidiohatak.core.AppResult
import com.vidiohatak.data.RoomDownloadRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadErrorLogEntry
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.DownloadRepository
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.DownloadStatus
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.HomeCardId
import com.vidiohatak.domain.LinkContentType
import com.vidiohatak.domain.LinkInspectionReport
import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.PlatformCapability
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.SmartMediaAnalysis
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.domain.UserPreferences
import com.vidiohatak.downloader.DownloadController
import com.vidiohatak.downloader.DownloaderDependencies
import com.vidiohatak.downloader.EnqueueOutcome
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.components.SliderSafety
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrashResilienceAndSafetyTest {

    @Test
    fun sliderSafety_clampsNaNInvertedAndZeroDenominatorsSafely() {
        val invertedRange = SliderSafety.safeSliderRange(10f, 5f)
        assertTrue(invertedRange.endInclusive > invertedRange.start)

        val nanRange = SliderSafety.safeSliderRange(Float.NaN, Float.POSITIVE_INFINITY)
        assertTrue(nanRange.start.isFinite() && nanRange.endInclusive > nanRange.start)

        val safeVal = SliderSafety.safeSliderValue(Float.NaN, 2f..8f)
        assertEquals(2f, safeVal, 0.001f)

        val closed = SliderSafety.safeClosedRange(9f, 3f, 0f..5f)
        assertTrue(closed.start <= closed.endInclusive)
        assertTrue(closed.start >= 0f && closed.endInclusive <= 5f)

        assertEquals(0f, SliderSafety.safeProgressFraction(Float.NaN), 0.0001f)
        assertEquals(0f, SliderSafety.safeProgressFraction(50L, 0L), 0.0001f)
        assertEquals(1f, SliderSafety.safeProgressFraction(200f, 100f), 0.0001f)
    }

    @Test
    fun applicationStartup_initializesWorkerDependencyGuardsSafely() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(app is VidiohatakApplication)
        assertTrue(DownloaderDependencies.isInitialized())
        assertTrue(AutomationDependencies.isInitialized())
    }

    @Test
    fun storageManager_sanitizesPathTraversalAndIllegalFilenameChars() {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))

        val downloadFile = storage.createDownloadFile("../../evil:name*?.mp4")
        assertFalse(downloadFile.name.contains(".."))
        assertFalse(downloadFile.name.contains("/"))
        assertFalse(downloadFile.name.contains(":"))
        assertEquals(storage.downloadsDir.canonicalPath, downloadFile.parentFile?.canonicalPath)

        val exportFile = storage.createExportFile("../bad/prefix!@", "wav")
        assertFalse(exportFile.name.contains(".."))
        assertTrue(exportFile.name.endsWith(".wav"))
        assertEquals(storage.exportsDir.canonicalPath, exportFile.parentFile?.canonicalPath)
    }

    @Test
    fun downloadController_enqueueSmartDownloadReturnsRejectedCleanlyWhenNonDownloadable() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val controller = DownloadController(
            context = app,
            downloadRepository = InMemoryDownloadRepo(),
            preferencesRepository = FakePrefsRepo(),
            storageManager = storage
        )

        val blockedReport = LinkInspectionReport(
            originalUrl = "https://youtube.com/watch?v=test",
            normalizedUrl = "https://youtube.com/watch?v=test",
            finalUrl = "https://youtube.com/watch?v=test",
            isValidSyntax = true,
            isSecuritySafe = true,
            domain = "youtube.com",
            platform = LinkPlatform.YOUTUBE,
            contentType = LinkContentType.VIDEO,
            isShortLink = false,
            isReachable = true,
            isDirectDownloadable = false,
            capability = PlatformCapability(
                platform = LinkPlatform.YOUTUBE,
                canRecognizeLink = true,
                canFetchPublicMetadata = true,
                canShowThumbnail = true,
                canPlayOfficially = true,
                canDirectDownload = false,
                availableQualitiesDescription = "تُدار رسمياً",
                knownRestrictions = "محمي"
            ),
            title = "YouTube Video"
        )
        val smartAnalysis = SmartMediaAnalysis(
            sourceUrl = blockedReport.originalUrl,
            resolvedUrl = blockedReport.finalUrl,
            title = blockedReport.title,
            platform = LinkPlatform.YOUTUBE,
            mimeType = "video/mp4",
            isDownloadable = false,
            restrictionNote = "غير متاح للتنزيل المباشر",
            supportsRange = false,
            thumbnailUrl = null,
            inspectionReport = blockedReport,
            qualityOptions = emptyList(),
            audioOptions = emptyList()
        )
        val dummyQuality = MediaQualityOption(
            id = "q1",
            label = "720p",
            height = 720,
            formatExt = "mp4",
            mimeType = "video/mp4",
            videoUrl = "https://youtube.com/watch?v=test",
            expectedSizeBytes = null
        )

        val outcome = controller.enqueueSmartDownload(smartAnalysis, dummyQuality, DownloadPriority.NORMAL)
        assertTrue(outcome is EnqueueOutcome.Rejected)
    }

    @Test
    fun roomDatabase_roundTripDownloadTaskAndMediaInspectorHandlesMissingUriGracefully() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = VidiohatakDatabase.getInstance(app)
        val repo = RoomDownloadRepository(db.downloadTaskDao(), db.downloadErrorLogDao())
        val task = DownloadTask(
            id = "resilience_task_1",
            url = "https://example.com/sample.mp4",
            title = "عينة اختبار",
            fileName = "sample.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
            status = DownloadStatus.QUEUED,
            totalBytes = 1024L,
            downloadedBytes = 0L,
            destinationPath = null
        )
        repo.upsertDownload(task)
        val loaded = repo.getDownloadById("resilience_task_1")
        assertEquals("عينة اختبار", loaded?.title)
        repo.deleteDownload("resilience_task_1")

        val inspector = MediaInspector(app)
        val missingRes = inspector.inspectMedia(Uri.parse("file:///nonexistent_path/missing.mp4"))
        assertTrue(missingRes is AppResult.Error)
    }

    private class InMemoryDownloadRepo : DownloadRepository {
        private val items = MutableStateFlow<List<DownloadTask>>(emptyList())
        override val downloads: Flow<List<DownloadTask>> = items
        override val errorLogs: Flow<List<DownloadErrorLogEntry>> = MutableStateFlow(emptyList())
        override suspend fun getDownloadById(id: String) = items.value.firstOrNull { it.id == id }
        override suspend fun getAllDownloadsOnce() = items.value
        override suspend fun findActiveOrQueuedByUrlAndQuality(url: String, qualityLabel: String) =
            items.value.firstOrNull { it.url == url && it.qualityLabel == qualityLabel }
        override suspend fun upsertDownload(task: DownloadTask) {
            items.value = items.value.filterNot { it.id == task.id } + task
        }
        override suspend fun updateProgress(
            id: String,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            status: DownloadStatus
        ) {}
        override suspend fun updateDetailedProgress(
            id: String,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            averageSpeedBytesPerSec: Long,
            etaSeconds: Long?,
            status: DownloadStatus
        ) {}
        override suspend fun updatePriority(id: String, priority: DownloadPriority) {}
        override suspend fun updateQueueOrder(id: String, queueOrder: Int) {}
        override suspend fun markCompleted(id: String, destinationPath: String, totalBytes: Long) {}
        override suspend fun markCompletedWithIntegrity(
            id: String,
            destinationPath: String,
            totalBytes: Long,
            checksumSha256: String?,
            verified: Boolean
        ) {}
        override suspend fun markFailed(id: String, message: String) {}
        override suspend fun markCancelled(id: String) {}
        override suspend fun deleteDownload(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
        override suspend fun clearHistory() {}
        override suspend fun addErrorLog(entry: DownloadErrorLogEntry) {}
        override suspend fun clearErrorLogs() {}
    }

    private class FakePrefsRepo : PreferencesRepository {
        private val state = MutableStateFlow(UserPreferences(schedulerConfig = DownloadSchedulerConfig()))
        override val preferences: Flow<UserPreferences> = state
        override suspend fun setThemeMode(mode: ThemeMode) {}
        override suspend fun setColorPalette(paletteId: ColorPaletteId) {}
        override suspend fun setFontScale(scale: Float) {}
        override suspend fun setScreenReaderBoost(enabled: Boolean) {}
        override suspend fun setHomeCardVisibility(cardId: HomeCardId, visible: Boolean) {}
        override suspend fun moveHomeCard(cardId: HomeCardId, moveUp: Boolean) {}
        override suspend fun resetHomeLayout() {}
        override suspend fun setClipboardMode(mode: ClipboardMode) {}
        override suspend fun setAutoDownloadConsent(granted: Boolean) {}
        override suspend fun setDownloadSchedulerConfig(config: DownloadSchedulerConfig) {}
    }
}
