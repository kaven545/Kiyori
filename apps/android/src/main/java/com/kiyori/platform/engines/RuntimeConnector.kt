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
import com.kiyori.engine.ipc.CodexIssue
import com.kiyori.engine.ipc.explanation
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.engine.ipc.RuntimeOpenSpec
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** UI surfaces share the same stage, localized remediation and sanitized code. */
data class RuntimeDiagnostic(val stage: Int, val explanation: Int, val code: String)

private fun CodexIssue.stage(): Int = when (this) {
    CodexIssue.PACKAGE_QUERY_FAILED, CodexIssue.COMPANION_PACKAGE_NOT_FOUND, CodexIssue.PACKAGE_DISABLED -> 1
    CodexIssue.SIGNATURE_UNAVAILABLE, CodexIssue.SIGNING_CERTIFICATE_MISMATCH, CodexIssue.BIND_PERMISSION_DENIED -> 2
    CodexIssue.SERVICE_NOT_FOUND, CodexIssue.SERVICE_DISABLED, CodexIssue.SERVICE_CONFIGURATION_INVALID,
    CodexIssue.BIND_SERVICE_FAILED, CodexIssue.BIND_REJECTED, CodexIssue.NULL_RUNTIME_BINDER,
    CodexIssue.RUNTIME_DISCONNECTED, CodexIssue.BIND_TIMEOUT -> 3
    CodexIssue.HELLO_REJECTED, CodexIssue.HELLO_FAILED, CodexIssue.HELLO_TIMEOUT, CodexIssue.HELLO_BUSY,
    CodexIssue.INCOMPATIBLE_CONTRACT_MAJOR, CodexIssue.RUNTIME_ID_MISMATCH, CodexIssue.CLI_VERSION_MISMATCH,
    CodexIssue.SCHEMA_MISMATCH, CodexIssue.PROBE_FAILED -> 4
    CodexIssue.CODE_HOST_FAILED, CodexIssue.BINARY_NOT_BUNDLED, CodexIssue.BINARY_NOT_EXECUTABLE, CodexIssue.BINARY_HOME_FAILED,
    CodexIssue.BINARY_LAUNCH_FAILED, CodexIssue.BINARY_TIMEOUT, CodexIssue.BINARY_EXIT,
    CodexIssue.BINARY_VERSION_MISMATCH, CodexIssue.BINARY_START_FAILED -> 5
}

data class CompanionRuntimeProbeResult(
    val packageName: String,
    val state: RuntimeInstallState,
    val companionVersion: String? = null,
    val cliVersion: String? = null,
    val protocolDigest: String? = null,
    val hostEpoch: Long? = null,
    val supportedCapabilities: List<String> = emptyList(),
    val diagnosticCode: String? = null,
    val installedAt: Long? = null,
    val supportsSelfCheck: Boolean = false,
) {
    private val failure: CodexIssue? get() = when (state) {
        RuntimeInstallState.FAULTED, RuntimeInstallState.INCOMPATIBLE_VERSION,
        RuntimeInstallState.BINARY_NOT_BUNDLED, RuntimeInstallState.NOT_INSTALLED -> CodexIssue.parse(diagnosticCode)
        else -> null
    }

    val issue: RuntimeDiagnostic? get() = failure?.let {
        val code = if (it == CodexIssue.BINARY_EXIT) CodexIssue.binaryFailure(diagnosticCode.orEmpty()) else it.name
        RuntimeDiagnostic(it.stage(), it.explanation, code)
    }

    fun safeReport(sdk: Int, abi: String): String {
        val reason = issue?.code ?: return ""
        return listOf(
            "Kiyori · Codex", "Android API $sdk · $abi", "IPC ${AgentRuntimeContractVersion.MAJOR}.${AgentRuntimeContractVersion.MINOR}",
            "Companion ${companionVersion?.takeIf { it.matches(Regex("[0-9.]{1,32}")) } ?: "-"}",
            "CLI ${cliVersion?.takeIf { it.matches(Regex("[0-9.]{1,32}")) } ?: "-"}", reason,
        ).joinToString("\n")
    }
}

private class ProbeFailure(val issue: CodexIssue) : IllegalStateException(issue.name)

internal fun handshakeIssue(hello: RuntimeHello): CodexIssue? = when {
    hello.contractMajor != AgentRuntimeContractVersion.MAJOR -> CodexIssue.INCOMPATIBLE_CONTRACT_MAJOR
    hello.runtimeId != "codex-app-server" -> CodexIssue.RUNTIME_ID_MISMATCH
    hello.cliVersion != "0.178.0" -> CodexIssue.CLI_VERSION_MISMATCH
    hello.protocolSchemaDigest != "7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224" ->
        CodexIssue.SCHEMA_MISMATCH
    else -> null
}

internal fun failedProbe(issue: CodexIssue): RuntimeInstallState = when (issue) {
    CodexIssue.COMPANION_PACKAGE_NOT_FOUND -> RuntimeInstallState.NOT_INSTALLED
    CodexIssue.CLI_VERSION_MISMATCH, CodexIssue.SCHEMA_MISMATCH, CodexIssue.RUNTIME_ID_MISMATCH,
    CodexIssue.INCOMPATIBLE_CONTRACT_MAJOR, CodexIssue.BINARY_VERSION_MISMATCH -> RuntimeInstallState.INCOMPATIBLE_VERSION
    CodexIssue.BINARY_NOT_BUNDLED -> RuntimeInstallState.BINARY_NOT_BUNDLED
    else -> RuntimeInstallState.FAULTED
}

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
        fun openChannel(
            spec: RuntimeOpenSpec,
            accessToken: String,
            proxyRelay: HostCodexProxyRelay? = null,
            approvalPolicy: String? = null,
            sandboxMode: String? = null,
            webSearch: String? = null,
            codeMode: Boolean = true,
            nativeImages: Boolean = false,
        ): RuntimeChannel {
            if (spec.fundingMode == "codex_managed") {
                check("codex_managed" in hello.supportedCapabilities) { "CODEX_UPDATE_REQUIRED" }
                check(accessToken.isEmpty() && proxyRelay != null)
            }
            val supportsEnvelope = "host_proxy_relay" in hello.supportedCapabilities ||
                "dynamic_policy" in hello.supportedCapabilities
            val payloadBytes = if (supportsEnvelope && (proxyRelay != null || approvalPolicy != null || sandboxMode != null)) {
                val root = org.json.JSONObject().put("v", 2).put("token", accessToken)
                if (proxyRelay != null) {
                    root.put("proxyPort", proxyRelay.port)
                    root.put("proxySecret", proxyRelay.secret)
                }
                if (approvalPolicy != null || sandboxMode != null || webSearch != null) {
                    val policy = org.json.JSONObject()
                        .put("approvalPolicy", approvalPolicy ?: "on-request")
                        .put("sandboxMode", sandboxMode ?: "read-only")
                        .put("webSearch", webSearch ?: "disabled")
                        .put("codeMode", codeMode)
                        .put("nativeImages", nativeImages)
                    root.put("policy", policy)
                }
                root.toString().toByteArray(Charsets.UTF_8)
            } else {
                accessToken.toByteArray(Charsets.UTF_8)
            }
            val pipe = ParcelFileDescriptor.createReliablePipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]
            // Write one-shot auth material asynchronously so pipe never blocks Binder thread.
            val writer = Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                        out.write(payloadBytes)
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
    private fun component(name: String) = ComponentName(companionPackageName(), "com.kiyori.codexruntime.$name")

    fun inspectInstalledStatic(): CompanionRuntimeProbeResult {
        val target = companionPackageName()
        val pm = appContext.packageManager
        val access = AgentRuntimeContractVersion.PERMISSION_BIND_CODEX_RUNTIME
        var snapshot = CompanionRuntimeProbeResult(target, RuntimeInstallState.VERIFYING)
        fun reject(issue: CodexIssue) = snapshot.copy(state = failedProbe(issue), diagnosticCode = issue.name)
        try {
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(target, flags or PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS)
            snapshot = snapshot.copy(companionVersion = info.versionName, installedAt = info.lastUpdateTime)
            if (info.applicationInfo?.enabled != true) return reject(CodexIssue.PACKAGE_DISABLED)
            // Compare current APK signers, including on devices with signing history.
            @Suppress("DEPRECATION")
            fun signers(pkg: android.content.pm.PackageInfo) =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkg.signingInfo?.apkContentsSigners.orEmpty().toSet()
                else pkg.signatures.orEmpty().toSet()
            @Suppress("DEPRECATION")
            val host = signers(pm.getPackageInfo(appContext.packageName, flags))
            val runtime = signers(info)
            if (host.isEmpty() || runtime.isEmpty()) return reject(CodexIssue.SIGNATURE_UNAVAILABLE)
            if (host.intersect(runtime).isEmpty()) return reject(CodexIssue.SIGNING_CERTIFICATE_MISMATCH)
            if (appContext.checkSelfPermission(access) != PackageManager.PERMISSION_GRANTED) {
                return reject(CodexIssue.BIND_PERMISSION_DENIED)
            }
            val selfCheck = component("RuntimeCheckActivity")
            snapshot = snapshot.copy(supportsSelfCheck = info.activities.orEmpty().any {
                it.name == selfCheck.className && it.enabled && it.exported && it.permission == access
            })
            val service = component("CodexRuntimeService")
            val entry = info.services.orEmpty().singleOrNull { it.name == service.className }
                ?: return reject(CodexIssue.SERVICE_NOT_FOUND)
            if (!entry.enabled || pm.getComponentEnabledSetting(service) in setOf(
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
                )) return reject(CodexIssue.SERVICE_DISABLED)
            if (!entry.exported || entry.permission != access) return reject(CodexIssue.SERVICE_CONFIGURATION_INVALID)
            return snapshot.copy(diagnosticCode = "INSTALLED_SIGNATURE_VERIFIED")
        } catch (_: PackageManager.NameNotFoundException) {
            return reject(CodexIssue.COMPANION_PACKAGE_NOT_FOUND)
        } catch (_: RuntimeException) {
            return reject(CodexIssue.PACKAGE_QUERY_FAILED)
        }
    }

    fun openSelfCheck(): Boolean {
        if (!inspectInstalledStatic().supportsSelfCheck) return false
        val intent = Intent().setComponent(component("RuntimeCheckActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(intent)
            true
        } catch (_: RuntimeException) {
            false
        }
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
        if (staticProbe.state != RuntimeInstallState.VERIFYING) {
            return Result.failure(ProbeFailure(CodexIssue.parse(staticProbe.diagnosticCode)))
        }
        val targetPkg = staticProbe.packageName
        val intent = Intent(AgentRuntimeContractVersion.CODEX_RUNTIME_SERVICE_ACTION)
            .setComponent(component("CodexRuntimeService"))
        val boundDeferred = CompletableDeferred<IAgentRuntime>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val iface = IAgentRuntime.Stub.asInterface(service)
                if (iface != null) {
                    boundDeferred.complete(iface)
                } else {
                    boundDeferred.completeExceptionally(ProbeFailure(CodexIssue.NULL_RUNTIME_BINDER))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                boundDeferred.completeExceptionally(ProbeFailure(CodexIssue.RUNTIME_DISCONNECTED))
                onDisconnected()
            }

            override fun onNullBinding(name: ComponentName?) {
                boundDeferred.completeExceptionally(ProbeFailure(CodexIssue.NULL_RUNTIME_BINDER))
            }

            override fun onBindingDied(name: ComponentName?) {
                boundDeferred.completeExceptionally(ProbeFailure(CodexIssue.RUNTIME_DISCONNECTED))
                onDisconnected()
            }
        }

        val accepted = try {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            android.util.Log.w("CodexRuntime", "BIND_REJECTED")
            return Result.failure(ProbeFailure(CodexIssue.BIND_REJECTED))
        } catch (_: RuntimeException) {
            return Result.failure(ProbeFailure(CodexIssue.BIND_SERVICE_FAILED))
        }
        onBound(connection)
        if (!accepted) return Result.failure(ProbeFailure(CodexIssue.BIND_SERVICE_FAILED))
        val binder = try {
            withTimeoutOrNull(timeoutMillis) { boundDeferred.await() }
                ?: return Result.failure(ProbeFailure(CodexIssue.BIND_TIMEOUT))
        } catch (error: ProbeFailure) {
            return Result.failure(error)
        }

        // A synchronous Binder call is not cancelled by coroutine timeouts. Keep exactly one
        // worker, one bounded handoff, and never publish a late reply into the next probe.
        val response = CompletableDeferred<RuntimeHello>()
        try {
            helloExecutor.execute {
                if (!response.isActive) return@execute
                try {
                    response.complete(binder.hello(ClientHello(
                        clientPackage = appContext.packageName,
                        clientVersion = clientVersion,
                        requestNonce = UUID.randomUUID().toString(),
                    )))
                } catch (_: SecurityException) {
                    android.util.Log.w("CodexRuntime", "HELLO_REJECTED")
                    response.completeExceptionally(ProbeFailure(CodexIssue.HELLO_REJECTED))
                } catch (_: android.os.DeadObjectException) {
                    response.completeExceptionally(ProbeFailure(CodexIssue.RUNTIME_DISCONNECTED))
                } catch (_: Exception) {
                    response.completeExceptionally(ProbeFailure(CodexIssue.HELLO_FAILED))
                }
            }
        } catch (_: RejectedExecutionException) {
            return Result.failure(ProbeFailure(CodexIssue.HELLO_BUSY))
        }
        val hello = try {
            withTimeoutOrNull(timeoutMillis) { response.await() }
                ?: return Result.failure(ProbeFailure(CodexIssue.HELLO_TIMEOUT))
        } catch (error: ProbeFailure) {
            return Result.failure(error)
        } finally {
            response.cancel()
        }
        handshakeIssue(hello)?.let { return Result.failure(ProbeFailure(it)) }

        val handle = BoundRuntimeHandle(
            packageName = targetPkg,
            hello = hello,
            binder = binder,
            serviceConnection = connection,
        )
        return Result.success(handle)
    }

    suspend fun probeLive(timeoutMillis: Long = 20_000L): CompanionRuntimeProbeResult {
        val snapshot = withContext(Dispatchers.IO) { inspectInstalledStatic() }
        if (snapshot.state != RuntimeInstallState.VERIFYING) return snapshot
        val bound = bindAndHello(timeoutMillis).getOrElse { failure ->
            val issue = (failure as? ProbeFailure)?.issue ?: CodexIssue.PROBE_FAILED
            return snapshot.copy(state = failedProbe(issue), diagnosticCode = issue.name)
        }
        try {
            val hello = bound.hello
            val ready = hello.binaryReady && hello.statusCode == "READY"
            val code = if (ready) "READY" else CodexIssue.binaryFailure(hello.statusCode)
            return snapshot.copy(
                state = if (ready) RuntimeInstallState.READY else failedProbe(CodexIssue.parse(code)),
                cliVersion = hello.cliVersion,
                protocolDigest = hello.protocolSchemaDigest,
                hostEpoch = hello.hostEpoch,
                supportedCapabilities = hello.supportedCapabilities,
                diagnosticCode = code,
            )
        } finally {
            release(bound)
        }
    }

    fun release(handle: BoundRuntimeHandle) {
        runCatching { appContext.unbindService(handle.serviceConnection) }
    }

    private companion object {
        val helloExecutor = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(1))
            .apply { allowCoreThreadTimeOut(true) }
    }
}
