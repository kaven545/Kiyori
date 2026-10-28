package com.kiyori.feature.toolbox

import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.migrateToolboxImageGroup
import org.junit.Assert.*
import org.junit.Test

class ToolboxImageMigrationTest {
    private val id = "toolbox.anima_local_generation"
    @Test fun freshOrUnrelatedPreferencesRequireNoWrite() {
        val original = ToolboxDisplayPreferences(categoryOrders = mapOf("AI" to listOf("other")))
        assertSame(original, migrateToolboxImageGroup(original))
        val fresh = ToolboxDisplayPreferences()
        assertSame(fresh, migrateToolboxImageGroup(fresh))
    }
    @Test fun oldFullSystemOrderInsertsImagesAfterTextAndRetainsCustomGroups() {
        val layout = ToolboxLayout(groups = listOf(ToolboxGroup("custom:daily", "日常")), order = listOf("CONTENT", "TEXT", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION", "custom:daily"))
        assertEquals(listOf("CONTENT", "TEXT", "IMAGE", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION", "custom:daily"), layout.orderedGroups().map { it.id })
        val partial = layout.copy(order = listOf("custom:daily"))
        assertEquals(listOf("custom:daily", "CONTENT", "TEXT", "IMAGE", "AI", "DEVELOPMENT", "DEVICE", "EXTENSION"), partial.orderedGroups().map { it.id })
    }
    @Test fun migrationKeepsStableReferencesAndCustomAssignments() {
        val value = ToolboxDisplayPreferences(favorites = listOf(id), colors = mapOf(id to "GREEN"), aiDrawerShortcuts = listOf(id),
            layout = ToolboxLayout(assignments = mapOf(id to "AI")), categoryOrders = mapOf("AI" to listOf("other", id)))
        val migrated = migrateToolboxImageGroup(value)
        assertEquals("IMAGE", migrated.layout.assignments[id]); assertEquals(listOf("other"), migrated.categoryOrders["AI"])
        assertEquals(value.favorites, migrated.favorites); assertEquals(value.colors, migrated.colors); assertEquals(value.aiDrawerShortcuts, migrated.aiDrawerShortcuts)
        assertEquals(migrated, migrateToolboxImageGroup(migrated))
        val custom = value.copy(layout = ToolboxLayout(assignments = mapOf(id to "custom:mine")))
        assertEquals(custom, migrateToolboxImageGroup(custom))
    }
}
