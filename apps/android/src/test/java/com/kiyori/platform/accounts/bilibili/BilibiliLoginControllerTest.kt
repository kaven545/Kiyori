package com.kiyori.platform.accounts.bilibili

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BilibiliLoginControllerTest {
    @Test fun switchingMethodAndClosingStopPolling() = runTest {
        val api = FakeQrApi()
        val controller = BilibiliLoginController(BilibiliAccountRepository(EmptyStorage(), api), backgroundScope)
        controller.generateQr()
        runCurrent()
        assertNotNull(controller.state.value.qrUrl)
        controller.select(BilibiliLoginMethod.COOKIE)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(0, api.pollCount)
        assertNull(controller.state.value.qrUrl)
        controller.generateQr()
        runCurrent()
        controller.stop()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(0, api.pollCount)
    }

    @Test fun returningFromOfficialClientResumesSameChallenge() = runTest {
        val api = FakeQrApi()
        val controller = BilibiliLoginController(BilibiliAccountRepository(EmptyStorage(), api), backgroundScope)
        controller.generateQr()
        runCurrent()
        controller.pause()
        advanceTimeBy(9_000)
        runCurrent()
        assertEquals(0, api.pollCount)
        controller.resume()
        runCurrent()
        advanceTimeBy(3_001)
        runCurrent()
        assertEquals(1, api.generated)
        assertEquals(listOf("fixture1"), api.polledKeys)
        controller.stop()
    }

    @Test fun expiredQrStopsAndShowsExplicitRefresh() = runTest {
        val api = FakeQrApi().apply { status = BilibiliQrStatus.EXPIRED }
        val controller = BilibiliLoginController(BilibiliAccountRepository(EmptyStorage(), api), backgroundScope)
        controller.generateQr()
        runCurrent()
        advanceTimeBy(3_001)
        runCurrent()
        assertFalse(controller.state.value.busy)
        assertNull(controller.state.value.qrUrl)
        assertTrue(controller.state.value.message.contains("过期"))
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(1, api.pollCount)
    }

    private class EmptyStorage : BilibiliAccountStorage {
        override fun read(): BilibiliAccountRecord? = null
        override fun write(record: BilibiliAccountRecord) = Unit
        override fun clear() = Unit
    }
    private class FakeQrApi : BilibiliLoginApi {
        var generated = 0
        val polledKeys = mutableListOf<String>()
        val pollCount get() = polledKeys.size
        var status = BilibiliQrStatus.WAITING
        override suspend fun generateQr(): BilibiliQrChallenge {
            generated++
            return BilibiliQrChallenge("https://passport.bilibili.com/auth", "fixture$generated")
        }
        override suspend fun pollQr(key: String): BilibiliQrResult { polledKeys += key; return BilibiliQrResult(status) }
        override suspend fun verify(credential: BilibiliCredential) = BilibiliAccount(42, "测试", 5, false, 0)
    }
}
