package com.kiyori.feature.chat.components.style.bubble

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.ProvideAiMarkdownTextLayoutSettings
import com.kiyori.design.theme.applyFontFamilyAndScaleToTypography
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.isWaterGlassSupported
import com.kiyori.design.theme.liquidGlass
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveConfiguredFontFamily
import com.kiyori.design.theme.waterGlass
import com.kiyori.feature.chat.components.ChatMessageHeightMemory
import com.kiyori.feature.chat.components.LinkPreviewDialog
import com.kiyori.feature.chat.components.LocalChatMessageDisplayConfig
import com.kiyori.feature.chat.components.rememberChatMessageDisplayConfig
import com.kiyori.feature.chat.components.visual.LocalCodeBlockVisualRenderer
import com.kiyori.feature.chat.components.visual.rememberAiChatVisualBlockRenderer
import com.kiyori.ui.common.markdown.MarkdownImageRenderer
import com.kiyori.feature.chat.components.part.CustomXmlRenderer
import com.kiyori.feature.chat.components.part.rememberChatTraceGrouper
import com.kiyori.feature.chat.components.rememberRevisableTextStream
import com.kiyori.platform.util.markdown.MarkdownProcessorType
import com.kiyori.ui.common.markdown.StreamMarkdownChunks
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.common.markdown.StreamMarkdownRendererState
import com.kiyori.ui.components.kiyoriIconColor

private val ExpandedBubbleLayoutNodeTypes =
    setOf(
        MarkdownProcessorType.CODE_BLOCK,
        MarkdownProcessorType.TABLE,
        MarkdownProcessorType.XML_BLOCK,
        MarkdownProcessorType.IMAGE,
        MarkdownProcessorType.BLOCK_LATEX,
    )

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BubbleAiMessageComposable(
    message: ChatMessage,
    backgroundColor: Color,
    textColor: Color,
    enableLiquidGlass: Boolean = false,
    enableWaterGlass: Boolean = false,
    bubbleImageStyle: BubbleImageStyleConfig? = null,
    bubbleRoundedCornersEnabled: Boolean = true,
    bubbleContentPaddingLeft: Float = 12f,
    bubbleContentPaddingRight: Float = 12f,
    initialThinkingExpanded: Boolean = false,
    allowExpandedThinkingFullHeight: Boolean = false,
    expandThinkToolsGroups: Boolean = false,
    forceShowThinkingProcess: Boolean = false,
    onLinkClick: ((String) -> Unit)? = null,
    isHidden: Boolean = false,
    heightMemory: ChatMessageHeightMemory? = null,
    enableDialogs: Boolean = true,
    onAvatarLongPressMention: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    // 单点复用 ChatArea 顶层提供的不可变显示配置，避免每条气泡消息挂载 15+ DataStore 收集器（修复 BUG-02）。
    val displayConfig = LocalChatMessageDisplayConfig.current ?: rememberChatMessageDisplayConfig()
    val bubbleShowAvatar = displayConfig.bubbleShowAvatar
    val bubbleWideLayoutEnabled = displayConfig.bubbleWideLayoutEnabled
    val showStatusTags = displayConfig.showStatusTags
    val effectiveShowThinkingProcess = if (forceShowThinkingProcess) true else displayConfig.showThinkingProcess
    val avatarShapePref = displayConfig.avatarShape
    val avatarCornerRadius = displayConfig.avatarCornerRadius
    val bubbleAiShowBubble = displayConfig.bubbleAiShowBubble
    val showModelProvider = displayConfig.showModelProvider
    val showModelName = displayConfig.showModelName
    val showRoleName = displayConfig.showRoleName
    val toolCollapseMode = displayConfig.toolCollapseMode
    val bubbleTypography = displayConfig.aiTypography
    
    // 根据角色名获取头像
    val aiAvatarUri by
        rememberMessageRoleAvatarUri(
            roleName = message.roleName,
            useGlobalAiAvatarWhenRoleMissing = true,
            characterCardManager = characterCardManager,
            preferencesManager = preferencesManager,
        )

    val avatarShape = remember(avatarShapePref, avatarCornerRadius) {
        if (avatarShapePref == UserPreferencesManager.AVATAR_SHAPE_SQUARE) {
            RoundedCornerShape(avatarCornerRadius.dp)
        } else {
            CircleShape
        }
    }
    val roleNameText = if (showRoleName && message.roleName.isNotEmpty()) message.roleName else ""
    val metadataText = buildString {
        if (showModelName && message.modelName.isNotEmpty()) {
            append(message.modelName)
        }

        if (showModelProvider && message.provider.isNotEmpty()) {
            if (showModelName && message.modelName.isNotEmpty()) {
                append(" by ")
            } else if (isNotEmpty()) {
                append(" | ")
            }
            append(message.provider)
        }
    }

    // 链接预览弹窗状态
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkToPreview by remember { mutableStateOf("") }
    
    // 创建并保存StreamMarkdownRenderer的状态，使用message.timestamp作为key确保同一条消息共享状态
    val rendererState = remember(message.timestamp) { StreamMarkdownRendererState() }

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
            enableDialogs = enableDialogs
        )
    }

    val nodeGrouper = rememberChatTraceGrouper(
        messageId = message.timestamp,
        revision = message.selectedVariantIndex,
        streaming = message.contentStream != null,
        showThinking = effectiveShowThinkingProcess,
        forceExpand = expandThinkToolsGroups,
        mode = toolCollapseMode,
        dialogsEnabled = enableDialogs,
    )
    val openProjectDirectory = com.kiyori.integration.ai.navigation.LocalOpenProjectDirectory.current
    val rememberedOnLinkClick: (String) -> Unit = remember(context, onLinkClick, enableDialogs, openProjectDirectory) {
        onLinkClick ?: { url ->
            if (enableDialogs) {
                linkToPreview = url
                showLinkDialog = true
            } else {
                // 禁用弹窗时仍经安全打开通道处理网页与本地 file:// 文件（杜绝 FileUriExposedException）
                com.kiyori.feature.chat.components.openChatLinkSafely(
                    context = context,
                    url = url,
                    openDirectoryInFileManager = openProjectDirectory,
                )
            }
            Unit
        }
    }

    val reducedMotion = rememberKiyoriReducedMotion()
    val targetAlpha = if (isHidden) 0f else 1f
    val targetOffsetY = if (isHidden && !reducedMotion) 100f else 0f

    val alphaState = animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "bubbleAiAlpha"
    )
    val offsetYState = animateFloatAsState(
        targetValue = targetOffsetY,
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "bubbleAiOffsetY"
    )

    val imageUrl = remember(message.content, message.contentStream) {
        if (message.contentStream == null) {
            val regex = """^\s*!\[[^\]]*\]\(([^)]+)\)\s*$""".toRegex()
            regex.find(message.content)?.groups?.get(1)?.value
        } else {
            null
        }
    }
    // 使用 derivedStateOf 隔离布尔结果变化，避免每 200ms 流式新增节点时触发整个外层气泡重组。
    val shouldUseExpandedBubbleLayout by remember(rendererState) {
        derivedStateOf {
            rendererState.renderNodes.any { node -> node.type in ExpandedBubbleLayoutNodeTypes }
        }
    }
    val sizeTrackingModifier =
        if (isHidden) {
            Modifier
        } else {
            Modifier.onSizeChanged { size ->
                heightMemory?.updateMeasured(message.timestamp, size.height)
            }
        }
    val showBubbleFrame = bubbleAiShowBubble
    val waterGlassEnabled = showBubbleFrame && enableWaterGlass && isWaterGlassSupported()
    val liquidGlassEnabled =
        showBubbleFrame && !waterGlassEnabled && enableLiquidGlass && isLiquidGlassSupported()
    val effectiveBubbleImageStyle =
        if (!showBubbleFrame || liquidGlassEnabled || waterGlassEnabled) {
            null
        } else {
            bubbleImageStyle
        }
    val resolvedBubbleBackgroundColor = if (showBubbleFrame) backgroundColor else Color.Transparent
    val resolvedBubblePaddingStart = if (showBubbleFrame) bubbleContentPaddingLeft.dp else 4.dp
    val resolvedBubblePaddingEnd = if (showBubbleFrame) bubbleContentPaddingRight.dp else 4.dp
    val resolvedBubblePaddingVertical = if (showBubbleFrame) 12.dp else 4.dp

    val visualBlockRenderer = rememberAiChatVisualBlockRenderer(displayConfig.visualAnswersEnabled, message.contentStream != null)
    ProvideAiMarkdownTextLayoutSettings {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalCodeBlockVisualRenderer provides visualBlockRenderer,
        ) {
        if (bubbleWideLayoutEnabled) {
        val headerVisible = bubbleShowAvatar || roleNameText.isNotEmpty() || metadataText.isNotEmpty()
        val avatarModifier = Modifier
            .size(32.dp)
            .clip(avatarShape)
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    val roleName = message.roleName.trim()
                    if (roleName.isNotEmpty()) {
                        onAvatarLongPressMention?.invoke(roleName)
                    }
                },
            )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (bubbleShowAvatar) 0.dp else 8.dp,
                    top = 4.dp,
                    end = 0.dp,
                    bottom = 4.dp,
                )
                .then(sizeTrackingModifier)
                .graphicsLayer { alpha = alphaState.value }
                .offset { IntOffset(0, offsetYState.value.dp.roundToPx()) },
        ) {
            if (headerVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (bubbleShowAvatar) {
                        if (!aiAvatarUri.isNullOrEmpty()) {
                            Image(
                                painter = rememberAsyncImagePainter(model = Uri.parse(aiAvatarUri)),
                                contentDescription = "AI Avatar",
                                modifier = avatarModifier,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Assistant,
                                contentDescription = "AI Avatar",
                                modifier = avatarModifier,
                                tint = kiyoriIconColor(Icons.Default.Assistant),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }

                    Column(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (roleNameText.isNotEmpty()) {
                            Text(
                                text = roleNameText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (metadataText.isNotEmpty()) {
                            Text(
                                text = metadataText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val maxBubbleWidth = maxWidth
                if (imageUrl != null) {
                    // 移除 80.dp 锁死高度并复用 MarkdownImageRenderer，支持正常比例展示与全屏预览（修复 BUG-06）。
                    Box(modifier = Modifier.widthIn(max = maxBubbleWidth)) {
                        MarkdownImageRenderer(
                            imageMarkdown = message.content.trim(),
                            modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.card),
                            maxImageHeight = 320,
                            enableDialogs = enableDialogs,
                        )
                    }
                } else {
                    val bubbleModifier =
                        Modifier
                            .widthIn(max = maxBubbleWidth)
                            .then(if (showBubbleFrame) Modifier.defaultMinSize(minHeight = 44.dp) else Modifier)
                    val renderContent: @Composable () -> Unit = {
                        MaterialTheme(typography = bubbleTypography) {
                            key(message.timestamp) {
                                val stream = rememberRevisableTextStream(message.contentStream)
                                if (stream != null) {
                                    StreamMarkdownChunks(
                                        markdownStream = stream,
                                        textColor = textColor,
                                        backgroundColor = resolvedBubbleBackgroundColor,
                                        onLinkClick = rememberedOnLinkClick,
                                        xmlRenderer = xmlRenderer,
                                        nodeGrouper = nodeGrouper,
                                        enableDialogs = enableDialogs,
                                        modifier =
                                            Modifier.padding(
                                                start = resolvedBubblePaddingStart,
                                                top = resolvedBubblePaddingVertical,
                                                end = resolvedBubblePaddingEnd,
                                                bottom = resolvedBubblePaddingVertical,
                                            ),
                                        state = rendererState,
                                        fillMaxWidth = shouldUseExpandedBubbleLayout,
                                    )
                                } else {
                                    StreamMarkdownRenderer(
                                        content = message.content,
                                        textColor = textColor,
                                        backgroundColor = resolvedBubbleBackgroundColor,
                                        onLinkClick = rememberedOnLinkClick,
                                        xmlRenderer = xmlRenderer,
                                        nodeGrouper = nodeGrouper,
                                        enableDialogs = enableDialogs,
                                        modifier =
                                            Modifier.padding(
                                                start = resolvedBubblePaddingStart,
                                                top = resolvedBubblePaddingVertical,
                                                end = resolvedBubblePaddingEnd,
                                                bottom = resolvedBubblePaddingVertical,
                                            ),
                                        state = rendererState,
                                        fillMaxWidth = shouldUseExpandedBubbleLayout,
                                    )
                                }
                            }
                        }
                    }

                    AiAnswerBubble(
                        modifier = bubbleModifier,
                        showFrame = showBubbleFrame,
                        roundedCorners = bubbleRoundedCornersEnabled,
                        backgroundColor = resolvedBubbleBackgroundColor,
                        imageStyle = effectiveBubbleImageStyle,
                        waterGlassEnabled = waterGlassEnabled,
                        liquidGlassEnabled = liquidGlassEnabled,
                        content = renderContent,
                    )
                }
            }
        }
    } else {
    Row(
        modifier = Modifier
            .padding(horizontal = 0.dp, vertical = 4.dp)
            .then(sizeTrackingModifier)
            .graphicsLayer { alpha = alphaState.value }
            .offset { IntOffset(0, offsetYState.value.dp.roundToPx()) },
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (bubbleShowAvatar) {
            val avatarModifier = Modifier
                .size(32.dp)
                .clip(avatarShape)
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        val roleName = message.roleName.trim()
                        if (roleName.isNotEmpty()) {
                            onAvatarLongPressMention?.invoke(roleName)
                        }
                    }
                )
            // Avatar
            if (!aiAvatarUri.isNullOrEmpty()) {
                Image(
                    painter = rememberAsyncImagePainter(model = Uri.parse(aiAvatarUri)),
                    contentDescription = "AI Avatar",
                    modifier = avatarModifier,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Assistant,
                    contentDescription = "AI Avatar",
                    modifier = avatarModifier,
                    tint = kiyoriIconColor(Icons.Default.Assistant)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        // 使用Column来垂直排列名称和消息气泡
        Column(
            modifier = Modifier
                .padding(
                    start = if (bubbleShowAvatar) 0.dp else 8.dp,
                    end = 0.dp
                )
                .weight(1f, fill = false)
        ) {
            // 根据用户设置显示角色名称、模型名称和供应商信息
            val displayText = buildString {
                // 根据用户设置添加角色名称
                if (showRoleName && message.roleName.isNotEmpty()) {
                    append(message.roleName)
                }
                
                // 根据用户设置添加模型名称
                if (showModelName && message.modelName.isNotEmpty()) {
                    if (isNotEmpty()) append(" | ")
                    append(message.modelName)
                }
                
                // 根据用户设置添加供应商
                if (showModelProvider && message.provider.isNotEmpty()) {
                    if (showModelName && message.modelName.isNotEmpty()) {
                        append(" by ")
                    } else if (isNotEmpty()) {
                        append(" | ")
                    }
                    append(message.provider)
                }
            }
            
            if (displayText.isNotEmpty()) {
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
                )
            }
            
            BoxWithConstraints {
                val maxBubbleWidth = maxWidth * 0.85f
                if (imageUrl != null) {
                    Box(modifier = Modifier.widthIn(max = maxBubbleWidth)) {
                        MarkdownImageRenderer(
                            imageMarkdown = message.content.trim(),
                            modifier = Modifier.fillMaxWidth().clip(KiyoriUiShapes.card),
                            maxImageHeight = 320,
                            enableDialogs = enableDialogs,
                        )
                    }
                } else {
                    // Message bubble
                    val bubbleModifier =
                        Modifier
                            .widthIn(max = maxBubbleWidth)
                            .then(if (showBubbleFrame) Modifier.defaultMinSize(minHeight = 44.dp) else Modifier)
                    val renderContent: @Composable () -> Unit = {
                        MaterialTheme(typography = bubbleTypography) {
                            // 使用 message.timestamp 作为 key，确保在重组期间，
                            // 只要是同一条消息，StreamMarkdownRenderer就不会被销毁和重建。
                            key(message.timestamp) {
                                val stream = rememberRevisableTextStream(message.contentStream)
                                if (stream != null) {
                                    StreamMarkdownChunks(
                                        markdownStream = stream,
                                        textColor = textColor,
                                        backgroundColor = resolvedBubbleBackgroundColor,
                                        onLinkClick = rememberedOnLinkClick,
                                        xmlRenderer = xmlRenderer,
                                        nodeGrouper = nodeGrouper,
                                        enableDialogs = enableDialogs,
                                        modifier =
                                            Modifier.padding(
                                                start = resolvedBubblePaddingStart,
                                                top = resolvedBubblePaddingVertical,
                                                end = resolvedBubblePaddingEnd,
                                                bottom = resolvedBubblePaddingVertical,
                                            ),
                                        state = rendererState,
                                        fillMaxWidth = shouldUseExpandedBubbleLayout,
                                    )
                                } else {
                                    // 对于已完成的静态消息，使用 content 参数的渲染器以支持Markdown
                                    // 共享相同的state，避免重新计算nodes等状态
                                    StreamMarkdownRenderer(
                                        content = message.content,
                                        textColor = textColor,
                                        backgroundColor = resolvedBubbleBackgroundColor,
                                        onLinkClick = rememberedOnLinkClick,
                                        xmlRenderer = xmlRenderer,
                                        nodeGrouper = nodeGrouper,
                                        enableDialogs = enableDialogs,
                                        modifier =
                                            Modifier.padding(
                                                start = resolvedBubblePaddingStart,
                                                top = resolvedBubblePaddingVertical,
                                                end = resolvedBubblePaddingEnd,
                                                bottom = resolvedBubblePaddingVertical,
                                            ),
                                        state = rendererState,
                                        fillMaxWidth = shouldUseExpandedBubbleLayout,
                                    )
                                }
                            }
                        }
                    }

                    AiAnswerBubble(
                        modifier = bubbleModifier,
                        showFrame = showBubbleFrame,
                        roundedCorners = bubbleRoundedCornersEnabled,
                        backgroundColor = resolvedBubbleBackgroundColor,
                        imageStyle = effectiveBubbleImageStyle,
                        waterGlassEnabled = waterGlassEnabled,
                        liquidGlassEnabled = liquidGlassEnabled,
                        content = renderContent,
                    )
                }
            }
            com.kiyori.ui.engines.MessageArtifactDeliveryStrip(
                messageTimestamp = message.timestamp,
            )
        }
        }
    }
    }
    }

    // 链接预览弹窗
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

/** 圆角、玻璃与图片仅装饰背景，避免长回答的整层裁剪参与后段卡片的命中测试。 */
@Composable
internal fun AiAnswerBubble(
    modifier: Modifier,
    showFrame: Boolean,
    roundedCorners: Boolean,
    backgroundColor: Color,
    imageStyle: BubbleImageStyleConfig?,
    waterGlassEnabled: Boolean,
    liquidGlassEnabled: Boolean,
    content: @Composable () -> Unit,
) {
    Box(modifier, propagateMinConstraints = true) {
        val glass = waterGlassEnabled || liquidGlassEnabled
        if (showFrame) {
            val shape = if (roundedCorners) RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp) else RoundedCornerShape(0.dp)
            if (imageStyle != null) {
                BubbleImageBackgroundSurface(
                    imageStyle = imageStyle,
                    shape = shape,
                    modifier = Modifier.matchParentSize(),
                    contentPadding = PaddingValues(0.dp),
                ) {}
            } else {
                Surface(
                    modifier = Modifier.matchParentSize()
                        .waterGlass(
                            enabled = waterGlassEnabled,
                            shape = shape,
                            containerColor = backgroundColor,
                            shadowElevation = 10.dp,
                            borderWidth = 0.7.dp,
                            overlayAlphaBoost = 0.08f,
                        )
                        .liquidGlass(
                            enabled = liquidGlassEnabled,
                            shape = shape,
                            containerColor = backgroundColor,
                            shadowElevation = 10.dp,
                            borderWidth = 0.28.dp,
                            blurRadius = 28.dp,
                            overlayAlphaBoost = 0.10f,
                            enableLens = false,
                        ),
                    shape = shape,
                    color = if (glass) Color.Transparent else backgroundColor,
                    border = if (glass) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                ) {}
            }
        }
        val foreground = if (showFrame && imageStyle == null && !glass) contentColorFor(backgroundColor) else LocalContentColor.current
        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides foreground, content = content)
    }
}
