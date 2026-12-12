package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private data class Summary(val chat: WorkspaceConversation?, val task: AgentTask?)

/** 消息来自当前聊天投影；活动任务与成员关系独立于审计加载、解密和分页。 */
@Composable
internal fun ConversationOverview(
    chatId: String?, controller: AgentTaskController?, messages: List<ChatMessage>, model: String?,
    generating: Boolean, loading: Boolean, failed: Boolean, retry: () -> Unit,
    openProject: (() -> Unit)?, openTasks: () -> Unit, openMessages: () -> Unit, openAudit: () -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var unavailable by remember(chatId, reload) { mutableStateOf(false) }
    val summary = if (controller != null && chatId != null) key(controller, chatId, reload) {
        remember {
            combine(controller.repository.conversation(chatId), controller.observe(chatId)) { chat, tasks ->
                Summary(chat, tasks.firstOrNull { !it.terminal })
            }.catch {
                AgentTaskController.reportFailure("conversation overview", it)
                unavailable = true
            }
        }.collectAsState(initial = null).value
    } else null
    val chat = summary?.chat
    val task = summary?.task
    val visible = remember(messages) { messages.filter { it.sender == "user" || it.sender == "ai" } }
    LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 720.dp).fillMaxWidth(),
        contentPadding = PaddingValues(KiyoriLayoutTokens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(chat?.title?.ifBlank { null } ?: stringResource(R.string.conversation_details_title),
                style = MaterialTheme.typography.headlineSmall)
            if (chat != null) {
                WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(chat.updatedAt)))
            }
            if (generating) {
                Text(stringResource(R.string.currently_generating), color = MaterialTheme.colorScheme.primary)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        if (controller != null && chatId != null) item {
            when {
                unavailable || (summary != null && chat == null) -> {
                    Text(stringResource(R.string.agent_task_conflict), color = MaterialTheme.colorScheme.error)
                    TextButton({ reload++ }) { Text(stringResource(R.string.refresh)) }
                }
                summary == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                task != null -> {
                    WorkspaceTaskRow(task, chat?.projectTitle ?: stringResource(R.string.agent_center_unbound),
                        prominent = true, open = openTasks)
                }
                else -> OutlinedButton(openTasks) {
                    Icon(Icons.Outlined.Add, null)
                    Text(stringResource(R.string.agent_task_new))
                }
            }
        }
        if (chat != null) item {
            WorkspaceHeading(stringResource(R.string.agent_linked_work))
            WorkspaceRow(chat.projectTitle ?: stringResource(R.string.agent_center_unbound),
                Icons.Outlined.FolderOpen, null, openProject ?: openTasks) {
                WorkspaceMeta(chat.workspace?.let { listOfNotNull(chat.workspaceEnv, it).joinToString(" · ") }
                    ?: stringResource(R.string.agent_no_workspace))
            }
        }
        item {
            WorkspaceHeading(stringResource(R.string.agent_recent_activity))
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text(stringResource(R.string.conversation_audit_load_failed), color = MaterialTheme.colorScheme.error)
            if (!loading && !failed && visible.isEmpty()) WorkspaceMeta(stringResource(R.string.conversation_audit_conversation_empty))
            if (visible.isNotEmpty()) {
                WorkspaceMeta(stringResource(R.string.agent_loaded_messages, visible.size))
                val last = visible.last()
                Surface(onClick = openMessages, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(last.content, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (last.timestamp > 0) WorkspaceMeta(workspaceTime(last.timestamp))
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed && !loading) TextButton(retry) { Text(stringResource(R.string.conversation_audit_retry_payload)) }
                TextButton(openMessages) { Text(stringResource(R.string.settings_total_messages)) }
                TextButton(openAudit) { Text(stringResource(R.string.agent_audit_info)) }
            }
        }
        if (model != null) item {
            WorkspaceHeading(stringResource(R.string.agent_last_model))
            Text(model)
        }
        if (chat != null) item { WorkspaceMeta(stringResource(R.string.agent_started, workspaceTime(chat.createdAt))) }
    }
}
