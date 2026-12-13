package com.kiyori.integration.ai.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenNavigationHandler
import com.kiyori.feature.chat.details.AgentProjectPanel
import com.kiyori.feature.chat.details.AgentTaskPanel
import com.kiyori.feature.chat.details.ProjectCenter
import com.kiyori.feature.chat.details.TaskFocus
import com.kiyori.feature.chat.screens.mainChatViewModel
import com.kiyori.ui.components.LocalIsCurrentScreen

/** 用户明确选择项目中的 Android 目录后，仍由 Shell 持有文件管理器。 */
internal val LocalOpenProjectDirectory = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
private fun projectBackEnabled() = LocalIsCurrentScreen.current && LocalKiyoriAiHostSystemBackEnabled.current

@Composable
internal fun ProjectCenterRoute(navigateTo: ScreenNavigationHandler) {
    ProjectCenter(mainChatViewModel().agentTasks.repository,
        active = projectBackEnabled(),
        openProject = { navigateTo(Screen.ProjectDetails(it)) },
        openTask = { navigateTo(Screen.TaskDetails(it.task.id, it.task.chatId, it.linkedId)) })
}

@Composable
internal fun ProjectDetailsRoute(
    screen: Screen.ProjectDetails,
    navigateTo: ScreenNavigationHandler,
    onGoBack: () -> Unit,
) {
    val model = mainChatViewModel()
    val current = model.currentChatId.collectAsState().value
    AgentProjectPanel(
        current, model.agentTasks.repository, projectBackEnabled(), model::createProjectChat,
        switchChat = { id -> model.openProjectChat(id).also { if (it) navigateTo(Screen.AiChat) } },
        onConversation = {
            // 已选中同一会话时不会触发 switchChat，仍要收起之前留在聊天上的详情或工作区面板。
            model.closeActiveChatPanel()
            navigateTo(Screen.AiChat)
        }, onBack = onGoBack, initialProjectId = screen.projectId,
        controller = model.agentTasks,
        openTask = { navigateTo(Screen.TaskDetails(it.id, it.chatId, it.projectId)) },
    )
}

@Composable
internal fun TaskDetailsRoute(screen: Screen.TaskDetails, navigateTo: ScreenNavigationHandler) {
    val model = mainChatViewModel()
    val current = model.currentChatId.collectAsState().value
    AgentTaskPanel(screen.chatId, model.agentTasks, {
        model.closeActiveChatPanel()
        navigateTo(Screen.AiChat)
    }, projectBackEnabled(),
        switchChat = model::openProjectChat, focus = TaskFocus(screen.taskId, screen.projectId, current == screen.chatId))
}
