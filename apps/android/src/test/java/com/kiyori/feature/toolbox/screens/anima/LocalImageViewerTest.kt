package com.kiyori.feature.toolbox.screens.anima

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.kiyori.data.anima.AnimaSavedImage
import com.kiyori.feature.files.components.OriginalImagePager
import com.kiyori.feature.toolbox.screens.imagegeneration.LocalImageViewer
import java.io.File
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalImageViewerTest {
    @Test fun realViewerKeepsTheOriginalPagerAcrossPagesAndExposesSaveFeedbackAndDetails() {
        val thread = Thread.currentThread(); val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val context = controller.get()
        val bitmap = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(44, 66, 90))
        val pages = (0..1).map { index ->
            val image = File(context.cacheDir, "viewer-$index.png")
            image.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            AnimaSavedImage("viewer-$index", image, File(context.cacheDir, "viewer-$index.json").apply { writeText("{}") })
        }
        bitmap.recycle()
        // 原生 Dialog 会从 Context 重建 Density，须同时模拟系统字体配置。
        val scaledResources = context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply {
            fontScale = 1.5f; densityDpi = 160
        }).resources
        val resourceContext = object : android.content.ContextWrapper(context) {
            override fun getResources() = scaledResources
        }
        val view = ComposeView(resourceContext)
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        var current by mutableStateOf(pages.first())
        var busy by mutableStateOf(false)
        var saved by mutableStateOf(false)
        var saves = 0
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) { MaterialTheme {
            LocalImageViewer(current, "1920 × 1080 · 8 步", {}, { saves++; saved = true }, {}, {}, {}, {},
                busy = busy, saved = saved, queue = pages, onPage = { id -> current = pages.single { it.id == id } },
                parameters = "画面描述\nsolo cat", message = if (saved) "原图已保存" else null)
        } } }
        context.setContentView(view)
        var time = System.nanoTime()
        fun dialog() = ShadowDialog.getShownDialogs().last { it.isShowing }
        fun views(root: View): List<View> = listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
        fun frame() { repeat(6) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L; clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.forceLayout()
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 1000)
            ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { active -> active.window!!.decorView.let { decor ->
                // Robolectric 的 Dialog 没有真实 ViewRoot traversal；显式测量包括
                // SubcomposeLayout 标签在内的后代，模拟平台下一帧的布局请求。
                views(decor).forEach { it.forceLayout() }
                decor.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, 360, 1000)
            } }
        } }
        fun nodes(): List<SemanticsNode> = buildList {
            fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
            views(dialog().window!!.decorView).filterIsInstance<ViewRootForTest>().forEach { collect(it.semanticsOwner.unmergedRootSemanticsNode) }
        }
        fun button(label: String): SemanticsNode {
            val node = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == label } == true ||
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true }
                ?: error("Missing '$label': " + nodes().joinToString { it.config.toString() })
            return generateSequence(node) { it.parent }.first { it.config.getOrNull(SemanticsActions.OnClick) != null }
        }
        fun click(label: String) { assertTrue(requireNotNull(button(label).config.getOrNull(SemanticsActions.OnClick)?.action)()); frame() }
        try {
            frame()
            val pager = views(dialog().window!!.decorView).filterIsInstance<OriginalImagePager>().single()
            click("下一张作品"); assertEquals(pages[1].id, current.id)
            assertSame(pager, views(dialog().window!!.decorView).filterIsInstance<OriginalImagePager>().single())
            busy = true; frame(); assertTrue(button("上一张作品").config.contains(SemanticsProperties.Disabled))
            busy = false; frame(); click("保存"); assertEquals(1, saves)
            assertTrue(button("已保存").config.contains(SemanticsProperties.Disabled))
            click("详情")
            assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text.contains("solo cat") } == true })
            assertTrue(button("另存原始 PNG").boundsInRoot.right <= 361f)
            val screenshot = android.graphics.Bitmap.createBitmap(360, 1000, android.graphics.Bitmap.Config.ARGB_8888)
            dialog().window!!.decorView.draw(android.graphics.Canvas(screenshot))
            File("build/outputs/local-image-layout-qa/作品查看详情-360-1.5.png").apply { parentFile!!.mkdirs() }.outputStream().use {
                assertTrue(screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }; screenshot.recycle()
        } finally {
            view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy()
        }
    }
}
