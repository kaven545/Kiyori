package com.kiyori.runtime.tools.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidShellRouteSelectionTest {

    @Test
    fun configuredRootAlwaysSelectsRootRoute() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.ROOT,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
            )

        assertEquals(PrivilegedShellRoute.ROOT, selection.route)
        assertEquals("configured ROOT", selection.reason)
    }

    @Test
    fun configuredDebuggerSelectsDebuggerEvenBeforeServiceSnapshot() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.DEBUGGER,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
            )

        assertEquals(PrivilegedShellRoute.DEBUGGER, selection.route)
        assertEquals("configured DEBUGGER", selection.reason)
    }

    @Test
    fun unconfiguredAuthorizedShizukuSelectsDebugger() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = null,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
            )

        assertEquals(PrivilegedShellRoute.DEBUGGER, selection.route)
        assertEquals("live authorized Shizuku", selection.reason)
    }

    @Test
    fun unconfiguredServiceUnavailableIsExplicitlyRejected() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = null,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
            )

        assertEquals(null, selection.route)
        assertTrue(selection.reason.contains("service is not running"))
    }

    @Test
    fun unconfiguredPermissionDeniedIsExplicitlyRejected() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = null,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = false,
            )

        assertEquals(null, selection.route)
        assertTrue(selection.reason.contains("permission is not granted"))
    }

    @Test
    fun unconfiguredDeadBinderIsExplicitlyRejectedEvenWhenPermissionSnapshotIsGranted() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = null,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
                shizukuBinderAlive = false,
            )

        assertEquals(null, selection.route)
        assertTrue(selection.reason.contains("binder is not alive"))
    }

    @Test
    fun liveAuthorizedShizukuCoexistsWithAccessibilityAndStandardPreferences() {
        listOf(
            AndroidPermissionLevel.STANDARD,
            AndroidPermissionLevel.ACCESSIBILITY,
            AndroidPermissionLevel.ADMIN,
        ).forEach { level ->
            val selection =
                AndroidShellExecutor.selectPrivilegedShellRoute(
                    configuredLevel = level,
                    shizukuServiceRunning = true,
                    shizukuPermissionGranted = true,
                )

            assertEquals(PrivilegedShellRoute.DEBUGGER, selection.route)
            assertEquals("live authorized Shizuku", selection.reason)
        }
    }

    @Test
    fun liveAuthorizedRootSelectsRootWhenShizukuUnavailable() {
        val selection =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.ACCESSIBILITY,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
                rootAccessGranted = true,
            )

        assertEquals(PrivilegedShellRoute.ROOT, selection.route)
        assertEquals("live authorized Root", selection.reason)
    }

    @Test
    fun liveAuthorizedRootTakesPriorityOverAdbShizukuUnlessDebuggerExplicitlyConfigured() {
        val autoRoot =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.STANDARD,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
                rootAccessGranted = true,
                shizukuUid = 2000,
            )
        assertEquals(PrivilegedShellRoute.ROOT, autoRoot.route)

        val explicitDebugger =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.DEBUGGER,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
                rootAccessGranted = true,
                shizukuUid = 2000,
            )
        assertEquals(PrivilegedShellRoute.DEBUGGER, explicitDebugger.route)

        val shizukuRoot =
            AndroidShellExecutor.selectPrivilegedShellRoute(
                configuredLevel = AndroidPermissionLevel.STANDARD,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
                rootAccessGranted = true,
                shizukuUid = 0,
            )
        assertEquals(PrivilegedShellRoute.DEBUGGER, shizukuRoot.route)
    }

    @Test
    fun effectiveShellLevelNeverRoutesToAccessibilityAndHonorsLiveShizuku() {
        assertEquals(
            AndroidPermissionLevel.DEBUGGER,
            AndroidShellExecutor.resolveEffectiveShellLevel(
                configuredLevel = AndroidPermissionLevel.ACCESSIBILITY,
                shizukuServiceRunning = true,
                shizukuPermissionGranted = true,
            ),
        )
        assertEquals(
            AndroidPermissionLevel.STANDARD,
            AndroidShellExecutor.resolveEffectiveShellLevel(
                configuredLevel = AndroidPermissionLevel.ACCESSIBILITY,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
            ),
        )
        assertEquals(
            AndroidPermissionLevel.ROOT,
            AndroidShellExecutor.resolveEffectiveShellLevel(
                configuredLevel = null,
                shizukuServiceRunning = false,
                shizukuPermissionGranted = false,
                rootAccessGranted = true,
            ),
        )
    }
}
