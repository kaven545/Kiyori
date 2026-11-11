package com.kiyori.feature.files.models

import com.kiyori.capability.files.FileManagerCategory
import com.ai.assistance.operit.data.preferences.FileManagerSettings

/** 分类只决定索引投影与展示；打开、权限和写操作仍由原文件管理器负责。 */
fun FileManagerCategory.accepts(file: FileItem): Boolean = FileManagerCategory.from(file) == this

const val FILE_MANAGER_SMALL_FILE_BYTES = 30L * 1024L

/** 仅隐藏分类中的小图片/文档，保留全索引供实际目录、搜索及快捷入口使用。 */
fun FileManagerCategory.visibleFiles(files: List<FileItem>, settings: FileManagerSettings): List<FileItem> {
    val minimum = when (this) {
        FileManagerCategory.IMAGE -> settings.imageMinBytes
        FileManagerCategory.DOCUMENT -> settings.documentMinBytes
        else -> 0L
    }
    return if (minimum > 0) files.filter { it.size >= minimum } else files
}

/** .nomedia 只抑制媒体，不能把同目录的文档或目录入口一起隐藏。 */
internal fun FileItem.isNoMediaContent(): Boolean = !isDirectory &&
    FileManagerCategory.from(this) in setOf(FileManagerCategory.IMAGE, FileManagerCategory.AUDIO, FileManagerCategory.VIDEO)

/** 仅在文件 IO 线程调用；检查祖先保证从子目录直接进入时也遵守 .nomedia。 */
internal fun fileManagerDirectoryHasNoMedia(directory: java.io.File): Boolean {
    var current: java.io.File? = directory
    while (current != null) {
        if (java.nio.file.Files.isRegularFile(current.resolve(".nomedia").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return true
        current = current.parentFile
    }
    return false
}

fun FileManagerCategory.Companion.from(file: FileItem): FileManagerCategory? = when (fileManagerFileKind(file)) {
    FileManagerFileKind.IMAGE -> FileManagerCategory.IMAGE
    FileManagerFileKind.VIDEO -> FileManagerCategory.VIDEO
    FileManagerFileKind.AUDIO -> FileManagerCategory.AUDIO
    FileManagerFileKind.PDF, FileManagerFileKind.DOCUMENT, FileManagerFileKind.SHEET,
    FileManagerFileKind.PRESENTATION, FileManagerFileKind.TEXT -> FileManagerCategory.DOCUMENT
    FileManagerFileKind.PACKAGE -> FileManagerCategory.PACKAGE
    FileManagerFileKind.ARCHIVE -> FileManagerCategory.ARCHIVE
    else -> null
}


fun fileManagerCategoryOpenLabel(file: FileItem): String = when {
    fileManagerCategoryCanExtract(file) -> "解压到文件夹"
    fileManagerOpenKind(file) == FileManagerOpenKind.IMAGE -> "查看图片"
    fileManagerOpenKind(file) in setOf(FileManagerOpenKind.MEDIA, FileManagerOpenKind.MUSIC) -> "播放"
    fileManagerOpenKind(file) == FileManagerOpenKind.TEXT -> "查看文本"
    file.displayName.endsWith(".apk", ignoreCase = true) -> "使用系统安装器打开"
    else -> "使用系统应用打开"
}

/** 现有安全解压引擎仅支持 ZIP；其他容器显式使用系统应用，不假装内置支持。 */
fun fileManagerCategoryCanExtract(file: FileItem): Boolean =
    FileManagerCategory.from(file) == FileManagerCategory.ARCHIVE && file.displayName.endsWith(".zip", ignoreCase = true)

/** 多选分享必须根据真实类型聚合，文档混合格式不能声明为图片。 */
fun fileManagerShareMime(types: List<String>): String {
    if (types.isEmpty()) return "*/*"
    if (types.distinct().size == 1) return types.first()
    val families = types.map { it.substringBefore('/') }.distinct()
    return if (families.size == 1 && families.single() != "application") "${families.single()}/*" else "*/*"
}
