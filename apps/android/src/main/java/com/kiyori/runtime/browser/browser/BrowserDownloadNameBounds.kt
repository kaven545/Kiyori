package com.kiyori.runtime.browser.browser

import com.kiyori.platform.storage.FileNameBounds

private const val MAX_NAME_UNITS = 180
// 分片直接拼在目标名后，必须连同最长 Int 编号一起满足文件系统分量上限。
private val maxNameBytes = FileNameBounds.COMPONENT_BYTES - ".part.2147483647".length
private val invalidNameChars = Regex("""[\x00-\x1f\x7f-\x9f\\/:*?"<>|]""")
private val extensionPattern = Regex("[A-Za-z0-9]+(?:[._-][A-Za-z0-9]+)*")

internal fun normalizeBrowserDownloadFileName(fileName: String): String {
    val name = fileName.replace(invalidNameChars, "_").trim().trimEnd(' ', '.').ifBlank { "download" }
    return FileNameBounds.fit(name, "", maxNameBytes, MAX_NAME_UNITS)
}

internal fun resolveAvailableBrowserDownloadFileName(
    suggestedFileName: String,
    isUnavailable: (String) -> Boolean,
): String {
    val name = normalizeBrowserDownloadFileName(suggestedFileName)
    if (!isUnavailable(name)) return name
    for (index in 1..9999) {
        val candidate = FileNameBounds.fit(name, " ($index)", maxNameBytes, MAX_NAME_UNITS)
        if (!isUnavailable(candidate)) return candidate
    }
    error("同名文件过多，请更换文件名或下载目录")
}

internal fun isBrowserDownloadSuffixValid(value: String): Boolean =
    value.length <= FileNameBounds.COMPONENT_BYTES && extensionPattern.matches(value)

internal fun browserDownloadRenameError(
    fileName: String,
    mode: BrowserDownloadRenameMode,
    input: String,
): String? {
    val raw = input.trim()
    if (raw.isEmpty() || raw.all { it == '.' }) return "请输入有效的文件名或扩展名"
    if (invalidNameChars.containsMatchIn(raw)) return "不能使用路径、控制字符或文件名保留符号"
    if (mode == BrowserDownloadRenameMode.SUFFIX && !isBrowserDownloadSuffixValid(raw.removePrefix("."))) {
        return "请输入有效扩展名，例如 mp4、zip 或 tar.gz"
    }
    val target = buildBrowserDownloadRenameTarget(fileName, mode, raw)
    if (target.endsWith('.')) return "文件名不能以点结尾"
    if (normalizeBrowserDownloadFileName(target) != target) return "文件名过长，请缩短名称或扩展名"
    return null
}

internal enum class BrowserDownloadRenameMode {
    RENAME,
    SUFFIX,
}

internal fun browserDownloadRenameInput(fileName: String, mode: BrowserDownloadRenameMode): String {
    val dot = fileName.lastIndexOf('.')
    return when (mode) {
        BrowserDownloadRenameMode.RENAME -> if (dot > 0) fileName.substring(0, dot) else fileName
        BrowserDownloadRenameMode.SUFFIX -> if (dot > 0) fileName.substring(dot + 1) else ""
    }
}

internal fun buildBrowserDownloadRenameTarget(
    fileName: String,
    mode: BrowserDownloadRenameMode,
    rawInput: String,
): String {
    val input = if (mode == BrowserDownloadRenameMode.SUFFIX) rawInput.trim().removePrefix(".") else rawInput.trim()
    if (input.isBlank() || input == "." || input == "..") return ""
    val stem = browserDownloadRenameInput(fileName, BrowserDownloadRenameMode.RENAME)
    val extension = browserDownloadRenameInput(fileName, BrowserDownloadRenameMode.SUFFIX)
    return when (mode) {
        BrowserDownloadRenameMode.RENAME -> when {
            input == stem -> fileName
            input.lastIndexOf('.') > 0 || extension.isBlank() -> input
            else -> "$input.$extension"
        }
        BrowserDownloadRenameMode.SUFFIX -> "$stem.$input"
    }
}
