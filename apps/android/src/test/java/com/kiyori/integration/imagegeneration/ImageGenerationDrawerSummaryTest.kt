package com.kiyori.integration.imagegeneration

import android.app.Application
import androidx.lifecycle.ViewModelStore
import com.abrah.nightmare.HarnessViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ImageGenerationDrawerSummaryTest {
    @Test fun explicitSettingsAndModelsRequestsCloseThePreviousRootDestination() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val vm = HarnessViewModel(RuntimeEnvironment.getApplication())
            store.put("test", vm)
            vm.setModelsVisible(true)
            assertTrue(vm.libraryOpen)
            com.abrah.nightmare.embedded.applyInitialImageGenerationView(vm, "settings")
            assertFalse(vm.libraryOpen)
            assertFalse(vm.showCanvas)
            com.abrah.nightmare.embedded.applyInitialImageGenerationView(vm, "models")
            assertTrue(vm.libraryOpen)
            assertTrue(vm.showCanvas)
            assertEquals(com.abrah.nightmare.ui.LibraryTab.MODELS, vm.libraryTab)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun firstDrawerLoadReadsExistingFilesAndRefreshFollowsDeletion() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val app = RuntimeEnvironment.getApplication()
            val flow = File(app.filesDir, "workflows/Existing.json")
            flow.parentFile!!.mkdirs(); flow.writeText("{}")
            val results = File(app.filesDir, "results").apply { mkdirs() }
            // ResultsStore 要求元数据与 PNG 同时存在；不读像素的摘要不应触发图片解码。
            File(results, "kept.json").writeText("{}")
            File(results, "kept.png").writeBytes(byteArrayOf(1))
            File(results, "orphan.json").writeText("{}")
            val vm = HarnessViewModel(app)
            store.put("test", vm)
            assertFalse(vm.drawerSummariesReady)
            vm.refreshDrawerSummaries().join()
            assertTrue(vm.drawerSummariesReady)
            assertEquals(listOf("Existing"), vm.savedWorkflows.map { it.name })
            assertEquals(listOf("kept"), vm.kept.map { it.id })
            flow.delete()
            File(results, "kept.png").delete()
            vm.refreshDrawerSummaries().join()
            assertTrue(vm.savedWorkflows.isEmpty())
            assertTrue(vm.kept.isEmpty())
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
