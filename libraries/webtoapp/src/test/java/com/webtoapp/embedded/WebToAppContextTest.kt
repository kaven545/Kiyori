package com.webtoapp.embedded

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class WebToAppContextTest {
    @Test fun storageAndPreferencesCannotOverwriteHost() {
        val host = RuntimeEnvironment.getApplication()
        val module = WebToAppContext(host)
        assertNotEquals(host.filesDir.canonicalPath, module.filesDir.canonicalPath)
        assertEquals("webtoapp", module.filesDir.name)
        assertEquals(host.filesDir.canonicalFile, requireNotNull(module.filesDir.parentFile).canonicalFile)
        host.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("owner", "host").commit()
        module.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("owner", "module").commit()
        assertEquals("host", host.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("owner", null))
        assertEquals("module", module.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("owner", null))
        assertNotEquals(host.getDatabasePath("apps.db"), module.getDatabasePath("apps.db"))
    }
    @Test fun wrappingIsIdempotent() {
        val context = WebToAppContext.wrap(RuntimeEnvironment.getApplication())
        assertSame(context, WebToAppContext.wrap(context))
    }
    @Test fun databaseDeletionTargetsOnlyTheModule() {
        val host = RuntimeEnvironment.getApplication()
        val module = WebToAppContext(host)
        host.openOrCreateDatabase("isolation.db", 0, null).close()
        module.openOrCreateDatabase("isolation.db", 0, null).close()
        assertTrue(module.deleteDatabase("isolation.db"))
        assertTrue(host.getDatabasePath("isolation.db").isFile)
        assertFalse(module.getDatabasePath("isolation.db").exists())
    }
}
