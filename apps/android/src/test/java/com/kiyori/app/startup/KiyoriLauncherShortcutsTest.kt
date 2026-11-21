package com.kiyori.app.startup

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class KiyoriLauncherShortcutsTest {
    @Test fun `startup removes both current home and legacy reader shortcuts and stays empty on repeat`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = context.getSystemService(ShortcutManager::class.java)
        fun seed(ids: List<String>) {
            assertTrue(manager.setDynamicShortcuts(ids.map { id ->
                ShortcutInfo.Builder(context, id).setShortLabel(id)
                    .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"))).build()
            }))
            assertEquals(ids.toSet(), manager.dynamicShortcuts.map { it.id }.toSet())
        }
        seed(listOf("kiyori.home.ai", "kiyori.home.browser", "kiyori.home.toolbox", "kiyori.home.files", "kiyori.home.settings"))
        clearKiyoriLauncherShortcuts(context)
        assertTrue(manager.dynamicShortcuts.isEmpty())
        seed(listOf("legado.bookshelf", "legado.readAloud", "legado.lastRead", "older.entry"))
        clearKiyoriLauncherShortcuts(context)
        clearKiyoriLauncherShortcuts(context)
        assertTrue(manager.dynamicShortcuts.isEmpty())
    }
}
