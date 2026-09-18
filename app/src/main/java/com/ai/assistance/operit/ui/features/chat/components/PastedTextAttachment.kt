package com.ai.assistance.operit.ui.features.chat.components

import androidx.compose.ui.text.input.TextFieldValue

internal fun extractClipboardPastedText(
    previous: TextFieldValue,
    proposed: TextFieldValue,
    clipboardText: String
): String? {
    if (clipboardText.isEmpty()) return null

    val inserted = extractInsertedText(previous, proposed) ?: return null
    return inserted.takeIf {
        normalizeLineEndings(it) == normalizeLineEndings(clipboardText)
    }
}

/** 先确认一次长插入再读取剪贴板，避免普通键入触发 Android 剪贴板访问提示。 */
internal fun extractLongClipboardPaste(
    previous: TextFieldValue,
    proposed: TextFieldValue,
    threshold: Int,
    readClipboard: () -> String?,
): String? {
    if (previous.composition != null || proposed.composition != null) return null
    val inserted = extractInsertedText(previous, proposed) ?: return null
    if (inserted.length <= threshold.coerceAtLeast(0)) return null
    val clipboard = readClipboard() ?: return null
    return inserted.takeIf {
        normalizeLineEndings(it) == normalizeLineEndings(clipboard)
    }
}

private fun extractInsertedText(
    previous: TextFieldValue,
    proposed: TextFieldValue,
): String? {

    val previousText = previous.text
    val selectionStart = previous.selection.start.coerceIn(0, previousText.length)
    val selectionEnd = previous.selection.end.coerceIn(0, previousText.length)
    val insertionStart = minOf(selectionStart, selectionEnd)
    val insertionEnd = maxOf(selectionStart, selectionEnd)
    val prefix = previousText.substring(0, insertionStart)
    val suffix = previousText.substring(insertionEnd)

    if (!proposed.text.startsWith(prefix) || !proposed.text.endsWith(suffix)) return null

    val pastedEnd = proposed.text.length - suffix.length
    if (pastedEnd < prefix.length) return null

    return proposed.text.substring(prefix.length, pastedEnd)
}

private fun normalizeLineEndings(text: String): String {
    return text.replace("\r\n", "\n").replace('\r', '\n')
}
