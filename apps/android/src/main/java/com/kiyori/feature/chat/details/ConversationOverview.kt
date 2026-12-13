package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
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
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private data class Summary(val chat: WorkspaceConversation?, val task: AgentTask?)

/** 消息来自当前聊天投影；活动任务与成员关系独立于审计加载、解密和分页。 */
@Composable
internal fun ConversationOverview(
    chatId: String?, controller: AgentTaskController?, messages: List<ChatMessage>, model: String?,
    audit: ConversationAuditEntity?, generating: Boolean, loading: Boolean, error: String?, retry: () -> Unit,
    openProject: ((String?) -> Unit)?, openTasks: (Boolean) -> Unit, openMessages: () -> Unit, openAudit: () -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var unavailable by remember(chatId, reload) { mutableStateOf(false) }
    val summary = if (controller != null && chatId != null) key(controller, chatId, reload) {
        remember {
            combine(controller.repository.conversation(chatId), controller.observe(chatId, activeOnly = true)) { chat, tasks ->
                Summary(chat, tasks.firstOrNull { !it.terminal })
            }.catch {
                AgentTaskController.reportFailure("conversation overview", it)
                unavailable = true
            }
        }.collectAsState(initial = null).value
    } else null
    val source = summary?.chat
    val chat = source?.destination
    val taskUnavailable = source?.taskUnavailableReason()
    val task = summary?.task
    val visible = remember(messages) { messages.filter { it.sender == "user" || it.sender == "ai" } }
    val colors = MaterialTheme.colorScheme
    WorkspaceOverview(main = {
        Text(chat?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.conversation_details_title),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        if (chat != null) WorkspaceMeta(stringResource(R.string.agent_updated, workspaceTime(source.updatedAt)))
        if (generating) {
            Text(stringResource(R.string.currently_generating), color = colors.primary)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (controller != null && chatId != null) {
            when {
                unavailable || (summary != null && chat == null) ->
                    WorkspaceProblem(stringResource(R.string.agent_task_conflict)) { reload++ }
                summary == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                task != null -> WorkspaceTaskRow(task, "", prominent = true) { openTasks(false) }
                taskUnavailable != null -> WorkspaceMeta(stringResource(taskUnavailable))
                else -> FilledTonalButton({ openTasks(true) }) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.agent_task_new))
                }
            }
        }
        WorkspaceHeading(stringResource(R.string.agent_recent_activity))
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null && !loading) WorkspaceProblem(error, R.string.conversation_audit_retry_payload, retry)
        val last = visible.lastOrNull()
        if (last != null) {
            Surface(onClick = openMessages, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(messageAuthor(last), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        if (last.timestamp > 0) Text(workspaceTime(last.timestamp), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    Text(messageExcerpt(last.content, ""), style = MaterialTheme.typography.bodyLarge,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.agent_loaded_messages, visible.size), style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant)
                }
            }
        } else if (!loading && error == null) WorkspaceMeta(stringResource(R.string.conversation_audit_conversation_empty))
    }, related = {
        if (chat != null) {
            WorkspaceHeading(stringResource(R.string.agent_linked_work))
            WorkspaceRow(chat.projectTitle ?: stringResource(R.string.agent_center_unbound),
                Icons.Outlined.FolderOpen, null, openProject?.let { { it(chat.projectId) } },
                emphasis = chat.projectId != null) {
                WorkspaceMeta(chat.workspace?.let { listOfNotNull(chat.workspaceEnv, it).joinToString(" · ") }
                    ?: stringResource(R.string.agent_no_workspace))
            }
        }
        if (model != null) {
            WorkspaceHeading(stringResource(R.string.agent_last_model))
            Text(model, style = MaterialTheme.typography.bodyLarge)
        }
        if (audit != null) {
            val warning = audit.completenessStatus !in setOf("COMPLETE", "IN_PROGRESS")
            WorkspaceRow(stringResource(R.string.agent_audit_info),
                if (warning) Icons.Outlined.WarningAmber else Icons.AutoMirrored.Outlined.FactCheck, null, openAudit) {
                Text(completenessLabel(audit.completenessStatus),
                    color = if (warning) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (chat != null) WorkspaceMeta(stringResource(R.string.agent_started, workspaceTime(source.createdAt)))
    })
}
