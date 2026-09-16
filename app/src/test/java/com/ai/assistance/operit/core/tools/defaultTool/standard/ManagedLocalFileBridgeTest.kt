package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Environment
import android.os.Process
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito
import org.mockito.kotlin.*
import java.io.File

class ManagedLocalFileBridgeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `remote provider cannot resolve a same named local file`() {
        val context: Context = mock()
        val bridge = ManagedLocalFileBridge(context) { error("remote provider") }
        val failure = assertThrows(IllegalStateException::class.java) { bridge.resolve("/workspace/file", "linux") }
        assertEquals("remote provider", failure.message)
        verifyNoInteractions(context)
    }

    @Test fun `android paths do not consult linux or reinterpret matching guest names`() {
        val context: Context = mock()
        val bridge = ManagedLocalFileBridge(context) { fail("Android must not consult Linux") }
        assertEquals("/workspace/file", bridge.resolve("/workspace/file", "android"))
        verifyNoInteractions(context)
    }

    @Test fun `traversal relative paths and unsupported environments fail before filesystem access`() {
        val context: Context = mock()
        val bridge = ManagedLocalFileBridge(context) { fail("Invalid paths must not consult Linux") }
        listOf("/workspace/../private", "relative", "/a\nb").forEach {
            assertThrows(IllegalArgumentException::class.java) { bridge.resolve(it, "linux") }
        }
        assertThrows(IllegalArgumentException::class.java) { bridge.resolve("/workspace", "network:test") }
        verifyNoInteractions(context)
    }

    @Test fun `guest workspace maps into installed rootfs using existing mount owner`() {
        val context: Context = mock()
        val prefs: SharedPreferences = mock()
        val info = ApplicationInfo().apply { dataDir = temporary.root.absolutePath }
        whenever(context.filesDir).thenReturn(temporary.root)
        whenever(context.applicationInfo).thenReturn(info)
        whenever(context.packageName).thenReturn("com.kiyori")
        whenever(context.getSharedPreferences("terminal_settings", Context.MODE_PRIVATE)).thenReturn(prefs)
        val root = File(temporary.root, "usr/var/lib/proot-distro/installed-rootfs/ubuntu").apply { mkdirs() }
        Mockito.mockStatic(Environment::class.java).use { environment ->
            environment.`when`<File> { Environment.getDataDirectory() }.thenReturn(File("/data"))
            Mockito.mockStatic(Process::class.java).use {
                val bridge = ManagedLocalFileBridge(context) {}
                assertEquals(File(root, "workspace/中文.txt").absolutePath, bridge.resolve("/workspace/中文.txt", "linux"))
                assertEquals(File(root, "workspace/中文.txt").absolutePath, bridge.resolve("//workspace/./中文.txt", "linux"))
                for (path in listOf("/", "//", "/./", "/proc/cpuinfo", "//proc/cpuinfo", "/./proc/cpuinfo", "/dev/null", "/sys")) {
                    assertThrows(IllegalArgumentException::class.java) { bridge.resolve(path, "linux") }
                }
            }
        }
    }
}
