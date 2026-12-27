package com.kiyori.antigravityruntime

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.antigravity.AntigravityQuota
import android.os.RemoteException
import com.kiyori.engine.ipc.IAntigravitySession
import com.kiyori.engine.ipc.SandboxCleanupResult
import com.kiyori.engine.ipc.SandboxStorageContract
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.platform.engines.acp.AcpRpcErrorException
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Versioned ACP session execution service co-located with [AntigravityService] in the isolated
 * companion UID. Shares [AntigravityCoordinator] and [AntigravityIdentityStore] so account checks,
 * catalog discovery, and live chat turns never contend on the same CLI HOME.
 */
class AntigravitySessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostEpoch: Long = SecureRandom().nextLong().let { if (it == 0L) 1L else kotlin.math.abs(it) }
    private val lock = Any()
    private var activeTurn: ActiveTurn? = null

    private inner class ActiveTurn(
        val channelId: String,
        val callingUid: Int,
        val lease: AntigravityCoordinator.ActiveLease,
        val workspace: File,
        val process: Process,
        val pump: AntigravityStdioPump,
        val deathToken: IBinder?,
    ) : IBinder.DeathRecipient {
        override fun binderDied() {
            closeTurnInternal(callingUid, channelId, hostEpoch, force = true)
        }
    }

    private fun identityStore(): AntigravityIdentityStore =
        AntigravityIdentityStore(File(noBackupFilesDir, "antigravity_identity.json"))

    private fun sandboxStorage(): AntigravitySandboxStorage =
        AntigravitySandboxStorage(noBackupFilesDir = noBackupFilesDir, cacheDir = cacheDir)

    override fun onCreate() {
        super.onCreate()
        // Run idle automatic GC on cold start (24h temp cache, 7d inactive session workspaces/brain).
        scope.launch {
            val active = synchronized(lock) { activeTurn }
            runCatching { sandboxStorage().runAutomaticGc(active?.workspace, active != null) }
        }
    }

    private fun executableFile(): File = File(applicationInfo.nativeLibraryDir, "libantigravity_cli.so")

    private fun verifyHost(expectedClientPackage: String? = null): Int {
        val host = if (packageName == "$COMPONENT.clone") "com.kiyori.clone" else "com.kiyori"
        val uid = Binder.getCallingUid()
        if (uid == android.os.Process.myUid()) throw SecurityException("LOCAL_CALL_REJECTED")
        if (packageManager.getPackagesForUid(uid)?.singleOrNull() != host ||
            packageManager.checkSignatures(packageName, host) != PackageManager.SIGNATURE_MATCH
        ) {
            throw SecurityException("UNTRUSTED_HOST")
        }
        if (expectedClientPackage != null && expectedClientPackage != host) {
            throw SecurityException("CALLER_PACKAGE_MISMATCH")
        }
        return uid
    }

    private val binder = object : IAntigravitySession.Stub() {
        override fun hello(client: AntigravityClientHello): AntigravitySessionHello {
            verifyHost(client.clientPackage)
            if (client.contractMajor != AntigravitySessionContract.MAJOR) {
                throw SecurityException("INCOMPATIBLE_CONTRACT_MAJOR")
            }
            val exe = executableFile()
            val binaryReady = exe.isFile && exe.canExecute()
            val identity = requireSessionIdentity { identityStore().read() }
            val statusCode = if (binaryReady) "READY" else "BINARY_NOT_BUNDLED"
            return AntigravitySessionHello(
                contractMajor = AntigravitySessionContract.MAJOR,
                contractMinor = AntigravitySessionContract.MINOR,
                runtimeId = "acp:antigravity",
                installationId = identity.installationId,
                companionVersion = BuildConfig.VERSION_NAME,
                cliVersion = BuildConfig.AGY_VERSION,
                hostEpoch = hostEpoch,
                binaryReady = binaryReady,
                signedIn = identity.signedInVerified && identity.grantEpoch > 0L,
                registrationId = identity.registrationId,
                grantEpoch = identity.grantEpoch,
                statusCode = statusCode,
                echoedNonce = client.requestNonce,
                supportedCapabilities = if (binaryReady) {
                    listOf(
                        "acp_v1",
                        "catalog_probe",
                        "text_turn",
                        "cancel",
                        "host_proxy_relay",
                        "quota_json",
                        "quota_live",
                        "image_file",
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

        override fun probeCatalog(
            relayPort: Int,
            relaySecret: String,
            expectedHostEpoch: Long,
        ): AntigravityCatalogResult {
            verifyHost()
            val store = identityStore()
            val prevIdentity = requireSessionIdentity { store.read() }
            if (expectedHostEpoch != hostEpoch) {
                return failedCatalog("HOST_EPOCH_MISMATCH", prevIdentity)
            }
            if (relayPort !in 1..65535 || !AntigravitySessionContract.RELAY_SECRET_REGEX.matches(relaySecret)) {
                return failedCatalog("INVALID_RELAY_CONFIG", prevIdentity)
            }
            val exe = executableFile()
            if (!exe.isFile || !exe.canExecute()) {
                return failedCatalog("BINARY_NOT_BUNDLED", prevIdentity)
            }
            val lease = AntigravityCoordinator.tryAcquire(
                id = "catalog_${UUID.randomUUID().toString().take(8)}",
                kind = AntigravityCoordinator.LeaseKind.CATALOG_PROBE,
            ) ?: return failedCatalog("RUNTIME_BUSY", prevIdentity)

            return try {
                runBlocking(Dispatchers.IO) {
                    val cli = NativeCli(
                        executable = exe,
                        home = File(noBackupFilesDir, "official"),
                        temp = File(cacheDir, "tmp"),
                        version = BuildConfig.AGY_VERSION,
                        relayPort = relayPort,
                        relaySecret = relaySecret,
                    )
                    if (!cli.signedIn()) {
                        val signedOut = requireSessionIdentity { store.recordSignedOut() }
                        return@runBlocking failedCatalog("AUTH_REQUIRED", signedOut)
                    }
                    val evidence = cli.discoverCatalog()
                    val verifiedIdentity = requireSessionIdentity { store.recordVerifiedSignIn(freshLogin = false) }
                    val options = evidence.session?.configOptions.orEmpty()
                    val modelOpt = options.firstOrNull { it.category == "model" || it.id == "model" }
                    val thoughtOpt = options.firstOrNull { it.category == "thought_level" || it.id == "thought_level" }
                    val models = modelOpt?.options.orEmpty().mapIndexed { idx, opt ->
                        AntigravityCatalogModel(
                            value = opt.value,
                            displayName = opt.name,
                            description = opt.description,
                            groupName = opt.groupName,
                            serverOrder = idx,
                            isDefault = opt.value == modelOpt?.currentValue,
                            effortIds = evidence.thoughtsByModel[opt.value]?.options.orEmpty().map { it.value },
                            defaultEffort = evidence.thoughtsByModel[opt.value]?.currentValue,
                        )
                    }.ifEmpty {
                        // If CLI only reports a currentValue without an explicit option list, surface it honestly.
                        val current = modelOpt?.currentValue?.takeIf { it.isNotBlank() }
                        if (current != null) {
                            listOf(
                                AntigravityCatalogModel(
                                    value = current,
                                    displayName = current,
                                    serverOrder = 0,
                                    isDefault = true,
                                ),
                            )
                        } else {
                            emptyList()
                        }
                    }
                    val thoughts = (thoughtOpt?.options.orEmpty() +
                        evidence.thoughtsByModel.values.flatMap { it?.options.orEmpty() }).distinctBy { it.value }.map { opt ->
                        AntigravityThoughtOption(
                            value = opt.value,
                            displayName = opt.name,
                            description = opt.description,
                        )
                    }
                    val encoded = AntigravityCatalogCodec.encode(
                        defaultModelValue = modelOpt?.currentValue,
                        models = models,
                        defaultThoughtLevel = thoughtOpt?.currentValue,
                        thoughtLevels = thoughts,
                        supportsHttpMcp = evidence.capabilities.httpMcp,
                        supportsAuto = options.any { it.id == "mode" && it.options.any { mode -> mode.value == "auto" } },
                    )
                    AntigravityCatalogResult(
                        accepted = true,
                        errorCode = null,
                        cliVersion = evidence.capabilities.agentVersion ?: BuildConfig.AGY_VERSION,
                        installationId = verifiedIdentity.installationId,
                        registrationId = verifiedIdentity.registrationId,
                        grantEpoch = verifiedIdentity.grantEpoch,
                        loadSessionSupported = evidence.capabilities.loadSession,
                        resumeSessionSupported = evidence.capabilities.resumeSession,
                        promptImageSupported = evidence.capabilities.promptImage,
                        catalogJson = encoded,
                        observedAtMillis = System.currentTimeMillis(),
                    )
                }
            } catch (failure: SessionIdentityUnavailable) {
                throw failure
            } catch (cancelled: java.util.concurrent.CancellationException) {
                throw cancelled
            } catch (e: AcpRpcErrorException) {
                if (e.code == -32000) {
                    failedCatalog("AUTH_REQUIRED", requireSessionIdentity { store.recordSignedOut() })
                } else {
                    failedCatalog("ACP_RPC_ERROR_${e.code}", requireSessionIdentity { store.read() })
                }
            } catch (_: Exception) {
                failedCatalog("CATALOG_PROBE_FAILED", requireSessionIdentity { store.read() })
            } finally {
                AntigravityCoordinator.release(lease)
            }
        }

        override fun readQuota(
            relayPort: Int, relaySecret: String, expectedHostEpoch: Long, registrationId: String, grantEpoch: Long,
        ): String {
            verifyHost()
            if (expectedHostEpoch != hostEpoch) return "HOST_EPOCH_MISMATCH"
            if (relayPort !in 1..65535 || !AntigravitySessionContract.RELAY_SECRET_REGEX.matches(relaySecret)) {
                return "INVALID_RELAY_CONFIG"
            }
            val lease = AntigravityCoordinator.tryAcquire("usage", AntigravityCoordinator.LeaseKind.QUOTA_READ)
                ?: return "RUNTIME_BUSY"
            return try {
                val identity = identityStore().read()
                if (!identity.signedInVerified || identity.registrationId != registrationId ||
                    identity.grantEpoch != grantEpoch || grantEpoch <= 0L
                ) return "IDENTITY_EPOCH_MISMATCH"
                val cli = NativeCli(executableFile(), File(noBackupFilesDir, "official"), File(cacheDir, "usage-tmp"),
                    BuildConfig.AGY_VERSION, relayPort, relaySecret)
                val output = runBlocking(Dispatchers.IO) { cli.readQuota() }
                AntigravityQuota.encode(AntigravityQuota.fromCli(output))
            } catch (_: Exception) {
                "QUOTA_UNAVAILABLE"
            } finally {
                AntigravityCoordinator.release(lease)
            }
        }

        override fun openImage(
            channelId: String, hostEpoch: Long, sessionId: String, path: String,
        ): ParcelFileDescriptor? {
            val uid = verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch || path.length > 2048) return null
            val turn = synchronized(lock) { activeTurn } ?: return null
            if (turn.channelId != channelId || turn.callingUid != uid) return null
            val image = verifiedImageFile(noBackupFilesDir, turn.workspace, sessionId, path)
                ?: return null
            return runCatching {
                val fd = android.system.Os.open(image.path, android.system.OsConstants.O_RDONLY or
                    android.system.OsConstants.O_NOFOLLOW or android.system.OsConstants.O_NONBLOCK, 0)
                try {
                    val stat = android.system.Os.fstat(fd)
                    if (!android.system.OsConstants.S_ISREG(stat.st_mode) || stat.st_size !in 1L..12_582_912L ||
                        stat.st_nlink != 1L
                    ) null else {
                        // Android can expose the same private file through different mount
                        // names. Match the open inode to the revalidated path, not /proc text.
                        val verified = verifiedImageFile(noBackupFilesDir, turn.workspace, sessionId, path)
                            ?: return@runCatching null
                        val located = android.system.Os.lstat(verified.path)
                        if (located.st_dev == stat.st_dev && located.st_ino == stat.st_ino &&
                            located.st_nlink == 1L && android.system.OsConstants.S_ISREG(located.st_mode) &&
                            synchronized(lock) { activeTurn === turn }
                        ) ParcelFileDescriptor.dup(fd) else null
                    }
                } finally {
                    android.system.Os.close(fd)
                }
            }.getOrNull()
        }

        override fun openTurn(spec: AntigravityTurnOpenSpec): AntigravityTurnChannel {
            val callingUid = verifyHost()
            if (spec.hostEpoch != hostEpoch) {
                return rejectedTurn(spec.channelId, "HOST_EPOCH_MISMATCH")
            }
            val exe = executableFile()
            if (!exe.isFile || !exe.canExecute()) {
                return rejectedTurn(spec.channelId, "BINARY_NOT_BUNDLED")
            }
            val admission = AntigravityCoordinator.acquireVerifiedTurn(
                store = identityStore(),
                id = "turn_${spec.channelId.take(24)}",
                expectedRegistrationId = spec.expectedRegistrationId,
                expectedGrantEpoch = spec.expectedGrantEpoch,
            )
            val turnAccess = when (admission) {
                is AntigravityCoordinator.TurnAdmission.Rejected -> return rejectedTurn(spec.channelId, admission.code)
                is AntigravityCoordinator.TurnAdmission.Granted -> admission
            }
            val lease = turnAccess.lease
            val identity = turnAccess.identity

            // Nothing owns the lease until the pump is registered. A failed second
            // pipe must close the first one and must not leave all later turns busy.
            val sessionWorkspace = try {
                isolatedSessionWorkspace(identity.registrationId, spec.bindingScopeKey).also {
                    check(it.isDirectory)
                }
            } catch (_: Exception) {
                AntigravityCoordinator.release(lease)
                return rejectedTurn(spec.channelId, "ANTIGRAVITY_WORKSPACE_FAILED")
            }
            val hostToRuntime: Array<ParcelFileDescriptor>
            val runtimeToHost: Array<ParcelFileDescriptor>
            try {
                hostToRuntime = ParcelFileDescriptor.createReliablePipe()
                try {
                    runtimeToHost = ParcelFileDescriptor.createReliablePipe()
                } catch (failure: Exception) {
                    hostToRuntime.forEach { AntigravityTurnChannel.closeQuietly(it) }
                    throw failure
                }
            } catch (_: Exception) {
                AntigravityCoordinator.release(lease)
                return rejectedTurn(spec.channelId, "ANTIGRAVITY_PIPE_FAILED")
            }
            val process = try {
                val cli = NativeCli(
                    executable = exe,
                    home = File(noBackupFilesDir, "official"),
                    temp = File(cacheDir, "tmp"),
                    version = BuildConfig.AGY_VERSION,
                    relayPort = spec.relayPort,
                    relaySecret = spec.relaySecret,
                )
                cli.startInteractiveAcp(sessionWorkspace)
            } catch (_: Throwable) {
                AntigravityCoordinator.release(lease)
                closePipes(hostToRuntime, runtimeToHost)
                return rejectedTurn(spec.channelId, "PROCESS_LAUNCH_FAILED")
            }

            val pump = AntigravityStdioPump(
                scope = scope,
                process = process,
                incomingFromHost = hostToRuntime[0],
                outgoingToHost = runtimeToHost[1],
                onStopped = { _, _ -> clearTurnIfMatches(spec.channelId) },
            )
            val turn = ActiveTurn(
                channelId = spec.channelId,
                callingUid = callingUid,
                workspace = sessionWorkspace,
                lease = lease,
                process = process,
                pump = pump,
                deathToken = spec.clientDeathToken,
            )
            synchronized(lock) {
                if (activeTurn != null) {
                    AntigravityCoordinator.release(lease)
                    pump.close()
                    runCatching { process.destroyForcibly() }
                    closePipes(hostToRuntime, runtimeToHost)
                    return rejectedTurn(spec.channelId, "RUNTIME_BUSY")
                }
                if (turn.deathToken != null) {
                    try {
                        turn.deathToken.linkToDeath(turn, 0)
                    } catch (_: RemoteException) {
                        AntigravityCoordinator.release(lease)
                        pump.close()
                        runCatching { process.destroyForcibly() }
                        closePipes(hostToRuntime, runtimeToHost)
                        return rejectedTurn(spec.channelId, "CLIENT_DEAD")
                    }
                }
                activeTurn = turn
            }
            pump.start()
            return AntigravityTurnChannel(
                channelId = spec.channelId,
                hostEpoch = hostEpoch,
                accepted = true,
                errorCode = null,
                workspaceCwd = sessionWorkspace.absolutePath,
                protocolReadFd = runtimeToHost[0],
                protocolWriteFd = hostToRuntime[1],
            )
        }

        override fun closeTurn(channelId: String, hostEpoch: Long) {
            val callingUid = verifyHost()
            closeTurnInternal(callingUid, channelId, hostEpoch, force = false)
        }

        override fun stopTurn(channelId: String, hostEpoch: Long) {
            val callingUid = verifyHost()
            closeTurnInternal(callingUid, channelId, hostEpoch, force = true)
        }

        override fun inspectSandboxStorage(hostEpoch: Long): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) return ""
            val active = synchronized(lock) { activeTurn }
            val snapshot = sandboxStorage().inspect(active?.workspace, active != null)
            return SandboxStorageContract.encodeSnapshot(snapshot)
        }

        override fun openSandboxFile(hostEpoch: Long, bucketId: String, relativePath: String): ParcelFileDescriptor? {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) return null
            val active = synchronized(lock) { activeTurn }
            return sandboxStorage().openReadOnlyFd(active?.workspace, active != null, bucketId, relativePath)
        }

        override fun deleteSandboxFile(hostEpoch: Long, bucketId: String, relativePath: String): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return SandboxStorageContract.encodeCleanupResult(
                    SandboxCleanupResult(accepted = false, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return SandboxStorageContract.encodeCleanupResult(
                sandboxStorage().deleteFile(active?.workspace, active != null, bucketId, relativePath),
            )
        }

        override fun cleanupSandboxStorage(hostEpoch: Long, bucketIdsJson: String, olderThanMs: Long): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return SandboxStorageContract.encodeCleanupResult(
                    SandboxCleanupResult(accepted = false, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            val buckets = SandboxStorageContract.decodeBucketIds(bucketIdsJson)
            return SandboxStorageContract.encodeCleanupResult(
                sandboxStorage().cleanup(active?.workspace, active != null, buckets, olderThanMs),
            )
        }

        override fun listSandboxDir(hostEpoch: Long, virtualPath: String): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeDirListing(
                    com.kiyori.engine.ipc.SandboxDirListing(false, virtualPath, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeDirListing(
                sandboxStorage().listDir(active?.workspace, active != null, virtualPath),
            )
        }

        override fun statSandboxPath(hostEpoch: Long, virtualPath: String): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeStat(
                    com.kiyori.engine.ipc.SandboxPathStat(false, false, virtualPath, errorCode = "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeStat(
                sandboxStorage().statPath(active?.workspace, active != null, virtualPath),
            )
        }

        override fun openSandboxPath(hostEpoch: Long, virtualPath: String, mode: String): ParcelFileDescriptor? {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) return null
            val active = synchronized(lock) { activeTurn }
            return sandboxStorage().openPath(active?.workspace, active != null, virtualPath, mode)
        }

        override fun mkdirSandboxDir(hostEpoch: Long, virtualPath: String): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage().mkdir(active?.workspace, active != null, virtualPath),
            )
        }

        override fun renameSandboxPath(hostEpoch: Long, fromPath: String, toPath: String): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage().rename(active?.workspace, active != null, fromPath, toPath),
            )
        }

        override fun deleteSandboxPath(hostEpoch: Long, virtualPath: String, recursive: Boolean): String {
            verifyHost()
            if (hostEpoch != this@AntigravitySessionService.hostEpoch) {
                return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                    com.kiyori.engine.ipc.SandboxFsOpResult(false, "HOST_EPOCH_MISMATCH"),
                )
            }
            val active = synchronized(lock) { activeTurn }
            return com.kiyori.engine.ipc.SandboxFilesystemContract.encodeOpResult(
                sandboxStorage().deletePath(active?.workspace, active != null, virtualPath, recursive),
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != AntigravitySessionContract.SESSION_BIND_ACTION) return null
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        closeActiveTurn(force = true)
        return false
    }

    override fun onDestroy() {
        closeActiveTurn(force = true)
        scope.cancel()
        super.onDestroy()
    }

    private fun isolatedSessionWorkspace(registrationId: String, bindingScopeKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$registrationId|$bindingScopeKey".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(noBackupFilesDir, "sessions/$digest/empty-workspace").apply { mkdirs() }
    }

    private fun closeTurnInternal(callingUid: Int, channelId: String, expectedEpoch: Long, force: Boolean) {
        val target = synchronized(lock) {
            val cur = activeTurn ?: return
            if (cur.callingUid != callingUid || cur.channelId != channelId || expectedEpoch != hostEpoch) {
                return
            }
            activeTurn = null
            cur
        }
        terminateTurn(target, force)
    }

    private fun clearTurnIfMatches(channelId: String) {
        val target = synchronized(lock) {
            val cur = activeTurn ?: return
            if (cur.channelId != channelId) return
            activeTurn = null
            cur
        }
        terminateTurn(target, force = false)
    }

    private fun closeActiveTurn(force: Boolean) {
        val target = synchronized(lock) {
            val cur = activeTurn ?: return
            activeTurn = null
            cur
        }
        terminateTurn(target, force)
    }

    private fun terminateTurn(turn: ActiveTurn, force: Boolean) {
        turn.deathToken?.let { runCatching { it.unlinkToDeath(turn, 0) } }
        turn.pump.close()
        runCatching {
            if (force) {
                turn.process.destroyForcibly()
                turn.process.waitFor(1500, TimeUnit.MILLISECONDS)
            } else {
                if (turn.process.isAlive) turn.process.destroy()
                if (!turn.process.waitFor(800, TimeUnit.MILLISECONDS)) {
                    turn.process.destroyForcibly()
                    turn.process.waitFor(1500, TimeUnit.MILLISECONDS)
                }
            }
        }
        AntigravityCoordinator.release(turn.lease)
        scope.launch {
            val cur = synchronized(lock) { activeTurn }
            if (cur == null) {
                runCatching { sandboxStorage().runAutomaticGc(activeWorkspace = null, hasActiveTurn = false) }
            }
        }
    }

    private fun failedCatalog(errorCode: String, identity: AntigravityIdentityState): AntigravityCatalogResult =
        AntigravityCatalogResult(
            accepted = false,
            errorCode = errorCode,
            cliVersion = BuildConfig.AGY_VERSION,
            installationId = identity.installationId,
            registrationId = identity.registrationId,
            grantEpoch = identity.grantEpoch,
            loadSessionSupported = false,
            resumeSessionSupported = false,
            promptImageSupported = false,
            catalogJson = "",
            observedAtMillis = System.currentTimeMillis(),
        )

    private fun rejectedTurn(channelId: String, errorCode: String): AntigravityTurnChannel =
        AntigravityTurnChannel(
            channelId = channelId,
            hostEpoch = hostEpoch,
            accepted = false,
            errorCode = errorCode,
            workspaceCwd = null,
            protocolReadFd = null,
            protocolWriteFd = null,
        )

    private fun closePipes(a: Array<ParcelFileDescriptor>, b: Array<ParcelFileDescriptor>) {
        a.forEach { AntigravityTurnChannel.closeQuietly(it) }
        b.forEach { AntigravityTurnChannel.closeQuietly(it) }
    }
}
