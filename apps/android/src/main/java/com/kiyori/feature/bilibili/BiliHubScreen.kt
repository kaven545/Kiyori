package com.kiyori.feature.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.feature.bilibili.bangumi.BangumiScreen
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow

internal val LocalBiliOpenDownloads = staticCompositionLocalOf<() -> Unit> { error("哔哩下载入口必须由模块宿主提供") }

internal enum class BiliTab(val label: String) {
    RECOMMEND("推荐"), POPULAR("热门"), BANGUMI("番剧"), CINEMA("影视"), MINE("我的")
}

/** 只保留已访问页面的组合状态；隐藏页面不测量、不放置，不进入触摸和无障碍树。 */
@Composable
internal fun BiliRetainedPage(visible: Boolean, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val children = if (visible) measurables.map { it.measure(constraints) } else emptyList()
        layout(constraints.maxWidth, constraints.maxHeight) { children.forEach { it.placeRelative(0, 0) } }
    }
}

@Composable
internal fun BiliHubScreen(onBack: () -> Unit, downloadContent: @Composable (onBack: () -> Unit) -> Unit,
    initialTab: BiliTab = BiliTab.RECOMMEND) {
    val hostActive = LocalIsCurrentScreen.current
    var downloads by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(initialTab) }
    var visited by rememberSaveable { mutableIntStateOf(1 shl initialTab.ordinal) }
    val roots = remember { mutableStateMapOf<BiliTab, Boolean>() }
    val showBar = !downloads && roots[selected] != false
    Box(Modifier.fillMaxSize()) {
    BiliRetainedPage(!downloads) {
    CompositionLocalProvider(LocalBiliOpenDownloads provides { downloads = true }) {
    Column(Modifier.fillMaxSize()) {
        // 模块底栏已经占用系统导航区，子 Scaffold 不能再次加入同一底部 inset。
        Box(Modifier.weight(1f).consumeWindowInsets(
            if (showBar) WindowInsets.navigationBars.only(WindowInsetsSides.Bottom) else WindowInsets(0, 0, 0, 0))) {
            BiliTab.entries.forEach { tab ->
                if (visited and (1 shl tab.ordinal) != 0) key(tab) {
                    val visible = selected == tab
                    BiliRetainedPage(visible) {
                        CompositionLocalProvider(LocalIsCurrentScreen provides (hostActive && visible && !downloads)) {
                            val rootChanged: (Boolean) -> Unit = { roots[tab] = it }
                            when (tab) {
                                BiliTab.RECOMMEND -> BiliFeedScreen(com.kiyori.platform.bilibili.BiliFeed.RECOMMEND, onBack, rootChanged)
                                BiliTab.POPULAR -> BiliFeedScreen(com.kiyori.platform.bilibili.BiliFeed.POPULAR, onBack, rootChanged)
                                BiliTab.BANGUMI -> BangumiScreen(onBack, rootChanged)
                                BiliTab.CINEMA -> BiliCinemaScreen(onBack, rootChanged)
                                BiliTab.MINE -> BiliLibraryScreen(onBack, rootChanged)
                            }
                        }
                    }
                }
            }
        }
        if (showBar) BiliHubBottomBar(selected) { tab ->
            visited = visited or (1 shl tab.ordinal)
            selected = tab
        }
    }
    }
    }
    if (downloads) BiliDownloadsPage({ downloads = false }) { downloadContent { downloads = false } }
    }
}

/** 独立页面负责导航和安全区，下载任务与操作由 integration 注入。 */
@Composable
internal fun BiliDownloadsPage(onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = { BiliTopBar("哔哩哔哩 · 下载", onBack) {} }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) { content() }
    }
}

/** 只投影模块宿主持有的栏目，不复制导航状态。 */
@Composable
internal fun BiliHubBottomBar(selected: BiliTab, onSelect: (BiliTab) -> Unit) {
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(color = mistColors.chromeFill, tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                color = mistColors.chromeHairline,
            )
            KiyoriBottomBarRow {
                BiliTab.entries.forEach { tab ->
                    KiyoriBottomBarItem(tab.label, { onSelect(tab) }, label = tab.label,
                        selected = selected == tab, role = Role.Tab,
                        contentColor = if (selected == tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) { modifier ->
                        Icon(when (tab) {
                            BiliTab.RECOMMEND -> Icons.Outlined.Home
                            BiliTab.POPULAR -> Icons.Outlined.LocalFireDepartment
                            BiliTab.BANGUMI -> Icons.Outlined.LiveTv
                            BiliTab.CINEMA -> Icons.Outlined.Movie
                            BiliTab.MINE -> Icons.Outlined.AccountCircle
                        }, null, modifier)
                    }
                }
            }
        }
    }
}
