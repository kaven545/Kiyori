package com.kiyori.data.preferences

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ArchivePasswordRecord(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val password: String,
    val match: String = "",
    val note: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastUsedAt: Long = 0L,
) {
    override fun toString(): String = "ArchivePasswordRecord(id=$id, password=<redacted>)"
}

data class ArchivePasswordBatchImportResult(
    val addedCount: Int,
    val skippedDuplicateCount: Int,
    val records: List<ArchivePasswordRecord>,
)

enum class ArchivePasswordStrength {
    WEAK,
    FAIR,
    GOOD,
    STRONG,
}

/** 只有本机 noBackupFilesDir 保存密文；密钥不可导出，解密失败不覆盖原记录。 */
class ArchivePasswordVault private constructor(private val file: AtomicFile, private val suppliedKey: ((Boolean) -> SecretKey)?) {
    constructor(context: Context) : this(AtomicFile(File(context.noBackupFilesDir, "archive_passwords.v1")), null)
    internal constructor(file: File, key: (Boolean) -> SecretKey) : this(AtomicFile(file), key)
    private val alias = "kiyori_archive_passwords_v1"
    private val json = Json { ignoreUnknownKeys = true }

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
        json.decodeFromString<List<ArchivePasswordRecord>>(cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8))
    }

    fun save(record: ArchivePasswordRecord) = synchronized(lock) {
        validateRecord(record)
        val records = read().filterNot { it.id == record.id } + record
        require(records.size <= MAX_RECORDS) { "密码箱最多保存 $MAX_RECORDS 项" }
        write(records)
    }

    fun delete(id: String) = synchronized(lock) { write(read().filterNot { it.id == id }) }

    fun deleteMany(ids: Set<String>): List<ArchivePasswordRecord> = synchronized(lock) {
        val remaining = read().filterNot { it.id in ids }
        write(remaining)
        remaining
    }

    fun togglePin(id: String, nowMillis: Long = System.currentTimeMillis()): List<ArchivePasswordRecord> = synchronized(lock) {
        val current = read()
        val updated = current.map { record ->
            if (record.id == id) record.copy(pinned = !record.pinned, updatedAt = nowMillis) else record
        }
        write(updated)
        updated
    }

    fun saveBatch(
        incoming: List<ArchivePasswordRecord>,
        skipDuplicates: Boolean = true,
    ): ArchivePasswordBatchImportResult = synchronized(lock) {
        incoming.forEach(::validateRecord)
        val existing = read().toMutableList()
        var added = 0
        var skipped = 0
        for (item in incoming) {
            val duplicate = skipDuplicates && existing.any {
                it.password == item.password && it.match.equals(item.match, ignoreCase = true)
            }
            if (duplicate) {
                skipped++
            } else {
                require(existing.size < MAX_RECORDS) { "密码箱最多保存 $MAX_RECORDS 项，请精简导入内容或清理旧记录" }
                existing += item
                added++
            }
        }
        if (added > 0) {
            write(existing)
        }
        ArchivePasswordBatchImportResult(added, skipped, existing.toList())
    }

    fun remember(filename: String, password: String) = synchronized(lock) {
        val match = filename.take(MAX_MATCH_LENGTH)
        if (read().none { it.match == match && it.password == password }) {
            val now = System.currentTimeMillis()
            save(
                ArchivePasswordRecord(
                    label = filename.take(MAX_LABEL_LENGTH),
                    password = password,
                    match = match,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    private fun validateRecord(record: ArchivePasswordRecord) {
        require(
            record.label.isNotBlank() &&
                record.label.length <= MAX_LABEL_LENGTH &&
                record.password.isNotEmpty() &&
                record.password.length <= MAX_PASSWORD_LENGTH &&
                record.match.length <= MAX_MATCH_LENGTH &&
                record.note.length <= MAX_NOTE_LENGTH,
        ) { "请检查名称、密码、匹配条件及备注长度" }
    }

    private fun write(records: List<ArchivePasswordRecord>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true)); cipher.updateAAD(alias.toByteArray())
        val bytes = byteArrayOf(1) + cipher.iv + cipher.doFinal(json.encodeToString(records).toByteArray())
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) } catch (error: Throwable) { file.failWrite(out); throw error }
    }

    companion object {
        const val MAX_RECORDS = 100
        const val MAX_LABEL_LENGTH = 120
        const val MAX_PASSWORD_LENGTH = 1024
        const val MAX_MATCH_LENGTH = 200
        const val MAX_NOTE_LENGTH = 300
        private val lock = Any()
    }
}

/** 手输密码仅在进程中短暂传递；工具参数、历史和诊断只携带不透明引用。 */
internal object ArchivePasswordTickets {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun put(password: String): String = UUID.randomUUID().toString().also { values[it] = password }
    fun take(ticket: String?): String? = ticket?.let(values::remove)
}

internal fun archivePasswordMatchTokens(match: String): List<String> =
    match.split(',', '，', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }

internal fun archivePasswordRecordMatchesFilename(record: ArchivePasswordRecord, filename: String): Boolean {
    if (record.match.isBlank()) return true
    val tokens = archivePasswordMatchTokens(record.match)
    if (tokens.isEmpty()) return true
    return tokens.any { token -> filename.contains(token, ignoreCase = true) }
}

/** 返回会按顺序参与匹配的密码记录，供自动解压与匹配测试共用同一排序规则。 */
internal fun matchArchivePasswordRecords(
    records: List<ArchivePasswordRecord>,
    filename: String,
): List<ArchivePasswordRecord> {
    if (filename.isBlank()) return emptyList()
    return records
        .filter { archivePasswordRecordMatchesFilename(it, filename) }
        .sortedWith(
            compareBy<ArchivePasswordRecord>(
                { it.match.isBlank() },
                { !it.pinned },
                { -archivePasswordMatchTokens(it.match).maxOfOrNull(String::length).orZero() },
                { -maxOf(it.lastUsedAt, it.updatedAt) },
            ),
        )
}

internal fun archivePasswordCandidates(records: List<ArchivePasswordRecord>, filename: String): List<String> =
    matchArchivePasswordRecords(records, filename).map { it.password }.distinct()

private fun Int?.orZero(): Int = this ?: 0

/**
 * 解析批量导入文本。支持三种单行格式：
 * 1) 仅密码：`123456`
 * 2) `名称 | 密码`
 * 3) `名称 | 密码 | 匹配规则`（可选第四段为备注）
 */
internal fun parseBatchArchivePasswordLines(
    rawText: String,
    nowMillis: Long = System.currentTimeMillis(),
): List<ArchivePasswordRecord> {
    val result = mutableListOf<ArchivePasswordRecord>()
    var autoIndex = 1
    rawText.lineSequence().forEach { rawLine ->
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
        val parts = if (trimmed.contains('|')) trimmed.split('|') else emptyList()
        val record = if (parts.size >= 2) {
            val label = parts[0].trim().take(ArchivePasswordVault.MAX_LABEL_LENGTH)
            val password = parts[1].trim().take(ArchivePasswordVault.MAX_PASSWORD_LENGTH)
            val match = parts.getOrNull(2)?.trim().orEmpty().take(ArchivePasswordVault.MAX_MATCH_LENGTH)
            val note = parts.getOrNull(3)?.trim().orEmpty().take(ArchivePasswordVault.MAX_NOTE_LENGTH)
            if (password.isEmpty()) null else ArchivePasswordRecord(
                label = label.ifBlank { "导入密码 #$autoIndex" },
                password = password,
                match = match,
                note = note,
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        } else {
            val password = trimmed.take(ArchivePasswordVault.MAX_PASSWORD_LENGTH)
            val preview = if (password.length <= 4) "常用密码 #$autoIndex" else "常用密码 #$autoIndex (${password.take(2)}…)"
            ArchivePasswordRecord(
                label = preview.take(ArchivePasswordVault.MAX_LABEL_LENGTH),
                password = password,
                match = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        }
        if (record != null) {
            result += record
            autoIndex++
        }
    }
    return result
}

internal fun evaluateArchivePasswordStrength(password: String): ArchivePasswordStrength {
    if (password.length < 6) return ArchivePasswordStrength.WEAK
    var score = 0
    if (password.length >= 8) score++
    if (password.length >= 12) score++
    if (password.any { it.isLowerCase() }) score++
    if (password.any { it.isUpperCase() }) score++
    if (password.any { it.isDigit() }) score++
    if (password.any { !it.isLetterOrDigit() }) score++
    return when {
        score <= 2 -> ArchivePasswordStrength.WEAK
        score == 3 -> ArchivePasswordStrength.FAIR
        score in 4..5 -> ArchivePasswordStrength.GOOD
        else -> ArchivePasswordStrength.STRONG
    }
}

internal fun generateStrongArchivePassword(
    length: Int = 16,
    includeSymbols: Boolean = true,
    random: SecureRandom = SecureRandom(),
): String {
    val safeLength = length.coerceIn(8, 64)
    val lower = "abcdefghjkmnpqrstuvwxyz"
    val upper = "ABCDEFGHJKMNPQRSTUVWXYZ"
    val digits = "23456789"
    val symbols = "!@#\$%^&*-_+="
    val buckets = buildList {
        add(lower)
        add(upper)
        add(digits)
        if (includeSymbols) add(symbols)
    }
    val allChars = buckets.joinToString("")
    val chars = CharArray(safeLength)
    // 确保每类字符至少出现一次，并打乱位置。
    buckets.forEachIndexed { index, bucket ->
        chars[index] = bucket[random.nextInt(bucket.length)]
    }
    for (i in buckets.size until safeLength) {
        chars[i] = allChars[random.nextInt(allChars.length)]
    }
    for (i in chars.lastIndex downTo 1) {
        val j = random.nextInt(i + 1)
        val tmp = chars[i]
        chars[i] = chars[j]
        chars[j] = tmp
    }
    return String(chars)
}
