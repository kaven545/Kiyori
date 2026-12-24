package com.kiyori.codexruntime

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.ClientHello
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.engine.ipc.RuntimeOpenSpec
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxStorageContract
import java.security.MessageDigest
import java.security.SecureRandom

class CodexRuntimeService : Service() {
    private lateinit var supervisor: ProcessSupervisor
    private lateinit var sandboxStorage: CodexSandboxStorage
    private val hostEpoch: Long = SecureRandom().nextLong().let { if (it == 0L) 1L else kotlin.math.abs(it) }

    override fun onCreate() {
        super.onCreate()
        supervisor = ProcessSupervisor(applicationContext)
        sandboxStorage = CodexSandboxStorage(noBackupFilesDir = noBackupFilesDir, cacheDir = cacheDir)
        supervisor.scheduleIdleAutomaticGc(sandboxStorage)
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != AgentRuntimeContractVersion.CODEX_RUNTIME_SERVICE_ACTION) {
            return null
        }
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        supervisor.closeAllForEpoch(hostEpoch)
        return false
    }

    override fun onDestroy() {
        supervisor.closeAllForEpoch(hostEpoch)
        super.onDestroy()
    }

    private val binder = object : IAgentRuntime.Stub() {
        override fun hello(client: ClientHello): RuntimeHello {
            verifyTrustedCaller(client.clientPackage)
            if (client.contractMajor != AgentRuntimeContractVersion.MAJOR) {
                throw SecurityException("INCOMPATIBLE_CONTRACT_MAJOR")
            }
            val startup = supervisor.checkStartup()
            val binaryReady = startup == "READY"
            return RuntimeHello(
                contractMajor = AgentRuntimeContractVersion.MAJOR,
                contractMinor = AgentRuntimeContractVersion.MINOR,
                runtimeId = "codex-app-server",
                companionVersion = BuildConfig.VERSION_NAME,
                cliVersion = BuildConfig.CODEX_LOCK_CLI_VERSION,
                protocolSchemaDigest = BuildConfig.CODEX_LOCK_PROTOCOL_DIGEST,
                hostEpoch = hostEpoch,
                binaryReady = binaryReady,
                // Older clients understand only the aggregate failure. Keep their original semantics.
                statusCode = if (binaryReady || client.contractMinor >= 1) startup else "BINARY_START_FAILED",
                supportedCapabilities = if (binaryReady) {
                    listOf(
                        "text",
                        "streaming",
                        "interrupt",
                        "resume",
                        "code_mode_host",
                        "host_proxy_relay",
                        "dynamic_policy",
                        "codex_managed",
                        SandboxStorageContract.CAPABILITY_SANDBOX_STORAGE,
                        com.kiyori.engine.ipc.SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2,
                    )
                } else {
                    listOf(
                        SandboxStorageContract.CAPABILITY_SANDBOX_STORAGE,
                        com.kiyori.engine.ipc.SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2,
                    )
                },
            )
        }

        override fun open(spec: RuntimeOpenSpec, oneShotAuth: ParcelFileDescriptor?): RuntimeChannel {
            val callingUid = verifyTrustedCaller(expectedPackage = null)
            if (spec.hostEpoch != hostEpoch) {
                RuntimeChannel.closeQuietly(oneShotAuth)
                return RuntimeChannel(
                    sessionId = spec.sessionId,
                    hostEpoch = hostEpoch,
                    accepted = false,
                    errorCode = "HOST_EPOCH_MISMATCH",
                    protocolReadFd = null,
                    protocolWriteFd = null,
                    toolReadFd = null,
                    toolWriteFd = null,
                )
            }
            return supervisor.openSession(
                callingUid = callingUid,
                hostEpoch = hostEpoch,
                spec = spec,
                oneShotAuth = oneShotAuth,
            )
        }

        override fun close(sessionId: String, hostEpoch: Long) {
            val callingUid = verifyTrustedCaller(expectedPackage = null)
            supervisor.closeSession(callingUid, sessionId, hostEpoch, force = false)
            supervisor.scheduleIdleAutomaticGc(sandboxStorage)
        }

        override fun stop(sessionId: String, hostEpoch: Long) {
            val callingUid = verifyTrustedCaller(expectedPackage = null)
            supervisor.closeSession(callingUid, sessionId, hostEpoch, force = true)
            supervisor.scheduleIdleAutomaticGc(sandboxStorage)
        }

        override fun inspectSandboxStorage(hostEpoch: Long): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) return ""
            val snapshot = sandboxStorage.inspect(supervisor.activePartitionRoot())
            return SandboxStorageContract.encodeSnapshot(snapshot)
        }

        override fun openSandboxFile(hostEpoch: Long, bucketId: String, relativePath: String): ParcelFileDescriptor? {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) return null
            return sandboxStorage.openReadOnlyFd(supervisor.activePartitionRoot(), bucketId, relativePath)
        }

        override fun deleteSandboxFile(hostEpoch: Long, bucketId: String, relativePath: String): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return SandboxStorageContract.encodeCleanupResult(
                    SandboxCleanupResult(accepted = false, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            return SandboxStorageContract.encodeCleanupResult(
                sandboxStorage.deleteFile(supervisor.activePartitionRoot(), bucketId, relativePath),
            )
        }

        override fun cleanupSandboxStorage(hostEpoch: Long, bucketIdsJson: String, olderThanMs: Long): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return SandboxStorageContract.encodeCleanupResult(
                    SandboxCleanupResult(accepted = false, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            val buckets = SandboxStorageContract.decodeBucketIds(bucketIdsJson)
            return SandboxStorageContract.encodeCleanupResult(
                sandboxStorage.cleanup(supervisor.activePartitionRoot(), buckets, olderThanMs),
            )
        }

        override fun listSandboxDir(hostEpoch: Long, virtualPath: String): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeDirListing(
                    com.kiyori.engine.ipc.SandboxDirListing(false, virtualPath, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeDirListing(
                sandboxStorage.listDir(supervisor.activePartitionRoot(), virtualPath),
            )
        }

        override fun statSandboxPath(hostEpoch: Long, virtualPath: String): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeStat(
                    com.kiyori.engine.ipc.SandboxPathStat(false, false, virtualPath, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeStat(
                sandboxStorage.statPath(supervisor.activePartitionRoot(), virtualPath),
            )
        }

        override fun openSandboxPath(hostEpoch: Long, virtualPath: String, mode: String): ParcelFileDescriptor? {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) return null
            return sandboxStorage.openPath(supervisor.activePartitionRoot(), virtualPath, mode)
        }

        override fun mkdirSandboxDir(hostEpoch: Long, virtualPath: String): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage.mkdir(supervisor.activePartitionRoot(), virtualPath),
            )
        }

        override fun renameSandboxPath(hostEpoch: Long, fromPath: String, toPath: String): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage.rename(supervisor.activePartitionRoot(), fromPath, toPath),
            )
        }

        override fun deleteSandboxPath(hostEpoch: Long, virtualPath: String, recursive: Boolean): String {
            verifyTrustedCaller(expectedPackage = null)
            if (hostEpoch != this@CodexRuntimeService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage.deletePath(supervisor.activePartitionRoot(), virtualPath, recursive),
            )
        }
    }

    private fun verifyTrustedCaller(expectedPackage: String?): Int {
        val callingUid = Binder.getCallingUid()
        if (callingUid == android.os.Process.myUid()) throw SecurityException("LOCAL_CALL_REJECTED")
        val expectedHostPackage = expectedHostPackageForSelf()
        val callerPackages = packageManager.getPackagesForUid(callingUid).orEmpty()
        if (expectedHostPackage !in callerPackages) {
            throw SecurityException("CALLER_PACKAGE_NOT_TRUSTED")
        }
        if (expectedPackage != null && expectedPackage != expectedHostPackage) {
            throw SecurityException("CALLER_PACKAGE_MISMATCH")
        }
        val selfDigests = signingDigestsFor(packageName)
        val callerDigests = signingDigestsFor(expectedHostPackage)
        if (selfDigests.isEmpty() || selfDigests.intersect(callerDigests).isEmpty()) {
            throw SecurityException("CALLER_SIGNATURE_MISMATCH")
        }
        return callingUid
    }

    private fun expectedHostPackageForSelf(): String =
        if (packageName.endsWith(".clone")) "com.kiyori.clone" else "com.kiyori"

    private fun signingDigestsFor(pkg: String): Set<String> {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()
        val digest = MessageDigest.getInstance("SHA-256")
        return signatures.mapTo(mutableSetOf()) { sig ->
            digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}
