package com.kiyori.platform.engines

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.ClientHello
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.engine.ipc.RuntimeOpenSpec
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class CompanionRuntimeProbeResult(
    val packageName: String,
    val state: RuntimeInstallState,
    val companionVersion: String? = null,
    val cliVersion: String? = null,
    val protocolDigest: String? = null,
    val hostEpoch: Long? = null,
    val supportedCapabilities: List<String> = emptyList(),
    val diagnosticCode: String? = null,
)

/**
 * Discovers, verifies actual APK signing certificates, binds, and manages the lifecycle of the
 * optional isolated-UID Codex companion runtime (`com.kiyori.codexruntime` or `.clone`).
 * Never trusts buildType strings or JSON-claimed UIDs; always verifies signing digests at runtime.
 */
class RuntimeConnector(
    private val context: Context,
    private val clientVersion: String = "0.1.0",
) {
    private val appContext = context.applicationContext
    @Volatile
    private var activeConnection: BoundRuntimeHandle? = null

    data class BoundRuntimeHandle(
        val packageName: String,
        val hello: RuntimeHello,
        val binder: IAgentRuntime,
        val serviceConnection: ServiceConnection,
        val onDeath: () -> Unit,
    ) {
        fun openChannel(spec: RuntimeOpenSpec, accessToken: String): RuntimeChannel {
            val pipe = ParcelFileDescriptor.createReliablePipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]
            // Write one-shot auth material asynchronously so pipe never blocks Binder thread.
            val writer = Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                        out.write(accessToken.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            return try {
                binder.open(spec, readEnd)
            } finally {
                RuntimeChannel.closeQuietly(readEnd)
                writer.join(1500L)
            }
        }
    }

    fun companionPackageName(): String =
        if (appContext.packageName.endsWith(".clone")) {
            "com.kiyori.codexruntime.clone"
        } else {
            "com.kiyori.codexruntime"
        }

    /**
     * Local non-network installation & signature check (safe to run without launching the companion).
     */
    fun inspectInstalledStatic(): CompanionRuntimeProbeResult {
        val targetPkg = companionPackageName()
        val pm = appContext.packageManager
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(targetPkg, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(targetPkg, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull() ?: return CompanionRuntimeProbeResult(
            packageName = targetPkg,
            state = RuntimeInstallState.NOT_INSTALLED,
            diagnosticCode = "COMPANION_PACKAGE_NOT_FOUND",
        )

        val hostDigests = signingDigestsFor(appContext.packageName)
        val companionDigests = signingDigestsFor(targetPkg)
        if (hostDigests.isEmpty() || hostDigests.intersect(companionDigests).isEmpty()) {
            return CompanionRuntimeProbeResult(
                packageName = targetPkg,
                state = RuntimeInstallState.FAULTED,
                companionVersion = pkgInfo.versionName,
                diagnosticCode = "SIGNING_CERTIFICATE_MISMATCH",
            )
        }
        return CompanionRuntimeProbeResult(
            packageName = targetPkg,
            state = RuntimeInstallState.VERIFYING,
            companionVersion = pkgInfo.versionName,
            diagnosticCode = "INSTALLED_SIGNATURE_VERIFIED",
        )
    }

    /**
     * Explicitly binds the verified companion service and performs `IAgentRuntime.hello`.
     * Only invoked on explicit user diagnostic tap or admitted Codex turn execution.
     */
    suspend fun bindAndHello(
        timeoutMillis: Long = 20_000L,
        onDisconnected: () -> Unit = {},
    ): Result<BoundRuntimeHandle> = withContext(Dispatchers.IO) {
        val staticProbe = inspectInstalledStatic()
        if (staticProbe.state == RuntimeInstallState.NOT_INSTALLED) {
            return@withContext Result.failure(IllegalStateException("COMPANION_NOT_INSTALLED"))
        }
        if (staticProbe.state == RuntimeInstallState.FAULTED) {
            return@withContext Result.failure(SecurityException(staticProbe.diagnosticCode ?: "UNTRUSTED_COMPANION"))
        }

        val targetPkg = staticProbe.packageName
        val intent = Intent(AgentRuntimeContractVersion.CODEX_RUNTIME_SERVICE_ACTION).apply {
            setClassName(targetPkg, "com.kiyori.codexruntime.CodexRuntimeService")
        }
        val boundDeferred = CompletableDeferred<IAgentRuntime>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val iface = IAgentRuntime.Stub.asInterface(service)
                if (iface != null) {
                    boundDeferred.complete(iface)
                } else {
                    boundDeferred.completeExceptionally(IllegalStateException("NULL_RUNTIME_BINDER"))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                activeConnection = null
                onDisconnected()
            }

            override fun onBindingDied(name: ComponentName?) {
                activeConnection = null
                onDisconnected()
            }
        }

        val bindAccepted = runCatching {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bindAccepted) {
            return@withContext Result.failure(IllegalStateException("BIND_SERVICE_FAILED"))
        }

        val binder = withTimeoutOrNull(timeoutMillis) {
            runCatching { boundDeferred.await() }.getOrNull()
        }
        if (binder == null) {
            runCatching { appContext.unbindService(connection) }
            return@withContext Result.failure(IllegalStateException("HANDSHAKE_TIMEOUT"))
        }

        val hello = runCatching {
            binder.hello(
                ClientHello(
                    clientPackage = appContext.packageName,
                    clientVersion = clientVersion,
                    contractMajor = AgentRuntimeContractVersion.MAJOR,
                    contractMinor = AgentRuntimeContractVersion.MINOR,
                    requestNonce = UUID.randomUUID().toString(),
                ),
            )
        }.getOrElse { error ->
            runCatching { appContext.unbindService(connection) }
            return@withContext Result.failure(error)
        }

        if (hello.contractMajor != AgentRuntimeContractVersion.MAJOR) {
            runCatching { appContext.unbindService(connection) }
            return@withContext Result.failure(IllegalStateException("INCOMPATIBLE_CONTRACT_MAJOR"))
        }

        val handle = BoundRuntimeHandle(
            packageName = targetPkg,
            hello = hello,
            binder = binder,
            serviceConnection = connection,
            onDeath = onDisconnected,
        )
        runCatching {
            binder.asBinder().linkToDeath(
                {
                    activeConnection = null
                    onDisconnected()
                },
                0,
            )
        }
        activeConnection = handle
        Result.success(handle)
    }

    suspend fun probeLive(timeoutMillis: Long = 20_000L): CompanionRuntimeProbeResult {
        val staticProbe = inspectInstalledStatic()
        if (staticProbe.state == RuntimeInstallState.NOT_INSTALLED || staticProbe.state == RuntimeInstallState.FAULTED) {
            return staticProbe
        }
        val bound = bindAndHello(timeoutMillis).getOrElse { error ->
            return CompanionRuntimeProbeResult(
                packageName = staticProbe.packageName,
                state = RuntimeInstallState.FAULTED,
                companionVersion = staticProbe.companionVersion,
                diagnosticCode = error.message ?: "PROBE_FAILED",
            )
        }
        val hello = bound.hello
        val resolvedState = when {
            hello.contractMajor != AgentRuntimeContractVersion.MAJOR -> RuntimeInstallState.INCOMPATIBLE_VERSION
            !hello.binaryReady -> RuntimeInstallState.BINARY_NOT_BUNDLED
            else -> RuntimeInstallState.READY
        }
        unbindActive()
        return CompanionRuntimeProbeResult(
            packageName = bound.packageName,
            state = resolvedState,
            companionVersion = hello.companionVersion,
            cliVersion = hello.cliVersion,
            protocolDigest = hello.protocolSchemaDigest,
            hostEpoch = hello.hostEpoch,
            supportedCapabilities = hello.supportedCapabilities,
            diagnosticCode = hello.statusCode,
        )
    }

    fun unbindActive() {
        val current = activeConnection ?: return
        activeConnection = null
        runCatching { appContext.unbindService(current.serviceConnection) }
    }

    private fun signingDigestsFor(pkg: String): Set<String> {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                appContext.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
            }
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            } ?: return emptySet()
            val digest = MessageDigest.getInstance("SHA-256")
            signatures.mapTo(mutableSetOf()) { sig ->
                digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }
        }.getOrDefault(emptySet())
    }
}
