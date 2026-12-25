package com.kiyori.feature.settings.screens.appearance

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriAppearancePreviewController
import com.kiyori.design.theme.KiyoriBackdropGradient
import com.kiyori.design.theme.KiyoriBackdropPattern
import com.kiyori.design.theme.KiyoriCornerStyle
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriGlowLayout
import com.kiyori.design.theme.KiyoriNeutralTones
import com.kiyori.design.theme.KiyoriOklch
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.KiyoriThemePackLimits
import com.kiyori.design.theme.KiyoriThemePackValidationException
import com.kiyori.design.theme.KiyoriThemePackValidator
import com.kiyori.design.theme.KiyoriThemePaletteSpec
import com.kiyori.design.theme.KiyoriThemePreviewDraft
import com.kiyori.design.theme.KiyoriThemeShapeSpec
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriThemeSurfaceSpec
import com.kiyori.design.theme.kiyoriWcagContrastRatio
import com.kiyori.design.theme.resolveKiyoriAppearance
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 全局界面定制中心与声明式主题包全链路单元测试：
 * 1. OKLCH 色彩推导与 WCAG 对比度守卫（全部 6 套预设 + 6 个代表自定义色相 0°..300°）；
 * 2. Schema 1 ThemePack JSON 解析、`extends` 继承与 `null` 归零规则、严格安全校验拒绝场景；
 * 3. `KiyoriThemePackLibrary` ZIP 导出/导入往返、同 ID 覆盖保护、删除后安全回退默认晨雾；
 * 4. `KiyoriAppearancePreviewController` 预览隔离、取消恢复及应用后一键撤销快照回归。
 */
class KiyoriAppearanceCenterTest {

    private lateinit var tempDir: File
    private lateinit var library: KiyoriThemePackLibrary

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("kiyori-appearance-test").toFile()
        library = KiyoriThemePackLibrary(tempDir)
        KiyoriAppearancePreviewController.clearPreview()
        KiyoriAppearancePreviewController.consumeUndoSnapshot()
    }

    @After
    fun tearDown() {
        KiyoriAppearancePreviewController.clearPreview()
        KiyoriAppearancePreviewController.consumeUndoSnapshot()
        tempDir.deleteRecursively()
    }

    // ── 1. OKLCH 色彩推导与 WCAG 对比度守卫 ──────────────────────────────────

    @Test
    fun `all 6 preset accents satisfy WCAG contrast targets in light and dark modes`() {
        assertEquals(6, KiyoriAppAccent.presets.size)
        KiyoriAppAccent.presets.forEach { preset ->
            val neutrals = KiyoriNeutralTones.forAccent(preset)
            val lightTextContrast = kiyoriWcagContrastRatio(preset.onSeed, preset.seed)
            val lightSurfaceContrast = kiyoriWcagContrastRatio(preset.seed, neutrals.mistHighest)
            val darkTextContrast = kiyoriWcagContrastRatio(preset.onSeedDark, preset.seedDark)
            val darkSurfaceContrast = kiyoriWcagContrastRatio(preset.seedDark, neutrals.nightHighest)

            assertTrue("Light text contrast too low for ${preset.id}: $lightTextContrast", lightTextContrast >= 4.5f)
            assertTrue("Light surface contrast too low for ${preset.id}: $lightSurfaceContrast", lightSurfaceContrast >= 3.0f)
            assertTrue("Dark text contrast too low for ${preset.id}: $darkTextContrast", darkTextContrast >= 4.5f)
            assertTrue("Dark surface contrast too low for ${preset.id}: $darkSurfaceContrast", darkSurfaceContrast >= 3.0f)
        }
    }

    @Test
    fun `custom OKLCH hues 0 to 300 degrees preserve WCAG contrast guard and distinct seeds`() {
        val sampleHues = listOf(0.0, 60.0, 120.0, 180.0, 240.0, 300.0)
        val lightSeeds = mutableSetOf<Int>()
        val darkSeeds = mutableSetOf<Int>()

        sampleHues.forEach { hue ->
            val pick = KiyoriAppAccent.hueColor(hue)
            val derived = KiyoriAppAccent.derive(pick)
            val neutrals = KiyoriNeutralTones.forAccent(derived)

            val lightOnSeedContrast = kiyoriWcagContrastRatio(derived.onSeed, derived.seed)
            val lightSurfaceContrast = kiyoriWcagContrastRatio(derived.seed, neutrals.mistHighest)
            val darkOnSeedContrast = kiyoriWcagContrastRatio(derived.onSeedDark, derived.seedDark)
            val darkSurfaceContrast = kiyoriWcagContrastRatio(derived.seedDark, neutrals.nightHighest)

            assertTrue("Hue $hue light text contrast=$lightOnSeedContrast", lightOnSeedContrast >= 4.5f)
            assertTrue("Hue $hue light surface contrast=$lightSurfaceContrast", lightSurfaceContrast >= 3.0f)
            assertTrue("Hue $hue dark text contrast=$darkOnSeedContrast", darkOnSeedContrast >= 4.5f)
            assertTrue("Hue $hue dark surface contrast=$darkSurfaceContrast", darkSurfaceContrast >= 3.0f)

            lightSeeds.add(derived.seed.toArgb())
            darkSeeds.add(derived.seedDark.toArgb())
        }

        assertEquals("Each representative hue should derive a distinct light seed", 6, lightSeeds.size)
        assertEquals("Each representative hue should derive a distinct dark seed", 6, darkSeeds.size)

        // 验证辅助色环生成包含完整 0..360° (25 个采样点)
        assertEquals(25, buildGuardedHueWheelColors(isDark = false).size)
        assertEquals(25, buildGuardedHueWheelColors(isDark = true).size)
    }

    @Test
    fun `OKLCH round trip preserves lightness and hue within precision budget`() {
        val source = Color(0xFF256DB0)
        val oklch = KiyoriOklch.fromColor(source)
        val roundTripped = oklch.toColor()
        assertEquals(source.red, roundTripped.red, 0.01f)
        assertEquals(source.green, roundTripped.green, 0.01f)
        assertEquals(source.blue, roundTripped.blue, 0.01f)
    }

    // ── 2. ThemePack JSON 解析、extends 继承与严格校验拒绝 ───────────────────

    @Test
    fun `theme pack extends built-in and supports explicit null reset`() {
        val json = """
            {
              "schema": 1,
              "id": "paper-clean",
              "name": "清简宣纸",
              "extends": "paper",
              "surfaces": {
                "pattern": "none",
                "hairlineWidth": null
              },
              "palette": {
                "light": {
                  "link": null,
                  "heading": "#1F2937"
                }
              }
            }
        """.trimIndent()

        val root = Json.parseToJsonElement(json) as JsonObject
        val parsed = KiyoriThemePack.parseJsonObject(root)

        assertEquals("paper-clean", parsed.id)
        assertEquals("清简宣纸", parsed.name)
        // 继承自 Paper 的宣纸材质与衬线排版
        assertEquals(KiyoriThemeSurfacePreset.PAPER, parsed.surfaces.preset)
        assertEquals("serif", parsed.typography.readingFont)
        // 覆写生效
        assertEquals(KiyoriBackdropPattern.NONE, parsed.surfaces.pattern)
        assertEquals(0xFF1F2937.toInt(), parsed.palette.light["heading"])
        // 显式 null 归零生效
        assertNull(parsed.surfaces.hairlineWidth)
        assertNull(parsed.palette.light["link"])
        // 未触碰的父类令牌继续继承
        assertEquals(0xFFF7F4EC.toInt(), parsed.palette.light["backdropTop"])
    }

    @Test
    fun `validator rejects path traversal oversized json bad png bad font unknown key and unknown extends`() {
        // 2.1 路径穿越
        val traversalZip = buildZip(
            "../evil.json" to "{}".toByteArray(),
            "theme.json" to minimalValidThemeJson("safe-pack").toByteArray(),
        )
        assertValidationFails("archive-unsafe-path") {
            KiyoriThemePackValidator.validateZipBytes(traversalZip)
        }

        // 2.2 超大 JSON（> 128KB）
        val hugeDesc = "a".repeat(KiyoriThemePackLimits.THEME_JSON_BYTE_CAP + 64)
        val oversizedJson = """{"schema":1,"id":"huge-pack","name":"Huge","description":"$hugeDesc"}"""
        assertValidationFails("theme-size") {
            KiyoriThemePackValidator.validateStandaloneJson(oversizedJson)
        }

        // 2.3 伪造 PNG 文件头
        val fakePngTheme = """
            {
              "schema": 1,
              "id": "bad-img",
              "name": "Bad Image",
              "surfaces": { "backdropImage": "bg.png" }
            }
        """.trimIndent()
        val badPngZip = buildZip(
            "theme.json" to fakePngTheme.toByteArray(),
            "bg.png" to "NOT_A_REAL_PNG_FILE".toByteArray(),
        )
        assertValidationFails("theme-image-header") {
            KiyoriThemePackValidator.validateZipBytes(badPngZip)
        }

        // 2.4 伪造字体文件头
        val fakeFontTheme = """
            {
              "schema": 1,
              "id": "bad-font",
              "name": "Bad Font",
              "typography": { "uiFont": "custom.ttf" }
            }
        """.trimIndent()
        val badFontZip = buildZip(
            "theme.json" to fakeFontTheme.toByteArray(),
            "custom.ttf" to "NOT_A_VALID_TTF_BINARY".toByteArray(),
        )
        assertValidationFails("theme-font-invalid") {
            KiyoriThemePackValidator.validateZipBytes(badFontZip)
        }

        // 2.5 未知顶级字段
        val unknownKeyJson = """{"schema":1,"id":"unknown-k","name":"Bad","evilFlag":true}"""
        assertValidationFails("theme-schema") {
            KiyoriThemePackValidator.validateStandaloneJson(unknownKeyJson)
        }

        // 2.6 未知 extends 基类
        val unknownExtendsJson = """{"schema":1,"id":"bad-ext","name":"Bad","extends":"does-not-exist"}"""
        assertValidationFails("theme-schema") {
            KiyoriThemePackValidator.validateStandaloneJson(unknownExtendsJson)
        }
    }

    // ── 3. ZIP 导出/导入往返、覆盖保护与安全删除回退 ─────────────────────────

    @Test
    fun `library supports zip export import round trip duplicate overwrite and safe deletion fallback`() {
        val customPack = KiyoriThemePack(
            id = "jade-studio",
            name = "青玉工坊",
            titleZh = "青玉工坊",
            description = "测试导出导入往返的自定义主题包",
            palette = KiyoriThemePaletteSpec(
                seed = 0xFF1F6E5A.toInt(),
                seedDark = 0xFF7AD4B8.toInt(),
                tintHue = 165.0,
                tintChroma = 0.65,
                glowOpacity = 0.55,
            ),
            surfaces = KiyoriThemeSurfaceSpec(
                preset = KiyoriThemeSurfacePreset.PAPER,
                pattern = KiyoriBackdropPattern.DOTS,
                patternOpacity = 0.08,
                backdropGradient = KiyoriBackdropGradient.DIAGONAL,
                glowLayout = KiyoriGlowLayout.TOP,
            ),
            shapes = KiyoriThemeShapeSpec(
                cornerScale = 0.85,
                cornerStyle = KiyoriCornerStyle.BEVEL,
            ),
        )

        val saved = library.saveCustomPack(customPack, replaceExisting = false)
        assertEquals("user-jade-studio", saved.id)
        assertFalse(saved.builtIn)
        assertEquals(1, library.listUserPacks().size)

        // 导出为标准 ZIP 并验证同 ID 冲突拦截（replaceExisting = false）
        val exportedZip = library.exportPackZipBytes(saved)
        assertTrue(exportedZip.isNotEmpty())
        assertValidationFails("theme-exists") {
            library.installZipBytes(exportedZip, replaceExisting = false)
        }

        // 覆盖导入（replaceExisting = true）应无损还原配置
        val reimported = library.installZipBytes(exportedZip, replaceExisting = true)
        assertEquals("user-jade-studio", reimported.id)
        assertEquals("青玉工坊", reimported.displayName("zh"))
        assertEquals(KiyoriThemeSurfacePreset.PAPER, reimported.surfaces.preset)
        assertEquals(KiyoriBackdropPattern.DOTS, reimported.surfaces.pattern)
        assertEquals(KiyoriCornerStyle.BEVEL, reimported.shapes.cornerStyle)
        assertEquals(0.85, reimported.shapes.cornerScale, 0.001)

        // 解析生效外观不应抛异常且反映主题包材质
        val appliedConfig = KiyoriGlobalAppearanceConfig(
            activeThemePackId = reimported.id,
            darkTheme = false,
            compactDensity = true,
        )
        val resolved = resolveKiyoriAppearance(appliedConfig, isDark = false, activePack = reimported)
        assertEquals(KiyoriThemeSurfacePreset.PAPER, resolved.surfacePreset)
        assertEquals(KiyoriBackdropPattern.DOTS, resolved.backdropPattern)

        // 删除已应用主题包后：库清空 + 内置不可删 + 安全回退至默认晨雾同时保留其余设置
        assertFalse("Built-in theme must not be deletable", library.deleteUserPack("paper"))
        assertTrue(library.deleteUserPack(reimported.id))
        assertTrue(library.listUserPacks().isEmpty())

        val fallback = resolveConfigAfterPackDeletion(appliedConfig, reimported.id)
        assertNull(fallback.activeThemePackId)
        assertTrue("Other user settings must be preserved on fallback", fallback.compactDensity)
    }

    // ── 4. PreviewController 隔离与撤销快照 ─────────────────────────────────

    @Test
    fun `preview controller isolates unsaved preview from applied state and restores via undo`() {
        val originalApplied = KiyoriGlobalAppearanceConfig(
            accentSource = KiyoriAccentSource.PRESET,
            accentPresetId = KiyoriAppAccent.ID_MIST,
            activeThemePackId = null,
            surfacePreset = KiyoriThemeSurfacePreset.GLASS,
        )

        // 启动实时预览但不写入持久化
        val previewConfig = originalApplied.copy(activeThemePackId = KiyoriThemePack.TerminalNoir.id)
        KiyoriAppearancePreviewController.startPreview(
            KiyoriThemePreviewDraft(
                config = previewConfig,
                previewPack = KiyoriThemePack.TerminalNoir,
                label = KiyoriThemePack.TerminalNoir.displayName("zh"),
            ),
        )
        assertNotNull(KiyoriAppearancePreviewController.previewDraft.value)
        assertEquals(KiyoriThemePack.TerminalNoir.id, KiyoriAppearancePreviewController.previewDraft.value?.previewPack?.id)
        assertNull("Preview alone must not pollute undo snapshot", KiyoriAppearancePreviewController.undoSnapshot.value)

        // 取消预览应干净恢复为已应用态
        KiyoriAppearancePreviewController.clearPreview()
        assertNull(KiyoriAppearancePreviewController.previewDraft.value)

        // 正式应用记录撤销快照 -> 一键撤销消费并返回原配置
        KiyoriAppearancePreviewController.recordUndoSnapshot(originalApplied)
        assertEquals(originalApplied, KiyoriAppearancePreviewController.undoSnapshot.value)

        val restored = KiyoriAppearancePreviewController.consumeUndoSnapshot()
        assertEquals(originalApplied, restored)
        assertNull("Undo snapshot must be consumed once", KiyoriAppearancePreviewController.undoSnapshot.value)
    }

    @Test
    fun `slugifyThemePackId produces valid schema 1 identifiers for Chinese and mixed inputs`() {
        val asciiSlug = slugifyThemePackId("My Forest Theme 2026!")
        assertTrue(KiyoriThemePack.isValidThemeId(asciiSlug))
        assertEquals("my-forest-theme-2026", asciiSlug)

        val chineseSlug = slugifyThemePackId("青岚晨雾主题")
        assertTrue("Chinese name must fall back to valid ASCII theme id: $chineseSlug", KiyoriThemePack.isValidThemeId(chineseSlug))
        assertNotEquals("", chineseSlug)
    }

    private fun minimalValidThemeJson(id: String): String =
        """{"schema":1,"id":"$id","name":"Test Pack"}"""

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

    private fun assertValidationFails(expectedCode: String, block: () -> Unit) {
        try {
            block()
            fail("Expected KiyoriThemePackValidationException($expectedCode) but succeeded")
        } catch (ex: KiyoriThemePackValidationException) {
            assertEquals("Unexpected validation error code", expectedCode, ex.code)
        }
    }
}
