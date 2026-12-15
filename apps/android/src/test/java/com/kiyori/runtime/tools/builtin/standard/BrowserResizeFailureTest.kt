package com.kiyori.runtime.tools.builtin.standard

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class BrowserResizeFailureTest {
    @Test
    fun resizeStateFailureIsRecoveredFromMainThreadWrapper() {
        val stateFailure = IllegalStateException("Browser session or document changed during resize")

        assertSame(stateFailure, illegalStateInCauseChain(RuntimeException(stateFailure)))
        assertSame(stateFailure, illegalStateInCauseChain(RuntimeException(RuntimeException(stateFailure))))
        assertNull(illegalStateInCauseChain(RuntimeException("Main-thread operation timeout")))
    }
}
