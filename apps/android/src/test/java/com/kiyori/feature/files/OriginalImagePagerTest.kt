package com.kiyori.feature.files

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import org.robolectric.RuntimeEnvironment
import com.kiyori.ui.media.OriginalImagePage
import com.kiyori.ui.media.OriginalImagePager
import com.kiyori.ui.media.OriginalImageView
import com.kiyori.ui.media.ImageViewport
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OriginalImagePagerTest {
    @Before fun initializeHostFileSystems() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }
    private fun withPager(test: (OriginalImagePager, List<OriginalImagePage>) -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        val files = (0..3).map { File(context.cacheDir, "gallery-test-$it.png") }
        val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        files.forEach { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        bitmap.recycle()
        val pages = files.map { OriginalImagePage(Uri.fromFile(it), it.name) }
        val pager = OriginalImagePager(context)
        try {
            pager.bind(pages[0], pages[1], pages[2], true)
            pager.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
            pager.layout(0, 0, 1000, 2000)
            test(pager, pages)
        } finally { pager.release() }
    }
    private fun event(action: Int, x: Float, y: Float, time: Long = 100) =
        MotionEvent.obtain(0, time, action, x, y, 0)

    @Test fun `accessibility click invokes the shared image tap action once`() = withPager { pager, _ ->
        var taps = 0
        pager.onTap = { taps++ }
        assertTrue(pager.performClick())
        assertEquals(1, taps)
    }

    @Test fun `drag displays adjacent pages touching at one boundary before release`() = withPager { pager, _ ->
        event(MotionEvent.ACTION_DOWN, 700f, 900f, 0).let { pager.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_MOVE, 350f, 910f).let { pager.dispatchTouchEvent(it); it.recycle() }
        val current = pager.getChildAt(1)
        val next = pager.getChildAt(2)
        assertEquals(-350f, current.translationX, .01f)
        assertEquals(650f, next.translationX, .01f)
        assertEquals(current.translationX + current.width, next.translationX, .01f)
        assertTrue(current.translationX < 0 && next.translationX < pager.width)
    }
    @Test fun `vertical drag and disabled interactions do not move pages`() = withPager { pager, pages ->
        event(MotionEvent.ACTION_DOWN, 700f, 900f, 0).let { pager.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_MOVE, 680f, 500f).let { pager.dispatchTouchEvent(it); it.recycle() }
        assertEquals(0f, pager.getChildAt(1).translationX, .01f)
        pager.bind(pages[0], pages[1], pages[2], false)
        event(MotionEvent.ACTION_DOWN, 700f, 900f, 200).let { pager.dispatchTouchEvent(it); it.recycle() }
        event(MotionEvent.ACTION_MOVE, 100f, 900f, 300).let { pager.dispatchTouchEvent(it); it.recycle() }
        assertEquals(0f, pager.getChildAt(1).translationX, .01f)
    }
    @Test fun `turning a page reuses the decoded incoming view and releases distant page`() = withPager { pager, pages ->
        val incoming = pager.getChildAt(2)
        val outgoing = pager.getChildAt(0)
        val revision = OriginalImageView::class.java.getDeclaredField("revision").apply { isAccessible = true }
        val before = revision.get(incoming)
        pager.bind(pages[1], pages[2], pages[3], true)
        assertEquals(3, pager.childCount)
        assertEquals(0f, incoming.translationX, .01f)
        assertNull(outgoing.parent)
        assertEquals(before, revision.get(incoming))
    }

    @Test fun `fit frame and zoom detail keep transparent pixels at the same brightness`() {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.cacheDir, "transparent-large.png")
        val input = Bitmap.createBitmap(2400, 2400, Bitmap.Config.ARGB_8888)
        input.eraseColor(Color.argb(128, 255, 0, 0))
        file.outputStream().use { input.compress(Bitmap.CompressFormat.PNG, 100, it) }; input.recycle()
        val view = OriginalImageView(context)
        fun field(name: String) = OriginalImageView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(view)
        fun awaitReady(condition: () -> Boolean) {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!condition() && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40)); Thread.sleep(10)
            }
            assertTrue("Timed out waiting for image decode", condition())
        }
        fun red(): Int {
            val frame = Bitmap.createBitmap(1260, 1260, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frame); canvas.drawColor(Color.BLACK); view.draw(canvas)
            return Color.red(frame.getPixel(630, 630)).also { frame.recycle() }
        }
        try {
            view.layout(0, 0, 1260, 1260)
            view.bind(Uri.fromFile(file), file.name, true)
            awaitReady { field("preview") != null }
            assertEquals(1, field("previewSample"))
            assertNull(field("detail"))
            // 用受控 PNG 像素验证生产 onDraw；宿主区域解码实现不作为设备解码能力的证据。
            // 采样参数与异步状态仍走生产路径，测试替换的像素不影响这些断言。
            OriginalImageView::class.java.getDeclaredField("preview").apply { isAccessible = true }
                .set(view, BitmapFactory.decodeFile(file.path))
            val fittedRed = red()
            assertEquals(128, fittedRed)
            (field("viewport") as ImageViewport).doubleTap(630f, 630f)
            OriginalImageView::class.java.getDeclaredMethod("changed").apply { isAccessible = true }.invoke(view)
            awaitReady { field("detail") != null }
            val decodedDetail = field("detail") as Bitmap
            // 正常解码结果允许只读；只给测试像素替身创建可写副本，不修改生产解码合同。
            val detailFixture = requireNotNull(decodedDetail.copy(Bitmap.Config.ARGB_8888, true))
            detailFixture.eraseColor(Color.argb(128, 255, 0, 0))
            OriginalImageView::class.java.getDeclaredField("detail").apply { isAccessible = true }.set(view, detailFixture)
            decodedDetail.recycle()
            assertTrue(kotlin.math.abs(fittedRed - red()) <= 1)
            view.resetZoom()
            assertNull(field("detail"))
            assertTrue(kotlin.math.abs(fittedRed - red()) <= 1)
        } finally { view.release() }
    }
}
