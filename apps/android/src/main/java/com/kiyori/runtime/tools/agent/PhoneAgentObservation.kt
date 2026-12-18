package com.kiyori.runtime.tools.agent

import com.kiyori.platform.accessibility.AccessibilityObservation
import kotlinx.coroutines.CancellationException

internal data class PhoneAgentObservation(
    val image: String?,
    val dimensions: Pair<Int, Int>?,
    val nodes: AccessibilityObservation?,
    val diagnostic: String,
)

/** 安静等待是采集提示，不是截图权限。图像与节点分别报告，任何失效节点仍禁止用于输入。 */
internal suspend fun collectPhoneAgentObservation(
    tools: ToolImplementations,
    requiresNodes: Boolean,
    includeScreenshot: Boolean = true,
    capture: suspend () -> Pair<String?, Pair<Int, Int>?>,
): PhoneAgentObservation {
    val issues = mutableListOf<String>()
    suspend fun <T> attempt(label: String, block: suspend () -> T): T? = try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { issues += "$label: ${error.message ?: error.javaClass.simpleName}"; null }
    if (requiresNodes && attempt("Page settling", tools::awaitUiStable) != true) {
        issues += "Page is still changing; attempting a current capture without replaying input"
    }
    val frame = if (includeScreenshot) attempt("Screenshot", capture) else null
    if (includeScreenshot && frame?.first == null) issues += "No screenshot returned by the selected UI executor"
    // 节点放在耗时截图之后采集，避免截图等待期间把刚生成的所有引用提前作废。
    var nodes = if (requiresNodes) attempt("Hierarchy", tools::observeUi) else null
    val candidate = nodes
    if (candidate != null && attempt("Hierarchy freshness") { tools.isUiObservationCurrent(candidate.token) } != true) {
        // 视频播放、弹幕、计时器等持续触发内容更新时，只要窗口与滚动状态仍连续，节点级动作与完成核验可继续安全使用；
        // 若发生窗口切换、滚动或硬失效，则仍丢弃过期节点并阻止输入。
        if (attempt("Hierarchy window freshness") { tools.isUiObservationWindowCurrent(candidate.token) } == true) {
            issues += "Dynamic content is updating in the same window; prefer semantic node actions or finish verification"
        } else {
            nodes = null
            issues += "Hierarchy changed during capture; stale node and coordinate input remain blocked"
        }
    }
    if (requiresNodes && nodes == null) issues += "No current application hierarchy; refresh before input"
    return PhoneAgentObservation(frame?.first, frame?.second, nodes, issues.joinToString("; "))
}
