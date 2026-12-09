package com.vidiohatak.backup

import android.content.Context
import android.net.Uri
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AutomationRepository
import com.vidiohatak.domain.BackupRecord
import com.vidiohatak.domain.BackupRepository
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.LinkHistoryRepository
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
    val version: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
    val themeMode: String = ThemeMode.DARK.name,
    val paletteId: String = ColorPaletteId.OBSIDIAN_CYAN.name,
    val fontScale: Float = 1.0f,
    val recentLinks: List<BackupLinkDto> = emptyList(),
    val projects: List<BackupProjectDto> = emptyList()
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
    val createdAtMs: Long,
    val updatedAtMs: Long
)

class BackupManager(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    private val storageManager: StorageWorkspaceManager,
    private val preferencesRepository: PreferencesRepository,
    private val linkHistoryRepository: LinkHistoryRepository,
    private val projectRepository: ProjectRepository,
    private val backupRepository: BackupRepository
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val adapter = moshi.adapter(BackupPayload::class.java)

    suspend fun createBackupToUri(targetUri: Uri?, encryptWithKeystore: Boolean): AppResult<BackupRecord> =
        withContext(Dispatchers.IO) {
            try {
                val prefs = preferencesRepository.preferences.first()
                val links = linkHistoryRepository.recentLinks.first()
                val projects = projectRepository.projects.first()

                val payload = BackupPayload(
                    themeMode = prefs.themeMode.name,
                    paletteId = prefs.paletteId.name,
                    fontScale = prefs.fontScale,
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
                            createdAtMs = it.createdAtMs,
                            updatedAtMs = it.updatedAtMs
                        )
                    }
                )

                val json = adapter.toJson(payload)
                val finalContent = if (encryptWithKeystore) {
                    "VHENC1:${cryptoManager.encryptToBase64(json)}"
                } else {
                    json
                }

                val fileName = "vidiohatak_backup_${System.currentTimeMillis()}.${if (encryptWithKeystore) "vhbak" else "json"}"
                val bytes = finalContent.toByteArray(Charsets.UTF_8)

                if (targetUri != null) {
                    context.contentResolver.openOutputStream(targetUri)?.use { it.write(bytes) }
                        ?: return@withContext AppResult.Error("تعذر فتح ملف الوجهة لحفظ النسخة الاحتياطية")
                } else {
                    val localFile = File(storageManager.backupsDir, fileName)
                    localFile.writeBytes(bytes)
                }

                val record = BackupRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    encrypted = encryptWithKeystore,
                    sizeBytes = bytes.size.toLong(),
                    itemCount = links.size + projects.size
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

            val jsonText = if (rawText.startsWith("VHENC1:")) {
                cryptoManager.decryptFromBase64(rawText.removePrefix("VHENC1:"))
            } else {
                rawText
            }

            val payload = adapter.fromJson(jsonText)
                ?: return@withContext AppResult.Error("صيغة النسخة الاحتياطية غير صالحة")

            runCatching { ThemeMode.valueOf(payload.themeMode) }.getOrNull()
                ?.let { preferencesRepository.setThemeMode(it) }
            runCatching { ColorPaletteId.valueOf(payload.paletteId) }.getOrNull()
                ?.let { preferencesRepository.setColorPalette(it) }
            preferencesRepository.setFontScale(payload.fontScale)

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
                        createdAtMs = dto.createdAtMs,
                        updatedAtMs = dto.updatedAtMs
                    )
                )
            }

            AppResult.Success(payload.recentLinks.size + payload.projects.size)
        } catch (e: Exception) {
            AppResult.Error("فشل استعادة النسخة الاحتياطية: ${e.localizedMessage}", e)
        }
    }
}
