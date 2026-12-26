package com.kiyori.feature.toolbox.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.main.TerminalScreen as TerminalViewScreen
import com.ai.assistance.operit.terminal.rememberTerminalEnv
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.files.FileManagerScreen
import com.kiyori.integration.ai.ProvideTerminalDrawers
import com.kiyori.feature.toolbox.screens.apppermissions.AppPermissionsScreen
import com.kiyori.feature.toolbox.screens.logcat.LogcatScreen
import com.kiyori.feature.toolbox.screens.shellexecutor.ShellExecutorScreen
import com.kiyori.feature.toolbox.screens.uidebugger.UIDebuggerScreen

/**
 * 工具页正文宿主。顶栏、返回与安全区由 Shell 路由宿主统一绘制，这里只铺内容画布；
 * 旧实现套一层无栏 `CustomScaffold`，与路由宿主重复了一个背景层和 inset 消费点。
 */
@Composable
internal fun ToolboxToolBody(content: @Composable () -> Unit) {
    // 顶层 AppContent 已从 y = 0 铺设整页连续晨雾画布，工具正文不再重绘第二层渐变造成顶栏下缘色差接缝。
    Box(Modifier.fillMaxSize()) { content() }
}

/** 显示文件管理器工具屏幕 */
@Composable
fun FileManagerToolScreen(navController: NavController, onOpenSettings: () -> Unit, onOpenAiDialogue: () -> Unit) {
    ToolboxToolBody {
        FileManagerScreen(
            onBack = { navController.popBackStack() },
            onOpenSettings = onOpenSettings,
            onOpenAiDialogue = onOpenAiDialogue,
        )
    }
}

/** 显示终端工具屏幕 */
@Composable
fun TerminalToolScreen(navController: NavController, forceShowSetup: Boolean = false,
    request: com.ai.assistance.operit.terminal.ui.EnvironmentRequest = com.ai.assistance.operit.terminal.ui.EnvironmentRequest(),
) {
    val context = LocalContext.current
    val terminalManager = remember {
        TerminalManager.getInstance(context).also {
            com.kiyori.runtime.tools.system.Terminal.attachExisting(context, it)
        }
    }
    val terminalEnv = rememberTerminalEnv(terminalManager = terminalManager, forceShowSetup = forceShowSetup)
    terminalEnv.environmentCategories = com.kiyori.integration.ai.KiyoriEnvironmentCatalog.categories
    terminalEnv.environmentRequest = request
    ToolboxToolBody {
        ProvideTerminalDrawers {
            TerminalViewScreen(env = terminalEnv, onClose = { navController.popBackStack() })
        }
    }
}

/** 显示应用权限管理工具屏幕 */
@Composable
fun AppPermissionsToolScreen(navController: NavController) {
    ToolboxToolBody { AppPermissionsScreen(navController = navController) }
}

/** 显示UI调试工具屏幕 */
@Composable
fun UIDebuggerToolScreen(navController: NavController) {
    ToolboxToolBody { UIDebuggerScreen(navController = navController) }
}

/** 显示Shell命令执行器屏幕 */
@Composable
fun ShellExecutorToolScreen(navController: NavController) {
    ToolboxToolBody { ShellExecutorScreen(navController = navController) }
}

/** 显示日志查看器屏幕 */
@Composable
fun LogcatToolScreen(navController: NavController) {
    ToolboxToolBody { LogcatScreen() }
}

/** 显示默认助手设置引导屏幕 */
@Composable
fun DefaultAssistantGuideToolScreen(navController: NavController) {
    com.kiyori.feature.toolbox.screens.defaultassistant.DefaultAssistantGuideScreen(navController = navController)
}
