package com.ai.assistance.operit.ui.features.documents

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** 阅读局部主题：菜单和正文共用纸色，不能在夜间阅读时弹出白色工具面板。 */
@Composable
internal fun DocumentReaderTheme(paper: DocumentPaperColors?, content: @Composable () -> Unit) {
    if (paper == null) { content(); return }
    val base = MaterialTheme.colorScheme
    val scheme = remember(paper, base) {
        val surface = Color(paper.background)
        val text = Color(paper.text)
        val secondary = Color(paper.secondary)
        // 纸色可能与应用当前主题明暗相反；夜纸使用 inversePrimary，避免抽屉按钮在深色背景上失去对比度。
        val accent = if (surface.luminance() < .35f) base.inversePrimary else base.primary
        base.copy(background = surface, onBackground = text, surface = surface, onSurface = text,
            onSurfaceVariant = secondary,
            primaryContainer = lerp(surface, accent, .16f), onPrimaryContainer = text,
            secondaryContainer = lerp(surface, accent, .12f), onSecondaryContainer = text,
            surfaceContainerLowest = surface, surfaceContainerLow = lerp(surface, text, .025f),
            surfaceContainer = lerp(surface, text, .045f), surfaceContainerHigh = lerp(surface, text, .065f),
            surfaceContainerHighest = lerp(surface, text, .09f), outlineVariant = lerp(surface, text, .16f))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
