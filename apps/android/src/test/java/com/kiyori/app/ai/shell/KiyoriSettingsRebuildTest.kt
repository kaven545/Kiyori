package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriThemePack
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
            R.string.kiyori_appearance_settings_title -> "界面定制"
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
            "system.diagnostics_logs",
            "system.about",
        )
        requiredAppearanceIds.forEach { expectedId ->
            assertTrue("Missing search catalog entry: $expectedId", expectedId in ids)
        }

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
            "诊断与日志" to "system.diagnostics_logs",
            "关于 Kiyori" to "system.about",
        )
        queryExpectations.forEach { (query, expectedId) ->
            val hits = searchKiyoriSettings(catalog, query)
            assertTrue(
                "Query '$query' should match '$expectedId', actual=${hits.map { it.id }}",
                hits.any { it.id == expectedId },
            )
        }

        // Breadcrumb hierarchy check for Global Appearance entries
        val themeEntry = catalog.single { it.id == "appearance.theme_mode" }
        assertEquals("设置 › 界面定制 › 主题", themeEntry.path)
        assertEquals(
            KiyoriSettingsSearchTarget.Detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS),
            themeEntry.target,
        )
        val readerBridge = catalog.single { it.id == "appearance.reading_settings_bridge" }
        assertEquals(KiyoriSettingsSearchTarget.Tool(ToolSettingsDestination.READER), readerBridge.target)
        val storageEntry = catalog.single { it.id == "system.storage_cleanup" }
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.STORAGE_PATHS), storageEntry.target)
        val diagEntry = catalog.single { it.id == "system.diagnostics_logs" }
        assertEquals(KiyoriSettingsSearchTarget.Page(KiyoriSettingsRoute.LOG_CONSOLE), diagEntry.target)
    }

    @Test
    fun `reorganized settings home and more features sections preserve every entry and summarize live appearance`() {
        assertEquals(
            listOf("账号与智能体", "界面定制", "工具与内容", "数据与系统"),
            kiyoriSettingsHomeSections.map(KiyoriSettingsHomeSectionSpec::title),
        )
        val flattenedSectionActions = kiyoriSettingsHomeSections.flatMap { it.entries }.map { it.action }
        val legacyHomeActions = kiyoriSettingsHomeGroups.flatten().map { it.action }
        assertEquals(legacyHomeActions.toSet(), flattenedSectionActions.toSet())
        assertEquals(legacyHomeActions.size, flattenedSectionActions.size)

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

        val settingsUiSource = source("app/ai/shell/KiyoriSettingsUi.kt")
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
