package com.kiyori.feature.documents

import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DocumentOfficeInputTest {
    @Test fun `Chinese composition is committed only once and deletion stays local until confirmed`() {
        val text = mutableListOf<String>()
        val commands = mutableListOf<String>()
        val view = DocumentOfficeInputView(RuntimeEnvironment.getApplication())
        view.onText = { text.add(it) }
        view.onCommand = { commands.add(it) }
        val input = view.onCreateInputConnection(EditorInfo())
        input.setComposingText("zhong", 1)
        input.setComposingText("中", 1)
        assertTrue(text.isEmpty())
        input.commitText("中国", 1)
        input.finishComposingText()
        assertEquals(listOf("中国"), text)
        input.setComposingText("ab", 1)
        input.deleteSurroundingText(1, 0)
        assertTrue(commands.isEmpty())
        input.finishComposingText()
        assertEquals(listOf("中国", "a"), text)
        input.deleteSurroundingText(1, 0)
        assertEquals(listOf(".uno:SwBackspace"), commands)
    }
    @Test fun `rejected commits preserve composition and excessive deletes are rejected`() {
        val text = mutableListOf<String>()
        val view = DocumentOfficeInputView(RuntimeEnvironment.getApplication())
        val input = view.onCreateInputConnection(EditorInfo())
        input.setComposingText("待确认", 1)
        assertFalse(input.finishComposingText())
        view.onText = { text.add(it) }
        assertTrue(input.finishComposingText())
        assertEquals(listOf("待确认"), text)
        assertFalse(input.deleteSurroundingText(Int.MAX_VALUE, 1))
    }
    @Test fun `code point deletion does not split supplementary characters`() {
        val text = mutableListOf<String>()
        val view = DocumentOfficeInputView(RuntimeEnvironment.getApplication())
        view.onText = { text.add(it) }
        val input = view.onCreateInputConnection(EditorInfo())
        input.setComposingText("a😀😃", 1)
        input.deleteSurroundingTextInCodePoints(2, 0)
        input.finishComposingText()
        assertEquals(listOf("a"), text)
        view.onText = { false }
        input.setComposingText("zhong", 1)
        assertFalse(input.commitText("中", 1))
        view.onText = { text.add(it) }
        input.finishComposingText()
        assertEquals(listOf("a", "中"), text)
    }

    @Test fun `shift enter dispatches soft line break and tab commits tab text`() {
        val text = mutableListOf<String>()
        val commands = mutableListOf<String>()
        val view = DocumentOfficeInputView(RuntimeEnvironment.getApplication())
        view.onText = { text.add(it) }
        view.onCommand = { commands.add(it) }
        val input = view.onCreateInputConnection(EditorInfo())
        assertTrue(input.sendKeyEvent(android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER, 0, android.view.KeyEvent.META_SHIFT_ON)))
        assertTrue(input.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_TAB)))
        assertEquals(listOf(".uno:InsertLinebreak"), commands)
        assertEquals(listOf("\t"), text)
    }

    @Test fun `composing callback tracks IME pre-edit text and clears on commit`() {
        val composingHistory = mutableListOf<String>()
        val committed = mutableListOf<String>()
        val view = DocumentOfficeInputView(RuntimeEnvironment.getApplication())
        view.onText = { committed.add(it) }
        view.onComposingChanged = { composingHistory.add(it) }
        val input = view.onCreateInputConnection(EditorInfo())
        input.setComposingText("ni", 1)
        input.setComposingText("nihao", 1)
        input.deleteSurroundingText(1, 0)
        input.commitText("你好", 1)
        assertEquals(listOf("ni", "nihao", "niha", ""), composingHistory)
        assertEquals(listOf("你好"), committed)
    }
}
