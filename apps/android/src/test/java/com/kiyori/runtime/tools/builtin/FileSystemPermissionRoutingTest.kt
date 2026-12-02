package com.kiyori.runtime.tools.builtin

import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FileSystemPermissionRoutingTest {
    @Test fun `similarly named private package paths never use the host app identity`() {
        org.mockito.Mockito.mockStatic(android.os.Process::class.java).use {
            val packageName = com.ai.assistance.operit.BuildConfig.APPLICATION_ID
            val debugger = com.kiyori.runtime.tools.builtin.debugger.DebuggerFileSystemTools
            assertTrue(debugger.isOperitInternalPath("/data/data/$packageName/files"))
            assertTrue(debugger.isOperitInternalPath("/data/user/0/$packageName/files"))
            assertFalse(debugger.isOperitInternalPath("/data/data/$packageName.sibling/files"))
            assertFalse(debugger.isOperitInternalPath("/data/user/0/$packageName.sibling/files"))
        }
    }

    @Test fun `authorized Shizuku activates debugger file tools even when accessibility or standard was previously saved`() {
        assertEquals(AndroidPermissionLevel.STANDARD, ToolGetter.fileSystemPermissionLevel(null, false))
        assertEquals(AndroidPermissionLevel.DEBUGGER, ToolGetter.fileSystemPermissionLevel(null, true))
        assertEquals(AndroidPermissionLevel.DEBUGGER, ToolGetter.fileSystemPermissionLevel(AndroidPermissionLevel.ACCESSIBILITY, true))
        assertEquals(AndroidPermissionLevel.DEBUGGER, ToolGetter.fileSystemPermissionLevel(AndroidPermissionLevel.STANDARD, true))
        assertEquals(AndroidPermissionLevel.ROOT, ToolGetter.fileSystemPermissionLevel(AndroidPermissionLevel.ROOT, true))
        assertEquals(AndroidPermissionLevel.ROOT, ToolGetter.fileSystemPermissionLevel(AndroidPermissionLevel.ACCESSIBILITY, false, authorizedRoot = true))
        assertEquals(AndroidPermissionLevel.STANDARD, ToolGetter.fileSystemPermissionLevel(AndroidPermissionLevel.ACCESSIBILITY, false))
    }

    @Test fun `ui and system tools coexist seamlessly across accessibility and shizuku`() {
        assertEquals(
            AndroidPermissionLevel.ACCESSIBILITY,
            ToolGetter.uiPermissionLevel(null, accessibilityEnabled = true, authorizedShizuku = false),
        )
        assertEquals(
            AndroidPermissionLevel.DEBUGGER,
            ToolGetter.uiPermissionLevel(
                configured = AndroidPermissionLevel.ACCESSIBILITY,
                accessibilityEnabled = true,
                authorizedShizuku = true,
            ),
        )
        assertEquals(
            AndroidPermissionLevel.DEBUGGER,
            ToolGetter.systemOperationPermissionLevel(
                configured = AndroidPermissionLevel.STANDARD,
                accessibilityEnabled = true,
                authorizedShizuku = true,
            ),
        )
        assertEquals(
            AndroidPermissionLevel.STANDARD,
            ToolGetter.uiPermissionLevel(null, accessibilityEnabled = false, authorizedShizuku = false),
        )
    }

    @Test fun `registered file executors resolve permission at execution not first registration`() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "apps/android/src/main/java").isDirectory }
        val registration = File(root, "apps/android/src/main/java/com/kiyori/runtime/tools/FileSystemToolRegistrations.kt").readText()
        assertTrue(registration.contains("fun fileSystemTools() = ToolGetter.getFileSystemTools(context)"))
        assertTrue(registration.contains("fileSystemTools().listFiles(tool)"))
        assertFalse(registration.contains("val fileSystemTools = ToolGetter.getFileSystemTools(context)"))
    }
}
