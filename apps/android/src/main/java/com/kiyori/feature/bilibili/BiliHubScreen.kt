package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.bilibili.bangumi.BangumiScreen
import com.kiyori.platform.bilibili.BiliFeed
import com.kiyori.ui.components.KiyoriMediaBottomBar
import com.kiyori.ui.components.KiyoriMediaBottomTab
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance
import com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal val LocalBiliOpenDownloads = staticCompositionLocalOf<() -> Unit> { error("哔哩下载入口必须由模块宿主提供") }

internal enum class BiliTab(val label: String) {
    RECOMMEND("推荐"), POPULAR("热门"), BANGUMI("番剧"), CINEMA("影视"), MINE("我的")
}

/**
 * 只保留已访问页面的组合与滚动状态：
 * 隐藏页面不测量、不放置，并显式清空无障碍语义树，杜绝触摸拦截、TalkBack 焦外播报与误抢焦点。
 */
@Composable
internal fun BiliRetainedPage(visible: Boolean, content: @Composable () -> Unit) {
    val modifier = if (visible) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val children = if (visible) measurables.map { it.measure(constraints) } else emptyList()
        layout(constraints.maxWidth, constraints.maxHeight) {
            children.forEach { it.placeRelative(0, 0) }
        }
    }
}

@Composable
internal fun BiliHubScreen(
    onBack: () -> Unit,
    downloadContent: @Composable (onBack: () -> Unit) -> Unit,
    initialTab: BiliTab = BiliTab.RECOMMEND,
) {
    val hostActive = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    var downloads by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(initialTab) }
    val roots = remember { mutableStateMapOf<BiliTab, Boolean>() }
    val pagerState = rememberPagerState(
        initialPage = selected.ordinal,
        pageCount = { BiliTab.entries.size },
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { pageIdx ->
                val tab = BiliTab.entries.getOrNull(pageIdx) ?: return@collect
                if (selected != tab) selected = tab
            }
    }
    LaunchedEffect(selected) {
        if (pagerState.settledPage != selected.ordinal && pagerState.targetPage != selected.ordinal) {
            if (kotlin.math.abs(pagerState.settledPage - selected.ordinal) > 1) {
                pagerState.scrollToPage(selected.ordinal)
            } else {
                pagerState.animateScrollToPage(selected.ordinal)
            }
        }
    }
    val activeTab = BiliTab.entries.getOrElse(pagerState.targetPage) { selected }
    val showBar = !downloads && roots[activeTab] != false
    val floatingClearance = if (showBar) rememberKiyoriFloatingBottomBarClearance() else 0.dp

    // 下载浮层打开时优先消费系统返回，防止隐藏主标签抢占 Back。
    BackHandler(enabled = hostActive && downloads) {
        downloads = false
    }

    Box(Modifier.fillMaxSize()) {
        BiliRetainedPage(!downloads) {
            CompositionLocalProvider(
                LocalBiliOpenDownloads provides { downloads = true },
                LocalKiyoriFloatingBottomBarClearance provides floatingClearance,
            ) {
                val mist = kiyoriMistBackdropColors()
                val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
                val biliBgBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
                val biliBackdrop = if (shouldCaptureGlass) rememberLayerBackdrop() else null
                val biliCombinedBackdrop = if (biliBgBackdrop != null && biliBackdrop != null) {
                    rememberCombinedBackdrop(biliBgBackdrop, biliBackdrop)
                } else {
                    biliBgBackdrop ?: biliBackdrop
                }
                Box(Modifier.fillMaxSize()) {
                    // 独立晨雾基底供各分栏顶栏悬浮圆钮/胶囊采样，避免内层顶栏落入无采样回退。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(androidx.compose.material3.MaterialTheme.colorScheme.background)
                            .kiyoriMistBackdrop(mist)
                            .then(if (biliBgBackdrop != null) Modifier.layerBackdrop(biliBgBackdrop) else Modifier),
                    )
                    CompositionLocalProvider(
                        com.kiyori.design.theme.LocalLiquidGlassBackdrop provides biliBgBackdrop,
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (biliBackdrop != null) Modifier.layerBackdrop(biliBackdrop) else Modifier),
                            userScrollEnabled = showBar,
                            beyondViewportPageCount = 1,
                            key = { index -> BiliTab.entries[index].name },
                        ) { pageIndex ->
                            val tab = BiliTab.entries[pageIndex]
                            val isCurrentTab = pagerState.currentPage == pageIndex
                            CompositionLocalProvider(
                                LocalIsCurrentScreen provides (hostActive && isCurrentTab && !downloads),
                            ) {
                                val rootChanged: (Boolean) -> Unit = { roots[tab] = it }
                                when (tab) {
                                    BiliTab.RECOMMEND -> BiliFeedScreen(BiliFeed.RECOMMEND, onBack, rootChanged)
                                    BiliTab.POPULAR -> BiliFeedScreen(BiliFeed.POPULAR, onBack, rootChanged)
                                    BiliTab.BANGUMI -> BangumiScreen(onBack, rootChanged)
                                    BiliTab.CINEMA -> BiliCinemaScreen(onBack, rootChanged)
                                    BiliTab.MINE -> BiliLibraryScreen(onBack, rootChanged)
                                }
                            }
                        }
                    }
                    if (showBar) {
                        CompositionLocalProvider(
                            com.kiyori.design.theme.LocalLiquidGlassBackdrop provides biliCombinedBackdrop,
                        ) {
                            BiliHubBottomBar(
                                selected = activeTab,
                                onSelect = { tab ->
                                    selected = tab
                                    scope.launch {
                                        if (kotlin.math.abs(pagerState.currentPage - tab.ordinal) > 1) {
                                            pagerState.scrollToPage(tab.ordinal)
                                        } else {
                                            pagerState.animateScrollToPage(tab.ordinal)
                                        }
                                    }
                                },
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
        }
        if (downloads) {
            CompositionLocalProvider(LocalIsCurrentScreen provides hostActive) {
                BiliDownloadsPage({ downloads = false }) {
                    downloadContent { downloads = false }
                }
            }
        }
    }
}

/** 独立页面负责导航和安全区，下载任务与操作由 integration 注入。 */
@Composable
internal fun BiliDownloadsPage(onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = { BiliTopBar("哔哩哔哩 · 下载", onBack) {} },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { content() }
        }
    }
}

private val biliBottomTabs: List<KiyoriMediaBottomTab<BiliTab>> = BiliTab.entries.map { tab ->
    when (tab) {
        BiliTab.RECOMMEND -> KiyoriMediaBottomTab(
            id = tab,
            label = tab.label,
            iconResId = R.drawable.ic_kiyori_nav_home,
            selectedIconResId = R.drawable.ic_kiyori_nav_home_selected_fill,
        )
        BiliTab.POPULAR -> KiyoriMediaBottomTab(
            id = tab,
            label = tab.label,
            icon = Icons.Outlined.LocalFireDepartment,
            selectedIcon = Icons.Rounded.LocalFireDepartment,
        )
        BiliTab.BANGUMI -> KiyoriMediaBottomTab(
            id = tab,
            label = tab.label,
            icon = Icons.Outlined.SmartDisplay,
            selectedIcon = Icons.Rounded.SmartDisplay,
        )
        BiliTab.CINEMA -> KiyoriMediaBottomTab(
            id = tab,
            label = tab.label,
            icon = Icons.Outlined.Movie,
            selectedIcon = Icons.Rounded.Movie,
        )
        BiliTab.MINE -> KiyoriMediaBottomTab(
            id = tab,
            label = tab.label,
            icon = Icons.Outlined.AccountCircle,
            selectedIcon = Icons.Rounded.AccountCircle,
        )
    }
}

/** 只投影模块宿主持有的栏目，委托共享晨雾纯悬浮底栏 [KiyoriMediaBottomBar]，不复制导航状态。 */
@Composable
internal fun BiliHubBottomBar(
    selected: BiliTab,
    modifier: Modifier = Modifier,
    onSelect: (BiliTab) -> Unit,
) {
    KiyoriMediaBottomBar(
        tabs = biliBottomTabs,
        selectedId = selected,
        onSelect = onSelect,
        modifier = modifier,
    )
}
