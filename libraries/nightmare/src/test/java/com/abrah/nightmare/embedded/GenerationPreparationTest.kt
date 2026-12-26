package com.abrah.nightmare.embedded

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.CrashReport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GenerationPreparationTest {

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private class FakeHarnessVm(val crashReport: CrashReport.Report?) : ViewModel()

    @After
    fun tearDown() {
        GenerationPreparation.resetForTest()
    }

    @Test
    fun rotationDoesNotConsumeTwice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prepareCalls = AtomicInteger(0)
        val pendingCalls = AtomicInteger(0)
        val report = CrashReport.Report(1000L, "crash", "rendering", "long trace")
        val gate = CompletableDeferred<Unit>()
        GenerationPreparation.resetForTest(
            dispatcher = dispatcher,
            pending = {
                pendingCalls.incrementAndGet()
                report
            },
        )

        // 等待者被取消（模拟加载中退出/旋转）不能取消进程级准备与取证
        val firstWaiter = launch {
            GenerationPreparation.await(app) {
                prepareCalls.incrementAndGet()
                gate.await()
            }
        }
        advanceUntilIdle()
        assertEquals(1, prepareCalls.get())
        firstWaiter.cancel()
        advanceUntilIdle()

        val secondWaiter = async {
            GenerationPreparation.await(app) {
                prepareCalls.incrementAndGet()
            }
        }
        gate.complete(Unit)
        advanceUntilIdle()
        secondWaiter.await()

        assertEquals(1, prepareCalls.get())
        assertEquals(1, pendingCalls.get())
        assertEquals(report, GenerationPreparation.peek())

        // 模拟第一个窗口使用 ViewModelStore 构造 VM 并立即 acknowledge 释放长 trace
        val storeA = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val epoch = GenerationPreparation.currentEpoch()
                return FakeHarnessVm(GenerationPreparation.peek()).also {
                    GenerationPreparation.acknowledge(epoch)
                } as T
            }
        }
        val vm1 = ViewModelProvider(storeA, factory)[FakeHarnessVm::class.java]
        assertEquals(report, vm1.crashReport)
        assertNull("acknowledge must release the ticket immediately", GenerationPreparation.peek())

        // 旋转复用同一 ViewModelStore：initializer 不再次执行，原 report 仍由 VM 持有
        val vm1Reused = ViewModelProvider(storeA, factory)[FakeHarnessVm::class.java]
        assertSame(vm1, vm1Reused)
        assertEquals(report, vm1Reused.crashReport)

        // 关闭后重开新窗口（第二个 ViewModelStore）：不二次读取 last exit，peek 为 null
        val storeB = ViewModelStore()
        val vm2 = ViewModelProvider(storeB, factory)[FakeHarnessVm::class.java]
        assertNull(vm2.crashReport)
        assertEquals(1, pendingCalls.get())
    }

    @Test
    fun failureBeforePendingCanRetry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prepareCalls = AtomicInteger(0)
        val pendingCalls = AtomicInteger(0)
        GenerationPreparation.resetForTest(
            dispatcher = dispatcher,
            pending = {
                pendingCalls.incrementAndGet()
                CrashReport.Report(2000L, "native crash", null, null)
            },
        )

        val firstAttempt = runCatching {
            GenerationPreparation.await(app) {
                if (prepareCalls.incrementAndGet() == 1) {
                    throw IOException("disk unavailable")
                }
            }
        }
        assertTrue(firstAttempt.isFailure)
        assertEquals("Failure before pending must read CrashReport zero times", 0, pendingCalls.get())
        assertNull(GenerationPreparation.peek())

        val failedEpoch = GenerationPreparation.currentEpoch()
        assertTrue(GenerationPreparation.retryFailed(failedEpoch))

        GenerationPreparation.await(app) {
            prepareCalls.incrementAndGet()
        }

        assertEquals(2, prepareCalls.get())
        assertEquals(1, pendingCalls.get())
        assertEquals(2000L, GenerationPreparation.peek()?.whenMs)
    }

    @Test
    fun emptyReportIsTerminal() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pendingCalls = AtomicInteger(0)
        GenerationPreparation.resetForTest(
            dispatcher = dispatcher,
            pending = {
                pendingCalls.incrementAndGet()
                null
            },
        )

        val first = async { GenerationPreparation.await(app) {} }
        advanceUntilIdle()
        first.await()
        assertNull(GenerationPreparation.peek())
        assertEquals(1, pendingCalls.get())

        val epoch = GenerationPreparation.currentEpoch()
        GenerationPreparation.acknowledge(epoch)
        // 空报告同样是成功终态，不允许 retryFailed 清空并重跑
        assertFalse(GenerationPreparation.retryFailed(epoch))

        val second = async { GenerationPreparation.await(app) {} }
        advanceUntilIdle()
        second.await()
        assertEquals(1, pendingCalls.get())
    }

    @Test
    fun intentDuringLoadingRunsOnce() {
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
        val ops = ViewModelProvider(owner)[PendingOpViewModel::class.java]

        fun acceptIntent(intent: Intent?) {
            intent ?: return
            if (intent.component?.className != "com.abrah.nightmare.HarnessEntry") return
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            val op = intent.getStringExtra("op") ?: return
            intent.removeExtra("op")
            ops.enqueue(op + (intent.getStringExtra("arg")?.let { "\u0000$it" } ?: ""))
        }

        // 历史启动标志不得入队
        val historyIntent = Intent().apply {
            component = ComponentName(app.packageName, "com.abrah.nightmare.HarnessEntry")
            flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
            putExtra("op", "model_delete")
        }
        acceptIntent(historyIntent)
        assertNull(ops.pending)
        assertEquals(0, ops.nonce)

        // 加载期冷启 + onNewIntent：保留最后有效请求并递增 nonce，EXTRA_OP 已从 Intent 移除
        val initialIntent = Intent().apply {
            component = ComponentName(app.packageName, "com.abrah.nightmare.HarnessEntry")
            putExtra("op", "health")
        }
        acceptIntent(initialIntent)
        assertFalse(initialIntent.hasExtra("op"))
        assertEquals(1, ops.nonce)

        val newIntent = Intent().apply {
            component = ComponentName(app.packageName, "com.abrah.nightmare.HarnessEntry")
            putExtra("op", "dit_bench")
            putExtra("arg", "t2i,20")
        }
        acceptIntent(newIntent)
        assertEquals(2, ops.nonce)

        // 旋转后同一 ViewModelStore 取回仍保持未消费状态，但仅可被当前 nonce 消费一次
        val opsAfterRotation = ViewModelProvider(owner)[PendingOpViewModel::class.java]
        assertSame(ops, opsAfterRotation)
        assertNull("Stale nonce must not consume", opsAfterRotation.takeIfCurrent(1))
        assertEquals("dit_bench\u0000t2i,20", opsAfterRotation.takeIfCurrent(2))
        assertNull("Consumed nonce must never replay after rotation", opsAfterRotation.takeIfCurrent(2))
    }
}
