package com.kiyori.platform.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.kiyori.platform.android.ApplicationContextAccess
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal enum class KiyoriNetworkProxyReadiness {
    NOT_STARTED,
    RECONCILING,
    READY,
    FAILED,
}

internal fun isConfiguredSystemHttpProxy(
    proxyHost: String?,
    proxyPort: Int,
    pacFileUrl: String?,
): Boolean =
    !pacFileUrl.isNullOrBlank() ||
        (!proxyHost.isNullOrBlank() && proxyPort in 1..65535)

internal fun isSelectedProxyCandidate(
    candidates: List<Proxy>,
    socketAddress: SocketAddress?,
): Boolean =
    socketAddress != null &&
        candidates.any { candidate ->
            candidate.type() != Proxy.Type.DIRECT && candidate.address() == socketAddress
        }

internal fun shouldStartStartupProxyReconciliation(
    startupScheduled: Boolean,
    browserWebViewRuntimeReady: Boolean,
    startupAlreadyLaunched: Boolean,
): Boolean =
    startupScheduled && browserWebViewRuntimeReady && !startupAlreadyLaunched

internal fun shouldAutoRecoverMihomoFailure(
    state: KiyoriMihomoRuntimeState,
    handledGeneration: Long?,
): Boolean {
    val generation = state.runtimeGeneration ?: return false
    return state.phase == KiyoriMihomoRuntimePhase.ERROR &&
        state.failureKind in
            setOf(
                KiyoriMihomoRuntimeFailureKind.UNEXPECTED_PROCESS_EXIT,
                KiyoriMihomoRuntimeFailureKind.HEALTH_CHECK_FAILED,
            ) &&
        generation > 0L &&
        generation != handledGeneration
}

internal fun shouldFailReadinessAfterMihomoRecoveryLimit(
    requiresEmbeddedProxy: Boolean,
    attemptsInWindow: Int,
    recoveryLimit: Int,
): Boolean =
    requiresEmbeddedProxy && attemptsInWindow >= recoveryLimit

internal fun shouldApplyReadinessCompletion(
    completionGeneration: Long,
    currentGeneration: Long,
    currentState: KiyoriNetworkProxyReadiness,
): Boolean =
    completionGeneration == currentGeneration &&
        currentState == KiyoriNetworkProxyReadiness.RECONCILING

class KiyoriNetworkProxyManager private constructor(context: Context) {
    companion object {
        private const val AUTOMATIC_RECOVERY_WINDOW_MILLIS = 5 * 60 * 1000L
        private const val MAX_AUTOMATIC_RECOVERY_ATTEMPTS_PER_WINDOW = 2
        private const val WEBVIEW_PROXY_OPERATION_TIMEOUT_MILLIS = 5_000L

        @Volatile
        private var instance: KiyoriNetworkProxyManager? = null

        fun getInstance(context: Context): KiyoriNetworkProxyManager =
            instance
                ?: synchronized(this) {
                    instance
                        ?: KiyoriNetworkProxyManager(context.applicationContext).also {
                            instance = it
                        }
                }
    }

    private val appContext = context.applicationContext
    private val configStore = KiyoriNetworkProxyConfigStore.getInstance(appContext)
    private val runtime = KiyoriMihomoRuntime.getInstance(appContext)
    private val proxyLog = KiyoriNetworkProxyLogStore
    private val systemProxySelector = KiyoriSystemProxySelector()
    private val subscriptionClient = MihomoSubscriptionClient()
    private val mutationMutex = Mutex()
    private val nodeTestMutex = Mutex()
    private val runtimeRecoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val readinessLock = Any()
    @Volatile private var readinessState = KiyoriNetworkProxyReadiness.NOT_STARTED
    @Volatile private var readinessGeneration = 0L
    @Volatile private var readinessFailure: Throwable? = null
    @Volatile private var readinessAttempt: CompletableDeferred<Result<Unit>>? = null
    @Volatile private var appliedWebViewProxyFingerprint: String? = null
    private val startupReconciliationScheduled = AtomicBoolean(false)
    private val startupReconciliationLaunched = AtomicBoolean(false)
    @Volatile private var browserWebViewRuntimeReady = false
    private val mutableExternalNetworkRouteState = MutableStateFlow(KiyoriExternalNetworkRouteState())
    @Volatile private var externalNetworkRouteRevision = 0L
    val externalNetworkRouteState: StateFlow<KiyoriExternalNetworkRouteState> = mutableExternalNetworkRouteState
    @Volatile private var browserSiteProxyDisabledProvider: ((String) -> Boolean)? = null
    @Volatile private var browserSiteProxyDisabledDomainsProvider: (() -> Set<String>)? = null
    private var lastHandledUnexpectedRuntimeGeneration: Long? = null
    private var automaticRecoveryWindowStartedAtEpochMillis = 0L
    private var automaticRecoveryAttemptsInWindow = 0

    val configState: StateFlow<KiyoriNetworkProxyStoreState> = configStore.state
    val runtimeState: StateFlow<KiyoriMihomoRuntimeState> = runtime.state
    private val mutableSystemVpnPhase = MutableStateFlow(KiyoriSystemVpnPhase.IDLE)
    val systemVpnPhase: StateFlow<KiyoriSystemVpnPhase> = mutableSystemVpnPhase
    @Volatile private var systemVpnSession: MihomoTunSession? = null
    val probeState: StateFlow<KiyoriMihomoProbeState> = runtime.probeState
    val logEntries: StateFlow<List<KiyoriNetworkProxyLogEntry>> = proxyLog.entries
    val droppedEntryCount: StateFlow<Long> = proxyLog.droppedEntryCount

    init {
        refreshExternalNetworkRouteState()
        observeUnexpectedRuntimeExit()
        observeSystemNetworks()
    }

    private fun observeSystemNetworks() {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        val changes = Channel<Unit>(Channel.CONFLATED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { changes.trySend(Unit) }
            override fun onLost(network: Network) { changes.trySend(Unit) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { changes.trySend(Unit) }
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) { changes.trySend(Unit) }
        }
        val initialRevision = externalNetworkRouteRevision
        runtimeRecoveryScope.launch {
            var previousRevision = initialRevision
            for (ignored in changes) {
                try {
                    // 网络事件不取消正在保存的事务；只合并待处理通知，在现有锁中重读最新配置。
                    mutationMutex.withLock {
                        refreshExternalNetworkRouteState()
                        val revision = externalNetworkRouteRevision
                        if (revision == previousRevision) return@withLock
                        val config = currentConfig()
                        if (config.enabled) reconcileEnabledStateLocked(config)
                        // 失败不消费状态变化；后续同状态通知仍可再次协调。
                        previousRevision = revision
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    proxyLog.error("网络变化", "重新协调失败 type=${error::class.java.simpleName}")
                }
            }
        }
        // This callback follows the default network for Kiyori's UID. A device-wide VPN
        // inventory would incorrectly suspend Mihomo when the VPN excludes this application.
        connectivity.registerDefaultNetworkCallback(callback)

        val proxyChangeReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == android.net.Proxy.PROXY_CHANGE_ACTION) changes.trySend(Unit)
                }
            }
        try {
            val filter = IntentFilter(android.net.Proxy.PROXY_CHANGE_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(proxyChangeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(proxyChangeReceiver, filter)
            }
        } catch (error: Exception) {
            proxyLog.error("系统代理", "代理变化监听注册失败 type=${error::class.java.simpleName}")
        }
    }

    fun exportLogText(): String = proxyLog.exportText()

    fun clearLog() = proxyLog.clear()

    fun scheduleStartupReconciliation() {
        if (!startupReconciliationScheduled.compareAndSet(false, true)) return
        runtime.scheduleStaleRuntimeCleanup()
        beginReadinessAttempt()
        startStartupReconciliationIfReady()
    }

    /**
     * ProxyController is process-wide but its provider is initialized by the first real WebView.
     * The Application cannot install an override before that point: Mihomo may be healthy while
     * the provider still rejects the override call. Browser creation is the single readiness
     * signal, so startup reconciliation begins only after that WebView exists.
     */
    internal fun notifyBrowserWebViewRuntimeReady() {
        if (browserWebViewRuntimeReady) return
        browserWebViewRuntimeReady = true
        beginReadinessAttempt()
        startStartupReconciliationIfReady()
    }

    /**
     * 非浏览器页（GitHub 登录、服务商页面、帮助页、AI visit_web、ToolPkg DSL WebView 等）
     * 可能在用户打开主浏览器标签前就先实例化了 WebView；触发一次幂等的 WebView 代理协调，
     * 确保进程级 ProxyController 覆盖在远端导航前生效。
     */
    fun ensureNonBrowserWebViewProxyReady() {
        scheduleStartupReconciliation()
        notifyBrowserWebViewRuntimeReady()
    }

    internal data class BridgeProxyResolution(
        val proxyType: String,
        val host: String,
        val port: Int,
        val routeMode: String,
        val proxyPrivateNetworks: Boolean,
        val runtimeGeneration: Long?,
        val statusSummary: String,
    )

    internal data class BridgeWebViewConfig(
        val enabled: Boolean,
        val host: String,
        val port: Int,
        val proxyPrivateNetworks: Boolean,
        val bypassRules: List<String>,
    )

    internal data class BridgeStatusSummary(
        val enabled: Boolean,
        val active: Boolean,
        val routeMode: String,
        val host: String,
        val port: Int,
        val summary: String,
    )

    @Volatile
    private var lastBridgeLogSignature: String? = null

    internal fun resolveBridgeProxyBlocking(
        module: KiyoriNetworkModule,
        uri: URI?,
        caller: String,
    ): BridgeProxyResolution = runBlocking(Dispatchers.IO) {
        val host = uri?.host?.trim()?.lowercase().orEmpty()
        val snapshot = resolveRouteSnapshot(module = module, recordLog = false)
        val siteDirect = host.isNotEmpty() && !snapshot.usesSystemProxy &&
            sharesBrowserSiteProxyRules(module) && isBrowserSiteProxyDisabled(host)
        val bypass = host.isNotEmpty() && shouldBypassKiyoriProxy(host, snapshot.config.proxyPrivateNetworks)
        val resolution =
            when {
                bypass || siteDirect ->
                    BridgeProxyResolution(
                        proxyType = "DIRECT",
                        host = "",
                        port = 0,
                        routeMode = "DIRECT",
                        proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                        runtimeGeneration = snapshot.runtimeGeneration,
                        statusSummary = if (siteDirect) "浏览器站点规则直连" else "本机/局域网地址直连",
                    )
                snapshot.usesSystemProxy ->
                    BridgeProxyResolution(
                        proxyType = "DIRECT",
                        host = "",
                        port = 0,
                        routeMode = "SYSTEM",
                        proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                        runtimeGeneration = snapshot.runtimeGeneration,
                        statusSummary = "由 Android 系统代理接管",
                    )
                snapshot.endpoint != null ->
                    BridgeProxyResolution(
                        proxyType = "HTTP",
                        host = snapshot.endpoint.host,
                        port = snapshot.endpoint.port,
                        routeMode = "EMBEDDED",
                        proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                        runtimeGeneration = snapshot.runtimeGeneration,
                        statusSummary = "已走 Kiyori 内置代理 (${snapshot.endpoint.host}:${snapshot.endpoint.port})",
                    )
                else ->
                    BridgeProxyResolution(
                        proxyType = "DIRECT",
                        host = "",
                        port = 0,
                        routeMode = "DIRECT",
                        proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                        runtimeGeneration = snapshot.runtimeGeneration,
                        statusSummary = if (snapshot.config.enabled) "当前模式为直连或外部系统 VPN 接管" else "Kiyori 内置代理未开启",
                    )
            }
        val signature = "$caller|${module.name}|${resolution.routeMode}|${resolution.port}|${resolution.runtimeGeneration}"
        if (lastBridgeLogSignature != signature) {
            lastBridgeLogSignature = signature
            proxyLog.info(
                "跨进程代理",
                "caller=$caller module=${module.name} route=${resolution.routeMode} " +
                    "endpointPort=${resolution.port.takeIf { it > 0 } ?: "none"} " +
                    "runtimeGeneration=${resolution.runtimeGeneration ?: "none"}",
            )
        }
        resolution
    }

    internal fun resolveBridgeWebViewConfigBlocking(): BridgeWebViewConfig = runBlocking(Dispatchers.IO) {
        val snapshot = resolveRouteSnapshot(module = KiyoriNetworkModule.BROWSER, recordLog = false)
        val endpoint = snapshot.endpoint
        if (endpoint == null || snapshot.usesSystemProxy) {
            BridgeWebViewConfig(
                enabled = false,
                host = "",
                port = 0,
                proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                bypassRules = emptyList(),
            )
        } else {
            val bypassRules = buildList {
                addAll(kiyoriWebViewProxyBypassRules(snapshot.config.proxyPrivateNetworks))
                browserSiteProxyDisabledDomainsProvider
                    ?.invoke()
                    .orEmpty()
                    .map { it.trim().lowercase() }
                    .filter(String::isNotBlank)
                    .distinct()
                    .sorted()
                    .forEach { domain ->
                        add(domain)
                        add("*.$domain")
                    }
            }
            BridgeWebViewConfig(
                enabled = true,
                host = endpoint.host,
                port = endpoint.port,
                proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
                bypassRules = bypassRules,
            )
        }
    }

    internal fun currentBridgeStatusSummary(): BridgeStatusSummary {
        val config = runCatching { currentConfig() }.getOrNull()
        val externalRoute = refreshExternalNetworkRouteState()
        val state = runtimeState.value
        val activeSubscription = config?.let(KiyoriNetworkProxyPolicy::activeSubscription)
        if (config == null || !config.enabled || activeSubscription == null) {
            return BridgeStatusSummary(
                enabled = false,
                active = false,
                routeMode = "DIRECT",
                host = "",
                port = 0,
                summary = "Kiyori 内置代理未开启（使用系统网络）",
            )
        }
        if (externalRoute.isActiveForApp) {
            val label =
                when {
                    externalRoute.appDefaultNetworkUsesVpn && externalRoute.systemHttpProxyConfigured -> "系统 VPN 与 HTTP/PAC 代理"
                    externalRoute.appDefaultNetworkUsesVpn -> "系统 VPN"
                    else -> "Android HTTP/PAC 代理"
                }
            return BridgeStatusSummary(
                enabled = true,
                active = false,
                routeMode = "SYSTEM",
                host = "",
                port = 0,
                summary = "已暂停内嵌代理，由${label}接管",
            )
        }
        if (config.defaultMode == KiyoriNetworkConnectionMode.DIRECT) {
            return BridgeStatusSummary(
                enabled = true,
                active = false,
                routeMode = "DIRECT",
                host = "",
                port = 0,
                summary = "Kiyori 代理处于直连模式",
            )
        }
        val modeLabel = if (config.defaultMode == KiyoriNetworkConnectionMode.RULE) "规则" else "全局"
        val port = state.mixedPort ?: 0
        return BridgeStatusSummary(
            enabled = true,
            active = true,
            routeMode = "EMBEDDED",
            host = if (port > 0) "127.0.0.1" else "",
            port = port,
            summary = if (port > 0) {
                "跟随 Kiyori 内置代理 · $modeLabel · ${activeSubscription.displayName} (127.0.0.1:$port)"
            } else {
                "跟随 Kiyori 内置代理 · $modeLabel · ${activeSubscription.displayName}（请求时自动拉起）"
            },
        )
    }

    private fun startStartupReconciliationIfReady() {
        if (
            !shouldStartStartupProxyReconciliation(
                startupScheduled = startupReconciliationScheduled.get(),
                browserWebViewRuntimeReady = browserWebViewRuntimeReady,
                startupAlreadyLaunched = startupReconciliationLaunched.get(),
            )
        ) {
            return
        }
        if (!startupReconciliationLaunched.compareAndSet(false, true)) return
        runtimeRecoveryScope.launch {
            try {
                reconcileEnabledState()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                proxyLog.error(
                    "运行协调",
                    "应用启动代理协调失败 type=${error::class.java.simpleName} " +
                        "message=${error.message?.take(240) ?: "none"}",
                )
            }
        }
    }

    internal fun startupProxyReadiness(): KiyoriNetworkProxyReadiness = readinessState

    internal fun startupProxyReadinessGeneration(): Long = readinessGeneration

    internal fun setBrowserSiteProxyPolicy(
        disabledHostProvider: (String) -> Boolean,
        disabledDomainsProvider: () -> Set<String>,
    ) {
        browserSiteProxyDisabledProvider = disabledHostProvider
        browserSiteProxyDisabledDomainsProvider = disabledDomainsProvider
    }

    internal fun isBrowserSiteProxyDisabled(host: String): Boolean =
        browserSiteProxyDisabledProvider?.invoke(host.trim().lowercase()) == true

    internal suspend fun awaitStartupReconciliation() {
        scheduleStartupReconciliation()
        requireNotNull(readinessAttempt).await().getOrThrow()
    }

    private fun beginReadinessAttempt(): Long = synchronized(readinessLock) {
        if (readinessState == KiyoriNetworkProxyReadiness.RECONCILING) {
            return@synchronized readinessGeneration
        }
        readinessGeneration += 1L
        readinessState = KiyoriNetworkProxyReadiness.RECONCILING
        readinessFailure = null
        CompletableDeferred<Result<Unit>>().also { readinessAttempt = it }
        readinessGeneration
    }

    private fun invalidateReadinessForRuntimeFailure(): Long = synchronized(readinessLock) {
        readinessAttempt?.complete(
            Result.failure(
                KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CORE_START_FAILED,
                    "The embedded Mihomo runtime became unavailable while proxy readiness was being reconciled.",
                ),
            ),
        )
        readinessGeneration += 1L
        readinessState = KiyoriNetworkProxyReadiness.RECONCILING
        readinessFailure = null
        readinessAttempt = CompletableDeferred()
        readinessGeneration
    }

    private fun completeReadinessSuccess(completionGeneration: Long) {
        synchronized(readinessLock) {
            if (
                !shouldApplyReadinessCompletion(
                    completionGeneration = completionGeneration,
                    currentGeneration = readinessGeneration,
                    currentState = readinessState,
                )
            ) {
                return
            }
            readinessState = KiyoriNetworkProxyReadiness.READY
            readinessFailure = null
            readinessAttempt?.complete(Result.success(Unit))
        }
    }

    private fun completeReadinessFailure(completionGeneration: Long, error: Throwable) {
        synchronized(readinessLock) {
            if (
                !shouldApplyReadinessCompletion(
                    completionGeneration = completionGeneration,
                    currentGeneration = readinessGeneration,
                    currentState = readinessState,
                )
            ) {
                return
            }
            readinessState = KiyoriNetworkProxyReadiness.FAILED
            readinessFailure = error
            readinessAttempt?.complete(Result.failure(error))
        }
    }

    private fun observeUnexpectedRuntimeExit() {
        runtimeRecoveryScope.launch {
            runtime.state.collect { state ->
                if (mutableSystemVpnPhase.value == KiyoriSystemVpnPhase.CONNECTED) {
                    systemVpnSession?.service?.updateNotification(connected = state.phase == KiyoriMihomoRuntimePhase.RUNNING)
                }
                val generation = state.runtimeGeneration ?: return@collect
                if (!shouldAutoRecoverMihomoFailure(state, lastHandledUnexpectedRuntimeGeneration)) {
                    return@collect
                }
                // The restarted core may receive the same loopback port. Do not let a cached
                // process-wide override make WebView keep trusting an endpoint whose owner died.
                appliedWebViewProxyFingerprint = null
                if (shouldRunEmbeddedProxy(currentConfig())) {
                    // A runtime failure invalidates the previously published WebView endpoint
                    // before recovery starts. Otherwise a new navigation can escape through a
                    // dead mixed port while the recovery coroutine is still coordinating.
                    invalidateReadinessForRuntimeFailure()
                }
                lastHandledUnexpectedRuntimeGeneration = generation
                mutationMutex.withLock {
                    if (systemVpnSession != null && runtimeState.value.runtimeGeneration == generation) {
                        releaseSystemVpnLocked()
                        mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.ERROR
                    }
                }
                recoverMihomoRuntimeFailure(state)
            }
        }
    }

    private suspend fun recoverMihomoRuntimeFailure(
        failedState: KiyoriMihomoRuntimeState,
    ) {
        val now = System.currentTimeMillis()
        if (now - automaticRecoveryWindowStartedAtEpochMillis >= AUTOMATIC_RECOVERY_WINDOW_MILLIS) {
            automaticRecoveryWindowStartedAtEpochMillis = now
            automaticRecoveryAttemptsInWindow = 0
        }
        val proxyRequired = shouldRunEmbeddedProxy(currentConfig())
        val recoveryReadinessGeneration = beginReadinessAttempt()
        if (!proxyRequired) {
            proxyLog.info(
                "运行恢复",
                "当前配置已不需要内嵌代理，跳过恢复限额判定 failedGeneration=${failedState.runtimeGeneration}",
            )
            completeReadinessSuccess(recoveryReadinessGeneration)
            return
        }
        if (
            shouldFailReadinessAfterMihomoRecoveryLimit(
                requiresEmbeddedProxy = proxyRequired,
                attemptsInWindow = automaticRecoveryAttemptsInWindow,
                recoveryLimit = MAX_AUTOMATIC_RECOVERY_ATTEMPTS_PER_WINDOW,
            )
        ) {
            proxyLog.warning(
                "运行恢复",
                "自动恢复限额已达到，保持 ERROR failedGeneration=${failedState.runtimeGeneration} " +
                    "attempts=$automaticRecoveryAttemptsInWindow windowMs=$AUTOMATIC_RECOVERY_WINDOW_MILLIS",
            )
            completeReadinessFailure(
                recoveryReadinessGeneration,
                KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CORE_START_FAILED,
                    "The embedded Mihomo runtime recovery limit was reached.",
                ),
            )
            return
        }

        automaticRecoveryAttemptsInWindow += 1
        proxyLog.warning(
            "运行恢复",
            "检测到 Mihomo runtime 故障，开始第 $automaticRecoveryAttemptsInWindow 次自动恢复 " +
                "failedGeneration=${failedState.runtimeGeneration} " +
                "failure=${failedState.failureKind} controllerHealthy=${failedState.controllerHealthy ?: "unknown"} " +
                "mixedPortListening=${failedState.mixedPortListening ?: "unknown"}",
        )
        var attempted = false
        try {
            mutationMutex.withLock {
                val config = currentConfig()
                if (!shouldRunEmbeddedProxy(config)) {
                    proxyLog.info(
                        "运行恢复",
                        "当前配置已不需要内嵌代理，跳过自动恢复 failedGeneration=${failedState.runtimeGeneration}",
                    )
                    completeReadinessSuccess(recoveryReadinessGeneration)
                    return@withLock
                }
                attempted = true
                reconcileEnabledStateLocked(config)
            }
            if (attempted) {
                val recoveredState = runtimeState.value
                proxyLog.info(
                    "运行恢复",
                    "Mihomo 自动恢复完成 failedGeneration=${failedState.runtimeGeneration} " +
                        "runtimeGeneration=${recoveredState.runtimeGeneration ?: "none"} " +
                        "mixedPort=${recoveredState.mixedPort ?: "none"} " +
                        "controllerHealthy=${recoveredState.controllerHealthy ?: "unknown"} " +
                        "mixedPortListening=${recoveredState.mixedPortListening ?: "unknown"}",
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: KiyoriNetworkException) {
            proxyLog.error(
                "运行恢复",
                "Mihomo 自动恢复失败 failedGeneration=${failedState.runtimeGeneration} " +
                    "code=${error.code.name}",
            )
        } catch (error: Exception) {
            proxyLog.error(
                "运行恢复",
                "Mihomo 自动恢复异常 failedGeneration=${failedState.runtimeGeneration} " +
                    "type=${error::class.java.simpleName}",
            )
        }
    }

    fun currentConfig(): KiyoriNetworkProxyConfig = configStore.currentConfig()

    /** 仅读取 owner 已发布的状态，不发起探测或改变路由；策略快照不冒充具体请求的出口节点。 */
    fun browserDiagnosticSnapshot(targetHost: String): Map<String, String> {
        val storeState = configState.value
        val config = (storeState as? KiyoriNetworkProxyStoreState.Ready)?.config
        val state = runtimeState.value
        val external = externalNetworkRouteState.value
        return linkedMapOf(
            "snapshotScope" to "ROUTING_AND_CORE_HEALTH",
            "targetReachability" to "NOT_PROBED",
            "configReadable" to (config != null).toString(),
            "applicationProxyEnabled" to (config?.enabled?.toString() ?: "unknown"),
            "configuredBrowserMode" to (config?.let {
                KiyoriNetworkProxyPolicy.effectiveMode(it, KiyoriNetworkModule.BROWSER).name
            } ?: "unknown"),
            "systemRoute" to external.routeLabel,
            "webViewOverrideInstalled" to (appliedWebViewProxyFingerprint != null).toString(),
            "targetSiteProxyDisabled" to isBrowserSiteProxyDisabled(targetHost).toString(),
            "runtimePhase" to state.phase.name,
            "runtimeGeneration" to (state.runtimeGeneration?.toString() ?: "none"),
            "mixedPort" to (state.mixedPort?.toString() ?: "none"),
            "controllerHealthy" to (state.controllerHealthy?.toString() ?: "unknown"),
            "mixedPortListening" to (state.mixedPortListening?.toString() ?: "unknown"),
            "failureKind" to (state.failureKind?.name ?: "none"),
        )
    }

    suspend fun updateConfig(
        transform: (KiyoriNetworkProxyConfig) -> KiyoriNetworkProxyConfig,
    ): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            val candidate = transform(currentConfig())
            KiyoriNetworkProxyPolicy.validateSchema(candidate)
            KiyoriNetworkProxyPolicy.validateEnabledConfig(candidate)
            if (candidate.enabled && !currentConfig().enabled) {
                runtime.validateConfiguration(
                    KiyoriNetworkProxyPolicy.requireSubscription(candidate, candidate.activeSubscriptionId!!),
                    candidate.testUrl,
                    candidate.customRules,
                )
            }
            val updated = persistConfig { candidate }
            reconcileSavedConfig(updated)
            updated
        }

    suspend fun replaceConfig(config: KiyoriNetworkProxyConfig): KiyoriNetworkProxyConfig =
        updateConfig { config }

    suspend fun addCustomRule(
        pattern: String,
        type: KiyoriNetworkRuleType,
        mode: KiyoriNetworkRuleMode,
    ): KiyoriNetworkProxyRule =
        mutationMutex.withLock {
            requireSelfContainedCustomRule(pattern, type)
            val now = System.currentTimeMillis()
            val rule =
                KiyoriNetworkProxyRule(
                    id = UUID.randomUUID().toString(),
                    pattern = normalizeCustomRulePattern(pattern, type),
                    mode = mode,
                    type = type,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                )
            val updated = persistConfig { current -> current.copy(customRules = current.customRules + rule) }
            reconcileSavedConfig(updated)
            rule
        }

    suspend fun updateCustomRule(
        ruleId: String,
        pattern: String,
        type: KiyoriNetworkRuleType,
        mode: KiyoriNetworkRuleMode,
        enabled: Boolean,
    ): KiyoriNetworkProxyRule =
        mutationMutex.withLock {
            if (enabled) requireSelfContainedCustomRule(pattern, type)
            val current = currentConfig()
            val existing = current.customRules.firstOrNull { it.id == ruleId }
                ?: throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "The selected custom rule no longer exists.",
                )
            val updatedRule = existing.copy(
                pattern = normalizeCustomRulePattern(pattern, type),
                type = type,
                mode = mode,
                enabled = enabled,
                updatedAtEpochMillis = System.currentTimeMillis(),
            )
            val updated = persistConfig {
                it.copy(customRules = it.customRules.map { rule -> if (rule.id == ruleId) updatedRule else rule })
            }
            reconcileSavedConfig(updated)
            updatedRule
        }

    suspend fun removeCustomRule(ruleId: String): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            val current = currentConfig()
            if (current.customRules.none { it.id == ruleId }) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "The selected custom rule no longer exists.",
                )
            }
            val updated = persistConfig { it.copy(customRules = it.customRules.filterNot { rule -> rule.id == ruleId }) }
            reconcileSavedConfig(updated)
            updated
        }

    suspend fun updateSubscriptionRule(
        subscriptionId: String,
        ruleIndex: Int,
        rawRule: String,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            val sanitized = withContext(Dispatchers.Default) {
                MihomoConfigSanitizer.replaceSubscriptionRule(
                    sanitizedYaml = existing.sanitizedYaml,
                    ruleIndex = ruleIndex,
                    rawRule = rawRule,
                )
            }
            val updatedSubscription =
                existing.copy(
                    sanitizedYaml = sanitized.yaml,
                    summary = sanitized.summary,
                    rules = sanitized.rules,
                    updatedAtEpochMillis = System.currentTimeMillis(),
                )
            runtime.validateConfiguration(updatedSubscription, current.testUrl, current.customRules)
            persistSubscriptionReplacement(
                current = current,
                subscription = updatedSubscription,
                reconcileActive = current.activeSubscriptionId == subscriptionId,
            )
            updatedSubscription
        }

    internal suspend fun refreshBrowserProxyOverride() =
        mutationMutex.withLock {
            reconcileEnabledStateLocked(currentConfig())
        }

    suspend fun reconcileEnabledState(
        config: KiyoriNetworkProxyConfig? = null,
    ) = mutationMutex.withLock {
        reconcileEnabledStateLocked(config ?: currentConfig())
    }

    internal fun systemVpnPermissionRequired() {
        mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.PERMISSION_REQUIRED
    }

    internal fun systemVpnStartRejected(error: Exception) {
        mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.ERROR
        proxyLog.error("VPN", "System VPN start failed: ${error::class.java.simpleName}")
    }

    internal fun systemVpnRevoked(service: KiyoriSystemVpnService) {
        runtimeRecoveryScope.launch { stopSystemVpn(service, revoked = true) }
    }

    internal suspend fun systemVpnTraffic(): VpnTrafficSnapshot =
        runtime.systemVpnTraffic(checkNotNull(systemVpnSession))

    internal suspend fun closeSystemVpnConnection(generation: Long, id: String) =
        runtime.closeSystemVpnConnection(checkNotNull(systemVpnSession), generation, id)

    internal suspend fun startSystemVpn(service: KiyoriSystemVpnService) = mutationMutex.withLock {
        if (systemVpnSession?.service === service) {
            service.updateNotification(connected = true)
            return@withLock
        }
        val previous = currentConfig()
        mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.STARTING
        try {
            check(previous.enabled)
            val subscription = KiyoriNetworkProxyPolicy.validateEmbeddedStart(previous)
            runtime.validateConfiguration(subscription, previous.testUrl, previous.customRules)
            if (refreshExternalNetworkRouteState().systemHttpProxyConfigured) {
                throw IOException("The Android HTTP/PAC proxy is already handling the application route.")
            }
            // Keep this assignment in the caller's context. A cancellation at an IO handoff
            // must not discard a newly created interface before the host can close it.
            withContext(NonCancellable + Dispatchers.IO) {
                systemVpnSession = service.establish(previous)
            }
            val wanted = previous.copy(scope = KiyoriNetworkProxyScope.SYSTEM_VPN)
            reconcileEnabledStateLocked(wanted)
            check(systemVpnSession?.service === service && systemVpnSession?.available == true)
            persistConfig { wanted }
            mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.CONNECTED
            service.updateNotification(connected = true)
        } catch (error: Exception) {
            withContext(NonCancellable) {
                releaseSystemVpnLocked(service)
                service.finish()
                if (error !is CancellationException) systemVpnStartRejected(error)
                try {
                    reconcileEnabledStateLocked(previous)
                } catch (rollbackError: Exception) {
                    proxyLog.error("VPN", "Application proxy restoration failed: ${rollbackError::class.java.simpleName}")
                }
            }
            if (error is CancellationException) throw error
        }
    }

    internal suspend fun stopSystemVpn(service: KiyoriSystemVpnService? = null, revoked: Boolean = false) {
        withContext(NonCancellable) {
            mutationMutex.withLock {
                val session = systemVpnSession
                if (service != null && session?.service !== service) return@withLock
                mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.STOPPING
                releaseSystemVpnLocked(service)
                val config = if (revoked) currentConfig() else persistConfig {
                    it.copy(scope = KiyoriNetworkProxyScope.APP_ONLY)
                }
                try {
                    reconcileEnabledStateLocked(config)
                    mutableSystemVpnPhase.value = if (revoked) KiyoriSystemVpnPhase.PERMISSION_REQUIRED else KiyoriSystemVpnPhase.IDLE
                } catch (error: Exception) {
                    systemVpnStartRejected(error)
                }
            }
        }
    }

    internal suspend fun updateSystemVpnApps(mode: KiyoriVpnAppMode, packages: Set<String>) {
        mutationMutex.withLock {
            val previous = currentConfig()
            val candidate = previous.copy(vpnAppMode = mode, vpnPackages = packages - appContext.packageName)
            KiyoriNetworkProxyPolicy.validateSchema(candidate)
            require(mode != KiyoriVpnAppMode.INCLUDE || candidate.vpnPackages.isNotEmpty())
            val session = systemVpnSession
            if (session == null) {
                persistConfig { candidate }
                return@withLock
            }
            mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.STARTING
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    systemVpnSession = session.service.establish(candidate)
                }
                try {
                    reconcileEnabledStateLocked(candidate)
                    check(systemVpnSession?.available == true)
                    persistConfig { candidate }
                    mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.CONNECTED
                } finally {
                    session.close()
                }
            } catch (error: Exception) {
                if (systemVpnSession === session) {
                    // Android refused the replacement, so the old TUN and core are still active.
                    mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.CONNECTED
                } else {
                    releaseSystemVpnLocked()
                    systemVpnStartRejected(error)
                    withContext(NonCancellable) {
                        try {
                            reconcileEnabledStateLocked(previous)
                        } catch (rollbackError: Exception) {
                            error.addSuppressed(rollbackError)
                        }
                    }
                }
                throw error
            }
        }
    }

    private suspend fun releaseSystemVpnLocked(service: KiyoriSystemVpnService? = null) {
        val session = systemVpnSession ?: return
        if (service != null && session.service !== service) return
        systemVpnSession = null
        withContext(NonCancellable) {
            try {
                runtime.stop("system_vpn_closed")
            } finally {
                try {
                    session.close()
                } finally {
                    session.service.finish()
                }
            }
        }
    }

    private suspend fun ensureConfiguredRuntime(
        config: KiyoriNetworkProxyConfig,
        subscription: KiyoriProxySubscription,
    ): KiyoriProxyEndpoint = runtime.ensureReady(
        subscription,
        config.testUrl,
        KiyoriNetworkProxyPolicy.runtimeMode(config),
        config.customRules,
        systemVpnSession,
        tunDirect = systemVpnSession != null && config.defaultMode == KiyoriNetworkConnectionMode.DIRECT,
    )

    private suspend fun reconcileEnabledStateLocked(
        config: KiyoriNetworkProxyConfig,
    ) {
        val readinessGeneration = beginReadinessAttempt()
        val externalRoute = try {
            refreshExternalNetworkRouteState()
        } catch (error: Exception) {
            completeReadinessFailure(readinessGeneration, error)
            throw error
        }
        proxyLog.info(
            "运行协调",
            "开始协调 enabled=${config.enabled} proxyRequired=${KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(config)} " +
                "appDefaultVpn=${externalRoute.appDefaultNetworkUsesVpn} " +
                "systemProxyConfigured=${externalRoute.systemHttpProxyConfigured} " +
                "autoSuspended=${externalRoute.isActiveForApp && KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(config)}",
        )
        if (!shouldRunEmbeddedProxy(config)) {
            try {
                if (systemVpnSession != null) {
                    releaseSystemVpnLocked()
                    mutableSystemVpnPhase.value = if (config.enabled) {
                        KiyoriSystemVpnPhase.PERMISSION_REQUIRED
                    } else {
                        KiyoriSystemVpnPhase.IDLE
                    }
                }
                try {
                    clearWebViewProxy()
                } finally {
                    // WebView 清理失败也必须停止核心，避免继续被外部 VPN 嵌套接管。
                    withContext(kotlinx.coroutines.NonCancellable) {
                        runtime.stop(
                            if (externalRoute.isActiveForApp && KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(config)) {
                                "external_route_auto_suspend"
                            } else {
                                "proxy_route_disabled"
                            },
                        )
                    }
                }
                completeReadinessSuccess(readinessGeneration)
            } catch (error: CancellationException) {
                completeReadinessFailure(readinessGeneration, error)
                throw error
            } catch (error: Exception) {
                completeReadinessFailure(readinessGeneration, error)
                throw error
            }
            return
        }
        try {
            val subscription = KiyoriNetworkProxyPolicy.validateEmbeddedStart(config)
            val endpoint = ensureConfiguredRuntime(config, subscription)
            if (suspendForExternalRouteLocked()) {
                completeReadinessSuccess(readinessGeneration)
                return
            }
            if (
                KiyoriNetworkProxyPolicy.effectiveModuleMode(
                    config,
                    KiyoriNetworkModule.BROWSER,
                ) != KiyoriNetworkConnectionMode.DIRECT
            ) {
                setWebViewProxy(endpoint, config.proxyPrivateNetworks)
            } else {
                clearWebViewProxy()
            }
            // ProxyController 回调等待期间 Android 路由也可能改变。
            if (suspendForExternalRouteLocked()) {
                completeReadinessSuccess(readinessGeneration)
                return
            }
            val state = runtimeState.value
            proxyLog.info(
                "运行协调",
                "协调完成 routeReady=true runtimeGeneration=${state.runtimeGeneration ?: "none"} " +
                    "mixedPort=${state.mixedPort ?: endpoint.port} controllerPort=${state.controllerPort ?: "none"} " +
                    "controllerHealthy=${state.controllerHealthy ?: "unknown"} " +
                    "mixedPortListening=${state.mixedPortListening ?: "unknown"}",
            )
            if (browserWebViewRuntimeReady) completeReadinessSuccess(readinessGeneration)
        } catch (error: CancellationException) {
            releaseSystemVpnLocked()
            completeReadinessFailure(readinessGeneration, error)
            throw error
        } catch (error: KiyoriNetworkException) {
            if (systemVpnSession != null) {
                releaseSystemVpnLocked()
                systemVpnStartRejected(error)
            }
            proxyLog.error("运行协调", "协调失败 code=${error.code.name}")
            completeReadinessFailure(readinessGeneration, error)
            throw error
        } catch (error: Exception) {
            if (systemVpnSession != null) {
                releaseSystemVpnLocked()
                systemVpnStartRejected(error)
            }
            proxyLog.error(
                "运行协调",
                "协调失败 type=${error::class.java.simpleName} message=${error.message?.take(240) ?: "none"}",
            )
            completeReadinessFailure(readinessGeneration, error)
            throw error
        }
    }

    /** 调用者持有 mutationMutex；启动完成后再次核对实际系统路由，才允许发布内嵌端点。 */
    private suspend fun suspendForExternalRouteLocked(): Boolean {
        if (!refreshExternalNetworkRouteState().isActiveForApp) return false
        if (systemVpnSession != null) {
            releaseSystemVpnLocked()
            mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.PERMISSION_REQUIRED
        }
        try {
            clearWebViewProxy()
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) { runtime.stop("external_route_auto_suspend") }
        }
        proxyLog.info("运行协调", "外部系统路由已接管，内嵌核心已暂停")
        return true
    }

    suspend fun refreshRuntimeState(): MihomoRuntimeSnapshot? =
        mutationMutex.withLock {
            val config = currentConfig()
            reconcileEnabledStateLocked(config)
            if (!shouldRunEmbeddedProxy(config)) return@withLock null
            runtime.refreshActiveSnapshot()
        }

    suspend fun testActiveProxyConnection(): Int {
        // 仅在准备配置与确保 Mihomo 就绪阶段持有 mutationMutex；
        // 真正执行最长 20 秒的连通性 HTTP 探测必须在锁外进行，避免阻塞全应用其他 HTTP 路由查询。
        data class PreparedProbe(
            val readinessGeneration: Long,
            val testUrl: String,
            val isExternalSystemRoute: Boolean,
            val endpoint: KiyoriProxyEndpoint?,
            val runtimeGeneration: Long?,
        )
        val prepared =
            mutationMutex.withLock {
                refreshExternalNetworkRouteState()
                val readinessGeneration = beginReadinessAttempt()
                val config = currentConfig()
                if (!KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(config)) {
                    val error = KiyoriNetworkException(
                        KiyoriNetworkErrorCode.CONFIG_MISSING,
                        "Enable at least one proxy route before testing the active connection.",
                    )
                    completeReadinessFailure(readinessGeneration, error)
                    throw error
                }
                try {
                    if (isExternalSystemRouteActive()) {
                        clearWebViewProxy()
                        runtime.stop("external_route_auto_suspend")
                        PreparedProbe(
                            readinessGeneration = readinessGeneration,
                            testUrl = config.testUrl,
                            isExternalSystemRoute = true,
                            endpoint = null,
                            runtimeGeneration = null,
                        )
                    } else {
                        val subscription = KiyoriNetworkProxyPolicy.validateEmbeddedStart(config)
                        val endpoint = ensureConfiguredRuntime(config, subscription)
                        if (KiyoriNetworkProxyPolicy.effectiveMode(config, KiyoriNetworkModule.BROWSER) != KiyoriNetworkConnectionMode.DIRECT) {
                            setWebViewProxy(endpoint, config.proxyPrivateNetworks)
                        } else {
                            clearWebViewProxy()
                        }
                        PreparedProbe(
                            readinessGeneration = readinessGeneration,
                            testUrl = config.testUrl,
                            isExternalSystemRoute = false,
                            endpoint = endpoint,
                            runtimeGeneration = runtimeState.value.runtimeGeneration,
                        )
                    }
                } catch (error: CancellationException) {
                    completeReadinessFailure(readinessGeneration, error)
                    throw error
                } catch (error: KiyoriNetworkException) {
                    completeReadinessFailure(readinessGeneration, error)
                    throw error
                } catch (error: Exception) {
                    completeReadinessFailure(readinessGeneration, error)
                    proxyLog.error(
                        "代理连通性",
                        "代理测试异常 type=${error::class.java.simpleName}",
                    )
                    throw KiyoriNetworkException(
                        KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED,
                        "The active proxy could not reach the connection-test endpoint.",
                        error,
                    )
                }
            }

        return try {
            if (prepared.isExternalSystemRoute) {
                val client =
                    OkHttpClient.Builder()
                        .proxySelector(KiyoriSystemProxySelector())
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(15, TimeUnit.SECONDS)
                        .callTimeout(20, TimeUnit.SECONDS)
                        .build()
                val request = Request.Builder().url(prepared.testUrl).get().build()
                val startedAt = System.currentTimeMillis()
                proxyLog.info("代理连通性", "检测到 Kiyori 系统路由接管，使用 Android 默认网络/HTTP 代理测试")
                withContext(Dispatchers.IO) {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw KiyoriNetworkException(
                                KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED,
                                "The active system VPN returned HTTP ${response.code} for the connection test.",
                            )
                        }
                        proxyLog.info(
                            "代理连通性",
                            "系统 VPN 自动接管测试完成 httpStatus=${response.code} elapsedMs=${elapsedSince(startedAt)}",
                        )
                        completeReadinessSuccess(prepared.readinessGeneration)
                        response.code
                    }
                }
            } else {
                val endpoint = requireNotNull(prepared.endpoint)
                val client =
                    OkHttpClient.Builder()
                        .proxy(endpoint.toJavaProxy())
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(15, TimeUnit.SECONDS)
                        .callTimeout(20, TimeUnit.SECONDS)
                        .build()
                val request = Request.Builder().url(prepared.testUrl).get().build()
                val startedAt = System.currentTimeMillis()
                proxyLog.info(
                    "代理连通性",
                    "开始测试应用级代理 runtimeGeneration=${prepared.runtimeGeneration ?: "none"} " +
                        "endpointPort=${endpoint.port}",
                )
                withContext(Dispatchers.IO) {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            proxyLog.error(
                                "代理连通性",
                                "代理测试失败 httpStatus=${response.code} elapsedMs=${elapsedSince(startedAt)}",
                            )
                            throw KiyoriNetworkException(
                                KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED,
                                "The active proxy returned HTTP ${response.code} for the connection test.",
                            )
                        }
                        proxyLog.info(
                            "代理连通性",
                            "代理测试完成 httpStatus=${response.code} elapsedMs=${elapsedSince(startedAt)}",
                        )
                        completeReadinessSuccess(prepared.readinessGeneration)
                        response.code
                    }
                }
            }
        } catch (error: CancellationException) {
            completeReadinessFailure(prepared.readinessGeneration, error)
            throw error
        } catch (error: KiyoriNetworkException) {
            completeReadinessFailure(prepared.readinessGeneration, error)
            throw error
        } catch (error: Exception) {
            completeReadinessFailure(prepared.readinessGeneration, error)
            proxyLog.error(
                "代理连通性",
                "代理测试异常 type=${error::class.java.simpleName}",
            )
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED,
                "The active proxy could not reach the connection-test endpoint.",
                error,
            )
        }
    }

    suspend fun resolveRoute(
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
    ): Pair<KiyoriNetworkRoute, KiyoriProxyEndpoint?> =
        resolveRouteSnapshot(module, scriptPackageName).let { snapshot ->
            snapshot.route to snapshot.endpoint
        }

    private suspend fun resolveRouteSnapshot(
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
        recordLog: Boolean = true,
    ): ResolvedNetworkRoute =
        mutationMutex.withLock {
            resolveRouteSnapshotLocked(module, scriptPackageName, recordLog)
        }

    private suspend fun resolveRouteSnapshotLocked(
        module: KiyoriNetworkModule,
        scriptPackageName: String?,
        recordLog: Boolean = true,
    ): ResolvedNetworkRoute {
        val config = currentConfig()
        val externalRoute = refreshExternalNetworkRouteState()
        val systemVpnActive = externalRoute.appDefaultNetworkUsesVpn
        val route =
            try {
                KiyoriNetworkProxyPolicy.resolve(
                    config = config,
                    module = module,
                    scriptPackageName = scriptPackageName,
                    isSystemVpnActive = systemVpnActive,
                    isSystemProxyActive = externalRoute.systemHttpProxyConfigured,
                )
            } catch (error: KiyoriNetworkException) {
                proxyLog.error(
                    "路由解析",
                    "module=${module.name} route=REJECTED code=${error.code.name} " +
                        "appDefaultVpn=$systemVpnActive systemProxyConfigured=${externalRoute.systemHttpProxyConfigured}",
                )
                throw error
            }
        return when (route) {
            KiyoriNetworkRoute.Direct -> {
                if (externalRoute.isActiveForApp &&
                    (runtimeState.value.phase != KiyoriMihomoRuntimePhase.STOPPED || appliedWebViewProxyFingerprint != null)
                ) {
                    // 请求可能先于网络回调获得锁；立即完成旧核心/覆盖的交接。
                    reconcileEnabledStateLocked(config)
                    if (refreshExternalNetworkRouteState() != externalRoute) {
                        throw java.io.IOException("The Android network route changed during proxy handover; the request was not sent.")
                    }
                }
                if (recordLog) {
                    proxyLog.info(
                        "路由解析",
                        "module=${module.name} route=${externalRoute.routeLabel} " +
                            "appDefaultVpn=$systemVpnActive systemProxyConfigured=${externalRoute.systemHttpProxyConfigured}",
                    )
                }
                ResolvedNetworkRoute(
                    config = config,
                    module = module,
                    route = route,
                    endpoint = null,
                    runtimeGeneration = null,
                    usesSystemProxy = externalRoute.systemHttpProxyConfigured,
                )
            }
            KiyoriNetworkRoute.EmbeddedProxy -> {
                val subscription =
                    KiyoriNetworkProxyPolicy.activeSubscription(config)
                        ?: throw KiyoriNetworkException(
                            KiyoriNetworkErrorCode.CONFIG_MISSING,
                            "No active Clash or Mihomo subscription has been selected.",
                        )
                val endpoint = ensureConfiguredRuntime(config, subscription)
                if (refreshExternalNetworkRouteState().isActiveForApp) {
                    reconcileEnabledStateLocked(config)
                    // 尚未发送请求；让调用方收到真实路由变化，不能发布已停机端点或自动重发。
                    throw java.io.IOException("The Android network route changed while the application proxy was starting; the request was not sent.")
                }
                val state = runtimeState.value
                if (recordLog) {
                    proxyLog.info(
                        "路由解析",
                        "module=${module.name} route=PROXY appDefaultVpn=$systemVpnActive systemProxyConfigured=false " +
                            "runtimeGeneration=${state.runtimeGeneration ?: "none"} endpointPort=${endpoint.port} " +
                            "controllerHealthy=${state.controllerHealthy ?: "unknown"} " +
                            "mixedPortListening=${state.mixedPortListening ?: "unknown"}",
                    )
                }
                ResolvedNetworkRoute(
                    config = config,
                    module = module,
                    route = route,
                    endpoint = endpoint,
                    runtimeGeneration = state.runtimeGeneration,
                    usesSystemProxy = false,
                )
            }
        }
    }

    private data class ResolvedNetworkRoute(
        val config: KiyoriNetworkProxyConfig,
        val module: KiyoriNetworkModule,
        val route: KiyoriNetworkRoute,
        val endpoint: KiyoriProxyEndpoint?,
        val runtimeGeneration: Long?,
        val usesSystemProxy: Boolean,
    )

    internal data class TransportRouteSnapshot(
        val route: KiyoriNetworkRoute,
        val proxySelector: ProxySelector,
        val runtimeGeneration: Long?,
        val usesSystemProxy: Boolean,
    )

    fun resolveRouteBlocking(
        module: KiyoriNetworkModule,
    ): KiyoriProxyEndpoint? =
        runBlocking(Dispatchers.IO) { resolveRoute(module).second }

    internal suspend fun resolveTransportRoute(
        module: KiyoriNetworkModule,
    ): TransportRouteSnapshot {
        val snapshot = resolveRouteSnapshot(module)
        return TransportRouteSnapshot(
            route = snapshot.route,
            proxySelector = scopedProxySelector(snapshot, module),
            runtimeGeneration = snapshot.runtimeGeneration,
            usesSystemProxy = snapshot.usesSystemProxy,
        )
    }

    internal fun resolveTransportRouteBlocking(
        module: KiyoriNetworkModule,
    ): TransportRouteSnapshot =
        runBlocking(Dispatchers.IO) { resolveTransportRoute(module) }

    internal suspend fun selectProxyForRequest(
        module: KiyoriNetworkModule,
        uri: URI?,
        recordLog: Boolean = true,
    ): List<Proxy> {
        val host = uri?.host?.trim()?.lowercase().orEmpty()
        if (host.isEmpty()) return listOf(Proxy.NO_PROXY)
        val initialConfig = currentConfig()
        if (shouldBypassKiyoriProxy(host, initialConfig.proxyPrivateNetworks)) {
            return listOf(Proxy.NO_PROXY)
        }
        val externalRoute = refreshExternalNetworkRouteState()
        if (
            sharesBrowserSiteProxyRules(module) &&
                !externalRoute.systemHttpProxyConfigured &&
                isBrowserSiteProxyDisabled(host)
        ) {
            return listOf(Proxy.NO_PROXY)
        }

        val snapshot = resolveRouteSnapshot(module = module, recordLog = recordLog)
        if (shouldBypassKiyoriProxy(host, snapshot.config.proxyPrivateNetworks)) {
            return listOf(Proxy.NO_PROXY)
        }
        if (snapshot.usesSystemProxy) return systemProxySelector.select(uri)
        if (sharesBrowserSiteProxyRules(module) && isBrowserSiteProxyDisabled(host)) {
            return listOf(Proxy.NO_PROXY)
        }
        return listOf(snapshot.endpoint?.toJavaProxy() ?: Proxy.NO_PROXY)
    }

    internal fun notifySystemProxyConnectFailed(
        uri: URI?,
        socketAddress: SocketAddress?,
        error: IOException?,
    ) {
        if (!isSystemHttpProxyActive() || uri == null) return
        val candidates = systemProxySelector.select(uri)
        if (isSelectedProxyCandidate(candidates, socketAddress)) {
            systemProxySelector.connectFailed(uri, socketAddress, error)
        }
    }

    suspend fun applyRoute(
        builder: OkHttpClient.Builder,
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
        mapFailures: Boolean = false,
    ): KiyoriNetworkRoute {
        val snapshot = resolveRouteSnapshot(module, scriptPackageName)
        // Clear any caller-provided fixed proxy so Android's current system proxy/PAC can
        // supply the external route; Kiyori-owned routes stay explicit in the scoped selector.
        builder.proxy(null).proxySelector(scopedProxySelector(snapshot, module))
        if (mapFailures) installFailureMapping(builder, snapshot.route, module)
        return snapshot.route
    }

    private fun scopedProxySelector(
        snapshot: ResolvedNetworkRoute,
        module: KiyoriNetworkModule,
    ): ProxySelector =
        ScopedKiyoriProxySelector(
            proxy = snapshot.endpoint?.toJavaProxy() ?: Proxy.NO_PROXY,
            proxyPrivateNetworks = snapshot.config.proxyPrivateNetworks,
            browserSiteProxyDisabled =
                if (sharesBrowserSiteProxyRules(module)) {
                    ::isBrowserSiteProxyDisabled
                } else {
                    { false }
                },
            useSystemProxy = snapshot.usesSystemProxy,
            systemProxySelector = systemProxySelector,
        )

    fun applyDynamicRoute(
        builder: OkHttpClient.Builder,
        module: KiyoriNetworkModule,
    ): OkHttpClient.Builder =
        builder
            .proxy(null)
            .proxySelector(
                DynamicKiyoriProxySelector(
                    manager = this,
                    module = module,
                ),
            ).addNetworkInterceptor(networkRouteGuard { request ->
                // OkHttp 复用连接时可能不再次调用 ProxySelector；发送 HTTP 前静默复核路由，避免重复刷屏“路由解析”日志。
                DynamicKiyoriProxySelector(this, module, recordLog = false).select(request.url.toUri())
            }).also { installDynamicFailureLogging(it, module) }

    fun openConnectionBlocking(
        url: URL,
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
    ): URLConnection {
        val snapshot =
            runBlocking(Dispatchers.IO) {
                resolveRouteSnapshot(module, scriptPackageName)
            }
        return openConnection(url, snapshot)
    }

    /**
     * Resolves one route for a whole transfer. Every connection opened by the returned factory
     * uses the same endpoint, so a subscription or node change cannot split one download across
     * two routes while its ranged segments are running.
     */
    fun connectionFactoryBlocking(
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
    ): (URL) -> URLConnection {
        val snapshot =
            runBlocking(Dispatchers.IO) {
                resolveRouteSnapshot(module, scriptPackageName)
            }
        return { url -> openConnection(url, snapshot) }
    }

    fun proxySelectorBlocking(
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
    ): ProxySelector = runBlocking(Dispatchers.IO) {
        proxySelector(module, scriptPackageName)
    }

    /** 挂起调用者直接等待同一路由快照，取消不能被同步兼容桥隔离。 */
    suspend fun proxySelector(
        module: KiyoriNetworkModule,
        scriptPackageName: String? = null,
    ): ProxySelector {
        val snapshot = resolveRouteSnapshot(module, scriptPackageName)
        return scopedProxySelector(snapshot, module)
    }

    private fun openConnection(
        url: URL,
        snapshot: ResolvedNetworkRoute,
    ): URLConnection {
        val privateAddressBypass =
            shouldBypassKiyoriProxy(url.host, snapshot.config.proxyPrivateNetworks)
        val browserSiteBypass =
            snapshot.endpoint != null &&
                sharesBrowserSiteProxyRules(snapshot.module) &&
                isBrowserSiteProxyDisabled(url.host)
        return when {
            privateAddressBypass || browserSiteBypass -> url.openConnection(Proxy.NO_PROXY)
            snapshot.usesSystemProxy -> url.openConnection()
            snapshot.endpoint != null -> url.openConnection(snapshot.endpoint.toJavaProxy())
            else -> url.openConnection(Proxy.NO_PROXY)
        }
    }

    suspend fun addSubscriptionUrl(
        rawUrl: String,
        requestedDisplayName: String = "",
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val url = rawUrl.trim()
            requireUniqueUrl(current, url, excludedSubscriptionId = null)
            val sanitized =
                fetchSubscription(current, url)
            val now = System.currentTimeMillis()
            val subscription =
                buildImportedSubscription(
                    existing = null,
                    id = UUID.randomUUID().toString(),
                    displayName =
                        normalizedDisplayName(
                            requestedDisplayName,
                            defaultDisplayNameForUrl(url, current),
                        ),
                    sourceType = KiyoriSubscriptionSourceType.URL,
                    subscriptionUrl = url,
                    sourceLabel = "",
                    sanitized = sanitized,
                    now = now,
                )
            runtime.validateConfiguration(subscription, current.testUrl, current.customRules)
            val updated =
                persistConfig { latest ->
                    if (latest.subscriptions.size >= KiyoriNetworkProxyConfig.MAX_SUBSCRIPTIONS) {
                        throw KiyoriNetworkException(
                            KiyoriNetworkErrorCode.CONFIG_INVALID,
                            "The subscription library limit has been reached.",
                        )
                    }
                    latest.copy(
                        subscriptions = latest.subscriptions + subscription,
                        activeSubscriptionId = latest.activeSubscriptionId ?: subscription.id,
                    )
                }
            if (updated.activeSubscriptionId == subscription.id) reconcileSavedConfig(updated)
            subscription
        }

    suspend fun addLocalYaml(
        rawYaml: String,
        sourceLabel: String,
        requestedDisplayName: String = "",
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val sanitized = withContext(Dispatchers.Default) { MihomoSubscriptionInput.sanitize(rawYaml) }
            val now = System.currentTimeMillis()
            val normalizedSourceLabel = sourceLabel.trim().take(160)
            val subscription =
                buildImportedSubscription(
                    existing = null,
                    id = UUID.randomUUID().toString(),
                    displayName =
                        normalizedDisplayName(
                            requestedDisplayName,
                            defaultDisplayNameForFile(normalizedSourceLabel, current),
                        ),
                    sourceType = KiyoriSubscriptionSourceType.LOCAL_FILE,
                    subscriptionUrl = "",
                    sourceLabel = normalizedSourceLabel,
                    sanitized = sanitized,
                    now = now,
                )
            runtime.validateConfiguration(subscription, current.testUrl, current.customRules)
            val updated =
                persistConfig { latest ->
                    if (latest.subscriptions.size >= KiyoriNetworkProxyConfig.MAX_SUBSCRIPTIONS) {
                        throw KiyoriNetworkException(
                            KiyoriNetworkErrorCode.CONFIG_INVALID,
                            "The subscription library limit has been reached.",
                        )
                    }
                    latest.copy(
                        subscriptions = latest.subscriptions + subscription,
                        activeSubscriptionId = latest.activeSubscriptionId ?: subscription.id,
                    )
                }
            if (updated.activeSubscriptionId == subscription.id) reconcileSavedConfig(updated)
            subscription
        }

    suspend fun updateUrlSubscription(subscriptionId: String): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            if (existing.sourceType != KiyoriSubscriptionSourceType.URL) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "A local YAML subscription must be updated by selecting a new file.",
                )
            }
            replaceUrlSubscriptionLocked(
                current = current,
                existing = existing,
                displayName = existing.displayName,
                rawUrl = existing.subscriptionUrl,
            )
        }

    suspend fun editUrlSubscription(
        subscriptionId: String,
        displayName: String,
        rawUrl: String,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            if (existing.sourceType != KiyoriSubscriptionSourceType.URL) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "The selected subscription is not URL-based.",
                )
            }
            val normalizedName = normalizedDisplayName(displayName, existing.displayName)
            val normalizedUrl = rawUrl.trim()
            if (normalizedUrl == existing.subscriptionUrl) {
                val renamed = existing.copy(displayName = normalizedName)
                persistSubscriptionReplacement(current, renamed, reconcileActive = false)
                renamed
            } else {
                requireUniqueUrl(current, normalizedUrl, excludedSubscriptionId = existing.id)
                replaceUrlSubscriptionLocked(current, existing, normalizedName, normalizedUrl)
            }
        }

    suspend fun renameSubscription(
        subscriptionId: String,
        displayName: String,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            val renamed = existing.copy(displayName = normalizedDisplayName(displayName, existing.displayName))
            persistSubscriptionReplacement(current, renamed, reconcileActive = false)
            renamed
        }

    suspend fun replaceLocalSubscription(
        subscriptionId: String,
        rawYaml: String,
        sourceLabel: String,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            if (existing.sourceType != KiyoriSubscriptionSourceType.LOCAL_FILE) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "The selected subscription is not a local YAML entry.",
                )
            }
            val sanitized = withContext(Dispatchers.Default) { MihomoSubscriptionInput.sanitize(rawYaml) }
            val updatedSubscription =
                buildImportedSubscription(
                    existing = existing,
                    id = existing.id,
                    displayName = existing.displayName,
                    sourceType = KiyoriSubscriptionSourceType.LOCAL_FILE,
                    subscriptionUrl = "",
                    sourceLabel = sourceLabel.trim().take(160),
                    sanitized = sanitized,
                    now = System.currentTimeMillis(),
                )
            runtime.validateConfiguration(updatedSubscription, current.testUrl, current.customRules)
            persistSubscriptionReplacement(
                current = current,
                subscription = updatedSubscription,
                reconcileActive = current.activeSubscriptionId == existing.id,
            )
            updatedSubscription
        }

    suspend fun duplicateSubscription(
        subscriptionId: String,
        requestedDisplayName: String,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            if (current.subscriptions.size >= KiyoriNetworkProxyConfig.MAX_SUBSCRIPTIONS) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.CONFIG_INVALID,
                    "The subscription library limit has been reached.",
                )
            }
            val existing = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            val now = System.currentTimeMillis()
            val duplicate =
                existing.copy(
                    id = UUID.randomUUID().toString(),
                    displayName = normalizedDisplayName(requestedDisplayName, "${existing.displayName} copy"),
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                )
            persistConfig { latest -> latest.copy(subscriptions = latest.subscriptions + duplicate) }
            duplicate
        }

    suspend fun switchActiveSubscription(subscriptionId: String): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            val current = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            proxyLog.info("订阅管理", "正在切换当前订阅：${subscription.displayName}")
            runtime.validateConfiguration(subscription, current.testUrl, current.customRules)
            val updated = persistConfig { it.copy(activeSubscriptionId = subscriptionId) }
            reconcileSavedConfig(updated)
            proxyLog.info("订阅管理", "当前订阅已切换：${subscription.displayName}")
            updated
        }

    suspend fun removeSubscription(subscriptionId: String): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            val current = currentConfig()
            KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            if (
                current.activeSubscriptionId == subscriptionId &&
                    KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(current)
            ) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.SUBSCRIPTION_IN_USE,
                    "Switch subscriptions or disable the application proxy before deleting the active subscription.",
                )
            }
            val updated =
                persistConfig { latest ->
                    latest.copy(
                        subscriptions = latest.subscriptions.filterNot { it.id == subscriptionId },
                        enabled = latest.enabled && latest.activeSubscriptionId != subscriptionId,
                        activeSubscriptionId =
                            latest.activeSubscriptionId.takeIf { activeId -> activeId != subscriptionId },
                    )
                }
            if (current.activeSubscriptionId == subscriptionId) reconcileSavedConfig(updated)
            updated
        }

    suspend fun selectGroup(
        subscriptionId: String,
        groupName: String,
        itemName: String,
    ): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            val current = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            val normalizedGroup = groupName.trim()
            val normalizedItem = itemName.trim()
            val availableOptions = availableGroupOptions(subscription, normalizedGroup)
            if (normalizedItem.isBlank() || normalizedItem !in availableOptions) {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.GROUP_SELECTION_INVALID,
                    "The selected group item is not available for this subscription.",
                )
            }
            val updatedSubscription =
                subscription.copy(
                    selectedGroupItems =
                        subscription.selectedGroupItems.toMutableMap().apply {
                            this[normalizedGroup] = normalizedItem
                        },
                )
            val updated = replaceSubscription(current, updatedSubscription)
            val persisted = persistConfig { updated }
            if (
                persisted.activeSubscriptionId == subscriptionId &&
                    KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(persisted)
            ) {
                reconcileSavedConfig(persisted)
            }
            persisted
        }

    suspend fun refreshSubscriptionNodes(subscriptionId: String): KiyoriProxySubscription =
        mutationMutex.withLock {
            val current = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(current, subscriptionId)
            val snapshot =
                runtime.probeSnapshot(subscription, current.testUrl)
            val refreshed =
                subscription.copy(
                    nodeTests = mergeSnapshot(subscription.nodeTests, snapshot, System.currentTimeMillis()),
                )
            persistSubscriptionReplacement(current, refreshed, reconcileActive = false)
            refreshed
        }

    suspend fun testSubscriptionNode(
        subscriptionId: String,
        nodeName: String,
    ): KiyoriProxySubscription =
        nodeTestMutex.withLock {
            val initial = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(initial, subscriptionId)
            val normalizedNode = nodeName.trim()
            try {
                val (snapshot, delay) = testNodeDelayForSubscription(subscription, normalizedNode, initial.testUrl)
                persistNodeTestResult(subscriptionId, normalizedNode, snapshot, delay)
            } catch (error: KiyoriNetworkException) {
                persistNodeFailure(subscriptionId, normalizedNode, error)
                throw error
            }
        }

    suspend fun testSubscriptionGroup(
        subscriptionId: String,
        groupName: String,
    ): KiyoriProxySubscription =
        nodeTestMutex.withLock {
            val initial = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(initial, subscriptionId)
            val normalizedGroup = groupName.trim()
            try {
                val (snapshot, delays) = testGroupDelaysForSubscription(subscription, normalizedGroup, initial.testUrl)
                persistGroupTestResult(subscriptionId, normalizedGroup, snapshot, delays)
            } catch (error: KiyoriNetworkException) {
                proxyLog.error("分组测速", "策略组测速失败：$normalizedGroup，${error.code.name}")
                throw error
            }
        }

    private suspend fun testNodeDelayForSubscription(
        subscription: KiyoriProxySubscription,
        nodeName: String,
        testUrl: String,
    ): Pair<MihomoRuntimeSnapshot, Int> {
        if (!isExternalSystemRouteActive() && runtimeState.value.subscriptionId == subscription.id && runtimeState.value.phase == KiyoriMihomoRuntimePhase.RUNNING) {
            val delay = runtime.testActiveNodeDelay(nodeName, testUrl)
            return runtime.refreshActiveSnapshot() to delay
        }
        return runtime.probeNodeDelay(
            subscription,
            nodeName,
            testUrl,
        )
    }

    private suspend fun testGroupDelaysForSubscription(
        subscription: KiyoriProxySubscription,
        groupName: String,
        testUrl: String,
    ): Pair<MihomoRuntimeSnapshot, Map<String, Int>> {
        if (!isExternalSystemRouteActive() && runtimeState.value.subscriptionId == subscription.id && runtimeState.value.phase == KiyoriMihomoRuntimePhase.RUNNING) {
            val delays = runtime.testActiveGroupDelays(groupName, testUrl)
            return runtime.refreshActiveSnapshot() to delays
        }
        return runtime.probeGroupDelays(
            subscription,
            groupName,
            testUrl,
        )
    }

    private suspend fun persistNodeTestResult(
        subscriptionId: String,
        nodeName: String,
        snapshot: MihomoRuntimeSnapshot,
        delay: Int,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val latest = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(latest, subscriptionId)
            val now = System.currentTimeMillis()
            val tested =
                subscription.copy(
                    nodeTests =
                        mergeSnapshot(subscription.nodeTests, snapshot, now).map { result ->
                            if (result.name == nodeName) {
                                result.copy(
                                    delayMillis = delay,
                                    status = MihomoNodeTestStatus.SUCCESS,
                                    testedAtEpochMillis = now,
                                )
                            } else {
                                result
                            }
                        },
                )
            persistSubscriptionReplacement(latest, tested, reconcileActive = false)
            tested
        }

    private suspend fun persistGroupTestResult(
        subscriptionId: String,
        groupName: String,
        snapshot: MihomoRuntimeSnapshot,
        delays: Map<String, Int>,
    ): KiyoriProxySubscription =
        mutationMutex.withLock {
            val latest = currentConfig()
            val subscription = KiyoriNetworkProxyPolicy.requireSubscription(latest, subscriptionId)
            val now = System.currentTimeMillis()
            val tested =
                subscription.copy(
                    nodeTests =
                        mergeSnapshot(subscription.nodeTests, snapshot, now).map { result ->
                            if (groupName !in result.groupNames) return@map result
                            delays[result.name]?.let { delay ->
                                result.copy(
                                    delayMillis = delay,
                                    status = MihomoNodeTestStatus.SUCCESS,
                                    testedAtEpochMillis = now,
                                )
                            } ?: result.copy(
                                delayMillis = null,
                                status = MihomoNodeTestStatus.TIMEOUT,
                                testedAtEpochMillis = now,
                            )
                        },
                )
            persistSubscriptionReplacement(latest, tested, reconcileActive = false)
            tested
        }

    suspend fun reset(): KiyoriNetworkProxyConfig =
        mutationMutex.withLock {
            releaseSystemVpnLocked()
            mutableSystemVpnPhase.value = KiyoriSystemVpnPhase.IDLE
            clearWebViewProxy()
            runtime.stop("settings_reset")
            withContext(Dispatchers.IO) { configStore.reset() }
        }

    fun isSystemVpnActive(): Boolean =
        mutableExternalNetworkRouteState.value.appDefaultNetworkUsesVpn

    private fun isSystemHttpProxyActive(): Boolean =
        mutableExternalNetworkRouteState.value.systemHttpProxyConfigured

    private fun isExternalSystemRouteActive(): Boolean =
        mutableExternalNetworkRouteState.value.isActiveForApp

    private fun shouldRunEmbeddedProxy(config: KiyoriNetworkProxyConfig): Boolean =
        !isExternalSystemRouteActive() && (KiyoriNetworkProxyPolicy.requiresEmbeddedProxy(config) ||
            (config.enabled && config.scope == KiyoriNetworkProxyScope.SYSTEM_VPN && systemVpnSession?.available == true))

    @Synchronized
    private fun refreshExternalNetworkRouteState(): KiyoriExternalNetworkRouteState {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        val defaultNetwork = connectivity.activeNetwork
        val defaultCapabilities = defaultNetwork?.let(connectivity::getNetworkCapabilities)
        val defaultProxy = connectivity.defaultProxy
        val state =
            KiyoriExternalNetworkRouteState(
                appDefaultNetworkUsesVpn =
                    defaultCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
                systemHttpProxyConfigured =
                    isConfiguredSystemHttpProxy(
                        proxyHost = defaultProxy?.host,
                        proxyPort = defaultProxy?.port ?: -1,
                        pacFileUrl = defaultProxy?.pacFileUrl?.toString(),
                    ),
            )
        val previous = mutableExternalNetworkRouteState.value
        mutableExternalNetworkRouteState.value = state
        if (state != previous) {
            // 请求路径也会读取系统路由。代际保留 A→B→A 的变化，避免回调误跳过恢复。
            externalNetworkRouteRevision++
            proxyLog.info(
                "外部路由",
                "状态变化 revision=$externalNetworkRouteRevision from=${previous.routeLabel} to=${state.routeLabel} " +
                    "appDefaultVpn=${state.appDefaultNetworkUsesVpn} " +
                    "systemProxyConfigured=${state.systemHttpProxyConfigured}",
            )
        }
        return state
    }

    private suspend fun replaceUrlSubscriptionLocked(
        current: KiyoriNetworkProxyConfig,
        existing: KiyoriProxySubscription,
        displayName: String,
        rawUrl: String,
    ): KiyoriProxySubscription {
        val sanitized =
            fetchSubscription(current, rawUrl)
        val updatedSubscription =
            buildImportedSubscription(
                existing = existing,
                id = existing.id,
                displayName = displayName,
                sourceType = KiyoriSubscriptionSourceType.URL,
                subscriptionUrl = rawUrl,
                sourceLabel = "",
                sanitized = sanitized,
                now = System.currentTimeMillis(),
            )
        runtime.validateConfiguration(updatedSubscription, current.testUrl, current.customRules)
        persistSubscriptionReplacement(
            current = current,
            subscription = updatedSubscription,
            reconcileActive = current.activeSubscriptionId == existing.id,
        )
        return updatedSubscription
    }

    private suspend fun subscriptionUpdateEndpoint(
        config: KiyoriNetworkProxyConfig,
    ): KiyoriProxyEndpoint? {
        if (KiyoriNetworkProxyPolicy.activeSubscription(config) == null) {
            proxyLog.info("订阅下载", "首次导入 bootstrap=SYSTEM；允许 Android 系统路由提供网络")
            return null
        }
        if (!shouldRunEmbeddedProxy(config)) return null
        val active = KiyoriNetworkProxyPolicy.validateEmbeddedStart(config)
        return ensureConfiguredRuntime(config, active)
    }

    private suspend fun fetchSubscription(
        config: KiyoriNetworkProxyConfig,
        rawUrl: String,
    ): SanitizedMihomoSubscription {
        val endpoint = subscriptionUpdateEndpoint(config)
        return subscriptionClient.fetchAndSanitize(
            rawUrl = rawUrl,
            proxyEndpoint = endpoint,
            useSystemProxy = endpoint == null && isSystemHttpProxyActive(),
        )
    }

    private fun buildImportedSubscription(
        existing: KiyoriProxySubscription?,
        id: String,
        displayName: String,
        sourceType: KiyoriSubscriptionSourceType,
        subscriptionUrl: String,
        sourceLabel: String,
        sanitized: SanitizedMihomoSubscription,
        now: Long,
    ): KiyoriProxySubscription {
        val selectedGroups =
            retainValidSelections(
                previous = existing?.selectedGroupItems.orEmpty(),
                summary = sanitized.summary,
            ).toMutableMap()
        if (
            MihomoConfigSanitizer.ROUTE_GROUP_NAME !in selectedGroups &&
                sanitized.summary.rootCandidates.isNotEmpty()
        ) {
            selectedGroups[MihomoConfigSanitizer.ROUTE_GROUP_NAME] =
                sanitized.summary.rootCandidates.first()
        }
        return KiyoriProxySubscription(
            id = id,
            displayName = displayName,
            sourceType = sourceType,
            subscriptionUrl = subscriptionUrl,
            sourceLabel = sourceLabel,
            sanitizedYaml = sanitized.yaml,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
            summary = sanitized.summary,
            usage = sanitized.usage,
            selectedGroupItems = selectedGroups,
            nodeTests = emptyList(),
            rules = sanitized.rules,
        )
    }

    private fun retainValidSelections(
        previous: Map<String, String>,
        summary: MihomoSubscriptionSummary,
    ): Map<String, String> {
        val validOptions =
            buildMap<String, Set<String>> {
                put(MihomoConfigSanitizer.ROUTE_GROUP_NAME, summary.rootCandidates.toSet())
                summary.groups.forEach { group -> put(group.name, group.options.toSet()) }
            }
        return previous.filter { (groupName, itemName) ->
            itemName in validOptions[groupName].orEmpty()
        }
    }

    private fun availableGroupOptions(
        subscription: KiyoriProxySubscription,
        groupName: String,
    ): Set<String> {
        val staticOptions =
            if (groupName == MihomoConfigSanitizer.ROUTE_GROUP_NAME) {
                subscription.summary.rootCandidates
            } else {
                subscription.summary.groups.firstOrNull { it.name == groupName }?.options.orEmpty()
            }
        val discoveredNodes =
            subscription.nodeTests.filter { result -> groupName in result.groupNames }
                .map(MihomoNodeTestResult::name)
        return (staticOptions + discoveredNodes).toSet()
    }

    private fun mergeSnapshot(
        previous: List<MihomoNodeTestResult>,
        snapshot: MihomoRuntimeSnapshot,
        observedAt: Long,
    ): List<MihomoNodeTestResult> {
        val previousByName = previous.associateBy(MihomoNodeTestResult::name)
        return snapshot.nodes.take(KiyoriNetworkProxyConfig.MAX_NODE_TEST_RESULTS).map { node ->
            val stored = previousByName[node.name]
            when {
                node.delayMillis != null ->
                    MihomoNodeTestResult(
                        name = node.name,
                        type = node.type,
                        groupNames = node.groupNames,
                        delayMillis = node.delayMillis,
                        status = MihomoNodeTestStatus.SUCCESS,
                        testedAtEpochMillis = observedAt,
                    )
                stored != null ->
                    stored.copy(type = node.type, groupNames = node.groupNames)
                else ->
                    MihomoNodeTestResult(
                        name = node.name,
                        type = node.type,
                        groupNames = node.groupNames,
                    )
            }
        }
    }

    private suspend fun persistNodeFailure(
        subscriptionId: String,
        nodeName: String,
        originalError: KiyoriNetworkException,
    ) {
        try {
            mutationMutex.withLock {
                val latest = currentConfig()
                val subscription = latest.subscriptions.firstOrNull { it.id == subscriptionId } ?: return@withLock
                if (subscription.nodeTests.none { result -> result.name == nodeName }) return@withLock
                val now = System.currentTimeMillis()
                val failed =
                    subscription.copy(
                        nodeTests =
                            subscription.nodeTests.map { result ->
                                if (result.name == nodeName) {
                                    result.copy(
                                        delayMillis = null,
                                        status = MihomoNodeTestStatus.FAILED,
                                        testedAtEpochMillis = now,
                                    )
                                } else {
                                    result
                                }
                            },
                    )
                persistSubscriptionReplacement(latest, failed, reconcileActive = false)
            }
        } catch (error: Exception) {
            proxyLog.error(
                "节点测速",
                "测速失败状态保存失败：$nodeName，原始错误=${originalError.code.name}，保存错误=${error::class.java.simpleName}",
            )
        }
    }

    private suspend fun persistSubscriptionReplacement(
        current: KiyoriNetworkProxyConfig,
        subscription: KiyoriProxySubscription,
        reconcileActive: Boolean,
    ): KiyoriNetworkProxyConfig {
        val updated = replaceSubscription(current, subscription)
        val persisted = persistConfig { updated }
        if (reconcileActive) reconcileSavedConfig(persisted)
        return persisted
    }

    private fun replaceSubscription(
        config: KiyoriNetworkProxyConfig,
        subscription: KiyoriProxySubscription,
    ): KiyoriNetworkProxyConfig =
        config.copy(
            subscriptions =
                config.subscriptions.map { existing ->
                    if (existing.id == subscription.id) subscription else existing
                },
        )

    private suspend fun persistConfig(
        transform: (KiyoriNetworkProxyConfig) -> KiyoriNetworkProxyConfig,
    ): KiyoriNetworkProxyConfig =
        withContext(Dispatchers.IO) { configStore.update(transform) }

    private suspend fun reconcileSavedConfig(config: KiyoriNetworkProxyConfig) {
        try {
            reconcileEnabledStateLocked(config)
        } catch (error: KiyoriNetworkSettingsAppliedException) {
            throw error
        } catch (error: KiyoriNetworkException) {
            throw KiyoriNetworkSettingsAppliedException(error)
        }
    }

    private fun requireUniqueUrl(
        config: KiyoriNetworkProxyConfig,
        rawUrl: String,
        excludedSubscriptionId: String?,
    ) {
        val normalizedUrl = rawUrl.trim()
        if (
            config.subscriptions.any { subscription ->
                subscription.id != excludedSubscriptionId &&
                    subscription.sourceType == KiyoriSubscriptionSourceType.URL &&
                    subscription.subscriptionUrl == normalizedUrl
            }
        ) {
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.SUBSCRIPTION_DUPLICATE,
                "The subscription URL already exists in the library.",
            )
        }
    }

    private fun normalizedDisplayName(requested: String, defaultName: String): String {
        val name = requested.trim().ifEmpty { defaultName.trim() }
        if (name.isBlank() || name.length > KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH) {
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.CONFIG_INVALID,
                "The subscription name must contain 1 to ${KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH} characters.",
            )
        }
        return name
    }

    private fun defaultDisplayNameForUrl(
        url: String,
        config: KiyoriNetworkProxyConfig,
    ): String {
        val host = URI(url).host.orEmpty().ifBlank { "Clash subscription" }
        return uniqueDisplayName(host, config)
    }

    private fun defaultDisplayNameForFile(
        sourceLabel: String,
        config: KiyoriNetworkProxyConfig,
    ): String {
        val base =
            sourceLabel.substringBeforeLast('.').trim()
                .ifBlank { "Local YAML" }
                .take(KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH)
        return uniqueDisplayName(base, config)
    }

    private fun uniqueDisplayName(
        base: String,
        config: KiyoriNetworkProxyConfig,
    ): String {
        val existing = config.subscriptions.mapTo(hashSetOf()) { it.displayName.lowercase() }
        if (base.lowercase() !in existing) return base
        for (suffix in 2..KiyoriNetworkProxyConfig.MAX_SUBSCRIPTIONS + 1) {
            val suffixText = " $suffix"
            val candidate =
                base.take(KiyoriNetworkProxyConfig.MAX_SUBSCRIPTION_NAME_LENGTH - suffixText.length) +
                    suffixText
            if (candidate.lowercase() !in existing) return candidate
        }
        throw KiyoriNetworkException(
            KiyoriNetworkErrorCode.CONFIG_INVALID,
            "A unique subscription name could not be generated.",
        )
    }

    private suspend fun setWebViewProxy(
        endpoint: KiyoriProxyEndpoint,
        proxyPrivateNetworks: Boolean,
    ) {
        // 代理可由 AI 或设置先启动；实际 WebView 出现后才安装覆盖，导航仍等待 readiness。
        if (!browserWebViewRuntimeReady) return
        val startedAt = System.currentTimeMillis()
        val bypassDomains =
            browserSiteProxyDisabledDomainsProvider
                ?.invoke()
                .orEmpty()
                .map { domain -> domain.trim().lowercase() }
                .filter(String::isNotBlank)
                .distinct()
                .sorted()
        val fingerprint =
            buildString {
                append(endpoint.host.trim().lowercase())
                append(':')
                append(endpoint.port)
                append('|')
                append(proxyPrivateNetworks)
                append('|')
                append(bypassDomains.joinToString(","))
            }
        if (appliedWebViewProxyFingerprint == fingerprint) {
            proxyLog.info(
                "WebView 代理",
                "复用已安装 processWideOverride=true endpointPort=${endpoint.port}",
            )
            return
        }
        proxyLog.info(
            "WebView 代理",
            "开始安装 processWideOverride=true endpointPort=${endpoint.port} " +
                "proxyPrivateNetworks=$proxyPrivateNetworks",
        )
        val proxyController =
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                ProxyController.getInstance()
            } else {
                throw KiyoriNetworkException(
                    KiyoriNetworkErrorCode.WEBVIEW_UNSUPPORTED,
                    "The installed Android WebView does not support proxy overrides.",
                )
            }
        val builder =
            ProxyConfig.Builder()
                .addProxyRule("http://${endpoint.host}:${endpoint.port}")
        kiyoriWebViewProxyBypassRules(proxyPrivateNetworks).forEach(builder::addBypassRule)
        bypassDomains.forEach { normalizedDomain ->
            builder.addBypassRule(normalizedDomain)
            builder.addBypassRule("*.$normalizedDomain")
        }
        val completed =
            withTimeoutOrNull(WEBVIEW_PROXY_OPERATION_TIMEOUT_MILLIS) {
                suspendCancellableCoroutine { continuation ->
                    proxyController.setProxyOverride(
                        builder.build(),
                        ContextCompat.getMainExecutor(appContext),
                    ) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
            }
        if (completed == null) {
            proxyLog.error(
                "WebView 代理",
                "安装超时 endpointPort=${endpoint.port} timeoutMs=$WEBVIEW_PROXY_OPERATION_TIMEOUT_MILLIS",
            )
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.WEBVIEW_UNSUPPORTED,
                "The installed Android WebView did not complete the proxy override operation.",
            )
        }
        appliedWebViewProxyFingerprint = fingerprint
        proxyLog.info(
            "WebView 代理",
            "安装完成 endpointPort=${endpoint.port} elapsedMs=${elapsedSince(startedAt)}",
        )
    }

    private suspend fun clearWebViewProxy() {
        if (!browserWebViewRuntimeReady) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        val proxyController = ProxyController.getInstance()
        val startedAt = System.currentTimeMillis()
        val completed =
            withTimeoutOrNull(WEBVIEW_PROXY_OPERATION_TIMEOUT_MILLIS) {
                suspendCancellableCoroutine { continuation ->
                    proxyController.clearProxyOverride(
                        ContextCompat.getMainExecutor(appContext),
                    ) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
            }
        if (completed == null) {
            proxyLog.error(
                "WebView 代理",
                "清理超时 timeoutMs=$WEBVIEW_PROXY_OPERATION_TIMEOUT_MILLIS",
            )
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.WEBVIEW_UNSUPPORTED,
                "The installed Android WebView did not complete the proxy clear operation.",
            )
        }
        appliedWebViewProxyFingerprint = null
        proxyLog.info("WebView 代理", "清理完成 elapsedMs=${elapsedSince(startedAt)}")
    }

    private fun installFailureMapping(
        builder: OkHttpClient.Builder,
        route: KiyoriNetworkRoute,
        module: KiyoriNetworkModule,
    ) {
        builder.addInterceptor { chain ->
            val startedAt = System.currentTimeMillis()
            try {
                chain.proceed(chain.request())
            } catch (error: KiyoriNetworkException) {
                throw error
            } catch (error: IOException) {
                val callCancelled = chain.call().isCanceled()
                logConnectionFailure(
                    module = module,
                    route = routeLabel(route),
                    request = chain.request(),
                    startedAtEpochMillis = startedAt,
                    error = error,
                    callCancelled = callCancelled,
                )
                // 取消属于调用者生命周期，必须保留原 IOException；不能被包装成代理故障。
                if (isCancelledNetworkRequest(callCancelled, error)) throw error
                throw mapInterceptorFailure(route = route, module = module, error = error)
            }
        }
    }

    internal fun mapInterceptorFailure(
        route: KiyoriNetworkRoute,
        module: KiyoriNetworkModule,
        error: IOException,
    ): KiyoriNetworkException {
        val proxyRoute = route is KiyoriNetworkRoute.EmbeddedProxy
        val moduleLabel = module.name.lowercase()
        val detail =
            error.message
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { "${error::class.java.simpleName}: $it" }
                ?: error::class.java.simpleName
        // HTTP/2 StreamResetException（如 REFUSED_STREAM）与 ProtocolException 发生在代理隧道已建立之后，
        // 属于远端流协议重置/拒绝，而非本地代理连接失败；准确分类便于上层工具与诊断定位根因。
        val isPostConnectProtocolReset =
            error is okhttp3.internal.http2.StreamResetException ||
                error is java.net.ProtocolException
        if (isPostConnectProtocolReset) {
            return KiyoriNetworkException(
                KiyoriNetworkErrorCode.HTTP_FAILED,
                if (proxyRoute) {
                    "The $moduleLabel request stream failed over Kiyori Mihomo ($detail)."
                } else {
                    "The $moduleLabel direct request stream failed ($detail)."
                },
                error,
            )
        }
        return KiyoriNetworkException(
            if (proxyRoute) {
                KiyoriNetworkErrorCode.PROXY_CONNECT_FAILED
            } else {
                KiyoriNetworkErrorCode.HTTP_FAILED
            },
            if (proxyRoute) {
                "The $moduleLabel request could not connect through Kiyori Mihomo ($detail)."
            } else {
                "The $moduleLabel direct request could not connect ($detail)."
            },
            error,
        )
    }

    private fun installDynamicFailureLogging(
        builder: OkHttpClient.Builder,
        module: KiyoriNetworkModule,
    ) {
        builder.addInterceptor { chain ->
            val startedAt = System.currentTimeMillis()
            val routeAtStart = currentDiagnosticRoute(module)
            try {
                chain.proceed(chain.request()).observeBodyFailure { error ->
                    logConnectionFailure(
                        module = module,
                        route = routeAtStart,
                        request = chain.request(),
                        startedAtEpochMillis = startedAt,
                        error = error,
                        callCancelled = chain.call().isCanceled(),
                        failureStage = "RESPONSE_BODY",
                    )
                }
            } catch (error: IOException) {
                logConnectionFailure(
                    module = module,
                    route = routeAtStart,
                    request = chain.request(),
                    startedAtEpochMillis = startedAt,
                    error = error,
                    callCancelled = chain.call().isCanceled(),
                )
                throw error
            }
        }
    }

    private fun logConnectionFailure(
        module: KiyoriNetworkModule,
        route: String,
        request: Request,
        startedAtEpochMillis: Long,
        error: IOException,
        callCancelled: Boolean,
        failureStage: String = "REQUEST_OR_HEADERS",
    ) {
        val state = runtimeState.value
        val message =
            "${if (isCancelledNetworkRequest(callCancelled, error)) "请求已取消" else "连接失败"} module=${module.name} route=$route method=${request.method} " +
                "url=${request.url} type=${error::class.java.simpleName} " +
                "callCancelled=$callCancelled runtimePhase=${state.phase} " +
                "failureStage=$failureStage " +
                "runtimeGeneration=${state.runtimeGeneration ?: "none"} " +
                "endpointPort=${state.mixedPort ?: "none"} " +
                "controllerHealthy=${state.controllerHealthy ?: "unknown"} " +
                "mixedPortListening=${state.mixedPortListening ?: "unknown"} " +
                "elapsedMs=${elapsedSince(startedAtEpochMillis)} " +
                "message=${error.message.orEmpty()}"
        proxyLog.requestFailure(callCancelled, error, message)
    }

    private fun currentDiagnosticRoute(module: KiyoriNetworkModule): String {
        val config = runCatching { currentConfig() }.getOrNull() ?: return "UNKNOWN"
        val externalRoute = mutableExternalNetworkRouteState.value
        if (externalRoute.isActiveForApp) return externalRoute.routeLabel
        return when (KiyoriNetworkProxyPolicy.effectiveMode(config, module)) {
            KiyoriNetworkConnectionMode.DIRECT -> "DIRECT"
            KiyoriNetworkConnectionMode.RULE -> "RULE"
            KiyoriNetworkConnectionMode.GLOBAL,
            KiyoriNetworkConnectionMode.PROXY,
            -> "PROXY"
        }
    }

    private fun normalizeCustomRulePattern(
        pattern: String,
        type: KiyoriNetworkRuleType,
    ): String {
        val normalized = pattern.trim()
        return when (type) {
            KiyoriNetworkRuleType.DOMAIN,
            KiyoriNetworkRuleType.DOMAIN_KEYWORD,
            -> normalized.lowercase()
            KiyoriNetworkRuleType.DOMAIN_SUFFIX ->
                normalized.lowercase().removePrefix("*.").removePrefix(".")
            else -> normalized
        }
    }

    private fun requireSelfContainedCustomRule(
        pattern: String,
        type: KiyoriNetworkRuleType,
    ) {
        if (isMihomoRuleExternalDataDependent(type, pattern)) {
            throw KiyoriNetworkException(
                KiyoriNetworkErrorCode.CONFIG_INVALID,
                "The selected custom rule type requires external GeoIP, GeoSite, ASN, or rule-provider data.",
            )
        }
    }

    private fun routeLabel(route: KiyoriNetworkRoute): String =
        when (route) {
            KiyoriNetworkRoute.Direct -> "DIRECT"
            KiyoriNetworkRoute.EmbeddedProxy -> "PROXY"
        }

    private fun elapsedSince(startedAtEpochMillis: Long): Long =
        (System.currentTimeMillis() - startedAtEpochMillis).coerceAtLeast(0L)
}

fun OkHttpClient.Builder.applyKiyoriNetworkProxy(
    module: KiyoriNetworkModule,
): OkHttpClient.Builder =
    if (ApplicationContextAccess.isInstalled()) {
        KiyoriNetworkProxyManager.getInstance(ApplicationContextAccess.current)
            .applyDynamicRoute(this, module)
    } else {
        // JVM tests and library-only hosts have no Android Application lifecycle. Production
        // callers install the process context before constructing network clients.
        this
    }

internal class DynamicKiyoriProxySelector(
    private val manager: KiyoriNetworkProxyManager,
    private val module: KiyoriNetworkModule,
    private val recordLog: Boolean = true,
) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> =
        runBlocking(Dispatchers.IO) { manager.selectProxyForRequest(module, uri, recordLog = recordLog) }

    override fun connectFailed(uri: URI?, socketAddress: SocketAddress?, error: IOException?) {
        manager.notifySystemProxyConnectFailed(uri, socketAddress, error)
    }
}

internal class KiyoriSystemProxySelector(
    private val platformSelector: () -> ProxySelector? = { ProxySelector.getDefault() },
) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> {
        if (uri == null) return listOf(Proxy.NO_PROXY)
        val selector =
            platformSelector()
                ?: throw IllegalStateException("Android system ProxySelector is unavailable.")
        return selector.select(uri).also { candidates ->
            check(candidates.isNotEmpty()) { "Android system ProxySelector returned no routes." }
        }
    }

    override fun connectFailed(uri: URI?, socketAddress: SocketAddress?, error: IOException?) {
        if (uri != null) platformSelector()?.connectFailed(uri, socketAddress, error)
    }
}

internal fun sharesBrowserSiteProxyRules(module: KiyoriNetworkModule): Boolean =
    module == KiyoriNetworkModule.BROWSER || module == KiyoriNetworkModule.PLAYER

internal class ScopedKiyoriProxySelector(
    private val proxy: Proxy,
    private val proxyPrivateNetworks: Boolean,
    private val browserSiteProxyDisabled: (String) -> Boolean = { false },
    private val useSystemProxy: Boolean = false,
    private val systemProxySelector: ProxySelector = KiyoriSystemProxySelector(),
) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> {
        val host = uri?.host?.trim()?.lowercase().orEmpty()
        if (host.isEmpty() || shouldBypassKiyoriProxy(host, proxyPrivateNetworks)) {
            return listOf(Proxy.NO_PROXY)
        }
        if (useSystemProxy) return systemProxySelector.select(uri)
        if (browserSiteProxyDisabled(host)) return listOf(Proxy.NO_PROXY)
        return listOf(proxy)
    }

    override fun connectFailed(uri: URI?, socketAddress: SocketAddress?, error: IOException?) {
        if (useSystemProxy) systemProxySelector.connectFailed(uri, socketAddress, error)
    }
}

internal fun shouldBypassKiyoriProxy(
    rawHost: String,
    proxyPrivateNetworks: Boolean,
): Boolean {
    val host = rawHost.removePrefix("[").removeSuffix("]").lowercase()
    if (host == "localhost" || host.endsWith(".localhost")) return true
    val address = parseNumericAddress(host) ?: return false
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isMulticastAddress) {
        return true
    }
    if (proxyPrivateNetworks) return false
    if (address.isSiteLocalAddress || address.isLinkLocalAddress) return true
    return address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc
}

internal fun kiyoriWebViewProxyBypassRules(proxyPrivateNetworks: Boolean): List<String> = buildList {
    addAll(listOf("localhost", "*.localhost", "127.0.0.0/8", "[::1]", "0.0.0.0", "[::]", "224.0.0.0/4", "ff00::/8"))
    if (!proxyPrivateNetworks) addAll(listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "fe80::/10", "fc00::/7", "fec0::/10"))
}

private fun parseNumericAddress(host: String): InetAddress? {
    val couldBeNumeric = ':' in host || host.all { character -> character.isDigit() || character == '.' }
    if (!couldBeNumeric) return null
    return runCatching { InetAddress.getByName(host) }.getOrNull()
}

private fun KiyoriProxyEndpoint.toJavaProxy(): Proxy =
    Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))
