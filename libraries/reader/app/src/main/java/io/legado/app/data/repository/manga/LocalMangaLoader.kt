package io.legado.app.data.repository.manga

import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.core.provider.DocumentsContractCompat
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.domain.model.manga.MangaChapterContent
import io.legado.app.domain.model.manga.MangaPageContent
import io.legado.app.embedded.appCtx
import io.legado.app.exception.NoStackTraceException
import io.legado.app.utils.AlphanumComparator
import io.legado.app.utils.ArchiveUtils
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.treeChildren
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.InputStream

/** Dedicated local comic metadata loader for image directories and comic archives. */
internal class LocalMangaLoader(private val cacheRoot: File) : AutoCloseable {
    private val extractedRoots = linkedSetOf<File>()
    private val extractedBooks = mutableMapOf<String, File>()

    fun supports(book: Book): Boolean = book.originName.endsWith(".cbz", true) ||
            book.originName.endsWith(".zip", true) || localDirectory(book) != null

    /** 探测与加载按同一来源分类。目录只列举当前层，文件探测不把流交给会话。 */
    fun canRead(book: Book, openFile: () -> InputStream? = { openBookFile(book.bookUrl) }): Boolean = try {
        when (val directory = localDirectory(book)) {
            is Directory.Path -> !directory.file.list().isNullOrEmpty()
            is Directory.Tree -> directory.children().isNotEmpty()
            null -> openFile()?.use { it.read() >= 0 } == true
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    fun chapters(book: Book): List<BookChapter> =
        imageGroups(book).keys.mapIndexed { index, title ->
            BookChapter(
                url = "local-manga://chapter/$index",
                title = title,
                bookUrl = book.bookUrl,
                index = index,
            )
        }

    fun load(book: Book, chapter: BookChapter): MangaChapterContent {
        val entry = imageGroups(book).entries.elementAtOrNull(chapter.index)
            ?: throw NoStackTraceException("Local comic chapter is missing")
        val urls = entry.value.map(ImageEntry::url)
        return MangaChapterContent(
            chapter.index,
            chapter.title,
            chapter.url,
            urls.mapIndexed { index, url -> MangaPageContent(url, index, urls.size) },
            false,
            chapter.getFileName().substringBeforeLast('.'),
        )
    }

    private fun imageGroups(book: Book): Map<String, List<ImageEntry>> {
        val images = localDirectory(book)?.let(::directoryImages) ?: archiveImages(book)
        if (images.isEmpty()) throw NoStackTraceException("Local comic contains no images")
        val sorted = images.sortedWith(compareBy(AlphanumComparator) { it.path })
        val grouped = sorted.groupBy { image ->
            image.path.substringBeforeLast('/', "").takeIf { it.isNotBlank() } ?: book.name
        }
        return if (grouped.size == sorted.size) mapOf(book.name to sorted) else grouped
    }

    private fun archiveImages(book: Book): List<ImageEntry> {
        val root = extractedBooks.getOrPut(book.bookUrl) { extract(book) }
        return root.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            .map { ImageEntry(it.relativeTo(root).invariantSeparatorsPath, it.toURI().toString()) }
            .toList()
    }

    private fun extract(book: Book): File {
        val base = File(cacheRoot, MD5Utils.md5Encode16(book.bookUrl)).apply { mkdirs() }
        extractedRoots += base
        val files = ArchiveUtils.deCompress(book.bookUrl, base.path) { path ->
            path.substringAfterLast('.').lowercase() in IMAGE_EXTENSIONS
        }
        return files.map(File::getParentFile).filterNotNull().reduceOrNull(::commonParent) ?: base
    }

    private sealed interface Directory {
        data class Path(val file: File) : Directory
        data class Tree(val uri: Uri) : Directory {
            fun children() = treeChildren(appCtx, uri, DocumentsContract.getDocumentId(uri))
        }
    }

    // LocalBook.getBookInputStream 还会搜索同名文件并迁移主键，探测只能访问本次选中的来源。
    private fun openBookFile(url: String): InputStream? = if (url.startsWith("content://")) {
        appCtx.contentResolver.openInputStream(url.toUri())
    } else {
        localFile(url).inputStream()
    }

    private fun localFile(url: String) =
        if (url.startsWith("file:")) File(java.net.URI(url)) else File(url)

    private fun localDirectory(book: Book): Directory? {
        if (!book.bookUrl.startsWith("content://")) {
            return localFile(book.bookUrl).takeIf { it.isDirectory }?.let { Directory.Path(it) }
        }
        val uri = book.bookUrl.toUri()
        if (!DocumentsContractCompat.isTreeUri(uri)) return null

        // tree/root/document/child 也可能指向单个归档，不能退回 root 枚举兄弟目录。
        val root = uri.pathSegments.size == 2
        val id = when {
            root -> DocumentsContract.getTreeDocumentId(uri)
            uri.pathSegments.size == 4 -> DocumentsContract.getDocumentId(uri)
            else -> throw NoStackTraceException("Invalid local comic URI")
        }
        val target = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        val type = appCtx.contentResolver.query(
            target, arrayOf(Document.COLUMN_MIME_TYPE), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (type == Document.MIME_TYPE_DIR) return Directory.Tree(target)
        if (root || type.isNullOrEmpty()) {
            throw NoStackTraceException("Local comic directory is unavailable")
        }
        return null
    }

    private fun directoryImages(root: Directory): List<ImageEntry> = when (root) {
        is Directory.Path -> root.file.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            .map { ImageEntry(it.relativeTo(root.file).invariantSeparatorsPath, it.toURI().toString()) }
            .toList()

        is Directory.Tree -> documentImages(root, "")
    }

    private fun documentImages(directory: Directory.Tree, prefix: String): List<ImageEntry> =
        directory.children().flatMap { child ->
            val path = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
            when {
                child.isDir -> documentImages(Directory.Tree(child.uri), path)
                child.name.substringAfterLast('.', "")
                    .lowercase() in IMAGE_EXTENSIONS ->
                    listOf(ImageEntry(path, child.uri.toString()))

                else -> emptyList()
            }
        }

    private fun commonParent(first: File, second: File): File {
        var candidate: File? = first
        while (candidate != null && !second.toPath().startsWith(candidate.toPath())) candidate =
            candidate.parentFile
        return candidate ?: first
    }

    override fun close() {
        extractedRoots.forEach { it.deleteRecursively() }
        extractedRoots.clear()
        extractedBooks.clear()
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    }

    private data class ImageEntry(val path: String, val url: String)
}
