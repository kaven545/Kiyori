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

    var activeProtocolApproval by remember { mutableStateOf<PendingRequestRef?>(null) }
    val pendingProtocol = run?.pendingApproval

    // 1. Live compact status strip (only when actively running, queued, erroring, or having pending patches)
    val latestActiveItem = run?.items?.lastOrNull { it.kind != EngineItemKind.AGENT_MESSAGE }
    val isLive = run != null && !run.phase.isTerminal
    val statusText = when {
        run?.queued == true -> stringResource(R.string.ex_queued)
        run?.stopping == true -> stringResource(R.string.kiyori_engines_activity_stopping)
        run?.phase == EngineRunPhase.WAITING_APPROVAL -> "Codex 等待你的审批…"
        isLive && latestActiveItem != null -> when (latestActiveItem.kind) {
            EngineItemKind.IMAGE_GENERATION -> if (latestActiveItem.toolName == "codex_image_view") "正在查看图片" else "正在生成图片"
            EngineItemKind.WEB_SEARCH -> "联网搜索 · ${latestActiveItem.summary}"
            EngineItemKind.COMMAND_EXECUTION -> "代码执行 · ${latestActiveItem.summary}"
            EngineItemKind.DYNAMIC_TOOL -> "调用 Kiyori 工具 · ${latestActiveItem.toolName ?: latestActiveItem.summary}"
            EngineItemKind.AUTO_APPROVAL_REVIEW -> "智能审阅 · ${latestActiveItem.summary}"
            EngineItemKind.REASONING_SUMMARY -> "深度思考中…"
            else -> "Codex · ${latestActiveItem.summary}"
        }
        isLive && run?.reasoningPreview?.isNotBlank() == true -> "思考中 · ${run.reasoningPreview.lineSequence().lastOrNull().orEmpty().take(48)}"
        isLive -> "Codex 正在执行…"
        run?.errorCode == "USAGE_LIMIT" -> stringResource(R.string.ex_limit)
        run?.errorCode == "CODE_HOST_FAILED" -> stringResource(R.string.ex_host_update)
        run?.errorCode == "CODEX_MANAGED_SIGN_IN_REQUIRED" -> stringResource(R.string.codex_managed_login_required)
        run?.errorCode == "CODEX_MODEL_CHANGED" -> stringResource(R.string.ex_model_missing)
        run?.errorCode == "CODEX_UPDATE_REQUIRED" -> stringResource(R.string.ex_engine_hint)
        run?.errorCode == "CODEX_AUTH_FAILED" -> stringResource(R.string.ex_account)
        run?.errorCode == "USAGE_STORAGE_FAILED" -> stringResource(R.string.ex_unavailable)
        run?.errorCode == "CODEX_PIPE_DISCONNECTED" -> "Codex 运行连接已断开，请重试"
        run?.errorCode == "CODEX_RUNTIME_BUSY" -> "另一场 Codex 任务正在运行，请稍候"
        run?.errorCode != null -> "${stringResource(R.string.engine_failed)} (${run.errorCode})"
        pendingPatchCount > 0 -> stringResource(R.string.ex_pending, pendingPatchCount)
        else -> null
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (statusText != null) {
            val isError = run?.errorCode != null && !isLive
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
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (run != null && run.steerCount > 0 && isLive) {
                        Text(
                            text = "已引导 ${run.steerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (run?.queued == true) {
                        TextButton(
                            onClick = {
                                scope.launch { engine.externalTurnRunner.interrupt(execution.chatId, expectedRun = run.runId) }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 28.dp),
                        ) {
                            Icon(Icons.Outlined.Stop, null, Modifier.size(14.dp))
                            Text("取消", Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    } else if (isError) {
                        IconButton(
                            onClick = { engine.externalTurnRunner.dismissTerminalActivity(execution.chatId) },
                            modifier = Modifier.size(28.dp),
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
                    Text(
                        proposal.unifiedDiff,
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
                                val result = withContext(Dispatchers.IO) {
                                    if (applied) repo.undoApplied(proposal.proposalId) else repo.approveAndApply(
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
                        }) { Text(stringResource(if (applied) R.string.ex_undo else R.string.ex_write)) }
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
