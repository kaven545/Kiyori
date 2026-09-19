package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

/** 统计回收列表的顶层记录，不递归累计文件夹内容；损坏/不可读记录不能冒充普通文件或空站。 */
data class FileManagerRecycleSummary(val folders: Int, val files: Int, val problems: Int) {
    companion object {
        fun from(entries: List<FileItem>): FileManagerRecycleSummary = FileManagerRecycleSummary(
            folders = entries.count { it.recycleProblem == null && it.isDirectory },
            files = entries.count { it.recycleProblem == null && !it.isDirectory },
            problems = entries.count { it.recycleProblem != null },
        )
    }
    val label: String get() = if (problems > 0) "统计不完整，请检查" else "文件夹: $folders 文件: $files"
}
