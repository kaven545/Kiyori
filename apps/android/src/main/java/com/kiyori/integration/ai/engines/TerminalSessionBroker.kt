package com.kiyori.integration.ai.engines

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Full partition key for a managed terminal session (Chapter 05.5 / F07 / B06-01).
 * Never truncates `chatId` to a short prefix; isolates across bindings, environments,
 * roots, mount revisions, subjects, and permission epochs.
 */
data class TerminalSessionPartitionKey(
    val chatId: String,
    val bindingId: String,
    val environmentInstanceKey: String,
    val rootKey: String,
    val mountRevision: Long,
    val subjectRef: String,
    val permissionEpoch: Long,
    val sessionName: String = "",
)

/** Prevent a second command or pwd probe from entering the same PTY while a
 * command owns its output. Drop the gate after the last waiter, including cancellation. */
internal class TerminalCommandGate {
    private class Gate(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val gates = mutableMapOf<Triple<String, String, String>, Gate>()

    suspend fun <T> run(chat: String, binding: String, name: String, block: suspend () -> T): T {
        val key = Triple(chat, binding, name)
        val gate = synchronized(gates) { gates.getOrPut(key) { Gate() }.also { it.users++ } }
        return try {
            gate.mutex.withLock { block() }
        } finally {
            synchronized(gates) {
                if (--gate.users == 0) gates.remove(key)
            }
        }
    }
}

internal fun reportsMissingRipgrep(output: String) =
    Regex("""(?im)(?:^|:\s+)(?:command not found:\s*rg|rg:\s*(?:command )?not found)\s*$""").containsMatchIn(output)

data class ManagedTerminalHandle(
    val partitionKey: TerminalSessionPartitionKey,
    val opaqueShortName: String,
    val backendHandleId: String,
    val verifiedPhysicalCwd: String,
    val createdAtMillis: Long,
    val contaminated: Boolean = false,
)

data class EnvironmentToolProbe(
    val environmentKey: String,
    val ubuntuInstalled: Boolean,
    val terminalReady: Boolean,
    val ripgrepAvailable: Boolean,
    val ripgrepVersion: String? = null,
    val verifiedPhysicalCwd: String? = null,
    val probedAtMillis: Long,
)

enum class TerminalBrokerErrorCode {
    UBUNTU_NOT_INSTALLED,
    TERMINAL_NOT_READY,
    CREATE_FAILED,
    MOUNT_CHANGED,
    CWD_DRIFT_OUT_OF_ROOT,
    UNISOLATED_SHELL_FORBIDDEN,
    SESSION_CONTAMINATED,
    COMMAND_MISSING,
    TIMEOUT,
    CANCELLED,
}

sealed interface TerminalSessionOutcome {
    data class Ready(val handle: ManagedTerminalHandle, val reused: Boolean) : TerminalSessionOutcome
    data class Failed(
        val code: TerminalBrokerErrorCode,
        val safeMessage: String,
        val fallbackHint: String? = null,
    ) : TerminalSessionOutcome
}

/**
 * Backend port abstracting the underlying Android/Ubuntu terminal session creator & cwd query.
 */
interface TerminalBackendPort {
    suspend fun createSession(shortName: String, workingDirectory: String): Result<String>
    suspend fun queryPhysicalCwd(backendHandleId: String): Result<String>
    suspend fun probeRipgrepVersion(environmentKey: String): String?
    suspend fun closeSession(backendHandleId: String): Boolean
}

/**
 * Authoritative broker for AI terminal sessions (Chapter 05.5 / F07 / B06-01..B06-04).
 *
 * Guarantees:
 * - Two chats sharing the same short prefix NEVER collide (`TerminalSessionPartitionKey` uses full IDs).
 * - Passes a random opaque short name to the terminal backend; never falls back to a candidate
 *   name if creation fails (`B06-02`).
 * - Verifies actual physical `cwd` before reusing an existing session; rejects or recreates if
 *   the user drifted outside the approved root boundary (`B06-02`).
 * - Blocks arbitrary shell execution for read-only / unisolated low-trust tasks (`B06-03`).
 * - Probes `rg` per `environmentKey` and suggests bounded host search or manual install when absent
 *   without ever running `apt` automatically (`B06-04`).
 */
class TerminalSessionBroker(
    private val backend: TerminalBackendPort,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val random = SecureRandom()
    private val lock = Mutex()
    private val activeHandles = ConcurrentHashMap<TerminalSessionPartitionKey, ManagedTerminalHandle>()
    private val envProbes = ConcurrentHashMap<String, EnvironmentToolProbe>()

    suspend fun acquireSession(
        key: TerminalSessionPartitionKey,
        approvedRootPath: String,
        isReadOnlyOrLowTrust: Boolean,
        hasProvenFilesystemSandbox: Boolean = false,
    ): TerminalSessionOutcome = lock.withLock {
        // B06-03: PRoot/cwd/prompt does NOT provide arbitrary shell filesystem isolation!
        if (isReadOnlyOrLowTrust && !hasProvenFilesystemSandbox) {
            return@withLock TerminalSessionOutcome.Failed(
                code = TerminalBrokerErrorCode.UNISOLATED_SHELL_FORBIDDEN,
                safeMessage = "当前任务处于只读或低信任模式，终端无法证明完整文件隔离，已拒绝执行任意命令。",
            )
        }

        val normRoot = normalizePosix(approvedRootPath)
        val existing = activeHandles[key]
        if (existing != null) {
            if (existing.contaminated) {
                activeHandles.remove(key)
                return@withLock TerminalSessionOutcome.Failed(
                    code = TerminalBrokerErrorCode.SESSION_CONTAMINATED,
                    safeMessage = "原终端会话状态不明确（可能仍有未终止子进程），已拒绝复用。",
                )
            }
            // Verify physical cwd before reusing (B06-02)
            val cwdRes = backend.queryPhysicalCwd(existing.backendHandleId)
            val liveCwd = cwdRes.getOrNull()?.let(::normalizePosix)
            if (liveCwd != null && (liveCwd == normRoot || liveCwd.startsWith("$normRoot/"))) {
                val updated = existing.copy(verifiedPhysicalCwd = liveCwd)
                activeHandles[key] = updated
                return@withLock TerminalSessionOutcome.Ready(updated, reused = true)
            } else {
                // Physical cwd drifted outside approved root or session died -> do NOT blindly run commands!
                activeHandles.remove(key)
                if (liveCwd != null) {
                    return@withLock TerminalSessionOutcome.Failed(
                        code = TerminalBrokerErrorCode.CWD_DRIFT_OUT_OF_ROOT,
                        safeMessage = "终端当前工作目录已离开授权范围，请重新确认或新建专用会话。",
                    )
                }
            }
        }

        val shortName = generateOpaqueShortName()
        val createdHandleId = backend.createSession(shortName, normRoot).getOrElse {
            // B06-02: NEVER substitute candidate shortName when createSession fails!
            return@withLock TerminalSessionOutcome.Failed(
                code = TerminalBrokerErrorCode.CREATE_FAILED,
                safeMessage = "无法创建隔离终端会话，已中止命令执行。",
            )
        }
        val verifiedCwd = backend.queryPhysicalCwd(createdHandleId).getOrNull()?.let(::normalizePosix) ?: normRoot
        val handle = ManagedTerminalHandle(
            partitionKey = key,
            opaqueShortName = shortName,
            backendHandleId = createdHandleId,
            verifiedPhysicalCwd = verifiedCwd,
            createdAtMillis = clockMillis(),
        )
        activeHandles[key] = handle
        TerminalSessionOutcome.Ready(handle, reused = false)
    }

    /**
     * Marks a session contaminated (e.g. after timeout where child process termination wasn't proven)
     * and attempts to close the underlying backend session so leaked PTYs do not accumulate.
     */
    suspend fun markContaminated(key: TerminalSessionPartitionKey) = lock.withLock {
        activeHandles[key]?.let { existing ->
            activeHandles[key] = existing.copy(contaminated = true)
            runCatching { backend.closeSession(existing.backendHandleId) }
        }
    }

    /** Invalidates all sessions belonging to a root whose mount revision changed (B06-02). */
    suspend fun invalidateOnMountChange(rootKey: String, oldMountRevision: Long) = lock.withLock {
        val toDrop = activeHandles.entries.filter {
            it.key.rootKey == rootKey && it.key.mountRevision == oldMountRevision
        }
        for ((k, handle) in toDrop) {
            activeHandles.remove(k)
            runCatching { backend.closeSession(handle.backendHandleId) }
        }
    }

    /**
     * Probes ripgrep (`rg`) availability per `environmentKey` (B06-04).
     * Never executes `apt install` automatically; reports missing status with safe guidance.
     */
    suspend fun probeRipgrep(environmentKey: String, forceRefresh: Boolean = false): EnvironmentToolProbe {
        if (!forceRefresh) {
            envProbes[environmentKey]?.takeIf { clockMillis() - it.probedAtMillis in 0..29_999 }?.let { return it }
        }
        val version = runCatching { backend.probeRipgrepVersion(environmentKey) }.getOrNull()?.takeIf { it.isNotBlank() }
        val probe = EnvironmentToolProbe(
            environmentKey = environmentKey,
            ubuntuInstalled = true,
            terminalReady = true,
            ripgrepAvailable = version != null,
            ripgrepVersion = version,
            probedAtMillis = clockMillis(),
        )
        envProbes[environmentKey] = probe
        return probe
    }

    fun missingRipgrepGuidance(): String =
        "当前 Ubuntu 环境未检测到 rg（ripgrep）。已切换为有上限的宿主文本搜索；如需使用 rg，请前往终端环境管理 → 常用工具 → ripgrep。"

    private fun generateOpaqueShortName(): String {
        val bytes = ByteArray(4)
        random.nextBytes(bytes)
        return "ks_" + bytes.joinToString("") { "%02x".format(it) }
    }

    private fun normalizePosix(raw: String): String {
        val cleaned = raw.trim().replace('\\', '/').replace(Regex("/+"), "/")
        return if (cleaned.length > 1) cleaned.trimEnd('/') else cleaned
    }
}
