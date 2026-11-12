package com.kiyori.integration.imagegeneration

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.*
import java.io.File
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode


import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Text
import com.abrah.nightmare.ui.*
import com.abrah.nightmare.Prefs

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageGenerationUiTest {
    @Test fun unsavedAndIdle() = drawerScenario("未保存的长工作流名称", true, LoadState.IDLE)
    @Test fun savedAndLoaded() = drawerScenario("Portrait with LoRA", false, LoadState.LOADED)

    private fun drawerScenario(flow: String, dirty: Boolean, state: LoadState) {
        for (dark in listOf(false, true)) for (font in listOf(1f, 2f)) {
            val actions = mutableListOf<String>()
            render(360, font, dark, height = 1100) {
                KiyoriImageGenerationChrome.Drawer(true, { actions += "dismiss" },
                    { actions += "models" }, { actions += "flows" }, { actions += "results" },
                    flow, dirty, { actions += "save" }, ShellLoad("SDXL Swap Model", state, "5.5 GB", "11.7 GB"),
                    { actions += "settings" }, { actions += "device" })
            }.use { rendered ->
                val text = rendered.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString()
                assertTrue(text, text.contains("Kiyori"))
                assertTrue(text, text.contains("图片生成"))
                assertTrue(text, text.contains(flow))
                assertFalse(text, text.contains("Nightmare") || text.contains("咖啡") || text.contains("0.0.0"))
                val row = rendered.nodes().last { hasText(it, "保存工作流") && it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertTrue(row.boundsInRoot.width > 100f && row.boundsInRoot.height >= 44f)
                row.config[SemanticsActions.OnClick].action!!.invoke()
                assertEquals(listOf("dismiss", "save"), actions)
                rendered.capture("drawer-$state-$font-$dark")
            }
        }
    }

    @Test fun settingsPagesUseTheHostThemeAndKeepAllFunctionalGroups() {
        for (page in 0..4) for (dark in listOf(false, true)) {
            render(360, dark = dark, height = 1100) {
                SettingsScreen(theme = Prefs.Theme.SYSTEM, onTheme = {}, initialPage = page,
                    lowRam = Prefs.LowRam(sdxl = true, anima = true, animaSeqDit = false), batteryUnrestricted = false)
            }.use { rendered ->
                val text = rendered.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString()
                if (page == 0) assertTrue(text, text.contains("跟随 Kiyori 全局设置"))
                assertFalse(text, text.replace("Download/Nightmare", "").contains("Nightmare"))
                rendered.capture("settings-$page-$dark")
            }
        }
    }

    @Test fun libraryDestinationsKeepTheirRealContentInBothHostThemes() {
        for (tab in LibraryTab.entries) for (dark in listOf(false, true)) {
            render(360, dark = dark, height = 1000) {
                LibraryScreen(tab, {}, models = {
                    val caps = com.abrah.nightmare.DeviceProbe.Caps(79, 8, true, "SM8750")
                    val rows = com.abrah.nightmare.ModelCatalog.all.map { spec ->
                        ModelRow(spec = spec, build = spec.buildFor(caps), installed = false,
                            selected = false, progress = null, onDisk = 0)
                    }
                    ModelsScreen(rows, false, null, onInstall = {}, onCancel = {}, onDelete = {}, onSelect = {})
                }, flows = {
                    WorkflowsScreen(emptyList(), emptyList(), null, onOpenRecipe = {},
                        onOpenSaved = {}, onDeleteSaved = {},
                        caps = com.abrah.nightmare.DeviceProbe.Caps(79, 8, true, "SM8750"))
                }, results = {
                    ResultsScreen(emptyList(), emptyList(), thumbnailFor = { null }, onOpenFlow = {},
                        onView = {}, onDelete = {}, onDiskBytes = 0)
                }, showTabs = false)
            }.use { rendered -> rendered.capture("library-$tab-$dark") }
        }
    }

    @Test fun workbenchViewsKeepTheirRealControlsAcrossHostThemesAndLargeText() {
        for (view in listOf(com.abrah.nightmare.MainView.GRAPH, com.abrah.nightmare.MainView.NODES,
            com.abrah.nightmare.MainView.AGENT)) for (dark in listOf(false, true)) for (font in listOf(1f, 2f)) {
            render(360, font, dark, height = 1000) {
                val workflow = com.abrah.nightmare.canvas.Workflow(com.abrah.nightmare.Graph(emptyList()), emptyMap())
                com.abrah.nightmare.canvas.CanvasScreen(
                    state = com.abrah.nightmare.canvas.CanvasState(workflow), types = emptyMap(),
                    status = emptyMap(), busy = false, image = null, onGesture = {}, onRun = {}, onBack = {},
                    mainView = view, flowName = "测试工作流", agentContent = { modifier ->
                        val provider = com.abrah.nightmare.agent.Provider.CUSTOM
                        AgentScreen(AgentUi(emptyList(), false,
                            com.abrah.nightmare.agent.AgentConfig(provider, "", "", false),
                            null, emptyMap(), false, null, null), AgentActions(), modifier)
                    },
                )
            }.use { rendered -> rendered.capture("workbench-$view-$font-$dark") }
        }
    }

    private fun hasText(node: SemanticsNode, text: String): Boolean =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
            node.children.any { hasText(it, text) }

    private fun render(
        width: Int,
        font: Float = 1f,
        dark: Boolean = false,
        height: Int = 1000,
        typography: androidx.compose.material3.Typography = KiyoriTypography,
        scheme: androidx.compose.material3.ColorScheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme,
        content: @Composable () -> Unit,
    ): Rendered {
        // 屏幕配置与测量窗口一致，否则DecorView下一帧会把宽屏测试重新约束为默认320dp。
        org.robolectric.RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().intent = android.content.Intent().putExtra("kiyori.appearance.dark", dark)
        com.abrah.nightmare.embedded.ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                KiyoriImageGenerationChrome.Theme { com.abrah.nightmare.ui.NightmareTheme(content = content) }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
        }
        return Rendered(view) { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private class Rendered(val view: ComposeView, val dispose: () -> Unit) : java.io.Closeable {
        fun settle() {
            repeat(6) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, view.width, view.height)
            }
        }

        fun nodes(): List<SemanticsNode> {
            fun visit(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::visit)
            return visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }

        fun bitmap(): android.graphics.Bitmap {
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            return bitmap
        }

        fun tap(x: Float, y: Float) {
            val now = android.os.SystemClock.uptimeMillis()
            listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                val event = android.view.MotionEvent.obtain(now, now + 16, action, x, y, 0)
                try { view.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            settle()
        }

        fun capture(name: String) {
            val bitmap = bitmap()
            try {
                val file = File("build/outputs/ui-design/image-generation/$name.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }

        override fun close() = dispose()
    }
}
