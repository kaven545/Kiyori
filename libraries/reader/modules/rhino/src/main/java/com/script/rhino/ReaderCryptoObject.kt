package com.script.rhino

import java.security.Key
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import org.mozilla.javascript.NativeJavaObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.lc.type.TypeInfoFactory

/**
 * JCA 返回 sun.* / Android provider 的私有实现。不能放行这些包，也不能把合法摘要变成 null。
 * 先以空对象建立公开 API 的成员表，再挂接真实实例；脚本只能看到该 API 的方法。
 * 不接受任意 staticType，避免把有宿主能力的对象伪装成允许的接口。
 */
internal class ReaderCryptoObject private constructor(scope: Scriptable?, value: Any, api: Class<*>) :
    NativeJavaObject(scope, null, TypeInfoFactory.GLOBAL.create(api)) {
    init { javaObject = value }

    companion object {
        fun wrap(scope: Scriptable?, value: Any): Scriptable? {
            val api = when (value) {
                is MessageDigest -> MessageDigest::class.java
                is Signature -> Signature::class.java
                is SecureRandom -> SecureRandom::class.java
                is KeyFactory -> KeyFactory::class.java
                is KeyPairGenerator -> KeyPairGenerator::class.java
                is Cipher -> Cipher::class.java
                is Mac -> Mac::class.java
                is KeyGenerator -> KeyGenerator::class.java
                is SecretKey -> SecretKey::class.java
                is Key -> Key::class.java
                else -> return null
            }
            return ReaderCryptoObject(scope, value, api)
        }
    }
}
