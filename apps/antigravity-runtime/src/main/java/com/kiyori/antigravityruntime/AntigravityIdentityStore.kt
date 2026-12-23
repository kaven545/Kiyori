package com.kiyori.antigravityruntime

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.json.JSONObject

internal data class AntigravityIdentityState(
    val installationId: String,
    val registrationId: String,
    val grantEpoch: Long,
    val signedInVerified: Boolean,
    val lastVerifiedAtMillis: Long,
)

/**
 * Companion-owned opaque identity & monotonic grantEpoch store under `noBackupFilesDir`.
 *
 * Never reads or copies OAuth tokens. Tracks only the local lifecycle of this companion's
 * Google login slot so host bindings can verify identity continuity across checks and restarts:
 * - Plain re-check while signed in preserves `(registrationId, grantEpoch)`.
 * - Explicit new login rotates `registrationId` and increments `grantEpoch`.
 * - Logout or observed signed-out state marks `signedInVerified = false` and increments `grantEpoch`
 *   so previously bound chats fail closed instead of silently continuing under another login.
 */
internal class AntigravityIdentityStore(private val file: File) {
    private val lock = Any()

    fun read(): AntigravityIdentityState = synchronized(lock) {
        val loaded = runCatching {
            if (!file.isFile) return@runCatching null
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val inst = obj.optString("installationId").trim()
            val reg = obj.optString("registrationId").trim()
            val epoch = obj.optLong("grantEpoch", 0L)
            if (inst.isEmpty() || reg.isEmpty() || epoch < 0L) return@runCatching null
            AntigravityIdentityState(
                installationId = inst,
                registrationId = reg,
                grantEpoch = epoch,
                signedInVerified = obj.optBoolean("signedInVerified", false),
                lastVerifiedAtMillis = obj.optLong("lastVerifiedAtMillis", 0L),
            )
        }.getOrNull()
        if (loaded != null) return@synchronized loaded
        val fresh = AntigravityIdentityState(
            installationId = "agy_inst_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            registrationId = "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            grantEpoch = 0L,
            signedInVerified = false,
            lastVerifiedAtMillis = 0L,
        )
        persistLocked(fresh)
        fresh
    }

    fun recordVerifiedSignIn(freshLogin: Boolean, nowMillis: Long = System.currentTimeMillis()): AntigravityIdentityState =
        synchronized(lock) {
            val prev = read()
            val next = if (freshLogin || !prev.signedInVerified || prev.grantEpoch <= 0L) {
                prev.copy(
                    registrationId = if (freshLogin) "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}" else prev.registrationId,
                    grantEpoch = (prev.grantEpoch + 1L).coerceAtLeast(1L),
                    signedInVerified = true,
                    lastVerifiedAtMillis = nowMillis,
                )
            } else {
                prev.copy(
                    signedInVerified = true,
                    lastVerifiedAtMillis = nowMillis,
                )
            }
            persistLocked(next)
            next
        }

    fun recordSignedOut(nowMillis: Long = System.currentTimeMillis()): AntigravityIdentityState =
        synchronized(lock) {
            val prev = read()
            val next = if (prev.signedInVerified || prev.grantEpoch > 0L) {
                prev.copy(
                    registrationId = "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    grantEpoch = prev.grantEpoch + 1L,
                    signedInVerified = false,
                    lastVerifiedAtMillis = nowMillis,
                )
            } else {
                prev.copy(signedInVerified = false, lastVerifiedAtMillis = nowMillis)
            }
            persistLocked(next)
            next
        }

    private fun persistLocked(state: AntigravityIdentityState) {
        file.parentFile?.mkdirs()
        val payload = JSONObject()
            .put("installationId", state.installationId)
            .put("registrationId", state.registrationId)
            .put("grantEpoch", state.grantEpoch)
            .put("signedInVerified", state.signedInVerified)
            .put("lastVerifiedAtMillis", state.lastVerifiedAtMillis)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(payload)
            fos.fd.sync()
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
