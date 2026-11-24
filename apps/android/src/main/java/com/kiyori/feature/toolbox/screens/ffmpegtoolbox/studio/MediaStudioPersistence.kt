package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.io.File
import kotlinx.serialization.json.Json

internal class MediaStudioPersistence(private val projectsDir: File) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()

    fun listProjects(): List<ProjectSummary> = synchronized(lock) {
        if (!projectsDir.isDirectory) return emptyList()
        projectsDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension == "json" && !it.name.endsWith(".tmp") }
            .mapNotNull { file ->
                runCatching {
                    val project = json.decodeFromString(MediaProject.serializer(), file.readText(Charsets.UTF_8))
                    project.toSummary()
                }.getOrNull()
            }
            .sortedByDescending { it.updatedAtMs }
    }

    fun loadProject(id: String): MediaProject? = synchronized(lock) {
        val file = projectFile(id)
        if (!file.isFile) return null
        runCatching {
            json.decodeFromString(MediaProject.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun saveProject(project: MediaProject) = synchronized(lock) {
        if (!projectsDir.isDirectory) projectsDir.mkdirs()
        val target = projectFile(project.id)
        val tmp = File(projectsDir, "${safeProjectId(project.id)}.json.tmp")
        val encoded = json.encodeToString(MediaProject.serializer(), project)
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun deleteProject(id: String): Boolean = synchronized(lock) {
        val file = projectFile(id)
        if (!file.exists()) return false
        file.delete()
    }

    private fun projectFile(id: String): File = File(projectsDir, "${safeProjectId(id)}.json")

    private fun safeProjectId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "proj" }
}

internal fun MediaProject.toSummary(): ProjectSummary = ProjectSummary(
    id = id,
    name = name,
    updatedAtMs = updatedAtMs,
    clipCount = videoClips.size + audioClips.size,
    durationMs = totalDurationMs,
    canvasAspect = canvasAspect,
    coverPath = videoClips.firstOrNull()?.sourcePath,
)
