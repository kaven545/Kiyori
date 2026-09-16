package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

import com.ai.assistance.operit.data.preferences.FileManagerSettings
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 相对路径是索引身份；displayName 才是目标文件名，不能用 basename 合并不同目录的图片。 */
data class FileManagerImageIndex(
    val root: String,
    val files: List<FileItem> = emptyList(),
    val unreadableCount: Int = 0,
)

data class FileManagerImageFolder(val path: String, val name: String, val count: Int, val cover: FileItem)
data class FileManagerImageProjection(val folders: List<FileManagerImageFolder>, val files: List<FileItem>)

fun fileManagerImageProjection(index: FileManagerImageIndex, directory: String?, query: String,
    sort: FileManagerSortMode, descending: Boolean, filter: FileManagerFilter = FileManagerFilter()): FileManagerImageProjection {
    val prefix = directory?.takeIf { it.isNotEmpty() }?.plus('/').orEmpty()
    val matching = index.files.filter { fileManagerImageMatches(it, directory, query, filter) }
    val folders = linkedMapOf<String, MutableList<FileItem>>()
    val direct = mutableListOf<FileItem>()
    matching.forEach { file ->
        val rest = file.name.removePrefix(prefix)
        if (directory != null && '/' in rest) folders.getOrPut(rest.substringBefore('/')) { mutableListOf() }.add(file)
        else direct.add(file)
    }
    val comparator = when (sort) {
        FileManagerSortMode.SIZE -> compareBy<FileItem> { it.size }
        FileManagerSortMode.MODIFIED -> compareBy { it.lastModified }
        FileManagerSortMode.FORMAT -> compareBy { fileManagerExtension(it.displayName) }
        else -> compareBy { it.displayName.lowercase(java.util.Locale.ROOT) }
    }.let { if (descending) it.reversed() else it }.thenBy { it.name }
    return FileManagerImageProjection(folders.map { (name, files) ->
        FileManagerImageFolder(prefix + name, name, files.size, files.maxBy { it.lastModified })
    }.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }, direct.sortedWith(comparator))
}

fun fileManagerImageMatches(file: FileItem, directory: String?, query: String, filter: FileManagerFilter): Boolean =
    (directory.isNullOrEmpty() || file.name.startsWith("$directory/")) &&
        (query.isBlank() || file.name.contains(query.trim(), ignoreCase = true)) && filter.matches(file)

/** 只接受根内规范相对身份，拒绝路径逃逸；真实读写仍由安全文件引擎检查链接和指纹。 */
fun fileManagerIndexedNameValid(file: FileItem): Boolean = !file.isDirectory &&
    file.name.split('/').all { fileManagerNameError(it) == null } &&
    file.displayName == file.name.substringAfterLast('/')

suspend fun scanFileManagerImages(root: Path, settings: FileManagerSettings): FileManagerImageIndex {
    val coroutine = currentCoroutineContext()
    // 仅根允许解析 /sdcard 别名；后续 walkFileTree 默认 NOFOLLOW，不能穿过链接进入 Linux 或其他卷。
    val canonicalRoot = root.toRealPath()
    check(Files.isDirectory(canonicalRoot) && Files.isReadable(canonicalRoot)) { "无法读取内部存储，请检查文件访问权限" }
    val files = mutableListOf<FileItem>()
    var unreadable = 0
    Files.walkFileTree(canonicalRoot, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            coroutine.ensureActive()
            if (dir == canonicalRoot) return FileVisitResult.CONTINUE
            val relative = canonicalRoot.relativize(dir).toString().replace('\\', '/')
            if (dir.fileName.toString() == ".kiyori-recycle-bin" || hidden(relative)) return FileVisitResult.SKIP_SUBTREE
            return FileVisitResult.CONTINUE
        }
        fun hidden(relative: String): Boolean =
            (!settings.showHiddenFiles && relative.split('/').any { it.startsWith('.') }) ||
                (!settings.showManuallyHiddenFiles && settings.manuallyHiddenFiles.any {
                    it.contains(root.resolve(relative).toString(), null) ||
                        it.contains(canonicalRoot.resolve(relative).toString(), null)
                })
        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            coroutine.ensureActive()
            if (!attrs.isRegularFile || attrs.isSymbolicLink) return FileVisitResult.CONTINUE
            val relative = canonicalRoot.relativize(file).toString().replace('\\', '/')
            val item = FileItem(relative, false, attrs.size(), attrs.lastModifiedTime().toMillis(),
                fullPath = root.resolve(canonicalRoot.relativize(file)).toString(), displayName = file.fileName.toString())
            if (!hidden(relative) && fileManagerFileKind(item) == FileManagerFileKind.IMAGE) files.add(item)
            return FileVisitResult.CONTINUE
        }
        override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
            coroutine.ensureActive()
            if (file == canonicalRoot) throw exc
            unreadable++
            return FileVisitResult.CONTINUE
        }
        override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
            coroutine.ensureActive()
            if (exc != null) { if (dir == canonicalRoot) throw exc else unreadable++ }
            return FileVisitResult.CONTINUE
        }
    })
    return FileManagerImageIndex(root.toString(), files.toList(), unreadable)
}
