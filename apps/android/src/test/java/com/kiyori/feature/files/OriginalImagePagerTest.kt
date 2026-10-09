package com.kiyori.feature.files

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import org.robolectric.RuntimeEnvironment
import com.kiyori.feature.files.components.OriginalImagePage
import com.kiyori.feature.files.components.OriginalImagePager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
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
        pager.bind(pages[1], pages[2], pages[3], true)
        assertEquals(3, pager.childCount)
        assertEquals(0f, incoming.translationX, .01f)
        assertNull(outgoing.parent)
    }
}
