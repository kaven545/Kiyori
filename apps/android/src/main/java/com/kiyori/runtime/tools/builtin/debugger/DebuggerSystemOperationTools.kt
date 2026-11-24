package com.kiyori.runtime.tools.builtin.debugger

import android.content.Context
import com.ai.assistance.operit.core.tools.AppOperationData
import com.ai.assistance.operit.core.tools.NotificationData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.SystemSettingData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilitySystemOperationTools
import com.kiyori.runtime.tools.system.AndroidIntentShellCommand
import com.kiyori.runtime.tools.system.AndroidShellExecutor

/** 调试级别的系统操作工具，继承无障碍版本, 并使用shell命令覆盖部分实现 */
open class DebuggerSystemOperationTools(context: Context) :
    AccessibilitySystemOperationTools(context) {

    private val appContext: Context = context.applicationContext
    private val TAG = "DebuggerSystemTools"

    private fun shellQuote(value: String): String = AndroidIntentShellCommand.shellQuote(value)

    private fun commandFailure(prefix: String, result: AndroidShellExecutor.CommandResult): String {
        val details =
            listOf(result.stderr, result.stdout)
                .filter(String::isNotBlank)
                .joinToString("\n")
        return "$prefix (exit code: ${result.exitCode}): $details"
    }

    override suspend fun modifySystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val value = tool.parameters.find { it.name == "value" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank() || value.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting and value parameters"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        return try {
            val command = "settings put ${shellQuote(namespace)} ${shellQuote(setting)} ${shellQuote(value)}"
            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success) {
                val resultData =
                    SystemSettingData(namespace = namespace, setting = setting, value = value)

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Failed to set setting", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error modifying system setting", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error modifying system setting: ${e.message}"
            )
        }
    }

    override suspend fun getSystemSetting(tool: AITool): ToolResult {
        val setting = tool.parameters.find { it.name == "setting" }?.value ?: ""
        val namespace = tool.parameters.find { it.name == "namespace" }?.value ?: "system"

        if (setting.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide setting parameter"
            )
        }

        val validNamespaces = listOf("system", "secure", "global")
        if (!validNamespaces.contains(namespace)) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Namespace must be one of: ${validNamespaces.joinToString(", ")}"
            )
        }

        return try {
            val command = "settings get ${shellQuote(namespace)} ${shellQuote(setting)}"
            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success) {
                val resultData =
                    SystemSettingData(
                        namespace = namespace,
                        setting = setting,
                        value = result.stdout.trim()
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Failed to get setting", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error getting system setting", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting system setting: ${e.message}"
            )
        }
    }

    override suspend fun installApp(tool: AITool): ToolResult {
        val apkPath = tool.parameters.find { it.name == "path" }?.value ?: ""

        if (apkPath.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide apk_path parameter"
            )
        }

        if (DebuggerFileSystemTools.isOperitInternalPath(apkPath)) {
            AppLogger.d(
                TAG,
                "installApp detected Operit internal path, delegating to AccessibilitySystemOperationTools"
            )
            return super.installApp(tool)
        }

        val existsResult =
            AndroidShellExecutor.executePrivilegedShellCommand(
                "test -f ${shellQuote(apkPath)} && echo 'exists' || echo 'not exists'"
            )
        if (!existsResult.success) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = commandFailure("Unable to inspect APK path", existsResult)
            )
        }
        if (existsResult.stdout.trim() != "exists") {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "APK file does not exist: $apkPath"
            )
        }

        return try {
            val command = "pm install -r ${shellQuote(apkPath)}"
            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success && result.stdout.contains("Success")) {
                val resultData =
                    AppOperationData(
                        operationType = "install",
                        packageName = apkPath,
                        success = true
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Installation failed", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error installing app", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error installing app: ${e.message}"
            )
        }
    }

    override suspend fun uninstallApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
        val keepData = tool.parameters.find { it.name == "keep_data" }?.value?.toBoolean() ?: false

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        val checkCommand = "pm path ${shellQuote(packageName)}"
        val checkResult = AndroidShellExecutor.executePrivilegedShellCommand(checkCommand)

        if (!checkResult.success) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = commandFailure("Unable to inspect installed package", checkResult)
            )
        }
        if (checkResult.stdout.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "App not installed: $packageName"
            )
        }

        return try {
            val command =
                if (keepData) {
                    "pm uninstall -k ${shellQuote(packageName)}"
                } else {
                    "pm uninstall ${shellQuote(packageName)}"
                }

            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success && result.stdout.contains("Success")) {
                val details = if (keepData) "(keep data)" else ""
                val resultData =
                    AppOperationData(
                        operationType = "uninstall",
                        packageName = packageName,
                        success = true,
                        details = details
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Uninstallation failed", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error uninstalling app", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error uninstalling app: ${e.message}"
            )
        }
    }

    override suspend fun startApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value?.trim() ?: ""
        val activity = tool.parameters.find { it.name == "activity" }?.value?.trim() ?: ""
        val displayId = tool.parameters
            .find { it.name.equals("display", ignoreCase = true) || it.name == "display_id" }
            ?.value?.trim()?.toIntOrNull()
        val launchMode = try {
            PhoneAgentLaunchMode.parse(tool.parameters.find { it.name == "launch_mode" }?.value, hasTargetApp = true)
        } catch (e: IllegalArgumentException) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = e.message ?: "Invalid launch_mode",
            )
        }

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            // resume 模式下优先查找并原样切回后台已有任务，避免启动 Intent 触发 singleTask/Splash 重置页面。
            if (activity.isBlank() && launchMode == PhoneAgentLaunchMode.RESUME) {
                val runningTask = BackgroundAppTaskManager.findRunningTask(appContext, packageName)
                val existingTaskId = runningTask?.taskId
                if (existingTaskId != null && existingTaskId > 0) {
                    val resumed = if (displayId != null && displayId > 0) {
                        BackgroundAppTaskManager.moveExistingTaskToDisplay(existingTaskId, displayId)
                    } else {
                        BackgroundAppTaskManager.bringExistingTaskToFrontOnMain(existingTaskId, runningTask.displayId)
                    }
                    if (resumed) {
                        val details = buildString {
                            append("Resumed existing task #").append(existingTaskId)
                            runningTask.topActivity?.let { append(" (").append(it).append(')') }
                            if (displayId != null) append(" on display ").append(displayId)
                        }
                        AppLogger.d(TAG, "Zero-reset resumed $packageName: $details")
                        return ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = AppOperationData(
                                operationType = "resume",
                                packageName = packageName,
                                success = true,
                                details = details,
                            ),
                            error = "",
                        )
                    }
                }
            }

            val displayArg = if (displayId != null && displayId >= 0) "--display $displayId " else ""
            val command: String
            if (activity.isBlank()) {
                // 使用 am start 搭配 ACTION_MAIN + CATEGORY_LAUNCHER + FLAG_ACTIVITY_NEW_TASK（0x10000000），
                // 避免裸 `am start -n` 破坏后台任务栈把应用重置回首页；仅在 fresh 模式下添加 CLEAR_TASK。
                val resolveCmd = "cmd package resolve-activity --brief ${shellQuote(packageName)} 2>/dev/null | tail -n 1"
                val resolveResult = AndroidShellExecutor.executePrivilegedShellCommand(resolveCmd)

                if (resolveResult.success && resolveResult.stdout.isNotBlank()) {
                    val output = resolveResult.stdout.trim()
                    val lines = output.lines().filter { it.isNotBlank() && !it.startsWith("name=") }
                    val mainActivity = lines.lastOrNull()?.trim() ?: output.trim()
                    val component = if (mainActivity.contains('/')) mainActivity else "$packageName/$mainActivity"
                    val intentFlags = if (launchMode == PhoneAgentLaunchMode.FRESH) "0x10208000" else "0x10000000"
                    command = "am start ${displayArg}-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f $intentFlags -n ${shellQuote(component)}"
                    AppLogger.d(TAG, "Resolved main Activity for package $packageName (mode=${launchMode.wireValue})")
                } else {
                    return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Cannot resolve app main Activity. Please provide activity parameter or ensure app is properly installed. Package: $packageName"
                    )
                }
            } else {
                command = "am start ${displayArg}-n ${shellQuote("$packageName/$activity")}"
            }

            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success) {
                val details = buildString {
                    if (activity.isNotBlank()) append("Activity: $activity")
                    else append("mode=${launchMode.wireValue}")
                    if (displayId != null) append(", display=$displayId")
                }
                val resultData =
                    AppOperationData(
                        operationType = if (launchMode == PhoneAgentLaunchMode.FRESH) "start" else "resume",
                        packageName = packageName,
                        success = true,
                        details = details
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Failed to start app", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error starting app", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error starting app: ${e.message}"
            )
        }
    }

    override suspend fun stopApp(tool: AITool): ToolResult {
        val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""

        if (packageName.isBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Must provide package_name parameter"
            )
        }

        return try {
            val command = "am force-stop ${shellQuote(packageName)}"
            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success) {
                val resultData =
                    AppOperationData(
                        operationType = "stop",
                        packageName = packageName,
                        success = true
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Failed to stop app", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error stopping app", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error stopping app: ${e.message}"
            )
        }
    }

    override suspend fun getNotifications(tool: AITool): ToolResult {
        val limit = tool.parameters.find { it.name == "limit" }?.value?.toIntOrNull() ?: 10
        if (limit <= 0) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "limit must be a positive integer"
            )
        }
        val includeOngoing =
            tool.parameters.find { it.name == "include_ongoing" }?.value?.toBoolean() ?: false

        return try {
            val command =
                if (includeOngoing) {
                    "dumpsys notification --noredact | grep -E 'pkg=|text=' | head -${limit * 2}"
                } else {
                    "dumpsys notification --noredact | grep -v 'ongoing' | grep -E 'pkg=|text=' | head -${limit * 2}"
                }

            val result = AndroidShellExecutor.executePrivilegedShellCommand(command)

            if (result.success) {
                val lines = result.stdout.split("\n")
                val notifications = mutableListOf<NotificationData.Notification>()

                var currentPackage = ""
                var currentText = ""

                for (line in lines) {
                    when {
                        line.contains("pkg=") -> {
                            if (currentPackage.isNotEmpty() && currentText.isNotEmpty()) {
                                notifications.add(
                                    NotificationData.Notification(
                                        packageName = currentPackage,
                                        text = currentText,
                                        timestamp = System.currentTimeMillis()
                                    )
                                )
                                currentText = ""
                            }
                            
                            val pkgMatch = Regex("pkg=(\\S+)").find(line)
                            currentPackage = pkgMatch?.groupValues?.getOrNull(1) ?: ""
                        }
                        line.contains("text=") -> {
                            val textMatch = Regex("text=(.+)").find(line)
                            currentText = textMatch?.groupValues?.getOrNull(1) ?: ""
                        }
                    }
                }
                
                if (currentPackage.isNotEmpty() && currentText.isNotEmpty()) {
                    notifications.add(
                        NotificationData.Notification(
                            packageName = currentPackage,
                            text = currentText,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }

                val resultData =
                    NotificationData(
                        notifications = notifications,
                        timestamp = System.currentTimeMillis()
                    )

                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = resultData,
                    error = ""
                )
            } else {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = commandFailure("Failed to get notifications", result)
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error getting notifications", e)
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Error getting notifications: ${e.message}"
            )
        }
    }
}
