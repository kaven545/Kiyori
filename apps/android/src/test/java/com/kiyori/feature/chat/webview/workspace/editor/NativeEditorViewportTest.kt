package com.kiyori.feature.chat.webview.workspace.editor

import android.app.Application
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeEditorViewportTest {
    @Test fun `source starts at origin and fast scroll preserves cursor text and undo history`() {
        val editor = NativeCodeEditor(RuntimeEnvironment.getApplication())
        var viewport = EditorViewportState()
        var interaction = EditorInteractionState()
        val source = (1..600).joinToString("\n") { "<p>row $it</p>" }
        try {
            editor.setOnViewportChangedListener { viewport = it }
            editor.setOnInteractionStateChangedListener { interaction = it }
            editor.setText(source, placeCursorAtStart = true)
            fun resize(height: Int) {
                editor.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                editor.layout(0, 0, 320, height)
            }
            resize(480)
            resize(280)
            assertEquals(0, interaction.selectionStart)
            assertEquals(1, interaction.cursorLine)
            assertEquals(0f, viewport.fraction, .001f)
            assertTrue(viewport.canScroll)
            editor.scrollToFraction(1f)
            assertEquals(1f, viewport.fraction, .001f)
            assertEquals(0, interaction.selectionStart)
            assertEquals(source, editor.getText())
            assertFalse(interaction.canUndo)
            editor.scrollToFraction(Float.NaN)
            assertEquals(1f, viewport.fraction, .001f)
            editor.scrollToFraction(-1f)
            assertEquals(0f, viewport.fraction, .001f)
            editor.setSoftWrap(true)
            assertEquals(0f, viewport.fraction, .001f)
            editor.setText("short", placeCursorAtStart = true)
            assertFalse(viewport.canScroll)
        } finally { editor.release() }
    }

    @Test fun `other editor callers retain their document end convention`() {
        val editor = NativeCodeEditor(RuntimeEnvironment.getApplication())
        var interaction = EditorInteractionState()
        try {
            editor.setOnInteractionStateChangedListener { interaction = it }
            editor.setText("first\nlast")
            assertEquals(10, interaction.selectionStart)
        } finally { editor.release() }
    }
}
