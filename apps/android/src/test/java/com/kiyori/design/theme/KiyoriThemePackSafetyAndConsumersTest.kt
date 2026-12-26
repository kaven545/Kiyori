package com.kiyori.design.theme

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import com.kiyori.ui.components.kiyoriContrastRatio
import com.kiyori.ui.components.resolveIconBadgeStyleForColors
import com.kiyori.ui.components.resolveKiyoriEmptyStatePresentation
import com.kiyori.ui.components.settings.resolveKiyoriSettingsDensityMetrics
import io.legado.app.embedded.ReaderDesign
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class KiyoriThemePackSafetyAndConsumersTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        KiyoriCrossProcessAppearance.resetForTest()
        ReaderDesign.resetHostAppearanceForTest()
    }

    @Test
    fun pngImagePackSurvivesImportListReloadExportAndReimport() {
        val root = tempFolder.newFolder("png_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val pngBytes = buildMinimalPng(width = 4, height = 4, r = 0x25, g = 0x6D, b = 0xB0)
        val manifest = """
            {
              "schema": 1,
              "id": "mist-backdrop",
              "name": "晨雾图包",
              "palette": { "seed": "#256DB0" },
              "surfaces": {
                "preset": "glass",
                "backdropImage": "bg.png",
                "backdropOpacity": 0.24
              }
            }
        """.trimIndent()
        val zipBytes = buildZip(
            "theme.json" to manifest.toByteArray(Charsets.UTF_8),
            "bg.png" to pngBytes,
        )

        val installed = lib.installZipBytes(zipBytes, replaceExisting = false)
        assertEquals("user-mist-backdrop", installed.id)
        assertEquals("bg.png", installed.surfaces.backdropImage)
        assertNotNull(installed.folderPath)
        assertArrayEquals(pngBytes, File(installed.folderPath!!, "bg.png").readBytes())

        // Reload via listUserPacks and a fresh library instance (cold cache) must NOT drop the image pack.
        assertEquals(1, lib.listUserPacks().size)
        val freshLib = KiyoriThemePackLibrary(root)
        val listed = freshLib.listUserPacks()
        assertEquals(1, listed.size)
        assertEquals("user-mist-backdrop", listed.single().id)
        assertEquals("bg.png", listed.single().surfaces.backdropImage)

        val reloaded = freshLib.resolveById("user-mist-backdrop")
        assertNotNull(reloaded)
        assertEquals(installed.assetRevision, reloaded!!.assetRevision)

        // Export and re-import into a clean library preserves both manifest and PNG bytes.
        val exportedZip = freshLib.exportPackZipBytes(reloaded)
        val secondLib = KiyoriThemePackLibrary(tempFolder.newFolder("png_pack_reimport"))
        val reimported = secondLib.installZipBytes(exportedZip, replaceExisting = false)
        assertEquals("user-mist-backdrop", reimported.id)
        assertArrayEquals(pngBytes, File(reimported.folderPath!!, "bg.png").readBytes())
        assertEquals(freshLib.fingerprintForId("user-mist-backdrop"), secondLib.fingerprintForId("user-mist-backdrop"))
    }

    @Test
    fun ttfFontPackSurvivesImportReloadAndResolvesBundledFontPath() {
        val root = tempFolder.newFolder("ttf_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val ttfBytes = buildMinimalTtf(variant = 0x11)
        val manifest = """
            {
              "schema": 1,
              "id": "serif-book",
              "name": "自定义字体主题",
              "palette": { "seed": "#A14732" },
              "typography": {
                "uiFont": "book.ttf"
              }
            }
        """.trimIndent()
        val zipBytes = buildZip(
            "theme.json" to manifest.toByteArray(Charsets.UTF_8),
            "book.ttf" to ttfBytes,
        )

        val installed = lib.installZipBytes(zipBytes, replaceExisting = false)
        assertEquals("user-serif-book", installed.id)
        assertEquals("book.ttf", installed.typography.uiFont)

        val freshLib = KiyoriThemePackLibrary(root)
        val reloaded = freshLib.resolveById("user-serif-book")
        assertNotNull(reloaded)
        val fontFile = File(reloaded!!.folderPath!!, "book.ttf")
        assertTrue(fontFile.isFile)
        assertArrayEquals(ttfBytes, fontFile.readBytes())

        // Verify typography resolver loads bundled .ttf when user did not override custom font.
        val fontSpec = resolveEffectiveFontSpec(
            useCustomFont = false,
            fontType = "system",
            systemFontName = "default",
            customFontPath = null,
            activePack = reloaded,
        )
        assertTrue(fontSpec.useCustomFont)
        assertEquals("file", fontSpec.fontType)
        assertEquals(fontFile.canonicalPath, File(fontSpec.customFontPath!!).canonicalPath)
    }

    @Test
    fun combinedPngAndTtfPackRoundTripsAndHitsMemoryCache() {
        val root = tempFolder.newFolder("combined_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val pngBytes = buildMinimalPng(width = 6, height = 4, r = 0x2B, g = 0x6A, b = 0x58)
        val ttfBytes = buildMinimalTtf(variant = 0x22)
        val manifest = """
            {
              "schema": 1,
              "id": "celadon-studio",
              "name": "青瓷图文包",
              "palette": { "seed": "#2B6A58" },
              "surfaces": {
                "preset": "glass",
                "backdropImage": "mist.png"
              },
              "typography": {
                "uiFont": "celadon.ttf"
              },
              "emptyState": {
                "heroStyle": "seal",
                "heroGlyph": "青",
                "greeting": { "zh": "静候落笔", "en": "Ready to write" }
              }
            }
        """.trimIndent()
        val zipBytes = buildZip(
            "theme.json" to manifest.toByteArray(Charsets.UTF_8),
            "mist.png" to pngBytes,
            "celadon.ttf" to ttfBytes,
        )

        val installed = lib.installZipBytes(zipBytes, replaceExisting = false)
        val validationsAfterInstall = lib.folderValidationCountForTesting
        assertEquals(1, validationsAfterInstall)

        // Repeated resolveById & listUserPacks hit the in-memory cache without re-reading/re-validating disk.
        val cached1 = lib.resolveById("user-celadon-studio")
        val cached2 = lib.listUserPacks().single()
        assertEquals(installed, cached1)
        assertEquals(installed, cached2)
        assertEquals(validationsAfterInstall, lib.folderValidationCountForTesting)
        assertEquals(installed, lib.resolveCachedById("user-celadon-studio"))

        // Export and re-import preserves both PNG and TTF intact.
        val exported = lib.exportPackZipBytes(installed)
        val lib2 = KiyoriThemePackLibrary(tempFolder.newFolder("combined_reimport"))
        val reimported = lib2.installZipBytes(exported, replaceExisting = false)
        assertArrayEquals(pngBytes, File(reimported.folderPath!!, "mist.png").readBytes())
        assertArrayEquals(ttfBytes, File(reimported.folderPath!!, "celadon.ttf").readBytes())
    }

    @Test
    fun sameIdReplacementUpdatesFingerprintAndAssets() {
        val root = tempFolder.newFolder("replace_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val pngV1 = buildMinimalPng(width = 4, height = 4, r = 0x10, g = 0x20, b = 0x30)
        val pngV2 = buildMinimalPng(width = 4, height = 4, r = 0xE0, g = 0x40, b = 0x20)
        val ttfV1 = buildMinimalTtf(variant = 0x01)
        val ttfV2 = buildMinimalTtf(variant = 0x02)

        fun makeZip(seedHex: String, png: ByteArray, ttf: ByteArray): ByteArray {
            val json = """
                {
                  "schema": 1,
                  "id": "same-id-pack",
                  "name": "同ID替换包",
                  "palette": { "seed": "$seedHex" },
                  "surfaces": { "preset": "glass", "backdropImage": "cover.png" },
                  "typography": { "uiFont": "ui.ttf" }
                }
            """.trimIndent()
            return buildZip(
                "theme.json" to json.toByteArray(Charsets.UTF_8),
                "cover.png" to png,
                "ui.ttf" to ttf,
            )
        }

        val v1 = lib.installZipBytes(makeZip("#256DB0", pngV1, ttfV1), replaceExisting = false)
        val fp1 = lib.fingerprintForId("user-same-id-pack")
        assertNotNull(fp1)

        val v2 = lib.installZipBytes(makeZip("#B85A7C", pngV2, ttfV2), replaceExisting = true)
        val fp2 = lib.fingerprintForId("user-same-id-pack")
        assertNotNull(fp2)
        assertNotEquals(fp1, fp2)
        assertNotEquals(v1.assetRevision, v2.assetRevision)
        assertEquals(0xFFB85A7C.toInt(), v2.palette.seed)
        assertArrayEquals(pngV2, File(v2.folderPath!!, "cover.png").readBytes())
        assertArrayEquals(ttfV2, File(v2.folderPath!!, "ui.ttf").readBytes())
    }

    @Test
    fun simulatedReloadFailureRollsBackCleanlyToPreviousWorkingPack() {
        val root = tempFolder.newFolder("rollback_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val pngV1 = buildMinimalPng(width = 4, height = 4, r = 0x11, g = 0x55, b = 0x99)
        val pngV2 = buildMinimalPng(width = 4, height = 4, r = 0x99, g = 0x11, b = 0x55)

        val v1Zip = buildZip(
            "theme.json" to """
                {
                  "schema": 1,
                  "id": "rollback-target",
                  "name": "稳定旧版",
                  "palette": { "seed": "#115599" },
                  "surfaces": { "preset": "glass", "backdropImage": "hero.png" }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8),
            "hero.png" to pngV1,
        )
        val v2Zip = buildZip(
            "theme.json" to """
                {
                  "schema": 1,
                  "id": "rollback-target",
                  "name": "损坏新版",
                  "palette": { "seed": "#991155" },
                  "surfaces": { "preset": "glass", "backdropImage": "hero.png" }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8),
            "hero.png" to pngV2,
        )

        val v1 = lib.installZipBytes(v1Zip, replaceExisting = false)
        val fp1 = lib.fingerprintForId("user-rollback-target")

        // Inject failure AFTER atomic promote and BEFORE reload completes (simulates corrupt write / I/O fault).
        lib.onBeforeReloadForTesting = { liveDir ->
            File(liveDir, "hero.png").writeBytes("CORRUPTED".toByteArray(Charsets.US_ASCII))
        }
        val err = runCatching { lib.installZipBytes(v2Zip, replaceExisting = true) }.exceptionOrNull()
        lib.onBeforeReloadForTesting = null

        assertTrue(err is KiyoriThemePackValidationException)
        assertEquals("theme-storage", (err as KiyoriThemePackValidationException).code)

        // Previous working pack, assets, and fingerprint MUST be restored intact.
        val afterRollback = lib.resolveById("user-rollback-target")
        assertNotNull(afterRollback)
        assertEquals("稳定旧版", afterRollback!!.name)
        assertEquals(v1.palette.seed, afterRollback.palette.seed)
        assertEquals(fp1, lib.fingerprintForId("user-rollback-target"))
        assertArrayEquals(pngV1, File(afterRollback.folderPath!!, "hero.png").readBytes())
        // No leftover .old-* or .staging-* after rollback succeeded.
        val leftovers = root.listFiles()?.filter { it.isDirectory && (it.name.startsWith(".old-") || it.name.startsWith(".staging-")) }.orEmpty()
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun crashRecoveryRestoresBackupWhenLiveDirMissingOrCorruptAndListIsNonDestructive() {
        val root = tempFolder.newFolder("recovery_pack_lib")
        val lib = KiyoriThemePackLibrary(root)
        val pngBytes = buildMinimalPng(width = 4, height = 4, r = 0x33, g = 0x77, b = 0x66)
        val zipBytes = buildZip(
            "theme.json" to """
                {
                  "schema": 1,
                  "id": "crash-survivor",
                  "name": "崩溃恢复包",
                  "palette": { "seed": "#337766" },
                  "surfaces": { "preset": "glass", "backdropImage": "bg.png" }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8),
            "bg.png" to pngBytes,
        )
        val installed = lib.installZipBytes(zipBytes, replaceExisting = false)
        val liveDir = File(root, "user-crash-survivor")
        val backupDir = File(root, ".old-999999-user-crash-survivor")
        val activeStaging = File(root, ".staging-888888-user-other").apply { mkdirs() }

        // Scenario 1: Crash happened after moving liveDir -> .old-* and before promoting staging (liveDir missing).
        assertTrue(liveDir.renameTo(backupDir))
        assertFalse(liveDir.exists())

        val recoveredList = lib.listUserPacks()
        assertEquals(1, recoveredList.size)
        assertEquals(installed.id, recoveredList.single().id)
        assertEquals("崩溃恢复包", recoveredList.single().name)
        assertArrayEquals(pngBytes, File(liveDir, "bg.png").readBytes())
        // Read-only listUserPacks must NOT destructively delete active .staging-* directory!
        assertTrue(activeStaging.exists())

        // Scenario 2: Live dir exists but is corrupted while a valid .old-* backup exists.
        val backupDir2 = File(root, ".old-1000001-user-crash-survivor")
        liveDir.copyRecursively(backupDir2, overwrite = true)
        File(liveDir, "theme.json").writeText("{broken json", Charsets.UTF_8)

        val restoredCount = lib.recoverTransientState()
        assertEquals(1, restoredCount)
        val restoredPack = lib.resolveById("user-crash-survivor")
        assertNotNull(restoredPack)
        assertEquals("崩溃恢复包", restoredPack!!.name)
        assertArrayEquals(pngBytes, File(liveDir, "bg.png").readBytes())

        // Scenario 3: tidyTransientDirs respects TTL (keeps fresh staging, deletes stale staging when unlocked).
        lib.transientTtlMsForTesting = 60_000L
        val freshStaging = File(root, ".staging-fresh").apply {
            mkdirs()
            setLastModified(System.currentTimeMillis())
        }
        val staleStaging = File(root, ".staging-stale").apply {
            mkdirs()
            setLastModified(System.currentTimeMillis() - 120_000L)
        }
        lib.tidyTransientDirs()
        assertTrue(freshStaging.exists())
        assertFalse(staleStaging.exists())

        // Also verify FileChannel lock contention prevents destructive tidy.
        val lockHeldStaging = File(root, ".staging-locked").apply {
            mkdirs()
            setLastModified(System.currentTimeMillis() - 120_000L)
        }
        RandomAccessFile(File(root, ".lock"), "rw").use { raf ->
            val externalLock = raf.channel.lock()
            try {
                lib.tidyTransientDirs()
                assertTrue(lockHeldStaging.exists())
            } finally {
                externalLock.release()
            }
        }
    }

    @Test
    fun crossProcessAppearanceDetectsSameIdResourceChangeAndAvoidsRevisionInflation() {
        KiyoriCrossProcessAppearance.resetForTest()
        val broadcasts = mutableListOf<KiyoriCrossProcessAppearanceSnapshot>()
        KiyoriCrossProcessAppearance.broadcastSinkForTest = { broadcasts.add(it) }

        val base = KiyoriCrossProcessAppearanceSnapshot(
            activeThemePackId = "user-custom",
            themePackFingerprint = "fp-pack-v1",
            customFontPath = "/data/user/0/app/files/custom.ttf",
            customFontFingerprint = "1024:1000",
        )
        KiyoriCrossProcessAppearance.publish(context = null, snapshot = base)
        val first = KiyoriCrossProcessAppearance.currentSnapshot()
        assertEquals(1L, first.revision)
        assertEquals(1, broadcasts.size)

        // Unchanged recompositions must NOT increment revision or fire duplicate broadcasts.
        repeat(5) {
            KiyoriCrossProcessAppearance.publish(context = null, snapshot = base)
        }
        assertEquals(1L, KiyoriCrossProcessAppearance.currentSnapshot().revision)
        assertEquals(1, broadcasts.size)

        // Same activeThemePackId with updated themePackFingerprint MUST advance revision & broadcast.
        val replacedPack = base.copy(themePackFingerprint = "fp-pack-v2")
        KiyoriCrossProcessAppearance.publish(context = null, snapshot = replacedPack)
        val second = KiyoriCrossProcessAppearance.currentSnapshot()
        assertEquals(2L, second.revision)
        assertEquals("fp-pack-v2", second.themePackFingerprint)
        assertEquals(2, broadcasts.size)

        // Same customFontPath with updated customFontFingerprint MUST advance revision & broadcast.
        val replacedFont = replacedPack.copy(customFontFingerprint = "2048:2000")
        KiyoriCrossProcessAppearance.publish(context = null, snapshot = replacedFont)
        val third = KiyoriCrossProcessAppearance.currentSnapshot()
        assertEquals(3L, third.revision)
        assertEquals("2048:2000", third.customFontFingerprint)
        assertEquals(3, broadcasts.size)

        // Bundle / Intent round-trip preserves fingerprints and handles legacy bundles missing extras.
        val roundTripped = KiyoriCrossProcessAppearanceSnapshot.fromIntent(third.toIntent())
        assertNotNull(roundTripped)
        assertEquals(third, roundTripped)

        val legacyBundle = Bundle().apply {
            putLong(KiyoriCrossProcessAppearanceSnapshot.EXTRA_REVISION, 9L)
            putBoolean(KiyoriCrossProcessAppearanceSnapshot.EXTRA_DARK, true)
        }
        val legacyDecoded = KiyoriCrossProcessAppearanceSnapshot.fromBundle(legacyBundle)
        assertNotNull(legacyDecoded)
        assertEquals(9L, legacyDecoded!!.revision)
        assertTrue(legacyDecoded.darkTheme)
        assertNull(legacyDecoded.themePackFingerprint)
        assertNull(legacyDecoded.customFontFingerprint)

        // Simulated main-process restart preserves monotonic revision and never regresses below persisted value.
        KiyoriCrossProcessAppearance.restorePersistedStateForTest(
            revision = 42L,
            contentFingerprint = replacedFont.contentFingerprint(),
        )
        broadcasts.clear()
        KiyoriCrossProcessAppearance.publish(context = null, snapshot = replacedFont.copy(revision = 0L))
        assertEquals(42L, KiyoriCrossProcessAppearance.currentSnapshot().revision)
        assertEquals(0, broadcasts.size)

        val afterRestartChange = replacedFont.copy(revision = 0L, themePackFingerprint = "fp-pack-v3")
        KiyoriCrossProcessAppearance.publish(context = null, snapshot = afterRestartChange)
        assertEquals(43L, KiyoriCrossProcessAppearance.currentSnapshot().revision)
        assertEquals(1, broadcasts.size)
    }

    @Test
    fun readerDesignOwnerRejectsStaleRevisionAndZeroOverPositiveRevision() {
        ReaderDesign.resetHostAppearanceForTest()

        assertTrue(ReaderDesign.shouldAcceptRevision(currentRevision = null, incomingRevision = 0L))
        assertTrue(ReaderDesign.shouldAcceptRevision(currentRevision = 0L, incomingRevision = 0L))
        assertTrue(ReaderDesign.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 5L))
        assertTrue(ReaderDesign.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 6L))
        assertFalse(ReaderDesign.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 4L))
        assertFalse(ReaderDesign.shouldAcceptRevision(currentRevision = 5L, incomingRevision = 0L))

        val rev5Intent = Intent(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED).apply {
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_REVISION, 5L)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_DARK, true)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_THEME_PACK_ID, "user-paper")
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_THEME_PACK_FINGERPRINT, "fp-5")
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_CUSTOM_FONT_FINGERPRINT, "font-5")
        }
        val accepted5 = ReaderDesign.acceptHostAppearance(rev5Intent)
        assertNotNull(accepted5)
        assertEquals(5L, accepted5!!.revision)
        assertTrue(accepted5.darkTheme)
        assertEquals("fp-5", accepted5.themePackFingerprint)
        assertEquals("font-5", accepted5.customFontFingerprint)

        // Revision 0L MUST NOT overwrite positive revision 5L!
        val zeroRevisionIntent = Intent(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED).apply {
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_REVISION, 0L)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_DARK, false)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_THEME_PACK_FINGERPRINT, "fp-0")
        }
        val afterZero = ReaderDesign.acceptHostAppearance(zeroRevisionIntent)
        assertEquals(5L, afterZero!!.revision)
        assertTrue(afterZero.darkTheme)
        assertEquals("fp-5", afterZero.themePackFingerprint)

        // Stale positive revision 3L MUST also be rejected.
        val staleIntent = Intent(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED).apply {
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_REVISION, 3L)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_DARK, false)
        }
        val afterStale = ReaderDesign.acceptHostAppearance(staleIntent)
        assertEquals(5L, afterStale!!.revision)
        assertTrue(afterStale.darkTheme)

        // Newer revision 6L updates live including new fingerprint.
        val rev6Intent = Intent(KiyoriCrossProcessAppearanceSnapshot.ACTION_APPEARANCE_CHANGED).apply {
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_REVISION, 6L)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_DARK, false)
            putExtra(KiyoriCrossProcessAppearanceSnapshot.EXTRA_THEME_PACK_FINGERPRINT, "fp-6")
        }
        val accepted6 = ReaderDesign.acceptHostAppearance(rev6Intent)
        assertEquals(6L, accepted6!!.revision)
        assertFalse(accepted6.darkTheme)
        assertEquals("fp-6", accepted6.themePackFingerprint)
    }

    @Test
    fun appearanceConsumersMaintainContrastTouchTargetsAndEmptyStateDefaults() {
        // 1. All 4 featureIconStyles maintain >= 4.5:1 WCAG contrast across all 7 semantic tones in light & dark.
        for (isDark in listOf(false, true)) {
            val scheme = if (isDark) KiyoriDarkColorScheme else KiyoriLightColorScheme
            for (tone in KiyoriSemanticTone.entries) {
                val semantic = resolveKiyoriSemanticColors(tone, isDark)
                for (style in KiyoriFeatureIconStyle.entries) {
                    val resolved = resolveIconBadgeStyleForColors(
                        colors = semantic,
                        style = style,
                        monochromeContainer = scheme.surfaceContainerHighest,
                        monochromeTint = scheme.onSurface,
                    )
                    when (style) {
                        KiyoriFeatureIconStyle.OUTLINED -> {
                            assertEquals(Color.Transparent, resolved.containerColor)
                            assertNotNull(resolved.border)
                            assertTrue(
                                "OUTLINED contrast failed for $tone dark=$isDark",
                                kiyoriContrastRatio(resolved.iconTint, scheme.surface) >= 4.5f,
                            )
                        }
                        else -> {
                            assertTrue(
                                "$style contrast failed for $tone dark=$isDark",
                                kiyoriContrastRatio(resolved.iconTint, resolved.containerColor) >= 4.5f,
                            )
                        }
                    }
                }
            }
        }

        // 2. Compact density metrics scale cleanly while preserving >= 48dp accessibility touch targets.
        val normal = resolveKiyoriSettingsDensityMetrics(compact = false)
        val compact = resolveKiyoriSettingsDensityMetrics(compact = true)
        assertEquals(24, normal.sectionBottomSpacingDp)
        assertEquals(14, compact.sectionBottomSpacingDp)
        assertEquals(10, normal.rowVerticalPaddingDp)
        assertEquals(6, compact.rowVerticalPaddingDp)
        assertEquals(52, normal.rowMinHeightDp)
        assertEquals(48, compact.rowMinHeightDp)
        assertEquals(64, normal.rowTwoLineMinHeightDp)
        assertEquals(56, compact.rowTwoLineMinHeightDp)
        assertTrue(compact.rowMinHeightDp >= 48)

        // 3. KiyoriEmptyState pack-aware presentation honors activePack.emptyState without breaking explicit caller strings.
        val defaultCaller = resolveKiyoriEmptyStatePresentation(
            callerTitle = "",
            callerMessage = null,
            callerCompact = false,
            packEmptyState = KiyoriThemePack.Paper.emptyState,
            languageCode = "zh",
        )
        assertEquals("见字如面", defaultCaller.title)
        assertEquals("seal", defaultCaller.heroStyle)
        assertEquals("墨", defaultCaller.heroGlyph)
        assertTrue(defaultCaller.useReadingFontForTitle)

        val explicitCaller = resolveKiyoriEmptyStatePresentation(
            callerTitle = "没有下载记录",
            callerMessage = "下载的文件将显示在这里",
            callerCompact = false,
            packEmptyState = KiyoriThemePack.SakuraCard.emptyState,
            languageCode = "zh",
        )
        assertEquals("没有下载记录", explicitCaller.title)
        assertEquals("下载的文件将显示在这里", explicitCaller.message)
        assertEquals("badge", explicitCaller.heroStyle)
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

    private fun buildMinimalPng(width: Int, height: Int, r: Int, g: Int, b: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(width)
            putInt(height)
            put(8) // bit depth
            put(2) // color type: RGB
            put(0) // compression
            put(0) // filter
            put(0) // interlace
        }.array()
        writePngChunk(out, "IHDR", ihdr)

        val rawPixels = ByteArrayOutputStream()
        repeat(height) {
            rawPixels.write(0) // filter type 0
            repeat(width) {
                rawPixels.write(r)
                rawPixels.write(g)
                rawPixels.write(b)
            }
        }
        val deflater = Deflater()
        deflater.setInput(rawPixels.toByteArray())
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) compressed.write(buf, 0, n)
        }
        deflater.end()
        writePngChunk(out, "IDAT", compressed.toByteArray())
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val lenBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value.toInt()
        val crcBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc).array()
        out.write(lenBytes)
        out.write(typeBytes)
        out.write(data)
        out.write(crcBytes)
    }

    private fun buildMinimalTtf(variant: Int): ByteArray {
        // Minimal valid TrueType sfnt container: 12-byte offset table + 16-byte 'head' directory + 56-byte padded 'head' table.
        val headTable = ByteArray(56)
        // head version 1.0 (0x00010000) and magicNumber (0x5F0F3CF5 at offset 12)
        headTable[1] = 0x01
        headTable[12] = 0x5F
        headTable[13] = 0x0F
        headTable[14] = 0x3C
        headTable[15] = 0xF5.toByte()
        headTable[17] = (variant and 0xFF).toByte()

        val bb = ByteBuffer.allocate(12 + 16 + headTable.size).order(ByteOrder.BIG_ENDIAN)
        // Offset table
        bb.putInt(0x00010000) // sfntVersion (TrueType)
        bb.putShort(1) // numTables
        bb.putShort(16) // searchRange
        bb.putShort(0) // entrySelector
        bb.putShort(0) // rangeShift
        // Table record ('head')
        bb.put("head".toByteArray(Charsets.US_ASCII))
        bb.putInt(variant) // checksum placeholder
        bb.putInt(28) // offset
        bb.putInt(54) // length
        // Table data
        bb.put(headTable)
        return bb.array()
    }

    @Test
    fun wrappedContextResolvesSubdirWhileHostRootHitsUserPack() {
        val hostFilesDir = tempFolder.newFolder("host_files")
        val hostBase = object : android.content.ContextWrapper(org.robolectric.RuntimeEnvironment.getApplication()) {
            override fun getFilesDir(): File = hostFilesDir
            override fun getApplicationContext(): android.content.Context = this
        }
        val webToAppWrapped = com.webtoapp.embedded.WebToAppContext.wrap(hostBase)
        val nightmareWrapped = com.abrah.nightmare.embedded.NightmareContext.wrap(hostBase)

        // 实证复现：包装上下文的 filesDir 落在各自子目录，与宿主真实 filesDir 不相等。
        assertNotEquals(hostFilesDir.canonicalFile, webToAppWrapped.filesDir.canonicalFile)
        assertNotEquals(hostFilesDir.canonicalFile, nightmareWrapped.filesDir.canonicalFile)

        // 主进程在宿主 files/kiyori_theme_packs 安装用户主题包。
        val hostPackRoot = File(hostFilesDir, "kiyori_theme_packs")
        val hostLib = KiyoriThemePackLibrary(hostPackRoot)
        val manifest = """
            {
              "schema": 1,
              "id": "host-only-pack",
              "name": "宿主主题包",
              "palette": { "seed": "#2B6CB0" }
            }
        """.trimIndent()
        val installed = hostLib.installZipBytes(
            buildZip("theme.json" to manifest.toByteArray(Charsets.UTF_8)),
            replaceExisting = false,
        )
        val expectedFp = requireNotNull(hostLib.fingerprintForId(installed.id))

        // 包装上下文各自拼出的目录找不到该包；经验证宿主只读读者命中完整摘要且零写操作。
        assertNull(KiyoriThemePackLibrary(File(webToAppWrapped.filesDir, "kiyori_theme_packs")).resolveById(installed.id))
        assertNull(KiyoriThemePackLibrary(File(nightmareWrapped.filesDir, "kiyori_theme_packs")).resolveById(installed.id))

        val reader = KiyoriReadOnlyThemePackReader(hostFilesDir)
        val result = reader.readVerified(installed.id, expectedFp)
        assertTrue(result is ToolThemePackReadResult.Verified)
        val verified = result as ToolThemePackReadResult.Verified
        assertEquals(installed.id, verified.pack.id)
        assertEquals(expectedFp, verified.contentFingerprint)
        assertEquals(1, reader.validationCountForTesting)
    }

    @Test
    fun readOnlyRootNeverRecoversOrWrites() {
        // 1. 缺失 kiyori_theme_packs 根目录：返回 Missing 且绝不创建目录或 .lock
        val emptyFiles = tempFolder.newFolder("ro_empty_files")
        val emptyReader = KiyoriReadOnlyThemePackReader(emptyFiles)
        assertTrue(emptyReader.readVerified("user-missing", null) is ToolThemePackReadResult.Missing)
        assertFalse(File(emptyFiles, "kiyori_theme_packs").exists())
        assertEquals(0, emptyReader.validationCountForTesting)

        // 2. 存在 .old-* 备份但缺失 liveDir 与 .lock：只读读者绝不触发恢复、不新建 .lock
        val unguardedFiles = tempFolder.newFolder("ro_backup_only_files")
        val unguardedRoot = File(unguardedFiles, "kiyori_theme_packs").apply { mkdirs() }
        val oldDir = File(unguardedRoot, ".old-123-user-backup-only").apply { mkdirs() }
        File(oldDir, "theme.json").writeText(
            """{"schema":1,"id":"backup-only","name":"Backup","palette":{"seed":"#112233"}}""",
            Charsets.UTF_8,
        )
        val beforeNames = unguardedRoot.list()?.sorted().orEmpty()
        val unguardedReader = KiyoriReadOnlyThemePackReader(unguardedFiles)
        assertTrue(unguardedReader.readVerified("user-backup-only", null) is ToolThemePackReadResult.Missing)
        assertEquals(beforeNames, unguardedRoot.list()?.sorted().orEmpty())
        assertFalse(File(unguardedRoot, ".lock").exists())
        assertFalse(File(unguardedRoot, "user-backup-only").exists())

        // 3. 已安装且带 .lock 的目录：只读校验不改文件清单与时间戳
        val validFiles = tempFolder.newFolder("ro_valid_files")
        val validRoot = File(validFiles, "kiyori_theme_packs")
        val lib = KiyoriThemePackLibrary(validRoot)
        val installed = lib.installZipBytes(
            buildZip(
                "theme.json" to """{"schema":1,"id":"stable-ro","name":"RO","palette":{"seed":"#256DB0"}}""".toByteArray(Charsets.UTF_8),
            ),
            replaceExisting = false,
        )
        val fp = requireNotNull(lib.fingerprintForId(installed.id))
        val manifestFile = File(validRoot, "${installed.id}/theme.json")
        val beforeMtime = manifestFile.lastModified()
        val beforeEntries = validRoot.walkTopDown().map { it.relativeTo(validRoot).invariantSeparatorsPath }.sorted().toList()

        val validReader = KiyoriReadOnlyThemePackReader(validFiles)
        val res = validReader.readVerified(installed.id, fp)
        assertTrue(res is ToolThemePackReadResult.Verified)
        assertEquals(beforeMtime, manifestFile.lastModified())
        assertEquals(
            beforeEntries,
            validRoot.walkTopDown().map { it.relativeTo(validRoot).invariantSeparatorsPath }.sorted().toList(),
        )
    }

    @Test
    fun fingerprintMismatchRejectsValidButDifferentPackAndExclusiveLockBlocksReader() {
        val filesDir = tempFolder.newFolder("fp_mismatch_files")
        val packRoot = File(filesDir, "kiyori_theme_packs")
        val lib = KiyoriThemePackLibrary(packRoot)
        val packA = lib.installZipBytes(
            buildZip(
                "theme.json" to """{"schema":1,"id":"swap-pack","name":"Pack A","palette":{"seed":"#114488"}}""".toByteArray(Charsets.UTF_8),
                "bg.png" to buildMinimalPng(2, 2, 0x11, 0x44, 0x88),
            ),
            replaceExisting = false,
        )
        val fpA = requireNotNull(lib.fingerprintForId(packA.id))

        // 同 ID 覆盖替换为有效包 B -> 用旧指纹 fpA 查询必须拒绝
        lib.installZipBytes(
            buildZip(
                "theme.json" to """{"schema":1,"id":"swap-pack","name":"Pack B","palette":{"seed":"#882244"}}""".toByteArray(Charsets.UTF_8),
                "bg.png" to buildMinimalPng(2, 2, 0x88, 0x22, 0x44),
            ),
            replaceExisting = true,
        )
        val fpB = requireNotNull(lib.fingerprintForId(packA.id))
        assertNotEquals(fpA, fpB)

        val reader = KiyoriReadOnlyThemePackReader(filesDir)
        val mismatch = reader.readVerified(packA.id, fpA)
        assertTrue(mismatch is ToolThemePackReadResult.Invalid)
        assertEquals("fingerprint-mismatch", (mismatch as ToolThemePackReadResult.Invalid).code)
        assertTrue(reader.readVerified(packA.id, fpB) is ToolThemePackReadResult.Verified)

        // 独占写锁持有期间，只读共享锁必须显式返回 Busy
        val lockFile = File(packRoot, ".lock")
        RandomAccessFile(lockFile, "rw").use { raf ->
            val exclusive = raf.channel.lock()
            try {
                val busy = reader.readVerified(packA.id, fpB)
                assertTrue(busy is ToolThemePackReadResult.Busy)
            } finally {
                exclusive.release()
            }
        }

        // 损坏 JSON 必须返回 Invalid，删除后必须返回 Missing
        File(packRoot, "${packA.id}/theme.json").writeText("{broken-json", Charsets.UTF_8)
        assertTrue(reader.readVerified(packA.id, null) is ToolThemePackReadResult.Invalid)

        assertTrue(lib.deleteUserPack(packA.id))
        assertTrue(reader.readVerified(packA.id, fpB) is ToolThemePackReadResult.Missing)
    }
}
