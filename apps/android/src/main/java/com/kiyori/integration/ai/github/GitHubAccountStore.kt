package com.kiyori.integration.ai.github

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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 账号及待回调 PKCE 会话同在设备绑定存储；不进入系统备份和应用快照。 */
internal class GitHubAccountStore(context: Context) : GitHubAccountStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts/github.v1"))
    private val alias = "kiyori.github.account.v1"
    private val aad = "Kiyori.GitHub.Account.v1".toByteArray(Charsets.UTF_8)
    private val json = Json { ignoreUnknownKeys = true }

    override fun read(): GitHubAccountRecord? {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        val payload = file.openRead().use {
            require(it.channel.size() in 29..131_072)
            it.readBytes().also { bytes -> require(bytes.size in 29..131_072) }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
        cipher.updateAAD(aad)
        return json.decodeFromString<GitHubAccountRecord>(cipher.doFinal(payload.copyOfRange(12, payload.size)).toString(Charsets.UTF_8))
    }

    override fun write(record: GitHubAccountRecord) {
        val plain = json.encodeToString(record).toByteArray(Charsets.UTF_8)
        require(plain.size <= 131_044)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        require(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        val payload = cipher.iv + cipher.doFinal(plain)
        check(file.baseFile.parentFile!!.let { it.isDirectory || it.mkdirs() })
        val output = file.startWrite()
        try { output.write(payload); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
}
