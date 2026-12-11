package com.kiyori.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Xml
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.kiyori.platform.logging.KiyoriLogger
import java.io.StringWriter
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

data class AccessibilityUiEvent(
    val timestamp: Long,
    val type: Int,
    val packageName: String?,
    val className: String?,
)

data class AccessibilityObservation(
    val token: String,
    val windowId: Int,
    val packageName: String,
    val capturedAt: Long,
    val xml: String,
    val agentSummary: String,
)

/**
 * 系统是服务生命周期的唯一所有者；主应用只使用已连接实例，不自行启动或伪造授权。
 * 不覆盖 onBind，不暴露执行命令的跨应用 Binder。
 */
class KiyoriAccessibilityService : AccessibilityService() {
    private val guard = AccessibilitySnapshotGuard(SystemClock::uptimeMillis)
    private val nodes = mutableMapOf<String, AccessibilityNodeInfo>()
    private val nodeFingerprints = mutableMapOf<String, String?>()
    private val inputLock = Mutex()
    private var gestureInFlight = false
    private var currentObservation: AccessibilityObservation? = null
    private var lastUiChange = 0L
    private var activityName: String? = null
    private var activityWindowId = -1
    private var activityPackage: String? = null
    private var observedWindows = ""

    @Suppress("DEPRECATION")
    private fun displayBounds(): Rect {
        val manager = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) manager.maximumWindowMetrics.bounds else {
            val size = Point().also { manager.defaultDisplay.getRealSize(it) }
            Rect(0, 0, size.x, size.y)
        }
    }

    private fun windowSignature(): String = buildString {
        append(displayBounds())
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION || it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            .sortedBy { it.id }.forEach { window ->
                val bounds = Rect().also(window::getBoundsInScreen)
                append('|').append(window.id).append(':').append(window.type).append(':').append(bounds)
            }
    }

    @Suppress("DEPRECATION")
    private fun applicationRoot(): AccessibilityNodeInfo? {
        var active = rootInActiveWindow
        // active root 可来自任意逻辑显示，不能与默认显示截图混用。
        if (Build.VERSION.SDK_INT >= 30) {
            val metadata = active?.window
            val otherDisplay = metadata != null && metadata.displayId != Display.DEFAULT_DISPLAY
            metadata?.recycle()
            if (otherDisplay) { active?.recycle(); active = null }
        }
        val interactive = windows
        val activeWindow = interactive.firstOrNull { it.id == active?.windowId }
        // 输入法及自有聊天浮层不替代应用窗口。其他系统界面仍必须如实观察，不能越过它操作底层应用。
        if (active != null && activeWindow != null && activeWindow.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
            activeWindow.type != AccessibilityWindowInfo.TYPE_APPLICATION && active.packageName?.toString() != packageName) return active
        if (active != null && (interactive.isEmpty() ||
                (activeWindow?.type == AccessibilityWindowInfo.TYPE_APPLICATION && (activeWindow.isActive || activeWindow.isFocused)))) return active
        active?.recycle()
        return interactive.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .filter { Build.VERSION.SDK_INT < 30 || it.displayId == Display.DEFAULT_DISPLAY }
            .sortedWith(compareByDescending<AccessibilityWindowInfo> { it.isActive }
                .thenByDescending { it.isFocused }.thenByDescending { it.layer })
            .mapNotNull { it.root }.firstOrNull()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        guard.invalidate()
        connected.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // 本应用非焦点悬浮控件的显示/隐藏不属于被操作页面；避免操作提示自身使快照失效。
        if (event.packageName?.toString() == packageName) {
            val root = applicationRoot()
            val overlayEvent = root != null && root.packageName?.toString() != packageName
            @Suppress("DEPRECATION")
            root?.recycle()
            if (overlayEvent) return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && observedWindows == windowSignature()) return
        // 不保留系统借出的 AccessibilityEvent/节点，也不把屏幕正文写入事件、日志或审计。
        if (event.eventType in PAGE_EVENTS) {
            if (event.eventType in setOf(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)) {
                guard.contentChanged()
            } else guard.invalidate()
            lastUiChange = SystemClock.uptimeMillis()
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                val eventPkg = event.packageName?.toString()
                if (!eventPkg.isNullOrBlank()) {
                    recordExternalPackageIfApplicable(eventPkg)
                }
                // ComposeView/对话框等类名不能冒充 Activity；只保留可由包管理器核实的组件。
                activityName = eventPkg?.let { owner ->
                    event.className?.toString()?.let { name ->
                        try { packageManager.getActivityInfo(ComponentName(owner, name), 0).name }
                        catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
                    }
                }
                activityWindowId = event.windowId
                activityPackage = eventPkg
            }
        }
        events.tryEmit(AccessibilityUiEvent(
            // ActionListener 合同与其他后端一致，使用接收时的 Unix 毫秒；系统 eventTime 是 uptime。
            System.currentTimeMillis(), event.eventType, event.packageName?.toString(), event.className?.toString(),
        ))
    }

    override fun onInterrupt() { invalidateObservation() }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (connected.value === this) connected.value = null
        invalidateObservation()
        clearNodes()
    }

    private fun invalidateObservation() {
        guard.invalidate()
        currentObservation = null
        lastUiChange = SystemClock.uptimeMillis()
    }

    @Suppress("DEPRECATION")
    private fun clearNodes() {
        nodes.values.forEach { it.recycle() }
        nodes.clear()
        nodeFingerprints.clear()
    }

    private fun isUsable(): Boolean = connected.value === this && !legacyServiceEnabled(this)

    suspend fun observe(): AccessibilityObservation? = withContext(Dispatchers.Main.immediate) {
        if (!isUsable() || gestureInFlight) return@withContext null
        clearNodes()
        currentObservation = null
        val root = applicationRoot() ?: return@withContext null
        val window = root.windowId
        val token = guard.capture(window)
        observedWindows = windowSignature()
        val output = StringWriter()
        val xml = Xml.newSerializer()
        xml.setOutput(output)
        xml.startDocument("UTF-8", true)
        xml.startTag(null, "hierarchy")
        xml.attribute(null, "snapshot", token)
        xml.attribute(null, "window-id", window.toString())
        val packageName = root.packageName?.toString().orEmpty()
        var count = 0
        val summary = StringBuilder()
        fun writeNode(node: AccessibilityNodeInfo, depth: Int): String? {
            if (count >= MAX_NODES || depth > MAX_DEPTH) {
                @Suppress("DEPRECATION")
                node.recycle()
                return null
            }
            val id = "$token/${count++}"
            nodes[id] = node
            val bounds = Rect().also(node::getBoundsInScreen)
            xml.startTag(null, "node")
            fun attr(name: String, value: Any?) {
                xml.attribute(null, name, safeText(value?.toString(), MAX_TEXT))
            }
            attr("node-id", id)
            attr("package", node.packageName)
            attr("class", node.className)
            attr("resource-id", node.viewIdResourceName)
            attr("text", if (node.isPassword) "" else node.text)
            attr("content-desc", if (node.isPassword) "" else node.contentDescription)
            attr("bounds", "[${bounds.left},${bounds.top}][${bounds.right},${bounds.bottom}]")
            attr("clickable", node.isClickable)
            attr("long-clickable", node.isLongClickable)
            attr("scrollable", node.isScrollable)
            attr("editable", node.isEditable)
            attr("enabled", node.isEnabled)
            attr("focused", node.isFocused)
            attr("selected", node.isSelected)
            attr("checked", node.isChecked)
            attr("password", node.isPassword)
            attr("visible-to-user", node.isVisibleToUser)
            if (node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0 && summary.length < 24_000 &&
                (node.isClickable || node.isLongClickable || node.isEditable || node.isScrollable || !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank())) {
                summary.append(id).append(" role=").append(safeText(node.className?.toString(), 160))
                    .append(" id=").append(safeText(node.viewIdResourceName, 160))
                    .append(" bounds=").append(bounds.toShortString())
                    .append(" enabled=").append(node.isEnabled)
                    .append(" click=").append(node.isClickable)
                    .append(" longClick=").append(node.isLongClickable)
                    .append(" edit=").append(node.isEditable)
                    .append(" scroll=").append(node.isScrollable)
                    .append(" checkable=").append(node.isCheckable)
                    .append(" checked=").append(node.isChecked)
                    .append(" selected=").append(node.isSelected)
                    .append(" focused=").append(node.isFocused)
                    .append(" text=").append(if (node.isPassword) "[password]" else safeText(node.text?.toString(), 160))
                    .append(" description=").append(if (node.isPassword) "" else safeText(node.contentDescription?.toString(), 160))
                    .append('\n')
            }
            val childFingerprints = mutableListOf<String?>()
            for (index in 0 until node.childCount) {
                if (count >= MAX_NODES) break
                childFingerprints += node.getChild(index)?.let { writeNode(it, depth + 1) }
            }
            xml.endTag(null, "node")
            return targetFingerprint(node, childFingerprints).also { nodeFingerprints[id] = it }
        }
        try {
            writeNode(root, 0)
            xml.endTag(null, "hierarchy")
            xml.endDocument()
            if (packageName.isNotBlank()) {
                recordExternalPackageIfApplicable(packageName)
            }
            AccessibilityObservation(token, window, packageName, SystemClock.uptimeMillis(), output.toString(), summary.toString())
                .also { currentObservation = it }
        } catch (error: Exception) {
            clearNodes()
            KiyoriLogger.e(TAG, "Unable to capture accessibility hierarchy", error)
            null
        }
    }

    suspend fun isObservationCurrent(token: String): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!isUsable()) return@withContext false
        val root = applicationRoot() ?: return@withContext false
        try { guard.isCurrent(token, root.windowId) && observedWindows == windowSignature() } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    suspend fun isObservationWindowCurrent(token: String): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!isUsable()) return@withContext false
        val root = applicationRoot() ?: return@withContext false
        try { guard.isWindowCurrent(token, root.windowId) && observedWindows == windowSignature() }
        finally { @Suppress("DEPRECATION") root.recycle() }
    }

    suspend fun currentActivityName(): String? = withContext(Dispatchers.Main.immediate) {
        val root = applicationRoot() ?: return@withContext null
        try { activityName.takeIf { root.windowId == activityWindowId && root.packageName?.toString() == activityPackage } }
        finally { @Suppress("DEPRECATION") root.recycle() }
    }

    suspend fun focusedNodeId(token: String? = null): String? {
        if (token == null) observe() ?: return null
        else if (!isObservationCurrent(token)) return null
        return withContext(Dispatchers.Main.immediate) {
            nodes.entries.firstOrNull { it.value.isFocused && it.value.isEditable && !it.value.isPassword }?.key
        }
    }

    suspend fun nodeAction(nodeId: String, action: Int, text: String? = null): Boolean = input {
        val observation = currentObservation ?: return@input false
        val root = applicationRoot() ?: return@input false
        val current = try { guard.isWindowCurrent(observation.token, root.windowId) && observedWindows == windowSignature() } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
        if (!current || !nodeId.startsWith("${observation.token}/")) return@input false
        val node = nodes[nodeId] ?: return@input false
        if (!node.refresh() || !node.isEnabled || !node.isVisibleToUser || node.isPassword) return@input false
        // 同一窗口中的其他区域刷新不必废弃稳定目标；身份、文字、位置或子树变化则拒绝。
        val expected = nodeFingerprints[nodeId] ?: return@input false
        if (liveTargetFingerprint(node) != expected) return@input false
        if (action == AccessibilityNodeInfo.ACTION_SET_TEXT && !node.isEditable) return@input false
        val args = if (action == AccessibilityNodeInfo.ACTION_SET_TEXT) Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text.orEmpty())
        } else null
        if (action !in NODE_ACTIONS) return@input false
        val accepted = when (action) {
            AccessibilityNodeInfo.ACTION_SET_TEXT -> {
                // 部分 Compose / WebView 输入框需先获取焦点才能可靠接收 ACTION_SET_TEXT。
                if (!node.isFocused) {
                    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                }
                node.performAction(action, args)
            }
            AccessibilityNodeInfo.ACTION_CLICK,
            AccessibilityNodeInfo.ACTION_LONG_CLICK,
            -> performClickOrAncestorAction(node, action, observation.windowId)
            else -> node.performAction(action, args)
        }
        invalidateObservation()
        accepted
    }

    /**
     * 优先在目标节点本身执行点击/长按；若节点仅为不可点击的文本/图标子视图（Android 列表项与
     * Compose 常见结构），沿父链向上查找最近的同窗口可见可点击容器（最多 4 层）执行语义点击。
     */
    @Suppress("DEPRECATION")
    private fun performClickOrAncestorAction(
        node: AccessibilityNodeInfo,
        action: Int,
        expectedWindowId: Int,
    ): Boolean {
        if (node.performAction(action, null)) {
            return true
        }
        val supportsDirectly = when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> node.isClickable
            AccessibilityNodeInfo.ACTION_LONG_CLICK -> node.isLongClickable
            else -> true
        }
        if (supportsDirectly) {
            return false
        }
        var current: AccessibilityNodeInfo? = node.parent
        var depth = 0
        while (current != null && depth < MAX_CLICK_ANCESTOR_DEPTH) {
            val candidate = current
            current = null
            try {
                if (candidate.windowId != expectedWindowId || candidate.isPassword) {
                    return false
                }
                val canHandle = candidate.isEnabled && candidate.isVisibleToUser && when (action) {
                    AccessibilityNodeInfo.ACTION_CLICK -> candidate.isClickable
                    AccessibilityNodeInfo.ACTION_LONG_CLICK -> candidate.isLongClickable
                    else -> false
                }
                if (canHandle && candidate.performAction(action, null)) {
                    return true
                }
                current = candidate.parent
                depth++
            } finally {
                candidate.recycle()
            }
        }
        current?.recycle()
        return false
    }

    suspend fun globalAction(action: Int, token: String? = null): Boolean = input {
        if (token != null && !isObservationCurrent(token)) return@input false
        val accepted = performGlobalAction(action)
        invalidateObservation()
        accepted
    }

    suspend fun gesture(x1: Int, y1: Int, x2: Int, y2: Int, duration: Long, token: String? = null): Boolean = input {
        if (token != null && !isObservationCurrent(token)) return@input false
        // 与默认显示截图/节点共用屏幕坐标；Activity 可用区域会排除系统栏或随多窗口缩小。
        val bounds = displayBounds()
        if (duration !in 1..10_000L || !bounds.contains(x1, y1) || !bounds.contains(x2, y2)) return@input false
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            if (x1 != x2 || y1 != y2) lineTo(x2.toFloat(), y2.toFloat())
        }
        val gesture = GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, duration),
        ).build()
        invalidateObservation()
        withTimeout(duration + 2_000L) {
            suspendCancellableCoroutine { continuation ->
                // 取消等待不能撤销已经提交的系统手势。在回调前拒绝新输入，防止重叠和重放。
                gestureInFlight = true
                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        gestureInFlight = false
                        invalidateObservation()
                        if (continuation.isActive) continuation.resume(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription) {
                        gestureInFlight = false
                        invalidateObservation()
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                try {
                    if (!dispatchGesture(gesture, callback, null)) {
                        gestureInFlight = false
                        if (continuation.isActive) continuation.resume(false)
                    }
                } catch (error: Exception) {
                    gestureInFlight = false
                    throw error
                }
            }
        }
    }

    private suspend fun input(action: suspend () -> Boolean): Boolean = withContext(Dispatchers.Main.immediate) {
        // 不排队执行在模型思考/用户接管期间已经过期的输入，也不自动重试副作用。
        if (!isUsable() || gestureInFlight || !inputLock.tryLock()) return@withContext false
        try { action() } finally { inputLock.unlock() }
    }

    suspend fun awaitQuiet(timeoutMs: Long = 1_500L): Boolean = withContext(Dispatchers.Main.immediate) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceIn(100, 5_000)
        while (isUsable() && SystemClock.uptimeMillis() < deadline) {
            if (!gestureInFlight && SystemClock.uptimeMillis() - lastUiChange >= 150) return@withContext true
            delay(50)
        }
        false
    }

    suspend fun screenshot(): Bitmap? = withContext(Dispatchers.Main.immediate) {
        check(isUsable()) { "Built-in accessibility service is disconnected or the legacy service is still enabled" }
        if (Build.VERSION.SDK_INT < 30) {
            throw IllegalStateException("Accessibility screenshots require Android 11 or later")
        }
        checkNotNull(withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine { continuation ->
                takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() }, object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val bitmap = try {
                            val buffer = result.hardwareBuffer
                            val hardwareBitmap = try { Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) }
                                finally { buffer.close() }
                            try { checkNotNull(hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)) {
                                "Android returned an empty hardware screenshot"
                            } } finally { hardwareBitmap?.recycle() }
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWith(Result.failure(
                                IllegalStateException("Cannot decode Android accessibility screenshot", error)))
                            return
                        }
                        if (continuation.isActive) {
                            continuation.resume(bitmap) { _, value, _ -> value.recycle() }
                        } else bitmap.recycle()
                    }
                    override fun onFailure(errorCode: Int) {
                        KiyoriLogger.w(TAG, "Accessibility screenshot unavailable: code=$errorCode")
                        if (continuation.isActive) continuation.resumeWith(Result.failure(
                            IllegalStateException("Accessibility screenshot rejected by Android (code=$errorCode); check secure windows, screenshot rate limits and service capability")))
                    }
                })
            }
        }) { "Accessibility screenshot produced no frame within 3000ms" }
    }

    companion object {
        private const val TAG = "KiyoriAccessibility"
        private const val MAX_NODES = 600
        private const val MAX_DEPTH = 40
        private const val MAX_TEXT = 512
        private const val MAX_CLICK_ANCESTOR_DEPTH = 4
        const val LEGACY_PACKAGE = "com.ai.assistance.operit.provider"
        private val connected = MutableStateFlow<KiyoriAccessibilityService?>(null)
        val connection = connected.asStateFlow()
        private val events = MutableSharedFlow<AccessibilityUiEvent>(extraBufferCapacity = 64)
        val uiEvents = events.asSharedFlow()
        private val recentExternalLock = Any()
        private val recentExternalPackages = ArrayDeque<String>()
        private const val MAX_RECENT_EXTERNAL_PACKAGES = 8
        private val IGNORED_RECENT_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.shell",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )

        fun getRecentExternalPackages(): List<String> = synchronized(recentExternalLock) {
            recentExternalPackages.toList()
        }

        private fun Context.recordExternalPackageIfApplicable(observedPkg: String) {
            val trimmed = observedPkg.trim()
            if (trimmed.isEmpty() || trimmed == packageName || trimmed in IGNORED_RECENT_PACKAGES) return
            // 仅记录具备可启动桌面入口的用户应用，自动排除输入法与系统遮罩。
            val isLaunchable = try {
                packageManager.getLaunchIntentForPackage(trimmed) != null
            } catch (_: Exception) {
                false
            }
            if (!isLaunchable) return
            synchronized(recentExternalLock) {
                recentExternalPackages.remove(trimmed)
                recentExternalPackages.addFirst(trimmed)
                while (recentExternalPackages.size > MAX_RECENT_EXTERNAL_PACKAGES) {
                    recentExternalPackages.removeLast()
                }
            }
        }
        private val PAGE_EVENTS = setOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
        )
        private val NODE_ACTIONS = setOf(
            AccessibilityNodeInfo.ACTION_CLICK, AccessibilityNodeInfo.ACTION_LONG_CLICK,
            AccessibilityNodeInfo.ACTION_SET_TEXT, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.ACTION_FOCUS,
        )

        /** XML 1.0 不接受孤立代理项和部分控制字符；截断必须保留完整 Unicode 码点。 */
        internal fun safeText(value: String?, maxLength: Int): String = buildString {
            val source = value.orEmpty()
            var offset = 0
            while (offset < source.length && length < maxLength) {
                val codePoint = source.codePointAt(offset)
                val size = Character.charCount(codePoint)
                if (length + size > maxLength) break
                if (codePoint == 9 || codePoint == 10 || codePoint == 13 ||
                    codePoint in 0x20..0xD7FF || codePoint in 0xE000..0xFFFD || codePoint in 0x10000..0x10FFFF) {
                    appendCodePoint(codePoint)
                }
                offset += size
            }
        }

        fun component(context: Context) = ComponentName(context, KiyoriAccessibilityService::class.java)

        fun enabled(context: Context): Boolean {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            return manager.getEnabledAccessibilityServiceList(-1).any {
                ComponentName(it.resolveInfo.serviceInfo.packageName, it.resolveInfo.serviceInfo.name) == component(context)
            }
        }

        fun legacyServiceEnabled(context: Context): Boolean = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty().split(':').mapNotNull(ComponentName::unflattenFromString)
            .any { it.packageName == LEGACY_PACKAGE }

        fun openSettings(context: Context) {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}
