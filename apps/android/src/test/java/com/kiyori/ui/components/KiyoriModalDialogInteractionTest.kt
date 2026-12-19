package com.kiyori.ui.components

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriModalDialogInteractionTest {
    @Test fun contentDoesNotLeakTapsAndScrimUsesTheLatestCallbackWithoutExtraButtons() {
        val events = mutableListOf<String>()
        var index by mutableIntStateOf(0)
        NativeDialogHarness {
            val current = index
            KiyoriModalDialog(onDismissRequest = { events += "dismiss-$current" }) {
                Column(Modifier.size(240.dp, 200.dp)) {
                    TextButton(onClick = { events += "submit" }) { Text("Confirm") }
                }
            }
        }.use { dialog ->
            repeat(3) { dialog.frames() }
            val decor = requireNotNull(ShadowDialog.getLatestDialog().window).decorView
            fun tap(x: Float, y: Float) {
                val now = SystemClock.uptimeMillis()
                listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                    val event = MotionEvent.obtain(now, now + 16, action, x, y, 0)
                    try { decor.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                dialog.frames()
            }
            assertEquals(1, dialog.nodes().count { it.config.contains(SemanticsActions.OnClick) })
            val bounds = dialog.button("Confirm").boundsInRoot
            tap(bounds.center.x, bounds.center.y)
            tap(decor.width / 2f, decor.height / 2f)
            assertEquals(listOf("submit"), events)
            index = 1
            dialog.frames()
            tap(8f, 8f)
            assertEquals(listOf("submit", "dismiss-1"), events)
            val close = dialog.nodes().single { it.config.contains(SemanticsActions.Dismiss) }
            assertTrue(close.config[SemanticsActions.Dismiss].action!!.invoke())
            assertEquals(listOf("submit", "dismiss-1", "dismiss-1"), events)
        }
    }
}
