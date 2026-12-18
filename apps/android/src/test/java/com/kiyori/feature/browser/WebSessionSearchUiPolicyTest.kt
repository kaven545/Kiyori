package com.kiyori.feature.browser

import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_MENU_LABEL_SIZE_SP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_ACTION_SIZE_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_GAP_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_HORIZONTAL_PADDING_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_SEARCH_HEIGHT_DP
import com.kiyori.feature.browser.chrome.WEB_SESSION_BROWSER_TOP_VERTICAL_PADDING_DP
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionSearchUiPolicyTest {
    @Test
    fun `every search engine exposes a real icon resource`() {
        assertTrue(WebSessionSearchEngine.entries.all { engine -> engine.iconResId != 0 })
        assertEquals(
            WebSessionSearchEngine.entries.size,
            WebSessionSearchEngine.entries.map { engine -> engine.iconResId }.toSet().size,
        )
    }

    @Test
    fun `full screen search uses the compact browser menu scale`() {
        assertEquals(8, WEB_SESSION_BROWSER_TOP_HORIZONTAL_PADDING_DP)
        assertEquals(8, WEB_SESSION_BROWSER_TOP_VERTICAL_PADDING_DP)
        assertEquals(48, WEB_SESSION_BROWSER_TOP_ACTION_SIZE_DP)
        assertEquals(48, WEB_SESSION_BROWSER_TOP_SEARCH_HEIGHT_DP)
        assertEquals(6, WEB_SESSION_BROWSER_TOP_GAP_DP)
        assertEquals(3, WEB_SESSION_SEARCH_SCREEN_INPUT_MAX_LINES)
        assertEquals(22, WEB_SESSION_SEARCH_SCREEN_INPUT_LINE_HEIGHT_SP)
        assertEquals(21, WEB_SESSION_SEARCH_SCREEN_SUBMIT_ICON_SIZE_DP)
        assertEquals(18, WEB_SESSION_SEARCH_SCREEN_ENGINE_ICON_SIZE_DP)
        assertEquals(42, WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_HEIGHT_DP)
        assertEquals(19, WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_ICON_SIZE_DP)
        assertEquals(46, WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_WIDTH_DP)
        assertEquals(14, WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_ICON_SIZE_DP)
        assertEquals(10, WEB_SESSION_SEARCH_SCREEN_CURRENT_ACTION_LABEL_SIZE_SP)
        assertEquals(4, WEB_SESSION_SEARCH_SCREEN_CURRENT_OUTER_VERTICAL_PADDING_DP)
        assertEquals(4, WEB_SESSION_SEARCH_SCREEN_CURRENT_INFO_VERTICAL_PADDING_DP)
        assertEquals(12, WEB_SESSION_SEARCH_SCREEN_CURRENT_TITLE_SIZE_SP)
        assertEquals(10, WEB_SESSION_SEARCH_SCREEN_CURRENT_URL_SIZE_SP)
        assertEquals(28, WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CHIP_HEIGHT_DP)
        assertEquals(12, WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_ICON_SIZE_DP)
        assertEquals(22, WEB_SESSION_SEARCH_ENGINE_SWITCH_BAR_CLOSE_SIZE_DP)
        assertEquals(21, WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP)
        assertEquals(11, WEB_SESSION_BROWSER_MENU_LABEL_SIZE_SP)
        assertTrue(
            WEB_SESSION_SEARCH_SCREEN_ENGINE_CARD_ICON_SIZE_DP <=
                WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP
        )
    }
}
