package com.kiyori.ui.engines

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.data.engines.WritebackResult
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.components.engine.EngineApprovalSheet
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.integration.ai.engines.ToolDecisionChoice
import com.kiyori.platform.engines.CodexImageGeneration
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ToolAccess(
    val groups: Set<String> = emptySet(),
    val grant: String? = null,
    val config: String? = null,
)

/**
 * Unified in-chat Codex live dock rendered right above the composer:
 * - Shows live execution status (queued / running / active search or tool / reasoning snippet / error)
 * - Shows pinned approval card for BOTH Codex protocol approvals (opening [EngineApprovalSheet])
 *   and Kiyori host capability confirmations (Deny / Allow Once / Allow for Session) without needing
 *   Android system overlay permissions.
 */
@Composable
internal fun ConversationActivity(execution: ConversationExecution?) {
    if (execution == null || !execution.external) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    val confirmation by engine.tools.confirmation.collectAsStateWithLifecycle()
    val all by engine.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val run = all[execution.chatId]
    val proposals by engine.patchProposalRepository.allProposals.collectAsStateWithLifecycle()
    val pendingPatchCount = proposals.count { it.chatId == execution.chatId && it.state == PatchProposalState.PENDING_REVIEW }
    val recentSavedProposals = remember(proposals, execution.chatId, run?.runId) {
        proposals.filter {
            it.chatId == execution.chatId &&
                it.state == PatchProposalState.APPLIED &&
                (run == null || it.runId == run.runId)
        }.take(2)
    }

    var activeProtocolApproval by remember { mutableStateOf<PendingRequestRef?>(null) }
    val pendingProtocol = run?.pendingApproval

    // 1. Live compact status strip: NEVER pick already-completed/failed tools as active!
    val activeNonMessageItems = run?.items.orEmpty().filter { item ->
        item.kind != EngineItemKind.AGENT_MESSAGE && !item.isTerminalState
    }
    val latestActiveItem = activeNonMessageItems.lastOrNull()
    val isLive = run != null && !run.phase.isTerminal
    val hostConfirmationForChat = confirmation?.takeIf { it.chatId == execution.chatId }

    // Monotonic elapsed seconds since last meaningful progress (only while actively waiting on model/tool).
    var elapsedSeconds by remember(run?.runId, run?.lastMeaningfulProgressAtMillis, isLive) { mutableIntStateOf(0) }
    var checkingStatus by remember(run?.runId) { mutableStateOf(false) }
    var reconcileNote by remember(run?.runId) { mutableStateOf<String?>(null) }
    LaunchedEffect(run?.runId, run?.lastMeaningfulProgressAtMillis, isLive, run?.queued, run?.phase, hostConfirmationForChat?.id) {
        if (!isLive || run == null || run.queued || run.phase == EngineRunPhase.WAITING_APPROVAL || hostConfirmationForChat != null) {
            elapsedSeconds = 0
            return@LaunchedEffect
        }
        while (true) {
            val delta = ((System.currentTimeMillis() - run.lastMeaningfulProgressAtMillis).coerceAtLeast(0L) / 1000L).toInt()
            elapsedSeconds = delta
            kotlinx.coroutines.delay(1_000L)
        }
    }

    val statusText = when {
        // Priority 1: Stopping / Uncertain / Failed
        run?.stopping == true -> "正在停止，已保存的文件会保留"
        run?.stoppingOutcome == "VERIFY_REQUIRED" -> "停止结果待核对"
        run?.phase == EngineRunPhase.UNCERTAIN -> "连接中断 · 写入结果待核对"
        // Priority 2: Approval (host confirmation or Codex protocol approval)
        hostConfirmationForChat != null -> "等待你确认 · ${hostConfirmationForChat.title}"
        run?.phase == EngineRunPhase.WAITING_APPROVAL || pendingProtocol != null -> "等待你审批 Codex 请求"
        // Priority 3: Queued
        run?.queued == true -> "正在等待另一场 Codex 任务结束"
        // Priority 4: Active non-terminal tools
        isLive && latestActiveItem != null -> {
            val base = when (latestActiveItem.kind) {
                EngineItemKind.IMAGE_GENERATION -> "正在生成图片"
                EngineItemKind.IMAGE_VIEW -> "正在查看图片"
                EngineItemKind.WEB_SEARCH -> "联网搜索 · ${latestActiveItem.summary}"
                EngineItemKind.COMMAND_EXECUTION -> "代码执行 · ${latestActiveItem.summary}"
                EngineItemKind.DYNAMIC_TOOL -> when (latestActiveItem.toolName) {
                    "kiyori_fs_write", "kiyori_fs_edit", "kiyori_fs_write_commit" -> "正在保存文件"
                    "kiyori_fs_write_begin" -> "正在准备分段写入"
                    "kiyori_fs_write_chunk" -> "正在分段暂存文件"
                    "kiyori_fs_read", "kiyori_fs_list", "kiyori_fs_search" -> "正在读取工作区"
                    "kiyori_fs_view_image" -> "正在读取图片"
                    "kiyori_terminal_exec" -> "正在执行终端命令"
                    "kiyori_plan_update" -> "正在更新任务计划"
                    else -> "正在执行 · ${latestActiveItem.toolName ?: latestActiveItem.summary}"
                }
                EngineItemKind.AUTO_APPROVAL_REVIEW -> "智能审阅 · ${latestActiveItem.summary}"
                EngineItemKind.REASONING_SUMMARY -> "深度思考中…"
                else -> "Codex · ${latestActiveItem.summary}"
            }
            if (activeNonMessageItems.size > 1) "$base · 另有 ${activeNonMessageItems.size - 1} 项" else base
        }
        // Priority 5: Active text streaming (no active tool)
        isLive && run?.hasAgentTextDelta == true -> "正在回答…"
        // Priority 6: No active tool, waiting for Codex next step (honestly distinguish saved file!)
        isLive && !run?.lastSavedFileName.isNullOrBlank() -> "${run?.lastSavedFileName} 已保存 · 等待 Codex 继续"
        isLive && run?.reasoningPreview?.isNotBlank() == true -> "思考中 · ${run.reasoningPreview.lineSequence().lastOrNull().orEmpty().take(48)}"
        isLive -> "等待 Codex 继续"
        // Terminal error states
        run?.errorCode == "USAGE_LIMIT" -> stringResource(R.string.ex_limit)
        run?.errorCode == "CODE_HOST_FAILED" -> stringResource(R.string.ex_host_update)
        run?.errorCode == "CODEX_MANAGED_SIGN_IN_REQUIRED" -> stringResource(R.string.codex_managed_login_required)
        run?.errorCode == "CODEX_MODEL_CHANGED" -> stringResource(R.string.ex_model_missing)
        run?.errorCode == "CODEX_UPDATE_REQUIRED" -> stringResource(R.string.ex_engine_hint)
        run?.errorCode == "CODEX_AUTH_FAILED" -> stringResource(R.string.ex_account)
        run?.errorCode == "USAGE_STORAGE_FAILED" -> stringResource(R.string.ex_unavailable)
        run?.errorCode == "CODEX_PIPE_DISCONNECTED" || run?.errorCode == "TOOL_REPLY_FLUSH_FAILED" -> "连接中断 · 写入结果待核对"
        run?.errorCode == "CODEX_RUNTIME_BUSY" -> "另一场 Codex 任务正在运行，请稍候"
        run?.errorCode != null -> "${stringResource(R.string.engine_failed)} (${run.errorCode})"
        pendingPatchCount > 0 -> stringResource(R.string.ex_pending, pendingPatchCount)
        else -> null
    }
    val secondaryProgressText = when {
        reconcileNote != null -> reconcileNote
        isLive && !run.queued && run.phase != EngineRunPhase.WAITING_APPROVAL && hostConfirmationForChat == null && elapsedSeconds >= 15 ->
            "上次进展 ${elapsedSeconds} 秒前"
        else -> null
    }
    val showCheckStatus = (isLive && elapsedSeconds >= 45) ||
        run?.phase == EngineRunPhase.UNCERTAIN ||
        run?.stoppingOutcome == "VERIFY_REQUIRED"
    val showStalledStop = isLive && !run.stopping && !run.queued && elapsedSeconds >= 90

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Verified File Delivery Cards: let the user inspect or undo already-saved files even while waiting for Codex.
        recentSavedProposals.forEach { saved ->
            key("delivery_${saved.proposalId}") {
                var undoing by remember { mutableStateOf(false) }
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = saved.relativePath.substringAfterLast('/'),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "已保存 · ${saved.targetBytes.size} B · +${saved.addedLines}/-${saved.removedLines}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            enabled = !undoing,
                            onClick = {
                                undoing = true
                                scope.launch {
                                    val res = engine.patchProposalRepository.undoApplied(saved.proposalId)
                                    undoing = false
                                    Toast.makeText(
                                        context,
                                        if (res is WritebackResult.Applied) R.string.ex_done else R.string.ex_conflict,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = if (saved.isCreate) "撤销创建" else "恢复",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
        if (statusText != null && hostConfirmationForChat == null && pendingProtocol == null) {
            val isError = (run?.errorCode != null && !isLive) || run?.phase == EngineRunPhase.UNCERTAIN
            Surface(
                shape = KiyoriUiShapes.control,
                color = when {
                    isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    run?.phase == EngineRunPhase.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = when {
                            isError -> Icons.Outlined.ErrorOutline
                            run?.queued == true -> Icons.Outlined.HourglassTop
                            run?.phase == EngineRunPhase.WAITING_APPROVAL -> Icons.Outlined.GppMaybe
                            isLive -> Icons.Outlined.Terminal
                            else -> Icons.Outlined.CheckCircle
                        },
                        contentDescription = null,
                        tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (secondaryProgressText != null) {
                            Text(
                                text = secondaryProgressText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isError) MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (run != null && run.steerCount > 0 && isLive) {
                        Text(
                            text = "已引导 ${run.steerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (showCheckStatus && !checkingStatus) {
                        TextButton(
                            onClick = {
                                checkingStatus = true
                                scope.launch {
                                    val res = engine.reconcileChatStatus(execution.chatId)
                                    reconcileNote = when (res?.status) {
                                        com.kiyori.capability.engines.ReconcileStatus.STILL_RUNNING -> "Codex 仍在运行中"
                                        com.kiyori.capability.engines.ReconcileStatus.COMPLETED_RECONCILED -> "远端回合已结束"
                                        com.kiyori.capability.engines.ReconcileStatus.INTERRUPTED_RECONCILED -> "远端回合已中断"
                                        com.kiyori.capability.engines.ReconcileStatus.FAILED_RECONCILED -> "远端回合失败 (${res.terminalCode ?: "FAILED"})"
                                        else -> "状态待核对 (${res?.terminalCode ?: "UNKNOWN"})"
                                    }
                                    checkingStatus = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text("检查状态", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (run?.queued == true || showStalledStop) {
                        TextButton(
                            onClick = {
                                scope.launch { engine.externalTurnRunner.interrupt(execution.chatId, expectedRun = run?.runId) }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Icon(Icons.Outlined.Stop, null, Modifier.size(14.dp))
                            Text(if (run?.queued == true) "取消" else "停止", Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    } else if (isError && run?.phase != EngineRunPhase.UNCERTAIN) {
                        IconButton(
                            onClick = { engine.externalTurnRunner.dismissTerminalActivity(execution.chatId) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "关闭提示",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // 2. Pinned Codex Protocol Approval Card
        if (pendingProtocol != null) {
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.GppMaybe, null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Codex 请求执行授权", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = pendingProtocol.summary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(onClick = { activeProtocolApproval = pendingProtocol }) {
                        Text("审查")
                    }
                }
            }
        }

        // 3. Inline Kiyori Host Tool Confirmation Card (zero overlay permission needed!)
        confirmation?.takeIf { it.chatId == execution.chatId }?.let { item ->
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(item.name, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.billing != null) {
                        Text(
                            text = stringResource(R.string.ex_cost, item.billing, CodexImageGeneration.MODEL),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = item.preview,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { engine.tools.decideChoice(item.id, ToolDecisionChoice.DENY) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("拒绝", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (item.allowSessionApprove) {
                            FilledTonalButton(
                                onClick = { engine.tools.decideChoice(item.id, ToolDecisionChoice.ALLOW_SESSION) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("会话允许", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Button(
                            onClick = { engine.tools.decideChoice(item.id, ToolDecisionChoice.ALLOW_ONCE) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (item.billing != null) "确认扣费" else "允许", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    // Full bottom sheet for Codex protocol approval inspection
    EngineApprovalSheet(
        request = activeProtocolApproval?.takeIf { pendingProtocol?.rpcId == it.rpcId },
        onDismiss = { activeProtocolApproval = null },
        onDecide = { req, decision ->
            activeProtocolApproval = null
            scope.launch {
                engine.externalTurnRunner.submitApprovalDecision(execution.chatId, req, decision)
            }
        },
    )
}

@Composable
internal fun ToolAccessPanel(
    execution: ConversationExecution,
    epoch: Long,
    access: ToolAccess,
    update: (ToolAccess) -> Unit,
) {
    val context = LocalContext.current
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    val proposals by engine.patchProposalRepository.allProposals.collectAsStateWithLifecycle()
    val hasReview = proposals.any { it.chatId == execution.chatId && it.state == PatchProposalState.PENDING_REVIEW }
    if (hasReview) {
        HorizontalDivider()
        ReviewPanel(engine, execution.chatId)
    }
    ImageGalleryStrip(engine, execution.chatId)
}

@Composable
private fun ReviewPanel(engine: EngineAssembly, id: String) {
    val repo = engine.patchProposalRepository
    val all by repo.allProposals.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    all.filter { it.chatId == id && it.state in setOf(PatchProposalState.APPLIED, PatchProposalState.PENDING_REVIEW) }
        .forEach { proposal ->
            key(proposal.proposalId) {
                var busy by remember { mutableStateOf(false) }
                var expanded by remember { mutableStateOf(false) }
                TextButton(onClick = { expanded = !expanded }) {
                    Text("${proposal.relativePath}   +${proposal.addedLines}  −${proposal.removedLines}")
                }
                if (expanded) {
                    Text(proposal.explanation)
                    val boundedPreview = remember(proposal.proposalId, proposal.updatedAtMillis) {
                        com.kiyori.feature.chat.details.extractBoundedDiffPreview(
                            proposal.unifiedDiff,
                            maxLines = 60,
                            maxChars = 8192,
                        )
                    }
                    Text(
                        boundedPreview,
                        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val applied = proposal.state == PatchProposalState.APPLIED
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!applied) TextButton(enabled = !busy, onClick = { repo.reject(proposal.proposalId) }) {
                            Text(stringResource(R.string.ex_deny))
                        }
                        Button(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                val result = repo.let {
                                    if (applied) it.undoApplied(proposal.proposalId) else it.approveAndApply(
                                        proposal.proposalId, proposal.baseDigest, proposal.targetDigest, proposal.grantEpoch,
                                    )
                                }
                                busy = false
                                Toast.makeText(
                                    context,
                                    if (result is WritebackResult.Applied) R.string.ex_done else R.string.ex_conflict,
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }) {
                            Text(
                                if (applied) {
                                    if (proposal.isCreate) "撤销创建" else "恢复上一版本"
                                } else {
                                    stringResource(R.string.ex_write)
                                },
                            )
                        }
                    }
                }
            }
        }
}

@Composable
private fun ImageGalleryStrip(engine: EngineAssembly, id: String) {
    val context = LocalContext.current
    val images = engine.tools.images
    val revision by images.revision.collectAsStateWithLifecycle()
    val gallery by produceState<List<File>>(emptyList(), id, revision) {
        value = withContext(Dispatchers.IO) { images.gallery(id) }
    }
    if (gallery.isEmpty()) return
    var index by remember(gallery) { mutableIntStateOf(0) }
    val file = gallery.getOrNull(index) ?: return
    val preview by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }
    }
    HorizontalDivider()
    Text(stringResource(R.string.ex_images), style = MaterialTheme.typography.titleSmall)
    preview?.let { Image(it.asImageBitmap(), stringResource(R.string.ex_images), Modifier.fillMaxWidth().heightIn(max = 260.dp)) }
    val scope = rememberCoroutineScope()
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) R.string.ex_done else R.string.ex_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = index > 0, onClick = { index-- }) { Text("‹") }
        Text("${index + 1} / ${gallery.size}")
        TextButton(enabled = index < gallery.lastIndex, onClick = { index++ }) { Text("›") }
        TextButton(onClick = { save.launch("Kiyori.png") }) { Text(stringResource(R.string.ex_export)) }
    }
}
