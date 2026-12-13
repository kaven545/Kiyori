package com.kiyori.feature.chat.details

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.WorkspaceConversation
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStatusBadge
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private data class Summary(val chat: WorkspaceConversation?, val task: AgentTask?)

private fun formatCompactCount(value: Long): String =
    when {
        value >= 1_000_000L -> String.format("%.1fM", value / 1_000_000.0)
        value >= 10_000L -> String.format("%.1fk", value / 1_000.0)
        value >= 1_000L -> String.format("%.1fk", value / 1_000.0)
        else -> value.toString()
    }

/** 消息来自当前聊天投影；活动任务与成员关系独立于审计加载、解密和分页。 */
@Composable
internal fun ConversationOverview(
    chatId: String?,
    controller: AgentTaskController?,
    messages: List<ChatMessage>,
    model: String?,
    audit: ConversationAuditEntity?,
    storedPayloadBytes: Long,
    generating: Boolean,
    loading: Boolean,
    error: String?,
    retry: () -> Unit,
    openProject: ((String?) -> Unit)?,
    openTasks: (Boolean) -> Unit,
    openMessages: () -> Unit,
    openAudit: () -> Unit,
    onOpenWorkspace: (() -> Unit)? = null,
    onAnnotate: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
) {
    var reload by remember { mutableIntStateOf(0) }
    var unavailable by remember(chatId, reload) { mutableStateOf(false) }
    val summary =
        if (controller != null && chatId != null) {
            key(controller, chatId, reload) {
                remember {
                    combine(
                        controller.repository.conversation(chatId),
                        controller.observe(chatId, activeOnly = true),
                    ) { chat, tasks ->
                        Summary(chat, tasks.firstOrNull { !it.terminal })
                    }.catch {
                        AgentTaskController.reportFailure("conversation overview", it)
                        unavailable = true
                    }
                }.collectAsState(initial = null).value
            }
        } else null
    val source = summary?.chat
    val chat = source?.destination
    val taskUnavailable = source?.taskUnavailableReason()
    val task = summary?.task
    val visible = remember(messages) { messages.filter { it.sender == "user" || it.sender == "ai" } }
    val userTurns = remember(visible) { visible.count { it.sender == "user" } }
    val aiTurns = remember(visible) { visible.count { it.sender == "ai" } }
    val totalInputTokens = remember(visible) { visible.sumOf { it.inputTokens.toLong().coerceAtLeast(0L) } }
    val totalOutputTokens = remember(visible) { visible.sumOf { it.outputTokens.toLong().coerceAtLeast(0L) } }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val openDirectory = LocalOpenProjectDirectory.current
    val canOpenLocalDir =
        openDirectory != null &&
            !chat?.workspace.isNullOrBlank() &&
            (chat?.workspaceEnv.isNullOrBlank() || chat?.workspaceEnv.equals("android", true))

    WorkspaceOverview(
        main = {
            // 1. 会话状态与遥测主卡片
            WorkspaceSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = chat?.title?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.conversation_details_title),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (chat != null) {
                            Text(
                                text = stringResource(R.string.agent_updated, workspaceTime(source.updatedAt)),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (generating) {
                        KiyoriStatusBadge(
                            label = stringResource(R.string.currently_generating),
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        )
                    } else if (source?.projectArchived == true) {
                        KiyoriStatusBadge(
                            label = stringResource(R.string.agent_project_archived),
                            containerColor = colors.surfaceContainerHighest,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                }

                if (generating) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.extraSmall),
                    )
                }

                // 3 格紧凑统计条：消息总数 / Token / 审计事件
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkspaceMetricTile(
                        label = stringResource(R.string.details_metric_messages),
                        value = visible.size.toString(),
                        subtext = stringResource(R.string.details_turns_breakdown, userTurns, aiTurns),
                        icon = Icons.Outlined.Forum,
                        tone = KiyoriSemanticTone.BLUE,
                        onClick = openMessages,
                        modifier = Modifier.weight(1f),
                    )
                    WorkspaceMetricTile(
                        label = "Token",
                        value = formatCompactCount(totalInputTokens + totalOutputTokens),
                        subtext = "↑${formatCompactCount(totalInputTokens)} ↓${formatCompactCount(totalOutputTokens)}",
                        icon = Icons.Outlined.DataUsage,
                        tone = KiyoriSemanticTone.PURPLE,
                        modifier = Modifier.weight(1f),
                    )
                    WorkspaceMetricTile(
                        label = stringResource(R.string.details_metric_audit_events),
                        value = (audit?.eventCount ?: 0).toString(),
                        subtext =
                            if (storedPayloadBytes > 0) Formatter.formatShortFileSize(context, storedPayloadBytes)
                            else stringResource(R.string.agent_audit_events_unit),
                        icon = Icons.Outlined.History,
                        tone = KiyoriSemanticTone.CYAN,
                        onClick = openAudit,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 2. 活动任务焦点卡片
            if (controller != null && chatId != null) {
                when {
                    unavailable || (summary != null && chat == null) -> {
                        WorkspaceProblem(stringResource(R.string.agent_task_conflict)) { reload++ }
                    }
                    summary == null -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    task != null -> {
                        WorkspaceHeading(stringResource(R.string.details_active_task_section))
                        WorkspaceTaskRow(
                            task = task,
                            owner = "",
                            prominent = true,
                        ) { openTasks(false) }
                    }
                    taskUnavailable != null -> {
                        WorkspaceSectionCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                WorkspaceGlyph(Icons.Outlined.Checklist, tone = KiyoriSemanticTone.ORANGE)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.details_active_task_section),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    WorkspaceMeta(stringResource(taskUnavailable))
                                }
                            }
                        }
                    }
                    else -> {
                        WorkspaceSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                WorkspaceGlyph(Icons.Outlined.Checklist, tone = KiyoriSemanticTone.CYAN)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.agent_empty_tasks),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = stringResource(R.string.agent_task_intro),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                FilledTonalButton(onClick = { openTasks(true) }) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.agent_task_new))
                                }
                            }
                        }
                    }
                }
            }

            // 3. 最近活动消息预览卡片
            WorkspaceHeading(stringResource(R.string.agent_recent_activity))
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (error != null && !loading) {
                WorkspaceProblem(error, R.string.conversation_audit_retry_payload, retry)
            }
            val last = visible.lastOrNull()
            if (last != null) {
                val isUser = last.sender == "user"
                WorkspaceSectionCard(onClick = openMessages) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = if (isUser) Icons.Outlined.Person else Icons.Outlined.AutoAwesome,
                            tone = if (isUser) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE,
                            contentDescription = null,
                            containerSize = 32.dp,
                            iconSize = 17.dp,
                            shape = KiyoriUiShapes.small,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = messageAuthor(last),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (last.timestamp > 0) {
                                Text(
                                    text = workspaceTime(last.timestamp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = messageExcerpt(last.content, ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = colors.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.agent_loaded_messages, visible.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            } else if (!loading && error == null) {
                WorkspaceSectionCard {
                    WorkspaceMeta(stringResource(R.string.conversation_audit_conversation_empty))
                }
            }
        },
        related = {
            // 4. 项目与工作区联动枢纽卡片（AI 对话 ↔ 项目 ↔ 文件管理 / 工作区）
            if (chat != null) {
                WorkspaceHeading(stringResource(R.string.agent_linked_work))
                WorkspaceSectionCard {
                    // 项目归属行
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .then(
                                    if (openProject != null) Modifier.clickable { openProject(chat.projectId) }
                                    else Modifier,
                                )
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WorkspaceGlyph(
                            icon = Icons.Outlined.FolderOpen,
                            tone = if (chat.projectId != null) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.CYAN,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = chat.projectTitle ?: stringResource(R.string.agent_center_unbound),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text =
                                    if (chat.projectId != null) {
                                        stringResource(R.string.details_open_project_workspace_hint)
                                    } else {
                                        stringResource(R.string.details_bind_project_hint)
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (openProject != null) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))

                    // 本地工作区目录与跨模块联动操作
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WorkspaceGlyph(
                            icon = Icons.Outlined.Code,
                            tone = if (!chat.workspace.isNullOrBlank()) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.workspace),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text =
                                    chat.workspace?.let {
                                        listOfNotNull(chat.workspaceEnv, it).joinToString(" · ")
                                    } ?: stringResource(R.string.agent_no_workspace),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (canOpenLocalDir || onOpenWorkspace != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (canOpenLocalDir) {
                                FilledTonalButton(
                                    onClick = { openDirectory(checkNotNull(chat.workspace)) },
                                ) {
                                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.agent_material_directory))
                                }
                            }
                            if (onOpenWorkspace != null) {
                                OutlinedButton(onClick = onOpenWorkspace) {
                                    Icon(Icons.Outlined.Code, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(
                                            if (!chat.workspace.isNullOrBlank()) R.string.details_open_code_workspace
                                            else R.string.details_configure_workspace,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. 运行模型与角色信息
            if (model != null || !chat?.characterCardName.isNullOrBlank()) {
                WorkspaceHeading(stringResource(R.string.agent_last_model))
                WorkspaceSectionCard {
                    if (model != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WorkspaceGlyph(Icons.Outlined.AutoAwesome, tone = KiyoriSemanticTone.PURPLE)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (!chat?.characterCardName.isNullOrBlank()) {
                                    Text(
                                        text = chat.characterCardName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (!chat?.characterCardName.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WorkspaceGlyph(Icons.Outlined.Person, tone = KiyoriSemanticTone.BLUE)
                            Text(
                                text = chat.characterCardName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // 6. 审计完整性与快捷诊断卡片
            if (audit != null) {
                val warning = audit.completenessStatus !in setOf("COMPLETE", "IN_PROGRESS")
                val green = KiyoriSemanticTone.GREEN.resolveColors()
                WorkspaceHeading(stringResource(R.string.details_metric_audit_events))
                WorkspaceSectionCard(onClick = openAudit) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WorkspaceGlyph(
                            icon = if (warning) Icons.Outlined.WarningAmber else Icons.Outlined.VerifiedUser,
                            tone = if (warning) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.GREEN,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.agent_audit_info),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = completenessLabel(audit.completenessStatus),
                                color = if (warning) colors.error else green.icon,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (!loading && error == null && (onAnnotate != null || onExport != null)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (onAnnotate != null) {
                                TextButton(onClick = onAnnotate) {
                                    Icon(Icons.Outlined.NoteAdd, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.conversation_audit_annotation_content_description))
                                }
                            }
                            if (onExport != null) {
                                TextButton(onClick = onExport) {
                                    Icon(Icons.Outlined.FileDownload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.conversation_audit_export_content_description))
                                }
                            }
                        }
                    }
                }
            }

            if (chat != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.agent_started, workspaceTime(source.createdAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        },
    )
}
