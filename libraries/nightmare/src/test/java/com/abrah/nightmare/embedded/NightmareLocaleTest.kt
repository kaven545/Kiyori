package com.abrah.nightmare.embedded

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightmareLocaleTest {

    private fun appContext(): Application = ApplicationProvider.getApplicationContext()

    @Before
    @After
    fun resetLocales() {
        NightmareLocales.resetForTest()
        NightmareContext.wrap(appContext())
            .getSharedPreferences(NightmareLocales.PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun moduleLanguageChangesStringsWithoutChangingHostLanguageAndCanReturnToSystem() = runBlocking {
        val app = appContext()
        val raw = (app.baseContext as NightmareContext).baseContext
        val host = raw.createConfigurationContext(Configuration(raw.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("en"))
        })
        val system = host.getSystemService(LocaleManager::class.java)
        val originalTags = system.applicationLocales.toLanguageTags()
        val own = NightmareContext.wrap(host)
        val controller = NightmareLocales(own)

        assertTrue(controller.save(LocaleList.forLanguageTags("ru")).isSuccess)
        assertEquals("ru", controller.applicationLocales.toLanguageTags())
        assertEquals("ru", own.resources.configuration.locales[0].language)
        assertEquals("en", host.resources.configuration.locales[0].language)
        assertNotEquals(host.getString(R.string.nightmare_language_title), own.getString(R.string.nightmare_language_title))
        assertEquals(originalTags, system.applicationLocales.toLanguageTags())
        assertFalse(host.getSharedPreferences(NightmareLocales.PREFS, Context.MODE_PRIVATE).contains(NightmareLocales.TAGS))

        val cached = own.resources
        assertSame(cached, own.resources)

        assertTrue(controller.save(LocaleList.getEmptyLocaleList()).isSuccess)
        assertSame(host.resources, own.resources)
        assertEquals(originalTags, system.applicationLocales.toLanguageTags())
    }

    @Test
    fun failedCommitKeepsPreviousConfirmedValueAndExplicitRetryPersists() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val writeCount = AtomicInteger(0)
        var failNext = false
        NightmareLocales.resetForTest(
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            persist = { prefs, tags ->
                writeCount.incrementAndGet()
                // 模拟 Android commit(false) 已改内存但落盘失败的场景
                prefs.edit().putString(NightmareLocales.TAGS, tags).apply()
                !failNext
            },
        )
        val own = NightmareContext.wrap(appContext())
        val controller = NightmareLocales(own)

        val first = async { controller.save(LocaleList.forLanguageTags("ru")) }
        advanceUntilIdle()
        assertTrue(first.await().isSuccess)
        assertEquals("ru", controller.applicationLocales.toLanguageTags())
        assertFalse(NightmareLocales.isDirty())

        // 写 B 失败：确认值与 getResources 仍保持 A("ru")，并标 dirty
        failNext = true
        val second = async { controller.save(LocaleList.forLanguageTags("zh")) }
        advanceUntilIdle()
        assertTrue(second.await().isFailure)
        assertEquals("ru", controller.applicationLocales.toLanguageTags())
        assertEquals("ru", own.resources.configuration.locales[0].language)
        assertTrue(NightmareLocales.isDirty())

        // 显式重试 B：即使 SP 内存里已是 "zh"，也必须真正再次落盘并核实成功
        failNext = false
        val beforeRetry = writeCount.get()
        val retry = async { controller.save(LocaleList.forLanguageTags("zh")) }
        advanceUntilIdle()
        assertTrue(retry.await().isSuccess)
        assertEquals(beforeRetry + 1, writeCount.get())
        assertEquals("zh", controller.applicationLocales.toLanguageTags())
        assertFalse(NightmareLocales.isDirty())
    }

    @Test
    fun rapidSwitchesRunFifoAndOnlyLatestRecreatesResumedOwnerWhileDestroyedIsIgnored() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val order = mutableListOf<String>()
        val firstGate = CompletableDeferred<Unit>()
        NightmareLocales.resetForTest(
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            persist = { prefs, tags ->
                if (tags == "ru") firstGate.await()
                order += tags
                prefs.edit().putString(NightmareLocales.TAGS, tags).commit()
            },
        )

        val liveOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        val deadOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        liveOwner.registry.currentState = Lifecycle.State.RESUMED
        deadOwner.registry.currentState = Lifecycle.State.RESUMED

        val liveRecreates = AtomicInteger(0)
        val deadRecreates = AtomicInteger(0)
        val own = NightmareContext.wrap(appContext())
        val disposeLive = NightmareLocales.observeOwner(own, liveOwner) { liveRecreates.incrementAndGet() }
        NightmareLocales.observeOwner(own, deadOwner) { deadRecreates.incrementAndGet() }

        // 销毁的 owner 不应再收到重建通知
        deadOwner.registry.currentState = Lifecycle.State.DESTROYED

        val controller = NightmareLocales(own)
        val s1 = async { controller.save(LocaleList.forLanguageTags("ru")) }
        val s2 = async { controller.save(LocaleList.forLanguageTags("zh")) }
        val s3 = async { controller.save(LocaleList.getEmptyLocaleList()) }
        advanceUntilIdle()
        assertEquals(0, liveRecreates.get())

        firstGate.complete(Unit)
        advanceUntilIdle()
        assertTrue(s1.await().isSuccess)
        assertTrue(s2.await().isSuccess)
        assertTrue(s3.await().isSuccess)

        assertEquals(listOf("ru", "zh", ""), order)
        assertEquals("", controller.applicationLocales.toLanguageTags())
        // 过期序号 ru / zh 均不重建，只有最后有效序号 "" 通知一次 RESUMED owner
        assertEquals(1, liveRecreates.get())
        assertEquals(0, deadRecreates.get())

        disposeLive()
    }
}
