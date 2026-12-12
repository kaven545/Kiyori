package com.kiyori.runtime.tools.agent

import org.junit.Assert.*
import org.junit.Test

class PhoneAgentCompletionVerdictTest {
    @Test fun conflictingOrMalformedVerdictsCannotFinishOrDriveAnotherAction() {
        val invalid = listOf(
            """{"verified":false,"verified":true,"evidence":"duplicate"}""",
            """{"verified":true,"verifi\u0065d":false,"evidence":"escaped"}""",
            """{"verified":true,"evidence":"denied","evidence":"visible"}""",
            """{"verified":true,"evidence":null}""",
            """{"verified":false,"evidence":" "}""",
            """{"verified":true,"evidence":"visible"} {}""",
            """{"verified":TRUE,"evidence":"yes"}""",
            """{"verified":true,"evidence":"${"x".repeat(16_384)}"}""",
        )
        invalid.forEach { raw ->
            val verdict = PhoneAgentCompletionVerdict.parse(raw)
            assertFalse(verdict.verified)
            assertEquals(PhoneAgentCompletionVerdict.Decision.STOP, verdict.decide(true))
        }
    }

    @Test fun staleWindowCanNeitherFinishNorReceiveCorrectiveActions() {
        val yes = PhoneAgentCompletionVerdict.parse("""{"verified":true,"evidence":"visible"}""")
        val no = PhoneAgentCompletionVerdict.parse("""{"verified":false,"evidence":"missing"}""")
        assertEquals(PhoneAgentCompletionVerdict.Decision.ACCEPT, yes.decide(true))
        assertEquals(PhoneAgentCompletionVerdict.Decision.RECHECK, no.decide(true))
        assertEquals(PhoneAgentCompletionVerdict.Decision.STOP, yes.decide(false))
        assertEquals(PhoneAgentCompletionVerdict.Decision.STOP, no.decide(false))
    }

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
    @Test fun `pure markdown json code fence is accepted while prose around fence is rejected`() {
        val fenced = PhoneAgentCompletionVerdict.parse("```json\n{\"verified\":true,\"evidence\":\"Video player shows 00:05 playback\"}\n```")
        assertTrue(fenced.verified)
        assertEquals("Video player shows 00:05 playback", fenced.evidence)

        val proseWrapped = PhoneAgentCompletionVerdict.parse("Here is the result:\n```json\n{\"verified\":true,\"evidence\":\"Video playing\"}\n```")
        assertFalse(proseWrapped.verified)
    }
}
