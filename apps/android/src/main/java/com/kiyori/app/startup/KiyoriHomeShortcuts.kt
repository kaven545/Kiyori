package com.kiyori.app.startup

import android.content.Context
import android.content.pm.ShortcutManager

internal const val KIYORI_HOME_SHORTCUT_ROUTE = "kiyori.home.shortcut"
internal val kiyoriHomeShortcutIds = listOf("ai", "browser", "toolbox", "files", "settings")

/** 停止提供图标长按快捷项，同时清除升级前已经发布的动态项；已固定的外部入口保留路由兼容。 */
internal fun clearKiyoriLauncherShortcuts(context: Context) {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return
    manager.removeAllDynamicShortcuts()
}
