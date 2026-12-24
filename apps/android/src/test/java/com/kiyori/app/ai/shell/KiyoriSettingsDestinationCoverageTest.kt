package com.kiyori.app.ai.shell

import com.kiyori.app.resolveKiyoriSettingsSearchDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.design.theme.KiyoriSemanticTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSettingsDestinationCoverageTest {
    @Test
    fun `agent hub keeps 4 groups and 21 unique rows with one hue per group`() {
        assertEquals(4, agentSettingsGroups.size)
        assertEquals(listOf(4, 7, 4, 6), agentSettingsGroups.map { it.entries.size })
        assertEquals(21, allAgentSettingsRows.size)
        assertEquals(21, allAgentSettingsRows.map { it.id }.toSet().size)
        assertEquals(21, allAgentSettingsRows.map { it.detail }.toSet().size)
        assertEquals(
            listOf(
                KiyoriSemanticTone.BLUE,
                KiyoriSemanticTone.ORANGE,
                KiyoriSemanticTone.PURPLE,
                KiyoriSemanticTone.GREEN,
            ),
            agentSettingsGroups.map { it.id.tone },
        )
    }

    @Test
    fun `every KiyoriSettingsDetail and anchor resolves to a real Screen`() {
        KiyoriSettingsDetail.entries.forEach { detail ->
            val screen = resolveKiyoriSettingsSearchDetail(detail, null)
            assertNotNull("detail=$detail must resolve to a Screen", screen)
        }
        KiyoriSettingsAnchor.entries.forEach { anchor ->
            val screen = resolveKiyoriSettingsSearchDetail(KiyoriSettingsDetail.SETTINGS, anchor)
            assertNotNull("anchor=$anchor must resolve", screen)
        }
        assertTrue(
            resolveKiyoriSettingsSearchDetail(
                KiyoriSettingsDetail.EXTENSIONS_PACKAGES,
                KiyoriSettingsAnchor.EXTENSION_RUN_PARAMS,
            ) is com.kiyori.app.ai.screens.Screen.ExtensionsSettings,
        )
    }
}
