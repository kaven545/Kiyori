package io.legado.app.api

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.legado.app.R
import io.legado.app.embedded.ReaderShortcutActivity

object ShortCuts {

    private fun buildBookShelfShortCutInfo(context: Context): ShortcutInfoCompat {
        val bookShelfIntent = ReaderShortcutActivity.createIntent(context, ReaderShortcutActivity.SHELF)
        return ShortcutInfoCompat.Builder(context, "legado.bookshelf")
            .setShortLabel(context.getString(R.string.bookshelf))
            .setLongLabel(context.getString(R.string.bookshelf))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_st_book))
            .setIntent(bookShelfIntent)
            .build()
    }

    private fun buildReadBookShortCutInfo(context: Context): ShortcutInfoCompat {
        val bookShelfIntent = ReaderShortcutActivity.createIntent(context, ReaderShortcutActivity.SHELF)
        val readBookIntent = ReaderShortcutActivity.createIntent(context, ReaderShortcutActivity.LAST_READ)
        return ShortcutInfoCompat.Builder(context, "legado.lastRead")
            .setShortLabel(context.getString(R.string.last_read))
            .setLongLabel(context.getString(R.string.last_read))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_st_rec))
            .setIntents(arrayOf(bookShelfIntent, readBookIntent))
            .build()
    }

    private fun buildReadAloudShortCutInfo(context: Context): ShortcutInfoCompat {
        val readAloudIntent = ReaderShortcutActivity.createIntent(context, ReaderShortcutActivity.READ_ALOUD)
        return ShortcutInfoCompat.Builder(context, "legado.readAloud")
            .setShortLabel(context.getString(R.string.read_aloud))
            .setLongLabel(context.getString(R.string.read_aloud))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_st_aloud))
            .setIntent(readAloudIntent)
            .build()
    }

    fun buildShortCuts(context: Context) {
        // 同包的浏览器、文件等也有快捷方式，不能用 setDynamicShortcuts 整包替换。
        val added = ShortcutManagerCompat.addDynamicShortcuts(
            context, listOf(
                buildReadBookShortCutInfo(context),
                buildReadAloudShortCutInfo(context),
                buildBookShelfShortCutInfo(context)
            )
        )
        if (!added) android.util.Log.w("ReaderShortcuts", "系统未接受阅读快捷方式更新")
    }

}
