package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.ToolPackage
import com.kiyori.feature.extensions.components.PackageTab
import com.kiyori.runtime.extensions.toolpkg.PackageImportOutcome
import com.kiyori.runtime.extensions.toolpkg.PackageImportPublication
import com.kiyori.runtime.extensions.toolpkg.StandalonePackageInstalledException
import com.kiyori.runtime.extensions.toolpkg.publishToolPkgImport
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageImportFeedbackTest {
    @get:Rule val cache = TemporaryFolder()
    private val directory = PackageDirectoryOperations()
    private val sentinel = "private-sentinel"

    private fun pick(
        name: String = "demo.JS",
        tab: PackageTab = PackageTab.PACKAGES,
        open: () -> InputStream? = { sentinel.byteInputStream() },
        install: (String) -> PackageImportOutcome = { throw AssertionError("unexpected import") },
    ) = importSelectedPackage(tab, cache.root, { name }, open, {}, install)

    @Test
    fun missingStreamCannotReuseOldFileOrInvokeInstaller() {
        val existing = File(cache.root, "demo.JS").apply { writeText("original") }
        assertEquals(PackageImportFeedback.NOT_STARTED, pick(open = { null }))
        assertEquals(PackageImportFeedback.NOT_STARTED, pick(open = { ByteArray(0).inputStream() }))
        assertEquals(PackageImportFeedback.NOT_STARTED, pick(open = { throw IOException(sentinel) }))
        assertEquals(PackageImportFeedback.NO_NAME, pick(name = "../demo.JS"))
        assertEquals(PackageImportFeedback.SCRIPT_ONLY, pick(name = "demo.toolpkg"))
        assertEquals(PackageImportFeedback.PLUGIN_ONLY, pick(tab = PackageTab.PLUGINS))
        assertEquals("original", existing.readText())
        assertEquals(listOf(existing), cache.root.listFiles().orEmpty().toList())
    }

    @Test
    fun pickerFreezesTabAndReleasesOnReturnCancellationOrLaunchFailure() {
        val picker = PackageFileSelection()
        var opens = 0
        picker.launch(PackageTab.PACKAGES) { opens++ }
        picker.launch(PackageTab.PLUGINS) { opens++ }
        assertEquals(1, opens)
        assertEquals(PackageTab.PACKAGES, picker.consume())
        assertNull(picker.consume())
        assertThrows(IllegalStateException::class.java) {
            picker.launch(PackageTab.PACKAGES) { error(sentinel) }
        }
        assertNull(picker.consume())
        picker.launch(PackageTab.PLUGINS) { opens++ }
        assertEquals(2, opens)
        val recreated = PackageFileSelection()
        assertFalse(recreated.hostKey == picker.hostKey)
        assertNull(recreated.consume())
        assertEquals(PackageTab.PLUGINS, picker.consume())
    }

    @Test
    fun rollbackFailureIsSuppressedOnTheOriginalCancellationOrError() {
        for (first in listOf(CancellationException(sentinel), IOException(sentinel))) {
            val secondary = IllegalStateException("rollback")
            val thrown = assertThrows(Exception::class.java) {
                publishToolPkgImport(
                    publication = PackageImportPublication(),
                    activate = { throw first },
                    restore = { throw secondary },
                    cleanup = { throw AssertionError("cannot clean after failed rollback") },
                )
            }
            assertSame(first, thrown)
            assertSame(secondary, thrown.suppressed.single())
        }
    }

    @Test
    fun cleanupAfterActivationNeverAttemptsToRestoreDeletedArtifacts() {
        val publication = PackageImportPublication()
        var activated = 0
        val result = publication.track {
            publishToolPkgImport(
                publication = publication,
                activate = { activated++ },
                restore = { throw AssertionError("cannot roll back cleanup") },
                cleanup = { throw IOException(sentinel) },
            )
        }
        assertEquals(1, activated)
        assertEquals(PackageImportOutcome.PUBLISHED_WITH_ISSUES, result)
        assertEquals(PackageImportFeedback.POST_INSTALL, pick { result })
    }

    @Test
    fun metadataRejectionAndPostPublicationFailureDoNotDependOnErrorText() {
        fun attempt(block: PackageImportPublication.() -> Unit): PackageImportOutcome {
            val publication = PackageImportPublication()
            return publication.track { publication.block() }
        }
        assertEquals(PackageImportOutcome.REJECTED, attempt { throw IllegalArgumentException(sentinel) })
        assertEquals(PackageImportOutcome.NOT_STARTED, attempt { throw IOException(sentinel) })
        assertEquals(PackageImportOutcome.VERIFY, attempt {
            begin()
            throw IllegalArgumentException(sentinel)
        })
        assertEquals(PackageImportOutcome.PUBLISHED_WITH_ISSUES, attempt {
            begin()
            throw StandalonePackageInstalledException(sentinel)
        })
        assertEquals(PackageImportOutcome.PUBLISHED_WITH_ISSUES, attempt {
            begin()
            published()
            throw IOException(sentinel)
        })
    }

    @Test
    fun rejectionNeverRefreshesOrLeaksTheOriginalMessage() = runTest {
        val result = directory.importAndRefresh(
            importFile = {
                pick {
                    PackageImportPublication().track {
                        throw IllegalArgumentException("Successfully imported $sentinel")
                    }
                }
            },
            read = { throw AssertionError("unexpected read") },
        )
        assertEquals(PackageImportFeedback.REJECTED, result)
        assertEquals("PACKAGE_IMPORT/REJECTED", result.diagnostic)
        assertFalse(result.toString().contains(sentinel))
    }

    @Test
    fun successfulInstallAndFailedReadAreSeparateAndRecheckOnlyReads() = runTest {
        var writes = 0
        var reads = 0
        val result = directory.importAndRefresh(
            importFile = {
                pick { path ->
                    writes++
                    assertEquals("demo.JS", File(path).name)
                    assertEquals(sentinel, File(path).readText())
                    val publication = PackageImportPublication()
                    publication.track {
                        publication.begin()
                        publication.published()
                    }
                }
            },
            read = { reads++; throw IOException(sentinel) },
        )
        assertEquals(PackageImportFeedback.REFRESH_FAILED, result)
        assertEquals("PACKAGE_IMPORT/REFRESH_FAILED", result.diagnostic)
        assertEquals(PackageDirectoryState.UNAVAILABLE, directory.state)
        assertTrue(cache.root.listFiles().orEmpty().isEmpty())
        assertEquals(true, directory.refresh { reads++ })
        assertEquals(PackageDirectoryState.READY, directory.state)
        assertEquals(1, writes)
        assertEquals(2, reads)
    }

    @Test
    fun uncertainPublicationMustRemainUnconfirmedEvenAfterSuccessfulRead() = runTest {
        var writes = 0
        var reads = 0
        val result = directory.importAndRefresh(
            importFile = {
                pick(name = "demo.toolpkg", tab = PackageTab.PLUGINS) {
                    writes++
                    throw IOException(sentinel)
                }
            },
            read = { reads++ },
        )
        assertEquals(PackageImportFeedback.VERIFY, result)
        assertEquals("PACKAGE_IMPORT/VERIFY", result.diagnostic)
        assertEquals(1, reads)
        assertEquals(1, writes)
        assertEquals(PackageDirectoryState.READY, directory.state)
    }

    @Test
    fun firstFailureIsNotAnEmptyListAndAnOldListIsFlaggedUntilRecovery() = runTest {
        assertEquals(PackageDirectoryState.UNREAD, directory.state)
        assertEquals(false, directory.refresh {
            assertEquals(PackageDirectoryState.READING, directory.state)
            throw IOException(sentinel)
        })
        assertEquals(PackageDirectoryState.UNAVAILABLE, directory.state)
        assertFalse(directory.state.hasSnapshot)
        assertFalse(directory.state.loading)
        var list = listOf<String>()
        assertEquals(true, directory.refresh { list = listOf("old") })
        assertEquals(false, directory.refresh {
            assertEquals(PackageDirectoryState.REFRESHING, directory.state)
            throw IOException(sentinel)
        })
        assertEquals(listOf("old"), list)
        assertEquals(PackageDirectoryState.STALE, directory.state)
        assertTrue(directory.state.hasSnapshot)
        assertEquals(true, directory.refresh { list = emptyList() })
        assertTrue(list.isEmpty())
        assertEquals(PackageDirectoryState.READY, directory.state)
        assertFalse(directory.state.loading)
    }

    @Test
    fun filteredEmptyAndOneBadScriptDoNotTurnAValidSnapshotIntoReadFailure() = runTest {
        val script = ToolPackage(
            name = "demo", category = "Draw", description = LocalizedText.of(""), tools = emptyList(),
        )
        val scripts = mapOf(script.name to script)
        val errors = mapOf("another" to sentinel)
        val result = directory.importAndRefresh(
            importFile = { pick { PackageImportOutcome.PUBLISHED } },
            read = {
                assertTrue(errors.isNotEmpty())
                assertTrue(filterScriptPackagesByCategory(scripts, packageCategoryKey("Network")).isEmpty())
            },
        )
        assertEquals(PackageDirectoryState.READY, directory.state)
        assertEquals(PackageImportFeedback.SCRIPT_IMPORTED, result)
        assertFalse(result.diagnostic.contains(sentinel))
    }

    @Test
    fun repeatedClicksDoNotQueueSecondImportAndCancellationUnlocksDirectory() = runTest {
        val running = launch(start = CoroutineStart.UNDISPATCHED) {
            directory.importAndRefresh(
                importFile = { awaitCancellation() },
                read = { throw AssertionError("unexpected read") },
            )
            throw AssertionError("cancellation swallowed")
        }
        assertTrue(directory.state.loading)
        try {
            assertEquals(PackageImportFeedback.BUSY, directory.importAndRefresh(
                importFile = { throw AssertionError("duplicate import") },
                read = { throw AssertionError("duplicate refresh") },
            ))
            assertNull(directory.refresh { throw AssertionError("unexpected concurrent refresh") })
        } finally {
            running.cancelAndJoin()
        }
        assertFalse(directory.state.loading)
        assertEquals(true, directory.refresh {})
    }

    @Test
    fun cancellationDuringHandoffOrRefreshIsNotConvertedToAUserError() = runTest {
        for (duringRefresh in listOf(false, true)) {
            val signal = CancellationException(sentinel)
            try {
                directory.importAndRefresh(
                    importFile = {
                        pick {
                            val publication = PackageImportPublication()
                            publication.track {
                                publication.begin()
                                if (!duringRefresh) throw signal
                                publication.published()
                            }
                        }
                    },
                    read = {
                        assertTrue("cancelled handoff must not start a read", duringRefresh)
                        throw signal
                    },
                )
                throw AssertionError("cancellation swallowed")
            } catch (cancelled: CancellationException) {
                assertEquals(signal, cancelled)
            }
            assertFalse(directory.state.loading)
            assertTrue(cache.root.listFiles().orEmpty().isEmpty())
        }
    }
}
