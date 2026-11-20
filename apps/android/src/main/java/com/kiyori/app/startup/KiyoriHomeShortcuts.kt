package com.kiyori.app.startup

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost

internal const val KIYORI_HOME_SHORTCUT_ROUTE = "kiyori.home.shortcut"
internal val kiyoriHomeShortcutIds = listOf("ai", "browser", "toolbox", "files", "settings")

internal fun publishKiyoriHomeShortcuts(context: Context) {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return
    manager.removeDynamicShortcuts(listOf("legado.bookshelf", "legado.readAloud", "legado.lastRead"))
    val labels = listOf("AI对话", "浏览器", "工具箱", "文件管理", "设置")
    val icons = listOf(R.drawable.ic_kiyori_shortcut_chat, R.drawable.ic_kiyori_nav_globe,
        R.drawable.ic_kiyori_tool_toolbox, R.drawable.ic_kiyori_nav_folder, R.drawable.ic_kiyori_tool_settings)
    val shortcuts = kiyoriHomeShortcutIds.mapIndexed { rank, id ->
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID, KIYORI_HOME_SHORTCUT_ROUTE)
            .putExtra(ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ARGS_JSON, "{\"home\":\"$id\"}")
        ShortcutInfo.Builder(context, "kiyori.home.$id").setShortLabel(labels[rank]).setLongLabel(labels[rank])
            .setRank(rank).setIcon(Icon.createWithResource(context, icons[rank])).setIntent(intent).build()
    }.take(manager.maxShortcutCountPerActivity)
    check(manager.setDynamicShortcuts(shortcuts)) { "系统未接受首页快捷方式更新" }
}
