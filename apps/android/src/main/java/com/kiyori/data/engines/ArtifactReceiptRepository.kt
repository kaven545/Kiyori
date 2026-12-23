package com.kiyori.data.engines

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.WorkspaceArtifactAction
import com.kiyori.capability.engines.WorkspaceArtifactReceipt
import com.kiyori.platform.accounts.secure.AndroidKeystoreRegistrationCipher
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.engines.LocalEngineLinkStore
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Single authoritative persistent read/write owner for verified workspace artifact delivery
 * receipts (S16 / §6.3 / F01–F04).
 *
 * Architecture:
 * - Room 36 `engine_artifacts` stores ONLY non-sensitive metadata (opaque ID, runId, chatId,
 *   messageTimestamp, variantIndex, actionKey, ordinal, actionType, verifyState, fileName,
 *   sizeBytes, payloadRef) with unique `(runId, actionKey, ordinal)` deduplication and cascade
 *   cleanup when a chat/run is deleted (never deleting user workspace files).
 * - Sensitive local path references (`rootKey`, `rootAlias`, `environmentKey`, `relativePath`,
 *   `digest`, `fileGeneration`, `proposalId`) live strictly in device-local encrypted slots under
 *   `noBackupFilesDir/engine_links/v2_artifacts/` bound to the current `restoreGeneration`.
 * - Survives new turns, chat switches, orientation changes, and cold process restarts!
 */
class ArtifactReceiptRepository(
    private val database: AppDatabase,
    private val detailRootDir: File,
    private val packageName: String,
    private val cipher: RegistrationCipher,
    private val restoreGenerationProvider: () -> String,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class ArtifactDeviceDetail(
        val schemaVersion: Int = 1,
        val restoreGeneration: String,
        val opaqueArtifactId: String,
        val callId: String,
        val rootKey: String,
        val rootAlias: String,
        val environmentKey: String,
        val relativePath: String,
        val digest: String,
        val proposalId: String? = null,
        val fileGeneration: Long = 0L,
        val isCreate: Boolean = false,
        val verifiedReadback: Boolean = true,
    )

    private val dao = database.engineDao()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    constructor(
        context: Context,
        database: AppDatabase,
        linkStore: LocalEngineLinkStore,
    ) : this(
        database = database,
        detailRootDir = File(context.applicationContext.noBackupFilesDir, "engine_links/v2_artifacts"),
        packageName = context.applicationContext.packageName,
        cipher = AndroidKeystoreRegistrationCipher(LocalEngineLinkStore.KEY_ALIAS),
        restoreGenerationProvider = { linkStore.currentRestoreGeneration() },
    )

    /**
     * Persists a verified file/image delivery receipt idempotently keyed by `(runId, actionKey, ordinal)`.
     * Never creates duplicate rows on chunk commit retries or replay.
     */
    suspend fun recordReceipt(
        receipt: WorkspaceArtifactReceipt,
        messageTimestamp: Long?,
        variantIndex: Int = 0,
        actionKey: String = receipt.callId.ifBlank { receipt.receiptId },
        ordinal: Int = 0,
        verifyState: String = if (receipt.verifiedReadback) VERIFY_VERIFIED else VERIFY_UNVERIFIED,
    ): Boolean {
        val now = clockMillis()
        val opaqueId = deriveOpaqueArtifactId(receipt.runId.value, actionKey, ordinal)
        val detail = ArtifactDeviceDetail(
            restoreGeneration = restoreGenerationProvider(),
            opaqueArtifactId = opaqueId,
            callId = receipt.callId,
            rootKey = receipt.rootKey,
            rootAlias = receipt.rootAlias,
            environmentKey = receipt.environmentKey,
            relativePath = receipt.relativePath,
            digest = receipt.digest,
            proposalId = receipt.proposalId,
            fileGeneration = receipt.fileGeneration ?: 0L,
            isCreate = receipt.isCreate,
            verifiedReadback = receipt.verifiedReadback,
        )
        writeDetailEncrypted(opaqueId, detail)

        val entity = EngineArtifactEntity(
            opaqueArtifactId = opaqueId,
            runId = receipt.runId.value,
            chatId = receipt.chatId,
            messageTimestamp = messageTimestamp,
            variantIndex = variantIndex,
            actionKey = actionKey,
            ordinal = ordinal,
            actionType = receipt.action.name,
            verifyState = verifyState,
            fileName = receipt.fileName.ifBlank {
                receipt.relativePath.substringAfterLast('/').ifBlank { receipt.relativePath }
            },
            sizeBytes = receipt.sizeBytes.coerceAtLeast(0L),
            payloadRef = opaqueId,
            createdAt = receipt.timestampMillis.takeIf { it > 0L } ?: now,
            updatedAt = now,
        )
        val inserted = runCatching { dao.insertArtifactIgnoring(entity) }.getOrDefault(-1L)
        if (inserted == -1L) {
            runCatching {
                dao.updateArtifactStateByKey(
                    runId = receipt.runId.value,
                    actionKey = actionKey,
                    ordinal = ordinal,
                    verifyState = verifyState,
                    sizeBytes = entity.sizeBytes,
                    updatedAt = now,
                )
            }
            return false
        }
        return true
    }

    /**
     * Observes all persistent receipts anchored strictly to `(chatId, messageTimestamp, variantIndex)`.
     * Never depends on active/streaming run state so receipts remain clickable across turns & restarts.
     */
    fun observeReceiptsForMessage(
        chatId: String,
        messageTimestamp: Long,
        variantIndex: Int = 0,
    ): Flow<List<WorkspaceArtifactReceipt>> =
        dao.observeArtifactsForMessage(chatId, messageTimestamp, variantIndex).map { rows ->
            rows.mapNotNull(::hydrateReceipt)
        }

    fun observeReceiptsForChat(chatId: String): Flow<List<WorkspaceArtifactReceipt>> =
        dao.observeArtifactsForChat(chatId).map { rows ->
            rows.mapNotNull(::hydrateReceipt)
        }

    suspend fun getReceiptsForChat(chatId: String): List<WorkspaceArtifactReceipt> =
        dao.getArtifactsForChat(chatId).mapNotNull(::hydrateReceipt)

    suspend fun onChatDeleted(chatId: String) {
        val rows = runCatching { dao.getArtifactsForChat(chatId) }.getOrDefault(emptyList())
        rows.forEach { deleteDetailSlot(it.payloadRef) }
        runCatching { dao.deleteArtifactsForChat(chatId) }
    }

    private fun hydrateReceipt(entity: EngineArtifactEntity): WorkspaceArtifactReceipt? {
        val detail = readDetailEncrypted(entity.payloadRef)
        val action = runCatching { WorkspaceArtifactAction.valueOf(entity.actionType) }
            .getOrDefault(WorkspaceArtifactAction.UPDATED)
        // After backup restore (different restoreGeneration), device-local detail is unavailable:
        // still expose safe filename & unverified flag so UI prompts "重新选择工作区" without guessing paths!
        return WorkspaceArtifactReceipt(
            receiptId = entity.opaqueArtifactId,
            chatId = entity.chatId,
            runId = RunId(entity.runId),
            callId = detail?.callId ?: entity.actionKey,
            rootKey = detail?.rootKey.orEmpty(),
            rootAlias = detail?.rootAlias ?: "需要重新选择工作区",
            environmentKey = detail?.environmentKey ?: "android",
            relativePath = detail?.relativePath ?: entity.fileName,
            fileName = entity.fileName,
            action = action,
            digest = detail?.digest.orEmpty(),
            sizeBytes = entity.sizeBytes,
            timestampMillis = entity.createdAt,
            proposalId = detail?.proposalId,
            fileGeneration = detail?.fileGeneration ?: 0L,
            isCreate = detail?.isCreate ?: (action == WorkspaceArtifactAction.CREATED),
            verifiedReadback = detail != null && entity.verifyState == VERIFY_VERIFIED && detail.verifiedReadback,
        )
    }

    @Synchronized
    private fun writeDetailEncrypted(slotId: String, detail: ArtifactDeviceDetail) {
        runCatching {
            detailRootDir.mkdirs()
            val target = File(detailRootDir, "art_$slotId.enc")
            val tmp = File(detailRootDir, "art_$slotId.enc.tmp")
            val plaintext = json.encodeToString(detail).toByteArray(Charsets.UTF_8)
            val encrypted = cipher.encrypt(aad(slotId), plaintext)
            FileOutputStream(tmp).use { fos ->
                fos.write(encrypted)
                fos.fd.sync()
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Synchronized
    private fun readDetailEncrypted(slotId: String): ArtifactDeviceDetail? {
        val file = File(detailRootDir, "art_$slotId.enc")
        if (!file.isFile) return null
        val parsed = runCatching {
            val raw = cipher.decrypt(aad(slotId), file.readBytes())
            json.decodeFromString<ArtifactDeviceDetail>(String(raw, Charsets.UTF_8))
        }.getOrNull() ?: return null
        return parsed.takeIf { it.restoreGeneration == restoreGenerationProvider() }
    }

    @Synchronized
    private fun deleteDetailSlot(slotId: String) {
        runCatching { Files.deleteIfExists(File(detailRootDir, "art_$slotId.enc").toPath()) }
    }

    private fun aad(slotId: String): ByteArray =
        "kiyori:artifacts:v2:$packageName:$slotId".toByteArray(Charsets.UTF_8)

    companion object {
        const val VERIFY_VERIFIED = "VERIFIED"
        const val VERIFY_UNVERIFIED = "UNVERIFIED"
        const val VERIFY_CONFLICT = "CONFLICT"

        fun deriveOpaqueArtifactId(runId: String, actionKey: String, ordinal: Int): String =
            MessageDigest.getInstance("SHA-256")
                .digest("$runId|$actionKey|$ordinal".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(36)
    }
}
