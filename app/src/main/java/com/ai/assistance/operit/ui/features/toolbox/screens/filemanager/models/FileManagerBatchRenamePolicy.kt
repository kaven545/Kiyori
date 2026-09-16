package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

/** 一次替换只解释模板中的占位符，文件原名内的花括号不会被再次当作模板执行。 */
fun fileManagerBatchRenameName(file: FileItem, index: Int, pattern: String): String {
    val basename = file.name.substringAfterLast('/')
    val dot = basename.lastIndexOf('.').takeIf { !file.isDirectory && it > 0 } ?: basename.length
    return Regex("\\{(name|ext|n)\\}").replace(pattern) { match ->
        when (match.groupValues[1]) {
            "name" -> basename.substring(0, dot)
            "ext" -> basename.substring(dot)
            else -> (index + 1).toString()
        }
    }
}

fun fileManagerBatchRenameError(files: List<FileItem>, pattern: String): String? {
    val names = files.mapIndexed { index, file -> fileManagerBatchRenameName(file, index, pattern) }
    names.firstNotNullOfOrNull(::fileManagerNameError)?.let { return it }
    // 不同目录允许相同 basename，但同一目录的目标不可重复。
    if (names.zip(files).map { (name, file) -> file.name.substringBeforeLast('/', "") to name }.distinct().size != names.size)
        return "模板产生了重复名称，请加入 {n} 或保留原名"
    if (names.zip(files).all { (name, file) -> name == file.name.substringAfterLast('/') }) return "模板没有改变任何名称"
    return null
}
