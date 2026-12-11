package com.abrah.nightmare.embedded

import android.app.ApplicationExitInfo
import android.content.Context
import com.abrah.nightmare.CrashReport
import com.abrah.nightmare.R

/** 原始系统描述保留诊断价值；常见重复原因不再拼成 “the app crashed. crash”。 */
fun imageGenerationExitHeadline(context: Context, exit: ApplicationExitInfo): String {
    val resource = when {
        CrashReport.memoryLimited(exit.reason, exit.description) -> R.string.kiyori_exit_memory_limit
        exit.reason == ApplicationExitInfo.REASON_CRASH -> R.string.kiyori_exit_java
        exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE -> R.string.kiyori_exit_native
        exit.reason == ApplicationExitInfo.REASON_ANR -> R.string.kiyori_exit_anr
        exit.reason == ApplicationExitInfo.REASON_LOW_MEMORY -> R.string.kiyori_exit_low_memory
        else -> R.string.kiyori_exit_stopped
    }
    val headline = context.getString(resource)
    val detail = exit.description?.trim()?.takeIf { it.isNotEmpty() }
        ?.takeUnless { it.lowercase() in setOf("crash", "crash native", "native crash", "anr") }
    return if (detail == null) headline else "$headline\n$detail"
}
