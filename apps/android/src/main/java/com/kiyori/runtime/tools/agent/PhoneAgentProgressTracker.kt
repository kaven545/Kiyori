package com.kiyori.runtime.tools.agent

import android.graphics.Rect
import com.kiyori.runtime.tools.agent.session.ObservationBundle
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 通用跨页面任务事实账本与页面状态归一化器（零应用硬编码）：
 * 1. 从语义节点树解析结构化节点，支持坐标命中反查（用于 Tap/LongPress 一致风控）；
 * 2. 将「页面身份（pageIdentityKey）」与「可变进度状态（mutableStateDigest）」分离：
 *    - 同一页面排除快照编号、时钟、纯数字读数后保持稳定身份；
 *    - 表达式增长、单选切换等可变内容进入进度摘要，防止把合法重复按键误判为死循环；
 * 3. 自动关联同一水平行内的单选/勾选/开关控件与兄弟文本标签，沉淀带 snapshotId 的跨页已核验事实，
 *    同时供给规划器与最终独立核验器，并在人工接管或应用重启时自动失效。
 */
internal class PhoneAgentProgressTracker {

    data class ParsedSummaryNode(
        val nodeId: String,
        val rawLine: String,
        val role: String,
        val resourceId: String,
        val bounds: Rect?,
        val enabled: Boolean,
        val clickable: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
        val selected: Boolean,
        val editable: Boolean,
        val password: Boolean,
        val text: String,
        val description: String,
    ) {
        val displayLabel: String?
            get() = when {
                text.isNotBlank() && text != "[password]" -> text
                description.isNotBlank() -> description
                else -> null
            }

        val area: Long
            get() = bounds?.let { it.width().toLong().coerceAtLeast(0L) * it.height().toLong().coerceAtLeast(0L) }
                ?: Long.MAX_VALUE
    }

    data class PageObservationState(
        val snapshotId: String,
        val packageName: String,
        val windowId: Int,
        /** 客户端侧用于防循环、进度结算与跨页事实账本的语义页面身份，严禁回传服务端发前校验。 */
        val pageIdentityKey: String,
        val pageTitle: String,
        val mutableStateDigest: String,
        val activeSelections: Map<String, String>, // 选项标签 -> 证据来源 ("checked" / "selected")
        val nodes: List<ParsedSummaryNode>,
        /** 服务端观察原样下发的派发页面身份，客户端仅透传不重算。 */
        val dispatchPageKey: String = "",
    ) {
        /** 与预览反馈过滤及 Coordinator.currentPageKey 对齐的同域页面键。 */
        val feedbackPageKey: String
            get() = dispatchPageKey.ifBlank { pageIdentityKey }
    }

    data class VerifiedTaskFact(
        val key: String,
        val pageIdentityKey: String,
        val pageTitle: String,
        val confirmedSelection: String,
        val summary: String,
        val snapshotId: String,
        val evidenceKind: String,
        val stepNumber: Int,
        val sourceEntryLabel: String?,
        val matchesTaskGoal: Boolean,
    )

    data class ActionEffectSettlement(
        val settledStatus: ReceiptStatus,
        val progressMade: Boolean,
        val pageChanged: Boolean,
        val stateChanged: Boolean,
        val summary: String,
    )

    private val verifiedFacts = LinkedHashMap<String, VerifiedTaskFact>()
    private var lastObservedState: PageObservationState? = null
    private var taskGoalNormalized: String = ""

    fun reset(taskGoal: String = "") {
        verifiedFacts.clear()
        lastObservedState = null
        taskGoalNormalized = taskGoal.trim()
    }

    fun invalidateAll() {
        verifiedFacts.clear()
        lastObservedState = null
    }

    fun latestState(): PageObservationState? = lastObservedState

    fun allFacts(): List<VerifiedTaskFact> = verifiedFacts.values.toList()

    /**
     * 解析当前观察，生成稳定的 pageIdentityKey、mutableStateDigest 与已核验单选/勾选状态，并更新跨页事实账本。
     */
    fun recordObservation(
        bundle: ObservationBundle,
        stepNumber: Int,
        incomingEntryLabel: String? = null,
    ): PageObservationState {
        val summary = bundle.nodeSummary ?: bundle.accessibilityObservation?.agentSummary.orEmpty()
        val nodes = parseNodes(summary)
        val pkg = bundle.boundWindow?.packageName?.takeIf { it.isNotBlank() }
            ?: bundle.accessibilityObservation?.packageName.orEmpty()
        val winId = bundle.boundWindow?.windowId ?: bundle.accessibilityObservation?.windowId ?: 0
        val displayH = bundle.coordinateSpace.displayHeight.coerceAtLeast(1)

        val pageTitle = extractPageTitle(nodes, displayH)
        val serverDispatchKey = bundle.pageKey.trim()
        val computedIdentity = computePageIdentityKey(pkg, winId, nodes, serverDispatchKey)
        val activeSelections = extractCheckedOrSelectedOptions(nodes)
        val mutableDigest = computeMutableStateDigest(
            nodes = nodes,
            activeSelections = activeSelections,
            frameContentDigest = bundle.frameContentDigest,
        )

        val state = PageObservationState(
            snapshotId = bundle.snapshotId,
            packageName = pkg,
            windowId = winId,
            pageIdentityKey = computedIdentity,
            pageTitle = pageTitle,
            mutableStateDigest = mutableDigest,
            activeSelections = activeSelections,
            nodes = nodes,
            dispatchPageKey = serverDispatchKey,
        )

        // 自动沉淀跨页已核验状态事实（仅记录明确语义证据 checked=true/selected=true 的可选控件）
        if (activeSelections.isNotEmpty()) {
            val selectedLabels = activeSelections.keys.toList()
            val joined = selectedLabels.joinToString("、")
            val factKey = "selection:$computedIdentity"
            val existing = verifiedFacts[factKey]
            val entryHint = incomingEntryLabel?.trim()?.takeIf { it.isNotEmpty() && !isNavigationBackLabel(it) }
                ?: existing?.sourceEntryLabel
                ?: pageTitle.takeIf { it.isNotBlank() }
            val matchesGoal = taskGoalNormalized.isNotBlank() &&
                selectedLabels.any { lbl -> lbl.length >= 2 && taskGoalNormalized.contains(lbl, ignoreCase = true) }
            val titlePart = if (pageTitle.isNotBlank()) "页面「$pageTitle」" else "当前选项页"
            verifiedFacts[factKey] = VerifiedTaskFact(
                key = factKey,
                pageIdentityKey = computedIdentity,
                pageTitle = pageTitle,
                confirmedSelection = joined,
                summary = "${titlePart}已确认选中「$joined」",
                snapshotId = bundle.snapshotId,
                evidenceKind = "SEMANTIC_SELECTION",
                stepNumber = stepNumber,
                sourceEntryLabel = entryHint,
                matchesTaskGoal = matchesGoal,
            )
        }

        lastObservedState = state
        return state
    }

    /**
     * 使用动作前后的两次真实观察结算上一步效果：区分 ACCEPTED / EFFECT_OBSERVED / NO_EFFECT。
     */
    fun settleTransition(
        before: PageObservationState,
        after: PageObservationState,
        actionName: String,
    ): ActionEffectSettlement {
        val pageChanged = before.pageIdentityKey != after.pageIdentityKey ||
            before.packageName != after.packageName ||
            before.windowId != after.windowId
        val selectionChanged = before.activeSelections != after.activeSelections
        val stateChanged = before.mutableStateDigest != after.mutableStateDigest
        val deltaSummary = if (stateChanged && !pageChanged) {
            describeSemanticDelta(before.nodes, after.nodes)
        } else null

        val progressMade = pageChanged || selectionChanged || stateChanged
        return when {
            selectionChanged -> {
                val nowSelected = after.activeSelections.keys.joinToString("、").ifEmpty { "已更新" }
                ActionEffectSettlement(
                    settledStatus = ReceiptStatus.EFFECT_OBSERVED,
                    progressMade = true,
                    pageChanged = pageChanged,
                    stateChanged = true,
                    summary = "已证实状态变更：当前选中「$nowSelected」",
                )
            }
            pageChanged -> {
                val dest = after.pageTitle.ifBlank { after.packageName.ifBlank { "新页面" } }
                ActionEffectSettlement(
                    settledStatus = ReceiptStatus.EFFECT_OBSERVED,
                    progressMade = true,
                    pageChanged = true,
                    stateChanged = stateChanged,
                    summary = "已证实页面切换至「$dest」",
                )
            }
            stateChanged -> ActionEffectSettlement(
                settledStatus = ReceiptStatus.EFFECT_OBSERVED,
                progressMade = true,
                pageChanged = false,
                stateChanged = true,
                summary = if (!deltaSummary.isNullOrBlank()) {
                    "已证实语义内容变化：$deltaSummary"
                } else {
                    "已证实当前页面内容/输入产生变化"
                },
            )
            actionName == "Wait" -> ActionEffectSettlement(
                settledStatus = ReceiptStatus.ACCEPTED,
                progressMade = false,
                pageChanged = false,
                stateChanged = false,
                summary = "等待后页面未见明显变化",
            )
            else -> ActionEffectSettlement(
                settledStatus = ReceiptStatus.NO_EFFECT,
                progressMade = false,
                pageChanged = false,
                stateChanged = false,
                summary = "动作已受理但画面与语义状态未见预期变化",
            )
        }
    }

    /**
     * 检查模型拟点击的入口标签是否对应一个「本轮已核验满足任务目标的设置/选项子页」；
     * 若目标已满足且处于父页，提示或拦截无理由重进。
     */
    fun findSatisfiedFactForEntryLabel(currentPageKey: String, clickedLabel: String?): VerifiedTaskFact? {
        val cleaned = clickedLabel?.trim()?.takeIf { it.length >= 2 } ?: return null
        if (isNavigationBackLabel(cleaned)) return null
        return verifiedFacts.values.firstOrNull { fact ->
            fact.matchesTaskGoal &&
                fact.pageIdentityKey != currentPageKey &&
                (
                    (fact.sourceEntryLabel != null && labelsRoughlyMatch(cleaned, fact.sourceEntryLabel)) ||
                        (fact.pageTitle.isNotBlank() && labelsRoughlyMatch(cleaned, fact.pageTitle))
                    )
        }
    }

    /**
     * 供规划器消费的结构化跨页已核验事实提示（只包含运行时真实语义证据，绝不采纳模型自述）。
     */
    fun formatForPlannerPrompt(): String? {
        if (verifiedFacts.isEmpty()) return null
        return buildString {
            appendLine("[VERIFIED TASK FACTS (runtime evidence in this run)]")
            verifiedFacts.values.forEachIndexed { index, fact ->
                val goalTag = if (fact.matchesTaskGoal) " [GOAL SUBGOAL SATISFIED — DO NOT RE-ENTER]" else ""
                appendLine("${index + 1}. ${fact.summary} (evidence=${fact.evidenceKind}, snapshot=${fact.snapshotId}, step=${fact.stepNumber})$goalTag")
            }
            append("Rule: Do NOT re-enter any option/settings subpage already confirmed above; leave settings or move directly to the next uncompleted step.")
        }
    }

    /**
     * 供最终独立核验器消费的跨页事实摘要（解决最终页不可见前置设置单选状态的问题）。
     */
    fun formatForCompletionVerifier(): String {
        if (verifiedFacts.isEmpty()) return "none"
        return verifiedFacts.values.joinToString("; ") { fact ->
            "${fact.summary} [evidence=${fact.evidenceKind}, snapshot=${fact.snapshotId}, step=${fact.stepNumber}]"
        }
    }

    companion object {
        private val boundsRegex = Regex("""bounds=\[(\d+),(\d+)\s*-\s*(\d+),(\d+)]|bounds=\[(\d+),(\d+)]\[(\d+),(\d+)]""")
        private val roleRegex = Regex("""\brole=([^\s]+)""")
        private val idRegex = Regex("""\bid=([^\s]+)""")
        private val textRegex = Regex("""\btext=([^\n]*?)\s+description=""")
        private val descRegex = Regex("""\bdescription=([^\n]*)$""")

        private val BACK_LABELS = setOf(
            "返回", "上一页", "转到上一层级", "向上导航", "navigate up", "back", "go back",
        )

        fun isNavigationBackLabel(label: String?): Boolean {
            val cleaned = label?.trim()?.lowercase().orEmpty()
            if (cleaned.isEmpty()) return false
            return BACK_LABELS.any { cleaned == it || cleaned.startsWith("$it ") || cleaned.contains("navigate up") || cleaned.contains("返回上一") }
        }

        private fun labelsRoughlyMatch(a: String, b: String): Boolean {
            val na = a.trim().lowercase()
            val nb = b.trim().lowercase()
            if (na.isEmpty() || nb.isEmpty()) return false
            return na == nb || na.contains(nb) || nb.contains(na)
        }

        fun parseNodes(summary: String?): List<ParsedSummaryNode> {
            if (summary.isNullOrBlank()) return emptyList()
            val out = ArrayList<ParsedSummaryNode>()
            for (line in summary.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                val firstSpace = trimmed.indexOf(' ')
                if (firstSpace <= 0) continue
                val nodeId = trimmed.substring(0, firstSpace)
                val role = roleRegex.find(trimmed)?.groupValues?.getOrNull(1).orEmpty()
                val resId = idRegex.find(trimmed)?.groupValues?.getOrNull(1).orEmpty()
                val text = textRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val desc = descRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val bounds = boundsRegex.find(trimmed)?.let { m ->
                    val l = (m.groupValues[1].ifEmpty { m.groupValues[5] }).toIntOrNull()
                    val t = (m.groupValues[2].ifEmpty { m.groupValues[6] }).toIntOrNull()
                    val r = (m.groupValues[3].ifEmpty { m.groupValues[7] }).toIntOrNull()
                    val b = (m.groupValues[4].ifEmpty { m.groupValues[8] }).toIntOrNull()
                    if (l != null && t != null && r != null && b != null && r > l && b > t) Rect(l, t, r, b) else null
                }
                out += ParsedSummaryNode(
                    nodeId = nodeId,
                    rawLine = trimmed,
                    role = role,
                    resourceId = resId,
                    bounds = bounds,
                    enabled = !trimmed.contains(" enabled=false"),
                    clickable = trimmed.contains(" click=true"),
                    checkable = trimmed.contains(" checkable=true"),
                    checked = trimmed.contains(" checked=true"),
                    selected = trimmed.contains(" selected=true"),
                    editable = trimmed.contains(" edit=true"),
                    password = text == "[password]" || trimmed.contains(" password=true"),
                    text = text,
                    description = desc,
                )
            }
            return out
        }

        /**
         * 坐标点击风控反查：查找包含 (x, y) 的最精确可见控件及可点击/可勾选父容器，合并其语义摘要供 PhoneActionPolicy 核查。
         */
        fun findHitNodeDescription(summary: String?, x: Int, y: Int): String? {
            if (summary.isNullOrBlank()) return null
            val nodes = parseNodes(summary)
            val hits = nodes.filter { n ->
                val b = n.bounds
                b != null && x >= b.left && x <= b.right && y >= b.top && y <= b.bottom
            }.sortedBy { it.area }
            if (hits.isEmpty()) return null
            val relevant = hits.take(3)
            return relevant.joinToString(" | ") { it.rawLine }
        }

        fun extractPageTitle(nodes: List<ParsedSummaryNode>, displayHeight: Int): String {
            val headerLimitY = (displayHeight * 0.18f).toInt().coerceAtLeast(120)
            // 优先匹配顶部栏中带真实 text 的非可点击标题（如 action_bar_title / TextView），绝不把仅有 description 的图标按钮（如「历史记录」icon1）误作页面标题
            val textTitles = nodes.filter { n ->
                val b = n.bounds
                val txt = n.text.trim()
                b != null &&
                    b.top < headerLimitY &&
                    txt.isNotEmpty() &&
                    txt != "[password]" &&
                    !isNavigationBackLabel(txt) &&
                    !isVolatileNumericOrClock(txt) &&
                    !n.checkable &&
                    !n.editable &&
                    txt.length in 2..24
            }.sortedWith(
                compareBy<ParsedSummaryNode> { !it.resourceId.contains("title", ignoreCase = true) }
                    .thenBy { it.clickable }
                    .thenBy { it.bounds?.top ?: Int.MAX_VALUE }
                    .thenBy { it.bounds?.left ?: Int.MAX_VALUE },
            )
            return textTitles.firstOrNull()?.text?.trim().orEmpty()
        }

        /**
         * 提取当前页面所有明确处于 checked=true 或 selected=true 的选项标签：
         * - 优先读取控件自身文本；
         * - 若单选钮/复选框/开关本身无文本，按同一水平行带关联最近的可读非纯数字兄弟标签；
         * - 绝不把普通非 checkable 文本节点的 checked=false 当成“未选中”。
         */
        fun extractCheckedOrSelectedOptions(nodes: List<ParsedSummaryNode>): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            val checkableControls = nodes.filter { n ->
                val isSelectableRole = n.checkable ||
                    n.role.contains("RadioButton", ignoreCase = true) ||
                    n.role.contains("CheckBox", ignoreCase = true) ||
                    n.role.contains("Switch", ignoreCase = true) ||
                    n.role.contains("CompoundButton", ignoreCase = true)
                isSelectableRole && (n.checked || n.selected)
            }
            if (checkableControls.isEmpty()) return result

            val textNodes = nodes.filter { n ->
                val lbl = n.displayLabel
                !lbl.isNullOrBlank() &&
                    !n.checkable &&
                    !isNavigationBackLabel(lbl) &&
                    !isVolatileNumericOrClock(lbl) &&
                    n.bounds != null
            }

            for (ctrl in checkableControls) {
                val evidence = if (ctrl.checked) "checked" else "selected"
                val ownLabel = ctrl.displayLabel?.takeIf { !isVolatileNumericOrClock(it) }
                if (!ownLabel.isNullOrBlank()) {
                    result[ownLabel] = evidence
                    continue
                }
                val cb = ctrl.bounds ?: continue
                val ctrlCenterY = cb.centerY()
                // 在同一水平行带（或同一卡片上半区）寻找最近的非纯数字主标签
                val rowCandidate = textNodes
                    .filter { t ->
                        val tb = t.bounds!!
                        val verticalOverlap = min(cb.bottom, tb.bottom) - max(cb.top, tb.top)
                        val centerDy = abs(ctrlCenterY - tb.centerY())
                        val maxAllowedDy = max(cb.height(), 96)
                        (verticalOverlap > 0 || centerDy <= maxAllowedDy) &&
                            t.displayLabel!!.length <= 28
                    }
                    .minWithOrNull(
                        compareBy<ParsedSummaryNode> { abs(ctrlCenterY - it.bounds!!.centerY()) }
                            .thenBy { it.bounds!!.top }
                            .thenBy { it.displayLabel!!.length },
                    )
                val resolved = rowCandidate?.displayLabel
                if (!resolved.isNullOrBlank()) {
                    result[resolved] = evidence
                }
            }
            return result
        }

        fun computePageIdentityKey(
            packageName: String,
            windowId: Int,
            nodes: List<ParsedSummaryNode>,
            serverPageKey: String = "",
        ): String {
            if (nodes.isEmpty() && serverPageKey.isNotBlank()) {
                return serverPageKey
            }
            val landmarks = nodes.mapNotNull { n ->
                val lbl = n.displayLabel
                val token = when {
                    // Localized expressions ("86减 2") are mutable even when they contain words.
                    // Some calculators remove empty formula/result views altogether.
                    n.resourceId.substringAfterLast('/') in setOf("formula", "expression", "result") -> null
                    n.editable || n.password -> n.resourceId.ifBlank { n.role }
                    !lbl.isNullOrBlank() && !isVolatileNumericOrClock(lbl) -> lbl.take(32)
                    n.resourceId.isNotBlank() -> n.resourceId.substringAfterLast('/').take(32)
                    else -> null
                }
                token
            }.distinct().take(18)
            val raw = "$packageName|$windowId|${landmarks.joinToString(";")}"
            return "$packageName#$windowId#${Integer.toHexString(raw.hashCode())}"
        }

        /**
         * 全量语义树内容指纹（不设 24 节点截断、不依赖易变纯数字白名单）：
         * - 覆盖全量可见节点的 resourceId / role / text / description / enabled / checked / selected，
         *   确保计算器公式（如 "" -> "860" -> "860减 25%" -> "663"）与结果框变化 100% 被捕获；
         * - 仅排除典型系统状态栏时钟节点（id 含 clock 且文本为 HH:MM），防止时钟跳动伪造进展；
         * - 无语义节点时使用纯像素感知摘要 [frameContentDigest]，彻底废弃对随机图片 UUID 链接求哈希。
         */
        fun computeMutableStateDigest(
            nodes: List<ParsedSummaryNode>,
            activeSelections: Map<String, String>,
            frameContentDigest: String? = null,
        ): String {
            if (nodes.isEmpty()) {
                val digest = frameContentDigest?.trim().orEmpty()
                return if (digest.isNotEmpty()) digest else "visual:static"
            }
            var hash = -0x340d631b7bdddcdbL
            val prime = 0x100000001b3L
            fun mixString(s: String) {
                hash = (hash xor s.length.toLong()) * prime
                for (ch in s) {
                    hash = (hash xor ch.code.toLong()) * prime
                }
            }
            for ((k, v) in activeSelections.entries.sortedBy { it.key }) {
                mixString("sel:$k=$v")
            }
            for (n in nodes) {
                val resShort = n.resourceId.substringAfterLast('/')
                val safeText = if (n.password) "[pwd]" else n.text.take(96)
                val safeDesc = if (n.password) "" else n.description.take(96)
                if (isSystemClockNode(resShort, safeText)) continue
                mixString(n.role.substringAfterLast('.'))
                mixString(resShort)
                mixString(safeText)
                mixString(safeDesc)
                val flags = (if (n.enabled) 1 else 0) or
                    (if (n.checked) 2 else 0) or
                    (if (n.selected) 4 else 0) or
                    (if (n.editable) 8 else 0)
                hash = (hash xor flags.toLong()) * prime
            }
            return "sem:${java.lang.Long.toHexString(hash)}"
        }

        private fun isSystemClockNode(shortResId: String, text: String): Boolean {
            val idLower = shortResId.lowercase()
            if (idLower != "clock" && !idLower.endsWith("_clock")) return false
            return CLOCK_ONLY_REGEX.matches(text.trim())
        }

        private val CLOCK_ONLY_REGEX = Regex("""^\d{1,2}:\d{2}(:\d{2})?$""")

        /**
         * 提取前后两帧语义树的精简差量描述（例如 `formula: "" -> "860减 25%"`、`result: "" -> "645"`），
         * 直接回传给规划器与循环诊断日志，让每一步是否生效一目了然。
         */
        fun describeSemanticDelta(
            before: List<ParsedSummaryNode>,
            after: List<ParsedSummaryNode>,
        ): String? {
            if (before.isEmpty() || after.isEmpty()) return null
            fun nodeSlotKey(n: ParsedSummaryNode, index: Int): String {
                val res = n.resourceId.substringAfterLast('/')
                return if (res.isNotBlank()) "id:$res" else "idx:$index:${n.role.substringAfterLast('.')}"
            }
            val beforeMap = LinkedHashMap<String, ParsedSummaryNode>()
            before.forEachIndexed { idx, n ->
                val key = nodeSlotKey(n, idx)
                if (!beforeMap.containsKey(key)) beforeMap[key] = n
            }
            val changes = mutableListOf<String>()
            after.forEachIndexed { idx, n ->
                if (changes.size >= 3) return@forEachIndexed
                if (n.password) return@forEachIndexed
                val key = nodeSlotKey(n, idx)
                val prev = beforeMap[key] ?: return@forEachIndexed
                val labelName = n.resourceId.substringAfterLast('/').ifBlank { n.role.substringAfterLast('.') }
                if (isSystemClockNode(labelName, n.text)) return@forEachIndexed
                if (prev.password) return@forEachIndexed
                if (prev.text != n.text && n.editable && labelName !in setOf("formula", "expression")) {
                    changes += "$labelName: 已更新输入"
                } else if (prev.text != n.text) {
                    changes += "$labelName: \"${prev.text.take(24)}\"→\"${n.text.take(24)}\""
                } else if (prev.description != n.description) {
                    changes += "$labelName(desc): \"${prev.description.take(20)}\"→\"${n.description.take(20)}\""
                } else if (prev.checked != n.checked) {
                    changes += "$labelName(checked=${n.checked})"
                } else if (prev.selected != n.selected) {
                    changes += "$labelName(selected=${n.selected})"
                } else if (prev.enabled != n.enabled) {
                    changes += "$labelName(enabled=${n.enabled})"
                }
            }
            return changes.takeIf { it.isNotEmpty() }?.joinToString("，")
        }

        fun isVolatileNumericOrClock(text: String): Boolean {
            val s = text.trim()
            if (s.isEmpty() || s.length > 28) return false
            var hasDigit = false
            for (ch in s) {
                when {
                    ch.isDigit() -> hasDigit = true
                    ch in ".,:+-×÷*/%=()% −–—" -> Unit
                    else -> return false
                }
            }
            return hasDigit
        }
    }
}
