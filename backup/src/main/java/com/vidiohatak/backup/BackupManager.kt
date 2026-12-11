package com.vidiohatak.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AutomationRepository
import com.vidiohatak.domain.AutomationRule
import com.vidiohatak.domain.BackupRecord
import com.vidiohatak.domain.BackupRepository
import com.vidiohatak.domain.ClipboardMode
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.DownloadSchedulerConfig
import com.vidiohatak.domain.LinkHistoryRepository
import com.vidiohatak.domain.LocalPlaylist
import com.vidiohatak.domain.MediaBookmark
import com.vidiohatak.domain.MediaCategory
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.PreferencesRepository
import com.vidiohatak.domain.ProjectRepository
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.RecentLink
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.security.KeystoreCryptoManager
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@JsonClass(generateAdapter = false)
data class BackupPayload(
    val version: Int = 2,
    val createdAtMs: Long = System.currentTimeMillis(),
    val themeMode: String = ThemeMode.DARK.name,
    val paletteId: String = ColorPaletteId.OBSIDIAN_CYAN.name,
    val fontScale: Float = 1.0f,
    val screenReaderBoost: Boolean = false,
    val clipboardMode: String = ClipboardMode.DETECT_WITH_CONFIRM.name,
    val schedulerConfig: BackupSchedulerDto? = null,
    val recentLinks: List<BackupLinkDto> = emptyList(),
    val projects: List<BackupProjectDto> = emptyList(),
    val categories: List<BackupCategoryDto> = emptyList(),
    val playlists: List<BackupPlaylistDto> = emptyList(),
    val bookmarks: List<BackupBookmarkDto> = emptyList(),
    val favoriteMediaUris: List<String> = emptyList(),
    val automationRules: List<BackupAutomationRuleDto> = emptyList(),
    val workflowRecipesJson: String? = null
)

data class BackupSchedulerDto(
    val wifiOnly: Boolean = false,
    val allowCellular: Boolean = true,
    val askBeforeCellular: Boolean = true,
    val maxConcurrentDownloads: Int = 2,
    val deferOnLowBattery: Boolean = true,
    val minFreeStorageMb: Int = 200,
    val maxRetryCount: Int = 3
)

data class BackupLinkDto(
    val id: String,
    val url: String,
    val title: String,
    val mimeType: String,
    val mediaType: String,
    val contentLengthBytes: Long,
    val isDirectDownloadable: Boolean,
    val createdAtMs: Long
)

data class BackupProjectDto(
    val id: String,
    val name: String,
    val type: String,
    val sourceUri: String?,
    val outputUri: String?,
    val notes: String,
    val metadataJson: String = "{}",
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class BackupCategoryDto(
    val id: String,
    val nameAr: String,
    val isDefault: Boolean,
    val createdAtMs: Long
)

data class BackupPlaylistDto(
    val id: String,
    val name: String,
    val isAudioOnly: Boolean,
    val itemUris: List<String>,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class BackupBookmarkDto(
    val id: String,
    val mediaUri: String,
    val label: String,
    val positionMs: Long,
    val createdAtMs: Long
)

data class BackupAutomationRuleDto(
    val id: String,
    val title: String,
    val description: String,
    val ruleType: String,
    val enabled: Boolean,
    val intervalHours: Int,
    val lastRunMs: Long?
)

class BackupManager(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    private val storageManager: StorageWorkspaceManager,
    private val preferencesRepository: PreferencesRepository,
    private val linkHistoryRepository: LinkHistoryRepository,
    private val projectRepository: ProjectRepository,
    private val backupRepository: BackupRepository,
    private val mediaLibraryRepository: MediaLibraryRepository? = null,
    private val automationRepository: AutomationRepository? = null,
    private val recipesJsonProvider: (() -> String?)? = null,
    private val recipesJsonRestorer: ((String) -> Unit)? = null
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val adapter = moshi.adapter(BackupPayload::class.java)

    suspend fun createBackupToUri(
        targetUri: Uri?,
        encryptWithKeystore: Boolean,
        targetSafFolderTreeUri: Uri? = null
    ): AppResult<BackupRecord> = withContext(Dispatchers.IO) {
        try {
            val prefs = preferencesRepository.preferences.first()
            val links = linkHistoryRepository.recentLinks.first()
            val projects = projectRepository.projects.first()
            val categories = mediaLibraryRepository?.categories?.first().orEmpty()
            val playlists = mediaLibraryRepository?.playlists?.first().orEmpty()
            val bookmarks = mediaLibraryRepository?.bookmarks?.first().orEmpty()
            val favoriteUris = mediaLibraryRepository?.metadataRecords?.first()
                ?.filter { it.isFavorite }
                ?.map { it.uriString }
                .orEmpty()
            val automationRules = automationRepository?.rules?.first().orEmpty()
            val recipesJson = recipesJsonProvider?.invoke()

            val payload = BackupPayload(
                version = 2,
                themeMode = prefs.themeMode.name,
                paletteId = prefs.paletteId.name,
                fontScale = prefs.fontScale,
                screenReaderBoost = prefs.screenReaderBoost,
                clipboardMode = prefs.clipboardMode.name,
                schedulerConfig = BackupSchedulerDto(
                    wifiOnly = prefs.schedulerConfig.wifiOnly,
                    allowCellular = prefs.schedulerConfig.allowCellular,
                    askBeforeCellular = prefs.schedulerConfig.askBeforeCellular,
                    maxConcurrentDownloads = prefs.schedulerConfig.maxConcurrentDownloads,
                    deferOnLowBattery = prefs.schedulerConfig.deferOnLowBattery,
                    minFreeStorageMb = prefs.schedulerConfig.minFreeStorageMb,
                    maxRetryCount = prefs.schedulerConfig.maxRetryCount
                ),
                recentLinks = links.map {
                    BackupLinkDto(
                        id = it.id,
                        url = it.url,
                        title = it.title,
                        mimeType = it.mimeType,
                        mediaType = it.mediaType.name,
                        contentLengthBytes = it.contentLengthBytes,
                        isDirectDownloadable = it.isDirectDownloadable,
                        createdAtMs = it.createdAtMs
                    )
                },
                projects = projects.map {
                    BackupProjectDto(
                        id = it.id,
                        name = it.name,
                        type = it.type.name,
                        sourceUri = it.sourceUri,
                        outputUri = it.outputUri,
                        notes = it.notes,
                        metadataJson = it.metadataJson,
                        createdAtMs = it.createdAtMs,
                        updatedAtMs = it.updatedAtMs
                    )
                },
                categories = categories.map {
                    BackupCategoryDto(it.id, it.nameAr, it.isDefault, it.createdAtMs)
                },
                playlists = playlists.map {
                    BackupPlaylistDto(it.id, it.name, it.isAudioOnly, it.itemUris, it.createdAtMs, it.updatedAtMs)
                },
                bookmarks = bookmarks.map {
                    BackupBookmarkDto(it.id, it.mediaUri, it.label, it.positionMs, it.createdAtMs)
                },
                favoriteMediaUris = favoriteUris,
                automationRules = automationRules.map {
                    BackupAutomationRuleDto(
                        id = it.id,
                        title = it.title,
                        description = it.description,
                        ruleType = it.ruleType,
                        enabled = it.enabled,
                        intervalHours = it.intervalHours,
                        lastRunMs = it.lastRunMs
                    )
                },
                workflowRecipesJson = recipesJson
            )

            val json = adapter.toJson(payload)
            val finalContent = if (encryptWithKeystore) {
                "VHENC1:${cryptoManager.encryptToBase64(json)}"
            } else {
                json
            }

            val ext = if (encryptWithKeystore) "vhbak" else "json"
            val fileName = "vidiohatak_backup_${System.currentTimeMillis()}.$ext"
            val bytes = finalContent.toByteArray(Charsets.UTF_8)

            when {
                targetUri != null -> {
                    context.contentResolver.openOutputStream(targetUri)?.use { it.write(bytes) }
                        ?: return@withContext AppResult.Error("تعذر فتح ملف الوجهة لحفظ النسخة الاحتياطية")
                }
                targetSafFolderTreeUri != null -> {
                    val folder = DocumentFile.fromTreeUri(context, targetSafFolderTreeUri)
                        ?: return@withContext AppResult.Error("تعذر الوصول إلى المجلد المختار للمزامنة")
                    val doc = folder.createFile("application/octet-stream", fileName)
                        ?: return@withContext AppResult.Error("تعذر إنشاء ملف النسخة داخل المجلد المختار")
                    context.contentResolver.openOutputStream(doc.uri)?.use { it.write(bytes) }
                        ?: return@withContext AppResult.Error("تعذر الكتابة في ملف المزامنة")
                }
                else -> {
                    val localFile = File(storageManager.backupsDir, fileName)
                    localFile.writeBytes(bytes)
                }
            }

            val totalItems = links.size + projects.size + playlists.size + categories.size + bookmarks.size + automationRules.size
            val record = BackupRecord(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                encrypted = encryptWithKeystore,
                sizeBytes = bytes.size.toLong(),
                itemCount = totalItems
            )
            backupRepository.recordBackup(record)
            AppResult.Success(record)
        } catch (e: Exception) {
            AppResult.Error("فشل إنشاء النسخة الاحتياطية: ${e.localizedMessage}", e)
        }
    }

    suspend fun restoreFromUri(sourceUri: Uri): AppResult<Int> = withContext(Dispatchers.IO) {
        try {
            val rawText = context.contentResolver.openInputStream(sourceUri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: return@withContext AppResult.Error("تعذر قراءة ملف النسخة الاحتياطية")
            restoreFromRawText(rawText)
        } catch (e: Exception) {
            AppResult.Error("فشل استعادة النسخة الاحتياطية: ${e.localizedMessage}", e)
        }
    }

    suspend fun restoreFromFile(file: File): AppResult<Int> = withContext(Dispatchers.IO) {
        try {
            if (!file.exists()) return@withContext AppResult.Error("ملف النسخة غير موجود")
            restoreFromRawText(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            AppResult.Error("فشل استعادة النسخة الاحتياطية: ${e.localizedMessage}", e)
        }
    }

    private suspend fun restoreFromRawText(rawText: String): AppResult<Int> {
        val jsonText = if (rawText.startsWith("VHENC1:")) {
            cryptoManager.decryptFromBase64(rawText.removePrefix("VHENC1:"))
        } else {
            rawText
        }

        val payload = adapter.fromJson(jsonText)
            ?: return AppResult.Error("صيغة النسخة الاحتياطية غير صالحة")

        runCatching { ThemeMode.valueOf(payload.themeMode) }.getOrNull()
            ?.let { preferencesRepository.setThemeMode(it) }
        runCatching { ColorPaletteId.valueOf(payload.paletteId) }.getOrNull()
            ?.let { preferencesRepository.setColorPalette(it) }
        preferencesRepository.setFontScale(payload.fontScale)
        preferencesRepository.setScreenReaderBoost(payload.screenReaderBoost)
        runCatching { ClipboardMode.valueOf(payload.clipboardMode) }.getOrNull()
            ?.let { preferencesRepository.setClipboardMode(it) }
        payload.schedulerConfig?.let { sc ->
            preferencesRepository.setDownloadSchedulerConfig(
                DownloadSchedulerConfig(
                    wifiOnly = sc.wifiOnly,
                    allowCellular = sc.allowCellular,
                    askBeforeCellular = sc.askBeforeCellular,
                    maxConcurrentDownloads = sc.maxConcurrentDownloads,
                    deferOnLowBattery = sc.deferOnLowBattery,
                    minFreeStorageMb = sc.minFreeStorageMb,
                    maxRetryCount = sc.maxRetryCount
                )
            )
        }

        payload.recentLinks.forEach { dto ->
            linkHistoryRepository.saveLink(
                RecentLink(
                    id = dto.id,
                    url = dto.url,
                    title = dto.title,
                    mimeType = dto.mimeType,
                    mediaType = runCatching { MediaType.valueOf(dto.mediaType) }.getOrDefault(MediaType.UNKNOWN),
                    contentLengthBytes = dto.contentLengthBytes,
                    isDirectDownloadable = dto.isDirectDownloadable,
                    createdAtMs = dto.createdAtMs
                )
            )
        }

        payload.projects.forEach { dto ->
            projectRepository.upsertProject(
                StudioProject(
                    id = dto.id,
                    name = dto.name,
                    type = runCatching { ProjectType.valueOf(dto.type) }.getOrDefault(ProjectType.VIDEO),
                    sourceUri = dto.sourceUri,
                    outputUri = dto.outputUri,
                    notes = dto.notes,
                    metadataJson = dto.metadataJson,
                    createdAtMs = dto.createdAtMs,
                    updatedAtMs = dto.updatedAtMs
                )
            )
        }

        mediaLibraryRepository?.let { lib ->
            payload.categories.forEach { cat ->
                lib.upsertCategory(MediaCategory(cat.id, cat.nameAr, cat.isDefault, cat.createdAtMs))
            }
            payload.playlists.forEach { pl ->
                lib.upsertPlaylist(LocalPlaylist(pl.id, pl.name, pl.isAudioOnly, pl.itemUris, pl.createdAtMs, pl.updatedAtMs))
            }
            payload.bookmarks.forEach { bm ->
                lib.addBookmark(MediaBookmark(bm.id, bm.mediaUri, bm.label, bm.positionMs, bm.createdAtMs))
            }
            payload.favoriteMediaUris.forEach { favUri ->
                lib.toggleFavorite(favUri, true)
            }
        }

        automationRepository?.let { auto ->
            payload.automationRules.forEach { r ->
                auto.upsertRule(
                    AutomationRule(
                        id = r.id,
                        title = r.title,
                        description = r.description,
                        ruleType = r.ruleType,
                        enabled = r.enabled,
                        intervalHours = r.intervalHours,
                        lastRunMs = r.lastRunMs
                    )
                )
            }
        }

        payload.workflowRecipesJson?.takeIf { it.isNotBlank() }?.let { recipesJsonRestorer?.invoke(it) }

        val restoredCount = payload.recentLinks.size +
            payload.projects.size +
            payload.categories.size +
            payload.playlists.size +
            payload.bookmarks.size +
            payload.automationRules.size
        return AppResult.Success(restoredCount)
    }

    companion object {
        const val RESTORE_SCOPE_EXPLANATION_AR =
            "تنبيه مهم: النسخة الاحتياطية تحفظ بيانات المكتبة (الإعدادات، السجل، قوائم التشغيل، المفضلة، التصنيفات، المشروعات، قواعد الأتمتة والوصفات). أما ملفات الفيديو والصوت الفعلية على ذاكرة الهاتف فلا تُنسخ داخل ملف الإعدادات لتفادي تضخم الحجم؛ ولنقل الوسائط نفسها استخدم «نقل الشبكة المحلية» أو «تصدير حزمة المشروع» أو الحفظ اليدوي."
    }
}
