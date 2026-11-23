package com.kiyori.platform.accessibility

import org.junit.Assert.*
import org.junit.Test

class AccessibilitySnapshotGuardTest {
    @Test fun `window changes page events expiry and clock rollback reject old references`() {
        var now = 100L
        val guard = AccessibilitySnapshotGuard { now }
        val token = guard.capture(7)
        assertTrue(guard.isCurrent(token, 7))
        assertFalse(guard.isCurrent(token, 8))
        now = 99
        assertFalse(guard.isCurrent(token, 7))
        now = 100 + AccessibilitySnapshotGuard.MAX_AGE_MS + 1
        assertFalse(guard.isCurrent(token, 7))
        now = 101
        guard.invalidate()
        assertFalse(guard.isCurrent(token, 7))
    }

    @Test fun `new capture and service reconnect never reuse a node reference`() {
        val first = AccessibilitySnapshotGuard { 0 }
        val old = first.capture(1)
        val next = first.capture(1)
        assertNotEquals(old, next)
        assertFalse(first.isCurrent(old, 1))
        val reconnected = AccessibilitySnapshotGuard { 0 }
        val newConnection = reconnected.capture(1)
        assertNotEquals(old, newConnection)
        assertFalse(reconnected.isCurrent(next, 1))
    }
}
