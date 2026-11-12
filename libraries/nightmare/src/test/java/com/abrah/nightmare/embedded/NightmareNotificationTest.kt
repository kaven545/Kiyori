package com.abrah.nightmare.embedded

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.DownloadNotice
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightmareNotificationTest {
    @Test fun downloadProgressAndCancelDoNotOverwriteHostNotificationOrChannel() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("downloads", "Host downloads", NotificationManager.IMPORTANCE_HIGH))
        manager.notify(4201, Notification.Builder(app, "downloads")
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Host task").build())
        DownloadNotice.progress(app, "Original model", "Downloading", 0.5f)
        val notifications = shadowOf(manager)
        assertEquals("Host task", notifications.getNotification(4201).extras.getCharSequence(Notification.EXTRA_TITLE))
        val original = requireNotNull(notifications.getNotification(0x4E4D0003))
        assertEquals("nightmare.downloads", original.channelId)
        assertEquals("Original model", original.extras.getCharSequence(Notification.EXTRA_TITLE))
        DownloadNotice.clear(app)
        assertNull(notifications.getNotification(0x4E4D0003))
        assertNotNull(notifications.getNotification(4201))
        assertEquals("Host downloads", manager.getNotificationChannel("downloads").name)
    }
}
