package com.kiyori.ui.engines

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer

/**
 * Clean 4-option permission & execution policy drawer for the current conversation.
 *
 * Replaces the bloated `CodexControlCenterDrawer`:
 * - Only modifies the current conversation (zero "save as default" checkbox, zero tool toggles,
 *   zero guidance editor, zero duplicate compaction button).
 * - Ordered from safest to highest privilege: 只读 → 按需询问（默认）→ 自动审查 → 完全访问.
 * - Normal options commit immediately and dismiss; 完全访问 requires explicit risk confirmation.
 */
@Composable
internal fun CodexPermissionDrawer(
    visible: Boolean,
    execution: ConversationExecution,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    val agy = execution.isAntigravity
    val canAuto = if (agy) {
        val account by AntigravityAccountOwner.get(LocalContext.current).overview.collectAsStateWithLifecycle()
        account.catalog?.let { it.supportsAuto && it.registrationId == execution.choice.registrationId &&
            it.grantEpoch == execution.choice.grantEpoch } == true
    } else true
    val activePreset = CodexPermissionPreset.parse(execution.choice.permissionPreset)
    var pendingFullAccessConfirm by remember(execution.chatId, execution.choice.revision) { mutableStateOf(false) }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        if (pendingFullAccessConfirm) {
            KiyoriAlertDialog(
                onDismissRequest = { pendingFullAccessConfirm = false },
                title = { Text(if (agy) "确认启用无限制？" else "确认切换到「完全访问」") },
                text = {
                    Text(if (agy) "Antigravity 在此对话中可直接执行命令、修改文件和调用已启用的工具，可能消耗账号额度。此设置持续到你再次切换，无法撤回已执行的操作。"
                    else "在当前对话的已授权范围内将减少操作前询问。付费生图、系统权限、显式禁用的工具与敏感目录限制仍然生效，仅影响当前对话的下一轮执行。")
                },
                confirmButton = {
                    Button(
                        enabled = execution.editable,
                        onClick = {
                            pendingFullAccessConfirm = false
                            execution.applyChoice(
                                execution.choice.copy(permissionPreset = CodexPermissionPreset.FULL_ACCESS.id),
                                dismissDrawer,
                            )
                        },
                    ) { Text("确认启用") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingFullAccessConfirm = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        KiyoriDrawerScaffold(
            title = if (agy) "Antigravity 权限" else "权限与执行策略",
            onClose = dismissDrawer,
            compact = true,
        ) {
            if (!execution.editable) {
                Text(
                    text = execution.editBlockMessage() ?: "当前对话暂时无法调整权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    text = "从下一轮起对本对话生效。新对话仍使用运行时默认设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val options = if (agy) listOf(
                Triple(CodexPermissionPreset.ASK, "请求人工审查" to Icons.Outlined.GppGood, "命令和文件修改等操作由你逐次确认"),
                Triple(CodexPermissionPreset.AUTO_REVIEW, "自动" to Icons.Outlined.AutoAwesome,
                    if (canAuto) "由 Antigravity 审查，遇到高风险操作仍会询问" else "当前组件或账号未提供自动模式，可在运行时设置中刷新模型"),
                Triple(CodexPermissionPreset.FULL_ACCESS, "无限制" to Icons.Outlined.WarningAmber, "自动批准原生工具请求，仍受系统与宿主工具授权约束"),
            ) else listOf(
                Triple(CodexPermissionPreset.READ_ONLY, "只读" to Icons.Outlined.Lock, "禁止写入、终端执行与持久化变更"),
                Triple(CodexPermissionPreset.ASK, "按需询问" to Icons.Outlined.GppGood, "重要操作先确认（默认）"),
                Triple(CodexPermissionPreset.AUTO_REVIEW, "自动审查" to Icons.Outlined.AutoAwesome, "按规则自动审查低风险操作"),
                Triple(CodexPermissionPreset.FULL_ACCESS, "完全访问" to Icons.Outlined.WarningAmber, "减少操作前询问（需二次确认）"),
            )

            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (preset, titleIcon, subtitle) ->
                    val (label, icon) = titleIcon
                    val selected = activePreset == preset
                    val enabled = execution.editable && (canAuto || preset != CodexPermissionPreset.AUTO_REVIEW)
                    val isFull = preset == CodexPermissionPreset.FULL_ACCESS
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = when {
                            selected && isFull -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            selected -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.75.dp,
                            color = when {
                                selected && isFull -> MaterialTheme.colorScheme.error
                                selected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                            ) {
                                if (selected) {
                                    dismissDrawer()
                                } else if (isFull) {
                                    pendingFullAccessConfirm = true
                                } else {
                                    execution.applyChoice(
                                        execution.choice.copy(permissionPreset = preset.id),
                                        dismissDrawer,
                                    )
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = enabled)
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = when {
                                    isFull && selected -> MaterialTheme.colorScheme.error
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
