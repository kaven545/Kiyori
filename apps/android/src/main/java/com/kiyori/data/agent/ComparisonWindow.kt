package com.kiyori.data.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun SourcePreview.version(material: ProjectMaterial, first: Int, last: Int) = SourceVersion(
    material.chatId, material.relativePath, material.observedAt, identity, rawSha, first, last,
    sha256Of(excerpt(first, last).toByteArray()), observedAt,
)

// 原件只在前台明确打开的窗口内持有。授权或文件变化时丢弃整个窗口，绝不改用新正文。
internal class ComparisonWindow(
    val task: AgentTask, val originals: List<SourcePreview>, val pages: List<VerifiedPage>,
    val quotes: List<EvidenceQuote>, val findings: List<Finding>, val request: String?,
) {
    val missingCurrent get() = task.phase == TaskPhase.REVIEW && when (task.plan.next?.stage) {
        EvidenceStage.LOCATE_A -> quotes.none { it.id.startsWith("A") }
        EvidenceStage.LOCATE_B -> quotes.none { it.id.startsWith("B") }
        else -> false
    }
    val bothMissing get() = missingCurrent && quotes.isEmpty() &&
        task.plan.steps.take(2).all { it == task.plan.next || it.acceptedRun != null }

    suspend fun recheck() = withContext(Dispatchers.IO) {
        originals.forEach { it.recheck() }
        originals.forEach { it.validate() }
    }
}
