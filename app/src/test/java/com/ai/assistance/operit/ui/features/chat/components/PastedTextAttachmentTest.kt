package com.ai.assistance.operit.ui.features.chat.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PastedTextAttachmentTest {

    @Test fun ordinaryEditsNeverReadClipboard() {
        val previous = TextFieldValue("hello", selection = TextRange(5))
        listOf(
            TextFieldValue("helloa", selection = TextRange(6)),
            TextFieldValue("hello", selection = TextRange(0)),
            TextFieldValue("hell", selection = TextRange(4)),
            TextFieldValue("helloabcdef", composition = TextRange(5, 11)),
        ).forEach { proposed ->
            assertNull(extractLongClipboardPaste(previous, proposed, 3) {
                error("Ordinary edit read the clipboard")
            })
        }
    }

    @Test fun longSelectionReplacementReadsClipboardExactlyOnce() {
        var reads = 0
        val result = extractLongClipboardPaste(
            TextFieldValue("before old after", selection = TextRange(10, 7)),
            TextFieldValue("before replacement after"), 3,
        ) { reads++; "replacement" }
        assertEquals("replacement", result)
        assertEquals(1, reads)
    }

    @Test fun thresholdAndNonMatchingClipboardAreNotAttachments() {
        assertNull(extractLongClipboardPaste(TextFieldValue(""), TextFieldValue("abc"), 3) {
            error("Threshold is exclusive")
        })
        assertNull(extractLongClipboardPaste(TextFieldValue(""), TextFieldValue("abcd"), 3) { "other" })
    }

    @Test
    fun extractClipboardPastedText_returnsTextInsertedAtCursor() {
        val previous = TextFieldValue("Before after", selection = TextRange(7))
        val proposed = TextFieldValue("Before inserted after", selection = TextRange(16))

        val pastedText = extractClipboardPastedText(previous, proposed, "inserted ")

        assertEquals("inserted ", pastedText)
    }

    @Test
    fun extractClipboardPastedText_returnsTextReplacingSelection() {
        val previous = TextFieldValue("first second", selection = TextRange(0, 5))
        val proposed = TextFieldValue("replacement second", selection = TextRange(11))

        val pastedText = extractClipboardPastedText(previous, proposed, "replacement")

        assertEquals("replacement", pastedText)
    }

    @Test
    fun extractClipboardPastedText_acceptsNormalizedClipboardLineEndings() {
        val previous = TextFieldValue("")
        val proposed = TextFieldValue("first\nsecond", selection = TextRange(12))

        val pastedText = extractClipboardPastedText(previous, proposed, "first\r\nsecond")

        assertEquals("first\nsecond", pastedText)
    }

    @Test
    fun extractClipboardPastedText_ignoresTextThatDoesNotMatchClipboard() {
        val previous = TextFieldValue("Before after", selection = TextRange(7))
        val proposed = TextFieldValue("Before inserted after", selection = TextRange(16))

        val pastedText = extractClipboardPastedText(previous, proposed, "different")

        assertNull(pastedText)
    }
}
