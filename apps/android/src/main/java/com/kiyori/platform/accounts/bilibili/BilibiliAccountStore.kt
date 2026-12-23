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

internal class BilibiliDirectory(
    val activeUid: Long? = null,
    val accounts: Map<Long, BilibiliAccount> = emptyMap(),
    val credentials: Map<Long, BilibiliCredential> = emptyMap(),
    val notes: Map<Long, String> = emptyMap(),
) {
    init {
        require(accounts.all { (id, account) -> id > 0 && account.uid == id })
        require(credentials.keys.all { it in accounts })
        require(notes.keys.all { it in accounts })
        require(activeUid == null || activeUid in credentials)
    }

    val active: BilibiliAccountRecord? get() = activeUid?.let {
        BilibiliAccountRecord(accounts.getValue(it), credentials.getValue(it))
    }

    fun save(record: BilibiliAccountRecord): BilibiliDirectory {
        val uid = record.account.uid
        return BilibiliDirectory(uid, accounts + (uid to record.account), credentials + (uid to record.credential), notes)
    }

    fun disconnect(uid: Long, remove: Boolean): BilibiliDirectory {
        require(uid in accounts)
        return BilibiliDirectory(
            activeUid.takeUnless { it == uid },
            if (remove) accounts - uid else accounts + (uid to accounts.getValue(uid).copy(valid = false)),
            credentials - uid,
            if (remove) notes - uid else notes,
        )
    }
}

internal interface BilibiliAccountStorage {
    fun read(): BilibiliDirectory
    fun write(directory: BilibiliDirectory)
    fun clear()
}

/** 与代理配置相同的设备绑定加密边界，文件永不进入系统备份与公共导出。 */
internal class BilibiliAccountStore(context: Context) : BilibiliAccountStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/bilibili.v1"))
    private val alias = "kiyori.bilibili.account.v1"
    private val aad = "Kiyori.Bilibili.Account.v1".toByteArray(Charsets.UTF_8)

    override fun read(): BilibiliDirectory {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return BilibiliDirectory()
        val payload = file.openRead().use { input ->
            require(input.channel.size() in 29L..MAX_BYTES.toLong())
            val bytes = input.readBytes()
            require(bytes.size in 29..MAX_BYTES)
            bytes
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
        cipher.updateAAD(aad)
        val json = JSONObject(cipher.doFinal(payload.copyOfRange(12, payload.size)).toString(Charsets.UTF_8))
        val version = json.getInt("version")
        require(version == 1 || version == 2)
        val entries = if (version == 1) org.json.JSONArray().put(json) else json.getJSONArray("entries")
        val accounts = linkedMapOf<Long, BilibiliAccount>()
        val credentials = mutableMapOf<Long, BilibiliCredential>()
        val notes = mutableMapOf<Long, String>()
        for (index in 0 until entries.length()) {
            val item = entries.getJSONObject(index)
            val uid = item.getLong("uid")
            require(uid !in accounts)
            accounts[uid] = BilibiliAccount(
                uid, item.getString("name"), item.getInt("level"), item.getBoolean("vip"),
                item.getLong("verifiedAt"), item.getBoolean("valid"),
            )
            if (item.has("cookie")) credentials[uid] = BilibiliCookiePolicy.parse(item.getString("cookie"))
            if (item.has("note")) notes[uid] = item.getString("note")
        }
        val active = if (version == 1) json.getLong("uid") else json.optLong("active").takeIf { it > 0L }
        return BilibiliDirectory(active, accounts, credentials, notes)
    }

    override fun write(directory: BilibiliDirectory) {
        val entries = org.json.JSONArray()
        directory.accounts.forEach { (uid, account) ->
            entries.put(JSONObject().put("uid", uid).put("name", account.name)
                .put("level", account.level).put("vip", account.vip).put("verifiedAt", account.verifiedAt)
                .put("valid", account.valid).put("cookie", directory.credentials[uid]?.header)
                .put("note", directory.notes[uid]))
        }
        val json = JSONObject().put("version", 2).put("entries", entries).put("active", directory.activeUid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        require(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        val payload = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        require(payload.size <= MAX_BYTES)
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

    private companion object { const val MAX_BYTES = 2 * 1024 * 1024 }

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
