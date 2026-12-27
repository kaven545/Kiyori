package com.kiyori.runtime.browser.browser

import com.kiyori.runtime.browser.browser.BrowserElementRuleDelivery.Page
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserViewOwnershipTest {
    private val delivery = BrowserElementRuleDelivery()
    private val page = Page("document", "page", 1L)

    @Test
    fun ruleUpdateDuringNavigationCannotApplyNewTokenToPreviousDocument() {
        var pending: String? = page.document
        var loaded = false
        var loading = true
        fun current() = page.matches(page.document, page.url, page.revision, pending, loaded, loading)
        assertNull(delivery.begin(page, ::current))
        loaded = true
        loading = false
        assertNull(delivery.begin(page, ::current))
        pending = null
        loading = true
        assertNull(delivery.begin(page, ::current))
        loading = false
        loaded = false
        assertNull(delivery.begin(page, ::current))
        loaded = true
        val request = requireNotNull(delivery.begin(page, ::current))
        assertTrue(delivery.ready(request))
        loaded = false
        delivery.finish(request, true) { error("error page received successful result") }
        loaded = true
        assertTrue(delivery.ready(requireNotNull(delivery.begin(page, ::current))))
    }

    @Test
    fun closingCancelsOnlyItsOwnPreparationAndRejectsQueuedResults() {
        val request = requireNotNull(delivery.begin(page) { true })
        val otherTab = BrowserElementRuleDelivery()
        val other = requireNotNull(otherTab.begin(page) { true })
        val work = Job()
        val otherWork = Job()
        request.preparation = work
        other.preparation = otherWork
        delivery.retire()
        delivery.retire()
        assertTrue(work.isCancelled)
        assertTrue(otherWork.isActive)
        assertFalse(delivery.ready(request))
        delivery.finish(request, true) { error("retired tab published a log") }
        assertNull(delivery.begin(page) { true })
        assertTrue(otherTab.ready(other))
        otherTab.retire()
    }

    @Test
    fun sameIdWithAnotherSessionOrViewCannotUseAnOldPreparation() {
        val session = Any()
        val view = Any()
        for (changeSession in listOf(false, true)) {
            var registered = session
            var currentView = view
            val request = requireNotNull(delivery.begin(page) { registered === session && currentView === view })
            if (changeSession) registered = Any() else currentView = Any()
            assertFalse(delivery.ready(request))
            delivery.finish(request, true) { error("published to replacement") }
        }
        assertNull(delivery.begin(page) { false })
    }

    @Test
    fun documentUrlAndRevisionAreRecheckedBeforeDispatchAndOnScriptReturn() {
        for (changed in listOf(page.copy(document = "next"), page.copy(url = "redirect"), page.copy(revision = 2))) {
            for (alreadyDispatched in listOf(false, true)) {
                var current = page
                val request = requireNotNull(delivery.begin(page) { current == page })
                if (alreadyDispatched) assertTrue(delivery.ready(request))
                current = changed
                if (!alreadyDispatched) assertFalse(delivery.ready(request))
                delivery.finish(request, true) { error("stale result") }
                val fresh = requireNotNull(delivery.begin(changed) { current == changed })
                delivery.finish(request, false) { error("old failure consumed the new request") }
                assertTrue(delivery.ready(fresh))
                delivery.invalidate()
            }
        }
    }

    @Test
    fun replacementCancelsOldWorkAndLateCallbackCannotSettleIdenticalRetry() {
        val first = requireNotNull(delivery.begin(page) { true })
        val work = Job()
        first.preparation = work
        val replacement = requireNotNull(delivery.begin(page.copy(revision = 2)) { true })
        assertTrue(work.isCancelled)
        val retry = requireNotNull(delivery.begin(page) { true })
        delivery.finish(first, true) { error("stale success") }
        delivery.finish(replacement, false) { error("stale failure") }
        assertTrue(delivery.ready(retry))
    }

    @Test
    fun backgroundTabRecordsOnlyOneConfirmedSuccessAndCanRecoverFromFailure() {
        val events = mutableListOf<String>()
        val failed = requireNotNull(delivery.begin(page) { true })
        assertNull(delivery.begin(page) { true })
        delivery.finish(failed, false) { events += "failed" }
        val current = requireNotNull(delivery.begin(page) { true })
        assertTrue(delivery.ready(current))
        assertNull(delivery.begin(page) { true })
        delivery.finish(current, true) { events += "confirmed" }
        delivery.finish(current, true) { error("duplicate reply") }
        assertNull(delivery.begin(page) { true })
        assertEquals(listOf("failed", "confirmed"), events)
        val newer = requireNotNull(delivery.begin(page.copy(revision = 2)) { true })
        assertTrue(delivery.ready(newer))
    }
}
