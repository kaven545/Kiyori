package com.kiyori.feature.files.components

/**
 * 解析上一级目录路径，修复 `"/foo".substringBeforeLast("/")` 产生空字符串以及重复斜杠的问题。
 *
 * 原单栏遗留组件 `FileListPane` 在全仓核查中无任何生产调用方（真实双栏实现为 [FileManagerDualPane]），
 * 已移除死 UI 代码，仅保留被单元测试覆盖的父路径解析工具函数。
 */
internal fun resolveFileListParentPath(path: String): String {
    val normalized = path.trimEnd('/')
    if (normalized.isEmpty()) return "/"
    val idx = normalized.lastIndexOf('/')
    return if (idx <= 0) "/" else normalized.substring(0, idx).trimEnd('/').ifEmpty { "/" }
}
