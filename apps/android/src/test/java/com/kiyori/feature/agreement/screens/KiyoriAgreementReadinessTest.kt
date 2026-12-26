package com.kiyori.feature.agreement.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.kiyori.data.preferences.AgreementPreferences
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import com.kiyori.ui.components.settings.calculateKiyoriSettingsWorkspaceHeaderOffset

class KiyoriAgreementReadinessTest {
    @Test
    fun `acceptance requires only explicit consent`() {
        assertFalse(
            canAcceptKiyoriAgreement(checked = false),
        )
        assertTrue(
            canAcceptKiyoriAgreement(checked = true),
        )
    }

    @Test
    fun `zipper seeks endpoints and rejects invalid input without overflow`() {
        assertEquals(0, kiyoriLegalScrollTarget(-1f, 1000))
        assertEquals(1000, kiyoriLegalScrollTarget(2f, 1000))
        assertEquals(500, kiyoriLegalScrollTarget(.5f, 1000))
        assertEquals(Int.MAX_VALUE, kiyoriLegalScrollTarget(1f, Int.MAX_VALUE))
        assertEquals(0, kiyoriLegalScrollTarget(Float.NaN, 1000))
        assertEquals(0, kiyoriLegalScrollTarget(Float.POSITIVE_INFINITY, 1000))
        assertEquals(0, kiyoriLegalScrollTarget(.5f, 0))
    }

    @Test
    fun `bundled documents parse every numbered section and retain all body paragraphs`() {
        val resources = repositoryFile("apps/android/src/main/res/values/strings_legal_documents.xml").readText()
        listOf("user_agreement" to 25, "privacy_policy" to 16).forEach { (kind, count) ->
            val raw = resources.substringAfter("name=\"kiyori_onboarding_${kind}_content\"")
                .substringAfter("<![CDATA[").substringBefore("]]>")
            val sections = parseKiyoriLegalSections(raw)
            assertEquals(count + 1, sections.size)
            assertEquals((1..count).toList(), sections.drop(1).map { it.title.substringBefore('.').toInt() })
            assertTrue(sections.all { it.body.isNotBlank() && '<' !in it.body && '>' !in it.body })
            assertEquals(Regex("<p>").findAll(raw).count(), sections.size)
            assertTrue(sections.first().body.contains("%1\$s"))
            assertTrue(sections.drop(1).all { it.body.contains("\n\n") })
        }
        assertEquals("2026-11-29-r1", AgreementPreferences.CURRENT_AGREEMENT_VERSION)
        assertTrue(resources.contains("系统备份"))
        assertTrue(resources.contains("noBackupFilesDir"))
        assertTrue(resources.contains("云端嵌入"))
        assertTrue(resources.contains("没有专用隐私邮箱"))
        assertTrue(resources.contains("故意或重大过失"))
    }

    private fun repositoryFile(path: String): File {
        var root: File? = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        while (root != null) {
            val candidate = File(root, path)
            if (candidate.isFile) return candidate
            root = root.parentFile
        }
        error("Unable to locate $path")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `malformed bundled section cannot silently disappear from the document`() {
        parseKiyoriLegalSections("<p><b>1. valid</b><br>body</p><p>lost body</p>")
    }

    @Test
    fun `all legal entry points share a fixed header and one full text scroll owner`() {
        val source = repositoryFile("apps/android/src/main/java/com/kiyori/feature/agreement/screens/KiyoriAgreementScreen.kt").readText()
        val settingsEntry = source.substringAfter("internal fun KiyoriLegalDocumentScreen(")
            .substringBefore("internal fun KiyoriAgreementDocumentScreen(")
        assertTrue(settingsEntry.contains("KiyoriAgreementDocumentScreen(document, onBack, modifier)"))
        val reader = source.substringAfter("internal fun KiyoriAgreementDocumentScreen(")
            .substringBefore("internal fun kiyoriLegalScrollTarget")
        assertTrue(reader.contains("KiyoriScrollHandle("))
        assertTrue(reader.contains("Channel.CONFLATED"))
        assertTrue(reader.contains("SelectionContainer"))
        assertTrue(reader.contains("KiyoriModalBottomDrawer"))
        assertTrue(reader.contains("KiyoriDrawerScaffold"))
        assertTrue(reader.contains("pendingSection = index"))
        assertTrue(reader.contains("dismissDrawer()"))
        assertFalse(reader.contains("ModalBottomSheet"))
        assertTrue(reader.contains("requesters[index].bringIntoView()"))
        assertTrue(reader.contains("modifier = Modifier.bringIntoViewRequester(requesters[index]).semantics { heading() }"))
        assertTrue(reader.contains("headerActionWidth = contentsActionWidth"))
        assertFalse(reader.contains("AgreementVersionChip()"))
        assertFalse(reader.contains("legal_full_text"))
        assertTrue(reader.contains("KiyoriCollapsingSettingsPage("))
        val page = repositoryFile("apps/android/src/main/java/com/kiyori/ui/components/settings/KiyoriCollapsingSettingsPage.kt").readText()
            .substringAfter("body: @Composable ColumnScope.() -> Unit,")
            .substringBefore("listState: LazyListState = rememberLazyListState(),")
        // 连续正文重载把顶栏交给工作台。它应固定在正文上方，只有正文持有滚动位置。
        assertTrue(page.contains("KiyoriSettingsWorkspacePage("))
        assertFalse(page.contains(".verticalScroll("))
        assertFalse(page.contains("CURRENT_AGREEMENT_VERSION"))
        val header = repositoryFile("apps/android/src/main/java/com/kiyori/ui/components/settings/KiyoriSettingsWorkspacePage.kt").readText()
        assertTrue(header.contains("KiyoriCollapsingSettingsHeader("))
        assertTrue(header.contains("calculateKiyoriSettingsHeaderFrame(collapseProgress)"))
        assertTrue(header.contains("frame = headerFrame"))
        assertTrue(header.contains("modifier = Modifier.zIndex(1f)"))
        assertFalse(header.contains(".verticalScroll("))
        val offset = calculateKiyoriSettingsWorkspaceHeaderOffset(0f, -100f, 72f)
        assertEquals(calculateKiyoriSettingsHeaderFrame(1f), calculateKiyoriSettingsHeaderFrame(offset / 72f))
        assertFalse(header.contains("CURRENT_AGREEMENT_VERSION"))
    }
}
