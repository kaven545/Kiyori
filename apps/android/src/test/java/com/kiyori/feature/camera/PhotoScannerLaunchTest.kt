package com.kiyori.feature.camera

import android.app.Application
import com.kiyori.integration.camera.launchPhotoScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PhotoScannerLaunchTest {
    @Test fun scannerLaunchesTheCameraWithScanSelectedAndNoChat() {
        val app = RuntimeEnvironment.getApplication()
        launchPhotoScanner(app)
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(PhotoWorkbenchActivity::class.java.name, intent.component?.className)
        assertEquals(PhotoTool.COUNT.name, intent.getStringExtra("photo_tool"))
        val mode = PhotoTool.COUNT.spec
        assertEquals("扫码", mode.chips[mode.chipDefault].label)
        assertFalse(intent.getBooleanExtra("photo_current_chat", false))
        assertNull(intent.getStringExtra("photo_chat_id"))
        assertNull(intent.data)
    }
}
