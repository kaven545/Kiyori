package com.kiyori.runtime.tools.agent.session

import java.util.concurrent.ConcurrentHashMap

/**
 * 两段式屏幕与目标租约管理器：
 * 1. 启动前按逻辑别名（ownerKey / screenKey）加锁，防止同一会话并发启动；
 * 2. 显示/任务绑定后按真实物理目标（primary 或 hosted:<displayId>）加锁，防止不同别名指向同一屏；
 * 3. 跨屏迁移按字典序同时锁住源与目标，避免死锁，任一步失败立即回滚已持锁。
 */
object ScreenLeaseManager {
    data class LeaseHolder(
        val runId: String,
        val ownerKey: String,
        val targetApp: String?,
        val acquiredAtUptimeMs: Long,
    )

    private val lock = Any()
    private val aliasHolders = HashMap<String, LeaseHolder>()
    private val physicalHolders = HashMap<String, LeaseHolder>()
    private val keysByRunId = ConcurrentHashMap<String, MutableSet<String>>()

    fun acquireAlias(aliasKey: String, holder: LeaseHolder): LeaseHolder? = synchronized(lock) {
        val existing = aliasHolders[aliasKey]
        if (existing != null && existing.runId != holder.runId) {
            return existing
        }
        // Unlike a hosted alias, the primary screen has a known physical target at
        // admission. A move or a direct action must exclude the whole agent run.
        if (aliasKey == "primary") bindPhysicalTarget(ScreenTarget.Primary, holder)?.let { return it }
        aliasHolders[aliasKey] = holder
        keysByRunId.getOrPut(holder.runId) { linkedSetOf() }.add("alias:$aliasKey")
        null
    }

    fun bindPhysicalTarget(target: ScreenTarget, holder: LeaseHolder): LeaseHolder? = synchronized(lock) {
        val key = physicalKeyOf(target)
        val existing = physicalHolders[key]
        if (existing != null && existing.runId != holder.runId) {
            return existing
        }
        physicalHolders[key] = holder
        keysByRunId.getOrPut(holder.runId) { linkedSetOf() }.add("phys:$key")
        null
    }

    // Observe also writes the session node cache. Reserve the same alias as a full run
    // before it can begin its control handover, plus the concrete display atomically.
    fun acquireHostedStep(agentId: String, target: ScreenTarget.Hosted, holder: LeaseHolder): LeaseHolder? =
        synchronized(lock) {
            val alias = "hosted:$agentId"
            val conflict = aliasHolders[alias] ?: physicalHolders[physicalKeyOf(target)]
            if (conflict != null) return@synchronized conflict
            acquireAlias(alias, holder)
            bindPhysicalTarget(target, holder)
        }

    fun acquirePairOrdered(
        firstTarget: ScreenTarget,
        secondTarget: ScreenTarget,
        holder: LeaseHolder,
    ): LeaseHolder? = synchronized(lock) {
        val keys = listOf(physicalKeyOf(firstTarget), physicalKeyOf(secondTarget)).distinct().sorted()
        for (key in keys) {
            val existing = physicalHolders[key]
            if (existing != null && existing.runId != holder.runId) {
                return existing
            }
        }
        val tracked = keysByRunId.getOrPut(holder.runId) { linkedSetOf() }
        for (key in keys) {
            physicalHolders[key] = holder
            tracked.add("phys:$key")
        }
        null
    }

    fun findPhysicalHolder(target: ScreenTarget): LeaseHolder? = synchronized(lock) {
        physicalHolders[physicalKeyOf(target)]
    }

    internal fun releaseTransferTarget(runId: String) = synchronized(lock) {
        val key = physicalKeyOf(ScreenTarget.Primary)
        if (physicalHolders[key]?.runId == runId && aliasHolders["primary"]?.runId != runId) {
            physicalHolders.remove(key)
            keysByRunId[runId]?.remove("phys:$key")
        }
    }

    fun findAliasHolder(aliasKey: String): LeaseHolder? = synchronized(lock) {
        aliasHolders[aliasKey]
    }

    fun releaseAll(runId: String): Unit = synchronized(lock) {
        val owned = keysByRunId.remove(runId) ?: return
        for (entry in owned) {
            when {
                entry.startsWith("alias:") -> {
                    val key = entry.removePrefix("alias:")
                    if (aliasHolders[key]?.runId == runId) aliasHolders.remove(key)
                }
                entry.startsWith("phys:") -> {
                    val key = entry.removePrefix("phys:")
                    if (physicalHolders[key]?.runId == runId) physicalHolders.remove(key)
                }
            }
        }
    }

    internal fun clearForTests() = synchronized(lock) {
        aliasHolders.clear()
        physicalHolders.clear()
        keysByRunId.clear()
    }

    private fun physicalKeyOf(target: ScreenTarget): String = when (target) {
        ScreenTarget.Primary -> "primary:0"
        is ScreenTarget.Hosted -> "hosted:${target.serverEpoch}:${target.displayId}"
    }
}
