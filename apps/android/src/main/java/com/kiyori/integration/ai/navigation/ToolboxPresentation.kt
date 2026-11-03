package com.kiyori.integration.ai.navigation

import androidx.compose.runtime.Composable
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.feature.settings.screens.SpeechToTextSettingsScreen
import com.kiyori.feature.toolbox.buildToolboxCatalog
import com.kiyori.feature.toolbox.toolboxRouteTitle

/** 壳只消费目录投影；名称、插件参数身份与工具目录继续由同一实现解析。 */
internal fun resolveToolboxTitle(entries: List<NavigationEntrySpec>, routeId: String): String? =
    toolboxRouteTitle(buildToolboxCatalog(entries), routeId)

@Composable
internal fun SpeechToTextSettingsRoute(onBack: () -> Unit, onWorkbench: () -> Unit) =
    SpeechToTextSettingsScreen(onBack, onWorkbench)
