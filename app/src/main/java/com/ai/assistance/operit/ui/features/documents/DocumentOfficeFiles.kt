package com.ai.assistance.operit.ui.features.documents

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

/** 打开一次文档最多同时存在新旧两份工作副本；更大的数字只可能来自缺陷，不是正常用量。 */
internal const val DOCUMENT_OFFICE_WORKING_LIMIT = 4
internal const val DOCUMENT_OFFICE_EXPORT_LIMIT = 16
/** 单个输出上限 64 MiB，只按项数封顶会允许约 1 GiB 私有占用；两个上限任一命中即拒绝新输出。 */
internal const val DOCUMENT_OFFICE_EXPORT_BYTES = 256L * 1024 * 1024

internal data class DocumentOfficeWorkingCopy(val token: String, val source: DocumentOfficeSource)
internal data class DocumentOfficeAttempt(val token: String, val source: DocumentOfficeSource,
    val generation: Long, val format: DocumentOfficeFormat, val candidatePath: String, val contentRevision: Long = 0L)
internal data class DocumentOfficeSealedOutput(val attempt: DocumentOfficeAttempt, val path: String,
    val bytes: Long, val sha256: String)
internal data class DocumentOfficeExport(val token: String, val path: String, val format: DocumentOfficeFormat,
    val identity: String, val sourceRevision: Long, val generation: Long, val bytes: Long, val sha256: String,
    val partCount: Int, val pageCount: Int?, val contentRevision: Long? = null)
internal data class DocumentOfficeDelivery(val output: DocumentOfficeExport, val target: String)
internal enum class DocumentOfficeDeliveryState { READY, UNCONFIRMED, DELIVERED, INVALID }
internal data class DocumentOfficeExportRecord(val token: String, val output: DocumentOfficeExport?,
    val state: DocumentOfficeDeliveryState, val target: String? = null)
/** 只描述私有输出占用，不代表任何一项已交付成功。 */
internal data class DocumentOfficeExportUsage(val count: Int, val bytes: Long,
    val countLimit: Int = DOCUMENT_OFFICE_EXPORT_LIMIT, val byteLimit: Long = DOCUMENT_OFFICE_EXPORT_BYTES) {
    val megabytes: Long get() = bytes / (1024 * 1024)
}

/**
 * 只持有工作副本和输出事务，不保存原始 URI 或另一份文档状态。
 * root 必须来自 Workspace 的 noBackupFilesDir；NIO 不跟随链接，但不宣称可防御同 UID 恶意代码的并发路径替换。
 * 未完成输出保留用于人工检查，不能通过“文件存在”恢复为成功。
 */
internal class DocumentOfficeFiles(privateRoot: File) {
    private val root: Path
    init {
        require(privateRoot.isAbsolute) { "办公私有目录必须为绝对路径" }
        val requested = privateRoot.toPath().normalize()
        Files.createDirectories(requested)
        require(Files.isDirectory(requested, NOFOLLOW_LINKS)) { "办公私有目录不能是链接" }
        root = requested.toRealPath()
        reclaimWorkingCopies()
    }

    /**
     * 构造只发生在进程级 [DocumentOfficeRuntime] 初始化内，此刻不可能存在活动的 native 句柄，
     * 因此残留的 input 工作副本只能来自上一次进程异常结束。回收它们不改变任何输出事实、不重放保存，
     * 也不触碰 export 记录；不这样处理时，每次异常退出都会永久占用一格配额，直到打开任何办公文档都失败。
     * 回收失败不静默：聚合原因后带路径抛出，让缺陷在此处可见，而不是变成下一次打开时的配额错误。
     */
    private fun reclaimWorkingCopies() {
        val failures = LinkedHashMap<String, Exception>()
        storedTokens().filter { it.startsWith("input-") }.forEach { token ->
            try { remove(token) } catch (cleanup: Exception) { failures[token] = cleanup }
        }
        if (failures.isEmpty()) return
        throw IllegalStateException("无法回收 ${failures.size} 个办公工作副本：" +
            failures.keys.joinToString { root.resolve(it).toString() })
            .apply { failures.values.forEach(::addSuppressed) }
    }

    fun prepare(source: DocumentOfficeSource): DocumentOfficeWorkingCopy {
        source.validate()
        val format = DocumentOfficeFormat.forKind(source.kind)
        val original = File(source.path).toPath()
        require(original.isAbsolute) { "办公来源必须是绝对路径" }
        val directory = allocate("input")
        try {
            val output = directory.resolve("source.${format.extension}")
            copyBounded(original, output)
            validateDocumentOfficePackage(output.toFile(), format)
            return DocumentOfficeWorkingCopy(directory.fileName.toString(), source.copy(path = output.toString()))
        } catch (failure: Exception) {
            try { remove(directory.fileName.toString()) } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    /** 只能在 backend.close 真实返回后释放工作副本，不能用协程取消替代资源关闭。 */
    fun release(copy: DocumentOfficeWorkingCopy) {
        require(copy.token.startsWith("input-"))
        val directory = directory(copy.token)
        require(File(copy.source.path).toPath().parent == directory) { "办公工作副本路径改变" }
        remove(copy.token)
    }

    fun begin(source: DocumentOfficeSource, generation: Long, format: DocumentOfficeFormat, contentRevision: Long = 0L): DocumentOfficeAttempt {
        source.validate()
        require(generation >= 0 && contentRevision >= 0 && DocumentOfficeFormat.forKind(source.kind) == format) { "办公保存格式或修订与来源不一致" }
        val directory = allocate("export")
        val attempt = DocumentOfficeAttempt(directory.fileName.toString(), source, generation, format,
            directory.resolve("candidate.${format.extension}").toString(), contentRevision)
        try {
            writeRecord(directory.resolve("intent.json"), JSONObject().put("version", 2).put("identity", source.identity)
                .put("sourceRevision", source.revision).put("contentRevision", contentRevision)
                .put("generation", generation).put("format", format.name))
            return attempt
        } catch (failure: Exception) {
            try { remove(attempt.token) } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    fun seal(attempt: DocumentOfficeAttempt): DocumentOfficeSealedOutput {
        val directory = directory(attempt.token)
        val candidate = directory.resolve("candidate.${attempt.format.extension}")
        require(candidate.toString() == attempt.candidatePath) { "办公候选路径改变" }
        // 独立文件隔离 native 后续仍可能持有的输出句柄；绝不覆盖之前的密封结果。
        val output = directory.resolve("verified.${attempt.format.extension}")
        val digest = copyBounded(candidate, output)
        validateDocumentOfficePackage(output.toFile(), attempt.format)
        return DocumentOfficeSealedOutput(attempt, output.toString(), digest.first, digest.second)
    }

    fun complete(output: DocumentOfficeSealedOutput, inspected: DocumentOfficeDescriptor): DocumentOfficeExport {
        val attempt = output.attempt
        val directory = directory(attempt.token)
        val path = directory.resolve("verified.${attempt.format.extension}")
        require(path.toString() == output.path && inspected.type == attempt.format.type) { "办公输出身份不一致" }
        check(fingerprint(path) == (output.bytes to output.sha256)) { "办公输出在回读期间发生变化" }
        val intentPath = directory.resolve("intent.json")
        val intent = readRecord(intentPath)
        check(intent.getInt("version") == 2 && contentRevision(intent) == attempt.contentRevision &&
            intent.getString("identity") == attempt.source.identity && intent.getLong("sourceRevision") == attempt.source.revision &&
            intent.getLong("generation") == attempt.generation && intent.getString("format") == attempt.format.name) { "办公输出意图记录发生变化" }
        val result = DocumentOfficeExport(attempt.token, path.toString(), attempt.format, attempt.source.identity,
            attempt.source.revision, attempt.generation, output.bytes, output.sha256, inspected.partCount, inspected.pageCount, attempt.contentRevision)
        writeRecord(directory.resolve("complete.json"), JSONObject().put("version", 2).put("bytes", result.bytes)
            .put("sha256", result.sha256).put("intentSha256", fingerprint(intentPath).second)
            .put("partCount", result.partCount).put("pageCount", result.pageCount ?: JSONObject.NULL))
        return result
    }

    /** 每次交付前核对指纹。没有完整记录、格式不符或文件改变都明确失败，不重放 native 保存。 */
    fun verifiedExport(token: String): DocumentOfficeExport {
        require(token.startsWith("export-"))
        val directory = directory(token)
        val intent = readRecord(directory.resolve("intent.json"))
        val complete = readRecord(directory.resolve("complete.json"))
        val version = intent.getInt("version")
        require(version in 1..2 && complete.getInt("version") == version) { "办公输出记录版本不支持" }
        // 旧记录从未记录编辑修订。可读不等于可以用于同修订打印核对，不能默认补为零。
        val contentRevision = if (version == 2) contentRevision(intent) else null
        check(fingerprint(directory.resolve("intent.json")).second == complete.getString("intentSha256")) { "办公输出意图与已验证记录不一致" }
        val format = DocumentOfficeFormat.valueOf(intent.getString("format"))
        val output = directory.resolve("verified.${format.extension}")
        val digest = fingerprint(output)
        check(digest.first == complete.getLong("bytes") && digest.second == complete.getString("sha256")) { "办公输出与已验证记录不一致" }
        val identity = intent.getString("identity")
        val revision = intent.getLong("sourceRevision")
        val generation = intent.getLong("generation")
        val parts = complete.getInt("partCount")
        val pages = if (complete.isNull("pageCount")) null else complete.getInt("pageCount")
        require(identity.isNotBlank() && identity.length <= 4096 && revision >= 0 && generation >= 0 && parts > 0 && (pages == null || pages > 0)) { "办公输出记录无效" }
        return DocumentOfficeExport(token, output.toString(), format, identity, revision, generation, digest.first, digest.second, parts, pages, contentRevision)
    }

    private fun contentRevision(record: JSONObject): Long {
        val value = record.opt("contentRevision")
        require(value is Int || value is Long) { "办公内容修订必须是整数" }
        return (value as Number).toLong().also { require(it >= 0) { "办公内容修订不能为负数" } }
    }

    /** 必须先落盘再打开外部目标；独占意图使崩溃后的未知交付不能被重复提交。 */
    fun beginDelivery(token: String, target: String): DocumentOfficeDelivery {
        require(target.startsWith("content://") && target.length <= 8192 && target.none { it.code < 32 }) { "办公导出目标无效" }
        val output = verifiedExport(token)
        writeRecord(directory(token).resolve("delivery-intent.json"), JSONObject().put("version", 1)
            .put("target", target).put("bytes", output.bytes).put("sha256", output.sha256))
        return DocumentOfficeDelivery(output, target)
    }

    /** 调用方须完成目标流关闭与回读核验；此处再次绑定密封输出和交付意图。 */
    fun completeDelivery(delivery: DocumentOfficeDelivery) {
        val output = verifiedExport(delivery.output.token)
        check(output == delivery.output) { "办公导出副本在交付期间发生变化" }
        val directory = directory(output.token)
        val intentPath = directory.resolve("delivery-intent.json")
        val intent = readRecord(intentPath)
        check(intent.getInt("version") == 1 && intent.getString("target") == delivery.target &&
            intent.getString("sha256") == output.sha256 && intent.getLong("bytes") == output.bytes) { "办公交付意图发生变化" }
        writeRecord(directory.resolve("delivered.json"), JSONObject().put("version", 1)
            .put("intentSha256", fingerprint(intentPath).second).put("sha256", output.sha256))
    }

    /** 只读取办公输出记录，不暴露或清理 native 仍可能持有的 input 工作副本。 */
    fun exportRecords(): List<DocumentOfficeExportRecord> = storedTokens().filter { it.startsWith("export-") }.map { token ->
        try {
            val output = verifiedExport(token)
            val directory = directory(token)
            val intentPath = directory.resolve("delivery-intent.json")
            val deliveredPath = directory.resolve("delivered.json")
            if (!Files.exists(intentPath, NOFOLLOW_LINKS)) {
                check(!Files.exists(deliveredPath, NOFOLLOW_LINKS)) { "办公交付缺少意图" }
                DocumentOfficeExportRecord(token, output, DocumentOfficeDeliveryState.READY)
            } else {
                val intent = readRecord(intentPath)
                val target = intent.getString("target")
                check(intent.getInt("version") == 1 && target.startsWith("content://") && target.length <= 8192 &&
                    target.none { it.code < 32 } && intent.getString("sha256") == output.sha256 && intent.getLong("bytes") == output.bytes) {
                    "办公交付记录无效"
                }
                val state = if (Files.exists(deliveredPath, NOFOLLOW_LINKS)) {
                    val delivered = readRecord(deliveredPath)
                    check(delivered.getInt("version") == 1 && delivered.getString("sha256") == output.sha256 &&
                        delivered.getString("intentSha256") == fingerprint(intentPath).second) { "办公交付完成记录无效" }
                    DocumentOfficeDeliveryState.DELIVERED
                } else DocumentOfficeDeliveryState.UNCONFIRMED
                DocumentOfficeExportRecord(token, output, state, target)
            }
        } catch (_: Exception) {
            // 单项损坏仍须可见；不能把它当作没有记录，也不能阻止用户管理其他已验证输出。
            DocumentOfficeExportRecord(token, null, DocumentOfficeDeliveryState.INVALID)
        }
    }

    /** 列出的只是私有记录 token，不代表成功。清理只由调用方显式发起，活动工作副本不得清理。 */
    fun storedTokens(): List<String> {
        checkRoot()
        return Files.newDirectoryStream(root).use { entries -> entries.map {
            require(validToken(it.fileName.toString())) { "办公私有目录包含未知项目" }
            directory(it.fileName.toString())
            it.fileName.toString()
        }.sorted() }
    }

    fun discardExport(token: String) {
        require(token.startsWith("export-")) { "只能显式清理办公输出记录" }
        remove(token)
    }

    /**
     * 两类记录用途不同，配额必须分开：打开文档消耗 input，导出消耗 export。
     * 合并计数会让攒下来的输出记录把「打开文档」一起堵死，而提示语指向的却是输出。
     */
    private fun allocate(prefix: String): Path {
        val tokens = storedTokens()
        when (prefix) {
            "input" -> {
                val working = tokens.count { it.startsWith("input-") }
                check(working < DOCUMENT_OFFICE_WORKING_LIMIT) {
                    "办公工作副本异常累积（$working 个）。这是内部缺陷，请反馈；重新启动应用会回收它们"
                }
            }
            "export" -> {
                val exports = tokens.filter { it.startsWith("export-") }
                check(exports.size < DOCUMENT_OFFICE_EXPORT_LIMIT) {
                    "办公私有输出已达 $DOCUMENT_OFFICE_EXPORT_LIMIT 项，请先在「管理私有办公副本」检查并清理已交付或未确认输出"
                }
                val bytes = exports.sumOf { storedBytes(it) }
                check(bytes < DOCUMENT_OFFICE_EXPORT_BYTES) {
                    "办公私有输出已占用 ${bytes / (1024 * 1024)} MiB，请先在「管理私有办公副本」检查并清理已交付或未确认输出"
                }
            }
            else -> throw IllegalArgumentException("未知的办公私有记录类别")
        }
        return Files.createDirectory(root.resolve("$prefix-${UUID.randomUUID()}"))
    }

    /** 配额只需要字节数；这里不做摘要，避免每次导出都重读全部历史输出。 */
    private fun storedBytes(token: String): Long {
        val directory = directory(token)
        return Files.newDirectoryStream(directory).use { entries ->
            entries.sumOf { entry ->
                val attributes = Files.readAttributes(entry, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                check(attributes.isRegularFile) { "办公私有记录包含非普通文件" }
                attributes.size()
            }
        }
    }

    fun exportUsage(): DocumentOfficeExportUsage {
        val exports = storedTokens().filter { it.startsWith("export-") }
        return DocumentOfficeExportUsage(exports.size, exports.sumOf { storedBytes(it) })
    }

    /** 只清理明确记为已交付的输出；READY、UNCONFIRMED 和 INVALID 仍须用户逐个确认。 */
    fun discardDeliveredExports(): List<String> = exportRecords()
        .filter { it.state == DocumentOfficeDeliveryState.DELIVERED }
        .map { it.token }
        .onEach { discardExport(it) }

    private fun checkRoot() {
        check(Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root) { "办公私有目录发生变化" }
    }

    private fun validToken(token: String) = token.matches(Regex("(?:input|export)-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))

    private fun directory(token: String): Path {
        require(validToken(token)) { "办公私有记录标识无效" }
        checkRoot()
        val path = root.resolve(token)
        check(Files.isDirectory(path, NOFOLLOW_LINKS) && path.toRealPath() == path) { "办公私有记录目录发生变化" }
        return path
    }

    private fun copyBounded(source: Path, target: Path): Pair<Long, String> {
        val before = regular(source)
        FileChannel.open(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { output ->
            val result = consume(source, before) { buffer -> while (buffer.hasRemaining()) output.write(buffer) }
            output.force(true)
            return result
        }
    }

    private fun fingerprint(source: Path): Pair<Long, String> = consume(source, regular(source)) { }

    private fun regular(path: Path): BasicFileAttributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS).also {
        require(it.isRegularFile && it.size() in 1..DOCUMENT_FILE_LIMIT.toLong()) { "办公文件不是普通文件、为空或超过 64 MiB" }
    }

    private fun consume(path: Path, before: BasicFileAttributes, write: (ByteBuffer) -> Unit): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        FileChannel.open(path, READ, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteBuffer.allocate(32 * 1024)
            while (true) {
                buffer.clear()
                val count = input.read(buffer)
                if (count < 0) break
                bytes += count
                require(bytes <= DOCUMENT_FILE_LIMIT) { "办公文件超过 64 MiB" }
                buffer.flip()
                digest.update(buffer.asReadOnlyBuffer())
                write(buffer)
            }
        }
        val after = regular(path)
        check(bytes == before.size() && before.fileKey() == after.fileKey() && before.size() == after.size() &&
            before.lastModifiedTime() == after.lastModifiedTime()) { "办公文件在读取期间发生变化" }
        return bytes to digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun writeRecord(path: Path, value: JSONObject) {
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 32768) { "办公输出记录过大" }
        FileChannel.open(path, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }

    private fun readRecord(path: Path): JSONObject {
        val size = regular(path).size()
        require(size <= 32768) { "办公输出记录过大" }
        val bytes = Files.newInputStream(path, READ, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(32769)
            var count = 0
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            require(count <= 32768) { "办公输出记录过大" }
            buffer.copyOf(count)
        }
        return JSONObject(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
    }

    private fun remove(token: String) {
        val owned = directory(token)
        var count = 0
        Files.walkFileTree(owned, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                check(++count <= 10000 && dir.toRealPath().startsWith(owned)) { "办公清理目录越界或条目过多" }
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                check(++count <= 10000) { "办公清理条目过多" }
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, failure: IOException?): FileVisitResult {
                if (failure != null) throw failure
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }
}
