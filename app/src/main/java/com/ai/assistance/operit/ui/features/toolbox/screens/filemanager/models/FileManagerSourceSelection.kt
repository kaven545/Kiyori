package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

/** 历史入口只提供真实来源；操作仍由文件管理持有，不改动当前目录或索引。 */
data class FileManagerSourceSelection(val location: FileManagerLocation, val files: List<FileItem>)

fun fileManagerSourceSelection(sources: List<FileManagerLocation>): FileManagerSourceSelection? {
    if (sources.isEmpty()) return null
    val environments = sources.map { if (fileManagerIsLocal(it.environment)) null else it.environment }.distinct()
    if (environments.size != 1 || !fileManagerSupportsManagedFiles(environments.single())) return null
    val files = sources.map { source ->
        if (!source.path.startsWith('/')) return null
        val name = source.path.removePrefix("/")
        FileItem(name, false, fullPath = source.path, displayName = name.substringAfterLast('/'))
    }
    // 整批校验，不得把不支持的 URI、环境或无效路径悄悄从用户选择中去掉。
    if (files.any { !fileManagerIndexedNameValid(it) } || files.distinctBy { it.name }.size != files.size) return null
    return FileManagerSourceSelection(FileManagerLocation("/", environments.single()), files)
}
