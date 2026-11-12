package com.kiyori.integration.imagegeneration

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.embedded.ImageGenerationChrome
import com.abrah.nightmare.ui.ShellLoad
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.ui.components.KiyoriDrawerFooter
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriDrawerQuickAction
import com.kiyori.ui.components.KiyoriDrawerTitle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriModalSideDrawer

private class NavigationOverlay { var dismiss: (() -> Unit)? = null }
private val LocalNavigationOverlay = staticCompositionLocalOf<NavigationOverlay?> { null }

/** 纯呈现适配，严格复用 AI 侧抽屉与浏览器底抽屉，不创建宿主业务 owner。 */
internal object KiyoriImageGenerationChrome : ImageGenerationChrome {
    @Composable override fun Theme(intent: android.content.Intent?, content: @Composable () -> Unit) {
        val context = LocalContext.current
        val activity = remember(context) { context.activity() }
        val appearance = intent ?: activity.intent
        val dark = if (appearance.getBooleanExtra("kiyori.appearance.system", false)) isSystemInDarkTheme()
            else appearance.getBooleanExtra("kiyori.appearance.dark", false)
        val typography = remember(appearance) {
            createCustomTypography(context,
                useCustomFont = appearance.getBooleanExtra("kiyori.appearance.custom", false),
                fontType = appearance.getStringExtra("kiyori.appearance.fontType") ?: "system",
                systemFontName = appearance.getStringExtra("kiyori.appearance.systemFont") ?: "default",
                customFontPath = appearance.getStringExtra("kiyori.appearance.fontPath"),
                fontScale = appearance.getFloatExtra("kiyori.appearance.scale", 1f))
        }
        val colors = resolveKiyoriColorScheme(dark)
        val navigation = LocalNavigationOverlay.current ?: remember { NavigationOverlay() }
        com.kiyori.platform.window.KiyoriStatusBarAppearanceScope {
            com.kiyori.platform.window.KiyoriApplicationSystemBars(dark, colors.background,
                appearance.getBooleanExtra("kiyori.appearance.hideStatus", false))
            CompositionLocalProvider(LocalNavigationOverlay provides navigation) {
                KiyoriTheme(colorScheme = colors, typography = typography) {
                    val tokens = rememberKiyoriUiTokens().colors
                    CompositionLocalProvider(com.abrah.nightmare.ui.LocalStudioColors provides
                        com.abrah.nightmare.ui.StudioColors(colors.primary, colors.outline,
                            tokens.success, tokens.warning), content = content)
                }
            }
        }
    }

    @Composable override fun Drawer(open: Boolean, onClose: () -> Unit, onModels: () -> Unit,
        onFlows: () -> Unit, onResults: () -> Unit, flowName: String, flowDirty: Boolean,
        onSaveFlow: () -> Unit, load: ShellLoad?, onSettings: () -> Unit, onAbout: () -> Unit) {
        val context = LocalContext.current
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val navigation = checkNotNull(LocalNavigationOverlay.current)
        DisposableEffect(open, onClose, navigation) {
            if (open) navigation.dismiss = onClose
            onDispose { if (navigation.dismiss === onClose) navigation.dismiss = null }
        }
        LaunchedEffect(open) { if (open) focus.clearFocus(force = true) }
        fun go(action: () -> Unit) { onClose(); action() }
        KiyoriModalSideDrawer(open, onClose) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(end = 8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
                    KiyoriDrawerTitle(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), "图片生成")
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Triple(Icons.Outlined.ViewInAr, "模型", onModels),
                            Triple(Icons.Outlined.AccountTree, "工作流", onFlows),
                            Triple(Icons.Outlined.Collections, "作品", onResults)).forEach { (icon, label, action) ->
                            KiyoriDrawerQuickAction(icon, KiyoriSemanticTone.CYAN, label = label,
                                badgeText = "管理", selected = false, enabled = open,
                                onClick = { go(action) }, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Section("当前工作流")
                    Text(flowName, Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    if (flowDirty) Text("有未保存的修改", Modifier.padding(horizontal = 28.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    KiyoriDrawerNavigationRow(Icons.Outlined.Save, label = "保存工作流",
                        selected = false, enabled = open, onClick = { go(onSaveFlow) })
                    if (load != null) {
                        Spacer(Modifier.height(14.dp))
                        Section("当前模型")
                        Text(load.model, Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        val state = when (load.state) {
                            com.abrah.nightmare.ui.LoadState.IDLE -> "空闲"
                            com.abrah.nightmare.ui.LoadState.LOADING -> "加载中"
                            com.abrah.nightmare.ui.LoadState.LOADED -> "已加载"
                            com.abrah.nightmare.ui.LoadState.NONE -> "未加载"
                        }
                        Text(state, Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("可用内存 ${load.ramFree} / ${load.ramTotal}" +
                            (load.tempC?.let { " · $it°C" } ?: "") +
                            (load.chip?.joinToString(" / ", prefix = " · CPU/GPU/NPU ", postfix = "°C") ?: ""),
                            Modifier.padding(horizontal = 28.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(14.dp))
                    KiyoriDrawerNavigationRow(Icons.Outlined.Memory, label = "设备信息", selected = false,
                        enabled = open, onClick = { go(onAbout) })
                    Spacer(Modifier.height(16.dp))
                }
                KiyoriDrawerFooter(open, "关闭图片生成并返回来源页面", onClose,
                    { context.activity().finish() }, { go(onSettings) })
            }
        }
    }

    @Composable private fun Section(title: String) {
        Text(title, Modifier.padding(start = 28.dp, end = 20.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    @Composable override fun Sheet(onDismiss: () -> Unit, overlay: @Composable () -> Unit,
        onMenu: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
        val navigation = checkNotNull(LocalNavigationOverlay.current)
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss, overlay = overlay,
            confirmDismiss = {
                // Dialog 的 Back 先走窗口回调；不能先卸载面板才关掉其上的侧导航。
                val closeNavigation = navigation.dismiss
                if (closeNavigation != null) { closeNavigation(); false } else true
            }) { dismiss ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, "打开图片生成导航") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "关闭当前面板") }
            }
            Column(Modifier.fillMaxWidth().weight(1f), content = content)
        }
    }
}

private tailrec fun Context.activity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> error("Image generation UI requires an Activity")
}
