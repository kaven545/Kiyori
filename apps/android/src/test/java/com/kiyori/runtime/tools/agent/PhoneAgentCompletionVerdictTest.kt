package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentCompletionVerdictTest {
    @Test fun `finish prose malformed JSON string booleans and missing evidence do not prove success`() {
        listOf("Task completed", "finish(message=\"Done\")", "{}", "{\"verified\":true}",
            "{\"verified\":\"true\",\"evidence\":\"Saved\"}",
            "{\"verified\":false,\"evidence\":\"Still loading\"}",
            "{\"verified\":true,\"evidence\":123}",
            "{\"verified\":true,\"evidence\":\"Saved\"} trailing prose",
            "{'verified':true,'evidence':'Saved'}").forEach {
            assertFalse(it, PhoneAgentCompletionVerdict.parse(it).verified)
        }
    }
    @Test fun `a structured affirmative verdict requires specific evidence`() {
        val result = PhoneAgentCompletionVerdict.parse("""{"verified":true,"evidence":"Saved note title is visible in the list"}""")
        assertTrue(result.verified)
        assertEquals("Saved note title is visible in the list", result.evidence)
    }
}
