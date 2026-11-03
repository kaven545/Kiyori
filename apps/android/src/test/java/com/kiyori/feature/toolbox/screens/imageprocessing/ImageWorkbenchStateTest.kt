package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.kiyori.data.imageprocessing.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageWorkbenchStateTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private fun uri(name: String, width: Int, height: Int): Uri {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        return Uri.parse("content://test.image.input/$name").also { uri -> shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) } }
    }
    private fun awaitIdle(vm: ImageWorkbenchViewModel) {
        val deadline = System.nanoTime() + 10_000_000_000
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (!vm.state.value.busy) return
            Thread.sleep(10)
        } while (System.nanoTime() < deadline)
        fail("Task did not finish: ${vm.state.value}")
    }
    @Test fun cancellationAtImportPublicationKeepsPublishedInputsReadable() {
        val vm = ImageWorkbenchViewModel(app, ImageTool.COMPRESS)
        val owner = ViewModelStore().apply { put("test", vm) }
        val observer = CoroutineScope(Dispatchers.Unconfined).launch {
            vm.state.first { it.inputs.isNotEmpty() }
            vm.viewModelScope.cancel()
        }
        try {
            vm.importImages(listOf(uri("cancel-at-import", 40, 20)))
            awaitIdle(vm)
            assertEquals(1, vm.state.value.inputs.size)
            assertTrue(vm.state.value.inputs.single().file.isFile)
            assertEquals("40", vm.width)
            assertEquals("20", vm.height)
        } finally { observer.cancel(); owner.clear() }
    }
    @Test fun cancellationAtResultPublicationKeepsCompletedOutputsReadable() {
        val vm = ImageWorkbenchViewModel(app, ImageTool.COMPRESS)
        val owner = ViewModelStore().apply { put("test", vm) }
        try {
            vm.importImages(listOf(uri("cancel-at-result", 40, 20)))
            awaitIdle(vm)
            val observer = CoroutineScope(Dispatchers.Unconfined).launch {
                vm.state.first { it.products.isNotEmpty() }
                vm.viewModelScope.cancel()
            }
            try {
                vm.process(quick = true)
                awaitIdle(vm)
                assertEquals(1, vm.state.value.products.size)
                assertTrue(vm.state.value.products.single().file.isFile)
                assertTrue(vm.state.value.completedInputs.single().file.isFile)
                assertNotNull(vm.state.value.completedSignature)
            } finally { observer.cancel() }
        } finally { owner.clear() }
    }
    @Test fun batchPreflightRetainsLastResultAndQuickCompressionKeepsEveryOriginalSize() {
        val vm = ImageWorkbenchViewModel(app, ImageTool.COMPRESS)
        val owner = ViewModelStore().apply { put("test", vm) }
        try {
            vm.importImages(listOf(uri("landscape", 400, 200), uri("portrait", 120, 300)))
            awaitIdle(vm); assertNull(vm.state.value.error); assertEquals(2, vm.state.value.inputs.size)
            vm.scale(50); vm.process(); awaitIdle(vm)
            assertNull(vm.state.value.error)
            assertEquals(listOf(ImageSize(200, 100), ImageSize(60, 150)), vm.state.value.products.map { it.size })
            val completed = vm.state.value.products
            vm.resizeMode = ImageResizeMode.PIXELS; vm.editWidth("200")
            assertTrue(vm.validation().orEmpty().contains("第 2 张"))
            vm.process(); assertFalse(vm.state.value.busy)
            assertEquals(completed, vm.state.value.products); assertTrue(completed.all { it.file.isFile })
            vm.process(quick = true); awaitIdle(vm)
            assertNull(vm.state.value.error)
            assertEquals(listOf(ImageSize(400, 200), ImageSize(120, 300)), vm.state.value.products.map { it.size })
            assertTrue(vm.state.value.completedRecipe.contains("一键压缩"))
            vm.clearInputs(); assertTrue(vm.state.value.completedInputs.all { it.file.isFile })
        } finally { owner.clear() }
    }
}
