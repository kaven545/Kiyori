package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentInputPolicyTest {
    @Test fun `normalized points follow actual portrait landscape and resized frame geometry`() {
        assertEquals(720 to 1552, normalizedPhonePoint("[500,500]", 1440, 3104))
        assertEquals(1552 to 720, normalizedPhonePoint("500,500", 3104, 1440))
        assertEquals(360 to 776, normalizedPhonePoint("500,500", 720, 1552))
        assertEquals(0 to 0, normalizedPhonePoint("0,0", 1440, 3104))
        assertEquals(1439 to 3103, normalizedPhonePoint("1000,1000", 1440, 3104))
        assertEquals(0 to 0, normalizedPhonePoint("1000,1000", 1, 1))
    }
    @Test fun `malformed physical pixel guesses and unavailable dimensions never become coordinates`() {
        listOf("1440,3104", "-1,500", "500.5,2", "500", "1,2,3", "x,2").forEach {
            assertNull(it, normalizedPhonePoint(it, 1440, 3104))
        }
        assertNull(normalizedPhonePoint("500,500", 0, 3104))
    }
    @Test fun `foreign target cannot turn a host chat field into task input`() {
        listOf("Tap","Long Press","Swipe","Type","ClickNode","SetNodeText").forEach {
            assertTrue(blocksHostChatInput(it,"tv.danmaku.bili","com.kiyori","com.kiyori"))
        }
        assertFalse(blocksHostChatInput("Launch","tv.danmaku.bili","com.kiyori","com.kiyori"))
        assertFalse(blocksHostChatInput("Type",null,"com.kiyori","com.kiyori"))
        assertFalse(blocksHostChatInput("Type","com.kiyori","com.kiyori","com.kiyori"))
        assertFalse(blocksHostChatInput("Type","tv.danmaku.bili","tv.danmaku.bili","com.kiyori"))
    }
    @Test fun `repeated rejection stops without replay and successful action resets failure budget`() {
        val guard = PhoneAgentFailureGuard()
        assertFalse(guard.record(false)); assertFalse(guard.record(false)); assertTrue(guard.record(false))
        assertFalse(guard.record(true)); assertFalse(guard.record(false))
        guard.reset(); assertFalse(guard.record(false)); assertFalse(guard.record(false))
    }

    @Test fun `model wait is finite bounded and rejects malformed values without a silent default`() {
        assertEquals(1_000L,phoneAgentWaitMillis(null))
        assertEquals(250L,phoneAgentWaitMillis("0.25 seconds"))
        assertEquals(10_000L,phoneAgentWaitMillis("10"))
        assertEquals(0L,phoneAgentWaitMillis("0 seconds"))
        listOf("NaN","Infinity","1e100","-1 seconds","11 seconds","","one","1 seconds extra").forEach {
            assertNull(it,phoneAgentWaitMillis(it))
        }
    }

    @Test fun `fresh observation requests do not consume action failure budget but remain bounded`() {
        val guard = PhoneAgentFailureGuard()
        repeat(7) { assertFalse(guard.record(false, refreshRequired = true)) }
        assertTrue(guard.record(false, refreshRequired = true))
        assertTrue(guard.stopReason.contains("8 observations"))
        assertFalse(guard.record(true))
        assertFalse(guard.record(false)); assertFalse(guard.record(false)); assertTrue(guard.record(false))
        assertTrue(guard.stopReason.contains("3 consecutive"))
    }
}
