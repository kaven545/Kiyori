package com.kiyori.codexruntime

import android.content.Context
import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeOpenSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
        val process: Process,
        val pump: StdioPump,
        val toolServer: ToolChannelServer,
    )

    fun isBinaryReady(): Boolean = RuntimePolicy.resolvePackagedExecutable(context) != null

    fun openSession(
        callingUid: Int,
        hostEpoch: Long,
        spec: RuntimeOpenSpec,
        oneShotAuth: ParcelFileDescriptor?,
    ): RuntimeChannel {
        val token = readOneShotToken(oneShotAuth)
            ?: return rejectedChannel(spec.sessionId, hostEpoch, "AUTH_MATERIAL_MISSING")
        RuntimePolicy.validateOpenRequest(
            sessionId = spec.sessionId,
            registrationPartitionId = spec.registrationPartitionId,
            fundingMode = spec.fundingMode,
            securityLevel = spec.securityLevel,
        )
        val executable = RuntimePolicy.resolvePackagedExecutable(context)
            ?: return rejectedChannel(spec.sessionId, hostEpoch, "BINARY_NOT_BUNDLED")

        synchronized(lock) {
            if (activeSession != null) {
                return rejectedChannel(spec.sessionId, hostEpoch, "RUNTIME_BUSY")
            }
            val partitionRoot = RuntimePolicy.prepareIsolatedHome(context, spec.registrationPartitionId)
            val args = RuntimePolicy.buildLaunchArguments(executable.absolutePath, spec.fundingMode)
            val env = RuntimePolicy.buildIsolatedEnvironment(partitionRoot, spec.fundingMode, token)

            val processBuilder = ProcessBuilder(args)
                .directory(File(partitionRoot, "work"))
            processBuilder.environment().clear()
            processBuilder.environment().putAll(env)

            val hostToRuntime = ParcelFileDescriptor.createReliablePipe()
            val runtimeToHost = ParcelFileDescriptor.createReliablePipe()
            val hostToTool = ParcelFileDescriptor.createReliablePipe()
            val toolToHost = ParcelFileDescriptor.createReliablePipe()

            val process = try {
                processBuilder.start()
            } catch (_: Throwable) {
                closeAll(hostToRuntime, runtimeToHost, hostToTool, toolToHost)
                return rejectedChannel(spec.sessionId, hostEpoch, "PROCESS_LAUNCH_FAILED")
            }

            val toolServer = ToolChannelServer(hostToTool[0], toolToHost[1])
            val pump = StdioPump(
                scope = scope,
                process = process,
                incomingFromHost = hostToRuntime[0],
                outgoingToHost = runtimeToHost[1],
                onStopped = { clearIfMatches(spec.sessionId, hostEpoch) },
            )
            activeSession = ActiveSession(
                sessionId = spec.sessionId,
                hostEpoch = hostEpoch,
                callingUid = callingUid,
                process = process,
                pump = pump,
                toolServer = toolServer,
            )
            pump.start()

            return RuntimeChannel(
                sessionId = spec.sessionId,
                hostEpoch = hostEpoch,
                accepted = true,
                errorCode = null,
                protocolReadFd = runtimeToHost[0],
                protocolWriteFd = hostToRuntime[1],
                toolReadFd = toolToHost[0],
                toolWriteFd = hostToTool[1],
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
        synchronized(lock) {
            if (activeSession?.sessionId == sessionId && activeSession?.hostEpoch == hostEpoch) {
                activeSession = null
            }
        }
    }

    private fun terminate(session: ActiveSession, force: Boolean) {
        session.toolServer.close()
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

    private fun readOneShotToken(fd: ParcelFileDescriptor?): String? {
        if (fd == null) return null
        return try {
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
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
                out.toString(Charsets.UTF_8.name()).trim().takeIf { it.isNotEmpty() }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun closeAll(vararg pairs: Array<ParcelFileDescriptor>) {
        pairs.forEach { pair ->
            pair.forEach { RuntimeChannel.closeQuietly(it) }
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
