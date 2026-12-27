package com.kiyori.runtime.browser.userscript.storage

import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptInstallPreview
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptInstallSourceType
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.storage.UserscriptEntity
import com.kiyori.runtime.browser.userscript.UserscriptMetadataParser
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UserscriptUpdateSourceTest {
    @get:Rule val temporary = TemporaryFolder()
    private val checkUrl = "https://example.invalid/check.meta.js"
    private val downloadUrl = "https://example.invalid/download.user.js"

    private fun source(version: String, body: String = "", extra: String = "") = """
        // ==UserScript==
        // @name fixture
        // @version $version
        // @downloadURL $downloadUrl
        $extra
        // ==/UserScript==
    """.trimIndent() + "\n" + body

    private fun installed(text: String = source("1", "void 1;")): UserscriptEntity {
        val file = temporary.newFile().apply { writeText(text) }
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        return UserscriptEntity(
            id = 7L, name = "fixture", version = "1", activeRevisionId = "revision-a",
            sourceUrl = "https://example.invalid/original.user.js", updateUrl = checkUrl, downloadUrl = downloadUrl,
            runAt = "document-end", noFrames = false, enabled = true, sourceHash = hash,
            scriptFilePath = file.absolutePath, installSourceType = "REMOTE_URL",
            grantsJson = "[]", matchesJson = "[]", includesJson = "[]", excludesJson = "[]",
            excludeMatchesJson = "[]", connectsJson = "[]", requiresJson = "[]", resourcesJson = "[]",
            installedAt = 1L, updatedAt = 1L,
        )
    }

    private fun preview(text: String, type: UserscriptInstallSourceType = UserscriptInstallSourceType.UPDATE) =
        UserscriptInstallPreview(
            metadata = UserscriptMetadataParser.parse(text),
            rawSource = text,
            sourceType = type,
            sourceUrl = checkUrl,
        )

    private suspend fun checkUpdate(
        installed: UserscriptEntity,
        response: String,
        current: UserscriptEntity? = installed,
        requests: MutableList<String> = mutableListOf(),
    ) = UserscriptRepository.checkedUpdate(installed, { url, type ->
        requests += url
        assertEquals(UserscriptInstallSourceType.UPDATE, type)
        preview(response, type)
    }) { current }

    @Test fun newerMetadataOnlyResponseFailsBeforePublicationAndAgainBeforeStaging() = runTest {
        val original = source("1", "void 1;")
        val existing = installed(original)
        val header = source("2", " \t\n\uFEFF").replace("\n", "\r\n")
        val requests = mutableListOf<String>()
        val failure = runCatching { checkUpdate(existing, header, requests = requests) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException && failure.message.orEmpty().contains("metadata only"))
        assertEquals(listOf(checkUrl), requests)

        val stalePreview = preview(header).copy(
            isUpdate = true, existingScriptId = existing.id, expectedRevisionId = existing.activeRevisionId,
        )
        assertThrows(IllegalArgumentException::class.java) {
            UserscriptRepository.requireInstallSource(stalePreview, existing)
        }
        assertEquals(original, File(existing.scriptFilePath).readText())
    }

    @Test fun fullResponseStaysPinnedToTheCheckedSourceAndRevision() = runTest {
        val existing = installed()
        val complete = source("2", "void 2;")
        val requests = mutableListOf<String>()
        val candidate = requireNotNull(checkUpdate(existing, complete, requests = requests))
        assertEquals(listOf(checkUrl), requests)
        assertEquals(complete, candidate.rawSource)
        assertEquals(checkUrl, candidate.sourceUrl)
        assertTrue(candidate.isUpdate)
        assertEquals(existing.id, candidate.existingScriptId)
        assertEquals(existing.activeRevisionId, candidate.expectedRevisionId)
        UserscriptRepository.requireInstallSource(candidate, existing)
        val edited = existing.copy(activeRevisionId = "revision-b")
        for (current in listOf(edited, null)) {
            assertTrue(runCatching { checkUpdate(existing, complete, current) }.exceptionOrNull() is IllegalArgumentException)
            assertThrows(IllegalArgumentException::class.java) {
                UserscriptRepository.requireInstallSource(candidate, current)
            }
        }
    }

    @Test fun metadataOnlyHistoryAndRequireOnlyScriptsKeepTheirExistingEligibility() = runTest {
        val dependency = "// @require https://example.invalid/dep.js"
        for (extra in listOf("", dependency)) {
            val original = installed(source("1", extra = extra))
            val candidate = requireNotNull(checkUpdate(original, source("2", extra = extra)))
            UserscriptRepository.requireInstallSource(candidate, original)
        }
        val existing = installed()
        val withDependency = requireNotNull(checkUpdate(existing, source("2", extra = dependency)))
        UserscriptRepository.requireInstallSource(withDependency, existing)
        assertThrows(IllegalArgumentException::class.java) {
            UserscriptRepository.requireInstallSource(withDependency.copy(rawSource = source("2")), existing)
        }
    }

    @Test fun unchangedAndOlderVersionsRemainNoUpdateAndDoNotTryAnotherAddress() = runTest {
        val existing = installed()
        for (version in listOf("1", "0")) {
            val requests = mutableListOf<String>()
            assertNull(checkUpdate(existing, source(version), requests = requests))
            assertEquals(listOf(checkUrl), requests)
        }
    }

    @Test fun missingOrAlteredLocalBytesCannotProveAnOriginallyEmptyBody() = runTest {
        val existing = installed()
        File(existing.scriptFilePath).writeText(source("1"))
        val absent = existing.copy(scriptFilePath = File(temporary.root, "missing").absolutePath)
        for (base in listOf(existing, absent)) {
            assertTrue(runCatching { checkUpdate(base, source("2")) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun cancelledCheckLeavesTheOriginalIntactAndDoesNotBlockTheNextCheck() = runTest {
        val existing = installed()
        val cancelled = runCatching {
            UserscriptRepository.checkedUpdate(existing, { _, _ -> throw CancellationException("cancelled") }) {
                error("cancelled response must not be consumed")
            }
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
        assertEquals(source("1", "void 1;"), File(existing.scriptFilePath).readText())
        assertEquals("2", checkUpdate(existing, source("2", "void 2;"))?.metadata?.version)
    }

    @Test fun onlyTheSuffixCountsAndLocalImportsDoNotUseTheRemoteUpdateRule() {
        val header = "// preface\n" + source("2")
        assertFalse(UserscriptMetadataParser.hasBody(header))
        assertTrue(UserscriptMetadataParser.hasBody(header + "void 2;"))
        UserscriptRepository.requireInstallSource(preview(header, UserscriptInstallSourceType.LOCAL_FILE), installed())
    }
}
