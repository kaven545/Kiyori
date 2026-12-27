package com.kiyori.codexruntime

import android.content.Context
import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeOpenSpec
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class StartedCodexProcess<F : Closeable, N : Closeable, P : Any>(
    val hostToRuntime: Array<F>,
    val runtimeToHost: Array<F>,
    val network: N,
    val process: P,
)

internal fun <F : Closeable, N : Closeable, P : Any> launchCodexProcess(
    createPipe: () -> Array<F>,
    createNetwork: () -> N,
    start: (N) -> P,
): StartedCodexProcess<F, N, P>? {
    // Register both ends before attempting the next allocation, including the second pipe.
    val owned = ArrayList<Closeable>(5)
    fun acquirePipe(): Array<F> = createPipe().also { pair ->
        pair.forEach { owned.add(it) }
    }

    val hostToRuntime: Array<F>
    val runtimeToHost: Array<F>
    val network: N
    val process: P
    try {
        hostToRuntime = acquirePipe()
        runtimeToHost = acquirePipe()
        network = createNetwork().also { owned.add(it) }
        process = start(network)
    } catch (failure: Throwable) {
        var fatal = failure.takeUnless { it is Exception }
        var cancellation = failure as? CancellationException
        for (index in owned.indices.reversed()) {
            try {
                owned[index].close()
            } catch (closing: Throwable) {
                // Finish releasing the other ends even when cancellation or an Error must escape.
                if (fatal == null && closing !is Exception) fatal = closing
                if (cancellation == null && closing is CancellationException) cancellation = closing
            }
        }
        fatal?.let { throw it }
        cancellation?.let { throw it }
        return null
    }

    // A returned process now needs session supervision. Never classify later errors as launch failures.
    return StartedCodexProcess(hostToRuntime, runtimeToHost, network, process)
}

internal class ProcessSupervisor(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeSession: ActiveSession? = null

    private data class ActiveSession(
        val sessionId: String,
        val hostEpoch: Long,
        val callingUid: Int,
        val partitionRoot: File,
        val process: Process,
        val pump: StdioPump,
        val network: CodexNetwork,
    )

    fun activePartitionRoot(): File? = synchronized(lock) { activeSession?.partitionRoot }

    fun scheduleIdleAutomaticGc(storage: CodexSandboxStorage) {
        scope.launch {
            val active = activePartitionRoot()
            runCatching { storage.runAutomaticGc(active) }
        }
    }

    // Failures are never cached. A manual check always performs a fresh local launch.
    @Volatile private var verified = false

    @Synchronized
    fun checkStartup(): String {
        val result = CodexStartup.check(
            RuntimePolicy.packagedExecutable(context),
            File(context.noBackupFilesDir, "codex_probe"),
            BuildConfig.CODEX_LOCK_CLI_VERSION,
        )
        val cli = RuntimePolicy.packagedExecutable(context)
        verified = result == "READY" && cli != null &&
            CodexStartup.hostReady(cli, File(context.noBackupFilesDir, "codex_probe"))
        if (result == "READY" && !verified) return "CODE_HOST_FAILED"
        return result
    }

    private data class OneShotAuthPayload(
        val accessToken: String,
        val proxyPort: Int? = null,
        val proxySecret: String? = null,
        val policy: SessionPolicyOverride? = null,
    )

    fun openSession(
        callingUid: Int,
        hostEpoch: Long,
        spec: RuntimeOpenSpec,
        oneShotAuth: ParcelFileDescriptor?,
    ): RuntimeChannel {
        val managed = spec.fundingMode == RuntimePolicy.MANAGED
        val payload = readOneShotPayload(oneShotAuth, managed)
            ?: return rejectedChannel(spec.sessionId, hostEpoch, "AUTH_MATERIAL_MISSING")
        RuntimePolicy.validateOpenRequest(
            sessionId = spec.sessionId,
            registrationPartitionId = spec.registrationPartitionId,
            fundingMode = spec.fundingMode,
            securityLevel = spec.securityLevel,
        )
        if (spec.enableWorkspaceTools || !verified) {
            return rejectedChannel(spec.sessionId, hostEpoch, "RUNTIME_NOT_READY")
        }
        val executable = RuntimePolicy.packagedExecutable(context)?.takeIf { it.isFile && it.canExecute() }
            ?: return rejectedChannel(spec.sessionId, hostEpoch, "BINARY_NOT_BUNDLED")

        synchronized(lock) {
            if (activeSession != null) {
                return rejectedChannel(spec.sessionId, hostEpoch, "RUNTIME_BUSY")
            }
            val partitionRoot = RuntimePolicy.prepareIsolatedHome(
                context = context,
                registrationPartitionId = spec.registrationPartitionId,
                policyOverride = payload.policy,
                managed = managed,
            )
            val args = RuntimePolicy.buildLaunchArguments(executable.absolutePath, spec.fundingMode)
            val env = RuntimePolicy.buildIsolatedEnvironment(partitionRoot, spec.fundingMode, payload.accessToken)

            val processBuilder = ProcessBuilder(args)
                .directory(File(partitionRoot, "work"))
            processBuilder.environment().clear()
            processBuilder.environment().putAll(env)

            val started = launchCodexProcess(
                createPipe = { ParcelFileDescriptor.createReliablePipe() },
                createNetwork = {
                    CodexNetwork(
                        managed = managed,
                        upstreamRelayPort = payload.proxyPort,
                        upstreamRelaySecret = payload.proxySecret,
                    )
                },
                start = { network ->
                    processBuilder.environment().putAll(network.environment(partitionRoot))
                    processBuilder.start()
                },
            ) ?: return rejectedChannel(spec.sessionId, hostEpoch, "PROCESS_LAUNCH_FAILED")

            val pump = StdioPump(
                scope = scope,
                process = started.process,
                incomingFromHost = started.hostToRuntime[0],
                outgoingToHost = started.runtimeToHost[1],
                onStopped = { _, _ -> clearIfMatches(spec.sessionId, hostEpoch) },
            )
            activeSession = ActiveSession(
                sessionId = spec.sessionId,
                hostEpoch = hostEpoch,
                callingUid = callingUid,
                partitionRoot = partitionRoot,
                process = started.process,
                pump = pump,
                network = started.network,
            )
            pump.start()

            return RuntimeChannel(
                sessionId = spec.sessionId,
                hostEpoch = hostEpoch,
                accepted = true,
                errorCode = null,
                protocolReadFd = started.runtimeToHost[0],
                protocolWriteFd = started.hostToRuntime[1],
                toolReadFd = null,
                toolWriteFd = null,
            )
        }
    }

    fun closeSession(callingUid: Int, sessionId: String, hostEpoch: Long, force: Boolean) {
        val target = synchronized(lock) {
            val current = activeSession ?: return
            if (current.callingUid != callingUid || current.sessionId != sessionId || current.hostEpoch != hostEpoch) {
                return
            }
            activeSession = null
            current
        }
        terminate(target, force)
    }

    fun closeAllForEpoch(hostEpoch: Long) {
        val target = synchronized(lock) {
            val current = activeSession ?: return
            if (current.hostEpoch != hostEpoch) return
            activeSession = null
            current
        }
        terminate(target, force = true)
    }

    private fun clearIfMatches(sessionId: String, hostEpoch: Long) {
        val target = synchronized(lock) {
            val current = activeSession
            if (current != null && current.sessionId == sessionId && current.hostEpoch == hostEpoch) {
                activeSession = null
                current
            } else {
                null
            }
        }
        if (target != null) {
            terminate(target, force = false)
        }
    }

    private fun terminate(session: ActiveSession, force: Boolean) {
        session.network.close()
        session.pump.close()
        runCatching {
            if (force) {
                session.process.destroyForcibly()
            } else {
                session.process.destroy()
                if (!session.process.waitFor(3, TimeUnit.SECONDS)) {
                    session.process.destroyForcibly()
                }
            }
        }
    }

    private fun readOneShotPayload(fd: ParcelFileDescriptor?, managed: Boolean): OneShotAuthPayload? {
        if (fd == null) return null
        return try {
            val raw = ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > AgentRuntimeContractVersion.MAX_AUTH_PIPE_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name()).trim()
            }
            if (raw.isEmpty()) return null
            if (!raw.startsWith("{")) {
                return if (managed) null else OneShotAuthPayload(accessToken = raw)
            }
            val json = org.json.JSONObject(raw)
            val token = json.optString("token").trim()
            if (managed != token.isEmpty()) return null
            val proxyPort = json.optInt("proxyPort", -1).takeIf { it in 1..65535 }
            val proxySecret = json.optString("proxySecret").trim().takeIf { it.isNotEmpty() && proxyPort != null }
            if (managed && proxySecret == null) return null
            val policyObj = json.optJSONObject("policy")
            val policy = policyObj?.let {
                RuntimePolicy.sanitizePolicy(
                    SessionPolicyOverride(
                        approvalPolicy = it.optString("approvalPolicy", "on-request"),
                        sandboxMode = it.optString("sandboxMode", "read-only"),
                        webSearch = it.optString("webSearch", "disabled"),
                        nativeImages = managed && it.optBoolean("nativeImages", false),
                        codeMode = it.optBoolean("codeMode", true),
                    ),
                )
            }
            OneShotAuthPayload(
                accessToken = token,
                proxyPort = proxyPort,
                proxySecret = proxySecret,
                policy = policy,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun rejectedChannel(sessionId: String, hostEpoch: Long, code: String): RuntimeChannel =
        RuntimeChannel(
            sessionId = sessionId,
            hostEpoch = hostEpoch,
            accepted = false,
            errorCode = code,
            protocolReadFd = null,
            protocolWriteFd = null,
            toolReadFd = null,
            toolWriteFd = null,
        )
}
