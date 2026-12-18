package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.core.tools.FileInspectionData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.PathValidator
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ManagedEntry(val relative: String, val attributes: BasicFileAttributes)
internal data class ManagedSnapshot(val entries: List<ManagedEntry>, val fingerprint: String) {
    val bytes get() = entries.filter { it.attributes.isRegularFile }.sumOf { it.attributes.size() }
}

internal fun sameManagedDirectoryIdentity(before: BasicFileAttributes, now: BasicFileAttributes): Boolean =
    before.isDirectory && now.isDirectory && now.fileKey() == before.fileKey() &&
        // Android libcore 在不支持 birthtime 时以 mtime 返回 creationTime。删除子项会改变它，
        // 不能把自己的写入当作目录被替换；真实 birthtime 存在时仍复核，inode 始终复核。
        (now.creationTime() == before.creationTime() ||
            (before.creationTime() == before.lastModifiedTime() && now.creationTime() == now.lastModifiedTime()))

/** 移动前仍使用完整确认指纹；这里只放行 rename 自身导致的根目录时间变化。 */
internal fun managedTreeChangeAfterMove(before: ManagedSnapshot, after: ManagedSnapshot): String? {
    if (before.entries.size != after.entries.size) return "子项数量变化"
    for (index in before.entries.indices) {
        val old = before.entries[index]
        val moved = after.entries[index]
        val name = old.relative.ifEmpty { "根项目" }
        if (old.relative != moved.relative) return "子项路径变化：$name"
        val a = old.attributes
        val b = moved.attributes
        if (sameEntry(a, b)) continue
        // F2FS 跨父目录移动会写入 .. 并更新根目录 mtime；libcore 无 birthtime 时
        // creationTime 也随之变化。子项未被 rename，仍须完整校验；无 inode 时不能放宽。
        if (old.relative.isEmpty() && a.fileKey() != null &&
            sameManagedDirectoryIdentity(a, b) && a.size() == b.size()) continue
        val reason = when {
            a.isDirectory != b.isDirectory || a.isRegularFile != b.isRegularFile -> "类型变化"
            a.fileKey() != b.fileKey() -> "文件身份变化"
            a.size() != b.size() -> "大小变化"
            a.lastModifiedTime() != b.lastModifiedTime() -> "修改时间变化"
            else -> "创建时间变化"
        }
        return "$name：$reason"
    }
    return null
}

/** 跨卷复制后的目标复核：比较树结构、类型与文件大小（跨卷 inode 和 mtime 天然不同）。 */
internal fun managedTreeMatchesCopy(source: ManagedSnapshot, target: ManagedSnapshot): String? {
    if (source.entries.size != target.entries.size) return "子项数量不一致"
    for (index in source.entries.indices) {
        val s = source.entries[index]
        val t = target.entries[index]
        val name = s.relative.ifEmpty { "根项目" }
        if (s.relative != t.relative) return "子项路径不一致：$name"
        if (s.attributes.isDirectory != t.attributes.isDirectory || s.attributes.isRegularFile != t.attributes.isRegularFile) {
            return "$name：类型不一致"
        }
        if (s.attributes.isRegularFile && s.attributes.size() != t.attributes.size()) {
            return "$name：文件大小不一致"
        }
    }
    return null
}

/** 只统计真实文件树，不跟随链接。超限失败，不能把不完整扫描作为删除确认依据。 */
internal fun inspectManagedTree(root: Path, checkActive: () -> Unit = {}): ManagedSnapshot =
    inspectManagedTreeFiltered(root, { _, _ -> false }, checkActive)

/** 与 inspectManagedTree 相同的指纹规则；排除项在下降前剪枝，不进入快照或链接/数量校验。 */
internal fun inspectManagedTreeFiltered(
    root: Path,
    exclude: (relative: String, isDirectory: Boolean) -> Boolean,
    checkActive: () -> Unit = {},
): ManagedSnapshot {
    val entries = mutableListOf<ManagedEntry>()
    fun relativePath(path: Path) = root.relativize(path).joinToString("/") { it.toString() }
    fun add(path: Path, attributes: BasicFileAttributes) {
        checkActive()
        require(entries.size < 100_000) { "项目超过 100000 个，无法一次处理" }
        require(attributes.isDirectory || attributes.isRegularFile) { "包含链接或特殊文件，操作未执行" }
        // 逐段连接，保留 Android 文件名中的反斜杠；不能将合法名称改写为另一条路径。
        entries += ManagedEntry(relativePath(path), attributes)
    }
    Files.walkFileTree(root, emptySet(), 129, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            if (dir != root && exclude(relativePath(dir), true)) return FileVisitResult.SKIP_SUBTREE
            add(dir, attrs); return FileVisitResult.CONTINUE
        }
        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            if (exclude(relativePath(file), attrs.isDirectory)) return FileVisitResult.CONTINUE
            require(attrs.isRegularFile) { "目录层级超过 128 或包含链接" }
            add(file, attrs); return FileVisitResult.CONTINUE
        }
        override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = throw exc
    })
    val ordered = entries.sortedBy { it.relative }
    val digest = MessageDigest.getInstance("SHA-256")
    ordered.forEach { entry ->
        // NIO 允许 fileKey 为 null；缺失也进入指纹，不能因属性读取成功便假设存在 inode 标识。
        listOf(entry.relative, entry.attributes.fileKey()?.toString().orEmpty(), entry.attributes.isDirectory.toString(),
            entry.attributes.creationTime().toString(), entry.attributes.size().toString(), entry.attributes.lastModifiedTime().toString()).forEach { value ->
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array()); digest.update(bytes)
        }
    }
    return ManagedSnapshot(ordered, digest.digest().joinToString("") { "%02x".format(it) })
}

private val expectedSha256 = Regex("[a-fA-F0-9]{64}")

internal data class ArtifactDigestRequest(val path: String, val expected: String?) {
    fun result(actual: String): ToolResult {
        val matched = expected == null || actual.equals(expected, ignoreCase = true)
        return ToolResult("read_file", matched, com.ai.assistance.operit.core.tools.StringResultData("SHA-256: $actual"),
            if (matched) null else "SHA-256 mismatch. Actual SHA-256: $actual. Recheck the file and its version.")
    }
}

internal fun requireDigestRequest(tool: AITool): ArtifactDigestRequest {
    val args = tool.parameters.associate { it.name to it.value }
    require(tool.name == "read_file" && tool.parameters.size == 3 && args.size == 3 &&
        args["environment"] == "android")
    val mode = requireNotNull(args["digest_only"])
    require(mode == "sha256" || expectedSha256.matches(mode))
    val path = requireNotNull(args["path"])
    require(PathValidator.validateAndroidPath(path, tool.name) == null &&
        com.kiyori.platform.storage.ArtifactPathRules.normalizeAbsolute(path) == path)
    return ArtifactDigestRequest(path, mode.takeUnless { it == "sha256" })
}

internal fun artifactDigest(root: Path, file: Path, checkActive: () -> Unit): String {
    require(root.isAbsolute && root.parent != null && file != root && file.startsWith(root) &&
        root.toRealPath() == root && file.toRealPath() == file)
    val result = managedSha256(file, checkActive, 64L * 1024 * 1024)
    checkActive()
    check(file.toRealPath() == file)
    return result
}

/** 先原子隔离，再核对已确认的清单；删除部分失败时保留隔离目录，绝不回头删除原路径的新项目。 */
internal fun deleteManagedEntry(source: Path, fingerprint: String, commit: (Path, Path) -> Unit) {
    val from = source.toAbsolutePath().normalize()
    require(from.parent != null && fingerprint.isNotBlank()) { "不能删除根目录或未确认项目" }
    val confirmed = inspectManagedTree(from)
    check(confirmed.fingerprint == fingerprint) { "项目在确认后发生变化，请重新检查" }
    val staging = Files.createTempDirectory(from.parent, ".kiyori-delete-")
    val payload = staging.resolve("payload")
    try {
        commit(from, payload)
    } catch (failure: Throwable) {
        try { Files.delete(staging) } catch (cleanup: Exception) {
            throw LocalCopyException(FileCopyErrorCode.FAILED, "隔离失败且暂存清理失败", staging.toString(), failure)
        }
        throw failure
    }
    val snapshot = try {
        inspectManagedTree(payload).also { moved ->
            managedTreeChangeAfterMove(confirmed, moved)?.let { throw IOException(it) }
        }
    } catch (failure: Exception) {
        try { commit(payload, from); Files.delete(staging) } catch (restore: Exception) {
            throw LocalCopyException(FileCopyErrorCode.SOURCE_CHANGED, "隔离后复核失败（${failure.message}），未删除；原路径无法恢复，请检查隔离位置", staging.toString(), restore)
        }
        throw IOException("隔离后复核失败（${failure.message}），已恢复原位置，未删除", failure)
    }
    try {
        snapshot.entries.sortedByDescending { it.relative.count { c -> c == '/' } * 2 + if (it.relative.isEmpty()) 0 else 1 }
            .forEach { entry ->
                val path = payload.resolve(entry.relative)
                val now = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                // 子项删除会改变目录 mtime/size；目录只校验身份，且 delete 遇到新增子项必须失败。
                check(if (entry.attributes.isDirectory) sameManagedDirectoryIdentity(entry.attributes, now)
                    else sameEntry(entry.attributes, now)) { "隔离位置中的项目发生变化" }
                Files.delete(path)
            }
        Files.delete(staging)
    } catch (failure: Exception) {
        throw LocalCopyException(FileCopyErrorCode.FAILED, "删除未全部完成；剩余内容位于隔离目录，请先检查", staging.toString(), failure)
    }
}

internal fun zipManagedEntry(source: Path, destination: Path, commit: (Path, Path) -> Unit, checkActive: () -> Unit = {}) {
    zipManagedEntries(listOf(source), destination, commit, checkActive)
}

private val ZIP_TOOL_EXCLUDED_NAMES = setOf(
    "__pycache__",
    ".git",
    "node_modules",
    ".pytest_cache",
    ".hg",
    ".svn",
)

/**
 * 仅由 zip_files 工具入口启用的默认排除；显式源根本身始终保留，
 * 文件管理器的受控压缩及 file_info/删除仍使用无过滤扫描。
 */
internal fun isZipToolDefaultExcluded(relative: String, isDirectory: Boolean): Boolean {
    if (relative.isEmpty()) return false
    val parts = relative.split('/')
    if (parts.any { it in ZIP_TOOL_EXCLUDED_NAMES }) return true
    return !isDirectory && parts.last().endsWith(".pyc")
}

internal fun zipManagedEntries(
    sources: List<Path>,
    destination: Path,
    commit: (Path, Path) -> Unit,
    checkActive: () -> Unit = {},
    password: String? = null,
    includeRootDirectory: Boolean = true,
    exclude: (relative: String, isDirectory: Boolean) -> Boolean = { _, _ -> false },
) {
    require(includeRootDirectory || sources.size == 1)
    require(sources.isNotEmpty() && sources.size <= 100_000) { "请选择 1 至 100000 个项目" }
    val normalized = sources.map { it.toAbsolutePath().normalize() }
    // ARC-11: 使用哈希集合沿父路径逐级检查嵌套，替代 O(N^2) 两两比对。
    val normalizedSet = normalized.toHashSet()
    require(normalizedSet.size == normalized.size) { "压缩源包含重复或嵌套项目" }
    for (path in normalized) {
        var ancestor = path.parent
        while (ancestor != null) {
            require(ancestor !in normalizedSet) { "压缩源包含重复或嵌套项目" }
            ancestor = ancestor.parent
        }
    }
    val parent = destination.parent.toRealPath()
    val target = parent.resolve(destination.fileName)
    val snapshots = normalized.associateWith { from ->
        require(from.fileName != null && target != from.toRealPath() && !target.startsWith(from.toRealPath())) { "压缩包不能放在源项目内部" }
        inspectManagedTreeFiltered(from, exclude, checkActive)
    }
    // 分类多选可跨父目录且 basename 相同。以共同父目录保留相对层级，不能扁平化覆盖或改名。
    val archiveRoot = normalized.map { requireNotNull(it.parent) }.reduce { common, next ->
        var ancestor = common
        while (!next.startsWith(ancestor)) ancestor = requireNotNull(ancestor.parent) { "压缩源不属于同一文件系统" }
        ancestor
    }
    require(snapshots.values.sumOf { it.entries.size.toLong() } <= 100_000) { "压缩项目总数超过 100000" }
    val staging = Files.createTempDirectory(parent, ".kiyori-zip-")
    val payload = staging.resolve("payload")
    var failure: Throwable? = null
    try {
        net.lingala.zip4j.io.outputstream.ZipOutputStream(Files.newOutputStream(payload, CREATE_NEW, WRITE), password?.toCharArray()).use { zip ->
            snapshots.forEach { (from, before) ->
            val contentsOnly = !includeRootDirectory && before.entries.first().attributes.isDirectory
            before.entries.forEach entryLoop@{ entry ->
                checkActive()
                if (contentsOnly && entry.relative.isEmpty()) return@entryLoop
                val path = from.resolve(entry.relative)
                val current = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                check(sameEntry(entry.attributes, current)) { "压缩期间源项目发生变化" }
                val name = if (contentsOnly) entry.relative else
                    archiveRoot.relativize(from).toString().replace(java.io.File.separatorChar, '/') +
                        if (entry.relative.isEmpty()) "" else "/${entry.relative}"
                require(name.split('/').none { it == ".." || it == "." || '\\' in it }) { "文件名不能安全表示为 ZIP 项目" }
                managedArchiveName(name)
                zip.putNextEntry(net.lingala.zip4j.model.ZipParameters().apply {
                    fileNameInZip = name + if (entry.attributes.isDirectory) "/" else ""
                    lastModifiedFileTime = entry.attributes.lastModifiedTime().toMillis()
                    isEncryptFiles = !password.isNullOrEmpty() && !entry.attributes.isDirectory
                    encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
                    aesKeyStrength = net.lingala.zip4j.model.enums.AesKeyStrength.KEY_STRENGTH_256
                })
                if (entry.attributes.isRegularFile) Files.newInputStream(path, READ, NOFOLLOW_LINKS).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { checkActive(); val count = input.read(buffer); if (count < 0) break; zip.write(buffer, 0, count) }
                }
                zip.closeEntry()
            }
            }
        }
        snapshots.forEach { (from, before) ->
            check(inspectManagedTreeFiltered(from, exclude, checkActive).fingerprint == before.fingerprint) { "压缩期间源项目发生变化" }
        }
        FileChannel.open(payload, WRITE).use { it.force(true) }
        checkActive(); commit(payload, target)
    } catch (error: Throwable) { failure = error }
    try { Files.deleteIfExists(payload); Files.delete(staging) } catch (cleanup: Exception) {
        throw LocalCopyException(FileCopyErrorCode.FAILED, "请检查压缩包与未清理的暂存位置", staging.toString(), failure ?: cleanup)
    }
    failure?.let { throw it }
}

internal suspend fun executeManagedFileTool(tool: AITool, backendEnvironment: String = "android", context: android.content.Context? = null): ToolResult {
    fun parameter(name: String) = tool.parameters.find { it.name == name }?.value
    val path = (parameter("path") ?: parameter("source")).orEmpty()
    val environment = parameter("environment") ?: backendEnvironment
    val destination = parameter("destination")
    fun result(success: Boolean, message: String, code: String? = null, staging: String? = null) = ToolResult(tool.name, success,
        FileOperationData(tool.name, environment, path, success, message, code, destination, staging), message.takeUnless { success })
    if (backendEnvironment != "android" || !environment.equals("android", true)) return result(false, "此位置暂不支持该操作，请使用手机存储", FileCopyErrorCode.UNSUPPORTED)
    PathValidator.validateAndroidPath(path, tool.name)?.let { return it }
    destination?.let { PathValidator.validateAndroidPath(it, tool.name, "destination")?.let { result -> return result } }
    val coroutine = currentCoroutineContext()
    val active = { coroutine.ensureActive() }
    return try {
        val source = Paths.get(path)
        require(source.isAbsolute && source.fileName != null) { "请选择具体项目" }
        when (tool.name) {
            "file_info" -> {
                if (parameter("info_mode") == "manager_size") {
                    // 展示统计不作为删除确认指纹：不跟随链接，避免 Linux 项目链接环和挂载别名重复统计。
                    var bytes = 0L
                    var files = 0
                    var directories = 0
                    Files.walkFileTree(source, emptySet(), 129, object : SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                            active(); require(++directories + files <= 100_000) { "目录项目过多" }; return FileVisitResult.CONTINUE
                        }
                        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                            active(); require(!attrs.isDirectory) { "目录层级过深" }
                            require(++files + directories <= 100_000) { "目录项目过多" }
                            if (attrs.isRegularFile) bytes = Math.addExact(bytes, attrs.size())
                            return FileVisitResult.CONTINUE
                        }
                    })
                    val attrs = Files.readAttributes(source, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    return ToolResult(tool.name, true, FileInspectionData(path, attrs.isDirectory, bytes, files, directories,
                        attrs.lastModifiedTime().toMillis(), Files.isReadable(source), Files.isWritable(source), ""))
                }
                require(parameter("info_mode") in setOf("manager", "manager_sha256"))
                val tree = inspectManagedTree(source, active)
                val root = tree.entries.first { it.relative.isEmpty() }.attributes
                val sha = if (parameter("info_mode") == "manager_sha256") managedSha256(source, active) else null
                ToolResult(tool.name, true, FileInspectionData(path, root.isDirectory, tree.bytes,
                    tree.entries.count { it.attributes.isRegularFile }, tree.entries.count { it.attributes.isDirectory },
                    root.lastModifiedTime().toMillis(), Files.isReadable(source), Files.isWritable(source), tree.fingerprint, sha))
            }
            "delete_file" -> {
                if (parameter("delete_mode") == "purge_recycled") {
                    val record = LocalFileRecycleBin.recordForPayload(source)
                    check(inspectManagedTree(source).fingerprint == parameter("fingerprint")) { "回收项目已经变化，请重新检查" }
                    LocalFileRecycleBin.delete(record, NativeNoReplaceCommit::commit, parameter("fingerprint"))
                    result(true, "已彻底删除")
                } else if (parameter("delete_mode") == "recycle") {
                    val trashRoot = (parameter("trash_root") ?: fileRecycleRootForSource(requireNotNull(context), source).toString())
                        .also { require(it.isNotBlank()) { "此位置没有可用回收站" } }
                    PathValidator.validateAndroidPath(trashRoot, tool.name)?.let { return it }
                    LocalFileRecycleBin.recycle(source, Paths.get(trashRoot), parameter("fingerprint").orEmpty(), NativeNoReplaceCommit::commit)
                    result(true, "已移至回收站")
                } else {
                    require(parameter("delete_mode") == "checked")
                    deleteManagedEntry(source, parameter("fingerprint").orEmpty(), NativeNoReplaceCommit::commit)
                    result(true, "已永久删除")
                }
            }
            "move_file" -> {
                require(parameter("move_mode") == "restore_recycled")
                val record = LocalFileRecycleBin.recordForPayload(source)
                require(record.originalPath == destination) { "恢复目标与原位置不一致" }
                LocalFileRecycleBin.restore(record, NativeNoReplaceCommit::commit, parameter("fingerprint"))
                result(true, "已恢复到原位置")
            }
            "zip_files" -> {
                val extracting = parameter("zip_mode") == "extract_no_replace"
                require(extracting || parameter("zip_mode") == "no_replace")
                val manualPassword = com.kiyori.data.preferences.ArchivePasswordTickets.take(parameter("archive_password_ticket"))
                if (extracting) {
                    val before = inspectManagedTree(source, active)
                    // ARC-04: 校验用户在确认页看到的源压缩包指纹，防止操作前被同名替换后误删新包。
                    val expectedFingerprint = parameter("fingerprint")?.takeIf { it.isNotBlank() }
                    if (expectedFingerprint != null && before.fingerprint != expectedFingerprint) {
                        return result(false, "压缩包在确认后已更新，尚未解压或移入回收站，请重新检查", FileCopyErrorCode.SOURCE_CHANGED)
                    }
                    val targetPath = Paths.get(requireNotNull(destination))
                    val intoDir = parameter("archive_into_directory") == "true"
                    // ARC-09: 仅在未手输密码且归档实际要求密码时才读取密码箱，避免密码箱故障阻断普通归档。
                    val usedPassword = if (!manualPassword.isNullOrEmpty()) {
                        extractManagedArchive(source, targetPath, listOf(manualPassword), intoDir, NativeNoReplaceCommit::commit, active)
                    } else {
                        try {
                            extractManagedArchive(source, targetPath, emptyList(), intoDir, NativeNoReplaceCommit::commit, active)
                        } catch (needPass: ArchivePasswordException) {
                            val vaultPasswords = try {
                                context?.let {
                                    com.kiyori.data.preferences.archivePasswordCandidates(
                                        com.kiyori.data.preferences.ArchivePasswordVault(it).read(),
                                        source.fileName.toString(),
                                    )
                                }.orEmpty()
                            } catch (vaultError: Exception) {
                                return result(
                                    false,
                                    "压缩包需要密码，且密码箱无法读取（原记录已保留）：${vaultError.message ?: "请手动输入密码"}",
                                    "ARCHIVE_PASSWORD_REQUIRED",
                                )
                            }
                            if (vaultPasswords.isEmpty()) throw needPass
                            extractManagedArchive(source, targetPath, vaultPasswords, intoDir, NativeNoReplaceCommit::commit, active)
                        }
                    }
                    var details = "解压完成，源压缩包保留"
                    var stagingPath: String? = null
                    // ARC-08: 仅当本次解压实际校验并使用了手输密码时才写入密码箱。
                    if (parameter("archive_remember_password") == "true" && !manualPassword.isNullOrEmpty()) {
                        if (usedPassword) {
                            try { com.kiyori.data.preferences.ArchivePasswordVault(requireNotNull(context)).remember(source.fileName.toString(), manualPassword) }
                            catch (error: Exception) { details += "；密码未能保存，请在密码管理箱中重试" }
                        } else {
                            details += "；该归档未加密，未使用密码，未保存到密码箱"
                        }
                    }
                    if (parameter("archive_delete_source") == "true") {
                        try {
                            // 完整发布之后，按操作前指纹回收；失败保留原包，不把已发布结果当成可重试失败。
                            val root = fileRecycleRootForSource(requireNotNull(context), source)
                            LocalFileRecycleBin.recycle(source, root, before.fingerprint, NativeNoReplaceCommit::commit)
                            details = details.replace("源压缩包保留", "源压缩包已移至回收站")
                        } catch (error: Exception) {
                            // ARC-10: 透传回收异常携带的残留位置，不再保留自相矛盾的“源压缩包保留”。
                            stagingPath = (error as? LocalCopyException)?.stagingPath
                            details = details.replace("源压缩包保留", "源压缩包回收未完成") +
                                "（${error.message ?: "请检查源位置及回收站"}）"
                        }
                    }
                    return result(true, details, staging = stagingPath)
                }
                else {
                    val sources = parameter("sources")?.let { kotlinx.serialization.json.Json.decodeFromString<List<String>>(it) } ?: listOf(path)
                    sources.forEach { value -> PathValidator.validateAndroidPath(value, tool.name)?.let { return it } }
                    zipManagedEntries(sources.map { Paths.get(it) }, Paths.get(requireNotNull(destination)), NativeNoReplaceCommit::commit, active, manualPassword)
                    if (parameter("archive_remember_password") == "true" && !manualPassword.isNullOrEmpty()) {
                        try { com.kiyori.data.preferences.ArchivePasswordVault(requireNotNull(context)).remember(Paths.get(destination).fileName.toString(), manualPassword) }
                        catch (error: Exception) { return result(true, "ZIP 压缩完成；密码未能保存，请在密码管理箱中重试") }
                    }
                }
                result(true, if (extracting) "ZIP 解压完成，源压缩包保留" else "ZIP 压缩完成，源项目保留")
            }
            else -> result(false, "不支持的操作", FileCopyErrorCode.UNSUPPORTED)
        }
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (error: ArchivePasswordException) { result(false, error.message.orEmpty(), "ARCHIVE_PASSWORD_REQUIRED")
    } catch (error: LocalCopyException) { result(false, error.message ?: "操作失败", error.code, error.stagingPath)
    } catch (error: FileAlreadyExistsException) { result(false, "目标已存在，请使用其他名称", FileCopyErrorCode.CONFLICT)
    } catch (error: AccessDeniedException) { result(false, "没有访问权限：${error.file}。请检查存储权限及目录访问限制。", FileCopyErrorCode.FAILED)
    } catch (error: NoSuchFileException) { result(false, "项目或父目录不存在：${error.file}。请刷新后重新选择。", FileCopyErrorCode.FAILED)
    } catch (error: LinkageError) { result(false, "原子文件组件不可用", FileCopyErrorCode.UNSUPPORTED)
    } catch (error: Exception) { result(false, error.message ?: "操作失败，请检查权限和文件状态", FileCopyErrorCode.FAILED) }
}
