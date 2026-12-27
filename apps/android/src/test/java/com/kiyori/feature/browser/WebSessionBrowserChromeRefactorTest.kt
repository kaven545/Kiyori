package com.kiyori.feature.browser

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kiyori.feature.browser.chrome.WebSessionBrowserBottomDrawer
import com.kiyori.feature.browser.chrome.WebSessionBrowserMenuDrawer
import com.kiyori.feature.browser.chrome.WebSessionBrowserWindowCountIcon
import com.kiyori.feature.browser.chrome.formatWebSessionWindowCount
import com.kiyori.feature.browser.chrome.resolveWebSessionBrowserChromeLayout
import com.kiyori.feature.browser.chrome.resolveWebSessionWindowCountFontSizeSp
import com.kiyori.feature.browser.chrome.shouldConstrainDrawerWidth
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.ui.components.renderKiyoriLayout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebSessionBrowserChromeRefactorTest {

    @Test
    fun `chrome layout constrains drawer width only on medium and expanded screens`() {
        val phone = resolveWebSessionBrowserChromeLayout(widthDp = 412f, heightDp = 915f)
        val medium = resolveWebSessionBrowserChromeLayout(widthDp = 700f, heightDp = 900f)
        val expanded = resolveWebSessionBrowserChromeLayout(widthDp = 1200f, heightDp = 900f)

        assertFalse(phone.shouldConstrainDrawerWidth())
        assertTrue(medium.shouldConstrainDrawerWidth())
        assertEquals(600f, medium.drawerMaxWidthDp, 0f)
        assertTrue(expanded.shouldConstrainDrawerWidth())
        assertEquals(680f, expanded.drawerMaxWidthDp, 0f)
    }

    @Test
    fun `bottom drawer centers and caps content width to drawerMaxWidthDp on tablets`() {
        val tabletWidth = 1000
        val layout = resolveWebSessionBrowserChromeLayout(widthDp = tabletWidth.toFloat(), heightDp = 900f)
        renderKiyoriLayout(width = tabletWidth, height = 900, locale = "zh-rCN") {
            WebSessionBrowserBottomDrawer(
                isVisible = true,
                layout = layout,
                onDismissRequest = {},
                onHidden = {},
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .semantics { contentDescription = "tablet-drawer-content" },
                ) {
                    Text("抽屉内容")
                }
            }
        }.use { rendered ->
            val contentNode =
                rendered.nodes().first {
                    it.config.getOrNull(SemanticsProperties.ContentDescription)
                        ?.contains("tablet-drawer-content") == true
                }
            val bounds = contentNode.boundsInRoot
            assertTrue("Drawer content should be capped at 680dp, was ${bounds.width}", bounds.width <= 680.5f)
            assertTrue("Drawer content should be horizontally centered, left=${bounds.left}", bounds.left >= 150f)
            assertEquals(
                tabletWidth / 2f,
                (bounds.left + bounds.right) / 2f,
                2f,
            )
        }
    }

    @Test
    fun `window count formats across zero single double and overflow counts`() {
        assertEquals("0", formatWebSessionWindowCount(-3))
        assertEquals("0", formatWebSessionWindowCount(0))
        assertEquals("1", formatWebSessionWindowCount(1))
        assertEquals("9", formatWebSessionWindowCount(9))
        assertEquals("10", formatWebSessionWindowCount(10))
        assertEquals("99", formatWebSessionWindowCount(99))
        assertEquals("99+", formatWebSessionWindowCount(100))
        assertEquals("99+", formatWebSessionWindowCount(999))

        assertTrue(
            resolveWebSessionWindowCountFontSizeSp("1") >
                resolveWebSessionWindowCountFontSizeSp("99"),
        )
        assertTrue(
            resolveWebSessionWindowCountFontSizeSp("99") >
                resolveWebSessionWindowCountFontSizeSp("99+"),
        )
    }

    @Test
    fun `window count icon remains unclipped under large font scale`() {
        for (font in listOf(1f, 2f)) {
            for (count in listOf(0, 1, 99, 120)) {
                renderKiyoriLayout(width = 120, height = 120, font = font, locale = "zh-rCN") {
                    Box(modifier = Modifier.fillMaxSize()) {
                        WebSessionBrowserWindowCountIcon(count = count)
                    }
                }.use { rendered ->
                    val expectedText = formatWebSessionWindowCount(count)
                    val textNode =
                        rendered.nodes().first { node ->
                            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == expectedText } == true
                        }
                    val bounds = textNode.boundsInRoot
                    assertTrue(
                        "Count '$expectedText' at font=$font must fit inside 21dp frame: $bounds",
                        bounds.width <= 21f && bounds.height <= 21f,
                    )
                    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    textNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    layouts.forEach { layout ->
                        assertFalse(
                            "Count '$expectedText' at font=$font must not overflow vertically or ellipsize (h=${layout.didOverflowHeight}, ellipsized=${layout.isLineEllipsized(0)}, size=${layout.size})",
                            layout.didOverflowHeight || layout.isLineEllipsized(0),
                        )
                        assertTrue(
                            "Count '$expectedText' line width must fit inside 21dp frame: ${layout.getLineRight(0)}",
                            layout.getLineRight(0) <= 21f,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `top bar quick switch chips close button and detected media badge meet 48dp targets`() {
        for (font in listOf(1f, 2f)) {
            val selectedEngines = mutableListOf<WebSessionSearchEngine>()
            var mediaClicked = 0
            var closeClicked = 0
            renderKiyoriLayout(width = 360, height = 400, font = font, locale = "zh-rCN") {
                WebSessionBrowserTopBar(
                    currentUrl = "https://example.org/search?q=kiyori",
                    pageTitle = "Kiyori 搜索结果",
                    detectedVideoCount = 120,
                    showDetectedVideoBadge = true,
                    searchEngine = WebSessionSearchEngine.BAIDU,
                    lastSearchQuery = "kiyori",
                    isSearchEngineQuickSwitchBarVisible = true,
                    onBack = {},
                    onOpenSearch = {},
                    onShowDetectedVideos = { mediaClicked++ },
                    onRefresh = {},
                    onSelectQuickSearchEngine = { selectedEngines += it },
                    onDismissQuickSearchEngineBar = { closeClicked++ },
                )
            }.use { rendered ->
                val clickableNodes =
                    rendered.nodes().filter { node ->
                        node.config.getOrNull(SemanticsActions.OnClick) != null &&
                            node.boundsInRoot.width > 0f
                    }
                assertTrue("Expected top bar + quick switch actions", clickableNodes.size >= 5)
                clickableNodes.forEach { node ->
                    val bounds = node.boundsInRoot
                    assertTrue(
                        "Action target must be >=48dp tall at font=$font: ${node.config} -> $bounds",
                        bounds.height >= 48f,
                    )
                }

                val mediaNode =
                    rendered.nodes().first { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "99+" } == true
                    }
                val mediaButton =
                    generateSequence(mediaNode) { it.parent }
                        .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertTrue(mediaButton.boundsInRoot.width >= 48f && mediaButton.boundsInRoot.height >= 48f)
                assertTrue(mediaButton.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(1, mediaClicked)

                val closeNode =
                    rendered.nodes().first { node ->
                        node.config.getOrNull(SemanticsActions.OnClick) != null &&
                            node.config.getOrNull(SemanticsProperties.ContentDescription)
                                ?.any { it.contains("关闭") } == true
                    }
                assertTrue(closeNode.boundsInRoot.width >= 48f && closeNode.boundsInRoot.height >= 48f)
                assertTrue(closeNode.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(1, closeClicked)

                val targetEngine = WebSessionSearchEngine.entries.first { it != WebSessionSearchEngine.BAIDU }
                val engineNode =
                    rendered.nodes().first { node ->
                        node.config.getOrNull(SemanticsActions.OnClick) != null &&
                            node.config.getOrNull(SemanticsProperties.ContentDescription)
                                ?.contains(targetEngine.displayName) == true
                    }
                assertTrue(engineNode.boundsInRoot.height >= 48f)
                assertTrue(engineNode.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(listOf(targetEngine), selectedEngines)
            }
        }
    }

    @Test
    fun `empty tab state exposes actionable new tab CTA button`() {
        var createdTabs = 0
        renderKiyoriLayout(width = 360, height = 640, locale = "zh-rCN") {
            WebSessionBrowserEmptyTabState(
                onCreateNewTab = { createdTabs++ },
            )
        }.use { rendered ->
            val newTabText =
                rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "新建标签页" } == true
                }
            val buttonNode =
                generateSequence(newTabText) { it.parent }
                    .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue(
                "Empty tab CTA button must meet 48dp height: ${buttonNode.boundsInRoot}",
                buttonNode.boundsInRoot.height >= 48f && buttonNode.boundsInRoot.width >= 48f,
            )
            assertTrue(buttonNode.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(1, createdTabs)
        }
    }

    @Test
    fun `menu drawer context strip actions and menu cells meet 48dp targets and center on tablets`() {
        var copyCount = 0
        var shareCount = 0
        var bookmarksClicked = 0
        renderKiyoriLayout(width = 1000, height = 900, locale = "zh-rCN") {
            WebSessionBrowserMenuDrawer(
                isVisible = true,
                isBookmarked = false,
                canAddBookmark = true,
                hasPage = true,
                onAddBookmark = {},
                onOpenBookmarks = { bookmarksClicked++ },
                onOpenHistory = {},
                onOpenDownloads = {},
                onOpenPlugins = {},
                onOpenFloatingSniffer = {},
                onOpenUserAgent = {},
                onOpenNetworkLog = {},
                onOpenDiagnosticLog = {},
                onOpenFullscreen = {},
                onOpenToolbox = {},
                incognitoEnabled = true,
                isIncognito = false,
                onToggleIncognito = {},
                onOpenPageSource = {},
                onOpenAdMarking = {},
                onOpenSiteConfig = {},
                onOpenSettingsHome = {},
                onExitBrowser = {},
                onCollapse = {},
                pageTitle = "示例网页",
                pageUrl = "https://example.test/article",
                onCopyCurrentUrl = { copyCount++ },
                onShareCurrentPage = { shareCount++ },
            )
        }.use { rendered ->
            val copyIconNode =
                rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        ?.contains("复制当前链接") == true
                }
            val copyNode =
                generateSequence(copyIconNode) { it.parent }
                    .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            val shareIconNode =
                rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        ?.contains("分享当前网页") == true
                }
            val shareNode =
                generateSequence(shareIconNode) { it.parent }
                    .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue("Copy button must be >=48dp: ${copyNode.boundsInRoot}", copyNode.boundsInRoot.width >= 48f && copyNode.boundsInRoot.height >= 48f)
            assertTrue("Share button must be >=48dp: ${shareNode.boundsInRoot}", shareNode.boundsInRoot.width >= 48f && shareNode.boundsInRoot.height >= 48f)
            assertTrue(copyNode.config[SemanticsActions.OnClick].action!!.invoke())
            assertTrue(shareNode.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(1, copyCount)
            assertEquals(1, shareCount)

            val bookmarksNode =
                rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsActions.OnClick) != null &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription)
                            ?.contains("书签") == true
                }
            assertTrue("MenuCell must be >=48dp tall: ${bookmarksNode.boundsInRoot}", bookmarksNode.boundsInRoot.height >= 48f)
            assertTrue(bookmarksNode.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(1, bookmarksClicked)

            val menuSurfaceNode =
                rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        ?.any { it.contains("菜单") } == true
                }
            assertTrue(
                "Menu sheet on tablet should be capped to <=680dp: ${menuSurfaceNode.boundsInRoot}",
                menuSurfaceNode.boundsInRoot.width <= 680.5f,
            )
        }
    }

    @Test
    fun `source contracts enforce edge-to-edge top bar bottom hairline menu clipping and fullscreen insets`() {
        val topBarSource = resolveBrowserSource("WebSessionBrowserTopBar.kt").readText()
        assertFalse(
            "TopBar Surface must not apply statusBarsPadding outside Surface",
            topBarSource.contains("modifier = modifier.fillMaxWidth().statusBarsPadding()"),
        )
        assertTrue(
            "TopBar must consume safeDrawing Top + Horizontal insets inside Surface",
            topBarSource.contains("WindowInsetsSides.Top + WindowInsetsSides.Horizontal"),
        )

        val bottomBarSource = resolveBrowserSource("chrome/WebSessionBrowserBottomBar.kt").readText()
        assertTrue(
            "BottomBar must render a neutral hairline above the browser canvas",
            bottomBarSource.contains("KiyoriSurfaceTokens.outlineWidth") &&
                bottomBarSource.contains("MaterialTheme.colorScheme.outlineVariant"),
        )

        val menuDrawerSource = resolveBrowserSource("chrome/WebSessionBrowserMenuDrawer.kt").readText()
        assertTrue(
            "MenuCell must clip to KiyoriUiShapes.control and apply kiyoriPressScale",
            menuDrawerSource.contains(".clip(KiyoriUiShapes.control)") &&
                menuDrawerSource.contains(".kiyoriPressScale("),
        )
        assertTrue(
            "MenuDrawer must handle landscape horizontal safeDrawing insets",
            menuDrawerSource.contains("WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)"),
        )

        val screenSource = resolveBrowserSource("WebSessionBrowserScreen.kt").readText()
        assertTrue(
            "Fullscreen exit button must respect Bottom + Horizontal safeDrawing insets",
            screenSource.contains("WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal"),
        )
    }

    private fun resolveBrowserSource(relativePath: String): File {
        val candidates =
            listOf(
                File("src/main/java/com/kiyori/feature/browser/$relativePath"),
                File("apps/android/src/main/java/com/kiyori/feature/browser/$relativePath"),
            )
        return candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate browser source $relativePath from ${File(".").absolutePath}")
    }
}
