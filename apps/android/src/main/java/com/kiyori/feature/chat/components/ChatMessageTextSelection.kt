package com.kiyori.feature.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuDropdownProvider
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.ProvideChatMessageTextLayout
import com.kiyori.design.theme.chatMessageTextStyle
import com.kiyori.platform.util.LatexMathMlConverter
import com.kiyori.ui.common.markdown.markdownToPlainTextForCopy
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

/**
 * 抑制系统原生浮动 ActionMode（复制/粘贴/全选），由 Kiyori 自定义浏览器同款横向选择条独占展示。
 */
internal object SuppressSystemTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = Unit

    override fun hide() = Unit
}

// 新版 Foundation 不再只经过 LocalTextToolbar；同时拦截触控浮条和鼠标上下文菜单。
internal object SuppressSystemTextContextMenu : TextContextMenuProvider {
    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        awaitCancellation()
    }
}

internal data class ChatInlineTextSelectionSnapshot(
    val messageTimestamp: Long,
    val selectedText: String,
    val totalLength: Int,
    val anchorRootCenterX: Float,
    val anchorRootTopY: Float,
    val anchorRootBottomY: Float,
    val bannerRootTopY: Float? = null,
    val bannerRootBottomY: Float? = null,
)

internal enum class ChatMessageActionId {
    COPY,
    SELECT_TEXT,
    REGENERATE,
    ROLLBACK,
    READ_ALOUD,
    EDIT,
    DELETE,
    REPLY,
    INSERT_SUMMARY,
    CREATE_BRANCH,
    INFO,
    MULTI_SELECT,
}

internal data class ChatMessageActionSpec(
    val id: ChatMessageActionId,
    val enabled: Boolean = true,
    val isDestructive: Boolean = false,
)

/**
 * 统一解析用户消息与 AI 回复的长按弹窗菜单项、顺序与可用状态。
 *
 * AI 回复严格按「复制 选择文本 重新生成 朗读 编辑 删除 回复 插入总结 创建分支 信息 多选」排序；
 * 用户消息保持对称心智模型，在对应位置提供「回滚到此处」，隐藏占位消息仅保留非文本类操作。
 */
internal fun resolveChatMessageMenuActions(
    sender: String,
    isHiddenUserMessage: Boolean,
    isLoading: Boolean,
    isStreamingMessage: Boolean,
    hasReadableText: Boolean,
    canEdit: Boolean = true,
    canDelete: Boolean = true,
    canRegenerate: Boolean = true,
    canRollback: Boolean = true,
    canSpeak: Boolean = true,
    canReply: Boolean = true,
    canInsertSummary: Boolean = true,
    canCreateBranch: Boolean = true,
    canMultiSelect: Boolean = true,
): List<ChatMessageActionSpec> {
    if (sender != "ai" && sender != "user") return emptyList()
    val mutationEnabled = !isLoading && !isStreamingMessage

    if (sender == "user" && isHiddenUserMessage) {
        return buildList {
            if (canRollback) {
                add(ChatMessageActionSpec(ChatMessageActionId.ROLLBACK, enabled = mutationEnabled))
            }
            if (canDelete) {
                add(ChatMessageActionSpec(ChatMessageActionId.DELETE, enabled = !isStreamingMessage, isDestructive = true))
            }
            if (canInsertSummary) {
                add(ChatMessageActionSpec(ChatMessageActionId.INSERT_SUMMARY, enabled = mutationEnabled))
            }
            if (canCreateBranch) {
                add(ChatMessageActionSpec(ChatMessageActionId.CREATE_BRANCH, enabled = mutationEnabled))
            }
            add(ChatMessageActionSpec(ChatMessageActionId.INFO, enabled = true))
            if (canMultiSelect) {
                add(ChatMessageActionSpec(ChatMessageActionId.MULTI_SELECT, enabled = true))
            }
        }
    }

    return buildList {
        add(ChatMessageActionSpec(ChatMessageActionId.COPY, enabled = hasReadableText))
        add(
            ChatMessageActionSpec(
                ChatMessageActionId.SELECT_TEXT,
                enabled = hasReadableText && !isStreamingMessage,
            )
        )
        if (sender == "ai") {
            if (canRegenerate) {
                add(ChatMessageActionSpec(ChatMessageActionId.REGENERATE, enabled = mutationEnabled))
            }
        } else {
            if (canRollback) {
                add(ChatMessageActionSpec(ChatMessageActionId.ROLLBACK, enabled = mutationEnabled))
            }
        }
        if (canSpeak) {
            add(ChatMessageActionSpec(ChatMessageActionId.READ_ALOUD, enabled = hasReadableText))
        }
        if (canEdit) {
            add(ChatMessageActionSpec(ChatMessageActionId.EDIT, enabled = !isStreamingMessage))
        }
        if (canDelete) {
            add(ChatMessageActionSpec(ChatMessageActionId.DELETE, enabled = !isStreamingMessage, isDestructive = true))
        }
        if (canReply) {
            add(ChatMessageActionSpec(ChatMessageActionId.REPLY, enabled = !isStreamingMessage))
        }
        if (canInsertSummary) {
            add(ChatMessageActionSpec(ChatMessageActionId.INSERT_SUMMARY, enabled = mutationEnabled))
        }
        if (canCreateBranch) {
            add(ChatMessageActionSpec(ChatMessageActionId.CREATE_BRANCH, enabled = mutationEnabled))
        }
        add(ChatMessageActionSpec(ChatMessageActionId.INFO, enabled = true))
        if (canMultiSelect) {
            add(ChatMessageActionSpec(ChatMessageActionId.MULTI_SELECT, enabled = true))
        }
    }
}

/**
 * 计算聊天气泡内联文本选择的横向浮动工具栏位置。
 * 优先放置在选区上方，空间不足时放于下方，超长跨屏选区时贴齐可见安全区顶部，避免遮挡顶栏与底部输入框。
 */
internal fun chatTextSelectionToolbarOffset(
    area: IntSize,
    menu: IntSize,
    anchorCenterXPx: Int,
    anchorTopYPx: Int,
    anchorBottomYPx: Int,
    topInsetPx: Int,
    bottomInsetPx: Int,
    marginPx: Int,
    bannerTopYPx: Int? = null,
    bannerBottomYPx: Int? = null,
): IntOffset? {
    val safeLeft = marginPx.coerceAtMost((area.width - menu.width).coerceAtLeast(0))
    val maxX = (area.width - menu.width - marginPx).coerceAtLeast(safeLeft)
    val x = (anchorCenterXPx - menu.width / 2).coerceIn(safeLeft, maxX)

    val safeTop = (topInsetPx + marginPx).coerceAtLeast(0)
    val maxY = area.height - bottomInsetPx - marginPx - menu.height
    if (maxY < safeTop) return null

    val aboveY = anchorTopYPx - menu.height - marginPx
    val belowY = anchorBottomYPx + marginPx
    // 全选时选区常横跨整屏；避让实际测量的消息状态栏，不能仅按页面顶栏留白。
    val candidates = buildList {
        add(aboveY)
        add(belowY)
        add(if (anchorTopYPx > maxY) maxY else safeTop)
        bannerBottomYPx?.let { add(it + marginPx) }
        bannerTopYPx?.let { add(it - menu.height - marginPx) }
        add(maxY)
    }
    val y = candidates.firstOrNull { candidate ->
        candidate in safeTop..maxY &&
            (bannerTopYPx == null || bannerBottomYPx == null ||
                candidate + menu.height + marginPx <= bannerTopYPx ||
                candidate >= bannerBottomYPx + marginPx)
    } ?: return null
    return IntOffset(x = x, y = y)
}

/**
 * 将用户在回复中选中的片段格式化为「问AI」引用文本并合并到当前输入框草稿。
 */
internal fun appendQuotedSelectionToInput(
    existingInput: String,
    selectedText: String,
): String {
    val snippet = selectedText.trim()
    if (snippet.isEmpty()) return existingInput
    val quoteBlock = "「$snippet」\n"
    val trimmedExisting = existingInput.trimEnd()
    return if (trimmedExisting.isEmpty()) {
        quoteBlock
    } else {
        "$trimmedExisting\n$quoteBlock"
    }
}

/**
 * 浏览器同款横向文本选择操作条：问AI · 复制 · 全选 · 搜索 · 翻译 · 分享。
 */
@Composable
internal fun ChatTextSelectionToolbar(
    snapshot: ChatInlineTextSelectionSnapshot,
    areaRootOffset: Offset,
    topInsetPx: Int,
    bottomInsetPx: Int,
    onAskAi: () -> Unit,
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onSearch: () -> Unit,
    onTranslate: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSelection = snapshot.selectedText.isNotBlank()
    val askAiLabel = stringResource(R.string.chat_text_selection_ask_ai)
    val copyLabel = stringResource(R.string.chat_text_selection_copy)
    val selectAllLabel = stringResource(R.string.chat_text_selection_select_all)
    val searchLabel = stringResource(R.string.chat_text_selection_search)
    val translateLabel = stringResource(R.string.chat_text_selection_translate)
    val shareLabel = stringResource(R.string.chat_text_selection_share)

    val actions =
        listOf(
            Triple(askAiLabel, hasSelection, onAskAi),
            Triple(copyLabel, hasSelection, onCopy),
            Triple(selectAllLabel, snapshot.totalLength > 0, onSelectAll),
            Triple(searchLabel, hasSelection, onSearch),
            Triple(translateLabel, hasSelection, onTranslate),
            Triple(shareLabel, hasSelection, onShare),
        )

    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            Surface(
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 8.dp,
                tonalElevation = 0.dp,
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border =
                    BorderStroke(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    ),
            ) {
                Row(
                    modifier =
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { (label, enabled, action) ->
                        Box(
                            modifier =
                                Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clickable(
                                        enabled = enabled,
                                        role = Role.Button,
                                        onClick = action,
                                    )
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                                    .alpha(if (enabled) 1f else 0.38f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val marginPx = 10.dp.roundToPx()
        val placeable =
            measurables.single().measure(
                constraints.copy(
                    minWidth = 0,
                    minHeight = 0,
                    maxWidth = (constraints.maxWidth - marginPx * 2).coerceAtLeast(0),
                    maxHeight = (constraints.maxHeight - marginPx * 2).coerceAtLeast(0),
                )
            )
        val anchorCenterXPx = (snapshot.anchorRootCenterX - areaRootOffset.x).roundToInt()
        val anchorTopYPx = (snapshot.anchorRootTopY - areaRootOffset.y).roundToInt()
        val anchorBottomYPx = (snapshot.anchorRootBottomY - areaRootOffset.y).roundToInt()
        val offset =
            chatTextSelectionToolbarOffset(
                area = IntSize(constraints.maxWidth, constraints.maxHeight),
                menu = IntSize(placeable.width, placeable.height),
                anchorCenterXPx = anchorCenterXPx,
                anchorTopYPx = anchorTopYPx,
                anchorBottomYPx = anchorBottomYPx,
                topInsetPx = topInsetPx,
                bottomInsetPx = bottomInsetPx,
                marginPx = marginPx,
                bannerTopYPx = snapshot.bannerRootTopY?.let { (it - areaRootOffset.y).roundToInt() },
                bannerBottomYPx = snapshot.bannerRootBottomY?.let { (it - areaRootOffset.y).roundToInt() },
            )
        layout(constraints.maxWidth, constraints.maxHeight) {
            // 极短窗口无可用空间时保留退出入口，不把工具条强行盖在状态栏/输入框上。
            offset?.let { placeable.place(it.x, it.y) }
        }
    }
}

/**
 * 原地内联文本选择视图：不弹出底部抽屉，直接在消息气泡/回答区域提供可拖动手柄选区，
 * 屏蔽系统软键盘与系统 ActionMode，并实时同步选区锚点给浏览器同款横向选择条。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ChatInlineSelectableMessageContent(
    message: ChatMessage,
    textColor: Color,
    containerColor: Color,
    selectAllTrigger: Int,
    scrollValue: Int,
    onSnapshotChange: (ChatInlineTextSelectionSnapshot) -> Unit,
    onExitSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cleanedSource = remember(message.content) { cleanMessageContentForCopy(message.content) }
    var preparedText by remember(message.timestamp, cleanedSource) {
        mutableStateOf(if (message.sender == "user") cleanedSource else null)
    }

    LaunchedEffect(message.timestamp, cleanedSource, message.sender, context) {
        if (message.sender == "user") {
            preparedText = cleanedSource
        } else {
            preparedText =
                withContext(Dispatchers.Default) {
                    markdownToPlainTextForCopy(cleanedSource) { formulas ->
                        LatexMathMlConverter.convertAll(context, formulas)
                    }
                }
        }
    }

    val resolvedText = preparedText
    var textFieldValue by remember(message.timestamp, resolvedText) {
        mutableStateOf(
            if (resolvedText.isNullOrEmpty()) {
                TextFieldValue("")
            } else {
                TextFieldValue(
                    text = resolvedText,
                    selection = TextRange(0, resolvedText.length),
                )
            }
        )
    }
    var textLayoutResult by remember(message.timestamp) { mutableStateOf<TextLayoutResult?>(null) }
    var textFieldCoords by remember(message.timestamp) { mutableStateOf<LayoutCoordinates?>(null) }
    var textFieldRootOffset by remember(message.timestamp) { mutableStateOf(Offset.Zero) }
    var textFieldSize by remember(message.timestamp) { mutableStateOf(IntSize.Zero) }
    var bannerCoords by remember(message.timestamp) { mutableStateOf<LayoutCoordinates?>(null) }
    var bannerBounds by remember(message.timestamp) { mutableStateOf<Rect?>(null) }
    val focusRequester = remember(message.timestamp) { FocusRequester() }

    LaunchedEffect(selectAllTrigger, resolvedText) {
        if (selectAllTrigger > 0 && !resolvedText.isNullOrEmpty()) {
            textFieldValue =
                TextFieldValue(
                    text = resolvedText,
                    selection = TextRange(0, resolvedText.length),
                )
        }
    }

    LaunchedEffect(resolvedText) {
        if (!resolvedText.isNullOrEmpty()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(
        textFieldValue.selection,
        textFieldValue.text,
        textLayoutResult,
        textFieldRootOffset,
        textFieldSize,
        scrollValue,
        bannerBounds,
    ) {
        val currentRootOffset =
            textFieldCoords?.takeIf { it.isAttached }?.positionInRoot() ?: textFieldRootOffset
        val text = textFieldValue.text
        val sel = textFieldValue.selection
        val minIdx = sel.min.coerceIn(0, text.length)
        val maxIdx = sel.max.coerceIn(minIdx, text.length)
        val selectedSlice = if (maxIdx > minIdx) text.substring(minIdx, maxIdx) else ""
        val layout = textLayoutResult

        val (localCenterX, localTopY, localBottomY) =
            if (layout != null && text.isNotEmpty() && maxIdx > minIdx) {
                val safeStart = minIdx.coerceIn(0, text.length - 1)
                val safeEnd = (maxIdx - 1).coerceIn(safeStart, text.length - 1)
                val startBox = layout.getBoundingBox(safeStart)
                val endBox = layout.getBoundingBox(safeEnd)
                val sameLine = kotlin.math.abs(startBox.top - endBox.top) < 2f
                val centerX =
                    if (sameLine) {
                        (startBox.left + endBox.right) / 2f
                    } else {
                        layout.size.width / 2f
                    }
                Triple(centerX, startBox.top, endBox.bottom)
            } else {
                Triple(
                    textFieldSize.width / 2f,
                    0f,
                    textFieldSize.height.toFloat().coerceAtLeast(1f),
                )
            }

        val currentBannerBounds = bannerCoords?.takeIf { it.isAttached }?.let {
            val offset = it.positionInRoot()
            Rect(offset.x, offset.y, offset.x + it.size.width, offset.y + it.size.height)
        }
        onSnapshotChange(
            ChatInlineTextSelectionSnapshot(
                messageTimestamp = message.timestamp,
                selectedText = selectedSlice,
                totalLength = text.length,
                anchorRootCenterX = currentRootOffset.x + localCenterX,
                anchorRootTopY = currentRootOffset.y + localTopY,
                anchorRootBottomY = currentRootOffset.y + localBottomY,
                bannerRootTopY = currentBannerBounds?.top,
                bannerRootBottomY = currentBannerBounds?.bottom,
            )
        )
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val selectionColors =
        remember(primaryColor) {
            TextSelectionColors(
                handleColor = primaryColor,
                backgroundColor = primaryColor.copy(alpha = 0.28f),
            )
        }
    val selectedCharCount = (textFieldValue.selection.max - textFieldValue.selection.min).coerceAtLeast(0)
    val effectiveContainerColor =
        if (containerColor == Color.Transparent) {
            MaterialTheme.colorScheme.background
        } else {
            containerColor
        }

    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        shape = KiyoriUiShapes.card,
        color = effectiveContainerColor,
        border = BorderStroke(1.2.dp, primaryColor.copy(alpha = 0.55f)),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 顶部轻量状态条：清晰提示当前处于原地选择文本状态，并可一键退出（系统返回键同样退出）。
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coordinates ->
                            bannerCoords = coordinates
                            val offset = coordinates.positionInRoot()
                            bannerBounds = Rect(offset.x, offset.y,
                                offset.x + coordinates.size.width, offset.y + coordinates.size.height)
                        }
                        .background(primaryColor.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(6.dp)
                                .background(primaryColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text =
                            if (selectedCharCount > 0) {
                                "${stringResource(R.string.chat_menu_select_text)} · ${
                                    stringResource(R.string.chat_copy_sheet_char_count, selectedCharCount)
                                }"
                            } else {
                                stringResource(R.string.chat_text_selection_banner_hint)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable(role = Role.Button, onClick = onExitSelection)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.chat_text_selection_exit),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryColor,
                    )
                }
            }

            if (resolvedText == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else if (resolvedText.isBlank()) {
                Text(
                    text = stringResource(R.string.chat_text_selection_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
                )
            } else {
                val contentBlock: @Composable () -> Unit = {
                    CompositionLocalProvider(
                        LocalTextToolbar provides SuppressSystemTextToolbar,
                        LocalTextContextMenuToolbarProvider provides SuppressSystemTextContextMenu,
                        LocalTextContextMenuDropdownProvider provides SuppressSystemTextContextMenu,
                        LocalTextSelectionColors provides selectionColors,
                    ) {
                        InterceptPlatformTextInput(
                            interceptor = { _, _ -> awaitCancellation() },
                        ) {
                            BasicTextField(
                                value = textFieldValue,
                                onValueChange = { updated ->
                                    // 只允许选区变化，严格保持文本只读不可修改。
                                    if (updated.text == textFieldValue.text) {
                                        textFieldValue = updated
                                    } else {
                                        textFieldValue =
                                            textFieldValue.copy(
                                                selection =
                                                    TextRange(
                                                        updated.selection.start.coerceIn(0, textFieldValue.text.length),
                                                        updated.selection.end.coerceIn(0, textFieldValue.text.length),
                                                    )
                                            )
                                    }
                                },
                                readOnly = true,
                                cursorBrush = SolidColor(Color.Transparent),
                                textStyle = chatMessageTextStyle().copy(color = textColor),
                                onTextLayout = { layout -> textLayoutResult = layout },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                        .onGloballyPositioned { coordinates ->
                                            textFieldCoords = coordinates
                                            textFieldRootOffset = coordinates.positionInRoot()
                                            textFieldSize = coordinates.size
                                        },
                            )
                        }
                    }
                }
                if (message.sender == "ai") {
                    ProvideChatMessageTextLayout {
                        contentBlock()
                    }
                } else {
                    contentBlock()
                }
            }
        }
    }
}
