package com.kiyori.integration.ai.accounts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import com.kiyori.engine.ipc.IAntigravityEvents
import com.kiyori.engine.ipc.IAntigravityRuntime
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import com.kiyori.platform.engines.HostRuntimeProxyRelay
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class AntigravityOverview(
    val report: Report = Report(),
    val component: String = "待检查",
    val route: String = "尚未建立网络中继",
    val failure: String? = null,
    val canCheckComponent: Boolean = false,
    val bindingDetail: String? = null,
) {
    val connected get() = !report.busy && failure == null && report[Step.LOGIN].result == Result.PASSED
    val failed get() = failure != null || report.checks.values.any { it.result == Result.FAILED }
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
        bindingDetail?.let { appendLine(it) }
        appendLine(route)
        failure?.let { appendLine(it) }
        for (step in Step.entries) {
            val check = report[step]
            appendLine("${step.label} · ${check.result.label}  ${check.detail}")
        }
    }.trim()
}

/** 稳定持有一次登录的 Binder 与中继，切换浏览器、页面离开或重组均不重发授权。 */
internal class AntigravityAccountOwner private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state = MutableStateFlow(AntigravityOverview())
    val overview = state.asStateFlow()
    private var active: Connection? = null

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
                    state.value = state.value.copy(
                        report = report, route = relay?.observation ?: state.value.route,
                    )
                    if (!report.busy) done.complete(Unit)
                }
            }
        }

        fun fail(reason: String, checkComponent: Boolean = false) {
            if (active !== this || done.isCompleted) return
            state.value = state.value.copy(
                report = state.value.report.copy(busy = false, url = null),
                canCheckComponent = checkComponent,
                failure = reason, route = relay?.observation ?: state.value.route,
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
        val link = Connection()
        active = link
        state.value = AntigravityOverview(report = Report(busy = true), component = "正在检查组件")
        link.job = scope.launch {
            var installed = AntigravityInstallation()
            try {
                installed = withContext(Dispatchers.IO) { link.binding.inspect() }
                installed.issue?.let { return@launch link.fail(it) }
                val local = if (localChecked) "组件内自检通过" else "未执行组件内自检"
                state.value = state.value.copy(
                    component = "安装、签名和绑定权限已验证",
                    bindingDetail = "$local · stopped=${installed.stopped}",
                )
                if (!link.binding.bind(link)) {
                    val after = withContext(Dispatchers.IO) { link.binding.inspect() }
                    state.value = state.value.copy(
                        bindingDetail = "$local · BIND_RETURNED_FALSE · stopped=${installed.stopped}→${after.stopped}",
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
        }
    }

    fun openComponentCheck(launch: (Intent) -> Unit) {
        if (active != null || !state.value.canCheckComponent) return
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
