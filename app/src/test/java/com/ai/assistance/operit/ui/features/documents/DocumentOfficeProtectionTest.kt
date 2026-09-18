package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeProtectionTest {
    private val state = DocumentOfficeEngineState(status = DocumentOfficeEngineStatus.READY,
        source = DocumentOfficeSource("/input.docx", DocumentKind.DOCX, "id", 0))

    @Test fun `only matching identity contributes office protection`() {
        assertFalse(documentOfficeProtection("other", state.copy(contentRevision = 2, editOutcomeUnknown = true), true).requiresConfirmation)
        assertFalse(documentOfficeProtection("id", state, false).requiresConfirmation)
    }
    @Test fun `private sealed copy and cancelled export do not mark content delivered`() {
        val result = documentOfficeProtection("id", state.copy(contentRevision = 2, lastSealedRevision = 2), false)
        assertTrue(result.changed)
        assertTrue(result.requiresConfirmation)
        assertTrue(result.label.contains("尚未导出"))
    }
    @Test fun `only delivered current revision clears changed state`() {
        assertTrue(documentOfficeProtection("id", state.copy(contentRevision = 3, lastDeliveredRevision = 2), false).changed)
        val result = documentOfficeProtection("id", state.copy(contentRevision = 3, lastDeliveredRevision = 3), false)
        assertFalse(result.changed)
        assertTrue(result.label.contains("原文件未改写"))
    }
    @Test fun `unknown edit save or delivery remains protected even without changed revision`() {
        for (value in listOf(state.copy(editOutcomeUnknown = true),
            state.copy(saveResult = DocumentOfficeSaveResult(DocumentOfficeSaveStatus.UNKNOWN)))) {
            assertTrue(documentOfficeProtection("id", value, false).uncertain)
        }
        assertTrue(documentOfficeProtection("id", state, true).requiresConfirmation)
    }
    @Test fun `pending edits block lifecycle actions even before revision is updated`() {
        assertTrue(documentOfficeProtection("id", state.copy(pendingEditCount = 1), false).operating)
        assertTrue(documentOfficeProtection("id", state.copy(status = DocumentOfficeEngineStatus.SAVING), false).operating)
        assertFalse(documentOfficeProtection("id", state.copy(status = DocumentOfficeEngineStatus.FAILED), false).operating)
    }
}
