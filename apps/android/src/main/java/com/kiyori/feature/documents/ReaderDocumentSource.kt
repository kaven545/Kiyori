package com.kiyori.feature.documents

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal enum class ReaderDocumentVersion { SOURCE, EDITOR }

internal data class ReaderDocumentSource(val uri: Uri, val mime: String)

private enum class ReaderDocumentFormat(val extension: String, val mime: String) {
    TXT("txt", "text/plain"),
    EPUB("epub", "application/epub+zip"),
}

private fun WorkspaceDocument.readerFormat(): ReaderDocumentFormat? = when {
    kind == DocumentKind.TEXT && name.endsWith(".txt", ignoreCase = true) -> ReaderDocumentFormat.TXT
    kind == DocumentKind.EPUB && name.endsWith(".epub", ignoreCase = true) -> ReaderDocumentFormat.EPUB
    else -> null
}

internal val WorkspaceDocument.canReadInLegado: Boolean get() = readerFormat() != null

/** 仅在用户明确打开阅读时取源；工作台仍拥有唯一可编辑文本及恢复状态。 */
internal fun prepareReaderDocument(
    context: Context,
    document: WorkspaceDocument,
    version: ReaderDocumentVersion,
    checkActive: () -> Unit,
): ReaderDocumentSource {
    val format = requireNotNull(document.readerFormat()) { "阅读只接收 TXT 和 EPUB" }
    val fromEditor = version == ReaderDocumentVersion.EDITOR
    if (fromEditor) {
        require(format == ReaderDocumentFormat.TXT && document.hasTextBuffer) { "当前文档没有可阅读的编辑文本" }
        require(document.text.isNotEmpty()) { "当前文本为空" }
    } else {
        require(!document.source.startsWith("draft:")) { "新文档只有当前编辑版本" }
        val original = document.source.toUri()
        if (original.scheme == "content" && context.contentResolver.persistedUriPermissions.any {
                it.uri == original && it.isReadPermission
            }
        ) {
            // MD3 按显示名识别本地书；使用真实权限与文件名，避免把虚拟源误判成 TXT。
            val sameFormat = context.contentResolver.query(
                original, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { it.moveToFirst() && it.getString(0)?.endsWith(".${format.extension}", true) == true } == true
            if (sameFormat) return ReaderDocumentSource(original, format.mime)
        }
    }

    // 文档导出副本不会改变原始文件；读原文件时只交接打开时的字节，不使用 savedText。
    val identity = if (fromEditor) "editor\u0000${document.id}"
        else "source\u0000${document.environment.orEmpty()}\u0000${document.source}"
    val key = readerDocumentDigest(identity.toByteArray(Charsets.UTF_8))
    ReaderDocumentStore(context.noBackupFilesDir).put(key, format.extension, document.name, checkActive) { output ->
        if (fromEditor) {
            output.write(document.text.toByteArray(Charsets.UTF_8))
        } else {
            require(Files.isRegularFile(document.snapshot.toPath(), NOFOLLOW_LINKS)) { "文档源快照已失效" }
            Files.newInputStream(document.snapshot.toPath(), NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(32768)
                while (true) {
                    checkActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    output.write(buffer, 0, count)
                }
            }
        }
    }
    return ReaderDocumentSource(
        Uri.Builder().scheme("content").authority(context.packageName + READER_DOCUMENT_AUTHORITY)
            .appendPath("book").appendPath("$key.${format.extension}").build(),
        format.mime,
    )
}

private const val READER_DOCUMENT_AUTHORITY = ".reader.documents"
private val readerDocumentKey = Regex("[a-f0-9]{64}\\.(txt|epub)")

@OptIn(ExperimentalStdlibApi::class)
private fun readerDocumentDigest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

/** 只有这个固定目录里的原子快照能被阅读进程打开；URI 不含真实路径或显示名。 */
internal class ReaderDocumentStore(noBackup: File) {
    private val root = File(noBackup.canonicalFile, "legado-reader-documents")

    fun put(key: String, extension: String, name: String, checkActive: () -> Unit, write: (OutputStream) -> Unit) {
        val fileName = "$key.$extension"
        require(readerDocumentKey.matches(fileName))
        require(name.isNotBlank() && name.length <= 255 && name.none { it == '/' || it == '\\' || it.isISOControl() } &&
            name.endsWith(".$extension", true)) { "阅读文档文件名无效" }
        synchronized(storageLock) {
            check(root.isDirectory || root.mkdir() || root.isDirectory) { "无法建立阅读文档目录" }
            check(Files.isDirectory(root.toPath(), NOFOLLOW_LINKS) && root.canonicalFile == root) { "阅读文档目录无效" }
            replaceIfChanged(File(root, fileName), checkActive, write)
            replaceIfChanged(File(root, "$fileName.name"), checkActive) { it.write(name.toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun replaceIfChanged(file: File, checkActive: () -> Unit, write: (OutputStream) -> Unit) {
        val target = file.toPath()
        val exists = !Files.notExists(target, NOFOLLOW_LINKS)
        check(!exists || Files.isRegularFile(target, NOFOLLOW_LINKS)) { "阅读文档目标无效" }
        val scratch = Files.createTempFile(root.toPath(), "reader-", ".pending").toFile()
        try {
            scratch.outputStream().use { stream ->
                write(stream)
                check(scratch.length() > 0) { "阅读文档为空" }
                stream.fd.sync()
            }
            checkActive()
            if (exists && scratch.length() == file.length() && sha256(file, checkActive).contentEquals(sha256(scratch, checkActive))) {
                return
            }
            // 上游用 lastModified 判断是否重建目录；相同内容不改变位置，新内容必须单调递增。
            val timestamp = maxOf(System.currentTimeMillis(), file.lastModified() + 1)
            check(scratch.setLastModified(timestamp)) { "无法设置阅读文档修订时间" }
            Files.move(scratch.toPath(), target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(scratch.toPath())
        }
    }

    private fun sha256(file: File, checkActive: () -> Unit): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest()
    }

    fun find(fileName: String): Pair<File, String> {
        if (!readerDocumentKey.matches(fileName) || !Files.isDirectory(root.toPath(), NOFOLLOW_LINKS) ||
            root.canonicalFile != root) throw FileNotFoundException("无效的阅读文档")
        val file = File(root, fileName)
        val label = File(root, "$fileName.name")
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) ||
            !Files.isRegularFile(label.toPath(), NOFOLLOW_LINKS) || label.length() !in 1..1020L
        ) throw FileNotFoundException("阅读文档不存在")
        return file to label.readText(Charsets.UTF_8)
    }

    private companion object {
        val storageLock = Any()
    }
}

class ReaderDocumentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): Cursor {
        val (file, name) = resolve(uri)
        val columns = projection?.map { it }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_MIME_TYPE)
        return MatrixCursor(columns, 1).apply {
            addRow(columns.map { column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> name
                    OpenableColumns.SIZE -> file.length()
                    Document.COLUMN_LAST_MODIFIED -> file.lastModified()
                    Document.COLUMN_MIME_TYPE -> mime(file)
                    Document.COLUMN_FLAGS -> 0
                    else -> null
                }
            })
        }
    }

    override fun getType(uri: Uri): String = mime(resolve(uri).first)

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("阅读文档只允许读取")
        return ParcelFileDescriptor.open(resolve(uri).first, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    private fun resolve(uri: Uri): Pair<File, String> {
        val context = checkNotNull(context)
        if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("阅读文档仅供本应用读取")
        val paths = uri.pathSegments
        if (uri.scheme != "content" || uri.authority != context.packageName + READER_DOCUMENT_AUTHORITY ||
            paths.size != 2 || paths.first() != "book" || uri.query != null || uri.fragment != null
        ) throw FileNotFoundException("无效的阅读文档 URI")
        return ReaderDocumentStore(context.noBackupFilesDir).find(paths[1])
    }

    private fun mime(file: File): String =
        ReaderDocumentFormat.entries.single { it.extension == file.extension }.mime
}
