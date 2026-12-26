package com.kiyori.feature.browser

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import com.kiyori.runtime.browser.userscript.ui.WebSessionUserscriptUiState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserPluginRoute
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCookieUiState
import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadItem
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadUiState
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.browser.chrome.WebSessionBrowserBottomBar
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSheetBackHandler
import com.kiyori.ui.components.KiyoriSheetBackRegistry
import com.kiyori.ui.components.KiyoriSheetBackStack
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.LocalKiyoriSheetBackRegistry
import com.kiyori.ui.components.renderKiyoriLayout
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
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
class BrowserSheetsAndNavigatorTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun userscriptQuerySurvivesDetailButIsClearedWhenLeavingTheWorkbench() {
        val list = WebSessionBrowserPluginRoute.Userscripts()
        var route by mutableStateOf<WebSessionBrowserPluginRoute>(list)
        rule.setContent {
            WebSessionBrowserPluginSheet(
                pages = rememberSaveableStateHolder(), route = route,
                userscriptState = WebSessionUserscriptUiState(), currentPageMenuCommands = emptyList(),
                currentPageUrl = "", cookieState = BrowserCookieUiState(), cookieReaderEnabled = false,
                onOpenPlugin = { _, _, _ -> }, onRefreshCookies = {}, onSetCookieReaderEnabled = {},
                onOpenPluginLibrarySource = {}, onNavigateToOverview = {},
                onInstallUserscriptFromUrl = {}, onImportUserscript = {}, onConfirmUserscriptInstall = {},
                onCancelUserscriptInstall = {}, onSetUserScriptsAllowed = {}, onSetUserscriptEnabled = { _, _ -> },
                onDeleteUserscript = {}, onCheckUserscriptUpdate = {}, onCheckAllUserscriptUpdates = {},
                onApplyUserscriptUpdate = {}, onApplyAllSafeUserscriptUpdates = {},
                onSetUserscriptsEnabled = { _, _ -> }, onDeleteUserscripts = {},
                onOpenUserscriptDetail = {}, onLoadUserscriptDetail = {}, onOpenNewUserscriptEditor = {},
                onOpenExistingUserscriptEditor = {}, onOpenUserscriptDraftEditor = {}, onInvokeUserscriptMenu = {},
            )
        }
        rule.onNode(hasSetTextAction()).performTextReplacement("sample-filter")
        rule.onNodeWithText("sample-filter").assertExists()
        rule.runOnIdle { route = WebSessionBrowserPluginRoute.UserscriptDetail(7L) }
        rule.onNodeWithText("sample-filter").assertDoesNotExist()
        rule.runOnIdle { route = list }
        rule.onNodeWithText("sample-filter").assertExists()
        rule.runOnIdle { route = WebSessionBrowserPluginRoute.Overview }
        rule.waitForIdle()
        rule.runOnIdle { route = list }
        rule.onNodeWithText("sample-filter").assertDoesNotExist()
    }

    @Test
    fun cookieValuesRequireExplicitRevealAndResetOnNavigation() {
        val initial = "https://example.invalid/path"
        var url by mutableStateOf(initial)
        rule.setContent {
            WebSessionBrowserCookieSheet(
                state = BrowserCookieUiState(targetUrl = initial, header = "first=sample-one; second=sample-two"),
                currentPageUrl = url,
                cookieReaderEnabled = true,
                onRefresh = {},
                onNavigateBack = {},
            )
        }
        rule.onNodeWithText("sample-one").assertDoesNotExist()
        rule.onNodeWithText(initial).assertDoesNotExist()
        rule.onNodeWithContentDescription("显示 first").performClick()
        rule.onNodeWithText("sample-one").assertExists()
        rule.onNodeWithContentDescription("显示 second").performClick()
        rule.onNodeWithText("sample-one").assertDoesNotExist()
        rule.onNodeWithText("sample-two").assertExists()
        rule.runOnIdle { url = "" }
        rule.onNodeWithContentDescription("复制 second").assertDoesNotExist()
        rule.runOnIdle { url = "https://other.invalid/" }
        rule.onNodeWithText("sample-two").assertDoesNotExist()
        rule.onNodeWithContentDescription("复制 second").assertDoesNotExist()
    }


    @Test
    fun `history sheet icon is determined by explicit HistorySheetMode rather than title string`() {
        assertEquals(KiyoriActionIcons.history, resolveHistorySheetIcon(HistorySheetMode.HISTORY))
        assertEquals(Icons.Filled.Favorite, resolveHistorySheetIcon(HistorySheetMode.FAVORITES))
        assertNotEquals(
            resolveHistorySheetIcon(HistorySheetMode.HISTORY),
            resolveHistorySheetIcon(HistorySheetMode.FAVORITES),
        )
        assertEquals("历史", resolveHistorySheetDefaultTitle(HistorySheetMode.HISTORY))
        assertEquals("收藏", resolveHistorySheetDefaultTitle(HistorySheetMode.FAVORITES))

        val source = resolveBrowserSource("WebSessionHistorySheet.kt").readText()
        assertFalse(
            "WebSessionHistorySheet must never infer icon or semantics from Chinese display string '收藏'",
            source.contains("""title == "收藏""""),
        )
        assertTrue(
            "WebSessionHistorySheet must resolve icon through explicit HistorySheetMode enum",
            source.contains("resolveHistorySheetIcon(mode)"),
        )
    }

    @Test
    fun `history date grouping distinguishes today yesterday earlier and zero timestamps`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2026, 12, 25, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val today = ZonedDateTime.of(2026, 12, 25, 0, 5, 0, 0, zone).toInstant().toEpochMilli()
        val yesterday = ZonedDateTime.of(2026, 12, 24, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val earlier = ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals("", resolveHistoryDateGroupLabel(0L, nowMillis = now, zoneId = zone))
        assertEquals("今天", resolveHistoryDateGroupLabel(today, nowMillis = now, zoneId = zone))
        assertEquals("昨天", resolveHistoryDateGroupLabel(yesterday, nowMillis = now, zoneId = zone))
        assertEquals("更早", resolveHistoryDateGroupLabel(earlier, nowMillis = now, zoneId = zone))
    }

    @Test
    fun `sheet back registry and back stack enforce LIFO step order from search to detail to outer dismiss`() {
        val registry = KiyoriSheetBackRegistry()
        val backStack = KiyoriSheetBackStack("list")
        var searchQuery by mutableStateOf("kiyori")
        var selectionMode by mutableStateOf(true)
        var outerDismissCount by mutableIntStateOf(0)

        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                CompositionLocalProvider(LocalKiyoriSheetBackRegistry provides registry) {
                    KiyoriSheetNavigator(backStack = backStack) { route ->
                        when (route) {
                            "list" -> {
                                KiyoriSheetBackHandler(enabled = searchQuery.isNotBlank()) {
                                    searchQuery = ""
                                }
                                KiyoriSheetBackHandler(enabled = selectionMode) {
                                    selectionMode = false
                                }
                                Text("List:$searchQuery:$selectionMode")
                            }
                            "detail" -> {
                                Text("Detail")
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Navigate into detail while search & selection were active on list.
        backStack.push("detail")
        rule.waitForIdle()
        assertEquals("detail", backStack.current)

        fun dispatchBackOrDismiss() {
            if (!registry.dispatchBack()) {
                outerDismissCount++
            }
        }

        // Back #1: pops detail back to list (does NOT dismiss outer drawer).
        dispatchBackOrDismiss()
        rule.waitForIdle()
        assertEquals("list", backStack.current)
        assertEquals(0, outerDismissCount)

        // Back #2: exits selection mode first (LIFO).
        dispatchBackOrDismiss()
        rule.waitForIdle()
        assertFalse(selectionMode)
        assertEquals("kiyori", searchQuery)
        assertEquals(0, outerDismissCount)

        // Back #3: clears search query.
        dispatchBackOrDismiss()
        rule.waitForIdle()
        assertEquals("", searchQuery)
        assertEquals(0, outerDismissCount)

        // Back #4: stack & sub-states exhausted -> falls through to outer dismiss.
        dispatchBackOrDismiss()
        rule.waitForIdle()
        assertEquals(1, outerDismissCount)
    }

    @Test
    fun `modal bottom drawer provides LocalKiyoriSheetBackRegistry for nested KiyoriSheetNavigator`() {
        val backStack = KiyoriSheetBackStack("root")
        var capturedRegistry: KiyoriSheetBackRegistry? = null
        var dismissed = 0

        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                KiyoriModalBottomDrawer(
                    onDismissRequest = { dismissed++ },
                ) {
                    capturedRegistry = LocalKiyoriSheetBackRegistry.current
                    KiyoriSheetNavigator(backStack = backStack) { step ->
                        Column { Text("Step:$step") }
                    }
                }
            }
        }
        rule.waitForIdle()

        val registry = requireNotNull(capturedRegistry) {
            "KiyoriModalBottomDrawer must provide LocalKiyoriSheetBackRegistry"
        }
        backStack.push("detail")
        rule.waitForIdle()
        assertTrue(backStack.canPop)

        // First back is consumed by KiyoriSheetNavigator inside the Dialog registry.
        assertTrue(registry.dispatchBack())
        rule.waitForIdle()
        assertEquals("root", backStack.current)
        assertEquals(0, dismissed)

        // Second back is not consumed -> outer drawer can dismiss.
        assertFalse(registry.dispatchBack())
    }

    @Test
    fun `history sheet detail action navigates into in-sheet detail step`() {
        val sampleEntry = WebSessionHistoryEntry(
            url = "https://example.org/docs/guide",
            title = "Kiyori 架构指南",
            visitedAt = System.currentTimeMillis(),
            category = WebSessionHistoryCategory.WEB,
        )
        renderKiyoriLayout(width = 390, height = 760, locale = "zh-rCN") {
            WebSessionHistorySheet(
                entries = listOf(sampleEntry),
                bookmarkFolders = emptyList(),
                systemBackEnabled = true,
                onOpenEntry = { true },
                onOpenWebUrl = {},
                onBookmarkMutation = {},
                onDeleteHistoryEntries = {},
                mode = HistorySheetMode.HISTORY,
            )
        }.use { rendered ->
            val detailIcon = rendered.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.contains("查看记录详情") == true
            }
            val detailButton = generateSequence(detailIcon) { it.parent }
                .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue(
                "History detail button must meet 48dp touch target: ${detailButton.boundsInRoot}",
                detailButton.boundsInRoot.width >= 48f && detailButton.boundsInRoot.height >= 48f,
            )
        }
    }

    @Test
    fun `download sheet inline actions enforce 48dp touch targets and avoid nested browser theme`() {
        val downloadSource = resolveBrowserSource("WebSessionDownloadDrawer.kt").readText()
        assertFalse(
            "DownloadSearchAndFilterBar must not nest opaque KiyoriBrowserTheme inside KiyoriAccentTheme",
            downloadSource.contains("KiyoriBrowserTheme("),
        )
        assertTrue(
            "WebSessionDownloadDrawer must wire KiyoriSheetNavigator for task detail step",
            downloadSource.contains("KiyoriSheetNavigator("),
        )
        assertTrue(
            "WebSessionDownloadDrawer must wire KiyoriSheetBackHandler for search and batch exit",
            downloadSource.contains("KiyoriSheetBackHandler("),
        )

        val dialogsSource = resolveBrowserSource("WebSessionDownloadDrawerDialogs.kt").readText()
        assertTrue(
            "Split dialogs file must define DownloadTaskDetailStep",
            dialogsSource.contains("internal fun DownloadTaskDetailStep("),
        )
        assertTrue(
            "Detail/confirm flow must clearly separate 仅删除记录 and 删除记录与本地文件",
            dialogsSource.contains("仅删除记录") && dialogsSource.contains("删除记录与本地文件"),
        )

        val completedItem = BrowserDownloadItem(
            id = "dl-1",
            fileName = "guide.pdf",
            sourceUrl = "https://example.org/guide.pdf",
            mimeType = "application/pdf",
            status = "completed",
            type = "file",
            progress = 1f,
            downloadedBytes = 2048L,
            totalBytes = 2048L,
            speedBytesPerSecond = 0L,
            destinationPath = "/storage/emulated/0/Download/guide.pdf",
            createdAt = 1_700_000_000_000L,
            completedAt = 1_700_000_010_000L,
            isM3u8Package = false,
            errorMessage = null,
            canPause = false,
            canResume = false,
            canCancel = false,
            canRetry = false,
            canDelete = true,
            canDeleteFile = true,
            canOpenFile = true,
            canOpenLocation = true,
            canRedownload = true,
            canMergeToMp4 = false,
        )
        renderKiyoriLayout(width = 390, height = 760, locale = "zh-rCN") {
            WebSessionDownloadSheet(
                uiState = BrowserDownloadUiState(tasks = listOf(completedItem)),
                onPauseDownload = {},
                onResumeDownload = {},
                onCancelDownload = {},
                onRetryDownload = {},
                onDeleteDownload = { _, _ -> },
                onOpenDownloadedFile = {},
                onOpenDownloadFileManager = {},
                onStartManualDownload = { _, _, _, _ -> true },
                onRedownload = {},
                onRenameDownload = { _, _, _ -> },
                onMoveDownload = { _, _ -> },
                onCopyDownloadUrl = {},
                onShareDownload = {},
                onCopyDownloadLocation = {},
                onTransferDownload = {},
                onMergeDownloadToMp4 = {},
                onOpenDownloadSettings = null,
            )
        }.use { rendered ->
            val detailLabelNode = rendered.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "详情" } == true
            }
            val detailTarget = generateSequence(detailLabelNode) { it.parent }
                .first { it.boundsInRoot.height >= 48f && it.boundsInRoot.width >= 48f }
            assertTrue(
                "Download inline action outer target must be >=48dp: ${detailTarget.boundsInRoot}",
                detailTarget.boundsInRoot.width >= 48f && detailTarget.boundsInRoot.height >= 48f,
            )
        }
    }

    @Test
    fun `browser bottom bar shows active download badge on menu slot when downloads are running`() {
        renderKiyoriLayout(width = 390, height = 120, locale = "zh-rCN") {
            WebSessionBrowserBottomBar(
                canNavigateBack = true,
                canGoForward = false,
                tabCount = 3,
                activeDownloadCount = 2,
                onBack = {},
                onForward = {},
                onHome = {},
                onTabs = {},
                onToolbox = {},
            )
        }.use { rendered ->
            val menuNode = rendered.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.any { it.contains("进行中下载 2 项") } == true
            }
            assertTrue(menuNode.boundsInRoot.height >= 48f)
            assertTrue(
                rendered.nodes().any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "2" } == true
                },
            )
        }
    }

    private fun resolveBrowserSource(relativePath: String): File {
        val candidates = listOf(
            File("src/main/java/com/kiyori/feature/browser/$relativePath"),
            File("apps/android/src/main/java/com/kiyori/feature/browser/$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate browser source $relativePath from ${File(".").absolutePath}")
    }
}
