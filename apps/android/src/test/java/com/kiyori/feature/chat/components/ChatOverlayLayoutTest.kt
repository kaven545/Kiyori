package com.kiyori.feature.chat.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriDarkColorScheme
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.design.theme.LocalKiyoriPopupContainerColor
import com.kiyori.design.theme.kiyoriSurfaceColors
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

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatOverlayLayoutTest {
    @Test fun `message menu has generous targets and grows with font scaling`() {
        for (font in listOf(1f, 2f)) {
            var invoked = 0
            render(200, 640, font, "menu-$font", {
                Column(Modifier.width(200.dp)) {
                    CompactMessageActionMenuItem("复制", Icons.Outlined.ContentCopy, onClick = { invoked++ })
                    CompactMessageActionMenuItem("删除", Icons.Outlined.ContentCopy, enabled = false, onClick = { invoked++ })
                }
            }) { nodes, _, _ ->
                val rows = nodes.filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(2, rows.size)
                rows.forEach { assertTrue(it.boundsInRoot.height >= 48f) }
                val text = nodes.filter { it.config.getOrNull(SemanticsProperties.Text) != null }
                text.forEach { label ->
                    val row = generateSequence(label) { it.parent }.first { node -> rows.any { it.id == node.id } }
                    assertTrue(label.boundsInRoot.top >= row.boundsInRoot.top)
                    assertTrue(label.boundsInRoot.bottom <= row.boundsInRoot.bottom)
                }
                assertTrue(requireNotNull(rows[0].config[SemanticsActions.OnClick].action)())
                assertEquals(1, invoked)
                assertNotNull(rows[1].config.getOrNull(SemanticsProperties.Disabled))
            }
        }
    }

    @Test fun `chat popup override inherits theme without leaking into other pages`() {
        for (scheme in listOf(KiyoriLightColorScheme, KiyoriDarkColorScheme)) {
            val observed = mutableListOf<Color>()
            render(280, 200, 1f, null, {
                MaterialTheme(colorScheme = scheme) {
                    observed += kiyoriSurfaceColors().popup
                    CompositionLocalProvider(LocalKiyoriPopupContainerColor provides scheme.background) {
                        observed += kiyoriSurfaceColors().popup
                    }
                    observed += kiyoriSurfaceColors().popup
                }
            }) { _, _, _ ->
                assertEquals(listOf(scheme.surfaceContainerHigh, scheme.background, scheme.surfaceContainerHigh), observed.take(3))
            }
        }
    }

    private fun render(
        width: Int, height: Int, font: Float, screenshot: String?,
        content: @Composable () -> Unit,
        verify: (List<SemanticsNode>, () -> Unit, View) -> Unit,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                MaterialTheme(colorScheme = KiyoriLightColorScheme, content = content)
            }
        }
        try {
            controller.get().setContentView(view)
            controller.visible()
            val frame = {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
            }
            repeat(4) { frame() }
            val nodes = mutableListOf<SemanticsNode>()
            fun collect(node: SemanticsNode) { nodes += node; node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            try {
                verify(nodes, frame, view)
            } finally {
              if (screenshot != null) {
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                view.draw(Canvas(bitmap))
                val output = File("build/outputs/chat-overlay-qa/$screenshot.png")
                output.parentFile!!.mkdirs()
                output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
              }
            }
        } finally {
            view.disposeComposition()
            controller.pause().stop().destroy()
        }
    }
}
