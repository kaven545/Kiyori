package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.ai.assistance.operit.terminal.ui.EnvironmentRequest
import com.ai.assistance.operit.terminal.ui.SettingsScreen as TerminalModuleSettingsScreen
import com.ai.assistance.operit.terminal.ui.SetupScreen as TerminalModuleSetupScreen
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.integration.ai.KiyoriEnvironmentCatalog
import com.kiyori.integration.ai.ProvideTerminalDrawers

/**
 * 终端子模块视觉桥接包装：不改动 `libraries/terminal` 子模块源码，
 * 在父宿主侧叠加 Kiyori 晨雾玻璃底景，并将子模块读取的 `background / surfaceContainerLow / outlineVariant`
 * 映射为晨雾玻璃令牌，同时保持 `surfaceContainerHigh` 为不透明浮层色，确保弹窗与菜单清晰可读。
 */
@Composable
private fun KiyoriTerminalMistSurfaceWrapper(
    content: @Composable () -> Unit,
) {
    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        val scheme = MaterialTheme.colorScheme
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kiyoriMistBackdrop(mist),
        ) {
            MaterialTheme(
                colorScheme = scheme.copy(
                    background = Color.Transparent,
                    surfaceContainerLow = mist.cardFill,
                    surfaceContainer = mist.cardFill,
                    surfaceContainerHigh = mist.sheetFallbackFill,
                    outlineVariant = mist.cardHairline,
                ),
            ) {
                ProvideTerminalDrawers(content = content)
            }
        }
    }
}

/**
 * 主应用侧的终端设置薄宿主包装：直接挂载 libraries/terminal 公开 SettingsScreen，
 * 不修改子模块源码、不启动终端会话、不触碰首次启动标记；返回遵循设置来源栈。
 */
@Composable
internal fun KiyoriTerminalSettingsHost(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    KiyoriTerminalMistSurfaceWrapper {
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
    KiyoriTerminalMistSurfaceWrapper {
        TerminalModuleSetupScreen(
            onBack = onBack,
            additions = KiyoriEnvironmentCatalog.categories,
            request = request,
            onSources = onOpenSources,
        )
    }
}
