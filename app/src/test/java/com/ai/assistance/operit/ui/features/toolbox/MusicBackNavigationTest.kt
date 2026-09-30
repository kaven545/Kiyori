package com.ai.assistance.operit.ui.features.toolbox

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicBackNavigationTest {
    @Test fun `listening skips music list and stale catalog`() {
        for (detail in listOf(false, true)) for (catalog in listOf(false, true)) {
            assertEquals(MusicBackTarget.SOURCE, musicBackTarget(false, false, false, false, detail, true, catalog))
        }
    }

    @Test fun `listening closes overlays before leaving source`() {
        assertEquals(MusicBackTarget.QUEUE, musicBackTarget(true, true, true, false, true, true, true))
        assertEquals(MusicBackTarget.SETTINGS, musicBackTarget(false, true, true, false, true, true, true))
        assertEquals(MusicBackTarget.DRAWER, musicBackTarget(false, false, true, false, true, true, true))
    }

    @Test fun `ordinary music retains detail selection and catalog back hierarchy`() {
        assertEquals(MusicBackTarget.LIST, musicBackTarget(false, false, false, true, true, false, true))
        assertEquals(MusicBackTarget.SELECTION, musicBackTarget(false, false, false, true, false, false, true))
        assertEquals(MusicBackTarget.CATALOG, musicBackTarget(false, false, false, false, false, false, true))
        assertEquals(MusicBackTarget.SOURCE, musicBackTarget(false, false, false, false, false, false, false))
    }
}
