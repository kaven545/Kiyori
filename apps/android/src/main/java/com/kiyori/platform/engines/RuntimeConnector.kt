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

    data class BoundRuntimeHandle(
        val packageName: String,
        val hello: RuntimeHello,
        val binder: IAgentRuntime,
        val serviceConnection: ServiceConnection,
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
    ): Result<BoundRuntimeHandle> {
        // A diagnostic probe and a live session may overlap. Each caller owns exactly one bind,
        // including cancellation while returning from the IO dispatcher.
        var pending: ServiceConnection? = null
        try {
            val result = withContext(Dispatchers.IO) {
                connect(timeoutMillis, onDisconnected) { pending = it }
            }
            if (result.isSuccess) pending = null
            return result
        } finally {
            pending?.let { runCatching { appContext.unbindService(it) } }
        }
    }

    private suspend fun connect(
        timeoutMillis: Long,
        onDisconnected: () -> Unit,
        onBound: (ServiceConnection) -> Unit,
    ): Result<BoundRuntimeHandle> {
        val staticProbe = inspectInstalledStatic()
        if (staticProbe.state == RuntimeInstallState.NOT_INSTALLED) {
            return Result.failure(IllegalStateException("COMPANION_NOT_INSTALLED"))
        }
        if (staticProbe.state == RuntimeInstallState.FAULTED) {
            return Result.failure(SecurityException(staticProbe.diagnosticCode ?: "UNTRUSTED_COMPANION"))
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
                boundDeferred.completeExceptionally(IllegalStateException("RUNTIME_DISCONNECTED"))
                onDisconnected()
            }

            override fun onBindingDied(name: ComponentName?) {
                boundDeferred.completeExceptionally(IllegalStateException("RUNTIME_DISCONNECTED"))
                onDisconnected()
            }
        }

        val bindAccepted = runCatching {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bindAccepted) {
            return Result.failure(IllegalStateException("BIND_SERVICE_FAILED"))
        }

        onBound(connection)
        val binder = withTimeoutOrNull(timeoutMillis) {
            runCatching { boundDeferred.await() }.getOrNull()
        }
        if (binder == null) {
            return Result.failure(IllegalStateException("HANDSHAKE_TIMEOUT"))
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
            return Result.failure(error)
        }

        if (hello.contractMajor != AgentRuntimeContractVersion.MAJOR ||
            hello.runtimeId != "codex-app-server" || hello.cliVersion != "0.178.0" ||
            hello.protocolSchemaDigest != "7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224"
        ) {
            return Result.failure(IllegalStateException("INCOMPATIBLE_CONTRACT_MAJOR"))
        }

        val handle = BoundRuntimeHandle(
            packageName = targetPkg,
            hello = hello,
            binder = binder,
            serviceConnection = connection,
        )
        return Result.success(handle)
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
            hello.statusCode == "BINARY_START_FAILED" -> RuntimeInstallState.FAULTED
            !hello.binaryReady -> RuntimeInstallState.BINARY_NOT_BUNDLED
            else -> RuntimeInstallState.READY
        }
        release(bound)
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

    fun release(handle: BoundRuntimeHandle) {
        runCatching { appContext.unbindService(handle.serviceConnection) }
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
