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
internal fun ConversationActivity(
    execution: ConversationExecution?,
    showInputProcessingStatus: Boolean = true,
) {
    if (execution == null || !execution.usesHostedRunner) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    val confirmation by engine.tools.confirmation.collectAsStateWithLifecycle()
    val all by engine.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val run = all[execution.chatId]
    val proposals by engine.patchProposalRepository.allProposals.collectAsStateWithLifecycle()
    val pendingPatchCount = proposals.count { it.chatId == execution.chatId && it.state == PatchProposalState.PENDING_REVIEW }

    var activeProtocolApproval by remember(execution.chatId) { mutableStateOf<PendingRequestRef?>(null) }
    val pendingProtocols = run?.pendingApprovals?.ifEmpty { listOfNotNull(run.pendingApproval) }.orEmpty()
    val pendingProtocol = pendingProtocols.firstOrNull()
    val hostConfirmationForChat = confirmation?.takeIf { it.chatId == execution.chatId }

    var isForeground by remember { mutableStateOf(true) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        isForeground = true
        onPauseOrDispose { isForeground = false }
    }

    val stallClock = remember(run?.runId) { StallClockAccumulator() }
    var nowMonotonicMillis by remember(run?.runId) {
        mutableLongStateOf(android.os.SystemClock.elapsedRealtime())
    }
    var checkingStatus by remember(run?.runId) { mutableStateOf(false) }
    var reconcileNote by remember(run?.runId) { mutableStateOf<String?>(null) }

    val progressMarker = run?.lastMeaningfulProgressElapsedMs ?: 0L
    val baseCheckProjection = ConversationStatusProjection.project(
        run = run,
        hostConfirmation = hostConfirmationForChat,
        pendingPatchCount = pendingPatchCount,
        showInputProcessingStatus = showInputProcessingStatus,
        nowMonotonicMillis = nowMonotonicMillis,
        isForeground = isForeground,
        reconcileNote = reconcileNote,
    )
    val activeElapsedMs = if (run != null) {
        stallClock.sample(
            progressMarker = progressMarker,
            nowMonoMillis = nowMonotonicMillis,
            ticking = baseCheckProjection.shouldTickStallClock,
        )
    } else 0L

    // S11: Do NOT restart coroutine on every token delta; tick steadily only while shouldTickStallClock is true.
    LaunchedEffect(run?.runId, baseCheckProjection.shouldTickStallClock) {
        if (!baseCheckProjection.shouldTickStallClock) {
            nowMonotonicMillis = android.os.SystemClock.elapsedRealtime()
            return@LaunchedEffect
        }
        while (true) {
            nowMonotonicMillis = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000L)
        }
    }

    val errorLimitText = stringResource(R.string.ex_limit)
    val errorHostUpdateText = stringResource(R.string.ex_host_update)
    val errorManagedLoginText = stringResource(R.string.codex_managed_login_required)
    val errorModelMissingText = stringResource(R.string.ex_model_missing)
    val errorEngineHintText = stringResource(R.string.ex_engine_hint)
    val errorAccountText = stringResource(R.string.ex_account)
    val errorUnavailableText = stringResource(R.string.ex_unavailable)
    val errorFailedText = stringResource(R.string.engine_failed)
    val pendingPatchesText = if (pendingPatchCount > 0) stringResource(R.string.ex_pending, pendingPatchCount) else ""

    val projection = ConversationStatusProjection.project(
        run = run,
        hostConfirmation = hostConfirmationForChat,
        pendingPatchCount = pendingPatchCount,
        showInputProcessingStatus = showInputProcessingStatus,
        nowMonotonicMillis = nowMonotonicMillis,
        isForeground = isForeground,
        reconcileNote = reconcileNote,
        accumulatedActiveMillisOverride = activeElapsedMs,
        errorTextResolver = { code ->
            when (code) {
                "USAGE_LIMIT" -> errorLimitText
                "CODE_HOST_FAILED" -> errorHostUpdateText
                "CODEX_MANAGED_SIGN_IN_REQUIRED" -> errorManagedLoginText
                "CODEX_MODEL_CHANGED" -> errorModelMissingText
                "CODEX_UPDATE_REQUIRED" -> errorEngineHintText
                "CODEX_AUTH_FAILED" -> errorAccountText
                "USAGE_STORAGE_FAILED" -> errorUnavailableText
                "CODEX_IDLE_STALL_TIMEOUT" -> ConversationStatusProjection.defaultErrorText(code)
                "CODEX_PIPE_DISCONNECTED", "TOOL_REPLY_FLUSH_FAILED" -> "连接中断 · 写入结果待核对"
                "CODEX_RUNTIME_BUSY" -> "另一场运行时任务正在执行，请稍候"
                "TOOL_DECLARATION_CHANGED" -> "当前对话的工具连接声明已变化，请新建对话后再使用新增工具。"
                else -> if (execution.isAntigravity) ConversationStatusProjection.defaultErrorText(code)
                    else "$errorFailedText ($code)"
            }
        },
        pendingPatchTextResolver = { pendingPatchesText },
    )
    val strip = projection.strip

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Single unified status row above the composer (delivered files live on assistant messages & workbench/changes).
        if (strip != null) {
            val isError = strip.isError
            Surface(
                shape = KiyoriUiShapes.control,
                color = when (strip.tone) {
                    StatusStripTone.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    StatusStripTone.WARNING -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    StatusStripTone.ACTIVE, StatusStripTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHigh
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
                            strip.isQueued -> Icons.Outlined.HourglassTop
                            strip.isApprovalWaiting -> Icons.Outlined.GppMaybe
                            strip.isLive -> Icons.Outlined.Terminal
                            else -> Icons.Outlined.CheckCircle
                        },
                        contentDescription = null,
                        tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strip.primaryText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (strip.secondaryText != null) {
                            Text(
                                text = strip.secondaryText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isError) MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (strip.steerCount > 0 && strip.isLive) {
                        Text(
                            text = "已引导 ${strip.steerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (strip.showCheckStatus && !checkingStatus) {
                        TextButton(
                            onClick = {
                                val targetRunId = run?.runId
                                checkingStatus = true
                                scope.launch {
                                    try {
                                        val res = engine.reconcileChatStatus(execution.chatId, expectedRunId = targetRunId)
                                        if (targetRunId != null && res != null && res.runId != targetRunId) return@launch
                                        val label = when (run?.engineId) {
                                            "antigravity" -> "Antigravity"
                                            "deepseek-harness" -> "DeepSeek Harness"
                                            "codex", null, "" -> "Codex"
                                            else -> run.engineId
                                        }
                                        reconcileNote = when (res?.status) {
                                            com.kiyori.capability.engines.ReconcileStatus.STILL_RUNNING -> "$label 仍在运行中"
                                            com.kiyori.capability.engines.ReconcileStatus.COMPLETED_RECONCILED -> "远端回合已结束，原消息已核对"
                                            com.kiyori.capability.engines.ReconcileStatus.INTERRUPTED_RECONCILED -> "远端回合已中断"
                                            com.kiyori.capability.engines.ReconcileStatus.FAILED_RECONCILED -> "远端回合失败 (${res.terminalCode ?: "FAILED"})"
                                            else -> "状态待核对 (${res?.terminalCode ?: "UNKNOWN"})"
                                        }
                                    } finally {
                                        checkingStatus = false
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text("检查状态", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (strip.showStopAction) {
                        TextButton(
                            onClick = {
                                scope.launch { engine.externalTurnRunner.interrupt(execution.chatId, expectedRun = run?.runId) }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Icon(Icons.Outlined.Stop, null, Modifier.size(14.dp))
                            Text(strip.stopActionLabel, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    } else if (strip.showDismissAction) {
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

        // 2. Pinned Codex Protocol Interaction Card (supports queued 1/N prompts, S05 / P03)
        if (pendingProtocol != null) {
            val queueBadge = if (pendingProtocols.size > 1) " · 1/${pendingProtocols.size}" else ""
            val cardHeadline = when (pendingProtocol.payload) {
                is com.kiyori.capability.engines.InteractionPayload.UserInputRequest -> "需要你回答$queueBadge"
                is com.kiyori.capability.engines.InteractionPayload.McpElicitationRequest -> "MCP 服务请求补充信息$queueBadge"
                else -> "需要你处理$queueBadge"
            }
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
                        Text(cardHeadline, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = pendingProtocol.summary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(onClick = { activeProtocolApproval = pendingProtocol }) {
                        Text("继续处理")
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

    // Full bottom sheet for typed Codex protocol interactions bound by FULL request identity (S05 / P02)
    val matchedSheetRequest = activeProtocolApproval?.let { target ->
        pendingProtocols.firstOrNull {
            it.rpcId == target.rpcId &&
                it.hostEpoch == target.hostEpoch &&
                it.sessionInstanceId == target.sessionInstanceId &&
                it.requestDigest == target.requestDigest
        }
    }
    EngineApprovalSheet(
        request = matchedSheetRequest,
        queueIndex = 1,
        queueTotal = pendingProtocols.size.coerceAtLeast(1),
        onDismiss = { activeProtocolApproval = null },
        onDecide = { req, decision ->
            activeProtocolApproval = null
            scope.launch {
                engine.externalTurnRunner.submitApprovalDecision(execution.chatId, req, decision)
            }
        },
        onSubmitAnswer = { req, answer ->
            activeProtocolApproval = null
            scope.launch {
                engine.externalTurnRunner.submitInteractionAnswer(execution.chatId, req, answer)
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
