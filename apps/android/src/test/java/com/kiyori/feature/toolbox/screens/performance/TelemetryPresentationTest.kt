package com.kiyori.feature.toolbox.screens.performance

import org.junit.Assert.*
import org.junit.Test

class TelemetryPresentationTest {
    @Test fun percentageAndPerCoreHaveSeparateScales() {
        assertEquals(100.0, telemetryUpperBound("%", 100.0, 100.0, null), 0.0)
        assertTrue(telemetryUpperBound("% / 核", 100.0, 280.0, null) > 280.0)
        assertEquals(42.0, telemetryUpperBound("°C", 20.0, 25.0, 42.0), 0.0)
        assertTrue(formatMemorySize(15360.0).endsWith(" GiB"))
        assertEquals("—", formatMemorySize(null))
    }
    @Test fun localScaleKeepsSamplesAndPhysicalLimits() {
        assertEquals(0.0 to 15151.0, telemetryBounds("MiB", 12844.2, 12888.0, 15151.0, false, null, false))
        val (low, high) = telemetryBounds("MiB", 12844.2, 12888.0, 15151.0, false, null, true)
        assertTrue(low in 12800.0..12844.2 && high in 12888.0..12900.0)
        assertTrue(telemetryLabel(high, "MiB").endsWith("GiB"))
        val flat = telemetryBounds("%", 100.0, 100.0, 100.0, false, null, true)
        assertTrue(flat.first < flat.second)
        assertEquals(100.0, flat.second, 0.0)
    }

    @Test fun tinyNegativePowerIsNeitherZeroNorMissing() {
        assertEquals("—", telemetryLabel(null, "W"))
        assertEquals("—", telemetryLabel(Double.NaN, "W"))
        assertEquals("0 W", telemetryLabel(0.0, "W"))
        assertTrue(telemetryLabel(-0.002, "W").let { it.startsWith("−") && it.endsWith("mW") })
    }
}
