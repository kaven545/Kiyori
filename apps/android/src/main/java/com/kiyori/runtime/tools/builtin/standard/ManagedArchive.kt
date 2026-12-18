package com.kiyori.runtime.tools.builtin.standard

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.*
import java.util.Locale
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException

internal const val ARCHIVE_MAX_BYTES = 8L * 1024 * 1024 * 1024
internal data class ManagedArchiveEntry(val name: String, val directory: Boolean, val size: Long, val encrypted: Boolean = false)
internal class ArchivePasswordException : IllegalArgumentException("密码缺失、不正确或加密数据损坏；请检查密码与压缩包完整性，可在密码管理箱中添加后重试")

/** 只接受普通相对路径；禁止链接、盘符及不同平台对路径含义的分歧。 */
internal fun managedArchiveName(raw: String): String {
    var name = raw.removeSuffix("/")
    // tar -C dir . 常生成 ./ 前缀；只消除开头的当前目录段，绝不折叠 .. 或内部歧义。
    while (name.startsWith("./")) name = name.removePrefix("./")
    require(name.isNotBlank() && !name.startsWith('/') && '\\' !in name && ':' !in name &&
        name.none { it.code < 32 } && name.split('/').size <= 128 &&
        name.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "压缩包包含不安全路径" }
    return name
}

internal fun archiveBaseName(name: String): String {
    val lower = name.lowercase(Locale.ROOT)
    val suffix = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".txz")
        .firstOrNull { lower.endsWith(it) }
    return (if (suffix != null) name.dropLast(suffix.length) else name.substringBeforeLast('.', name)).ifBlank { "archive" }
}

/** ZIP 使用已有 zip4j 校验中央目录和 CRC/AES；其余格式使用 APK 已有的 libarchive。 */
internal fun visitManagedArchive(source: Path, passwords: List<String>, readContent: Boolean,
    active: () -> Unit = {}, onlyEntry: String? = null, contentLimit: Long = ARCHIVE_MAX_BYTES,
    visitor: (ManagedArchiveEntry, InputStream?) -> Unit,
) {
    require(Files.isRegularFile(source, NOFOLLOW_LINKS)) { "压缩包不存在或不是普通文件" }
    var entries = 0
    var declaredBytes = 0L
    val names = hashSetOf<String>()
    fun checked(entry: ManagedArchiveEntry): ManagedArchiveEntry {
        active()
        require(++entries <= 100_000) { "压缩包项目超过 100000 项" }
        val name = managedArchiveName(entry.name)
        require(names.add(name)) { "压缩包包含重复路径" }
        require(entry.size >= 0) { "压缩包条目大小无效" }
        declaredBytes = Math.addExact(declaredBytes, entry.size)
        require(declaredBytes <= ARCHIVE_MAX_BYTES) { "解压内容超过 8 GiB 限制" }
        return entry.copy(name = name)
    }
    if (source.fileName.toString().endsWith(".zip", true)) {
        ZipFile(source.toFile()).use { zip ->
            require(zip.isValidZipFile && !zip.isSplitArchive) { "ZIP 已损坏或为尚不支持的分卷包" }
            val headers = zip.fileHeaders
            require(headers.size <= 100_000) { "压缩包项目超过 100000 项" }
            // Unix 符号链接不能作为普通文件提取；也拒绝设备、FIFO 等特殊类型。
            headers.forEach { header ->
                val attrs = header.externalFileAttributes
                val mode = if (attrs.size >= 4) ((attrs[3].toInt() and 255) shl 8) or (attrs[2].toInt() and 255) else 0
                val type = mode and 0xf000
                require(type == 0 || type == 0x8000 || type == 0x4000) { "压缩包包含链接或特殊文件" }
                val entry = checked(ManagedArchiveEntry(header.fileName, header.isDirectory, header.uncompressedSize, header.isEncrypted))
                if (!readContent || entry.directory || onlyEntry != null && entry.name != onlyEntry) visitor(entry, null) else {
                    if (entry.encrypted) {
                        var matched: String? = null
                        for (candidate in passwords.distinct().take(100)) {
                            active()
                            zip.setPassword(candidate.toCharArray())
                            try {
                                zip.getInputStream(header).use { input ->
                                    val buffer = ByteArray(64 * 1024)
                                    var bytes = 0L
                                    while (true) { active(); val n = input.read(buffer); if (n < 0) break
                                        bytes += n; require(bytes <= entry.size && bytes <= contentLimit) { "压缩包大小与目录不一致或超过容量限制" } }
                                    require(bytes == entry.size) { "压缩包条目被截断" }
                                }
                                matched = candidate; break
                            } catch (error: ZipException) {
                                // ZipCrypto 的短密码校验可能偶然通过，直到 CRC 才发现错误；继续尝试候选。
                                if (error.type != ZipException.Type.WRONG_PASSWORD &&
                                    listOf("password", "crc", "checksum").none { error.message.orEmpty().contains(it, true) }) throw error
                            }
                        }
                        if (matched == null) throw ArchivePasswordException()
                        zip.setPassword(matched.toCharArray())
                    }
                    zip.getInputStream(header).use { visitor(entry, it) }
                }
            }
        }
        return
    }
    if (source.fileName.toString().endsWith(".7z", true)) {
        visitManagedSevenZ(source, passwords, readContent, active, contentLimit) { entry, input -> visitor(checked(entry), input) }
        return
    }
    val archive = Archive.readNew()
    try {
        Archive.readSupportFilterAll(archive)
        Archive.readSupportFormatAll(archive)
        // Raw 仅用于单文件压缩流，不能把任意损坏归档当成一个“data”文件。
        val extension = source.fileName.toString().substringAfterLast('.').lowercase(Locale.ROOT)
        if (extension in setOf("gz", "bz2", "xz", "zst")) Archive.readSupportFormatRaw(archive)
        passwords.distinct().take(100).forEach { Archive.readAddPassphrase(archive, it.toByteArray(Charsets.UTF_8)) }
        Archive.readOpenFileName(archive, source.toString().toByteArray(Charsets.UTF_8), 64 * 1024L)
        while (true) {
            active()
            val header = Archive.readNextHeader(archive).takeIf { it != 0L } ?: break
            val type = ArchiveEntry.filetype(header)
            require(type == ArchiveEntry.AE_IFREG || type == ArchiveEntry.AE_IFDIR) { "压缩包包含链接或特殊文件" }
            require(!ArchiveEntry.hardlinkIsSet(header) && ArchiveEntry.symlink(header) == null) { "压缩包包含链接" }
            val raw = ArchiveEntry.pathnameUtf8(header) ?: ArchiveEntry.pathname(header)?.toString(Charsets.UTF_8)
                ?: throw IllegalArgumentException("压缩包条目没有名称")
            if (raw.removeSuffix("/") == "." && type == ArchiveEntry.AE_IFDIR) {
                Archive.readDataSkip(archive); continue
            }
            val rawFormat = Archive.format(archive) == Archive.FORMAT_RAW
            require(!rawFormat || Archive.filterCode(archive, 0) != Archive.FILTER_NONE) { "文件不是有效压缩流" }
            val entry = checked(ManagedArchiveEntry(if (rawFormat) source.fileName.toString().substringBeforeLast('.') else raw,
                type == ArchiveEntry.AE_IFDIR, if (ArchiveEntry.sizeIsSet(header)) ArchiveEntry.size(header) else 0,
                ArchiveEntry.isEncrypted(header)))
            val input = object : InputStream() {
                private val buffer = ByteBuffer.allocateDirect(64 * 1024)
                override fun read(): Int { val b = ByteArray(1); return if (read(b) < 0) -1 else b[0].toInt() and 255 }
                override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    active(); buffer.clear(); buffer.limit(minOf(len, buffer.capacity()))
                    Archive.readData(archive, buffer); buffer.flip()
                    val n = buffer.remaining(); if (n == 0) return -1
                    buffer.get(bytes, off, n); return n
                }
            }
            visitor(entry, if (readContent && !entry.directory && (onlyEntry == null || entry.name == onlyEntry)) input else null)
            Archive.readDataSkip(archive)
        }
    } catch (error: me.zhanghai.android.libarchive.ArchiveException) {
        val message = error.message.orEmpty()
        if (message.contains("passphrase", true) || message.contains("password", true)) throw ArchivePasswordException()
        throw IllegalArgumentException("无法读取归档：格式、加密方式不受支持或文件已损坏", error)
    } finally { Archive.free(archive) }
}

/** libarchive 不解密 7z；使用仓库已有 Commons Compress 的 AES 实现，先验证候选再输出。 */
private fun visitManagedSevenZ(source: Path, passwords: List<String>, readContent: Boolean, active: () -> Unit, contentLimit: Long,
    visitor: (ManagedArchiveEntry, InputStream?) -> Unit) {
    fun open(password: String?) = org.apache.commons.compress.archivers.sevenz.SevenZFile.builder()
        .setFile(source.toFile()).setMaxMemoryLimitKiB(256 * 1024)
        .apply { if (password != null) setPassword(password) }.get()
    var selected: String? = null
    var matched = false
    var last: java.io.IOException? = null
    for (password in (listOf<String?>(null) + passwords.distinct().take(100))) {
        active()
        try {
            open(password).use { seven ->
                require(seven.entries.count() <= 100_000) { "压缩包项目过多" }
                if (readContent) {
                    var total = 0L
                    val buffer = ByteArray(64 * 1024)
                    while (seven.nextEntry != null) {
                        while (true) { active(); val n = seven.read(buffer); if (n < 0) break
                            total = Math.addExact(total, n.toLong()); require(total <= contentLimit) { "解压内容超过容量限制" } }
                    }
                }
            }
            selected = password; matched = true; break
        } catch (error: java.io.IOException) {
            if (error is org.apache.commons.compress.MemoryLimitException)
                throw IllegalArgumentException("7z 解码内存需求超过 256 MiB 限制", error)
            if (error !is org.apache.commons.compress.PasswordRequiredException &&
                listOf("password", "checksum", "crc").none { error.message.orEmpty().contains(it, true) })
                throw IllegalArgumentException("7z 格式不受支持或压缩包已损坏", error)
            last = error
        }
    }
    if (!matched) {
        if (last?.message.orEmpty().contains("memory", true)) throw IllegalArgumentException("7z 解码内存需求超过 256 MiB 限制", last)
        throw ArchivePasswordException()
    }
    open(selected).use { seven ->
        val entries = if (readContent) null else seven.entries.toList()
        if (entries != null) entries.forEach { entry ->
            require(!entry.isAntiItem) { "不支持归档删除条目" }
            visitor(ManagedArchiveEntry(entry.name, entry.isDirectory, entry.size), null)
        } else while (true) {
            val entry = seven.nextEntry ?: break
            require(!entry.isAntiItem) { "不支持归档删除条目" }
            if (entry.hasWindowsAttributes) {
                val type = (entry.windowsAttributes ushr 16) and 0xf000
                require(type == 0 || type == 0x8000 || type == 0x4000) { "压缩包包含链接或特殊文件" }
            }
            val input = object : InputStream() {
                override fun read() = seven.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int { active(); return seven.read(b, off, len) }
            }
            visitor(ManagedArchiveEntry(entry.name, entry.isDirectory, entry.size, selected != null), if (entry.isDirectory) null else input)
        }
    }
}

internal fun listManagedArchive(source: Path, passwords: List<String>, active: () -> Unit = {}): List<ManagedArchiveEntry> {
    val before = inspectManagedTree(source, active)
    val result = mutableListOf<ManagedArchiveEntry>()
    visitManagedArchive(source, passwords, false, active) { entry, _ -> result += entry }
    check(inspectManagedTree(source, active).fingerprint == before.fingerprint) { "浏览期间压缩包发生变化，请重新打开" }
    // 文件不能同时充当目录；隐式父目录与显式目录允许共存。
    val files = result.filterNot { it.directory }.mapTo(hashSetOf()) { it.name }
    require(result.none { entry -> entry.name.split('/').dropLast(1).runningReduce { a, b -> "$a/$b" }.any { it in files } }) { "归档文件与目录路径冲突" }
    return result
}

/** 返回本次解压是否实际校验并使用了密码，供调用方决定是否记住手输密码。 */
internal fun extractManagedArchive(source: Path, destination: Path, passwords: List<String>, intoDirectory: Boolean,
    commit: (Path, Path) -> Unit, active: () -> Unit = {}, onlyEntry: String? = null, maxBytes: Long = ARCHIVE_MAX_BYTES,
): Boolean {
    val before = inspectManagedTree(source, active)
    listManagedArchive(source, passwords, active)
    val parent = (if (intoDirectory) destination else destination.parent).toRealPath()
    val target = if (intoDirectory) parent else parent.resolve(destination.fileName)
    if (!intoDirectory) require(!Files.exists(target, NOFOLLOW_LINKS)) { "目标已存在，请更换文件夹名称" }
    val staging = Files.createTempDirectory(parent, ".kiyori-extract-")
    val payload = Files.createDirectory(staging.resolve("payload"))
    val published = mutableListOf<Triple<Path, Path, ManagedSnapshot>>()
    var committed = false
    var usedPassword = false
    var failure: Throwable? = null
    try {
        var total = 0L
        var found = false
        visitManagedArchive(source, passwords, true, active, onlyEntry, maxBytes) { entry, input ->
            if (onlyEntry == null || entry.name == onlyEntry) {
                found = true
                if (entry.encrypted) usedPassword = true
                val output = payload.resolve(entry.name)
                if (entry.directory) Files.createDirectories(output) else {
                    Files.createDirectories(output.parent)
                    Files.newOutputStream(output, CREATE_NEW, WRITE).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var bytes = 0L
                        while (true) { active(); val n = requireNotNull(input).read(buffer); if (n < 0) break
                            total = Math.addExact(total, n.toLong()); bytes += n
                            require(total <= maxBytes) { "解压内容超过容量限制" }
                            out.write(buffer, 0, n) }
                        if (entry.size > 0) require(bytes == entry.size) { "压缩包条目大小不一致" }
                    }
                    FileChannel.open(output, WRITE).use { it.force(true) }
                }
            }
        }
        require(onlyEntry == null || found) { "归档条目已不存在" }
        check(inspectManagedTree(source, active).fingerprint == before.fingerprint) { "解压期间压缩包发生变化" }
        active()
        if (!intoDirectory) commit(payload, target) else {
            val roots = Files.list(payload).use { it.toList() }
            require(roots.none { Files.exists(target.resolve(it.fileName), NOFOLLOW_LINKS) }) { "目标中存在同名项目，未覆盖；请选择新文件夹" }
            try {
                roots.forEach { from ->
                    val to = target.resolve(from.fileName)
                    val snapshot = inspectManagedTree(from, active)
                    commit(from, to)
                    published += Triple(from, to, snapshot)
                }
            } catch (error: Throwable) {
                // ARC-03: 回移前复核已发布目标是否被外部修改或替换，避免误带走无关新内容。
                try {
                    published.asReversed().forEach { (from, to, expectedSnapshot) ->
                        val currentSnapshot = inspectManagedTree(to)
                        val change = managedTreeChangeAfterMove(expectedSnapshot, currentSnapshot)
                        check(change == null) { "已发布项目发生变化（$change），已停止回滚并保留现场" }
                        commit(to, from)
                    }
                } catch (rollback: Throwable) {
                    throw LocalCopyException(FileCopyErrorCode.FAILED, "发布中断，部分项目需检查：${rollback.message ?: "无法安全回滚"}", staging.toString(), rollback)
                }
                throw error
            }
        }
        committed = true
    } catch (error: Throwable) { failure = error }
    // ARC-03: 仅当异常已显式携带保留的暂存路径时跳过清理；普通冲突（如原生 EEXIST 且已安全回滚）必须清理暂存目录。
    if (failure is LocalCopyException && failure.stagingPath != null) throw failure
    try { Files.walk(staging).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) } }
    catch (cleanup: Exception) { throw LocalCopyException(FileCopyErrorCode.FAILED, if (committed) "解压已发布，但暂存目录未清理" else "解压失败且暂存目录未清理", staging.toString(), failure ?: cleanup) }
    failure?.let { throw it }
    return usedPassword
}
