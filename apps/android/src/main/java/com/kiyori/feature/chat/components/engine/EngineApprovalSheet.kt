package com.kiyori.feature.chat.components.engine

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.InteractionAnswer
import com.kiyori.capability.engines.InteractionPayload
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.UserDecision
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField

/**
 * Typed interactive bottom sheet for Codex protocol approvals, permissions, user-input questions,
 * and MCP elicitation forms (S05 / §5 / P01–P06).
 *
 * Guarantees:
 * - Strictly bound to full request identity `(sessionInstanceId, hostEpoch, threadId, turnId, rpcId, digest)`.
 * - Dismissing / swiping down ONLY collapses the sheet (keeps status strip "继续处理"); never sends decline.
 * - Secret inputs (`isSecret = true`) stay strictly in transient in-memory state (never SavedState/logs/clipboard).
 * - Technical protocol identifiers (`requestKind`, `hostEpoch`, `rpcId`) are tucked inside an optional
 *   redacted diagnostics disclosure instead of cluttering primary copy.
 */
@Composable
fun EngineApprovalSheet(
    request: PendingRequestRef?,
    queueIndex: Int = 1,
    queueTotal: Int = 1,
    onDismiss: () -> Unit,
    onDecide: (PendingRequestRef, UserDecision) -> Unit,
    onSubmitAnswer: ((PendingRequestRef, InteractionAnswer) -> Unit)? = null,
) {
    if (request == null) return

    val context = LocalContext.current
    val requestIdentityKey = "${request.sessionInstanceId}|${request.hostEpoch}|${request.rpcId}|${request.requestDigest}"
    var submitted by remember(requestIdentityKey) { mutableStateOf(false) }
    var showDiagnostics by remember(requestIdentityKey) { mutableStateOf(false) }

    fun dispatch(answer: InteractionAnswer) {
        if (submitted) return
        submitted = true
        if (onSubmitAnswer != null) {
            onSubmitAnswer(request, answer)
        } else {
            val dec = (answer as? InteractionAnswer.Decision)?.decision ?: UserDecision.DECLINE
            onDecide(request, dec)
        }
    }

    val payload = request.payload
    val titleText = when (payload) {
        is InteractionPayload.CommandApproval -> "允许执行命令？"
        is InteractionPayload.FileChangeApproval ->
            if (payload.paths.isNotEmpty()) "允许修改 ${payload.paths.size} 个文件？" else "允许修改文件？"
        is InteractionPayload.PermissionsApproval -> "允许本次额外权限？"
        is InteractionPayload.UserInputRequest ->
            payload.questions.firstOrNull()?.header?.takeIf { it.isNotBlank() } ?: "需要你的回答"
        is InteractionPayload.McpElicitationRequest -> "${payload.serverName} 请求补充信息"
        null -> stringResource(R.string.kiyori_engines_approval_title)
    }

    KiyoriModalBottomDrawer(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        val mist = kiyoriMistBackdropColors()
        val attentionTone = KiyoriSemanticTone.ORANGE.resolveColors()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = attentionTone.container,
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = attentionTone.icon,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (queueTotal > 1) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = mist.pillFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    ) {
                        Text(
                            text = "$queueIndex/$queueTotal",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            when (payload) {
                is InteractionPayload.CommandApproval -> {
                    Text(
                        text = "Codex 请求在受控环境中运行以下命令，仅允许这一次，不会开启持久放行。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = KiyoriUiShapes.groupCard,
                        color = mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, attentionTone.icon.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(payload.command, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                            payload.cwd?.let {
                                Text("作用目录：$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            payload.reason?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = payload.allowOnceAvailable,
                        acceptLabel = "仅允许这一次",
                        onDecline = { dispatch(InteractionAnswer.Decision(UserDecision.DECLINE)) },
                        onAccept = { dispatch(InteractionAnswer.Decision(UserDecision.ACCEPT)) },
                    )
                }

                is InteractionPayload.FileChangeApproval -> {
                    Text(
                        text = "Codex 请求在${payload.scopeLabel}中改动文件（仅本轮有效；批准不代表手机文件已落盘）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = KiyoriUiShapes.groupCard,
                        color = mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, attentionTone.icon.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(payload.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (payload.paths.isEmpty()) {
                                Text("未提供文件清单", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text(
                                    text = payload.paths.joinToString("\n"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = payload.allowOnceAvailable,
                        acceptLabel = "仅允许这一次",
                        onDecline = { dispatch(InteractionAnswer.Decision(UserDecision.DECLINE)) },
                        onAccept = { dispatch(InteractionAnswer.Decision(UserDecision.ACCEPT)) },
                    )
                }

                is InteractionPayload.PermissionsApproval -> {
                    // Default UNCHECKED: user must explicitly opt in to each requested permission (P01).
                    val checkedKeys = remember(requestIdentityKey) { mutableStateMapOf<String, Boolean>() }
                    Text(
                        text = payload.reason ?: "Codex 请求本轮临时权限，请勾选你允许的项目（默认均不勾选，仅本轮有效）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = KiyoriUiShapes.groupCard,
                        color = mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (payload.requestedPermissions.isEmpty()) {
                                Text("未列出具体权限项", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                payload.requestedPermissions.forEach { opt ->
                                    val selected = checkedKeys[opt.key] == true
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable(enabled = !submitted) { checkedKeys[opt.key] = !selected }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Checkbox(
                                            checked = selected,
                                            enabled = !submitted,
                                            onCheckedChange = { checkedKeys[opt.key] = it },
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(opt.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            opt.description?.let {
                                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val granted = checkedKeys.filterValues { it }.keys
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = granted.isNotEmpty(),
                        acceptLabel = "允许已选权限",
                        onDecline = { dispatch(InteractionAnswer.PermissionsGrant(emptySet(), scope = "turn")) },
                        onAccept = { dispatch(InteractionAnswer.PermissionsGrant(granted.toSet(), scope = "turn")) },
                    )
                }

                is InteractionPayload.UserInputRequest -> {
                    // Transient in-memory state ONLY (never SavedState so secret inputs never persist, P05).
                    val selectedOptionByQ = remember(requestIdentityKey) { mutableStateMapOf<String, String>() }
                    val freeTextByQ = remember(requestIdentityKey) { mutableStateMapOf<String, String>() }
                    payload.questions.forEach { q ->
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(q.prompt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                if (q.options.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        q.options.forEach { opt ->
                                            val isSelected = selectedOptionByQ[q.id] == opt.label
                                            val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
                                            com.kiyori.ui.components.KiyoriGlassCard(
                                                modifier = Modifier.fillMaxWidth(),
                                                tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
                                                cornerRadius = 12.dp,
                                                containerColor = if (isSelected) {
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                } else {
                                                    mist.cardFill
                                                },
                                                borderColor = if (isSelected) MaterialTheme.colorScheme.primary else mist.cardHairline,
                                                onClick = if (!submitted) ({ selectedOptionByQ[q.id] = opt.label }) else null,
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        text = opt.label,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                    )
                                                    opt.description?.let {
                                                        Text(
                                                            text = it,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (q.allowFreeText) {
                                    KiyoriOutlinedTextField(
                                        value = freeTextByQ[q.id].orEmpty(),
                                        onValueChange = { freeTextByQ[q.id] = it },
                                        enabled = !submitted,
                                        label = { Text(if (q.options.isEmpty()) "输入回答" else "补充说明（可选）") },
                                        visualTransformation = if (q.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                                        singleLine = q.isSecret,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    val assembledAnswers = payload.questions.associate { q ->
                        val parts = buildList {
                            selectedOptionByQ[q.id]?.takeIf { it.isNotBlank() }?.let { add(it) }
                            freeTextByQ[q.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                        q.id to parts
                    }
                    val hasAnyAnswer = assembledAnswers.values.any { it.isNotEmpty() }
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = hasAnyAnswer,
                        acceptLabel = "继续",
                        declineLabel = "跳过 / 取消",
                        onDecline = { dispatch(InteractionAnswer.UserInputAnswers(emptyMap(), cancelled = true)) },
                        onAccept = { dispatch(InteractionAnswer.UserInputAnswers(assembledAnswers, cancelled = false)) },
                    )
                }

                is InteractionPayload.McpElicitationRequest -> {
                    val fieldValues = remember(requestIdentityKey) { mutableStateMapOf<String, String>() }
                    Text(
                        text = payload.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (payload.hasUnsupportedSchema) {
                        Text(
                            text = "该 MCP 请求包含暂不支持的表单结构，为保障安全已禁止提交字段。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (payload.mode == "url" && payload.url != null && payload.targetHost != null) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("目标域名：${payload.targetHost}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Text("请确认域名可信后再手动打开，Kiyori 不会自动跳转。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(payload.url)))
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("在浏览器中打开 ${payload.targetHost}")
                                }
                            }
                        }
                    } else if (payload.fields.isNotEmpty()) {
                        payload.fields.forEach { field ->
                            when (field.fieldType) {
                                "boolean" -> {
                                    val checked = fieldValues[field.name].equals("true", ignoreCase = true)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(field.label, style = MaterialTheme.typography.bodyMedium)
                                            field.description?.let {
                                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        com.kiyori.ui.components.KiyoriSwitch(
                                            checked = checked,
                                            enabled = !submitted,
                                            onCheckedChange = { fieldValues[field.name] = it.toString() },
                                        )
                                    }
                                }
                                "enum" -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(field.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        field.enumValues.forEach { ev ->
                                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                                label = ev,
                                                selected = fieldValues[field.name] == ev,
                                                enabled = !submitted,
                                                onClick = { fieldValues[field.name] = ev },
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    KiyoriOutlinedTextField(
                                        value = fieldValues[field.name].orEmpty(),
                                        onValueChange = { fieldValues[field.name] = it },
                                        enabled = !submitted,
                                        label = { Text(if (field.required) "${field.label} *" else field.label) },
                                        visualTransformation = if (field.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                                        singleLine = field.isSecret,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    val requiredSatisfied = !payload.hasUnsupportedSchema &&
                        payload.fields.filter { it.required }.all { !fieldValues[it.name].isNullOrBlank() }
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = requiredSatisfied,
                        acceptLabel = if (payload.mode == "url") "已完成授权" else "提交",
                        declineLabel = "拒绝",
                        onDecline = { dispatch(InteractionAnswer.McpElicitationDecision("decline")) },
                        onAccept = { dispatch(InteractionAnswer.McpElicitationDecision("accept", fieldValues.toMap())) },
                    )
                }

                null -> {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(request.summary, style = MaterialTheme.typography.bodyMedium)
                            if (request.affectedPaths.isNotEmpty()) {
                                Text(
                                    text = request.affectedPaths.joinToString("\n"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    DecisionRow(
                        enabled = !submitted,
                        allowAccept = UserDecision.ACCEPT.wireValue in request.availableDecisions,
                        acceptLabel = "仅允许这一次",
                        onDecline = { dispatch(InteractionAnswer.Decision(UserDecision.DECLINE)) },
                        onAccept = { dispatch(InteractionAnswer.Decision(UserDecision.ACCEPT)) },
                    )
                }
            }

            // Redacted technical details collapsed by default (§5 / §9).
            TextButton(
                onClick = { showDiagnostics = !showDiagnostics },
                modifier = Modifier.heightIn(min = 40.dp),
            ) {
                Text(if (showDiagnostics) "隐藏技术详情" else "查看技术详情", style = MaterialTheme.typography.labelMedium)
            }
            if (showDiagnostics) {
                Text(
                    text = "${request.requestKind} · Epoch #${request.hostEpoch} · RPC ${request.rpcId}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DecisionRow(
    enabled: Boolean,
    allowAccept: Boolean,
    acceptLabel: String,
    declineLabel: String = stringResource(R.string.kiyori_engines_approval_decline),
    onDecline: () -> Unit,
    onAccept: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onDecline,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        ) {
            Text(declineLabel)
        }
        if (allowAccept) {
            Button(
                onClick = onAccept,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Text(acceptLabel)
            }
        }
    }
}
