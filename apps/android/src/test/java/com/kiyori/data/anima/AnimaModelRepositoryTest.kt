package com.kiyori.data.anima

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnimaModelRepositoryTest {
    private lateinit var repository: AnimaModelRepository

    @Before fun prepare() {
        repository = newRepository()
        awaitIdle(null)
    }

    private fun newRepository(): AnimaModelRepository {
        val constructor = AnimaModelRepository::class.java.getDeclaredConstructor(Context::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(RuntimeEnvironment.getApplication())
    }

    @Test fun documentCallbackBeforeRecoveryFinishesStillExecutesItsFrozenIdentity() {
        repository = newRepository()
        repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "callback-model-unknown")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        assertFalse(repository.state.value.cancellable)
    }

    @Test fun unknownIdentityIsRejectedBeforeOpeningDocumentsOrNetwork() {
        repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "unknown-model")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        repository.downloadArchive("https://must-not-contact.invalid/model.zip", "unknown-model")
        awaitIdle("ANIMA_MODEL_UNKNOWN")
        assertEquals(AnimaModelCatalog.entries, repository.state.value.models.map { it.catalog })
        assertFalse(repository.state.value.models.any { it.installed })
    }

    @Test fun supportedIdentityKeepsDocumentAndHttpsPolicy() {
        val id = AnimaModelCatalog.turbo512.id
        repository.importArchive(Uri.parse("file:///must-not-open/model.zip"), id)
        awaitIdle("ANIMA_IMPORT_DOCUMENT_REQUIRED")
        repository.downloadArchive("http://must-not-contact.invalid/model.zip", id)
        awaitIdle("ANIMA_DOWNLOAD_HTTPS_REQUIRED")
        assertFalse(repository.state.value.models.any { it.installed })
    }

    @Test fun overlappingCommandReportsBusyAndNeverStartsSecondOperation() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val operation: (AtomicBoolean) -> Unit = { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
        val finished: () -> Unit = {}
        val method = AnimaModelRepository::class.java.getDeclaredMethod("operate", String::class.java,
            Boolean::class.javaPrimitiveType, Function0::class.java, Function1::class.java)
        method.isAccessible = true
        method.invoke(repository, "受控串行操作", true, finished, operation)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repository.importArchive(Uri.parse("content://must-not-open/model.zip"), "unknown-model")
            assertEquals("ANIMA_MODEL_BUSY", repository.state.value.errorCode)
        } finally { release.countDown() }
        awaitIdle("ANIMA_MODEL_BUSY")
    }

    @Test fun foregroundSetupFailureNeverRunsTransferActionAndReleasesSession() {
        val app = RuntimeEnvironment.getApplication()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName? = throw SecurityException("synthetic denial")
        }
        val constructor = AnimaModelRepository::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        repository = constructor.newInstance(context)
        awaitIdle(null)
        val method = AnimaModelRepository::class.java.getDeclaredMethod("withForegroundTransfer",
            AtomicBoolean::class.java, Function0::class.java).apply { isAccessible = true }
        val entered = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val action: () -> Unit = { entered.set(true) }
        try {
            method.invoke(repository, cancelled, action)
            throw AssertionError("foreground denial must fail before transfer")
        } catch (failure: java.lang.reflect.InvocationTargetException) {
            assertEquals("ANIMA_TRANSFER_FOREGROUND_FAILED", failure.cause?.message)
        }
        assertFalse(entered.get())
        assertTrue(cancelled.get())
        val field = AnimaModelRepository::class.java.getDeclaredField("transferSession").apply { isAccessible = true }
        assertEquals(null, field.get(repository))
    }

    private fun awaitIdle(error: String?) = runBlocking {
        withTimeout(5_000) { repository.state.first { it.operation == null && it.errorCode == error } }
    }
}
