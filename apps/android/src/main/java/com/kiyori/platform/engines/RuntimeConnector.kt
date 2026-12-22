package com.kiyori.platform.engines

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.ClientHello
import com.kiyori.engine.ipc.CodexIssue
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.engine.ipc.RuntimeOpenSpec
import com.kiyori.engine.ipc.explanation
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** UI surfaces share the same stage, localized remediation and sanitized code. */
data class RuntimeDiagnostic(val stage: Int, val explanation: Int, val code: String)

enum class BindFailureDetail {
    NONE,
    RETURNED_FALSE,
    SECURITY_REJECTED,
    RUNTIME_EXCEPTION,
}

enum class StoppedFlagState {
    UNKNOWN,
    STOPPED,
    STARTED,
}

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
    val bindFailureDetail: BindFailureDetail = BindFailureDetail.NONE,
    val stoppedFlag: StoppedFlagState = StoppedFlagState.UNKNOWN,
    val bindElapsedMs: Long? = null,
    val helloElapsedMs: Long? = null,
) {
    val installationKey: String
        get() = "$packageName:${installedAt ?: -1L}"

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
        val lines = mutableListOf(
            "Kiyori · Codex",
            "Android API $sdk · $abi",
            "IPC ${AgentRuntimeContractVersion.MAJOR}.${AgentRuntimeContractVersion.MINOR}",
            "Companion ${companionVersion?.takeIf { it.matches(Regex("[0-9.]{1,32}")) } ?: "-"}",
            "CLI ${cliVersion?.takeIf { it.matches(Regex("[0-9.]{1,32}")) } ?: "-"}",
            reason,
        )
        if (bindFailureDetail != BindFailureDetail.NONE) {
            lines += "BindDetail ${bindFailureDetail.name}"
        }
        if (stoppedFlag != StoppedFlagState.UNKNOWN) {
            lines += "StoppedFlag ${stoppedFlag.name}"
        }
        bindElapsedMs?.let { lines += "BindMs $it" }
        helloElapsedMs?.let { lines += "HelloMs $it" }
        return lines.joinToString("\n")
    }
}

private class ProbeFailure(
    val issue: CodexIssue,
    val bindDetail: BindFailureDetail = BindFailureDetail.NONE,
    val stoppedFlag: StoppedFlagState = StoppedFlagState.UNKNOWN,
    val bindElapsedMs: Long? = null,
    val helloElapsedMs: Long? = null,
) : IllegalStateException(issue.name)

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
 *
 * B3 guarantees:
 * - Registers `ServiceConnection` BEFORE calling `bindService`, with one-shot unbind ownership so
 *   cancellation, timeout, `onNullBinding`, `onBindingDied`, or release never leak or double-unbind.
 * - Separates `RETURNED_FALSE`, `SECURITY_REJECTED`, and `RUNTIME_EXCEPTION` and re-verifies static
 *   service state + `FLAG_STOPPED` when `bindService` returns false.
 * - Reports auth-pipe write errors as sanitized `AUTH_PIPE_WRITE_FAILED` instead of swallowing them.
 * - Feeds every real `bindAndHello` outcome into the shared diagnostics observer so live handshakes
 *   keep directory and settings state consistent.
 */
class RuntimeConnector(
    private val context: Context,
    private val clientVersion: String = "0.1.0",
) {
    private val appContext = context.applicationContext
    @Volatile
    private var liveHandshakeObserver: ((CompanionRuntimeProbeResult) -> Unit)? = null

    fun setLiveHandshakeObserver(observer: ((CompanionRuntimeProbeResult) -> Unit)?) {
        liveHandshakeObserver = observer
    }

    data class BoundRuntimeHandle(
        val packageName: String,
        val hello: RuntimeHello,
        val binder: IAgentRuntime,
        val serviceConnection: ServiceConnection,
        internal val unbindOnce: () -> Unit = {},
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
            val pipeWriteFailed = AtomicBoolean(false)
            val writer = Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                        out.write(payloadBytes)
                        out.flush()
                    }
                } catch (_: Throwable) {
                    pipeWriteFailed.set(true)
                    RuntimeChannel.closeQuietly(writeEnd)
                }
            }.apply {
                isDaemon = true
                start()
            }
            var opened: RuntimeChannel? = null
            try {
                opened = binder.open(spec, readEnd)
                writer.join(1500L)
                if (pipeWriteFailed.get()) {
                    runCatching { opened.close() }
                    throw IllegalStateException("AUTH_PIPE_WRITE_FAILED")
                }
                return opened
            } catch (error: Throwable) {
                runCatching { opened?.close() }
                if (pipeWriteFailed.get() && error !is IllegalStateException) {
                    throw IllegalStateException("AUTH_PIPE_WRITE_FAILED")
                }
                throw error
            } finally {
                RuntimeChannel.closeQuietly(readEnd)
                if (writer.isAlive) {
                    RuntimeChannel.closeQuietly(writeEnd)
                    writer.join(500L)
                }
            }
        }
    }

    fun companionPackageName(): String =
        if (appContext.packageName.endsWith(".clone")) {
            "com.kiyori.codexruntime.clone"
        } else {
            "com.kiyori.codexruntime"
        }

    private fun component(name: String) = ComponentName(companionPackageName(), "com.kiyori.codexruntime.$name")

    /**
     * Local non-network installation & signature check (safe to run without launching the companion).
     */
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
            val info = pm.getPackageInfo(
                target,
                flags or PackageManager.GET_ACTIVITIES or
                    PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS,
            )
            val appInfo = info.applicationInfo
            val stopped = when {
                appInfo == null -> StoppedFlagState.UNKNOWN
                (appInfo.flags and ApplicationInfo.FLAG_STOPPED) != 0 -> StoppedFlagState.STOPPED
                else -> StoppedFlagState.STARTED
            }
            snapshot = snapshot.copy(
                companionVersion = info.versionName,
                installedAt = info.lastUpdateTime,
                stoppedFlag = stopped,
            )
            if (appInfo?.enabled != true) return reject(CodexIssue.PACKAGE_DISABLED)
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
            snapshot = snapshot.copy(
                supportsSelfCheck = info.activities.orEmpty().any {
                    it.name == selfCheck.className && it.enabled && it.exported && it.permission == access
                },
            )
            val service = component("CodexRuntimeService")
            val entry = info.services.orEmpty().singleOrNull { it.name == service.className }
                ?: return reject(CodexIssue.SERVICE_NOT_FOUND)
            if (!entry.enabled || pm.getComponentEnabledSetting(service) in setOf(
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
                )
            ) return reject(CodexIssue.SERVICE_DISABLED)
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
     * Binds the verified companion service and performs `IAgentRuntime.hello`.
     * Invoked on explicit diagnostic tap, foreground Codex detail check when stale,
     * self-check return, or admitted Codex turn execution.
     */
    suspend fun bindAndHello(
        timeoutMillis: Long = DEFAULT_BIND_TIMEOUT_MS,
        onDisconnected: () -> Unit = {},
    ): Result<BoundRuntimeHandle> {
        val cleanupRef = AtomicReference<(() -> Unit)?>(null)
        try {
            val result = withContext(Dispatchers.IO) {
                connect(timeoutMillis, onDisconnected) { unbind -> cleanupRef.set(unbind) }
            }
            if (result.isSuccess) {
                // Ownership of the one-shot unbind callback transfers to BoundRuntimeHandle.
                cleanupRef.set(null)
            }
            return result
        } finally {
            cleanupRef.getAndSet(null)?.invoke()
        }
    }

    private suspend fun connect(
        timeoutMillis: Long,
        onDisconnected: () -> Unit,
        registerCleanup: (() -> Unit) -> Unit,
    ): Result<BoundRuntimeHandle> {
        val staticProbe = inspectInstalledStatic()
        if (staticProbe.state != RuntimeInstallState.VERIFYING) {
            val issue = CodexIssue.parse(staticProbe.diagnosticCode)
            liveHandshakeObserver?.invoke(staticProbe)
            return Result.failure(ProbeFailure(issue, stoppedFlag = staticProbe.stoppedFlag))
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

        // Register one-shot unbind BEFORE calling bindService per Android Context.bindService contract.
        val unbound = AtomicBoolean(false)
        val unbindOnce: () -> Unit = {
            if (unbound.compareAndSet(false, true)) {
                runCatching { appContext.unbindService(connection) }
            }
        }
        registerCleanup(unbindOnce)

        val bindStart = elapsedNow()
        val accepted = try {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            unbound.set(true)
            val failure = ProbeFailure(
                issue = CodexIssue.BIND_REJECTED,
                bindDetail = BindFailureDetail.SECURITY_REJECTED,
                stoppedFlag = staticProbe.stoppedFlag,
                bindElapsedMs = elapsedNow() - bindStart,
            )
            notifyLiveFailure(staticProbe, failure)
            return Result.failure(failure)
        } catch (_: RuntimeException) {
            unbound.set(true)
            val failure = ProbeFailure(
                issue = CodexIssue.BIND_SERVICE_FAILED,
                bindDetail = BindFailureDetail.RUNTIME_EXCEPTION,
                stoppedFlag = staticProbe.stoppedFlag,
                bindElapsedMs = elapsedNow() - bindStart,
            )
            notifyLiveFailure(staticProbe, failure)
            return Result.failure(failure)
        }
        if (!accepted) {
            // Re-verify static conditions immediately to detect disabled/replaced service vs RETURNED_FALSE.
            val recheck = inspectInstalledStatic()
            val bindMs = elapsedNow() - bindStart
            val failure = if (recheck.state != RuntimeInstallState.VERIFYING) {
                ProbeFailure(
                    issue = CodexIssue.parse(recheck.diagnosticCode),
                    bindDetail = BindFailureDetail.RETURNED_FALSE,
                    stoppedFlag = recheck.stoppedFlag,
                    bindElapsedMs = bindMs,
                )
            } else {
                ProbeFailure(
                    issue = CodexIssue.BIND_SERVICE_FAILED,
                    bindDetail = BindFailureDetail.RETURNED_FALSE,
                    stoppedFlag = recheck.stoppedFlag,
                    bindElapsedMs = bindMs,
                )
            }
            notifyLiveFailure(recheck, failure)
            return Result.failure(failure)
        }
        val binder = try {
            withTimeoutOrNull(timeoutMillis) { boundDeferred.await() }
                ?: run {
                    val failure = ProbeFailure(
                        issue = CodexIssue.BIND_TIMEOUT,
                        stoppedFlag = staticProbe.stoppedFlag,
                        bindElapsedMs = elapsedNow() - bindStart,
                    )
                    notifyLiveFailure(staticProbe, failure)
                    return Result.failure(failure)
                }
        } catch (error: ProbeFailure) {
            notifyLiveFailure(staticProbe, error)
            return Result.failure(error)
        }
        val bindElapsed = elapsedNow() - bindStart

        val helloStart = elapsedNow()
        val response = CompletableDeferred<RuntimeHello>()
        try {
            helloExecutor.execute {
                if (!response.isActive) return@execute
                try {
                    response.complete(
                        binder.hello(
                            ClientHello(
                                clientPackage = appContext.packageName,
                                clientVersion = clientVersion,
                                requestNonce = UUID.randomUUID().toString(),
                            ),
                        ),
                    )
                } catch (_: SecurityException) {
                    response.completeExceptionally(ProbeFailure(CodexIssue.HELLO_REJECTED))
                } catch (_: android.os.DeadObjectException) {
                    response.completeExceptionally(ProbeFailure(CodexIssue.RUNTIME_DISCONNECTED))
                } catch (_: Exception) {
                    response.completeExceptionally(ProbeFailure(CodexIssue.HELLO_FAILED))
                }
            }
        } catch (_: RejectedExecutionException) {
            val failure = ProbeFailure(CodexIssue.HELLO_BUSY, bindElapsedMs = bindElapsed)
            notifyLiveFailure(staticProbe, failure)
            return Result.failure(failure)
        }
        val hello = try {
            withTimeoutOrNull(timeoutMillis) { response.await() }
                ?: run {
                    val failure = ProbeFailure(
                        CodexIssue.HELLO_TIMEOUT,
                        bindElapsedMs = bindElapsed,
                        helloElapsedMs = elapsedNow() - helloStart,
                    )
                    notifyLiveFailure(staticProbe, failure)
                    return Result.failure(failure)
                }
        } catch (error: ProbeFailure) {
            notifyLiveFailure(staticProbe, error)
            return Result.failure(error)
        } finally {
            response.cancel()
        }
        val helloElapsed = elapsedNow() - helloStart
        handshakeIssue(hello)?.let { issue ->
            val failure = ProbeFailure(issue, bindElapsedMs = bindElapsed, helloElapsedMs = helloElapsed)
            notifyLiveFailure(staticProbe, failure)
            return Result.failure(failure)
        }

        val ready = hello.binaryReady && hello.statusCode == "READY"
        val code = if (ready) "READY" else CodexIssue.binaryFailure(hello.statusCode)
        val liveProbe = staticProbe.copy(
            state = if (ready) RuntimeInstallState.READY else failedProbe(CodexIssue.parse(code)),
            cliVersion = hello.cliVersion,
            protocolDigest = hello.protocolSchemaDigest,
            hostEpoch = hello.hostEpoch,
            supportedCapabilities = hello.supportedCapabilities,
            diagnosticCode = code,
            bindElapsedMs = bindElapsed,
            helloElapsedMs = helloElapsed,
        )
        liveHandshakeObserver?.invoke(liveProbe)

        val handle = BoundRuntimeHandle(
            packageName = targetPkg,
            hello = hello,
            binder = binder,
            serviceConnection = connection,
            unbindOnce = unbindOnce,
        )
        return Result.success(handle)
    }

    private fun notifyLiveFailure(base: CompanionRuntimeProbeResult, failure: ProbeFailure) {
        liveHandshakeObserver?.invoke(
            base.copy(
                state = failedProbe(failure.issue),
                diagnosticCode = failure.issue.name,
                bindFailureDetail = failure.bindDetail,
                stoppedFlag = failure.stoppedFlag,
                bindElapsedMs = failure.bindElapsedMs,
                helloElapsedMs = failure.helloElapsedMs,
            ),
        )
    }

    suspend fun probeLive(timeoutMillis: Long = DEFAULT_BIND_TIMEOUT_MS): CompanionRuntimeProbeResult {
        val snapshot = withContext(Dispatchers.IO) { inspectInstalledStatic() }
        if (snapshot.state != RuntimeInstallState.VERIFYING) return snapshot
        val bound = bindAndHello(timeoutMillis).getOrElse { failure ->
            val pf = failure as? ProbeFailure
            val issue = pf?.issue ?: CodexIssue.PROBE_FAILED
            return snapshot.copy(
                state = failedProbe(issue),
                diagnosticCode = issue.name,
                bindFailureDetail = pf?.bindDetail ?: BindFailureDetail.NONE,
                stoppedFlag = pf?.stoppedFlag ?: snapshot.stoppedFlag,
                bindElapsedMs = pf?.bindElapsedMs,
                helloElapsedMs = pf?.helloElapsedMs,
            )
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
        handle.unbindOnce()
    }

    private fun elapsedNow(): Long =
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }

    companion object {
        const val DEFAULT_BIND_TIMEOUT_MS = 20_000L
        private val helloExecutor = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(1))
            .apply { allowCoreThreadTimeOut(true) }
    }
}
