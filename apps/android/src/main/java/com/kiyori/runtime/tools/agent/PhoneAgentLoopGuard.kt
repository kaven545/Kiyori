package com.kiyori.runtime.tools.agent

/**
 * 检测成功动作但语义死循环（例如：进入视频页 -> 返回上一页 -> 再次点进同一视频 -> 再返回）。
 * 既有 PhoneAgentFailureGuard 只统计被拒绝的失败步，无法拦住“每步都成功”的往返震荡循环。
 */
internal class PhoneAgentLoopGuard(
    private val warnAfterCycles: Int = 1,
    private val stopAfterCycles: Int = 2,
) {
    sealed class Verdict {
        object Allow : Verdict()
        data class Warn(val guidance: String) : Verdict()
        data class Stop(val reason: String) : Verdict()
    }

    private data class ActionSignature(
        val packageName: String,
        val actionName: String,
        val targetKey: String,
    )

    private val history = ArrayDeque<ActionSignature>()
    private var backOscillationCount = 0
    private var sameActionStreak = 0
    private var consecutiveWaitCount = 0
    private var consecutiveStaticScrollCount = 0
    private var lastScrollDirectionKey: String? = null
    private var lastScrollPageSignature: String? = null

    fun recordAndEvaluate(
        packageName: String?,
        action: ParsedAgentAction,
        targetHint: String? = null,
        pageSignature: String? = null,
    ): Verdict {
        val actionName = action.actionName?.trim().orEmpty()
        if (action.metadata != "do" || actionName.isEmpty()) return Verdict.Allow

        // 补齐 Wait 无进展检测：连续 3 次等待给出纠偏警告，连续 4 次自动止损。
        if (actionName == "Wait") {
            sameActionStreak = 0
            consecutiveStaticScrollCount = 0
            consecutiveWaitCount++
            if (consecutiveWaitCount >= 4) {
                return Verdict.Stop("连续多次等待后页面仍无预期进展，已自动停止。")
            }
            if (consecutiveWaitCount >= 3) {
                return Verdict.Warn(
                    "LOOP WARNING: You called Wait $consecutiveWaitCount times in a row without making progress. " +
                        "Inspect the current screen: either take a concrete action, call finish if ready, or call Take_over if stuck.",
                )
            }
            return Verdict.Allow
        }
        consecutiveWaitCount = 0

        // 补齐 Swipe / ScrollNode 触底无变化检测：同一方向滚动且页面签名未变时止损。
        if (actionName == "Swipe" || actionName == "ScrollNode") {
            sameActionStreak = 0
            val dirKey = if (actionName == "ScrollNode") {
                "scroll:${action.fields["node"].orEmpty()}:${action.fields["direction"].orEmpty()}"
            } else {
                "swipe:${action.fields["start"].orEmpty()}->${action.fields["end"].orEmpty()}"
            }
            if (!pageSignature.isNullOrBlank() &&
                dirKey == lastScrollDirectionKey &&
                pageSignature == lastScrollPageSignature
            ) {
                consecutiveStaticScrollCount++
                if (consecutiveStaticScrollCount >= 3) {
                    return Verdict.Stop("连续沿同一方向滚动但页面内容未发生变化（可能已到底部），已自动停止。")
                }
                if (consecutiveStaticScrollCount >= 2) {
                    return Verdict.Warn(
                        "LOOP WARNING: Scrolling in the same direction produced no visible page change (likely reached the boundary). " +
                            "Stop repeating this scroll; try another direction, check if the target is already visible, or use Take_over.",
                    )
                }
            } else {
                consecutiveStaticScrollCount = 0
            }
            lastScrollDirectionKey = dirKey
            lastScrollPageSignature = pageSignature
            return Verdict.Allow
        }
        consecutiveStaticScrollCount = 0
        lastScrollDirectionKey = null
        lastScrollPageSignature = null

        val normalizedPkg = packageName.orEmpty().trim()
        val targetKey = buildTargetKey(actionName, action.fields, targetHint)
        val current = ActionSignature(normalizedPkg, actionName, targetKey)

        // 1. 检测同页面连续重复执行同一动作（如反复点击同一个位置/按钮）
        val previous = history.lastOrNull()
        if (previous == current) {
            sameActionStreak++
        } else {
            sameActionStreak = 0
        }

        // 2. 检测 A -> Back -> A 或 Back -> A -> Back 的往返震荡（例如进视频页 -> 返回 -> 再点视频）
        if (history.size >= 2) {
            val twoBack = history[history.size - 2]
            val oneBack = history[history.size - 1]
            val isBackAndReenter =
                (oneBack.actionName == "Back" && current.actionName != "Back" && twoBack == current) ||
                    (current.actionName == "Back" && oneBack.actionName != "Back" && twoBack.actionName == "Back" &&
                        oneBack.packageName == current.packageName)
            if (isBackAndReenter) {
                backOscillationCount++
            } else if (actionName != "Back" && twoBack != current) {
                backOscillationCount = 0
            }
        }

        history.addLast(current)
        while (history.size > 12) history.removeFirst()

        if (backOscillationCount >= stopAfterCycles) {
            return Verdict.Stop(
                "检测到连续往返重复操作（多次返回并重新点击同一目标），已自动停止以避免无限循环。",
            )
        }
        if (sameActionStreak >= 3) {
            return Verdict.Stop(
                "检测到同一页面连续重复相同动作（$actionName），已自动停止以避免无限循环。",
            )
        }
        if (backOscillationCount >= warnAfterCycles) {
            return Verdict.Warn(
                "LOOP WARNING: You already navigated to this page, pressed Back, and entered the same target again. " +
                    "Do NOT press Back and re-click the same item! If the target video/content page is already open and matches the goal, " +
                    "verify the visible screen and call finish(message=\"...\") directly; if playback is visibly paused, tap play once without going back; " +
                    "only use Take_over if you genuinely cannot proceed.",
            )
        }
        if (sameActionStreak >= 2) {
            return Verdict.Warn(
                "LOOP WARNING: You repeated the same action ($actionName) on the same screen. " +
                    "Do not repeat the same ineffective action; inspect whether the goal is already achieved (call finish) or choose a different action.",
            )
        }
        return Verdict.Allow
    }

    fun reset() {
        history.clear()
        backOscillationCount = 0
        sameActionStreak = 0
        consecutiveWaitCount = 0
        consecutiveStaticScrollCount = 0
        lastScrollDirectionKey = null
        lastScrollPageSignature = null
    }

    private fun buildTargetKey(
        actionName: String,
        fields: Map<String, String>,
        targetHint: String?,
    ): String {
        return when (actionName) {
            "Back", "Home" -> actionName
            "Launch" -> fields["app"].orEmpty().trim().lowercase()
            "Tap", "Long Press" -> {
                val raw = fields["element"].orEmpty().removeSurrounding("[", "]").split(',')
                val bx = raw.getOrNull(0)?.trim()?.toIntOrNull()?.div(30)
                val by = raw.getOrNull(1)?.trim()?.toIntOrNull()?.div(30)
                if (bx != null && by != null) "$bx,$by" else fields["element"].orEmpty()
            }
            "ClickNode", "LongClickNode", "SetNodeText" -> {
                val hint = targetHint?.trim()?.take(80).orEmpty()
                if (hint.isNotEmpty()) hint else fields["node"].orEmpty().substringAfter('/', "")
            }
            "Type" -> fields["text"].orEmpty().trim().take(60)
            else -> fields.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value.take(40)}" }
        }
    }
}
