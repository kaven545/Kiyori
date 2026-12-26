package com.webtoapp.embedded

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioNodeSessionTest {

    private class FakeTransport : StudioNodeSession.Transport {
        var epoch: Long = 1L
        val portOwners = mutableMapOf<Int, String>()
        val stopHandlers = mutableMapOf<Int, () -> Unit>()
        val releasedPorts = mutableListOf<Int>()
        val stopCalls = mutableListOf<Pair<String, Long>>()
        var nextStopResult: StudioNodeSession.StopResult = StudioNodeSession.StopResult.Confirmed
        var serverRunningAnswer: Boolean? = false

        override fun connectionEpoch(): Long = epoch

        override fun isPortOwnedBy(port: Int, ownerTag: String): Boolean = portOwners[port] == ownerTag

        override fun trackPort(port: Int, ownerTag: String, onStop: () -> Unit) {
            portOwners[port] = ownerTag
            stopHandlers[port] = onStop
        }

        override fun releasePort(port: Int) {
            releasedPorts += port
            portOwners.remove(port)
            stopHandlers.remove(port)
        }

        override suspend fun sendTargetedStop(
            requestId: String,
            connection: Long,
        ): StudioNodeSession.StopResult {
            stopCalls += requestId to connection
            return nextStopResult
        }

        override suspend fun queryServerRunning(): Boolean? = serverRunningAnswer
    }

    @Test
    fun staleStopCannotReleaseReusedPort() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeTransport()
        val controller = StudioNodeSession.Controller(transport, dispatcher)
        try {
            val lease1 = requireNotNull(controller.beginStart("nodejs:appA", "req-1"))
            val bound1 = requireNotNull(controller.bindPort(lease1, 8081, "nodejs:appA"))
            assertEquals(8081, bound1.port)

            // 启动新租约并复用了同一端口 8081
            val lease2 = requireNotNull(controller.beginStart("nodejs:appB", "req-2"))
            val bound2 = requireNotNull(controller.bindPort(lease2, 8081, "nodejs:appB"))
            assertEquals("nodejs:appB", transport.portOwners[8081])

            // 迟到的旧租约停止请求必须被忽略，绝不能释放新租约复用的端口 8081
            val staleResult = controller.stop(bound1)
            advanceUntilIdle()
            assertEquals(StudioNodeSession.StopResult.Ignored, staleResult.await())
            assertEquals("nodejs:appB", transport.portOwners[8081])
            assertTrue(transport.releasedPorts.isEmpty())
            assertTrue(transport.stopCalls.isEmpty())
            assertEquals(bound2, controller.currentLease())
        } finally {
            controller.close()
        }
    }

    @Test
    fun pendingDeathAndLateAck() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeTransport()
        val controller = StudioNodeSession.Controller(transport, dispatcher)
        try {
            // 1. 已发包的启动在回包前取消，迟到的 bindPort 必须定向停止而不发布给当前状态
            val pending = requireNotNull(controller.beginStart("nodejs:slow", "req-slow"))
            val cancelDeferred = controller.cancelStart(pending, sentToService = true)
            advanceUntilIdle()
            cancelDeferred.await()

            val lateBound = controller.bindPort(pending, 8090, "nodejs:slow")
            assertNull(lateBound)
            assertNull(controller.currentLease())
            assertTrue(transport.stopCalls.any { it.first == "req-slow" })

            // 2. 停止超时且服务端仍报告运行中 -> 未知停止阻断后续重启，直到确认停机或进程死亡
            val lease2 = requireNotNull(controller.beginStart("nodejs:app2", "req-2"))
            val bound2 = requireNotNull(controller.bindPort(lease2, 8091, "nodejs:app2"))
            transport.nextStopResult = StudioNodeSession.StopResult.TimedOut
            transport.serverRunningAnswer = true

            val stop2 = controller.stop(bound2)
            advanceUntilIdle()
            assertEquals(StudioNodeSession.StopResult.Unknown, stop2.await())
            assertTrue(controller.isBlockedByUnknownStop())

            // 阻断期间新启动返回 null，不放行冲突重启
            assertNull(controller.beginStart("nodejs:app3", "req-3"))

            // 服务端进程死亡解除未知阻断，恢复正常启动，且服务死亡后同步释放归属端口
            val died = controller.onServiceDied(transport.epoch)
            advanceUntilIdle()
            died.await()
            assertFalse(controller.isBlockedByUnknownStop())

            val lease3 = controller.beginStart("nodejs:app3", "req-3")
            assertNotNull(lease3)
            val bound3 = requireNotNull(controller.bindPort(lease3!!, 8092, "nodejs:app3"))
            assertEquals("nodejs:app3", transport.portOwners[8092])

            controller.onServiceDied(bound3.connection).await()
            assertNull(controller.currentLease())
            assertNull(transport.portOwners[8092])
        } finally {
            controller.close()
        }
    }
}
