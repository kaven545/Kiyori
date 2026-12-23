package com.kiyori.engine.ipc.antigravity

import android.os.Bundle
import java.net.URI

const val COMPONENT = "com.kiyori.antigravityruntime"
const val SERVICE = "$COMPONENT.AntigravityService"
const val CHECK_ACTIVITY = "$COMPONENT.RuntimeCheckActivity"
const val BIND_ACTION = "com.kiyori.engine.action.BIND_ANTIGRAVITY_RUNTIME"
const val PERMISSION = "com.kiyori.permission.BIND_ANTIGRAVITY_RUNTIME"
enum class Operation { CHECK, LOGIN, LOGOUT }

class ProbeFailure(val reason: String) : Exception()

object LoginInput {
    private val ansi = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")
    private val address = Regex("""https?://\S+""")

    fun challenge(line: String): String? {
        val link = address.find(ansi.replace(line, ""))?.value ?: return null
        val uri = runCatching { URI(link) }.getOrNull()
        if (uri?.scheme != "https" || uri.rawAuthority != "accounts.google.com" || uri.rawQuery.isNullOrBlank()) {
            throw ProbeFailure("登录网址未通过 Google 域名检查")
        }
        return link
    }

    fun validCode(code: String) = code.length in 1..4095 && code.all { it.code in 33..126 } &&
        !code.contains("://")
}


enum class Step(val label: String) {
    NATIVE("原生启动"), ACP("ACP 握手"), LOGIN("Google 登录"), PERSISTENCE("冷启动凭据")
}

enum class Result(val label: String) {
    PENDING("待检查"), RUNNING("检查中"), PASSED("通过"), ACTION("待操作"), FAILED("未通过")
}

data class Check(val result: Result = Result.PENDING, val detail: String = "")

data class Report(
    val checks: Map<Step, Check> = emptyMap(),
    val busy: Boolean = false,
    val url: String? = null,
) {
    operator fun get(step: Step) = checks[step] ?: Check()
    val canLogin get() = !busy && this[Step.LOGIN].result == Result.ACTION
    override fun toString() = "Report(busy=$busy, waitingForCode=${url != null})"

    fun encode() = Bundle().apply {
        putBoolean("busy", busy)
        putString("challenge", url)
        for ((step, check) in checks) {
            putString(step.name, check.result.name)
            putString(step.name + ".detail", check.detail)
        }
    }

    companion object {
        fun decode(bundle: Bundle): Report {
            val busy = bundle.getBoolean("busy")
            val url = bundle.getString("challenge")
            if (url != null) require(busy && LoginInput.challenge(url) == url)
            val checks = Step.entries.associateWith { step ->
                Check(Result.valueOf(bundle.getString(step.name) ?: "PENDING"),
                    bundle.getString(step.name + ".detail").orEmpty())
            }
            return Report(checks, busy, url)
        }
    }
}
