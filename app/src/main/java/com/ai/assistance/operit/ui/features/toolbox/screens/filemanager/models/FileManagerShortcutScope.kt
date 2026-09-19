package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models

import java.nio.file.Paths

/** 根路径只限定索引范围，不改写文件身份；所有读写仍以内部存储相对路径交给原引擎。 */
data class FileManagerShortcutScope(val id: String, val title: String, val roots: List<String>) {
    init {
        require(roots.isNotEmpty() && roots.all { root ->
            root.isEmpty() || root.split('/').all { fileManagerNameError(it) == null }
        }) { "快捷目录范围无效" }
    }
    val baseDirectory: String get() = roots.singleOrNull().orEmpty()
    fun contains(name: String): Boolean = roots.any { it.isEmpty() || name.startsWith("$it/") }
}

fun fileManagerShortcutRoots(storage: String, paths: List<String>): List<String> {
    val root = Paths.get(storage).toAbsolutePath().normalize()
    val relative = paths.map { raw ->
        val path = Paths.get(raw)
        require(path.isAbsolute && path.none { it.toString() in setOf(".", "..") }) { "请输入绝对目录路径，不使用 . 或 .." }
        val normalized = path.normalize()
        require(normalized.startsWith(root)) { "快捷访问只索引内部存储中的目录" }
        root.relativize(normalized).toString().replace('\\', '/')
    }.distinct().sortedBy { it.length }
    // 重叠根只保留父目录，避免同一文件重复出现及跨范围选择。
    return relative.filter { child -> relative.none { parent -> parent != child && (parent.isEmpty() || child.startsWith("$parent/")) } }
}

fun fileManagerShortcutCount(index: FileManagerCategoryIndex, paths: List<String>): Int =
    fileManagerShortcutRoots(index.root, paths).sumOf { index.directoryCounts[it] ?: 0 }
