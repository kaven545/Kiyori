package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentScreenLeaseTest {
    @Test fun `competing main screen tasks are rejected and another owner cannot release a lease`() {
        val owner = Any()
        val other = Any()
        try {
            assertTrue(PhoneAgentScreenLease.acquire("main-test", owner))
            assertFalse(PhoneAgentScreenLease.acquire("main-test", other))
            PhoneAgentScreenLease.release("main-test", other)
            assertFalse(PhoneAgentScreenLease.acquire("main-test", other))
        } finally { PhoneAgentScreenLease.release("main-test", owner) }
        assertTrue(PhoneAgentScreenLease.acquire("main-test", other))
        PhoneAgentScreenLease.release("main-test", other)
    }

    @Test fun `separate virtual screens retain independent ownership`() {
        val owner = Any()
        try {
            assertTrue(PhoneAgentScreenLease.acquire("virtual-a-test", owner))
            assertTrue(PhoneAgentScreenLease.acquire("virtual-b-test", owner))
        } finally {
            PhoneAgentScreenLease.release("virtual-a-test", owner)
            PhoneAgentScreenLease.release("virtual-b-test", owner)
        }
    }
}
