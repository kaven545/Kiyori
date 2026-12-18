package com.kiyori.runtime.tools.agent

/**
 * 进展感知循环与往返震荡守卫（通用逻辑，零应用硬编码）：
 * 1. 检测所有 A↔B↔A 无进展往返（无论使用系统 Back、ClickNode 返回箭头还是 Tap 左上角返回，也不受 snapshotId 变化影响）；
 * 2. 将「页面身份」与「进展变化」解耦：
 *    - 同一页面连续点击确实推动状态变化（例如计算器连按 1111/10000、逐层返回不同页面）时绝不误杀；
 *    - 无进展重复或无理由重进已满足的子页时，先警告纠偏，再次拟重复则在发前直接拦截并强制重新规划，预算耗尽后止损。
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

    sealed class PreDispatchVerdict {
        object Allow : PreDispatchVerdict()
        data class BlockAndReplan(val guidance: String) : PreDispatchVerdict()
        data class Stop(val reason: String) : PreDispatchVerdict()
    }

    private data class ActionSignature(
        val stepNumber: Int,
        val packageName: String,
        val actionName: String,
        val targetKey: String,
        val isBackIntent: Boolean,
        val isClearIntent: Boolean,
        val sourcePageKey: String,
        val destPageKey: String,
        val sourceStateDigest: String,
        val destStateDigest: String,
        val progressChanged: Boolean,
        val deltaSummary: String,
    )

    private val history = ArrayDeque<ActionSignature>()
    private val pageTrail = ArrayDeque<String>()
    private var backOscillationCount = 0
    private var sameActionStreak = 0
    private var clearRetryOscillationCount = 0
    private var consecutiveWaitCount = 0
    private var consecutiveStaticScrollCount = 0
    private var blockedReplanCount = 0
    private var lastScrollDirectionKey: String? = null
    private var lastScrollPageSignature: String? = null

    fun formatRecentTrace(limit: Int = 8): String {
        if (history.isEmpty()) return ""
        return history.takeLast(limit).joinToString(" -> ") { e ->
            val stepPrefix = if (e.stepNumber > 0) "#${e.stepNumber} " else ""
            val tgt = if (e.targetKey.isNotBlank() && e.targetKey != e.actionName) "(${e.targetKey.take(18)})" else ""
            val rawEff = when {
                e.deltaSummary.isNotBlank() -> e.deltaSummary
                    .removePrefix("已证实语义内容变化：")
                    .removePrefix("已证实状态变更：")
                    .removePrefix("已证实页面切换至")
                    .take(28)
                e.progressChanged -> "CHANGED"
                else -> "NO_EFFECT"
            }
            val pageFlag = if (e.sourcePageKey.isNotEmpty() && e.destPageKey.isNotEmpty() && e.sourcePageKey != e.destPageKey) {
                "换页"
            } else {
                "同页"
            }
            "$stepPrefix${e.actionName}$tgt[$pageFlag,$rawEff]"
        }
    }

    /**
     * 兼容既有单测签名：无显式前后页状态时沿用核心重复与往返检测。
     */
    fun recordAndEvaluate(
        packageName: String?,
        action: ParsedAgentAction,
        targetHint: String? = null,
        pageSignature: String? = null,
    ): Verdict = recordTransitionAndEvaluate(
        packageName = packageName,
        action = action,
        targetHint = targetHint,
        sourcePageKey = pageSignature,
        destPageKey = null,
        progressChanged = false,
        hasTransitionEvidence = false,
    )

    /**
     * 在动作发送前检查是否即将重复已警告过的无进展往返，或无理由重进已确认满足的子页。
     */
    fun evaluateBeforeDispatch(
        packageName: String?,
        action: ParsedAgentAction,
        targetHint: String?,
        currentPageKey: String?,
        satisfiedSubgoalSummary: String? = null,
    ): PreDispatchVerdict {
        val actionName = action.actionName?.trim().orEmpty()
        if (action.metadata != "do" || actionName.isEmpty()) return PreDispatchVerdict.Allow

        // 1. 若明确拟重新进入「本轮已核验满足任务目标的子页」：直接发前拦截并引导完成下一步
        if (!satisfiedSubgoalSummary.isNullOrBlank()) {
            blockedReplanCount++
            if (blockedReplanCount >= 3) {
                return PreDispatchVerdict.Stop(
                    "模型多次尝试重复进入已完成核验的选项页（$satisfiedSubgoalSummary），已自动停止以避免死循环。",
                )
            }
            return PreDispatchVerdict.BlockAndReplan(
                "PRE-DISPATCH BLOCKED: $satisfiedSubgoalSummary is ALREADY verified in this run. " +
                    "Do NOT re-enter this subpage! Navigate back out of settings or proceed directly to the next uncompleted goal step.",
            )
        }

        // 1.5 发前拦截同页冗余清屏：若本页刚刚已经清过屏并紧接着输入了 1-2 步有效前缀（如 C -> 8 使 formula=""→"8"），
        // 模型又拟再次点击 清除/C/AC 时，必须在发前直接拦截，保留当前输入并引导继续按下一位按键，杜绝 C→8→C→8 死循环。
        val normalizedPkg = packageName.orEmpty().trim()
        val curPage = currentPageKey.orEmpty()
        val isClear = isClearResetIntent(actionName, targetHint)
        if (isClear && curPage.isNotEmpty() && history.size >= 2) {
            val recentTail = history.takeLast(3)
            val lastEntry = recentTail.last()
            if (lastEntry.packageName == normalizedPkg &&
                lastEntry.sourcePageKey == curPage &&
                lastEntry.destPageKey == curPage &&
                !lastEntry.isClearIntent &&
                !lastEntry.isBackIntent &&
                lastEntry.progressChanged
            ) {
                val priorClearIndex = recentTail.indexOfLast {
                    it.packageName == normalizedPkg &&
                        it.sourcePageKey == curPage &&
                        it.destPageKey == curPage &&
                        it.isClearIntent
                }
                val stepsSinceClear = if (priorClearIndex >= 0) (recentTail.size - 1) - priorClearIndex else -1
                if (stepsSinceClear in 1..2) {
                    blockedReplanCount++
                    if (blockedReplanCount >= 3) {
                        val traceSuffix = formatRecentTrace(5).takeIf { it.isNotBlank() }?.let { "（最近轨迹：$it）" }.orEmpty()
                        return PreDispatchVerdict.Stop(
                            "模型在同页已清屏并输入前缀后多次试图重复清屏，已自动停止以避免无限循环。$traceSuffix",
                        )
                    }
                    val enteredDesc = lastEntry.deltaSummary.ifBlank { lastEntry.targetKey }.take(40)
                    return PreDispatchVerdict.BlockAndReplan(
                        "PRE-DISPATCH BLOCKED: You ALREADY cleared the input on this page and just made valid input progress ($enteredDesc). " +
                            "Do NOT press Clear/C/AC again—that would erase your own input! Keep the current screen content and press the NEXT key/character in the sequence.",
                    )
                }
            }
        }

        // 2. 若已发生过一次 A->B->A 无进展往返，且当前又在页面 A 试图执行同一个重新进入动作：发前拦截！
        val isBack = isBackIntent(actionName, action.fields, targetHint)
        val targetKey = buildTargetKey(actionName, action.fields, targetHint, isBack)
        if (!isBack && backOscillationCount >= warnAfterCycles && curPage.isNotEmpty()) {
            val repeatedEntry = history.any { prev ->
                prev.packageName == normalizedPkg &&
                    prev.sourcePageKey == curPage &&
                    prev.targetKey == targetKey &&
                    !prev.isBackIntent &&
                    !prev.progressChanged
            }
            if (repeatedEntry) {
                blockedReplanCount++
                if (blockedReplanCount >= 2 || backOscillationCount >= stopAfterCycles) {
                    return PreDispatchVerdict.Stop(
                        "检测到无进展页面往返循环（反复进入并退出同一页面），已自动停止以避免无限循环。",
                    )
                }
                return PreDispatchVerdict.BlockAndReplan(
                    "PRE-DISPATCH BLOCKED: You are trying to re-enter the same page that already produced no new progress. " +
                        "Choose a DIFFERENT action (for example leave the current settings screen, return to the main view, or proceed to the next step).",
                )
            }
        }
        return PreDispatchVerdict.Allow
    }

    /**
     * 在观察到动作后页面（或无后置观察时）记录真实跃迁并评估循环状态。
     */
    fun recordTransitionAndEvaluate(
        packageName: String?,
        action: ParsedAgentAction,
        targetHint: String? = null,
        sourcePageKey: String? = null,
        destPageKey: String? = null,
        progressChanged: Boolean = false,
        hasTransitionEvidence: Boolean = true,
        stepNumber: Int = 0,
        sourceStateDigest: String = "",
        destStateDigest: String = "",
        deltaSummary: String = "",
    ): Verdict {
        val actionName = action.actionName?.trim().orEmpty()
        if (action.metadata != "do" || actionName.isEmpty()) return Verdict.Allow

        // 1. 连续 Wait 无进展检测
        if (actionName == "Wait") {
            sameActionStreak = 0
            consecutiveStaticScrollCount = 0
            if (hasTransitionEvidence && progressChanged) {
                consecutiveWaitCount = 0
                return Verdict.Allow
            }
            consecutiveWaitCount++
            if (consecutiveWaitCount >= 4) {
                return Verdict.Stop("连续多次等待后页面仍无预期进展，已自动停止。")
            }
            if (consecutiveWaitCount >= 3) {
                return Verdict.Warn(
                    "LOOP WARNING: You called Wait $consecutiveWaitCount times in a row without making progress. " +
                        "Inspect the current screen: take a concrete action, call finish if ready, or call Take_over if stuck.",
                )
            }
            return Verdict.Allow
        }
        consecutiveWaitCount = 0

        // 2. Swipe / ScrollNode 触底无变化检测
        if (actionName == "Swipe" || actionName == "ScrollNode") {
            sameActionStreak = 0
            val dirKey = if (actionName == "ScrollNode") {
                "scroll:${targetHint?.takeIf { it.isNotBlank() } ?: action.fields["node"].orEmpty().substringAfterLast('/')}:${action.fields["direction"].orEmpty()}"
            } else {
                "swipe:${action.fields["start"].orEmpty()}->${action.fields["end"].orEmpty()}"
            }
            val effectiveSig = destPageKey?.takeIf { it.isNotBlank() } ?: sourcePageKey
            val stuckScroll = if (hasTransitionEvidence) {
                !progressChanged && dirKey == lastScrollDirectionKey && effectiveSig == lastScrollPageSignature
            } else {
                !effectiveSig.isNullOrBlank() && dirKey == lastScrollDirectionKey && effectiveSig == lastScrollPageSignature
            }
            if (stuckScroll) {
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
            lastScrollPageSignature = effectiveSig
            return Verdict.Allow
        }
        consecutiveStaticScrollCount = 0
        lastScrollDirectionKey = null
        lastScrollPageSignature = null

        val normalizedPkg = packageName.orEmpty().trim()
        val isBack = isBackIntent(actionName, action.fields, targetHint)
        val isClear = isClearResetIntent(actionName, targetHint)
        val targetKey = buildTargetKey(actionName, action.fields, targetHint, isBack)
        val srcPage = sourcePageKey.orEmpty()
        val dstPage = destPageKey.orEmpty()

        val current = ActionSignature(
            stepNumber = stepNumber,
            packageName = normalizedPkg,
            actionName = if (isBack) "BACK_NAV" else actionName,
            targetKey = targetKey,
            isBackIntent = isBack,
            isClearIntent = isClear,
            sourcePageKey = srcPage,
            destPageKey = dstPage,
            sourceStateDigest = sourceStateDigest,
            destStateDigest = destStateDigest,
            progressChanged = progressChanged,
            deltaSummary = deltaSummary,
        )

        // 3. 同页重复相同动作检测：
        // 若具备前后观测且确实推动了输入/状态进展（如连打 1111/10000、逐层返回不同页面），绝不误杀！
        val previous = history.lastOrNull()
        val isProgressiveRepeat = hasTransitionEvidence && progressChanged && (
            !isBack || (srcPage.isNotEmpty() && dstPage.isNotEmpty() && srcPage != dstPage)
            )
        if (previous != null &&
            previous.packageName == current.packageName &&
            previous.actionName == current.actionName &&
            previous.targetKey == current.targetKey &&
            !isProgressiveRepeat
        ) {
            sameActionStreak++
        } else {
            sameActionStreak = 0
        }

        // 3.5 同页清屏反复重试震荡检测（仅在冗余清屏动作本身抹掉已有输入时递增，绝不在清屏后的空屏首键输入上双倍计数误杀）
        var redundantClearTriggered = false
        if (history.size >= 2) {
            val oneBack = history[history.size - 1]
            val samePageClearCycle = current.isClearIntent &&
                srcPage.isNotEmpty() &&
                oneBack.sourcePageKey == srcPage &&
                !oneBack.isClearIntent &&
                history.takeLast(4).any { prev ->
                    prev.sourcePageKey == srcPage &&
                        prev.isClearIntent &&
                        (destStateDigest.isEmpty() || prev.destStateDigest.isEmpty() || destStateDigest == prev.destStateDigest)
                }
            if (samePageClearCycle) {
                redundantClearTriggered = true
                clearRetryOscillationCount++
            } else if (progressChanged && !isClear && !oneBack.isClearIntent) {
                clearRetryOscillationCount = 0
                blockedReplanCount = 0
            }
        }

        // 4. 通用 A <-> B <-> A 往返震荡检测（同时覆盖系统 Back、返回箭头 ClickNode、返回坐标 Tap 及页面拓扑往返）
        var oscillationDetected = false
        if (history.size >= 2) {
            val twoBack = history[history.size - 2]
            val oneBack = history[history.size - 1]
            val sameActionPair = twoBack.packageName == current.packageName &&
                twoBack.actionName == current.actionName &&
                (twoBack.targetKey == current.targetKey ||
                    actionName == "Tap" && srcPage == dstPage && srcPage == twoBack.sourcePageKey &&
                    nearbyTap(twoBack.targetKey, current.targetKey))
            val isBackAndReenter =
                (oneBack.isBackIntent && !current.isBackIntent && sameActionPair && twoBack.sourcePageKey == srcPage) ||
                    (current.isBackIntent && !oneBack.isBackIntent && twoBack.isBackIntent &&
                        oneBack.packageName == current.packageName &&
                        (!hasTransitionEvidence || srcPage.isNotEmpty() && twoBack.sourcePageKey == srcPage))
            if (isBackAndReenter) {
                oscillationDetected = true
            }
        }

        // 拓扑页面轨迹检测：A -> B -> A -> B（即使节点 ID 每次改变或动作在 Tap/ClickNode 间切换，也能精准捕获）
        if (srcPage.isNotEmpty() && dstPage.isNotEmpty() && srcPage != dstPage) {
            if (pageTrail.isNotEmpty() && pageTrail.last() != srcPage) pageTrail.clear()
            if (pageTrail.isEmpty()) {
                pageTrail.addLast(srcPage)
            }
            pageTrail.addLast(dstPage)
            while (pageTrail.size > 16) pageTrail.removeFirst()

            if (pageTrail.size >= 4) {
                val p3 = pageTrail[pageTrail.size - 1]
                val p2 = pageTrail[pageTrail.size - 2]
                val p1 = pageTrail[pageTrail.size - 3]
                val p0 = pageTrail[pageTrail.size - 4]
                if (p0 == p2 && p1 == p3 && p0 != p1) {
                    oscillationDetected = true
                }
            }
        }

        if (oscillationDetected) {
            backOscillationCount++
        } else if (!isBack && (!hasTransitionEvidence || progressChanged)) {
            backOscillationCount = 0
            blockedReplanCount = 0
            if (srcPage == dstPage && progressChanged) pageTrail.clear()
        }

        history.addLast(current)
        while (history.size > 16) history.removeFirst()

        val traceSuffix = formatRecentTrace(4).takeIf { it.isNotBlank() }?.let { "（最近轨迹：$it）" }.orEmpty()

        if (backOscillationCount >= stopAfterCycles) {
            return Verdict.Stop(
                "检测到连续无进展的页面往返循环（多次进入并退出同一页面），已自动停止以避免无限循环。$traceSuffix",
            )
        }
        if (clearRetryOscillationCount >= 2) {
            return Verdict.Stop(
                "检测到同页面反复清屏复位并重复输入同一按键，已自动停止以避免无限循环。$traceSuffix",
            )
        }
        if (sameActionStreak >= 3) {
            return Verdict.Stop(
                "检测到同一页面连续重复无效动作（$actionName），已自动停止以避免无限循环。$traceSuffix",
            )
        }
        if (backOscillationCount >= warnAfterCycles) {
            return Verdict.Warn(
                "LOOP WARNING: You already navigated between these two pages without new progress. " +
                    "Do NOT re-enter the same page again! Review [VERIFIED TASK FACTS]: if that setting/subgoal is already confirmed, " +
                    "leave the settings screen and proceed to the next uncompleted step, or call finish(message=\"...\") if the full goal is satisfied.",
            )
        }
        if (redundantClearTriggered && clearRetryOscillationCount >= 1) {
            return Verdict.Warn(
                "LOOP WARNING: You are repeatedly clearing (C/AC) and re-entering the same key on the same page. " +
                    "Do not clear or replay an accepted key. Check the latest formula before continuing.",
            )
        }
        if (sameActionStreak >= 2) {
            val guidance = if (actionName == "ClickNode" || actionName == "LongClickNode") {
                "LOOP WARNING: You repeated $actionName on the same node with no new progress. " +
                    "Do NOT repeat $actionName on this node—if it is a non-destructive tab, card, or navigation item, " +
                    "switch to do(action=\"Tap\", element=[u, v]) using its coordinates, or choose a different step / scroll / Take_over."
            } else {
                "LOOP WARNING: You repeated the same action ($actionName) with no new progress. " +
                    "Do not replay the action. Choose a different step, finish if complete, or call Take_over if blocked."
            }
            return Verdict.Warn(guidance)
        }
        return Verdict.Allow
    }

    fun reset() {
        history.clear()
        pageTrail.clear()
        backOscillationCount = 0
        sameActionStreak = 0
        clearRetryOscillationCount = 0
        consecutiveWaitCount = 0
        consecutiveStaticScrollCount = 0
        blockedReplanCount = 0
        lastScrollDirectionKey = null
        lastScrollPageSignature = null
    }

    private fun nearbyTap(a: String, b: String): Boolean {
        val left = a.split(',').mapNotNull(String::toIntOrNull)
        val right = b.split(',').mapNotNull(String::toIntOrNull)
        return left.size == 2 && right.size == 2 &&
            kotlin.math.abs(left[0] - right[0]) <= 4 && kotlin.math.abs(left[1] - right[1]) <= 2
    }

    private fun isClearResetIntent(actionName: String, targetHint: String?): Boolean {
        if (actionName != "ClickNode" && actionName != "Tap") return false
        val hint = targetHint?.trim()?.lowercase().orEmpty()
        return hint in setOf("c", "ac", "ce", "clear", "清空", "清除", "全部清除", "归零")
    }

    private fun isBackIntent(
        actionName: String,
        fields: Map<String, String>,
        targetHint: String?,
    ): Boolean {
        if (actionName == "Back") return true
        if (actionName == "ClickNode" && PhoneAgentProgressTracker.isNavigationBackLabel(targetHint)) {
            return true
        }
        if (actionName == "Tap") {
            val raw = fields["element"].orEmpty().removeSurrounding("[", "]").split(',')
            val x = raw.getOrNull(0)?.trim()?.toIntOrNull()
            val y = raw.getOrNull(1)?.trim()?.toIntOrNull()
            // 左上角标准导航返回箭头热区
            if (x != null && y != null && x in 0..175 && y in 0..140) {
                return true
            }
        }
        return false
    }

    private fun buildTargetKey(
        actionName: String,
        fields: Map<String, String>,
        targetHint: String?,
        isBack: Boolean,
    ): String {
        if (isBack) return "BACK_NAV"
        return when (actionName) {
            "Home" -> "Home"
            "Launch" -> fields["app"].orEmpty().trim().lowercase()
            "Tap", "Long Press" -> {
                val raw = fields["element"].orEmpty().removeSurrounding("[", "]").split(',')
                val bx = raw.getOrNull(0)?.trim()?.toIntOrNull()?.div(30)
                val by = raw.getOrNull(1)?.trim()?.toIntOrNull()?.div(30)
                if (bx != null && by != null) "$bx,$by" else fields["element"].orEmpty()
            }
            "ClickNode", "LongClickNode" -> {
                val hint = targetHint?.trim()?.take(80).orEmpty()
                if (hint.isNotEmpty()) hint else fields["node"].orEmpty().substringAfter('/', "")
            }
            "SetNodeText", "Type" -> "[text]"
            else -> fields.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value.take(40)}" }
        }
    }
}
