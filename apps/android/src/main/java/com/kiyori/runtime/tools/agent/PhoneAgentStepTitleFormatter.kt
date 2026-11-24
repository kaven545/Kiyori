package com.kiyori.runtime.tools.agent

import android.graphics.Rect
import kotlin.math.abs

/**
 * 为自动化每一步生成简洁、易懂的自然语言标题，并从无障碍摘要解析目标节点的语义信息与物理边界。
 */
internal object PhoneAgentStepTitleFormatter {
    private val appFriendlyNames = mapOf(
        "tv.danmaku.bili" to "哔哩哔哩",
        "com.tencent.mm" to "微信",
        "com.tencent.mobileqq" to "QQ",
        "com.ss.android.ugc.aweme" to "抖音",
        "com.xingin.xhs" to "小红书",
        "com.taobao.taobao" to "淘宝",
        "com.jingdong.app.mall" to "京东",
        "com.eg.android.AlipayGphone" to "支付宝",
        "com.autonavi.minimap" to "高德地图",
        "com.baidu.BaiduMap" to "百度地图",
        "com.netease.cloudmusic" to "网易云音乐",
        "com.tencent.qqmusic" to "QQ音乐",
        "com.sina.weibo" to "微博",
        "com.zhihu.android" to "知乎",
        "com.android.settings" to "系统设置",
        "com.kiyori" to "Kiyori",
    )

    private val boundsRegex = Regex("""bounds=\[(\d+),(\d+)\s*-\s*(\d+),(\d+)]|bounds=\[(\d+),(\d+)]\[(\d+),(\d+)]""")
    private val textRegex = Regex("""\btext=([^\n]*?)\s+description=""")
    private val descRegex = Regex("""\bdescription=([^\n]*)$""")
    private val idRegex = Regex("""\bid=([^\s]+)""")

    internal data class NodeSummaryMeta(
        val label: String?,
        val resourceId: String?,
        val bounds: Rect?,
    )

    fun extractNodeMeta(agentSummary: String?, nodeId: String?): NodeSummaryMeta? {
        if (agentSummary.isNullOrBlank() || nodeId.isNullOrBlank()) return null
        val prefix = "$nodeId "
        val line = agentSummary.lineSequence().firstOrNull { it.startsWith(prefix) } ?: return null
        val text = textRegex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val desc = descRegex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val resId = idRegex.find(line)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        val label = when {
            text.isNotEmpty() && text != "[password]" -> text
            desc.isNotEmpty() -> desc
            else -> null
        }
        val boundsMatch = boundsRegex.find(line)
        val rect = boundsMatch?.let { match ->
            val l = (match.groupValues[1].ifEmpty { match.groupValues[5] }).toIntOrNull()
            val t = (match.groupValues[2].ifEmpty { match.groupValues[6] }).toIntOrNull()
            val r = (match.groupValues[3].ifEmpty { match.groupValues[7] }).toIntOrNull()
            val b = (match.groupValues[4].ifEmpty { match.groupValues[8] }).toIntOrNull()
            if (l != null && t != null && r != null && b != null && r > l && b > t) Rect(l, t, r, b) else null
        }
        return NodeSummaryMeta(label = label, resourceId = resId, bounds = rect)
    }

    fun formatTitle(
        modelTitle: String?,
        action: ParsedAgentAction,
        agentSummary: String? = null,
    ): String {
        val cleanedModelTitle = modelTitle
            ?.replace(Regex("""[\r\n]+"""), " ")
            ?.trim()
            ?.trim('"', '\'', '“', '”', '。', '.')
            ?.take(28)
            .orEmpty()
        if (cleanedModelTitle.isNotEmpty()) {
            return cleanedModelTitle
        }

        if (action.metadata == "finish") {
            return "正在核验任务完成状态"
        }

        val actionName = action.actionName.orEmpty()
        val fields = action.fields
        return when (actionName) {
            "Launch" -> {
                val rawApp = fields["app"].orEmpty().trim()
                val friendly = appFriendlyNames[rawApp] ?: rawApp.ifEmpty { "目标应用" }
                "打开${friendly.take(18)}"
            }
            "ClickNode" -> {
                val label = extractNodeMeta(agentSummary, fields["node"])?.label
                if (!label.isNullOrBlank()) "点击「${shorten(label, 14)}」" else "点击页面元素"
            }
            "LongClickNode" -> {
                val label = extractNodeMeta(agentSummary, fields["node"])?.label
                if (!label.isNullOrBlank()) "长按「${shorten(label, 14)}」" else "长按页面元素"
            }
            "SetNodeText" -> {
                val text = fields["text"].orEmpty().trim()
                if (text.isNotEmpty()) "输入「${shorten(text, 14)}」" else "清空输入框内容"
            }
            "ScrollNode" -> {
                if (fields["direction"] == "backward") "向上滚动浏览内容" else "向下滚动浏览内容"
            }
            "Tap" -> "点击屏幕目标位置"
            "Long Press" -> "长按屏幕目标位置"
            "Type" -> {
                val text = fields["text"].orEmpty().trim()
                if (text.isNotEmpty()) "输入「${shorten(text, 14)}」" else "清空输入文本"
            }
            "Swipe" -> describeSwipeDirection(fields["start"], fields["end"])
            "Back" -> "返回上一页"
            "Home" -> "返回系统桌面"
            "Wait" -> "等待页面加载完成"
            "Take_over" -> {
                val reason = fields["message"].orEmpty().trim()
                if (reason.isNotEmpty()) "需人工确认：${shorten(reason, 16)}" else "等待人工接管处理"
            }
            else -> "正在分析当前屏幕"
        }
    }

    private fun describeSwipeDirection(start: String?, end: String?): String {
        val s = start.orEmpty().removeSurrounding("[", "]").split(',').map { it.trim().toIntOrNull() }
        val e = end.orEmpty().removeSurrounding("[", "]").split(',').map { it.trim().toIntOrNull() }
        val sx = s.getOrNull(0)
        val sy = s.getOrNull(1)
        val ex = e.getOrNull(0)
        val ey = e.getOrNull(1)
        if (sx == null || sy == null || ex == null || ey == null) return "滑动屏幕浏览"
        val dx = ex - sx
        val dy = ey - sy
        return if (abs(dy) >= abs(dx)) {
            if (dy < 0) "向上滑动浏览更多" else "向下滑动返回上方"
        } else {
            if (dx < 0) "向左滑动切换内容" else "向右滑动切换内容"
        }
    }

    private fun shorten(text: String, maxLen: Int): String {
        val singleLine = text.replace(Regex("""\s+"""), " ").trim()
        return if (singleLine.length <= maxLen) singleLine else singleLine.take(maxLen - 1) + "…"
    }
}
