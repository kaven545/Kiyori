package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentChromeVisibilityTest {
    private val threshold = 24f
    private fun scroll(state: DocumentChromeState, vararg deltas: Float, atTop: Boolean = false) =
        deltas.fold(state) { current, delta -> documentChromeAfterScroll(current, delta, atTop, threshold) }

    @Test fun `reading further hides only after the threshold is crossed`() {
        val partial = scroll(DocumentChromeState(), -10f, -10f)
        assertTrue(partial.visible)
        assertEquals(-20f, partial.accumulated, 0.001f)
        val hidden = scroll(partial, -10f)
        assertFalse(hidden.visible)
        assertEquals(0f, hidden.accumulated, 0.001f)
    }

    @Test fun `scrolling back reveals the chrome again`() {
        val hidden = scroll(DocumentChromeState(), -30f)
        assertFalse(hidden.visible)
        assertTrue(scroll(hidden, 12f, 13f).visible)
    }

    @Test fun `novel scrolling back and reaching top leave chrome hidden until tapped`() {
        val hidden = DocumentChromeState(visible = false)
        assertFalse(documentChromeAfterScroll(hidden, 40f, false, threshold, revealOnReverse = false).visible)
        assertFalse(documentChromeAfterScroll(hidden, 40f, true, threshold, revealOnReverse = false).visible)
        assertTrue(documentChromeAfterTap(hidden, true).visible)
    }

    /** 手指小幅抖动会交替出正负位移；不清零就会把噪声累加成一次误触发。 */
    @Test fun `direction reversal clears the accumulator instead of adding up`() {
        val jitter = scroll(DocumentChromeState(), -20f, 5f)
        assertEquals(5f, jitter.accumulated, 0.001f)
        assertTrue(jitter.visible)
        assertTrue(scroll(jitter, -20f, 20f, -20f).visible)
    }

    @Test fun `reaching the top forces the chrome open and clears the accumulator`() {
        val hidden = scroll(DocumentChromeState(), -30f)
        val top = documentChromeAfterScroll(hidden, -50f, atTop = true, threshold = threshold)
        assertTrue(top.visible)
        assertEquals(0f, top.accumulated, 0.001f)
    }

    @Test fun `zero and non finite deltas never change the state`() {
        val state = DocumentChromeState(visible = false, accumulated = -7f)
        assertEquals(state, documentChromeAfterScroll(state, 0f, false, threshold))
        assertEquals(state, documentChromeAfterScroll(state, Float.NaN, false, threshold))
        assertEquals(state, documentChromeAfterScroll(state, Float.POSITIVE_INFINITY, false, threshold))
        assertThrows(IllegalArgumentException::class.java) { documentChromeAfterScroll(state, -30f, false, 0f) }
    }

    @Test fun `any lock keeps the chrome visible while the hidden state is preserved`() {
        val hidden = DocumentChromeState(visible = false)
        assertFalse(hidden.resolve(DocumentChromeLocks()))
        listOf(DocumentChromeLocks(keyboard = true), DocumentChromeLocks(drawer = true),
            DocumentChromeLocks(find = true), DocumentChromeLocks(busy = true))
            .forEach { assertTrue(it.toString(), hidden.resolve(it)) }
        assertFalse(hidden.visible)
    }

    @Test fun `tapping at chapter start stays hidden until an actual scroll or another tap`() {
        val hidden = documentChromeAfterTap(DocumentChromeState(), true)
        assertFalse(hidden.resolve(DocumentChromeLocks()))
        assertEquals(hidden, documentChromeAfterScroll(hidden, 0f, true, threshold))
        assertTrue(documentChromeAfterTap(hidden, true).visible)
        assertTrue(documentChromeAfterScroll(hidden, 3f, true, threshold).visible)
    }

    /** 编辑态单击是定位光标，办公选区态单击是设置端点；两者都不能顺带切换 chrome。 */
    @Test fun `tap toggles only outside editing and text selection`() {
        assertTrue(documentChromeTogglesOnTap(DocumentViewerMode.PREVIEW, selectingText = false))
        assertTrue(documentChromeTogglesOnTap(DocumentViewerMode.READ, selectingText = false))
        assertFalse(documentChromeTogglesOnTap(DocumentViewerMode.EDIT, selectingText = false))
        assertFalse(documentChromeTogglesOnTap(DocumentViewerMode.PREVIEW, selectingText = true))

        val visible = DocumentChromeState(visible = true, accumulated = -9f)
        assertEquals(DocumentChromeState(visible = false, accumulated = 0f), documentChromeAfterTap(visible, true))
        assertEquals(visible, documentChromeAfterTap(visible, false))
    }
}
