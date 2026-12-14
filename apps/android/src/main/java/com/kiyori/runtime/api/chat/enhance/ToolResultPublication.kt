package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 调用位置才是批次内的身份：两个参数完全相同的调用也有两个结果。
 * 执行和审计仍即时进行；仅最终协议发布等待已完成前缀，避免同名 XML 结果交换归属。
 */
internal class ToolResultPublication(
    count: Int,
    private val prepare: suspend (ToolResult) -> ToolResult = { it },
    private val publishIntermediate: suspend (Int, ToolResult) -> Unit = { _, _ -> },
    private val publish: suspend (Int, ToolResult) -> Unit,
) {
    private val lock = Mutex()
    private val completed = arrayOfNulls<ToolResult>(count)
    private var publishedCount = 0
    private var publicationFailure: Throwable? = null

    /** 中间结果与终态发布共用同一把锁，避免并行调用交错写入共享流或越过失败状态。 */
    suspend fun intermediate(index: Int, result: ToolResult) = lock.withLock {
        publicationFailure?.let { throw it }
        check(index in completed.indices) { "Unknown tool position $index" }
        try {
            publishIntermediate(index, result)
        } catch (error: Throwable) {
            // 下游可能已收到部分内容；后续终态或中间结果都不能隐式重试同一段输出。
            publicationFailure = error
            throw error
        }
    }

    suspend fun complete(index: Int, result: ToolResult) = lock.withLock {
        publicationFailure?.let { throw it }
        check(completed[index] == null) { "Duplicate completion for tool position $index" }
        completed[index] = prepare(result)
        while (publishedCount < completed.size) {
            val next = completed[publishedCount] ?: break
            try {
                publish(publishedCount, next)
            } catch (error: Throwable) {
                // 下游可能已收到部分内容；不能由随后完成的调用隐式重试同一段输出。
                publicationFailure = error
                throw error
            }
            publishedCount++
        }
    }

    suspend fun results(): List<ToolResult> = lock.withLock {
        publicationFailure?.let { throw it }
        check(publishedCount == completed.size) { "Tool batch has incomplete publication" }
        completed.map { checkNotNull(it) }
    }
}
