package io.legado.app.api

import android.content.Context
import androidx.core.content.pm.ShortcutManagerCompat

object ShortCuts {

    fun buildShortCuts(context: Context) {
        // 宿主统一维护长按菜单；已固定到桌面的旧阅读入口继续兼容。
        ShortcutManagerCompat.removeDynamicShortcuts(context,
            listOf("legado.bookshelf", "legado.lastRead", "legado.readAloud"))
    }

}
