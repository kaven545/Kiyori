package com.kiyori.feature.chat.components.part

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.util.Base64
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import com.ai.assistance.operit.R
import com.kiyori.ui.common.markdown.ImagePreview
import com.kiyori.platform.util.ImagePoolManager
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class XmlImagePreviewTest {
    @get:Rule val temporary = TemporaryFolder()
    private val markup = """<link type="image" id="missing-preview-image">图片</link>"""

    @Test fun availableImageUsesDecodablePoolBytesAndProvidesPreviewAction() {
        ImagePoolManager.initialize(temporary.newFolder(), preloadNow = false)
        val bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)
        val id = try { ImagePoolManager.addImageFromBitmap(bitmap, "image/png") }
            finally { bitmap.recycle() }
        try {
            val bytes = Base64.decode(checkNotNull(ImagePoolManager.getImage(id)).base64, Base64.DEFAULT)
            val context = RuntimeEnvironment.getApplication()
            val loader = ImageLoader(context)
            val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                // PAUSED looper 需要显式推进主线程，runBlocking 会卡住 Coil 的主线程续接。
                var decoded: coil.request.ImageResult? = null
                val job = decodeScope.launch { decoded = loader.execute(ImageRequest.Builder(context).data(bytes).build()) }
                repeat(200) {
                    if (!job.isCompleted) {
                        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
                        Thread.sleep(10)
                    }
                }
                assertTrue("Pool bytes must use the real Coil image path: $decoded", job.isCompleted && decoded is SuccessResult)
            } finally { decodeScope.cancel(); loader.shutdown() }
            inspect({
                CustomXmlRenderer().RenderXmlContent(markup.replace("missing-preview-image", id), Modifier, Color.Black, null, null)
            }) { probe ->
                probe.awaitText(context.getString(R.string.image_block))
                val preview = probe.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                assertNull(preview.config.getOrNull(SemanticsProperties.Disabled))
                assertNotNull(preview.config.getOrNull(SemanticsActions.OnClick))
                assertFalse(probe.text().contains(context.getString(R.string.image_expired)))
                assertTrue(preview.config[SemanticsActions.OnClick].action!!.invoke())
                probe.frame()
                val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                assertNotNull("Image click must open the shared preview dialog", dialog)
                assertTrue(dialog.isShowing)
                @Suppress("DEPRECATION")
                dialog.onBackPressed()
                probe.frame()
                assertFalse(dialog.isShowing)
            }
        } finally { ImagePoolManager.clear() }
    }

    @Test fun closedXmlShowsUnavailableImageInsteadOfRawXml() = inspect({
        CustomXmlRenderer(enableDialogs = false).RenderXmlContent(markup, Modifier, Color.Black, null, null)
    }) { probe ->
        probe.awaitText(probe.view.context.getString(R.string.image_expired))
        assertFalse(probe.text().contains(markup))
    }

    @Test fun unfinishedStreamingXmlWaitsForCompletion() = inspect({
        CustomXmlRenderer().RenderXmlContent(markup.substringBefore("</link>"), Modifier, Color.Black, null, null)
    }) { probe ->
        probe.frame()
        assertTrue(probe.text().isEmpty())
    }

    @Test fun toolResultKeepsRawCopyAndAddsImageStatus() = inspect({
        ToolResultDisplay("read_file", "result: $markup", enableDialog = false)
    }) { probe ->
        probe.awaitText(probe.view.context.getString(R.string.image_expired))
        val copy = probe.nodes().single { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.endsWith(", copy") }
        }
        assertTrue(copy.config[SemanticsActions.OnClick].action!!.invoke())
        val clipboard = probe.view.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("result: $markup", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun sharedPreviewHonorsDisabledDialogs() = inspect({
        ImagePreview(imageModel = byteArrayOf(), imageAlt = "image", enableDialogs = false, saveImage = { false })
    }) { probe ->
        probe.frame()
        val buttons = probe.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
        assertEquals(1, buttons.size)
        assertNotNull(buttons.single().config.getOrNull(SemanticsProperties.Disabled))
    }

    private fun inspect(content: @Composable () -> Unit, check: (Probe) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setContent { MaterialTheme { content() } }
        controller.get().setContentView(view)
        try { check(Probe(view, clock)) }
        finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    private class Probe(val view: ComposeView, val clock: BroadcastFrameClock) {
        private var time = System.nanoTime()
        fun frame() = repeat(3) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L
            clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 600)
        }
        fun nodes(): List<SemanticsNode> = buildList {
            fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }
        fun text() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString("\n") { it.text }
        fun awaitText(expected: String) {
            repeat(100) {
                frame()
                if (text().contains(expected)) return
                Thread.sleep(10)
            }
            fail("Expected image status: $expected; actual: ${text()}")
        }
    }
}
