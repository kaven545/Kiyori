package com.kiyori.app.ai.shell

import com.kiyori.app.shell.KiyoriBrowserReturnTarget
import com.kiyori.app.shell.KiyoriCleanupRequest
import com.kiyori.app.shell.KiyoriShellBackResult
import com.kiyori.app.shell.KiyoriShellChild
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.app.shell.SoftwareHomePage
import com.kiyori.app.shell.resolveExternalBrowserReturnTarget
import com.kiyori.app.shell.restoreKiyoriShellState
import com.kiyori.app.shell.toKiyoriShellSaveableValues
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriDataCleanupTest {
    @Test
    fun `later availability cannot add a category to the confirmation`() {
        val request = KiyoriCleanupRequest(listOf(KiyoriCleanupCategory.CACHE), emptySet(), emptySet())
        val ready = listOf(KiyoriCleanupCategory.CACHE, KiyoriCleanupCategory.PASSWORDS)
        assertTrue(request.stillAvailable(ready))
        assertEquals(listOf(KiyoriCleanupCategory.CACHE), request.categories)
    }

    @Test
    fun `missing required category and empty confirmation both block execution`() {
        val ready = listOf(KiyoriCleanupCategory.CACHE)
        val request = KiyoriCleanupRequest(ready + KiyoriCleanupCategory.WEB_HISTORY, emptySet(), emptySet())
        assertFalse(request.stillAvailable(ready))
        assertFalse(request.copy(categories = emptyList()).stillAvailable(ready))
    }

    @Test
    fun `sensitive categories are opt in`() {
        assertEquals(
            listOf(
                KiyoriCleanupCategory.CACHE,
                KiyoriCleanupCategory.WEB_HISTORY,
                KiyoriCleanupCategory.MINI_APP_HISTORY,
                KiyoriCleanupCategory.SEARCH_HISTORY,
            ),
            kiyoriDefaultCleanupSelection.toList(),
        )
        assertEquals(
            setOf(KiyoriCleanupCategory.COOKIES, KiyoriCleanupCategory.PASSWORDS),
            KiyoriCleanupCategory.entries.filter { it.sensitive }.toSet(),
        )
    }

    @Test
    fun `sweeper keeps module owned and recently used entries`() {
        val root = Files.createTempDirectory("kiyori-cache").toFile()
        try {
            val now = 10_000_000L
            val old = now - KIYORI_CACHE_RECENT_WINDOW_MILLIS - 1
            val stale = File(root, "preview/a.bin").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)); setLastModified(old) }
            File(root, "preview").setLastModified(old)
            val inUse = File(root, "photo_capture.jpg").apply { writeBytes(ByteArray(7)); setLastModified(now - 1_000) }
            val module = File(root, "$KIYORI_MODULE_CACHE_DIR_NAME/toolpkg/x").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(5)); setLastModified(old) }
            val webView = File(root, "$WEBVIEW_CACHE_DIR_NAME/index").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(3)); setLastModified(old) }
            val sweeper = KiyoriCacheSweeper()

            // 模块目录不会被清理，因此不计入可释放空间；WebView 缓存由 clearCache 释放，计入。
            assertEquals(10L + 7L + 3L, sweeper.measure(listOf(root)))
            assertEquals(10L, sweeper.sweep(listOf(root), now))
            assertFalse(stale.exists())
            assertFalse(File(root, "preview").exists())
            assertTrue(inUse.exists())
            assertTrue(module.exists())
            assertTrue(webView.exists())
            assertTrue(root.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `summary separates finished and failed categories`() {
        assertEquals("没有需要清理的内容", summarizeKiyoriCleanup(emptyList()))
        assertEquals(
            "已清理：缓存（1 MB）、Cookie 与登录状态；未完成：网页账号密码（请重试）",
            summarizeKiyoriCleanup(
                listOf(
                    KiyoriCleanupOutcome(KiyoriCleanupCategory.CACHE, true, "1 MB"),
                    KiyoriCleanupOutcome(KiyoriCleanupCategory.COOKIES, true),
                    KiyoriCleanupOutcome(KiyoriCleanupCategory.PASSWORDS, false, "请重试"),
                ),
            ),
        )
    }

    @Test
    fun `cleanup overlay returns to the minus one page and survives state restore`() {
        val minusOne = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.MINUS_ONE)
        val cleanup = minusOne.openChild(KiyoriShellChild.DATA_CLEANUP)
        assertFalse(cleanup.showsBottomBar)
        assertEquals(cleanup, restoreKiyoriShellState(cleanup.toKiyoriShellSaveableValues()))
        val back = cleanup.handleBack()
        assertEquals(KiyoriShellBackResult.CONSUMED, back.result)
        assertEquals(null, back.state.child)
        assertEquals(SoftwareHomePage.MINUS_ONE, back.state.softwareHomePage)
    }

    @Test
    fun `web search from the minus one page returns there after leaving the browser`() {
        val search = KiyoriShellState().showSoftwareHomePage(SoftwareHomePage.MINUS_ONE)
            .openChild(KiyoriShellChild.FULL_SCREEN_WEB_SEARCH)
        val browser = search.openBrowser(search.resolveExternalBrowserReturnTarget())
        assertEquals(KiyoriBrowserReturnTarget.MINUS_ONE_PAGE, browser.browserReturnTarget)
        assertEquals(SoftwareHomePage.MINUS_ONE, browser.exitBrowser().softwareHomePage)
    }
}
