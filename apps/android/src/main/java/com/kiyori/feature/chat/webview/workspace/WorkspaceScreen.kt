package com.kiyori.feature.chat.webview.workspace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceManager
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import java.io.File

/**
 * 主工作区屏幕组件
 * 根据聊天状态显示不同的工作区界面
 */
@Composable
fun WorkspaceScreen(
    actualViewModel: ChatViewModel,
    currentChat: ChatHistory?,
    isVisible: Boolean,
    systemBackEnabled: Boolean = true,
    onClose: () -> Unit = { actualViewModel.closeWorkspacePanel() },
    onExportClick: (workDir: File) -> Unit
) {
    // 面板根级返回拦截：在子页之前注册，确保子页（FileBrowser / 预览 WebView 返回）优先消费，
    // 消费到根层后稳定关闭工作区并回到来源面板，避免穿透至软件首页 Pager。
    BackHandler(enabled = isVisible && systemBackEnabled) {
        onClose()
    }

    if (currentChat?.workspace != null) {
        val workspacePath = currentChat.workspace
        key(currentChat.id, workspacePath, currentChat.workspaceEnv) {
            WorkspaceManager(
                actualViewModel = actualViewModel,
                currentChat = currentChat,
                workspacePath = workspacePath,
                workspaceEnv = currentChat.workspaceEnv,
                isVisible = isVisible,
                systemBackEnabled = systemBackEnabled,
                onClose = onClose,
                onExportClick = onExportClick
            )
        }
    } else if (currentChat != null) {
        val chatHistories by actualViewModel.chatHistories.collectAsState()
        val recentWorkspaces = remember(chatHistories, currentChat.id) {
            chatHistories
                .asSequence()
                .filter { !it.workspace.isNullOrBlank() && it.id != currentChat.id }
                .sortedByDescending { it.updatedAt }
                .distinctBy { it.workspace to it.workspaceEnv }
                .take(5)
                .map { chat ->
                    RecentWorkspaceSuggestion(
                        path = chat.workspace!!,
                        environment = chat.workspaceEnv,
                        chatTitle = chat.title,
                    )
                }
                .toList()
        }
        key(currentChat.id) {
            WorkspaceSetup(
                chatId = currentChat.id,
                isVisible = isVisible,
                systemBackEnabled = systemBackEnabled,
                workspaceRepository = actualViewModel.conversationWorkspace,
                recentWorkspaces = recentWorkspaces,
                onClose = onClose,
                onBindWorkspace = { workspacePath, workspaceEnv ->
                    actualViewModel.bindChatToWorkspace(currentChat.id, workspacePath, workspaceEnv)
                }
            )
        }
    } else {
        val localizedResources = LocalResources.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = localizedResources.getString(R.string.please_select_or_create_conversation),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
}
