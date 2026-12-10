package com.kiyori.feature.extensions.market

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.ui.features.packages.market.isAnyAppVersionSupported
import com.ai.assistance.operit.ui.features.packages.market.isAppVersionSupported
import com.ai.assistance.operit.ui.features.packages.market.resolveToolPkgApiCompatibility
import com.ai.assistance.operit.ui.features.packages.market.supportedMarketHostCompatVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactMarketCompatibilityTest {
    @Test
    fun operitMarketCompatibility_matchesAdoptedOneTwelveTwoPlusTwoRuntimeContract() {
        assertEquals("1.12.2+2", BuildConfig.OPERIT_MARKET_COMPAT_VERSION)
        assertTrue(
            isAppVersionSupported(
                appVersion = BuildConfig.OPERIT_MARKET_COMPAT_VERSION,
                minSupportedAppVersion = "1.12.2",
                maxSupportedAppVersion = "2.0.0"
            )
        )
        assertTrue(
            isAppVersionSupported(
                appVersion = BuildConfig.OPERIT_MARKET_COMPAT_VERSION,
                minSupportedAppVersion = "1.12.2+2",
                maxSupportedAppVersion = null
            )
        )
        assertFalse(
            isAppVersionSupported(
                appVersion = BuildConfig.OPERIT_MARKET_COMPAT_VERSION,
                minSupportedAppVersion = "1.12.2+3",
                maxSupportedAppVersion = null
            )
        )
    }

    @Test
    fun kiyoriProductVersion_isNotUsedAsOperitMarketCompatibility() {
        assertFalse(
            isAppVersionSupported(
                appVersion = BuildConfig.VERSION_NAME,
                minSupportedAppVersion = "1.10.0",
                maxSupportedAppVersion = "1.99.99"
            )
        )
        assertTrue(
            isAppVersionSupported(
                appVersion = BuildConfig.OPERIT_MARKET_COMPAT_VERSION,
                minSupportedAppVersion = "1.10.0",
                maxSupportedAppVersion = "1.99.99"
            )
        )
    }

    @Test
    fun operitMarketCompatibility_stillRejectsUnsupportedRanges() {
        assertFalse(
            isAppVersionSupported(
                appVersion = BuildConfig.OPERIT_MARKET_COMPAT_VERSION,
                minSupportedAppVersion = "2.0.0",
                maxSupportedAppVersion = "2.99.99"
            )
        )
    }

    @Test
    fun dualGenerationMarketCompatibility_supportsOperit1xAnd2xWhileRejectingFuture3x() {
        val hostVersions = supportedMarketHostCompatVersions()
        assertTrue(isAnyAppVersionSupported(hostVersions, "1.12.0+9", "1.99.99"))
        assertTrue(isAnyAppVersionSupported(hostVersions, "2.0.0", "2.99.99"))
        assertFalse(isAnyAppVersionSupported(hostVersions, "3.0.0", "3.99.99"))
        assertFalse(isAnyAppVersionSupported(hostVersions, "1.0.0", "1.0.2"))
    }

    @Test
    fun scriptAndPackageEntries_gateApiVersionCompatibilityWhileRepoEntriesSkipIt() {
        val supported = listOf("1.0.0", "1.0.1", "1.1.0", "1.2.0", "2.0.0", "2.0.1")
        assertNull(resolveToolPkgApiCompatibility("script", null, supported))
        assertNull(resolveToolPkgApiCompatibility("script", "1.0.0", supported))
        assertNull(resolveToolPkgApiCompatibility("script", "1.2.0", supported))
        assertNull(resolveToolPkgApiCompatibility("script", "2.0.0", supported))
        assertNull(resolveToolPkgApiCompatibility("script", "2.0.1", supported))
        assertNotNull(resolveToolPkgApiCompatibility("script", "3.0.0", supported))
        assertNotNull(resolveToolPkgApiCompatibility("script", "invalid", supported))
        assertNull(resolveToolPkgApiCompatibility("package", "2.0.1", supported))
        assertNotNull(resolveToolPkgApiCompatibility("package", "3.0.0", supported))
        assertNull(resolveToolPkgApiCompatibility("skill", "3.0.0", supported))
        assertNull(resolveToolPkgApiCompatibility("mcp", "3.0.0", supported))
    }
}
