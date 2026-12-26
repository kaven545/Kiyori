package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.resolveKiyoriSettingsDetailScreen
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.feature.settings.screens.appearance.KiyoriAppearanceTab
import com.kiyori.feature.settings.screens.appearance.resolveAppearanceTabForAnchor
import com.kiyori.ui.engines.KiyoriEngineBrandIconKind
import com.kiyori.ui.engines.KiyoriEngineBrandSpec
import com.kiyori.ui.engines.allCanonicalEngineIds
import com.kiyori.ui.engines.allKiyoriEngineBrandSpecs
import com.kiyori.ui.engines.resolveKiyoriEngineBrandSpec
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSettingsRebuildTest {
    private val resolveString: (Int) -> String = { resId ->
        when (resId) {
            R.string.settings_title -> "设置"
            R.string.toolbox -> "工具箱"
            R.string.agent_settings_title -> "智能体"
            R.string.kiyori_account_settings_title -> "账号"
            R.string.kiyori_appearance_settings_title -> "界面"
            R.string.kiyori_data_settings_title -> "数据管理"
            R.string.appearance_group_theme -> "主题"
            R.string.appearance_group_text_lang -> "字体与语言"
            R.string.appearance_group_display_motion -> "显示与动效"
            R.string.appearance_group_related -> "相关外观"
            R.string.appearance_row_global_font -> "全局字体"
            R.string.appearance_row_global_font_desc -> "调整应用文字大小与字体"
            R.string.kiyori_appearance_settings_language_title -> "应用语言"
            R.string.kiyori_appearance_settings_language_desc -> "切换界面语言或跟随系统"
            R.string.appearance_row_chat_appearance_link -> "对话外观"
            R.string.appearance_row_chat_appearance_link_desc -> "配置消息气泡、背景与输入框样式"
            else -> "res-$resId"
        }
    }

    @Test
    fun `engine brand icon registry covers all canonical EngineIds with honest provenance metadata`() {
        assertEquals(
            allCanonicalEngineIds.toSet(),
            allKiyoriEngineBrandSpecs.map(KiyoriEngineBrandSpec::engineId).toSet(),
        )
        assertEquals(4, allKiyoriEngineBrandSpecs.size)

        val kiyori = resolveKiyoriEngineBrandSpec(EngineId.KIYORI)
        assertEquals(KiyoriEngineBrandIconKind.OFFICIAL_PRODUCT_ICON, kiyori.iconKind)
        assertTrue(kiyori.isOfficialProductAsset)
        assertTrue(kiyori.hasVerifiedBrandDrawable)
        assertEquals(R.drawable.ic_kiyori_app_icon, kiyori.drawableRes)
        assertTrue(kiyori.attributionNote.contains("ic_kiyori_app_icon"))

        val codex = resolveKiyoriEngineBrandSpec(EngineId.CODEX)
        assertEquals(KiyoriEngineBrandIconKind.VERIFIED_VENDOR_MARK, codex.iconKind)
        assertFalse(codex.isOfficialProductAsset)
        assertTrue(codex.hasVerifiedBrandDrawable)
        assertEquals("OpenAI", codex.providerName)
        assertEquals(R.drawable.ic_account_openai, codex.drawableRes)
        assertTrue(codex.attributionNote.contains("OpenAI"))

        val deepSeek = resolveKiyoriEngineBrandSpec(EngineId.DEEPSEEK_HARNESS)
        assertEquals(KiyoriEngineBrandIconKind.VERIFIED_VENDOR_MARK, deepSeek.iconKind)
        assertFalse(deepSeek.isOfficialProductAsset)
        assertTrue(deepSeek.hasVerifiedBrandDrawable)
        assertEquals("DeepSeek", deepSeek.providerName)
        assertEquals(R.drawable.ic_account_deepseek, deepSeek.drawableRes)

        val antigravity = resolveKiyoriEngineBrandSpec(EngineId.ANTIGRAVITY)
        assertEquals(KiyoriEngineBrandIconKind.MONOGRAM_PLACEHOLDER, antigravity.iconKind)
        assertFalse(antigravity.isOfficialProductAsset)
        assertFalse(antigravity.hasVerifiedBrandDrawable)
        assertNull(antigravity.drawableRes)
        assertEquals("AG", antigravity.monogramText)
        assertTrue(antigravity.attributionNote.contains("placeholder", ignoreCase = true))

        val unknownFallback = resolveKiyoriEngineBrandSpec(EngineId("custom-agent"))
        assertEquals(KiyoriEngineBrandIconKind.MONOGRAM_PLACEHOLDER, unknownFallback.iconKind)
        assertFalse(unknownFallback.isOfficialProductAsset)
        assertEquals("CU", unknownFallback.monogramText)
    }

    @Test
    fun `spot anchor controller enforces one-shot consume, ignores mismatches, and handles reduced motion`() {
        val nullController = KiyoriSpotFocusController(initialTarget = null)
        assertNull(nullController.tryConsume(KiyoriSettingsAnchor.KIYORI_REQUEST_LIMIT))
        assertFalse(nullController.isConsumed)

        val controller = KiyoriSpotFocusController(initialTarget = KiyoriSettingsAnchor.PERMISSION_ROOT)
        assertFalse(controller.isConsumed)
        // Mismatched anchor must not consume or mutate state
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.STYLE_SCHEMES))
        assertFalse(controller.isConsumed)

        // Matching anchor fires exactly once
        val firstToken = controller.tryConsume(KiyoriSettingsAnchor.PERMISSION_ROOT)
        assertNotNull(firstToken)
        assertTrue(controller.isConsumed)

        // Recomposition must never re-fire for the same target
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.PERMISSION_ROOT))
        assertTrue(controller.isConsumed)

        // Updating to same target is a no-op (still consumed)
        controller.updateTarget(KiyoriSettingsAnchor.PERMISSION_ROOT)
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.PERMISSION_ROOT))

        // Updating to a new target resets one-shot gate cleanly
        controller.updateTarget(KiyoriSettingsAnchor.NOTIFY_SOUND)
        assertFalse(controller.isConsumed)
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.PERMISSION_ROOT))
        val secondToken = controller.tryConsume(KiyoriSettingsAnchor.NOTIFY_SOUND)
        assertNotNull(secondToken)
        assertTrue(secondToken!! > firstToken!!)
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.NOTIFY_SOUND))

        // Clear resets target cleanly
        controller.clear()
        assertNull(controller.targetAnchor)
        assertFalse(controller.isConsumed)
        assertNull(controller.tryConsume(KiyoriSettingsAnchor.NOTIFY_SOUND))

        // Highlight timing specs for animated and reduced motion modes
        val animated = KiyoriSpotFocusController.resolveHighlightSpec(reducedMotion = false)
        assertEquals(KiyoriSpotHighlightMode.FLASH_ANIMATED, animated.mode)
        assertEquals(1600, animated.durationMs)
        assertEquals(0.48f, animated.peakAlpha, 0.0001f)
        assertEquals(
            listOf(0f, 0.48f, 0f, 0.48f, 0f),
            animated.keyframeProgressAlpha.map { it.second },
        )

        val reduced = KiyoriSpotFocusController.resolveHighlightSpec(reducedMotion = true)
        assertEquals(KiyoriSpotHighlightMode.STATIC_REDUCED_MOTION, reduced.mode)
        assertEquals(1000, reduced.durationMs)
        assertEquals(0.48f, reduced.peakAlpha, 0.0001f)
        assertEquals(
            listOf(0.48f, 0.48f),
            reduced.keyframeProgressAlpha.map { it.second },
        )
    }

    @Test
    fun `settings search catalog covers all global appearance, theme pack, interface, language, and system entries without duplicates`() {
        val catalog = buildKiyoriSettingsSearchCatalog(resolveString)
        val ids = catalog.map(KiyoriSettingsSearchEntry::id)
        assertEquals("Catalog must have zero duplicate IDs", ids.size, ids.toSet().size)

        val requiredAppearanceIds = listOf(
            "appearance.theme_mode",
            "appearance.accent_presets",
            "appearance.custom_hue",
            "appearance.wallpaper_color",
            "appearance.surface_material",
            "appearance.corner_scale",
            "appearance.theme_packs",
            "appearance.theme_pack_import_edit",
            "appearance.feature_icon_style",
            "appearance.table_tint",
            "appearance.compact_density",
            "appearance.reduce_transparency",
            "appearance.reduce_motion",
            "appearance.haptics",
            "appearance.dynamic_media_accent",
            "appearance.${KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT}",
            "appearance.${KiyoriAppearanceSettingsAction.OPEN_LANGUAGE}",
            "appearance.${KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE}",
            "appearance.reading_settings_bridge",
            "system.storage_cleanup",
            "more.${KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE}",
            "system.about",
        )
        requiredAppearanceIds.forEach { expectedId ->
            assertTrue("Missing search catalog entry: $expectedId", expectedId in ids)
        }
        assertEquals(
            "Log console should appear exactly once in the catalog without duplicate hits",
            1,
            catalog.count { it.target == KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE) },
        )

        // Verify natural Chinese & English query hits
        val queryExpectations = listOf(
            "主题模式" to "appearance.theme_mode",
            "强调色" to "appearance.accent_presets",
            "自定义色相" to "appearance.custom_hue",
            "壁纸取色" to "appearance.wallpaper_color",
            "表面材质" to "appearance.surface_material",
            "圆角比例" to "appearance.corner_scale",
            "纸墨书卷" to "appearance.theme_packs",
            "导入主题包" to "appearance.theme_pack_import_edit",
            "功能图标风格" to "appearance.feature_icon_style",
            "表格底色" to "appearance.table_tint",
            "紧凑密度" to "appearance.compact_density",
            "降低透明度" to "appearance.reduce_transparency",
            "减弱动效" to "appearance.reduce_motion",
            "触觉反馈" to "appearance.haptics",
            "动态取色" to "appearance.dynamic_media_accent",
            "阅读排版" to "appearance.reading_settings_bridge",
            "应用语言" to "appearance.${KiyoriAppearanceSettingsAction.OPEN_LANGUAGE}",
            "存储与清理" to "system.storage_cleanup",
            "诊断与日志" to "more.${KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE}",
            "关于 Kiyori" to "system.about",
            "更多功能 权限管理" to "more.${KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS}",
        )
        queryExpectations.forEach { (query, expectedId) ->
            val hits = searchKiyoriSettings(catalog, query)
            assertTrue(
                "Query '$query' should match '$expectedId', actual=${hits.map { it.id }}",
                hits.any { it.id == expectedId },
            )
        }

        // Breadcrumb hierarchy & specific anchor check for Global Appearance entries
        val themeEntry = catalog.single { it.id == "appearance.theme_mode" }
        assertEquals("设置 › 界面 › 主题", themeEntry.path)
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_THEME,
            ),
            themeEntry.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS,
            ),
            catalog.single { it.id == "appearance.theme_packs" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_ICON_STYLE,
            ),
            catalog.single { it.id == "appearance.feature_icon_style" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT,
            ),
            catalog.single { it.id == "appearance.table_tint" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_COMPACT_DENSITY,
            ),
            catalog.single { it.id == "appearance.compact_density" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_HAPTICS,
            ),
            catalog.single { it.id == "appearance.haptics" }.target,
        )
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_LANGUAGE,
            ),
            catalog.single { it.id == "appearance.${KiyoriAppearanceSettingsAction.OPEN_LANGUAGE}" }.target,
        )
        val readerBridge = catalog.single { it.id == "appearance.reading_settings_bridge" }
        assertEquals(KiyoriSettingsSearchTarget.Tool(ToolSettingsDestination.READER), readerBridge.target)
        val storageEntry = catalog.single { it.id == "system.storage_cleanup" }
        assertEquals("设置", storageEntry.path)
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.STORAGE_PATHS), storageEntry.target)
        val diagEntry = catalog.single { it.id == "more.${KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE}" }
        assertEquals("设置", diagEntry.path)
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE), diagEntry.target)
        assertEquals(
            "设置",
            catalog.single { it.id == "more.${KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS}" }.path,
        )
        assertEquals(
            "设置",
            catalog.single { it.id == "more.${KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY}" }.path,
        )
        assertEquals(
            "设置",
            catalog.single { it.id == "more.${KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW}" }.path,
        )
    }

    @Test
    fun `reorganized settings home exposes 5 untitled sections with 19 renamed items and live summary`() {
        assertEquals(
            listOf("", "", "", "", ""),
            kiyoriSettingsHomeSections.map(KiyoriSettingsHomeSectionSpec::title),
        )
        assertEquals(
            listOf("账号", "智能体", "工具箱"),
            kiyoriSettingsHomeSections[0].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("浏览器", "下载器", "文件管理", "广告拦截"),
            kiyoriSettingsHomeSections[1].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("阅读", "音乐", "视频", "语音"),
            kiyoriSettingsHomeSections[2].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("界面", "权限", "存储路径", "数据管理"),
            kiyoriSettingsHomeSections[3].entries.map(KiyoriSettingsHomeEntry::title),
        )
        assertEquals(
            listOf("日志", "网络代理", "使用引导", "关于Kiyori"),
            kiyoriSettingsHomeSections[4].entries.map(KiyoriSettingsHomeEntry::title),
        )

        val flattenedSectionActions = kiyoriSettingsHomeSections.flatMap { it.entries }.map { it.action }
        assertEquals(flattenedSectionActions.size, flattenedSectionActions.toSet().size)
        assertTrue(KiyoriSettingsHomeAction.OPEN_PERMISSIONS in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_NETWORK_PROXY in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_LOG_CONSOLE in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_STORAGE_PATHS in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_READING_SETTINGS in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_ONBOARDING_REVIEW in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_ABOUT_KIYORI in flattenedSectionActions)
        assertTrue(KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS in flattenedSectionActions)
        assertFalse(KiyoriSettingsHomeAction.OPEN_MORE_FEATURES in flattenedSectionActions)

        assertEquals(
            listOf("数据与存储", "系统与隐私", "帮助与关于"),
            kiyoriMoreFeaturesDisplaySections.map(KiyoriMoreFeaturesSettingsGroupSpec::title),
        )
        val displayedMoreActions = kiyoriMoreFeaturesDisplaySections.flatMap { it.entries }.map { it.action }
        assertEquals(KiyoriMoreFeaturesSettingsAction.entries.toSet(), displayedMoreActions.toSet())
        assertEquals(KiyoriMoreFeaturesSettingsAction.entries.size, displayedMoreActions.size)

        // Live appearance summary formatting
        val defaultSummary = formatKiyoriSettingsAppearanceSummary(
            appearanceConfig = KiyoriGlobalAppearanceConfig(),
            quickTheme = KiyoriSettingsQuickTheme.LIGHT,
            languageLabel = "简体中文",
        )
        assertEquals("雾蓝 · 浅色 · 简体中文", defaultSummary)

        val packSummary = formatKiyoriSettingsAppearanceSummary(
            appearanceConfig = KiyoriGlobalAppearanceConfig(activeThemePackId = KiyoriThemePack.Paper.id),
            quickTheme = KiyoriSettingsQuickTheme.DARK,
            languageLabel = "English",
        )
        assertEquals("纸墨书卷 · 深色 · English", packSummary)

        val wallpaperSummary = formatKiyoriSettingsAppearanceSummary(
            appearanceConfig = KiyoriGlobalAppearanceConfig(
                accentSource = KiyoriAccentSource.WALLPAPER,
                accentPresetId = KiyoriAppAccent.ID_DUSK,
            ),
            quickTheme = KiyoriSettingsQuickTheme.FOLLOW_SYSTEM,
            languageLabel = "简体中文",
        )
        assertEquals("壁纸取色 · 自动 · 简体中文", wallpaperSummary)
    }

    @Test
    fun `every deep spot anchor resolves to an anchored destination and appearance anchors map to exact pillar tabs`() {
        assertEquals(
            Screen.ScreenControlSettingsAnchored(KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS,
                KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY,
            ),
        )
        assertEquals(
            Screen.ScreenControlSettingsAnchored(KiyoriSettingsAnchor.SCREEN_CONTROL_SCREENSHOT),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS,
                KiyoriSettingsAnchor.SCREEN_CONTROL_SCREENSHOT,
            ),
        )
        assertEquals(
            Screen.SubagentSettingsAnchored(KiyoriSettingsAnchor.SUBAGENT_LIMITS),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.SUBAGENT_SETTINGS,
                KiyoriSettingsAnchor.SUBAGENT_LIMITS,
            ),
        )
        assertEquals(
            Screen.AntigravityAccountAnchored(KiyoriSettingsAnchor.ANTIGRAVITY_MODELS),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT,
                KiyoriSettingsAnchor.ANTIGRAVITY_MODELS,
            ),
        )
        assertEquals(
            Screen.AppearanceSettingsAnchored(KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.APPEARANCE_SETTINGS,
                KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT,
            ),
        )
        assertEquals(
            Screen.AgentNotificationSettings(KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE),
            resolveKiyoriSettingsDetailScreen(
                KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS,
                KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE,
            ),
        )

        assertEquals(KiyoriAppearanceTab.THEME, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_THEME))
        assertEquals(KiyoriAppearanceTab.THEME, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS))
        assertEquals(KiyoriAppearanceTab.INTERFACE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_INTERFACE))
        assertEquals(KiyoriAppearanceTab.INTERFACE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT))
        assertEquals(KiyoriAppearanceTab.INTERFACE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_ICON_STYLE))
        assertEquals(KiyoriAppearanceTab.INTERFACE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_COMPACT_DENSITY))
        assertEquals(KiyoriAppearanceTab.INTERFACE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_HAPTICS))
        assertEquals(KiyoriAppearanceTab.LANGUAGE, resolveAppearanceTabForAnchor(KiyoriSettingsAnchor.APPEARANCE_LANGUAGE))

        val anchoredScreenSources = listOf(
            "app/ai/shell/KiyoriRuntimePage.kt",
            "app/ai/shell/AntigravityAccountPage.kt",
            "feature/settings/screens/FunctionalConfigScreen.kt",
            "feature/settings/screens/ContextSummarySettingsScreen.kt",
            "feature/settings/screens/ToolPermissionSettingsScreen.kt",
            "feature/settings/screens/AgentPersonalizationScreen.kt",
            "feature/settings/screens/ScreenControlSettingsScreen.kt",
            "feature/settings/screens/SubagentSettingsScreen.kt",
            "feature/settings/screens/MemorySettingsScreen.kt",
            "feature/settings/screens/EnvironmentVariablesScreen.kt",
            "feature/settings/screens/ChatAppearanceSettingsScreens.kt",
            "feature/settings/screens/AgentGeneralSettingsScreens.kt",
            "feature/settings/screens/appearance/KiyoriAppearanceCenterPage.kt",
        )
        anchoredScreenSources.forEach { relPath ->
            val src = source(relPath)
            assertTrue("$relPath must host KiyoriSpotFocusScope", src.contains("KiyoriSpotFocusScope("))
        }
        val spotModifierSources = anchoredScreenSources.filterNot { it.endsWith("SubagentSettingsScreen.kt") } +
            "integration/ai/settings/SubagentSettingsContent.kt"
        spotModifierSources.forEach { relPath ->
            val src = source(relPath)
            assertTrue("$relPath must apply Modifier.kiyoriSpotAnchor", src.contains("kiyoriSpotAnchor("))
        }
    }

    @Test
    fun `brand icons, persona drawer, and settings UI stay free of forbidden raw M3 widgets`() {
        val personaSource = source("feature/settings/screens/PersonaCardGenerationScreen.kt")
        assertTrue(personaSource.contains("KiyoriModalSideDrawer("))
        assertFalse(personaSource.contains("ModalNavigationDrawer("))
        assertFalse(personaSource.contains("ModalDrawerSheet("))
        assertTrue(personaSource.contains(".navigationBarsPadding()"))

        val engineMgmtSource = source("app/ai/shell/EngineManagementPage.kt")
        assertTrue(engineMgmtSource.contains("KiyoriEngineBrandIcon("))
        assertFalse(engineMgmtSource.contains("Icons.Outlined.RocketLaunch"))

        val enginePanelSource = source("ui/engines/EngineModelPanel.kt")
        assertTrue(enginePanelSource.contains("KiyoriEngineBrandIcon("))
        assertFalse(enginePanelSource.contains("Icons.Outlined.RocketLaunch"))

        val settingsUiSource = source("ui/components/settings/hub/KiyoriSettingsUi.kt")
        assertTrue(settingsUiSource.contains("KiyoriSwitch("))
        assertFalse(settingsUiSource.contains("SwitchDefaults"))
    }

    private fun source(relativeToKiyori: String): String {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(6) {
            val candidate = current?.let { File(it, "apps/android/src/main/java/com/kiyori/$relativeToKiyori") }
            if (candidate?.isFile == true) return candidate.readText()
            current = current?.parentFile
        }
        error("Unable to locate $relativeToKiyori")
    }
}
