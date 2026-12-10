package com.kiyori.feature.chat.components.style.cursor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.ProvideChatMessageTextLayout
import com.kiyori.design.theme.applyFontFamilyAndScaleToTypography
import com.kiyori.design.theme.chatMessageTextStyle
import com.kiyori.design.theme.resolveConfiguredFontFamily
import com.kiyori.feature.chat.components.ChatMessageHeightMemory
import com.kiyori.feature.chat.components.LinkPreviewDialog
import com.kiyori.feature.chat.components.part.CustomXmlRenderer
import com.kiyori.feature.chat.components.part.ThinkToolsXmlNodeGrouper
import com.kiyori.feature.chat.components.rememberRevisableTextStream
import com.kiyori.platform.util.markdown.toCharStream
import com.kiyori.platform.util.stream.Stream
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.common.markdown.StreamMarkdownRendererState

/**
 * A composable function for rendering AI response messages in a Cursor IDE style. Supports text
 * selection and copy on long press for different segments. Always uses collapsed execution mode for
 * tool output display.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiMessageComposable(
    message: ChatMessage,
    backgroundColor: Color,
    textColor: Color,
    onLinkClick: ((String) -> Unit)? = null,
    initialThinkingExpanded: Boolean = false,
    allowExpandedThinkingFullHeight: Boolean = false,
    expandThinkToolsGroups: Boolean = false,
    forceShowThinkingProcess: Boolean = false,
    overrideStream: Stream<String>? = null,
    heightMemory: ChatMessageHeightMemory? = null,
    enableDialogs: Boolean = true,  // 新增参数：是否启用弹窗功能，默认启用
) {
    val context = LocalContext.current
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val showThinkingProcess by preferencesManager.showThinkingProcess.collectAsState(initial = true)
    val showStatusTags by preferencesManager.showStatusTags.collectAsState(initial = true)
    val effectiveShowThinkingProcess = if (forceShowThinkingProcess) true else showThinkingProcess
    
    val showModelProvider by preferencesManager.showModelProvider.collectAsState(initial = false)
    val showModelName by preferencesManager.showModelName.collectAsState(initial = false)
    val showRoleName by preferencesManager.showRoleName.collectAsState(initial = true)
    val bubbleAiUseCustomFont by
        preferencesManager.bubbleAiUseCustomFont.collectAsState(initial = false)
    val bubbleAiFontType by
        preferencesManager.bubbleAiFontType.collectAsState(
            initial = UserPreferencesManager.FONT_TYPE_SYSTEM,
        )
    val bubbleAiSystemFontName by
        preferencesManager.bubbleAiSystemFontName.collectAsState(
            initial = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
        )
    val bubbleAiCustomFontPath by
        preferencesManager.bubbleAiCustomFontPath.collectAsState(initial = null)
    val bubbleAiFontScale by
        preferencesManager.bubbleAiFontScale.collectAsState(
            initial = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
        )
    val toolCollapseMode by displayPreferencesManager.toolCollapseMode.collectAsState(initial = ToolCollapseMode.ALL)
    val baseTypography = MaterialTheme.typography
    val aiTypography =
        remember(
            context,
            bubbleAiUseCustomFont,
            bubbleAiFontType,
            bubbleAiSystemFontName,
            bubbleAiCustomFontPath,
            bubbleAiFontScale,
            baseTypography,
        ) {
            applyFontFamilyAndScaleToTypography(
                baseTypography = baseTypography,
                fontFamily =
                    resolveConfiguredFontFamily(
                        context = context,
                        useCustomFont = bubbleAiUseCustomFont,
                        fontType = bubbleAiFontType,
                        systemFontName = bubbleAiSystemFontName,
                        customFontPath = bubbleAiCustomFontPath,
                    ),
                fontScale = bubbleAiFontScale,
            )
        }

    // 链接预览弹窗状态
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkToPreview by remember { mutableStateOf("") }
    
    // 创建并保存StreamMarkdownRenderer的状态，使用message.timestamp作为key确保同一条消息共享状态
    val rendererState = remember(message.timestamp) { StreamMarkdownRendererState() }

    // 创建自定义XML渲染器
    val xmlRenderer = remember(
        effectiveShowThinkingProcess,
        showStatusTags,
        initialThinkingExpanded,
        allowExpandedThinkingFullHeight,
        enableDialogs
    ) {
        CustomXmlRenderer(
            showThinkingProcess = effectiveShowThinkingProcess,
            showStatusTags = showStatusTags,
            initialThinkingExpanded = initialThinkingExpanded,
            allowExpandedThinkingFullHeight = allowExpandedThinkingFullHeight,
            enableDialogs = enableDialogs  // 传递弹窗启用状态
        )
    }

    val nodeGrouper = remember(effectiveShowThinkingProcess, toolCollapseMode, expandThinkToolsGroups) {
        ThinkToolsXmlNodeGrouper(
            showThinkingProcess = effectiveShowThinkingProcess,
            forceExpandGroups = expandThinkToolsGroups,
            toolCollapseMode = toolCollapseMode
        )
    }
    val rememberedOnLinkClick = remember(context, onLinkClick, enableDialogs) {
        onLinkClick ?: { url ->
            // 如果启用了弹窗，显示链接预览；否则使用系统浏览器打开
            if (enableDialogs) {
                linkToPreview = url
                showLinkDialog = true
            } else {
                // 在Service层，直接使用系统浏览器打开链接
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                } catch (e: Exception) {
                    // 忽略打开失败
                }
            }
        }
    }

    ProvideChatMessageTextLayout {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 10.dp)
                    .onSizeChanged { size ->
                        heightMemory?.updateMeasured(message.timestamp, size.height)
                    }
        ) {
        val roleTitle = if (showRoleName) message.roleName.trim().ifBlank { "Kiyori" } else ""
        val modelBadgeText = buildString {
            val showModel = showModelName && message.modelName.isNotEmpty()
            val showProvider = showModelProvider && message.provider.isNotEmpty()
            if (showModel && showProvider) {
                append("${message.modelName} · ${message.provider}")
            } else if (showModel) {
                append(message.modelName)
            } else if (showProvider) {
                append(message.provider)
            }
        }
        if (roleTitle.isNotEmpty() || modelBadgeText.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                if (roleTitle.isNotEmpty()) {
                    Text(
                        text = roleTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (modelBadgeText.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                    ) {
                        Text(
                            text = modelBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // 使用 message.timestamp 作为 key，确保在重组期间，
        // 只要是同一条消息，StreamMarkdownRenderer就不会被销毁和重建。
        // 这可以防止流被不必要地取消，保证了渲染的连续性。
        MaterialTheme(typography = aiTypography) {
            key(message.timestamp) {
                val streamToRender = rememberRevisableTextStream(overrideStream ?: message.contentStream)
                if (streamToRender != null) {
                    // 对于正在流式传输的消息，使用流式渲染器
                    // 将contentStream保存到本地变量以避免智能转换问题
                    val charStream = remember(streamToRender) { streamToRender.toCharStream() }

                    StreamMarkdownRenderer(
                        markdownStream = charStream,
                        fontSize = chatMessageTextStyle().fontSize,
                        textColor = textColor,
                        backgroundColor = backgroundColor,
                        onLinkClick = rememberedOnLinkClick,
                        xmlRenderer = xmlRenderer,
                        nodeGrouper = nodeGrouper,
                        enableDialogs = enableDialogs,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        state = rendererState,
                    )
                } else {
                    // 对于已完成的静态消息，使用新的字符串渲染器以提高性能
                    // 共享相同的state，避免重新计算nodes等状态
                    StreamMarkdownRenderer(
                        content = message.content,
                        fontSize = chatMessageTextStyle().fontSize,
                        textColor = textColor,
                        backgroundColor = backgroundColor,
                        onLinkClick = rememberedOnLinkClick,
                        xmlRenderer = xmlRenderer,
                        nodeGrouper = nodeGrouper,
                        enableDialogs = enableDialogs,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        state = rendererState,
                    )
                }
            }
        }
    }

        // 链接预览弹窗 - 仅在启用弹窗时显示
        if (showLinkDialog && linkToPreview.isNotEmpty() && enableDialogs) {
            LinkPreviewDialog(
                url = linkToPreview,
                onDismiss = {
                    showLinkDialog = false
                    linkToPreview = ""
                }
            )
        }
    }
}
