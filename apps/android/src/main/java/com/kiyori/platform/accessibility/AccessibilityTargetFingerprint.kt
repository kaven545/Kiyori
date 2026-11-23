package com.kiyori.platform.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest
import java.util.Base64

/** 只在内存保留摘要。包含子树，避免列表复用同一父节点却已换成另一条内容。 */
internal fun targetFingerprint(node: AccessibilityNodeInfo, children: List<String?>): String? {
    if (children.size != node.childCount || children.any { it == null }) return null
    val bounds = Rect().also(node::getBoundsInScreen)
    val fields = listOf(node.windowId.toString(), node.packageName?.toString(), node.className?.toString(),
        node.viewIdResourceName, if (node.isPassword) "" else node.text?.toString(),
        if (node.isPassword) "" else node.contentDescription?.toString(), bounds.toShortString(),
        "${node.isEnabled}/${node.isVisibleToUser}/${node.isClickable}/${node.isLongClickable}/${node.isEditable}/${node.isScrollable}/${node.isFocused}/${node.isSelected}/${node.isChecked}/${node.isPassword}") + children
    val digest = MessageDigest.getInstance("SHA-256")
    fields.forEach { field ->
        val bytes = field.orEmpty().toByteArray(Charsets.UTF_8)
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }
    return Base64.getEncoder().encodeToString(digest.digest())
}

internal fun liveTargetFingerprint(root: AccessibilityNodeInfo): String? {
    var count = 0
    fun visit(node: AccessibilityNodeInfo, depth: Int): String? {
        if (++count > 600 || depth > 40) return null
        val children = (0 until node.childCount).map { index ->
            val child = node.getChild(index) ?: return null
            try { visit(child, depth + 1) } finally { @Suppress("DEPRECATION") child.recycle() }
        }
        return targetFingerprint(node, children)
    }
    return visit(root, 0)
}
