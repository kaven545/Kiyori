package com.kiyori.engine.ipc

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/**
 * IPC 1.3 directory-level virtual filesystem contract for browsing and operating on isolated
 * companion runtime sandbox storage (Codex & Antigravity) directly inside the Kiyori file manager.
 *
 * Security invariants:
 * - Virtual root `/` exposes ONLY allowlisted non-credential [SandboxBucketSpec] directories.
 * - Credentials (`codex_home/`, `antigravity_identity.json`, `official/` auth) are unreachable.
 * - Every path segment is validated against traversal (`..`) and symlink escape.
 * - Active session roots (`inUse = true`) allow read-only browsing/copying, while mutations
 *   (write/mkdir/rename/delete) are rejected with `SESSION_IN_USE`.
 */
object SandboxFilesystemContract {
    const val CAPABILITY_SANDBOX_FS_V2: String = "sandbox_fs_v2"
    const val MAX_VIRTUAL_PATH_LENGTH: Int = 1024
    const val MAX_DIR_ENTRIES: Int = 2000
    const val MAX_FILE_OPEN_BYTES: Long = 64L * 1024L * 1024L
    // 普通 AIDL String 回包包含成功状态、字符串长度、UTF-16 内容及末尾 NUL。
    // 总预算是 4 的倍数，原始长度不超过预算时，向上对齐到 4 字节仍能放下。
    private const val MAX_DIR_REPLY_BYTES = 128 * 1024
    private const val MAX_DIR_JSON_UNITS = (MAX_DIR_REPLY_BYTES - 2 * Int.SIZE_BYTES) / Char.SIZE_BYTES - 1
    private const val TOO_LARGE = "SANDBOX_FILE_TOO_LARGE"

    fun normalizeVirtualPath(raw: String?): String? {
        if (raw == null || raw.length > MAX_VIRTUAL_PATH_LENGTH) return null
        if (raw.contains('\\') || raw.any { it.isISOControl() }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        val segments = trimmed.split('/').filter { it.isNotEmpty() }
        if (segments.any { it == "." || it == ".." }) return null
        return "/" + segments.joinToString("/")
    }

    fun encodeDirListing(listing: SandboxDirListing): String {
        if (listing.entries.size > MAX_DIR_ENTRIES || listing.path.length > MAX_DIR_JSON_UNITS ||
            (listing.errorCode?.length ?: 0) > MAX_DIR_JSON_UNITS
        ) return rejectOversizedListing(listing)

        val entries = JSONArray()
        val root = dirEnvelope(listing, entries)
        // 先扣除含空数组的完整包络，再按实际 JSON 转义结果扣每一项及分隔符。
        // 预算耗尽必须拒绝整个请求，不能让递归复制把部分目录当作完整结果。
        var remaining = MAX_DIR_JSON_UNITS - root.toString().length
        if (remaining < 0) return rejectOversizedListing(listing)
        for (entry in listing.entries) {
            if (entry.name.length > remaining) return rejectOversizedListing(listing)
            val item = JSONObject()
                .put("name", entry.name)
                .put("isDirectory", entry.isDirectory)
                .put("sizeBytes", entry.sizeBytes)
                .put("lastModifiedMs", entry.lastModifiedMs)
                .put("inUse", entry.inUse)
                .put("writable", entry.writable)
            remaining -= item.toString().length + if (entries.length() == 0) 0 else 1
            if (remaining < 0) return rejectOversizedListing(listing)
            entries.put(item)
        }
        return root.toString()
    }

    private fun dirEnvelope(listing: SandboxDirListing, entries: JSONArray): JSONObject =
        JSONObject()
            .put("accepted", listing.accepted)
            .put("path", listing.path)
            .put("errorCode", listing.errorCode)
            .put("truncated", listing.truncated)
            .put("entries", entries)

    private fun rejectOversizedListing(listing: SandboxDirListing): String {
        // epoch 校验及路径校验失败也会回显原始路径。保留已有拒绝原因，避免把超长输入原样发回。
        val code = listing.errorCode?.takeIf { !listing.accepted && it.length <= MAX_DIR_JSON_UNITS && it.isNotBlank() }
        val failure = SandboxDirListing(
            accepted = false,
            path = listing.path.takeIf { it.length <= MAX_VIRTUAL_PATH_LENGTH } ?: "/",
            errorCode = code ?: TOO_LARGE,
            truncated = listing.truncated,
        )
        val response = dirEnvelope(failure, JSONArray()).toString()
        if (response.length <= MAX_DIR_JSON_UNITS) return response
        return dirEnvelope(failure.copy(errorCode = TOO_LARGE), JSONArray()).toString()
    }

    fun decodeDirListing(json: String): SandboxDirListing? = runCatching {
        val root = JSONObject(json)
        val arr = root.optJSONArray("entries") ?: JSONArray()
        val entries = buildList {
            for (i in 0 until minOf(arr.length(), MAX_DIR_ENTRIES)) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty() || name == "." || name == ".." || '/' in name || '\\' in name) continue
                add(
                    SandboxDirEntry(
                        name = name,
                        isDirectory = obj.optBoolean("isDirectory", false),
                        sizeBytes = obj.optLong("sizeBytes").coerceAtLeast(0L),
                        lastModifiedMs = obj.optLong("lastModifiedMs").coerceAtLeast(0L),
                        inUse = obj.optBoolean("inUse", false),
                        writable = obj.optBoolean("writable", false),
                    ),
                )
            }
        }
        SandboxDirListing(
            accepted = root.optBoolean("accepted", false),
            path = root.optString("path", "/"),
            entries = entries,
            errorCode = root.optString("errorCode").takeIf { it.isNotBlank() && !root.isNull("errorCode") },
            truncated = root.optBoolean("truncated", false),
        )
    }.getOrNull()

    fun encodeStat(stat: SandboxPathStat): String =
        JSONObject()
            .put("accepted", stat.accepted)
            .put("exists", stat.exists)
            .put("path", stat.path)
            .put("isDirectory", stat.isDirectory)
            .put("sizeBytes", stat.sizeBytes)
            .put("lastModifiedMs", stat.lastModifiedMs)
            .put("inUse", stat.inUse)
            .put("writable", stat.writable)
            .put("errorCode", stat.errorCode)
            .toString()

    fun decodeStat(json: String): SandboxPathStat? = runCatching {
        val root = JSONObject(json)
        SandboxPathStat(
            accepted = root.optBoolean("accepted", false),
            exists = root.optBoolean("exists", false),
            path = root.optString("path", "/"),
            isDirectory = root.optBoolean("isDirectory", false),
            sizeBytes = root.optLong("sizeBytes").coerceAtLeast(0L),
            lastModifiedMs = root.optLong("lastModifiedMs").coerceAtLeast(0L),
            inUse = root.optBoolean("inUse", false),
            writable = root.optBoolean("writable", false),
            errorCode = root.optString("errorCode").takeIf { it.isNotBlank() && !root.isNull("errorCode") },
        )
    }.getOrNull()

    fun encodeOpResult(result: SandboxFsOpResult): String =
        JSONObject()
            .put("accepted", result.accepted)
            .put("errorCode", result.errorCode)
            .put("message", result.message)
            .toString()

    fun decodeOpResult(json: String): SandboxFsOpResult? = runCatching {
        val root = JSONObject(json)
        SandboxFsOpResult(
            accepted = root.optBoolean("accepted", false),
            errorCode = root.optString("errorCode").takeIf { it.isNotBlank() && !root.isNull("errorCode") },
            message = root.optString("message").takeIf { it.isNotBlank() && !root.isNull("message") },
        )
    }.getOrNull()
}

data class SandboxDirEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val inUse: Boolean,
    val writable: Boolean,
)

data class SandboxDirListing(
    val accepted: Boolean,
    val path: String,
    val entries: List<SandboxDirEntry> = emptyList(),
    val errorCode: String? = null,
    val truncated: Boolean = false,
)

data class SandboxPathStat(
    val accepted: Boolean,
    val exists: Boolean,
    val path: String,
    val isDirectory: Boolean = false,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val inUse: Boolean = false,
    val writable: Boolean = false,
    val errorCode: String? = null,
)

data class SandboxFsOpResult(
    val accepted: Boolean,
    val errorCode: String? = null,
    val message: String? = null,
)

/**
 * Shared virtual directory tree engine over allowlisted [SandboxBucketSpec] roots.
 */
object SandboxFilesystemEngine {

    private sealed interface VirtualNode {
        data object VirtualRoot : VirtualNode
        data class VirtualPrefixDir(
            val spec: SandboxBucketSpec,
            val prefixSegments: List<String>,
            val matchingRoots: List<SandboxBucketRoot>,
        ) : VirtualNode

        data class ConcreteMount(
            val spec: SandboxBucketSpec,
            val bucketRoot: SandboxBucketRoot,
            val canonicalRoot: File,
            val relativeSegments: List<String>,
        ) : VirtualNode
    }

    fun listDir(specs: List<SandboxBucketSpec>, rawPath: String): SandboxDirListing {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(rawPath)
            ?: return SandboxDirListing(accepted = false, path = rawPath, errorCode = "INVALID_PATH")
        return when (val node = resolveVirtualNode(specs, normalized)) {
            null -> SandboxDirListing(accepted = false, path = normalized, errorCode = "NOT_FOUND")
            VirtualNode.VirtualRoot -> {
                val entries = specs.map { spec ->
                    val latestModified = spec.roots.maxOfOrNull { r ->
                        if (r.rootDir.exists() && !isSymlink(r.rootDir)) r.rootDir.lastModified() else 0L
                    } ?: 0L
                    SandboxDirEntry(
                        name = spec.bucketId,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMs = latestModified,
                        inUse = spec.roots.any { it.inUse },
                        writable = false,
                    )
                }
                SandboxDirListing(accepted = true, path = "/", entries = entries)
            }
            is VirtualNode.VirtualPrefixDir -> {
                val depth = node.prefixSegments.size
                val childGroups = linkedMapOf<String, MutableList<SandboxBucketRoot>>()
                for (r in node.matchingRoots) {
                    val segs = prefixSegments(r.prefix)
                    if (segs.size <= depth) continue
                    val nextName = segs[depth]
                    childGroups.getOrPut(nextName) { mutableListOf() }.add(r)
                }
                val entries = childGroups.map { (name, roots) ->
                    val exactRoot = roots.firstOrNull { prefixSegments(it.prefix).size == depth + 1 }
                    val latest = roots.maxOfOrNull { r ->
                        if (r.rootDir.exists() && !isSymlink(r.rootDir)) r.rootDir.lastModified() else 0L
                    } ?: 0L
                    SandboxDirEntry(
                        name = name,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMs = latest,
                        inUse = roots.any { it.inUse },
                        writable = exactRoot != null && !exactRoot.inUse,
                    )
                }.sortedBy { it.name.lowercase() }
                SandboxDirListing(accepted = true, path = normalized, entries = entries)
            }
            is VirtualNode.ConcreteMount -> {
                val target = walkExistingNoSymlink(node.canonicalRoot, node.relativeSegments)
                    ?: return SandboxDirListing(accepted = false, path = normalized, errorCode = "NOT_FOUND")
                if (!target.isDirectory) {
                    return SandboxDirListing(accepted = false, path = normalized, errorCode = "NOT_A_DIRECTORY")
                }
                val children = target.listFiles().orEmpty()
                val collected = mutableListOf<SandboxDirEntry>()
                var truncated = false
                for (child in children) {
                    if (isSymlink(child)) continue
                    val name = child.name
                    if (name.isEmpty() || name == "." || name == "..") continue
                    if (collected.size >= SandboxFilesystemContract.MAX_DIR_ENTRIES) {
                        truncated = true
                        break
                    }
                    val isDir = child.isDirectory
                    collected.add(
                        SandboxDirEntry(
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else child.length().coerceAtLeast(0L),
                            lastModifiedMs = child.lastModified().coerceAtLeast(0L),
                            inUse = node.bucketRoot.inUse,
                            writable = !node.bucketRoot.inUse,
                        ),
                    )
                }
                SandboxDirListing(
                    accepted = true,
                    path = normalized,
                    entries = collected,
                    truncated = truncated,
                )
            }
        }
    }

    fun statPath(specs: List<SandboxBucketSpec>, rawPath: String): SandboxPathStat {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(rawPath)
            ?: return SandboxPathStat(accepted = false, exists = false, path = rawPath, errorCode = "INVALID_PATH")
        return when (val node = resolveVirtualNode(specs, normalized)) {
            null -> SandboxPathStat(accepted = true, exists = false, path = normalized)
            VirtualNode.VirtualRoot -> SandboxPathStat(
                accepted = true,
                exists = true,
                path = "/",
                isDirectory = true,
                inUse = specs.any { s -> s.roots.any { it.inUse } },
                writable = false,
            )
            is VirtualNode.VirtualPrefixDir -> SandboxPathStat(
                accepted = true,
                exists = true,
                path = normalized,
                isDirectory = true,
                lastModifiedMs = node.matchingRoots.maxOfOrNull { r ->
                    if (r.rootDir.exists() && !isSymlink(r.rootDir)) r.rootDir.lastModified() else 0L
                } ?: 0L,
                inUse = node.matchingRoots.any { it.inUse },
                writable = false,
            )
            is VirtualNode.ConcreteMount -> {
                val target = walkExistingNoSymlink(node.canonicalRoot, node.relativeSegments)
                    ?: return SandboxPathStat(accepted = true, exists = false, path = normalized)
                val isDir = target.isDirectory
                SandboxPathStat(
                    accepted = true,
                    exists = true,
                    path = normalized,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else target.length().coerceAtLeast(0L),
                    lastModifiedMs = target.lastModified().coerceAtLeast(0L),
                    inUse = node.bucketRoot.inUse,
                    writable = !node.bucketRoot.inUse,
                )
            }
        }
    }

    fun openFile(specs: List<SandboxBucketSpec>, rawPath: String, mode: String): ParcelFileDescriptor? {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(rawPath) ?: return null
        val mount = resolveVirtualNode(specs, normalized) as? VirtualNode.ConcreteMount ?: return null
        if (mount.relativeSegments.isEmpty()) return null
        return when (mode) {
            "r" -> openReadOnlyFd(mount)
            "w", "wa" -> openWritableFd(mount, append = mode == "wa")
            else -> null
        }
    }

    fun mkdir(specs: List<SandboxBucketSpec>, rawPath: String): SandboxFsOpResult {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(rawPath)
            ?: return SandboxFsOpResult(false, "INVALID_PATH", "路径无效")
        val mount = resolveVirtualNode(specs, normalized) as? VirtualNode.ConcreteMount
            ?: return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能在顶层沙箱根直接新建，请先进入具体工作目录")
        if (mount.bucketRoot.inUse) {
            return SandboxFsOpResult(false, "SESSION_IN_USE", "当前会话正在运行中，禁止修改此目录")
        }
        if (mount.relativeSegments.isEmpty()) {
            return SandboxFsOpResult(true)
        }
        val parent = resolveSafeParentForMutation(mount.canonicalRoot, mount.relativeSegments)
            ?: return SandboxFsOpResult(false, "PARENT_NOT_FOUND", "上级目录不存在或路径不安全")
        val target = File(parent, mount.relativeSegments.last())
        if (target.exists()) {
            return if (target.isDirectory && !isSymlink(target)) {
                SandboxFsOpResult(true)
            } else {
                SandboxFsOpResult(false, "ALREADY_EXISTS", "同名文件已存在")
            }
        }
        return if (target.mkdir()) {
            SandboxFsOpResult(true)
        } else {
            SandboxFsOpResult(false, "MKDIR_FAILED", "创建目录失败")
        }
    }

    fun rename(specs: List<SandboxBucketSpec>, rawFrom: String, rawTo: String): SandboxFsOpResult {
        val from = SandboxFilesystemContract.normalizeVirtualPath(rawFrom)
            ?: return SandboxFsOpResult(false, "INVALID_PATH", "源路径无效")
        val to = SandboxFilesystemContract.normalizeVirtualPath(rawTo)
            ?: return SandboxFsOpResult(false, "INVALID_PATH", "目标路径无效")
        if (from == to) return SandboxFsOpResult(true)
        if (to.startsWith("$from/")) {
            return SandboxFsOpResult(false, "INVALID_DESTINATION", "不能移动到自身子目录")
        }
        val fromMount = resolveVirtualNode(specs, from) as? VirtualNode.ConcreteMount
            ?: return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能重命名或移动顶层沙箱目录")
        val toMount = resolveVirtualNode(specs, to) as? VirtualNode.ConcreteMount
            ?: return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能移动到顶层沙箱根，请选择具体工作目录")
        if (fromMount.relativeSegments.isEmpty() || toMount.relativeSegments.isEmpty()) {
            return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能移动挂载根目录本身")
        }
        if (fromMount.bucketRoot.inUse || toMount.bucketRoot.inUse) {
            return SandboxFsOpResult(false, "SESSION_IN_USE", "当前会话正在运行中，禁止移动或重命名")
        }
        val srcFile = walkExistingNoSymlink(fromMount.canonicalRoot, fromMount.relativeSegments)
            ?: return SandboxFsOpResult(false, "NOT_FOUND", "源文件或目录不存在")
        val dstParent = resolveSafeParentForMutation(toMount.canonicalRoot, toMount.relativeSegments)
            ?: return SandboxFsOpResult(false, "PARENT_NOT_FOUND", "目标上级目录不存在")
        val dstFile = File(dstParent, toMount.relativeSegments.last())
        if (dstFile.exists() || isSymlink(dstFile)) {
            return SandboxFsOpResult(false, "ALREADY_EXISTS", "目标位置已存在同名项目")
        }
        return if (srcFile.renameTo(dstFile)) {
            SandboxFsOpResult(true)
        } else {
            SandboxFsOpResult(false, "RENAME_FAILED", "重命名或移动失败")
        }
    }

    fun delete(specs: List<SandboxBucketSpec>, rawPath: String, recursive: Boolean): SandboxFsOpResult {
        val normalized = SandboxFilesystemContract.normalizeVirtualPath(rawPath)
            ?: return SandboxFsOpResult(false, "INVALID_PATH", "路径无效")
        val mount = resolveVirtualNode(specs, normalized) as? VirtualNode.ConcreteMount
            ?: return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能删除顶层沙箱目录结构")
        if (mount.bucketRoot.inUse) {
            return SandboxFsOpResult(false, "SESSION_IN_USE", "当前会话正在运行中，受保护不能删除")
        }
        if (mount.relativeSegments.isEmpty()) {
            return SandboxFsOpResult(false, "READ_ONLY_CONTAINER", "不能删除挂载根目录本身，可进入内部删除内容")
        }
        val target = walkExistingNoSymlink(mount.canonicalRoot, mount.relativeSegments)
            ?: return SandboxFsOpResult(false, "NOT_FOUND", "文件或目录不存在")
        if (target.isDirectory) {
            if (!recursive) {
                val empty = target.list()?.isEmpty() == true
                if (!empty) {
                    return SandboxFsOpResult(false, "DIR_NOT_EMPTY", "目录非空")
                }
                return if (target.delete()) SandboxFsOpResult(true)
                else SandboxFsOpResult(false, "DELETE_FAILED", "删除目录失败")
            }
            return if (deleteTreeNoSymlink(target, depth = 0)) {
                SandboxFsOpResult(true)
            } else {
                SandboxFsOpResult(false, "DELETE_FAILED", "部分文件无法删除")
            }
        }
        return if (target.delete()) {
            SandboxFsOpResult(true)
        } else {
            SandboxFsOpResult(false, "DELETE_FAILED", "删除文件失败")
        }
    }

    private fun openReadOnlyFd(mount: VirtualNode.ConcreteMount): ParcelFileDescriptor? {
        val target = walkExistingNoSymlink(mount.canonicalRoot, mount.relativeSegments) ?: return null
        if (!target.isFile) return null
        return runCatching {
            val fd = Os.open(
                target.path,
                OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK,
                0,
            )
            try {
                val stat = Os.fstat(fd)
                if (!OsConstants.S_ISREG(stat.st_mode) ||
                    stat.st_size < 0L ||
                    stat.st_size > SandboxFilesystemContract.MAX_FILE_OPEN_BYTES ||
                    stat.st_nlink != 1L
                ) {
                    null
                } else {
                    val rechecked = walkExistingNoSymlink(mount.canonicalRoot, mount.relativeSegments)
                        ?: return@runCatching null
                    val located = Os.lstat(rechecked.path)
                    if (located.st_dev == stat.st_dev &&
                        located.st_ino == stat.st_ino &&
                        located.st_nlink == 1L &&
                        OsConstants.S_ISREG(located.st_mode)
                    ) {
                        ParcelFileDescriptor.dup(fd)
                    } else {
                        null
                    }
                }
            } finally {
                Os.close(fd)
            }
        }.getOrNull()
    }

    private fun openWritableFd(mount: VirtualNode.ConcreteMount, append: Boolean): ParcelFileDescriptor? {
        if (mount.bucketRoot.inUse) return null
        val parent = resolveSafeParentForMutation(mount.canonicalRoot, mount.relativeSegments) ?: return null
        val target = File(parent, mount.relativeSegments.last())
        if (target.exists() && (isSymlink(target) || target.isDirectory)) return null
        val modeBits = ParcelFileDescriptor.MODE_CREATE or
            ParcelFileDescriptor.MODE_WRITE_ONLY or
            if (append) ParcelFileDescriptor.MODE_APPEND else ParcelFileDescriptor.MODE_TRUNCATE
        return runCatching { ParcelFileDescriptor.open(target, modeBits) }.getOrNull()
    }

    private fun resolveVirtualNode(specs: List<SandboxBucketSpec>, normalized: String): VirtualNode? {
        if (normalized == "/") return VirtualNode.VirtualRoot
        val segments = normalized.trimStart('/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return VirtualNode.VirtualRoot
        val bucketId = segments.first()
        val spec = specs.firstOrNull { it.bucketId == bucketId } ?: return null
        val rest = segments.drop(1)

        // First check if `rest` hits or descends into any concrete root (longest matching prefix first).
        val sortedRoots = spec.roots.sortedByDescending { prefixSegments(it.prefix).size }
        for (root in sortedRoots) {
            val pSegs = prefixSegments(root.prefix)
            if (rest.size >= pSegs.size && rest.subList(0, pSegs.size) == pSegs) {
                val rootDir = root.rootDir
                if (!rootDir.exists() || !rootDir.isDirectory || isSymlink(rootDir)) continue
                val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: continue
                return VirtualNode.ConcreteMount(
                    spec = spec,
                    bucketRoot = root,
                    canonicalRoot = canonicalRoot,
                    relativeSegments = rest.drop(pSegs.size),
                )
            }
        }

        // Otherwise check if `rest` is a valid virtual prefix directory leading to one or more roots.
        val matching = spec.roots.filter { r ->
            val pSegs = prefixSegments(r.prefix)
            pSegs.size > rest.size && pSegs.subList(0, rest.size) == rest &&
                r.rootDir.exists() && r.rootDir.isDirectory && !isSymlink(r.rootDir)
        }
        // Always allow listing the top-level bucket itself even if currently empty.
        if (rest.isEmpty()) {
            return VirtualNode.VirtualPrefixDir(spec = spec, prefixSegments = emptyList(), matchingRoots = matching)
        }
        return if (matching.isNotEmpty()) {
            VirtualNode.VirtualPrefixDir(spec = spec, prefixSegments = rest, matchingRoots = matching)
        } else {
            null
        }
    }

    private fun walkExistingNoSymlink(canonicalRoot: File, segments: List<String>): File? {
        var cursor = canonicalRoot
        for (seg in segments) {
            cursor = File(cursor, seg)
            if (!cursor.exists() || isSymlink(cursor)) return null
        }
        val canonical = runCatching { cursor.canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.toPath()
        val targetPath = canonical.toPath()
        return if (targetPath.startsWith(rootPath)) canonical else null
    }

    private fun resolveSafeParentForMutation(canonicalRoot: File, segments: List<String>): File? {
        if (segments.isEmpty()) return null
        val parentSegments = segments.dropLast(1)
        val parent = walkExistingNoSymlink(canonicalRoot, parentSegments) ?: return null
        return if (parent.isDirectory && !isSymlink(parent)) parent else null
    }

    private fun deleteTreeNoSymlink(dir: File, depth: Int): Boolean {
        if (depth > SandboxStorageContract.MAX_SCAN_DEPTH || isSymlink(dir)) return false
        var allOk = true
        dir.listFiles()?.forEach { child ->
            if (isSymlink(child)) {
                allOk = false
            } else if (child.isDirectory) {
                if (!deleteTreeNoSymlink(child, depth + 1)) allOk = false
            } else if (!child.delete()) {
                allOk = false
            }
        }
        return dir.delete() && allOk
    }

    private fun prefixSegments(prefix: String): List<String> =
        prefix.trim('/').split('/').filter { it.isNotEmpty() }

    private fun isSymlink(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(true)
}
