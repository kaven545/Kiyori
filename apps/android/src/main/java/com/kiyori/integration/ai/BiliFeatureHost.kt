package com.kiyori.integration.ai

import androidx.compose.runtime.Composable
import com.kiyori.app.ai.components.LocalKiyoriOpenDownloadSettings
import com.kiyori.app.ai.shell.KiyoriDownloadDrawerHost
import com.kiyori.feature.bilibili.BiliHubScreen
import com.kiyori.feature.bilibili.BiliTab

/** 壳与哔哩页面的组装边界；页面不依赖下载宿主，也不复制下载 owner。 */
@Composable
internal fun BiliFeatureScreen(onBack: () -> Unit, initialTab: BiliTab = BiliTab.RECOMMEND) {
    val openDownloadSettings = LocalKiyoriOpenDownloadSettings.current
    BiliHubScreen(onBack = onBack, initialTab = initialTab, downloadContent = { close ->
        KiyoriDownloadDrawerHost(true, close, openDownloadSettings, fullScreen = true)
    })
}
