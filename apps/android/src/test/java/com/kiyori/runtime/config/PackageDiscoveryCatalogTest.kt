package com.kiyori.runtime.config

import org.junit.Assert.assertEquals
import org.junit.Test

class PackageDiscoveryCatalogTest {
    @Test
    fun duplicateNamesAreDeduplicatedWithUsePackagePrecedence() {
        val packages = listOf("shared" to "package desc", "pkg_only" to "package desc")
        val skills = listOf("shared" to "skill desc", "skill_only" to "skill desc")
        val mcp = listOf(
            "shared" to "mcp desc",
            "skill_only" to "mcp desc",
            "mcp_only" to "mcp desc",
        )
        assertEquals(
            listOf(
                "mcp_only" to "mcp desc",
                "pkg_only" to "package desc",
                "shared" to "package desc",
                "skill_only" to "skill desc",
            ),
            PackageDiscoveryCatalog.mergeEntries(packages, skills, mcp),
        )
    }
}
