package com.kiyori.antigravityruntime

import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

internal data class AntigravityIdentityState(
    val installationId: String,
    val registrationId: String,
    val grantEpoch: Long,
    val signedInVerified: Boolean,
    val lastVerifiedAtMillis: Long,
)

// Binder 不能返回本地异常中的文件路径或损坏的记录，也不能伪造一个新身份作失败回执。
internal class SessionIdentityUnavailable : IllegalStateException("IDENTITY_UNAVAILABLE")

internal fun requireSessionIdentity(readOrUpdate: () -> AntigravityIdentityState): AntigravityIdentityState =
    try {
        readOrUpdate()
    } catch (cancelled: java.util.concurrent.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw SessionIdentityUnavailable()
    }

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
internal class AntigravityIdentityStore(
    source: File,
    private val replace: (File, File) -> Unit = { staged, target ->
        Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    },
) {
    private class Slot(val file: File) {
        var observed = false
        var grantChangePending = false
    }

    private companion object {
        // 两个服务可分别构造入口。同步覆盖整个读改写，不能只锁原子移动。
        val slots = ConcurrentHashMap<File, Slot>()
        const val MAX_BYTES = 64 * 1024L
    }

    private val slot by lazy {
        // 只规范父目录，末级若是链接必须拒绝。构造入口时不做可能失败的文件 I/O。
        val parent = requireNotNull(source.absoluteFile.parentFile).canonicalFile
        slots.computeIfAbsent(File(parent, source.name)) { Slot(it) }
    }
    private val file get() = slot.file
    private val temporary get() = File(file.parentFile, "${file.name}.tmp")

    fun read(): AntigravityIdentityState = synchronized(slot) {
        check(!slot.grantChangePending) { "IDENTITY_UNAVAILABLE" }
        readExistingOrInitialize()
    }

    private fun readExistingOrInitialize(): AntigravityIdentityState {
        // 中断时遗留的同名临时文件可能对应一次未确认的授权变更。不能覆盖它或沿用旧代际。
        check(Files.notExists(temporary.toPath(), NOFOLLOW_LINKS)) { "IDENTITY_UNAVAILABLE" }
        val attributes = try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            // 仅此处的确定缺失可以首次初始化。读取期间消失、曾存在或有未提交记录均不能重建。
            check(!slot.observed) { "IDENTITY_UNAVAILABLE" }
            return initializeLocked()
        }
        slot.observed = true
        check(attributes.isRegularFile && attributes.size() in 1L..MAX_BYTES) { "INVALID_IDENTITY" }
        val bytes = ByteArray(attributes.size().toInt())
        DataInputStream(Files.newInputStream(file.toPath(), NOFOLLOW_LINKS)).use { input ->
            input.readFully(bytes)
            check(input.read() == -1) { "INVALID_IDENTITY" }
        }
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        val obj = try {
            val tokens = JSONTokener(text)
            val value = tokens.nextValue()
            if (value !is JSONObject || '\u0000' in text || tokens.nextClean() != '\u0000') invalid()
            value
        } catch (_: JSONException) {
            // JSON 异常可能含原文，不能传给 Binder 或日志。
            invalid()
        }
        fun identifier(name: String): String = (obj.opt(name) as? String)
            ?.takeIf { it.isNotBlank() && it == it.trim() && it.length <= 128 && it.none(Char::isISOControl) }
            ?: invalid()
        fun number(name: String): Long = when (val value = obj.opt(name)) {
            is Int -> value.toLong()
            is Long -> value
            else -> invalid()
        }.takeIf { it >= 0 } ?: invalid()
        val signedIn = obj.opt("signedInVerified") as? Boolean ?: invalid()
        val epoch = number("grantEpoch")
        if (signedIn && epoch == 0L) invalid()
        return AntigravityIdentityState(
            installationId = identifier("installationId"),
            registrationId = identifier("registrationId"),
            grantEpoch = epoch,
            signedInVerified = signedIn,
            lastVerifiedAtMillis = number("lastVerifiedAtMillis"),
        )
    }

    private fun invalid(): Nothing = throw IllegalStateException("INVALID_IDENTITY")

    private fun initializeLocked(): AntigravityIdentityState {
        val fresh = AntigravityIdentityState(
            installationId = "agy_inst_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            registrationId = "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            grantEpoch = 0L,
            signedInVerified = false,
            lastVerifiedAtMillis = 0L,
        )
        persistLocked(fresh)
        slot.observed = true
        return fresh
    }

    fun recordVerifiedSignIn(freshLogin: Boolean, nowMillis: Long = System.currentTimeMillis()): AntigravityIdentityState =
        synchronized(slot) {
            // 外部登录或退出可能已完成。代际变更写入失败后，普通复查不能恢复旧授权。
            if (freshLogin) slot.grantChangePending = true
            else check(!slot.grantChangePending) { "IDENTITY_UNAVAILABLE" }
            val prev = readExistingOrInitialize()
            val next = if (freshLogin || !prev.signedInVerified || prev.grantEpoch <= 0L) {
                prev.copy(
                    registrationId = if (freshLogin) "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}" else prev.registrationId,
                    grantEpoch = Math.incrementExact(prev.grantEpoch),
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
            slot.grantChangePending = false
            next
        }

    fun recordSignedOut(nowMillis: Long = System.currentTimeMillis()): AntigravityIdentityState =
        synchronized(slot) {
            slot.grantChangePending = true
            val prev = readExistingOrInitialize()
            val next = if (prev.signedInVerified || prev.grantEpoch > 0L) {
                prev.copy(
                    registrationId = "agy_reg_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    grantEpoch = Math.incrementExact(prev.grantEpoch),
                    signedInVerified = false,
                    lastVerifiedAtMillis = nowMillis,
                )
            } else {
                prev.copy(signedInVerified = false, lastVerifiedAtMillis = nowMillis)
            }
            persistLocked(next)
            slot.grantChangePending = false
            next
        }

    private fun persistLocked(state: AntigravityIdentityState) {
        require(state.lastVerifiedAtMillis >= 0L) { "INVALID_VERIFICATION_TIME" }
        file.parentFile?.mkdirs()
        val payload = JSONObject()
            .put("installationId", state.installationId)
            .put("registrationId", state.registrationId)
            .put("grantEpoch", state.grantEpoch)
            .put("signedInVerified", state.signedInVerified)
            .put("lastVerifiedAtMillis", state.lastVerifiedAtMillis)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val tmp = temporary
        check(tmp.createNewFile()) { "IDENTITY_WRITE_UNAVAILABLE" }
        FileOutputStream(tmp).use { fos ->
            fos.write(payload)
            fos.fd.sync()
        }
        replace(tmp, file)
    }
}
