package com.kiyori.runtime.tools.builtin

import com.ai.assistance.operit.core.tools.SimplifiedUINode
import java.io.StringReader
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * 统一的 UI 层次结构 XML 选择器与裁剪器。
 * 供 AccessibilityUITools、DebuggerUITools 与 RootUITools 共用，避免不同权限通道下
 * 选择器能力分裂（如漏掉 text 匹配、正则受属性顺序影响、或点中 [0,0][0,0] 离屏幽灵节点）。
 */
internal object UiHierarchyXmlSelector {

    data class BoundsRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val isPositiveArea: Boolean get() = width > 0 && height > 0
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
    }

    data class ElementQuery(
        val text: String? = null,
        val contentDesc: String? = null,
        val resourceId: String? = null,
        val className: String? = null,
        val partialMatch: Boolean = false,
    ) {
        val hasAnySelector: Boolean
            get() = !text.isNullOrEmpty() ||
                !contentDesc.isNullOrEmpty() ||
                !resourceId.isNullOrEmpty() ||
                !className.isNullOrEmpty()
    }

    data class MatchedNode(
        val nodeId: String?,
        val bounds: String?,
        val parsedBounds: BoundsRect?,
        val text: String?,
        val contentDesc: String?,
        val resourceId: String?,
        val className: String?,
        val isClickable: Boolean,
        val isVisible: Boolean,
    )

    private val boundsRegex = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    private val structuralContainerClasses = setOf(
        "View",
        "ViewGroup",
        "FrameLayout",
        "LinearLayout",
        "RelativeLayout",
        "ConstraintLayout",
        "CoordinatorLayout",
        "ComposeView",
        "AndroidComposeView",
        "RecyclerView",
        "ScrollView",
        "HorizontalScrollView",
        "NestedScrollView",
        "ViewPager",
        "ViewPager2",
    )

    fun parseBounds(bounds: String?): BoundsRect? {
        if (bounds.isNullOrBlank()) return null
        val match = boundsRegex.find(bounds.trim()) ?: return null
        val left = match.groupValues[1].toIntOrNull() ?: return null
        val top = match.groupValues[2].toIntOrNull() ?: return null
        val right = match.groupValues[3].toIntOrNull() ?: return null
        val bottom = match.groupValues[4].toIntOrNull() ?: return null
        return BoundsRect(left, top, right, bottom)
    }

    private fun normalizeText(raw: String?): String? =
        raw?.replace("&#10;", "\n")?.trim()

    fun findMatchingNodes(xml: String, query: ElementQuery): List<MatchedNode> {
        if (xml.isBlank() || !query.hasAnySelector) return emptyList()

        val expectedText = normalizeText(query.text)
        val expectedDesc = normalizeText(query.contentDesc)
        val expectedId = query.resourceId?.trim()?.takeIf { it.isNotEmpty() }
        val expectedClass = query.className?.trim()?.takeIf { it.isNotEmpty() }

        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser().apply { setInput(StringReader(xml)) }
        val allMatches = mutableListOf<MatchedNode>()

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "node") {
                val actualId = parser.getAttributeValue(null, "resource-id")
                val actualClass = parser.getAttributeValue(null, "class")
                val actualDesc = normalizeText(parser.getAttributeValue(null, "content-desc"))
                val actualText = normalizeText(parser.getAttributeValue(null, "text"))
                val actualBounds = parser.getAttributeValue(null, "bounds")
                val visibleAttr = parser.getAttributeValue(null, "visible-to-user")
                val isVisible = visibleAttr == null || visibleAttr.equals("true", ignoreCase = true)
                val isClickable = parser.getAttributeValue(null, "clickable") == "true"

                if (matchesNode(
                        actualId = actualId,
                        actualClass = actualClass,
                        actualDesc = actualDesc,
                        actualText = actualText,
                        expectedId = expectedId,
                        expectedClass = expectedClass,
                        expectedDesc = expectedDesc,
                        expectedText = expectedText,
                        partialMatch = query.partialMatch,
                    )
                ) {
                    allMatches.add(
                        MatchedNode(
                            nodeId = parser.getAttributeValue(null, "node-id"),
                            bounds = actualBounds,
                            parsedBounds = parseBounds(actualBounds),
                            text = actualText,
                            contentDesc = actualDesc,
                            resourceId = actualId,
                            className = actualClass,
                            isClickable = isClickable,
                            isVisible = isVisible,
                        ),
                    )
                }
            }
            parser.next()
        }

        if (allMatches.isEmpty()) return emptyList()

        // 优先过滤出可见且具有正向屏幕区域的节点，避免点到 ViewPager/RecyclerView 离屏 [0,0][0,0] 节点。
        val visibleWithArea = allMatches.filter { it.isVisible && it.parsedBounds?.isPositiveArea == true }
        if (visibleWithArea.isNotEmpty()) return visibleWithArea

        val anyWithArea = allMatches.filter { it.parsedBounds?.isPositiveArea == true }
        if (anyWithArea.isNotEmpty()) return anyWithArea

        return allMatches
    }

    private fun matchesNode(
        actualId: String?,
        actualClass: String?,
        actualDesc: String?,
        actualText: String?,
        expectedId: String?,
        expectedClass: String?,
        expectedDesc: String?,
        expectedText: String?,
        partialMatch: Boolean,
    ): Boolean {
        if (expectedId != null) {
            val idMatched = if (actualId.isNullOrEmpty()) {
                false
            } else if (partialMatch) {
                actualId.contains(expectedId, ignoreCase = true)
            } else {
                actualId == expectedId ||
                    actualId.endsWith(":id/$expectedId") ||
                    actualId.endsWith("/$expectedId")
            }
            if (!idMatched) return false
        }

        if (expectedClass != null) {
            val classMatched = if (actualClass.isNullOrEmpty()) {
                false
            } else if (partialMatch) {
                actualClass.contains(expectedClass, ignoreCase = true)
            } else {
                actualClass == expectedClass || actualClass.substringAfterLast('.') == expectedClass
            }
            if (!classMatched) return false
        }

        if (expectedDesc != null) {
            val descMatched = if (actualDesc.isNullOrEmpty()) {
                false
            } else if (partialMatch) {
                actualDesc.contains(expectedDesc, ignoreCase = true)
            } else {
                actualDesc.equals(expectedDesc, ignoreCase = true)
            }
            if (!descMatched) return false
        }

        if (expectedText != null) {
            val textMatched = if (actualText.isNullOrEmpty()) {
                false
            } else if (partialMatch) {
                actualText.contains(expectedText, ignoreCase = true)
            } else {
                actualText.equals(expectedText, ignoreCase = true)
            }
            if (!textMatched) return false
        }

        return true
    }

    private data class MutableParsedNode(
        val className: String?,
        val text: String?,
        val contentDesc: String?,
        val resourceId: String?,
        val bounds: String?,
        val parsedBounds: BoundsRect?,
        val isClickable: Boolean,
        val isVisible: Boolean,
        val children: MutableList<MutableParsedNode> = mutableListOf(),
    )

    /**
     * 按 detail 级别将原始无障碍/uiautomator XML 裁剪为 SimplifiedUINode 树：
     * - full：保留所有节点；
     * - summary（默认）：剪除 [0,0][0,0] 等零面积或不可见离屏叶节点，大幅降低噪音与 Token 消耗；
     * - minimal：在 summary 基础上折叠纯布局容器，只保留含文本/描述/可点击的有效语义节点。
     */
    fun simplifyLayout(xml: String, detail: String = "summary"): SimplifiedUINode {
        val emptyRoot = SimplifiedUINode(
            className = null,
            text = null,
            contentDesc = null,
            resourceId = null,
            bounds = null,
            isClickable = false,
            children = emptyList(),
        )
        if (xml.isBlank()) return emptyRoot

        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser().apply { setInput(StringReader(xml)) }
        val nodeStack = mutableListOf<MutableParsedNode>()
        var rootNode: MutableParsedNode? = null

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "node") {
                        val rawBounds = parser.getAttributeValue(null, "bounds")
                        val visibleAttr = parser.getAttributeValue(null, "visible-to-user")
                        val newNode = MutableParsedNode(
                            className = parser.getAttributeValue(null, "class")?.substringAfterLast('.'),
                            text = parser.getAttributeValue(null, "text")?.replace("&#10;", "\n"),
                            contentDesc = parser.getAttributeValue(null, "content-desc"),
                            resourceId = parser.getAttributeValue(null, "resource-id"),
                            bounds = rawBounds,
                            parsedBounds = parseBounds(rawBounds),
                            isClickable = parser.getAttributeValue(null, "clickable") == "true",
                            isVisible = visibleAttr == null || visibleAttr.equals("true", ignoreCase = true),
                        )
                        if (rootNode == null) {
                            rootNode = newNode
                        } else {
                            nodeStack.lastOrNull()?.children?.add(newNode)
                        }
                        nodeStack.add(newNode)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "node") {
                        nodeStack.removeLastOrNull()
                    }
                }
            }
            parser.next()
        }

        val parsedRoot = rootNode ?: return emptyRoot
        return when (detail.trim().lowercase(Locale.US)) {
            "full" -> parsedRoot.toFullSimplified()
            "minimal" -> parsedRoot.toMinimalRoot()
            else -> parsedRoot.toSummarySimplified(isRoot = true) ?: parsedRoot.toFullSimplified()
        }
    }

    private fun MutableParsedNode.toFullSimplified(): SimplifiedUINode =
        SimplifiedUINode(
            className = className,
            text = text,
            contentDesc = contentDesc,
            resourceId = resourceId,
            bounds = bounds,
            isClickable = isClickable,
            children = children.map { it.toFullSimplified() },
        )

    private fun MutableParsedNode.hasPositiveBoundsOrUnknown(): Boolean =
        bounds.isNullOrBlank() || parsedBounds?.isPositiveArea == true

    private fun MutableParsedNode.hasSemanticSignal(): Boolean =
        isClickable ||
            !text.isNullOrBlank() ||
            !contentDesc.isNullOrBlank()

    private fun MutableParsedNode.toSummarySimplified(isRoot: Boolean = false): SimplifiedUINode? {
        val keptChildren = children.mapNotNull { it.toSummarySimplified(isRoot = false) }
        val visibleOnScreen = isVisible && hasPositiveBoundsOrUnknown()
        if (!isRoot && !visibleOnScreen && keptChildren.isEmpty()) {
            return null
        }
        if (!isRoot && !hasSemanticSignal() && resourceId.isNullOrBlank() && keptChildren.isEmpty()) {
            return null
        }
        return SimplifiedUINode(
            className = className,
            text = text,
            contentDesc = contentDesc,
            resourceId = resourceId,
            bounds = bounds,
            isClickable = isClickable,
            children = keptChildren,
        )
    }

    private fun MutableParsedNode.toMinimalRoot(): SimplifiedUINode {
        val flatChildren = collectMinimalNodes(this, isRoot = true)
        return SimplifiedUINode(
            className = className,
            text = text,
            contentDesc = contentDesc,
            resourceId = resourceId,
            bounds = bounds,
            isClickable = isClickable,
            children = flatChildren,
        )
    }

    private fun collectMinimalNodes(node: MutableParsedNode, isRoot: Boolean): List<SimplifiedUINode> {
        val promotedChildren = node.children.flatMap { collectMinimalNodes(it, isRoot = false) }
        if (isRoot) return promotedChildren

        val visibleOnScreen = node.isVisible && node.hasPositiveBoundsOrUnknown()
        if (!visibleOnScreen) return promotedChildren

        val isMeaningfulLeafOrControl =
            node.hasSemanticSignal() ||
                (node.className != null && node.className !in structuralContainerClasses && !node.resourceId.isNullOrBlank())

        return if (isMeaningfulLeafOrControl) {
            listOf(
                SimplifiedUINode(
                    className = node.className,
                    text = node.text,
                    contentDesc = node.contentDesc,
                    resourceId = node.resourceId,
                    bounds = node.bounds,
                    isClickable = node.isClickable,
                    children = promotedChildren,
                ),
            )
        } else {
            promotedChildren
        }
    }
}
