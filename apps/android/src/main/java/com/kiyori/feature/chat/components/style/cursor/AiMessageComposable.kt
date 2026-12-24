package com.kiyori.feature.chat.components.style.cursor

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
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
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.ProvideChatMessageTextLayout
import com.kiyori.design.theme.chatMessageTextStyle
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.components.ChatMessageHeightMemory
import com.kiyori.feature.chat.components.LinkPreviewDialog
import com.kiyori.feature.chat.components.LocalChatMessageDisplayConfig
import com.kiyori.feature.chat.components.rememberChatMessageDisplayConfig
import com.kiyori.feature.chat.components.visual.LocalCodeBlockVisualRenderer
import com.kiyori.feature.chat.components.visual.rememberAiChatVisualBlockRenderer
import com.kiyori.feature.chat.components.part.CustomXmlRenderer
import com.kiyori.feature.chat.components.part.rememberChatTraceGrouper
import com.kiyori.feature.chat.components.rememberRevisableTextStream
import com.kiyori.ui.common.markdown.StreamMarkdownChunks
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
    // 单点复用 ChatArea 顶层提供的不可变显示配置，避免每条消息挂载 12+ DataStore 收集器（修复 BUG-02）。
    val displayConfig = LocalChatMessageDisplayConfig.current ?: rememberChatMessageDisplayConfig()
    val effectiveShowThinkingProcess = if (forceShowThinkingProcess) true else displayConfig.showThinkingProcess
    val showStatusTags = displayConfig.showStatusTags
    val showModelProvider = displayConfig.showModelProvider
    val showModelName = displayConfig.showModelName
    val showRoleName = displayConfig.showRoleName
    val toolCollapseMode = displayConfig.toolCollapseMode
    val aiTypography = displayConfig.aiTypography
    val reducedMotion = rememberKiyoriReducedMotion()
    val isStreamingNow = (overrideStream ?: message.contentStream) != null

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

    val nodeGrouper = rememberChatTraceGrouper(
        messageId = message.timestamp,
        revision = message.selectedVariantIndex,
        streaming = isStreamingNow,
        showThinking = effectiveShowThinkingProcess,
        forceExpand = expandThinkToolsGroups,
        mode = toolCollapseMode,
        dialogsEnabled = enableDialogs,
    )
    val openProjectDirectory = com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current
    val rememberedOnLinkClick: (String) -> Unit = remember(context, onLinkClick, enableDialogs, openProjectDirectory) {
        onLinkClick ?: { url ->
            // 如果启用了弹窗，显示链接预览；否则经安全通道打开网页或本地文件
            if (enableDialogs) {
                linkToPreview = url
                showLinkDialog = true
            } else {
                com.kiyori.feature.chat.components.openChatLinkSafely(
                    context = context,
                    url = url,
                    openDirectoryInFileManager = openProjectDirectory,
                )
            }
            Unit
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
                StreamingAiBadgeIcon(
                    isStreaming = isStreamingNow,
                    reducedMotion = reducedMotion,
                )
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
                        shape = KiyoriUiShapes.small,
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
        val visualBlockRenderer = rememberAiChatVisualBlockRenderer(displayConfig.visualAnswersEnabled, (overrideStream ?: message.contentStream) != null)
        androidx.compose.runtime.CompositionLocalProvider(
            LocalCodeBlockVisualRenderer provides visualBlockRenderer,
        ) {
            MaterialTheme(typography = aiTypography) {
                key(message.timestamp) {
                    val streamToRender = rememberRevisableTextStream(overrideStream ?: message.contentStream)
                    if (streamToRender != null) {
                        // 对于正在流式传输的消息，使用流式渲染器
                        // 将contentStream保存到本地变量以避免智能转换问题
                        StreamMarkdownChunks(
                            markdownStream = streamToRender,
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
        com.kiyori.ui.engines.MessageArtifactDeliveryStrip(
            messageTimestamp = message.timestamp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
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

/**
 * Isolates the streaming pulse animation into its own Draw-phase graphicsLayer scope so
 * AiMessageComposable does not recompose 60-120 times per second during active generation.
 */
@Composable
private fun StreamingAiBadgeIcon(
    isStreaming: Boolean,
    reducedMotion: Boolean,
) {
    val pulseScaleState =
        if (isStreaming && !reducedMotion) {
            val pulseTransition = rememberInfiniteTransition(label = "aiBadgePulse")
            pulseTransition.animateFloat(
                initialValue = 0.92f,
                targetValue = 1.08f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "aiBadgeScale",
            )
        } else {
            null
        }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isStreaming) 1f else 0.85f),
        modifier = Modifier
            .size(22.dp)
            .graphicsLayer {
                val scale = pulseScaleState?.value ?: 1f
                scaleX = scale
                scaleY = scale
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}
