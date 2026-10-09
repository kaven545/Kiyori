package com.kiyori.app

import com.ai.assistance.operit.BuildConfig
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 验证实际目标 Context 的安装身份；namespace 只决定 R/BuildConfig 的包，
 * 不能当作 application ID。使用当前 Variant 合同，同时覆盖 Debug 与 Clone。
 */
@RunWith(AndroidJUnit4::class)
class KiyoriApplicationIdentityAndroidTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(BuildConfig.APPLICATION_ID, appContext.packageName)
    }
}
