package com.kiyori.platform.engines

import android.content.Context
import com.kiyori.capability.engines.QuotaKey
import com.kiyori.platform.accounts.secure.AndroidKeystoreRegistrationCipher
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.runtime.engines.codex.CodexQuotaView
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Per-source encrypted device-local quota cache under `noBackupFilesDir/engine_links/v2_quota/`
 * (S01 / S02 / §3.5 / Q11).
 *
 * Security & isolation guarantees:
 * - Each [QuotaKey] maps to its own opaque SHA-256 slot filename (`slot_<hex>.enc`) with ZERO raw
 *   account emails, partition IDs, or workspace names in the path.
 * - Ciphertext AAD binds `(packageName, schemaVersion=2, slotId)` and decrypted payload verifies
 *   exact [QuotaKey] match so wrong-slot or cross-restoreGeneration ciphertext is ALWAYS rejected.
 * - Legacy unowned `codex_rate_limits.enc` is idempotently purged on initialization and NEVER
 *   attributed to any account.
 * - Corrupted JSON/ciphertext in one slot returns null without deleting other slots or auth records.
 */
class EncryptedQuotaStore(
    private val quotaRootDir: File,
    private val legacyRootDir: File,
    private val packageName: String,
    private val cipher: RegistrationCipher,
) {
    @Serializable
    private data class QuotaSlotEnvelope(
        val schemaVersion: Int = SCHEMA_VERSION,
        val key: QuotaKey,
        val view: CodexQuotaView,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    constructor(context: Context) : this(
        quotaRootDir = File(context.applicationContext.noBackupFilesDir, "engine_links/v2_quota"),
        legacyRootDir = File(context.applicationContext.noBackupFilesDir, "engine_links/v1"),
        packageName = context.applicationContext.packageName,
        cipher = AndroidKeystoreRegistrationCipher(LocalEngineLinkStore.KEY_ALIAS),
    )

    init {
        purgeLegacyUnownedRateLimitsFile()
    }

    /** Idempotently deletes legacy unowned `codex_rate_limits.enc` without touching anything else. */
    @Synchronized
    fun purgeLegacyUnownedRateLimitsFile(): Boolean {
        val legacy = File(legacyRootDir, "codex_rate_limits.enc")
        return runCatching {
            Files.deleteIfExists(legacy.toPath())
        }.getOrDefault(false)
    }

    @Synchronized
    fun read(expectedKey: QuotaKey): CodexQuotaView? {
        val slotId = expectedKey.toOpaqueSlotId()
        val file = slotFile(slotId)
        if (!file.isFile) return null
        val envelope = runCatching {
            val raw = cipher.decrypt(aad(slotId), file.readBytes())
            json.decodeFromString<QuotaSlotEnvelope>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (envelope.schemaVersion != SCHEMA_VERSION) return null
        if (envelope.key != expectedKey || envelope.view.key != expectedKey) return null
        // Restored disk snapshots are ALWAYS marked isFromDiskRestore = true until refreshed in-process.
        return envelope.view.copy(isFromDiskRestore = true)
    }

    @Synchronized
    fun write(view: CodexQuotaView): Boolean {
        val slotId = view.key.toOpaqueSlotId()
        val file = slotFile(slotId)
        return runCatching {
            val envelope = QuotaSlotEnvelope(
                schemaVersion = SCHEMA_VERSION,
                key = view.key,
                view = view.copy(isFromDiskRestore = false),
            )
            val bytes = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
            writeEncryptedAtomic(file, aad(slotId), bytes)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun delete(key: QuotaKey): Boolean {
        val file = slotFile(key.toOpaqueSlotId())
        return runCatching { Files.deleteIfExists(file.toPath()) }.getOrDefault(false)
    }

    /** Deletes all slots matching [predicate] (e.g. account revocation or restoreGeneration rotation). */
    @Synchronized
    fun deleteWhere(predicate: (QuotaKey) -> Boolean): Int {
        if (!quotaRootDir.isDirectory) return 0
        var removed = 0
        quotaRootDir.listFiles { f -> f.isFile && f.name.startsWith("slot_") && f.name.endsWith(".enc") }
            .orEmpty()
            .forEach { file ->
                val slotId = file.name.removePrefix("slot_").removeSuffix(".enc")
                val env = runCatching {
                    val raw = cipher.decrypt(aad(slotId), file.readBytes())
                    json.decodeFromString<QuotaSlotEnvelope>(String(raw, Charsets.UTF_8))
                }.getOrNull()
                if (env != null && predicate(env.key)) {
                    if (runCatching { Files.deleteIfExists(file.toPath()) }.getOrDefault(false)) {
                        removed++
                    }
                }
            }
        return removed
    }

    @Synchronized
    fun slotCount(): Int =
        quotaRootDir.listFiles { f -> f.isFile && f.name.startsWith("slot_") && f.name.endsWith(".enc") }?.size ?: 0

    private fun slotFile(slotId: String): File = File(quotaRootDir, "slot_$slotId.enc")

    private fun aad(slotId: String): ByteArray =
        "kiyori:quota:v2:$packageName:$slotId".toByteArray(Charsets.UTF_8)

    private fun writeEncryptedAtomic(target: File, aad: ByteArray, plaintext: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        val encrypted = cipher.encrypt(aad, plaintext)
        FileOutputStream(tmp).use { fos ->
            fos.write(encrypted)
            fos.fd.sync()
        }
        Files.move(
            tmp.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    companion object {
        const val SCHEMA_VERSION = 2
    }
}
