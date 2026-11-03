package com.kiyori.runtime.anima

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import com.kiyori.data.anima.AnimaModelCatalog
import com.kiyori.data.imagegeneration.LocalImageFormat
import com.kiyori.data.imagegeneration.LocalImageRequest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import org.robolectric.android.controller.ServiceController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnimaGenerationServiceTest {
    @Test fun severeThermalStateDoesNotPreventForegroundGenerationOrModifySystemStatus() {
        val controller = Robolectric.buildService(AnimaGenerationService::class.java).create()
        val service = controller.get()
        val power = service.getSystemService(PowerManager::class.java)
        val received = mutableListOf<Message>()
        val client = Messenger(Handler(Looper.getMainLooper()) { message -> received += Message.obtain(message); true })
        val request = LocalImageRequest("localdream-00000000-0000-0000-0000-000000000099", LocalImageFormat.SD15_MNN, "cat")
        try {
            shadowOf(power).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_CRITICAL)
            service.onStartCommand(Intent().apply {
                action = AnimaWorkerProtocol.START
                putExtra(AnimaWorkerProtocol.ID, UUID.randomUUID().toString())
                putExtra(AnimaWorkerProtocol.CLIENT, client)
                putExtra("local_request", request.json().toString())
            }, 0, 1)
            shadowOf(Looper.getMainLooper()).idle()
            // 使用不存在的模型，测试不启动 native；前台已启动即证明高热状态没有被提前拒绝。
            assertNotNull(shadowOf(service).lastForegroundNotification)
            assertTrue(received.none { it.data.getString(AnimaWorkerProtocol.ERROR) == "ANIMA_THERMAL_LIMIT" })
            assertEquals(PowerManager.THERMAL_STATUS_CRITICAL, power.currentThermalStatus)
        } finally { destroyAndAwait(controller) }
    }

    @Test fun haremRejectsUncompiledCanvasBeforeForegroundOrNativeWork() {
        ShadowBuild.setHardware("mt6991")
        val controller = Robolectric.buildService(AnimaGenerationService::class.java).create()
        val service = controller.get()
        val received = mutableListOf<Message>()
        val client = Messenger(Handler(Looper.getMainLooper()) { message -> received += Message.obtain(message); true })
        try {
            service.onStartCommand(Intent().apply {
                action = AnimaWorkerProtocol.START
                putExtra(AnimaWorkerProtocol.ID, UUID.randomUUID().toString()); putExtra(AnimaWorkerProtocol.CLIENT, client)
                putExtra("prompt", "garden"); putExtra("seed", 1L); putExtra("steps", 8); putExtra("threads", 4)
                putExtra("model_id", AnimaModelCatalog.harem1mp.id)
                putExtra("width", 3840); putExtra("height", 2160)
            }, 0, 1)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("ANIMA_CANVAS_INVALID", received.single().data.getString(AnimaWorkerProtocol.ERROR))
            assertNull(received.single().data.getString(AnimaWorkerProtocol.RESULT))
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { destroyAndAwait(controller) }
    }

    @Test fun legacyGraphIsRejectedInWorkerBeforeNativeOrForegroundWork() {
        ShadowBuild.setHardware("mt6991")
        val controller = Robolectric.buildService(AnimaGenerationService::class.java).create()
        val service = controller.get()
        val received = mutableListOf<Message>()
        val client = Messenger(Handler(Looper.getMainLooper()) { message -> received += Message.obtain(message); true })
        val id = UUID.randomUUID().toString()
        try {
            service.onStartCommand(Intent().apply {
                action = AnimaWorkerProtocol.START
                putExtra(AnimaWorkerProtocol.ID, id); putExtra(AnimaWorkerProtocol.CLIENT, client)
                putExtra("prompt", "cat"); putExtra("seed", 1L); putExtra("steps", 8); putExtra("threads", 4)
                putExtra("model_id", AnimaModelCatalog.entries.first { !it.generationSupported }.id)
            }, 0, 1)
            shadowOf(Looper.getMainLooper()).idle()
            val status = received.single().data
            assertEquals(id, status.getString(AnimaWorkerProtocol.ID))
            assertEquals("ANIMA_MODEL_GRAPH_REVISION_REQUIRED", status.getString(AnimaWorkerProtocol.ERROR))
            assertTrue(status.getBoolean(AnimaWorkerProtocol.TERMINAL))
            assertNull(status.getString(AnimaWorkerProtocol.RESULT))
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { destroyAndAwait(controller) }
    }

    @Test fun unsupportedDeviceReturnsTerminalFailureToExactRequestWithoutNativeOrModelWork() {
        val controller = Robolectric.buildService(AnimaGenerationService::class.java).create()
        val service = controller.get()
        val received = mutableListOf<Message>()
        val client = Messenger(Handler(Looper.getMainLooper()) { message -> received += Message.obtain(message); true })
        val id = UUID.randomUUID().toString()
        try {
            assertNotNull(service.onBind(Intent()))
            service.onStartCommand(Intent().apply {
                action = AnimaWorkerProtocol.START
                putExtra(AnimaWorkerProtocol.ID, id); putExtra(AnimaWorkerProtocol.CLIENT, client)
                putExtra("prompt", "cat"); putExtra("seed", 1L); putExtra("steps", 8); putExtra("threads", 4)
                putExtra("model_id", AnimaModelCatalog.turbo512.id)
            }, 0, 1)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, received.size)
            val status = received.single().data
            assertEquals(id, status.getString(AnimaWorkerProtocol.ID))
            assertTrue(status.getBoolean(AnimaWorkerProtocol.TERMINAL))
            assertEquals("ANIMA_DEVICE_UNSUPPORTED", status.getString(AnimaWorkerProtocol.ERROR))
            assertNull(status.getString(AnimaWorkerProtocol.RESULT))
            assertTrue(shadowOf(service).isStoppedBySelf)
        } finally { destroyAndAwait(controller) }
    }

    private fun destroyAndAwait(controller: ServiceController<AnimaGenerationService>) {
        val scope = AnimaGenerationService::class.java.getDeclaredField("scope").run {
            isAccessible = true
            get(controller.get()) as CoroutineScope
        }
        controller.destroy()
        // onDestroy 只发出取消；等待 IO finally 释放通知后再销毁 Robolectric Application。
        runBlocking { withTimeout(5_000) { requireNotNull(scope.coroutineContext[Job]).join() } }
    }
}
