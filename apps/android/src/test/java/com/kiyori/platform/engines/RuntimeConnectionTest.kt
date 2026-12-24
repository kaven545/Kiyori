package com.kiyori.platform.engines

import android.app.Application
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.ParcelFileDescriptor
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import com.kiyori.engine.ipc.ClientHello
import com.kiyori.engine.ipc.IAgentRuntime
import com.kiyori.engine.ipc.RuntimeChannel
import com.kiyori.engine.ipc.RuntimeHello
import com.kiyori.engine.ipc.RuntimeOpenSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo
import org.robolectric.util.ReflectionHelpers

/** Simulates the Android package directory and ServiceConnection, never starts a real CLI. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RuntimeConnectionTest {
    private val companion = "com.kiyori.codexruntime"
    private val permission = AgentRuntimeContractVersion.PERMISSION_BIND_CODEX_RUNTIME
    private val app = RuntimeEnvironment.getApplication()
    private var granted = true
    private var started: Intent? = null
    private var releases = 0
    private var reject = false
    private var bind: (ServiceConnection) -> Boolean = { false }

    private val host = object : ContextWrapper(app) {
        override fun getPackageName() = "test.kiyori.host"
        override fun getApplicationContext() = this
        override fun checkSelfPermission(name: String) =
            if (name == permission && granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        override fun startActivity(intent: Intent) { started = intent }
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            assertEquals(ComponentName(companion, "$companion.CodexRuntimeService"), service.component)
            assertEquals(AgentRuntimeContractVersion.CODEX_RUNTIME_SERVICE_ACTION, service.action)
            return bind(conn)
        }
        override fun unbindService(conn: ServiceConnection) { releases++ }
    }

    private val endpoint = object : IAgentRuntime.Stub() {
        override fun hello(client: ClientHello): RuntimeHello {
            if (reject) throw SecurityException("private details")
            return RuntimeHello(1, 1, "codex-app-server", "0.1.0", "0.178.0",
                "7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224",
                1L, true, "READY", listOf("text"))
        }
        override fun open(spec: RuntimeOpenSpec, auth: ParcelFileDescriptor?): RuntimeChannel = error("Unexpected open")
        override fun close(id: String, epoch: Long) = error("Unexpected close")
        override fun stop(id: String, epoch: Long) = error("Unexpected stop")
        override fun inspectSandboxStorage(epoch: Long): String = ""
        override fun openSandboxFile(epoch: Long, bucketId: String, relativePath: String): ParcelFileDescriptor? = null
        override fun deleteSandboxFile(epoch: Long, bucketId: String, relativePath: String): String = ""
        override fun cleanupSandboxStorage(epoch: Long, bucketIdsJson: String, olderThanMs: Long): String = ""
        override fun listSandboxDir(epoch: Long, virtualPath: String): String = ""
        override fun statSandboxPath(epoch: Long, virtualPath: String): String = ""
        override fun openSandboxPath(epoch: Long, virtualPath: String, mode: String): ParcelFileDescriptor? = null
        override fun mkdirSandboxDir(epoch: Long, virtualPath: String): String = ""
        override fun renameSandboxPath(epoch: Long, fromPath: String, toPath: String): String = ""
        override fun deleteSandboxPath(epoch: Long, virtualPath: String, recursive: Boolean): String = ""
    }

    private fun install(pkg: String, signature: String = "0102") {
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
            signingInfo = ReflectionHelpers.callConstructor(SigningInfo::class.java).also {
                Shadow.extract<ShadowSigningInfo>(it).setSignatures(arrayOf(Signature(signature)))
            }
        }
        if (pkg == companion) {
            info.services = arrayOf(ServiceInfo().apply {
                packageName = pkg
                name = "$pkg.CodexRuntimeService"
                exported = true
                permission = this@RuntimeConnectionTest.permission
                applicationInfo = info.applicationInfo
            })
            info.activities = arrayOf(ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.RuntimeCheckActivity"
                exported = true
                permission = this@RuntimeConnectionTest.permission
                applicationInfo = info.applicationInfo
            })
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test fun selfCheckRequiresCurrentSignerAndPermission() {
        install(host.packageName)
        install(companion, "0304")
        val connector = RuntimeConnector(host)
        assertEquals("SIGNING_CERTIFICATE_MISMATCH", connector.inspectInstalledStatic().diagnosticCode)
        assertFalse(connector.openSelfCheck())
        install(companion)
        granted = false
        assertEquals("BIND_PERMISSION_DENIED", connector.inspectInstalledStatic().diagnosticCode)
        assertFalse(connector.openSelfCheck())
        assertNull(started)
        granted = true
        assertTrue(connector.openSelfCheck())
        assertEquals(ComponentName(companion, "$companion.RuntimeCheckActivity"), started?.component)
        assertNull(started?.extras)
    }

    @Test fun diagnosticsSurviveFailedBindsAndRejectedHelloThenRecover() = runBlocking {
        install(host.packageName)
        install(companion)
        val connector = RuntimeConnector(host)
        val component = ComponentName(companion, "$companion.CodexRuntimeService")
        assertEquals("BIND_SERVICE_FAILED", connector.probeLive().diagnosticCode)
        bind = { true }
        assertEquals("BIND_TIMEOUT", connector.probeLive(50).diagnosticCode)
        bind = { it.onNullBinding(component); true }
        assertEquals("NULL_RUNTIME_BINDER", connector.probeLive().diagnosticCode)
        bind = { it.onServiceConnected(component, endpoint); true }
        reject = true
        val denied = connector.probeLive()
        assertEquals("HELLO_REJECTED", denied.diagnosticCode)
        assertNull(denied.cliVersion)
        reject = false
        assertEquals(RuntimeInstallState.READY, connector.probeLive().state)
        assertEquals(5, releases)
    }
}
