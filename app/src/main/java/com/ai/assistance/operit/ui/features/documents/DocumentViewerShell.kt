package com.ai.assistance.operit.ui.features.documents

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Segment
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WebSessionBrowserWindowCountIcon

/** chrome 收起动画时长；正文不参与这段动画，只有栏自身平移。 */
private const val DOCUMENT_CHROME_ANIMATION_MILLIS = 240

/**
 * 沉浸式查看页骨架。
 *
 * 正文的 padding 恒等于**展开**后的栏高度，栏只做平移。若改成随可见性变化的 padding，
 * 每次显隐都会让全文重新测量，长文档上表现为明显卡顿与阅读位置漂移。
 */
@Composable
internal fun DocumentViewerScaffold(
    chromeVisible: Boolean,
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val topOffset by animateFloatAsState(if (chromeVisible) 0f else -topHeight.toFloat(),
        tween(DOCUMENT_CHROME_ANIMATION_MILLIS), label = "documentChromeTop")
    val bottomOffset by animateFloatAsState(if (chromeVisible) 0f else bottomHeight.toFloat(),
        tween(DOCUMENT_CHROME_ANIMATION_MILLIS), label = "documentChromeBottom")
    Box(modifier.fillMaxSize()) {
        content(PaddingValues(top = with(density) { topHeight.toDp() }, bottom = with(density) { bottomHeight.toDp() }))
        Box(Modifier.align(Alignment.TopCenter).onSizeChanged { topHeight = it.height }
            .graphicsLayer { translationY = topOffset }) { topBar() }
        Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomHeight = it.height }
            .graphicsLayer { translationY = bottomOffset }) { bottomBar() }
    }
}

/** 顶部整块：标题行 + 可选第二行 + 可选查找栏。三者一起平移，不各自独立显隐。 */
@Composable
internal fun DocumentViewerTopChrome(title: String, subtitle: String?, onBack: () -> Unit, backEnabled: Boolean,
    actions: List<DocumentViewerBarItem>, onAction: (DocumentViewerAction) -> Unit, onBlocked: (String) -> Unit,
    openedCount: Int, secondRow: (@Composable () -> Unit)? = null, findBar: (@Composable () -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth()) {
            DocumentTopBar(title = title, onBack = onBack, backEnabled = backEnabled, subtitle = subtitle, actions = {
                actions.forEach { item -> DocumentViewerChromeButton(item, openedCount, onAction, onBlocked) }
            })
            secondRow?.invoke()
            findBar?.invoke()
        }
    }
}

/** 底部整块：可选情境行 + 固定五格。 */
@Composable
internal fun DocumentViewerBottomChrome(items: List<DocumentViewerBarItem>, onAction: (DocumentViewerAction) -> Unit,
    onBlocked: (String) -> Unit, contextRow: (@Composable () -> Unit)? = null) {
    require(items.size == 5) { "底部必须恒为五格，格式之间不能让图标位置跳动" }
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth()) {
            contextRow?.let { it(); HorizontalDivider() }
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                items.forEach { item ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        DocumentViewerChromeButton(item, 0, onAction, onBlocked)
                    }
                }
            }
        }
    }
}

/**
 * 置灰项不是不可点：点击会直接说明原因。
 * 真正禁用会让用户只看到一个灰图标，无从判断是格式限制、文档过大还是正在写入。
 */
@Composable
private fun DocumentViewerChromeButton(item: DocumentViewerBarItem, openedCount: Int,
    onAction: (DocumentViewerAction) -> Unit, onBlocked: (String) -> Unit) {
    val description = item.blockedReason?.let { "${item.label}，${it}" } ?: item.label
    val tint = when {
        !item.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        item.selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(Modifier.size(48.dp).semantics { contentDescription = description }
        .clickable { item.blockedReason?.let(onBlocked) ?: onAction(item.action) },
        contentAlignment = Alignment.Center) {
        if (item.action == DocumentViewerAction.OPENED_DOCUMENTS) WebSessionBrowserWindowCountIcon(openedCount)
        else Icon(documentViewerIcon(item.action), null, Modifier.alpha(if (item.enabled) 1f else .38f), tint = tint)
    }
}

internal fun documentViewerIcon(action: DocumentViewerAction): ImageVector = when (action) {
    DocumentViewerAction.SAVE_COPY -> Icons.Outlined.SaveAs
    DocumentViewerAction.OPENED_DOCUMENTS -> Icons.Outlined.Layers
    DocumentViewerAction.SHARE -> Icons.Outlined.Share
    DocumentViewerAction.FILE_DRAWER -> Icons.Outlined.Menu
    DocumentViewerAction.MODE_EDIT -> Icons.Outlined.Edit
    DocumentViewerAction.MODE_READ -> Icons.AutoMirrored.Outlined.MenuBook
    DocumentViewerAction.AI -> Icons.Outlined.AutoAwesome
    DocumentViewerAction.FIND -> Icons.Outlined.Search
    DocumentViewerAction.TOOLS -> Icons.Outlined.Handyman
    DocumentViewerAction.OUTLINE -> Icons.AutoMirrored.Outlined.Segment
    DocumentViewerAction.NARRATE -> Icons.Outlined.RecordVoiceOver
    DocumentViewerAction.PAGE_LAYOUT -> Icons.Outlined.FormatSize
    DocumentViewerAction.SETTINGS -> Icons.Outlined.Settings
}
