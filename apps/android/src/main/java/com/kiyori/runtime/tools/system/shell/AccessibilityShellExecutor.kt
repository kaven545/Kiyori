package com.kiyori.runtime.tools.system.shell

import android.content.Context
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.runtime.tools.system.ShellIdentity
import kotlinx.coroutines.flow.flowOf

/** 保留权限路由标识；无障碍只提供 UI 能力，启用服务也不能取得 shell 身份。 */
class AccessibilityShellExecutor(@Suppress("UNUSED_PARAMETER") context: Context) : ShellExecutor {
    override fun getPermissionLevel() = AndroidPermissionLevel.ACCESSIBILITY
    override fun isAvailable() = false
    override fun hasPermission() = ShellExecutor.PermissionStatus.denied(REASON)
    override fun initialize() = Unit
    override fun requestPermission(onResult: (Boolean) -> Unit) = onResult(false)

    override suspend fun executeCommand(command: String, identity: ShellIdentity) =
        ShellExecutor.CommandResult(false, "", REASON, -1)

    override suspend fun startProcess(command: String): ShellProcess = object : ShellProcess {
        override val stdout = flowOf<String>()
        override val stderr = flowOf(REASON)
        override val isAlive = false
        override fun destroy() = Unit
        override suspend fun waitFor() = -1
    }

    private companion object {
        const val REASON = "Accessibility provides UI actions, not a shell execution identity"
    }
}
