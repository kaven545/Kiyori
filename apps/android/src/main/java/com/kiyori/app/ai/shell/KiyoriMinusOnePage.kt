package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material3.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.design.theme.KiyoriSemanticColors
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.data.preferences.*
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.kiyoriIconColors
import kotlinx.coroutines.launch
import com.kiyori.feature.browser.WebSessionBrowserMenuIconBadge
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.browser.resolveColors
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame

internal enum class KiyoriMinusOneDataAction {
    NONE,
    OPEN_FAVORITES_DRAWER,
    OPEN_BOOKMARK_DRAWER,
    OPEN_HISTORY_DRAWER,
    OPEN_DOWNLOAD_DRAWER,
}

internal data class KiyoriMinusOneDataItem(
    val title: String,
    val count: Int,
    val icon: ImageVector,
    val tone: WebSessionBrowserMenuTone,
    val action: KiyoriMinusOneDataAction = KiyoriMinusOneDataAction.NONE,
)

/** 快捷工具的导航意图；页面只声明意图，实际目的地由 Shell 回调解析。 */
internal enum class KiyoriMinusOneQuickToolAction {
    /** 产品保留入口：保持可点击外观，但不产生导航或副作用。 */
    NONE,
    OPEN_WEB_SEARCH,
    OPEN_TOOLBOX,
    OPEN_DATA_CLEANUP,
    OPEN_DATA_BACKUP,
    EXIT_APP,
    OPEN_AI_HOME, OPEN_BROWSER, OPEN_FILES_HOME, OPEN_DUAL_PANE_FILES, OPEN_PHOTO_WORKBENCH,
    OPEN_SCANNER, OPEN_SETTINGS_HOME, OPEN_SETTINGS_SEARCH, OPEN_ACCOUNT_CONNECTIONS,
    OPEN_APPEARANCE_SETTINGS, OPEN_NETWORK_PROXY, OPEN_AD_BLOCK, OPEN_PERMISSIONS, OPEN_TOOLBOX_ITEM,
}

internal enum class KiyoriMinusOneQuickToolSource(val label: String) {
    DEFAULT_BUILTIN("默认内置"), EXTRA_BUILTIN("常用页面与设置"), TOOLBOX("工具箱"),
}

internal data class KiyoriMinusOneQuickTool(
    val title: String,
    val icon: ImageVector,
    val role: KiyoriIconRole,
    val action: KiyoriMinusOneQuickToolAction,
    val id: String,
    val source: KiyoriMinusOneQuickToolSource = KiyoriMinusOneQuickToolSource.DEFAULT_BUILTIN,
    val description: String = "",
    val keywords: String = "",
    val toolboxItemId: String? = null,
    val useGlyphRoleWhenDefault: Boolean = false,
)

internal val kiyoriMinusOneDataItems =
    listOf(
        KiyoriMinusOneDataItem(
            title = "收藏",
            count = 0,
            icon = Icons.Default.Favorite,
            tone = WebSessionBrowserMenuTone.ADD_BOOKMARK,
            action = KiyoriMinusOneDataAction.OPEN_FAVORITES_DRAWER,
        ),
        KiyoriMinusOneDataItem(
            title = "书签",
            count = 0,
            icon = KiyoriActionIcons.bookmarks,
            tone = WebSessionBrowserMenuTone.BOOKMARKS,
            action = KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER,
        ),
        KiyoriMinusOneDataItem(
            title = "历史",
            count = 0,
            icon = KiyoriActionIcons.history,
            tone = WebSessionBrowserMenuTone.HISTORY,
            action = KiyoriMinusOneDataAction.OPEN_HISTORY_DRAWER,
        ),
        KiyoriMinusOneDataItem(
            title = "下载",
            count = 0,
            icon = Icons.Outlined.Download,
            tone = WebSessionBrowserMenuTone.DOWNLOADS,
            action = KiyoriMinusOneDataAction.OPEN_DOWNLOAD_DRAWER,
        ),
    )

// 与其他页面共用动作字形和按主题解析的功能色，相同图标默认与设置页、工具箱、抽屉保持一致。
internal val kiyoriMinusOneQuickTools =
    listOf(
        KiyoriMinusOneQuickTool("新版", KiyoriActionIcons.update, KiyoriIconRole.HISTORY, KiyoriMinusOneQuickToolAction.NONE, MINUS_ONE_TOOL_UPDATE, description = "新版保留入口", keywords = "更新"),
        KiyoriMinusOneQuickTool("手册", KiyoriActionIcons.reader, KiyoriIconRole.READING, KiyoriMinusOneQuickToolAction.NONE, MINUS_ONE_TOOL_MANUAL, description = "手册保留入口", keywords = "帮助 使用说明"),
        KiyoriMinusOneQuickTool("版本", KiyoriActionIcons.information, KiyoriIconRole.ABOUT, KiyoriMinusOneQuickToolAction.NONE, MINUS_ONE_TOOL_VERSION, description = "版本保留入口", keywords = "关于"),
        KiyoriMinusOneQuickTool("搜索", KiyoriActionIcons.search, KiyoriIconRole.BROWSER, KiyoriMinusOneQuickToolAction.OPEN_WEB_SEARCH, MINUS_ONE_TOOL_SEARCH, description = "全屏网页搜索", keywords = "联网 search"),
        KiyoriMinusOneQuickTool("工具箱", KiyoriActionIcons.toolbox, KiyoriIconRole.TOOLS, KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX, MINUS_ONE_TOOL_TOOLBOX, description = "全部内置工具与扩展", keywords = "工具 目录"),
        KiyoriMinusOneQuickTool("清理", KiyoriActionIcons.clean, KiyoriIconRole.DOWNLOAD, KiyoriMinusOneQuickToolAction.OPEN_DATA_CLEANUP, MINUS_ONE_TOOL_CLEANUP, description = "数据与缓存清理", keywords = "存储 空间"),
        KiyoriMinusOneQuickTool("备份", KiyoriActionIcons.backup, KiyoriIconRole.BACKUP, KiyoriMinusOneQuickToolAction.OPEN_DATA_BACKUP, MINUS_ONE_TOOL_BACKUP, description = "数据备份与恢复", keywords = "导出 导入"),
        KiyoriMinusOneQuickTool("退出", KiyoriActionIcons.exit, KiyoriIconRole.DANGER, KiyoriMinusOneQuickToolAction.EXIT_APP, MINUS_ONE_TOOL_EXIT, description = "退出应用", keywords = "关闭"),
    )

internal val kiyoriMinusOneExtraBuiltinQuickTools: List<KiyoriMinusOneQuickTool> = listOf(
    KiyoriMinusOneQuickTool("AI 对话", KiyoriActionIcons.aiAssistant, KiyoriIconRole.AI, KiyoriMinusOneQuickToolAction.OPEN_AI_HOME, "builtin.ai_chat", description = "进入 AI 对话首页", keywords = "聊天 助手 chat"),
    KiyoriMinusOneQuickTool("浏览器", Icons.Outlined.Language, KiyoriIconRole.BROWSER, KiyoriMinusOneQuickToolAction.OPEN_BROWSER, "builtin.browser", description = "共享浏览器工作区", keywords = "网页 上网 web"),
    KiyoriMinusOneQuickTool("文件管理", Icons.Outlined.Folder, KiyoriIconRole.FOLDER, KiyoriMinusOneQuickToolAction.OPEN_FILES_HOME, "builtin.files", description = "文件管理首页", keywords = "文件 存储"),
    KiyoriMinusOneQuickTool("双栏文件", Icons.Outlined.FolderOpen, KiyoriIconRole.STORAGE, KiyoriMinusOneQuickToolAction.OPEN_DUAL_PANE_FILES, "builtin.file_dual_pane", description = "双栏文件工作区", keywords = "复制 移动 文件"),
    KiyoriMinusOneQuickTool("拍题", Icons.Outlined.PhotoCamera, KiyoriIconRole.IMAGE, KiyoriMinusOneQuickToolAction.OPEN_PHOTO_WORKBENCH, "builtin.photo_workbench", description = "拍照与题目工作台", keywords = "相机 识题"),
    KiyoriMinusOneQuickTool("扫一扫", Icons.Outlined.QrCodeScanner, KiyoriIconRole.SCANNER, KiyoriMinusOneQuickToolAction.OPEN_SCANNER, "builtin.scanner", description = "扫描二维码与条形码", keywords = "扫码 QR"),
    KiyoriMinusOneQuickTool("设置", Icons.Outlined.Settings, KiyoriIconRole.SETTINGS, KiyoriMinusOneQuickToolAction.OPEN_SETTINGS_HOME, "builtin.settings", description = "全局设置首页", keywords = "配置 偏好"),
    KiyoriMinusOneQuickTool("搜设置", Icons.AutoMirrored.Outlined.ManageSearch, KiyoriIconRole.SITE_SETTINGS, KiyoriMinusOneQuickToolAction.OPEN_SETTINGS_SEARCH, "builtin.settings_search", description = "搜索设置项目", keywords = "查找 配置"),
    KiyoriMinusOneQuickTool("我的账号", Icons.Outlined.AccountCircle, KiyoriIconRole.ACCOUNT, KiyoriMinusOneQuickToolAction.OPEN_ACCOUNT_CONNECTIONS, "builtin.accounts", description = "账号与连接管理", keywords = "登录 GitHub 哔哩哔哩"),
    KiyoriMinusOneQuickTool("外观", Icons.Outlined.Palette, KiyoriIconRole.APPEARANCE, KiyoriMinusOneQuickToolAction.OPEN_APPEARANCE_SETTINGS, "builtin.appearance", description = "主题与界面外观", keywords = "配色 深色 字体"),
    KiyoriMinusOneQuickTool("代理", Icons.Outlined.Router, KiyoriIconRole.NETWORK, KiyoriMinusOneQuickToolAction.OPEN_NETWORK_PROXY, "builtin.network_proxy", description = "网络代理设置", keywords = "网络 VPN Mihomo"),
    KiyoriMinusOneQuickTool("广告拦截", Icons.Outlined.Shield, KiyoriIconRole.AD_BLOCK, KiyoriMinusOneQuickToolAction.OPEN_AD_BLOCK, "builtin.ad_block", description = "广告拦截规则与状态", keywords = "过滤 规则 安全"),
    KiyoriMinusOneQuickTool("权限", Icons.Outlined.VerifiedUser, KiyoriIconRole.SECURITY, KiyoriMinusOneQuickToolAction.OPEN_PERMISSIONS, "builtin.permissions", description = "权限与设备能力", keywords = "授权 系统"),
).map { it.copy(source = KiyoriMinusOneQuickToolSource.EXTRA_BUILTIN) }

internal fun buildMinusOneQuickToolCatalog(toolboxTools: List<KiyoriMinusOneQuickTool> = emptyList()): List<KiyoriMinusOneQuickTool> =
    (kiyoriMinusOneQuickTools + kiyoriMinusOneExtraBuiltinQuickTools + toolboxTools).distinctBy { it.id }

@Composable
internal fun KiyoriMinusOnePage(
    favoriteCount: Int,
    localHistoryCount: Int,
    onOpenFavoritesDrawer: () -> Unit,
    onOpenBookmarkDrawer: () -> Unit,
    onOpenHistoryDrawer: () -> Unit,
    onOpenDownloadDrawer: () -> Unit,
    onQuickToolAction: (KiyoriMinusOneQuickToolAction) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    toolboxQuickTools: List<KiyoriMinusOneQuickTool> = emptyList(),
    onQuickToolClick: (KiyoriMinusOneQuickTool) -> Unit = { onQuickToolAction(it.action) },
    onOpenAllQuickTools: () -> Unit = {},
    active: Boolean = true,
) {
    val context = LocalContext.current
    val preferences = rememberMinusOneQuickToolsPreferences()
    val catalog = remember(toolboxQuickTools) { buildMinusOneQuickToolCatalog(toolboxQuickTools).associateBy { it.id } }
    val visibleTools = preferences.value?.let { projectMinusOnePinnedTools(catalog, it.pinnedIds) }.orEmpty()
    var selectedId by remember { mutableStateOf<String?>(null) }
    var coloringId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(active) { if (!active) { selectedId = null; coloringId = null } }
    val downloadManager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val historyStore = remember(context) { WebSessionHistoryStore.getInstance(context) }
    val downloadTasks by downloadManager.taskSnapshots.collectAsState()
    val bookmarks by historyStore.bookmarksFlow.collectAsState(initial = emptyList<WebSessionBookmark>())
    val history by historyStore.historyFlow.collectAsState(initial = emptyList())
    val mistColors = kiyoriMistBackdropColors()
    val scrollState = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val collapseDistancePx = with(density) { KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP.dp.toPx() }.coerceAtLeast(1f)
    val veilDistancePx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
    val collapseProgress by remember(scrollState, collapseDistancePx) {
        derivedStateOf { (scrollState.value / collapseDistancePx).coerceIn(0f, 1f) }
    }
    val veilAlpha by remember(scrollState, veilDistancePx) {
        derivedStateOf { (scrollState.value / veilDistancePx).coerceIn(0f, 1f) }
    }
    val expandedHeaderHeight = statusBarHeight + calculateKiyoriSettingsHeaderFrame(0f).contentHeightDp.dp
    // 负一屏全面对齐 T1 大标题收起顶栏 + 兄弟实底液态磨砂玻璃采样，右上关闭圆钮统一使用主题调和墨色。
    com.kiyori.design.theme.KiyoriSettingsTheme {
    com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
        modifier = modifier.fillMaxSize(),
        content = {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .kiyoriMistBackdrop(mistColors)
                        .verticalScroll(scrollState),
            ) {
                Spacer(Modifier.height(expandedHeaderHeight))
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    KiyoriMinusOneDataSection(
                        bookmarkCount = bookmarks.count { bookmark -> !bookmark.secret },
                        historyCount = history.count { it.category in setOf(
                            com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory.WEB,
                            com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory.VIDEO,
                        ) } + localHistoryCount,
                        favoriteCount = favoriteCount,
                        onOpenFavoritesDrawer = onOpenFavoritesDrawer,
                        downloadCount = downloadTasks.size,
                        onOpenBookmarkDrawer = onOpenBookmarkDrawer,
                        onOpenHistoryDrawer = onOpenHistoryDrawer,
                        onOpenDownloadDrawer = onOpenDownloadDrawer,
                    )
                    MinusOneQuickToolsPreferenceNotice(preferences)
                    if (preferences.value != null) KiyoriMinusOneQuickToolsSection(
                        tools = visibleTools, colors = preferences.value?.colors.orEmpty(), onClick = onQuickToolClick,
                        onOpenAll = onOpenAllQuickTools, onLongClick = { preferences.clearTransientError(); selectedId = it.id },
                    )
                }
            }
        },
        overlay = {
            val topBarInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
            KiyoriCollapsingSettingsHeader(
                title = "负一屏",
                onBack = onClose,
                navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                navigationIconVisible = false,
                headerAction = {
                    KiyoriTopBarIconButton(onClick = onClose, tooltip = "关闭负一屏") {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "关闭负一屏",
                            tint = topBarInk,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                headerActionWidth = KiyoriTopBarGeometry.action.dp,
                statusBarHeight = statusBarHeight,
                frame = calculateKiyoriSettingsHeaderFrame(collapseProgress),
                veilAlpha = veilAlpha,
            )
        },
    )
    }
    if (active) selectedId?.let(catalog::get)?.takeIf { it in visibleTools }?.let { tool ->
        KiyoriMinusOneQuickToolActionSheet(tool, preferences.value?.colors?.get(tool.id),
            visibleTools.indexOf(tool), visibleTools.size, preferences.saving, preferences.errorMessage,
            onOpen = { onQuickToolClick(tool) }, onMove = { move ->
                preferences.save { moveVisible(tool.id, visibleTools.map { it.id }, move) }
            }, onRemove = { preferences.save { removeShortcut(tool.id) } },
            onColor = { preferences.clearTransientError(); coloringId = tool.id },
            onManageAll = onOpenAllQuickTools, onDismiss = { selectedId = null })
    }
    if (active) coloringId?.let(catalog::get)?.let { tool ->
        KiyoriMinusOneColorPickerDrawer(tool, preferences.value?.colors?.get(tool.id), preferences.saving,
            preferences.errorMessage, onSelectColor = { color -> preferences.save { setColor(tool.id, color) } },
            onDismiss = { coloringId = null })
    }
}

@Composable
private fun KiyoriMinusOneDataSection(
    favoriteCount: Int,
    onOpenFavoritesDrawer: () -> Unit,
    bookmarkCount: Int,
    historyCount: Int,
    downloadCount: Int,
    onOpenBookmarkDrawer: () -> Unit,
    onOpenHistoryDrawer: () -> Unit,
    onOpenDownloadDrawer: () -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "我的数据",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp).semantics { heading() },
        )
        // 分开的大卡片选项：每项拥有独立晨雾语义色微渐变卡面、0.5dp 发丝边与大尺寸触控区
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            kiyoriMinusOneDataItems.forEach { item ->
                val colors = item.tone.resolveColors()
                val dataInteraction = remember { MutableInteractionSource() }
                val countValue =
                    when (item.action) {
                        KiyoriMinusOneDataAction.OPEN_FAVORITES_DRAWER -> favoriteCount.toString()
                        KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER -> bookmarkCount.toString()
                        KiyoriMinusOneDataAction.OPEN_HISTORY_DRAWER -> historyCount.toString()
                        KiyoriMinusOneDataAction.OPEN_DOWNLOAD_DRAWER -> downloadCount.toString()
                        KiyoriMinusOneDataAction.NONE -> item.count.toString()
                    }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .kiyoriPressScale(dataInteraction)
                            .clip(KiyoriUiShapes.groupCard)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        lerp(mistColors.cardFill, colors.container, 0.42f),
                                        mistColors.cardFill,
                                    ),
                                ),
                            )
                            .border(
                                width = KiyoriSurfaceTokens.outlineWidth,
                                color = lerp(mistColors.cardHairline, colors.icon.copy(alpha = 0.24f), 0.45f),
                                shape = KiyoriUiShapes.groupCard,
                            )
                            .clickable(
                                interactionSource = dataInteraction,
                                indication = ripple(),
                            ) {
                                when (item.action) {
                                    KiyoriMinusOneDataAction.NONE -> Unit
                                    KiyoriMinusOneDataAction.OPEN_FAVORITES_DRAWER -> onOpenFavoritesDrawer()
                                    KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER ->
                                        onOpenBookmarkDrawer()
                                    KiyoriMinusOneDataAction.OPEN_HISTORY_DRAWER ->
                                        onOpenHistoryDrawer()
                                    KiyoriMinusOneDataAction.OPEN_DOWNLOAD_DRAWER ->
                                        onOpenDownloadDrawer()
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            WebSessionBrowserMenuIconBadge(
                                imageVector = item.icon,
                                tone = item.tone,
                                contentDescription = null,
                                containerSize = 42.dp,
                                iconSize = 22.dp,
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = countValue,
                                style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleLarge),
                                fontWeight = FontWeight.SemiBold,
                                color = colors.icon,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun KiyoriMinusOneQuickToolsSection(onAction: (KiyoriMinusOneQuickToolAction) -> Unit) {
    KiyoriMinusOneQuickToolsSection(kiyoriMinusOneQuickTools, onClick = { onAction(it.action) })
}

@Composable
internal fun KiyoriMinusOneQuickToolsSection(
    tools: List<KiyoriMinusOneQuickTool>,
    colors: Map<String, String> = emptyMap(),
    onClick: (KiyoriMinusOneQuickTool) -> Unit,
    onOpenAll: (() -> Unit)? = null,
    onLongClick: ((KiyoriMinusOneQuickTool) -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "快捷工具",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (onOpenAll != null) TextButton(
                onClick = onOpenAll,
                contentPadding = PaddingValues(start = 12.dp, end = 4.dp),
            ) {
                Text("全部", style = MaterialTheme.typography.labelMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "管理快捷工具", Modifier.size(16.dp))
            }
        }
        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
                if (tools.isEmpty() && onOpenAll != null) TextButton(onClick = onOpenAll, modifier = Modifier.fillMaxWidth()) {
                    Text("添加或显示快捷工具")
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    tools.chunked(4).forEach { rowItems ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            rowItems.forEach { tool ->
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                    KiyoriMinusOneQuickToolCell(tool, colors[tool.id], { onClick(tool) }, onLongClick?.let { { it(tool) } })
                                }
                            }
                            repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun KiyoriMinusOneQuickToolCell(tool: KiyoriMinusOneQuickTool, customColorName: String?, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .widthIn(max = 80.dp)
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.card)
                .heightIn(min = 48.dp)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    role = Role.Button, onClickLabel = tool.title, onClick = onClick,
                    onLongClickLabel = "管理${tool.title}", onLongClick = onLongClick?.let { {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress); it()
                    } })
                .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KiyoriMinusOneQuickToolIconBadge(tool, customColorName, 44.dp, 24.dp)
        Text(
            text = tool.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val kiyoriMinusOneColorLabels = com.kiyori.design.theme.kiyoriCustomIconColorLabels

@Composable
internal fun resolveMinusOneQuickToolColors(tool: KiyoriMinusOneQuickTool, customColorName: String?): KiyoriSemanticColors =
    KiyoriSettingsHomeIconPalette.entries.firstOrNull { it.name == customColorName }?.resolveSettingsHomeIconColors()
        ?: if (tool.useGlyphRoleWhenDefault) kiyoriIconColors(tool.icon)
        else resolveKiyoriIconColors(tool.role, MaterialTheme.colorScheme)

@Composable
internal fun KiyoriMinusOneQuickToolIconBadge(tool: KiyoriMinusOneQuickTool, customColorName: String?, containerSize: Dp = 38.dp, iconSize: Dp = 20.dp) {
    val hasCustomColor = KiyoriSettingsHomeIconPalette.entries.any { it.name == customColorName }
    KiyoriSemanticIconBadge(
        tool.icon,
        KiyoriSemanticTone.BLUE,
        null,
        containerSize = containerSize,
        iconSize = iconSize,
        shape = CircleShape,
        colorsOverride = resolveMinusOneQuickToolColors(tool, customColorName),
        isSafetyStatus = !hasCustomColor && tool.role == KiyoriIconRole.DANGER,
        preserveCustomColor = hasCustomColor,
    )
}

@Composable
internal fun KiyoriMinusOneColorPickerDrawer(
    tool: KiyoriMinusOneQuickTool, selectedColorName: String?, saving: Boolean, errorMessage: String?,
    onSelectColor: suspend (String?) -> Boolean, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !saving }) { dismiss ->
        KiyoriDrawerScaffold(title = "设置图标颜色", onClose = dismiss, scrollableContent = false) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KiyoriMinusOneQuickToolIconBadge(tool, selectedColorName)
                Column {
                    Text(tool.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("当前：${KiyoriSettingsHomeIconPalette.entries.firstOrNull { it.name == selectedColorName }?.let(kiyoriMinusOneColorLabels::getValue) ?: "默认 · 功能配色"}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            errorMessage?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f).selectableGroup(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                items(listOf<KiyoriSettingsHomeIconPalette?>(null) + KiyoriSettingsHomeIconPalette.entries, key = { it?.name ?: "default" }) { color ->
                    val selected = selectedColorName == color?.name
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(KiyoriUiShapes.control).selectable(
                        selected = selected, enabled = !saving, role = Role.RadioButton,
                        onClick = { scope.launch { if (onSelectColor(color?.name)) dismiss() } },
                    ).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KiyoriMinusOneQuickToolIconBadge(tool, color?.name, 34.dp, 18.dp)
                        Text(color?.let(kiyoriMinusOneColorLabels::getValue) ?: "默认 · 功能配色", Modifier.weight(1f))
                        RadioButton(selected, onClick = null, enabled = !saving)
                    }
                }
            }
        }
    }
}

@Composable
internal fun KiyoriMinusOneQuickToolActionSheet(
    tool: KiyoriMinusOneQuickTool, customColorName: String?, visibleIndex: Int, visibleCount: Int,
    saving: Boolean, errorMessage: String?, onOpen: () -> Unit, onMove: suspend (MinusOneQuickToolMove) -> Boolean,
    onRemove: suspend () -> Boolean, onColor: () -> Unit, onManageAll: () -> Unit, onDismiss: () -> Unit,
) {
    var afterDismiss by remember { mutableStateOf<(() -> Unit)?>(null) }
    val scope = rememberCoroutineScope()
    KiyoriModalBottomDrawer(onDismissRequest = { onDismiss(); afterDismiss?.invoke() }, confirmDismiss = { !saving }) { dismiss ->
        KiyoriDrawerScaffold(title = tool.title, onClose = dismiss,
            footer = { TextButton(dismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !saving) { Text("取消") } }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KiyoriMinusOneQuickToolIconBadge(tool, customColorName)
                Column(Modifier.weight(1f)) {
                    Text(tool.title, fontWeight = FontWeight.SemiBold)
                    Text("快捷工具 · 第 ${visibleIndex + 1}/$visibleCount 位 · ${tool.source.label}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (tool.description.isNotBlank()) Text(tool.description, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (tool.action != KiyoriMinusOneQuickToolAction.NONE) MinusOneMenuAction("打开${tool.title}", tool.icon, !saving) { afterDismiss = onOpen; dismiss() }
            HorizontalDivider()
            MinusOneMenuAction("置顶", Icons.Outlined.VerticalAlignTop, !saving && visibleIndex > 0) { scope.launch { if (onMove(MinusOneQuickToolMove.FIRST)) dismiss() } }
            MinusOneMenuAction("置底", Icons.Outlined.VerticalAlignBottom, !saving && visibleIndex < visibleCount - 1) { scope.launch { if (onMove(MinusOneQuickToolMove.LAST)) dismiss() } }
            MinusOneMenuAction("前移", Icons.Outlined.ArrowUpward, !saving && visibleIndex > 0) { scope.launch { if (onMove(MinusOneQuickToolMove.PREVIOUS)) dismiss() } }
            MinusOneMenuAction("后移", Icons.Outlined.ArrowDownward, !saving && visibleIndex < visibleCount - 1) { scope.launch { if (onMove(MinusOneQuickToolMove.NEXT)) dismiss() } }
            HorizontalDivider()
            MinusOneMenuAction("设置图标颜色", Icons.Outlined.Palette, !saving) { afterDismiss = onColor; dismiss() }
            MinusOneMenuAction("从负一屏移除", Icons.Outlined.VisibilityOff, !saving, destructive = true) {
                scope.launch { if (onRemove()) dismiss() }
            }
            MinusOneMenuAction("管理全部快捷工具", Icons.Outlined.Tune, !saving) { afterDismiss = onManageAll; dismiss() }
            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun MinusOneMenuAction(label: String, icon: ImageVector, enabled: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    val colors = kiyoriIconColors(icon)
    TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled, shape = KiyoriUiShapes.control,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Surface(shape = KiyoriUiShapes.small, color = (if (destructive) MaterialTheme.colorScheme.errorContainer else colors.container).copy(alpha = if (enabled) 1f else 0.38f)) {
            Icon(icon, null, Modifier.padding(6.dp).size(20.dp), tint = (if (destructive) MaterialTheme.colorScheme.error else colors.icon).copy(alpha = if (enabled) 1f else 0.38f))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), color = (if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface).copy(alpha = if (enabled) 1f else 0.38f))
    }
}
