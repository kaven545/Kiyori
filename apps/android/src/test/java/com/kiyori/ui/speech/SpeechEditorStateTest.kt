package com.kiyori.ui.speech

import org.junit.Assert.*
import org.junit.Test

class SpeechEditorStateTest {
    private val initial = SpeechEditorState<String, Int>().receive(1, "local")

    @Test fun cleanEditorsFollowWorkbenchSelection() {
        assertEquals(SpeechDraft("web"), initial.receive(2, "web").draft)
    }

    @Test fun externalSelectionCannotSilentlyRetargetAnEdit() {
        val editing = initial.copy(draft = SpeechDraft("local", "renamed"))
        val changed = editing.receive(2, "web")
        assertEquals(2, changed.snapshot)
        assertEquals(editing.draft, changed.draft)
        assertNotEquals("web", changed.draft!!.original)
    }

    @Test fun newDraftIsPendingEvenWhenIdenticalToTheActiveTemplate() {
        val creating = initial.copy(draft = SpeechDraft("local", creating = true))
        assertTrue(creating.draft!!.dirty)
        assertTrue(creating.receive(2, "local").draft!!.creating)
    }
}
