package com.kiyori.app.ai.navigation

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/**
 * Operit UI screens publish top-bar content to the Kiyori host through this
 * narrow Compose contract. Keeping the contract in the Operit UI root prevents
 * feature screens from depending on the concrete Kiyori app composition.
 */
val LocalTopBarActions =
    compositionLocalOf<(@Composable (RowScope.() -> Unit)) -> Unit> { {} }

/** 宿主决定导航与标题，对话在同一壁纸采样层上布局顶栏和正文。 */
internal val LocalChatTopBar = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** Requests that the Kiyori host reveal the existing browser runtime. */
val LocalOpenBrowser = compositionLocalOf<() -> Unit> { {} }

/** 仅请求显示现有音乐工作区，不创建新播放队列。 */
internal val LocalOpenMusicPlayer = compositionLocalOf<(() -> Unit)?> { null }

/** Requests that the Kiyori host open a specific URL in the shared browser runtime (which uses built-in proxy). */
val LocalOpenUrlInBrowser
    get() = com.kiyori.ui.components.navigation.LocalOpenUrlInBrowser

/** Requests that the Kiyori host navigate to the dedicated Codex configuration page. */
internal val LocalOpenCodexAccounts
    get() = com.kiyori.ui.components.navigation.LocalOpenCodexAccounts
val LocalOpenCodexSettings
    get() = com.kiyori.ui.components.navigation.LocalOpenCodexSettings

/** Requests that the Kiyori host navigate to the Antigravity account page from chat model picker. */
internal val LocalOpenAntigravityAccount
    get() = com.kiyori.ui.components.navigation.LocalOpenAntigravityAccount
internal val LocalAntigravityOpenedFromChat
    get() = com.kiyori.ui.components.navigation.LocalAntigravityOpenedFromChat

/** Requests that the Kiyori host search selected text in the shared browser runtime. */
val LocalSearchWebText = compositionLocalOf<((String) -> Unit)?> { null }

/** 工具页请求 Shell 展示负一屏同一个下载抽屉，不创建第二个下载 UI owner。 */
internal val LocalOpenDownloadDrawer = compositionLocalOf<() -> Unit> { {} }

class TopBarTitleContent(val isSearch: Boolean = false, val content: @Composable () -> Unit)

val LocalTopBarTitleContent =
    compositionLocalOf<(TopBarTitleContent?) -> Unit> { {} }

/**
 * Exposes the current Operit route catalog to Operit-owned screens without
 * making those screens depend on the Kiyori root Composable.
 */
val LocalAppNavigationModel = compositionLocalOf<AppNavigationModel?> { null }
