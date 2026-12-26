package com.kiyori.feature.chat.details

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.CodexWorkspaceRoot
import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.data.engines.WritebackResult
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.runtime.engines.codex.CompactionPhase
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.engines.ToolAccessPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CodexWorkbenchSnapshot(
    val isCodex: Boolean,
    val modelId: String?,
    val effortId: String?,
    val permissionPreset: CodexPermissionPreset,
    val webSearch: String,
    val remoteThreadId: String?,
    val usageSummary: String?,
    val workspaceBindings: List<CodexWorkspaceRoot>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexWorkbenchRuntimeCard(
    chatId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val activities by assembly.externalTurnRunner.activityByChat.collectAsState()
    val compactions by assembly.compactionCoordinator.stateByChat.collectAsState()
    val proposals by assembly.patchProposalRepository.allProposals.collectAsState()
    val liveRun = activities[chatId]
    val compactionState = compactions[chatId]
    val openCodexSettings = com.kiyori.ui.components.navigation.LocalOpenCodexSettings.current
    val proxySummary = remember(context) { HostCodexProxyRelay.currentProxySummary(context) }

    val snapshot by produceState<CodexWorkbenchSnapshot?>(null, chatId, liveRun?.lastEventAtMillis) {
        value = withContext(Dispatchers.IO) {
            val binding = assembly.bindingRepository.getResolvedBinding(chatId)
            val savedChoice = assembly.localLinkStore.choice(chatId)
            val isCodex = binding?.entity?.engineId == "codex" || savedChoice?.engineId == "codex"
            if (!isCodex) return@withContext null
            val link = binding?.localLink
            val usage = liveRun?.usage ?: link?.usage
            val usageText = usage?.let {
                val preTag = if (it.isPreCompaction) "（压缩前）" else ""
                "最近 ${it.lastInputTokens ?: "—"} / ${it.lastOutputTokens ?: "—"} · 累计 ${it.totalInputTokens ?: "—"} / ${it.totalOutputTokens ?: "—"}$preTag"
            }
            val defaults = assembly.bindingRepository.defaultPreference.value
            val bindings = assembly.resolveWorkspaceBindings(
                chatId = chatId,
                defaultWorkspaceDir = savedChoice?.defaultWorkspaceDir?.ifBlank { defaults.defaultWorkspaceDir } ?: defaults.defaultWorkspaceDir,
            )
            CodexWorkbenchSnapshot(
                isCodex = true,
                modelId = savedChoice?.modelId ?: link?.actualModelId ?: binding?.entity?.modelLabel,
                effortId = savedChoice?.effortId ?: link?.effortId,
                permissionPreset = CodexPermissionPreset.parse(savedChoice?.permissionPreset ?: defaults.permissionPreset),
                webSearch = savedChoice?.webSearch ?: defaults.webSearch,
                remoteThreadId = link?.remoteThreadId,
                usageSummary = usageText,
                workspaceBindings = bindings,
            )
        }
    }

    val info = snapshot ?: return
    var compacting by remember { mutableStateOf(false) }
    val greenTone = KiyoriSemanticTone.GREEN.resolveColors()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, greenTone.icon.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.Terminal,
                    tone = KiyoriSemanticTone.GREEN,
                    contentDescription = null,
                    containerSize = 36.dp,
                    iconSize = 20.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Codex 运行时会话", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = listOfNotNull(
                            info.modelId,
                            info.effortId?.let { "推理: $it" },
                            when (info.permissionPreset) {
                                CodexPermissionPreset.ASK -> "请求批准"
                                CodexPermissionPreset.AUTO_REVIEW -> "帮我批准"
                                CodexPermissionPreset.FULL_ACCESS -> "完全访问"
                                CodexPermissionPreset.READ_ONLY -> "仅只读"
                            },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WorkbenchTagPill("官方联网: ${info.webSearch}")
                val primaryWs = info.workspaceBindings.firstOrNull()
                WorkbenchTagPill(
                    when {
                        primaryWs == null -> "工作区: 未挂载"
                        primaryWs.isDefaultPolicy -> "工作区: Kiyori 默认"
                        primaryWs.environment == "linux" -> "工作区: Ubuntu Linux"
                        else -> "绑定目录: ${info.workspaceBindings.size} 个"
                    },
                )
                if (liveRun != null && !liveRun.phase.isTerminal) {
                    WorkbenchTagPill("状态: ${liveRun.phase.name}")
                }
            }

            info.usageSummary?.let {
                Text(
                    text = "Token · $it",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "代理路由：$proxySummary",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            info.remoteThreadId?.let { tid ->
                Text(
                    text = "Thread · ${tid.take(24)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            compactionState?.let { rec ->
                Text(
                    text = "上下文压缩 · ${rec.detail ?: rec.phase.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Pending patch proposals & generated image gallery preserved cleanly inside Workbench
            val chatProposals = remember(proposals, chatId) {
                proposals.filter { it.chatId == chatId && it.state in setOf(PatchProposalState.PENDING_REVIEW, PatchProposalState.APPLIED) }
            }
            if (chatProposals.isNotEmpty()) {
                Text(
                    text = "工作区变更提案（${chatProposals.size}）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                chatProposals.take(5).forEach { proposal ->
                    val isApplied = proposal.state == PatchProposalState.APPLIED
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${proposal.relativePath} (+${proposal.addedLines}/-${proposal.removedLines})",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                        )
                        val undoDisabled = isApplied && proposal.fileDeletedAfterApply
                        OutlinedButton(
                            enabled = !undoDisabled,
                            onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        if (isApplied) assembly.patchProposalRepository.undoApplied(proposal.proposalId)
                                        else assembly.patchProposalRepository.approveAndApply(
                                            proposal.proposalId, proposal.baseDigest, proposal.targetDigest, proposal.grantEpoch,
                                        )
                                    }
                                    Toast.makeText(
                                        context,
                                        if (res is WritebackResult.Applied) "操作已完成" else "文件已变化或已删除，无法操作",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        ) {
                            Text(
                                when {
                                    undoDisabled -> "已删除"
                                    isApplied -> "撤销"
                                    else -> "应用"
                                },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (info.remoteThreadId != null) {
                    val isBusy = compacting || compactionState?.isInFlight == true || (liveRun != null && !liveRun.phase.isTerminal)
                    FilledTonalButton(
                        enabled = !isBusy,
                        onClick = {
                            compacting = true
                            scope.launch {
                                val rec = withContext(Dispatchers.IO) { assembly.compactCodexChatDetailed(chatId) }
                                compacting = false
                                val msg = when (rec?.phase) {
                                    CompactionPhase.COMPLETED -> "上下文压缩已完成"
                                    CompactionPhase.UNVERIFIED -> "压缩状态待核对"
                                    CompactionPhase.REJECTED, CompactionPhase.FAILED -> rec.detail ?: "当前无法压缩"
                                    else -> "当前无法压缩，请稍后重试"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                    ) {
                        Icon(Icons.Outlined.Compress, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (compacting || compactionState?.isInFlight == true) "压缩中…" else "立即压缩")
                    }
                }
                if (openCodexSettings != null) {
                    OutlinedButton(
                        onClick = openCodexSettings,
                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                    ) {
                        Icon(Icons.Outlined.Settings, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Codex 配置")
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchTagPill(text: String) {
    Surface(
        shape = KiyoriUiShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
