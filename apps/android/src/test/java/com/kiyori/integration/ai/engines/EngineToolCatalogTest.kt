package com.kiyori.integration.ai.engines

import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.CharacterCardToolAccessConfig
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.EngineId
import com.kiyori.feature.chat.components.style.input.common.EngineSlashActionKind
import com.kiyori.feature.chat.components.style.input.common.EngineSlashCommands
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineToolCatalogTest {
    @Test
    fun writableWorkspaceDeclaresOptionalEditAnchorsAndUniqueMatching() {
        val snapshot = EngineToolCatalog.resolveSnapshot(
            EngineId.CODEX, true, setOf("files"), CodexPermissionPreset.FULL_ACCESS,
            "live", CodexImageSourceMode.DISABLED,
        )
        val tools = CodexDynamicTools.declarations(snapshot.effectiveGroups, snapshot.visibleToolIds)
        val edit = (0 until tools.length()).map { tools.getJSONObject(it) }.single { it.getString("name") == "kiyori_fs_edit" }
        val schema = edit.getJSONObject("inputSchema")
        val fields = schema.getJSONObject("properties")
        val required = schema.getJSONArray("required")
        val names = (0 until required.length()).map { required.getString(it) }
        val anchors = listOf("startLine", "endLine", "expectedStartLine", "expectedEndLine")
        for (key in anchors) assertEquals("integer", fields.getJSONObject(key).getString("type"))
        assertEquals("boolean", fields.getJSONObject("requireUniqueMatch").getString("type"))
        assertTrue((anchors + "requireUniqueMatch").none { it in names })
    }

    @Test
    fun cliOnlyToolsAndDedicatedProvidersNeverLeakThroughGenericExtensionCalls() {
        val names = listOf("search", "proxy", "package_proxy", "tool_search", "openai_draw:draw_image",
            "openai_web_search:openai_search", "various_search:search_web", "weather_service")
        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            names, CodexPermissionPreset.FULL_ACCESS, emptySet(),
            enabledGroups = setOf("web_search", "extensions", "image"),
        )
        assertEquals(listOf("weather_service"), visible)
    }

    @Test
    fun readOnlyDeclarationsAreExactlyTheAdmittedIdsEvenForMixedFileGroup() {
        val snapshot = EngineToolCatalog.resolveSnapshot(
            EngineId.CODEX, true, setOf("files", "extensions"), CodexPermissionPreset.READ_ONLY,
            "live", CodexImageSourceMode.DISABLED,
        )
        val tools = CodexDynamicTools.declarations(snapshot.effectiveGroups, snapshot.visibleToolIds)
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }.toSet()
        assertEquals(snapshot.visibleToolIds, names)
        assertFalse("kiyori_fs_write" in names)
        assertTrue("kiyori_fs_read" in names)
    }

    @Test
    fun oldThreadsCanLoseButNeverSilentlyGainHostGroups() {
        val choice = DefaultEnginePreference(tools = setOf("web", "files"))
        val preset = choice.copy(tools = setOf("web_open", "terminal"))
        assertEquals(setOf("web_open"), CodexConnectionPlugin.groups(preset, choice, true))
        assertEquals(preset.tools, CodexConnectionPlugin.groups(preset, choice, false))
        assertTrue(CodexConnectionPlugin.groups(preset, null, true).isEmpty())
        assertTrue(CodexConnectionPlugin.groups(preset, choice.copy(tools = emptySet(), parentChatId = "parent"), false).isEmpty())
        assertEquals(setOf("web_open"), CodexConnectionPlugin.groups(preset, choice.copy(toolsExplicitlyConfigured = true), false))
        assertTrue(CodexConnectionPlugin.groups(preset.copy(connectionEnabled = false), choice, false).isEmpty())
        assertTrue(CodexConnectionPlugin.groups(preset, choice.copy(tools = emptySet()), true).isEmpty())
        assertTrue(EngineToolCatalog.normalizeRequestedGroups(
            emptySet(), "disabled", CodexImageSourceMode.OPENAI_API, true, true,
        ).isEmpty())
    }

    @Test
    fun nativeImageIsDecoupledFromHostBridgeAndRequiresManagedLoginAndWritePermission() {
        val preset = DefaultEnginePreference(managedLoginId = "current", tools = emptySet(),
            connectionEnabled = false, imageSourceMode = "codex_official")
        fun allowed(
            p: DefaultEnginePreference = preset,
            id: String? = "current",
            vision: Boolean = true,
            nativeImageProven: Boolean = true,
        ) = CodexConnectionPlugin.nativeImages(p, id, CodexPermissionPreset.ASK, vision, nativeImageProven)
        // Native image generation works even when host tool bridge is off or host image group is off!
        assertTrue(allowed())
        assertFalse(allowed(id = null))
        assertFalse(allowed(id = "old"))
        // F04 / B03-13: Vision capability alone NEVER enables native image generation without explicit evidence!
        assertFalse(allowed(vision = true, nativeImageProven = false))
        assertFalse(allowed(preset.copy(imageSourceMode = "disabled")))
        assertFalse(CodexConnectionPlugin.nativeImages(preset, "current", CodexPermissionPreset.READ_ONLY, true, true))
    }

    private fun readyProvider(id: String, tool: String) = HostProviderDiagnostic(
        providerId = id,
        toolName = tool,
        displayName = id,
        packagedInAssets = true,
        userEnabled = true,
        envConfigured = true,
        missingEnvVars = emptyList(),
        forbiddenByPolicy = false,
        callable = true,
        diagnosticCode = "AVAILABLE",
        diagnosticMessage = "已就绪",
    )

    @Test
    fun `explicit empty tool set stays empty and never repopulates defaults`() {
        val snap = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = true,
            requestedGroups = emptySet(),
            permissionPreset = CodexPermissionPreset.ASK,
            officialWebSearchMode = "disabled",
            imageSourceMode = CodexImageSourceMode.DISABLED,
        )
        assertTrue(snap.effectiveGroups.isEmpty())
        assertTrue(snap.visibleToolIds.isEmpty())
        assertEquals("disabled", snap.webSearchRoute)
    }

    @Test
    fun `official web search excludes host keyword search while preserving separated web_open`() {
        val snap = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = true,
            requestedGroups = setOf(EngineToolCatalog.GROUP_WEB_SEARCH, EngineToolCatalog.GROUP_WEB_OPEN),
            permissionPreset = CodexPermissionPreset.ASK,
            officialWebSearchMode = "live",
            imageSourceMode = CodexImageSourceMode.DISABLED,
            webSearchProvider = readyProvider("various_search", "various_search:search_web"),
        )
        assertEquals("official_live", snap.webSearchRoute)
        assertFalse("kiyori_web_search" in snap.visibleToolIds)
        assertTrue("kiyori_visit_web" in snap.visibleToolIds)
    }

    @Test
    fun `chatgpt plan codex_official and legacy local_nightmare never declare kiyori_image`() {
        for (legacyMode in listOf(CodexImageSourceMode.CODEX_OFFICIAL, CodexImageSourceMode.LOCAL_NIGHTMARE)) {
            val snap = EngineToolCatalog.resolveSnapshot(
                engineId = EngineId.CODEX,
                modelSupportsTools = true,
                requestedGroups = setOf(EngineToolCatalog.GROUP_IMAGE),
                permissionPreset = CodexPermissionPreset.ASK,
                officialWebSearchMode = "disabled",
                imageSourceMode = legacyMode,
                imageProvider = readyProvider("openai_draw", "openai_draw:draw_image"),
            )
            assertFalse("kiyori_image" in snap.visibleToolIds)
        }

        val explicitExt = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = true,
            requestedGroups = setOf(EngineToolCatalog.GROUP_IMAGE),
            permissionPreset = CodexPermissionPreset.ASK,
            officialWebSearchMode = "disabled",
            imageSourceMode = CodexImageSourceMode.KIYORI_EXTENSION,
            imageProvider = readyProvider("openai_draw", "openai_draw:draw_image"),
        )
        assertTrue("kiyori_image" in explicitExt.visibleToolIds)
    }

    @Test
    fun `read_only mode blocks all mutating tools and generic extension catalog hides disabled capabilities`() {
        val snap = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = true,
            requestedGroups = setOf("files", "terminal", "memory", "plan", "extensions"),
            permissionPreset = CodexPermissionPreset.READ_ONLY,
            officialWebSearchMode = "disabled",
            imageSourceMode = CodexImageSourceMode.DISABLED,
        )
        assertTrue("kiyori_fs_read" in snap.visibleToolIds)
        assertTrue("kiyori_fs_list" in snap.visibleToolIds)
        assertFalse("kiyori_fs_write" in snap.visibleToolIds)
        assertFalse("kiyori_fs_edit" in snap.visibleToolIds)
        assertFalse("kiyori_terminal_exec" in snap.visibleToolIds)
        assertFalse("kiyori_propose_patch" in snap.visibleToolIds)
        assertFalse("kiyori_plan_update" in snap.visibleToolIds)
        assertFalse("kiyori_call_extension" in snap.visibleToolIds)

        val filtered = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = listOf(
                "openai_draw:draw_image",
                "various_search:search_web",
                "visit_web",
                "weather_service",
                "kiyori_call_extension",
                "write_file",
                "forbidden_tool",
            ),
            permissionPreset = CodexPermissionPreset.READ_ONLY,
            forbiddenTools = setOf("forbidden_tool"),
            enabledGroups = setOf("extensions"),
        )
        assertEquals(listOf("weather_service"), filtered)
    }

    @Test
    fun `branch detection allows shrinking permissions in-place but flags new tool additions`() {
        val initial = setOf("kiyori_fs_read", "kiyori_fs_write")
        assertFalse(EngineToolCatalog.requiresNewBranchForTools(initial, setOf("kiyori_fs_read")))
        assertTrue(EngineToolCatalog.requiresNewBranchForTools(initial, setOf("kiyori_fs_read", "kiyori_image")))
    }

    @Test
    fun `character projector exports only consented style fields and excludes private prompts or bindings`() {
        val card = CharacterCard(
            id = "card_1",
            name = "Kiyori",
            description = "冷静简洁的工程师助手",
            characterSetting = "优先给出清晰结论",
            openingStatement = "你好！欢迎回来",
            otherContentChat = "中文回答",
            otherContentVoice = "pitch=1.2",
            advancedCustomPrompt = "SECRET_SYSTEM_OVERRIDE",
            chatModelBindingMode = CharacterCardChatModelBindingMode.FIXED_CONFIG,
            chatModelConfigId = "cfg_fixed",
            memoryProfileBindingMode = CharacterCardMemoryProfileBindingMode.FIXED_PROFILE,
            memoryProfileId = "mem_private",
            toolAccessConfig = CharacterCardToolAccessConfig(enabled = true, allowedBuiltinTools = listOf("read_file")),
        )
        val projection = EngineCharacterProjector.project(card)
        assertTrue(projection.hasFixedModelBinding)
        assertTrue(projection.hasFixedMemoryBinding)
        assertTrue(projection.toolAccessRestricted)
        assertTrue(projection.stylePrompt.contains("Kiyori"))
        assertTrue(projection.stylePrompt.contains("冷静简洁的工程师助手"))
        assertFalse(projection.stylePrompt.contains("SECRET_SYSTEM_OVERRIDE"))
        assertFalse(projection.stylePrompt.contains("你好！欢迎回来"))
        assertFalse(projection.stylePrompt.contains("pitch=1.2"))
        assertFalse(projection.stylePrompt.contains("cfg_fixed"))
        assertFalse(projection.stylePrompt.contains("mem_private"))
    }

    @Test
    fun `slash commands filter by engine, aliases, boundaries, and consume only slash fragment`() {
        assertTrue(EngineSlashCommands.resolveForEngine(EngineId.KIYORI, "", true, false, false).isEmpty())

        val codexAll = EngineSlashCommands.resolveForEngine(EngineId.CODEX, "", canCompact = false, isGenerating = false, isBound = true)
        assertEquals(4, codexAll.size)
        val compact = codexAll.first { it.action == EngineSlashActionKind.COMPACT_THREAD }
        assertFalse(compact.enabled)

        val matchedZh = EngineSlashCommands.resolveForEngine(EngineId.CODEX, "权限", canCompact = true, isGenerating = false, isBound = true)
        assertEquals(listOf("/permissions"), matchedZh.map { it.command })

        assertTrue(EngineSlashCommands.isValidSlashTrigger("/model", 0))
        assertTrue(EngineSlashCommands.isValidSlashTrigger("hello /compact", 6))
        assertFalse(EngineSlashCommands.isValidSlashTrigger("https://example.com/a", 19))
        assertFalse(EngineSlashCommands.isValidSlashTrigger("2026/12/22", 4))
        assertFalse(EngineSlashCommands.isValidSlashTrigger("```\n/model\n```", 4))

        val (after, cursor) = EngineSlashCommands.consumeSlashToken("请帮我分析 /model 这段代码", 12)
        assertEquals("请帮我分析 这段代码", after)
        assertEquals(6, cursor)
    }

    @Test
    fun `selection tools are excluded from declarations when no valid selection grant is bound`() {
        val withoutSelection = EngineToolCatalog.resolveSnapshot(
            engineId = EngineId.CODEX,
            modelSupportsTools = true,
            requestedGroups = setOf(EngineToolCatalog.GROUP_FILES),
            permissionPreset = CodexPermissionPreset.ASK,
            officialWebSearchMode = "disabled",
            imageSourceMode = CodexImageSourceMode.DISABLED,
            hasValidSelectionGrant = false,
        )
        assertTrue("kiyori_fs_write" in withoutSelection.visibleToolIds)
        assertFalse("kiyori_list_selection" in withoutSelection.visibleToolIds)
        assertFalse("kiyori_get_patch_status" in withoutSelection.visibleToolIds)
    }

    @Test
    fun `user-enabled third-party search scripts remain visible while dedicated providers stay gated`() {
        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = listOf(
                "tavily_search:search",
                "zhipu_search:search",
                "serpapi_search:search",
                "brave_search:web_search",
                "duckduckgo_search:search",
                "openai_web_search:openai_search",
                "deepseek_web_search:deepseek_search",
                "various_search:search_web",
                "openai_draw:draw_image",
            ),
            permissionPreset = CodexPermissionPreset.FULL_ACCESS,
            forbiddenTools = emptySet(),
            enabledGroups = setOf("extensions"),
        )
        assertEquals(
            listOf(
                "brave_search:web_search",
                "duckduckgo_search:search",
                "serpapi_search:search",
                "tavily_search:search",
                "zhipu_search:search",
            ),
            visible,
        )
    }
}
