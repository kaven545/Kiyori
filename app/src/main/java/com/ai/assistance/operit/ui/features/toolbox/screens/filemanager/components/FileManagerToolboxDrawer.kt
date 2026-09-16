package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.viewmodel.FileManagerViewModel
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.ai.assistance.operit.ui.features.websession.browser.chrome.KiyoriToolboxAction
import com.ai.assistance.operit.ui.features.websession.browser.chrome.KiyoriToolboxDrawer

/** 分类页与双栏使用同一工具箱；没有双栏的页面只禁用交换窗口，其他动作仍交给原所有者。 */
@Composable
internal fun FileManagerToolboxDrawer(
    manager: FileManagerViewModel, onDismiss: () -> Unit,
    onOpenAiDialogue: () -> Unit, onOpenBrowser: (() -> Unit)?,
    onHiddenFiles: () -> Unit, onTasks: (Boolean) -> Unit, onSwapPanes: (() -> Unit)? = null,
) {
    KiyoriToolboxDrawer(onDismiss = onDismiss, actions = listOf(
        KiyoriToolboxAction("AI 对话", Icons.AutoMirrored.Rounded.Chat, WebSessionBrowserMenuTone.AI_DIALOGUE,
            !manager.isWriting, onClick = onOpenAiDialogue),
        KiyoriToolboxAction("浏览器", Icons.Rounded.Language, WebSessionBrowserMenuTone.ADD_BOOKMARK,
            !manager.isWriting && onOpenBrowser != null, onClick = { onOpenBrowser?.invoke() }),
        KiyoriToolboxAction("取消粘贴", Icons.Rounded.ContentPasteOff, WebSessionBrowserMenuTone.DIAGNOSTICS,
            manager.clipboardFiles.isNotEmpty() && !manager.isWriting, onClick = manager::clearClipboard),
        KiyoriToolboxAction("隐藏文件", Icons.Rounded.Visibility, WebSessionBrowserMenuTone.ADD_BOOKMARK, onClick = onHiddenFiles),
        KiyoriToolboxAction("交换窗口", Icons.Rounded.SwapHoriz, WebSessionBrowserMenuTone.TOOLBOX,
            !manager.isWriting && onSwapPanes != null, onClick = { onSwapPanes?.invoke() }),
        KiyoriToolboxAction(if (manager.transferState.running) "传输任务 · 1" else "传输任务", Icons.Rounded.SyncAlt,
            WebSessionBrowserMenuTone.NETWORK_LOG, onClick = { onTasks(false) }),
        KiyoriToolboxAction("最近任务", Icons.Rounded.History, WebSessionBrowserMenuTone.DIAGNOSTICS, onClick = { onTasks(true) }),
    ))
}
