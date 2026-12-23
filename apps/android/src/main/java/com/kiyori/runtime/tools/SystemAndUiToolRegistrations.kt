package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.SleepResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.integrations.tasker.triggerAIAgentAction
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.runtime.tools.builtin.standard.StandardSystemOperationTools
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.flow

internal fun ToolRegistrationContext.registerSystemAndUiTools() {
    // 不在提示词加入的工具
    handler.registerSuspendTool(
            name = "execute_shell",
            descriptionGenerator = { tool ->
                val command = tool.parameters.find { it.name == "command" }?.value ?: ""
                s(R.string.toolreg_execute_shell_desc, command)
            },
            executor = { tool ->
                val adbTool = ToolGetter.getShellToolExecutor(context)
                adbTool.invokeSuspend(tool)
            }
    )

    handler.registerTool(
            name = "close_all_virtual_displays",
            descriptionGenerator = { _ -> s(R.string.toolreg_close_all_virtual_displays_desc) },
            executor = { tool ->
                try {
                    VirtualDisplayOverlay.hideAll()
                    ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = StringResultData("OK")
                    )
                } catch (e: Exception) {
                    ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = e.message
                    )
                }
            }
    )

    listOf("environment_list", "environment_check", "environment_plan", "environment_status", "environment_open").forEach { operation ->
        handler.registerSuspendTool(
            name = operation,
            descriptionGenerator = { operation },
            executor = { tool ->
                try {
                    val access = com.ai.assistance.operit.terminal.ui.EnvironmentAccess(
                        context, com.kiyori.integration.ai.KiyoriEnvironmentCatalog.categories
                    )
                    val components = tool.parameters.firstOrNull { it.name == "components" }?.value.orEmpty()
                    val category = tool.parameters.firstOrNull { it.name == "category" }?.value.orEmpty()
                    val request = access.request(components.split(',').filter { it.isNotBlank() }.toSet(), category)
                    val data = if (operation == "environment_open") {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                            com.kiyori.app.ai.navigation.AppRouterGateway.navigate(
                                "native.environment_setup", mapOf("category" to request.category,
                                    "components" to request.components.joinToString(","))
                            )
                        }
                        org.json.JSONObject().put("executed", false).put("confirmation_required", true)
                    } else access.query(operation, request)
                    ToolResult(toolName = tool.name, success = true, result = StringResultData(data.toString()))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                        error = failure.message ?: "无法读取环境状态")
                }
            }
        )
    }

    // 终端命令执行工具 - 一次性收集输出
    handler.registerSuspendTool(
            name = "create_terminal_session",
            descriptionGenerator = { tool ->
                val sessionName = tool.parameters.find { it.name == "session_name" }?.value
                val displayName = sessionName ?: s(R.string.toolreg_unnamed)
                s(R.string.toolreg_create_terminal_session_desc, displayName)
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.createOrGetSessionSuspend(tool)
            }
    )

    handler.registerSuspendTool(
            name = "execute_in_terminal_session",
            descriptionGenerator = { tool ->
                val command = tool.parameters.find { it.name == "command" }?.value ?: ""
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value
                s(R.string.toolreg_execute_in_terminal_session_desc, sessionId ?: "", command)
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.executeCommandInSessionSuspend(tool)
            }
    )

    handler.registerTool(
            name = "execute_in_terminal_session_streaming",
            descriptionGenerator = { tool ->
                val command = tool.parameters.find { it.name == "command" }?.value ?: ""
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value
                s(R.string.toolreg_execute_in_terminal_session_desc, sessionId ?: "", command)
            },
            executor =
                    object : ToolExecutor {
                        override fun invoke(tool: AITool): ToolResult {
                            val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                            return terminalTool.executeCommandInSession(tool)
                        }

                        override fun invokeAndStream(
                                tool: AITool
                        ): kotlinx.coroutines.flow.Flow<ToolResult> {
                            val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                            return terminalTool.executeCommandInSessionStream(tool)
                        }
                    }
    )

    handler.registerSuspendTool(
            name = "execute_hidden_terminal_command",
            descriptionGenerator = { tool ->
                val command = tool.parameters.find { it.name == "command" }?.value ?: ""
                val executorKey =
                        tool.parameters.find { it.name == "executor_key" }?.value ?: "default"
                s(R.string.toolreg_execute_hidden_terminal_command_desc, executorKey, command)
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.executeHiddenCommandSuspend(tool)
            }
    )

    handler.registerSuspendTool(
            name = "close_terminal_session",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value
                s(R.string.toolreg_close_terminal_session_desc, sessionId ?: "")
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.closeSessionSuspend(tool)
            }
    )

    handler.registerSuspendTool(
            name = "input_in_terminal_session",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value
                val control = tool.parameters.find { it.name == "control" }?.value ?: "-"
                s(R.string.toolreg_input_in_terminal_session_desc, sessionId ?: "", control)
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.inputInSessionSuspend(tool)
            }
    )

    handler.registerSuspendTool(
            name = "get_terminal_session_screen",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                s(R.string.toolreg_get_terminal_session_screen_desc, sessionId)
            },
            executor = { tool ->
                val terminalTool = ToolGetter.getTerminalCommandExecutor(context)
                terminalTool.getSessionScreenSuspend(tool)
            }
    )

    // 休眠工具
    handler.registerSuspendTool(
            name = "sleep",
            descriptionGenerator = { tool ->
                val durationMs =
                        tool.parameters.find { it.name == "duration_ms" }?.value?.toIntOrNull()
                                ?: 1000
                s(R.string.toolreg_sleep_desc, durationMs)
            },
            executor = { tool ->
                val durationMs =
                        tool.parameters.find { it.name == "duration_ms" }?.value?.toIntOrNull()
                                ?: 1000

                val safeDuration = durationMs.coerceAtLeast(0)

                delay(safeDuration.toLong())

                ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = SleepResultData(
                                requestedMs = durationMs,
                                sleptMs = safeDuration
                        )
                )
            }
    )

    // Intent工具
    handler.registerSuspendTool(
            name = "execute_intent",
            descriptionGenerator = { tool ->
                val action = tool.parameters.find { it.name == "action" }?.value
                val packageName = tool.parameters.find { it.name == "package" }?.value
                val component = tool.parameters.find { it.name == "component" }?.value
                val type = tool.parameters.find { it.name == "type" }?.value ?: "activity"

                when {
                    !component.isNullOrBlank() ->
                            s(R.string.toolreg_execute_intent_component_desc, component, type)
                    !packageName.isNullOrBlank() && !action.isNullOrBlank() ->
                            s(
                                    R.string.toolreg_execute_intent_action_package_desc,
                                    action,
                                    packageName,
                                    type
                            )
                    !action.isNullOrBlank() -> s(R.string.toolreg_execute_intent_action_desc, action, type)
                    else -> s(R.string.toolreg_execute_android_intent_desc, type)
                }
            },
            executor = { tool ->
                val intentTool = ToolGetter.getIntentToolExecutor(context)
                intentTool.invoke(tool)
            }
    )

    handler.registerSuspendTool(
            name = "send_broadcast",
            descriptionGenerator = { tool ->
                val action = tool.parameters.find { it.name == "action" }?.value
                val preview = action?.takeIf { it.isNotBlank() } ?: "(no action)"
                "Send broadcast: $preview"
            },
            executor = { tool ->
                val sendBroadcastTool = ToolGetter.getSendBroadcastToolExecutor(context)
                sendBroadcastTool.invoke(tool)
            }
    )

    // 设备信息工具
    handler.registerTool(
            name = "device_info",
            descriptionGenerator = { _ -> s(R.string.toolreg_device_info_desc) },
            executor = { tool ->
                val deviceInfoTool = ToolGetter.getDeviceInfoToolExecutor(context)
                deviceInfoTool.invoke(tool)
            }
    )
    
    // Tasker事件触发工具
    handler.registerTool(
            name = "trigger_tasker_event",
            descriptionGenerator = { tool ->
                val taskType = tool.parameters.find { it.name == "task_type" }?.value ?: ""
                val args = tool.parameters.filter { it.name.startsWith("arg1") }.joinToString(",")
                s(R.string.toolreg_trigger_tasker_event_desc, taskType, args)
            },
            executor = { tool ->
                val params = tool.parameters.associate { it.name to it.value }
                val taskType = params["task_type"]
                if (taskType.isNullOrBlank()) {
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = s(R.string.toolreg_missing_required_param, "task_type")
                    )
                } else {
                    val args = params.filterKeys { it != "task_type" }
                    try {
                        context.triggerAIAgentAction(
                            taskType,
                            args
                        )
                        ToolResult(
                            toolName = tool.name,
                            success = true,
                            result =
                                    StringResultData(
                                            s(R.string.toolreg_tasker_event_triggered_result, taskType)
                                    )
                        )
                    } catch (e: Exception) {
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error =
                                    s(
                                            R.string.toolreg_failed_trigger_tasker_event,
                                            e.message ?: ""
                                    )
                        )
                    }
                }
            }
    )

    
    // UI自动化工具
    // 用户切换执行方式后，下次调用重新解析；不能把注册时的标准控制器缓存到整个进程生命周期。
    fun uiTools() = ToolGetter.getUITools(context)

    // 点击元素
    handler.registerSuspendTool(
            name = "click_element",
            descriptionGenerator = { tool ->
                val resourceId = tool.parameters.find { it.name == "resourceId" }?.value
                val className = tool.parameters.find { it.name == "className" }?.value
                val bounds = tool.parameters.find { it.name == "bounds" }?.value
                val index = tool.parameters.find { it.name == "index" }?.value ?: "0"
                val indexSuffix =
                        if (index != "0") {
                            s(R.string.toolreg_index_suffix, index)
                        } else {
                            ""
                        }

                when {
                    resourceId != null ->
                            s(R.string.toolreg_click_element_resourceid_desc, resourceId, indexSuffix)
                    className != null ->
                            s(R.string.toolreg_click_element_classname_desc, className, indexSuffix)
                    bounds != null -> s(R.string.toolreg_click_element_bounds_desc, bounds)
                    else -> s(R.string.toolreg_click_element_desc)
                }
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().clickElement(it) }
            }
    )

    // 点击屏幕坐标
    handler.registerSuspendTool(
            name = "tap",
            descriptionGenerator = { tool ->
                val x = tool.parameters.find { it.name == "x" }?.value ?: "?"
                val y = tool.parameters.find { it.name == "y" }?.value ?: "?"
                s(R.string.toolreg_tap_desc, x, y)
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().tap(it) }
            }
    )

    handler.registerSuspendTool(
            name = "long_press",
            descriptionGenerator = { tool ->
                val x = tool.parameters.find { it.name == "x" }?.value ?: "?"
                val y = tool.parameters.find { it.name == "y" }?.value ?: "?"
                s(R.string.toolreg_long_press_desc, x, y)
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().longPress(it) }
            }
    )


    // Resolve the system-operation owner at invocation time. Shizuku may be granted after the
    // application has registered its tools; retaining this object would keep the old Standard
    // implementation and continue issuing calls under the application UID.
    fun currentSystemOperationTools(): StandardSystemOperationTools =
        ToolGetter.getSystemOperationTools(context)

    handler.registerSuspendTool(
            name = "toast",
            executor = { tool ->
                currentSystemOperationTools().toast(tool)
            }
    )

    handler.registerSuspendTool(
            name = "send_notification",
            executor = { tool ->
                currentSystemOperationTools().sendNotification(tool)
            }
    )

    // 修改系统设置
    handler.registerSuspendTool(
            name = "modify_system_setting",
            descriptionGenerator = { tool ->
                val key = tool.parameters.find { it.name == "key" }?.value ?: ""
                val value = tool.parameters.find { it.name == "value" }?.value ?: ""
                s(R.string.toolreg_modify_system_setting_desc, key, value)
            },
            executor = { tool ->
                currentSystemOperationTools().modifySystemSetting(tool)
            }
    )

    // 获取系统设置
    handler.registerSuspendTool(
            name = "get_system_setting",
            descriptionGenerator = { tool ->
                val key = tool.parameters.find { it.name == "key" }?.value ?: ""
                s(R.string.toolreg_get_system_setting_desc, key)
            },
            executor = { tool ->
                currentSystemOperationTools().getSystemSetting(tool)
            }
    )

    // 控制手电筒（CameraManager 标准硬件接口）
    handler.registerSuspendTool(
            name = "control_flashlight",
            executor = { tool ->
                currentSystemOperationTools().controlFlashlight(tool)
            }
    )

    // 控制设备音量（AudioManager 标准系统接口）
    handler.registerSuspendTool(
            name = "control_volume",
            executor = { tool ->
                currentSystemOperationTools().controlVolume(tool)
            }
    )

    // 读取/调节屏幕亮度
    handler.registerSuspendTool(
            name = "control_brightness",
            executor = { tool ->
                currentSystemOperationTools().controlBrightness(tool)
            }
    )

    // IANA 时区与夏令时精确换算（java.time.ZoneId / ZoneRules）
    handler.registerSuspendTool(
            name = "convert_timezone",
            executor = { tool ->
                currentSystemOperationTools().convertTimezone(tool)
            }
    )

    // 安装应用
    handler.registerSuspendTool(
            name = "install_app",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                s(R.string.toolreg_install_app_desc, path)
            },
            executor = { tool ->
                currentSystemOperationTools().installApp(tool)
            }
    )

    // 卸载应用
    handler.registerSuspendTool(
            name = "uninstall_app",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                s(R.string.toolreg_uninstall_app_desc, packageName)
            },
            executor = { tool ->
                currentSystemOperationTools().uninstallApp(tool)
            }
    )

    // 获取已安装应用列表
    handler.registerSuspendTool(
            name = "list_installed_apps",
            descriptionGenerator = { _ -> s(R.string.toolreg_list_installed_apps_desc) },
            executor = { tool ->
                currentSystemOperationTools().listInstalledApps(tool)
            }
    )

    // 获取近期后台应用列表
    handler.registerSuspendTool(
            name = "list_recent_apps",
            descriptionGenerator = { _ -> "获取近期后台应用列表" },
            executor = { tool ->
                currentSystemOperationTools().listRecentApps(tool)
            }
    )

    // 启动应用
    handler.registerSuspendTool(
            name = "start_app",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                s(R.string.toolreg_start_app_desc, packageName)
            },
            executor = { tool ->
                currentSystemOperationTools().startApp(tool)
            }
    )

    // 停止应用
    handler.registerSuspendTool(
            name = "stop_app",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                s(R.string.toolreg_stop_app_desc, packageName)
            },
            executor = { tool ->
                currentSystemOperationTools().stopApp(tool)
            }
    )

    // 获取设备通知
    handler.registerSuspendTool(
            name = "get_notifications",
            descriptionGenerator = { tool ->
                val limit = tool.parameters.find { it.name == "limit" }?.value ?: "10"
                val includeOngoing =
                        tool.parameters.find { it.name == "include_ongoing" }?.value == "true"

                if (includeOngoing) {
                    s(R.string.toolreg_get_notifications_desc_with_ongoing, limit)
                } else {
                    s(R.string.toolreg_get_notifications_desc, limit)
                }
            },
            executor = { tool ->
                currentSystemOperationTools().getNotifications(tool)
            }
    )

    // 获取应用使用时长
    handler.registerSuspendTool(
            name = "get_app_usage_time",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value.orEmpty()
                val sinceHours = tool.parameters.find { it.name == "since_hours" }?.value ?: "24"
                if (packageName.isNotBlank()) {
                    "Get app usage time for $packageName in the last ${sinceHours} hours"
                } else {
                    "Get app usage time ranking in the last ${sinceHours} hours"
                }
            },
            executor = { tool ->
                currentSystemOperationTools().getAppUsageTime(tool)
            }
    )

    // 获取设备位置
    handler.registerSuspendTool(
            name = "get_device_location",
            descriptionGenerator = { tool ->
                val highAccuracy =
                        tool.parameters.find { it.name == "high_accuracy" }?.value == "true"
                if (highAccuracy) {
                    s(R.string.toolreg_get_device_location_high_accuracy_desc)
                } else {
                    s(R.string.toolreg_get_device_location_desc)
                }
            },
            executor = { tool ->
                currentSystemOperationTools().getDeviceLocation(tool)
            }
    )

    handler.registerSuspendTool(
            name = "request_bluetooth_permission",
            descriptionGenerator = { _ -> "Request Bluetooth nearby devices permission" },
            executor = { tool ->
                currentSystemOperationTools().requestBluetoothPermission(tool)
            }
    )

    handler.registerSuspendTool(
            name = "get_bluetooth_state",
            descriptionGenerator = { _ -> "Get Bluetooth adapter state" },
            executor = { tool ->
                currentSystemOperationTools().getBluetoothState(tool)
            }
    )

    handler.registerSuspendTool(
            name = "request_enable_bluetooth",
            descriptionGenerator = { _ -> "Open the system dialog to enable Bluetooth" },
            executor = { tool ->
                currentSystemOperationTools().requestEnableBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "list_bluetooth_bonded_devices",
            descriptionGenerator = { _ -> "List bonded Bluetooth devices" },
            executor = { tool ->
                currentSystemOperationTools().listBluetoothBondedDevices(tool)
            }
    )

    handler.registerSuspendTool(
            name = "scan_bluetooth_devices",
            descriptionGenerator = { _ -> "Scan nearby Bluetooth classic and BLE devices" },
            executor = { tool ->
                currentSystemOperationTools().scanBluetoothDevices(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_connect",
            descriptionGenerator = { tool ->
                val address = tool.parameters.find { it.name == "address" }?.value ?: ""
                "Connect to Bluetooth classic device $address"
            },
            executor = { tool ->
                currentSystemOperationTools().connectBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_listen",
            descriptionGenerator = { _ -> "Listen for an incoming Bluetooth classic connection" },
            executor = { tool ->
                currentSystemOperationTools().listenBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_accept",
            descriptionGenerator = { tool ->
                val listenerId = tool.parameters.find { it.name == "listener_session_id" }?.value ?: ""
                "Accept an incoming Bluetooth classic connection from listener $listenerId"
            },
            executor = { tool ->
                currentSystemOperationTools().acceptBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_send",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Send data to Bluetooth session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().sendBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_read",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Read data from Bluetooth session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().readBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_send_and_read",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Send data and read response from Bluetooth session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().sendAndReadBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_close",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Close Bluetooth session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().closeBluetooth(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_connect",
            descriptionGenerator = { tool ->
                val address = tool.parameters.find { it.name == "address" }?.value ?: ""
                "Connect to BLE device $address"
            },
            executor = { tool ->
                currentSystemOperationTools().connectBle(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_discover_services",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Discover BLE services for session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().discoverBleServices(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_read_characteristic",
            descriptionGenerator = { tool ->
                val characteristicUuid = tool.parameters.find { it.name == "characteristic_uuid" }?.value ?: ""
                "Read BLE characteristic $characteristicUuid"
            },
            executor = { tool ->
                currentSystemOperationTools().readBleCharacteristic(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_write_characteristic",
            descriptionGenerator = { tool ->
                val characteristicUuid = tool.parameters.find { it.name == "characteristic_uuid" }?.value ?: ""
                "Write BLE characteristic $characteristicUuid"
            },
            executor = { tool ->
                currentSystemOperationTools().writeBleCharacteristic(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_write_and_read_characteristic",
            descriptionGenerator = { tool ->
                val writeCharacteristicUuid = tool.parameters.find { it.name == "write_characteristic_uuid" }?.value ?: ""
                val readCharacteristicUuid = tool.parameters.find { it.name == "read_characteristic_uuid" }?.value ?: ""
                "Write BLE characteristic $writeCharacteristicUuid and read $readCharacteristicUuid"
            },
            executor = { tool ->
                currentSystemOperationTools().writeAndReadBleCharacteristic(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_subscribe_characteristic",
            descriptionGenerator = { tool ->
                val characteristicUuid = tool.parameters.find { it.name == "characteristic_uuid" }?.value ?: ""
                "Subscribe BLE characteristic $characteristicUuid"
            },
            executor = { tool ->
                currentSystemOperationTools().subscribeBleCharacteristic(tool)
            }
    )

    handler.registerSuspendTool(
            name = "bluetooth_ble_read_notifications",
            descriptionGenerator = { tool ->
                val sessionId = tool.parameters.find { it.name == "session_id" }?.value ?: ""
                "Read BLE notifications from session $sessionId"
            },
            executor = { tool ->
                currentSystemOperationTools().readBleNotifications(tool)
            }
    )

    // 获取当前页面/窗口信息
    handler.registerSuspendTool(
            name = "get_page_info",
            descriptionGenerator = { _ -> s(R.string.toolreg_get_page_info_desc) },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().getPageInfo(it) }
            }
    )

    handler.registerSuspendTool(
            name = "capture_screenshot",
            descriptionGenerator = { _ -> s(R.string.toolreg_capture_screenshot_desc) },
            executor = { tool ->
                executeUiToolWithVisibility(
                    tool = tool,
                    showStatusIndicator = false,
                    delayMs = 200
                ) { t ->
                    val (path, _) = uiTools().captureScreenshot(t)
                    if (path.isNullOrBlank()) {
                        ToolResult(toolName = t.name, success = false, result = StringResultData(""), error = "Screenshot failed")
                    } else {
                        ToolResult(toolName = t.name, success = true, result = StringResultData(path), error = null)
                    }
                }
            }
    )

    handler.registerSuspendTool(
            name = "run_ui_subagent",
            descriptionGenerator = { tool ->
                val intent = tool.parameters.find { it.name == "intent" }?.value ?: ""
                val maxSteps = tool.parameters.find { it.name == "max_steps" }?.value ?: "20"
                val agentId = tool.parameters.find { it.name == "agent_id" }?.value
                buildString {
                    append(s(R.string.toolreg_run_ui_subagent_desc, intent, maxSteps))
                    if (!agentId.isNullOrBlank()) {
                        append(s(R.string.toolreg_agent_id_suffix, agentId))
                    }
                    append(s(R.string.toolreg_run_ui_subagent_hint))
                }
            },
            executor = { tool ->
                // 流式路径继承调用上下文；同步入口由 SuspendToolExecutor 负责跨线程透传。
                val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
                ToolExecutionManager.withToolRuntimeContext(runtimeContext) {
                    uiTools().runUiSubAgent(tool)
                }
            }
    )

    // 在输入框中设置文本
    handler.registerSuspendTool(
            name = "set_input_text",
            descriptionGenerator = { tool ->
                val text = tool.parameters.find { it.name == "text" }?.value ?: ""
                s(R.string.toolreg_set_input_text_desc, text)
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().setInputText(it) }
            }
    )

    // 按下特定按键
    handler.registerSuspendTool(
            name = "press_key",
            descriptionGenerator = { tool ->
                val keyCode = tool.parameters.find { it.name == "key_code" }?.value ?: ""
                s(R.string.toolreg_press_key_desc, keyCode)
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().pressKey(it) }
            }
    )

    // 执行滑动手势
    handler.registerSuspendTool(
            name = "swipe",
            descriptionGenerator = { tool ->
                val startX = tool.parameters.find { it.name == "start_x" }?.value ?: "?"
                val startY = tool.parameters.find { it.name == "start_y" }?.value ?: "?"
                val endX = tool.parameters.find { it.name == "end_x" }?.value ?: "?"
                val endY = tool.parameters.find { it.name == "end_y" }?.value ?: "?"
                s(R.string.toolreg_swipe_desc, startX, startY, endX, endY)
            },
            executor = { tool ->
                executeUiToolWithVisibility(tool) { uiTools().swipe(it) }
            }
    )

}
