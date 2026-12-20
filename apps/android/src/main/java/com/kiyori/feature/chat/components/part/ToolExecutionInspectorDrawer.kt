package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.platform.util.SmokeAssessment
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * L2 Unified Tool Execution Inspector Drawer replacing legacy ToolResultDetailDialog &
 * ContentDetailDialog (fixes BUG-07 main-thread JSON freeze and adds Input / Output / Raw tabs).
 */
@Composable
internal fun ToolExecutionInspectorDrawer(
    title: String,
    rawToolName: String,
    status: ToolStepStatus,
    parsedParams: List<ParsedToolParam>,
    rawParamsText: String,
    resultText: String?,
    rawXmlText: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val hasInput = parsedParams.isNotEmpty() || rawParamsText.isNotBlank()
    val hasOutput = !resultText.isNullOrBlank()
    var selectedTab by remember(hasOutput, hasInput) {
        mutableIntStateOf(
            when {
                hasOutput -> 1
                hasInput -> 0
                else -> 2
            },
        )
    }
    var copiedFeedback by remember(selectedTab) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1500)
            copiedFeedback = false
        }
    }

    // 后台线程异步格式化 JSON，避免 100KB+ 工具结果在主线程阻塞 UI 掉帧（修复 BUG-07）。
    var formattedOutputLines by remember(resultText) { mutableStateOf<List<String>>(emptyList()) }
    var isPrettyJson by remember(resultText) { mutableStateOf(false) }
    var isFormattingOutput by remember(resultText) { mutableStateOf(hasOutput) }

    LaunchedEffect(resultText) {
        val raw = resultText.orEmpty()
        if (raw.isBlank()) {
            formattedOutputLines = emptyList()
            isPrettyJson = false
            isFormattingOutput = false
            return@LaunchedEffect
        }
        isFormattingOutput = true
        val (formatted, jsonDetected) =
            withContext(Dispatchers.Default) {
                formatJsonOrPlainText(raw)
            }
        formattedOutputLines = formatted.split('\n')
        isPrettyJson = jsonDetected
        isFormattingOutput = false
    }

    val currentTabCopyPayload =
        when (selectedTab) {
            0 -> rawParamsText.ifBlank { parsedParams.joinToString("\n") { "${it.name}: ${it.value}" } }
            1 -> resultText.orEmpty()
            else -> rawXmlText
        }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.72f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = title,
            onClose = dismissDrawer,
            compact = true,
            scrollableContent = false,
            headerAction = {
                if (currentTabCopyPayload.isNotBlank()) {
                    IconButton(
                        onClick = {
                            context.copyPlainTextToClipboard("Kiyori tool inspector", currentTabCopyPayload)
                            copiedFeedback = true
                        },
                    ) {
                        Icon(
                            imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.copy),
                            tint = if (copiedFeedback) colorScheme.primary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
        ) {
            // Subtitle row: raw identifier + status pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.extraSmall,
                    color = colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = rawToolName.ifBlank { "tool" },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                ToolInspectorStatusPill(status = status)
            }

            val assessment = remember(rawToolName, status, resultText) {
                if (status == ToolStepStatus.SUCCESS) SmokeAssessment.parse(rawToolName, resultText) else null
            }
            if (assessment != null) {
                Text(
                    text = assessment.label(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (assessment.failed) colorScheme.error else colorScheme.onSurfaceVariant,
                )
            }

            val requested = assessment?.framesRequested
            if (assessment != null && requested != null) {
                Text(
                    text = stringResource(R.string.trace_smoke_detail, assessment.framesRun, requested),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }

            // Segmented tabs: Input / Output / Raw XML
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text(stringResource(R.string.tool_inspector_tab_input)) },
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text(stringResource(R.string.tool_inspector_tab_output)) },
                )
                if (rawXmlText.isNotBlank()) {
                    FilterChip(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        label = { Text(stringResource(R.string.tool_inspector_tab_raw)) },
                    )
                }
            }

            // Bounded LazyColumn content area (smooth even for 1,000+ lines)
            val keyColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
            val stringColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
            val numberColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.ORANGE)
            val keywordColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.PURPLE)

            SelectionContainer(
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (selectedTab) {
                        0 -> {
                            if (parsedParams.isNotEmpty()) {
                                items(parsedParams, key = { "${it.name}-${it.value.hashCode()}" }) { param ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.control,
                                        color = colorScheme.surfaceContainerLow,
                                        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = param.name,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = colorScheme.primary,
                                            )
                                            Text(
                                                text = param.value.ifBlank { "—" },
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            } else if (rawParamsText.isNotBlank()) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.control,
                                        color = colorScheme.surfaceContainerLow,
                                    ) {
                                        Text(
                                            text = rawParamsText,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                            color = colorScheme.onSurface,
                                            modifier = Modifier.padding(12.dp),
                                        )
                                    }
                                }
                            } else {
                                item {
                                    Text(
                                        text = stringResource(R.string.tool_inspector_empty_input),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            }
                        }

                        1 -> {
                            if (isFormattingOutput) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.loading),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else if (formattedOutputLines.isEmpty()) {
                                item {
                                    Text(
                                        text = stringResource(R.string.tool_inspector_empty_output),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            } else {
                                // Chunk lines into 24-line blocks so SelectionContainer & LazyColumn stay silky smooth
                                val chunks = formattedOutputLines.chunked(24)
                                items(chunks.size) { chunkIdx ->
                                    val chunkText = chunks[chunkIdx].joinToString("\n")
                                    val rendered =
                                        if (isPrettyJson) {
                                            remember(chunkText, keyColor, stringColor, numberColor, keywordColor) {
                                                highlightJsonChunk(
                                                    text = chunkText,
                                                    keyColor = keyColor,
                                                    stringColor = stringColor,
                                                    numberColor = numberColor,
                                                    keywordColor = keywordColor,
                                                    defaultColor = colorScheme.onSurface,
                                                )
                                            }
                                        } else {
                                            AnnotatedString(chunkText)
                                        }
                                    Text(
                                        text = rendered,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = if (isPrettyJson) FontFamily.Monospace else FontFamily.Default,
                                        ),
                                        color = colorScheme.onSurface,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    color =
                                                        if (status == ToolStepStatus.FAILED) {
                                                            colorScheme.errorContainer.copy(alpha = 0.18f)
                                                        } else {
                                                            colorScheme.surfaceContainerLow
                                                        },
                                                    shape = KiyoriUiShapes.small,
                                                )
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }

                        else -> {
                            val rawChunks = rawXmlText.split('\n').chunked(30)
                            items(rawChunks.size) { idx ->
                                Text(
                                    text = rawChunks[idx].joinToString("\n"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colorScheme.onSurface,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .background(colorScheme.surfaceContainerLow, KiyoriUiShapes.small)
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ToolInspectorStatusPill(status: ToolStepStatus) {
    val colorScheme = MaterialTheme.colorScheme
    val successColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val (bg, fg, icon, labelRes) =
        when (status) {
            ToolStepStatus.SUCCESS ->
                InspectorStatusStyle(successColor.copy(alpha = 0.14f), successColor, Icons.Outlined.CheckCircle, R.string.success)
            ToolStepStatus.FAILED ->
                InspectorStatusStyle(colorScheme.errorContainer, colorScheme.onErrorContainer, Icons.Outlined.ErrorOutline, R.string.failed)
            ToolStepStatus.RUNNING ->
                InspectorStatusStyle(colorScheme.primaryContainer, colorScheme.onPrimaryContainer, null, R.string.tool_status_running)
            ToolStepStatus.UNKNOWN ->
                InspectorStatusStyle(colorScheme.surfaceContainerHighest, colorScheme.onSurfaceVariant, Icons.Outlined.HelpOutline, R.string.tool_status_unknown)
        }

    Surface(shape = KiyoriUiShapes.pill, color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            } else {
                CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.6.dp, color = fg)
            }
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fg,
            )
        }
    }
}

private data class InspectorStatusStyle(
    val bg: Color,
    val fg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?,
    val labelRes: Int,
)

internal fun formatJsonOrPlainText(raw: String): Pair<String, Boolean> {
    val trimmed = raw.trim()
    if (trimmed.length > 260_000) {
        return raw to false
    }
    val pretty =
        when {
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).toString(2) }.getOrNull()
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed).toString(2) }.getOrNull()
            else -> null
        }
    return if (pretty != null) pretty to true else raw to false
}

private val jsonTokenRegex =
    Regex("""("([^"\\]|\\.)*")(\s*:)?|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)|\b(true|false|null)\b""")

private fun highlightJsonChunk(
    text: String,
    keyColor: Color,
    stringColor: Color,
    numberColor: Color,
    keywordColor: Color,
    defaultColor: Color,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in jsonTokenRegex.findAll(text)) {
        if (match.range.first > cursor) {
            withStyle(SpanStyle(color = defaultColor)) {
                append(text.substring(cursor, match.range.first))
            }
        }
        val full = match.value
        val isKey = match.groupValues[3].isNotEmpty()
        val isString = match.groupValues[1].isNotEmpty()
        val isNumber = match.groupValues[4].isNotEmpty()
        val isKeyword = match.groupValues[5].isNotEmpty()
        when {
            isKey -> {
                val keyPart = match.groupValues[1]
                val colonPart = match.groupValues[3]
                withStyle(SpanStyle(color = keyColor, fontWeight = FontWeight.Medium)) { append(keyPart) }
                withStyle(SpanStyle(color = defaultColor)) { append(colonPart) }
            }
            isString -> withStyle(SpanStyle(color = stringColor)) { append(full) }
            isNumber -> withStyle(SpanStyle(color = numberColor)) { append(full) }
            isKeyword -> withStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.Medium)) { append(full) }
            else -> withStyle(SpanStyle(color = defaultColor)) { append(full) }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        withStyle(SpanStyle(color = defaultColor)) {
            append(text.substring(cursor))
        }
    }
}
