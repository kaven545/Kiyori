package com.ai.assistance.operit.ui.features.documents

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

internal class DocumentWindowAppearance(val window: android.view.Window?) {
    val paper: MutableState<DocumentPaperColors?> = mutableStateOf(null)
}
internal val LocalDocumentWindowAppearance = staticCompositionLocalOf<DocumentWindowAppearance?> { null }

/** 每个子 Dialog 都是独立窗口，亮度和图标不能只设置在背后的阅读窗口上。 */
@Composable
internal fun DocumentReaderDialogStyle(workspace: DocumentWorkspace) {
    val preferences = workspace.editorPreferences
    DocumentReaderWindowAppearance(preferences.novel.colors())
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    DisposableEffect(window, preferences.brightness) {
        val previous = window?.attributes?.screenBrightness
        if (window != null) window.attributes = window.attributes.apply { screenBrightness = preferences.brightness }
        onDispose { if (window != null && previous != null) window.attributes = window.attributes.apply { screenBrightness = previous } }
    }
    DisposableEffect(view, preferences.keepScreenOn) {
        val previous = view.keepScreenOn
        view.keepScreenOn = preferences.keepScreenOn
        onDispose { view.keepScreenOn = previous }
    }
}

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
        val accent = paper.accent?.let { Color(it) } ?: if (surface.luminance() < .35f) base.inversePrimary else base.primary
        base.copy(background = surface, onBackground = text, surface = surface, onSurface = text,
            onSurfaceVariant = secondary,
            primary = accent, onPrimary = if (accent.luminance() > .5f) Color.Black else Color.White,
            primaryContainer = lerp(surface, accent, .16f), onPrimaryContainer = text,
            secondaryContainer = lerp(surface, accent, .12f), onSecondaryContainer = text,
            surfaceContainerLowest = surface, surfaceContainerLow = lerp(surface, text, .025f),
            surfaceContainer = lerp(surface, text, .045f), surfaceContainerHigh = lerp(surface, text, .065f),
            surfaceContainerHighest = lerp(surface, text, .09f), outlineVariant = lerp(surface, text, .16f))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 只作用于当前模态窗口；子目录/抽屉各自拥有窗口，不写 Activity 的全局栏状态。 */
@Composable
internal fun DocumentReaderWindowAppearance(paper: DocumentPaperColors?) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val owner = LocalDocumentWindowAppearance.current
    if (owner?.window == window) {
        // 主窗口默认主题与阅读主题由同一处提交，避免父级 SideEffect 重组时覆盖子级图标明暗。
        DisposableEffect(owner, paper) {
            owner.paper.value = paper
            onDispose { owner.paper.value = null }
        }
        return
    }
    if (paper == null) return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller) {
        val status = controller.isAppearanceLightStatusBars
        val navigation = controller.isAppearanceLightNavigationBars
        onDispose {
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = navigation
        }
    }
    SideEffect {
        val light = paper.darkStatusIcons ?: (Color(paper.background).luminance() > .5f)
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
    }
}
