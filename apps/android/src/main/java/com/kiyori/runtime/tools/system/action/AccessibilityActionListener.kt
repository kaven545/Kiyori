package com.kiyori.runtime.tools.system.action

import android.content.Context
import android.view.accessibility.AccessibilityEvent
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.accessibility.KiyoriAccessibilityService
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 订阅内置服务的不可变事件。事件不携带正文、输入文本或系统借出的对象。 */
class AccessibilityActionListener(private val context: Context) : ActionListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listener: Job? = null

    override fun getPermissionLevel() = AndroidPermissionLevel.ACCESSIBILITY
    override suspend fun isAvailable() = UIHierarchyManager.isAccessibilityServiceEnabled(context)
    override suspend fun hasPermission() = if (isAvailable()) ActionListener.PermissionStatus.granted()
        else ActionListener.PermissionStatus.denied("Enable the built-in Kiyori accessibility service and disable the old companion service")
    override fun initialize() = Unit
    override fun isListening() = listener?.isActive == true && KiyoriAccessibilityService.connection.value != null

    override suspend fun requestPermission(onResult: (Boolean) -> Unit) {
        if (isAvailable()) onResult(true) else {
            UIHierarchyManager.openSettings(context)
            onResult(false)
        }
    }

    override suspend fun startListening(onAction: (ActionListener.ActionEvent) -> Unit): ActionListener.ListeningResult =
        withContext(Dispatchers.Main.immediate) {
            if (!isAvailable()) return@withContext ActionListener.ListeningResult.failure(hasPermission().reason)
            if (listener?.isActive == true) return@withContext ActionListener.ListeningResult.failure("Already listening")
            listener = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                UIHierarchyManager.uiEvents.collect { event ->
                    if (event.type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) return@collect
                    val type = when (event.type) {
                        AccessibilityEvent.TYPE_VIEW_CLICKED -> ActionListener.ActionType.CLICK
                        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> ActionListener.ActionType.LONG_CLICK
                        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> ActionListener.ActionType.TEXT_INPUT
                        AccessibilityEvent.TYPE_VIEW_SCROLLED -> ActionListener.ActionType.SCROLL
                        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> ActionListener.ActionType.SCREEN_CHANGE
                        else -> ActionListener.ActionType.SYSTEM_EVENT
                    }
                    onAction(ActionListener.ActionEvent(
                        timestamp = event.timestamp,
                        actionType = type,
                        elementInfo = ActionListener.ElementInfo(className = event.className, packageName = event.packageName),
                        additionalData = mapOf("eventType" to event.type, "source" to "kiyori_accessibility"),
                    ))
                }
            }
            ActionListener.ListeningResult.success()
        }

    override suspend fun stopListening(): Boolean = withContext(Dispatchers.Main.immediate) {
        listener?.cancel()
        listener = null
        true
    }
}
