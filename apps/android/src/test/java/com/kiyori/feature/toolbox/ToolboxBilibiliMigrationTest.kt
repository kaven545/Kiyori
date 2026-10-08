package com.kiyori.feature.toolbox

import com.ai.assistance.operit.data.preferences.*
import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.kiyori.data.preferences.*
import com.kiyori.data.preferences.BILIBILI_TOOL_ID
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.mergeBilibiliToolPreferences
import org.junit.Assert.*
import org.junit.Test

class ToolboxBilibiliMigrationTest {
    private val oldVideo = "toolbox.bilibili_library"
    private val oldBangumi = "toolbox.bilibili_bangumi"
    @Test fun mergesFavoritesOrderingAssignmentAndColorWithoutTouchingUnrelatedTools() {
        val original = ToolboxDisplayPreferences(favorites = listOf("a", oldBangumi, oldVideo, "b"),
            categoryOrders = mapOf("CONTENT" to listOf("a", oldVideo, "b", oldBangumi)),
            colors = mapOf(oldVideo to "blue", oldBangumi to "red", "other" to "green"),
            layout = ToolboxLayout(assignments = mapOf(oldVideo to "CONTENT", oldBangumi to "AI", "other" to "DEVICE")))
        val result = mergeBilibiliToolPreferences(original)
        assertEquals(listOf("a", BILIBILI_TOOL_ID, "b"), result.favorites)
        assertEquals(listOf("a", BILIBILI_TOOL_ID, "b"), result.categoryOrders["CONTENT"])
        assertEquals(mapOf(BILIBILI_TOOL_ID to "blue", "other" to "green"), result.colors)
        assertEquals(mapOf(BILIBILI_TOOL_ID to "CONTENT", "other" to "DEVICE"), result.layout.assignments)
        assertEquals(result, mergeBilibiliToolPreferences(result))
    }
    @Test fun explicitNewPreferencesWinAndBangumiOnlyIsNotLost() {
        val explicit = ToolboxDisplayPreferences(colors = mapOf(BILIBILI_TOOL_ID to "new", oldVideo to "old"))
        assertEquals(mapOf(BILIBILI_TOOL_ID to "new"), mergeBilibiliToolPreferences(explicit).colors)
        val bangumi = ToolboxDisplayPreferences(favorites = listOf(oldBangumi), layout = ToolboxLayout(assignments = mapOf(oldBangumi to "AI")))
        assertEquals(listOf(BILIBILI_TOOL_ID), mergeBilibiliToolPreferences(bangumi).favorites)
        assertEquals("AI", mergeBilibiliToolPreferences(bangumi).layout.assignments[BILIBILI_TOOL_ID])
    }
}
