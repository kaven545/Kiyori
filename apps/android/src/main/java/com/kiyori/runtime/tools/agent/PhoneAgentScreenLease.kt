package com.kiyori.runtime.tools.agent

import java.util.concurrent.ConcurrentHashMap

/** 同一屏幕同一时刻只能有一个规划循环；竞争失败立即返回，不排队重放旧任务。 */
internal object PhoneAgentScreenLease {
    private val owners = ConcurrentHashMap<String, Any>()
    fun acquire(screen: String, owner: Any): Boolean = owners.putIfAbsent(screen, owner) == null
    fun release(screen: String, owner: Any) { owners.remove(screen, owner) }
}
