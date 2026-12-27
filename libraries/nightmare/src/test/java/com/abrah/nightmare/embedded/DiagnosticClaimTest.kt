package com.abrah.nightmare.embedded

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.LocaleList
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.CrashReport
import com.abrah.nightmare.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticClaimTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @After
    fun reset() = GenerationPreparation.resetForTest()

    @Test
    fun staleAcknowledgementCannotReleaseTheReportAfterRetry() = runTest {
        val report = CrashReport.Report(5L, "fixture", null, "trace".repeat(1024))
        var reads = 0
        GenerationPreparation.resetForTest(StandardTestDispatcher(testScheduler)) {
            reads++
            report
        }
        val failure = runCatching { GenerationPreparation.await(app) { throw IOException() } }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals(0, reads)
        val previous = GenerationPreparation.currentEpoch()
        assertTrue(GenerationPreparation.retryFailed(previous))
        GenerationPreparation.await(app) {}
        val current = GenerationPreparation.currentEpoch()
        assertTrue(current > previous)
        GenerationPreparation.acknowledge(previous)
        assertSame(report, GenerationPreparation.peek())
        // 构造未完成的窗口退出，下一位等待者仍可读原报告。
        GenerationPreparation.await(app) { error("must not initialize twice") }
        assertSame(report, GenerationPreparation.peek())
        GenerationPreparation.acknowledge(current)
        assertNull(GenerationPreparation.peek())
        assertFalse(GenerationPreparation.retryFailed(current))
        assertEquals(1, reads)
    }

    @Test
    fun diagnosticFailureFinishesPreparationWithoutExposingOrRereadingTheTrace() = runTest {
        var reads = 0
        GenerationPreparation.resetForTest(StandardTestDispatcher(testScheduler)) {
            reads++
            throw IOException("private trace")
        }
        GenerationPreparation.await(app) {}
        val epoch = GenerationPreparation.currentEpoch()
        assertNull(GenerationPreparation.peek())
        assertEquals("IOException", GenerationPreparation.lastDiagnosticError())
        assertFalse(GenerationPreparation.retryFailed(epoch))
        GenerationPreparation.acknowledge(epoch)
        GenerationPreparation.await(app) { error("diagnostics must be terminal") }
        assertEquals(1, reads)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en")
class GenerationLanguageProjectionTest {
    @get:Rule val rule = createComposeRule()
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    @After
    fun reset() {
        NightmareLocales.resetForTest()
        NightmareContext.wrap(app).getSharedPreferences(NightmareLocales.PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    // 模拟 Activity 已在准备页取过一次资源，写入后仍持有旧引用。
    private fun cachedWindow(): Context {
        val module = app.baseContext as NightmareContext
        val cached = module.resources
        return object : ContextWrapper(module) {
            override fun getResources(): Resources = cached
        }
    }

    @Test
    fun failedLatestWriteDoesNotRecreateOrOverrideThePreviousSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        NightmareLocales.resetForTest(dispatcher, dispatcher) { prefs, tags ->
            prefs.edit().putString(NightmareLocales.TAGS, tags).apply()
            tags != "zh"
        }
        val window = cachedWindow()
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.registry.currentState = Lifecycle.State.RESUMED
        var recreates = 0
        val dispose = NightmareLocales.observeOwner(window, owner) { recreates++ }
        try {
            val locales = NightmareLocales(window)
            val first = async(start = CoroutineStart.UNDISPATCHED) { locales.save(LocaleList.forLanguageTags("ru")) }
            val last = async(start = CoroutineStart.UNDISPATCHED) { locales.save(LocaleList.forLanguageTags("zh")) }
            advanceUntilIdle()
            assertTrue(first.await().isSuccess)
            assertTrue(last.await().isFailure)
            assertEquals(0, recreates)
            assertEquals("en", window.resources.configuration.locales[0].language)
            val module = NightmareLocales.resourceContext(window)
            assertEquals("ru", module.resources.configuration.locales[0].language)
            assertEquals("Есть несохранённые изменения", module.getString(R.string.kiyori_gen_drawer_unsaved))
            assertEquals("Сведения об устройстве", module.getString(R.string.kiyori_gen_device_info))
            assertEquals("Записей: 12", module.getString(R.string.kiyori_gen_log_count, 12))
        } finally {
            dispose()
        }
    }

    @Test
    fun existingWindowUsesConfirmedLanguageWhilePreparingRetryingAndOpeningLogs() {
        val window = cachedWindow()
        val gate = CompletableDeferred<Unit>()
        var attempts = 0
        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides window,
                LocalDensity provides Density(LocalDensity.current.density, 2f),
            ) {
                MaterialTheme {
                    Box(Modifier.size(280.dp, 160.dp)) {
                        ImageGenerationStartup(initialize = {
                            gate.await()
                            if (++attempts == 1) throw IOException()
                        }) { GenerationLogButton(onClick = {}) }
                    }
                }
            }
        }
        rule.onNodeWithText("Preparing image generation…").assertExists()
        runBlocking { assertTrue(NightmareLocales(window).save(LocaleList.forLanguageTags("ru")).isSuccess) }
        rule.onNodeWithText("Подготовка генерации изображений…").assertExists()
        gate.complete(Unit)
        rule.onNodeWithText("Повторить").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Журнал").assertIsDisplayed()
        assertEquals(2, attempts)
        assertEquals("en", window.resources.configuration.locales[0].language)
    }
}
