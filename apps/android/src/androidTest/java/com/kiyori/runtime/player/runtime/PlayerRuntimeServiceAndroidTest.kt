package com.kiyori.runtime.player.runtime

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.core.player.runtime.IPlayerRuntime
import com.ai.assistance.operit.core.player.runtime.IPlayerRuntimeCallback
import com.ai.assistance.operit.core.player.runtime.PlayerNetworkSnapshotObserver
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConfig
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConnection
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConnectionListener
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeMediaIdentitySnapshot
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimePlaybackSnapshot
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeService
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeTrackSnapshot
import com.ai.assistance.operit.core.player.runtime.capturePlayerNetworkSnapshot
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito

@RunWith(AndroidJUnit4::class)
class PlayerRuntimeServiceAndroidTest {
    private class BindingContext(base: Context) : ContextWrapper(base) {
        val component = ComponentName(base, PlayerRuntimeService::class.java)
        val bound = mutableListOf<ServiceConnection>()
        val released = mutableListOf<ServiceConnection>()
        var beforeReturn: (() -> Unit)? = null

        override fun getApplicationContext(): Context = this

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            bound.add(conn)
            beforeReturn?.invoke()
            return true
        }

        override fun unbindService(conn: ServiceConnection) {
            released.add(conn)
        }
    }

    private class RuntimeBinder(private val onQuery: (() -> Unit)? = null) : IBinder by Binder() {
        val runtime = Mockito.mock(IPlayerRuntime::class.java)
        lateinit var death: IBinder.DeathRecipient
        var unlinks = 0

        override fun queryLocalInterface(descriptor: String): IPlayerRuntime {
            onQuery?.invoke()
            return runtime
        }

        override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {
            death = recipient
        }

        override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean {
            assertSame(death, recipient)
            unlinks++
            return true
        }
    }

    private fun runtimeConfig() = PlayerRuntimeConfig(
        decoderBackendId = "software",
        renderingProfileId = "fast",
        gpuNextEnabled = false,
        vulkanEnabled = false,
        preciseSeeking = true,
        networkCachePolicyId = "balanced",
        subtitleScale = 1.0,
        volumeBoostEnabled = false,
        shaderFiles = emptyList(),
    )

    @Test
    fun disconnectBeforeBindReturnsReleasesOnlyTheLateRegistration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = BindingContext(instrumentation.targetContext)
        val listener = Mockito.mock(PlayerRuntimeConnectionListener::class.java)
        val connection = PlayerRuntimeConnection(context, listener)
        val stale = RuntimeBinder()
        instrumentation.runOnMainSync {
            context.beforeReturn = {
                context.beforeReturn = null
                connection.disconnect()
                connection.connect(2L, runtimeConfig())
            }
            connection.connect(1L, runtimeConfig())
            val first = context.bound.first()
            first.onServiceConnected(context.component, stale)
            first.onBindingDied(context.component)
            assertEquals(listOf(first), context.released)
            connection.disconnect()
            connection.disconnect()
            assertEquals(context.bound, context.released)
        }
        instrumentation.waitForIdleSync()
        Mockito.verifyNoInteractions(stale.runtime, listener)
    }

    @Test
    fun synchronousRebindingDuringLookupAndDispatchCannotPublishStaleCommands() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = BindingContext(instrumentation.targetContext)
        val listener = Mockito.mock(PlayerRuntimeConnectionListener::class.java)
        val connection = PlayerRuntimeConnection(context, listener)
        val first = RuntimeBinder {
            connection.disconnect()
            connection.connect(2L, runtimeConfig())
        }
        val second = RuntimeBinder()
        val third = RuntimeBinder()
        Mockito.doAnswer {
            connection.disconnect()
            connection.connect(3L, runtimeConfig())
            context.bound.last().onServiceConnected(context.component, third)
            null
        }.`when`(second.runtime).close(2L, CLOSE_COMMAND_ID)

        instrumentation.runOnMainSync {
            connection.connect(1L, runtimeConfig())
            context.bound.single().onServiceConnected(context.component, first)
            context.bound.last().onServiceConnected(context.component, second)
            assertNull(connection.close())
            assertEquals(CLOSE_COMMAND_ID, connection.close())
            connection.disconnect()
        }
        instrumentation.waitForIdleSync()
        Mockito.verifyNoInteractions(first.runtime, listener)
        Mockito.verify(second.runtime).close(2L, CLOSE_COMMAND_ID)
        Mockito.verify(third.runtime).close(3L, CLOSE_COMMAND_ID)
        assertEquals(3, context.bound.size)
        assertEquals(context.bound, context.released)
        assertEquals(listOf(1, 1, 1), listOf(first.unlinks, second.unlinks, third.unlinks))
    }

    @Test
    fun oldDeathAndReadyCannotFinishTheNextBinding() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = BindingContext(instrumentation.targetContext)
        val listener = Mockito.mock(PlayerRuntimeConnectionListener::class.java)
        val connection = PlayerRuntimeConnection(context, listener)
        val first = RuntimeBinder()
        val second = RuntimeBinder()
        instrumentation.runOnMainSync {
            connection.connect(1L, runtimeConfig())
            val old = context.bound.single()
            old.onServiceConnected(context.component, first)
            val callback = ArgumentCaptor.forClass(IPlayerRuntimeCallback::class.java)
            Mockito.verify(first.runtime).registerCallback(Mockito.eq(1L), callback.capture())
            first.death.binderDied()
            old.onServiceDisconnected(context.component)
            connection.connect(2L, runtimeConfig())
            old.onBindingDied(context.component)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) old.onNullBinding(context.component)
            context.bound.last().onServiceConnected(context.component, second)
            callback.value.onRuntimeReady(1L, 1L, INITIALIZE_COMMAND_ID, 42)
        }
        instrumentation.waitForIdleSync()
        assertEquals(1, context.released.size)
        assertEquals(1, first.unlinks)
        instrumentation.runOnMainSync {
            assertEquals(2L, connection.close())
            second.death.binderDied()
        }
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            context.bound.last().onServiceDisconnected(context.component)
            connection.disconnect()
        }
        assertEquals(context.bound, context.released)
        assertEquals(1, second.unlinks)
        Mockito.verify(listener).onRuntimeDisconnected(1L, false)
        Mockito.verify(listener).onRuntimeDisconnected(2L, false)
        Mockito.verifyNoMoreInteractions(listener)
    }

    @Test
    fun stopDuringFirstNetworkSampleAndSamplingFailureAllowCleanRegistrationAgain() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val failure = IllegalStateException("initial sample failed")
        val context = object : ContextWrapper(instrumentation.targetContext) {
            var duringSample: (() -> Unit)? = null
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? {
                if (name == Context.CONNECTIVITY_SERVICE) duringSample?.invoke()
                return super.getSystemService(name)
            }
        }
        instrumentation.runOnMainSync {
            var publications = 0
            val observer = PlayerNetworkSnapshotObserver(context, Handler(Looper.getMainLooper())) { _, _ ->
                publications++
            }
            try {
                context.duringSample = observer::stop
                observer.start()
                assertEquals(0, publications)
                context.duringSample = { throw failure }
                assertSame(failure, runCatching { observer.start() }.exceptionOrNull())
                assertEquals(0, publications)
                context.duringSample = null
                observer.start()
                assertEquals(1, publications)
            } finally {
                observer.stop()
            }
        }
    }

    @Test
    fun playerNetworkSnapshotIsPassiveRedactedAndStructurallyBounded() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val snapshot = capturePlayerNetworkSnapshot(context)
        val summary = snapshot.diagnosticSummary()

        assertTrue(summary.length < 512)
        assertFalse(summary.contains("://"))
        assertFalse(summary.contains('@'))
        assertFalse(summary.contains("networkHandle", ignoreCase = true))
        assertTrue(snapshot.ipv4DnsCount >= 0)
        assertTrue(snapshot.ipv6DnsCount >= 0)
        assertTrue(snapshot.ipv4DefaultRouteCount >= 0)
        assertTrue(snapshot.ipv6DefaultRouteCount >= 0)
        assertTrue(snapshot.proxyType in setOf("absent", "static", "pac"))
        assertTrue(snapshot.effectiveNetworkSource in setOf("absent", "active", "bound"))
        assertTrue(
            (snapshot.activeTransports + snapshot.effectiveTransports).all { transport ->
                transport in setOf("wifi", "cellular", "ethernet", "vpn", "bluetooth")
            },
        )
    }

    @Test
    fun initialize_reportsDistinctProcessAndIncreasingEventSequence() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val connected = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val networkSnapshotObserved = CountDownLatch(1)
        val runtimeCapabilityObserved = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val runtimePid = AtomicInteger(0)
        val readySequence = AtomicLong(0L)
        val closeSequence = AtomicLong(0L)
        var runtime: IPlayerRuntime? = null

        val callback =
            object : IPlayerRuntimeCallback.Stub() {
                override fun onRuntimeReady(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    processId: Int,
                ) {
                    runtimePid.set(processId)
                    readySequence.set(eventSequence)
                    ready.countDown()
                }

                override fun onCommandCompleted(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                ) {
                    if (commandId == CLOSE_COMMAND_ID) {
                        closeSequence.set(eventSequence)
                        closed.countDown()
                    }
                }

                override fun onCommandFailed(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    operation: String?,
                    message: String?,
                ) = Unit

                override fun onSurfaceAttached(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    surfaceGeneration: Long,
                ) = Unit

                override fun onSurfaceDetached(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    surfaceGeneration: Long,
                ) = Unit

                override fun onPlaybackSnapshot(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    snapshot: PlayerRuntimePlaybackSnapshot?,
                ) = Unit

                override fun onFileLoaded(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    loadCommandId: Long,
                    tracks: PlayerRuntimeTrackSnapshot?,
                ) = Unit

                override fun onMediaIdentityChanged(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    loadCommandId: Long,
                    identity: PlayerRuntimeMediaIdentitySnapshot?,
                ) = Unit

                override fun onSeek(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    loadCommandId: Long,
                ) = Unit

                override fun onPlaybackRestart(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    loadCommandId: Long,
                ) = Unit

                override fun onNaturalEnd(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    loadCommandId: Long,
                ) = Unit

                override fun onRuntimeError(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    message: String?,
                ) = Unit

                override fun onDiagnosticLog(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    level: Int,
                    tag: String?,
                    message: String?,
                ) {
                    if (tag == "PlayerNetwork" && message?.contains("reason=initial") == true) {
                        networkSnapshotObserved.countDown()
                    }
                    if (
                        message?.contains("播放器运行时能力") == true &&
                            message.contains("digest=") &&
                            message.contains("hwdecEvidence=")
                    ) {
                        runtimeCapabilityObserved.countDown()
                    }
                }

                override fun onThumbnailReady(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    positionSeconds: Double,
                    bitmap: Bitmap?,
                ) = Unit

                override fun onScreenshotCompleted(
                    runtimeGeneration: Long,
                    eventSequence: Long,
                    commandId: Long,
                    path: String?,
                ) = Unit
            }

        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    runtime = IPlayerRuntime.Stub.asInterface(service)
                    connected.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }

        val bound =
            context.bindService(
                Intent(context, PlayerRuntimeService::class.java),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        assertTrue(bound)
        try {
            assertTrue(connected.await(10, TimeUnit.SECONDS))
            val activeRuntime = requireNotNull(runtime)
            activeRuntime.registerCallback(RUNTIME_GENERATION, callback)
            activeRuntime.initialize(
                RUNTIME_GENERATION,
                INITIALIZE_COMMAND_ID,
                runtimeConfig(),
            )
            assertTrue(ready.await(20, TimeUnit.SECONDS))
            assertNotEquals(Process.myPid(), runtimePid.get())
            assertTrue(networkSnapshotObserved.await(10, TimeUnit.SECONDS))
            assertTrue(runtimeCapabilityObserved.await(10, TimeUnit.SECONDS))

            activeRuntime.close(RUNTIME_GENERATION, CLOSE_COMMAND_ID)
            assertTrue(closed.await(10, TimeUnit.SECONDS))
            assertTrue(closeSequence.get() > readySequence.get())
        } finally {
            context.unbindService(connection)
        }
    }

    private companion object {
        const val RUNTIME_GENERATION = 1L
        const val INITIALIZE_COMMAND_ID = 1L
        const val CLOSE_COMMAND_ID = 2L
    }
}
