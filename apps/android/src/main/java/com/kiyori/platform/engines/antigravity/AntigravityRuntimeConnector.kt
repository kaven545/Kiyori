package com.kiyori.platform.engines.antigravity

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.ai.assistance.operit.BuildConfig
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.IAntigravitySession
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxDirListing
import com.kiyori.engine.ipc.SandboxFilesystemContract
import com.kiyori.engine.ipc.SandboxFsOpResult
import com.kiyori.engine.ipc.SandboxPathStat
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.SandboxStorageSnapshot
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.integration.ai.accounts.AntigravityBinding
import com.kiyori.integration.ai.accounts.AntigravityInstallation
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import com.kiyori.platform.engines.ProxyRelayObservation
import com.kiyori.platform.engines.acp.AcpStdioTransport
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal data class AntigravityCatalogProbeOutcome(
    val hello: AntigravitySessionHello,
    val snapshot: AntigravityCatalogSnapshot?,
    val errorCode: String?,
    val proxyObservation: ProxyRelayObservation,
)

internal class LiveAntigravityChannel(
    val channelId: String,
    val hostEpoch: Long,
    val workspaceCwd: String,
    val transport: AcpStdioTransport,
    private val service: IAntigravitySession,
    private val binding: AntigravityBinding,
    private val relay: HostRuntimeProxyRelay,
    private val channel: AntigravityTurnChannel,
    private val imageFiles: Boolean,
) {
    private val closed = AtomicBoolean(false)

    val proxyObservation: ProxyRelayObservation
        get() = relay.structuredObservation

    fun importImage(sessionId: String, path: String, save: (java.io.InputStream, Long) -> String?): String? {
        if (!imageFiles || closed.get()) return null
        return runCatching {
            val descriptor = service.openImage(channelId, hostEpoch, sessionId, path) ?: return null
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                val length = descriptor.statSize.takeIf { it in 1L..12_582_912L } ?: return null
                save(input, length)
            }
        }.getOrNull()
    }

    fun close(force: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        runCatching { transport.close() }
        runCatching { channel.close() }
        runCatching {
            if (force) service.stopTurn(channelId, hostEpoch)
            else service.closeTurn(channelId, hostEpoch)
        }
        runCatching { binding.releaseSession() }
        runCatching { relay.close() }
    }
}

/**
 * Host connector for the versioned [IAntigravitySession] companion Binder service.
 *
 * Enforces:
 * - Same-signature companion verification before every bind.
 * - Nonce-verified `hello` handshake and `hostEpoch` matching.
 * - Bounded catalog probe returning sanitized models/thought_levels with zero prompt dispatch.
 * - Isolated per-turn Binder PFD channel with client death token and clean resource teardown.
 */
internal class AntigravityRuntimeConnector(
    private val appContext: Context,
) {
    fun inspectInstallation(): AntigravityInstallation = AntigravityBinding(appContext).inspect()

    suspend fun hello(): kotlin.Result<AntigravitySessionHello> = withContext(Dispatchers.IO) {
        val binding = AntigravityBinding(appContext)
        val installed = binding.inspect()
        if (installed.issue != null) {
            return@withContext kotlin.Result.failure(IllegalStateException(installed.issue))
        }
        if (!installed.supportsSession) {
            return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_SESSION_UNSUPPORTED"))
        }
        val bound = bindSessionService(binding)
            ?: return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_BIND_FAILED"))
        try {
            val nonce = UUID.randomUUID().toString()
            val reply = bound.hello(
                AntigravityClientHello(
                    clientPackage = appContext.packageName,
                    clientVersion = BuildConfig.VERSION_NAME,
                    contractMajor = AntigravitySessionContract.MAJOR,
                    contractMinor = AntigravitySessionContract.MINOR,
                    requestNonce = nonce,
                ),
            )
            if (reply.echoedNonce != nonce) {
                return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_NONCE_MISMATCH"))
            }
            if (reply.contractMajor != AntigravitySessionContract.MAJOR) {
                return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_CONTRACT_INCOMPATIBLE"))
            }
            kotlin.Result.success(reply)
        } catch (e: Throwable) {
            kotlin.Result.failure(e)
        } finally {
            binding.releaseSession()
        }
    }

    suspend fun probeCatalog(): kotlin.Result<AntigravityCatalogProbeOutcome> = withContext(Dispatchers.IO) {
        val binding = AntigravityBinding(appContext)
        val installed = binding.inspect()
        if (installed.issue != null) {
            return@withContext kotlin.Result.failure(IllegalStateException(installed.issue))
        }
        if (!installed.supportsSession) {
            return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_SESSION_UNSUPPORTED"))
        }
        val bound = bindSessionService(binding)
            ?: return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_BIND_FAILED"))
        val relay = HostRuntimeProxyRelay.forAntigravity(appContext)
        try {
            val nonce = UUID.randomUUID().toString()
            val hello = bound.hello(
                AntigravityClientHello(
                    clientPackage = appContext.packageName,
                    clientVersion = BuildConfig.VERSION_NAME,
                    contractMajor = AntigravitySessionContract.MAJOR,
                    contractMinor = AntigravitySessionContract.MINOR,
                    requestNonce = nonce,
                ),
            )
            if (hello.echoedNonce != nonce || hello.contractMajor != AntigravitySessionContract.MAJOR) {
                return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_HANDSHAKE_INVALID"))
            }
            if (!hello.binaryReady) {
                return@withContext kotlin.Result.success(
                    AntigravityCatalogProbeOutcome(
                        hello = hello,
                        snapshot = null,
                        errorCode = hello.statusCode.ifBlank { "BINARY_NOT_BUNDLED" },
                        proxyObservation = relay.structuredObservation,
                    ),
                )
            }
            val result = withTimeout(95_000L) {
                bound.probeCatalog(relay.port, relay.secret, hello.hostEpoch)
            }
            val snapshot = if (result.accepted) AntigravityCatalogCodec.decode(result) else null
            kotlin.Result.success(
                AntigravityCatalogProbeOutcome(
                    hello = hello.copy(
                        signedIn = result.accepted || (hello.signedIn && result.errorCode != "AUTH_REQUIRED"),
                        registrationId = result.registrationId.ifBlank { hello.registrationId },
                        grantEpoch = if (result.grantEpoch > 0L) result.grantEpoch else hello.grantEpoch,
                    ),
                    snapshot = snapshot,
                    errorCode = if (result.accepted) null else (result.errorCode ?: "CATALOG_PROBE_FAILED"),
                    proxyObservation = relay.structuredObservation,
                ),
            )
        } catch (e: Throwable) {
            kotlin.Result.failure(e)
        } finally {
            binding.releaseSession()
            relay.close()
        }
    }

    suspend fun readQuota(registration: String, epoch: Long): List<AntigravityQuota> = withContext(Dispatchers.IO) {
        val binding = AntigravityBinding(appContext)
        val installed = binding.inspect()
        check(installed.issue == null && installed.supportsSession) { "COMPONENT_REQUIRED" }
        val service = bindSessionService(binding) ?: error("ANTIGRAVITY_BIND_FAILED")
        try {
            val nonce = UUID.randomUUID().toString()
            val hello = service.hello(AntigravityClientHello(appContext.packageName, BuildConfig.VERSION_NAME, requestNonce = nonce))
            check(hello.echoedNonce == nonce && hello.contractMajor == AntigravitySessionContract.MAJOR)
            check("quota_json" in hello.supportedCapabilities) { "COMPONENT_REQUIRED" }
            check(hello.signedIn && hello.registrationId == registration && hello.grantEpoch == epoch) { "IDENTITY_EPOCH_MISMATCH" }
            val relay = HostRuntimeProxyRelay.forAntigravity(appContext)
            try {
                val data = service.readQuota(relay.port, relay.secret, hello.hostEpoch, registration, epoch)
                check(data.startsWith("[")) { data.take(48) }
                AntigravityQuota.decode(data)
            } finally {
                relay.close()
            }
        } finally {
            binding.releaseSession()
        }
    }

    suspend fun inspectSandboxStorage(): kotlin.Result<SandboxStorageSnapshot> = withContext(Dispatchers.IO) {
        withSandboxSession { service, hostEpoch ->
            val raw = service.inspectSandboxStorage(hostEpoch)
            SandboxStorageContract.decodeSnapshot(raw)
                ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
        }
    }

    suspend fun <T> withSandboxFileStream(
        bucketId: String,
        relativePath: String,
        block: (java.io.InputStream) -> T,
    ): kotlin.Result<T> = withContext(Dispatchers.IO) {
        withSandboxSession { service, hostEpoch ->
            val pfd = service.openSandboxFile(hostEpoch, bucketId, relativePath)
                ?: throw IllegalStateException("SANDBOX_FILE_UNAVAILABLE")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use(block)
        }
    }

    suspend fun deleteSandboxFile(bucketId: String, relativePath: String): kotlin.Result<SandboxCleanupResult> =
        withContext(Dispatchers.IO) {
            withSandboxSession { service, hostEpoch ->
                val raw = service.deleteSandboxFile(hostEpoch, bucketId, relativePath)
                SandboxStorageContract.decodeCleanupResult(raw)
                    ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
            }
        }

    suspend fun cleanupSandboxStorage(
        bucketIds: Set<String> = emptySet(),
        olderThanMs: Long = 0L,
    ): kotlin.Result<SandboxCleanupResult> = withContext(Dispatchers.IO) {
        withSandboxSession { service, hostEpoch ->
            val raw = service.cleanupSandboxStorage(
                hostEpoch,
                SandboxStorageContract.encodeBucketIds(bucketIds),
                olderThanMs,
            )
            SandboxStorageContract.decodeCleanupResult(raw)
                ?: throw IllegalStateException("SANDBOX_STORAGE_INVALID_RESPONSE")
        }
    }

    suspend fun listSandboxDir(virtualPath: String): kotlin.Result<SandboxDirListing> = withContext(Dispatchers.IO) {
        withSandboxFsV2Session { service, hostEpoch ->
            val raw = service.listSandboxDir(hostEpoch, virtualPath)
            SandboxFilesystemContract.decodeDirListing(raw)
                ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
        }
    }

    suspend fun statSandboxPath(virtualPath: String): kotlin.Result<SandboxPathStat> = withContext(Dispatchers.IO) {
        withSandboxFsV2Session { service, hostEpoch ->
            val raw = service.statSandboxPath(hostEpoch, virtualPath)
            SandboxFilesystemContract.decodeStat(raw)
                ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
        }
    }

    suspend fun <T> withSandboxPathReadStream(
        virtualPath: String,
        block: (java.io.InputStream) -> T,
    ): kotlin.Result<T> = withContext(Dispatchers.IO) {
        withSandboxFsV2Session { service, hostEpoch ->
            val pfd = service.openSandboxPath(hostEpoch, virtualPath, "r")
                ?: throw IllegalStateException("SANDBOX_FILE_UNAVAILABLE")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use(block)
        }
    }

    suspend fun <T> withSandboxPathWriteStream(
        virtualPath: String,
        append: Boolean = false,
        block: (java.io.OutputStream) -> T,
    ): kotlin.Result<T> = withContext(Dispatchers.IO) {
        withSandboxFsV2Session { service, hostEpoch ->
            val pfd = service.openSandboxPath(hostEpoch, virtualPath, if (append) "wa" else "w")
                ?: throw IllegalStateException("SANDBOX_WRITE_REJECTED")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use(block)
        }
    }

    suspend fun mkdirSandboxDir(virtualPath: String): kotlin.Result<SandboxFsOpResult> = withContext(Dispatchers.IO) {
        withSandboxFsV2Session { service, hostEpoch ->
            val raw = service.mkdirSandboxDir(hostEpoch, virtualPath)
            SandboxFilesystemContract.decodeOpResult(raw)
                ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
        }
    }

    suspend fun renameSandboxPath(fromPath: String, toPath: String): kotlin.Result<SandboxFsOpResult> =
        withContext(Dispatchers.IO) {
            withSandboxFsV2Session { service, hostEpoch ->
                val raw = service.renameSandboxPath(hostEpoch, fromPath, toPath)
                SandboxFilesystemContract.decodeOpResult(raw)
                    ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
            }
        }

    suspend fun deleteSandboxPath(virtualPath: String, recursive: Boolean): kotlin.Result<SandboxFsOpResult> =
        withContext(Dispatchers.IO) {
            withSandboxFsV2Session { service, hostEpoch ->
                val raw = service.deleteSandboxPath(hostEpoch, virtualPath, recursive)
                SandboxFilesystemContract.decodeOpResult(raw)
                    ?: throw IllegalStateException("SANDBOX_FS_INVALID_RESPONSE")
            }
        }

    private suspend fun <T> withSandboxFsV2Session(
        block: (IAntigravitySession, Long) -> T,
    ): kotlin.Result<T> = withSandboxSession(requiredCapability = SandboxFilesystemContract.CAPABILITY_SANDBOX_FS_V2, block = block)

    private suspend fun <T> withSandboxSession(
        requiredCapability: String = SandboxStorageContract.CAPABILITY_SANDBOX_STORAGE,
        block: (IAntigravitySession, Long) -> T,
    ): kotlin.Result<T> {
        val binding = AntigravityBinding(appContext)
        val installed = binding.inspect()
        if (installed.issue != null) {
            return kotlin.Result.failure(IllegalStateException(installed.issue))
        }
        if (!installed.supportsSession) {
            return kotlin.Result.failure(IllegalStateException("COMPONENT_UPGRADE_REQUIRED"))
        }
        val service = bindSessionService(binding)
            ?: return kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_BIND_FAILED"))
        return try {
            val nonce = UUID.randomUUID().toString()
            val hello = service.hello(
                AntigravityClientHello(
                    clientPackage = appContext.packageName,
                    clientVersion = BuildConfig.VERSION_NAME,
                    contractMajor = AntigravitySessionContract.MAJOR,
                    contractMinor = AntigravitySessionContract.MINOR,
                    requestNonce = nonce,
                ),
            )
            if (hello.echoedNonce != nonce || hello.contractMajor != AntigravitySessionContract.MAJOR) {
                return kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_HANDSHAKE_INVALID"))
            }
            if (requiredCapability !in hello.supportedCapabilities) {
                return kotlin.Result.failure(IllegalStateException("COMPONENT_UPGRADE_REQUIRED"))
            }
            kotlin.Result.success(block(service, hello.hostEpoch))
        } catch (e: Throwable) {
            kotlin.Result.failure(e)
        } finally {
            binding.releaseSession()
        }
    }

    suspend fun openTurnSession(
        bindingScopeKey: String,
        expectedRegistrationId: String,
        expectedGrantEpoch: Long,
        policyRevision: Long,
    ): kotlin.Result<LiveAntigravityChannel> = withContext(Dispatchers.IO) {
        val binding = AntigravityBinding(appContext)
        val installed = binding.inspect()
        if (installed.issue != null) {
            return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_INSTALLATION_INVALID"))
        }
        if (!installed.supportsSession) {
            return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_SESSION_UNSUPPORTED"))
        }
        val bound = bindSessionService(binding)
            ?: return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_BIND_FAILED"))
        val relay = try {
            HostRuntimeProxyRelay.forAntigravity(appContext)
        } catch (_: Exception) {
            binding.releaseSession()
            return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_RELAY_FAILED"))
        }
        try {
            val nonce = UUID.randomUUID().toString()
            val hello = bound.hello(
                AntigravityClientHello(
                    clientPackage = appContext.packageName,
                    clientVersion = BuildConfig.VERSION_NAME,
                    contractMajor = AntigravitySessionContract.MAJOR,
                    contractMinor = AntigravitySessionContract.MINOR,
                    requestNonce = nonce,
                ),
            )
            if (hello.echoedNonce != nonce || hello.contractMajor != AntigravitySessionContract.MAJOR) {
                binding.releaseSession()
                relay.close()
                return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_HANDSHAKE_INVALID"))
            }
            if (!hello.binaryReady) {
                binding.releaseSession()
                relay.close()
                return@withContext kotlin.Result.failure(IllegalStateException("BINARY_NOT_BUNDLED"))
            }
            if (!hello.signedIn || hello.registrationId != expectedRegistrationId || hello.grantEpoch != expectedGrantEpoch) {
                binding.releaseSession()
                relay.close()
                return@withContext kotlin.Result.failure(IllegalStateException("ANTIGRAVITY_AUTH_REQUIRED"))
            }

            val channelId = "agy_${UUID.randomUUID().toString().replace("-", "").take(20)}"
            val deathToken = Binder()
            val safeScope = bindingScopeKey.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifBlank { "default" }
            val channel = bound.openTurn(
                AntigravityTurnOpenSpec(
                    channelId = channelId,
                    hostEpoch = hello.hostEpoch,
                    bindingScopeKey = safeScope,
                    expectedRegistrationId = expectedRegistrationId,
                    expectedGrantEpoch = expectedGrantEpoch,
                    relayPort = relay.port,
                    relaySecret = relay.secret,
                    policyRevision = policyRevision,
                    maxFrameBytes = AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES,
                    clientDeathToken = deathToken,
                ),
            )
            if (!channel.accepted || channel.protocolReadFd == null || channel.protocolWriteFd == null) {
                val err = channel.errorCode ?: "ANTIGRAVITY_OPEN_FAILED"
                channel.close()
                binding.releaseSession()
                relay.close()
                return@withContext kotlin.Result.failure(IllegalStateException(err))
            }
            val readStream = ParcelFileDescriptor.AutoCloseInputStream(channel.protocolReadFd)
            val writeStream = ParcelFileDescriptor.AutoCloseOutputStream(channel.protocolWriteFd)
            val transport = AcpStdioTransport(
                input = readStream,
                output = writeStream,
                maxFrameBytes = AgentRuntimeContractVersion.MAX_PROTOCOL_FRAME_BYTES,
            )
            kotlin.Result.success(
                LiveAntigravityChannel(
                    channelId = channelId,
                    hostEpoch = channel.hostEpoch,
                    workspaceCwd = channel.workspaceCwd.orEmpty(),
                    transport = transport,
                    service = bound,
                    binding = binding,
                    relay = relay,
                    channel = channel,
                    imageFiles = "image_file" in hello.supportedCapabilities,
                ),
            )
        } catch (e: Throwable) {
            binding.releaseSession()
            relay.close()
            kotlin.Result.failure(e)
        }
    }

    private suspend fun bindSessionService(binding: AntigravityBinding): IAntigravitySession? {
        val deferred = CompletableDeferred<IAntigravitySession?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (name != binding.sessionComponent) {
                    deferred.complete(null)
                    return
                }
                deferred.complete(IAntigravitySession.Stub.asInterface(service))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (!deferred.isCompleted) deferred.complete(null)
            }

            override fun onNullBinding(name: ComponentName) {
                if (!deferred.isCompleted) deferred.complete(null)
            }

            override fun onBindingDied(name: ComponentName) {
                if (!deferred.isCompleted) deferred.complete(null)
            }
        }
        val accepted = try {
            binding.bindSession(conn)
        } catch (_: SecurityException) {
            binding.releaseSession()
            return null
        } catch (_: RemoteException) {
            binding.releaseSession()
            return null
        }
        if (!accepted) {
            binding.releaseSession()
            return null
        }
        val service = runCatching { withTimeout(15_000L) { deferred.await() } }.getOrNull()
        if (service == null) {
            binding.releaseSession()
        }
        return service
    }
}
