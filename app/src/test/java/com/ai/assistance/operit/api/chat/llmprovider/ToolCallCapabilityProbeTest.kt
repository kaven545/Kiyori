package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class ToolCallCapabilityProbeTest {
    @Test fun systemProbeCannotPassByReadingUserInputOrReasoningOnly() = runTest {
        Mockito.mockStatic(Log::class.java).use {
            assertEquals(ModelConnectionTestOutcome.PASSED, SystemInstructionCapabilityProbe.run { history ->
                assertFalse(history.last().content.contains("instruction_"))
                Regex("instruction_[a-f0-9]+").find(history.first().content)!!.value
            })
            assertEquals(ModelConnectionTestOutcome.UNVERIFIED, SystemInstructionCapabilityProbe.run { history ->
                val code = Regex("instruction_[a-f0-9]+").find(history.first().content)!!.value
                "<think>$code</think>ignored"
            })
            assertEquals(ModelConnectionTestOutcome.UNVERIFIED, SystemInstructionCapabilityProbe.run { "Hello" })
            assertThrows(CancellationException::class.java) {
                kotlinx.coroutines.runBlocking { SystemInstructionCapabilityProbe.run { throw CancellationException("stop") } }
            }
        }
    }

    @Test fun nativeProbeDoesNotAcceptTextualXmlWithoutProtocolIdentity() = runTest {
        Mockito.mockStatic(Log::class.java).use {
            var requests = 0
            val outcome = ToolCallCapabilityProbe.run(true, requireNativeCallIdentity = true) { _, _ ->
                requests++
                "<tool name=\"echo\"><param name=\"text\">ping</param></tool>"
            }
            assertEquals(ModelConnectionTestOutcome.UNVERIFIED, outcome)
            assertEquals(1, requests)
        }
    }

    @Test fun nativeAndXmlProbesRequireActualCallAndResultRoundTrip() = runTest {
        Mockito.mockStatic(Log::class.java).use {
            for (native in listOf(true, false)) {
                var requests = 0
                val outcome = ToolCallCapabilityProbe.run(native) { history, tools ->
                    assertEquals(native, tools != null)
                    requests++
                    if (requests == 1) {
                        assertFalse(history.any { it.content.contains("probe_") })
                        "<tool name=\"echo\" provider_call_id=\"call-real\"><param name=\"text\">ping</param></tool>"
                    } else {
                        assertEquals(if (native) PromptTurnKind.TOOL_RESULT else PromptTurnKind.USER, history.last().kind)
                        assertTrue(history.last().content.contains("call-real"))
                        val code = Regex("probe_[a-f0-9]+").find(history.last().content)!!.value
                        "<think>done</think>$code"
                    }
                }
                assertEquals(ModelConnectionTestOutcome.PASSED, outcome)
                assertEquals(2, requests)
            }
        }
    }

    @Test fun noCallWrongToolWrongArgumentsAndExtraCallsAreUnverifiedWithoutExecution() = runTest {
        Mockito.mockStatic(Log::class.java).use {
            val call = "<tool name=\"echo\"><param name=\"text\">ping</param></tool>"
            for (first in listOf("I can use tools", call.replace("echo", "delete_file"), call.replace("ping", "wrong"), call + call)) {
                var requests = 0
                assertEquals(ModelConnectionTestOutcome.UNVERIFIED, ToolCallCapabilityProbe.run(true) { _, _ -> requests++; first })
                assertEquals(1, requests)
            }
        }
    }

    @Test fun incorrectFinalAnswerIsUnverifiedAndCancellationPropagates() = runTest {
        Mockito.mockStatic(Log::class.java).use {
            var requests = 0
            val outcome = ToolCallCapabilityProbe.run(true) { _, _ ->
                if (++requests == 1) "<tool name=\"echo\"><param name=\"text\">ping</param></tool>" else "pong"
            }
            assertEquals(ModelConnectionTestOutcome.UNVERIFIED, outcome)
            try {
                ToolCallCapabilityProbe.run(true) { _, _ -> throw CancellationException("stop") }
                fail("Cancellation must propagate")
            } catch (expected: CancellationException) { assertEquals("stop", expected.message) }
        }
    }
}
