package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.data.preferences.ApiPreferences
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * 请求级思考强度（1..5）协程/线程上下文覆盖。
 *
 * 用于语音唤醒对话等场景在不污染全局文字对话 `ApiPreferences.thinkingQualityLevel` 的前提下，
 * 透传本次请求的独立思考等级；通过 `ThreadLocal.asContextElement` 同时兼容挂起与 `runBlocking` 读取点。
 */
object RequestThinkingQualityOverride {
    private val localOverride = ThreadLocal<Int?>()

    fun current(): Int? = localOverride.get()?.coerceIn(1, 5)

    fun contextElement(level: Int?): CoroutineContext =
        if (level == null) {
            EmptyCoroutineContext
        } else {
            localOverride.asContextElement(level.coerceIn(1, 5))
        }

    suspend fun resolve(context: Context): Int =
        current() ?: ApiPreferences.getInstance(context).thinkingQualityLevelFlow.first()

    fun resolveBlocking(context: Context): Int =
        current() ?: runBlocking { ApiPreferences.getInstance(context).thinkingQualityLevelFlow.first() }
}
