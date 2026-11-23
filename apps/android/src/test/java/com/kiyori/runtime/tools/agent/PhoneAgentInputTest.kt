package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentInputTest {
    @Test fun `omitted and decimal transported integers have the same host semantics`() {
        assertEquals(20, parsePhoneAgentMaxSteps(null))
        assertEquals(25, parsePhoneAgentMaxSteps(" 25 "))
        assertEquals(Int.MAX_VALUE, parsePhoneAgentMaxSteps(Int.MAX_VALUE.toString()))
    }

    @Test fun `explicit malformed step limits never silently become the default`() {
        for (value in listOf("", "0", "-1", "1.5", "20oops", "2e1", "true", "2147483648")) {
            try { parsePhoneAgentMaxSteps(value); fail("Invalid limit accepted: $value") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
