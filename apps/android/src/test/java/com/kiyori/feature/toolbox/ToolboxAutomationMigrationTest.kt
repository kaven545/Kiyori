package com.kiyori.feature.toolbox

import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.data.preferences.*
import org.junit.Assert.*
import org.junit.Test

class ToolboxAutomationMigrationTest {
    @Test fun stripsBothRetiredAutomationEntriesWhilePreservingOtherPreferences() {
        val oldConfig = "toolbox.auto_glm_one_click"
        val oldTask = "toolbox.auto_glm_tool"
        val before = ToolboxDisplayPreferences(
            favorites = listOf(oldConfig, "disabled", oldTask, "toolbox.ui_debugger"),
            aiDrawerShortcuts = listOf(oldConfig, oldTask, "disabled"),
            categoryOrders = mapOf("AI" to listOf(oldConfig, "disabled", oldTask, "toolbox.ui_debugger")),
            colors = mapOf(oldConfig to "old", oldTask to "explicit", "disabled" to "hidden"),
            layout = ToolboxLayout(assignments = mapOf(oldConfig to "custom:daily", oldTask to "AI", "disabled" to "AI")),
        )
        val after = mergeToolboxEntryPreferences(before)
        assertEquals(listOf("disabled", "toolbox.ui_debugger"), after.favorites)
        assertEquals(listOf("disabled"), after.aiDrawerShortcuts)
        assertEquals(listOf("disabled", "toolbox.ui_debugger"), after.categoryOrders["AI"])
        assertEquals(mapOf("disabled" to "hidden"), after.colors)
        assertNull(after.layout.assignments[oldTask])
        assertNull(after.layout.assignments[oldConfig])
        assertEquals("AI", after.layout.assignments["disabled"])
        assertEquals(after, mergeToolboxEntryPreferences(after))
    }
}
