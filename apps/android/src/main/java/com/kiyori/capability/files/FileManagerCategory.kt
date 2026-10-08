package com.kiyori.capability.files



/** Shell 与文件管理页面共享的纯分类契约，不依赖 UI、文件后端或 Android。 */
enum class FileManagerCategory(val label: String, val formats: List<String>, val gridByDefault: Boolean = false) {
    IMAGE("图片", listOf("jpg", "jpeg", "png", "gif", "webp", "heic", "avif", "bmp"), true),
    VIDEO("视频", listOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp"), true),
    AUDIO("音频", listOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")),
    DOCUMENT("文档", listOf("pdf", "docx", "xlsx", "pptx", "txt", "md", "csv", "odt")),
    PACKAGE("安装包", listOf("apk", "apks", "xapk", "aab")),
    ARCHIVE("压缩包", listOf("zip", "rar", "7z", "tar", "tar.gz", "gz", "xz", "zst"));


    companion object
}
