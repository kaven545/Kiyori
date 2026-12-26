package com.kiyori.design.theme

import android.app.Application
import android.os.Build
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class LiquidGlassPowerObserverTest {

    private class FakePowerSource(
        var powerSave: Boolean = false,
        var registerSucceeds: Boolean = true,
    ) : LiquidGlassPowerSource {
        var registerCalls = 0
        var unregisterCalls = 0
        var lastCallback: ((Boolean) -> Unit)? = null

        override fun isPowerSaveMode(): Boolean = powerSave

        override fun register(onChanged: (Boolean) -> Unit): Boolean {
            registerCalls += 1
            if (!registerSucceeds) return false
            lastCallback = onChanged
            return true
        }

        override fun unregister() {
            unregisterCalls += 1
        }
    }

    @After
    fun tearDown() {
        LiquidGlassPowerSaveObserver.resetForTest()
    }

    @Test
    fun oneReceiverPerProcessAndNoPostDisposeDelivery() {
        val app = RuntimeEnvironment.getApplication()
        val fake = FakePowerSource(powerSave = true)
        LiquidGlassPowerSaveObserver.sourceFactoryForTest = { fake }

        // N 个订阅仅注册一次广播，且首值立即反映真实 PowerManager 状态
        repeat(4) { LiquidGlassPowerSaveObserver.acquire(app) }
        assertEquals(4, LiquidGlassPowerSaveObserver.subscriberCountForTest())
        assertEquals(1, fake.registerCalls)
        assertEquals(0, fake.unregisterCalls)
        assertTrue(LiquidGlassPowerSaveObserver.isPowerSave.value)

        // 运行中收到广播切换，所有订阅者共享同一最新状态
        fake.powerSave = false
        fake.lastCallback?.invoke(false)
        assertFalse(LiquidGlassPowerSaveObserver.isPowerSave.value)

        // 释放前 3 个订阅者仍保持注册
        repeat(3) { LiquidGlassPowerSaveObserver.release() }
        assertEquals(1, LiquidGlassPowerSaveObserver.subscriberCountForTest())
        assertEquals(0, fake.unregisterCalls)

        // 释放最后一个订阅者时配对注销一次，且注销后晚到回调不可投递
        val staleCallback = fake.lastCallback
        LiquidGlassPowerSaveObserver.release()
        assertEquals(0, LiquidGlassPowerSaveObserver.subscriberCountForTest())
        assertEquals(1, fake.unregisterCalls)

        staleCallback?.invoke(true)
        assertFalse(LiquidGlassPowerSaveObserver.isPowerSave.value)

        // 注册失败时不假装成功注销
        val failingFake = FakePowerSource(powerSave = false, registerSucceeds = false)
        LiquidGlassPowerSaveObserver.sourceFactoryForTest = { failingFake }
        LiquidGlassPowerSaveObserver.acquire(app)
        LiquidGlassPowerSaveObserver.release()
        assertEquals(1, failingFake.registerCalls)
        assertEquals(0, failingFake.unregisterCalls)
    }

    @Test
    fun producerConsumerTruthTable() {
        val api32 = Build.VERSION_CODES.S_V2
        val api33 = Build.VERSION_CODES.TIRAMISU

        for (api in listOf(api32, api33)) {
            for (enabled in listOf(false, true)) {
                for (reduceTransparency in listOf(false, true)) {
                    for (reduceInPowerSave in listOf(false, true)) {
                        for (isPowerSave in listOf(false, true)) {
                            val cfg = KiyoriLiquidGlassConfig(
                                enabled = enabled,
                                reduceInPowerSave = reduceInPowerSave,
                            )
                            val expected = enabled &&
                                !reduceTransparency &&
                                api >= api33 &&
                                !(reduceInPowerSave && isPowerSave)
                            val actual = evaluateRealtimeLiquidGlass(
                                glassConfig = cfg,
                                reduceTransparency = reduceTransparency,
                                isPowerSave = isPowerSave,
                                apiLevel = api,
                            )
                            assertEquals(
                                "api=$api enabled=$enabled reduceTrans=$reduceTransparency reducePS=$reduceInPowerSave ps=$isPowerSave",
                                expected,
                                actual,
                            )
                        }
                    }
                }
            }
        }
    }
}
