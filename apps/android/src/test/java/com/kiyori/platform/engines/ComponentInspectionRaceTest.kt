package com.kiyori.platform.engines

import com.kiyori.capability.engines.RuntimeInstallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RT01-RT03: Generation-monotone `reduceProbe` and `SelfCheckTripCoordinator` round-trip verification.
 */
class ComponentInspectionRaceTest {

    @Test
    fun `reduceProbe drops stale generation events and cross-installation events`() {
        val ready = CompanionRuntimeProbeResult(
            packageName = "com.kiyori.codexruntime",
            state = RuntimeInstallState.READY,
            cliVersion = "0.178.0",
            installedAt = 100L,
        )
        val key = ready.installationKey
        val initial = ComponentInspection(
            result = ready,
            checking = false,
            checkedAtElapsedMs = 5_000L,
            installationKey = key,
            generation = 5L,
            source = ProbeSource.MANUAL,
        )

        // Stale generation (4 < 5) must be ignored
        val stale = CompanionRuntimeProbeResult(
            packageName = "com.kiyori.codexruntime",
            state = RuntimeInstallState.FAULTED,
            installedAt = 100L,
        )
        val afterStale = reduceProbe(
            initial,
            ProbeEvent.Finished(key, generation = 4L, result = stale, finishedElapsedMs = 6_000L, source = ProbeSource.DETAIL_AUTO),
        )
        assertEquals(RuntimeInstallState.READY, afterStale.result.state)
        assertEquals(5L, afterStale.generation)

        // Different installationKey must be ignored
        val otherInstall = stale.copy(installedAt = 200L)
        val afterOtherInstall = reduceProbe(
            initial,
            ProbeEvent.Finished(otherInstall.installationKey, generation = 9L, result = otherInstall, finishedElapsedMs = 7_000L, source = ProbeSource.MANUAL),
        )
        assertEquals(RuntimeInstallState.READY, afterOtherInstall.result.state)
    }

    @Test
    fun `SelfCheckTripCoordinator fires exactly once only after launch AND host pause on same installKey`() {
        val coord = SelfCheckTripCoordinator()
        val id = coord.beginLaunch("pkg:1")
        // Not yet launched -> null
        assertNull(coord.takeProbeOnReturn("pkg:1"))

        coord.markLaunched(id, success = true)
        // Launched, but host hasn't paused yet -> null
        assertNull(coord.takeProbeOnReturn("pkg:1"))

        coord.markHostLeft()
        // Different install key cancels trip
        val id2 = coord.beginLaunch("pkg:1")
        coord.markLaunched(id2, success = true)
        coord.markHostLeft()
        assertNotNull(coord.takeProbeOnReturn("pkg:1"))
        // One-shot: second call returns null
        assertNull(coord.takeProbeOnReturn("pkg:1"))

        // Launch failure clears immediately
        val id3 = coord.beginLaunch("pkg:1")
        coord.markLaunched(id3, success = false)
        coord.markHostLeft()
        assertNull(coord.takeProbeOnReturn("pkg:1"))
    }
}
