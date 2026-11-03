package com.kiyori.app

import android.app.Application
import android.content.Context
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowProcess
import java.util.Properties

@RunWith(StartupPolicyTestRunner::class)
@Config(sdk = [26, 28], manifest = Config.NONE, application = Application::class)
class KiyoriIsolatedProcessPolicyTest {
    @Test
    fun isolatedProcessAttachesWithoutReadingHostPreferencesOrServices() {
        ShadowProcess.setUid(99_001)
        val base = mock<Context>()
        whenever(base.applicationContext).thenAnswer { throw AssertionError("isolated startup must not read app preferences") }
        whenever(base.filesDir).thenAnswer { throw AssertionError("isolated startup cannot access host files") }
        whenever(base.packageName).thenAnswer { throw AssertionError("startup must use UID without querying host package") }
        val application = KiyoriApplication()
        KiyoriApplication::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply {
            isAccessible = true
            invoke(application, base)
        }
        assertSame(base, application.baseContext)
        application.onCreate()
    }
}

/** 此测试只验证隔离进程启动，不加载宿主资源 APK，避免先执行不属于该进程的清单解析。 */
class StartupPolicyTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun getBuildSystemApiProperties(): Properties? = null
}
