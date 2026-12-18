package com.kiyori.feature.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageTokenStatistics
import com.ai.assistance.operit.data.model.messageTokenStatistics
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Upgraded Material 3 bottom sheet for message diagnostics (model, provider, timing,
 * visual token breakdown bar, and one-tap Copy Diagnostics).
 */
@Composable
fun MessageInfoDialog(
    message: ChatMessage,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.message_info_unavailable)
    val dateFormatter = remember {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    }
    val displaySender =
        when (message.sender) {
            "user" -> stringResource(R.string.message_role_user)
            "ai" -> "AI"
            else -> message.sender
        }
    val tokenStats = remember(message) { message.messageTokenStatistics() }
    val cleanCharCount = remember(message.content) { cleanMessageContentForCopy(message.content).length }
    var copiedDiagnostics by remember { mutableStateOf(false) }

    LaunchedEffect(copiedDiagnostics) {
        if (copiedDiagnostics) {
            delay(1500)
            copiedDiagnostics = false
        }
    }

    fun formatTimestamp(value: Long): String {
        return if (value > 0L) dateFormatter.format(Date(value)) else unavailable
    }

    fun formatDuration(value: Long): String {
        return if (value > 0L) {
            if (value >= 1000L) {
                String.format(Locale.getDefault(), "%.2f s (%d ms)", value / 1000.0, value)
            } else {
                "$value ms"
            }
        } else {
            "0 ms"
        }
    }

    val diagnosticsText =
        remember(message, tokenStats, cleanCharCount, displaySender) {
            buildString {
                appendLine("Sender: $displaySender (${message.roleName.ifBlank { "-" }})")
                appendLine("Provider: ${message.provider.ifBlank { "-" }} | Model: ${message.modelName.ifBlank { "-" }}")
                appendLine("Variant: ${message.selectedVariantIndex + 1}/${message.variantCount.coerceAtLeast(1)} | Chars: $cleanCharCount")
                appendLine("Wait: ${formatDuration(message.waitDurationMs)} | Output: ${formatDuration(message.outputDurationMs)}")
                appendLine(
                    "Tokens: input=${tokenStats.input ?: "-"}, output=${tokenStats.output ?: "-"}, cached=${tokenStats.cached ?: "-"}, reasoning=${message.providerReasoningTokens.takeIf { it > 0L } ?: "-"}, estimated=${tokenStats.estimated}",
                )
                append("Timestamp: ${formatTimestamp(message.timestamp)}")
            }
        }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.62f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.message_info_title),
            onClose = dismissDrawer,
            compact = true,
            headerAction = {
                IconButton(
                    onClick = {
                        context.copyPlainTextToClipboard("Kiyori message diagnostics", diagnosticsText)
                        copiedDiagnostics = true
                    },
                ) {
                    Icon(
                        imageVector = if (copiedDiagnostics) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.chat_copy_diagnostics),
                        tint =
                            if (copiedDiagnostics) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MessageInfoCard {
                        MessageInfoTwoColumnRow(
                            leftLabel = stringResource(R.string.message_info_sender),
                            leftValue = displaySender,
                            rightLabel = stringResource(R.string.message_info_role_name),
                            rightValue = message.roleName.ifBlank { unavailable },
                        )
                        MessageInfoTwoColumnRow(
                            leftLabel = stringResource(R.string.message_info_provider),
                            leftValue = message.provider.ifBlank { unavailable },
                            rightLabel = stringResource(R.string.message_info_model_name),
                            rightValue = message.modelName.ifBlank { unavailable },
                        )
                        MessageInfoTwoColumnRow(
                            leftLabel = stringResource(R.string.message_info_char_count),
                            leftValue = stringResource(R.string.chat_copy_sheet_char_count, cleanCharCount),
                            rightLabel = stringResource(R.string.message_info_variant),
                            rightValue =
                                if (message.variantCount > 1) {
                                    stringResource(
                                        R.string.chat_message_variant_counter,
                                        message.selectedVariantIndex + 1,
                                        message.variantCount,
                                    )
                                } else {
                                    "1/1"
                                },
                        )
                    }

                    MessageInfoCard {
                        MessageInfoTwoColumnRow(
                            leftLabel = stringResource(R.string.message_info_message_time),
                            leftValue = formatTimestamp(message.timestamp),
                            rightLabel = stringResource(R.string.message_info_sent_at),
                            rightValue = formatTimestamp(message.sentAt),
                        )
                        MessageInfoTwoColumnRow(
                            leftLabel = stringResource(R.string.message_info_wait_duration),
                            leftValue = formatDuration(message.waitDurationMs),
                            rightLabel = stringResource(R.string.message_info_output_duration),
                            rightValue = formatDuration(message.outputDurationMs),
                        )
                    }

                    MessageInfoCard {
                        MessageInfoTokenRow(
                            statistics = tokenStats,
                            reasoningTokens = message.providerReasoningTokens.takeIf { it > 0L },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageInfoCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun MessageInfoTwoColumnRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = leftValue,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = rightValue,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MessageInfoTokenRow(
    statistics: MessageTokenStatistics,
    reasoningTokens: Long?,
) {
    val unavailable = stringResource(R.string.chat_stats_unavailable)
    val cachedVal = (statistics.cached ?: 0L).coerceAtLeast(0L)
    val inputTotal = (statistics.input ?: 0L).coerceAtLeast(0L)
    val uncachedInput = (inputTotal - cachedVal).coerceAtLeast(0L)
    val outputVal = (statistics.output ?: 0L).coerceAtLeast(0L)
    val barTotal = cachedVal + uncachedInput + outputVal

    val cachedColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val inputColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
    val outputColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.PURPLE)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.message_info_token_summary),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            statistics.total?.let { total ->
                Text(
                    text = "$total",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (barTotal > 0L) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (cachedVal > 0L) {
                    Box(
                        modifier = Modifier
                            .weight(cachedVal.toFloat() / barTotal.toFloat())
                            .fillMaxHeight()
                            .background(cachedColor),
                    )
                }
                if (uncachedInput > 0L) {
                    Box(
                        modifier = Modifier
                            .weight(uncachedInput.toFloat() / barTotal.toFloat())
                            .fillMaxHeight()
                            .background(inputColor),
                    )
                }
                if (outputVal > 0L) {
                    Box(
                        modifier = Modifier
                            .weight(outputVal.toFloat() / barTotal.toFloat())
                            .fillMaxHeight()
                            .background(outputColor),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TokenLegendDot(
                color = inputColor,
                label = stringResource(R.string.message_info_token_input_short),
                value = statistics.input?.toString() ?: unavailable,
            )
            TokenLegendDot(
                color = outputColor,
                label = stringResource(R.string.message_info_token_output_short),
                value = statistics.output?.toString() ?: unavailable,
            )
            TokenLegendDot(
                color = cachedColor,
                label = stringResource(R.string.message_info_token_cached_short),
                value = statistics.cached?.toString() ?: unavailable,
            )
        }

        if (reasoningTokens != null && reasoningTokens > 0L) {
            Text(
                text = "Reasoning: $reasoningTokens",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (statistics.estimated) {
            Text(
                text = stringResource(R.string.chat_stats_local_estimate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TokenLegendDot(
    color: Color,
    label: String,
    value: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = "$label $value",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
