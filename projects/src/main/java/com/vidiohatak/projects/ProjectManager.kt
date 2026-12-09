package com.vidiohatak.projects

import com.vidiohatak.domain.ProjectRepository
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.StudioProject
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ProjectManager(
    private val repository: ProjectRepository
) {
    val projects: Flow<List<StudioProject>> = repository.projects

    suspend fun createProject(
        name: String,
        type: ProjectType,
        sourceUri: String? = null,
        outputUri: String? = null,
        notes: String = ""
    ): StudioProject {
        val now = System.currentTimeMillis()
        val project = StudioProject(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { type.labelAr },
            type = type,
            sourceUri = sourceUri,
            outputUri = outputUri,
            notes = notes.trim(),
            createdAtMs = now,
            updatedAtMs = now
        )
        repository.upsertProject(project)
        return project
    }

    suspend fun updateProject(project: StudioProject) {
        repository.upsertProject(project.copy(updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun deleteProject(id: String) = repository.deleteProject(id)
}
