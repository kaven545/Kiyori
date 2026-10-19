package com.kiyori.feature.toolbox

import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.data.preferences.*
import org.junit.Assert.*
import org.junit.Test

class ToolboxAutomationMigrationTest {
    @Test fun mergesOldConfigurationIntoTaskAndKeepsExplicitAndUnavailablePreferences() {
        val old = "toolbox.auto_glm_one_click"
        val task = "toolbox.auto_glm_tool"
        val before = ToolboxDisplayPreferences(favorites = listOf(old, "disabled", task),
            aiDrawerShortcuts = listOf(old, task, "disabled"),
            categoryOrders = mapOf("AI" to listOf(old, "disabled", task)),
            colors = mapOf(old to "old", task to "explicit", "disabled" to "hidden"),
            layout = ToolboxLayout(assignments = mapOf(old to "custom:daily", "disabled" to "AI")))
        val after = mergeToolboxEntryPreferences(before)
        assertEquals(listOf(task, "disabled"), after.favorites)
        assertEquals(listOf(task, "disabled"), after.aiDrawerShortcuts)
        assertEquals(listOf(task, "disabled"), after.categoryOrders["AI"])
        assertEquals(mapOf(task to "explicit", "disabled" to "hidden"), after.colors)
        assertEquals("custom:daily", after.layout.assignments[task])
        assertEquals("AI", after.layout.assignments["disabled"])
        assertEquals(after, mergeToolboxEntryPreferences(after))
    }
}
