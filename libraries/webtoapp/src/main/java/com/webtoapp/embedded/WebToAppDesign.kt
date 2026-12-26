package com.webtoapp.embedded

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import com.webtoapp.core.i18n.AppLanguage
import com.webtoapp.ui.design.WtaMotion
import com.webtoapp.ui.theme.AnimationSettings
import com.webtoapp.ui.theme.AppThemes
import com.webtoapp.ui.theme.LocalAnimationSettings
import com.webtoapp.ui.theme.LocalAppTheme
import com.webtoapp.ui.theme.LocalIsDarkTheme
import com.webtoapp.ui.theme.LocalShowDescriptions
import com.webtoapp.ui.theme.ThemeManager
import java.io.File
import java.util.Locale

/** 宿主是否处于减弱动效模式（对齐 Kiyori `rememberKiyoriReducedMotion`）。 */
val LocalWebToAppReducedMotion = staticCompositionLocalOf { false }

/**
 * 宿主 Kiyori 向独立 `:webtoapp` 进程注入的纯 UI 与安全桥接契约。
 *
 * 严格遵循单向边界：`:webtoapp` 不直接依赖 `app` 模块，也不打开宿主 DataStore；
 * 外观、语言与弹窗/抽屉/底栏组件由主进程同款设计系统直接提供，跨能力入口经非导出主进程窗口交接。
 */
interface WebToAppChrome {
    @Composable
    fun Theme(
        appearance: Intent?,
        content: @Composable (isDark: Boolean, reducedMotion: Boolean, hapticsEnabled: Boolean) -> Unit,
    )

    @Composable
    fun AlertDialog(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        modifier: Modifier = Modifier,
        dismissButton: (@Composable () -> Unit)? = null,
        icon: (@Composable () -> Unit)? = null,
        title: (@Composable () -> Unit)? = null,
        text: (@Composable () -> Unit)? = null,
        properties: DialogProperties = DialogProperties(),
    )

    @Composable
    fun ModalBottomDrawer(
        onDismissRequest: () -> Unit,
        gesturesEnabled: Boolean = true,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    )

    @Composable
    fun GuardedDrawer(
        onDismiss: () -> Unit,
        enabled: Boolean,
        body: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    ) {
        ModalBottomDrawer(
            onDismissRequest = { if (enabled) onDismiss() },
            gesturesEnabled = enabled,
            content = body,
        )
    }

    @Composable
    fun ToolRow(
        icon: ImageVector,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    )

    @Composable
    fun StudioSwitch(
        checked: Boolean,
        change: (Boolean) -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        thumb: (@Composable () -> Unit)? = null,
        source: MutableInteractionSource,
    )

    @Composable
    fun SearchField(
        value: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier = Modifier,
        placeholder: String = "",
    )

    @Composable
    fun MistPageBackdrop(
        modifier: Modifier = Modifier,
        content: @Composable BoxScope.() -> Unit,
    ) {
        Box(modifier = modifier, content = content)
    }

    @Composable
    fun FloatingBackdropBox(
        modifier: Modifier = Modifier,
        content: @Composable BoxScope.() -> Unit,
        overlay: @Composable BoxScope.() -> Unit,
    ) {
        Box(modifier = modifier) {
            content()
            overlay()
        }
    }

    @Composable
    fun BottomBar(
        modifier: Modifier = Modifier,
        content: @Composable RowScope.() -> Unit,
    )

    @Composable
    fun RowScope.BottomBarItem(
        selected: Boolean,
        onClick: () -> Unit,
        label: String,
        modifier: Modifier = Modifier,
        icon: @Composable () -> Unit,
    )

    @Composable
    fun TopBarIconButton(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        content: @Composable () -> Unit,
    )

    @Composable
    fun TopBarActions(
        modifier: Modifier = Modifier,
        content: @Composable RowScope.() -> Unit,
    )

    @Composable
    fun CompactTopBar(
        title: String,
        modifier: Modifier = Modifier,
        subtitle: String? = null,
        onBack: (() -> Unit)? = null,
        titleContent: (@Composable () -> Unit)? = null,
        actions: (@Composable RowScope.() -> Unit)? = null,
    )

    @Composable
    fun ExtendedFab(
        icon: ImageVector,
        label: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
    )

    @Composable
    fun SettingsIconBadge(icon: ImageVector)

    @Composable
    fun SettingsGroupCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    )

    @Composable
    fun groupedPageBackgroundColor(): Color

    @Composable
    fun AppearanceSettings(onBack: () -> Unit)

    fun openWindowsExport(
        context: Context,
        sourceDir: String? = null,
        entryFile: String? = null,
        appName: String? = null,
    )

    fun openAiChat(
        context: Context,
        projectId: Long? = null,
        projectName: String? = null,
        projectType: String? = null,
        projectUrl: String? = null,
    )

    fun openFileManager(
        context: Context,
        initialPath: String? = null,
    )

    fun openPermissions(context: Context)

    fun openOpenSourceLicenses(context: Context)

    fun openUrlInBrowser(context: Context, url: String)

    /** 返回当前配置的公开导出目录绝对路径（例如 `<导出根>/WebApps`）。 */
    fun publicExportDirPath(context: Context): String

    /** 将已签名的 APK 原子发布到 Kiyori 主动导出目录，返回最终绝对路径。 */
    suspend fun exportApkToPublic(
        context: Context,
        apkFile: File,
        displayName: String,
    ): Result<String>
}

object WebToAppDesign {
    const val EXTRA_HOST_LANGUAGE = "kiyori.appearance.language"
    const val EXTRA_INITIAL_ROUTE = "kiyori.webtoapp.initial_route"

    private var chrome: WebToAppChrome? = null
    private var appearance by mutableStateOf<Intent?>(null)
    private var hostLanguageTag by mutableStateOf<String?>(null)
    private var lastAcceptedRevision = Long.MIN_VALUE

    val isInstalled: Boolean get() = chrome != null
    val currentHostLanguageTag: String? get() = hostLanguageTag

    fun install(value: WebToAppChrome) {
        chrome = value
    }

    @androidx.annotation.VisibleForTesting
    fun resetForTest() {
        chrome = null
        appearance = null
        hostLanguageTag = null
        lastAcceptedRevision = Long.MIN_VALUE
    }

    fun accept(intent: Intent?) {
        acceptAdmittedLanguageTag(intent)
    }

    internal fun acceptAdmittedLanguageTag(intent: Intent?): String? {
        if (intent == null) return null
        val hasRevision = intent.hasExtra("kiyori.appearance.revision")
        if (hasRevision) {
            val revision = intent.getLongExtra("kiyori.appearance.revision", Long.MIN_VALUE)
            if (revision < lastAcceptedRevision) {
                return null
            }
            lastAcceptedRevision = revision
        }
        if (intent.hasExtra("kiyori.appearance.system") ||
            intent.hasExtra("kiyori.appearance.dark") ||
            hasRevision
        ) {
            appearance = Intent(intent)
        }
        val admittedTag = intent.getStringExtra(EXTRA_HOST_LANGUAGE)?.takeIf { it.isNotBlank() }
        if (admittedTag != null) {
            hostLanguageTag = admittedTag
        }
        return admittedTag
    }

    /** 将 Kiyori 语言设置（或系统语言）稳定映射到 WebToApp 内置语言枚举。 */
    fun resolveHostAppLanguage(rawTag: String? = hostLanguageTag): AppLanguage =
        StudioStartupLanguage.mapTagToAppLanguage(rawTag)

    fun hostLanguageDisplayLabel(): String {
        val raw = hostLanguageTag?.trim().orEmpty()
        return when {
            raw.isBlank() || raw.equals("auto", ignoreCase = true) -> "跟随 Kiyori（系统默认）"
            else -> "跟随 Kiyori（${resolveHostAppLanguage().nativeName}）"
        }
    }

    @Composable
    fun Theme(content: @Composable (Boolean) -> Unit) {
        val host = checkNotNull(chrome)
        val context = LocalContext.current
        val themeManager = remember(context) { ThemeManager.getInstance(context) }
        val showDescriptions by themeManager.showDescriptionsFlow.collectAsState(initial = true)

        host.Theme(appearance) { dark, reducedMotion, hapticsEnabled ->
            LaunchedEffect(reducedMotion) {
                WtaMotion.motionEnabled = !reducedMotion
                WtaMotion.durationScale = 1f
            }
            CompositionLocalProvider(
                LocalAppTheme provides AppThemes.Default,
                LocalIsDarkTheme provides dark,
                LocalWebToAppReducedMotion provides reducedMotion,
                LocalAnimationSettings provides AnimationSettings(
                    enabled = !reducedMotion,
                    hapticsEnabled = hapticsEnabled,
                ),
                LocalShowDescriptions provides showDescriptions,
            ) {
                content(dark)
            }
        }
    }

    @Composable
    fun AlertDialog(
        onDismissRequest: () -> Unit,
        confirmButton: @Composable () -> Unit,
        modifier: Modifier = Modifier,
        dismissButton: (@Composable () -> Unit)? = null,
        icon: (@Composable () -> Unit)? = null,
        title: (@Composable () -> Unit)? = null,
        text: (@Composable () -> Unit)? = null,
        properties: DialogProperties = DialogProperties(),
    ) {
        checkNotNull(chrome).AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            icon = icon,
            title = title,
            text = text,
            properties = properties,
        )
    }

    @Composable
    fun ModalBottomDrawer(
        onDismissRequest: () -> Unit,
        gesturesEnabled: Boolean = true,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    ) {
        checkNotNull(chrome).ModalBottomDrawer(
            onDismissRequest = onDismissRequest,
            gesturesEnabled = gesturesEnabled,
            content = content,
        )
    }

    @Composable
    fun GuardedDrawer(
        onDismiss: () -> Unit,
        enabled: Boolean,
        body: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    ) {
        checkNotNull(chrome).GuardedDrawer(
            onDismiss = onDismiss,
            enabled = enabled,
            body = body,
        )
    }

    @Composable
    fun ToolRow(
        icon: ImageVector,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    ) {
        checkNotNull(chrome).ToolRow(
            icon = icon,
            title = title,
            subtitle = subtitle,
            onClick = onClick,
        )
    }

    @Composable
    fun StudioSwitch(
        checked: Boolean,
        change: (Boolean) -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        thumb: (@Composable () -> Unit)? = null,
        source: MutableInteractionSource,
    ) {
        checkNotNull(chrome).StudioSwitch(
            checked = checked,
            change = change,
            modifier = modifier,
            enabled = enabled,
            thumb = thumb,
            source = source,
        )
    }

    @Composable
    fun SearchField(
        value: String,
        onValueChange: (String) -> Unit,
        modifier: Modifier = Modifier,
        placeholder: String = "",
    ) {
        checkNotNull(chrome).SearchField(value, onValueChange, modifier, placeholder)
    }

    @Composable
    fun MistPageBackdrop(
        modifier: Modifier = Modifier,
        content: @Composable BoxScope.() -> Unit,
    ) {
        val host = chrome
        if (host != null) {
            host.MistPageBackdrop(modifier, content)
        } else {
            Box(modifier = modifier, content = content)
        }
    }

    @Composable
    fun FloatingBackdropBox(
        modifier: Modifier = Modifier,
        content: @Composable BoxScope.() -> Unit,
        overlay: @Composable BoxScope.() -> Unit,
    ) {
        val host = chrome
        if (host != null) {
            host.FloatingBackdropBox(modifier, content, overlay)
        } else {
            Box(modifier = modifier) {
                content()
                overlay()
            }
        }
    }

    @Composable
    fun BottomBar(
        modifier: Modifier = Modifier,
        content: @Composable RowScope.() -> Unit,
    ) {
        checkNotNull(chrome).BottomBar(modifier, content)
    }

    @Composable
    fun RowScope.BottomBarItem(
        selected: Boolean,
        onClick: () -> Unit,
        label: String,
        modifier: Modifier = Modifier,
        icon: @Composable () -> Unit,
    ) {
        with(checkNotNull(chrome)) {
            BottomBarItem(selected, onClick, label, modifier, icon)
        }
    }

    @Composable
    fun TopBarIconButton(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        checkNotNull(chrome).TopBarIconButton(onClick, modifier, enabled, content)
    }

    @Composable
    fun TopBarActions(
        modifier: Modifier = Modifier,
        content: @Composable RowScope.() -> Unit,
    ) {
        checkNotNull(chrome).TopBarActions(modifier, content)
    }

    @Composable
    fun CompactTopBar(
        title: String,
        modifier: Modifier = Modifier,
        subtitle: String? = null,
        onBack: (() -> Unit)? = null,
        titleContent: (@Composable () -> Unit)? = null,
        actions: (@Composable RowScope.() -> Unit)? = null,
    ) {
        checkNotNull(chrome).CompactTopBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            onBack = onBack,
            titleContent = titleContent,
            actions = actions,
        )
    }

    @Composable
    fun ExtendedFab(
        icon: ImageVector,
        label: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        checkNotNull(chrome).ExtendedFab(
            icon = icon,
            label = label,
            onClick = onClick,
            modifier = modifier,
        )
    }

    @Composable
    fun SettingsIconBadge(icon: ImageVector) {
        checkNotNull(chrome).SettingsIconBadge(icon)
    }

    @Composable
    fun SettingsGroupCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        checkNotNull(chrome).SettingsGroupCard(modifier, content)
    }

    @Composable
    fun groupedPageBackgroundColor(): Color =
        chrome?.groupedPageBackgroundColor() ?: MaterialTheme.colorScheme.background

    @Composable
    fun HostAppearanceSettings(onBack: () -> Unit) {
        checkNotNull(chrome).AppearanceSettings(onBack)
    }

    fun openWindowsExport(
        context: Context,
        sourceDir: String? = null,
        entryFile: String? = null,
        appName: String? = null,
    ) {
        chrome?.openWindowsExport(context, sourceDir, entryFile, appName)
    }

    fun openAiChat(
        context: Context,
        projectId: Long? = null,
        projectName: String? = null,
        projectType: String? = null,
        projectUrl: String? = null,
    ) {
        chrome?.openAiChat(context, projectId, projectName, projectType, projectUrl)
    }

    fun openFileManager(context: Context, initialPath: String? = null) {
        chrome?.openFileManager(context, initialPath)
    }

    fun openPermissions(context: Context) {
        chrome?.openPermissions(context)
    }

    fun openOpenSourceLicenses(context: Context) {
        chrome?.openOpenSourceLicenses(context)
    }

    fun openUrlInBrowser(context: Context, url: String) {
        chrome?.openUrlInBrowser(context, url)
    }

    fun publicExportDirPath(context: Context): String? =
        chrome?.publicExportDirPath(context)

    suspend fun exportApkToPublic(
        context: Context,
        apkFile: File,
        displayName: String,
    ): Result<String> {
        val host = chrome ?: return Result.failure(IllegalStateException("Host chrome unavailable"))
        return host.exportApkToPublic(context, apkFile, displayName)
    }
}
