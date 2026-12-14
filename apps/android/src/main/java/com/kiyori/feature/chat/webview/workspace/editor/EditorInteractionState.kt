package com.kiyori.feature.chat.webview.workspace.editor



data class EditorInteractionState(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val selectionCharacters: Int = 0,
    val selectionStart: Int = 0,
    val selectionEnd: Int = 0,
    val lineCount: Int = 1,
    val canJumpBack: Boolean = false,
    val canJumpForward: Boolean = false,
    val zoomScale: Float = 1f,
)

/** 只读视口投影；快速滚动不能改变选区或产生撤销记录。 */
data class EditorViewportState(val fraction: Float = 0f, val canScroll: Boolean = false)
