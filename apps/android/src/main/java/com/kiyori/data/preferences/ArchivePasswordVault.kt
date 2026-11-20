package com.kiyori.data.preferences

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ArchivePasswordRecord(val id: String = UUID.randomUUID().toString(), val label: String,
    val password: String, val match: String = "") {
    override fun toString(): String = "ArchivePasswordRecord(id=$id, password=<redacted>)"
}

/** 只有本机 noBackupFilesDir 保存密文；密钥不可导出，解密失败不覆盖原记录。 */
class ArchivePasswordVault private constructor(private val file: AtomicFile, private val suppliedKey: ((Boolean) -> SecretKey)?) {
    constructor(context: Context) : this(AtomicFile(File(context.noBackupFilesDir, "archive_passwords.v1")), null)
    internal constructor(file: File, key: (Boolean) -> SecretKey) : this(AtomicFile(file), key)
    private val alias = "kiyori_archive_passwords_v1"
    private fun key(create: Boolean): SecretKey {
        suppliedKey?.let { return it(create) }
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "密码箱密钥不可用，原记录已保留" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun read(): List<ArchivePasswordRecord> = synchronized(lock) {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return@synchronized emptyList()
        val bytes = file.openRead().use { input ->
            val buffer = ByteArray(1_048_577)
            var count = 0
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            buffer.copyOf(count)
        }
        require(bytes.size in 29..1_048_576 && bytes[0] == 1.toByte()) { "密码箱记录损坏，原记录已保留" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        cipher.updateAAD(alias.toByteArray())
        Json.decodeFromString<List<ArchivePasswordRecord>>(cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8))
    }
    fun save(record: ArchivePasswordRecord) = synchronized(lock) {
        require(record.label.isNotBlank() && record.label.length <= 120 && record.password.isNotEmpty() && record.password.length <= 1024 && record.match.length <= 200) { "请检查名称、密码及匹配条件长度" }
        val records = read().filterNot { it.id == record.id } + record
        require(records.size <= 100) { "密码箱最多保存 100 项" }
        write(records)
    }
    fun delete(id: String) = synchronized(lock) { write(read().filterNot { it.id == id }) }
    fun remember(filename: String, password: String) = synchronized(lock) {
        val match = filename.take(200)
        if (read().none { it.match == match && it.password == password })
            save(ArchivePasswordRecord(label = filename.take(120), password = password, match = match))
    }
    private fun write(records: List<ArchivePasswordRecord>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true)); cipher.updateAAD(alias.toByteArray())
        val bytes = byteArrayOf(1) + cipher.iv + cipher.doFinal(Json.encodeToString(records).toByteArray())
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) } catch (error: Throwable) { file.failWrite(out); throw error }
    }
    companion object { private val lock = Any() }
}

/** 手输密码仅在进程中短暂传递；工具参数、历史和诊断只携带不透明引用。 */
internal object ArchivePasswordTickets {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun put(password: String): String = UUID.randomUUID().toString().also { values[it] = password }
    fun take(ticket: String?): String? = ticket?.let(values::remove)
}

internal fun archivePasswordCandidates(records: List<ArchivePasswordRecord>, filename: String): List<String> =
    records.filter { it.match.isBlank() || filename.contains(it.match, ignoreCase = true) }
        .sortedBy { it.match.isBlank() }.map { it.password }.distinct()
