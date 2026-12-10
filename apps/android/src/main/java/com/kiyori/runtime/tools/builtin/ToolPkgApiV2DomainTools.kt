package com.kiyori.runtime.tools.builtin

import android.content.Context
import android.webkit.MimeTypeMap
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.mcp.MCPLocalServer
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.data.collects.DefaultModelPricingCollect
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.MediaPoolManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.builtin.standard.FileMediaReadPolicy
import com.kiyori.runtime.tools.skill.SkillManager
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Operit2 API 2.0.0 / 2.0.1 宿主域工具桥接：
 * 所有读写严格复用 Kiyori 现有单一状态所有者（ModelConfigManager、SpeechServicesPreferences、
 * UserPreferencesManager、ToolPermissionSystem、PackageManager、SkillManager、MCPLocalServer、
 * ImagePoolManager / MediaPoolManager），不引入重复持久化或静默兜底。
 */
internal class ToolPkgApiV2DomainTools(
    private val context: Context,
) {
    private val appContext = context.applicationContext

    suspend fun registerMediaFromPath(tool: AITool): ToolResult {
        return try {
            val rawPath = param(tool, "path").trim()
            require(rawPath.isNotEmpty()) { "Tools.Media.registerFromPath requires a non-empty path" }
            val file = File(normalizeAndroidPath(rawPath))
            require(file.isFile && file.length() > 0L) { "Media file is missing or empty: $rawPath" }
            require(file.length() <= FileMediaReadPolicy.MAX_TRANSFER_BYTES) {
                "Media file exceeds 20 MiB transfer limit: $rawPath"
            }

            val explicitMime = param(tool, "mime_type", "mimeType").trim().lowercase(Locale.ROOT)
            val detected = FileMediaReadPolicy.format(file.name)
            val mimeType =
                explicitMime.takeIf { it.contains('/') }
                    ?: detected?.mimeType
                    ?: guessMimeType(file.name)
            val kind =
                when {
                    mimeType.startsWith("image/") -> "image"
                    mimeType.startsWith("audio/") -> "audio"
                    mimeType.startsWith("video/") -> "video"
                    else -> detected?.kind ?: "file"
                }

            val id =
                when (kind) {
                    "image" -> ImagePoolManager.addImage(file.absolutePath)
                    "audio", "video" -> MediaPoolManager.addMedia(file.absolutePath, mimeType)
                    else -> MediaPoolManager.addMedia(file.absolutePath, mimeType)
                }
            check(id != "error" && id.isNotBlank()) { "Failed to register media file: ${file.absolutePath}" }

            val payload =
                JSONObject()
                    .put("id", id)
                    .put("mediaId", id)
                    .put("kind", kind)
                    .put("mimeType", mimeType)
                    .put("path", file.absolutePath)
                    .put("size", file.length())
                    .put("link", "<link type=\"$kind\" id=\"$id\"></link>")
            okJson(tool, payload)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to register media from path")
        }
    }

    suspend fun listModelSummaries(tool: AITool): ToolResult {
        return try {
            val manager = ModelConfigManager(appContext)
            manager.initializeIfNeeded()
            val configIds = manager.configListFlow.first()
            val summaries = JSONArray()
            for (configId in configIds) {
                val config = manager.getModelConfigFlow(configId).first()
                val models = getModelList(config.modelName).ifEmpty { listOf(config.modelName.trim()) }
                for (modelId in models.filter { it.isNotBlank() }) {
                    val pricing =
                        DefaultModelPricingCollect.getDefaultPricing(
                            "${config.apiProviderType.name}:$modelId"
                        )
                    val pricingObj =
                        JSONObject()
                            .put("billingMode", pricing.billingMode.name)
                            .put("inputPricePerMillion", pricing.inputPricePerMillion)
                            .put("cachedInputPricePerMillion", pricing.cachedInputPricePerMillion)
                            .put("cacheWritePricePerMillion", JSONObject.NULL)
                            .put("outputPricePerMillion", pricing.outputPricePerMillion)
                            .put("pricePerRequest", pricing.pricePerRequest)
                            .put("currency", pricing.currency.name)
                    val capabilities =
                        JSONObject()
                            .put("directImage", config.enableDirectImageProcessing)
                            .put("directAudio", config.enableDirectAudioProcessing)
                            .put("directVideo", config.enableDirectVideoProcessing)
                            .put("toolCall", config.enableToolCall)
                    summaries.put(
                        JSONObject()
                            .put("providerId", config.id)
                            .put("providerName", config.name)
                            .put("providerTypeId", config.apiProviderTypeId)
                            .put("endpoint", config.apiEndpoint)
                            .put("modelId", modelId)
                            .put("capabilities", capabilities)
                            .put("pricing", pricingObj)
                    )
                }
            }
            okJson(tool, JSONObject().put("summaries", summaries))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to list model summaries")
        }
    }

    suspend fun listTtsConfigs(tool: AITool): ToolResult {
        return try {
            val prefs = SpeechServicesPreferences(appContext)
            val serviceType = prefs.ttsServiceTypeFlow.first()
            val httpConfig = prefs.ttsHttpConfigFlow.first()
            val speed = prefs.ttsSpeechRateFlow.first().toDouble()
            val headersArray = JSONArray()
            httpConfig.headers.forEach { (k, v) ->
                headersArray.put(JSONObject().put("name", k).put("value", v))
            }
            val currentId = "kiyori_default_${serviceType.name.lowercase(Locale.ROOT)}"
            val configObj =
                JSONObject()
                    .put("id", currentId)
                    .put("name", serviceType.name)
                    .put("providerType", serviceType.name)
                    .put("endpoint", httpConfig.urlTemplate)
                    .put("apiKey", "")
                    .put("model", httpConfig.modelName)
                    .put("voice", httpConfig.voiceId)
                    .put("responseFormat", httpConfig.contentType)
                    .put("speed", speed)
                    .put("httpMethod", httpConfig.httpMethod)
                    .put("requestBody", httpConfig.requestBody)
                    .put("contentType", httpConfig.contentType)
                    .put("headers", headersArray)
                    .put("responsePipeline", JSONArray())
                    .put("createdAt", 0L)
                    .put("updatedAt", 0L)
            okJson(
                tool,
                JSONObject()
                    .put("currentConfigId", currentId)
                    .put("configs", JSONArray().put(configObj))
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to list TTS configs")
        }
    }

    suspend fun getTtsCurrentConfigId(tool: AITool): ToolResult {
        return try {
            val prefs = SpeechServicesPreferences(appContext)
            val serviceType = prefs.ttsServiceTypeFlow.first()
            val currentId = "kiyori_default_${serviceType.name.lowercase(Locale.ROOT)}"
            okJson(tool, JSONObject().put("configId", currentId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to read current TTS config id")
        }
    }

    suspend fun setTtsCurrentConfigId(tool: AITool): ToolResult {
        val targetId = param(tool, "config_id", "configId", "id").trim()
        require(targetId.isNotEmpty()) { "Tools.Tts.setCurrentConfigId requires a non-empty config id" }
        val prefs = SpeechServicesPreferences(appContext)
        val currentId = "kiyori_default_${prefs.ttsServiceTypeFlow.first().name.lowercase(Locale.ROOT)}"
        return if (targetId.equals(currentId, ignoreCase = true)) {
            okJson(tool, JSONObject().put("configId", currentId).put("applied", true))
        } else {
            fail(tool, "TTS config '$targetId' not found; active config is '$currentId'")
        }
    }

    suspend fun listThemeConfigs(tool: AITool): ToolResult {
        return try {
            val prefs = UserPreferencesManager.getInstance(appContext)
            val currentMode = prefs.themeMode.first()
            val useSystem = prefs.useSystemTheme.first()
            val activeId =
                when {
                    useSystem -> "system"
                    currentMode.equals(UserPreferencesManager.THEME_MODE_DARK, ignoreCase = true) -> "dark"
                    else -> "light"
                }
            val configs =
                JSONArray()
                    .put(themeConfigJson("system", "System", mapOf("useSystemTheme" to true, "themeMode" to currentMode)))
                    .put(themeConfigJson("light", "Light", mapOf("useSystemTheme" to false, "themeMode" to UserPreferencesManager.THEME_MODE_LIGHT)))
                    .put(themeConfigJson("dark", "Dark", mapOf("useSystemTheme" to false, "themeMode" to UserPreferencesManager.THEME_MODE_DARK)))
            okJson(
                tool,
                JSONObject()
                    .put("activeId", activeId)
                    .put("configs", configs)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to list theme configs")
        }
    }

    suspend fun applyThemeConfig(tool: AITool): ToolResult {
        return try {
            val id = param(tool, "id", "config_id", "configId").trim().lowercase(Locale.ROOT)
            val prefs = UserPreferencesManager.getInstance(appContext)
            when (id) {
                "system" -> prefs.saveThemeSettings(useSystemTheme = true)
                "light" -> prefs.saveThemeSettings(
                    themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                    useSystemTheme = false,
                )
                "dark" -> prefs.saveThemeSettings(
                    themeMode = UserPreferencesManager.THEME_MODE_DARK,
                    useSystemTheme = false,
                )
                else -> return fail(tool, "Theme config '$id' is not supported; available: system, light, dark")
            }
            okJson(tool, JSONObject().put("id", id).put("applied", true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to apply theme config")
        }
    }

    suspend fun readCatalogToolSources(tool: AITool, handler: AIToolHandler): ToolResult {
        return try {
            val packageManager = handler.getOrCreatePackageManager()
            val builtinTools = JSONArray()
            handler.getAllToolNames().sorted().forEach { name ->
                builtinTools.put(
                    JSONObject()
                        .put("name", name)
                        .put("displayName", name)
                        .put("description", "")
                )
            }

            val packages = JSONArray()
            packageManager.getAvailablePackages().entries.sortedBy { it.key }.forEach { (name, pkg) ->
                packages.put(
                    JSONObject()
                        .put("name", name)
                        .put("displayName", pkg.displayName.resolve(appContext).ifBlank { name })
                        .put("description", pkg.description.resolve(appContext))
                )
            }

            val skills = JSONArray()
            SkillManager.getInstance(appContext).getAvailableSkills().entries.sortedBy { it.key }.forEach { (name, skill) ->
                skills.put(
                    JSONObject()
                        .put("name", name)
                        .put("displayName", skill.name.ifBlank { name })
                        .put("description", skill.description)
                )
            }

            val mcpLocalServer = MCPLocalServer.getInstance(appContext)
            val mcpServers = JSONArray()
            mcpLocalServer.getAllMCPServers().entries.sortedBy { it.key }.forEach { (id, _) ->
                val metadata = mcpLocalServer.getPluginMetadata(id)
                mcpServers.put(
                    JSONObject()
                        .put("name", id)
                        .put("displayName", metadata?.name?.ifBlank { id } ?: id)
                        .put("description", metadata?.description.orEmpty())
                )
            }

            okJson(
                tool,
                JSONObject()
                    .put("builtinTools", builtinTools)
                    .put("packages", packages)
                    .put("skills", skills)
                    .put("mcpServers", mcpServers)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to read catalog tool sources")
        }
    }

    suspend fun execSoftwareSettingsCommand(tool: AITool, handler: AIToolHandler): ToolResult {
        return try {
            val argsJson = param(tool, "args").trim()
            val args =
                if (argsJson.startsWith("[")) {
                    val array = JSONArray(argsJson)
                    List(array.length()) { index -> array.optString(index, "").trim() }
                } else {
                    argsJson.split(Regex("\\s+")).filter { it.isNotBlank() }
                }
            if (args.isEmpty()) {
                return fail(tool, "Tools.SoftwareSettings.exec requires a non-empty args array")
            }

            val softwareTools = ToolGetter.getSoftwareSettingsModifyTools(appContext)
            val packageManager = handler.getOrCreatePackageManager()
            val command = args[0].lowercase(Locale.ROOT)
            val subcommand = args.getOrNull(1)?.lowercase(Locale.ROOT).orEmpty()

            when (command) {
                "plugin", "package", "packages" -> when (subcommand) {
                    "list", "ls" -> softwareTools.listSandboxPackages(tool, packageManager)
                    "enable", "disable" -> {
                        val pkgName = args.getOrNull(2).orEmpty().trim()
                        if (pkgName.isEmpty()) {
                            fail(tool, "Usage: $command $subcommand <package_name>")
                        } else {
                            softwareTools.setSandboxPackageEnabled(
                                AITool(
                                    name = "set_sandbox_package_enabled",
                                    parameters = listOf(
                                        ToolParameter("package_name", pkgName),
                                        ToolParameter("enabled", (subcommand == "enable").toString()),
                                    )
                                ),
                                packageManager,
                            )
                        }
                    }
                    else -> fail(tool, "Unsupported $command subcommand: '${subcommand.ifEmpty { "<none>" }}'")
                }
                "env" -> when (subcommand) {
                    "get", "read" -> {
                        val key = args.getOrNull(2).orEmpty().trim()
                        if (key.isEmpty()) fail(tool, "Usage: env get <key>")
                        else softwareTools.readEnvironmentVariable(
                            AITool(name = "read_environment_variable", parameters = listOf(ToolParameter("key", key)))
                        )
                    }
                    "set", "write" -> {
                        val key = args.getOrNull(2).orEmpty().trim()
                        val value = args.getOrNull(3).orEmpty()
                        if (key.isEmpty()) fail(tool, "Usage: env set <key> [value]")
                        else softwareTools.writeEnvironmentVariable(
                            AITool(
                                name = "write_environment_variable",
                                parameters = listOf(ToolParameter("key", key), ToolParameter("value", value))
                            )
                        )
                    }
                    else -> fail(tool, "Unsupported env subcommand: '${subcommand.ifEmpty { "<none>" }}'")
                }
                "model", "models" -> when (subcommand) {
                    "list", "ls" -> softwareTools.listModelConfigs(tool)
                    else -> fail(tool, "Unsupported model subcommand: '${subcommand.ifEmpty { "<none>" }}'")
                }
                "paths", "workspace" -> {
                    val downloadDir = com.kiyori.platform.util.OperitPaths.kiyoriRootPathSdcard()
                    val cleanDir = com.kiyori.platform.util.OperitPaths.cleanOnExitPathSdcard()
                    okJson(
                        tool,
                        JSONObject()
                            .put("downloadsDir", downloadDir)
                            .put("cleanOnExitDir", cleanDir)
                            .put("filesDir", appContext.filesDir.absolutePath)
                            .put("cacheDir", appContext.cacheDir.absolutePath)
                    )
                }
                else -> fail(tool, "Unsupported SoftwareSettings.exec command: '${args.joinToString(" ")}'")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to execute SoftwareSettings command")
        }
    }

    suspend fun checkToolPermission(tool: AITool, handler: AIToolHandler): ToolResult {
        return try {
            val targetName = param(tool, "tool_name", "toolName", "name").trim()
            require(targetName.isNotEmpty()) { "tool_name is required" }
            val permissionSystem = handler.getToolPermissionSystem()
            val master = permissionSystem.masterSwitchFlow.first()
            val override = permissionSystem.getToolPermissionOverride(targetName)
            val effective = override ?: master
            okJson(
                tool,
                JSONObject()
                    .put("toolName", targetName)
                    .put("level", effective.name)
                    .put("overrideLevel", override?.name ?: JSONObject.NULL)
                    .put("defaultLevel", master.name)
                    .put("allowed", effective == PermissionLevel.ALLOW)
                    .put("forbidden", effective == PermissionLevel.FORBID)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to check tool permission")
        }
    }

    suspend fun listToolPermissionRules(tool: AITool, handler: AIToolHandler): ToolResult {
        return try {
            val permissionSystem = handler.getToolPermissionSystem()
            val master = permissionSystem.masterSwitchFlow.first()
            val rules = JSONObject()
            handler.getAllToolNames().forEach { name ->
                permissionSystem.getToolPermissionOverride(name)?.let { level ->
                    rules.put(name, level.name)
                }
            }
            okJson(
                tool,
                JSONObject()
                    .put("defaultLevel", master.name)
                    .put("rules", rules)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(tool, e.message ?: "Failed to list tool permission rules")
        }
    }

    private fun themeConfigJson(id: String, name: String, snapshot: Map<String, Any>): JSONObject {
        val snapshotObj = JSONObject()
        snapshot.forEach { (k, v) -> snapshotObj.put(k, v) }
        return JSONObject()
            .put("id", id)
            .put("name", name)
            .put("snapshot", snapshotObj)
            .put("createdAt", 0L)
            .put("updatedAt", 0L)
    }

    private fun normalizeAndroidPath(rawPath: String): String {
        val trimmed = rawPath.trim()
        return when {
            trimmed.startsWith("/sdcard/") -> "/storage/emulated/0/" + trimmed.removePrefix("/sdcard/")
            trimmed == "/sdcard" -> "/storage/emulated/0"
            else -> trimmed
        }
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isBlank()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun param(tool: AITool, vararg names: String): String {
        for (name in names) {
            tool.parameters.firstOrNull { it.name == name }?.value?.let { return it }
        }
        return ""
    }

    private fun okJson(tool: AITool, payload: JSONObject): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(payload.toString()))

    private fun fail(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = message)
}
