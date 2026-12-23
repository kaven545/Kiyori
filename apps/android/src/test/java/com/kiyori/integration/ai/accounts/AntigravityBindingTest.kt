package com.kiyori.integration.ai.accounts

import android.app.Application
import android.content.*
import android.content.pm.*
import android.os.IBinder
import com.kiyori.engine.ipc.antigravity.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AntigravityBindingTest {
    private val app = RuntimeEnvironment.getApplication()
    private var granted = true
    private var accept = false
    private var releases = 0
    private var hostPackage = "test.kiyori"
    private val host = object : ContextWrapper(app) {
        override fun getPackageName() = hostPackage
        override fun checkSelfPermission(name: String) = if (name == PERMISSION && granted)
            PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        override fun bindService(intent: Intent, conn: ServiceConnection, flags: Int): Boolean {
            assertEquals(BIND_ACTION, intent.action)
            assertEquals(ComponentName(COMPONENT, SERVICE), intent.component)
            assertEquals(Context.BIND_AUTO_CREATE, flags)
            assertNull(intent.extras)
            return accept
        }
        override fun unbindService(conn: ServiceConnection) { releases++ }
    }

    @Suppress("DEPRECATION")
    private fun install(
        pkg: String,
        signer: String = "0102",
        checkPermission: String? = PERMISSION,
        includeSessionService: Boolean = false,
    ) {
        val info = PackageInfo().apply {
            packageName = pkg
            signatures = arrayOf(Signature(signer))
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                flags = flags or ApplicationInfo.FLAG_STOPPED
            }
        }
        if (pkg != hostPackage) {
            val services = mutableListOf(
                ServiceInfo().apply {
                    packageName = pkg
                    name = SERVICE
                    exported = true
                    permission = PERMISSION
                    applicationInfo = info.applicationInfo
                },
            )
            if (includeSessionService) {
                services += ServiceInfo().apply {
                    packageName = pkg
                    name = AntigravitySessionContract.SESSION_SERVICE
                    exported = true
                    permission = PERMISSION
                    applicationInfo = info.applicationInfo
                }
            }
            info.services = services.toTypedArray()
            info.activities = arrayOf(ActivityInfo().apply {
                packageName = pkg
                name = CHECK_ACTIVITY
                exported = true
                permission = checkPermission
                applicationInfo = info.applicationInfo
            })
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test fun refusedBindingIsReleasedOnceAndCanBeCheckedAgain() {
        val binding = AntigravityBinding(host)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        assertFalse(binding.bind(connection))
        binding.release()
        binding.release()
        assertEquals(1, releases)
        accept = true
        assertTrue(binding.bind(connection))
        binding.release()
        assertEquals(2, releases)
    }

    @Test fun stoppedComponentSupportsExplicitProtectedCheckOnly() {
        install(hostPackage)
        install(COMPONENT)
        val binding = AntigravityBinding(host)
        val info = binding.inspect()
        assertNull(info.issue)
        assertTrue(info.stopped)
        assertTrue(info.supportsCheck)
        val intent = requireNotNull(binding.checkIntent())
        assertEquals(ComponentName(COMPONENT, CHECK_ACTIVITY), intent.component)
        assertNull(intent.extras)
        granted = false
        assertTrue(binding.inspect().issue.orEmpty().contains("绑定权限"))
        assertNull(binding.checkIntent())
    }

    @Test fun mismatchedSignatureAndUnprotectedActivitiesCannotBeOpened() {
        install(hostPackage)
        install(COMPONENT, "0304")
        val binding = AntigravityBinding(host)
        assertTrue(binding.inspect().issue.orEmpty().contains("签名"))
        assertNull(binding.checkIntent())
        install(COMPONENT, checkPermission = null)
        assertNull(binding.inspect().issue)
        assertNull(binding.checkIntent())
    }

    @Test fun cloneTargetsOnlyPairedPackageAndHonorsDisabledService() {
        hostPackage = "com.kiyori.clone"
        val clone = "$COMPONENT.clone"
        install(hostPackage)
        install(clone)
        val binding = AntigravityBinding(host)
        assertEquals(ComponentName(clone, SERVICE), binding.component)
        assertEquals(ComponentName(clone, CHECK_ACTIVITY), binding.checkIntent()?.component)
        app.packageManager.setComponentEnabledSetting(binding.component,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        assertTrue(binding.inspect().issue.orEmpty().contains("停用"))
        assertNull(binding.checkIntent())
    }

    @Test fun distinguishesAccountOnlyCompanionFromSessionCapableCompanion() {
        install(hostPackage)
        install(COMPONENT, includeSessionService = false)
        val oldInfo = AntigravityBinding(host).inspect()
        assertNull(oldInfo.issue)
        assertFalse("Old companion without AntigravitySessionService must report supportsSession=false", oldInfo.supportsSession)

        install(COMPONENT, includeSessionService = true)
        val newInfo = AntigravityBinding(host).inspect()
        assertNull(newInfo.issue)
        assertTrue("Upgraded companion with AntigravitySessionService must report supportsSession=true", newInfo.supportsSession)
    }
}
