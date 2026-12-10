package com.webtoapp.embedded

import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 同一 owner 的并发协调器：
 * - [exclusive] 保护短耗时目录/数据库/分类变更（毫秒级），嵌套调用继承租约不重入死锁；
 * - [forProject] 按项目 ID 隔离重型操作（如 APK 构建），构建项目 A 时绝不阻塞项目 B 的读写；
 * - [withBuildLease] / [requireProjectNotBuilding] 协调构建与更新/删除/清理，防止构建输入被中途破坏。
 */
object AppStudioOperations {
    private val catalogMutex = Mutex()
    private val projectMutexes = ConcurrentHashMap<Long, Mutex>()
    private val activeBuildProjects = ConcurrentHashMap.newKeySet<Long>()

    private class CatalogLease : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<CatalogLease>
    }

    private class ProjectLease(val projectIds: Set<Long>) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<ProjectLease>
    }

    suspend fun <T> exclusive(block: suspend () -> T): T {
        if (currentCoroutineContext()[CatalogLease] != null) return block()
        return catalogMutex.withLock { withContext(CatalogLease()) { block() } }
    }

    suspend fun <T> forProject(projectId: Long, block: suspend () -> T): T {
        if (projectId <= 0L) return block()
        val existing = currentCoroutineContext()[ProjectLease]?.projectIds.orEmpty()
        if (projectId in existing) return block()
        val mutex = projectMutexes.computeIfAbsent(projectId) { Mutex() }
        return mutex.withLock {
            withContext(ProjectLease(existing + projectId)) { block() }
        }
    }

    suspend fun <T> withBuildLease(projectId: Long, block: suspend () -> T): T {
        if (projectId <= 0L) return block()
        return forProject(projectId) {
            activeBuildProjects.add(projectId)
            try {
                block()
            } finally {
                activeBuildProjects.remove(projectId)
            }
        }
    }

    fun isProjectBuilding(projectId: Long): Boolean =
        projectId > 0L && (projectId in activeBuildProjects || WebToAppBuildSessionManager.isBuilding(projectId))

    fun requireProjectNotBuilding(projectId: Long) {
        if (isProjectBuilding(projectId)) {
            throw IllegalStateException("BUSY: 项目 #$projectId 正在构建中，请等待完成或先取消构建")
        }
    }
}
