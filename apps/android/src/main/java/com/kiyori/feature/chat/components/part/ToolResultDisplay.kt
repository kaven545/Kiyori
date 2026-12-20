package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.kiyori.runtime.extensions.plugins.memory.MemoryToolPresentation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.platform.util.SmokeAssessment
import com.kiyori.runtime.extensions.plugins.visualanswer.ToolPreview
import org.json.JSONArray
import org.json.JSONObject
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.components.compactDialogHeightWhenShort
import com.kiyori.feature.chat.components.rememberCompactDialogMetrics
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.ui.common.markdown.PooledImageRenderer

/** 工具执行结果显示组件 简洁风格，显示工具执行结果，无边框，与CompactToolDisplay风格一致 通过缩进和特殊图标区分工具调用和执行结果 支持点击查看详细内容 */
@Composable
fun ToolResultDisplay(
        toolName: String,
        result: String,
        isSuccess: Boolean = true,
        onCopyResult: () -> Unit = {},
        modifier: Modifier = Modifier,
        enableDialog: Boolean = true,
        status: ToolStepStatus = if (isSuccess) ToolStepStatus.SUCCESS else ToolStepStatus.FAILED,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val resourceConfiguration = LocalConfiguration.current
    val hasContent = result.isNotBlank()

    // 弹窗状态
    var showDetailDialog by remember { mutableStateOf(false) }

    // 显示详细内容的抽屉 - 统一复用 L2 ToolExecutionInspectorDrawer（后台线程异步格式化 JSON，修复 BUG-07）
    if (showDetailDialog && enableDialog) {
        ToolExecutionInspectorDrawer(
            title = MemoryToolPresentation.title(toolName)?.let { stringResource(it) }
                ?: ToolCallPairingResolver.resolveHumanToolTitle(toolName),
            rawToolName = toolName,
            status = status,
            parsedParams = emptyList(),
            rawParamsText = "",
            resultText = result,
            rawXmlText = "",
            onDismiss = { showDetailDialog = false },
        )
    }

    val assessment = remember(toolName, status, result) {
        if (status == ToolStepStatus.SUCCESS) SmokeAssessment.parse(toolName, result) else null
    }
    val label = when (status) {
        ToolStepStatus.RUNNING -> localizedResources.getString(R.string.tool_status_running)
        ToolStepStatus.UNKNOWN -> localizedResources.getString(R.string.tool_status_unknown)
        else -> assessment?.label()
    }
    if (label != null) {
        Row(
            modifier = modifier.fillMaxWidth()
                .clickable(enabled = hasContent && enableDialog) { showDetailDialog = true }
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$toolName · $label",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = if (assessment?.failed == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasContent) {
                IconButton(onClick = {
                    context.copyPlainTextToClipboard("Kiyori tool result", result)
                    onCopyResult()
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = localizedResources.getString(R.string.copy))
                }
            }
        }
        return
    }

    val summaryText =
        if (hasContent) {
            remember(result) { ToolPreview.compact(result, 200) }
        } else if (isSuccess) {
            localizedResources.getString(R.string.execution_success)
        } else {
            localizedResources.getString(R.string.execution_failed)
        }
    val semanticDescription = remember(toolName, summaryText, isSuccess, resourceConfiguration) {
        val resultLabel = localizedResources.getString(R.string.tool_execution_result)
        val statusLabel =
            if (isSuccess) localizedResources.getString(R.string.success) else localizedResources.getString(R.string.failed)
        "$resultLabel: $toolName, $statusLabel, $summaryText"
    }

    val imageIds = remember(result) { MediaLinkParser.extractImageLinkIds(result) }
    Column(modifier = modifier.fillMaxWidth()) {
        CanvasToolResultRow(
            summary = summaryText,
            isSuccess = isSuccess,
            semanticDescription = semanticDescription,
            emphasizeSummary = !hasContent,
            onClick =
                if (hasContent && enableDialog) {
                    { showDetailDialog = true }
                } else {
                    null
                },
            onCopyClick =
                if (hasContent) {
                    {
                        context.copyPlainTextToClipboard("Kiyori tool result", result)
                        onCopyResult()
                    }
                } else {
                    null
                },
        )
        // 图片作为原工具结果的可视投影；详情和复制继续保留完整原文与错误。
        imageIds.forEach { imageId ->
            key(imageId) {
                PooledImageRenderer(imageId = imageId, enableDialogs = enableDialog)
            }
        }
    }
}

/** 工具结果详情弹窗 美观的弹窗显示完整的工具执行结果 */
@Composable
private fun ToolResultDetailDialog(
        toolName: String,
        result: String,
        isSuccess: Boolean,
        onDismiss: () -> Unit,
        onCopy: () -> Unit
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val dialogMetrics = rememberCompactDialogMetrics()
    val resultMaxHeight = if (dialogMetrics.isCompactHeight) 160.dp else 300.dp
    val cardModifier =
            Modifier.fillMaxWidth().padding(16.dp).compactDialogHeightWhenShort(dialogMetrics)
    Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Card(
                modifier = cardModifier,
                shape = KiyoriUiShapes.card,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // 标题栏
                Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                ) {
                    // 状态图标
                    Icon(
                            imageVector =
                                    if (isSuccess) Icons.Default.Check else Icons.Outlined.Close,
                            contentDescription = if (isSuccess) localizedResources.getString(R.string.success) else localizedResources.getString(R.string.failed),
                            tint =
                                    if (isSuccess) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    // 工具名称
                    Text(
                            text = "$toolName ${if (isSuccess) localizedResources.getString(R.string.execution_success) else localizedResources.getString(R.string.execution_failed)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    // 复制按钮
                    IconButton(onClick = onCopy) {
                        Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = localizedResources.getString(R.string.copy_result),
                                tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 分隔线
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Spacer(modifier = Modifier.height(16.dp))

                // 结果内容（自动识别 JSON 并美化缩进，同时保留原文复制）
                val (formattedResult, isPrettyJson) =
                    remember(result) {
                        val trimmed = result.trim()
                        val pretty =
                            when {
                                trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).toString(2) }.getOrNull()
                                trimmed.startsWith("[") -> runCatching { JSONArray(trimmed).toString(2) }.getOrNull()
                                else -> null
                            }
                        if (pretty != null) pretty to true else result to false
                    }
                Box(
                        modifier =
                                Modifier.fillMaxWidth()
                                        .heightIn(min = 50.dp, max = resultMaxHeight)
                                        .verticalScroll(rememberScrollState())
                                        .background(
                                                color =
                                                        if (isSuccess)
                                                                MaterialTheme.colorScheme
                                                                        .surfaceVariant.copy(
                                                                        alpha = 0.5f
                                                                )
                                                        else
                                                                MaterialTheme.colorScheme
                                                                        .errorContainer.copy(
                                                                        alpha = 0.2f
                                                                ),
                                                shape = KiyoriUiShapes.small
                                        )
                                        .padding(12.dp)
                ) {
                    Text(
                            text = formattedResult,
                            style =
                                    if (isPrettyJson) {
                                        MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                            color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 关闭按钮
                Button(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.End),
                        colors =
                                ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary
                                )
                ) { Text(localizedResources.getString(R.string.close)) }
            }
        }
    }
}
