package com.kiyori.data.agent

import com.kiyori.platform.storage.ArtifactPathRules
import com.kiyori.runtime.tools.builtin.standard.readAndDigest
import com.kiyori.runtime.tools.builtin.standard.sameEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

internal const val SOURCE_BYTES = 256 * 1024
internal const val EXCERPT_LIMIT = 12_000

internal enum class SourceIssue { ACCESS, SIZE, FORMAT, CHANGED, RANGE, SENSITIVE }
internal class SourceProblem(val issue: SourceIssue) : IllegalStateException()
internal fun sourceCheck(ok: Boolean, problem: SourceIssue = SourceIssue.CHANGED) {
    if (!ok) throw SourceProblem(problem)
}

internal fun sha256Of(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it) }

@Serializable
data class SourceVersion(
    val chatId: String, val relativePath: String, val linkedAt: Long,
    val identity: String, val rawSha: String, val first: Int, val last: Int, val textSha: String,
    val observedAt: Long,
)

// 仅在用户发起的操作中保留，禁止放进 saved state、检查点或普通日志。
internal class SourcePreview(
    val lines: List<String>, val rawSha: String, val identity: String, val observedAt: Long,
    private val path: Path,
    private val stillValid: suspend () -> Boolean,
) {
    suspend fun validate() = sourceCheck(stillValid(), SourceIssue.ACCESS)

    fun sameFile(other: SourcePreview) = Files.isSameFile(path, other.path)

    suspend fun recheck() {
        validate()
        val context = currentCoroutineContext()
        sourceCheck(com.kiyori.runtime.tools.builtin.standard.managedSha256(
            path, { context.ensureActive() }, SOURCE_BYTES.toLong()) == rawSha)
        validate()
    }

    fun excerpt(first: Int, last: Int): String {
        sourceCheck(first in 1..lines.size && last in first..lines.size, SourceIssue.RANGE)
        val text = lines.subList(first - 1, last).joinToString("\n")
        sourceCheck(text.isNotBlank() && text.codePointCount(0, text.length) <= EXCERPT_LIMIT, SourceIssue.RANGE)
        return text
    }
}

internal fun sourcePath(workspace: String, relative: String): Path {
    // 与材料关联使用同一套相对路径规则。工作区是本机文件系统的绝对目录，
    // 不把宿主盘符或 Android 上的 URI 当作相对文件名的一部分。
    val root = File(workspace).toPath()
    require(root.isAbsolute && root.parent != null && root.normalize() == root && root.toString() == workspace)
    require(relative.split('/').none { it.isBlank() || it == "." })
    ArtifactPathRules.resolveRelative("/artifacts", relative)
    val path = root.resolve(relative)
    require(path.startsWith(root) && path.normalize() == path)
    return path
}

internal fun verifiedAttributes(path: Path): BasicFileAttributes {
    require(path.isAbsolute && path.parent != null && path.toRealPath() == path)
    var current: Path? = path
    while (current != null) {
        require(!Files.isSymbolicLink(current))
        current = current.parent
    }
    return Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
}

// ASK 授权只对本次显式操作有效，返回的观察函数不能授予读其它路径的能力。
internal typealias FileApproval = suspend (String, String) -> (suspend () -> Boolean)

// Android 必须提供文件键。Windows JDK 的 fileKey() 恒为空，宿主按真实路径与创建时间
// 识别替换，两个来源是否别名另由 isSameFile 比较原生文件句柄。两端都须复读字节摘要。
internal fun entryIdentity(path: Path, attrs: BasicFileAttributes): String =
    if (File.separatorChar == '\\') path.toRealPath().toString() + "\u0000" + attrs.creationTime()
    else checkNotNull(attrs.fileKey()).toString()

internal suspend fun readSource(workspace: String, relative: String, approve: FileApproval): SourcePreview {
    sourceCheck(relative.substringAfterLast('.', "").lowercase() in setOf("txt", "md", "markdown"), SourceIssue.FORMAT)
    val path = sourcePath(workspace, relative)
    val root = File(workspace).toPath()
    val allowed = approve("read_file_binary", path.toString())
    sourceCheck(allowed(), SourceIssue.ACCESS)
    val directory = verifiedAttributes(root)
    val before = verifiedAttributes(path)
    sourceCheck(directory.isDirectory && before.isRegularFile)
    val rootKey = entryIdentity(root, directory)
    val fileKey = entryIdentity(path, before)
    sourceCheck(before.size() in 1L..SOURCE_BYTES.toLong(), SourceIssue.SIZE)
    val context = currentCoroutineContext()
    val buffer = ByteArrayOutputStream(before.size().toInt())
    val hash = readAndDigest(path, { context.ensureActive() }, SOURCE_BYTES.toLong()) { bytes, count ->
        buffer.write(bytes, 0, count)
    }
    val observed = System.currentTimeMillis()
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer.toByteArray())).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        throw SourceProblem(SourceIssue.FORMAT)
    }
    sourceCheck(text.isNotBlank() && text.none { it.isISOControl() && it !in "\n\r\t" }, SourceIssue.FORMAT)
    // CRLF、CR 和 LF 都是一个分隔符，末尾单个终止符不凭空新增一行，内部空行保留。
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').removeSuffix("\n").split('\n')
    val identity = sha256Of((rootKey + "\u0000" + fileKey).toByteArray())
    val result = SourcePreview(lines, hash, identity, observed, path) {
        val now = verifiedAttributes(root)
        sourceCheck(now.isDirectory && rootKey == entryIdentity(root, now) && sameEntry(before, verifiedAttributes(path)))
        allowed()
    }
    context.ensureActive()
    result.validate()
    return result
}
