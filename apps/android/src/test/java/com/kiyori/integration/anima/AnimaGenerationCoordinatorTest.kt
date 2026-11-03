package com.kiyori.integration.anima

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.data.anima.AnimaModelCatalog
import com.kiyori.runtime.anima.AnimaGenerationService
import com.kiyori.runtime.anima.AnimaWorkerProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AnimaGenerationCoordinatorTest {
    private lateinit var app: Application
    private lateinit var coordinator: AnimaGenerationCoordinator
    private val workerMessages = mutableListOf<Message>()

    @Before fun prepare() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("anima_output", Context.MODE_PRIVATE).edit().clear().commit()
        com.kiyori.data.anima.AnimaOutputSettingsStore::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ShadowBuild.setHardware("mt6991")
        val constructor = AnimaGenerationCoordinator::class.java.getDeclaredConstructor(Context::class.java)
        constructor.isAccessible = true
        coordinator = constructor.newInstance(app)
        val worker = Messenger(Handler(Looper.getMainLooper()) { message ->
            workerMessages += Message.obtain(message)
            true
        })
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, AnimaGenerationService::class.java), worker.binder,
        )
    }

    @Test fun cancellationBeforeBindingNeverStartsForegroundWork() {
        coordinator.start(AnimaGenerationRequest("cat", 7L, 8))
        assertTrue(coordinator.state.value.running)
        assertTrue(takeStartRequests().isEmpty())
        coordinator.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(coordinator.state.value.running)
        assertEquals("ANIMA_OPERATION_CANCELLED", coordinator.state.value.errorCode)
        assertTrue(takeStartRequests().isEmpty())
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
    }
    @Test fun portableRequestFreezesAllParametersOnTheSameWorkerAndRetainsOriginalOnPostprocessFailure() {
        ShadowBuild.setHardware("snapdragon")
        val request = com.kiyori.data.imagegeneration.LocalImageRequest("localdream-00000000-0000-0000-0000-000000000001",
            com.kiyori.data.imagegeneration.LocalImageFormat.SD15_MNN, "cat", negativePrompt = "bad", seed = 0xffff_ffffL,
            scheduler = "euler_a", useOpenCl = true, inputId = "00000000-0000-0000-0000-000000000002",
            maskId = "00000000-0000-0000-0000-000000000003")
        coordinator.startLocalImage(request)
        shadowOf(Looper.getMainLooper()).idle()
        val start = takeStartRequests().single()
        assertEquals(request, com.kiyori.data.imagegeneration.LocalImageRequest.parse(requireNotNull(start.getStringExtra("local_request"))))
        assertFalse(start.hasExtra("prompt"))
        val result = java.util.UUID.randomUUID().toString()
        val client = requireNotNull(start.getParcelableExtra(AnimaWorkerProtocol.CLIENT, Messenger::class.java))
        client.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
            putString(AnimaWorkerProtocol.ID, start.getStringExtra(AnimaWorkerProtocol.ID))
            putBoolean(AnimaWorkerProtocol.TERMINAL, true); putString(AnimaWorkerProtocol.RESULT, result)
            putString("postprocess_error", "ANIMA_LOCAL_UPSCALE_FAILED"); putInt("preview_revision", 4)
        } })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(result, coordinator.state.value.resultId)
        assertNull(coordinator.state.value.errorCode)
        assertEquals("ANIMA_LOCAL_UPSCALE_FAILED", coordinator.state.value.postprocessError)
        assertFalse(coordinator.state.value.running)
        coordinator.start(AnimaGenerationRequest("cat", 0, 8))
        assertEquals("ANIMA_DEVICE_UNSUPPORTED", coordinator.state.value.errorCode)
        assertTrue(takeStartRequests().isEmpty())
    }

    @Test fun outputDestinationIsFrozenAndItsPermissionReferenceLivesUntilTerminal() {
        val directory = "content://test.anima.output/tree/root"
        app.getSharedPreferences("anima_output", Context.MODE_PRIVATE).edit().putString("directory_uri", directory).commit()
        coordinator.start(AnimaGenerationRequest("cat", 7L, 8))
        val outputs = com.kiyori.data.anima.AnimaOutputSettingsStore.get(app)
        outputs.useLibraryOnly()
        assertTrue(com.kiyori.data.anima.AnimaOutputSettingsStore.protectedDirectories(app).contains(directory))
        shadowOf(Looper.getMainLooper()).idle()
        val start = takeStartRequests().single()
        assertEquals(directory, start.getStringExtra(AnimaWorkerProtocol.OUTPUT_DIRECTORY))
        val result = java.util.UUID.randomUUID().toString()
        val client = requireNotNull(start.getParcelableExtra(AnimaWorkerProtocol.CLIENT, Messenger::class.java))
        client.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
            putString(AnimaWorkerProtocol.ID, start.getStringExtra(AnimaWorkerProtocol.ID))
            putBoolean(AnimaWorkerProtocol.TERMINAL, true); putString(AnimaWorkerProtocol.PHASE, "完成")
            putString(AnimaWorkerProtocol.RESULT, result)
            putString(AnimaWorkerProtocol.OUTPUT_ERROR, "ANIMA_OUTPUT_PERMISSION_REQUIRED")
        } })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(result, coordinator.state.value.resultId)
        assertNull(coordinator.state.value.errorCode)
        assertEquals("ANIMA_OUTPUT_PERMISSION_REQUIRED", coordinator.state.value.outputError)
        assertFalse(com.kiyori.data.anima.AnimaOutputSettingsStore.protectedDirectories(app).contains(directory))
    }

    @Test fun legacyGraphIsRejectedBeforeBindingOrAllocatingNativeWork() {
        val legacy = AnimaModelCatalog.entries.first { !it.generationSupported }
        coordinator.start(AnimaGenerationRequest("cat", 7L, 8, modelId = legacy.id))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(coordinator.state.value.running)
        assertEquals("ANIMA_MODEL_GRAPH_REVISION_REQUIRED", coordinator.state.value.errorCode)
        assertTrue(takeStartRequests().isEmpty())
    }

    @Test fun deletingPublishedResultClearsOnlyItsReferenceWithoutStartingAnotherTask() {
        coordinator.start(AnimaGenerationRequest("cat", 19L, 8, modelId = AnimaModelCatalog.turbo512.id, cacheEnabled = false))
        shadowOf(Looper.getMainLooper()).idle()
        val start = takeStartRequests().single()
        assertFalse(start.getBooleanExtra("cache_enabled", true))
        val id = requireNotNull(start.getStringExtra(AnimaWorkerProtocol.ID))
        val image = java.util.UUID.randomUUID().toString()
        val client = requireNotNull(start.getParcelableExtra(AnimaWorkerProtocol.CLIENT, Messenger::class.java))
        client.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
            putString(AnimaWorkerProtocol.ID, id); putBoolean(AnimaWorkerProtocol.TERMINAL, true)
            putString(AnimaWorkerProtocol.PHASE, "完成"); putString(AnimaWorkerProtocol.RESULT, image)
        } })
        shadowOf(Looper.getMainLooper()).idle()
        coordinator.forgetDeletedResults(setOf(java.util.UUID.randomUUID().toString()))
        assertEquals(image, coordinator.state.value.resultId)
        coordinator.forgetDeletedResults(setOf(image))
        assertNull(coordinator.state.value.resultId)
        assertFalse(coordinator.state.value.running)
        assertTrue(takeStartRequests().isEmpty())
    }

    @Test fun boundStartFreezesRequestAndOnlyMatchingTerminalCanCompleteIt() {
        coordinator.start(AnimaGenerationRequest("cat", 19L, 12))
        shadowOf(Looper.getMainLooper()).idle()
        val start = takeStartRequests().single()
        assertEquals(AnimaWorkerProtocol.START, start.action)
        assertEquals("cat", start.getStringExtra("prompt"))
        assertEquals(19L, start.getLongExtra("seed", 0))
        assertEquals(12, start.getIntExtra("steps", 0))
        assertTrue(start.getBooleanExtra("cache_enabled", false))
        assertEquals(896, start.getIntExtra("width", 0))
        assertEquals(1152, start.getIntExtra("height", 0))
        val id = requireNotNull(start.getStringExtra(AnimaWorkerProtocol.ID))
        val client = requireNotNull(start.getParcelableExtra(AnimaWorkerProtocol.CLIENT, Messenger::class.java))
        fun terminal(requestId: String) {
            client.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
                putString(AnimaWorkerProtocol.ID, requestId)
                putBoolean(AnimaWorkerProtocol.TERMINAL, true)
                putString(AnimaWorkerProtocol.PHASE, "已取消")
                putString(AnimaWorkerProtocol.ERROR, "ANIMA_OPERATION_CANCELLED")
            } })
            shadowOf(Looper.getMainLooper()).idle()
        }
        coordinator.start(AnimaGenerationRequest("another request", 42L, 8))
        assertEquals(id, coordinator.state.value.requestId)
        assertTrue(takeStartRequests().isEmpty())
        terminal("stale-request")
        assertTrue(coordinator.state.value.running)
        coordinator.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(coordinator.state.value.cancelling)
        assertEquals(2, workerMessages.single().what)
        assertEquals(id, workerMessages.single().data.getString(AnimaWorkerProtocol.ID))
        terminal(id)
        assertFalse(coordinator.state.value.running)
        assertFalse(coordinator.state.value.cancelling)
        assertEquals("ANIMA_OPERATION_CANCELLED", coordinator.state.value.errorCode)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
    }

    @Test fun disconnectedWorkerEndsOnceAndDoesNotResubmit() {
        coordinator.start(AnimaGenerationRequest("cat", 42L, 8))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, takeStartRequests().size)
        shadowOf(app).boundServiceConnections.single().onServiceDisconnected(ComponentName(app, AnimaGenerationService::class.java))
        assertFalse(coordinator.state.value.running)
        assertEquals("ANIMA_WORKER_DIED", coordinator.state.value.errorCode)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(takeStartRequests().isEmpty())
    }

    @Test fun numericFailureKeepsPhaseAndOnlySafeNativeDetail() {
        coordinator.start(AnimaGenerationRequest("cat", 19L, 8))
        shadowOf(Looper.getMainLooper()).idle()
        val start = takeStartRequests().single()
        val client = requireNotNull(start.getParcelableExtra(AnimaWorkerProtocol.CLIENT, Messenger::class.java))
        fun send(detail: String, terminal: Boolean) {
            client.send(Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = Bundle().apply {
                putString(AnimaWorkerProtocol.ID, start.getStringExtra(AnimaWorkerProtocol.ID))
                putBoolean(AnimaWorkerProtocol.TERMINAL, terminal)
                putString(AnimaWorkerProtocol.PHASE, "生成失败")
                putString(AnimaWorkerProtocol.ERROR, "ANIMA_NEURON_STATUS_8")
                putString(AnimaWorkerProtocol.FAILURE_PHASE, "NPU 去噪")
                putString(AnimaWorkerProtocol.FAILURE_DETAIL, detail)
            } })
            shadowOf(Looper.getMainLooper()).idle()
        }
        send("/data/private secret prompt", false)
        assertNull(coordinator.state.value.failureDetail)
        send("restoreFromCompiledNetwork / 8", true)
        assertEquals("NPU 去噪", coordinator.state.value.failurePhase)
        assertEquals("restoreFromCompiledNetwork / 8", coordinator.state.value.failureDetail)
        assertEquals("ANIMA_NEURON_STATUS_8", coordinator.state.value.errorCode)
        assertFalse(coordinator.state.value.running)
    }

    private fun takeStartRequests(): List<Intent> {
        // Robolectric 也把 bindService 使用的无 action Intent 放进启动队列。
        // 生成执行的协议边界是 START；绑定创建服务不允许携带或重提生成请求。
        val requests = mutableListOf<Intent>()
        while (true) {
            val intent = shadowOf(app).nextStartedService ?: break
            if (intent.action == AnimaWorkerProtocol.START) requests += intent
            else assertNull(intent.action)
        }
        return requests
    }
}
