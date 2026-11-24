package com.kiyori.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import com.kiyori.platform.accessibility.AccessibilityObservation
import com.kiyori.platform.accessibility.KiyoriAccessibilityService
import java.io.File
import java.io.StringReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** 既有工具的统一入口。只消费系统已经连接的内置服务，不安装或绑定另一个应用。 */
object UIHierarchyManager {
    private fun service() = KiyoriAccessibilityService.connection.value
    val uiEvents = KiyoriAccessibilityService.uiEvents

    fun isServiceEnabled(context: Context): Boolean = KiyoriAccessibilityService.enabled(context)
    fun hasLegacyServiceEnabled(context: Context): Boolean = KiyoriAccessibilityService.legacyServiceEnabled(context)
    fun openSettings(context: Context) = KiyoriAccessibilityService.openSettings(context)

    suspend fun isAccessibilityServiceEnabled(context: Context): Boolean =
        isServiceEnabled(context) && !hasLegacyServiceEnabled(context) && service() != null

    suspend fun observe(context: Context): AccessibilityObservation? =
        if (isAccessibilityServiceEnabled(context)) service()?.observe() else null

    suspend fun isObservationCurrent(token: String): Boolean = service()?.isObservationCurrent(token) == true
    suspend fun isObservationWindowCurrent(token: String): Boolean = service()?.isObservationWindowCurrent(token) == true
    suspend fun awaitQuiet(): Boolean = service()?.awaitQuiet() == true
    suspend fun awaitPackage(context: Context, target: String, timeoutMs: Long = 4_000): String? {
        var observed: String? = null
        withTimeoutOrNull(timeoutMs) {
            while (true) {
                observed = observe(context)?.packageName
                if (observed == target) break
                delay(100)
            }
        }
        return observed
    }
    suspend fun getUIHierarchy(context: Context): String = observe(context)?.xml.orEmpty()

    fun extractWindowInfo(xmlHierarchy: String): Pair<String?, String?> {
        if (xmlHierarchy.isEmpty()) return null to null
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xmlHierarchy))
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "node") {
                return parser.getAttributeValue(null, "package") to null
            }
            parser.next()
        }
        return null to null
    }

    suspend fun performNodeAction(context: Context, nodeId: String, action: Int, text: String? = null): Boolean =
        isAccessibilityServiceEnabled(context) && service()?.nodeAction(nodeId, action, text) == true

    suspend fun performClick(context: Context, x: Int, y: Int, token: String? = null): Boolean =
        isAccessibilityServiceEnabled(context) && service()?.gesture(x, y, x, y, 50, token) == true

    suspend fun performLongPress(context: Context, x: Int, y: Int, token: String? = null): Boolean =
        isAccessibilityServiceEnabled(context) && service()?.gesture(x, y, x, y, 700, token) == true

    suspend fun performSwipe(context: Context, startX: Int, startY: Int, endX: Int, endY: Int, duration: Long, token: String? = null): Boolean =
        isAccessibilityServiceEnabled(context) && service()?.gesture(startX, startY, endX, endY, duration, token) == true

    suspend fun performGlobalAction(context: Context, actionId: Int, token: String? = null): Boolean =
        isAccessibilityServiceEnabled(context) && service()?.globalAction(actionId, token) == true

    suspend fun findFocusedNodeId(context: Context, token: String? = null): String? =
        if (isAccessibilityServiceEnabled(context)) service()?.focusedNodeId(token) else null

    suspend fun setTextOnNode(context: Context, nodeId: String, text: String): Boolean =
        performNodeAction(context, nodeId, AccessibilityNodeInfo.ACTION_SET_TEXT, text)

    suspend fun takeScreenshot(context: Context, path: String, format: String): Boolean {
        if (format != "png") return false
        val bitmap = captureScreenshot(context)
        return try {
            withContext(Dispatchers.IO) {
                File(path).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        } finally { bitmap.recycle() }
    }

    suspend fun captureScreenshot(context: Context): Bitmap {
        check(isServiceEnabled(context)) { "Enable the Kiyori accessibility service in Android settings" }
        check(!hasLegacyServiceEnabled(context)) { "Disable the old accessibility support service before using Kiyori" }
        val connectedService = checkNotNull(service()) { "Kiyori accessibility is enabled but not connected; reconnect the service in system settings" }
        return checkNotNull(connectedService.screenshot()) { "Android returned no accessibility screenshot" }
    }

    suspend fun getCurrentActivityName(context: Context): String? =
        if (isAccessibilityServiceEnabled(context)) service()?.currentActivityName() else null

    fun getRecentExternalPackages(): List<String> =
        KiyoriAccessibilityService.getRecentExternalPackages()
}
