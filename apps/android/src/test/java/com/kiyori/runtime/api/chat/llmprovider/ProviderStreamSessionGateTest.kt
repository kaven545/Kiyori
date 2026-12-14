package com.kiyori.runtime.api.chat.llmprovider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderStreamSessionGateTest {
    @Test
    fun staleCompletionCannotClearNewSessionHandles() {
        val gate = ProviderStreamSessionGate()
        val oldSession = gate.begin()
        var oldCancelled = false
        gate.bindCall(oldSession, owner = "old") { oldCancelled = true }

        val newSession = gate.begin()
        var newCancelled = false
        gate.bindCall(newSession, owner = "new") { newCancelled = true }
        gate.complete(oldSession)

        // 并发请求共享同一服务时，新会话不能把仍在进行的旧会话取消。
        assertFalse(oldCancelled)
        assertFalse(newCancelled)
        assertTrue(gate.cancelActive())
        assertTrue(newCancelled)
    }

    @Test
    fun cancellationStateBelongsOnlyToItsGeneration() {
        val gate = ProviderStreamSessionGate()
        val oldSession = gate.begin()
        gate.cancelActive()

        val newSession = gate.begin()

        assertTrue(gate.isCancelled(oldSession))
        assertFalse(gate.isCancelled(newSession))
    }

    @Test
    fun lateBindingFromCancelledSessionIsRejectedAndCancelled() {
        val gate = ProviderStreamSessionGate()
        val oldSession = gate.begin()
        gate.cancelActive()
        var lateHandleCancelled = false

        gate.bindResponse(oldSession, owner = "late") { lateHandleCancelled = true }

        assertTrue(lateHandleCancelled)
    }

    @Test
    fun replacingCallWithinSessionCancelsPreviousHandle() {
        val gate = ProviderStreamSessionGate()
        val session = gate.begin()
        var firstCancellationCount = 0
        var secondCancellationCount = 0

        gate.bindCall(session, owner = "first") { firstCancellationCount += 1 }
        gate.bindCall(session, owner = "second") { secondCancellationCount += 1 }

        assertEquals(1, firstCancellationCount)
        assertEquals(0, secondCancellationCount)
        assertTrue(gate.cancelActive())
        assertEquals(1, firstCancellationCount)
        assertEquals(1, secondCancellationCount)
    }

    @Test
    fun cancelActiveClosesResponseAndCancelsCallExactlyOnce() {
        val gate = ProviderStreamSessionGate()
        val session = gate.begin()
        var callCancellationCount = 0
        var responseCancellationCount = 0
        gate.bindCall(session, owner = "call") { callCancellationCount += 1 }
        gate.bindResponse(session, owner = "response") { responseCancellationCount += 1 }

        assertTrue(gate.cancelActive())
        assertFalse(gate.cancelActive())

        assertEquals(1, callCancellationCount)
        assertEquals(1, responseCancellationCount)
    }

    @Test
    fun staleResponseClearCannotClearNewResponse() {
        val gate = ProviderStreamSessionGate()
        val oldSession = gate.begin()
        var oldCancellationCount = 0
        gate.bindResponse(oldSession, owner = "old") { oldCancellationCount += 1 }

        val newSession = gate.begin()
        var newCancellationCount = 0
        gate.bindResponse(newSession, owner = "new") { newCancellationCount += 1 }
        gate.clearResponse(oldSession, owner = "old")

        assertEquals(0, oldCancellationCount)
        assertEquals(0, newCancellationCount)
        assertTrue(gate.cancelActive())
        assertEquals(1, newCancellationCount)
    }

    @Test
    fun concurrentSessionsHaveIndependentHandlesAndCancelTogether() {
        val gate = ProviderStreamSessionGate()
        val first = gate.begin()
        val second = gate.begin()
        var firstCancelled = 0
        var secondCancelled = 0
        gate.bindCall(first, owner = "first-call") { firstCancelled += 1 }
        gate.bindResponse(second, owner = "second-response") { secondCancelled += 1 }

        assertFalse(gate.isCancelled(first))
        assertFalse(gate.isCancelled(second))
        gate.complete(first)
        assertEquals(0, firstCancelled)
        assertEquals(0, secondCancelled)

        var lateCancelled = 0
        gate.bindResponse(first, owner = "late") { lateCancelled += 1 }
        assertEquals(1, lateCancelled)
        assertTrue(gate.cancelActive())
        assertEquals(0, firstCancelled)
        assertEquals(1, secondCancelled)
        assertFalse(gate.isCancelled(first))
        assertTrue(gate.isCancelled(second))
        assertFalse(gate.cancelActive())
    }

    @Test
    fun completedSessionRejectsLateBinding() {
        val gate = ProviderStreamSessionGate()
        val session = gate.begin()
        gate.complete(session)
        var lateCancellationCount = 0

        gate.bindCall(session, owner = "late") { lateCancellationCount += 1 }

        assertEquals(1, lateCancellationCount)
        assertFalse(gate.cancelActive())
    }
}
