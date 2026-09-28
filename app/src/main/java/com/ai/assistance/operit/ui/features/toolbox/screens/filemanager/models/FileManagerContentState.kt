package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

import java.util.Locale

// MEDIA 保留既有标识，专指视频；MUSIC 始终走音乐队列和歌曲界面。
enum class FileManagerOpenKind(val label: String, val description: String) {
    MUSIC("内置音乐播放器", "播放音频，显示封面与歌词"),
    MEDIA("内置视频播放器", "播放视频，支持字幕与画面控制"),
    IMAGE("图片查看器", "预览、缩放图片"),
    DOCUMENT("文档工作台", "阅读 PDF、EPUB 和 Office 文档"),
    TEXT("文本编辑器", "查看和编辑文本、代码"),
    BROWSER("内置浏览器", "打开网页文件"),
    SYSTEM("其他应用", "选择手机中支持此文件的应用"),
    CHOOSE("每次询问", "每次打开时选择")
}

val MUSIC_FILE_EXTENSIONS = setOf("mp3", "wav", "ogg", "oga", "flac", "m4a", "aac", "opus", "wma", "ape", "aiff", "aif", "alac", "amr", "m4b", "ac3", "dts", "dsf", "dff", "mid", "midi")
val VIDEO_FILE_EXTENSIONS = setOf("mp4", "avi", "mkv", "mov", "webm", "m4v", "3gp", "3g2", "mpeg", "mpg", "m2ts", "mts", "flv", "wmv", "vob", "rm", "rmvb", "m3u8", "mpd")

fun fileOpenFormat(name: String, mimeType: String? = null): String? {
    val extension = name.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (extension.matches(Regex("[a-z0-9][a-z0-9_+-]{0,19}"))) return "ext:$extension"
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    return mime?.takeIf { it != "application/octet-stream" && it != "*/*" && it.matches(Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")) }?.let { "mime:$it" }
}

fun fileOpenFormatLabel(key: String): String = if (key.startsWith("ext:")) ".${key.removePrefix("ext:")}" else key.removePrefix("mime:")

fun fileOpenDefault(name: String, mimeType: String? = null): FileManagerOpenKind {
    val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (mime.startsWith("audio/") || mime in setOf("application/ogg", "application/x-flac")) return FileManagerOpenKind.MUSIC
    if (mime.startsWith("video/") || mime in setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml")) return FileManagerOpenKind.MEDIA
    if (mime.startsWith("image/")) return FileManagerOpenKind.IMAGE
    if (mime in setOf("text/html", "application/xhtml+xml")) return FileManagerOpenKind.BROWSER
    if (mime in setOf("application/pdf", "application/epub+zip") || mime.startsWith("application/vnd.openxmlformats-officedocument.")) return FileManagerOpenKind.DOCUMENT
    if (mime.startsWith("text/")) return FileManagerOpenKind.TEXT
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (extension in MUSIC_FILE_EXTENSIONS) return FileManagerOpenKind.MUSIC
    if (extension in VIDEO_FILE_EXTENSIONS) return FileManagerOpenKind.MEDIA
    if (extension in setOf("html", "htm", "xhtml")) return FileManagerOpenKind.BROWSER
    if (extension in setOf("epub", "pdf", "docx", "xlsx", "pptx")) return FileManagerOpenKind.DOCUMENT
    if (extension in setOf("ts", "csv", "tsv", "markdown", "sql", "properties", "gradle", "go", "dart", "h", "hpp", "mjs", "cjs", "lrc", "srt", "ass", "vtt") ||
        name.substringAfterLast('/').lowercase(Locale.ROOT) in setOf("readme", "license", "makefile", "dockerfile", ".gitignore", ".env")) return FileManagerOpenKind.TEXT
    return when (fileManagerFileKind(FileItem(name, false))) {
        FileManagerFileKind.TEXT, FileManagerFileKind.CODE -> FileManagerOpenKind.TEXT
        FileManagerFileKind.IMAGE -> FileManagerOpenKind.IMAGE
        else -> FileManagerOpenKind.CHOOSE
    }
}

fun resolveFileOpenKind(name: String, mimeType: String?, defaults: Map<String, String>, useSystemVideo: Boolean = false): FileManagerOpenKind =
    defaults[fileOpenFormat(name, mimeType)]?.let { saved -> FileManagerOpenKind.entries.firstOrNull { it.name == saved } }
        ?: fileOpenDefault(name, mimeType).let { if (it == FileManagerOpenKind.MEDIA && useSystemVideo) FileManagerOpenKind.SYSTEM else it }

fun fileManagerOpenKind(file: FileItem): FileManagerOpenKind = fileOpenDefault(file.displayName)

data class FileManagerOpenRequest(val id: Long, val path: String, val name: String, val kind: FileManagerOpenKind,
    val environment: String? = null, val mimeType: String? = null)
