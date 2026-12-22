package com.kiyori.codexruntime

import org.junit.Assert.*
import org.junit.Test

class RuntimePolicyTest {
    @Test fun scopedTunnelRejectsAlternateHostsCredentialsAndTruncation() {
        val valid = "CONNECT api.openai.com:443 HTTP/1.1\r\nProxy-Authorization: Basic test\r\n\r\n"
        assertTrue(CodexNetwork.accepts(valid, "Basic test"))
        assertFalse(CodexNetwork.accepts(valid, "Basic other"))
        assertFalse(CodexNetwork.accepts(valid.replace("com:", "com.example:"), "Basic test"))
        assertFalse(CodexNetwork.accepts(valid.dropLast(1), "Basic test"))
    }

    @Test fun onlyTextAndIsolatedPartitionsAreAllowed() {
        RuntimePolicy.validateOpenRequest("session", "cgpt_01", "chatgpt_plan", "L1")
        for (partition in listOf("..", ".", "../escape", "/outside")) {
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePolicy.validateOpenRequest("session", partition, "chatgpt_plan", "L1")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimePolicy.validateOpenRequest("session", "cgpt_01", "chatgpt_plan", "L2")
        }
    }
}
