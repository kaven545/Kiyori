package com.script.rhino

import org.mozilla.javascript.Context
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

/**
 * 协程挂起后必须转移引擎实际使用的线程局部上下文，不能另外保存第二份 Context。
 * Rhino 1.9 已移除 VMBridge；固定版本改由 Context.currentContext 持有。
 * 公开 enter/exit 会改变嵌套计数，不能用于替代这里只做线程绑定/恢复的操作。
 * consumer-rules 保留 Rhino 成员名；字段变更时明确失败，不静默丢失挂起脚本上下文。
 */
internal object RhinoContextLocal {
    private val current: ThreadLocal<Context> by lazy {
        @Suppress("UNCHECKED_CAST")
        Context::class.java.getDeclaredField("currentContext").apply {
            isAccessible = true
        }.get(null) as ThreadLocal<Context>
    }

    /** 消费调用方的一次 enter；必须等线程绑定恢复后 exit，避免恢复已释放的 Context。 */
    suspend fun <T> withEnteredContext(context: RhinoContext, block: suspend () -> T): T =
        try {
            withContext(current.asContextElement(context)) { block() }
        } finally {
            Context.exit()
        }
}
