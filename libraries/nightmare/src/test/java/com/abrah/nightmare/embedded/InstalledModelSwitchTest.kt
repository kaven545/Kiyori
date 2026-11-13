package com.abrah.nightmare.embedded

import android.app.Application
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.*
import com.abrah.nightmare.canvas.RECIPES
import com.abrah.nightmare.ui.ModelRow
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 快捷选择必须走实际 owner；不下载模型、不启动后端，只注入 owner 的安装快照。 */
@RunWith(RobolectricTestRunner::class)
class InstalledModelSwitchTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val models = ModelCatalog.all.filter { it.family == Family.SD15 }.take(2)
    private lateinit var vm: HarnessViewModel
    private lateinit var original: String

    @Test fun drawerHomeReturnsFromEveryManagementDestinationWithoutChangingTheGraph() {
        val workflow = vm.canvas.workflow
        for (view in listOf(MainView.MODELS, MainView.FLOWS, MainView.RESULTS)) {
            vm.openDestination(view)
            openImageGenerationHome(vm)
            assertTrue(vm.showCanvas)
            assertFalse(vm.libraryOpen)
            assertTrue(vm.mainView.isCanvas)
            assertEquals(workflow, vm.canvas.workflow)
        }
    }

    @Before fun start() {
        original = SelectedModel.id
        SelectedModel.set(app, models.first().id)
        vm = HarnessViewModel(app)
        val deadline = System.currentTimeMillis() + 10_000
        while (vm.modelRows.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("初始化模型快照应完成", vm.modelRows.isNotEmpty())
        vm.openRecipe(RECIPES.first { it.id == "txt2img" })
        rows(models.mapIndexed { i, model -> ModelRow(model, installed = true, selected = i == 0) })
    }

    @After fun stop() {
        vm.viewModelScope.cancel()
        SelectedModel.set(app, original)
    }

    @Test fun switchingAnInstalledModelKeepsTheGraphPromptAndSeed() {
        vm.editCanvas { it.setParam("prompt", "prompt", "保留用户的自定义提示词") }
        val sampler = vm.canvas.workflow.graph.nodes.first { it.type in IMAGE_SAMPLER_TYPES }
        vm.editCanvas { it.setParam(sampler.id, "seed", "4242") }
        val before = vm.canvas.workflow
        vm.switchInstalledModel(models[1])
        val after = vm.canvas.workflow
        assertEquals(models[1].id, SelectedModel.id)
        assertEquals(before.graph.nodes.map { it.id }, after.graph.nodes.map { it.id })
        assertEquals(before.graph.nodes.map { it.inputs }, after.graph.nodes.map { it.inputs })
        assertEquals(before.positions, after.positions)
        assertEquals("保留用户的自定义提示词", after.graph.byId["prompt"]!!.params["prompt"])
        assertEquals("4242", after.graph.byId[sampler.id]!!.params["seed"])
        assertEquals(models[1].id, after.graph.byId[sampler.id]!!.params["model"])
    }

    @Test fun anUninstalledModelOrAnActiveTaskCannotRetargetTheCanvas() {
        val before = vm.canvas.workflow
        rows(models.mapIndexed { i, model -> ModelRow(model, installed = i == 0, selected = i == 0) })
        vm.switchInstalledModel(models[1])
        assertEquals(before, vm.canvas.workflow)
        rows(models.map { ModelRow(it, installed = true, selected = false) })
        setBusy(true)
        vm.switchInstalledModel(models[1])
        assertEquals(before, vm.canvas.workflow)
        setBusy(false)
        HarnessViewModel::class.java.getDeclaredMethod("setRunLog", com.abrah.nightmare.canvas.RunLogState::class.java)
            .apply { isAccessible = true }.invoke(vm, vm.runLog.copy(startedAtMs = 1L))
        vm.switchInstalledModel(models[1])
        assertEquals(before, vm.canvas.workflow)
        assertTrue(vm.runLog.running)
        assertNotNull(vm.workflowError)
    }

    @Test fun selectionComesFromTheOpenGraphEvenWhenTheGlobalDefaultAlreadyNamesTheTarget() {
        // 节点可以单独选模型；默认模型已是目标并不表示当前图也已切换。
        SelectedModel.set(app, models[1].id)
        assertEquals(listOf(models[0].id), vm.quickModelRows.filter { it.selected }.map { it.spec.id })
        vm.switchInstalledModel(models[1])
        val sampler = vm.canvas.workflow.graph.nodes.first { it.type in IMAGE_SAMPLER_TYPES }
        assertEquals(models[1].id, sampler.params["model"])
    }

    // 仅测试夹具注入私有状态快照，不为测试放宽产品 owner 的可见性。
    private fun rows(rows: List<ModelRow>) {
        HarnessViewModel::class.java.getDeclaredMethod("setModelRows", List::class.java)
            .apply { isAccessible = true }.invoke(vm, rows)
    }

    private fun setBusy(value: Boolean) {
        HarnessViewModel::class.java.getDeclaredMethod("setBusy", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(vm, value)
    }
}
