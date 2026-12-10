package com.kiyori.runtime.tools.javascript

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.packTool.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.ToolPkgSourceType
import com.kiyori.runtime.extensions.toolpkg.ToolPkgLoadOrderResolver
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgApiV2RuntimeContractTest {
    @Test
    fun `toolpkg api runtime exposes between implement and version helpers`() {
        val script = buildToolPkgApiRuntimeScript()
        assertTrue(script.contains("between: function("))
        assertTrue(script.contains("implement: function("))
        assertTrue(script.contains("isAtLeast: isAtLeast"))
        assertTrue(script.contains("isV2: isV2"))
    }

    @Test
    fun `compose dsl bridge exposes useEffect Theme lazyItems dep-aware useMemo and 2_0_1 async webview`() {
        val bridge = buildComposeDslContextBridgeDefinition()
        val wrapped = buildComposeDslRuntimeWrappedScript("module.exports = function() {};")
        assertTrue(bridge.contains("function useEffect(key, setup, deps)"))
        assertTrue(bridge.contains("function flushEffects()"))
        assertTrue(bridge.contains("function depsAreEqual(prevDeps, nextDeps)"))
        assertTrue(bridge.contains("Theme: {"))
        assertTrue(bridge.contains("lazyItems: lazyItems"))
        assertTrue(bridge.contains("isApiAtLeast('2.0.1')"))
        assertTrue(wrapped.contains("__bundle.flushEffects()"))
    }

    @Test
    fun `js tools definition exposes API 2_0 domain namespaces VFS normalization and lowercase tools alias`() {
        val toolsJs = getJsToolsDefinition()
        assertTrue(toolsJs.contains("function __normalizeV2FileTarget("))
        assertTrue(toolsJs.contains("/virtual/linux"))
        assertTrue(toolsJs.contains("Media: {"))
        assertTrue(toolsJs.contains("registerFromPath:"))
        assertTrue(toolsJs.contains("Models: {"))
        assertTrue(toolsJs.contains("listSummaries:"))
        assertTrue(toolsJs.contains("Tts: {"))
        assertTrue(toolsJs.contains("Stt: {"))
        assertTrue(toolsJs.contains("Theme: {"))
        assertTrue(toolsJs.contains("Catalog: {"))
        assertTrue(toolsJs.contains("readToolSources:"))
        assertTrue(toolsJs.contains("Storage: {"))
        assertTrue(toolsJs.contains("exec: (args)"))
        assertTrue(toolsJs.contains("device: (nodeId"))
        assertTrue(toolsJs.contains("var tools = Tools;"))
    }

    @Test
    fun `execution and registration scripts expose PluginConfig RuntimeContext Public API and module screen serialization`() {
        val execJs = buildExecutionRuntimeBridgeScript()
        val regJs = buildToolPkgRegistrationBridgeScript()
        assertTrue(execJs.contains("var getCallerParticipantId ="))
        assertTrue(execJs.contains("root.PluginConfig ="))
        assertTrue(execJs.contains("root.RuntimeContext ="))
        assertTrue(execJs.contains("root.withContext ="))
        assertTrue(execJs.contains("__operit_toolpkg_module_path"))
        assertTrue(regJs.contains("registerApi: toolPkgApi.method().since('2.0.0'"))
        assertTrue(regJs.contains("callDependency: toolPkgApi.method().since('2.0.0'"))
        assertTrue(regJs.contains("callVirtualHostProvider"))
        assertTrue(regJs.contains("toolPermissions: toolPermissionsApi"))
    }

    @Test
    fun `load order resolver satisfies Operit2 virtual host provider requirements`() {
        val consumer =
            ToolPkgContainerRuntime(
                packageName = "com.example.v2_consumer",
                displayName = LocalizedText.of("V2 Consumer"),
                description = LocalizedText.of("Uses workflow & character cards"),
                version = "1.0.0",
                apiVersion = "2.0.1",
                requires =
                    listOf(
                        ToolPkgManifestRequirement(id = "com.operit.workflow", description = "workflow", minVersion = "0.2.0"),
                        ToolPkgManifestRequirement(id = "com.operit.character_cards", description = "roles", minVersion = "0.1.0"),
                    ),
                author = listOf("Kiyori"),
                mainEntry = "main.js",
                sourceType = ToolPkgSourceType.EXTERNAL,
                sourcePath = "/tmp/v2.toolpkg",
                artifactSha256 = "abc",
                environment = emptyList(),
                subpackages = emptyList(),
                resources = emptyList(),
                wasmModules = emptyList(),
                workflowTemplates = emptyList(),
                workspaceTemplates = emptyList(),
                uiModules = emptyList(),
                uiRoutes = emptyList(),
                navigationEntries = emptyList(),
                desktopWidgets = emptyList(),
                appLifecycleHooks = emptyList(),
                messageProcessingPlugins = emptyList(),
                xmlRenderPlugins = emptyList(),
                inputMenuTogglePlugins = emptyList(),
                chatInputHooks = emptyList(),
                chatViewHooks = emptyList(),
                chatMessageHooks = emptyList(),
                toolLifecycleHooks = emptyList(),
                promptInputHooks = emptyList(),
                promptHistoryHooks = emptyList(),
                promptEstimateHistoryHooks = emptyList(),
                systemPromptComposeHooks = emptyList(),
                toolPromptComposeHooks = emptyList(),
                promptFinalizeHooks = emptyList(),
                promptEstimateFinalizeHooks = emptyList(),
                summaryGenerateHooks = emptyList(),
                aiProviders = emptyList(),
            )
        val resolved =
            ToolPkgLoadOrderResolver.resolve(
                containers = listOf(consumer),
                availablePackages = emptyMap(),
                enabledPackageNames = listOf("com.example.v2_consumer"),
                preferredOrder = listOf("com.example.v2_consumer"),
            )
        assertTrue("Expected no failures, got: ${resolved.failures}", resolved.failures.isEmpty())
        assertTrue(resolved.orderedContainers.any { it.packageName == "com.example.v2_consumer" })
    }
}
