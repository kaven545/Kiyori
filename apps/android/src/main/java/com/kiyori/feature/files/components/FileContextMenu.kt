package com.kiyori.feature.files.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.ui.components.KiyoriContentTheme
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.browser.WebSessionBrowserMenuIconBadge
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.browser.chrome.*
import com.kiyori.feature.browser.chrome.BottomMenuAction
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_BOTTOM_CENTER_SLOT_WEIGHT
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_HORIZONTAL_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_BOTTOM_SIDE_SLOT_WEIGHT
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_CELL_HORIZONTAL_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_END_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_LABEL_HEIGHT_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_ROW_SPACING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_START_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_TOP_PADDING_DP
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriBottomBarRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileContextMenu(
    showMenu: Boolean, onDismissRequest: () -> Unit, contextMenuFile: FileItem?,
    fullPath: String, environmentLabel: String, onExit: () -> Unit, onSettings: () -> Unit, onSelect: () -> Unit, onOpen: () -> Unit,
    onCopy: () -> Unit, onRename: () -> Unit, writing: Boolean,
    onMove: () -> Unit, onDelete: () -> Unit, onTools: () -> Unit, onZip: () -> Unit,
    onProperties: () -> Unit, onShare: () -> Unit, onBookmark: () -> Unit,
    onExtract: () -> Unit, onWorkspace: () -> Unit, onInvertSelection: () -> Unit, allSelected: Boolean,
    localActions: Boolean, selectionCount: Int,
    onClearSelection: () -> Unit, onSelectAll: () -> Unit,
    onPaste: () -> Unit, canPaste: Boolean,
    sourceIsLeft: Boolean = true, recycleBin: Boolean = false, onRestore: () -> Unit = {},
    canSelect: Boolean = true, allArchives: Boolean = false,
    // 分类视图复用完整菜单几何；未接入的操作必须禁用，不能把索引相对路径交给目录操作。
    indexedFiles: Boolean = false,
    indexedLabel: String = "分类",
    toolsEnabled: Boolean = true,
    zipEnabled: Boolean = !indexedFiles,
    archiveBrowsing: Boolean = false,
    archiveExtractEnabled: Boolean = true,
) {
    if (!showMenu) return
    val hasItem = contextMenuFile != null && selectionCount > 0
    val singleItem = hasItem && selectionCount <= 1
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    fun close(action: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        visible = false
        scope.launch {
            if (!reducedMotion) delay(KiyoriMotion.DURATION_SHORT_MS.toLong())
            latestDismiss()
            action?.invoke()
        }
    }
    LaunchedEffect(Unit) { visible = true }
    val actions = listOf(
        MenuAction(if (recycleBin) "恢复" else "复制", if (recycleBin) Icons.Outlined.Restore else Icons.Outlined.ContentCopy, KiyoriIconRole.DOCUMENT, !writing && hasItem && (localActions || recycleBin), if (recycleBin) onRestore else onCopy),
        MenuAction("移动", Icons.AutoMirrored.Outlined.DriveFileMove, KiyoriIconRole.FOLDER, !writing && localActions && hasItem && !recycleBin, onMove),
        MenuAction("粘贴", Icons.Outlined.ContentPaste, KiyoriIconRole.DOWNLOAD, canPaste && !indexedFiles, onPaste),
        MenuAction(if (recycleBin) "永久删除" else "删除", Icons.Outlined.DeleteOutline, KiyoriIconRole.DANGER, !writing && (localActions || recycleBin) && hasItem, onDelete),
        MenuAction(if (selectionCount > 1) "批量改名" else "重命名", Icons.Outlined.DriveFileRenameOutline, KiyoriIconRole.SITE_SETTINGS, !writing && localActions && hasItem && !recycleBin , onRename),
        MenuAction("压缩", Icons.Outlined.FolderZip, KiyoriIconRole.BACKUP, !writing && localActions && hasItem && zipEnabled, onZip),
        MenuAction(if (archiveBrowsing) "解压当前压缩包" else "解压", Icons.Outlined.Unarchive, KiyoriIconRole.UPLOAD,
            !writing && (archiveBrowsing && archiveExtractEnabled || localActions && hasItem && allArchives), onExtract),
        MenuAction("分享", Icons.Outlined.Share, KiyoriIconRole.LINK, !writing && localActions && hasItem, onShare),
        MenuAction("属性", Icons.Outlined.Info, KiyoriIconRole.STORAGE, !writing && hasItem && (localActions || recycleBin), onProperties),
        MenuAction("工具箱", KiyoriActionIcons.toolbox, KiyoriIconRole.TOOLS, toolsEnabled, onTools),
        MenuAction(if (allSelected) "全不选" else "全选", Icons.Outlined.SelectAll, KiyoriIconRole.SECURITY, canSelect, if (allSelected) onClearSelection else onSelectAll),
        MenuAction("反选", Icons.Outlined.FlipToBack, KiyoriIconRole.AUTOMATION, canSelect, onInvertSelection),
        MenuAction("打开方式", Icons.AutoMirrored.Outlined.OpenInNew, KiyoriIconRole.BROWSER, singleItem && !writing && localActions && !contextMenuFile.isDirectory, onOpen),
        MenuAction("加书签", Icons.Outlined.BookmarkAdd, KiyoriIconRole.FAVORITE, singleItem && !recycleBin && !indexedFiles && !archiveBrowsing, onBookmark),
        MenuAction("加项目", Icons.Outlined.Workspaces, KiyoriIconRole.ACCOUNT, singleItem && !recycleBin && contextMenuFile.isDirectory && !indexedFiles && !archiveBrowsing, onWorkspace),
    )
    // 复用浏览器菜单几何和动画：无展开锚点，手势只滚动内容，不能把菜单上拉为全屏。
    KiyoriContentTheme {
        Dialog(onDismissRequest = { close() }, properties = DialogProperties(
            usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false,
            // 全屏遮罩覆盖状态栏，避免窗口避让后露出顶部亮色条。
            decorFitsSystemWindows = false,
        )) {
            KiyoriDialogOwnsScrim()
            BackHandler { close() }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(kiyoriSurfaceColors().modalScrim)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { close() },
                            ),
                    )
                }
                val maximumHeight = maxHeight * 0.85f
                val mist = kiyoriMistBackdropColors()
                val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val sheetShape = KiyoriUiShapes.sheet
                val handleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.28f else 0.18f)
                AnimatedVisibility(
                    visible,
                    Modifier.align(Alignment.BottomCenter),
                    enter = if (reducedMotion) fadeIn(snap()) else fadeIn(KiyoriMotion.standardEffectsSpec(false)) + slideInVertically(KiyoriMotion.standardEffectsSpec(false)) { it / 4 },
                    exit = if (reducedMotion) fadeOut(snap()) else fadeOut(KiyoriMotion.fastEffectsSpec(false)) + slideOutVertically(KiyoriMotion.fastEffectsSpec(false)) { it / 4 },
                ) {
                    Surface(
                        shape = sheetShape,
                        color = mist.sheetFallbackFill,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maximumHeight)
                            .shadow(
                                elevation = if (isDark) 24.dp else 16.dp,
                                shape = sheetShape,
                                ambientColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f),
                                spotColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f),
                            )
                            .clip(sheetShape)
                            .kiyoriMistBackdrop(mist, glow = false)
                            .drawWithContent {
                                drawContent()
                                val radiusPx = 28.dp.toPx()
                                val hairlineStroke = KiyoriSurfaceTokens.outlineWidth.toPx()
                                drawRoundRect(
                                    color = mist.sheetHairline,
                                    topLeft = Offset(hairlineStroke / 2f, hairlineStroke / 2f),
                                    size = Size(size.width - hairlineStroke, size.height + radiusPx),
                                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                                    style = Stroke(width = hairlineStroke),
                                )
                                val rimStroke = 1.dp.toPx()
                                drawLine(
                                    color = mist.sheetRim,
                                    start = Offset(radiusPx, rimStroke),
                                    end = Offset(size.width - radiusPx, rimStroke),
                                    strokeWidth = rimStroke,
                                )
                            },
                    ) {
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                            .padding(start = WEB_SESSION_BROWSER_MENU_START_PADDING_DP.dp, top = 8.dp,
                                end = WEB_SESSION_BROWSER_MENU_END_PADDING_DP.dp, bottom = 0.dp),
                            verticalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_MENU_ROW_SPACING_DP.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp, bottom = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 4.dp)
                                        .clip(KiyoriUiShapes.pill)
                                        .background(handleColor),
                                )
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${if (indexedFiles) indexedLabel else if (sourceIsLeft) "左栏" else "右栏"} · ${if (recycleBin) "回收站" else environmentLabel} · ${if (hasItem) "已选 ${selectionCount.coerceAtLeast(1)} 项" else "未选择"}",
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    fullPath,
                                    maxLines = 1,
                                    overflow = TextOverflow.StartEllipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (archiveBrowsing) Text("压缩包只读浏览，修改请先解压。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else if (!localActions && !recycleBin) Text("当前位置仅支持浏览", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            actions.chunked(5).forEach { row ->
                                Row(Modifier.fillMaxWidth()) {
                                    row.forEach { action ->
                                        val cellInteraction = remember { MutableInteractionSource() }
                                        Surface(
                                            onClick = { close(action.action) },
                                            enabled = action.enabled && !closing,
                                            interactionSource = cellInteraction,
                                            color = Color.Transparent,
                                            shape = KiyoriUiShapes.control,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .kiyoriPressScale(cellInteraction, enabled = action.enabled && !closing)
                                                .alpha(if (action.enabled) 1f else 0.38f),
                                        ) {
                                            Column(Modifier.padding(horizontal = WEB_SESSION_BROWSER_MENU_CELL_HORIZONTAL_PADDING_DP.dp,
                                                vertical = WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                WebSessionBrowserMenuIconBadge(imageVector = action.icon, role = action.role, contentDescription = null, containerSize = WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP.dp, iconSize = WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP.dp)
                                                Spacer(Modifier.height(WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP.dp))
                                                Text(action.label, Modifier.fillMaxWidth().heightIn(min = WEB_SESSION_BROWSER_MENU_LABEL_HEIGHT_DP.dp),
                                                    style = MaterialTheme.typography.labelSmall, maxLines = 2,
                                                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(
                                thickness = KiyoriSurfaceTokens.outlineWidth,
                                color = mist.chromeHairline,
                            )
                            KiyoriBottomBarRow(
                                windowInsets = WindowInsets(0, 0, 0, 0),
                                horizontalPadding = WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_HORIZONTAL_PADDING_DP.dp,
                            ) {
                                BottomMenuAction("关闭", R.drawable.ic_kiyori_tool_power, { close(onExit) }, WebSessionBrowserMenuTone.EXIT_BROWSER,
                                    weight = WEB_SESSION_BROWSER_MENU_BOTTOM_SIDE_SLOT_WEIGHT.toFloat())
                                BottomMenuAction("收起", R.drawable.ic_kiyori_tool_collapse, { close() }, WebSessionBrowserMenuTone.COLLAPSE,
                                    weight = WEB_SESSION_BROWSER_MENU_BOTTOM_CENTER_SLOT_WEIGHT.toFloat())
                                BottomMenuAction("设置", R.drawable.ic_kiyori_tool_settings, { close(onSettings) }, WebSessionBrowserMenuTone.SETTINGS,
                                    weight = WEB_SESSION_BROWSER_MENU_BOTTOM_SIDE_SLOT_WEIGHT.toFloat())
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class MenuAction(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val role: KiyoriIconRole, val enabled: Boolean, val action: () -> Unit)
