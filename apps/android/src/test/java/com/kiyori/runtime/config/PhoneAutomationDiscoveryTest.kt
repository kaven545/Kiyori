package com.kiyori.runtime.config

import org.junit.Assert.*
import org.junit.Test

class PhoneAutomationDiscoveryTest {
    @Test fun `unified package removes duplicate discovery without dropping unrelated capabilities`() {
        assertEquals(listOf("automatic_ui_base","music"), phoneAutomationDiscoveryPackages(listOf("automatic_ui_base","automatic_ui_subagent","music")))
    }
    @Test fun `legacy only installation and permission whitelist retain their real callable entry`() {
        assertEquals(listOf("automatic_ui_subagent"), phoneAutomationDiscoveryPackages(listOf("automatic_ui_subagent")))
        assertEquals(listOf("automatic_ui_subagent"), phoneAutomationDiscoveryPackages(listOf("automatic_ui_base","automatic_ui_subagent"), setOf("automatic_ui_subagent")))
        assertEquals(emptyList<String>(), phoneAutomationDiscoveryPackages(listOf("automatic_ui_base"), emptySet()))
    }
}
