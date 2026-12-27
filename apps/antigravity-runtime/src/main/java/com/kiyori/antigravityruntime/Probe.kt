package com.kiyori.antigravityruntime

import com.kiyori.platform.engines.acp.AcpRpcErrorException
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.engine.ipc.antigravity.Result
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

internal class Probe(
    private val cli: Cli,
    private val version: String,
    private val processId: String,
    private val marker: File,
    private val identityStore: AntigravityIdentityStore? = null,
) {
    suspend fun check(publish: (Report) -> Unit, logout: Boolean = false, login: (suspend (String) -> String)? = null) {
        var report = Report(busy = true)
        var step = Step.NATIVE
        var phase = ""
        var performedFreshLogin = false
        fun record(result: Result, detail: String) {
            report = report.copy(checks = report.checks + (step to Check(result, detail)), url = null)
            publish(report)
        }
        fun begin(next: Step, detail: String) {
            phase = detail
            step = next
            record(Result.RUNNING, detail)
        }
        try {
            begin(Step.NATIVE, "启动 Android ARM64 程序")
            cli.version()
            record(Result.PASSED, "官方 CLI $version · arm64-v8a")
            begin(Step.ACP, "等待 initialize 响应")
            val handshake = cli.handshake(requireSession = false)
            val shell = handshake.bashStatus?.let { " · ${it.label}" }.orEmpty()
            record(Result.PASSED, "ACP v1 · 标准输入输出$shell")
            begin(Step.LOGIN, "查询官方登录状态")
            if (logout) {
                begin(Step.LOGIN, "退出 Google 账号")
                cli.logout()
                if (cli.signedIn()) throw ProbeFailure("官方程序仍报告已登录")
                // 标记只用于冷启动提示。清理失败不能让已经退出的旧授权仍可用于会话。
                identityStore?.recordSignedOut()
                if (marker.exists() && !marker.delete()) throw ProbeFailure("未能清理验证标记")
                record(Result.ACTION, "已退出登录")
                return
            }
            if (!cli.signedIn()) {
                identityStore?.recordSignedOut()
                val previous = marker.exists()
                if (previous && !marker.delete()) throw ProbeFailure("无法更新上次验证标记")
                if (login == null) {
                    record(Result.ACTION, "请使用系统浏览器授权")
                    if (previous) {
                        step = Step.PERSISTENCE
                        record(Result.FAILED, "此前已验证登录，本次 CLI 返回未登录")
                    }
                    return
                }
                performedFreshLogin = true
                begin(Step.LOGIN, "正在请求 Google 授权地址")
                var submitted = false
                val interrupted = try {
                    cli.login { url ->
                        begin(Step.LOGIN, "请在 15 分钟内完成授权")
                        publish(report.copy(url = url))
                        val code = login(url)
                        submitted = true
                        begin(Step.LOGIN, "提交授权码并等待 Google 交换凭据")
                        code
                    }
                    false
                } catch (e: java.io.InterruptedIOException) {
                    if (!submitted) throw e
                    // 交换可能已经成功。仅用新进程只读复查，绝不重交授权码。
                    true
                }
                begin(Step.LOGIN, "授权后复查登录状态")
                if (!cli.signedIn()) throw ProbeFailure(
                    if (interrupted) "交换管道中断 · InterruptedIOException，复查未登录，请重新授权"
                    else "新进程未检测到登录凭据",
                )
            }
            begin(Step.LOGIN, "正在新进程中验证空会话")
            cli.handshake(requireSession = true)
            identityStore?.recordVerifiedSignIn(freshLogin = performedFreshLogin)
            record(Result.PASSED, "登录状态有效 · 空会话已建立")
            phase = "检查冷启动凭据"
            step = Step.PERSISTENCE
            // 标记只证明上一次成功发生在哪个应用进程，绝不能代替本次 CLI 和空会话验证。
            val previous = if (marker.isFile) marker.readText() else ""
            if (previous.isNotEmpty() && previous != processId) {
                record(Result.PASSED, "新应用进程已重新验证登录和空会话")
            } else {
                marker.writeText(processId)
                record(Result.ACTION, "配套组件进程下次冷启动后可复查")
            }
        } catch (e: TimeoutCancellationException) {
            record(Result.FAILED, "$phase · 等待超时，请检查网络")
        } catch (e: CancellationException) {
            record(Result.ACTION, "已取消本次检查")
            throw e
        } catch (e: Exception) {
            // 原始异常可能含帐号、授权链接或 CLI 回包，界面只展示可控的类别和数字。
            val detail = when (e) {
                is ProbeFailure -> e.reason
                is AcpRpcErrorException -> if (e.code == -32000) "ACP 要求重新认证" else "ACP 错误 ${e.code}"
                is IOException -> "程序或管道异常 · ${e.javaClass.simpleName}"
                else -> "检查异常 · ${e.javaClass.simpleName}"
            }
            record(Result.FAILED, "$phase · $detail")
        } finally {
            publish(report.copy(busy = false, url = null))
        }
    }
}
