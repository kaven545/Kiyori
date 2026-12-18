package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Web
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.kiyori.design.theme.resolveColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor

/** 简洁样式的工具调用显示组件 使用箭头图标+工具名+参数的简洁行样式 */
@Composable
fun CompactToolDisplay(
        toolName: String,
        params: String = "",
        textColor: Color,
        modifier: Modifier = Modifier,
        enableDialog: Boolean = true  // 新增参数：是否启用弹窗功能，默认启用
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val resourceConfiguration = LocalConfiguration.current
    val (displayToolName, displayParams) = remember(toolName, params) {
        normalizeToolDisplayForStrictProxy(toolName, params)
    }
    // 弹窗状态
    var showDetailDialog by remember { mutableStateOf(false) }
    val hasParams = displayParams.isNotBlank()
    val semanticDescription = remember(displayToolName, displayParams, resourceConfiguration) {
        VisualAnswerTextExtractor.redactSensitiveText(
            buildToolSemanticDescription(
                context = context,
                toolName = displayToolName,
                params = displayParams,
                useByteSummary = false
            )
        )
    }

    // 显示详细内容的弹窗 - 仅在启用弹窗时显示
    if (showDetailDialog && hasParams && enableDialog) {
        ContentDetailDialog(
            title = "$displayToolName ${localizedResources.getString(R.string.tool_call_parameters)}",
            content = displayParams,
            icon = getToolIcon(displayToolName),
            onDismiss = { showDetailDialog = false }
        )
    }

    val summary = remember(displayParams) { buildParamsHeadPreview(displayParams) }

    CanvasToolSummaryRow(
        toolName = displayToolName,
        summary = summary,
        semanticDescription = semanticDescription,
        leadingIcon = getToolIcon(displayToolName),
        titleColor = MaterialTheme.colorScheme.primary,
        summaryColor = textColor.copy(alpha = 0.7f),
        modifier = modifier,
        onClick =
            if (hasParams && enableDialog) {
                { showDetailDialog = true }
            } else {
                null
            },
    )
}

/** 卡片式工具显示组件 用于显示较长内容的工具调用，支持流式渲染，美化版 */
@Composable
fun DetailedToolDisplay(
        toolName: String,
        params: String = "",
        textColor: Color,
        modifier: Modifier = Modifier,
        enableDialog: Boolean = true  // 新增参数：是否启用弹窗功能，默认启用
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val resourceConfiguration = LocalConfiguration.current
    val (displayToolName, displayParams) = remember(toolName, params) {
        normalizeToolDisplayForStrictProxy(toolName, params)
    }
    var showDetailDialog by remember { mutableStateOf(false) }
    val hasParams = displayParams.isNotBlank()
    val semanticDescription = remember(displayToolName, displayParams, resourceConfiguration) {
        VisualAnswerTextExtractor.redactSensitiveText(
            buildToolSemanticDescription(
                context = context,
                toolName = displayToolName,
                params = displayParams,
                useByteSummary = true
            )
        )
    }
    val paramsSizeLabel = remember(displayParams) {
        buildToolParamsSizeLabel(context, displayParams)
    }

    if (showDetailDialog && hasParams && enableDialog) {
        ContentDetailDialog(
            title = "$displayToolName ${localizedResources.getString(R.string.tool_call_parameters)}",
            content = displayParams,
            icon = getToolIcon(displayToolName),
            onDismiss = { showDetailDialog = false }
        )
    }

    CanvasToolSummaryRow(
        toolName = displayToolName,
        summary = paramsSizeLabel,
        semanticDescription = semanticDescription,
        leadingIcon = getToolIcon(displayToolName),
        titleColor = MaterialTheme.colorScheme.primary,
        summaryColor = textColor.copy(alpha = 0.7f),
        modifier = modifier,
        onClick =
            if (hasParams && enableDialog) {
                { showDetailDialog = true }
            } else {
                null
            },
    )
}

/** 显示带行号的代码内容 */
@Composable
internal fun CodeContentWithLineNumbers(
    lines: List<String>,
    textColor: Color,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier = modifier, state = listState) {
        itemsIndexed(items = lines, key = { index, _ -> index }) { index, line ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // 行号列，使用固定宽度以保证代码对齐
                Box(
                        modifier = Modifier.width(40.dp).padding(end = 8.dp),
                        contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                            text = "${index + 1}",
                            style =
                                    MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace
                                    ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }

                // 代码内容列 - 移除水平滚动，改为自动换行
                Box(modifier = Modifier.weight(1f)) {
                    // 当行太长时，高亮解析会很卡，所以设置一个阈值
                    val lineLengthLimit = 300
                    val isXmlTagLine = remember(line) {
                        val t = line.trimStart()
                        if (!t.startsWith("<") || !t.contains(">")) {
                            false
                        } else {
                            val second = t.getOrNull(1)
                            val idx = if (second == '/') 2 else 1
                            t.getOrNull(idx)?.isLetter() == true
                        }
                    }

                    if (isXmlTagLine && line.length < lineLengthLimit) {
                        // 仅对XML标签行做高亮；避免把 <param> 内的代码内容也当作XML渲染（会导致颜色异常）
                        FormattedXmlText(
                                text = line,
                                textColor = textColor.copy(alpha = 0.8f),
                                modifier = Modifier.padding(vertical = 2.dp)
                        )
                    } else {
                        // 普通文本或过长的XML文本（不进行高亮）
                        Text(
                                text = line,
                                style =
                                        MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace
                                        ),
                                color = textColor.copy(alpha = 0.8f),
                                softWrap = true
                        )
                    }
                }
            }
        }
    }
}

/** XML语法高亮文本 - 异步计算高亮以避免阻塞主线程 */
@Composable
internal fun FormattedXmlText(text: String, textColor: Color, modifier: Modifier = Modifier) {
    val punctuation = KiyoriSemanticTone.PURPLE.resolveColors().icon
    val attribute = KiyoriSemanticTone.GREEN.resolveColors().icon
    val tag = KiyoriSemanticTone.BLUE.resolveColors().icon
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // 主题变化必须重算已有 span，不能只更新外层 Text 的颜色。
    var formattedText by remember(text, punctuation, attribute, tag, muted) { mutableStateOf<AnnotatedString?>(null) }
    LaunchedEffect(text, punctuation, attribute, tag, muted) {
        val result = withContext(Dispatchers.Default) {
            buildAnnotatedString {
                val displayText = text.trimEnd()
                val leadingWhitespace = displayText.takeWhile { it == ' ' || it == '\t' }
                val contentText = displayText.drop(leadingWhitespace.length)

                // 保留原始缩进，避免每行开头空格被清空
                if (leadingWhitespace.isNotEmpty()) {
                    append(leadingWhitespace)
                }

                // 简单的XML语法高亮
                when {
                    // XML标签
                    contentText.startsWith("<") && contentText.contains(">") -> {
                        var inTag = false
                        var inAttr = false

                        for (i in contentText.indices) {
                            val char = contentText[i]
                            when {
                                char == '<' -> {
                                    inTag = true
                                    withStyle(SpanStyle(color = punctuation)) { // 紫色
                                        append(char)
                                    }
                                }
                                char == '>' -> {
                                    inTag = false
                                    withStyle(SpanStyle(color = punctuation)) { // 紫色
                                        append(char)
                                    }
                                }
                                char == '=' -> {
                                    inAttr = true
                                    withStyle(SpanStyle(color = muted)) { // 灰色
                                        append(char)
                                    }
                                }
                                char == '"' -> {
                                    if (inAttr) {
                                        withStyle(SpanStyle(color = attribute)) { // 绿色
                                            append(char)
                                        }
                                    } else {
                                        append(char)
                                    }
                                    inAttr = !inAttr
                                }
                                inTag && char.isLetterOrDigit() -> {
                                    withStyle(SpanStyle(color = tag)) { // 蓝色
                                        append(char)
                                    }
                                }
                                inAttr -> {
                                    withStyle(SpanStyle(color = attribute)) { // 绿色
                                        append(char)
                                    }
                                }
                                else -> {
                                    append(char)
                                }
                            }
                        }
                    }
                    // 普通文本
                    else -> {
                        append(contentText)
                    }
                }
            }
        }
        formattedText = result
    }

    // 显示格式化后的文本，计算完成前显示原始文本
    Text(
            text = formattedText ?: AnnotatedString(text.trimEnd()),
            style =
                    MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            color = textColor
                    ),
            softWrap = true,
            modifier = modifier
    )
}

private fun unescapeXmlForDisplay(input: String): String {
    var result = input

    if (result.startsWith("<![CDATA[") && result.endsWith("]]>") ) {
        result = result.substring(9, result.length - 3)
    }

    if (result.endsWith("]]>") ) {
        result = result.substring(0, result.length - 3)
    }

    if (result.startsWith("<![CDATA[") ) {
        result = result.substring(9)
    }

    return result.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}

private fun normalizeIndentForDisplay(line: String): String {
    if (line.isEmpty()) return line

    var i = 0
    var levels = 0
    var spaces = 0
    while (i < line.length) {
        when (val ch = line[i]) {
            '\t' -> {
                if (spaces > 0) {
                    levels++
                    spaces = 0
                }
                levels++
                i++
            }
            ' ' -> {
                spaces++
                if (spaces == 4) {
                    levels++
                    spaces = 0
                }
                i++
            }
            else -> break
        }
    }

    if (spaces > 0) {
        levels++
    }

    if (levels == 0) return line
    return " ".repeat(levels) + line.substring(i)
}

internal fun normalizeToolDisplayForStrictProxy(toolName: String, params: String): Pair<String, String> {
    if (toolName != "package_proxy" && toolName != "proxy") {
        return toolName to params
    }

    val toolNameRegex = "<param\\s+name=\"tool_name\">([\\s\\S]*?)<\\/param>".toRegex()
    val paramsRegex = "<param\\s+name=\"params\">([\\s\\S]*?)<\\/param>".toRegex()

    val rawTargetToolName = toolNameRegex.find(params)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val rawProxiedParams = paramsRegex.find(params)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    val displayToolName = normalizeEscapedTextForDisplay(rawTargetToolName).ifBlank { toolName }
    val displayParams = if (rawProxiedParams.isNotBlank()) {
        parseProxyJsonParamsToXml(normalizeEscapedTextForDisplay(rawProxiedParams)) ?: params
    } else {
        params
    }

    return displayToolName to displayParams
}

private fun normalizeEscapedTextForDisplay(input: String): String {
    val unescaped = unescapeXmlForDisplay(input).replace("\\\"", "\"")
    val trimmed = unescaped.trim()

    return if (
        (trimmed.startsWith("\"{") && trimmed.endsWith("}\"")) ||
        (trimmed.startsWith("\"[") && trimmed.endsWith("]\""))
    ) {
        trimmed.substring(1, trimmed.length - 1).replace("\\\"", "\"")
    } else {
        unescaped
    }
}

private fun parseProxyJsonParamsToXml(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) {
        return ""
    }

    return try {
        when {
            trimmed.startsWith("{") && trimmed.endsWith("}") -> {
                val obj = JSONObject(trimmed)
                val lines = mutableListOf<String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val valueText = jsonValueToParamText(obj.opt(key))
                    lines.add("<param name=\"${escapeXmlAttribute(key)}\">${escapeXmlText(valueText)}</param>")
                }
                lines.joinToString("\n")
            }
            trimmed.startsWith("[") && trimmed.endsWith("]") -> {
                val array = JSONArray(trimmed)
                val lines = mutableListOf<String>()
                for (index in 0 until array.length()) {
                    val valueText = jsonValueToParamText(array.opt(index))
                    lines.add("<param name=\"$index\">${escapeXmlText(valueText)}</param>")
                }
                lines.joinToString("\n")
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

private fun jsonValueToParamText(value: Any?): String {
    return when (value) {
        null, JSONObject.NULL -> "null"
        is String -> value
        else -> value.toString()
    }
}

private fun escapeXmlAttribute(input: String): String {
    return input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}

private fun escapeXmlText(input: String): String {
    return input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}

private fun buildToolSemanticDescription(
    context: android.content.Context,
    toolName: String,
    params: String,
    useByteSummary: Boolean
): String {
    val toolLabel = context.getString(R.string.tool_call)
    if (params.isBlank()) {
        return "$toolLabel: $toolName"
    }
    val paramsLabel = context.getString(R.string.tool_call_parameters)
    val summary =
        if (useByteSummary) {
            buildToolParamsSizeLabel(context, params)
        } else {
            buildParamsHeadPreview(params)
        }
    return "$toolLabel: $toolName, $paramsLabel: $summary"
}

private fun buildToolParamsSizeLabel(context: android.content.Context, params: String): String {
    return context.getString(R.string.tool_call_param_bytes, calculateToolParamsBytes(params))
}

private fun calculateToolParamsBytes(params: String): Int {
    if (params.isBlank()) return 0

    val targetTexts = extractParamPayloadsForSize(params)
    return targetTexts.sumOf { it.toByteArray(Charsets.UTF_8).size }
}

private fun extractParamPayloadsForSize(params: String): List<String> {
    val tagRegex = "</?param\\b[^>]*>".toRegex()
    val payloads = mutableListOf<String>()
    var insideParam = false
    var valueStart = -1

    for (match in tagRegex.findAll(params)) {
        val tagText = match.value
        if (tagText.startsWith("</")) {
            if (insideParam) {
                val rawValue = params.substring(valueStart, match.range.first)
                payloads += normalizeEscapedTextForDisplay(rawValue)
                insideParam = false
                valueStart = -1
            }
            continue
        }

        if (!insideParam) {
            insideParam = true
            valueStart = match.range.last + 1
        }
    }

    if (insideParam && valueStart in 0..params.length) {
        payloads += normalizeEscapedTextForDisplay(params.substring(valueStart))
    }

    return if (payloads.isNotEmpty()) {
        payloads
    } else {
        listOf(normalizeEscapedTextForDisplay(params))
    }
}

private fun buildParamsHeadPreview(params: String, maxChars: Int = 120): String {
    val paramRegex = """<param\s+name="([^"]+)">([^<]*)</param>""".toRegex()
    val pairs =
        paramRegex
            .findAll(params)
            .mapNotNull { match ->
                val key = match.groupValues[1].trim()
                val value = match.groupValues[2].replace("\n", " ").replace(Regex("\\s+"), " ").trim()
                if (key.isEmpty() || value.isEmpty()) null else "$key: $value"
            }
            .take(3)
            .toList()
    val cleaned =
        VisualAnswerTextExtractor.redactSensitiveText(
            if (pairs.isNotEmpty()) {
                pairs.joinToString(" · ")
            } else {
                params.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
            }
        )
    return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars) + "..."
}

/** 工具参数详情弹窗 美观的弹窗显示完整的工具参数内容 */

/** 根据工具名称选择合适的全领域语义图标 */
private fun getToolIcon(toolName: String): ImageVector {
    val lower = toolName.lowercase()
    return when {
        // 手电筒 / 硬件开关
        lower.contains("flashlight") || lower.contains("torch") -> Icons.Default.FlashlightOn

        // 音量
        lower.contains("volume") -> Icons.Default.VolumeUp

        // 天气 / 气象
        lower.contains("weather") || lower.contains("qweather") -> Icons.Default.WbSunny

        // 时间 / 闹钟 / 提醒
        lower.contains("time") || lower.contains("alarm") || lower.contains("reminder") || lower.contains("schedule") ->
                Icons.Default.Schedule

        // 铁路 / 12306
        lower.contains("12306") || lower.contains("ticket") || lower.contains("train") || lower.contains("station") ->
                Icons.Default.Train

        // 音乐
        lower.contains("music") || lower.contains("lyric") -> Icons.Default.MusicNote

        // 视频 / 剪辑 / B站 / FFmpeg
        lower.contains("media_studio") || lower.contains("bilibili") || lower.contains("ffmpeg") || lower.contains("video") ->
                Icons.Default.Movie

        // AI 图像创作
        lower.contains("draw") || lower.contains("image") -> Icons.Default.Palette

        // 学术 / 文献 / 题库
        lower.contains("arxiv") ||
                lower.contains("crossref") ||
                lower.contains("openalex") ||
                lower.contains("pubmed") ||
                lower.contains("semantic_scholar") ||
                lower.contains("question_bank") -> Icons.AutoMirrored.Filled.MenuBook

        // 办公文档
        lower.contains("office") || lower.contains("docx") || lower.contains("pptx") || lower.contains("xlsx") || lower.contains("pdf") ->
                Icons.Default.Description

        // 记忆 / 世界书
        lower.contains("memory") || lower.contains("diary") || lower.contains("worldbook") ->
                Icons.Default.Memory

        // 对话 / 机器人
        lower.contains("chat") || lower.contains("qqbot") || lower.contains("wechat") ->
                Icons.Default.Forum

        // 命令行 / SSH / 终端
        lower.contains("terminal") ||
                lower.contains("exec") ||
                lower.contains("command") ||
                lower.contains("shell") ||
                lower.contains("ssh") -> Icons.Default.Terminal

        // 文件工具
        lower.contains("file") || lower.contains("read") || lower.contains("write") || lower.contains("dir") ->
                Icons.Default.FileOpen

        // 搜索工具
        lower.contains("search") || lower.contains("find") || lower.contains("query") || lower.contains("grep") ->
                Icons.Outlined.Search

        // 代码 / GitHub / 开发
        lower.contains("code") || lower.contains("github") || lower.contains("apk") || lower.contains("packager") ->
                Icons.Default.Code

        // 浏览器 / 网络
        lower.contains("browser") || lower.contains("http") || lower.contains("web") || lower.contains("visit") ->
                Icons.Default.Web

        // 设备 / 系统 / 控屏 / 蓝牙
        lower.contains("device") || lower.contains("screen_control") || lower.contains("bluetooth") || lower.contains("brightness") || lower.contains("wifi") ->
                Icons.Default.Smartphone

        // 默认图标
        else -> Icons.AutoMirrored.Filled.ArrowForward
    }
}
