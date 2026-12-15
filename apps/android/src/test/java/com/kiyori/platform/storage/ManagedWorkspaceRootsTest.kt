package com.kiyori.platform.storage

import android.app.Application
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ManagedWorkspaceRootsTest {
    @Test
    fun onlyDirectChildrenOfManagedRootsAreEligible() {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.filesDir, "workspace").apply { mkdirs() }
        val managed = File(root, "managed-demo").apply { mkdirs() }
        val outside = File(context.cacheDir, "outside-demo").apply { mkdirs() }

        assertTrue(ManagedWorkspaceRoots.contains(context, managed.absolutePath))
        assertFalse(ManagedWorkspaceRoots.contains(context, root.absolutePath))
        assertFalse(ManagedWorkspaceRoots.contains(context, outside.absolutePath))
        assertFalse(ManagedWorkspaceRoots.contains(context, File(managed, "nested").absolutePath))
    }
}
