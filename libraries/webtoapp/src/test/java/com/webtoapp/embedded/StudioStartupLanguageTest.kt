package com.webtoapp.embedded

import android.app.Application
import android.content.Intent
import com.webtoapp.R
import com.webtoapp.core.i18n.AppLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudioStartupLanguageTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private class FakeStorage(
        private val readGate: CompletableDeferred<AppLanguage> = CompletableDeferred(AppLanguage.CHINESE),
    ) : StudioStartupLanguage.StorageAdapter {
        var selected: AppLanguage? = null
        var onboardingCompleted: Boolean = false
        var failNextSetLanguage: Boolean = false
        var failNextSetOnboarding: Boolean = false
        val appliedLanguages = mutableListOf<AppLanguage>()
        var setLanguageCalls = 0
        var setOnboardingCalls = 0

        override suspend fun readCurrentLanguage(app: Application): AppLanguage = readGate.await()

        override suspend fun readSelectedLanguage(app: Application): AppLanguage? = selected

        override suspend fun setLanguage(app: Application, language: AppLanguage) {
            setLanguageCalls++
            if (failNextSetLanguage) {
                failNextSetLanguage = false
                throw IOException("disk full")
            }
            selected = language
        }

        override suspend fun readOnboardingCompleted(app: Application): Boolean = onboardingCompleted

        override suspend fun setOnboardingCompleted(app: Application, completed: Boolean) {
            setOnboardingCalls++
            if (failNextSetOnboarding) {
                failNextSetOnboarding = false
                throw IOException("prefs unavailable")
            }
            onboardingCompleted = completed
        }

        override fun applyLanguage(app: Application, language: AppLanguage) {
            appliedLanguages += language
        }
    }

    @Before
    fun setUp() {
        WebToAppDesign.resetForTest()
    }

    @After
    fun tearDown() {
        StudioStartupLanguage.resetForTest()
        WebToAppDesign.resetForTest()
    }

    @Test
    fun snapshotBeatsLateReadAndStaleRevisionIsRejected() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val slowRead = CompletableDeferred<AppLanguage>()
        val fake = FakeStorage(slowRead)
        StudioStartupLanguage.resetForTest(io = dispatcher, main = dispatcher, adapter = fake)

        StudioStartupLanguage.begin(app)
        // 宿主快照在首读完成前到达，主线程立即生效
        val commit = StudioStartupLanguage.acceptHost(app, AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, StudioStartupLanguage.ready.value)

        // 迟到的首读返回中文，不得覆盖已准入的英文快照
        slowRead.complete(AppLanguage.CHINESE)
        advanceUntilIdle()
        assertTrue(commit.await().isSuccess)
        assertEquals(AppLanguage.ENGLISH, StudioStartupLanguage.ready.value)
        assertEquals(AppLanguage.ENGLISH, fake.selected)
        assertTrue(fake.onboardingCompleted)
        assertEquals(listOf(AppLanguage.ENGLISH), fake.appliedLanguages)

        // 重复相同语言且已成功落盘时跳过无意义重写
        val prevWrites = fake.setLanguageCalls
        val dedup = StudioStartupLanguage.acceptHost(app, AppLanguage.ENGLISH)
        advanceUntilIdle()
        assertTrue(dedup.await().isSuccess)
        assertEquals(prevWrites, fake.setLanguageCalls)

        // 宿主 Intent 版本号单调递增仲裁：旧 revision 被拒收
        val newer = Intent().apply {
            putExtra("kiyori.appearance.revision", 10L)
            putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, "ru")
        }
        val older = Intent().apply {
            putExtra("kiyori.appearance.revision", 9L)
            putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, "zh")
        }
        assertEquals("ru", WebToAppDesign.acceptAdmittedLanguageTag(newer))
        assertNull(WebToAppDesign.acceptAdmittedLanguageTag(older))
        assertEquals("ru", WebToAppDesign.currentHostLanguageTag)
    }

    @Test
    fun directEntryWaitsForSavedLanguage() {
        val savedRead = CompletableDeferred(AppLanguage.KOREAN)
        val fake = FakeStorage(savedRead)
        StudioStartupLanguage.resetForTest(adapter = fake)

        StudioStartupLanguage.begin(app)
        StudioStartupLanguage.requireSavedForDirectEntry(app)

        assertEquals(AppLanguage.KOREAN, StudioStartupLanguage.ready.value)
        assertEquals(listOf(AppLanguage.KOREAN), fake.appliedLanguages)
    }

    @Test
    fun failedWriteKeepsRouteAndAllowsRetry() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            try {
                val fake = FakeStorage().apply {
                    failNextSetLanguage = true
                }
                StudioStartupLanguage.resetForTest(io = dispatcher, main = dispatcher, adapter = fake)

                var startupRuns = 0
                StudioStartupLanguage.whenLanguageReady(scope) { startupRuns++ }

                val firstCommit = StudioStartupLanguage.acceptHost(app, AppLanguage.SPANISH)
                advanceUntilIdle()

                // 内存语言仍就绪，启动门禁放行一次，落盘失败仅记录脱敏码而不崩溃
                assertEquals(AppLanguage.SPANISH, StudioStartupLanguage.ready.value)
                assertEquals(1, startupRuns)
                assertTrue(firstCommit.await().isFailure)
                assertNotNull(StudioStartupLanguage.writeError.value)
                assertTrue(StudioStartupLanguage.writeError.value!!.startsWith("SET_LANGUAGE:"))

                // 显式重试后成功补写并清除错误码
                val retry = StudioStartupLanguage.retryCommit(app)
                advanceUntilIdle()
                assertTrue(retry.await().isSuccess)
                assertNull(StudioStartupLanguage.writeError.value)
                assertEquals(AppLanguage.SPANISH, fake.selected)
                assertTrue(fake.onboardingCompleted)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun studioLocalizedContextResolvesSupportedLocalesAndInSynonym() {
        val locales = listOf("en", "zh", "ru", "ko", "es", "ms", "id", "pt")
        for (tag in locales) {
            val localized = StudioStartupLanguage.studioLocalizedContext(app, tag)
            val retryText = localized.getString(R.string.wta_studio_retry)
            assertTrue("Missing localized string for $tag", retryText.isNotBlank())
        }
        val idText = StudioStartupLanguage.studioLocalizedContext(app, "id").getString(R.string.wta_studio_retry)
        val inText = StudioStartupLanguage.studioLocalizedContext(app, "in").getString(R.string.wta_studio_retry)
        assertEquals(idText, inText)
    }
}
