package com.kiyori.design.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KiyoriGlobalAppearanceEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun oklchAllPresetsAndDerivedHuesPassWcagContrastGuard() {
        for (preset in KiyoriAppAccent.presets) {
            val neutrals = KiyoriNeutralTones.forAccent(preset)
            assertTrue(
                "Preset ${preset.id} light text contrast failed",
                kiyoriWcagContrastRatio(preset.onSeed, preset.seed) >= 4.5f,
            )
            assertTrue(
                "Preset ${preset.id} dark text contrast failed",
                kiyoriWcagContrastRatio(preset.onSeedDark, preset.seedDark) >= 4.5f,
            )
            assertTrue(
                "Preset ${preset.id} light on surface contrast failed",
                kiyoriWcagContrastRatio(preset.seed, neutrals.mistHighest) >= 3.0f,
            )
        }

        // Verify 12 arbitrary hue angles across full wheel
        for (deg in 0 until 360 step 30) {
            val pick = KiyoriAppAccent.hueColor(deg.toDouble(), chroma = 0.12)
            val accent = KiyoriAppAccent.derive(pick, id = "hue_$deg")
            val neutrals = KiyoriNeutralTones.forAccent(accent)
            assertTrue(
                "Derived hue $deg light text contrast failed",
                kiyoriWcagContrastRatio(accent.onSeed, accent.seed) >= 4.5f,
            )
            assertTrue(
                "Derived hue $deg dark text contrast failed",
                kiyoriWcagContrastRatio(accent.onSeedDark, accent.seedDark) >= 4.5f,
            )
            assertTrue(
                "Derived hue $deg light surface contrast failed",
                kiyoriWcagContrastRatio(accent.seed, neutrals.mistHighest) >= 3.0f,
            )
        }
    }

    @Test
    fun themePackExtendsInheritanceAndExplicitNullResetWork() {
        val raw = """
            {
              "schema": 1,
              "id": "paper-night-rain",
              "name": "夜雨书卷",
              "extends": "paper",
              "palette": {
                "light": {
                  "link": "#1A5FB4",
                  "userBubble": null
                }
              },
              "components": {
                "assistantStyle": "quote",
                "sendButtonStyle": null
              },
              "emptyState": {
                "heroStyle": "seal",
                "heroGlyph": "雨"
              }
            }
        """.trimIndent()
        val obj = Json.parseToJsonElement(raw) as JsonObject
        val pack = KiyoriThemePack.parseJsonObject(obj)

        assertEquals("paper-night-rain", pack.id)
        assertEquals("夜雨书卷", pack.name)
        // Inherited from paper
        assertEquals(KiyoriThemeSurfacePreset.PAPER, pack.surfaces.preset)
        assertEquals(KiyoriBackdropPattern.GRAIN, pack.surfaces.pattern)
        assertEquals("serif", pack.typography.readingFont)
        // Overridden
        assertEquals(0xFF1A5FB4.toInt(), pack.palette.light["link"])
        assertEquals("quote", pack.components.assistantStyle)
        assertEquals("雨", pack.emptyState.heroGlyph)
        // Explicitly nulled -> reset to default
        assertNull(pack.palette.light["userBubble"])
        assertEquals("primary", pack.components.sendButtonStyle)
        // Flattened export omits extends
        assertFalse(pack.toJsonObject().containsKey("extends"))
    }

    @Test
    fun themePackValidatorRejectsMalformedAndUnsafeArchives() {
        // Path traversal rejected
        val traversalZip = buildZip(
            "../evil.json" to """{"schema":1,"id":"x","name":"X"}""".toByteArray(),
        )
        val ex1 = runCatching { KiyoriThemePackValidator.validateZipBytes(traversalZip) }.exceptionOrNull()
        assertTrue(ex1 is KiyoriThemePackValidationException)
        assertEquals("archive-unsafe-path", (ex1 as KiyoriThemePackValidationException).code)

        // Unknown top-level key rejected
        val unknownKeyJson = """{"schema":1,"id":"bad-key","name":"Bad","evilFlag":true}"""
        val ex2 = runCatching { KiyoriThemePackValidator.validateStandaloneJson(unknownKeyJson) }.exceptionOrNull()
        assertTrue(ex2 is KiyoriThemePackValidationException)
        assertEquals("theme-schema", (ex2 as KiyoriThemePackValidationException).code)

        // Unknown extends rejected
        val badExtendsJson = """{"schema":1,"id":"bad-ext","name":"Bad","extends":"nonexistent"}"""
        val ex3 = runCatching { KiyoriThemePackValidator.validateStandaloneJson(badExtendsJson) }.exceptionOrNull()
        assertTrue(ex3 is KiyoriThemePackValidationException)

        // Fake PNG magic rejected
        val fakePngZip = buildZip(
            "theme.json" to """{"schema":1,"id":"fake-png","name":"Fake","surfaces":{"backdropImage":"bg.png"}}""".toByteArray(),
            "bg.png" to "NOT_A_REAL_PNG_FILE".toByteArray(),
        )
        val ex4 = runCatching { KiyoriThemePackValidator.validateZipBytes(fakePngZip) }.exceptionOrNull()
        assertTrue(ex4 is KiyoriThemePackValidationException)
        assertEquals("theme-image-header", (ex4 as KiyoriThemePackValidationException).code)
    }

    @Test
    fun themePackLibrarySupportsAtomicInstallExportOverwriteAndDelete() {
        val lib = KiyoriThemePackLibrary(tempFolder.newFolder("theme_packs"))
        val exportedZip = lib.exportPackZipBytes(KiyoriThemePack.BambooCeladon)

        val installed = lib.installZipBytes(exportedZip, replaceExisting = false)
        assertEquals("user-bamboo-celadon", installed.id)
        assertEquals("竹韵青瓷", installed.displayName("zh"))
        assertEquals("Bamboo Celadon", installed.displayName("en"))
        assertEquals(1, lib.listUserPacks().size)

        // Duplicate install without replaceExisting fails cleanly
        val dupError = runCatching { lib.installZipBytes(exportedZip, replaceExisting = false) }.exceptionOrNull()
        assertTrue(dupError is KiyoriThemePackValidationException)
        assertEquals("theme-exists", (dupError as KiyoriThemePackValidationException).code)

        // Replace succeeds
        val replaced = lib.installZipBytes(exportedZip, replaceExisting = true)
        assertEquals("user-bamboo-celadon", replaced.id)

        // Built-in cannot be deleted; user pack can be deleted
        assertFalse(lib.deleteUserPack("bamboo-celadon"))
        assertTrue(lib.deleteUserPack("user-bamboo-celadon"))
        assertTrue(lib.listUserPacks().isEmpty())
    }

    @Test
    fun resolveKiyoriAppearanceTransformsEntirePaletteSurfacesAndShapes() {
        val defaultResolved = resolveKiyoriAppearance(KiyoriGlobalAppearanceConfig(), isDark = false)
        assertEquals(KiyoriLightColorScheme.primary, defaultResolved.colorScheme.primary)

        val customConfig = KiyoriGlobalAppearanceConfig(
            accentSource = KiyoriAccentSource.PRESET,
            accentPresetId = KiyoriAppAccent.ID_AMBER,
            surfacePreset = KiyoriThemeSurfacePreset.PAPER,
            cornerScale = 0.6f,
            reduceTransparency = true,
        )
        val customResolved = resolveKiyoriAppearance(customConfig, isDark = false)
        assertEquals(KiyoriAppAccent.Amber.seed, customResolved.colorScheme.primary)
        assertNotEquals(defaultResolved.mistBackdropColors.backdropTop, customResolved.mistBackdropColors.backdropTop)
        assertTrue(customResolved.mistBackdropColors.cardFill.alpha >= 0.94f)

        val terminalResolved = resolveKiyoriAppearance(
            KiyoriGlobalAppearanceConfig(activeThemePackId = KiyoriThemePack.TerminalNoir.id),
            isDark = true,
            activePack = KiyoriThemePack.TerminalNoir,
        )
        assertEquals(KiyoriBackdropPattern.GRID, terminalResolved.backdropPattern)
        assertTrue(terminalResolved.shapes.medium is CutCornerShape)
        assertEquals(Color(0xFF0B1012), terminalResolved.colorScheme.surface)
    }

    @Test
    fun previewControllerIsolatesDraftAndSupportsUndo() {
        KiyoriAppearancePreviewController.resetForTest()
        val applied = KiyoriGlobalAppearanceConfig(accentPresetId = KiyoriAppAccent.ID_MIST)
        val draftCfg = applied.copy(activeThemePackId = KiyoriThemePack.SakuraCard.id)

        KiyoriAppearancePreviewController.startPreview(
            KiyoriThemePreviewDraft(config = draftCfg, previewPack = KiyoriThemePack.SakuraCard, label = "落樱手账"),
        )
        assertNotNull(KiyoriAppearancePreviewController.previewDraft.value)

        KiyoriAppearancePreviewController.clearPreview()
        assertNull(KiyoriAppearancePreviewController.previewDraft.value)

        KiyoriAppearancePreviewController.recordUndoSnapshot(applied)
        val restored = KiyoriAppearancePreviewController.consumeUndoSnapshot()
        assertEquals(applied, restored)
        assertNull(KiyoriAppearancePreviewController.consumeUndoSnapshot())
    }

    @Test
    fun crossProcessRevisionGuardRejectsStaleSnapshots() {
        assertTrue(KiyoriCrossProcessAppearance.shouldAcceptRevision(currentRevision = null, incomingRevision = 1L))
        assertTrue(KiyoriCrossProcessAppearance.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 5L))
        assertTrue(KiyoriCrossProcessAppearance.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 8L))
        assertFalse(KiyoriCrossProcessAppearance.shouldAcceptRevision(currentRevision = 8L, incomingRevision = 4L))

        val snap = KiyoriCrossProcessAppearanceSnapshot(
            revision = 42L,
            useSystemTheme = false,
            darkTheme = true,
            languageCode = "en",
            accentSource = KiyoriAccentSource.CUSTOM.wireName,
            customAccentArgb = Color(0xFF337766).toArgb(),
            activeThemePackId = "paper",
            surfacePreset = KiyoriThemeSurfacePreset.PAPER.wireName,
            cornerScale = 0.8f,
            reduceTransparency = true,
            reduceMotion = true,
        )
        val cfg = snap.toGlobalAppearanceConfig()
        assertEquals(42L, cfg.revision)
        assertEquals(KiyoriAccentSource.CUSTOM, cfg.accentSource)
        assertEquals("paper", cfg.activeThemePackId)
        assertEquals(KiyoriThemeSurfacePreset.PAPER, cfg.surfacePreset)
        assertEquals(0.8f, cfg.cornerScale, 0.001f)
        assertTrue(cfg.reduceTransparency)
        assertTrue(cfg.reduceMotion)
    }

    private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
