package com.vidiohatak.projects

import android.content.Context
import android.net.Uri
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.CollaborationComment
import com.vidiohatak.domain.CollaborationSuggestion
import com.vidiohatak.domain.ProjectExtendedMeta
import com.vidiohatak.domain.ProjectLifecycleStatus
import com.vidiohatak.domain.ProjectRepository
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.ProjectVersionSnapshot
import com.vidiohatak.domain.StudioProject
import com.vidiohatak.domain.SuggestionStatus
import com.vidiohatak.domain.VersionDiffSummary
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@JsonClass(generateAdapter = false)
data class ProjectWorkspaceIndexDto(
    val metas: List<ProjectMetaDto> = emptyList(),
    val versions: List<ProjectVersionDto> = emptyList(),
    val comments: List<CollaborationCommentDto> = emptyList(),
    val suggestions: List<CollaborationSuggestionDto> = emptyList()
)

@JsonClass(generateAdapter = false)
data class ProjectMetaDto(
    val projectId: String,
    val status: String = ProjectLifecycleStatus.DRAFT.name,
    val categoryLabel: String = "عام",
    val isArchived: Boolean = false,
    val hasMissingAssets: Boolean = false,
    val sessionNotes: String = ""
)

@JsonClass(generateAdapter = false)
data class ProjectVersionDto(
    val id: String,
    val projectId: String,
    val versionTag: String,
    val summaryNotes: String,
    val sourceUri: String?,
    val outputUri: String?,
    val metadataJson: String,
    val createdAtMs: Long
)

@JsonClass(generateAdapter = false)
data class CollaborationCommentDto(
    val id: String,
    val projectId: String,
    val author: String,
    val timestampMs: Long,
    val text: String,
    val createdAtMs: Long
)

@JsonClass(generateAdapter = false)
data class CollaborationSuggestionDto(
    val id: String,
    val projectId: String,
    val author: String,
    val timestampMs: Long,
    val proposal: String,
    val status: String,
    val createdAtMs: Long
)

data class PackagedProjectOutcome(
    val zipFile: File,
    val includedFilesCount: Int,
    val warnings: List<String>
)

class ProjectWorkspaceCoordinator(
    private val context: Context,
    private val projectRepository: ProjectRepository,
    private val storageManager: StorageWorkspaceManager
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val indexAdapter = moshi.adapter(ProjectWorkspaceIndexDto::class.java)

    private val indexFile: File
        get() = File(context.filesDir, "project_workspace_meta.json")

    private val _extendedMeta = MutableStateFlow<Map<String, ProjectExtendedMeta>>(emptyMap())
    val extendedMeta: StateFlow<Map<String, ProjectExtendedMeta>> = _extendedMeta.asStateFlow()

    private val _versionsByProject = MutableStateFlow<Map<String, List<ProjectVersionSnapshot>>>(emptyMap())
    val versionsByProject: StateFlow<Map<String, List<ProjectVersionSnapshot>>> = _versionsByProject.asStateFlow()

    private val _commentsByProject = MutableStateFlow<Map<String, List<CollaborationComment>>>(emptyMap())
    val commentsByProject: StateFlow<Map<String, List<CollaborationComment>>> = _commentsByProject.asStateFlow()

    private val _suggestionsByProject = MutableStateFlow<Map<String, List<CollaborationSuggestion>>>(emptyMap())
    val suggestionsByProject: StateFlow<Map<String, List<CollaborationSuggestion>>> = _suggestionsByProject.asStateFlow()

    init {
        reloadFromDisk()
    }

    fun reloadFromDisk() {
        val index = readIndex()
        emitAll(index)
    }

    suspend fun syncWithProjects(projects: List<StudioProject>) = withContext(Dispatchers.IO) {
        val index = readIndex()
        val existingIds = index.metas.map { it.projectId }.toSet()
        val missingMetas = projects.filter { it.id !in existingIds }.map { project ->
            val inferredStatus = when {
                !project.outputUri.isNullOrBlank() -> ProjectLifecycleStatus.COMPLETED
                !project.sourceUri.isNullOrBlank() -> ProjectLifecycleStatus.ONGOING
                else -> ProjectLifecycleStatus.DRAFT
            }
            ProjectMetaDto(
                projectId = project.id,
                status = inferredStatus.name,
                categoryLabel = project.type.labelAr,
                hasMissingAssets = !isAssetAccessible(project.sourceUri)
            )
        }
        val updatedMetas = (index.metas + missingMetas).map { dto ->
            val project = projects.firstOrNull { it.id == dto.projectId }
            if (project != null) {
                dto.copy(hasMissingAssets = !isAssetAccessible(project.sourceUri))
            } else {
                dto
            }
        }
        val next = index.copy(metas = updatedMetas)
        writeIndex(next)
        emitAll(next)
    }

    suspend fun setProjectStatus(projectId: String, status: ProjectLifecycleStatus) = withContext(Dispatchers.IO) {
        val index = readIndex()
        val updated = upsertMetaInList(index.metas, projectId) { it.copy(status = status.name) }
        val next = index.copy(metas = updated)
        writeIndex(next)
        emitAll(next)
    }

    suspend fun setProjectCategory(projectId: String, categoryLabel: String) = withContext(Dispatchers.IO) {
        val index = readIndex()
        val clean = categoryLabel.trim().ifBlank { "عام" }
        val updated = upsertMetaInList(index.metas, projectId) { it.copy(categoryLabel = clean) }
        val next = index.copy(metas = updated)
        writeIndex(next)
        emitAll(next)
    }

    suspend fun renameProject(project: StudioProject, newName: String): AppResult<StudioProject> =
        withContext(Dispatchers.IO) {
            val clean = newName.trim()
            if (clean.isBlank()) return@withContext AppResult.Error("يرجى كتابة اسم صالح للمشروع.")
            val updated = project.copy(name = clean, updatedAtMs = System.currentTimeMillis())
            projectRepository.upsertProject(updated)
            AppResult.Success(updated)
        }

    suspend fun duplicateProject(project: StudioProject): AppResult<StudioProject> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val copy = project.copy(
                id = UUID.randomUUID().toString(),
                name = "${project.name} (نسخة)",
                createdAtMs = now,
                updatedAtMs = now
            )
            projectRepository.upsertProject(copy)
            val index = readIndex()
            val oldMeta = index.metas.firstOrNull { it.projectId == project.id }
            val newMeta = ProjectMetaDto(
                projectId = copy.id,
                status = ProjectLifecycleStatus.DRAFT.name,
                categoryLabel = oldMeta?.categoryLabel ?: copy.type.labelAr,
                hasMissingAssets = oldMeta?.hasMissingAssets ?: false,
                sessionNotes = oldMeta?.sessionNotes.orEmpty()
            )
            val next = index.copy(metas = index.metas + newMeta)
            writeIndex(next)
            emitAll(next)
            AppResult.Success(copy)
        }

    /**
     * Deletes ONLY the project metadata/snapshots from Vidiohatak.
     * NEVER deletes the user's original media files (videos/photos/audio).
     */
    suspend fun deleteProjectOnly(projectId: String) = withContext(Dispatchers.IO) {
        projectRepository.deleteProject(projectId)
        val index = readIndex()
        val next = index.copy(
            metas = index.metas.filterNot { it.projectId == projectId },
            versions = index.versions.filterNot { it.projectId == projectId },
            comments = index.comments.filterNot { it.projectId == projectId },
            suggestions = index.suggestions.filterNot { it.projectId == projectId }
        )
        writeIndex(next)
        emitAll(next)
    }

    suspend fun relinkProjectSource(project: StudioProject, newUri: String): StudioProject =
        withContext(Dispatchers.IO) {
            val updated = project.copy(sourceUri = newUri, updatedAtMs = System.currentTimeMillis())
            projectRepository.upsertProject(updated)
            val index = readIndex()
            val metas = upsertMetaInList(index.metas, project.id) {
                it.copy(hasMissingAssets = !isAssetAccessible(newUri))
            }
            val next = index.copy(metas = metas)
            writeIndex(next)
            emitAll(next)
            updated
        }

    suspend fun saveVersionSnapshot(
        project: StudioProject,
        versionTag: String,
        summaryNotes: String
    ): ProjectVersionSnapshot = withContext(Dispatchers.IO) {
        val index = readIndex()
        val existingCount = index.versions.count { it.projectId == project.id }
        val tag = versionTag.trim().ifBlank { "v${existingCount + 1}" }
        val snapshot = ProjectVersionSnapshot(
            id = UUID.randomUUID().toString(),
            projectId = project.id,
            versionTag = tag,
            summaryNotes = summaryNotes.trim().ifBlank { project.notes.ifBlank { "نسخة محفوظة" } },
            sourceUri = project.sourceUri,
            outputUri = project.outputUri,
            metadataJson = project.metadataJson,
            createdAtMs = System.currentTimeMillis()
        )
        val next = index.copy(
            versions = index.versions + ProjectVersionDto(
                id = snapshot.id,
                projectId = snapshot.projectId,
                versionTag = snapshot.versionTag,
                summaryNotes = snapshot.summaryNotes,
                sourceUri = snapshot.sourceUri,
                outputUri = snapshot.outputUri,
                metadataJson = snapshot.metadataJson,
                createdAtMs = snapshot.createdAtMs
            )
        )
        writeIndex(next)
        emitAll(next)
        snapshot
    }

    fun compareVersions(
        older: ProjectVersionSnapshot,
        newer: ProjectVersionSnapshot
    ): VersionDiffSummary {
        val diffs = mutableListOf<String>()
        if (older.versionTag != newer.versionTag) {
            diffs.add("الوسم: من «${older.versionTag}» إلى «${newer.versionTag}»")
        }
        if (older.summaryNotes != newer.summaryNotes) {
            diffs.add("الملاحظات: تغير الوصف من «${older.summaryNotes.take(40)}» إلى «${newer.summaryNotes.take(40)}»")
        }
        if (older.sourceUri != newer.sourceUri) {
            diffs.add("ملف المصدر: تم تحديث مسار المصدر")
        }
        if (older.outputUri != newer.outputUri) {
            diffs.add("ملف المخرجات: ${if (newer.outputUri != null) "تم توليد مخرج جديد" else "تغيّر مسار الإخراج"}")
        }
        if (older.metadataJson != newer.metadataJson) {
            diffs.add("الإعدادات والمعاملات: تغيرت بيانات الضبط (${older.metadataJson.length} -> ${newer.metadataJson.length} حرف)")
        }
        if (diffs.isEmpty()) {
            diffs.add("لا توجد فروقات مسجلة في البيانات بين النسختين.")
        }
        return VersionDiffSummary(
            projectId = newer.projectId,
            olderVersion = older,
            newerVersion = newer,
            changes = diffs
        )
    }

    /**
     * Restores a previous version non-destructively by creating a duplicated project copy
     * unless the user explicitly chooses to replace the active project's state.
     */
    suspend fun restoreVersionNonDestructive(
        currentProject: StudioProject,
        snapshot: ProjectVersionSnapshot,
        createNewCopy: Boolean = true
    ): AppResult<StudioProject> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val restored = if (createNewCopy) {
            currentProject.copy(
                id = UUID.randomUUID().toString(),
                name = "${currentProject.name} (${snapshot.versionTag})",
                sourceUri = snapshot.sourceUri,
                outputUri = snapshot.outputUri,
                notes = snapshot.summaryNotes,
                metadataJson = snapshot.metadataJson,
                createdAtMs = now,
                updatedAtMs = now
            )
        } else {
            currentProject.copy(
                sourceUri = snapshot.sourceUri,
                outputUri = snapshot.outputUri,
                notes = snapshot.summaryNotes,
                metadataJson = snapshot.metadataJson,
                updatedAtMs = now
            )
        }
        projectRepository.upsertProject(restored)
        AppResult.Success(restored)
    }

    suspend fun addComment(
        projectId: String,
        author: String,
        timestampMs: Long,
        text: String
    ): CollaborationComment = withContext(Dispatchers.IO) {
        val comment = CollaborationComment(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            author = author.trim().ifBlank { "مراجع" },
            timestampMs = timestampMs.coerceAtLeast(0L),
            text = text.trim()
        )
        val index = readIndex()
        val next = index.copy(
            comments = index.comments + CollaborationCommentDto(
                id = comment.id,
                projectId = comment.projectId,
                author = comment.author,
                timestampMs = comment.timestampMs,
                text = comment.text,
                createdAtMs = comment.createdAtMs
            )
        )
        writeIndex(next)
        emitAll(next)
        comment
    }

    suspend fun deleteComment(commentId: String) = withContext(Dispatchers.IO) {
        val index = readIndex()
        val next = index.copy(comments = index.comments.filterNot { it.id == commentId })
        writeIndex(next)
        emitAll(next)
    }

    suspend fun addSuggestion(
        projectId: String,
        author: String,
        timestampMs: Long,
        proposal: String
    ): CollaborationSuggestion = withContext(Dispatchers.IO) {
        val item = CollaborationSuggestion(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            author = author.trim().ifBlank { "عضو فريق" },
            timestampMs = timestampMs.coerceAtLeast(0L),
            proposal = proposal.trim()
        )
        val index = readIndex()
        val next = index.copy(
            suggestions = index.suggestions + CollaborationSuggestionDto(
                id = item.id,
                projectId = item.projectId,
                author = item.author,
                timestampMs = item.timestampMs,
                proposal = item.proposal,
                status = item.status.name,
                createdAtMs = item.createdAtMs
            )
        )
        writeIndex(next)
        emitAll(next)
        item
    }

    suspend fun setSuggestionStatus(suggestionId: String, status: SuggestionStatus) = withContext(Dispatchers.IO) {
        val index = readIndex()
        val next = index.copy(
            suggestions = index.suggestions.map {
                if (it.id == suggestionId) it.copy(status = status.name) else it
            }
        )
        writeIndex(next)
        emitAll(next)
    }

    suspend fun packageProjectBundle(project: StudioProject): AppResult<PackagedProjectOutcome> =
        withContext(Dispatchers.IO) {
            val warnings = mutableListOf<String>()
            var included = 0
            val zipOutFile = storageManager.createExportFile("pkg_${project.name}", "zip")

            try {
                val index = readIndex()
                val versions = index.versions.filter { it.projectId == project.id }
                val comments = index.comments.filter { it.projectId == project.id }
                val suggestions = index.suggestions.filter { it.projectId == project.id }
                val manifestJson = buildString {
                    appendLine("{")
                    appendLine("  \"projectId\": \"${project.id}\",")
                    appendLine("  \"name\": \"${project.name.replace("\"", "\\\"")}\",")
                    appendLine("  \"type\": \"${project.type.name}\",")
                    appendLine("  \"notes\": \"${project.notes.replace("\"", "\\\"")}\",")
                    appendLine("  \"versionsCount\": ${versions.size},")
                    appendLine("  \"commentsCount\": ${comments.size},")
                    appendLine("  \"suggestionsCount\": ${suggestions.size}")
                    appendLine("}")
                }

                ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOutFile))).use { zip ->
                    zip.putNextEntry(ZipEntry("project_manifest.json"))
                    zip.write(manifestJson.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()

                    if (project.metadataJson.isNotBlank()) {
                        zip.putNextEntry(ZipEntry("project_metadata.json"))
                        zip.write(project.metadataJson.toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }

                    val reviewText = buildString {
                        appendLine("تعليقات المراجعة (${comments.size}):")
                        comments.forEach { appendLine("- [${it.timestampMs}ms] ${it.author}: ${it.text}") }
                        appendLine("\nالاقتراحات (${suggestions.size}):")
                        suggestions.forEach { appendLine("- [${it.status}] ${it.author}: ${it.proposal}") }
                    }
                    zip.putNextEntry(ZipEntry("collaboration_review.txt"))
                    zip.write(reviewText.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()

                    listOf("source" to project.sourceUri, "output" to project.outputUri).forEach { (role, uriStr) ->
                        if (uriStr.isNullOrBlank()) return@forEach
                        val copied = copyUriIntoZip(zip, role, uriStr)
                        if (copied) {
                            included++
                        } else {
                            warnings.add("تعذر تضمين ملف ($role): غير متاح أو مفقود")
                        }
                    }
                }
                AppResult.Success(PackagedProjectOutcome(zipOutFile, included, warnings))
            } catch (t: Throwable) {
                runCatching { zipOutFile.delete() }
                AppResult.Error("تعذر تجميع حزمة المشروع: ${t.localizedMessage}", t)
            }
        }

    private fun copyUriIntoZip(zip: ZipOutputStream, role: String, uriStr: String): Boolean {
        return runCatching {
            val uri = Uri.parse(uriStr)
            if (uri.scheme.isNullOrBlank() || uri.scheme == "file") {
                val file = File(uri.path ?: uriStr)
                if (!file.exists() || file.length() <= 0L) return false
                zip.putNextEntry(ZipEntry("assets/${role}_${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                true
            } else {
                val ext = context.contentResolver.getType(uri)?.substringAfterLast('/')?.take(6) ?: "bin"
                context.contentResolver.openInputStream(uri)?.use { input ->
                    zip.putNextEntry(ZipEntry("assets/${role}_media.$ext"))
                    input.copyTo(zip)
                    zip.closeEntry()
                    true
                } ?: false
            }
        }.getOrDefault(false)
    }

    private fun isAssetAccessible(uriStr: String?): Boolean {
        if (uriStr.isNullOrBlank()) return true
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return false
        if (uri.scheme.isNullOrBlank() || uri.scheme == "file") {
            val file = File(uri.path ?: uriStr)
            return file.exists() && file.length() > 0L
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun upsertMetaInList(
        list: List<ProjectMetaDto>,
        projectId: String,
        transform: (ProjectMetaDto) -> ProjectMetaDto
    ): List<ProjectMetaDto> {
        val exists = list.any { it.projectId == projectId }
        return if (exists) {
            list.map { if (it.projectId == projectId) transform(it) else it }
        } else {
            list + transform(ProjectMetaDto(projectId = projectId))
        }
    }

    private fun readIndex(): ProjectWorkspaceIndexDto {
        if (!indexFile.exists()) return ProjectWorkspaceIndexDto()
        return runCatching {
            indexAdapter.fromJson(indexFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: ProjectWorkspaceIndexDto()
    }

    private fun writeIndex(index: ProjectWorkspaceIndexDto) {
        indexFile.writeText(indexAdapter.toJson(index), Charsets.UTF_8)
    }

    private fun emitAll(index: ProjectWorkspaceIndexDto) {
        _extendedMeta.value = index.metas.associate { dto ->
            dto.projectId to ProjectExtendedMeta(
                projectId = dto.projectId,
                status = runCatching { ProjectLifecycleStatus.valueOf(dto.status) }.getOrDefault(ProjectLifecycleStatus.DRAFT),
                categoryLabel = dto.categoryLabel,
                isArchived = dto.isArchived,
                hasMissingAssets = dto.hasMissingAssets,
                sessionNotes = dto.sessionNotes
            )
        }
        _versionsByProject.value = index.versions.map {
            ProjectVersionSnapshot(
                id = it.id,
                projectId = it.projectId,
                versionTag = it.versionTag,
                summaryNotes = it.summaryNotes,
                sourceUri = it.sourceUri,
                outputUri = it.outputUri,
                metadataJson = it.metadataJson,
                createdAtMs = it.createdAtMs
            )
        }.groupBy { it.projectId }.mapValues { (_, list) -> list.sortedByDescending { it.createdAtMs } }

        _commentsByProject.value = index.comments.map {
            CollaborationComment(
                id = it.id,
                projectId = it.projectId,
                author = it.author,
                timestampMs = it.timestampMs,
                text = it.text,
                createdAtMs = it.createdAtMs
            )
        }.groupBy { it.projectId }.mapValues { (_, list) -> list.sortedBy { it.timestampMs } }

        _suggestionsByProject.value = index.suggestions.map {
            CollaborationSuggestion(
                id = it.id,
                projectId = it.projectId,
                author = it.author,
                timestampMs = it.timestampMs,
                proposal = it.proposal,
                status = runCatching { SuggestionStatus.valueOf(it.status) }.getOrDefault(SuggestionStatus.PENDING),
                createdAtMs = it.createdAtMs
            )
        }.groupBy { it.projectId }.mapValues { (_, list) -> list.sortedByDescending { it.createdAtMs } }
    }
}
