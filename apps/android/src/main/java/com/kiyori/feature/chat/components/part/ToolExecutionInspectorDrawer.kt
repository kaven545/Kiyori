package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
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
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.util.SmokeAssessment
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class PreparedInspectorPayload(
    val lines: List<String> = emptyList(),
    val chunks: List<String> = emptyList(),
    val isPrettyJson: Boolean = false,
    val charCount: Int = 0,
)

/**
 * L2 Unified Tool Execution Inspector Drawer replacing legacy ToolResultDetailDialog &
 * ContentDetailDialog (fixes BUG-07 main-thread JSON freeze and adds Input / Output / Raw tabs,
 * background pre-chunking, inline search, per-parameter copy, and execution latency badges).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolExecutionInspectorDrawer(
    title: String,
    rawToolName: String,
    status: ToolStepStatus,
    parsedParams: List<ParsedToolParam>,
    rawParamsText: String,
    resultText: String?,
    rawXmlText: String,
    durationMs: Long? = null,
    assessment: SmokeAssessment? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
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
    var copiedParamKey by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember(selectedTab) { mutableStateOf("") }
    val inputListState = rememberLazyListState()
    val outputListState = rememberLazyListState()
    val rawListState = rememberLazyListState()
    val activeListState = when (selectedTab) {
        0 -> inputListState
        1 -> outputListState
        else -> rawListState
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1500)
            copiedFeedback = false
        }
    }
    LaunchedEffect(copiedParamKey) {
        if (copiedParamKey != null) {
            delay(1500)
            copiedParamKey = null
        }
    }

    // 后台线程异步格式化 JSON 并完成分行分块，主线程重组零字符串切割/拼接开销。
    var preparedOutput by remember(resultText) { mutableStateOf(PreparedInspectorPayload()) }
    var isFormattingOutput by remember(resultText) { mutableStateOf(hasOutput) }
    var preparedRaw by remember(rawXmlText) { mutableStateOf(PreparedInspectorPayload()) }

    LaunchedEffect(resultText) {
        val raw = resultText.orEmpty()
        if (raw.isBlank()) {
            preparedOutput = PreparedInspectorPayload()
            isFormattingOutput = false
            return@LaunchedEffect
        }
        isFormattingOutput = true
        preparedOutput =
            withContext(Dispatchers.Default) {
                val (formatted, jsonDetected) = formatJsonOrPlainText(raw)
                val lines = formatted.split('\n')
                PreparedInspectorPayload(
                    lines = lines,
                    chunks = lines.chunked(24).map { it.joinToString("\n") },
                    isPrettyJson = jsonDetected,
                    charCount = raw.length,
                )
            }
        isFormattingOutput = false
    }

    LaunchedEffect(rawXmlText) {
        if (rawXmlText.isBlank()) {
            preparedRaw = PreparedInspectorPayload()
            return@LaunchedEffect
        }
        preparedRaw =
            withContext(Dispatchers.Default) {
                val lines = rawXmlText.split('\n')
                PreparedInspectorPayload(
                    lines = lines,
                    chunks = lines.chunked(30).map { it.joinToString("\n") },
                    isPrettyJson = false,
                    charCount = rawXmlText.length,
                )
            }
    }

    // 后台过滤大体积输出或原始报文，保持搜索框输入流畅。
    val activePayload = if (selectedTab == 1) preparedOutput else preparedRaw
    var filteredChunks by remember(activePayload) { mutableStateOf(activePayload.chunks) }
    var matchedLineCount by remember(activePayload) { mutableIntStateOf(activePayload.lines.size) }
    var filterRevision by remember(activePayload) { mutableIntStateOf(0) }

    LaunchedEffect(activePayload, searchQuery, selectedTab) {
        val needle = searchQuery.trim()
        if (selectedTab == 0 || needle.isEmpty()) {
            filteredChunks = activePayload.chunks
            matchedLineCount = activePayload.lines.size
            filterRevision += 1
            return@LaunchedEffect
        }
        val (chunks, matches) =
            withContext(Dispatchers.Default) {
                val matchedLines = activePayload.lines.filter { it.contains(needle, ignoreCase = true) }
                matchedLines.chunked(24).map { it.joinToString("\n") } to matchedLines.size
            }
        filteredChunks = chunks
        matchedLineCount = matches
        filterRevision += 1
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
            // Subtitle metadata row: FlowRow avoids clipping long tool names/pills on narrow screens or large fonts.
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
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
                ToolInspectorStatusPill(status = status, reducedMotion = reducedMotion)
                durationMs?.let { elapsed ->
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = formatToolDuration(elapsed),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                if (preparedOutput.charCount > 0) {
                    val badgeText = buildString {
                        if (preparedOutput.isPrettyJson) append("JSON · ")
                        append(formatPayloadSize(preparedOutput.charCount))
                    }
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            val resolvedAssessment = assessment ?: remember(rawToolName, status, resultText) {
                if (status == ToolStepStatus.SUCCESS) SmokeAssessment.parse(rawToolName, resultText) else null
            }
            if (resolvedAssessment != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = KiyoriUiShapes.small,
                    color = if (resolvedAssessment.failed) {
                        colorScheme.errorContainer.copy(alpha = 0.42f)
                    } else {
                        colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        width = 0.5.dp,
                        color = if (resolvedAssessment.failed) {
                            colorScheme.error.copy(alpha = 0.35f)
                        } else {
                            colorScheme.outlineVariant.copy(alpha = 0.45f)
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = resolvedAssessment.label(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (resolvedAssessment.failed) colorScheme.error else colorScheme.onSurface,
                        )
                        val requested = resolvedAssessment.framesRequested
                        if (requested != null) {
                            Text(
                                text = stringResource(R.string.trace_smoke_detail, resolvedAssessment.framesRun, requested),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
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
                    label = {
                        val base = stringResource(R.string.tool_inspector_tab_input)
                        Text(if (parsedParams.isNotEmpty()) "$base (${parsedParams.size})" else base)
                    },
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

            // 长文本结果/原始报文支持实时关键词过滤，方便快速定位字段与报错
            if (selectedTab != 0 && activePayload.lines.size >= 8) {
                KiyoriCompactTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.tool_inspector_search_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "$matchedLineCount/${activePayload.lines.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.clear),
                                        modifier = Modifier.size(15.dp),
                                        tint = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    },
                )
            }

            // Bounded LazyColumn content area (smooth even for 1,000+ lines)
            val keyColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
            val stringColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
            val numberColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.ORANGE)
            val keywordColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.PURPLE)

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                SelectionContainer(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        state = activeListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                    when (selectedTab) {
                        0 -> {
                            if (parsedParams.isNotEmpty()) {
                                itemsIndexed(
                                    items = parsedParams,
                                    key = { idx, param -> "param-$idx-${param.name}" },
                                    contentType = { _, _ -> "param-card" },
                                ) { idx, param ->
                                    val paramKey = "param-$idx-${param.name}"
                                    val paramCopied = copiedParamKey == paramKey
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.control,
                                        color = colorScheme.surfaceContainerLow,
                                        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = param.name,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colorScheme.primary,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (param.value.isNotBlank()) {
                                                    IconButton(
                                                        onClick = {
                                                            context.copyPlainTextToClipboard(param.name, param.value)
                                                            copiedParamKey = paramKey
                                                        },
                                                        modifier = Modifier.size(28.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = if (paramCopied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                                            contentDescription = stringResource(R.string.copy),
                                                            tint = if (paramCopied) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = param.value.ifBlank { "—" },
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = colorScheme.onSurface,
                                                modifier = Modifier.padding(end = 6.dp),
                                            )
                                        }
                                    }
                                }
                            } else if (rawParamsText.isNotBlank()) {
                                item(key = "raw-params", contentType = "code-block") {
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
                                item(key = "empty-input", contentType = "empty") {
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
                                item(key = "output-loading", contentType = "loading") {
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
                            } else if (preparedOutput.lines.isEmpty()) {
                                item(key = "empty-output", contentType = "empty") {
                                    Text(
                                        text = stringResource(R.string.tool_inspector_empty_output),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            } else if (filteredChunks.isEmpty()) {
                                item(key = "output-no-matches", contentType = "empty") {
                                    Text(
                                        text = stringResource(R.string.tool_inspector_no_matches),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = filteredChunks,
                                    key = { idx, _ -> "out-$filterRevision-$idx" },
                                    contentType = { _, _ -> "output-chunk" },
                                ) { _, chunkText ->
                                    val rendered =
                                        if (preparedOutput.isPrettyJson) {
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
                                            fontFamily = if (preparedOutput.isPrettyJson) FontFamily.Monospace else FontFamily.Default,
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
                            if (filteredChunks.isEmpty()) {
                                item(key = "raw-no-matches", contentType = "empty") {
                                    Text(
                                        text = stringResource(R.string.tool_inspector_no_matches),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = filteredChunks,
                                    key = { idx, _ -> "raw-$filterRevision-$idx" },
                                    contentType = { _, _ -> "raw-chunk" },
                                ) { _, chunkText ->
                                    Text(
                                        text = chunkText,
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
                    }

                    item(key = "bottom-spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
                KiyoriLazyListScrollHandle(
                    listState = activeListState,
                    modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                )
            }
        }
    }
}

internal fun formatPayloadSize(charCount: Int): String =
    when {
        charCount < 1_000 -> "$charCount chars"
        charCount < 100_000 -> String.format(Locale.US, "%.1fK", charCount / 1_000.0)
        else -> "${charCount / 1_000}K"
    }

@Composable
private fun ToolInspectorStatusPill(
    status: ToolStepStatus,
    reducedMotion: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val successColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val (bg, fg, icon, labelRes) =
        when (status) {
            ToolStepStatus.SUCCESS ->
                InspectorStatusStyle(successColor.copy(alpha = 0.14f), successColor, Icons.Outlined.CheckCircle, R.string.success)
            ToolStepStatus.FAILED ->
                InspectorStatusStyle(colorScheme.errorContainer, colorScheme.onErrorContainer, Icons.Outlined.ErrorOutline, R.string.failed)
            ToolStepStatus.RUNNING ->
                InspectorStatusStyle(
                    colorScheme.primaryContainer,
                    colorScheme.onPrimaryContainer,
                    if (reducedMotion) Icons.Outlined.Schedule else null,
                    R.string.tool_status_running,
                )
            ToolStepStatus.UNKNOWN ->
                InspectorStatusStyle(
                    colorScheme.surfaceContainerHighest,
                    colorScheme.onSurfaceVariant,
                    Icons.AutoMirrored.Outlined.HelpOutline,
                    R.string.tool_status_unknown,
                )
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
