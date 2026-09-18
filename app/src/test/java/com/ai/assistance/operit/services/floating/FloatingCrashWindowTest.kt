package com.ai.assistance.operit.services.floating

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingCrashWindowTest {
    @Test fun crashProtectionSurvivesProcessesWithoutOverflowOrClockRollback() {
        assertEquals(4, FloatingCrashWindow.nextCount(3, 1000, 2000))
        assertEquals(4, FloatingCrashWindow.nextCount(Int.MAX_VALUE, 1000, 2000))
        assertEquals(1, FloatingCrashWindow.nextCount(3, 1000, 62000))
        assertEquals(1, FloatingCrashWindow.nextCount(3, 2000, 1000))
    }
}
