package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.ToolPackage
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageCategoryFilterPolicyTest {
    @Test fun engineOwnershipAndFilteredReorderPreserveHiddenSlots() {
        val codexBridge = com.kiyori.integration.ai.engines.CodexConnectionPlugin.id
        val agyBridge = com.kiyori.integration.ai.engines.AntigravityConnectionPlugin.id
        assertTrue(PluginEngineFilter.ALL.includes(codexBridge))
        assertTrue(PluginEngineFilter.KIYORI.includes(codexBridge))
        assertTrue(!PluginEngineFilter.CODEX.includes(codexBridge))
        assertTrue(PluginEngineFilter.ALL.includes(agyBridge))
        assertTrue(PluginEngineFilter.KIYORI.includes(agyBridge))
        assertTrue(!PluginEngineFilter.ANTIGRAVITY.includes(agyBridge))
        assertTrue(PluginEngineFilter.CODEX.includes("codex_plugin:local:sample"))
        assertTrue(PluginEngineFilter.ANTIGRAVITY.includes("antigravity_plugin:official:sample"))
        assertTrue(PluginEngineFilter.DSH.includes("dsh_plugin:host:sample"))
        assertTrue(PluginEngineFilter.KIYORI.includes("user.codex"))
        assertTrue(!PluginEngineFilter.DSH.includes("dsh_search"))
        val order = listOf("a", codexBridge, "b", "hidden")
        assertEquals(listOf("b", codexBridge, "a", "hidden", "new"),
            mergePluginOrder(order, order.toSet() + "new", listOf("b", "a")))
    }

    private fun plugin(name: String, category: String = "") = PackageManager.ToolPkgContainerDetails(
        packageName = name, displayName = name, description = "", version = "1", author = emptyList(),
        resourceCount = 0, wasmModuleCount = 0, workflowTemplateCount = 0, workspaceTemplateCount = 0,
        uiModuleCount = 0, wasmModules = emptyList(), toolboxUiModules = emptyList(), subpackages = emptyList(),
        workflowTemplates = emptyList(), workspaceTemplates = emptyList(), category = category,
    )

    @Test fun pluginCategoriesUseWholeCatalogueAndPreserveSearchOrderAndIdentity() {
        val first = plugin("first", " Content ")
        val second = plugin("second", "content")
        val plugins = linkedMapOf("first" to first, "legacy" to plugin("legacy"), "second" to second)
        val categories = buildPluginCategories(plugins)
        assertEquals(3, categories.sumOf { it.packageCount })
        assertEquals(2, categories.first { it.key == packageCategoryKey("content") }.packageCount)
        assertEquals(1, categories.first { it.label == "Other" }.packageCount)
        val result = filterPluginsByCategory(plugins, packageCategoryKey("content"))
        assertEquals(listOf("first", "second"), result.keys.toList())
        assertSame(first, result["first"])
        assertSame(plugins, filterPluginsByCategory(plugins, null))
        assertTrue(filterPluginsByCategory(mapOf("legacy" to plugin("legacy")), packageCategoryKey("content")).isEmpty())
        assertTrue(buildPluginCategories(emptyMap()).isEmpty())
        assertTrue(pluginMatchesSearch("first", first, "content"))
    }

    private fun script(name: String, category: String) = ToolPackage(
        name = name, category = category, description = LocalizedText.of(""), tools = emptyList(),
    )

    @Test
    fun categoriesNormalizeCaseWhitespaceAndMissingLabels() {
        val categories = buildScriptPackageCategories(linkedMapOf(
            "draw1" to script("draw1", "draw"),
            "draw2" to script("draw2", " Draw "),
            "other" to script("other", "  "),
            "academic" to script("academic", "Academic"),
        ))
        assertEquals(listOf("Draw", "Academic", "Other"), categories.map { it.label })
        assertEquals(listOf(2, 1, 1), categories.map { it.packageCount })
        assertEquals(3, categories.map { it.key }.distinct().size)
    }

    @Test
    fun categoryIntersectsSearchResultsWithoutReplacingPackageIdentity() {
        val draw = script("draw", "DRAW")
        val searchResults = linkedMapOf("draw" to draw, "network" to script("network", "Network"))
        val filtered = filterScriptPackagesByCategory(searchResults, packageCategoryKey("Draw"))
        assertEquals(setOf("draw"), filtered.keys)
        assertSame(draw, filtered["draw"])
        assertSame(searchResults, filterScriptPackagesByCategory(searchResults, null))
    }

    @Test
    fun emptySearchOrMissingCategoryDoesNotLeakOtherScripts() {
        assertTrue(filterScriptPackagesByCategory(emptyMap(), packageCategoryKey("Draw")).isEmpty())
        assertTrue(filterScriptPackagesByCategory(mapOf("draw" to script("draw", "Draw")), "missing").isEmpty())
        assertTrue(buildScriptPackageCategories(emptyMap()).isEmpty())
    }
}
