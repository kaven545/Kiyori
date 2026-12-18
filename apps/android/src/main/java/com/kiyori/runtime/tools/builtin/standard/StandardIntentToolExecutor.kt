package com.kiyori.runtime.tools.builtin.standard

import kotlinx.coroutines.CancellationException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.ai.assistance.operit.core.tools.IntentResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.system.AndroidIntentShellCommand
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tool for executing Android Intents. This provides the ability to create and launch Android
 * intents for various operations like starting activities, services, or broadcasts.
 */
class StandardIntentToolExecutor(private val context: Context) {

    companion object {
        private const val TAG = "IntentToolExecutor"

        // Intent execution types
        const val TYPE_ACTIVITY = "activity"
        const val TYPE_BROADCAST = "broadcast"
        const val TYPE_SERVICE = "service"
    }

    private fun applyComponentName(intent: Intent, rawComponentName: String) {
        val parts = rawComponentName.split("/", limit = 2)
        if (parts.size != 2) {
            return
        }
        val packageName = parts[0].trim()
        val className = parts[1].trim()
        if (packageName.isEmpty() || className.isEmpty()) {
            return
        }
        val normalizedClassName =
            if (className.startsWith(".")) {
                packageName + className
            } else {
                className
            }
        intent.setClassName(packageName, normalizedClassName)
    }

    suspend fun invoke(tool: AITool): ToolResult {
        // Validate parameters
        val validationResult = validateParameters(tool)
        if (!validationResult.valid) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = validationResult.errorMessage
            )
        }

        val action = tool.parameters.find { it.name == "action" }?.value
        val uri = tool.parameters.find { it.name == "uri" }?.value
        val packageName = tool.parameters.find { it.name == "package" }?.value
        val flags = tool.parameters.find { it.name == "flags" }?.value
        val extras = tool.parameters.find { it.name == "extras" }?.value
        val componentName = tool.parameters.find { it.name == "component" }?.value
        val type = tool.parameters.find { it.name == "type" }?.value ?: TYPE_ACTIVITY
        val explicitMimeType = tool.parameters.find { it.name == "mime_type" }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val explicitCategories = tool.parameters.find { it.name == "categories" }?.value?.trim()?.takeIf { it.isNotEmpty() }

        if (AndroidShellExecutor.isPrivilegedExecutionConfiguredOrAvailable()) {
            return invokePrivileged(
                tool = tool,
                action = action,
                uri = uri,
                packageName = packageName,
                componentName = componentName,
                flags = flags,
                extras = extras,
                type = type,
            )
        }

        return try {
            // Create the intent
            val intent = Intent()

            // Set action if provided
            if (!action.isNullOrBlank()) {
                intent.action = action
            }

            // 预解析 AndroidUtils.js 通过 extras 透传的 MIME type 与 categories，
            // 避免把它们误写入普通 extra，并防止 setData/setType 互相清空对方。
            var resolvedMimeType: String? = explicitMimeType
            val resolvedCategories = linkedSetOf<String>()
            if (!explicitCategories.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(explicitCategories)
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let(resolvedCategories::add)
                    }
                }.onFailure {
                    explicitCategories.split(",").map(String::trim).filter(String::isNotEmpty).forEach(resolvedCategories::add)
                }
            }
            val parsedExtrasJson: JSONObject? =
                if (!extras.isNullOrBlank()) {
                    runCatching { JSONObject(extras) }.onFailure { e ->
                        if (e is CancellationException) throw e
                        AppLogger.e(TAG, "Error parsing extras", e)
                    }.getOrNull()
                } else {
                    null
                }
            if (parsedExtrasJson != null) {
                if (resolvedMimeType == null && parsedExtrasJson.has("type")) {
                    val extraType = parsedExtrasJson.optString("type", "").trim()
                    if (extraType.contains('/')) {
                        resolvedMimeType = extraType
                    }
                }
                val extraCategories = parsedExtrasJson.optJSONArray("categories")
                if (extraCategories != null) {
                    for (i in 0 until extraCategories.length()) {
                        extraCategories.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let(resolvedCategories::add)
                    }
                }
            }

            // Set data URI and/or MIME type safely (setData and setType clear each other on Android)
            val parsedUri = uri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            when {
                parsedUri != null && resolvedMimeType != null -> intent.setDataAndType(parsedUri, resolvedMimeType)
                parsedUri != null -> intent.data = parsedUri
                resolvedMimeType != null -> intent.type = resolvedMimeType
            }
            resolvedCategories.forEach { category -> intent.addCategory(category) }

            // Set package if provided
            if (!packageName.isNullOrBlank()) {
                intent.`package` = packageName
            }

            // Set component if provided
            if (!componentName.isNullOrBlank()) {
                applyComponentName(intent, componentName)
            }

            // Set flags if provided
            if (!flags.isNullOrBlank()) {
                val combinedFlags = parseIntentFlags(flags)
                if (combinedFlags != 0) {
                    intent.flags = combinedFlags
                }
            }

            // Set extras if provided
            if (parsedExtrasJson != null) {
                try {
                    val keys = parsedExtrasJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (key == "categories" && parsedExtrasJson.optJSONArray(key) != null) {
                            continue
                        }
                        if (key == "type" && resolvedMimeType != null && parsedExtrasJson.optString(key, "").trim() == resolvedMimeType) {
                            continue
                        }
                        val value = parsedExtrasJson.get(key)

                        when (value) {
                            is String -> intent.putExtra(key, value)
                            is Int -> intent.putExtra(key, value)
                            is Boolean -> intent.putExtra(key, value)
                            is Float -> intent.putExtra(key, value)
                            is Double -> intent.putExtra(key, value)
                            is Long -> intent.putExtra(key, value)
                            else -> {
                                // Try to detect array types
                                if (value is JSONArray) {
                                    // Handle various array types
                                    if (value.length() > 0) {
                                        val firstItem = value.get(0)
                                        when (firstItem) {
                                            is String -> {
                                                val stringArray =
                                                        Array(value.length()) { i ->
                                                            value.getString(i)
                                                        }
                                                intent.putExtra(key, stringArray)
                                            }
                                            is Int -> {
                                                // Android AlarmClock.EXTRA_DAYS 严格要求 ArrayList<Integer> 而非 int[]，
                                                // 否则系统时钟会静默丢弃重复闹钟星期设置。
                                                if (key == "android.intent.extra.alarm.DAYS") {
                                                    val intArrayList = ArrayList<Int>(value.length())
                                                    for (i in 0 until value.length()) {
                                                        intArrayList.add(value.getInt(i))
                                                    }
                                                    intent.putIntegerArrayListExtra(key, intArrayList)
                                                } else {
                                                    val intArray =
                                                            IntArray(value.length()) { i ->
                                                                value.getInt(i)
                                                            }
                                                    intent.putExtra(key, intArray)
                                                }
                                            }
                                            else -> {
                                                // Convert to string if type is unsupported
                                                intent.putExtra(key, value.toString())
                                            }
                                        }
                                    }
                                } else {
                                    // Convert to string if type is unsupported
                                    intent.putExtra(key, value.toString())
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.e(TAG, "Error parsing extras", e)
                }
            }

            // Check if intent is valid
            if (intent.action == null && componentName.isNullOrBlank()) {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Intent must have either an action or component specified"
                )
            }

            // Add FLAG_ACTIVITY_NEW_TASK for safety if not already set when starting activity
            // This is needed when starting activities from non-activity contexts
            if (type == TYPE_ACTIVITY && intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            // Execute the intent based on the requested type using withContext to ensure main
            // thread execution
            try {
                val result =
                        withContext(Dispatchers.Main) {
                            when (type) {
                                TYPE_BROADCAST -> {
                                    context.sendBroadcast(intent)
                                    "Broadcast sent successfully"
                                }
                                TYPE_SERVICE -> {
                                    if (componentName.isNullOrBlank()) {
                                        return@withContext "ERROR: Component must be specified when starting a service"
                                    }
                                    context.startService(intent)
                                    "Service started successfully"
                                }
                                else -> { // Default to activity
                                    context.startActivity(intent)
                                    "Activity started successfully"
                                }
                            }
                        }

                // Handle error from service component check
                if (result.startsWith("ERROR:")) {
                    return ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = result.substring(7) // Remove "ERROR: " prefix
                    )
                }

                // Bundle up the intent details for the response
                val extras = Bundle()
                intent.extras?.let { extras.putAll(it) }

                return ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                IntentResultData(
                                        action = intent.action ?: "null",
                                        uri = intent.data?.toString() ?: "null",
                                        package_name = intent.`package` ?: "null",
                                        component = intent.component?.flattenToString() ?: "null",
                                        flags = intent.flags,
                                        extras_count = extras.size(),
                                        result = result
                                )
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Intent execution failed: ${e.message}"
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e(TAG, "Error executing Intent", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Intent execution failed: ${e.message}"
            )
        }
    }

    /** Executes the same Intent contract through the selected Root/Shizuku shell identity. */
    private suspend fun invokePrivileged(
        tool: AITool,
        action: String?,
        uri: String?,
        packageName: String?,
        componentName: String?,
        flags: String?,
        extras: String?,
        type: String,
    ): ToolResult {
        return try {
            val flagValue = AndroidIntentShellCommand.parseFlags(flags)
            val shellExtras = AndroidIntentShellCommand.parseExtras(extras)
            val command =
                AndroidIntentShellCommand.build(
                    type = type,
                    action = action,
                    uri = uri,
                    packageName = packageName,
                    component = componentName,
                    flags = flagValue,
                    extras = shellExtras,
                )
            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)
            if (
                !result.success ||
                    result.exitCode != 0 ||
                    AndroidIntentShellCommand.outputIndicatesFailure(
                        result.stdout,
                        result.stderr,
                    )
            ) {
                val details =
                    listOf(result.stderr, result.stdout)
                        .filter(String::isNotBlank)
                        .joinToString("\n")
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Privileged Intent execution failed (exit code: ${result.exitCode}): $details",
                )
            }

            val normalizedComponent = AndroidIntentShellCommand.normalizeComponent(componentName)
            val resultMessage = result.stdout.trim().ifBlank { "Intent command completed" }
            ToolResult(
                toolName = tool.name,
                success = true,
                result =
                    IntentResultData(
                        action = action?.takeIf { it.isNotBlank() } ?: "null",
                        uri = uri?.takeIf { it.isNotBlank() } ?: "null",
                        package_name = packageName?.takeIf { it.isNotBlank() } ?: "null",
                        component = normalizedComponent ?: "null",
                        flags = flagValue,
                        extras_count = shellExtras.size,
                        result = resultMessage,
                    ),
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            AppLogger.e(TAG, "Error executing privileged Intent", error)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Privileged Intent execution failed: ${error.message}",
            )
        }
    }

    /** Validates the parameters for the Intent tool. */
    fun validateParameters(tool: AITool): ToolValidationResult {
        val action = tool.parameters.find { it.name == "action" }?.value
        val component = tool.parameters.find { it.name == "component" }?.value
        val type = tool.parameters.find { it.name == "type" }?.value

        if (action.isNullOrBlank() && component.isNullOrBlank()) {
            return ToolValidationResult(
                    valid = false,
                    errorMessage = "Either action or component parameter is required"
            )
        }

        // Validate type parameter if provided
        if (!type.isNullOrBlank() &&
                        type != TYPE_ACTIVITY &&
                        type != TYPE_BROADCAST &&
                        type != TYPE_SERVICE
        ) {
            return ToolValidationResult(
                    valid = false,
                    errorMessage = "Type must be one of: activity, broadcast, service"
            )
        }

        // If type is service, component must be provided
        if (type == TYPE_SERVICE && component.isNullOrBlank()) {
            return ToolValidationResult(
                    valid = false,
                    errorMessage = "Component parameter is required when type is 'service'"
            )
        }

        return ToolValidationResult(valid = true)
    }

    private fun parseIntentFlags(rawFlags: String): Int {
        fun resolveFlag(token: Any?): Int {
            return when (token) {
                is Number -> token.toInt()
                is String -> {
                    val trimmed = token.trim()
                    trimmed.toIntOrNull()
                        ?: trimmed.removePrefix("0x").removePrefix("0X").takeIf { trimmed.startsWith("0x", true) }?.toIntOrNull(16)
                        ?: when (trimmed.uppercase().removePrefix("FLAG_")) {
                            "ACTIVITY_NEW_TASK" -> Intent.FLAG_ACTIVITY_NEW_TASK
                            "ACTIVITY_CLEAR_TOP" -> Intent.FLAG_ACTIVITY_CLEAR_TOP
                            "ACTIVITY_SINGLE_TOP" -> Intent.FLAG_ACTIVITY_SINGLE_TOP
                            "ACTIVITY_CLEAR_TASK" -> Intent.FLAG_ACTIVITY_CLEAR_TASK
                            "ACTIVITY_NO_HISTORY" -> Intent.FLAG_ACTIVITY_NO_HISTORY
                            "GRANT_READ_URI_PERMISSION" -> Intent.FLAG_GRANT_READ_URI_PERMISSION
                            "GRANT_WRITE_URI_PERMISSION" -> Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            else -> 0
                        }
                }
                else -> 0
            }
        }

        val trimmed = rawFlags.trim()
        if (trimmed.startsWith("[")) {
            return runCatching {
                val flagsJson = JSONArray(trimmed)
                var combined = 0
                for (i in 0 until flagsJson.length()) {
                    combined = combined or resolveFlag(flagsJson.opt(i))
                }
                combined
            }.getOrDefault(0)
        }
        return resolveFlag(trimmed)
    }
}
