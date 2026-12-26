package com.kiyori.ui.common.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Injectable code-block visual renderer capability.
 * Only provided by AI chat message surfaces; generic Markdown outside AI chat keeps null
 * so arbitrary user/documentation Markdown never activates `kiyori-viz`.
 */
fun interface CodeBlockVisualRenderer {
    @Composable
    fun Render(
        index: Int,
        language: String,
        rawJson: String,
        isClosed: Boolean,
        enableDialogs: Boolean,
        modifier: Modifier,
    )
}

val LocalCodeBlockVisualRenderer = compositionLocalOf<CodeBlockVisualRenderer?> { null }
