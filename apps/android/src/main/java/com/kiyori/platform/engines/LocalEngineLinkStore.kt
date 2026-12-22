package com.kiyori.platform.engines

import android.content.Context
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.accounts.secure.AndroidKeystoreRegistrationCipher
import com.kiyori.platform.accounts.secure.RegistrationCipher
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LocalBindingLink(
    val bindingId: String,
    val revision: Long,
    val restoreGeneration: String,
    val engineId: String,
    val runtimeId: String,
    val fundingKind: String,
    val registrationId: String? = null,
    val grantEpoch: Long? = null,
    val configId: String? = null,
    val actualModelId: String,
    val effortId: String? = null,
    val workspaceGrantId: String? = null,
    val remoteThreadId: String? = null,
    val commitTxnId: String? = null,
    val committed: Boolean = true,
    val usage: com.kiyori.capability.engines.EngineUsageReport? = null,
    val usageAtMillis: Long? = null,
)

@Serializable
data class LocalRunLink(
    val runId: String,
    val bindingId: String,
    val restoreGeneration: String,
    val hostEpoch: Long,
    val remoteThreadId: String? = null,
    val remoteTurnId: String? = null,
    val inputDigest: String,
)

@Serializable
data class DefaultEnginePreference(
    val engineId: String = "kiyori",
    val fundingKind: String = "existing_config",
    val registrationId: String? = null,
    val configId: String? = null,
    val modelId: String? = null,
    val effortId: String? = null,
    val firstChatGptPlanConfirmed: Boolean = false,
    val grantEpoch: Long? = null,
    val modelIndex: Int = 0,
    val webSearch: String = "live",
    val revision: Long = 0,
    val parentChatId: String? = null,
    val tools: Set<String> = DEFAULT_CODEX_TOOL_GROUPS,
    val hostGrantId: String? = null,
    val imageConfigId: String? = null,
    val guidance: String = "",
    val permissionPreset: String = "ask",
    val reasoningSummary: String = "detailed",
    val outputVerbosity: String = "high",
    val serviceTier: String = "standard",
    val followUpMode: String = "steer",
    val imageSourceMode: String = "codex_official",
    val codeModeEnabled: Boolean = true,
    val showContextUsage: Boolean = true,
    val autoArchiveDays: Int = 0,
    val defaultWorkspaceDir: String = "",
) {
    companion object {
        // Web search and image generation default to Codex's own official capabilities;
        // "web" and "image" remain opt-in Kiyori host supplements.
        val DEFAULT_CODEX_TOOL_GROUPS: Set<String> = setOf(
            "files",
            "terminal",
            "memory",
            "plan",
            "extensions",
        )
    }
}

/**
 * Device-only encrypted mapping store under `noBackupFilesDir/engine_links/v1/`.
 * Holds sensitive/local runtime links (`bindingId -> registration/thread/workspace`, `runId -> remoteTurnId`)
 * so Room database backups never carry live session pointers or active thread ownership.
 */
class LocalEngineLinkStore(
    private val rootDir: File,
    private val packageName: String,
    private val cipher: RegistrationCipher,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    constructor(context: Context) : this(
        rootDir = File(context.applicationContext.noBackupFilesDir, "engine_links/v1"),
        packageName = context.applicationContext.packageName,
        cipher = AndroidKeystoreRegistrationCipher(KEY_ALIAS),
    )

    @Synchronized
    fun currentRestoreGeneration(): String {
        rootDir.mkdirs()
        val file = File(rootDir, "restore_gen.enc")
        val aad = aad("meta", "restore_gen")
        if (file.isFile) {
            runCatching {
                String(cipher.decrypt(aad, file.readBytes()), Charsets.UTF_8).trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return rotateRestoreGeneration()
    }

    /**
     * Called after any Room database restore to immediately invalidate all prior device-local
     * thread/workspace/approval links so restored chats are read-only until explicitly re-bound.
     */
    @Synchronized
    fun rotateRestoreGeneration(): String {
        rootDir.mkdirs()
        val next = UUID.randomUUID().toString()
        writeEncryptedAtomic(File(rootDir, "restore_gen.enc"), aad("meta", "restore_gen"), next.toByteArray(Charsets.UTF_8))
        return next
    }

    @Synchronized
    fun saveBindingLink(link: LocalBindingLink) {
        val dir = File(rootDir, "bindings").apply { mkdirs() }
        val file = File(dir, "${sanitize(link.bindingId)}.enc")
        writeEncryptedAtomic(file, aad("binding", link.bindingId), json.encodeToString(link).toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun readBindingLink(bindingId: BindingId): LocalBindingLink? {
        val file = File(File(rootDir, "bindings"), "${sanitize(bindingId.value)}.enc")
        if (!file.isFile) return null
        val parsed = runCatching {
            val raw = cipher.decrypt(aad("binding", bindingId.value), file.readBytes())
            json.decodeFromString<LocalBindingLink>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return null
        return parsed.takeIf { it.restoreGeneration == currentRestoreGeneration() }
    }

    @Synchronized
    fun saveUsage(
        bindingId: BindingId, revision: Long, usage: com.kiyori.capability.engines.EngineUsageReport, now: Long,
    ) {
        val link = readBindingLink(bindingId) ?: return
        if (link.committed && link.revision == revision && link.restoreGeneration == currentRestoreGeneration()) {
            saveBindingLink(link.copy(usage = usage, usageAtMillis = now))
        }
    }

    @Synchronized
    fun deleteBindingLink(bindingId: BindingId) {
        File(File(rootDir, "bindings"), "${sanitize(bindingId.value)}.enc").delete()
    }

    @Synchronized
    fun saveRunLink(link: LocalRunLink) {
        val dir = File(rootDir, "runs").apply { mkdirs() }
        val file = File(dir, "${sanitize(link.runId)}.enc")
        writeEncryptedAtomic(file, aad("run", link.runId), json.encodeToString(link).toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun readRunLink(runId: RunId): LocalRunLink? {
        val file = File(File(rootDir, "runs"), "${sanitize(runId.value)}.enc")
        if (!file.isFile) return null
        val parsed = runCatching {
            val raw = cipher.decrypt(aad("run", runId.value), file.readBytes())
            json.decodeFromString<LocalRunLink>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return null
        return parsed.takeIf { it.restoreGeneration == currentRestoreGeneration() }
    }

    @Synchronized
    fun deleteRunLink(runId: RunId) {
        File(File(rootDir, "runs"), "${sanitize(runId.value)}.enc").delete()
    }

    // Hash IDs so restored or externally supplied chat IDs never become paths. Bind the ciphertext
    // to the current restore generation. Broken records must not silently switch the billing path.
    private fun choiceKey(chatId: String) = UUID.nameUUIDFromBytes(
        "${currentRestoreGeneration()}:$chatId".toByteArray(Charsets.UTF_8),
    ).toString()

    @Synchronized
    fun choice(chatId: String): DefaultEnginePreference? {
        val key = choiceKey(chatId)
        val file = File(rootDir, "choice_$key.enc")
        if (!file.isFile) return null
        val raw = cipher.decrypt(aad("choice", key), file.readBytes())
        return json.decodeFromString<DefaultEnginePreference>(String(raw, Charsets.UTF_8))
    }

    @Synchronized
    fun select(chatId: String, expectedRevision: Long, next: DefaultEnginePreference): DefaultEnginePreference {
        require(chatId.isNotBlank())
        val previous = choice(chatId)
        check((previous?.revision ?: 0) == expectedRevision) { "SELECTION_CHANGED" }
        val key = choiceKey(chatId)
        val value = next.copy(revision = expectedRevision + 1)
        val encoded = json.encodeToString(value).toByteArray(Charsets.UTF_8)
        writeEncryptedAtomic(File(rootDir, "choice_$key.enc"), aad("choice", key), encoded)
        return value
    }

    @Synchronized
    fun readDefaultPreference(): DefaultEnginePreference {
        val file = File(rootDir, "default_pref.enc")
        if (!file.isFile) return DefaultEnginePreference()
        return runCatching {
            val raw = cipher.decrypt(aad("meta", "default_pref"), file.readBytes())
            json.decodeFromString<DefaultEnginePreference>(String(raw, Charsets.UTF_8))
        }.getOrDefault(DefaultEnginePreference())
    }

    @Synchronized
    fun removeChoice(chatId: String) {
        val key = choiceKey(chatId)
        java.nio.file.Files.deleteIfExists(File(rootDir, "choice_$key.enc").toPath())
    }

    @Synchronized
    fun saveDefaultPreference(pref: DefaultEnginePreference) {
        rootDir.mkdirs()
        writeEncryptedAtomic(
            File(rootDir, "default_pref.enc"),
            aad("meta", "default_pref"),
            json.encodeToString(pref).toByteArray(Charsets.UTF_8),
        )
    }

    @Synchronized
    fun invalidateLinksForRegistration(connectionId: ConnectionId) {
        val dir = File(rootDir, "bindings")
        if (!dir.isDirectory) return
        dir.listFiles { f -> f.isFile && f.name.endsWith(".enc") }.orEmpty().forEach { file ->
            val id = file.name.removeSuffix(".enc")
            val link = runCatching {
                val raw = cipher.decrypt(aad("binding", id), file.readBytes())
                json.decodeFromString<LocalBindingLink>(String(raw, Charsets.UTF_8))
            }.getOrNull()
            if (link != null && link.registrationId == connectionId.value) {
                saveBindingLink(link.copy(grantEpoch = -1L, workspaceGrantId = null))
            }
        }
    }

    private fun writeEncryptedAtomic(target: File, aad: ByteArray, plaintext: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        val encrypted = cipher.encrypt(aad, plaintext)
        FileOutputStream(tmp).use { fos ->
            fos.write(encrypted)
            fos.fd.sync()
        }
        java.nio.file.Files.move(tmp.toPath(), target.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    private fun aad(kind: String, id: String): ByteArray =
        "kiyori:engine_links:v1:$packageName:$kind:$id".toByteArray(Charsets.UTF_8)

    private fun sanitize(id: String): String {
        require(SAFE_ID.matches(id)) { "Unsafe link identifier" }
        return id
    }

    companion object {
        const val KEY_ALIAS = "kiyori_engine_links_v1_aes_gcm"
        private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,96}$")
    }
}
