package com.kiyori.runtime.api.chat.llmprovider

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ChatTransportFailureKindTest {
    private fun failure(state: LlmRequestTraceState): OpenAIChatTransportFailure {
        val cause = IOException("unexpected end of stream")
        return OpenAIChatTransportFailure("last-tool-hop", state.snapshot(cause), cause)
    }

    @Test fun `response header EOF after sent body retains unknown submission and hop identity`() {
        val state = LlmRequestTraceState().apply {
            markConnecting("HTTP", "IPv4")
            markConnectionAcquired("http/1.1", "HTTP", "IPv4")
            markRequestBody()
            markRequestBodyCompleted(73997)
            markResponseHeadersStarted()
        }
        val failure = failure(state)
        assertEquals(ChatTransportFailureKind.SUBMISSION_UNKNOWN, failure.userFailureKind)
        assertEquals("last-tool-hop", failure.messageFailureExecutionId)
        assertEquals("LLM_TRANSPORT_RESPONSE_HEADERS_NOT_RECEIVED", failure.messageFailureDiagnosticCode)
        assertTrue(failure.cause is IOException)
        assertEquals("unexpected end of stream", failure.message)
    }

    @Test fun `partial body submission is unknown even without completed byte count`() {
        val state = LlmRequestTraceState().apply { markRequestBody() }
        assertEquals(ChatTransportFailureKind.SUBMISSION_UNKNOWN, failure(state).userFailureKind)
    }

    @Test fun `handshake and interrupted responses have distinct user explanations`() {
        val state = LlmRequestTraceState().apply { markTlsHandshake() }
        assertEquals(ChatTransportFailureKind.CONNECTION_FAILED, failure(state).userFailureKind)
        state.markResponseHeadersCompleted(200, null)
        assertEquals(ChatTransportFailureKind.RESPONSE_INTERRUPTED, failure(state).userFailureKind)
        state.markResponseBodyStarted()
        assertEquals(ChatTransportFailureKind.RESPONSE_INTERRUPTED, failure(state).userFailureKind)
    }
}
