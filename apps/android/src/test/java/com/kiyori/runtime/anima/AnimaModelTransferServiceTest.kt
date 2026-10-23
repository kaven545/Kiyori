package com.kiyori.runtime.anima

import android.app.Application
import android.content.Intent
import android.os.Looper
import com.kiyori.data.anima.AnimaModelRepository
import com.kiyori.data.anima.AnimaModelTransferSession
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnimaModelTransferServiceTest {
    private lateinit var repository: AnimaModelRepository

    @Before fun prepare() {
        AnimaModelRepository::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        repository = AnimaModelRepository.get(RuntimeEnvironment.getApplication())
        runBlocking { withTimeout(5_000) { repository.state.first { it.operation == null } } }
    }

    private fun installSession(): AnimaModelTransferSession = AnimaModelTransferSession(AtomicBoolean(false)).also {
        AnimaModelRepository::class.java.getDeclaredField("transferSession").apply { isAccessible = true }.set(repository, it)
    }

    private fun start(session: AnimaModelTransferSession) = Intent().setAction(AnimaModelTransferService.START)
        .putExtra(AnimaModelTransferService.ID, session.id)

    @Test fun foregroundGateAndCancellationIdentitySurviveANewerCancelStartId() {
        val session = installSession()
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        val service = controller.get()
        try {
            service.onStartCommand(start(session), 0, 1)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(session.foregroundReady.isCompleted)
            assertFalse(session.cancelled.get())
            assertNotNull(shadowOf(service).lastForegroundNotification)
            assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, service.foregroundServiceType)
            service.onStartCommand(Intent().setAction(AnimaModelTransferService.CANCEL)
                .putExtra(AnimaModelTransferService.ID, "stale-id"), 0, 2)
            assertFalse(session.cancelled.get())
            service.onStartCommand(Intent().setAction(AnimaModelTransferService.CANCEL)
                .putExtra(AnimaModelTransferService.ID, session.id), 0, 3)
            assertTrue(session.cancelled.get())
            session.finished.complete(Unit)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(3, shadowOf(service).stopSelfResultId)
            assertNull(session.failureCode)
        } finally { controller.destroy() }
    }

    @Test fun timeoutStopsServiceImmediatelyAndPreservesTimeoutCauseAcrossDestroy() {
        val session = installSession()
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        val service = controller.get()
        service.onStartCommand(start(session), 0, 1)
        service.onTimeout(1, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(session.cancelled.get())
        controller.destroy()
        assertEquals("ANIMA_TRANSFER_TIMEOUT", session.failureCode)
    }

    @Test fun unexpectedDestroyCancelsWorkButNormalCompletionDoesNot() {
        val session = installSession()
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        controller.get().onStartCommand(start(session), 0, 1)
        controller.destroy()
        assertTrue(session.cancelled.get())
        assertEquals("ANIMA_TRANSFER_SERVICE_STOPPED", session.failureCode)
    }

    @Test fun platformForegroundDenialRejectsGateWithoutStartingTransfer() {
        val session = installSession()
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        val service = controller.get()
        try {
            shadowOf(service).setThrowInStartForeground(SecurityException("synthetic foreground denial"))
            service.onStartCommand(start(session), 0, 1)
            assertTrue(session.foregroundReady.isCompleted)
            assertTrue(session.cancelled.get())
            assertEquals("ANIMA_TRANSFER_FOREGROUND_FAILED", session.failureCode)
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { controller.destroy() }
    }

    @Test fun oldCompletionDoesNotStopANewerSession() {
        val first = installSession()
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        val service = controller.get()
        try {
            service.onStartCommand(start(first), 0, 1)
            val firstCancel = shadowOf(service).lastForegroundNotification.actions.single().actionIntent
            Thread { first.finished.complete(Unit) }.apply { start(); join() }
            val second = installSession()
            service.onStartCommand(start(second), 0, 2)
            val secondCancel = shadowOf(service).lastForegroundNotification.actions.single().actionIntent
            assertFalse(firstCancel == secondCancel)
            assertEquals(first.id, shadowOf(firstCancel).savedIntent.getStringExtra(AnimaModelTransferService.ID))
            assertEquals(second.id, shadowOf(secondCancel).savedIntent.getStringExtra(AnimaModelTransferService.ID))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(shadowOf(service).isStoppedBySelf)
            assertFalse(second.cancelled.get())
            second.finished.complete(Unit)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { controller.destroy() }
    }

    @Test fun repositoryWaitsForForegroundAndClosesSessionWhenActionFails() {
        val entered = CountDownLatch(1)
        val failed = AtomicReference<Throwable?>()
        val method = AnimaModelRepository::class.java.getDeclaredMethod("withForegroundTransfer",
            AtomicBoolean::class.java, Function0::class.java).apply { isAccessible = true }
        val action: () -> Unit = { entered.countDown(); throw IllegalStateException("ANIMA_TEST_ACTION_FAILED") }
        val worker = Thread {
            try { method.invoke(repository, AtomicBoolean(false), action) }
            catch (failure: java.lang.reflect.InvocationTargetException) { failed.set(failure.cause) }
        }.apply { start() }
        val app = shadowOf(RuntimeEnvironment.getApplication())
        var intent: Intent? = null
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (intent == null && System.nanoTime() < deadline) { intent = app.nextStartedService; Thread.yield() }
        assertNotNull(intent)
        assertEquals(1L, entered.count)
        val session = requireNotNull(repository.foregroundTransfer(requireNotNull(intent).getStringExtra(AnimaModelTransferService.ID)!!))
        val controller = Robolectric.buildService(AnimaModelTransferService::class.java).create()
        try {
            controller.get().onStartCommand(intent, 0, 1)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            worker.join(5_000)
            assertFalse(worker.isAlive)
            assertEquals("ANIMA_TEST_ACTION_FAILED", failed.get()?.message)
            assertTrue(session.finished.isCompleted)
            assertNull(repository.foregroundTransfer(session.id))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        } finally { session.cancel(); worker.join(5_000); controller.destroy() }
    }
}
