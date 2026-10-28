package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import java.io.File
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/** 生产 Composable 的离线测量与截图；不下载模型、不操作设备。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageWorkbenchLayoutTest {
    @Test fun narrowLargeFontAndWideWorkbenchesRenderWithoutHorizontalOverflow() {
        for (tool in ImageTool.entries) for ((width, font) in listOf(360 to 1f, 320 to 1.5f, 800 to 1f)) render(tool, width, font)
    }
    private fun render(tool: ImageTool, width: Int, font: Float) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().viewModelStore.put("image-workbench-${tool.name}", ImageWorkbenchViewModel(controller.get().application, tool) {
            com.kiyori.data.imageprocessing.RealSrCatalog.parse(File("src/main/assets/image_processing/models.json").readText())
        })
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val original = controller.get().resources
        val resources = object : android.content.res.Resources(controller.get().assets, original.displayMetrics, original.configuration) {
            override fun getText(id: Int): CharSequence = if (id == R.string.toolbox_invalid_input) "输入无效" else original.getText(id)
        }
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) { MaterialTheme { ImageWorkbenchScreen(tool) } } }
        controller.get().setContentView(view)
        try {
            repeat(8) { index ->
                Snapshot.sendApplyNotifications()
                clock.sendFrame(System.nanoTime() + index * 100_000_000L)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, 900)
            }
            val owner = view.getChildAt(0) as ViewRootForTest
            val root = owner.semanticsOwner.unmergedRootSemanticsNode
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val all = nodes(root)
            val text = all.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(text.toString(), tool.title in text)
            assertTrue(text.toString(), "选择图片" in text)
            all.filter { it.config.getOrNull(SemanticsActions.OnClick) != null && it.boundsInRoot.width > 0 }.forEach {
                assertTrue("Interactive bounds ${it.boundsInRoot} at $width/$font", it.boundsInRoot.left >= -1 && it.boundsInRoot.right <= width + 1)
            }
            val bitmap = android.graphics.Bitmap.createBitmap(width, 900, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = File("build/outputs/image-processing-layout/${tool.name.lowercase()}-$width-$font.png")
            file.parentFile!!.mkdirs(); file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }; bitmap.recycle()
        } finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
    }
}
