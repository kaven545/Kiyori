package com.kiyori.feature.toolbox

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiDrawerShortcutsTest {
    @Test fun shortcutsProjectOnlyAvailableToolsInSavedOrderAndRestoreDisabledTools() {
        val tools = buildToolboxCatalog(emptyList())
        val saved = listOf(MUSIC_TOOL_ID, "disabled", DOCUMENT_TOOL_ID, MUSIC_TOOL_ID)
        assertEquals(listOf(MUSIC_TOOL_ID, DOCUMENT_TOOL_ID), aiDrawerShortcutTools(tools, saved).map { it.id })
        val restored = tools + tools.first().copy(id = "disabled")
        assertEquals(saved.distinct(), aiDrawerShortcutTools(restored, saved).map { it.id })
    }

    @Test fun shortcutRowsKeepSeparateClickAndLongClickSemanticsInBothThemesAndLargeFonts() {
        for (dark in listOf(false, true)) for (font in listOf(1f, 2f)) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            val opened = mutableListOf<String>()
            val menus = mutableListOf<String>()
            // 明确两项交互夹具；目录新增其他工具不改变本用例的文档/音乐断言。
            val tools = buildToolboxCatalog(emptyList()).filter { it.id in setOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID) }.map { it.copy(entry = NavigationEntrySpec(
                entryId = it.id, routeId = it.id, surface = NavigationSurface.TOOLBOX, title = it.title, icon = it.icon)) }
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        Surface { Column { AiDrawerShortcutRows(tools, mapOf(DOCUMENT_TOOL_ID to "BROWSER"), DOCUMENT_TOOL_ID,
                            true, { opened += it.id }, { menus += it.id }) } }
                    }
                }
            }
            controller.get().setContentView(view)
            controller.visible()
            try {
                repeat(4) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    view.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, 280, 600)
                }
                val rows = mutableListOf<SemanticsNode>()
                fun visit(node: SemanticsNode) {
                    if (node.config.getOrNull(SemanticsActions.OnLongClick) != null) rows += node
                    node.children.forEach(::visit)
                }
                visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
                assertEquals(2, rows.size)
                assertEquals(true, rows.first().config[SemanticsProperties.Selected])
                rows.forEachIndexed { index, row ->
                    assertTrue(row.boundsInRoot.height >= 44f)
                    assertEquals("${tools[index].title} 的快捷访问设置", row.config[SemanticsActions.OnLongClick].label)
                    assertTrue(row.config[SemanticsActions.OnLongClick].action!!.invoke())
                }
                assertTrue(opened.isEmpty())
                assertEquals(tools.map { it.id }, menus)
                rows.first().config[SemanticsActions.OnClick].action!!.invoke()
                assertEquals(listOf(DOCUMENT_TOOL_ID), opened)
                val bitmap = android.graphics.Bitmap.createBitmap(280, rows.last().boundsInRoot.bottom.toInt() + 4,
                    android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                val file = java.io.File("../../build/android/app/outputs/ai-shortcuts-ui/rows-$dark-$font.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
            } finally {
                view.disposeComposition()
                controller.pause().stop().destroy()
            }
        }
    }
}
