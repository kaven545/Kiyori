package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriFileSearchPage
import com.kiyori.feature.files.viewmodel.FileManagerViewModel

/** 复用文件管理完整搜索表面及文件操作 owner；正文打开仍交给唯一 Workspace。 */
@Composable
internal fun DocumentSearchScreen(workspace: DocumentWorkspace, manager: FileManagerViewModel?, onBack: () -> Unit,
    onContinue: () -> Unit, onWindows: () -> Unit, onSettings: () -> Unit,
    onFileLocation: (String, String?) -> Unit, onOpenWebLink: (String) -> Unit,
    onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit, modifier: Modifier = Modifier) {
    // 跨出模态工作台前处理未保存状态，不能先导航再发现 hide 被保护逻辑拒绝。
    fun leave(action: () -> Unit) {
        if (workspace.operationInProgress) return
        if (workspace.needsRecovery) { onWindows(); return }
        workspace.hide()
        if (!workspace.visible) action()
    }
    Box(modifier.fillMaxSize()) {
        if (manager == null) {
            Column {
                DocumentTopBar(
                    title = "搜索文档",
                    onBack = onBack,
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
                Text("文件索引尚未就绪", Modifier.padding(16.dp))
            }
        } else KiyoriFileSearchPage(manager, active = true, onBack = onBack, onSettings = onSettings,
            onLocation = { path, environment -> leave { onFileLocation(path, environment) } },
            onBrowser = { url -> leave { onOpenWebLink(url) } },
            onOpenAiDialogue = { leave(onOpenAiDialogue) }, onOpenBrowser = { leave(onOpenBrowser) },
            documentSearch = true, consumeInsets = true,
            externalBusy = workspace.operationInProgress || !workspace.settingsReady,
            onOpenFile = { file ->
                val source = file.fullPath ?: "${manager.categoryCatalog.allIndex.root}/${file.name}"
                if (workspace.needsRecovery && (workspace.document?.source != source || workspace.document?.environment != null) ||
                    workspace.document == null && workspace.recoveryAvailable) onWindows()
                else {
                    workspace.open(source, file.displayName)
                    if (workspace.document?.source == source && workspace.document?.environment == null) onContinue()
                }
            }, notice = {
                Column {
                    workspace.error?.let { DocumentFeedback(it, true, workspace::dismissError) }
                    if (workspace.needsRecovery) TextButton(onClick = onWindows, modifier = Modifier.fillMaxWidth()) {
                        Text("当前文档有未处理修改 · 查看已打开")
                    }
                }
            })
    }
}
