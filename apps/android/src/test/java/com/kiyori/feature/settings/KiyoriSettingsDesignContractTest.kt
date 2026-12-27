package com.kiyori.feature.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mist Glass 统一设置设计语言与全模块收口门禁：
 * - 设置页宿主（KiyoriCollapsingSettingsPage / KiyoriSettingsWorkspacePage）绘制统一晨雾渐变背景与透明顶栏；
 * - 唯一卡片容器（KiyoriSettingsGroupCard）使用 20dp 中性分组底面，不叠加高光或阴影；
 * - KiyoriSettingsUi 中的分组与 Hub 原语统一委托至 ui.components.settings 唯一真源；
 * - 已统一页面禁止回退使用旧 KiyoriSettingsSectionCard、手写 RoundedCornerShape 或嵌套 Scaffold。
 */
class KiyoriSettingsDesignContractTest {
    @Test
    fun `canonical settings hosts and card use mist glass backdrop and flat 20dp group`() {
        val pageHost = source("ui/components/settings/KiyoriCollapsingSettingsPage.kt")
        assertTrue(pageHost.contains(".kiyoriMistBackdrop(mistColors, appearance = resolvedAppearance)"))
        val cardBlock = pageHost.substringAfter("internal fun KiyoriSettingsGroupCard(")
            .substringBefore("@OptIn(")
        assertTrue(cardBlock.contains("KiyoriUiShapes.groupCard"))
        assertFalse(cardBlock.contains(".kiyoriGlassCardEdge("))
        assertTrue(cardBlock.contains("containerColor = mistColors.cardFill"))
        assertTrue(cardBlock.contains("defaultElevation = 0.dp"))

        val workspaceHost = source("ui/components/settings/KiyoriSettingsWorkspacePage.kt")
        assertTrue(workspaceHost.contains(".kiyoriMistBackdrop(mistColors"))
        assertTrue(workspaceHost.contains("containerColor = Color.Transparent"))
    }

    @Test
    fun `shell settings and hub primitives delegate to canonical settings kit`() {
        val settingsUi = source("ui/components/settings/hub/KiyoriSettingsUi.kt")
        val legacyGroupBlock = settingsUi.substringAfter("internal fun KiyoriSettingsGroupSection(")
            .substringBefore("internal fun KiyoriSettingsRow(")
        assertTrue(legacyGroupBlock.contains("KiyoriSettingsSection("))

        val sectionBlock = settingsUi.substringAfter("internal fun KiyoriHubSettingsSection(")
            .substringBefore("internal fun KiyoriHubLineIcon(")
        assertTrue(sectionBlock.contains("KiyoriSettingsSection("))

        val rowBlock = settingsUi.substringAfter("internal fun KiyoriHubSettingsRow(")
            .substringBefore("internal fun KiyoriHubSwitchRow(")
        assertTrue(rowBlock.contains("KiyoriSettingsNavRow("))

        val dividerBlock = settingsUi.substringAfter("internal fun KiyoriHubRowDivider(")
            .substringBefore("internal fun KiyoriHubSearchCapsule(")
        assertTrue(dividerBlock.contains("KiyoriSettingsRowDivider("))

        val searchBlock = settingsUi.substringAfter("internal fun KiyoriHubSearchCapsule(")
        assertTrue(searchBlock.contains("KiyoriSearchCapsuleButton("))

        val controls = source("ui/components/settings/KiyoriSettingsControls.kt")
        val canonicalSearch = controls.substringAfter("internal fun KiyoriSearchCapsuleButton(")
        assertTrue(canonicalSearch.contains("mistColors.sunkenFill"))
    }

    @Test
    fun `unified settings pages conform to mist glass kit without legacy card or scaffold drift`() {
        val migratedPages = listOf(
            "app/ai/shell/KiyoriSettingsHomePage.kt",
            "app/ai/shell/AgentSettingsPage.kt",
            "app/ai/shell/EngineManagementPage.kt",
            "app/ai/shell/KiyoriRuntimePage.kt",
            "app/ai/shell/DshRuntimePage.kt",
            "app/ai/shell/AntigravityAccountPage.kt",
            "app/ai/shell/CodexSettingsPage.kt",
            "feature/settings/screens/ToolPermissionSettingsScreen.kt",
            "feature/settings/screens/ExternalHttpChatSettingsScreen.kt",
        )

        migratedPages.forEach { path ->
            val text = source(path)
            assertFalse("$path must not use deprecated KiyoriSettingsSectionCard", text.contains("KiyoriSettingsSectionCard("))
            assertFalse("$path must not use deprecated KiyoriSettingsGroupSection", text.contains("KiyoriSettingsGroupSection("))
            assertFalse("$path must not nest raw Scaffold(", Regex("(?<![A-Za-z])Scaffold\\(").containsMatchIn(text))
            assertFalse("$path must not hardcode RoundedCornerShape(", text.contains("RoundedCornerShape("))
        }

        val home = source("app/ai/shell/KiyoriSettingsHomePage.kt")
        assertTrue(home.contains("KiyoriHubSearchCapsule("))
        assertTrue(home.contains("resolveSettingsHomeIconColors()"))
        assertFalse(home.contains("kiyoriSettingsHomeGroupTitles"))

        val permission = source("feature/settings/screens/ToolPermissionSettingsScreen.kt")
        assertTrue(permission.contains("KiyoriSettingsStatusBanner("))
        assertTrue(permission.contains("KiyoriSettingsSection("))
        assertTrue(permission.contains("horizontalPadding = 0.dp"))

        val dsh = source("app/ai/shell/DshRuntimePage.kt")
        assertTrue(dsh.contains("KiyoriSettingsStatusBanner("))
        assertTrue(dsh.contains("KiyoriSettingsInfoRow("))
        assertTrue(dsh.contains("KiyoriSettingsNavRow("))

        val antigravity = source("app/ai/shell/AntigravityAccountPage.kt")
        assertTrue(antigravity.contains("KiyoriSettingsSection("))
        assertTrue(antigravity.contains("KiyoriSettingsExpandableRow("))
        assertTrue(antigravity.contains("KiyoriOutlinedTextField("))

        val codex = source("app/ai/shell/CodexSettingsPage.kt")
        assertTrue(codex.contains("KiyoriSettingsStatusBanner("))
        assertTrue(codex.contains("KiyoriSettingsSection("))
        assertTrue(codex.contains("KiyoriSettingsNavRow("))
        assertTrue(codex.contains("KiyoriSettingsRowDivider("))
        assertFalse("CodexSettingsPage must not use Toast.makeText", codex.contains("Toast.makeText("))

        val kiyoriRuntime = source("app/ai/shell/KiyoriRuntimePage.kt")
        assertTrue(kiyoriRuntime.contains("mistColors.sunkenFill"))
        assertTrue(kiyoriRuntime.contains("KiyoriTextStyles.tabular("))

        val extHttp = source("feature/settings/screens/ExternalHttpChatSettingsScreen.kt")
        assertTrue(extHttp.contains("KiyoriSettingsSection("))

        val artifactStorage = source("feature/settings/screens/ArtifactStorageSettingsScreen.kt")
        assertFalse(artifactStorage.contains("KiyoriSettingsGroupSection("))
        assertTrue(artifactStorage.contains("KiyoriSettingsSection("))

        val modelSections = listOf(
            "feature/settings/sections/AdvancedSettingsSection.kt",
            "feature/settings/sections/ModelParametersSection.kt",
            "feature/settings/sections/ModelApiSettingsSection.kt",
        )
        modelSections.forEach { path ->
            assertTrue("$path must use KiyoriSettingsGroupCard", source(path).contains("KiyoriSettingsGroupCard("))
        }

        val prompts = source("feature/settings/screens/ModelPromptsSettingsScreen.kt")
        assertFalse("ModelPromptsSettingsScreen must not use OutlinedCard(", prompts.contains("OutlinedCard("))
        assertTrue(prompts.contains("KiyoriSettingsGroupCard("))

        val history = source("feature/settings/screens/ChatHistorySettingsScreen.kt")
        assertFalse("ChatHistorySettingsScreen must not import unused RoundedCornerShape", history.contains("import androidx.compose.foundation.shape.RoundedCornerShape"))
        assertTrue(history.contains("KiyoriSettingsRowDivider("))
    }

    @Test
    fun `shell toolbox file home chat chrome and vertical shells adopt mist glass tokens`() {
        val nav = source("app/shell/KiyoriPrimaryNavigation.kt")
        assertTrue(nav.contains("PrimaryDestination.MINI_APP_HOME"))
        assertTrue(nav.contains("PrimaryDestination.FILE_MANAGEMENT_HOME"))
        assertTrue(nav.contains("PrimaryDestination.SETTINGS_HOME"))
        assertTrue(nav.contains("KiyoriFloatingCapsuleBottomBar("))
        assertTrue(nav.contains("KiyoriFloatingCapsuleBottomBarItem("))
        val capsule = source("ui/components/KiyoriBottomBar.kt").substringAfter("private fun KiyoriFloatingGlassChrome(")
        assertTrue(capsule.contains("mistColors.cardFallbackFill"))
        assertTrue(capsule.contains("mistColors.sheetHairline"))
        assertTrue(capsule.contains(".kiyoriFloatingLiquidGlass("))
        assertFalse(nav.contains("useMistChrome"))

        listOf(
            "app/ai/shell/KiyoriMinusOnePage.kt",
            "app/shell/KiyoriMinusOneQuickToolsPage.kt",
            "feature/toolbox/ToolboxPage.kt",
            "app/ai/shell/KiyoriFileHomePage.kt",
            "app/ai/components/AppContent.kt",
            "feature/chat/details/ConversationDetailsScreen.kt",
        ).forEach { path ->
            val text = source(path)
            assertTrue("$path must apply kiyoriMistBackdrop", text.contains("kiyoriMistBackdrop("))
        }

        val form = source("ui/components/ToolboxWorkbench.kt").substringAfter("internal fun ToolboxForm(")
            .substringBefore("internal fun ToolboxSection(")
        assertFalse("嵌入工具正文不能重画宿主晨雾背景", form.contains(".kiyoriMistBackdrop("))
        assertTrue(form.contains("KiyoriLayoutTokens.formMaxWidth"))

        val cleanup = source("app/shell/KiyoriDataCleanupPage.kt")
        assertFalse(cleanup.contains("KiyoriSettingsGroupSection("))
        assertTrue(cleanup.contains("KiyoriSettingsSection("))
        assertTrue(cleanup.contains("KiyoriSettingsRowDivider("))

        val runtimeSheet = source("ui/engines/RuntimeModelSheet.kt")
        assertTrue(runtimeSheet.contains("KiyoriSettingsGroupCard("))
        assertTrue(runtimeSheet.contains("mistColors.sunkenFill"))

        val bottomDrawer = source("ui/components/KiyoriDraggableBottomDrawer.kt")
        assertTrue(bottomDrawer.contains("mistColors.sheetHairline"))
        assertTrue(bottomDrawer.contains("mistColors.sheetFallbackFill"))
        assertTrue(bottomDrawer.contains("mistColors.sheetRim"))

        val biliBar = source("feature/bilibili/BiliHubScreen.kt")
        assertTrue(biliBar.contains("KiyoriMediaBottomBar("))
        val mediaChrome = source("ui/components/KiyoriMediaHubChrome.kt")
        assertTrue(mediaChrome.contains("KiyoriFloatingCapsuleBottomBar("))
        assertTrue(mediaChrome.contains("color = mist.chromeFill"))
        assertTrue(mediaChrome.contains("BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline)"))

        val bangumi = source("feature/bilibili/bangumi/BangumiScreen.kt")
        assertTrue(bangumi.contains("KiyoriGlassCard(") || bangumi.contains("mistColors.cardHairline"))

        val animeMine = source("feature/anime/AnimeMinePage.kt")
        assertTrue(animeMine.contains("KiyoriSettingsGroupCard("))
    }

    private fun source(relativeToKiyori: String): String =
        repositoryFile("apps/android/src/main/java/com/kiyori/$relativeToKiyori").readText()

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(6) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }
}
