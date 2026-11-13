package com.script.rhino

import android.os.Build
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/** 只暴露书源需要的值/内存操作，不因兼容一个方法开放整类文件或设备 API。 */
internal object ReaderScriptStaticApi {
    fun wrap(scope: Scriptable, javaClass: Class<*>): Scriptable? = when (javaClass.name) {
        "android.os.Build" -> namespace(scope, mapOf(
            "VERSION" to namespace(scope, mapOf("SDK_INT" to Build.VERSION.SDK_INT)),
        ))
        "android.os.Build\$VERSION" -> namespace(scope, mapOf("SDK_INT" to Build.VERSION.SDK_INT))
        "cn.hutool.core.util.ZipUtil" -> namespace(scope, mapOf(
            "unGzip" to function(scope) { args ->
                val bytes = Context.jsToJava(args.firstOrNull(), ByteArray::class.java) as ByteArray
                GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            },
        ))
        "java.lang.Thread" -> namespace(scope, mapOf(
            "sleep" to function(scope) { args ->
                // 分段检查同一 Rhino 协程的取消状态，长等待不能绕过规则中止。
                var remaining = Context.toNumber(args.firstOrNull()).toLong()
                require(remaining >= 0) { "timeout must not be negative" }
                while (remaining > 0) {
                    (Context.getCurrentContext() as? RhinoContext)?.ensureActive()
                    val part = minOf(remaining, 100L)
                    Thread.sleep(part)
                    remaining -= part
                }
                null
            },
        ))
        else -> null
    }

    private fun function(scope: Scriptable, action: (Array<out Any?>) -> Any?) =
        object : BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
            override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable?, args: Array<out Any?>): Any? {
                try {
                    return Context.javaToJS(action(args), scope)
                } catch (error: Exception) {
                    // 与 Rhino 的 Java 方法桥一致，让规则可以捕获无效输入，取消 Error 仍直接传播。
                    throw Context.throwAsScriptRuntimeEx(error)
                }
            }
        }

    private fun namespace(scope: Scriptable, members: Map<String, Any>): Scriptable = NativeObject().apply {
        parentScope = scope
        prototype = ScriptableObject.getObjectPrototype(scope)
        members.forEach { (name, value) -> defineProperty(name, value, ScriptableObject.READONLY or ScriptableObject.PERMANENT) }
        sealObject()
    }
}
