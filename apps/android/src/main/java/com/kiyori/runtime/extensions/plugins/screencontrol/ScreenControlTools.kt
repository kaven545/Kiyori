package com.kiyori.runtime.extensions.plugins.screencontrol

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.util.ImageOutputFormat
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.ImageRegistrationOptions
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.runtime.tools.builtin.standard.StandardUITools
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * AI 控屏原生工具执行器（纯 Kotlin 零 QuickJS 中转，直连 PhoneAgent + VirtualDisplayRegistry）。
 */
internal object ScreenControlTools {

    private fun AITool.param(name: String): String? =
        parameters.find { it.name == name }?.value?.trim()?.takeIf { it.isNotEmpty() }

    private fun AITool.rawParam(name: String): String? =
        parameters.find { it.name == name }?.value

    internal data class ResolvedRunRouting(
        val virtualScreen: Boolean,
        val agentId: String?,
        val error: String? = null,
    )

    internal fun resolveRunRouting(
        rawMode: String?,
        rawAgentId: String?,
        virtualDisplayEnabled: Boolean,
        targetPackageHint: String? = null,
        reuseResolver: (String, String?) -> String = VirtualDisplayRegistry::findReusableAgentId,
    ): ResolvedRunRouting {
        val mode = rawMode?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        if (rawAgentId != null && rawAgentId.trim().isEmpty()) {
            return ResolvedRunRouting(
                virtualScreen = false,
                agentId = null,
                error = "TARGET_CONFLICT: agent_id 不能为空白字符串。",
            )
        }
        val trimmedAgent = rawAgentId?.trim()

        val wantsSmallWindow = when (mode) {
            "small_window", "virtual", "virtual_screen", "pip" -> true
            "main_screen", "primary", "main" -> false
            null -> when {
                trimmedAgent == "default" -> false
                trimmedAgent != null -> true
                else -> virtualDisplayEnabled
            }
            else -> return ResolvedRunRouting(
                virtualScreen = false,
                agentId = null,
                error = "TARGET_CONFLICT: mode 仅支持 \"small_window\" 或 \"main_screen\"，收到: $rawMode",
            )
        }

        if (wantsSmallWindow && trimmedAgent == "default") {
            return ResolvedRunRouting(
                virtualScreen = true,
                agentId = null,
                error = "TARGET_CONFLICT: 不能同时指定 mode=\"small_window\" 与 agent_id=\"default\"（主屏）。",
            )
        }
        if (!wantsSmallWindow && trimmedAgent != null && trimmedAgent != "default") {
            return ResolvedRunRouting(
                virtualScreen = false,
                agentId = null,
                error = "TARGET_CONFLICT: 不能同时指定 mode=\"main_screen\" 与自定义小窗 agent_id=\"$trimmedAgent\"。",
            )
        }

        val effectiveAgentId = if (wantsSmallWindow) {
            val baseId = trimmedAgent ?: "virtual_default"
            reuseResolver(baseId, targetPackageHint)
        } else {
            "default"
        }
        return ResolvedRunRouting(
            virtualScreen = wantsSmallWindow,
            agentId = effectiveAgentId,
        )
    }

    suspend fun executeRun(context: Context, tool: AITool): ToolResult {
        val intent = tool.param("intent")
            ?: return ToolResult(tool.name, false, StringResultData(""), "缺少必填参数 intent（完整应用内任务目标）")
        val targetApp = tool.param("target_app")
        val launchMode = tool.param("launch_mode")
        val maxSteps = tool.param("max_steps")
        val rawMode = tool.rawParam("mode")
        val rawAgentId = tool.rawParam("agent_id")

        val virtualEnabled = runCatching {
            DisplayPreferencesManager.getInstance(context).isExperimentalVirtualDisplayEnabled()
        }.getOrDefault(true)

        // 先尝试本地解析目标包名用于智能复用用户已手动打开的同应用小窗
        val resolvedPkgHint = targetApp?.takeIf { !it.equals("previous", ignoreCase = true) }?.let { raw ->
            resolveTargetPackage(context, raw)?.first
        }

        val routing = resolveRunRouting(
            rawMode = rawMode,
            rawAgentId = rawAgentId,
            virtualDisplayEnabled = virtualEnabled,
            targetPackageHint = resolvedPkgHint,
        )
        if (routing.error != null) {
            return ToolResult(tool.name, false, StringResultData(""), routing.error)
        }

        val forwardParams = mutableListOf(
            ToolParameter("intent", intent),
            ToolParameter("virtual_screen", routing.virtualScreen.toString()),
        )
        routing.agentId?.let { forwardParams += ToolParameter("agent_id", it) }
        if (!targetApp.isNullOrBlank()) {
            forwardParams += ToolParameter("target_app", targetApp)
        }
        if (!launchMode.isNullOrBlank()) {
            forwardParams += ToolParameter("launch_mode", launchMode)
        }
        if (!maxSteps.isNullOrBlank()) {
            forwardParams += ToolParameter("max_steps", maxSteps)
        }

        val forwardTool = AITool(name = tool.name, parameters = forwardParams)
        val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
        return ToolExecutionManager.withToolRuntimeContext(runtimeContext) {
            ToolGetter.getUITools(context).runUiSubAgent(forwardTool)
        }
    }

    suspend fun executeWindow(context: Context, tool: AITool): ToolResult {
        val action = tool.param("action")?.lowercase(Locale.US)
            ?: return ToolResult(tool.name, false, StringResultData(""), "缺少必填参数 action")

        return when (action) {
            "list" -> {
                val displays = VirtualDisplayRegistry.displays.value
                val sessions = PhoneAutomationCoordinator.sessions.value
                val shizuku = runCatching { ShizukuAuthorizer.getStatusSnapshot() }.getOrNull()
                val shizukuReady = shizuku != null && shizuku.serviceRunning && shizuku.binderAlive && shizuku.permissionGranted
                val rootReady = runCatching { RootAuthorizer.hasRootAccess.value }.getOrDefault(false)
                val a11yReady = runCatching { UIHierarchyManager.isServiceConnected() }.getOrDefault(false)
                val overlayReady = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(true)
                val payload = JSONObject().apply {
                    put("active_small_windows", displays.size)
                    put("max_small_windows", VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS)
                    put("channels", JSONObject().apply {
                        put("small_window_ready", shizukuReady || rootReady)
                        put("shizuku_ready", shizukuReady)
                        put("root_ready", rootReady)
                        put("accessibility_ready", a11yReady)
                        put("overlay_ready", overlayReady)
                    })
                    put("windows", JSONArray().apply {
                        displays.forEach { d ->
                            val snap = d.activeRunId?.let { sessions[it] }
                            put(JSONObject().apply {
                                put("agent_id", d.agentId)
                                put("display_id", d.displayId)
                                put("app_label", d.displayTitle)
                                put("package_name", d.packageName.orEmpty())
                                put("focused", d.isFocusedFloating)
                                put("docked", d.isDocked)
                                put("busy", d.isBusy)
                                put("semantic_tree", d.supportsSemanticTree)
                                if (snap != null && snap.isActive) {
                                    put("steps", "${snap.executedSteps}/${snap.maxSteps}")
                                    put("status", snap.currentStatusText)
                                }
                            })
                        }
                    })
                }
                ToolResult(tool.name, true, StringResultData(payload.toString()))
            }

            "open" -> {
                val targetApp = tool.param("target_app")
                    ?: return ToolResult(tool.name, false, StringResultData(""), "action=\"open\" 需要提供 target_app（中文应用名或包名）")
                val resolved = resolveTargetPackage(context, targetApp)
                    ?: return ToolResult(tool.name, false, StringResultData(""), "未在已安装桌面应用中找到「$targetApp」")
                val (pkg, label) = resolved
                val targetAgent = tool.param("agent_id")
                val (ok, msg) = VirtualDisplayRegistry.launchAppInVirtualDisplaySuspend(
                    context = context,
                    packageName = pkg,
                    appLabel = label,
                    targetAgentId = targetAgent,
                )
                val created = VirtualDisplayRegistry.displays.value.lastOrNull { it.packageName == pkg }
                val payload = JSONObject().apply {
                    put("success", ok)
                    put("message", msg)
                    put("package_name", pkg)
                    put("app_label", label)
                    created?.let {
                        put("agent_id", it.agentId)
                        put("display_id", it.displayId)
                    }
                }
                ToolResult(tool.name, ok, StringResultData(payload.toString()), if (ok) null else msg)
            }

            "focus" -> {
                val target = when (val res = resolveTargetWindowStrict(tool.param("agent_id"))) {
                    is WindowResolution.Resolved -> res.display
                    is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
                }
                VirtualDisplayRegistry.focusFloatingDisplay(context, target.agentId)
                ToolResult(tool.name, true, StringResultData("已展开小窗「${target.displayTitle}」(#${target.displayId})"))
            }

            "dock" -> {
                val target = when (val res = resolveTargetWindowStrict(tool.param("agent_id"))) {
                    is WindowResolution.Resolved -> res.display
                    is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
                }
                VirtualDisplayRegistry.dockDisplay(context, target.agentId)
                ToolResult(tool.name, true, StringResultData("已收起小窗「${target.displayTitle}」(#${target.displayId})"))
            }

            "move_to_main" -> {
                val target = when (val res = resolveTargetWindowStrict(tool.param("agent_id"))) {
                    is WindowResolution.Resolved -> res.display
                    is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
                }
                val (ok, msg) = suspendCancellableCoroutine<Pair<Boolean, String>> { cont ->
                    VirtualDisplayRegistry.moveDisplayToMainAndDestroy(context, target.agentId) { success, message ->
                        if (cont.isActive) cont.resume(success to message)
                    }
                }
                ToolResult(tool.name, ok, StringResultData(msg), if (ok) null else msg)
            }

            "close" -> {
                val target = when (val res = resolveTargetWindowStrict(tool.param("agent_id"))) {
                    is WindowResolution.Resolved -> res.display
                    is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
                }
                VirtualDisplayRegistry.destroyDisplay(context, target.agentId)
                ToolResult(tool.name, true, StringResultData("已关闭并销毁小窗「${target.displayTitle}」(#${target.displayId})"))
            }

            "close_all" -> {
                val count = VirtualDisplayRegistry.displays.value.size
                VirtualDisplayRegistry.destroyAllDisplays(context)
                ToolResult(tool.name, true, StringResultData("已关闭并销毁全部 $count 个小窗"))
            }

            else -> ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "不支持的 action=\"$action\"，可选：list / open / focus / dock / move_to_main / close / close_all",
            )
        }
    }

    suspend fun executeObserve(context: Context, tool: AITool): ToolResult {
        val target = tool.param("target")?.lowercase(Locale.US) ?: "main_screen"
        val includeScreenshot = tool.param("include_screenshot")?.equals("true", ignoreCase = true) == true
        val detail = tool.param("detail") ?: "summary"

        if (target == "small_window" || target == "virtual") {
            val win = when (val res = resolveTargetWindowStrict(tool.param("agent_id"))) {
                is WindowResolution.Resolved -> res.display
                is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
            }
            val v2 = ShowerController.getV2Client(win.agentId)
                ?: return ToolResult(tool.name, false, StringResultData(""), "小窗 #${win.displayId} 当前未连接扩展观察通道")
            val obs = v2.observe(
                includeScreenshot = includeScreenshot,
                includeTree = true,
                maxImageBytes = 4 * 1024 * 1024,
                expectedGeometryRevision = 0L,
                deadlineUptimeMs = SystemClock.uptimeMillis() + 5_000L,
            ) ?: return ToolResult(tool.name, false, StringResultData(""), "观察小窗 #${win.displayId} 超时或连接中断")

            val imageLink = if (includeScreenshot && !obs.imageBase64.isNullOrBlank()) {
                withContext(Dispatchers.IO) {
                    val bytes = runCatching { Base64.decode(obs.imageBase64, Base64.DEFAULT) }.getOrNull()
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null) {
                        try {
                            val prefs = DisplayPreferencesManager.getInstance(context)
                            val fmt = prefs.getScreenshotFormat().uppercase(Locale.US)
                            val id = ImagePoolManager.addImageFromBitmap(
                                bitmap = bmp,
                                mimeType = if (bmp.hasAlpha()) "image/png" else "image/jpeg",
                                options = ImageRegistrationOptions(
                                    scalePercent = prefs.getScreenshotScalePercent().coerceIn(1, 100),
                                    outputFormat = if (fmt == "JPG" || fmt == "JPEG") ImageOutputFormat.JPEG else ImageOutputFormat.PNG,
                                    jpegQuality = prefs.getScreenshotQuality().coerceIn(1, 100),
                                    normalizeExif = true,
                                    maxLongEdge = 0,
                                ),
                            )
                            if (id == "error") null else "<link type=\"image\" id=\"$id\"></link>"
                        } finally {
                            bmp.recycle()
                        }
                    } else null
                }
            } else null

            val resultText = buildString {
                appendLine("Small Window #${obs.displayId} (agent_id=${win.agentId}, snapshot_id=${obs.snapshotId})")
                appendLine(
                    "Package: ${obs.packageName.ifBlank { win.packageName.orEmpty() }} | " +
                        "Size: ${obs.displayWidth}x${obs.displayHeight} | Quality: ${obs.evidenceQuality}" +
                        if (obs.pageKey.isNotBlank()) " | PageKey: ${obs.pageKey}" else "",
                )
                if (obs.treeAvailable && obs.nodeSummary.isNotBlank()) {
                    appendLine(obs.nodeSummary)
                } else {
                    appendLine("(语义树暂不可用，可传 include_screenshot=true 查看截图)")
                }
                if (!imageLink.isNullOrBlank()) {
                    appendLine("Screenshot: $imageLink")
                }
            }.trim()
            return ToolResult(tool.name, obs.ok, StringResultData(resultText), if (obs.ok) null else obs.diagnostic)
        }

        // 主屏只读观察
        val uiTools = ToolGetter.getUITools(context)
        val pageRes = uiTools.getPageInfo(
            AITool(
                name = "get_page_info",
                parameters = listOf(
                    ToolParameter("format", "xml"),
                    ToolParameter("detail", detail),
                ),
            ),
        )
        var screenshotLink: String? = null
        if (includeScreenshot) {
            val (path, _) = uiTools.captureScreenshot(AITool("capture_screenshot", emptyList()))
            if (!path.isNullOrBlank()) {
                val id = ImagePoolManager.addImage(path)
                if (id != "error") {
                    screenshotLink = "<link type=\"image\" id=\"$id\"></link>"
                }
            }
        }
        val combined = buildString {
            append(pageRes.result.toString())
            if (!screenshotLink.isNullOrBlank()) {
                appendLine()
                append("Screenshot: $screenshotLink")
            }
        }.trim()
        return ToolResult(tool.name, pageRes.success, StringResultData(combined), pageRes.error)
    }

    suspend fun executeAct(context: Context, tool: AITool): ToolResult {
        val action = tool.param("action")?.lowercase(Locale.US)
            ?: return ToolResult(tool.name, false, StringResultData(""), "缺少必填参数 action")

        val rawTarget = tool.param("target")?.lowercase(Locale.US)
        val requestedAgentId = tool.param("agent_id")
        if (rawTarget != null && rawTarget !in setOf("main_screen", "main", "small_window", "virtual")) {
            return ToolResult(tool.name, false, StringResultData(""), "TARGET_CONFLICT: target 仅支持 main_screen 或 small_window，收到: $rawTarget")
        }
        if ((rawTarget == "main_screen" || rawTarget == "main") && !requestedAgentId.isNullOrBlank() && requestedAgentId != "default") {
            return ToolResult(tool.name, false, StringResultData(""), "TARGET_CONFLICT: target=\"main_screen\" 不能同时指定小窗 agent_id=\"$requestedAgentId\"")
        }

        val isSmallWindowTarget = rawTarget == "small_window" || rawTarget == "virtual" ||
            (rawTarget == null && !requestedAgentId.isNullOrBlank() && requestedAgentId != "default")
        if (isSmallWindowTarget) {
            return executeSmallWindowAct(tool, action, requestedAgentId)
        }

        val uiTools = ToolGetter.getUITools(context)
        return when (action) {
            "click_element" -> {
                val params = mutableListOf<ToolParameter>()
                tool.param("text")?.let { params += ToolParameter("text", it) }
                tool.param("content_desc")?.let { params += ToolParameter("contentDesc", it) }
                tool.param("resource_id")?.let { params += ToolParameter("resourceId", it) }
                tool.param("bounds")?.let { params += ToolParameter("bounds", it) }
                tool.param("partial_match")?.let { params += ToolParameter("partialMatch", it) }
                uiTools.clickElement(AITool("click_element", params))
            }
            "tap" -> {
                val x = tool.param("x") ?: return ToolResult(tool.name, false, StringResultData(""), "tap 需要提供 x 和 y")
                val y = tool.param("y") ?: return ToolResult(tool.name, false, StringResultData(""), "tap 需要提供 x 和 y")
                uiTools.tap(AITool("tap", listOf(ToolParameter("x", x), ToolParameter("y", y))))
            }
            "double_tap" -> {
                val x = tool.param("x") ?: return ToolResult(tool.name, false, StringResultData(""), "double_tap 需要提供 x 和 y")
                val y = tool.param("y") ?: return ToolResult(tool.name, false, StringResultData(""), "double_tap 需要提供 x 和 y")
                val tapTool = AITool("tap", listOf(ToolParameter("x", x), ToolParameter("y", y)))
                val first = uiTools.tap(tapTool)
                if (!first.success) return first
                delay(120L)
                uiTools.tap(tapTool)
            }
            "long_press" -> {
                val x = tool.param("x") ?: return ToolResult(tool.name, false, StringResultData(""), "long_press 需要提供 x 和 y")
                val y = tool.param("y") ?: return ToolResult(tool.name, false, StringResultData(""), "long_press 需要提供 x 和 y")
                uiTools.longPress(AITool("long_press", listOf(ToolParameter("x", x), ToolParameter("y", y))))
            }
            "swipe" -> {
                val x = tool.param("x") ?: return ToolResult(tool.name, false, StringResultData(""), "swipe 需要提供 x, y, end_x, end_y")
                val y = tool.param("y") ?: return ToolResult(tool.name, false, StringResultData(""), "swipe 需要提供 x, y, end_x, end_y")
                val ex = tool.param("end_x") ?: return ToolResult(tool.name, false, StringResultData(""), "swipe 需要提供 x, y, end_x, end_y")
                val ey = tool.param("end_y") ?: return ToolResult(tool.name, false, StringResultData(""), "swipe 需要提供 x, y, end_x, end_y")
                val dur = tool.param("duration_ms") ?: "300"
                uiTools.swipe(
                    AITool(
                        "swipe",
                        listOf(
                            ToolParameter("start_x", x),
                            ToolParameter("start_y", y),
                            ToolParameter("end_x", ex),
                            ToolParameter("end_y", ey),
                            ToolParameter("duration", dur),
                        ),
                    ),
                )
            }
            "set_text" -> {
                val text = tool.rawParam("text")
                    ?: return ToolResult(tool.name, false, StringResultData(""), "set_text 需要提供 text")
                uiTools.setInputText(AITool("set_input_text", listOf(ToolParameter("text", text))))
            }
            "press_key" -> {
                val keyCode = tool.param("key_code")
                    ?: return ToolResult(tool.name, false, StringResultData(""), "press_key 需要提供 key_code")
                uiTools.pressKey(AITool("press_key", listOf(ToolParameter("key_code", keyCode))))
            }
            "wait" -> {
                val sec = tool.param("seconds")?.toDoubleOrNull() ?: 1.5
                if (!sec.isFinite() || sec < 0.0 || sec > 10.0) {
                    return ToolResult(tool.name, false, StringResultData(""), "seconds 必须为 0..10 之间的有限数值")
                }
                delay((sec * 1000.0).toLong())
                ToolResult(tool.name, true, StringResultData("已等待 ${sec} 秒"))
            }
            else -> ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "不支持的 action=\"$action\"",
            )
        }
    }

    private suspend fun executeSmallWindowAct(
        tool: AITool,
        action: String,
        requestedAgentId: String?,
    ): ToolResult {
        if (action == "wait") {
            val sec = tool.param("seconds")?.toDoubleOrNull() ?: 1.5
            if (!sec.isFinite() || sec < 0.0 || sec > 10.0) {
                return ToolResult(tool.name, false, StringResultData(""), "seconds 必须为 0..10 之间的有限数值")
            }
            delay((sec * 1000.0).toLong())
            return ToolResult(tool.name, true, StringResultData("已在小窗通道等待 ${sec} 秒"))
        }

        val win = when (val res = resolveTargetWindowStrict(requestedAgentId)) {
            is WindowResolution.Resolved -> res.display
            is WindowResolution.Error -> return ToolResult(tool.name, false, StringResultData(""), res.message)
        }
        val activeRun = com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator.findActiveRunForAgent(win.agentId)
        if (activeRun != null && activeRun.controlState == com.kiyori.runtime.tools.agent.session.ControlState.AI) {
            return ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "WINDOW_BUSY_BY_ACTIVE_RUN: 小窗「${win.displayTitle}」(#${win.displayId}) 正在执行 AI 控屏任务，拒绝并发单步注入。",
            )
        }
        val v2 = ShowerController.getV2Client(win.agentId)?.takeIf { it.isAlive() }
            ?: return ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "SMALL_WINDOW_CHANNEL_UNAVAILABLE: 小窗 #${win.displayId} 未连接扩展控制通道，已拒绝回退至主屏。",
            )

        val snapshotId = tool.param("snapshot_id").orEmpty()
        suspend fun sendV2(actionJson: JSONObject): ToolResult {
            val reqId = "act_${System.nanoTime()}"
            val ticket = JSONObject().apply {
                put("requestId", reqId)
                put("ownerKey", v2.boundOwnerKey)
                put("serverEpoch", v2.serverEpoch)
                put("controlEpoch", Long.MAX_VALUE / 4)
                put("expectedDisplayId", win.displayId)
                if (snapshotId.isNotBlank()) put("snapshotId", snapshotId)
                put("deadlineUptimeMs", SystemClock.uptimeMillis() + 6_000L)
            }
            val raw = v2.perform(ticket, actionJson)
                ?: return ToolResult(tool.name, false, StringResultData(""), "OUTCOME_UNKNOWN: 小窗 #${win.displayId} 通信中断，无法确认操作结果，已禁止重试。")
            val status = raw.optString("status", "OUTCOME_UNKNOWN")
            val ok = status == "ACCEPTED" || status == "EFFECT_OBSERVED"
            val msg = raw.optString("humanMessage", "status=$status")
            val reason = raw.optString("reasonCode").takeIf { it.isNotBlank() }
            val body = "Small Window #${win.displayId} (${win.agentId}) status=$status eventsSent=${raw.optInt("eventsSent", 0)} message=$msg" +
                (reason?.let { " reasonCode=$it" } ?: "")
            return ToolResult(tool.name, ok, StringResultData(body), if (ok) null else (reason ?: msg))
        }

        return when (action) {
            "click_element" -> {
                val nodeId = tool.param("node_id")
                    ?: return ToolResult(
                        tool.name,
                        false,
                        StringResultData(""),
                        "小窗 click_element 需要先调用 screen_control_observe(target=\"small_window\") 获取并传入 node_id 与 snapshot_id（拒绝隐式回退主屏）。",
                    )
                sendV2(JSONObject().apply {
                    put("action", "ClickNode")
                    put("nodeId", nodeId)
                })
            }
            "tap" -> {
                val x = tool.param("x")?.toDoubleOrNull()
                val y = tool.param("y")?.toDoubleOrNull()
                if (x == null || y == null || !x.isFinite() || !y.isFinite()) {
                    return ToolResult(tool.name, false, StringResultData(""), "tap 需要提供合法的有限数值 x 和 y")
                }
                sendV2(JSONObject().apply {
                    put("action", "Tap")
                    put("x", x)
                    put("y", y)
                })
            }
            "double_tap" -> {
                val x = tool.param("x")?.toDoubleOrNull()
                val y = tool.param("y")?.toDoubleOrNull()
                if (x == null || y == null || !x.isFinite() || !y.isFinite()) {
                    return ToolResult(tool.name, false, StringResultData(""), "double_tap 需要提供合法的有限数值 x 和 y")
                }
                val tapPayload = JSONObject().apply {
                    put("action", "Tap")
                    put("x", x)
                    put("y", y)
                }
                val first = sendV2(tapPayload)
                if (!first.success) return first
                delay(110L)
                sendV2(tapPayload)
            }
            "long_press" -> {
                val x = tool.param("x")?.toDoubleOrNull()
                val y = tool.param("y")?.toDoubleOrNull()
                val dur = tool.param("duration_ms")?.toLongOrNull() ?: 800L
                if (x == null || y == null || !x.isFinite() || !y.isFinite()) {
                    return ToolResult(tool.name, false, StringResultData(""), "long_press 需要提供合法的有限数值 x 和 y")
                }
                sendV2(JSONObject().apply {
                    put("action", "Long Press")
                    put("x", x)
                    put("y", y)
                    put("durationMs", dur)
                })
            }
            "swipe" -> {
                val x = tool.param("x")?.toDoubleOrNull()
                val y = tool.param("y")?.toDoubleOrNull()
                val ex = tool.param("end_x")?.toDoubleOrNull()
                val ey = tool.param("end_y")?.toDoubleOrNull()
                val dur = tool.param("duration_ms")?.toLongOrNull() ?: 320L
                if (x == null || y == null || ex == null || ey == null ||
                    !x.isFinite() || !y.isFinite() || !ex.isFinite() || !ey.isFinite()
                ) {
                    return ToolResult(tool.name, false, StringResultData(""), "swipe 需要提供合法的有限数值 x, y, end_x, end_y")
                }
                sendV2(JSONObject().apply {
                    put("action", "Swipe")
                    put("startX", x)
                    put("startY", y)
                    put("endX", ex)
                    put("endY", ey)
                    put("durationMs", dur)
                })
            }
            "set_text" -> {
                val text = tool.rawParam("text")
                    ?: return ToolResult(tool.name, false, StringResultData(""), "set_text 需要提供 text")
                val nodeId = tool.param("node_id")
                if (!nodeId.isNullOrBlank()) {
                    sendV2(JSONObject().apply {
                        put("action", "SetNodeText")
                        put("nodeId", nodeId)
                        put("text", text)
                        put("textMode", "replace")
                    })
                } else {
                    sendV2(JSONObject().apply {
                        put("action", "Type")
                        put("text", text)
                        put("textMode", "replace")
                    })
                }
            }
            "press_key" -> {
                val rawKey = tool.param("key_code")
                    ?: return ToolResult(tool.name, false, StringResultData(""), "press_key 需要提供 key_code")
                val code = parseAndroidKeyCode(rawKey)
                    ?: return ToolResult(tool.name, false, StringResultData(""), "无法识别的 key_code=\"$rawKey\"")
                if (code == android.view.KeyEvent.KEYCODE_HOME) {
                    return ToolResult(tool.name, false, StringResultData(""), "小窗隔离模式下禁止发送全局 KEYCODE_HOME。")
                }
                sendV2(JSONObject().apply {
                    put("action", if (code == android.view.KeyEvent.KEYCODE_BACK) "Back" else "Key")
                    put("keyCode", code)
                })
            }
            else -> ToolResult(tool.name, false, StringResultData(""), "小窗不支持单步动作 action=\"$action\"")
        }
    }

    private fun parseAndroidKeyCode(raw: String): Int? {
        val cleaned = raw.trim().uppercase(Locale.US)
        cleaned.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        val normalized = if (cleaned.startsWith("KEYCODE_")) cleaned else "KEYCODE_$cleaned"
        val fromSdk = android.view.KeyEvent.keyCodeFromString(normalized)
        return fromSdk.takeIf { it != android.view.KeyEvent.KEYCODE_UNKNOWN }
    }

    internal sealed interface WindowResolution {
        data class Resolved(val display: com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay) : WindowResolution
        data class Error(val reasonCode: String, val message: String) : WindowResolution
    }

    internal fun resolveTargetWindowStrict(
        requestedAgentId: String?,
        displays: List<com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay> = VirtualDisplayRegistry.displays.value,
    ): WindowResolution {
        if (!requestedAgentId.isNullOrBlank()) {
            val norm = VirtualDisplayRegistry.normalizeAgentId(requestedAgentId)
            val found = displays.firstOrNull { it.agentId == norm || it.agentId == requestedAgentId.trim() }
            return if (found != null) {
                WindowResolution.Resolved(found)
            } else {
                WindowResolution.Error(
                    "WINDOW_NOT_FOUND",
                    "未找到 agent_id=\"$requestedAgentId\" 的存活小窗，请先调用 screen_control_window(action=\"list\") 查看。",
                )
            }
        }
        if (displays.isEmpty()) {
            return WindowResolution.Error("NO_ACTIVE_WINDOW", "当前没有存活的小窗。")
        }
        if (displays.size == 1) {
            return WindowResolution.Resolved(displays.first())
        }
        val focused = displays.filter { it.isFocusedFloating }
        if (focused.size == 1) {
            return WindowResolution.Resolved(focused.first())
        }
        val candidates = displays.joinToString("；") { d ->
            "${d.agentId}(#${d.displayId}, ${d.displayTitle}, ${if (d.isDocked) "已收起" else "展开"})"
        }
        return WindowResolution.Error(
            "AMBIGUOUS_TARGET_WINDOW",
            "AMBIGUOUS_TARGET_WINDOW: 当前存在 ${displays.size} 个存活小窗且无唯一焦点窗口，禁止猜测目标，请显式传入 agent_id。候选：$candidates",
        )
    }

    private suspend fun resolveTargetPackage(context: Context, input: String): Pair<String, String>? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null
        val apps = VirtualDisplayAppCatalog.loadLaunchableApps(context)
        val byPkg = apps.firstOrNull { it.packageName.equals(cleaned, ignoreCase = true) }
        if (byPkg != null) return byPkg.packageName to byPkg.label
        val catalog = apps.associate { it.label to it.packageName }
        val matchedPkg = StandardUITools.resolveAppFromCatalog(cleaned, catalog)
        if (matchedPkg != null) {
            val matchedLabel = apps.firstOrNull { it.packageName == matchedPkg }?.label ?: cleaned
            return matchedPkg to matchedLabel
        }
        // 已是合法包名且可被系统启动
        if (cleaned.contains('.') && context.packageManager.getLaunchIntentForPackage(cleaned) != null) {
            val label = runCatching {
                val info = context.packageManager.getApplicationInfo(cleaned, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(cleaned)
            return cleaned to label
        }
        return null
    }
}
