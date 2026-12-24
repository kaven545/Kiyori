package com.kiyori.app.ai.shell

import androidx.compose.runtime.Composable
import com.ai.assistance.operit.terminal.ui.EnvironmentRequest
import com.ai.assistance.operit.terminal.ui.SettingsScreen as TerminalModuleSettingsScreen
import com.ai.assistance.operit.terminal.ui.SetupScreen as TerminalModuleSetupScreen
import com.kiyori.integration.ai.KiyoriEnvironmentCatalog
import com.kiyori.integration.ai.ProvideTerminalDrawers

/**
 * 主应用侧的终端设置薄宿主包装：直接挂载 libraries/terminal 公开 SettingsScreen，
 * 不修改子模块源码、不启动终端会话、不触碰首次启动标记；返回遵循设置来源栈。
 */
@Composable
internal fun KiyoriTerminalSettingsHost(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    ProvideTerminalDrawers {
        TerminalModuleSettingsScreen(
            onBack = onBack,
            onNavigateToSetup = onOpenSetup,
        )
    }
}

/**
 * 主应用侧的终端安装与工具链薄宿主包装：直接挂载 libraries/terminal 公开 SetupScreen，
 * 复用 KiyoriEnvironmentCatalog 与终端抽屉；镜像源跳转由调用方控制单实例避免 A/B 无限叠栈。
 */
@Composable
internal fun KiyoriTerminalSetupHost(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    request: EnvironmentRequest = EnvironmentRequest(),
) {
    ProvideTerminalDrawers {
        TerminalModuleSetupScreen(
            onBack = onBack,
            additions = KiyoriEnvironmentCatalog.categories,
            request = request,
            onSources = onOpenSources,
        )
    }
}
