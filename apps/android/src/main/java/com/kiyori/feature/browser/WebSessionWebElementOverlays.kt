package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserAdMarkingMove
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserAdMarkingNavigationPolicy
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserQrCodeUiStatus
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionAdMarkingNavigationRequest
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionAdMarkingState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionQrCodeState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionWebElementActionState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.browserAdMarkingSelectablePolicies
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_CONTENT_HEIGHT_DP
import com.kiyori.runtime.browser.browser.BrowserWebElementAction
import com.kiyori.runtime.browser.browser.BrowserWebElementTargetKind
import com.kiyori.runtime.browser.browser.blockableUrl
import com.kiyori.runtime.browser.browser.browserNetworkHost
import com.kiyori.runtime.browser.browser.browserOpenUrl
import com.kiyori.runtime.browser.browser.buildBrowserWebElementActionPlan
import com.kiyori.runtime.browser.browser.externalOpenUrl
import com.kiyori.runtime.browser.browser.imageUrl
import com.kiyori.runtime.browser.browser.isHttpBrowserNetworkUrl
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSheetActionRow
import com.kiyori.ui.components.KiyoriStatusChip

internal const val WEB_SESSION_AD_MARKING_WORKBENCH_HEIGHT_DP = 300
internal const val WEB_SESSION_AD_MARKING_FOOTER_BUTTON_HEIGHT_DP = 40
internal const val WEB_SESSION_AD_MARKING_FOOTER_VERTICAL_PADDING_DP =
    (WEB_SESSION_BROWSER_BOTTOM_CONTENT_HEIGHT_DP -
        WEB_SESSION_AD_MARKING_FOOTER_BUTTON_HEIGHT_DP) / 2

@Composable
internal fun WebSessionWebElementActionDialog(
    state: WebSessionWebElementActionState,
    onDismiss: () -> Unit,
    onOpenInNewTab: (String, Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onCopyText: () -> Unit,
    onOpenExternal: (String) -> Unit,
    onSelectText: (Double, Double) -> Unit,
    onOpenImage: () -> Unit,
    onOpenImageMode: () -> Unit,
    onSaveImage: () -> Unit,
    onRecognizeQrCode: () -> Unit,
    onBlockElementQuick: () -> Unit,
    onBlockElementAdvanced: () -> Unit,
    onBlockUrl: (String) -> Unit,
) {
    val actionPlan = remember(state) { buildBrowserWebElementActionPlan(state) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = webElementTargetLabel(actionPlan.targetKind),
            onClose = dismissDrawer,
            compact = true,
        ) {
            WebElementSummary(state = state, targetKind = actionPlan.targetKind)
            WebElementActionSection(
                title = "快捷操作",
                actions =
                    actionPlan.quickActions.map { action ->
                        webElementActionUi(
                            action = action,
                            state = state,
                            onDismiss = dismissDrawer,
                            onOpenInNewTab = onOpenInNewTab,
                            onCopyUrl = onCopyUrl,
                            onCopyText = onCopyText,
                            onOpenExternal = onOpenExternal,
                            onSelectText = onSelectText,
                            onOpenImage = onOpenImage,
                            onOpenImageMode = onOpenImageMode,
                            onSaveImage = onSaveImage,
                            onRecognizeQrCode = onRecognizeQrCode,
                            onBlockElementQuick = onBlockElementQuick,
                            onBlockElementAdvanced = onBlockElementAdvanced,
                            onBlockUrl = onBlockUrl,
                        )
                    },
            )
            if (actionPlan.contentActions.isNotEmpty()) {
                WebElementActionSection(
                    title = "文本与识别",
                    actions =
                        actionPlan.contentActions.map { action ->
                            webElementActionUi(
                                action = action,
                                state = state,
                                onDismiss = dismissDrawer,
                                onOpenInNewTab = onOpenInNewTab,
                                onCopyUrl = onCopyUrl,
                                onCopyText = onCopyText,
                                onOpenExternal = onOpenExternal,
                                onSelectText = onSelectText,
                                onOpenImage = onOpenImage,
                                onOpenImageMode = onOpenImageMode,
                                onSaveImage = onSaveImage,
                                onRecognizeQrCode = onRecognizeQrCode,
                                onBlockElementQuick = onBlockElementQuick,
                                onBlockElementAdvanced = onBlockElementAdvanced,
                                onBlockUrl = onBlockUrl,
                            )
                        },
                )
            }
            WebElementActionSection(
                title = "网页拦截",
                actions =
                    actionPlan.blockingActions.map { action ->
                        webElementActionUi(
                            action = action,
                            state = state,
                            onDismiss = dismissDrawer,
                            onOpenInNewTab = onOpenInNewTab,
                            onCopyUrl = onCopyUrl,
                            onCopyText = onCopyText,
                            onOpenExternal = onOpenExternal,
                            onSelectText = onSelectText,
                            onOpenImage = onOpenImage,
                            onOpenImageMode = onOpenImageMode,
                            onSaveImage = onSaveImage,
                            onRecognizeQrCode = onRecognizeQrCode,
                            onBlockElementQuick = onBlockElementQuick,
                            onBlockElementAdvanced = onBlockElementAdvanced,
                            onBlockUrl = onBlockUrl,
                        )
                    },
            )
        }
    }
}

private data class WebElementActionUi(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val tone: WebElementActionTone,
    val onClick: () -> Unit,
)

private enum class WebElementActionTone {
    PRIMARY,
    IMAGE,
    COPY,
    BLOCK,
}

@Composable
private fun WebElementSummary(
    state: WebSessionWebElementActionState,
    targetKind: BrowserWebElementTargetKind,
) {
    val host = browserNetworkHost(state.pageUrl).ifBlank { state.pageUrl }
    val summary =
        state.text.ifBlank {
            state.linkUrl ?: state.resourceUrl ?: "当前元素没有可见文本"
        }
    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WebSessionBrowserMenuIconBadge(
                imageVector =
                    if (
                        targetKind == BrowserWebElementTargetKind.IMAGE ||
                            targetKind == BrowserWebElementTargetKind.IMAGE_LINK
                    ) {
                        Icons.Filled.Image
                    } else {
                        Icons.Filled.TouchApp
                    },
                tone = WebSessionBrowserMenuTone.AD_MARKING,
                contentDescription = null,
                containerSize = 42.dp,
                iconSize = 21.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = host,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    KiyoriStatusChip(
                        text = "<${state.tagName}>",
                        tone = KiyoriSemanticTone.RED,
                    )
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WebElementActionSection(
    title: String,
    actions: List<WebElementActionUi>,
) {
    if (actions.isEmpty()) {
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        KiyoriGlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(8.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                actions.chunked(4).forEach { rowActions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowActions.forEach { action ->
                            WebElementActionCard(
                                action = action,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(4 - rowActions.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebElementActionCard(
    action: WebElementActionUi,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val semanticTone =
        when (action.tone) {
            WebElementActionTone.PRIMARY -> KiyoriSemanticTone.BLUE
            WebElementActionTone.IMAGE -> KiyoriSemanticTone.PURPLE
            WebElementActionTone.COPY -> KiyoriSemanticTone.CYAN
            WebElementActionTone.BLOCK -> KiyoriSemanticTone.RED
        }
    Column(
        modifier =
            modifier
                .heightIn(min = 82.dp)
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.control)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    role = Role.Button,
                    onClick = action.onClick,
                )
                .padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KiyoriSemanticIconBadge(
            imageVector = action.icon,
            tone = semanticTone,
            toneIsAuthoritative = true,
            contentDescription = null,
            containerSize = 40.dp,
            iconSize = 19.dp,
            shape = KiyoriUiShapes.control,
        )
        Text(
            text = action.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

private fun webElementActionUi(
    action: BrowserWebElementAction,
    state: WebSessionWebElementActionState,
    onDismiss: () -> Unit,
    onOpenInNewTab: (String, Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onCopyText: () -> Unit,
    onOpenExternal: (String) -> Unit,
    onSelectText: (Double, Double) -> Unit,
    onOpenImage: () -> Unit,
    onOpenImageMode: () -> Unit,
    onSaveImage: () -> Unit,
    onRecognizeQrCode: () -> Unit,
    onBlockElementQuick: () -> Unit,
    onBlockElementAdvanced: () -> Unit,
    onBlockUrl: (String) -> Unit,
): WebElementActionUi =
    when (action) {
        BrowserWebElementAction.OPEN_NEW_WINDOW ->
            WebElementActionUi(
                Icons.AutoMirrored.Outlined.OpenInNew,
                "新窗口打开",
                "在前台新窗口打开链接",
                WebElementActionTone.PRIMARY,
            ) {
                state.browserOpenUrl()?.let { url ->
                    onDismiss()
                    onOpenInNewTab(url, true)
                }
            }
        BrowserWebElementAction.OPEN_BACKGROUND ->
            WebElementActionUi(
                Icons.Filled.AddBox,
                "后台打开",
                "保留当前网页并创建窗口",
                WebElementActionTone.PRIMARY,
            ) {
                state.browserOpenUrl()?.let { url ->
                    onDismiss()
                    onOpenInNewTab(url, false)
                }
            }
        BrowserWebElementAction.VIEW_IMAGE ->
            WebElementActionUi(
                Icons.Filled.Fullscreen,
                "全屏查看",
                "完整显示当前图片",
                WebElementActionTone.IMAGE,
                onOpenImage,
            )
        BrowserWebElementAction.SAVE_IMAGE ->
            WebElementActionUi(
                Icons.Outlined.Download,
                "保存图片",
                "进入浏览器下载流程",
                WebElementActionTone.IMAGE,
                onSaveImage,
            )
        BrowserWebElementAction.IMAGE_MODE ->
            WebElementActionUi(
                Icons.Filled.Collections,
                "看图模式",
                "浏览当前网页中的图片",
                WebElementActionTone.IMAGE,
                onOpenImageMode,
            )
        BrowserWebElementAction.COPY_LINK ->
            WebElementActionUi(
                Icons.Filled.Link,
                "复制链接",
                "复制元素跳转链接",
                WebElementActionTone.COPY,
            ) {
                state.linkUrl?.let(onCopyUrl)
            }
        BrowserWebElementAction.COPY_IMAGE_LINK ->
            WebElementActionUi(
                Icons.Filled.Image,
                "复制图片链接",
                "复制当前图片资源地址",
                WebElementActionTone.COPY,
            ) {
                state.imageUrl()?.let(onCopyUrl)
            }
        BrowserWebElementAction.COPY_RESOURCE_LINK ->
            WebElementActionUi(
                Icons.Filled.Link,
                "复制资源链接",
                "复制当前资源地址",
                WebElementActionTone.COPY,
            ) {
                state.resourceUrl?.let(onCopyUrl)
            }
        BrowserWebElementAction.OPEN_EXTERNAL ->
            WebElementActionUi(
                Icons.Filled.Language,
                "外部打开",
                "交给其他应用处理",
                WebElementActionTone.PRIMARY,
            ) {
                state.externalOpenUrl()?.let { url ->
                    onDismiss()
                    onOpenExternal(url)
                }
            }
        BrowserWebElementAction.COPY_TEXT ->
            WebElementActionUi(
                Icons.Outlined.ContentCopy,
                "复制文本",
                "复制当前元素文本",
                WebElementActionTone.COPY,
                onCopyText,
            )
        BrowserWebElementAction.SELECT_TEXT ->
            WebElementActionUi(
                Icons.Filled.SelectAll,
                "选择文本",
                "调整普通网页正文选区",
                WebElementActionTone.COPY,
            ) {
                onDismiss()
                onSelectText(state.clientX, state.clientY)
            }
        BrowserWebElementAction.RECOGNIZE_QR ->
            WebElementActionUi(
                Icons.Filled.QrCodeScanner,
                "识别二维码",
                "读取图片中的二维码内容",
                WebElementActionTone.IMAGE,
                onRecognizeQrCode,
            )
        BrowserWebElementAction.BLOCK_ELEMENT_QUICK ->
            WebElementActionUi(
                Icons.Filled.Block,
                "拦截元素",
                "立即保存当前元素规则",
                WebElementActionTone.BLOCK,
                onBlockElementQuick,
            )
        BrowserWebElementAction.BLOCK_ELEMENT_ADVANCED ->
            WebElementActionUi(
                Icons.Filled.TouchApp,
                "拦截网页元素",
                "进入标记工作台精细调整",
                WebElementActionTone.BLOCK,
                onBlockElementAdvanced,
            )
        BrowserWebElementAction.BLOCK_URL ->
            WebElementActionUi(
                Icons.Filled.LinkOff,
                "拦截过滤网址",
                "保存当前资源或跳转网址规则",
                WebElementActionTone.BLOCK,
            ) {
                state.blockableUrl()?.let { url ->
                    onDismiss()
                    onBlockUrl(url)
                }
            }
    }

@Composable
internal fun WebSessionQrCodeDialog(
    state: WebSessionQrCodeState,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Filled.QrCodeScanner,
                    tone = KiyoriSemanticTone.CYAN,
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Text(
                    text = "识别二维码",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (state.status) {
                    BrowserQrCodeUiStatus.LOADING -> {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        Text(
                            text = "正在读取图片并识别二维码",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BrowserQrCodeUiStatus.SUCCESS -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = mist.sunkenFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            SelectionContainer {
                                Text(
                                    text = state.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                )
                            }
                        }
                    }
                    BrowserQrCodeUiStatus.IMAGE_LOAD_FAILED ->
                        Text(
                            text = "图片加载失败，无法识别二维码",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    BrowserQrCodeUiStatus.NOT_RECOGNIZED ->
                        Text(
                            text = "当前图片中没有识别到二维码",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                }
            }
        },
        dismissButton = {
            if (state.status == BrowserQrCodeUiStatus.SUCCESS) {
                KiyoriDialogDismissButton(text = "关闭", onClick = onDismiss)
            }
        },
        confirmButton = {
            if (state.status == BrowserQrCodeUiStatus.SUCCESS) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("复制内容")
                    }
                    if (isHttpBrowserNetworkUrl(state.content)) {
                        KiyoriDialogConfirmButton(text = "打开网页", onClick = onOpen)
                    }
                }
            } else {
                KiyoriDialogConfirmButton(text = "关闭", onClick = onDismiss)
            }
        },
    )
}

private fun webElementTargetLabel(targetKind: BrowserWebElementTargetKind): String =
    when (targetKind) {
        BrowserWebElementTargetKind.IMAGE_LINK -> "图片链接"
        BrowserWebElementTargetKind.IMAGE -> "图片"
        BrowserWebElementTargetKind.LINK -> "网页链接"
        BrowserWebElementTargetKind.MEDIA_LINK -> "媒体链接"
        BrowserWebElementTargetKind.MEDIA -> "媒体资源"
        BrowserWebElementTargetKind.TEXT -> "网页文本"
        BrowserWebElementTargetKind.ELEMENT -> "网页元素"
    }

@Composable
internal fun WebSessionAdMarkingWorkbench(
    state: WebSessionAdMarkingState,
    onMove: (BrowserAdMarkingMove) -> Unit,
    onSetPreview: (Boolean) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    onExit: () -> Unit,
    onEditRule: () -> Unit,
    onOpenHtmlEditor: () -> Unit,
    onClearIntercept: () -> Unit,
    onOpenNavigationPolicy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var infoTab by remember(state.sessionId, state.pageUrl) { mutableStateOf(AdMarkingInfoTab.RULE) }
    val mist = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        color = mist.sheetFallbackFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(WEB_SESSION_AD_MARKING_WORKBENCH_HEIGHT_DP.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .height(44.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AdMarkingTopButton(
                    label = "拦截规则",
                    selected = infoTab == AdMarkingInfoTab.RULE,
                    onClick = { infoTab = AdMarkingInfoTab.RULE },
                    modifier = Modifier.weight(1.7f),
                )
                AdMarkingTopButton(
                    label = "节点",
                    selected = infoTab == AdMarkingInfoTab.NODE,
                    onClick = { infoTab = AdMarkingInfoTab.NODE },
                    modifier = Modifier.weight(1f),
                )
                AdMarkingTopButton(
                    label = "HTML",
                    enabled = state.html.isNotBlank(),
                    onClick = onOpenHtmlEditor,
                    modifier = Modifier.weight(1.15f),
                )
                AdMarkingTopButton(
                    label = "父",
                    enabled = state.selector.isNotBlank(),
                    onClick = { onMove(BrowserAdMarkingMove.PARENT) },
                    modifier = Modifier.weight(0.78f),
                )
                AdMarkingTopButton(
                    label = "兄",
                    enabled = state.selector.isNotBlank(),
                    onClick = { onMove(BrowserAdMarkingMove.PREVIOUS_SIBLING) },
                    modifier = Modifier.weight(0.78f),
                )
                AdMarkingTopButton(
                    label = "弟",
                    enabled = state.selector.isNotBlank(),
                    onClick = { onMove(BrowserAdMarkingMove.NEXT_SIBLING) },
                    modifier = Modifier.weight(0.78f),
                )
                AdMarkingTopButton(
                    label = "子",
                    enabled = state.selector.isNotBlank(),
                    onClick = { onMove(BrowserAdMarkingMove.FIRST_CHILD) },
                    modifier = Modifier.weight(0.78f),
                )
                IconButton(onClick = onExit, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭标记广告",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = when (infoTab) {
                            AdMarkingInfoTab.RULE -> "拦截规则"
                            AdMarkingInfoTab.NODE ->
                                "节点 HTML · <${state.tagName.ifBlank { "node" }}>"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.domain.isNotBlank()) {
                        KiyoriStatusChip(
                            text = "${state.domain} · ${state.tagName.ifBlank { "未选" }}",
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    SelectionContainer {
                        Text(
                            text =
                                when (infoTab) {
                                    AdMarkingInfoTab.RULE ->
                                        state.selector.ifBlank { "点击网页中的任意元素开始标记" }
                                    AdMarkingInfoTab.NODE ->
                                        state.html.ifBlank { "尚未捕获当前节点 HTML" }
                                },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            if (infoTab == AdMarkingInfoTab.RULE) {
                HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                Row(
                    modifier =
                        Modifier
                            .height(WEB_SESSION_BROWSER_BOTTOM_CONTENT_HEIGHT_DP.dp)
                            .fillMaxWidth()
                            .padding(
                                horizontal = 6.dp,
                                vertical = WEB_SESSION_AD_MARKING_FOOTER_VERTICAL_PADDING_DP.dp,
                            ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AdMarkingFooterButton(
                        label = "保存规则",
                        enabled = state.selector.isNotBlank() && state.domain.isNotBlank(),
                        emphasized = true,
                        onClick = onSave,
                        modifier = Modifier.weight(1.05f),
                    )
                    AdMarkingFooterButton(
                        label = "编辑规则",
                        enabled = state.selector.isNotBlank(),
                        onClick = onEditRule,
                        modifier = Modifier.weight(1.05f),
                    )
                    AdMarkingFooterButton(
                        label = if (state.previewing) "恢复" else "预览",
                        enabled = state.selector.isNotBlank(),
                        selected = state.previewing,
                        onClick = { onSetPreview(!state.previewing) },
                        modifier = Modifier.weight(0.72f),
                    )
                    AdMarkingFooterButton(
                        label = "重置",
                        onClick = onReset,
                        modifier = Modifier.weight(0.72f),
                    )
                    AdMarkingFooterButton(
                        label = "清除拦截",
                        enabled = state.domain.isNotBlank(),
                        onClick = onClearIntercept,
                        modifier = Modifier.weight(1.18f),
                    )
                    AdMarkingFooterButton(
                        label = "拦截网站跳转",
                        selected =
                            state.navigationPolicy !=
                                BrowserAdMarkingNavigationPolicy.DEFAULT,
                        onClick = onOpenNavigationPolicy,
                        modifier = Modifier.weight(1.68f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AdMarkingTopButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = WebSessionBrowserMenuTone.AD_MARKING.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .heightIn(min = 38.dp)
            .kiyoriPressScale(interaction, enabled = enabled)
            .clip(KiyoriUiShapes.control)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = KiyoriUiShapes.control,
        color = if (selected) toneColors.container else Color.Transparent,
        contentColor = if (selected) toneColors.icon else MaterialTheme.colorScheme.onSurface,
        border = if (selected) {
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, toneColors.icon.copy(alpha = 0.35f))
        } else {
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline.copy(alpha = 0.55f))
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color =
                    if (enabled) {
                        Color.Unspecified
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AdMarkingFooterButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    emphasized: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = WebSessionBrowserMenuTone.AD_MARKING.resolveColors()
    val interaction = remember { MutableInteractionSource() }
    val active = selected || emphasized
    Surface(
        modifier =
            modifier
                .height(WEB_SESSION_AD_MARKING_FOOTER_BUTTON_HEIGHT_DP.dp)
                .kiyoriPressScale(interaction, enabled = enabled)
                .clip(KiyoriUiShapes.control)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
        shape = KiyoriUiShapes.control,
        color = if (active) toneColors.container else mist.pillFill,
        contentColor = if (active) toneColors.icon else MaterialTheme.colorScheme.onSurface,
        border =
            BorderStroke(
                KiyoriSurfaceTokens.outlineWidth,
                if (enabled) {
                    if (active) toneColors.icon.copy(alpha = 0.42f) else mist.pillHairline
                } else {
                    mist.pillHairline.copy(alpha = 0.4f)
                },
            ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                color =
                    if (enabled) {
                        Color.Unspecified
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                    },
            )
        }
    }
}

private enum class AdMarkingInfoTab {
    RULE,
    NODE,
}

@Composable
internal fun WebSessionAdMarkingRuleEditor(
    ruleDraft: String,
    onRuleDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onPreview: () -> Unit,
    onConfirm: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "编辑拦截规则",
            onClose = dismissDrawer,
            compact = true,
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onPreview,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("预览", fontWeight = FontWeight.Medium)
                    }
                    KiyoriPrimaryButton(
                        text = "保存",
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                    )
                }
            },
        ) {
            KiyoriInlineNotice(
                title = "支持 hiker 路径规则与标准 CSS selector",
                message = "预览或保存只更新当前工作台，仍需点击“保存规则”才会持久化。",
                icon = Icons.Filled.Code,
                tone = KiyoriSemanticTone.RED,
            )
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = ruleDraft,
                    onValueChange = onRuleDraftChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 200.dp),
                    minLines = 3,
                    maxLines = 8,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    label = { Text("拦截规则") },
                )
            }
        }
    }
}

@Composable
internal fun WebSessionAdMarkingClearConfirmation(
    domain: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Filled.Block,
                    tone = KiyoriSemanticTone.RED,
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Text("温馨提示", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "确定要清除 ${domain.ifBlank { "当前网站" }} 下的所有自定义广告拦截规则吗？",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "当前网页域名",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = domain.ifBlank { "未识别当前网站域名" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Text(
                    text = "确认后将立即删除该域名下由你添加的元素规则和明确指向该域名的网址规则，原来标记的广告会重新显示。订阅规则和无域名范围的全局规则不受影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            KiyoriDialogDismissButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            KiyoriDialogConfirmButton(text = "确定", destructive = true, onClick = onConfirm)
        },
    )
}

@Composable
internal fun WebSessionAdMarkingNavigationPolicySheet(
    selectedPolicy: BrowserAdMarkingNavigationPolicy,
    onDismiss: () -> Unit,
    onSelect: (BrowserAdMarkingNavigationPolicy) -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val policies = remember { browserAdMarkingSelectablePolicies() }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "拦截网站跳转",
            onClose = dismissDrawer,
            compact = true,
        ) {
            KiyoriInlineNotice(
                title = "仅作用于跨域跳转",
                message = "退出“标记广告”后，仅处理当前网页发起的跨域跳转；站内链接仍正常打开。标记模式本身始终禁止任何跳转。",
                icon = Icons.Outlined.Info,
                tone = KiyoriSemanticTone.ORANGE,
            )
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
            ) {
                policies.forEachIndexed { index, policy ->
                    KiyoriSheetActionRow(
                        title = navigationPolicyLabel(policy),
                        subtitle = navigationPolicyDescription(policy),
                        icon =
                            when (policy) {
                                BrowserAdMarkingNavigationPolicy.DEFAULT -> Icons.Filled.Public
                                BrowserAdMarkingNavigationPolicy.ASK -> Icons.AutoMirrored.Outlined.HelpOutline
                                BrowserAdMarkingNavigationPolicy.BLOCK -> Icons.Filled.Block
                            },
                        iconTone =
                            when (policy) {
                                BrowserAdMarkingNavigationPolicy.DEFAULT -> KiyoriSemanticTone.BLUE
                                BrowserAdMarkingNavigationPolicy.ASK -> KiyoriSemanticTone.ORANGE
                                BrowserAdMarkingNavigationPolicy.BLOCK -> KiyoriSemanticTone.RED
                            },
                        selected = policy == selectedPolicy,
                        onClick = {
                            onSelect(policy)
                            dismissDrawer()
                        },
                    )
                    if (index != policies.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = mist.rowDivider,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebSessionAdMarkingNavigationRequestDialog(
    request: WebSessionAdMarkingNavigationRequest,
    onDismiss: () -> Unit,
    onAllow: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    tone = KiyoriSemanticTone.ORANGE,
                    toneIsAuthoritative = true,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    shape = KiyoriUiShapes.control,
                )
                Text("确认跳转", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("网页请求打开外部网站：", style = MaterialTheme.typography.bodyMedium)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = request.url,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
                if (request.text.isNotBlank()) {
                    Text(
                        text = request.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        dismissButton = {
            KiyoriDialogDismissButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            KiyoriDialogConfirmButton(text = "允许跳转", onClick = onAllow)
        },
    )
}

private fun navigationPolicyLabel(policy: BrowserAdMarkingNavigationPolicy): String =
    when (policy) {
        BrowserAdMarkingNavigationPolicy.DEFAULT -> "默认允许"
        BrowserAdMarkingNavigationPolicy.ASK -> "跳转前询问"
        BrowserAdMarkingNavigationPolicy.BLOCK -> "拦截跳转"
    }

private fun navigationPolicyDescription(policy: BrowserAdMarkingNavigationPolicy): String =
    when (policy) {
        BrowserAdMarkingNavigationPolicy.DEFAULT ->
            "正常浏览时允许站内与跨域链接按网页原有行为跳转"
        BrowserAdMarkingNavigationPolicy.ASK ->
            "正常浏览点击跨域链接时先显示确认弹窗"
        BrowserAdMarkingNavigationPolicy.BLOCK ->
            "正常浏览时阻止跨域链接，点击后不执行任何跳转"
    }
