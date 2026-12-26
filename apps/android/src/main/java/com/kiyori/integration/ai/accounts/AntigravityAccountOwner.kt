package com.kiyori.integration.ai.accounts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.AttemptState
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.accounts.ProviderConnectionOverview
import com.kiyori.engine.ipc.IAntigravityEvents
import com.kiyori.engine.ipc.IAntigravityRuntime
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogSnapshot
import com.kiyori.engine.ipc.antigravity.AntigravityQuota
import com.kiyori.engine.ipc.antigravity.Check
import com.kiyori.engine.ipc.antigravity.LoginInput
import com.kiyori.engine.ipc.antigravity.Operation
import com.kiyori.engine.ipc.antigravity.Report
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.engine.ipc.antigravity.Step
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import com.kiyori.platform.engines.ProxyRelayObservation
import com.kiyori.platform.engines.antigravity.AntigravityRuntimeConnector
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.stateIn

internal data class AntigravityOverview(
    val report: Report = Report(),
    val component: String = "待检查",
    val route: String = "尚未建立网络中继",
    val proxyObservation: ProxyRelayObservation = ProxyRelayObservation(),
    val failure: String? = null,
    val canCheckComponent: Boolean = false,
    val bindingDetail: String? = null,
    val checkedAtMillis: Long? = null,
    val sessionServiceSupported: Boolean = false,
    val installationId: String? = null,
    val cliVersion: String? = null,
    val registrationId: String? = null,
    val grantEpoch: Long = 0L,
    val catalogLoading: Boolean = false,
    val catalog: AntigravityCatalogSnapshot? = null,
    val catalogError: String? = null,
) {
    val connected get() = !report.busy && failure == null && report[Step.LOGIN].result == Result.PASSED
    val failed get() = failure != null || report.checks.values.any { it.result == Result.FAILED }
    val hasValidSessionIdentity get() = connected && sessionServiceSupported && !registrationId.isNullOrBlank() && grantEpoch > 0L
    val hasUsableCatalog get() = hasValidSessionIdentity && catalog != null && catalog.models.isNotEmpty()
    val summary get() = when {
        report.url != null -> "等待授权"
        report.busy -> "验证中"
        connected -> "已登录"
        failure != null -> "连接失败"
        failed -> "待复查"
        report.canLogin -> "未登录"
        else -> component
    }

    fun diagnostic(): String = buildString {
        appendLine("Antigravity · $component")
        cliVersion?.let { appendLine("CLI 版本 · $it") }
        appendLine("会话服务 · ${if (sessionServiceSupported) "已支持" else "仅账号检查"}")
        bindingDetail?.let { appendLine(it) }
        appendLine("网络中继 · ${proxyObservation.statusBadge} · $route")
        proxyObservation.formatDetailLines().forEach { appendLine("  $it") }
        failure?.let { appendLine(it) }
        catalogError?.let { appendLine("目录读取 · $it") }
        catalog?.let {
            appendLine("模型目录 · ${it.models.size} 个模型 · load=${it.loadSessionSupported} · resume=${it.resumeSessionSupported}")
        }
        for (step in Step.entries) {
            val check = report[step]
            appendLine("${step.label} · ${check.result.label}  ${check.detail}")
        }
    }.trim()

    fun toProviderConnectionOverview(): ProviderConnectionOverview {
        val regId = registrationId?.takeIf { it.isNotBlank() }
        val registration = if (regId != null && grantEpoch > 0L && connected) {
            ConnectionRegistrationSummary(
                connectionId = ConnectionId(regId),
                provider = ConnectionProvider.ANTIGRAVITY,
                displayLabel = "Google 账号",
                maskedIdentity = null,
                workspaceLabel = "本机 Antigravity",
                identity = IdentityState.VERIFIED,
                grant = if (sessionServiceSupported) GrantState.GRANTED else GrantState.IDENTITY_ONLY,
                grantedScopes = if (sessionServiceSupported) setOf("acp_text") else emptySet(),
                health = when {
                    !sessionServiceSupported -> HealthState.HOST_MISSING
                    catalogError != null && catalog == null -> HealthState.OFFLINE
                    else -> HealthState.READY
                },
                grantEpoch = grantEpoch,
                lastVerifiedAtMillis = checkedAtMillis,
                isActive = true,
            )
        } else {
            null
        }
        val attempt = when {
            report.url != null -> AttemptState.WAITING_BROWSER
            report.busy -> AttemptState.VERIFYING
            failure != null -> AttemptState.ERROR
            else -> AttemptState.IDLE
        }
        val health = when {
            connected && sessionServiceSupported -> HealthState.READY
            connected && !sessionServiceSupported -> HealthState.HOST_MISSING
            failure != null -> HealthState.OFFLINE
            else -> HealthState.UNKNOWN
        }
        return ProviderConnectionOverview(
            provider = ConnectionProvider.ANTIGRAVITY,
            registrations = listOfNotNull(registration),
            activeConnectionId = registration?.connectionId,
            attempt = attempt,
            health = health,
            hostAvailable = sessionServiceSupported,
        )
    }

    fun toAccountModelCatalog(connectionId: ConnectionId): AccountModelCatalog? {
        val cat = catalog ?: return null
        if (cat.registrationId != connectionId.value || cat.grantEpoch != grantEpoch) return null
        return AccountModelCatalog(
            connectionId = connectionId,
            grantEpoch = cat.grantEpoch,
            catalogVersion = "${cat.cliVersion}:${cat.observedAtMillis}",
            fetchedAtMillis = cat.observedAtMillis,
            models = cat.models.map { m ->
                AccountModelEntry(
                    slug = m.value,
                    displayName = m.displayName,
                    serverOrder = m.serverOrder,
                    supportedEfforts = cat.levelsFor(m.value).map { it.value },
                    supportsTools = cat.supportsHttpMcp,
                    supportsVision = false,
                    supportsWebSearch = true,
                    visionDeclared = true,
                    searchDeclared = true,
                )
            },
        )
    }
}

/** 稳定持有一次登录的 Binder 与中继，切换浏览器、页面离开或重组均不重发授权。 */
internal class AntigravityAccountOwner private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state = MutableStateFlow(AntigravityOverview())
    val overview = state.asStateFlow()
    val connector = AntigravityRuntimeConnector(app)
    val runtimeLock = kotlinx.coroutines.sync.Mutex()
    var releaseIdle: () -> Unit = {}

    data class QuotaSnapshot(
        val registration: String, val epoch: Long,
        val rows: List<AntigravityQuota>,
        val observedAt: java.time.Instant = java.time.Instant.now(),
    )
    // Usage must not close a parked ACP channel or block prompt dispatch on a network read.
    private val quotaLock = kotlinx.coroutines.sync.Mutex()
    private val quota = MutableStateFlow<QuotaSnapshot?>(null)
    val lastQuota = quota.asStateFlow()

    suspend fun readQuota(registration: String, epoch: Long, force: Boolean) = withContext(Dispatchers.IO) {
        val requestedAt = java.time.Instant.now()
        fun matches() = overview.value.let {
            it.hasValidSessionIdentity && !it.catalogLoading && it.registrationId == registration && it.grantEpoch == epoch
        }
        quotaLock.withLock {
            check(matches()) { "IDENTITY_EPOCH_MISMATCH" }
            quota.value?.takeIf {
                it.registration == registration && it.epoch == epoch &&
                    (it.observedAt >= requestedAt || (!force &&
                        System.currentTimeMillis() - it.observedAt.toEpochMilli() in 0L until 60_000L))
            }?.let { return@withLock it }
            val rows = connector.readQuota(registration, epoch)
            check(matches()) { "IDENTITY_EPOCH_MISMATCH" }
            QuotaSnapshot(registration, epoch, rows).also { quota.value = it }
        }
    }
    private val catalogGeneration = AtomicLong(0L)
    private var active: Connection? = null
    private var catalogJob: Job? = null

    @Volatile
    var onIdentityRevoked: ((ConnectionId) -> Unit)? = null

    val connectionOverview: StateFlow<ProviderConnectionOverview> = state
        .map { it.toProviderConnectionOverview() }
        .stateIn(scope, SharingStarted.Eagerly, state.value.toProviderConnectionOverview())

    fun cachedAccountModelCatalog(connectionId: ConnectionId): AccountModelCatalog? =
        state.value.toAccountModelCatalog(connectionId)

    private inner class Connection : ServiceConnection {
        val binding = AntigravityBinding(app)
        val service = CompletableDeferred<IAntigravityRuntime>()
        val done = CompletableDeferred<Unit>()
        var runtime: IAntigravityRuntime? = null
        var relay: HostRuntimeProxyRelay? = null
        var submitting = false
        var job: Job? = null

        val events = object : IAntigravityEvents.Stub() {
            override fun onReport(data: Bundle) {
                scope.launch {
                    if (active !== this@Connection || done.isCompleted) return@launch
                    val report = runCatching { Report.decode(data) }.getOrElse {
                        fail("组件返回了无效状态，请检查配套版本")
                        return@launch
                    }
                    val obs = relay?.structuredObservation ?: state.value.proxyObservation
                    state.value = state.value.copy(
                        report = report,
                        proxyObservation = obs,
                        route = obs.formatSummary(),
                        checkedAtMillis = if (!report.busy) System.currentTimeMillis() else state.value.checkedAtMillis,
                    )
                    if (!report.busy) done.complete(Unit)
                }
            }
        }

        fun fail(reason: String, checkComponent: Boolean = false) {
            if (active !== this || done.isCompleted) return
            val obs = relay?.structuredObservation ?: state.value.proxyObservation
            state.value = state.value.copy(
                report = state.value.report.copy(busy = false, url = null),
                canCheckComponent = checkComponent,
                failure = reason,
                proxyObservation = obs,
                route = obs.formatSummary(),
                checkedAtMillis = System.currentTimeMillis(),
            )
            done.complete(Unit)
            if (!service.isCompleted) service.completeExceptionally(RemoteException())
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (active !== this || done.isCompleted) return
            if (name != binding.component) return fail("组件身份不匹配")
            service.complete(IAntigravityRuntime.Stub.asInterface(binder))
        }
        override fun onNullBinding(name: ComponentName) = fail("组件未提供账号服务")
        override fun onBindingDied(name: ComponentName) = fail("组件已更新，请重新检查")
        override fun onServiceDisconnected(name: ComponentName) = fail("组件连接中断，请重新检查登录状态")
    }

    fun start(op: Operation, localChecked: Boolean = false) {
        if (active != null) return
        if (op == Operation.LOGOUT || op == Operation.LOGIN) quota.value = null
        catalogJob?.cancel()
        catalogGeneration.incrementAndGet()
        val prevRegId = state.value.registrationId
        val link = Connection()
        active = link
        state.value = state.value.copy(
            report = Report(busy = true),
            component = "正在检查组件",
            failure = null,
            canCheckComponent = false,
            catalogLoading = false,
            catalogError = null,
            catalog = if (op == Operation.LOGOUT) null else state.value.catalog,
        )
        link.job = scope.launch {
            var installed = AntigravityInstallation()
            try {
                installed = withContext(Dispatchers.IO) {
                    quotaLock.withLock { runtimeLock.withLock { releaseIdle() } }
                    link.binding.inspect()
                }
                installed.issue?.let {
                    state.value = state.value.copy(sessionServiceSupported = false, catalog = null)
                    return@launch link.fail(it)
                }
                val local = if (localChecked) "组件内自检通过" else "未执行组件内自检"
                state.value = state.value.copy(
                    component = "安装、签名和绑定权限已验证",
                    bindingDetail = "$local · stopped=${installed.stopped} · session=${installed.supportsSession}",
                    sessionServiceSupported = installed.supportsSession,
                )
                if (!link.binding.bind(link)) {
                    val after = withContext(Dispatchers.IO) { link.binding.inspect() }
                    state.value = state.value.copy(
                        bindingDetail = "$local · BIND_RETURNED_FALSE · stopped=${installed.stopped}→${after.stopped}",
                        sessionServiceSupported = after.supportsSession,
                    )
                    val reason = after.issue ?: when {
                        !after.supportsCheck -> "系统未接受绑定，请更新配套 APK 以使用组件自检"
                        localChecked -> "组件内自检通过，系统仍未接受跨应用绑定。请检查系统是否允许 Kiyori 关联启动配套组件。"
                        after.stopped -> "配套组件处于停止状态，请先启动组件并复查"
                        else -> "系统未接受跨应用绑定，请启动组件并复查"
                    }
                    return@launch link.fail(reason, after.supportsCheck)
                }
                val api = withTimeout(20_000) { link.service.await() }
                link.runtime = api
                state.value = state.value.copy(component = "签名和服务连接已验证")
                withTimeout(20 * 60_000L) {
                    val accepted = withContext(Dispatchers.IO) {
                        val relay = HostRuntimeProxyRelay.forAntigravity(app)
                        link.relay = relay
                        api.start(op.name, relay.port, relay.secret, link.events)
                    }
                    if (!accepted) link.fail("组件正在处理其他操作，请稍后重新检查")
                    link.done.await()
                }
            } catch (e: TimeoutCancellationException) {
                if (link.runtime == null) link.fail("系统已接受绑定，等待服务连接超时", installed.supportsCheck)
                else link.fail("账号操作超时，请重新检查")
            } catch (e: CancellationException) {
                link.fail("已取消，重新检查可确认登录状态")
                throw e
            } catch (_: SecurityException) {
                link.fail(if (link.runtime == null) "系统拒绝绑定，请核对组件签名权限" else "组件拒绝了宿主身份校验")
            } catch (e: Exception) {
                link.fail("无法连接账号服务 · ${e.javaClass.simpleName}")
            } finally {
                link.binding.release()
                link.relay?.close()
                if (active === link) active = null
            }

            // Post-operation synchronization: revoke old links on logout/auth-loss, or fetch real
            // session identity & catalog when signed in on a session-capable companion APK.
            val current = state.value
            if (op == Operation.LOGOUT || !current.connected) {
                state.value = current.copy(
                    catalog = null,
                    catalogError = null,
                    registrationId = if (op == Operation.LOGOUT) null else current.registrationId,
                    grantEpoch = if (op == Operation.LOGOUT) 0L else current.grantEpoch,
                )
                if (!prevRegId.isNullOrBlank()) {
                    runCatching { onIdentityRevoked?.invoke(ConnectionId(prevRegId)) }
                }
            } else if (current.sessionServiceSupported) {
                refreshCatalog(forceRefresh = op == Operation.LOGIN || current.catalog == null)
            }
        }
    }

    fun refreshCatalog(forceRefresh: Boolean = true) {
        if (active != null) return
        val cur = state.value
        val now = System.currentTimeMillis()
        if (!forceRefresh &&
            cur.hasUsableCatalog &&
            cur.catalog != null &&
            !cur.catalog.isExpired(now)
        ) {
            return
        }
        val gen = catalogGeneration.incrementAndGet()
        catalogJob?.cancel()
        catalogJob = scope.launch {
            val installed = withContext(Dispatchers.IO) { connector.inspectInstallation() }
            if (catalogGeneration.get() != gen) return@launch
            if (installed.issue != null) {
                state.value = state.value.copy(
                    sessionServiceSupported = false,
                    catalogLoading = false,
                    catalog = null,
                    catalogError = installed.issue,
                )
                return@launch
            }
            if (!installed.supportsSession) {
                state.value = state.value.copy(
                    sessionServiceSupported = false,
                    catalogLoading = false,
                    catalog = null,
                    catalogError = null,
                )
                return@launch
            }
            state.value = state.value.copy(
                sessionServiceSupported = true,
                catalogLoading = true,
                catalogError = null,
            )
            val outcome = withContext(Dispatchers.IO) {
                quotaLock.withLock {
                    runtimeLock.withLock {
                        releaseIdle()
                        connector.probeCatalog()
                    }
                }
            }
            if (catalogGeneration.get() != gen) return@launch
            outcome.fold(
                onSuccess = { res ->
                    val hello = res.hello
                    val obs = if (res.proxyObservation.hasSuccess || res.proxyObservation.hasFailure) {
                        res.proxyObservation
                    } else {
                        state.value.proxyObservation
                    }
                    val prevReg = state.value.registrationId
                    val prevEpoch = state.value.grantEpoch
                    if (res.errorCode == "AUTH_REQUIRED") {
                        state.value = state.value.copy(
                            report = state.value.report.copy(
                                checks = state.value.report.checks + (Step.LOGIN to Check(Result.ACTION, "登录已失效，请重新授权")),
                            ),
                            catalogLoading = false,
                            catalog = null,
                            catalogError = "Google 登录已失效，请重新授权",
                            installationId = hello.installationId,
                            cliVersion = hello.cliVersion,
                            registrationId = hello.registrationId,
                            grantEpoch = hello.grantEpoch,
                            proxyObservation = obs,
                            route = obs.formatSummary(),
                        )
                        if (!prevReg.isNullOrBlank()) {
                            runCatching { onIdentityRevoked?.invoke(ConnectionId(prevReg)) }
                        }
                        return@fold
                    }
                    if (!prevReg.isNullOrBlank() && (prevReg != hello.registrationId || prevEpoch != hello.grantEpoch)) {
                        runCatching { onIdentityRevoked?.invoke(ConnectionId(prevReg)) }
                    }
                    val errorMsg = when (res.errorCode) {
                        null -> null
                        "RUNTIME_BUSY" -> "组件正在执行其他任务，请稍后刷新"
                        "BINARY_NOT_BUNDLED" -> "配套组件缺少可执行程序"
                        else -> "未能读取模型目录（${res.errorCode}）"
                    }
                    state.value = state.value.copy(
                        catalogLoading = false,
                        catalog = res.snapshot ?: state.value.catalog?.takeIf {
                            it.registrationId == hello.registrationId && it.grantEpoch == hello.grantEpoch
                        },
                        catalogError = errorMsg,
                        installationId = hello.installationId,
                        cliVersion = hello.cliVersion,
                        registrationId = hello.registrationId.takeIf { it.isNotBlank() },
                        grantEpoch = hello.grantEpoch,
                        proxyObservation = obs,
                        route = obs.formatSummary(),
                        checkedAtMillis = System.currentTimeMillis(),
                        // When catalog probe succeeds directly (e.g., cold launch from chat model picker),
                        // reflect verified sign-in honestly so user doesn't have to re-run account check.
                        report = if (res.snapshot != null && state.value.report[Step.LOGIN].result == Result.PENDING) {
                            Report(
                                checks = mapOf(
                                    Step.NATIVE to Check(Result.PASSED, "官方 CLI ${hello.cliVersion} · arm64-v8a"),
                                    Step.ACP to Check(Result.PASSED, "ACP v1 · 标准输入输出"),
                                    Step.LOGIN to Check(Result.PASSED, "登录状态有效 · 已读取模型目录"),
                                    Step.PERSISTENCE to Check(Result.ACTION, "可在账号页查看冷启动复查状态"),
                                ),
                                busy = false,
                            )
                        } else {
                            state.value.report
                        },
                        component = if (res.snapshot != null) "签名和服务连接已验证" else state.value.component,
                    )
                },
                onFailure = { err ->
                    state.value = state.value.copy(
                        catalogLoading = false,
                        catalogError = when (err.message) {
                            "ANTIGRAVITY_SESSION_UNSUPPORTED" -> null
                            "ANTIGRAVITY_BIND_FAILED" -> "无法连接 Antigravity 会话服务，请前往账号页检查组件"
                            else -> "读取模型目录失败，请稍后重试"
                        },
                    )
                },
            )
        }
    }

    fun openComponentCheck(forceAllowWhenInstalled: Boolean = false, launch: (Intent) -> Unit) {
        if (active != null) return
        if (!forceAllowWhenInstalled && !state.value.canCheckComponent) return
        val intent = runCatching { AntigravityBinding(app).checkIntent() }.getOrNull()
        if (intent == null || runCatching { launch(intent) }.isFailure) {
            state.value = state.value.copy(failure = "无法打开组件自检，请检查配套版本和启动权限")
        }
    }

    fun componentChecked(success: Boolean) {
        if (active != null) return
        // 自检结果不能替代跨应用连接，也绝不能自动执行上次的登录或退出。
        if (success) start(Operation.CHECK, localChecked = true)
        else state.value = state.value.copy(failure = "组件内服务未能连接，请检查配套版本及启用状态")
    }

    fun submit(code: String) {
        val link = active ?: return
        val api = link.runtime ?: return
        if (link.submitting || state.value.report.url == null || !LoginInput.validCode(code)) return
        link.submitting = true
        state.value = state.value.copy(report = state.value.report.copy(url = null))
        scope.launch {
            val accepted = withContext(Dispatchers.IO) {
                runCatching { api.submit(link.events, code) }.getOrDefault(false)
            }
            if (!accepted) link.fail("授权已过期或连接中断，请重新检查。授权码不会自动重发。")
        }
    }

    fun cancel() {
        val link = active ?: return
        if (link.done.isCompleted) return
        link.job?.cancel()
        scope.launch(Dispatchers.IO) { runCatching { link.runtime?.cancel(link.events) } }
    }

    companion object {
        @Volatile private var instance: AntigravityAccountOwner? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: AntigravityAccountOwner(context.applicationContext).also { instance = it }
        }
    }
}
