package com.example

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.vidiohatak.ai.AssistantCommandRouter
import com.vidiohatak.automation.AutomationManager
import com.vidiohatak.automation.WorkflowRecipeEngine
import com.vidiohatak.backup.BackupManager
import com.vidiohatak.core.AppResult
import com.vidiohatak.data.DataStorePreferencesRepository
import com.vidiohatak.data.RoomAutomationRepository
import com.vidiohatak.data.RoomBackupRepository
import com.vidiohatak.data.RoomLinkHistoryRepository
import com.vidiohatak.data.RoomMediaLibraryRepository
import com.vidiohatak.data.RoomNotificationRepository
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.AssistantActionType
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.DownloadTask
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.ProjectLifecycleStatus
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.RecentLink
import com.vidiohatak.domain.RecipeStepType
import com.vidiohatak.domain.RecoveryIssueType
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.domain.SuggestionStatus
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.media.DeviceCapabilityCenter
import com.vidiohatak.network.LanTransferServerManager
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.platform.MediaStorePublisher
import com.vidiohatak.platform.QrMatrixEncoder
import com.vidiohatak.platform.ShareAndCastHelper
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectWorkspaceCoordinator
import com.vidiohatak.security.KeystoreCryptoManager
import com.vidiohatak.security.PrivateVaultManager
import com.vidiohatak.storage.MediaRecoveryManager
import com.vidiohatak.storage.SmartStorageAnalyzer
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManagementEcosystemTest {

    @Test
    fun backupAndRestore_persistsSettingsProjectsLibraryAutomationAndRecipesEncrypted(): Unit = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = VidiohatakDatabase.getInstance(app)
        val prefsRepo = DataStorePreferencesRepository(app)
        val linkRepo = RoomLinkHistoryRepository(db.recentLinkDao())
        val projectRepo = RoomProjectRepository(db.studioProjectDao())
        val backupRepo = RoomBackupRepository(db.backupRecordDao())
        val automationRepo = RoomAutomationRepository(db.automationRuleDao())
        val mediaRepo = RoomMediaLibraryRepository(
            db.mediaMetadataDao(),
            db.mediaCategoryDao(),
            db.mediaBookmarkDao(),
            db.localPlaylistDao(),
            db.linkedFolderDao()
        )
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val crypto = KeystoreCryptoManager(app)
        val recipeEngine = WorkflowRecipeEngine(app)
        val automationManager = AutomationManager(app, automationRepo, storage)

        automationManager.ensureDefaultRules()
        val seededRules = automationRepo.rules.first()
        assertTrue(seededRules.size >= 8)

        prefsRepo.setThemeMode(ThemeMode.LIGHT)
        prefsRepo.setColorPalette(ColorPaletteId.ROYAL_EMERALD)
        prefsRepo.setFontScale(1.15f)
        prefsRepo.setClipboardMode(ClipboardMode.MANUAL)
        prefsRepo.setDownloadSchedulerConfig(DownloadSchedulerConfig(minFreeStorageMb = 500, wifiOnly = true))

        val savedLink = RecentLink(
            id = "bk_link_1",
            url = "https://example.com/clip.mp4",
            title = "مقطع تجريبي",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
            contentLengthBytes = 4096L,
            isDirectDownloadable = true
        )
        linkRepo.saveLink(savedLink)

        val project = StudioProject(
            id = "bk_proj_1",
            name = "مشروع وثائقي",
            type = ProjectType.VIDEO,
            sourceUri = "file:///tmp/src.mp4",
            notes = "نسخة المراجعة الأولى"
        )
        projectRepo.upsertProject(project)

        val category = MediaCategory(id = "cat_doc", nameAr = "وثائقيات", isDefault = false)
        mediaRepo.upsertCategory(category)
        val playlist = LocalPlaylist(id = "pl_1", name = "مختاراتي", isAudioOnly = false, itemUris = listOf("file:///tmp/src.mp4"))
        mediaRepo.upsertPlaylist(playlist)
        val bookmark = MediaBookmark(id = "bm_1", mediaUri = "file:///tmp/src.mp4", label = "مقدمة", positionMs = 12_500L)
        mediaRepo.addBookmark(bookmark)
        mediaRepo.toggleFavorite("file:///tmp/src.mp4", true)

        val customRecipe = (recipeEngine.saveCustomRecipe(
            name = "وصفة مخصصة",
            description = "استخراج وتطبيع",
            steps = listOf(RecipeStepType.EXTRACT_AUDIO, RecipeStepType.NORMALIZE_AUDIO),
            outputFormat = "m4a"
        ) as AppResult.Success).data

        val backupManager = BackupManager(
            context = app,
            cryptoManager = crypto,
            storageManager = storage,
            preferencesRepository = prefsRepo,
            linkHistoryRepository = linkRepo,
            projectRepository = projectRepo,
            backupRepository = backupRepo,
            mediaLibraryRepository = mediaRepo,
            automationRepository = automationRepo,
            recipesJsonProvider = { recipeEngine.exportRecipesJson() },
            recipesJsonRestorer = { recipeEngine.importRecipesJson(it) }
        )

        assertTrue(BackupManager.RESTORE_SCOPE_EXPLANATION_AR.isNotBlank())
        val backupResult = backupManager.createBackupToUri(targetUri = null, encryptWithKeystore = true)
        assertTrue(backupResult is AppResult.Success)
        val backupRecord = (backupResult as AppResult.Success).data
        val backupFile = File(storage.backupsDir, backupRecord.fileName)
        assertTrue(backupFile.exists())
        val rawBackup = backupFile.readText(Charsets.UTF_8)
        assertTrue(rawBackup.startsWith("VHENC1:"))
        assertFalse(rawBackup.contains("مشروع وثائقي"))

        // Mutate state before restoring
        prefsRepo.setThemeMode(ThemeMode.DARK)
        prefsRepo.setDownloadSchedulerConfig(DownloadSchedulerConfig(minFreeStorageMb = 100, wifiOnly = false))
        linkRepo.deleteLink("bk_link_1")
        projectRepo.deleteProject("bk_proj_1")
        mediaRepo.deleteCustomCategory("cat_doc")
        mediaRepo.deletePlaylist("pl_1")
        mediaRepo.deleteBookmark("bm_1")
        mediaRepo.toggleFavorite("file:///tmp/src.mp4", false)
        recipeEngine.deleteRecipe(customRecipe.id)

        val restoreResult = backupManager.restoreFromFile(backupFile)
        assertTrue(restoreResult is AppResult.Success)

        val restoredPrefs = prefsRepo.preferences.first()
        assertEquals(ThemeMode.LIGHT, restoredPrefs.themeMode)
        assertEquals(ColorPaletteId.ROYAL_EMERALD, restoredPrefs.paletteId)
        assertEquals(500, restoredPrefs.schedulerConfig.minFreeStorageMb)
        assertTrue(restoredPrefs.schedulerConfig.wifiOnly)

        assertTrue(linkRepo.recentLinks.first().any { it.id == "bk_link_1" })
        assertTrue(projectRepo.projects.first().any { it.id == "bk_proj_1" && it.name == "مشروع وثائقي" })
        assertTrue(mediaRepo.categories.first().any { it.id == "cat_doc" })
        assertTrue(mediaRepo.playlists.first().any { it.id == "pl_1" })
        assertTrue(mediaRepo.bookmarks.first().any { it.id == "bm_1" })
        assertTrue(mediaRepo.getMetadata("file:///tmp/src.mp4")?.isFavorite == true)
        assertTrue(recipeEngine.recipes.value.any { it.name == "وصفة مخصصة" })
    }

    @Test
    fun projectWorkspaceCoordinator_versioningDiffRestoreAndNonDestructiveDelete(): Unit = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = VidiohatakDatabase.getInstance(app)
        val projectRepo = RoomProjectRepository(db.studioProjectDao())
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val coordinator = ProjectWorkspaceCoordinator(app, projectRepo, storage)

        val originalMedia = File(storage.exportsDir, "original_source_keep.mp4").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        }
        val project = StudioProject(
            id = "proj_ver_1",
            name = "مونتاج رحلة",
            type = ProjectType.VIDEO,
            sourceUri = Uri.fromFile(originalMedia).toString(),
            notes = "المسودة الأولى",
            metadataJson = "{\"tracks\":1}"
        )
        projectRepo.upsertProject(project)
        coordinator.syncWithProjects(listOf(project))
        coordinator.setProjectStatus(project.id, ProjectLifecycleStatus.ONGOING)
        assertEquals(
            ProjectLifecycleStatus.ONGOING,
            coordinator.extendedMeta.value[project.id]?.status
        )

        val v1 = coordinator.saveVersionSnapshot(project, "v1", "تجميع المقاطع")
        val updated = project.copy(notes = "إضافة ألوان وصوت", metadataJson = "{\"tracks\":4,\"lut\":\"cinema\"}")
        val v2 = coordinator.saveVersionSnapshot(updated, "v2", "إضافة الألوان والصوت")

        val diff = coordinator.compareVersions(v1, v2)
        assertTrue(diff.changes.size >= 2)

        val restoredRes = coordinator.restoreVersionNonDestructive(updated, v1, createNewCopy = true)
        assertTrue(restoredRes is AppResult.Success)
        val restoredCopy = (restoredRes as AppResult.Success).data
        assertTrue(restoredCopy.id != project.id)
        assertEquals("تجميع المقاطع", restoredCopy.notes)
        assertEquals("{\"tracks\":1}", restoredCopy.metadataJson)

        val comment = coordinator.addComment(project.id, "أحمد", 15_000L, "ارفع صوت الخلفية قليلاً")
        assertTrue(coordinator.commentsByProject.value[project.id]?.any { it.id == comment.id } == true)
        val suggestion = coordinator.addSuggestion(project.id, "سارة", 25_000L, "أضف انتقالاً ناعماً")
        coordinator.setSuggestionStatus(suggestion.id, SuggestionStatus.ACCEPTED)
        assertEquals(
            SuggestionStatus.ACCEPTED,
            coordinator.suggestionsByProject.value[project.id]?.first { it.id == suggestion.id }?.status
        )

        // Delete project metadata ONLY — original media on disk must NEVER be deleted
        coordinator.deleteProjectOnly(project.id)
        assertTrue(originalMedia.exists())
        coordinator.deleteProjectOnly(restoredCopy.id)
        assertTrue(originalMedia.exists())
    }

    @Test
    fun privateVault_pinEncryptionAutoLockAndNotificationRedactionWorkEndToEnd(): Unit = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val crypto = KeystoreCryptoManager(app)
        val vault = PrivateVaultManager(app, crypto)

        val setRes = vault.setPin("2468")
        assertTrue(setRes is AppResult.Success)
        assertTrue(vault.status.value.isPinConfigured)
        assertTrue(vault.status.value.isUnlocked)
        assertTrue(File(vault.vaultDir, ".nomedia").exists())

        val secretPayload = "CONFIDENTIAL_MEDIA_BYTES_1234567890".toByteArray(Charsets.UTF_8)
        val tempPlain = File(app.cacheDir, "vault_sample.mp4").apply { writeBytes(secretPayload) }
        val importRes = vault.importFileToVault(tempPlain, MediaType.VIDEO, "video/mp4")
        assertTrue(importRes is AppResult.Success)
        val entry = (importRes as AppResult.Success).data

        val encryptedFile = File(vault.vaultDir, entry.encryptedFileName)
        assertTrue(encryptedFile.exists())
        assertFalse(encryptedFile.readBytes().contentEquals(secretPayload))

        // Lock and ensure export fails and wrong PIN fails
        vault.lockNow()
        assertFalse(vault.status.value.isUnlocked)
        assertTrue(vault.entries.value.isEmpty())
        assertFalse(vault.verifyAndUnlockWithPin("0000"))
        assertFalse(vault.status.value.isUnlocked)

        val blockedExport = File(app.cacheDir, "blocked_export.mp4")
        val exportWhileLocked = vault.exportEntryToFile(entry.id, blockedExport)
        assertTrue(exportWhileLocked is AppResult.Error)
        assertFalse(blockedExport.exists())

        // Unlock with correct PIN and decrypt cleanly
        assertTrue(vault.verifyAndUnlockWithPin("2468"))
        assertTrue(vault.status.value.isUnlocked)

        val decryptedOut = File(app.cacheDir, "vault_decrypted.mp4")
        val exportOk = vault.exportEntryToFile(entry.id, decryptedOut)
        assertTrue(exportOk is AppResult.Success)
        assertArrayEquals(secretPayload, decryptedOut.readBytes())

        // Auto-lock immediate (0 min) on pause -> resume
        vault.setAutoLockMinutes(0)
        vault.onAppPaused()
        vault.onAppResumed()
        assertFalse(vault.status.value.isUnlocked)

        // Notification redaction when privacyHideDetailsProvider returns true
        val db = VidiohatakDatabase.getInstance(app)
        val notifRepo = RoomNotificationRepository(db.notificationDao())
        val notifManager = AppNotificationManager(app, notifRepo).apply {
            privacyHideDetailsProvider = { true }
        }
        notifManager.postNotification(
            title = "سرّي جداً",
            message = "ملف خاص اسم حساس.mp4",
            category = "الخزنة"
        )
        // Wait briefly for coroutine insert
        kotlinx.coroutines.delay(150)
        val storedNotifs = notifRepo.notifications.first()
        assertTrue(storedNotifs.any { it.title == "تحديث فيديوهاتك" })
        assertFalse(storedNotifs.any { it.message.contains("اسم حساس.mp4") })

        // Clean up entry
        assertTrue(vault.verifyAndUnlockWithPin("2468"))
        vault.deleteVaultEntry(entry.id)
    }

    @Test
    fun permissionsAndManifest_noBroadStoragePermissionsAndFileProviderConfigured() {
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(app.packageName, flags)
        }

        val declaredPerms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(declaredPerms.contains("android.permission.READ_EXTERNAL_STORAGE"))
        assertFalse(declaredPerms.contains("android.permission.WRITE_EXTERNAL_STORAGE"))
        assertFalse(declaredPerms.contains("android.permission.READ_MEDIA_IMAGES"))
        assertFalse(declaredPerms.contains("android.permission.READ_MEDIA_VIDEO"))
        assertFalse(declaredPerms.contains("android.permission.READ_MEDIA_AUDIO"))

        val fileProvider = pkgInfo.providers?.firstOrNull {
            it.authority == "${app.packageName}.fileprovider"
        }
        assertNotNull(fileProvider)
        assertTrue(fileProvider?.grantUriPermissions == true)

        val shareHelper = ShareAndCastHelper(app)
        val sampleFile = File(app.filesDir, "share_sample.txt").apply { writeText("hello") }
        val shareIntent = shareHelper.buildShareFileIntent(sampleFile, "text/plain")
        val target = shareIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertTrue((target?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun storageAnalyzerRecoveryLanQrAssistantAndCapabilities_functionProperly(): Unit = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val analyzer = SmartStorageAnalyzer(app, storage)
        val recovery = MediaRecoveryManager(app, storage)

        val keepVideo = File(storage.downloadsDir, "important_video.mp4").apply { writeBytes(ByteArray(2048) { 1 }) }
        val oldTemp = File(storage.tempDir, "stale_export.tmp").apply { writeBytes(ByteArray(1024) { 2 }) }
        val zeroFile = File(storage.exportsDir, "broken_empty.mp4").apply { writeBytes(ByteArray(0)) }
        val incompletePart = File(storage.tempDir, "dl_part.vhpart").apply { writeBytes(ByteArray(512) { 3 }) }

        val audit = analyzer.analyze(minFreeThresholdMb = 200)
        assertTrue(audit.tempFilesBytes >= 1024L)
        assertTrue(audit.largestFiles.any { it.name == "important_video.mp4" })
        // Analyzer must NEVER delete any user file automatically
        assertTrue(keepVideo.exists())

        val recoveryReport = recovery.scanForRecoverableIssues(
            projects = listOf(
                StudioProject(
                    id = "missing_p",
                    name = "مشروع مفقود",
                    type = ProjectType.VIDEO,
                    sourceUri = "file:///nonexistent_folder/missing.mp4"
                )
            ),
            downloads = emptyList<DownloadTask>()
        )
        assertTrue(recoveryReport.issues.any { it.type == RecoveryIssueType.MISSING_PROJECT_SOURCE })
        assertTrue(recoveryReport.issues.any { it.type == RecoveryIssueType.INCOMPLETE_DOWNLOAD_TEMP })
        assertTrue(recoveryReport.issues.any { it.type == RecoveryIssueType.ZERO_BYTE_OR_CORRUPTED })

        val cleared = analyzer.cleanTempOnly()
        assertTrue(cleared >= 1024L)
        assertFalse(oldTemp.exists())
        assertTrue(keepVideo.exists())
        zeroFile.delete()
        incompletePart.delete()

        // MediaStorePublisher safe handling on non-existent file
        val publisher = MediaStorePublisher(app)
        val missingPub = publisher.publishFile(File(app.cacheDir, "no_such_file.mp4"), MediaType.VIDEO, "video/mp4")
        assertFalse(missingPub.publishedToMediaStore)

        // LAN Transfer Server: explicit start/stop + QR matrix
        val lan = LanTransferServerManager { storage.downloadsDir }
        assertFalse(lan.sessionState.value.isRunning)
        assertTrue(lan.startSession())
        assertTrue(lan.sessionState.value.isRunning)
        val url = lan.sessionState.value.serverUrl!!
        val matrix = QrMatrixEncoder.encode(url)
        assertNotNull(matrix)
        assertTrue((matrix?.size ?: 0) >= 21)
        val qrBmp = QrMatrixEncoder.encodeToBitmap(url, 300)
        assertNotNull(qrBmp)
        lan.stopSession()
        assertFalse(lan.sessionState.value.isRunning)

        // Voice / Text Command Router
        val router = AssistantCommandRouter()
        val openLib = router.parseCommand("افتح فيديوهاتي")
        assertEquals(AssistantActionType.OPEN_LIBRARY, openLib.actionType)
        assertFalse(openLib.requiresConfirmation)

        val startDl = router.parseCommand("ابدأ التنزيلات")
        assertEquals(AssistantActionType.START_ALLOWED_DOWNLOADS, startDl.actionType)
        assertTrue(startDl.requiresConfirmation)

        val searchCmd = router.parseCommand("ابحث عن فيديو الصلاة")
        assertEquals(AssistantActionType.SEARCH_VIDEO, searchCmd.actionType)
        assertEquals("الصلاة", searchCmd.parameter)

        // Capability Center & 7 Extension Packs
        val capCenter = DeviceCapabilityCenter(app)
        val hw = capCenter.detectHardwareCapabilities(supportsBiometric = false)
        assertTrue(hw.cpuCores >= 2)
        val matrixCaps = capCenter.inspectCapabilityMatrix(
            hw = hw,
            audioModelInstalled = false,
            visionModelInstalled = false,
            hasInternet = true,
            hasCameraPermission = false,
            hasMicPermission = false
        )
        assertEquals(7, matrixCaps.size)
        val packs = capCenter.getExtensionPacksCatalog(hw, audioModelInstalled = false, visionModelInstalled = false)
        assertEquals(7, packs.size)
        assertTrue(packs.any { it.titleEn == "AI Video Pack" })
        assertTrue(packs.any { it.titleEn == "AI Image Pack" })
    }
}
