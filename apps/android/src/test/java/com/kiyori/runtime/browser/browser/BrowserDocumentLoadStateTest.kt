package com.kiyori.runtime.browser.browser

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserWindowCreationReason
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = android.app.Application::class)
class BrowserDocumentLoadStateTest {
    private fun session() = StandardBrowserSessionTools.WebSession(
        id = "failure-fixture", webView = mock(), cookieManager = mock(), sessionName = null,
        profile = WebSessionProfile.NORMAL,
        creationReason = BrowserWindowCreationReason.MANUAL_NEW_WINDOW,
    )

    @Test fun `error page finished callback never turns failed document into loaded page`() {
        val session = session()
        session.isLoading = true
        failBrowserDocumentLoad(session)
        assertTrue(hasBrowserDocumentLoadFailed(session))
        assertFalse(session.pageLoaded)
        assertFalse(completeBrowserDocumentLoad(session, "https://example.com/"))
        assertFalse(completeBrowserDocumentLoad(session, "https://example.com/"))
        assertFalse(session.isLoading)
        assertEquals(100, session.loadProgress)
        assertEquals(session.credentialDocumentToken, session.failedBrowserDocumentToken)
        assertEquals(session.credentialDocumentToken, session.finishedBrowserDocumentToken)
        val tools = mock<StandardBrowserSessionTools>()
        assertFalse(tools.isDocumentReady(session))
        assertFalse(tools.waitForDocumentReady(session, 10_000L))
        verifyNoInteractions(session.webView)
    }

    @Test fun `successful retry uses a new document identity instead of inheriting old failure`() {
        val session = session()
        failBrowserDocumentLoad(session)
        val oldDocument = session.credentialDocumentToken
        session.credentialDocumentToken = "new-document"
        assertFalse(hasBrowserDocumentLoadFailed(session))
        assertTrue(completeBrowserDocumentLoad(session, "https://example.com/retry"))
        assertTrue(session.pageLoaded)
        assertEquals(oldDocument, session.failedBrowserDocumentToken)
        assertEquals("new-document", session.finishedBrowserDocumentToken)
    }
}
