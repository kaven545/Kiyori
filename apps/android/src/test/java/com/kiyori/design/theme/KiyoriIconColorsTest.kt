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

    @Test
    fun `same glyphs share unified role across settings home, drawers, and tools`() {
        assertEquals(KiyoriIconRole.AD_BLOCK, kiyoriIconRole("Shield"))
        assertEquals(KiyoriIconRole.AD_BLOCK, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.AD_BLOCKER))
        assertEquals(KiyoriIconRole.DIAGNOSTICS, kiyoriIconRole("BugReport"))
        assertEquals(KiyoriIconRole.DIAGNOSTICS, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.LOG_CENTER))
        assertEquals(KiyoriIconRole.VOICE, kiyoriIconRole("GraphicEq"))
        assertEquals(KiyoriIconRole.VOICE, kiyoriIconRole("Mic"))
        assertEquals(KiyoriIconRole.VOICE, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.VOICE))
        assertEquals(KiyoriIconRole.AUDIO, kiyoriIconRole("Audiotrack"))
        assertEquals(KiyoriIconRole.AUDIO, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.MUSIC_PLAYER))
        assertEquals(KiyoriIconRole.NETWORK, kiyoriIconRole("VpnKey"))
        assertEquals(KiyoriIconRole.NETWORK, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.NETWORK_PROXY))
        assertEquals(KiyoriIconRole.ABOUT, kiyoriIconRole("Info"))
        assertEquals(KiyoriIconRole.ABOUT, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.ABOUT))
        assertEquals(KiyoriIconRole.SECURITY, kiyoriIconRole("Security"))
        assertEquals(KiyoriIconRole.SECURITY, kiyoriIconRole("VerifiedUser"))
        assertEquals(KiyoriIconRole.SECURITY, resolveKiyoriSettingsSectionIconRole(KiyoriSettingsSectionIconPalette.PERMISSIONS))
    }

    @Test
    fun `custom 12-color palette matches its Chinese labels accurately`() {
        val purpleHue = KiyoriOklch.fromColor(resolveKiyoriSettingsHomeIconColors(KiyoriSettingsHomeIconPalette.AI_ASSISTANT, false).icon).h
        val goldHue = KiyoriOklch.fromColor(resolveKiyoriSettingsHomeIconColors(KiyoriSettingsHomeIconPalette.MUSIC_PLAYER, false).icon).h
        val cyanHue = KiyoriOklch.fromColor(resolveKiyoriSettingsHomeIconColors(KiyoriSettingsHomeIconPalette.MORE_FEATURES, false).icon).h
        val brownHue = KiyoriOklch.fromColor(resolveKiyoriSettingsHomeIconColors(KiyoriSettingsHomeIconPalette.AD_BLOCKER, false).icon).h
        assertTrue("紫色应位于紫罗兰色相区，实际=$purpleHue", purpleHue in 265.0..325.0)
        assertTrue("金色应位于琥珀金色相区，实际=$goldHue", goldHue in 65.0..105.0)
        assertTrue("青色应位于晴空青色相区，实际=$cyanHue", cyanHue in 195.0..240.0)
        assertTrue("棕色应位于暖棕红褐区，实际=$brownHue", brownHue in 35.0..70.0)
        assertEquals(12, kiyoriCustomIconColorLabels.size)
    }

    @Test
    fun `feature icon color modes keep contrast, determinism, and safety status protection`() {
        val accent = KiyoriAppAccent.preset(KiyoriAppAccent.ID_MIST)
        val browserLight = resolveKiyoriIconColors(KiyoriIconRole.BROWSER, false)
        val audioLight = resolveKiyoriIconColors(KiyoriIconRole.AUDIO, false)
        val dangerLight = resolveKiyoriIconColors(KiyoriIconRole.DANGER, false)

        for (dark in listOf(false, true)) {
            val baseA = resolveKiyoriIconColors(KiyoriIconRole.BROWSER, dark)
            val baseB = resolveKiyoriIconColors(KiyoriIconRole.AUDIO, dark)
            for (mode in KiyoriFeatureIconColorMode.entries) {
                val resA = resolveKiyoriFeatureIconColors(baseA, mode, dark, accent, if (dark) Color(0xFF1A2230) else Color(0xFFF3F6FB))
                val resA2 = resolveKiyoriFeatureIconColors(baseA, mode, dark, accent, if (dark) Color(0xFF1A2230) else Color(0xFFF3F6FB))
                assertEquals("Same icon must resolve identically in $mode", resA, resA2)
                assertTrue("Icon contrast >= 3.0 in $mode/$dark", kiyoriWcagContrastRatio(resA.icon, resA.container) >= 3.0f)
                val resB = resolveKiyoriFeatureIconColors(baseB, mode, dark, accent)
                if (mode == KiyoriFeatureIconColorMode.THEME_MONO) {
                    assertEquals(resA.icon, resB.icon)
                } else {
                    assertNotEquals(resA.icon, resB.icon)
                }
            }
        }
        // Safety status stays red even in THEME_MONO / THEME_HARMONY
        assertEquals(
            dangerLight,
            resolveKiyoriFeatureIconColors(dangerLight, KiyoriFeatureIconColorMode.THEME_MONO, false, accent, isSafetyStatus = true),
        )
        assertNotEquals(browserLight.icon, audioLight.icon)
    }

    @Test
    fun `camera and image role uses warm amber-orange instead of purple`() {
        assertEquals(KiyoriIconRole.IMAGE, kiyoriIconRole("PhotoCamera"))
        assertEquals(KiyoriIconRole.IMAGE, kiyoriIconRole("Image"))
        val lightHue = KiyoriOklch.fromColor(resolveKiyoriIconColors(KiyoriIconRole.IMAGE, false).icon).h
        val darkHue = KiyoriOklch.fromColor(resolveKiyoriIconColors(KiyoriIconRole.IMAGE, true).icon).h
        assertTrue("IMAGE 浅色应为暖琥珀橙而非紫色，实际 hue=$lightHue", lightHue in 45.0..85.0)
        assertTrue("IMAGE 深色应为暖琥珀橙而非紫色，实际 hue=$darkHue", darkHue in 55.0..95.0)
    }

    @Test
    fun `liquid glass config defaults frosted enabled, migrates legacy defaults, clamps bounds, and AMOLED pure black applies in dark mode only`() {
        val defaultGlass = KiyoriLiquidGlassConfig()
        assertTrue(defaultGlass.enabled)
        assertEquals(42, defaultGlass.opacityPercent)
        assertEquals(18f, defaultGlass.blurDp)
        assertEquals(16f, defaultGlass.refractionHeightDp)
        assertEquals(20f, defaultGlass.refractionAmountDp)
        assertTrue(defaultGlass.depthEffect)
        assertTrue(defaultGlass.chromaticAberration)
        assertTrue(defaultGlass.reduceInPowerSave)

        val migratedLegacy = KiyoriLiquidGlassConfig(
            presetId = KiyoriLiquidGlassConfig.PRESET_MIST_FROST,
            opacityPercent = 22,
            blurDp = 14f,
            refractionHeightDp = 20f,
            refractionAmountDp = 26f,
        ).migrateLegacyDefault()
        assertEquals(42, migratedLegacy.opacityPercent)
        assertEquals(18f, migratedLegacy.blurDp)
        assertEquals(16f, migratedLegacy.refractionHeightDp)
        assertEquals(20f, migratedLegacy.refractionAmountDp)

        val userCustom = KiyoriLiquidGlassConfig(
            presetId = KiyoriLiquidGlassConfig.PRESET_CUSTOM,
            opacityPercent = 22,
            blurDp = 14f,
            refractionHeightDp = 20f,
            refractionAmountDp = 26f,
        ).migrateLegacyDefault()
        assertEquals(22, userCustom.opacityPercent)

        val clamped = KiyoriLiquidGlassConfig(
            opacityPercent = 999,
            blurDp = -5f,
            refractionHeightDp = 99f,
            refractionAmountDp = 200f,
        ).normalized()
        assertEquals(70, clamped.opacityPercent)
        assertEquals(0f, clamped.blurDp)
        assertEquals(32f, clamped.refractionHeightDp)
        assertEquals(48f, clamped.refractionAmountDp)

        val amoledConfig = KiyoriGlobalAppearanceConfig(amoledPureBlack = true)
        val darkResolved = resolveKiyoriAppearance(amoledConfig, isDark = true)
        val lightResolved = resolveKiyoriAppearance(amoledConfig, isDark = false)
        assertEquals(Color.Black, darkResolved.colorScheme.background)
        assertEquals(Color.Black, darkResolved.mistBackdropColors.backdropTop)
        assertEquals(Color.Black, darkResolved.mistBackdropColors.backdropBottom)
        assertNotEquals(Color.Black, lightResolved.colorScheme.background)
    }
}
