package com.webtoapp.embedded

import android.content.Context
import com.webtoapp.core.logging.AppLogger
import com.webtoapp.core.nodejs.NodeServiceClient
import com.webtoapp.core.port.PortManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * 工作台进程唯一的 Node.js 会话租约与串行控制队列。
 *
 * 消除 `PortManager.registerStopHandler` 内的 `Thread + join(500L)` 与 `GlobalScope.launch`：
 * - 所有 Start / Stop / Cancel / Death 事件在单一 IO 消费者中串行处理；
 * - 每次启动绑定唯一 (serial, connection, requestId) 租约，端口释放前校验归属，防止旧停止释放新复用端口；
 * - 定向停止严格区分 Confirmed / Ignored / NotConnected / SendFailed / TimedOut / Unknown，未知状态不假报已停。
 */
internal object StudioNodeSession {
    private const val TAG = "StudioNodeSession"

    internal data class Lease(
        val serial: Long,
        val connection: Long,
        val requestId: String,
        val port: Int,
    )

    internal sealed interface StopResult {
        data object Confirmed : StopResult
        data object Ignored : StopResult
        data object NotConnected : StopResult
        data object SendFailed : StopResult
        data object TimedOut : StopResult
        data object Unknown : StopResult
    }

    internal interface Transport {
        fun connectionEpoch(): Long
        fun isPortOwnedBy(port: Int, ownerTag: String): Boolean
        fun trackPort(port: Int, ownerTag: String, onStop: () -> Unit)
        fun releasePort(port: Int)
        suspend fun sendTargetedStop(requestId: String, connection: Long): StopResult
        suspend fun queryServerRunning(): Boolean?
    }

    private sealed interface Command {
        data class BeginStart(
            val serial: Long,
            val requestId: String,
            val ownerTag: String,
            val result: CompletableDeferred<Lease?>,
        ) : Command

        data class BindPort(
            val lease: Lease,
            val port: Int,
            val ownerTag: String,
            val onExternalStop: (Lease) -> Unit,
            val result: CompletableDeferred<Lease?>,
        ) : Command

        data class Stop(
            val lease: Lease,
            val result: CompletableDeferred<StopResult>,
        ) : Command

        data class CancelStart(
            val lease: Lease,
            val sentToService: Boolean,
            val result: CompletableDeferred<Unit>,
        ) : Command

        data class ServiceDied(
            val connection: Long,
            val result: CompletableDeferred<Unit>,
        ) : Command
    }

    internal class Controller(
        private val transport: Transport,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        private val commands = Channel<Command>(Channel.UNLIMITED)
        private val serialCounter = AtomicLong(0L)

        @Volatile
        private var active: Lease? = null
        private var activeOwnerTag: String? = null
        private val releasingSerials = mutableSetOf<Long>()
        private val cancelledSerials = mutableSetOf<Long>()
        private var blockedUnknownSerial: Long? = null

        init {
            scope.launch {
                for (cmd in commands) {
                    try {
                        when (cmd) {
                            is Command.BeginStart -> handleBeginStart(cmd)
                            is Command.BindPort -> handleBindPort(cmd)
                            is Command.Stop -> handleStop(cmd)
                            is Command.CancelStart -> handleCancelStart(cmd)
                            is Command.ServiceDied -> handleServiceDied(cmd)
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "Node session command failed: type=${e.javaClass.simpleName}")
                    }
                }
            }
        }

        fun currentLease(): Lease? = active

        fun isBlockedByUnknownStop(): Boolean = blockedUnknownSerial != null

        suspend fun beginStart(ownerTag: String, requestId: String = UUID.randomUUID().toString()): Lease? {
            val serial = serialCounter.incrementAndGet()
            val deferred = CompletableDeferred<Lease?>()
            commands.trySend(Command.BeginStart(serial, requestId, ownerTag, deferred)).getOrThrow()
            return deferred.await()
        }

        suspend fun bindPort(lease: Lease, port: Int, ownerTag: String): Lease? {
            val deferred = CompletableDeferred<Lease?>()
            commands.trySend(
                Command.BindPort(
                    lease = lease,
                    port = port,
                    ownerTag = ownerTag,
                    onExternalStop = { target -> stop(target) },
                    result = deferred,
                ),
            ).getOrThrow()
            return deferred.await()
        }

        fun stop(lease: Lease): CompletableDeferred<StopResult> {
            val deferred = CompletableDeferred<StopResult>()
            commands.trySend(Command.Stop(lease, deferred)).getOrThrow()
            return deferred
        }

        fun cancelStart(lease: Lease, sentToService: Boolean): CompletableDeferred<Unit> {
            val deferred = CompletableDeferred<Unit>()
            commands.trySend(Command.CancelStart(lease, sentToService, deferred)).getOrThrow()
            return deferred
        }

        fun onServiceDied(connection: Long): CompletableDeferred<Unit> {
            val deferred = CompletableDeferred<Unit>()
            commands.trySend(Command.ServiceDied(connection, deferred)).getOrThrow()
            return deferred
        }

        private suspend fun handleBeginStart(cmd: Command.BeginStart) {
            // 若前一次停止处于未知状态，必须先经 queryStatus 核实服务端未运行才允许新启动，禁止放行冲突重启。
            if (blockedUnknownSerial != null) {
                val running = runCatching { transport.queryServerRunning() }.getOrNull()
                if (running == false) {
                    blockedUnknownSerial = null
                } else {
                    cmd.result.complete(null)
                    return
                }
            }
            val lease = Lease(
                serial = cmd.serial,
                connection = transport.connectionEpoch(),
                requestId = cmd.requestId,
                port = 0,
            )
            active = lease
            activeOwnerTag = cmd.ownerTag
            cmd.result.complete(lease)
        }

        private suspend fun handleBindPort(cmd: Command.BindPort) {
            val current = active
            if (current == null || current.serial != cmd.lease.serial || current.requestId != cmd.lease.requestId) {
                // 过期/被取代的启动回包，若已拿到端口则定向清理旧请求，绝不发布给当前状态。
                if (cmd.lease.connection == transport.connectionEpoch()) {
                    transport.sendTargetedStop(cmd.lease.requestId, cmd.lease.connection)
                }
                cmd.result.complete(null)
                return
            }
            if (cmd.lease.serial in cancelledSerials) {
                cancelledSerials.remove(cmd.lease.serial)
                val bound = current.copy(port = cmd.port)
                active = bound
                applyStop(bound)
                cmd.result.complete(null)
                return
            }
            val bound = current.copy(port = cmd.port)
            active = bound
            activeOwnerTag = cmd.ownerTag
            if (cmd.port > 0) {
                transport.trackPort(cmd.port, cmd.ownerTag) {
                    // PortManager.release 重入时仅异步投递同一个租约，严禁阻塞调用线程。
                    cmd.onExternalStop(bound)
                }
            }
            cmd.result.complete(bound)
        }

        private suspend fun handleStop(cmd: Command.Stop) {
            val result = applyStop(cmd.lease)
            cmd.result.complete(result)
        }

        private suspend fun handleCancelStart(cmd: Command.CancelStart) {
            val current = active
            if (current == null || current.serial != cmd.lease.serial) {
                cmd.result.complete(Unit)
                return
            }
            if (!cmd.sentToService) {
                // 未向远端发包，直接撤销零端口租约，不发 STOP。
                active = null
                activeOwnerTag = null
                cmd.result.complete(Unit)
                return
            }
            // 已发包的慢启动记录撤销意图并尝试定向停止；若后续仍收到回包，将在 BindPort 自动清理。
            cancelledSerials.add(cmd.lease.serial)
            applyStop(current)
            cmd.result.complete(Unit)
        }

        private fun handleServiceDied(cmd: Command.ServiceDied) {
            val current = active
            if (current != null && current.connection == cmd.connection) {
                releaseOwnedPortOnce(current)
                active = null
                activeOwnerTag = null
                releasingSerials.remove(current.serial)
                cancelledSerials.remove(current.serial)
            }
            if (blockedUnknownSerial != null) {
                // 服务端进程死亡本身证明旧实例已终止。
                blockedUnknownSerial = null
            }
            cmd.result.complete(Unit)
        }

        private suspend fun applyStop(old: Lease): StopResult {
            val current = active
            if (current == null || current.serial != old.serial || current.requestId != old.requestId) {
                return StopResult.Ignored
            }
            if (old.connection != transport.connectionEpoch()) {
                releaseOwnedPortOnce(current)
                active = null
                activeOwnerTag = null
                releasingSerials.remove(current.serial)
                return StopResult.NotConnected
            }
            if (current.port > 0) {
                releaseOwnedPortOnce(current)
            }
            val rawResult = transport.sendTargetedStop(current.requestId, current.connection)
            val resolved = when (rawResult) {
                StopResult.Confirmed, StopResult.Ignored, StopResult.NotConnected -> rawResult
                StopResult.TimedOut, StopResult.SendFailed, StopResult.Unknown -> {
                    // 超时不自动重发；经 queryStatus 或连接代际变化核对是否已停止。
                    if (current.connection != transport.connectionEpoch()) {
                        StopResult.NotConnected
                    } else {
                        val running = runCatching { transport.queryServerRunning() }.getOrNull()
                        if (running == false) StopResult.Confirmed else StopResult.Unknown
                    }
                }
            }
            if (active?.serial == current.serial) {
                finishStop(current, resolved)
            }
            return resolved
        }

        private fun finishStop(old: Lease, result: StopResult) {
            releasingSerials.remove(old.serial)
            when (result) {
                StopResult.Confirmed, StopResult.Ignored, StopResult.NotConnected -> {
                    active = null
                    activeOwnerTag = null
                    if (blockedUnknownSerial == old.serial) blockedUnknownSerial = null
                }
                StopResult.TimedOut, StopResult.SendFailed, StopResult.Unknown -> {
                    // 未知停止状态保留阻断标记，不允许冲突重启假装已停。
                    active = null
                    activeOwnerTag = null
                    blockedUnknownSerial = old.serial
                }
            }
        }

        private fun releaseOwnedPortOnce(lease: Lease) {
            if (lease.port <= 0) return
            if (!releasingSerials.add(lease.serial)) return
            val expectedOwner = activeOwnerTag ?: return
            if (transport.isPortOwnedBy(lease.port, expectedOwner)) {
                runCatching { transport.releasePort(lease.port) }
            }
        }

        fun close() {
            commands.close()
            scope.cancel()
        }
    }

    private class DefaultTransport(private val appContext: Context) : Transport {
        override fun connectionEpoch(): Long = NodeServiceClient.currentConnectionEpoch()

        override fun isPortOwnedBy(port: Int, ownerTag: String): Boolean =
            PortManager.getAllocation(port)?.owner == ownerTag

        override fun trackPort(port: Int, ownerTag: String, onStop: () -> Unit) {
            PortManager.trackExternal(
                port = port,
                owner = ownerTag,
                range = PortManager.PortRange.NODEJS,
            )
            PortManager.registerStopHandler(port) {
                onStop()
            }
        }

        override fun releasePort(port: Int) {
            PortManager.release(port)
        }

        override suspend fun sendTargetedStop(requestId: String, connection: Long): StopResult =
            NodeServiceClient.sendTargetedStop(requestId = requestId, connection = connection)

        override suspend fun queryServerRunning(): Boolean? =
            runCatching { NodeServiceClient.queryStatus(appContext).serverRunning }.getOrNull()
    }

    @Volatile
    private var defaultController: Controller? = null

    fun get(context: Context): Controller {
        defaultController?.let { return it }
        return synchronized(this) {
            defaultController ?: Controller(DefaultTransport(context.applicationContext)).also {
                defaultController = it
            }
        }
    }
}
