package com.ai.assistance.operit.core.performance

import org.junit.Assert.*
import org.junit.Test

class RuntimePerformanceSampleTest {
    @Test fun cpuUsesOneLogicalCoreAndNetworkUsesUidCounterDeltas() {
        val rate = runtimeRates(RuntimeCounters(1_000, 500, 100, 200), RuntimeCounters(2_000, 2_000, 1124, 2248))
        assertEquals(150.0, rate.cpuPercent!!, 0.0)
        assertEquals(1024.0, rate.receivedPerSecond!!, 0.0)
        assertEquals(2048.0, rate.sentPerSecond!!, 0.0)
    }

    @Test fun firstResumedAndResetSamplesNeverPretendToBeZeroUsage() {
        val now = RuntimeCounters(10_000, 200, 300, -1)
        assertNull(runtimeRates(null, now).cpuPercent)
        assertNull(runtimeRates(RuntimeCounters(1, 100, 200, 100), now).cpuPercent)
        val reset = runtimeRates(RuntimeCounters(9_000, 500, 400, 100), now)
        assertNull(reset.cpuPercent)
        assertNull(reset.receivedPerSecond)
        assertNull(reset.sentPerSecond)
    }
}
