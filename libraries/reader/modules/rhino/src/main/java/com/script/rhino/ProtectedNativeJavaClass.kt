package com.script.rhino

import org.mozilla.javascript.NativeJavaClass
import org.mozilla.javascript.Scriptable

class ProtectedNativeJavaClass(
    scope: Scriptable,
    javaClass: Class<*>,
    private val protectedName: Set<String> = emptySet(),
    private val memberOverrides: Map<String, Any> = emptyMap(),
) : NativeJavaClass(scope, javaClass) {

    override fun has(
        name: String,
        start: Scriptable?
    ): Boolean {
        if (memberOverrides.containsKey(name)) return true
        if (protectedName.contains(name)) {
            return false
        }
        return super.has(name, start)
    }

    override fun get(name: String, start: Scriptable?): Any? {
        memberOverrides[name]?.let { return it }
        if (protectedName.contains(name)) {
            return NOT_FOUND
        }
        return super.get(name, start)
    }

    override fun put(
        name: String,
        start: Scriptable?,
        value: Any?
    ) {
        if (protectedName.contains(name) || memberOverrides.containsKey(name)) {
            return
        }
        super.put(name, start, value)
    }

    override fun unwrap(): Any? {
        return javaObject.toString()
    }

}
