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
    val toolDeclarationFingerprint: String? = null,
    val lastCompactionAtMillis: Long? = null,
    val lastCompactionOrigin: String? = null,
    val usagePreCompaction: Boolean = false,
    val managedLoginId: String? = null,
    val declaredToolIds: Set<String>? = null,
)

@Serializable
data class ManagedCodexConnectionRecord(
    val partitionId: String,
    val grantEpoch: Long,
    val displayLabel: String,
    val workspaceName: String? = null,
    val lastVerifiedAtMillis: Long = 0L,
    val active: Boolean = true,
    val logoutPendingRemoteConfirm: Boolean = false,
    val note: String = "",
) {
    val authorized: Boolean get() = active && !logoutPendingRemoteConfirm && grantEpoch > 0
    val title: String get() = note.ifBlank { displayLabel }
}

/** Only the default is mutable across conversations. A missing default never picks a sibling. */
@Serializable
data class ManagedCodexDirectory(
    val records: List<ManagedCodexConnectionRecord>,
    val defaultId: String?,
) {
    init {
        require(records.all { it.partitionId.isNotBlank() && it.grantEpoch > 0L })
        require(records.distinctBy { it.partitionId }.size == records.size)
        require(defaultId == null || records.any { it.partitionId == defaultId && it.authorized })
    }

    fun find(id: String?) = records.firstOrNull { it.partitionId == id }

    fun replace(record: ManagedCodexConnectionRecord): ManagedCodexDirectory {
        val old = find(record.partitionId)
        val next = if (old == null) records + record else records.map { if (it == old) record else it }
        val default = when {
            defaultId == record.partitionId && !record.authorized -> null
            defaultId == null && old == null && record.authorized && records.none { it.authorized } -> record.partitionId
            else -> defaultId
        }
        return ManagedCodexDirectory(next, default)
    }

    fun remove(id: String): ManagedCodexDirectory {
        val record = requireNotNull(find(id))
        require(!record.active && !record.logoutPendingRemoteConfirm)
        return copy(records = records.filterNot { it.partitionId == id })
    }
}

@Serializable
data class LocalRunLink(
    val runId: String,
    val bindingId: String,
    val restoreGeneration: String,
    val hostEpoch: Long,
    val remoteThreadId: String? = null,
    val remoteTurnId: String? = null,
    val inputDigest: String,
    val policyRevision: Long = 1L,
    val sessionInstanceId: String? = null,
    val localRpcCorrelationId: String? = null,
    val commitTxnId: String? = null,
    val committed: Boolean = true,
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
    val imageSourceMode: String = "disabled",
    val codeModeEnabled: Boolean = true,
    val showContextUsage: Boolean = true,
    val autoArchiveDays: Int = 0,
    val defaultWorkspaceDir: String = "",
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val toolsExplicitlyConfigured: Boolean = false,
    val imageProviderId: String? = null,
    val webSearchProviderId: String? = null,
    val guidanceExplicitlySet: Boolean = false,
    val characterCardId: String? = null,
    val characterStyleConsented: Boolean = false,
    val characterCardRevision: Long = 0L,
    val runtimeScopeKey: String? = null,
    val connectionEnabled: Boolean = true,
    val managedLoginId: String? = null,
    val managedIdentity: String? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2

        /**
         * Minimal safe default tool visibility for brand-new connections.
         * Explicit empty tool sets (`toolsExplicitlyConfigured = true`) are NEVER repopulated.
         */
        val DEFAULT_CODEX_TOOL_GROUPS: Set<String> = setOf(
            "files",
            "plan",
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
            val prevTime = link.usageAtMillis ?: 0L
            if (now >= prevTime) {
                saveBindingLink(
                    link.copy(
                        usage = usage.copy(isPreCompaction = false),
                        usageAtMillis = now,
                        usagePreCompaction = false,
                    ),
                )
            }
        }
    }

    @Synchronized
    fun markCompacted(bindingId: BindingId, origin: String, now: Long) {
        val link = readBindingLink(bindingId) ?: return
        if (link.committed && link.restoreGeneration == currentRestoreGeneration()) {
            saveBindingLink(
                link.copy(
                    lastCompactionAtMillis = now,
                    lastCompactionOrigin = origin,
                    usagePreCompaction = true,
                    usage = link.usage?.copy(isPreCompaction = true),
                ),
            )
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

    /**
     * Stages a candidate run link under `runs/candidates/<runId>_<txnId>.enc` so the primary
     * committed slot is NEVER overwritten before Room CAS succeeds (S06 / §4.2 #3 / J07).
     */
    @Synchronized
    fun stageRunLinkCandidate(link: LocalRunLink, commitTxnId: String): Boolean {
        val dir = File(rootDir, "runs/candidates").apply { mkdirs() }
        val safeRun = sanitize(link.runId)
        val safeTxn = sanitize(commitTxnId)
        val file = File(dir, "${safeRun}_${safeTxn}.enc")
        return runCatching {
            val payload = json.encodeToString(link.copy(commitTxnId = commitTxnId, committed = false))
                .toByteArray(Charsets.UTF_8)
            writeEncryptedAtomic(file, aad("run_candidate", "$safeRun:$safeTxn"), payload)
            true
        }.getOrDefault(false)
    }

    /** Promotes a previously staged candidate to the authoritative committed run link slot. */
    @Synchronized
    fun promoteRunLinkCandidate(runId: RunId, commitTxnId: String): Boolean {
        val safeRun = sanitize(runId.value)
        val safeTxn = sanitize(commitTxnId)
        val candidateFile = File(File(rootDir, "runs/candidates"), "${safeRun}_${safeTxn}.enc")
        if (!candidateFile.isFile) return false
        val parsed = runCatching {
            val raw = cipher.decrypt(aad("run_candidate", "$safeRun:$safeTxn"), candidateFile.readBytes())
            json.decodeFromString<LocalRunLink>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return false
        if (parsed.restoreGeneration != currentRestoreGeneration()) return false
        saveRunLink(parsed.copy(commitTxnId = commitTxnId, committed = true))
        runCatching { java.nio.file.Files.deleteIfExists(candidateFile.toPath()) }
        return true
    }

    @Synchronized
    fun discardRunLinkCandidate(runId: RunId, commitTxnId: String) {
        val safeRun = sanitize(runId.value)
        val safeTxn = sanitize(commitTxnId)
        runCatching {
            java.nio.file.Files.deleteIfExists(
                File(File(rootDir, "runs/candidates"), "${safeRun}_${safeTxn}.enc").toPath(),
            )
        }
    }

    /** Reads a committed run link, or recovers a Room-committed candidate matching [committedTxnId]. */
    @Synchronized
    fun readRunLink(runId: RunId, committedTxnId: String? = null): LocalRunLink? {
        val safeRun = sanitize(runId.value)
        val currentGen = currentRestoreGeneration()
        if (!committedTxnId.isNullOrBlank()) {
            val safeTxn = runCatching { sanitize(committedTxnId) }.getOrNull()
            if (safeTxn != null) {
                val candFile = File(File(rootDir, "runs/candidates"), "${safeRun}_${safeTxn}.enc")
                if (candFile.isFile) {
                    val cand = runCatching {
                        val raw = cipher.decrypt(aad("run_candidate", "$safeRun:$safeTxn"), candFile.readBytes())
                        json.decodeFromString<LocalRunLink>(String(raw, Charsets.UTF_8))
                    }.getOrNull()
                    if (cand != null && cand.restoreGeneration == currentGen) {
                        val promoted = cand.copy(commitTxnId = committedTxnId, committed = true)
                        runCatching { saveRunLink(promoted) }
                        runCatching { java.nio.file.Files.deleteIfExists(candFile.toPath()) }
                        return promoted
                    }
                }
            }
        }
        val file = File(File(rootDir, "runs"), "$safeRun.enc")
        if (!file.isFile) return null
        val parsed = runCatching {
            val raw = cipher.decrypt(aad("run", runId.value), file.readBytes())
            json.decodeFromString<LocalRunLink>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return null
        return parsed.takeIf { it.restoreGeneration == currentGen }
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
        val parsed = runCatching {
            val raw = cipher.decrypt(aad("meta", "default_pref"), file.readBytes())
            json.decodeFromString<DefaultEnginePreference>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return DefaultEnginePreference()
        return migrateDefaultIfNeeded(file, parsed)
    }

    private fun migrateDefaultIfNeeded(
        sourceFile: File,
        loaded: DefaultEnginePreference,
    ): DefaultEnginePreference {
        // R09: Never silently overwrite or downgrade a future unknown schema version.
        if (loaded.schemaVersion > DefaultEnginePreference.CURRENT_SCHEMA_VERSION) {
            return loaded
        }
        if (loaded.schemaVersion == DefaultEnginePreference.CURRENT_SCHEMA_VERSION) {
            return loaded
        }
        // Preserve recoverable encrypted backup before migrating v1 -> v2.
        val backupFile = File(rootDir, "default_pref.v1.bak.enc")
        if (!backupFile.isFile) {
            runCatching {
                val backupBytes = sourceFile.readBytes()
                writeRawAtomic(backupFile, backupBytes)
            }
        }
        // Preserve explicit empty tool sets and never fabricate an image provider for legacy modes.
        val migratedImageMode = when (loaded.imageSourceMode) {
            "codex_official" -> "codex_official" // Kept decodable, surfaced as unavailable on ChatGPT Plan
            "local_nightmare" -> if (!loaded.imageProviderId.isNullOrBlank()) "kiyori_extension" else "local_nightmare"
            else -> loaded.imageSourceMode
        }
        val migratedCodexPreset = loaded.copy(
            schemaVersion = DefaultEnginePreference.CURRENT_SCHEMA_VERSION,
            engineId = "codex",
            fundingKind = "chatgpt_plan",
            toolsExplicitlyConfigured = true,
            guidanceExplicitlySet = loaded.guidance.isNotBlank(),
            imageSourceMode = migratedImageMode,
        )
        // Normal new chats always start on Kiyori; legacy engineId=="codex" becomes the Codex new-session preset.
        val migratedRoot = migratedCodexPreset.copy(
            engineId = "kiyori",
            fundingKind = "existing_config",
        )
        return runCatching {
            saveEnginePresetUnchecked("codex:default", migratedCodexPreset)
            saveDefaultPreference(migratedRoot)
            val verify = cipher.decrypt(aad("meta", "default_pref"), sourceFile.readBytes())
            json.decodeFromString<DefaultEnginePreference>(String(verify, Charsets.UTF_8))
        }.getOrElse { loaded }
    }

    private fun presetKey(scopeKey: String): String =
        UUID.nameUUIDFromBytes("preset:$scopeKey".toByteArray(Charsets.UTF_8)).toString()

    @Synchronized
    fun readEnginePreset(scopeKey: String): DefaultEnginePreference? {
        val key = presetKey(scopeKey)
        val file = File(File(rootDir, "presets"), "preset_$key.enc")
        if (!file.isFile) return null
        return runCatching {
            val raw = cipher.decrypt(aad("preset", key), file.readBytes())
            json.decodeFromString<DefaultEnginePreference>(String(raw, Charsets.UTF_8))
        }.getOrNull()
    }

    @Synchronized
    fun deleteEnginePreset(scopeKey: String) {
        val file = File(File(rootDir, "presets"), "preset_${presetKey(scopeKey)}.enc")
        java.nio.file.Files.deleteIfExists(file.toPath())
    }

    @Synchronized
    fun saveEnginePreset(
        scopeKey: String,
        expectedRevision: Long?,
        next: DefaultEnginePreference,
    ): DefaultEnginePreference {
        val current = readEnginePreset(scopeKey)
        if (current != null && current.schemaVersion > DefaultEnginePreference.CURRENT_SCHEMA_VERSION) {
            throw IllegalStateException("UNSUPPORTED_FUTURE_SCHEMA_READ_ONLY")
        }
        if (expectedRevision != null) {
            check((current?.revision ?: 0L) == expectedRevision) { "PRESET_CONFLICT" }
        }
        val nextRev = (current?.revision ?: 0L) + 1L
        val stamped = next.copy(
            schemaVersion = DefaultEnginePreference.CURRENT_SCHEMA_VERSION,
            revision = nextRev,
            runtimeScopeKey = scopeKey,
        )
        saveEnginePresetUnchecked(scopeKey, stamped)
        return stamped
    }

    private fun saveEnginePresetUnchecked(scopeKey: String, pref: DefaultEnginePreference) {
        val dir = File(rootDir, "presets").apply { mkdirs() }
        val key = presetKey(scopeKey)
        writeEncryptedAtomic(
            File(dir, "preset_$key.enc"),
            aad("preset", key),
            json.encodeToString(pref).toByteArray(Charsets.UTF_8),
        )
    }

    private fun writeRawAtomic(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.fd.sync()
        }
        java.nio.file.Files.move(
            tmp.toPath(),
            target.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }

    @Synchronized
    fun removeChoice(chatId: String) {
        val key = choiceKey(chatId)
        java.nio.file.Files.deleteIfExists(File(rootDir, "choice_$key.enc").toPath())
    }

    @Synchronized
    fun saveDefaultPreference(pref: DefaultEnginePreference) {
        val existingFile = File(rootDir, "default_pref.enc")
        if (existingFile.isFile) {
            val existing = runCatching {
                val raw = cipher.decrypt(aad("meta", "default_pref"), existingFile.readBytes())
                json.decodeFromString<DefaultEnginePreference>(String(raw, Charsets.UTF_8))
            }.getOrNull()
            if (existing != null && existing.schemaVersion > DefaultEnginePreference.CURRENT_SCHEMA_VERSION) {
                throw IllegalStateException("UNSUPPORTED_FUTURE_SCHEMA_READ_ONLY")
            }
        }
        rootDir.mkdirs()
        writeEncryptedAtomic(
            File(rootDir, "default_pref.enc"),
            aad("meta", "default_pref"),
            json.encodeToString(pref).toByteArray(Charsets.UTF_8),
        )
    }

    @Synchronized
    fun readManagedDirectory(): ManagedCodexDirectory {
        val file = File(rootDir, "managed_codex.enc")
        if (!file.isFile) return ManagedCodexDirectory(emptyList(), null)
        val plain = cipher.decrypt(aad("managed_codex", "primary"), file.readBytes()).decodeToString()
        // Upgrade the existing encrypted file in place on first mutation. Never leave a legacy
        // shadow copy that could resurrect a signed-out partition after process restart.
        val payload = json.parseToJsonElement(plain) as kotlinx.serialization.json.JsonObject
        if ("records" in payload) return json.decodeFromString<ManagedCodexDirectory>(plain)
        val old = json.decodeFromString<ManagedCodexConnectionRecord>(plain)
        return ManagedCodexDirectory(listOf(old), old.partitionId.takeIf { old.authorized })
    }

    @Synchronized
    fun saveManagedDirectory(directory: ManagedCodexDirectory) {
        rootDir.mkdirs()
        writeEncryptedAtomic(
            File(rootDir, "managed_codex.enc"),
            aad("managed_codex", "primary"),
            json.encodeToString(directory).toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * S01/§3.5: Legacy unowned `codex_rate_limits.enc` is NEVER attributed to any account.
     * Always purges any leftover legacy file and returns null; per-source quota persistence
     * is exclusively owned by [EncryptedQuotaStore] (`engine_links/v2_quota/`).
     */
    @Synchronized
    fun readCodexRateLimits(): com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot? {
        clearCodexRateLimits()
        return null
    }

    @Synchronized
    fun saveCodexRateLimits(
        @Suppress("UNUSED_PARAMETER") snapshot: com.kiyori.runtime.engines.codex.CodexRateLimitSnapshot,
    ) {
        // Intentionally disabled: global unkeyed rate-limit writes are forbidden (S01/S02).
        clearCodexRateLimits()
    }

    @Synchronized
    fun clearCodexRateLimits() {
        runCatching {
            java.nio.file.Files.deleteIfExists(File(rootDir, "codex_rate_limits.enc").toPath())
        }
    }

    @Synchronized
    fun invalidateLinksForManagedPartition(partitionId: String) {
        val dir = File(rootDir, "bindings")
        if (!dir.isDirectory) return
        dir.listFiles { f -> f.isFile && f.name.endsWith(".enc") }.orEmpty().forEach { file ->
            val id = file.name.removeSuffix(".enc")
            val link = runCatching {
                val raw = cipher.decrypt(aad("binding", id), file.readBytes())
                json.decodeFromString<LocalBindingLink>(String(raw, Charsets.UTF_8))
            }.getOrNull()
            if (link != null && (link.managedLoginId == partitionId || (link.fundingKind == "codex_managed" && link.registrationId == partitionId))) {
                saveBindingLink(link.copy(committed = false, remoteThreadId = null))
            }
        }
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

/** Display and edit defaults only for the account whose capabilities were actually reviewed. */
fun DefaultEnginePreference.forManagedAccount(account: ManagedCodexConnectionRecord?): DefaultEnginePreference {
    val same = account != null && fundingKind == "codex_managed" &&
        managedLoginId == account.partitionId && grantEpoch == account.grantEpoch
    return copy(
        engineId = "codex",
        registrationId = null,
        fundingKind = "codex_managed",
        managedLoginId = account?.partitionId,
        managedIdentity = account?.displayLabel,
        grantEpoch = account?.grantEpoch,
        modelId = modelId.takeIf { same },
        effortId = effortId.takeIf { same },
        serviceTier = if (same) serviceTier else "standard",
        firstChatGptPlanConfirmed = false,
        hostGrantId = null,
        permissionPreset = if (same) permissionPreset else "ask",
        imageSourceMode = if (same) imageSourceMode else com.kiyori.capability.engines.CodexImageSourceMode.DISABLED.id,
    )
}
