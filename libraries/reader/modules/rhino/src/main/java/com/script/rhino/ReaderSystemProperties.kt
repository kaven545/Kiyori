package com.script.rhino

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 书源用 System 属性在共享库、登录、正文脚本之间传递临时状态。
 * 同 UID 嵌入时不能读写宿主 JVM 属性，故只向脚本公开独立的进程内属性表。
 * http.agent 是既有书源的 UA 输入，仅在初始化时复制这个公开值。
 */
internal object ReaderSystemProperties {
    private val values = ConcurrentHashMap<String, String>().apply {
        System.getProperty("http.agent")?.let { put("http.agent", it) }
    }

    fun members(scope: Scriptable): Map<String, Any> =
        listOf("getProperty", "setProperty", "clearProperty").associateWith { name ->
            object : BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
                override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable?, args: Array<out Any?>): Any? {
                    val required = if (name == "setProperty") 2 else 1
                    if (args.size < required || args.take(required).any { it == null }) {
                        throw Context.reportRuntimeError("$name requires $required non-null arguments")
                    }
                    val key = Context.toString(args[0])
                    if (key.isEmpty()) throw Context.reportRuntimeError("Property key must not be empty")
                    val result = when (name) {
                        "getProperty" -> values[key] ?: args.getOrNull(1)?.let(Context::toString)
                        "setProperty" -> values.put(key, Context.toString(args[1]))
                        else -> values.remove(key)
                    }
                    return Context.javaToJS(result, scope)
                }
            }
        }
}
