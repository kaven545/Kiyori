package com.kiyori.feature.browser

import com.kiyori.runtime.browser.browser.BrowserHomeMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionBrowserWindowPolicyTest {
    @Test
    fun `clearing windows opens a home tab for custom mode`() {
        assertFalse(shouldOpenConfiguredHomeAfterClearingWindows(BrowserHomeMode.BLANK))
        assertTrue(shouldOpenConfiguredHomeAfterClearingWindows(BrowserHomeMode.CUSTOM_URL))
    }
}
