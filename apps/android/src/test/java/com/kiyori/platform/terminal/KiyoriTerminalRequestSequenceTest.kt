package com.kiyori.platform.terminal

import org.junit.Assert.*
import org.junit.Test

class KiyoriTerminalRequestSequenceTest {
    @Test fun `completed request identity cannot replay side effect`() {
        val sequence = KiyoriTerminalRequestSequence()
        assertTrue(sequence.accept("request-1"))
        assertFalse(sequence.accept("request-1"))
        assertTrue(sequence.accept("request-3"))
        assertFalse(sequence.accept("request-2"))
    }
    @Test fun `invalid formats and overflow cannot reset sequence`() {
        val sequence = KiyoriTerminalRequestSequence()
        for (invalid in listOf("request-0", "request-01", "request--1", "request-", "request-+1",
            "request-9223372036854775808", "other-1")) assertFalse(sequence.accept(invalid))
        assertTrue(sequence.accept("request-1"))
    }
}
