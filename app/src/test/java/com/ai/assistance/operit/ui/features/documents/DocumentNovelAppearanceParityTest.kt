package com.ai.assistance.operit.ui.features.documents

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class DocumentNovelAppearanceParityTest {
    @Test fun `placing nonempty information moves it across all six slots`() {
        val original = DocumentNovelInfoStyle(headerLeft = 3, headerMiddle = 3, headerRight = 3,
            footerLeft = 3, footerMiddle = 3, footerRight = 3, color = 0xFF123456)
        for (slot in 0..5) {
            val changed = original.selectSlot(slot, 3)
            assertEquals(List(6) { if (it == slot) 3 else 0 }, changed.slots())
            assertEquals(original.color, changed.color)
            assertEquals(changed, DocumentNovelInfoStyle.fromJson(changed.json()))
        }
        // 旧配置不在读取时被隐式改写，只有主动选择才去重。
        assertEquals(original, DocumentNovelInfoStyle.fromJson(original.json()))
    }

    @Test fun `selecting empty slot leaves other information untouched`() {
        val original = DocumentNovelInfoStyle()
        for (slot in 0..5) {
            val expected = original.slots().toMutableList().apply { this[slot] = 0 }
            assertEquals(expected, original.selectSlot(slot, 0).slots())
        }
        assertThrows(IllegalArgumentException::class.java) { original.selectSlot(6, 2) }
        assertThrows(IllegalArgumentException::class.java) { original.selectSlot(0, 8) }
    }

    @Test fun `weight and conversion labels mark only the current choice`() {
        for (index in listOf(0, 2, 4)) {
            val text = documentNovelChoiceLabel("常/粗/细", index, Color.Blue)
            assertEquals("常/粗/细", text.text)
            assertEquals(index, text.spanStyles.single().start)
            assertEquals(index + 1, text.spanStyles.single().end)
        }
        assertTrue(documentNovelChoiceLabel("简/繁", null, Color.Blue).spanStyles.isEmpty())
        assertEquals(2, documentNovelChoiceLabel("简/繁", 2, Color.Blue).spanStyles.single().start)
    }

    @Test fun `normal viewport preserves margins exactly`() {
        assertEquals(DocumentNovelVerticalLayout(64f, 80f, true),
            documentNovelVerticalLayout(600f, 48f, 24f, 40f, 64f, 80f))
    }

    @Test fun `small viewport reserves a complete line without invading system or information insets`() {
        for (height in 80..700 step 7) for (line in listOf(24f, 48f, 99f)) {
            val result = documentNovelVerticalLayout(height.toFloat(), line, 24f, 40f, 124f, 240f)
            assertTrue(result.top >= 24f)
            assertTrue(result.bottom >= 40f)
            if (result.canFitLine) {
                assertTrue(height - result.top - result.bottom >= line - .001f)
                assertEquals((result.top - 24f) * 2f, result.bottom - 40f, .001f)
            } else assertTrue(height - 64f < line)
        }
    }

    @Test fun `impossible viewport explicitly rejects a half line`() {
        val result = documentNovelVerticalLayout(100f, 50f, 40f, 30f, 80f, 90f)
        assertFalse(result.canFitLine)
        assertEquals(40f, result.top, 0f)
        assertEquals(30f, result.bottom, 0f)
    }
}
