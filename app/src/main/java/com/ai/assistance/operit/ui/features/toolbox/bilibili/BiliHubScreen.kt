package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.bangumi.BangumiScreen
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.components.KiyoriBottomBarItem
import com.ai.assistance.operit.ui.components.KiyoriBottomBarRow
import androidx.compose.ui.semantics.Role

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
internal fun BiliHubScreen(onBack: () -> Unit, initialTab: BiliTab = BiliTab.RECOMMEND) {
    val hostActive = LocalIsCurrentScreen.current
    var selected by rememberSaveable { mutableStateOf(initialTab) }
    var visited by rememberSaveable { mutableIntStateOf(1 shl initialTab.ordinal) }
    val roots = remember { mutableStateMapOf<BiliTab, Boolean>() }
    val showBar = roots[selected] != false
    Column(Modifier.fillMaxSize()) {
        // 模块底栏已经占用系统导航区，子 Scaffold 不能再次加入同一底部 inset。
        Box(Modifier.weight(1f).consumeWindowInsets(
            if (showBar) WindowInsets.navigationBars.only(WindowInsetsSides.Bottom) else WindowInsets(0, 0, 0, 0))) {
            BiliTab.entries.forEach { tab ->
                if (visited and (1 shl tab.ordinal) != 0) key(tab) {
                    val visible = selected == tab
                    BiliRetainedPage(visible) {
                        CompositionLocalProvider(LocalIsCurrentScreen provides (hostActive && visible)) {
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

/** 只投影模块宿主持有的栏目，不复制导航状态。 */
@Composable
internal fun BiliHubBottomBar(selected: BiliTab, onSelect: (BiliTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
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
