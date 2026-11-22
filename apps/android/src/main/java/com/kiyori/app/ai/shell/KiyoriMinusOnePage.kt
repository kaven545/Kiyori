package com.kiyori.app.ai.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.HomeRepairService
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmark
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.feature.browser.WebSessionBrowserMenuIconBadge
import com.kiyori.feature.browser.WebSessionBrowserMenuTone
import com.kiyori.feature.browser.resolveColors
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.ui.common.icons.KiyoriActionIcons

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
}

internal data class KiyoriMinusOneQuickTool(
    val title: String,
    val icon: ImageVector,
    val role: KiyoriIconRole,
    val action: KiyoriMinusOneQuickToolAction,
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

// 八个入口各取一个互不相同的功能身份色；实心色块保证在浅色与深色主题下都清晰可辨。
internal val kiyoriMinusOneQuickTools =
    listOf(
        KiyoriMinusOneQuickTool("新版", Icons.Rounded.NewReleases, KiyoriIconRole.VIDEO, KiyoriMinusOneQuickToolAction.NONE),
        KiyoriMinusOneQuickTool("手册", Icons.AutoMirrored.Rounded.MenuBook, KiyoriIconRole.MEMORY, KiyoriMinusOneQuickToolAction.NONE),
        KiyoriMinusOneQuickTool("版本", Icons.Rounded.Info, KiyoriIconRole.LINK, KiyoriMinusOneQuickToolAction.NONE),
        KiyoriMinusOneQuickTool("搜索", Icons.Rounded.Search, KiyoriIconRole.BROWSER, KiyoriMinusOneQuickToolAction.OPEN_WEB_SEARCH),
        KiyoriMinusOneQuickTool("工具箱", Icons.Rounded.HomeRepairService, KiyoriIconRole.FOLDER, KiyoriMinusOneQuickToolAction.OPEN_TOOLBOX),
        KiyoriMinusOneQuickTool("清理", Icons.Rounded.CleaningServices, KiyoriIconRole.DOWNLOAD, KiyoriMinusOneQuickToolAction.OPEN_DATA_CLEANUP),
        KiyoriMinusOneQuickTool("备份", Icons.Rounded.CloudUpload, KiyoriIconRole.BACKUP, KiyoriMinusOneQuickToolAction.OPEN_DATA_BACKUP),
        KiyoriMinusOneQuickTool("退出", Icons.Rounded.PowerSettingsNew, KiyoriIconRole.DANGER, KiyoriMinusOneQuickToolAction.EXIT_APP),
    )

@Composable
internal fun KiyoriMinusOnePage(
    favoriteCount: Int,
    localHistoryCount: Int,
    onOpenFavoritesDrawer: () -> Unit,
    onOpenBookmarkDrawer: () -> Unit,
    onOpenHistoryDrawer: () -> Unit,
    onOpenDownloadDrawer: () -> Unit,
    onQuickToolAction: (KiyoriMinusOneQuickToolAction) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val downloadManager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val historyStore = remember(context) { WebSessionHistoryStore.getInstance(context) }
    val downloadTasks by downloadManager.taskSnapshots.collectAsState()
    val bookmarks by historyStore.bookmarksFlow.collectAsState(initial = emptyList<WebSessionBookmark>())
    val history by historyStore.historyFlow.collectAsState(initial = emptyList())
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState()),
    ) {
        KiyoriMinusOneTopBar(onClose = onClose)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
            KiyoriMinusOneQuickToolsSection(onQuickToolAction)
        }
    }
}

@Composable
private fun KiyoriMinusOneTopBar(onClose: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .padding(start = 20.dp, top = 12.dp, end = KiyoriTopBarGeometry.endPadding.dp, bottom = 12.dp)
                .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "负一屏",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        KiyoriTopBarIconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "关闭负一屏",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
            )
        }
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
    Text(
        text = "我的数据",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kiyoriMinusOneDataItems.forEach { item ->
                val colors = item.tone.resolveColors()
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        if (item.action == KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER)
                                            lerp(colors.container, colors.icon, 0.05f) else colors.container,
                                        if (item.action == KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER)
                                            lerp(MaterialTheme.colorScheme.surfaceContainerLow, colors.container, 0.25f)
                                        else MaterialTheme.colorScheme.surfaceContainerLow,
                                    ),
                                ),
                            )
                            .clickable {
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
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (item.action == KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER) {
                                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                    Icon(item.icon, null, Modifier.size(20.dp), tint = colors.icon)
                                }
                            } else WebSessionBrowserMenuIconBadge(
                                imageVector = item.icon,
                                tone = item.tone,
                                contentDescription = null,
                                containerSize = 38.dp,
                                iconSize = 20.dp,
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text =
                                when (item.action) {
                                    KiyoriMinusOneDataAction.OPEN_FAVORITES_DRAWER -> favoriteCount.toString()
                                    KiyoriMinusOneDataAction.OPEN_BOOKMARK_DRAWER -> bookmarkCount.toString()
                                    KiyoriMinusOneDataAction.OPEN_HISTORY_DRAWER -> historyCount.toString()
                                    KiyoriMinusOneDataAction.OPEN_DOWNLOAD_DRAWER -> downloadCount.toString()
                                    KiyoriMinusOneDataAction.NONE -> item.count.toString()
                                },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KiyoriMinusOneQuickToolsSection(onAction: (KiyoriMinusOneQuickToolAction) -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
            Text(
                "快捷工具",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                kiyoriMinusOneQuickTools.chunked(4).forEach { rowItems ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        rowItems.forEach { tool -> KiyoriMinusOneQuickToolCell(tool) { onAction(tool.action) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun KiyoriMinusOneQuickToolCell(tool: KiyoriMinusOneQuickTool, onClick: () -> Unit) {
    // 实心身份色 + 白色图形：原先整列降到 58% 透明度并沿用浅色底，入口看起来像禁用态。
    // 色块固定取浅色主题的饱和身份色；深色主题的提亮色与白色图形对比不足，不能复用。
    val container = tool.role.lightIcon
    Column(
        modifier =
            Modifier
                .width(72.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClickLabel = tool.title, onClick = onClick)
                .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(lerp(container, Color.White, 0.16f), container))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(tool.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(
            text = tool.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
