package com.kiyori.integration.ai.accounts

import com.kiyori.capability.engines.QuotaKey

/**
 * Authoritative confidence level for grouping quota records in UI (Chapter 03.6 / B03-08..B03-10).
 */
enum class QuotaPoolConfidence {
    /** Server explicitly proved same subject + workspace + shared limit pool + same window. */
    PROVEN_SHARED_POOL,
    /** Same opaque subject across clients, but server only returned partial client-level limits. */
    POSSIBLE_SHARED_POOL,
    /** Separate workspace, incomparable opaque IDs, or distinct API billing source. */
    SEPARATE_SCOPE,
}

/**
 * Secret-free input snapshot for building [UsagePresentation].
 * Never contains raw tokens, raw emails, or private thread IDs.
 */
data class QuotaSourceRecord(
    val quotaKey: QuotaKey,
    val sourceLabel: String, // e.g. "Codex 官方登录", "ChatGPT 套餐"
    val workspaceLabel: String?,
    val serverSubjectRef: String?, // Opaque server subject ID when proven (NEVER raw email!)
    val serverPoolId: String?, // Authoritative server-declared shared limit pool ID
    val windowId: String?, // e.g. "5h" or "7d"
    val usedPercent: Int?, // 0..100 or null when unknown
    val resetsAtEpochSeconds: Long?,
    val observedAtMillis: Long,
    val stale: Boolean = false,
    val requestedEffort: String? = null,
    val reportedEffort: String? = null,
)

/**
 * Single rendered quota card/group in ChatStatisticsSheet and Account Center.
 */
data class UsagePresentationGroup(
    val groupId: String,
    val title: String,
    val confidence: QuotaPoolConfidence,
    val windowId: String?,
    val usedPercent: Int?, // null => show "暂无额度信息", NEVER render 0% or progress bar!
    val remainingPercent: Int?,
    val resetsAtEpochSeconds: Long?,
    val observedAtMillis: Long?,
    val statusText: String,
    val effortNotice: String?,
    val clientSubLimits: List<ClientSubLimitRow> = emptyList(),
)

data class ClientSubLimitRow(
    val sourceLabel: String,
    val workspaceLabel: String?,
    val usedPercent: Int?,
    val statusText: String,
)

/**
 * Pure read-only quota presentation builder (Chapter 03.6 / B03-08..B03-12).
 *
 * Strict invariants:
 * 1. NEVER merges or sums two records based on matching email or display name!
 * 2. Merges into a single [QuotaPoolConfidence.PROVEN_SHARED_POOL] group ONLY when server evidence
 *    explicitly confirms identical `(serverSubjectRef, billingWorkspaceRef, serverPoolId, windowId)`.
 *    When merged, takes the single latest authoritative snapshot (NEVER sums or averages!).
 * 3. Missing window or missing percentage renders as `"暂无额度信息"` with `usedPercent = null`
 *    (NEVER `0%`).
 * 4. Preserves requested vs server-reported effort mismatch notice without altering next-turn choice.
 */
object UsagePresentationBuilder {

    fun build(records: List<QuotaSourceRecord>): List<UsagePresentationGroup> {
        if (records.isEmpty()) {
            return listOf(
                UsagePresentationGroup(
                    groupId = "empty",
                    title = "暂无额度信息",
                    confidence = QuotaPoolConfidence.SEPARATE_SCOPE,
                    windowId = null,
                    usedPercent = null,
                    remainingPercent = null,
                    resetsAtEpochSeconds = null,
                    observedAtMillis = null,
                    statusText = "暂无额度信息",
                    effortNotice = null,
                ),
            )
        }

        // Partition into proven-shared buckets vs isolated per-scope records.
        val provenGroups = LinkedHashMap<String, MutableList<QuotaSourceRecord>>()
        val unmerged = mutableListOf<QuotaSourceRecord>()

        for (rec in records) {
            val subj = rec.serverSubjectRef?.takeIf { it.isNotBlank() }
            val ws = rec.quotaKey.billingWorkspaceRef?.takeIf { it.isNotBlank() }
            val pool = rec.serverPoolId?.takeIf { it.isNotBlank() }
            val win = rec.windowId?.takeIf { it.isNotBlank() }
            if (subj != null && ws != null && pool != null && win != null) {
                val poolKey = "$subj|$ws|$pool|$win"
                provenGroups.getOrPut(poolKey) { mutableListOf() }.add(rec)
            } else {
                unmerged.add(rec)
            }
        }

        val output = mutableListOf<UsagePresentationGroup>()

        // 1. Proven shared pool groups: take the single most recent authoritative snapshot (no summing!).
        for ((poolKey, members) in provenGroups) {
            val latest = members.maxBy { it.observedAtMillis }
            val pct = latest.usedPercent?.coerceIn(0, 100)
            val wsText = latest.workspaceLabel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val title = if (members.size > 1) "共享套餐额度$wsText" else "${latest.sourceLabel}$wsText"
            output += UsagePresentationGroup(
                groupId = "pool:$poolKey",
                title = title,
                confidence = if (members.size > 1) QuotaPoolConfidence.PROVEN_SHARED_POOL else QuotaPoolConfidence.SEPARATE_SCOPE,
                windowId = latest.windowId,
                usedPercent = pct,
                remainingPercent = pct?.let { 100 - it },
                resetsAtEpochSeconds = latest.resetsAtEpochSeconds,
                observedAtMillis = latest.observedAtMillis,
                statusText = formatStatusText(pct, latest.stale),
                effortNotice = formatEffortNotice(latest.requestedEffort, latest.reportedEffort),
                clientSubLimits = if (members.size > 1) {
                    members.map { m ->
                        ClientSubLimitRow(
                            sourceLabel = m.sourceLabel,
                            workspaceLabel = m.workspaceLabel,
                            usedPercent = m.usedPercent?.coerceIn(0, 100),
                            statusText = formatStatusText(m.usedPercent?.coerceIn(0, 100), m.stale),
                        )
                    }
                } else {
                    emptyList()
                },
            )
        }

        // 2. Unmerged records: strictly keep separate by QuotaKey scope (B03-09).
        val subjectCounts = unmerged.mapNotNull { it.serverSubjectRef?.takeIf { s -> s.isNotBlank() } }
            .groupingBy { it }
            .eachCount()

        for (rec in unmerged) {
            val pct = rec.usedPercent?.coerceIn(0, 100)
            val wsText = rec.workspaceLabel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val sameSubjectPartial = rec.serverSubjectRef != null &&
                (subjectCounts[rec.serverSubjectRef] ?: 0) > 1 &&
                rec.quotaKey.billingWorkspaceRef != null
            val confidence = if (sameSubjectPartial) {
                QuotaPoolConfidence.POSSIBLE_SHARED_POOL
            } else {
                QuotaPoolConfidence.SEPARATE_SCOPE
            }
            val baseStatus = formatStatusText(pct, rec.stale)
            val status = if (sameSubjectPartial) "$baseStatus · 可能共用套餐额度" else baseStatus
            output += UsagePresentationGroup(
                groupId = "scope:${rec.quotaKey.toOpaqueSlotId()}:${rec.windowId.orEmpty()}",
                title = "${rec.sourceLabel}$wsText",
                confidence = confidence,
                windowId = rec.windowId,
                usedPercent = pct,
                remainingPercent = pct?.let { 100 - it },
                resetsAtEpochSeconds = rec.resetsAtEpochSeconds,
                observedAtMillis = rec.observedAtMillis,
                statusText = status,
                effortNotice = formatEffortNotice(rec.requestedEffort, rec.reportedEffort),
            )
        }

        return output
    }

    private fun formatStatusText(usedPercent: Int?, stale: Boolean): String = when {
        usedPercent == null -> "暂无额度信息"
        stale -> "上次已用 $usedPercent%（可能已过期）"
        else -> "已用 $usedPercent% · 剩余 ${100 - usedPercent}%"
    }

    private fun formatEffortNotice(requested: String?, reported: String?): String? {
        if (requested.isNullOrBlank() || reported.isNullOrBlank()) return null
        if (requested.equals(reported, ignoreCase = true)) return null
        return "请求推理强度 $requested · 服务端实际 $reported（下轮设置未更改）"
    }
}
