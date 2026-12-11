package com.kiyori.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyOptimizationTest {
    @Test
    fun defaultAndExplicitOffPreserveOrdinaryArtifact() {
        for (setting in listOf(null, "false")) {
            val mode = NightlyOptimization.resolve(setting)
            assertFalse(mode.minifyEnabled)
            assertEquals("app-nightly.apk", mode.apkName)
        }
    }

    @Test
    fun onlyExplicitOptInEnablesTheDistinctR8Artifact() {
        val mode = NightlyOptimization.resolve("true")
        assertTrue(mode.minifyEnabled)
        assertEquals("app-nightly-r8.apk", mode.apkName)
        assertFalse(NightlyOptimization.resolve(null).minifyEnabled)
    }

    @Test
    fun malformedSettingCannotMasqueradeAsAR8Build() {
        for (setting in listOf("", "TRUE", "false ", "1", "yes")) {
            val failure = assertThrows(IllegalArgumentException::class.java) {
                NightlyOptimization.resolve(setting)
            }
            assertTrue(failure.message.orEmpty().contains("kiyori.nightly.r8"))
        }
    }
}
