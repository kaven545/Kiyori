package com.kiyori.runtime.tools.system.shower

import com.ai.assistance.showerclient.ShellCommandResult
import com.ai.assistance.showerclient.ShellIdentity
import com.ai.assistance.showerclient.ShellRunner
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.runtime.tools.system.ShellIdentity as AppShellIdentity

/**
 * Bridge implementation of [ShellRunner] that delegates to the app's
 * [AndroidShellExecutor], mapping identities between the library and app.
 */
object KiyoriShowerShellRunner : ShellRunner {

    override suspend fun run(command: String, identity: ShellIdentity): ShellCommandResult {
        val appIdentity = when (identity) {
            ShellIdentity.DEFAULT -> AppShellIdentity.DEFAULT
            ShellIdentity.SHELL -> AppShellIdentity.SHELL
            ShellIdentity.ROOT -> AppShellIdentity.ROOT
        }

        val result = AndroidShellExecutor.executeShellCommand(command, appIdentity)
        return ShellCommandResult(
            success = result.success,
            stdout = result.stdout,
            stderr = result.stderr,
            exitCode = result.exitCode,
        )
    }
}
