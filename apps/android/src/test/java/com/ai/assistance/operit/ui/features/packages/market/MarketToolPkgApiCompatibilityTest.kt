package com.ai.assistance.operit.ui.features.packages.market

import com.kiyori.runtime.extensions.toolpkg.ToolPkgApiCompatibility
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MarketToolPkgApiCompatibilityTest {
    private val supportedApis =
        ToolPkgApiCompatibility.supportedApiVersions().map { it.toString() }

    @Test
    fun `supported API versions match the loader support set`() {
        supportedApis.forEach { apiVersion ->
            assertNull(resolveToolPkgApiCompatibility("package", apiVersion, supportedApis))
        }
    }

    @Test
    fun `unsupported versions report the declared API and host support`() {
        listOf("3.0.0", "2.0.2", "1.0.2").forEach { apiVersion ->
            assertEquals(
                MarketToolPkgApiCompatibility(apiVersion, supportedApis.joinToString(", ")),
                resolveToolPkgApiCompatibility("package", apiVersion, supportedApis)
            )
        }
    }

    @Test
    fun `malformed API metadata is rejected without breaking market rendering`() {
        listOf("2", "v1.0.0", "1.0.0-preview", "999999999999.0.0").forEach { apiVersion ->
            assertNotNull(resolveToolPkgApiCompatibility("package", apiVersion, supportedApis))
        }
    }

    @Test
    fun `legacy metadata and parsed version normalization match the loader`() {
        listOf(null, "", "  ", " 1.0.0 ", "01.00.0", "2.0.0", "2.0.1").forEach { apiVersion ->
            assertNull(resolveToolPkgApiCompatibility("package", apiVersion, supportedApis))
        }
    }

    @Test
    fun `scripts reject unsupported contracts and accept supported v1 and v2 versions`() {
        assertNotNull(resolveToolPkgApiCompatibility("script", "3.0.0", supportedApis))
        assertNotNull(resolveToolPkgApiCompatibility("script", "1.0.2", supportedApis))
        assertNotNull(resolveToolPkgApiCompatibility("script", "invalid", supportedApis))
        assertNull(resolveToolPkgApiCompatibility("script", null, supportedApis))
        assertNull(resolveToolPkgApiCompatibility("script", "1.0.1", supportedApis))
        assertNull(resolveToolPkgApiCompatibility("script", "2.0.0", supportedApis))
        assertNull(resolveToolPkgApiCompatibility("script", "2.0.1", supportedApis))
    }

    @Test
    fun `repository entries do not acquire a script API requirement`() {
        listOf("skill", "mcp").forEach { type ->
            assertNull(resolveToolPkgApiCompatibility(type, "3.0.0", supportedApis))
        }
    }

    @Test
    fun `client version ranges do not block a supported package`() {
        val entry = MarketV2Entry(
            type = "package",
            latestVersion = MarketV2Version(
                apiVersion = "1.0.0",
                minAppVer = "99.0.0",
                maxAppVer = "0.0.1"
            )
        )
        assertNull(entry.resolveToolPkgApiCompatibility())
    }

    @Test
    fun `permissive client version ranges do not allow an unsupported API`() {
        val entry = MarketV2Entry(
            type = "package",
            latestVersion = MarketV2Version(
                apiVersion = "3.0.0",
                minAppVer = "0.0.1",
                maxAppVer = "99.0.0"
            )
        )
        assertNotNull(entry.resolveToolPkgApiCompatibility())
    }

    @Test
    fun `dual generation market compatibility supports both Operit 1x and 2x entries`() {
        val v1Entry = MarketV2Entry(
            type = "package",
            latestVersion = MarketV2Version(
                apiVersion = "1.0.0",
                minAppVer = "1.12.0+9",
                maxAppVer = "1.99.99"
            )
        )
        val v2Entry = MarketV2Entry(
            type = "package",
            latestVersion = MarketV2Version(
                apiVersion = "2.0.1",
                minAppVer = "2.0.0",
                maxAppVer = "2.99.99"
            )
        )
        val v3FutureEntry = MarketV2Entry(
            type = "package",
            latestVersion = MarketV2Version(
                apiVersion = "3.0.0",
                minAppVer = "3.0.0",
                maxAppVer = "3.99.99"
            )
        )
        org.junit.Assert.assertTrue(v1Entry.isCompatibleWithCurrentHost())
        org.junit.Assert.assertTrue(v2Entry.isCompatibleWithCurrentHost())
        org.junit.Assert.assertFalse(v3FutureEntry.isCompatibleWithCurrentHost())
    }
}
