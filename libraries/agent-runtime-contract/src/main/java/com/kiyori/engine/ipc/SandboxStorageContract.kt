package com.kiyori.engine.ipc

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/**
 * Shared non-secret IPC contract for inspecting, rescuing, and cleaning isolated companion
 * runtime sandbox directories (Codex & Antigravity).
 *
 * Security invariants:
 * - Only explicit allowlisted non-credential buckets may ever be scanned, exported, or deleted.
 * - Credentials (`codex_home/`, `antigravity_identity.json`, `official/` auth configs) are NEVER
 *   included in any bucket root and cannot be reached through `..` or symlink traversal.
 * - Relative paths exposed over IPC contain NO companion private root prefix.
 * - Active session directories (`inUse`) are reported for visibility and protected from deletion.
 */
object SandboxStorageContract {
    const val CAPABILITY_SANDBOX_STORAGE: String = "sandbox_storage_v1"

    const val MAX_FILES_LISTED: Int = 200
    const val MAX_SCAN_DEPTH: Int = 12
    const val MAX_SCAN_ENTRIES: Int = 10_000
    const val MAX_RELATIVE_PATH_LENGTH: Int = 512
    const val MAX_EXPORT_FILE_BYTES: Long = 32L * 1024L * 1024L

    const val DEFAULT_TEMP_RETENTION_MS: Long = 24L * 60L * 60L * 1000L
    const val DEFAULT_WORKSPACE_RETENTION_MS: Long = 7L * 24L * 60L * 60L * 1000L

    // Antigravity allowlisted non-credential buckets
    const val BUCKET_AGY_SESSIONS: String = "session_workspaces"
    const val BUCKET_AGY_BRAIN: String = "brain_artifacts"
    const val BUCKET_AGY_TEMP: String = "temp_cache"

    // Codex allowlisted non-credential buckets
    const val BUCKET_CODEX_WORK: String = "sandbox_work"
    const val BUCKET_CODEX_TEMP: String = "temp_files"
    const val BUCKET_CODEX_PROBE: String = "probe_cache"

    private val safeBucketIdRegex = Regex("^[a-z0-9_]{1,48}$")

    fun isValidBucketId(bucketId: String): Boolean = safeBucketIdRegex.matches(bucketId)

    /**
     * Validates a relative path within a bucket:
     * - Must be non-empty, bounded length, no control chars, no leading/trailing slash, no `\`.
     * - Every segment must be non-empty and not `.` or `..`.
     */
    fun isSafeRelativePath(relativePath: String): Boolean {
        if (relativePath.isEmpty() || relativePath.length > MAX_RELATIVE_PATH_LENGTH) return false
        if (relativePath.startsWith("/") || relativePath.endsWith("/") || relativePath.contains('\\')) return false
        if (relativePath.any { it.isISOControl() }) return false
        val segments = relativePath.split('/')
        return segments.isNotEmpty() && segments.all { it.isNotEmpty() && it != "." && it != ".." }
    }

    fun encodeSnapshot(snapshot: SandboxStorageSnapshot): String {
        val root = JSONObject()
        root.put("runtimeId", snapshot.runtimeId)
        root.put("totalBytes", snapshot.totalBytes)
        root.put("totalFiles", snapshot.totalFiles)
        root.put("cleanableBytes", snapshot.cleanableBytes)
        root.put("activeSessionProtected", snapshot.activeSessionProtected)
        root.put("truncatedFiles", snapshot.truncatedFiles)
        root.put("inspectedAtMillis", snapshot.inspectedAtMillis)
        val bucketsArr = JSONArray()
        snapshot.buckets.forEach { b ->
            bucketsArr.put(
                JSONObject()
                    .put("bucketId", b.bucketId)
                    .put("label", b.label)
                    .put("description", b.description)
                    .put("bytes", b.bytes)
                    .put("fileCount", b.fileCount)
                    .put("cleanable", b.cleanable)
                    .put("inUse", b.inUse),
            )
        }
        root.put("buckets", bucketsArr)
        val filesArr = JSONArray()
        snapshot.files.forEach { f ->
            filesArr.put(
                JSONObject()
                    .put("bucketId", f.bucketId)
                    .put("relativePath", f.relativePath)
                    .put("displayName", f.displayName)
                    .put("sizeBytes", f.sizeBytes)
                    .put("lastModifiedMs", f.lastModifiedMs)
                    .put("inUse", f.inUse),
            )
        }
        root.put("files", filesArr)
        return root.toString()
    }

    fun decodeSnapshot(json: String): SandboxStorageSnapshot? = runCatching {
        val root = JSONObject(json)
        val runtimeId = root.optString("runtimeId").trim()
        if (runtimeId.isEmpty()) return null
        val bucketsJson = root.optJSONArray("buckets") ?: JSONArray()
        val buckets = buildList {
            for (i in 0 until bucketsJson.length()) {
                val obj = bucketsJson.optJSONObject(i) ?: continue
                val bucketId = obj.optString("bucketId").trim()
                if (!isValidBucketId(bucketId)) continue
                add(
                    SandboxBucketSummary(
                        bucketId = bucketId,
                        label = obj.optString("label").ifBlank { bucketId },
                        description = obj.optString("description"),
                        bytes = obj.optLong("bytes").coerceAtLeast(0L),
                        fileCount = obj.optInt("fileCount").coerceAtLeast(0),
                        cleanable = obj.optBoolean("cleanable", true),
                        inUse = obj.optBoolean("inUse", false),
                    ),
                )
            }
        }
        val filesJson = root.optJSONArray("files") ?: JSONArray()
        val files = buildList {
            for (i in 0 until minOf(filesJson.length(), MAX_FILES_LISTED)) {
                val obj = filesJson.optJSONObject(i) ?: continue
                val bucketId = obj.optString("bucketId").trim()
                val relPath = obj.optString("relativePath").trim()
                if (!isValidBucketId(bucketId) || !isSafeRelativePath(relPath)) continue
                add(
                    SandboxFileEntry(
                        bucketId = bucketId,
                        relativePath = relPath,
                        displayName = obj.optString("displayName").ifBlank { relPath.substringAfterLast('/') },
                        sizeBytes = obj.optLong("sizeBytes").coerceAtLeast(0L),
                        lastModifiedMs = obj.optLong("lastModifiedMs").coerceAtLeast(0L),
                        inUse = obj.optBoolean("inUse", false),
                    ),
                )
            }
        }
        SandboxStorageSnapshot(
            runtimeId = runtimeId,
            totalBytes = root.optLong("totalBytes").coerceAtLeast(0L),
            totalFiles = root.optInt("totalFiles").coerceAtLeast(0),
            cleanableBytes = root.optLong("cleanableBytes").coerceAtLeast(0L),
            activeSessionProtected = root.optBoolean("activeSessionProtected", false),
            truncatedFiles = root.optBoolean("truncatedFiles", false),
            buckets = buckets,
            files = files,
            inspectedAtMillis = root.optLong("inspectedAtMillis").coerceAtLeast(0L),
        )
    }.getOrNull()

    fun encodeBucketIds(bucketIds: Collection<String>): String =
        JSONArray().apply { bucketIds.filter(::isValidBucketId).distinct().forEach(::put) }.toString()

    fun decodeBucketIds(json: String?): Set<String> {
        if (json.isNullOrBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(json)
            buildSet {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i).trim()
                    if (isValidBucketId(id)) add(id)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun encodeCleanupResult(result: SandboxCleanupResult): String =
        JSONObject()
            .put("accepted", result.accepted)
            .put("errorCode", result.errorCode)
            .put("deletedFiles", result.deletedFiles)
            .put("freedBytes", result.freedBytes)
            .put("skippedInUseFiles", result.skippedInUseFiles)
            .put("skippedErrors", result.skippedErrors)
            .toString()

    fun decodeCleanupResult(json: String): SandboxCleanupResult? = runCatching {
        val root = JSONObject(json)
        SandboxCleanupResult(
            accepted = root.optBoolean("accepted", false),
            errorCode = root.optString("errorCode").takeIf { it.isNotBlank() && !root.isNull("errorCode") },
            deletedFiles = root.optInt("deletedFiles").coerceAtLeast(0),
            freedBytes = root.optLong("freedBytes").coerceAtLeast(0L),
            skippedInUseFiles = root.optInt("skippedInUseFiles").coerceAtLeast(0),
            skippedErrors = root.optInt("skippedErrors").coerceAtLeast(0),
        )
    }.getOrNull()
}

data class SandboxBucketSummary(
    val bucketId: String,
    val label: String,
    val description: String,
    val bytes: Long,
    val fileCount: Int,
    val cleanable: Boolean = true,
    val inUse: Boolean = false,
)

data class SandboxFileEntry(
    val bucketId: String,
    val relativePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val inUse: Boolean = false,
)

data class SandboxStorageSnapshot(
    val runtimeId: String,
    val totalBytes: Long,
    val totalFiles: Int,
    val cleanableBytes: Long,
    val activeSessionProtected: Boolean,
    val truncatedFiles: Boolean,
    val buckets: List<SandboxBucketSummary>,
    val files: List<SandboxFileEntry>,
    val inspectedAtMillis: Long,
)

data class SandboxCleanupResult(
    val accepted: Boolean,
    val errorCode: String? = null,
    val deletedFiles: Int = 0,
    val freedBytes: Long = 0L,
    val skippedInUseFiles: Int = 0,
    val skippedErrors: Int = 0,
)

/**
 * Defines a single concrete directory root belonging to a logical sandbox bucket.
 *
 * When a bucket spans multiple roots (e.g. multiple Codex partitions' `work/` dirs or Antigravity's
 * per-session `empty-workspace/` dirs), [prefix] disambiguates each root in relative paths while
 * keeping paths strictly opaque and free of host absolute prefixes.
 */
data class SandboxBucketRoot(
    val rootDir: File,
    val prefix: String = "",
    val inUse: Boolean = false,
)

data class SandboxBucketSpec(
    val bucketId: String,
    val label: String,
    val description: String,
    val listUserFiles: Boolean,
    val defaultRetentionMs: Long,
    val roots: List<SandboxBucketRoot>,
)

/**
 * Shared, symlink-safe filesystem engine for companion sandbox inspection, file resolution, and
 * cleanup. Operates strictly within declared [SandboxBucketSpec] roots.
 */
object SandboxStorageEngine {
    fun inspect(
        runtimeId: String,
        specs: List<SandboxBucketSpec>,
        clockMillis: () -> Long = System::currentTimeMillis,
    ): SandboxStorageSnapshot {
        val now = clockMillis()
        var totalBytes = 0L
        var totalFiles = 0
        var cleanableBytes = 0L
        var anyInUse = false
        var scannedEntries = 0
        val collectedFiles = mutableListOf<SandboxFileEntry>()
        val summaries = mutableListOf<SandboxBucketSummary>()

        for (spec in specs) {
            var bucketBytes = 0L
            var bucketFiles = 0
            var bucketInUse = false
            for (bucketRoot in spec.roots) {
                if (bucketRoot.inUse) {
                    bucketInUse = true
                    anyInUse = true
                }
                val rootDir = bucketRoot.rootDir
                if (!rootDir.exists() || !rootDir.isDirectory || isSymlink(rootDir)) continue
                val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: continue
                walkNoFollow(
                    root = canonicalRoot,
                    current = canonicalRoot,
                    depth = 0,
                    budget = { scannedEntries++ < SandboxStorageContract.MAX_SCAN_ENTRIES },
                ) { file, relFromRoot ->
                    val size = file.length().coerceAtLeast(0L)
                    bucketBytes += size
                    bucketFiles++
                    totalBytes += size
                    totalFiles++
                    if (!bucketRoot.inUse) {
                        cleanableBytes += size
                    }
                    if (spec.listUserFiles) {
                        val combinedRel = if (bucketRoot.prefix.isBlank()) {
                            relFromRoot
                        } else {
                            "${bucketRoot.prefix.trimEnd('/')}/$relFromRoot"
                        }
                        if (SandboxStorageContract.isSafeRelativePath(combinedRel)) {
                            collectedFiles.add(
                                SandboxFileEntry(
                                    bucketId = spec.bucketId,
                                    relativePath = combinedRel,
                                    displayName = file.name,
                                    sizeBytes = size,
                                    lastModifiedMs = file.lastModified().coerceAtLeast(0L),
                                    inUse = bucketRoot.inUse,
                                ),
                            )
                        }
                    }
                }
            }
            summaries.add(
                SandboxBucketSummary(
                    bucketId = spec.bucketId,
                    label = spec.label,
                    description = spec.description,
                    bytes = bucketBytes,
                    fileCount = bucketFiles,
                    cleanable = bucketBytes > 0L && (!bucketInUse || spec.roots.any { !it.inUse }),
                    inUse = bucketInUse,
                ),
            )
        }

        collectedFiles.sortByDescending { it.lastModifiedMs }
        val truncated = collectedFiles.size > SandboxStorageContract.MAX_FILES_LISTED
        val boundedFiles = if (truncated) {
            collectedFiles.take(SandboxStorageContract.MAX_FILES_LISTED)
        } else {
            collectedFiles
        }
        return SandboxStorageSnapshot(
            runtimeId = runtimeId,
            totalBytes = totalBytes,
            totalFiles = totalFiles,
            cleanableBytes = cleanableBytes,
            activeSessionProtected = anyInUse,
            truncatedFiles = truncated,
            buckets = summaries,
            files = boundedFiles,
            inspectedAtMillis = now,
        )
    }

    /**
     * Resolves a caller-supplied `(bucketId, relativePath)` to a verified non-symlink regular file
     * strictly inside one of the allowlisted [SandboxBucketSpec] roots.
     */
    fun resolveRegularFile(
        specs: List<SandboxBucketSpec>,
        bucketId: String,
        relativePath: String,
        allowInUse: Boolean = true,
    ): ResolvedSandboxFile? {
        if (!SandboxStorageContract.isValidBucketId(bucketId)) return null
        if (!SandboxStorageContract.isSafeRelativePath(relativePath)) return null
        val spec = specs.firstOrNull { it.bucketId == bucketId } ?: return null
        for (bucketRoot in spec.roots) {
            val relUnderRoot = stripPrefix(relativePath, bucketRoot.prefix) ?: continue
            if (!SandboxStorageContract.isSafeRelativePath(relUnderRoot)) continue
            if (!allowInUse && bucketRoot.inUse) {
                return ResolvedSandboxFile(file = null, inUse = true)
            }
            val rootDir = bucketRoot.rootDir
            if (!rootDir.exists() || !rootDir.isDirectory || isSymlink(rootDir)) continue
            val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: continue
            var cursor = canonicalRoot
            var safe = true
            for (segment in relUnderRoot.split('/')) {
                cursor = File(cursor, segment)
                if (!cursor.exists() || isSymlink(cursor)) {
                    safe = false
                    break
                }
            }
            if (!safe || !cursor.isFile) continue
            val canonicalFile = runCatching { cursor.canonicalFile }.getOrNull() ?: continue
            val rootPath = canonicalRoot.toPath()
            val filePath = canonicalFile.toPath()
            if (!filePath.startsWith(rootPath) || filePath == rootPath) continue
            return ResolvedSandboxFile(file = canonicalFile, inUse = bucketRoot.inUse)
        }
        return null
    }

    fun deleteSingleFile(
        specs: List<SandboxBucketSpec>,
        bucketId: String,
        relativePath: String,
    ): SandboxCleanupResult {
        val resolved = resolveRegularFile(specs, bucketId, relativePath, allowInUse = false)
            ?: return SandboxCleanupResult(accepted = false, errorCode = "FILE_NOT_FOUND")
        if (resolved.inUse || resolved.file == null) {
            return SandboxCleanupResult(
                accepted = false,
                errorCode = "SESSION_IN_USE",
                skippedInUseFiles = 1,
            )
        }
        val target = resolved.file
        val size = target.length().coerceAtLeast(0L)
        return if (target.delete()) {
            SandboxCleanupResult(accepted = true, deletedFiles = 1, freedBytes = size)
        } else {
            SandboxCleanupResult(accepted = false, errorCode = "DELETE_FAILED", skippedErrors = 1)
        }
    }

    /**
     * Cleans files inside allowlisted buckets matching [targetBucketIds] (or all specs when empty)
     * whose lastModified is at or before `now - olderThanMs`. Active (`inUse`) roots are skipped.
     */
    fun cleanup(
        specs: List<SandboxBucketSpec>,
        targetBucketIds: Set<String>,
        olderThanMs: Long,
        clockMillis: () -> Long = System::currentTimeMillis,
    ): SandboxCleanupResult {
        val now = clockMillis()
        val cutoff = if (olderThanMs <= 0L) Long.MAX_VALUE else (now - olderThanMs)
        var deletedFiles = 0
        var freedBytes = 0L
        var skippedInUse = 0
        var skippedErrors = 0

        val selectedSpecs = if (targetBucketIds.isEmpty()) specs else specs.filter { it.bucketId in targetBucketIds }
        for (spec in selectedSpecs) {
            for (bucketRoot in spec.roots) {
                val rootDir = bucketRoot.rootDir
                if (!rootDir.exists() || !rootDir.isDirectory || isSymlink(rootDir)) continue
                val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: continue
                if (bucketRoot.inUse) {
                    walkNoFollow(canonicalRoot, canonicalRoot, 0, { true }) { _, _ -> skippedInUse++ }
                    continue
                }
                val emptyDirs = mutableListOf<File>()
                cleanDirectoryPostOrder(
                    root = canonicalRoot,
                    dir = canonicalRoot,
                    depth = 0,
                    cutoffMs = cutoff,
                    emptyDirs = emptyDirs,
                    onDeleted = { bytes ->
                        deletedFiles++
                        freedBytes += bytes
                    },
                    onError = { skippedErrors++ },
                )
                // Remove empty subdirectories inside the root, preserving the root itself.
                emptyDirs.forEach { sub ->
                    if (sub != canonicalRoot && !isSymlink(sub)) {
                        runCatching {
                            if (sub.list()?.isEmpty() == true) sub.delete()
                        }
                    }
                }
            }
        }
        return SandboxCleanupResult(
            accepted = true,
            deletedFiles = deletedFiles,
            freedBytes = freedBytes,
            skippedInUseFiles = skippedInUse,
            skippedErrors = skippedErrors,
        )
    }

    /**
     * Performs automatic idle garbage collection using each bucket's configured default retention
     * window (`24h` for temp caches, `7d` for inactive session workspaces & brain artifacts).
     */
    fun runAutomaticGc(
        specs: List<SandboxBucketSpec>,
        clockMillis: () -> Long = System::currentTimeMillis,
    ): SandboxCleanupResult {
        var deletedFiles = 0
        var freedBytes = 0L
        var skippedInUse = 0
        var skippedErrors = 0
        for (spec in specs) {
            if (spec.defaultRetentionMs <= 0L) continue
            val res = cleanup(
                specs = listOf(spec),
                targetBucketIds = setOf(spec.bucketId),
                olderThanMs = spec.defaultRetentionMs,
                clockMillis = clockMillis,
            )
            deletedFiles += res.deletedFiles
            freedBytes += res.freedBytes
            skippedInUse += res.skippedInUseFiles
            skippedErrors += res.skippedErrors
        }
        return SandboxCleanupResult(
            accepted = true,
            deletedFiles = deletedFiles,
            freedBytes = freedBytes,
            skippedInUseFiles = skippedInUse,
            skippedErrors = skippedErrors,
        )
    }

    private fun stripPrefix(relativePath: String, prefix: String): String? {
        if (prefix.isBlank()) return relativePath
        val normalized = prefix.trimEnd('/') + "/"
        return if (relativePath.startsWith(normalized)) {
            relativePath.removePrefix(normalized)
        } else {
            null
        }
    }

    private fun walkNoFollow(
        root: File,
        current: File,
        depth: Int,
        budget: () -> Boolean,
        onFile: (File, String) -> Unit,
    ) {
        if (depth > SandboxStorageContract.MAX_SCAN_DEPTH) return
        val children = current.listFiles() ?: return
        for (child in children) {
            if (!budget()) return
            if (isSymlink(child)) continue
            if (child.isDirectory) {
                walkNoFollow(root, child, depth + 1, budget, onFile)
            } else if (child.isFile) {
                val rel = runCatching { child.relativeTo(root).path.replace(File.separatorChar, '/') }.getOrNull()
                    ?: continue
                onFile(child, rel)
            }
        }
    }

    private fun cleanDirectoryPostOrder(
        root: File,
        dir: File,
        depth: Int,
        cutoffMs: Long,
        emptyDirs: MutableList<File>,
        onDeleted: (Long) -> Unit,
        onError: () -> Unit,
    ) {
        if (depth > SandboxStorageContract.MAX_SCAN_DEPTH) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (isSymlink(child)) continue
            if (child.isDirectory) {
                cleanDirectoryPostOrder(root, child, depth + 1, cutoffMs, emptyDirs, onDeleted, onError)
                emptyDirs.add(child)
            } else if (child.isFile) {
                val modified = child.lastModified()
                if (modified <= cutoffMs) {
                    val size = child.length().coerceAtLeast(0L)
                    if (child.delete()) onDeleted(size) else onError()
                }
            }
        }
    }

    private fun isSymlink(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(true)
}

data class ResolvedSandboxFile(
    val file: File?,
    val inUse: Boolean,
)
