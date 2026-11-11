package com.kiyori.feature.files.models

import com.ai.assistance.operit.data.preferences.FileManagerSettings
import com.kiyori.capability.files.FileManagerCategory
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 相对路径是索引身份；displayName 才是目标文件名，不能用 basename 合并不同目录的文件。 */
data class FileManagerCategoryIndex(
    val root: String,
    val files: List<FileItem> = emptyList(),
    val unreadableCount: Int = 0,
    val directories: List<FileItem> = emptyList(),
) {
    /** 同一扫描的目录累计数；首页读取每个根的计数，不为每个快捷入口反复过滤整盘。 */
    val directoryCounts: Map<String, Int> by lazy {
        val counts = hashMapOf("" to files.size)
        for (file in files) {
            var parent = file.name.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) {
                counts[parent] = (counts[parent] ?: 0) + 1
                parent = parent.substringBeforeLast('/', "")
            }
        }
        counts
    }
    /** 由扫描线程一次分组；切换分类和首页计数只取派生分组，不反复遍历整盘快照。 */
    val byCategory: Map<FileManagerCategory, List<FileItem>> by lazy {
        val groups = linkedMapOf<FileManagerCategory, MutableList<FileItem>>()
        for (file in files) FileManagerCategory.from(file)?.let { groups.getOrPut(it) { ArrayList() }.add(file) }
        groups
    }
}

data class FileManagerCategoryFolder(val path: String, val name: String, val count: Int, val cover: FileItem?)
data class FileManagerCategoryProjection(val folders: List<FileManagerCategoryFolder>, val files: List<FileItem>)

private class CategoryFolderAccumulator(var count: Int, var cover: FileItem?)

fun fileManagerCategoryProjection(index: FileManagerCategoryIndex, directory: String?, query: String,
    sort: FileManagerSortMode, descending: Boolean, filter: FileManagerFilter = FileManagerFilter(),
    checkActive: () -> Unit = {},
): FileManagerCategoryProjection {
    val prefix = directory?.takeIf { it.isNotEmpty() }?.plus('/').orEmpty()
    // 文件夹只需要计数和最新封面，不保留每个子孙文件的第二份引用列表。
    val folders = linkedMapOf<String, CategoryFolderAccumulator>()
    val direct = mutableListOf<FileItem>()
    val normalizedQuery = query.trim()
    index.files.forEachIndexed { index, file ->
        if (index % 256 == 0) checkActive()
        if (!fileManagerCategoryMatches(file, directory, normalizedQuery, filter)) return@forEachIndexed
        val rest = file.name.removePrefix(prefix)
        if (directory != null && '/' in rest) {
            val name = rest.substringBefore('/')
            val previous = folders[name]
            if (previous == null) folders[name] = CategoryFolderAccumulator(1, file)
            else {
                previous.count++
                if (file.lastModified > (previous.cover?.lastModified ?: 0)) previous.cover = file
            }
        }
        else direct.add(file)
    }
    // 快捷范围保留真实空目录；分类页不传 directories，维持按匹配文件生成目录的语义。
    if (directory != null && normalizedQuery.isEmpty() && !filter.active) index.directories.forEachIndexed { index, folder ->
        if (index % 256 == 0) checkActive()
        if (directory.isNotEmpty() && !folder.name.startsWith(prefix)) return@forEachIndexed
        val rest = folder.name.removePrefix(prefix)
        if (rest.isNotEmpty()) folders.putIfAbsent(rest.substringBefore('/'), CategoryFolderAccumulator(0, null))
    }
    val comparator = when (sort) {
        FileManagerSortMode.SIZE -> compareBy<FileItem> { it.size }
        FileManagerSortMode.MODIFIED -> compareBy { it.lastModified }
        FileManagerSortMode.FORMAT -> compareBy { fileManagerExtension(it.displayName) }
        else -> compareBy { it.displayName.lowercase(java.util.Locale.ROOT) }
    }.let { if (descending) it.reversed() else it }.thenBy { it.name }
    var comparisons = 0
    return FileManagerCategoryProjection(folders.map { (name, folder) ->
        FileManagerCategoryFolder(prefix + name, name, folder.count, folder.cover)
    }.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }, direct.sortedWith { left, right ->
        if (++comparisons % 1024 == 0) checkActive()
        comparator.compare(left, right)
    })
}

fun fileManagerCategoryMatches(file: FileItem, directory: String?, query: String, filter: FileManagerFilter): Boolean =
    (directory.isNullOrEmpty() || file.name.startsWith("$directory/")) &&
        (query.isBlank() || file.name.contains(query.trim(), ignoreCase = true)) && filter.matches(file)

/** 只接受根内规范相对身份，拒绝路径逃逸；真实读写仍由安全文件引擎检查链接和指纹。 */
fun fileManagerIndexedNameValid(file: FileItem): Boolean = !file.isDirectory &&
    file.name.split('/').all { fileManagerNameError(it) == null } &&
    file.displayName == file.name.substringAfterLast('/')

suspend fun scanFileManagerCategories(root: Path, settings: FileManagerSettings): FileManagerCategoryIndex {
    val coroutine = currentCoroutineContext()
    // 仅根允许解析 /sdcard 别名；后续 walkFileTree 默认 NOFOLLOW，不能穿过链接进入 Linux 或其他卷。
    val canonicalRoot = root.toRealPath()
    check(Files.isDirectory(canonicalRoot) && Files.isReadable(canonicalRoot)) { "无法读取内部存储，请检查文件访问权限" }
    val files = mutableListOf<FileItem>()
    val directories = mutableListOf<FileItem>()
    var unreadable = 0
    val noMediaDirectories = hashSetOf<Path>()
    if (fileManagerDirectoryHasNoMedia(canonicalRoot.toFile())) noMediaDirectories.add(canonicalRoot)
    Files.walkFileTree(canonicalRoot, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            coroutine.ensureActive()
            if (dir.parent in noMediaDirectories || Files.isRegularFile(dir.resolve(".nomedia"), java.nio.file.LinkOption.NOFOLLOW_LINKS))
                noMediaDirectories.add(dir)
            if (dir == canonicalRoot) return FileVisitResult.CONTINUE
            val relative = canonicalRoot.relativize(dir).toString().replace('\\', '/')
            if (dir.fileName.toString() == ".kiyori-recycle-bin" || hidden(relative)) return FileVisitResult.SKIP_SUBTREE
            directories.add(FileItem(relative, true, lastModified = attrs.lastModifiedTime().toMillis(),
                fullPath = root.resolve(relative).toString(), displayName = dir.fileName.toString()))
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
                fullPath = root.resolve(canonicalRoot.relativize(file)).toString(), displayName = file.fileName.toString(),
                noMedia = file.parent in noMediaDirectories)
            // 首页“全部”搜索覆盖所有普通文件；六类目录仍由 byCategory 投影，不另做一次整盘扫描。
            if (!hidden(relative) && (settings.showSystemHiddenFiles || !item.noMedia || !item.isNoMediaContent())) files.add(item)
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
    return FileManagerCategoryIndex(root.toString(), files.toList(), unreadable, directories.toList())
}
