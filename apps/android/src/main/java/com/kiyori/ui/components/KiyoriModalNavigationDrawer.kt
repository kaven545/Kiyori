package com.kiyori.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

/**
 * 文件和音乐共用的模态侧栏：
 * 直接复用 [KiyoriModalSideDrawer] 统一引擎，使全部四个左抽屉（AI 功能、AI 会话、文件存储、音乐）
 * 在宽度几何、LTR/RTL 折叠屏避让、全高表面材质、遮罩透明度、跟手横向滑退、竖向滚动让位、
 * 点击优先与 Back 行为上保持 100% 一致；抽屉打开时隔离背景层无障碍焦点。
 */
@Composable
internal fun KiyoriModalNavigationDrawer(
    isOpen: Boolean,
    width: Dp,
    onDismiss: () -> Unit,
    dismissLabel: String,
    drawerContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    swipeToDismissEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        Box(if (isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
            content()
        }
        KiyoriModalSideDrawer(
            isOpen = isOpen,
            onDismiss = onDismiss,
            backHandlerEnabled = true,
            dismissLabel = dismissLabel,
            swipeToDismissEnabled = swipeToDismissEnabled,
            applyInternalStatusBarPadding = true,
            overrideWidth = width,
            content = drawerContent,
        )
    }
}
