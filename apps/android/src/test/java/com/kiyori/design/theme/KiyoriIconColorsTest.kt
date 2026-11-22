package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class KiyoriIconColorsTest {
    @Test fun newlyInventoriedVariantsKeepTheirFunctionalIdentity() {
        listOf("PlayCircleOutline" to "PlayCircle", "PauseCircleOutline" to "Pause",
            "StarBorder" to "StarOutline", "StarHalf" to "Star", "DownloadForOffline" to "Download",
            "Computer" to "DesktopWindows", "CloudSync" to "Backup", "AutoStories" to "MenuBook",
            "PhotoSizeSelectSmall" to "Image", "DocumentScanner" to "DocumentScanner").forEach { (variant, base) ->
            assertNotNull(variant, kiyoriIconRole(variant))
            assertEquals(variant, kiyoriIconRole(base), kiyoriIconRole("Outlined.$variant"))
        }
    }
    @Test
    fun `all roles are distinguishable and readable on badges and plain surfaces`() {
        for (dark in listOf(false, true)) {
            val pairs = KiyoriIconRole.entries.map { resolveKiyoriIconColors(it, dark) }
            assertEquals(pairs.size, pairs.map { it.icon }.toSet().size)
            assertEquals(pairs.size, pairs.map { it.container }.toSet().size)
            pairs.forEach { colors ->
                val surfaces = if (dark) listOf(Color(0xFF121212), Color(0xFF303134))
                    else listOf(Color.White, Color(0xFFE8EAED))
                (surfaces + colors.container).forEach { surface ->
                    val contrast = (maxOf(colors.icon.luminance(), surface.luminance()) + .05f) /
                        (minOf(colors.icon.luminance(), surface.luminance()) + .05f)
                    assertTrue("$colors on $surface: $contrast", contrast >= 3f)
                }
            }
        }
    }

    @Test
    fun `glyph variants share identity and unknown plugin glyphs remain caller owned`() {
        val names =
            listOf(
                "Download", "Folder", "SmartToy", "Memory", "Extension", "Language", "MusicNote",
                "History", "Radar", "FindReplace", "Handyman", "Inventory2", "MyLocation",
                "PanTool", "Print", "SkipNext", "SkipPrevious",
                "AccountBox", "Album", "CalendarMonth", "ChatBubbleOutline", "FastForward",
                "FastRewind", "FavoriteBorder", "FlashlightOff", "FlashlightOn", "GraphicEq",
                "Headphones", "Leaderboard", "LibraryMusic", "LiveTv", "LocalFireDepartment",
                "LooksOne", "Lyrics", "Movie", "OndemandVideo", "Paid", "PersonOutline",
                "PlaylistAdd", "PlaylistPlay", "QueueMusic", "RepeatOne", "ScreenRotation",
                "Shuffle", "SmartDisplay", "Subtitles", "Timer", "WatchLater",
            )
        for (name in names) {
            val expected = kiyoriIconRole(name)
            assertNotNull(expected)
            for (prefix in listOf("Filled", "Outlined", "Rounded", "Sharp", "TwoTone", "AutoMirrored.Filled")) {
                assertEquals(expected, kiyoriIconRole("$prefix.$name"))
            }
        }
        assertNull(kiyoriIconRole("Plugin.CustomLogo"))
    }

    @Test
    fun `explicit page tones override generic glyph identities only when requested`() {
        for (dark in listOf(false, true)) {
            assertEquals(
                resolveKiyoriSemanticColors(KiyoriSemanticTone.PINK, dark),
                resolveKiyoriIconColors("Extension", KiyoriSemanticTone.PINK, dark, toneIsAuthoritative = true),
            )
            assertEquals(
                resolveKiyoriSemanticColors(KiyoriSemanticTone.PURPLE, dark),
                resolveKiyoriIconColors("Apps", KiyoriSemanticTone.PURPLE, dark, toneIsAuthoritative = true),
            )
            assertEquals(
                resolveKiyoriSemanticColors(KiyoriSemanticTone.RED, dark),
                resolveKiyoriIconColors("RestoreFromTrash", KiyoriSemanticTone.RED, dark, toneIsAuthoritative = true),
            )
            assertEquals(
                resolveKiyoriIconColors(KiyoriIconRole.TOOLS, dark),
                resolveKiyoriIconColors("Apps", KiyoriSemanticTone.PURPLE, dark),
            )
        }
    }

    @Test
    fun `related file and content glyphs keep cross surface identities`() {
        listOf("Download" to "FileDownload", "Folder" to "FolderOpen", "AudioFile" to "MusicNote",
            "VideoFile" to "PlayCircle", "Code" to "DataObject", "Description" to "InsertDriveFile",
            "Bookmark" to "Bookmarks", "BookmarkAdd" to "BookmarkAdded",
            "Favorite" to "FavoriteBorder", "Person" to "PersonOutline",
            "MusicNote" to "Headphones", "VideoFile" to "Movie", "CalendarToday" to "CalendarMonth",
            "ChatBubble" to "ChatBubbleOutline", "SkipNext" to "FastForward").forEach { (first, second) ->
            assertEquals(kiyoriIconRole(first), kiyoriIconRole(second))
        }
        assertEquals(KiyoriIconRole.NEUTRAL, kiyoriIconRole("ArrowBack"))
        assertEquals(KiyoriIconRole.DANGER, kiyoriIconRole("FolderOff"))
        assertNotEquals(kiyoriIconRole("Folder"), kiyoriIconRole("FolderOff"))
        assertNotEquals(kiyoriIconRole("Favorite"), kiyoriIconRole("Bookmark"))
        assertEquals(KiyoriIconRole.AI, kiyoriIconRole("KiyoriAiSparkle"))
        assertEquals(KiyoriIconRole.MEMORY, kiyoriIconRole("Memory"))
        assertEquals(KiyoriIconRole.BROWSER, kiyoriIconRole("History"))
        assertEquals(KiyoriIconRole.MEDIA_DISCOVERY, kiyoriIconRole("Radar"))
        assertNotEquals(kiyoriIconRole("Memory"), kiyoriIconRole("Apps"))
        assertNotEquals(kiyoriIconRole("Extension"), kiyoriIconRole("Memory"))
    }

    @Test
    fun `drawer destinations use distinct role and color identities in both themes`() {
        val names = listOf("SmartToy", "Memory", "Extension", "Apps", "AccountTree", "Settings")
        val roles = names.map { requireNotNull(kiyoriIconRole(it)) }
        assertEquals(names.size, roles.toSet().size)
        for (dark in listOf(false, true)) {
            val colors = roles.map { resolveKiyoriIconColors(it, dark) }
            assertEquals(names.size, colors.map { it.icon }.toSet().size)
            val workflowIcon = resolveKiyoriIconColors(KiyoriIconRole.AUTOMATION, dark)
            val workflowTone = resolveKiyoriSemanticColors(KiyoriSemanticTone.CYAN, dark)
            assertEquals(workflowTone.icon, workflowIcon.icon)
            assertEquals(workflowTone.container, workflowIcon.container)
        }
    }

    @Test
    fun `settings home functional glyphs have twelve distinct identities`() {
        val names = listOf("AccountCircle", "KiyoriAiSparkle", "Apps", "Language", "Download", "Folder",
            "PlayCircle", "Audiotrack", "Shield", "Palette", "Backup", "Widgets")
        assertEquals(12, names.map(::kiyoriIconRole).toSet().size)
        for (dark in listOf(false, true)) {
            assertEquals(12, names.map { resolveKiyoriIconColors(requireNotNull(kiyoriIconRole(it)), dark).icon }.toSet().size)
        }
    }

    @Test
    fun `bright icons keep a readable same hue text foreground`() {
        for (dark in listOf(false, true)) for (role in KiyoriIconRole.entries) {
            val colors = resolveKiyoriIconColors(role, dark)
            val surfaces = if (dark) listOf(Color(0xFF121212), Color(0xFF303134))
                else listOf(Color.White, Color(0xFFE8EAED))
            for (surface in surfaces + colors.container) {
                val contrast = (maxOf(colors.content.luminance(), surface.luminance()) + .05f) /
                    (minOf(colors.content.luminance(), surface.luminance()) + .05f)
                assertTrue("$role text on $surface: $contrast", contrast >= 4.5f)
            }
            if (!dark) assertTrue(colors.icon.luminance() > colors.content.luminance())
        }
    }

    @Test
    fun `settings detail no longer forks generic semantic colors`() {
        for (dark in listOf(false, true)) for (tone in KiyoriSemanticTone.entries) {
            assertEquals(resolveKiyoriSemanticColors(tone, dark), resolveKiyoriSettingsIconColors(tone, dark))
        }
    }
}
