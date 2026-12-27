package com.kiyori.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全站顶栏与状态栏延伸规范的源码级防回退守卫：
 * 1. 禁止共享顶栏组件私自创建 selfBackdrop 重绘无光晕晨雾矩形块（杜绝图 1 泛白横条与图 3 蓝雾三明治）；
 * 2. 禁止生产页面调用 KiyoriStatusBarSurface() 单独填白拼接异色顶栏（杜绝状态栏两截色）；
 * 3. 锁定已收口页面的沉浸晨雾 / 纯净画布顶栏契约。
 */
class KiyoriTopBarChromeContractTest {
    private val sourceRoot by lazy { repositoryFile("apps/android/src/main/java/com/kiyori") }

    @Test
    fun sharedTopBarsDoNotPaintSelfBackdropMistStrip() {
        val compactTopBar = stripComments(File(sourceRoot, "ui/components/KiyoriTopBarActions.kt").readText())
        val compactBody = compactTopBar.substringAfter("internal fun KiyoriCompactTopBar(")
            .substringBefore("internal fun KiyoriTopBarIconButton(")
        assertFalse(
            "KiyoriCompactTopBar 禁止私自创建 selfBackdrop 重绘无光晕晨雾背景",
            compactBody.contains("selfBackdrop") || compactBody.contains("kiyoriMistBackdrop("),
        )

        val fileSearchPage = stripComments(File(sourceRoot, "app/ai/shell/KiyoriFileSearchPage.kt").readText())
        val fileSearchTopBar = fileSearchPage.substringAfter("internal fun KiyoriFileSearchTopBar(")
            .substringBefore("private inline fun <reified T : Any> fileSearchStateSaver")
        assertFalse(
            "KiyoriFileSearchTopBar 禁止私自创建 selfBackdrop 重绘无光晕晨雾背景",
            fileSearchTopBar.contains("selfBackdrop") || fileSearchTopBar.contains("kiyoriMistBackdrop("),
        )
    }

    @Test
    fun productionScreensDoNotStitchKiyoriStatusBarSurfaceAboveTopBars() {
        val offenders = kotlinSources()
            .filterNot { it.first.endsWith("ui/components/KiyoriTopBarActions.kt") }
            .filter { (_, text) -> STATUS_BAR_SURFACE_CALL.containsMatchIn(stripComments(text)) }
            .map { it.first }
        assertEquals(
            "生产页面禁止调用 KiyoriStatusBarSurface() 拼接状态栏，请由顶栏容器直接消费顶部安全区：$offenders",
            emptyList<String>(),
            offenders,
        )
    }

    @Test
    fun keyScreensHonorCanvasClassTopBarRules() {
        val fileHomeManager = stripComments(File(sourceRoot, "app/ai/shell/KiyoriFileHomeManager.kt").readText())
        assertTrue(
            "KiyoriFileHomeManager 必须复用透明晨雾 KiyoriCompactTopBar",
            fileHomeManager.contains("KiyoriCompactTopBar("),
        )

        val weatherCity = stripComments(File(sourceRoot, "feature/toolbox/weather/ui/WeatherCityManageScreen.kt").readText())
        val weatherSettings = stripComments(File(sourceRoot, "feature/toolbox/weather/ui/WeatherSettingsScreen.kt").readText())
        assertTrue("WeatherCityManageScreen 必须使用 KiyoriCompactTopBar", weatherCity.contains("KiyoriCompactTopBar("))
        assertTrue("WeatherSettingsScreen 必须使用 KiyoriCompactTopBar", weatherSettings.contains("KiyoriCompactTopBar("))

        val browserTopBar = stripComments(File(sourceRoot, "feature/browser/WebSessionBrowserTopBar.kt").readText())
        val browserChromeLayer = browserTopBar.substringAfter("private fun BrowserChromeLayer(")
            .substringBefore("private fun BrowserChromeIconButton(")
        assertFalse(
            "浏览器 B 类纯净画布顶栏禁止叠涂 kiyoriMistBackdrop",
            browserChromeLayer.contains("kiyoriMistBackdrop("),
        )

        val userscriptEditor = stripComments(File(sourceRoot, "feature/browser/WebSessionUserscriptEditor.kt").readText())
        val userscriptHeader = userscriptEditor.substringAfter("private fun UserscriptEditorHeader(")
        assertFalse(
            "UserscriptEditorHeader 的 KiyoriCompactTopBar 不应清零 windowInsets 导致未延伸至状态栏",
            userscriptHeader.contains("windowInsets = WindowInsets(0"),
        )

        val browserBottomBar = stripComments(File(sourceRoot, "feature/browser/chrome/WebSessionBrowserBottomBar.kt").readText())
        assertFalse(
            "浏览器 B 类底栏承载区应与顶栏对称使用中性 surface，禁止叠涂 kiyoriMistBackdrop",
            browserBottomBar.contains("kiyoriMistBackdrop("),
        )

        val computerScreen = stripComments(File(sourceRoot, "feature/chat/webview/computer/ComputerScreen.kt").readText())
        val terminal = stripComments(File(sourceRoot, "integration/ai/KiyoriEnvironmentDrawer.kt").readText())
        val canvas = terminal.substringAfter("override fun TerminalCanvas(").substringBefore("override fun Page(")
        assertFalse(computerScreen.contains("KiyoriStatusBarAppearanceOverride("))
        assertTrue(canvas.contains("KiyoriStatusBarAppearanceOverride(darkIcons = false)") &&
            canvas.contains("WindowInsetsSides.Top"))
        assertTrue(terminal.substringAfter("override fun Header(").contains("KiyoriCompactTopBar("))

        val conversationDetails = stripComments(File(sourceRoot, "feature/chat/details/ConversationDetailsScreen.kt").readText())
        assertTrue(
            "全屏 ConversationDetailsScreen 顶部页签胶囊必须避让状态栏安全区",
            conversationDetails.contains("WindowInsetsSides.Top"),
        )

        val webToAppChrome = stripComments(File(sourceRoot, "integration/webtoapp/KiyoriWebToAppChrome.kt").readText())
        val compactSection = webToAppChrome.substringAfter("override fun CompactTopBar(")
            .substringBefore("override fun ExtendedFab(")
        assertTrue(
            "应用工坊 A 类整页晨雾必须提供 MistPageBackdrop 且顶栏不加硬分割线",
            webToAppChrome.contains("override fun MistPageBackdrop(") &&
                compactSection.contains("showBottomHairline = false"),
        )

        val readerDropdown = stripComments(repositoryFile("libraries/reader/app/src/main/java/io/legado/app/ui/widget/components/menuItem/RoundDropdownMenu.kt").readText())
        assertFalse(
            "阅读跨窗 RoundDropdownMenu 必须使用高实度 sheetFallbackFill，禁止使用半透 sheetFill 造成透字重影",
            readerDropdown.contains("mist?.sheetFill"),
        )
        val readerDialog = stripComments(repositoryFile("libraries/reader/app/src/main/java/io/legado/app/ui/widget/components/alert/AppAlertDialog.kt").readText())
        assertFalse(
            "阅读跨窗 AppAlertDialog 必须使用高实度 sheetFallbackFill",
            readerDialog.contains("mist?.sheetFill"),
        )
        val readerTopBarButton = stripComments(repositoryFile("libraries/reader/app/src/main/java/io/legado/app/ui/widget/components/topbar/TopBarButton.kt").readText())
        assertFalse(
            "阅读晨雾模式顶栏按钮禁止返回 0.dp 间距导致圆钮重叠",
            readerTopBarButton.contains("if (rememberReaderMistTokens() != null) return 0.dp"),
        )
    }

    private fun kotlinSources(): List<Pair<String, String>> =
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(sourceRoot).invariantSeparatorsPath to it.readText() }.toList()

    private fun stripComments(text: String): String =
        text.lineSequence().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }

    private companion object {
        val STATUS_BAR_SURFACE_CALL = Regex("(?<!fun\\s)(?<![\\w.])KiyoriStatusBarSurface\\(")
    }
}
