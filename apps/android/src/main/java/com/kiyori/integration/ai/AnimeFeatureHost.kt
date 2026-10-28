package com.kiyori.integration.ai

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.kiyori.app.ai.components.LocalIsCurrentScreen
import com.kiyori.app.ai.components.LocalKiyoriOpenSettingsHome
import com.kiyori.app.ai.components.LocalKiyoriOpenDownloadSettings
import com.kiyori.feature.browser.appshell.KiyoriBrowserHome
import com.kiyori.runtime.browser.browser.activateSessionOnMain
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.runtime.browser.browser.resolveWebSessionUserAgent
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import androidx.compose.ui.platform.LocalContext
import com.kiyori.feature.anime.*
import com.kiyori.runtime.player.PlayerSession

/** 旧 Screen/播放器宿主的正式装配边界；不持有资料、媒体或网络状态。 */
@Composable internal fun AnimeFeatureScreen(onBack: () -> Unit,onOpenAiDialogue: () -> Unit) {
    var episodeUrl by remember { mutableStateOf<String?>(null) }
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    var episodeRule by remember { mutableStateOf<AnimeRule?>(null) }
    val context = LocalContext.current
    val resolver = remember(context) { AnimeBrowserResolver(context) }
    val active = LocalIsCurrentScreen.current
    val openSettings = LocalKiyoriOpenSettingsHome.current
    val openDownloadSettings = LocalKiyoriOpenDownloadSettings.current
    // Browser展示租约覆盖番剧，不移除原Compose树；返回保留来源、选集、滚动和抽屉展开事实。
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalIsCurrentScreen provides (active && episodeUrl == null),
            LocalAnimeOpenSettingsHome provides openSettings) {
            AnimeScreen(onBack = onBack,onOpenEpisodeWeb = { rule,url -> episodeRule = rule; episodeUrl = url; pendingUrl = url },
                onBrowserLogin = { url ->
                    val ua = resolveWebSessionUserAgent(WebSessionBrowserSettingsStore.getInstance(context).state.value,url,null).userAgent
                    episodeRule = animeBrowserRule(url,ua); episodeUrl = url; pendingUrl = url
                })
        }
        if(episodeUrl != null) {
            val close = { episodeUrl = null; pendingUrl = null }
            KiyoriBrowserHome(onExitBrowser = close,onCloseBrowser = close,
                onAskAiAboutText = { text ->
                    com.kiyori.app.ai.SharedFileHandler.setSharedText(text)
                    close(); onOpenAiDialogue()
                },
                onOpenAiDialogue = { close(); onOpenAiDialogue() },onOpenSettingsHome = requireNotNull(openSettings),
                onOpenDownloadSettings = requireNotNull(openDownloadSettings),pendingForegroundUrl = pendingUrl,
                onPendingForegroundUrlHandled = { pendingUrl = null },
                systemBackEnabled = active,embeddedExit = true,
                onForegroundNavigation = { url ->
                    val session = resolver.create(requireNotNull(episodeRule),url)
                    StandardBrowserSessionTools.getSharedInstance(context).activateSessionOnMain(session.id)
                })
        }
    }
}
@Composable internal fun AnimeEpisodePanel() = AnimeCurrentEpisodeContent()
@Composable internal fun AnimeSyncplayPanel() = AnimeSyncplayContent()
@Composable internal fun AnimeCastPanel() = AnimeCastContent()
internal fun launchAnimeExternalPlayer(context: Context,session: PlayerSession) = openAnimeExternalPlayer(context,session)
