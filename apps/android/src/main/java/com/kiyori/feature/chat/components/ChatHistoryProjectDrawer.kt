package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.ui.features.chat.webview.workspace.FileBrowser
import com.kiyori.data.agent.AgentProjectFolder
import com.kiyori.data.agent.ChatPlanBadgeRow
import com.kiyori.data.agent.ChatProjectLink
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.PROJECT_DESCRIPTION_LIMIT
import com.kiyori.data.agent.PROJECT_MAX_FOLDERS
import com.kiyori.data.agent.PROJECT_TITLE_LIMIT
import com.kiyori.data.agent.ProjectCardSummary
import com.kiyori.data.agent.ProjectChatMember
import com.kiyori.data.agent.normalizeProjectFolderPath
import com.kiyori.data.repository.ChatOrderMove
import com.kiyori.data.repository.ChatPositionSnapshot
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import me.saket.swipe.SwipeAction
import me.saket.swipe.SwipeableActionsBox
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal enum class HistoryDrawerMode {
    RECENT,
    PROJECTS,
    ARCHIVED;

    companion object {
        fun parse(raw: String?): HistoryDrawerMode = when (raw?.trim()?.uppercase()) {
            "PROJECTS" -> PROJECTS
            "ARCHIVED" -> ARCHIVED
            else -> RECENT
        }
    }
}

private val PROJECT_TONES = listOf(
    KiyoriSemanticTone.BLUE,
    KiyoriSemanticTone.PURPLE,
    KiyoriSemanticTone.CYAN,
    KiyoriSemanticTone.ORANGE,
    KiyoriSemanticTone.PINK,
    KiyoriSemanticTone.GREEN,
)

internal fun projectToneForId(projectId: String): KiyoriSemanticTone =
    PROJECT_TONES[abs(projectId.hashCode()) % PROJECT_TONES.size]

internal fun workspaceEnvironmentKind(workspaceEnv: String?): WorkspaceEnvKind {
    val env = workspaceEnv?.trim().orEmpty()
    return when {
        env.isEmpty() || env.equals("android", ignoreCase = true) -> WorkspaceEnvKind.ANDROID
        env.equals("linux", ignoreCase = true) -> WorkspaceEnvKind.LINUX
        else -> WorkspaceEnvKind.REMOTE
    }
}

internal enum class WorkspaceEnvKind {
    ANDROID,
    LINUX,
    REMOTE,
}

internal fun WorkspaceEnvKind.icon(): ImageVector = when (this) {
    WorkspaceEnvKind.ANDROID -> Icons.Outlined.PhoneAndroid
    WorkspaceEnvKind.LINUX -> Icons.Outlined.Terminal
    WorkspaceEnvKind.REMOTE -> Icons.Outlined.CloudQueue
}

@Composable
internal fun WorkspaceEnvKind.label(): String = when (this) {
    WorkspaceEnvKind.ANDROID -> stringResource(R.string.workspace_env_android)
    WorkspaceEnvKind.LINUX -> stringResource(R.string.workspace_env_linux)
    WorkspaceEnvKind.REMOTE -> stringResource(R.string.workspace_env_remote)
}

internal fun isLikelyLocalAndroidDirectory(path: String): Boolean {
    val file = File(path)
    return file.isAbsolute && file.exists() && file.isDirectory
}

/**
 * 顶部「最近 | 项目 | 归档」三段式极简切换胶囊（参考 ChatGPT × Codex × Linear）。
 */
@Composable
internal fun HistoryDrawerModeSwitcher(
    mode: HistoryDrawerMode,
    projectCount: Int,
    archivedCount: Int = 0,
    showProjects: Boolean = true,
    onModeChange: (HistoryDrawerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeSegment(
                selected = mode == HistoryDrawerMode.RECENT,
                icon = Icons.Outlined.History,
                label = stringResource(R.string.history_mode_recent),
                badgeText = null,
                onClick = { onModeChange(HistoryDrawerMode.RECENT) },
                modifier = Modifier.weight(1f),
            )
            if (showProjects) {
                ModeSegment(
                    selected = mode == HistoryDrawerMode.PROJECTS,
                    icon = Icons.Outlined.FolderOpen,
                    label = stringResource(R.string.history_mode_projects),
                    badgeText = projectCount.takeIf { it > 0 }?.toString(),
                    onClick = { onModeChange(HistoryDrawerMode.PROJECTS) },
                    modifier = Modifier.weight(1f),
                )
            }
            ModeSegment(
                selected = mode == HistoryDrawerMode.ARCHIVED,
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.history_mode_archived),
                badgeText = archivedCount.takeIf { it > 0 }?.toString(),
                onClick = { onModeChange(HistoryDrawerMode.ARCHIVED) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModeSegment(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    badgeText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(KiyoriUiShapes.extraSmall)
            .semantics { this.selected = selected }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.extraSmall,
        color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badgeText != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

internal val LocalChatEngineByChatId = androidx.compose.runtime.staticCompositionLocalOf<Map<String, String>> { emptyMap() }
internal val LocalExternalRunningChatIds = androidx.compose.runtime.staticCompositionLocalOf<Set<String>> { emptySet() }

internal fun runtimeBadgeTone(accent: com.kiyori.capability.engines.RuntimeBadgeAccent): KiyoriSemanticTone = when (accent) {
    com.kiyori.capability.engines.RuntimeBadgeAccent.BLUE -> KiyoriSemanticTone.BLUE
    com.kiyori.capability.engines.RuntimeBadgeAccent.GREEN -> KiyoriSemanticTone.GREEN
    com.kiyori.capability.engines.RuntimeBadgeAccent.PURPLE -> KiyoriSemanticTone.PURPLE
    com.kiyori.capability.engines.RuntimeBadgeAccent.CYAN -> KiyoriSemanticTone.CYAN
    com.kiyori.capability.engines.RuntimeBadgeAccent.NEUTRAL -> KiyoriSemanticTone.BLUE
}

/**
 * 统一的运行时胶囊标签，用于对话左抽屉所有条目第二行，视觉高度与任务/项目胶囊对齐。
 */
@Composable
internal fun HistoryRuntimeBadge(
    profile: com.kiyori.capability.engines.RuntimeProfile,
    modifier: Modifier = Modifier,
) {
    val palette = runtimeBadgeTone(profile.badgeAccent).resolveColors()
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.extraSmall,
        color = palette.container.copy(alpha = 0.85f),
    ) {
        Text(
            text = profile.shortBadgeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = palette.icon,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

/**
 * 左侧抽屉三分类（最近 / 项目 / 归档）完全统一的对话条目组件：
 * - 统一视觉：52dp 舒适高度、选中态主色左侧指示竖条 + secondaryContainer 高亮、统一元信息行（时间 / 环境 / 项目 / 任务进度）；
 * - 统一手势：左侧拖拽柄上下拖动排序、从左向右滑编辑标题、从右向左滑删除（未锁定）、长按或点击更多打开增强底部抽屉。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UnifiedHistoryChatRow(
    chatId: String = "",
    title: String,
    subtitle: String,
    isSelected: Boolean,
    isDragging: Boolean,
    isStreaming: Boolean,
    pinned: Boolean,
    locked: Boolean,
    hasParentBranch: Boolean = false,
    workspace: String? = null,
    workspaceEnv: String? = null,
    linkedProject: ChatProjectLink? = null,
    planBadge: ChatPlanBadgeRow? = null,
    enabled: Boolean = true,
    dragEnabled: Boolean = true,
    rowDescription: String,
    dragHandleModifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEditSwipe: () -> Unit,
    onDeleteSwipe: () -> Unit,
    onMoreClick: () -> Unit,
    extraTrailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val containerColor = when {
        isDragging -> MaterialTheme.colorScheme.surfaceContainerHighest
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val editAction = SwipeAction(
        onSwipe = onEditSwipe,
        icon = {
            Icon(
                modifier = Modifier.padding(horizontal = 16.dp),
                imageVector = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.edit_title),
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        },
        background = MaterialTheme.colorScheme.primary,
    )
    val deleteAction = SwipeAction(
        onSwipe = onDeleteSwipe,
        icon = {
            Icon(
                modifier = Modifier.padding(horizontal = 16.dp),
                imageVector = Icons.Outlined.Delete,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.onError,
            )
        },
        background = MaterialTheme.colorScheme.error,
    )

    SwipeableActionsBox(
        startActions = if (!enabled || isDragging) emptyList() else listOf(editAction),
        endActions = if (locked || !enabled || isDragging) emptyList() else listOf(deleteAction),
        swipeThreshold = 84.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = containerColor,
            shape = KiyoriUiShapes.control,
            shadowElevation = if (isDragging) 6.dp else 0.dp,
            border = if (isSelected) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f))
            } else {
                null
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 选中态左侧精致竖向指示条
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .padding(start = 3.dp)
                            .width(3.dp)
                            .height(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                val dragDescription = stringResource(R.string.drag_item, title)
                IconButton(
                    modifier = Modifier
                        .width(38.dp)
                        .height(48.dp)
                        .then(dragHandleModifier)
                        .semantics { contentDescription = dragDescription },
                    onClick = onMoreClick,
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DragHandle,
                        contentDescription = null,
                        tint = metaColor.copy(alpha = if (dragEnabled) 0.62f else 0.25f),
                        modifier = Modifier.size(16.dp),
                    )
                }

                val dragToRefController = LocalConversationDragController.current
                val rowInteractionModifier = if (dragToRefController != null && chatId.isNotBlank()) {
                    Modifier
                        .clickable(enabled = enabled, onClick = onClick)
                        .conversationDragToReference(
                            chatId = chatId,
                            title = title,
                            enabled = enabled && !isDragging,
                            onLongClickFallback = onLongClick,
                        )
                } else {
                    Modifier.combinedClickable(
                        enabled = enabled,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }

                val runtimeProfile = com.kiyori.capability.engines.RuntimeProfiles.forEngineId(
                    chatId.takeIf { it.isNotBlank() }?.let { LocalChatEngineByChatId.current[it] },
                )
                val isExternalRunning = chatId.isNotBlank() && chatId in LocalExternalRunningChatIds.current
                val effectiveRowDescription = remember(rowDescription, runtimeProfile.displayName) {
                    "$rowDescription，运行时：${runtimeProfile.displayName}"
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            contentDescription = effectiveRowDescription
                            selected = isSelected
                            role = Role.Button
                        }
                        .then(rowInteractionModifier)
                        .heightIn(min = 48.dp)
                        .padding(start = 2.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isStreaming || isExternalRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clearAndSetSemantics {},
                                strokeWidth = 1.6.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (pinned) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .size(12.dp)
                                    .clearAndSetSemantics {},
                            )
                        }
                        if (locked) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = metaColor,
                                modifier = Modifier
                                    .size(12.dp)
                                    .clearAndSetSemantics {},
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.clearAndSetSemantics {},
                    ) {
                        HistoryRuntimeBadge(profile = runtimeProfile)
                        if (hasParentBranch) {
                            Icon(
                                imageVector = Icons.Default.AccountTree,
                                contentDescription = null,
                                tint = metaColor,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = metaColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (!workspace.isNullOrBlank()) {
                            val envKind = workspaceEnvironmentKind(workspaceEnv)
                            Icon(
                                imageVector = envKind.icon(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.82f),
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        if (linkedProject != null) {
                            val pTone = projectToneForId(linkedProject.projectId).resolveColors()
                            Surface(
                                shape = KiyoriUiShapes.extraSmall,
                                color = pTone.container,
                            ) {
                                Text(
                                    text = linkedProject.projectTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pTone.icon,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 84.dp)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        if (planBadge != null && (planBadge.totalTasks > 0 || planBadge.hasGoal)) {
                            val bTone = when {
                                planBadge.blockedCount > 0 -> KiyoriSemanticTone.RED
                                planBadge.totalTasks > 0 && planBadge.doneTasks >= planBadge.totalTasks -> KiyoriSemanticTone.GREEN
                                planBadge.inProgressCount > 0 -> KiyoriSemanticTone.BLUE
                                else -> KiyoriSemanticTone.PURPLE
                            }.resolveColors()
                            Surface(
                                shape = KiyoriUiShapes.extraSmall,
                                color = bTone.container,
                            ) {
                                Text(
                                    text = if (planBadge.totalTasks > 0) {
                                        "${planBadge.doneTasks}/${planBadge.totalTasks}"
                                    } else {
                                        stringResource(R.string.plan_goal_badge)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = bTone.icon,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                if (extraTrailingAction != null) {
                    extraTrailingAction()
                }

                IconButton(
                    onClick = onMoreClick,
                    enabled = enabled,
                    modifier = Modifier
                        .width(38.dp)
                        .height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.chat_history_more_actions, title),
                        tint = metaColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private sealed interface ProjectDrawerFlatItem {
    val key: String

    data class Header(
        val card: ProjectCardSummary,
        val folders: List<AgentProjectFolder>,
        val expanded: Boolean,
        val chatCount: Int,
        val containsCurrent: Boolean,
        val pinned: Boolean = false,
    ) : ProjectDrawerFlatItem {
        override val key: String = "proj_hdr:${card.projectId}"
    }

    data class EmptyChatsCta(
        val projectId: String,
    ) : ProjectDrawerFlatItem {
        override val key: String = "proj_empty:$projectId"
    }

    data class ChatRow(
        val projectId: String,
        val member: ProjectChatMember,
    ) : ProjectDrawerFlatItem {
        override val key: String = "proj_chat:${projectId}:${member.id}"
    }
}

/** 按置顶状态与持久化顺序对项目列表排序，未收录的新项目按原有顺序跟在同桶末尾。 */
internal fun sortProjectsByPinAndOrder(
    cards: List<ProjectCardSummary>,
    savedOrder: List<String>,
    pinnedIds: Set<String>,
): List<ProjectCardSummary> {
    if (cards.size <= 1) return cards
    val orderIndex = savedOrder.withIndex().associate { (idx, id) -> id to idx }
    val fallbackIndex = cards.withIndex().associate { (idx, card) -> card.projectId to idx }
    return cards.sortedWith(
        compareByDescending<ProjectCardSummary> { it.projectId in pinnedIds }
            .thenBy { orderIndex[it.projectId] ?: Int.MAX_VALUE }
            .thenBy { fallbackIndex[it.projectId] ?: Int.MAX_VALUE }
    )
}

/** 计算在同置顶桶内移动某个项目后的完整持久化顺序。 */
internal fun computeProjectMenuOrder(
    orderedCards: List<ProjectCardSummary>,
    savedOrder: List<String>,
    pinnedIds: Set<String>,
    targetProjectId: String,
    direction: HistoryMenuMove,
): List<String>? {
    val targetPinned = targetProjectId in pinnedIds
    val bucket = orderedCards.filter { (it.projectId in pinnedIds) == targetPinned }.map { it.projectId }
    val idx = bucket.indexOf(targetProjectId)
    if (idx < 0 || bucket.size <= 1) return null
    val targetIdx = when (direction) {
        HistoryMenuMove.UP -> (idx - 1).takeIf { it >= 0 } ?: return null
        HistoryMenuMove.DOWN -> (idx + 1).takeIf { it <= bucket.lastIndex } ?: return null
        HistoryMenuMove.BOTTOM -> bucket.lastIndex.takeIf { it > idx } ?: return null
    }
    val nextBucket = bucket.toMutableList().apply { add(targetIdx, removeAt(idx)) }
    val otherBucket = orderedCards.filter { (it.projectId in pinnedIds) != targetPinned }.map { it.projectId }
    val nextVisible = if (targetPinned) nextBucket + otherBucket else otherBucket + nextBucket
    return mergeVisibleOrderWithSaved(nextVisible, savedOrder)
}

/**
 * 左侧抽屉「项目」视图：
 * 零二级全屏跳转；直接在抽屉内新建/编辑/删除项目（每个项目绑定 1..N 个文件夹绝对路径），
 * 支持项目长按拖拽排序（起拖自动临时折叠、松手恢复展开）与置顶，
 * 展开后的项目成员对话展平进同一 LazyColumn，与「最近」「归档」共享 UnifiedHistoryChatRow，
 * 支持同项目内上下拖动排序、右滑编辑标题、左滑删除与完整底部操作抽屉。
 */
@Composable
internal fun ChatHistoryProjectsPane(
    repository: ConversationWorkspaceRepository,
    historiesById: Map<String, ChatHistory> = emptyMap(),
    currentChatId: String?,
    currentChatWorkspace: String?,
    currentChatBoundToProject: Boolean,
    activeStreamingChatIds: Set<String>,
    planBadgesByChatId: Map<String, ChatPlanBadgeRow>,
    nowMillis: Long,
    searchQuery: String,
    moveSaving: Boolean = false,
    projectOrder: List<String> = emptyList(),
    pinnedProjectIds: Set<String> = emptySet(),
    onSaveProjectOrder: (suspend (List<String>) -> Unit)? = null,
    onTogglePinProject: (suspend (String) -> Boolean)? = null,
    onSelectChat: suspend (String) -> Boolean,
    onCreateProjectChat: suspend (projectId: String) -> String,
    onDeleteChat: suspend (chatId: String) -> Boolean,
    onEditChat: (ChatHistory) -> Unit = {},
    onPromptDeleteChat: (ChatHistory) -> Unit = {},
    onReorderChat: (suspend (ChatOrderMove) -> Boolean)? = null,
    onDeleteProject: suspend (projectId: String, deleteChats: Boolean) -> Boolean,
    onCloseDrawer: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenChatActionSheet: ((member: ProjectChatMember, siblings: List<ProjectChatMember>) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val openDirectory = LocalOpenProjectDirectory.current

    var expandedProjectIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var editingProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }
    var actionTargetProjectId by remember { mutableStateOf<String?>(null) }
    var pickingFoldersProjectId by remember { mutableStateOf<String?>(null) }
    var deleteTargetProject by remember { mutableStateOf<ProjectCardSummary?>(null) }
    var deleteTargetChat by remember { mutableStateOf<ProjectChatMember?>(null) }
    var chatMenuTarget by remember { mutableStateOf<ProjectChatMember?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val rawProjectCards by remember(repository, searchQuery) {
        repository.projects.observeProjectSummaries(searchQuery)
            .catch { error ->
                KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe projects", error)
                errorMessage = resources.getString(R.string.history_projects_load_failed)
            }
    }.collectAsState(initial = emptyList())

    val projectCards = remember(rawProjectCards, projectOrder, pinnedProjectIds) {
        sortProjectsByPinAndOrder(rawProjectCards, projectOrder, pinnedProjectIds)
    }

    val foldersByProject by remember(repository) {
        repository.projects.observeAllFolders()
            .catch { KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe project folders", it) }
    }.collectAsState(initial = emptyMap())

    val chatsByProject by remember(repository) {
        repository.projects.observeAllProjectChats()
            .catch { KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to observe project chats", it) }
    }.collectAsState(initial = emptyMap())

    // 默认自动展开当前对话所属的项目，或仅有 1 个项目时自动展开
    LaunchedEffect(projectCards, chatsByProject, currentChatId) {
        if (expandedProjectIds.isEmpty() && projectCards.isNotEmpty()) {
            val currentOwner = currentChatId?.let { cid ->
                chatsByProject.entries.firstOrNull { entry -> entry.value.any { it.id == cid } }?.key
            }
            expandedProjectIds = listOfNotNull(currentOwner ?: projectCards.singleOrNull()?.projectId)
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        errorMessage = null
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                KiyoriLogger.e("ChatHistoryProjectsPane", "Project drawer action failed", error)
                errorMessage = error.message?.takeIf { it.isNotBlank() }
                    ?: resources.getString(R.string.history_project_action_failed)
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部单一主操作：新建项目（保持克制，不堆叠按钮）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { showCreateSheet = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.project_create_action),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (errorMessage != null) {
            HistoryInlineBanner(
                message = errorMessage!!,
                onDismiss = { errorMessage = null },
            )
        }

        if (projectCards.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title = stringResource(
                        if (searchQuery.isNotBlank()) R.string.history_projects_empty_search
                        else R.string.history_projects_empty_title
                    ),
                    description = stringResource(
                        if (searchQuery.isNotBlank()) R.string.history_projects_empty_search_desc
                        else R.string.project_empty_hint
                    ),
                    icon = Icons.Outlined.FolderOpen,
                    action = if (searchQuery.isBlank()) {
                        {
                            FilledTonalButton(
                                onClick = { showCreateSheet = true },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.project_create_action))
                            }
                        }
                    } else null,
                )
            }
        } else {
            val hapticFeedback = LocalHapticFeedback.current
            var dragOriginMember by remember { mutableStateOf<ProjectDrawerFlatItem.ChatRow?>(null) }
            var draggingFlat by remember { mutableStateOf<List<ProjectDrawerFlatItem>?>(null) }
            var dragActive by remember { mutableStateOf(false) }

            // 项目文件夹拖拽排序状态：起拖自动临时折叠全部项目以提供开阔视野，落手提交顺序并恢复原展开态。
            var draggingProjectId by remember { mutableStateOf<String?>(null) }
            var draggingProjectOrder by remember { mutableStateOf<List<String>?>(null) }
            var expandedBeforeProjectDrag by remember { mutableStateOf<List<String>?>(null) }

            val projectDragEnabled = !busy && !moveSaving && searchQuery.isBlank() &&
                onSaveProjectOrder != null && projectCards.size > 1

            val effectiveProjectCards = remember(projectCards, draggingProjectOrder) {
                val draftOrder = draggingProjectOrder ?: return@remember projectCards
                val byId = projectCards.associateBy { it.projectId }
                val ordered = draftOrder.mapNotNull(byId::get)
                val remaining = projectCards.filterNot { it.projectId in draftOrder.toSet() }
                ordered + remaining
            }

            val flatEntries = remember(
                effectiveProjectCards,
                foldersByProject,
                chatsByProject,
                expandedProjectIds,
                currentChatId,
                pinnedProjectIds,
                draggingProjectId,
            ) {
                val collapseForProjectDrag = draggingProjectId != null
                buildList {
                    effectiveProjectCards.forEach { card ->
                        val expanded = !collapseForProjectDrag && (card.projectId in expandedProjectIds)
                        val folders = foldersByProject[card.projectId].orEmpty()
                        val members = chatsByProject[card.projectId].orEmpty()
                        val containsCurrent = currentChatId != null && members.any { it.id == currentChatId }
                        add(
                            ProjectDrawerFlatItem.Header(
                                card = card,
                                folders = folders,
                                expanded = expanded,
                                chatCount = members.size,
                                containsCurrent = containsCurrent,
                                pinned = card.projectId in pinnedProjectIds,
                            )
                        )
                        if (expanded) {
                            if (members.isEmpty()) {
                                add(ProjectDrawerFlatItem.EmptyChatsCta(card.projectId))
                            } else {
                                members.forEach { member ->
                                    add(ProjectDrawerFlatItem.ChatRow(card.projectId, member))
                                }
                            }
                        }
                    }
                }
            }

            val displayedFlat = draggingFlat ?: flatEntries

            LaunchedEffect(flatEntries, moveSaving, dragActive) {
                if (draggingFlat == null || moveSaving || dragActive) return@LaunchedEffect
                if (flatEntries.map { it.key } == draggingFlat?.map { it.key }) {
                    draggingFlat = null
                    return@LaunchedEffect
                }
                delay(1400)
                draggingFlat = null
            }

            LaunchedEffect(projectCards, draggingProjectId) {
                if (draggingProjectOrder == null || draggingProjectId != null) return@LaunchedEffect
                if (projectCards.map { it.projectId } == draggingProjectOrder) {
                    draggingProjectOrder = null
                    return@LaunchedEffect
                }
                delay(1400)
                draggingProjectOrder = null
            }

            fun commitProjectChatDrag() {
                val originRow = dragOriginMember
                val draft = draggingFlat
                dragOriginMember = null
                if (originRow == null || draft == null || onReorderChat == null) {
                    draggingFlat = null
                    return
                }
                val originHistory = historiesById[originRow.member.id]
                if (originHistory == null) {
                    draggingFlat = null
                    return
                }
                val sameProjectBucket = draft
                    .filterIsInstance<ProjectDrawerFlatItem.ChatRow>()
                    .filter { it.projectId == originRow.projectId && it.member.pinned == originRow.member.pinned }
                val newIdx = sameProjectBucket.indexOfFirst { it.member.id == originRow.member.id }
                val oldBucket = flatEntries
                    .filterIsInstance<ProjectDrawerFlatItem.ChatRow>()
                    .filter { it.projectId == originRow.projectId && it.member.pinned == originRow.member.pinned }
                val oldIdx = oldBucket.indexOfFirst { it.member.id == originRow.member.id }
                if (newIdx < 0 || newIdx == oldIdx || sameProjectBucket.size <= 1) {
                    draggingFlat = null
                    return
                }
                val (anchorMember, beforeAnchor) = if (newIdx == 0) {
                    sameProjectBucket[1].member to true
                } else {
                    sameProjectBucket[newIdx - 1].member to false
                }
                val anchorHistory = historiesById[anchorMember.id]
                if (anchorHistory == null) {
                    draggingFlat = null
                    return
                }
                val move = ChatOrderMove(
                    original = ChatPositionSnapshot.from(originHistory),
                    anchor = ChatPositionSnapshot.from(anchorHistory),
                    beforeAnchor = beforeAnchor,
                    targetGroup = originHistory.group,
                    targetCardName = originHistory.characterCardName,
                    targetCharacterGroupId = originHistory.characterGroupId,
                )
                scope.launch {
                    val saved = onReorderChat(move)
                    if (!saved) draggingFlat = null
                }
            }

            fun commitProjectHeaderDrag() {
                val draftIds = draggingProjectOrder
                val previousExpanded = expandedBeforeProjectDrag
                draggingProjectId = null
                expandedBeforeProjectDrag = null
                if (previousExpanded != null) {
                    expandedProjectIds = previousExpanded
                }
                if (draftIds == null || onSaveProjectOrder == null) {
                    draggingProjectOrder = null
                    return
                }
                val oldIds = projectCards.map { it.projectId }
                if (draftIds == oldIds) {
                    draggingProjectOrder = null
                    return
                }
                val mergedOrder = mergeVisibleOrderWithSaved(draftIds, projectOrder)
                scope.launch {
                    try {
                        onSaveProjectOrder(mergedOrder)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        KiyoriLogger.e("ChatHistoryProjectsPane", "Failed to save project order", error)
                        draggingProjectOrder = null
                        onNotify(resources.getString(R.string.history_project_action_failed))
                    }
                }
            }

            val listState = rememberLazyListState()
            val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
                if (draggingProjectId != null) {
                    val currentIds = draggingProjectOrder ?: projectCards.map { it.projectId }
                    if (from.index !in currentIds.indices || to.index !in currentIds.indices) {
                        return@rememberReorderableLazyListState
                    }
                    val fromId = currentIds[from.index]
                    val toId = currentIds[to.index]
                    // 置顶项目与普通项目各自在所属分区内重排，避免松手跳回。
                    if ((fromId in pinnedProjectIds) != (toId in pinnedProjectIds)) {
                        return@rememberReorderableLazyListState
                    }
                    val proposed = currentIds.toMutableList().apply { add(to.index, removeAt(from.index)) }
                    draggingProjectOrder = proposed
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    return@rememberReorderableLazyListState
                }
                val source = draggingFlat ?: flatEntries
                if (from.index !in source.indices || to.index !in source.indices) return@rememberReorderableLazyListState
                val fromItem = source[from.index] as? ProjectDrawerFlatItem.ChatRow ?: return@rememberReorderableLazyListState
                val toItem = source[to.index] as? ProjectDrawerFlatItem.ChatRow ?: return@rememberReorderableLazyListState
                // 仅允许同一项目、同一置顶分区内互相拖拽重排
                if (fromItem.projectId != toItem.projectId || fromItem.member.pinned != toItem.member.pinned) {
                    return@rememberReorderableLazyListState
                }
                val proposed = source.toMutableList().apply { add(to.index, removeAt(from.index)) }
                draggingFlat = proposed
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(displayedFlat, key = { it.key }) { entry ->
                        when (entry) {
                            is ProjectDrawerFlatItem.Header -> {
                                val card = entry.card
                                ReorderableItem(
                                    reorderableState,
                                    key = entry.key,
                                    animateItemModifier = Modifier.animateItem(
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                    ),
                                ) { isProjectDragging ->
                                    DrawerProjectHeaderCard(
                                        card = card,
                                        folders = entry.folders,
                                        chatCount = entry.chatCount,
                                        expanded = entry.expanded,
                                        containsCurrent = entry.containsCurrent,
                                        pinned = entry.pinned,
                                        isDragging = isProjectDragging,
                                        busy = busy,
                                        headerDragModifier = Modifier.longPressDraggableHandle(
                                            enabled = projectDragEnabled,
                                            onDragStarted = {
                                                expandedBeforeProjectDrag = expandedProjectIds
                                                draggingProjectId = card.projectId
                                                draggingProjectOrder = projectCards.map { it.projectId }
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                commitProjectHeaderDrag()
                                            },
                                        ),
                                        onToggleExpand = {
                                            if (draggingProjectId != null) return@DrawerProjectHeaderCard
                                            expandedProjectIds = if (entry.expanded) {
                                                expandedProjectIds - card.projectId
                                            } else {
                                                expandedProjectIds + card.projectId
                                            }
                                        },
                                        onCreateChat = {
                                            runAction {
                                                val createdId = onCreateProjectChat(card.projectId)
                                                if (card.projectId !in expandedProjectIds) {
                                                    expandedProjectIds = expandedProjectIds + card.projectId
                                                }
                                                if (onSelectChat(createdId)) {
                                                    onCloseDrawer()
                                                }
                                            }
                                        },
                                        onMoreActions = { actionTargetProjectId = card.projectId },
                                        onOpenFolder = { path ->
                                            if (openDirectory != null && isLikelyLocalAndroidDirectory(path)) {
                                                onCloseDrawer()
                                                openDirectory(path)
                                            } else {
                                                clipboard.setText(AnnotatedString(path))
                                                onNotify(resources.getString(R.string.project_path_copied, path))
                                            }
                                        },
                                    )
                                }
                            }
                            is ProjectDrawerFlatItem.EmptyChatsCta -> {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, bottom = 4.dp)
                                        .clip(KiyoriUiShapes.control)
                                        .clickable(enabled = !busy) {
                                            runAction {
                                                val createdId = onCreateProjectChat(entry.projectId)
                                                if (onSelectChat(createdId)) onCloseDrawer()
                                            }
                                        },
                                    shape = KiyoriUiShapes.control,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.project_empty_chats_cta),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                            is ProjectDrawerFlatItem.ChatRow -> {
                                val member = entry.member
                                val members = chatsByProject[entry.projectId].orEmpty()
                                val history = historiesById[member.id]
                                val isSelected = member.id == currentChatId
                                val isStreaming = member.id in activeStreamingChatIds
                                val relativeTime = remember(member.updatedAt, nowMillis) {
                                    if (member.updatedAt <= 0L) ""
                                    else formatDrawerRelativeTime(member.updatedAt, nowMillis)
                                }
                                val dragEnabled = !busy && !moveSaving && searchQuery.isBlank() && onReorderChat != null
                                val rowDesc = listOfNotNull(
                                    member.title,
                                    relativeTime.takeIf { it.isNotEmpty() },
                                    if (isSelected) stringResource(R.string.chat_history_current_chat) else null,
                                    if (member.pinned) stringResource(R.string.chat_history_pinned_state) else null,
                                    if (member.locked) stringResource(R.string.chat_history_locked_state) else null,
                                    if (isStreaming) stringResource(R.string.chat_history_streaming_state) else null,
                                ).joinToString(", ")

                                ReorderableItem(
                                    reorderableState,
                                    key = entry.key,
                                    animateItemModifier = Modifier.animateItem(
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                    ),
                                ) { isDragging ->
                                    UnifiedHistoryChatRow(
                                        chatId = member.id,
                                        title = member.title,
                                        subtitle = relativeTime,
                                        isSelected = isSelected,
                                        isDragging = isDragging,
                                        isStreaming = isStreaming,
                                        pinned = member.pinned,
                                        locked = member.locked,
                                        workspace = member.workspace,
                                        workspaceEnv = member.workspaceEnv,
                                        planBadge = planBadgesByChatId[member.id],
                                        enabled = !busy && !moveSaving,
                                        dragEnabled = dragEnabled,
                                        rowDescription = rowDesc,
                                        dragHandleModifier = Modifier.draggableHandle(
                                            enabled = dragEnabled,
                                            onDragStarted = {
                                                dragActive = true
                                                dragOriginMember = entry
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                dragActive = false
                                                commitProjectChatDrag()
                                            },
                                        ),
                                        onClick = {
                                            runAction {
                                                if (onSelectChat(member.id)) onCloseDrawer()
                                            }
                                        },
                                        onLongClick = {
                                            if (onOpenChatActionSheet != null) {
                                                onOpenChatActionSheet(member, members)
                                            } else {
                                                chatMenuTarget = member
                                            }
                                        },
                                        onEditSwipe = {
                                            if (history != null) onEditChat(history)
                                            else if (onOpenChatActionSheet != null) onOpenChatActionSheet(member, members)
                                        },
                                        onDeleteSwipe = {
                                            if (history != null) onPromptDeleteChat(history)
                                            else deleteTargetChat = member
                                        },
                                        onMoreClick = {
                                            if (onOpenChatActionSheet != null) {
                                                onOpenChatActionSheet(member, members)
                                            } else {
                                                chatMenuTarget = member
                                            }
                                        },
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                KiyoriLazyListScrollHandle(
                    listState = listState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }
    }

    // 新建项目底部抽屉
    if (showCreateSheet) {
        ProjectEditorSheet(
            mode = ProjectEditorMode.Create(
                linkCurrentChatId = currentChatId?.takeIf { !currentChatBoundToProject },
                suggestedPath = currentChatWorkspace,
            ),
            busy = busy,
            onDismiss = { if (!busy) showCreateSheet = false },
            onSubmit = { title, paths, description, linkCurrent ->
                runAction {
                    val created = repository.projects.createProject(
                        title = title,
                        folderPaths = paths,
                        description = description,
                        linkChatId = if (linkCurrent) currentChatId else null,
                    )
                    showCreateSheet = false
                    expandedProjectIds = (expandedProjectIds + created.projectId).distinct()
                    onNotify(resources.getString(R.string.history_project_created, created.title))
                }
            },
        )
    }

    // 编辑项目底部抽屉
    val editingId = editingProjectId
    if (editingId != null) {
        val editingCard = projectCards.firstOrNull { it.projectId == editingId }
        val editingFolders = foldersByProject[editingId].orEmpty().map { it.path }
        if (editingCard != null) {
            ProjectEditorSheet(
                mode = ProjectEditorMode.Edit(
                    projectId = editingCard.projectId,
                    initialTitle = editingCard.title,
                    initialPaths = editingFolders,
                    initialDescription = editingCard.description,
                ),
                busy = busy,
                onDismiss = { if (!busy) editingProjectId = null },
                onSubmit = { title, paths, description, _ ->
                    runAction {
                        val updated = repository.projects.updateProject(
                            projectId = editingCard.projectId,
                            title = title,
                            folderPaths = paths,
                            description = description,
                        )
                        editingProjectId = null
                        onNotify(resources.getString(R.string.project_updated, updated.title))
                    }
                },
            )
        } else {
            LaunchedEffect(editingId) { editingProjectId = null }
        }
    }

    // 项目完整操作底部抽屉（对齐对话底抽屉：完整标题 + 排序条 + 新建对话/置顶/编辑/打开目录/展开收起/删除）
    actionTargetProjectId?.let { targetId ->
        val target = projectCards.firstOrNull { it.projectId == targetId }
        if (target == null) {
            LaunchedEffect(targetId) { actionTargetProjectId = null }
        } else {
            val targetFolders = foldersByProject[target.projectId].orEmpty()
            val isPinned = target.projectId in pinnedProjectIds
            val isExpanded = target.projectId in expandedProjectIds
            val moveUpOrder = if (onSaveProjectOrder != null) {
                computeProjectMenuOrder(projectCards, projectOrder, pinnedProjectIds, target.projectId, HistoryMenuMove.UP)
            } else null
            val moveDownOrder = if (onSaveProjectOrder != null) {
                computeProjectMenuOrder(projectCards, projectOrder, pinnedProjectIds, target.projectId, HistoryMenuMove.DOWN)
            } else null
            val moveBottomOrder = if (onSaveProjectOrder != null) {
                computeProjectMenuOrder(projectCards, projectOrder, pinnedProjectIds, target.projectId, HistoryMenuMove.BOTTOM)
            } else null

            KiyoriModalBottomDrawer(
                onDismissRequest = { actionTargetProjectId = null },
            ) { dismissDrawer ->
                KiyoriDrawerScaffold(
                    title = stringResource(R.string.project_more_actions, target.title).substringBefore("：").ifBlank { "管理项目" },
                    onClose = dismissDrawer,
                    scrollableContent = false,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 10.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = target.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.project_card_meta, targetFolders.size.coerceAtLeast(target.folderCount), target.chatCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (target.description.isNotBlank()) {
                                Text(
                                    text = target.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (onSaveProjectOrder != null && projectCards.size > 1) {
                            CompactHistorySortStrip(
                                enabled = !busy,
                                canMoveUp = moveUpOrder != null,
                                canMoveDown = moveDownOrder != null,
                                canMoveBottom = moveBottomOrder != null,
                                onMoveUp = {
                                    if (moveUpOrder != null) runAction { onSaveProjectOrder(moveUpOrder) }
                                },
                                onMoveDown = {
                                    if (moveDownOrder != null) runAction { onSaveProjectOrder(moveDownOrder) }
                                },
                                onMoveBottom = {
                                    if (moveBottomOrder != null) runAction { onSaveProjectOrder(moveBottomOrder) }
                                },
                            )
                        }

                        DrawerMenuActionRow(
                            icon = Icons.Outlined.Add,
                            label = "在此项目新建对话",
                            tone = KiyoriSemanticTone.BLUE,
                            enabled = !busy,
                            onClick = {
                                actionTargetProjectId = null
                                runAction {
                                    val createdId = onCreateProjectChat(target.projectId)
                                    if (target.projectId !in expandedProjectIds) {
                                        expandedProjectIds = expandedProjectIds + target.projectId
                                    }
                                    if (onSelectChat(createdId)) onCloseDrawer()
                                }
                            },
                        )

                        if (onTogglePinProject != null) {
                            DrawerMenuActionRow(
                                icon = if (isPinned) Icons.Outlined.PushPin else Icons.Default.PushPin,
                                label = if (isPinned) "取消置顶项目" else "置顶项目",
                                tone = KiyoriSemanticTone.PURPLE,
                                enabled = !busy,
                                onClick = {
                                    runAction {
                                        val nowPinned = onTogglePinProject(target.projectId)
                                        onNotify(if (nowPinned) "已置顶项目" else "已取消置顶")
                                    }
                                },
                            )
                        }

                        DrawerMenuActionRow(
                            icon = Icons.Outlined.Edit,
                            label = stringResource(R.string.project_edit_action),
                            tone = projectToneForId(target.projectId),
                            enabled = !busy,
                            onClick = {
                                actionTargetProjectId = null
                                editingProjectId = target.projectId
                            },
                        )

                        if (targetFolders.isNotEmpty()) {
                            val singleFolder = targetFolders.singleOrNull()
                            val singleIsLocal = singleFolder != null && openDirectory != null && isLikelyLocalAndroidDirectory(singleFolder.path)
                            DrawerMenuActionRow(
                                icon = if (targetFolders.size > 1 || singleIsLocal) Icons.Outlined.FolderOpen else Icons.Outlined.ContentCopy,
                                label = when {
                                    targetFolders.size > 1 -> "打开项目目录（${targetFolders.size} 个）"
                                    singleIsLocal -> "在文件管理器中打开目录"
                                    else -> "复制项目目录路径"
                                },
                                supportingText = singleFolder?.path,
                                tone = KiyoriSemanticTone.CYAN,
                                enabled = !busy,
                                onClick = {
                                    actionTargetProjectId = null
                                    if (targetFolders.size > 1) {
                                        pickingFoldersProjectId = target.projectId
                                    } else if (singleFolder != null) {
                                        if (singleIsLocal) {
                                            onCloseDrawer()
                                            openDirectory?.invoke(singleFolder.path)
                                        } else {
                                            clipboard.setText(AnnotatedString(singleFolder.path))
                                            onNotify(resources.getString(R.string.project_path_copied, singleFolder.path))
                                        }
                                    }
                                },
                            )
                        }

                        DrawerMenuActionRow(
                            icon = if (isExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                            label = if (isExpanded) "收起项目对话" else "展开项目对话",
                            tone = KiyoriSemanticTone.GREEN,
                            enabled = !busy,
                            onClick = {
                                expandedProjectIds = if (isExpanded) {
                                    expandedProjectIds - target.projectId
                                } else {
                                    expandedProjectIds + target.projectId
                                }
                                actionTargetProjectId = null
                            },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        )

                        DrawerMenuActionRow(
                            icon = Icons.Outlined.Delete,
                            label = stringResource(R.string.project_delete_action),
                            destructive = true,
                            enabled = !busy,
                            onClick = {
                                actionTargetProjectId = null
                                deleteTargetProject = target
                            },
                        )
                    }
                }
            }
        }
    }

    // 多目录项目目录选择底抽屉
    pickingFoldersProjectId?.let { projectId ->
        val project = projectCards.firstOrNull { it.projectId == projectId }
        val folders = foldersByProject[projectId].orEmpty()
        if (project == null || folders.isEmpty()) {
            LaunchedEffect(projectId) { pickingFoldersProjectId = null }
        } else {
            KiyoriModalBottomDrawer(
                onDismissRequest = { pickingFoldersProjectId = null },
            ) { dismissDrawer ->
                KiyoriDrawerScaffold(
                    title = project.title,
                    onClose = dismissDrawer,
                    compact = true,
                    showScrollHandle = folders.size > 4,
                ) {
                    Text(
                        text = "选择要打开或复制的项目目录（共 ${folders.size} 个）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    folders.forEach { folder ->
                        ProjectFolderPathPill(
                            path = folder.path,
                            onClick = {
                                pickingFoldersProjectId = null
                                if (openDirectory != null && isLikelyLocalAndroidDirectory(folder.path)) {
                                    onCloseDrawer()
                                    openDirectory(folder.path)
                                } else {
                                    clipboard.setText(AnnotatedString(folder.path))
                                    onNotify(resources.getString(R.string.project_path_copied, folder.path))
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // 项目内对话操作菜单（移出项目 / 删除对话）
    chatMenuTarget?.let { member ->
        KiyoriModalBottomDrawer(
            onDismissRequest = { chatMenuTarget = null },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = member.title,
                onClose = dismissDrawer,
            ) {
                Text(
                    text = member.workspace ?: stringResource(R.string.workspace_not_bound),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.LinkOff,
                        label = stringResource(R.string.project_remove_chat_from_project),
                        tone = KiyoriSemanticTone.ORANGE,
                        onClick = {
                            chatMenuTarget = null
                            runAction {
                                repository.projects.unlinkChatFromProject(member.id)
                                onNotify(resources.getString(R.string.project_chat_unlinked))
                            }
                        },
                    )
                    DrawerMenuActionRow(
                        icon = Icons.Outlined.Delete,
                        label = stringResource(R.string.chat_history_delete_chat),
                        destructive = true,
                        enabled = !member.locked,
                        supportingText = if (member.locked) stringResource(R.string.chat_locked_cannot_delete) else null,
                        onClick = {
                            chatMenuTarget = null
                            deleteTargetChat = member
                        },
                    )
                }
            }
        }
    }

    // 删除项目确认弹窗（默认仅删项目与路径绑定，不删真实文件；可选同步删除关联对话）
    deleteTargetProject?.let { target ->
        val projectChats = chatsByProject[target.projectId].orEmpty()
        val deletableCount = projectChats.count { !it.locked }
        var alsoDeleteChats by remember(target.projectId) { mutableStateOf(false) }

        KiyoriConfirmDialog(
            title = stringResource(R.string.project_delete_confirm_title, target.title),
            message = stringResource(R.string.project_delete_confirm_message),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = busy,
            confirmEnabled = !busy,
            extraContent = if (deletableCount > 0) {
                {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .toggleable(
                                value = alsoDeleteChats,
                                enabled = !busy,
                                role = Role.Checkbox,
                                onValueChange = { alsoDeleteChats = it },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = alsoDeleteChats, onCheckedChange = null, enabled = !busy)
                        Text(
                            text = stringResource(R.string.project_delete_with_chats_option, deletableCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else null,
            onDismiss = { if (!busy) deleteTargetProject = null },
            onConfirm = {
                val id = target.projectId
                val title = target.title
                val deleteMembers = alsoDeleteChats
                deleteTargetProject = null
                runAction {
                    onDeleteProject(id, deleteMembers)
                    expandedProjectIds = expandedProjectIds - id
                    onNotify(resources.getString(R.string.project_deleted, title))
                }
            },
        )
    }

    // 删除项目下单个对话确认弹窗
    deleteTargetChat?.let { member ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.chat_history_delete_chat),
            message = stringResource(R.string.project_delete_chat_confirm, member.title),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = busy,
            confirmEnabled = !busy,
            onDismiss = { if (!busy) deleteTargetChat = null },
            onConfirm = {
                val id = member.id
                deleteTargetChat = null
                runAction {
                    onDeleteChat(id)
                }
            },
        )
    }
}

@Composable
private fun DrawerProjectHeaderCard(
    card: ProjectCardSummary,
    folders: List<AgentProjectFolder>,
    chatCount: Int,
    expanded: Boolean,
    containsCurrent: Boolean,
    pinned: Boolean = false,
    isDragging: Boolean = false,
    busy: Boolean,
    headerDragModifier: Modifier = Modifier,
    onToggleExpand: () -> Unit,
    onCreateChat: () -> Unit,
    onMoreActions: () -> Unit,
    onOpenFolder: (String) -> Unit,
) {
    val tone = remember(card.projectId) { projectToneForId(card.projectId) }
    val borderColor = when {
        isDragging -> MaterialTheme.colorScheme.primary
        containsCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    val containerColor = if (isDragging) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        kiyoriSurfaceColors().card
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        shape = KiyoriUiShapes.card,
        color = containerColor,
        shadowElevation = if (isDragging) 6.dp else 0.dp,
        border = BorderStroke(if (isDragging) 1.4.dp else 0.9.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(headerDragModifier)
                    .clickable(onClick = onToggleExpand)
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = if (expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 26.dp,
                    iconSize = 15.dp,
                    shape = KiyoriUiShapes.extraSmall,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (pinned) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.project_card_meta, folders.size, chatCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = onCreateChat,
                        enabled = !busy,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = stringResource(R.string.project_new_chat_in_project, card.title),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onMoreActions,
                        enabled = !busy,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.project_more_actions, card.title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded && (card.description.isNotBlank() || folders.isNotEmpty()),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    if (card.description.isNotBlank()) {
                        Text(
                            text = card.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                    if (folders.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            folders.forEach { folder ->
                                ProjectFolderPathPill(
                                    path = folder.path,
                                    onClick = { onOpenFolder(folder.path) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectFolderPathPill(
    path: String,
    onClick: () -> Unit,
) {
    val isLocalDir = remember(path) { isLikelyLocalAndroidDirectory(path) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.extraSmall)
            .clickable(onClick = onClick),
        shape = KiyoriUiShapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = path,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (isLocalDir) Icons.AutoMirrored.Outlined.OpenInNew else Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

private sealed interface ProjectEditorMode {
    data class Create(
        val linkCurrentChatId: String?,
        val suggestedPath: String?,
    ) : ProjectEditorMode

    data class Edit(
        val projectId: String,
        val initialTitle: String,
        val initialPaths: List<String>,
        val initialDescription: String,
    ) : ProjectEditorMode
}

/**
 * 新建 / 编辑项目底部抽屉：
 * 要求绑定至少一个文件夹绝对路径，支持可视化目录浏览与手动输入任意绝对路径。
 */
@Composable
private fun ProjectEditorSheet(
    mode: ProjectEditorMode,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (title: String, paths: List<String>, description: String, linkCurrentChat: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val initialTitle = when (mode) {
        is ProjectEditorMode.Create -> ""
        is ProjectEditorMode.Edit -> mode.initialTitle
    }
    val initialDescription = when (mode) {
        is ProjectEditorMode.Create -> ""
        is ProjectEditorMode.Edit -> mode.initialDescription
    }
    val initialPaths = when (mode) {
        is ProjectEditorMode.Create -> listOfNotNull(mode.suggestedPath?.let(::normalizeProjectFolderPath))
        is ProjectEditorMode.Edit -> mode.initialPaths
    }

    var title by rememberSaveable(mode) { mutableStateOf(initialTitle) }
    var description by rememberSaveable(mode) { mutableStateOf(initialDescription) }
    val folderPaths = remember(mode) { mutableStateListOf<String>().apply { addAll(initialPaths) } }
    var pathDraft by rememberSaveable(mode) { mutableStateOf("") }
    var pathError by remember { mutableStateOf<String?>(null) }
    var linkCurrent by rememberSaveable(mode) {
        mutableStateOf(mode is ProjectEditorMode.Create && mode.linkCurrentChatId != null)
    }
    var showFolderBrowser by remember { mutableStateOf(false) }

    fun tryAddPath(raw: String): Boolean {
        val normalized = normalizeProjectFolderPath(raw)
        if (normalized == null) {
            pathError = resources.getString(R.string.project_path_invalid_hint)
            return false
        }
        if (normalized in folderPaths) {
            pathError = resources.getString(R.string.project_path_duplicate_hint)
            return false
        }
        if (folderPaths.size >= PROJECT_MAX_FOLDERS) {
            pathError = resources.getString(R.string.project_path_limit_hint, PROJECT_MAX_FOLDERS)
            return false
        }
        folderPaths.add(normalized)
        pathDraft = ""
        pathError = null
        return true
    }

    // 提交时若路径输入框里还有未点击「添加」的合法路径，自动合并加入，减少一次点击摩擦。
    val effectivePaths = remember(folderPaths.toList(), pathDraft) {
        val pending = normalizeProjectFolderPath(pathDraft)
        if (pending != null && pending !in folderPaths && folderPaths.size < PROJECT_MAX_FOLDERS) {
            folderPaths + pending
        } else {
            folderPaths.toList()
        }
    }
    val canSubmit = !busy && title.trim().isNotEmpty() && effectivePaths.isNotEmpty()

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(
                if (mode is ProjectEditorMode.Create) R.string.project_create_action
                else R.string.project_edit_action
            ),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.project_editor_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= PROJECT_TITLE_LIMIT) title = it },
                    label = { Text(stringResource(R.string.project_name_label)) },
                    placeholder = { Text(stringResource(R.string.project_name_placeholder)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 文件夹绝对路径管理区
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.project_folders_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(
                            onClick = { showFolderBrowser = true },
                            enabled = !busy && folderPaths.size < PROJECT_MAX_FOLDERS,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.project_browse_folder))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KiyoriOutlinedTextField(
                            value = pathDraft,
                            onValueChange = {
                                pathDraft = it
                                pathError = null
                            },
                            placeholder = { Text(stringResource(R.string.project_path_placeholder)) },
                            singleLine = true,
                            isError = pathError != null,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = { tryAddPath(pathDraft) },
                            enabled = !busy && pathDraft.trim().isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(stringResource(R.string.project_add_path_action))
                        }
                    }

                    if (pathError != null) {
                        Text(
                            text = pathError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (folderPaths.isEmpty()) {
                        Text(
                            text = stringResource(R.string.project_folders_required_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (folderPaths.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            folderPaths.forEachIndexed { index, path ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = path,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = { folderPaths.removeAt(index) },
                                            enabled = !busy,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.project_remove_path),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                KiyoriOutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= PROJECT_DESCRIPTION_LIMIT) description = it },
                    label = { Text(stringResource(R.string.project_description_optional)) },
                    placeholder = { Text(stringResource(R.string.project_description_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (mode is ProjectEditorMode.Create && mode.linkCurrentChatId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .toggleable(
                                value = linkCurrent,
                                enabled = !busy,
                                role = Role.Checkbox,
                                onValueChange = { linkCurrent = it },
                            )
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = linkCurrent, onCheckedChange = null, enabled = !busy)
                        Text(
                            text = stringResource(R.string.history_create_project_link_current),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = {
                            if (pathDraft.trim().isNotEmpty() && normalizeProjectFolderPath(pathDraft) == null) {
                                pathError = resources.getString(R.string.project_path_invalid_hint)
                                return@Button
                            }
                            onSubmit(title.trim(), effectivePaths, description.trim(), linkCurrent)
                        },
                        enabled = canSubmit,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Text(
                            stringResource(
                                if (mode is ProjectEditorMode.Create) R.string.create
                                else R.string.save
                            )
                        )
                    }
                }
            }
        }
    }

    if (showFolderBrowser) {
        Dialog(
            onDismissRequest = { showFolderBrowser = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                FileBrowser(
                    initialPath = folderPaths.lastOrNull()
                        ?.takeIf { isLikelyLocalAndroidDirectory(it) }
                        ?: context.filesDir.absolutePath,
                    onBindWorkspace = { selectedPath, _ ->
                        tryAddPath(selectedPath)
                        showFolderBrowser = false
                    },
                    onCancel = { showFolderBrowser = false },
                )
            }
        }
    }
}

/**
 * 将对话归入项目 / 切换所属项目 / 移出项目的底部抽屉。
 */
@Composable
internal fun AssignChatToProjectSheet(
    chatId: String,
    chatTitle: String,
    currentProjectId: String?,
    currentChatWorkspace: String?,
    repository: ConversationWorkspaceRepository,
    onDismiss: () -> Unit,
    onAssigned: (String) -> Unit,
    onUnlinked: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showQuickCreate by remember { mutableStateOf(false) }

    val projects by remember(repository) {
        repository.projects.observeProjectSummaries("")
            .catch { KiyoriLogger.e("AssignChatToProjectSheet", "Failed to load projects", it) }
    }.collectAsState(initial = emptyList())

    KiyoriModalBottomDrawer(
        onDismissRequest = { if (!busy) onDismiss() },
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.history_assign_to_project),
            onClose = { if (!busy) dismissDrawer() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = chatTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) {
                    HistoryInlineBanner(message = error!!, onDismiss = { error = null })
                }

                if (currentProjectId != null) {
                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            busy = true
                            scope.launch {
                                try {
                                    repository.projects.unlinkChatFromProject(chatId)
                                    onDismiss()
                                    onUnlinked()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = e.message ?: resources.getString(R.string.history_project_action_failed)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_remove_chat_from_project))
                    }
                }

                if (projects.isEmpty()) {
                    KiyoriStateMessage(
                        title = stringResource(R.string.history_projects_empty_title),
                        description = stringResource(R.string.project_empty_hint),
                        icon = Icons.Outlined.FolderOpen,
                    )
                } else {
                    projects.forEach { project ->
                        val isCurrent = project.projectId == currentProjectId
                        val tone = projectToneForId(project.projectId)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .clickable(enabled = !busy && !isCurrent) {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            repository.projects.assignChatToProject(chatId, project.projectId)
                                            onDismiss()
                                            onAssigned(project.title)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            error = e.message ?: resources.getString(R.string.history_project_action_failed)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                            shape = KiyoriUiShapes.control,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.Folder,
                                    tone = tone,
                                    contentDescription = null,
                                    containerSize = 32.dp,
                                    iconSize = 16.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.project_card_meta, project.folderCount, project.chatCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = { showQuickCreate = true },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.project_create_and_assign))
                }
            }
        }
    }

    if (showQuickCreate) {
        ProjectEditorSheet(
            mode = ProjectEditorMode.Create(
                linkCurrentChatId = null,
                suggestedPath = currentChatWorkspace,
            ),
            busy = busy,
            onDismiss = { if (!busy) showQuickCreate = false },
            onSubmit = { title, paths, description, _ ->
                busy = true
                scope.launch {
                    try {
                        val created = repository.projects.createProject(
                            title = title,
                            folderPaths = paths,
                            description = description,
                            linkChatId = chatId,
                        )
                        showQuickCreate = false
                        onDismiss()
                        onAssigned(created.title)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: resources.getString(R.string.history_project_action_failed)
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}

private fun formatDrawerRelativeTime(timestampMillis: Long, nowMillis: Long): String {
    val diffSeconds = ((nowMillis - timestampMillis) / 1000L).coerceAtLeast(0L)
    val ldt = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestampMillis), ZoneId.systemDefault())
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
    return when {
        diffSeconds < 60L -> "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
        diffSeconds < 3600L -> "${diffSeconds / 60L}m"
        ldt.toLocalDate() == now.toLocalDate() -> "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
        ldt.year == now.year -> "${ldt.monthValue}/${ldt.dayOfMonth}"
        else -> "${ldt.year}/${ldt.monthValue}/${ldt.dayOfMonth}"
    }
}

@Composable
private fun DrawerMenuActionRow(
    icon: ImageVector,
    label: String,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    destructive: Boolean = false,
    enabled: Boolean = true,
    supportingText: String? = null,
    onClick: () -> Unit,
) {
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = icon,
            tone = if (destructive) KiyoriSemanticTone.RED else tone,
            contentDescription = null,
            containerSize = 34.dp,
            iconSize = 18.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = (if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    .copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }
        }
    }
}

/**
 * 左侧抽屉「归档」视图：
 * 集中收纳已归档对话（不污染「最近」和「项目」），支持搜索、一键还原回原项目与原分组、
 * 单条彻底删除以及安全清空所有未锁定归档。
 */
@Composable
internal fun ChatHistoryArchivedPane(
    archivedHistories: List<ChatHistory>,
    currentChatId: String?,
    activeStreamingChatIds: Set<String> = emptySet(),
    projectLinksByChatId: Map<String, ChatProjectLink>,
    planBadgesByChatId: Map<String, ChatPlanBadgeRow>,
    nowMillis: Long,
    searchQuery: String,
    moveSaving: Boolean = false,
    onSelectChat: (String) -> Unit,
    onRestoreChat: (ChatHistory) -> Unit,
    onEditChat: (ChatHistory) -> Unit = {},
    onPromptDeleteChat: (ChatHistory) -> Unit = {},
    onReorderChat: (suspend (ChatOrderMove) -> Boolean)? = null,
    onOpenChatActions: (ChatHistory) -> Unit,
    onClearArchived: suspend () -> Pair<Int, Int>,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val hapticFeedback = LocalHapticFeedback.current
    var showClearConfirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    val filtered = remember(archivedHistories, searchQuery, projectLinksByChatId) {
        val term = searchQuery.trim()
        val base = archivedHistories.sortedWith(
            compareByDescending<ChatHistory> { it.pinned }
                .thenBy { it.displayOrder }
                .thenByDescending {
                    it.archivedAt ?: it.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                }
        )
        if (term.isEmpty()) base
        else base.filter { chat ->
            chat.title.contains(term, ignoreCase = true) ||
                projectLinksByChatId[chat.id]?.projectTitle?.contains(term, ignoreCase = true) == true
        }
    }
    val unlockedCount = remember(archivedHistories) { archivedHistories.count { !it.locked } }

    var dragOrigin by remember { mutableStateOf<ChatHistory?>(null) }
    var draggingList by remember { mutableStateOf<List<ChatHistory>?>(null) }
    var dragActive by remember { mutableStateOf(false) }
    val displayed = draggingList ?: filtered

    LaunchedEffect(filtered, moveSaving, dragActive) {
        if (draggingList == null || moveSaving || dragActive) return@LaunchedEffect
        if (filtered.map { it.id } == draggingList?.map { it.id }) {
            draggingList = null
            return@LaunchedEffect
        }
        delay(1400)
        draggingList = null
    }

    fun commitArchivedDrag() {
        val origin = dragOrigin
        val draft = draggingList
        dragOrigin = null
        if (origin == null || draft == null || onReorderChat == null) {
            draggingList = null
            return
        }
        val samePinBucket = draft.filter { it.pinned == origin.pinned }
        val newIdx = samePinBucket.indexOfFirst { it.id == origin.id }
        val oldBucket = filtered.filter { it.pinned == origin.pinned }
        val oldIdx = oldBucket.indexOfFirst { it.id == origin.id }
        if (newIdx < 0 || newIdx == oldIdx || samePinBucket.size <= 1) {
            draggingList = null
            return
        }
        val (anchor, beforeAnchor) = if (newIdx == 0) {
            samePinBucket[1] to true
        } else {
            samePinBucket[newIdx - 1] to false
        }
        val move = ChatOrderMove(
            original = ChatPositionSnapshot.from(origin),
            anchor = ChatPositionSnapshot.from(anchor),
            beforeAnchor = beforeAnchor,
            targetGroup = origin.group,
            targetCardName = origin.characterCardName,
            targetCharacterGroupId = origin.characterGroupId,
        )
        scope.launch {
            val saved = onReorderChat(move)
            if (!saved) draggingList = null
        }
    }

    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val source = draggingList ?: filtered
        if (from.index !in source.indices || to.index !in source.indices) return@rememberReorderableLazyListState
        val fromItem = source[from.index]
        val toItem = source[to.index]
        if (fromItem.pinned != toItem.pinned) return@rememberReorderableLazyListState
        draggingList = source.toMutableList().apply { add(to.index, removeAt(from.index)) }
        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (archivedHistories.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.chat_history_total_count, filtered.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (unlockedCount > 0) {
                    TextButton(
                        enabled = !clearing,
                        onClick = { showClearConfirm = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.chat_archived_clear_action),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        if (displayed.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                KiyoriStateMessage(
                    title = if (searchQuery.isNotBlank()) {
                        stringResource(R.string.agent_none)
                    } else {
                        stringResource(R.string.chat_archived_empty_title)
                    },
                    description = if (searchQuery.isNotBlank()) "" else stringResource(R.string.chat_archived_empty_desc),
                    icon = Icons.Outlined.Archive,
                )
            }
        } else {
            val dragEnabled = !clearing && !moveSaving && searchQuery.isBlank() && onReorderChat != null
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(displayed, key = { it.id }) { chat ->
                        val projectLink = projectLinksByChatId[chat.id]
                        val planBadge = planBadgesByChatId[chat.id]
                        val isSelected = chat.id == currentChatId
                        val isStreaming = chat.id in activeStreamingChatIds
                        val archivedTs = chat.archivedAt
                            ?: chat.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val subtitle = stringResource(
                            R.string.chat_archived_at_meta,
                            formatDrawerRelativeTime(archivedTs, nowMillis),
                        )
                        val rowDesc = listOfNotNull(
                            chat.title,
                            subtitle,
                            if (isSelected) stringResource(R.string.chat_history_current_chat) else null,
                            if (chat.pinned) stringResource(R.string.chat_history_pinned_state) else null,
                            if (chat.locked) stringResource(R.string.chat_history_locked_state) else null,
                        ).joinToString(", ")

                        ReorderableItem(
                            reorderableState,
                            key = chat.id,
                            animateItemModifier = Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                            ),
                        ) { isDragging ->
                            UnifiedHistoryChatRow(
                                chatId = chat.id,
                                title = chat.title,
                                subtitle = subtitle,
                                isSelected = isSelected,
                                isDragging = isDragging,
                                isStreaming = isStreaming,
                                pinned = chat.pinned,
                                locked = chat.locked,
                                workspace = chat.workspace,
                                workspaceEnv = chat.workspaceEnv,
                                linkedProject = projectLink,
                                planBadge = planBadge,
                                enabled = !clearing && !moveSaving,
                                dragEnabled = dragEnabled,
                                rowDescription = rowDesc,
                                dragHandleModifier = Modifier.draggableHandle(
                                    enabled = dragEnabled,
                                    onDragStarted = {
                                        dragActive = true
                                        dragOrigin = chat
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragStopped = {
                                        dragActive = false
                                        commitArchivedDrag()
                                    },
                                ),
                                onClick = { onSelectChat(chat.id) },
                                onLongClick = { onOpenChatActions(chat) },
                                onEditSwipe = { onEditChat(chat) },
                                onDeleteSwipe = { onPromptDeleteChat(chat) },
                                onMoreClick = { onOpenChatActions(chat) },
                                extraTrailingAction = {
                                    IconButton(
                                        onClick = { onRestoreChat(chat) },
                                        enabled = !clearing && !moveSaving,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Unarchive,
                                            contentDescription = stringResource(R.string.chat_unarchive_action),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
                KiyoriLazyListScrollHandle(
                    listState = listState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                )
            }
        }
    }

    if (showClearConfirm) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.chat_archived_clear_confirm_title),
            message = stringResource(R.string.chat_archived_clear_confirm_desc, unlockedCount),
            confirmText = stringResource(R.string.chat_permanent_delete_action),
            dismissText = stringResource(R.string.cancel),
            destructive = true,
            busy = clearing,
            confirmEnabled = !clearing,
            onDismiss = { if (!clearing) showClearConfirm = false },
            onConfirm = {
                clearing = true
                scope.launch {
                    try {
                        val (deleted, skippedLocked) = onClearArchived()
                        showClearConfirm = false
                        val msg = if (skippedLocked > 0) {
                            resources.getString(R.string.chat_archived_cleared_with_locked_toast, deleted, skippedLocked)
                        } else {
                            resources.getString(R.string.chat_archived_cleared_toast, deleted)
                        }
                        onNotify(msg)
                    } finally {
                        clearing = false
                    }
                }
            },
        )
    }
}
