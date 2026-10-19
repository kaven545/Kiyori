package com.kiyori.platform.accounts.doubao

import org.junit.Assert.*
import org.junit.Test

class DoubaoCookiePolicyTest {
    @Test fun preservesOpaqueCookieValuesAndRemovesPerformanceTracking() {
        assertEquals("sessionid=fixture==; ttwid=opaque%2Bvalue", parseDoubaoCookie("Cookie: sessionid=fixture==; hook_slardar_session_id=tracking; ttwid=opaque%2Bvalue"))
    }
    @Test fun rejectsHeaderInjectionDuplicateSessionsGuestAndOversizeInput() {
        for (raw in listOf("sessionid=abc\r\nX-Test: injected", "sessionid=a; sessionid=b", "ttwid=visitor", "sessionid=" + "a".repeat(32768))) {
            assertTrue(runCatching { parseDoubaoCookie(raw) }.isFailure)
        }
    }
}
