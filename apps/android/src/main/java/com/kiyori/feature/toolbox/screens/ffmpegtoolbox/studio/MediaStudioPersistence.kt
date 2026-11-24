package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class ProjectListResult(
    val projects: List<ProjectSummary>,
    val corrupted: List<CorruptedProjectInfo>,
)

internal sealed interface ProjectLoadResult {
    data class Success(val project: MediaProject, val recoveredFromBackup: Boolean = false, val migratedFromVersion: Int? = null) : ProjectLoadResult
    data object NotFound : ProjectLoadResult
    data class Corrupted(val info: CorruptedProjectInfo) : ProjectLoadResult
}

internal class MediaStudioPersistence(private val projectsDir: File) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private val lastSavedRevisions = HashMap<String, Long>()
    private val tombstones = HashSet<String>()

    fun listProjectsWithDiagnostics(): ProjectListResult = synchronized(lock) {
        if (!projectsDir.isDirectory) return ProjectListResult(emptyList(), emptyList())
        val summaries = mutableListOf<ProjectSummary>()
        val corrupted = mutableListOf<CorruptedProjectInfo>()

        projectsDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension == "json" && !it.name.endsWith(".tmp") && !it.name.endsWith(".bak") }
            .forEach { file ->
                val idGuess = file.nameWithoutExtension
                when (val decoded = decodeProjectFile(file)) {
                    is ProjectLoadResult.Success -> {
                        summaries += decoded.project.toSummary()
                    }
                    is ProjectLoadResult.Corrupted -> {
                        val bakFile = backupFile(idGuess)
                        if (bakFile.isFile) {
                            when (val bakDecoded = decodeProjectFile(bakFile)) {
                                is ProjectLoadResult.Success -> {
                                    summaries += bakDecoded.project.toSummary()
                                    corrupted += decoded.info.copy(hasBackup = true)
                                }
                                else -> corrupted += decoded.info.copy(hasBackup = false)
                            }
                        } else {
                            corrupted += decoded.info
                        }
                    }
                    ProjectLoadResult.NotFound -> Unit
                }
            }

        ProjectListResult(
            projects = summaries.sortedByDescending { it.updatedAtMs },
            corrupted = corrupted.sortedBy { it.fileName },
        )
    }

    fun listProjects(): List<ProjectSummary> = listProjectsWithDiagnostics().projects

    fun loadProjectDetailed(id: String): ProjectLoadResult = synchronized(lock) {
        val file = projectFile(id)
        val bak = backupFile(id)
        if (!file.isFile && !bak.isFile) return ProjectLoadResult.NotFound

        if (file.isFile) {
            val primary = decodeProjectFile(file)
            if (primary is ProjectLoadResult.Success) {
                tombstones.remove(primary.project.id)
                lastSavedRevisions[primary.project.id] = maxOf(lastSavedRevisions[primary.project.id] ?: -1L, primary.project.revision)
                return primary
            }
            if (bak.isFile) {
                val recovered = decodeProjectFile(bak)
                if (recovered is ProjectLoadResult.Success) {
                    return recovered.copy(recoveredFromBackup = true)
                }
            }
            return primary
        }

        // Primary missing but backup exists
        val recovered = decodeProjectFile(bak)
        return if (recovered is ProjectLoadResult.Success) {
            recovered.copy(recoveredFromBackup = true)
        } else {
            ProjectLoadResult.NotFound
        }
    }

    fun loadProject(id: String): MediaProject? = when (val res = loadProjectDetailed(id)) {
        is ProjectLoadResult.Success -> res.project
        else -> null
    }

    /**
     * Atomically saves [project] with monotonic revision guard, tombstone rejection, fsync,
     * backup preservation (.json.bak), and atomic rename. Never silently overwrites newer revisions
     * or resurrects deleted drafts (fixes F14 & F15).
     */
    fun saveProject(project: MediaProject, force: Boolean = false): Boolean = synchronized(lock) {
        if (!force && project.id in tombstones) {
            return false
        }
        val prevRev = lastSavedRevisions[project.id]
        if (!force && prevRev != null && project.revision < prevRev) {
            return false
        }
        if (force) {
            tombstones.remove(project.id)
        }

        if (!projectsDir.isDirectory && !projectsDir.mkdirs()) {
            error("无法创建草稿存储目录：${projectsDir.absolutePath}")
        }

        val normalized = project.copy(schemaVersion = CURRENT_PROJECT_SCHEMA_VERSION)
        val target = projectFile(normalized.id)
        val bak = backupFile(normalized.id)
        val tmp = File(projectsDir, "${safeProjectId(normalized.id)}.json.tmp")
        val encoded = json.encodeToString(MediaProject.serializer(), normalized)

        // Write and fsync temporary file first
        FileOutputStream(tmp).use { fos ->
            fos.write(encoded.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }

        // Preserve last known good snapshot before atomic swap
        if (target.isFile && target.length() > 0L) {
            runCatching {
                Files.copy(target.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }

        // Atomic move to target; throw visibly if rename fails instead of silently truncating target
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (moveErr: Exception) {
                runCatching { tmp.delete() }
                throw IllegalStateException("原子保存工程失败：${moveErr.message}", moveErr)
            }
        }

        lastSavedRevisions[normalized.id] = normalized.revision
        true
    }

    fun deleteProject(id: String): Boolean = synchronized(lock) {
        tombstones.add(id)
        lastSavedRevisions.remove(id)
        val file = projectFile(id)
        val bak = backupFile(id)
        val tmp = File(projectsDir, "${safeProjectId(id)}.json.tmp")
        val deletedMain = if (file.exists()) file.delete() else false
        if (bak.exists()) bak.delete()
        if (tmp.exists()) tmp.delete()
        deletedMain
    }

    fun restoreFromBackup(id: String): MediaProject? = synchronized(lock) {
        val bak = backupFile(id)
        if (!bak.isFile) return null
        val decoded = decodeProjectFile(bak) as? ProjectLoadResult.Success ?: return null
        tombstones.remove(decoded.project.id)
        saveProject(decoded.project, force = true)
        decoded.project
    }

    fun markTombstone(id: String) = synchronized(lock) {
        tombstones.add(id)
    }

    fun clearTombstone(id: String) = synchronized(lock) {
        tombstones.remove(id)
    }

    private fun decodeProjectFile(file: File): ProjectLoadResult {
        val idGuess = file.nameWithoutExtension.removeSuffix(".json")
        return try {
            val raw = file.readText(Charsets.UTF_8)
            val parsedElement = json.parseToJsonElement(raw).jsonObject
            val detectedVersion = parsedElement["schemaVersion"]?.jsonPrimitive?.intOrNull ?: 1
            val migratedJson = migrateIfNeeded(parsedElement, detectedVersion)
            val decoded = json.decodeFromString(MediaProject.serializer(), migratedJson.toString())
                .copy(schemaVersion = CURRENT_PROJECT_SCHEMA_VERSION)
            ProjectLoadResult.Success(
                project = decoded,
                migratedFromVersion = if (detectedVersion < CURRENT_PROJECT_SCHEMA_VERSION) detectedVersion else null,
            )
        } catch (err: Exception) {
            ProjectLoadResult.Corrupted(
                CorruptedProjectInfo(
                    id = idGuess,
                    fileName = file.name,
                    filePath = file.absolutePath,
                    reason = err.message ?: err.javaClass.simpleName,
                    hasBackup = backupFile(idGuess).isFile,
                ),
            )
        }
    }

    /** Explicit schema v1 -> v2 migration preserving all legacy fields safely. */
    private fun migrateIfNeeded(root: JsonObject, fromVersion: Int): JsonObject {
        if (fromVersion >= CURRENT_PROJECT_SCHEMA_VERSION) return root
        val mutable = root.toMutableMap()
        mutable["schemaVersion"] = JsonPrimitive(CURRENT_PROJECT_SCHEMA_VERSION)
        if (!mutable.containsKey("revision")) {
            mutable["revision"] = JsonPrimitive(0L)
        }
        return JsonObject(mutable)
    }

    private fun projectFile(id: String): File = File(projectsDir, "${safeProjectId(id)}.json")
    private fun backupFile(id: String): File = File(projectsDir, "${safeProjectId(id)}.json.bak")

    private fun safeProjectId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "proj" }
}

internal fun MediaProject.toSummary(): ProjectSummary {
    val missingCount = (
        videoClips.map { it.sourcePath } +
            overlayClips.map { it.sourcePath } +
            audioClips.map { it.sourcePath }
        ).distinct().count { path -> path.isNotBlank() && !File(path).isFile }

    return ProjectSummary(
        id = id,
        name = name,
        updatedAtMs = updatedAtMs,
        clipCount = videoClips.size + audioClips.size,
        durationMs = totalDurationMs,
        canvasAspect = canvasAspect,
        coverPath = videoClips.firstOrNull { File(it.sourcePath).isFile }?.sourcePath ?: videoClips.firstOrNull()?.sourcePath,
        revision = revision,
        missingAssetCount = missingCount,
    )
}
