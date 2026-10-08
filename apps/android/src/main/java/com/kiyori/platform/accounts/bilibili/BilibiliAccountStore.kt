package com.kiyori.platform.accounts.bilibili

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal interface BilibiliAccountStorage {
    fun read(): BilibiliAccountRecord?
    fun write(record: BilibiliAccountRecord)
    fun clear()
}

/** 与代理配置相同的设备绑定加密边界，文件永不进入系统备份与公共导出。 */
internal class BilibiliAccountStore(context: Context) : BilibiliAccountStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/bilibili.v1"))
    private val alias = "kiyori.bilibili.account.v1"
    private val aad = "Kiyori.Bilibili.Account.v1".toByteArray(Charsets.UTF_8)

    override fun read(): BilibiliAccountRecord? {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        val payload = file.openRead().use { input ->
            require(input.channel.size() in 29..65_536)
            val bytes = input.readBytes()
            require(bytes.size in 29..65_536)
            bytes
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
        cipher.updateAAD(aad)
        val json = JSONObject(cipher.doFinal(payload.copyOfRange(12, payload.size)).toString(Charsets.UTF_8))
        require(json.getInt("version") == 1)
        val account = BilibiliAccount(
            json.getLong("uid"), json.getString("name"), json.getInt("level"), json.getBoolean("vip"),
            json.getLong("verifiedAt"), json.getBoolean("valid"),
        )
        require(account.uid > 0)
        return BilibiliAccountRecord(account, BilibiliCookiePolicy.parse(json.getString("cookie")))
    }

    override fun write(record: BilibiliAccountRecord) {
        val account = record.account
        val json = JSONObject().put("version", 1).put("uid", account.uid).put("name", account.name)
            .put("level", account.level).put("vip", account.vip).put("verifiedAt", account.verifiedAt)
            .put("valid", account.valid).put("cookie", record.credential.header)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        require(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        val payload = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        check(file.baseFile.parentFile!!.let { it.isDirectory || it.mkdirs() })
        val output = file.startWrite()
        try {
            output.write(payload)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    override fun clear() {
        // AtomicFile.delete 不报告失败，删除后必须复核，不能在 UI 虚报退出成功。
        file.delete()
        check(!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists())
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Account key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
}
