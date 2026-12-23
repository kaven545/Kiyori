package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.CodexPermissionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers S12, T01, T02, T03:
 * - Advice (`advice = true`) entries such as `apk_reverse:usage_advice` are classified as
 *   documentation-only and excluded from executable extension discovery while normal tools in the
 *   same package remain visible.
 * - Explicit `characterAllowedTools` intersects strictly with session policy and forbidden tools.
 */
class ExtensionAdviceContractTest {

    @Test
    fun `S12 T01 advice tools are excluded from visible executable catalog while sibling tools stay visible`() {
        assertTrue(EngineToolCatalog.isDocumentationOnlyAdvice(true))
        assertFalse(EngineToolCatalog.isDocumentationOnlyAdvice(false))

        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = listOf(
                "apk_reverse:usage_advice",
                "apk_reverse:decompile_apk",
                "apk_reverse:inspect_manifest",
                "tavily_search:search",
            ),
            permissionPreset = CodexPermissionPreset.ASK,
            forbiddenTools = emptySet(),
            enabledGroups = setOf(EngineToolCatalog.GROUP_EXTENSIONS),
            adviceToolNames = setOf("apk_reverse:usage_advice"),
        )
        assertFalse("Documentation-only advice tool MUST NOT appear in executable catalog", "apk_reverse:usage_advice" in visible)
        assertTrue("apk_reverse:decompile_apk" in visible)
        assertTrue("apk_reverse:inspect_manifest" in visible)
        assertTrue("tavily_search:search" in visible)
    }

    @Test
    fun `T03 characterAllowedTools strictly intersects with session visibility and forbidden tools`() {
        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = listOf(
                "tavily_search:search",
                "weather_service:query",
                "music:search_tracks",
            ),
            permissionPreset = CodexPermissionPreset.ASK,
            forbiddenTools = setOf("music:search_tracks"),
            characterAllowedTools = setOf("weather_service:query", "music:search_tracks"),
            enabledGroups = setOf(EngineToolCatalog.GROUP_EXTENSIONS),
        )
        assertEquals(listOf("weather_service:query"), visible)
    }
}
