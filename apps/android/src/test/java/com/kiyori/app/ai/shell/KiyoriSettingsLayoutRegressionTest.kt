package com.kiyori.app.ai.shell

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 保护默认首页密度与大字体扩展，以及曾导致正文消失的 Compose 测量边界。 */
class KiyoriSettingsLayoutRegressionTest {
    @Test
    fun homeRowsKeepDefaultDensityAndAllowLargeTextToGrow() {
        assertEquals(52, KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP)
        val home = source("app/ai/shell/KiyoriSettingsHomePage.kt")
        assertTrue(home.contains(".heightIn(min = KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP.dp)"))
        assertTrue(home.contains("KiyoriSettingsIconBadge("))
        assertTrue(home.contains("entry.iconPalette.resolveSettingsHomeIconColors()"))
        assertTrue(source("ui/components/KiyoriSettingsIconBadge.kt").contains(".size(32.dp)"))
        assertFalse(home.contains(".height(KIYORI_SETTINGS_HOME_ROW_HEIGHT_DP.dp)"))
    }

    @Test
    fun promptTabsCannotClaimTheWholeContentViewport() {
        val prompts = source("feature/settings/screens/ModelPromptsSettingsScreen.kt")
        assertTrue(prompts.contains("AssistantSections("))
        val tab = source("ui/components/settings/workspace/AssistantWorkspace.kt")
            .substringAfter("internal fun AssistantSections(").substringBefore("\n@Composable")
        assertTrue(tab.contains(".selectableGroup()"))
        assertTrue(tab.contains("Role.Tab"))
        assertFalse(tab.contains(".fillMaxHeight("))
        assertFalse(tab.contains(".fillMaxSize("))
        assertTrue(tab.contains(".heightIn(min = 48.dp)"))
        assertTrue(tab.contains(".selectable("))
        assertTrue(prompts.contains("Box(Modifier.weight(1f).fillMaxWidth())"))
    }

    @Test
    fun mediaDetailsDoNotReuseTheRootScrollPosition() {
        val video = source("app/ai/shell/KiyoriPlayerSettingsPage.kt")
        val music = source("feature/toolbox/music/MusicSettingsPage.kt")
        assertTrue(video.contains("listState = if (detail == null) rootScroll else detailScroll"))
        assertTrue(music.contains("listState = if (desktopLyrics) lyricScroll else rootScroll"))
        assertTrue(video.contains("detailScroll.scrollToItem(0)"))
    }

    @Test
    fun groupFieldsDoNotAdvertiseAnEmptyExpansionAction() {
        val prompts = source("feature/settings/screens/ModelPromptsSettingsScreen.kt")
        val group = prompts.substringAfter("private fun GroupCardDialog(").substringBefore("\n@Composable")
        assertFalse(group.contains("onExpandClick = { /*"))
        assertTrue(group.contains(".weight(1f, fill = false)"))
        val card = source("feature/settings/components/CharacterCardDialog.kt")
        assertTrue(card.contains("if (onExpandClick != null) IconButton("))
        assertTrue(card.contains(".weight(1f, fill = false)"))
    }

    @Test
    fun settingsDetailDoesNotDuplicateTheRootQueuePreferences() {
        val video = source("feature/player/PlayerExperienceSettingsContent.kt")
        val controls = video.substringAfter("internal fun PlayerControlSettingsContent(")
        assertTrue(controls.substringAfter("if (!settingsPage) {").contains("store::setAutoPlayNext"))
        assertFalse(controls.substringBefore("if (!settingsPage) {").contains("store::setAutoPlayNext"))
    }

    @Test
    fun replyTimingSlidersPersistOnlyAtGestureCompletion() {
        val reply = source("feature/settings/screens/WaifuModeSettingsScreen.kt")
        assertTrue(reply.contains("onValueChange = { mergeDelayDraft = it }"))
        assertTrue(reply.contains("onValueChange = { characterDelayDraft = it }"))
        assertEquals(2, Regex("onValueChangeFinished =").findAll(reply).count())
        assertTrue(reply.contains("catch (cancelled: CancellationException) { throw cancelled }"))
    }

    private fun source(relative: String): String {
        var directory: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = directory?.let { File(it, "apps/android/src/main/java/com/kiyori/$relative") }
            if (candidate?.isFile == true) return candidate.readText()
            directory = directory?.parentFile
        }
        throw AssertionError("Repository source not found: $relative")
    }
}
