package com.kiyori.feature.toolbox.screens.htmlpackager

import java.io.File

/** 打包只改临时副本。保留原入口文件，以免相对链接或脚本再次请求原文件名时失效。 */
internal fun prepareHtmlProjectEntry(directory: File, entry: String) {
    require(entry.isNotBlank() && entry !in setOf(".", "..") && '/' !in entry && '\\' !in entry && '\u0000' !in entry)
    val source = File(directory, entry)
    require(source.isFile) { "Selected HTML entry is unavailable" }
    require(source.extension.lowercase(java.util.Locale.ROOT) in setOf("html", "htm")) { "Selected entry is not HTML" }
    if (entry != "index.html") source.copyTo(File(directory, "index.html"), overwrite = true)
}
