package com.kiyori.feature.extensions.screens

import com.ai.assistance.operit.core.tools.EnvVarScope
import com.kiyori.data.preferences.EnvironmentEditConflictException
import com.kiyori.data.preferences.EnvironmentValueEdit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class EnvironmentEditorCommitTest {
    private val globalKey = PackageEnvironmentVariableKey.global("BRAVE_SEARCH_API_KEYS")
    private val pkgKey = PackageEnvironmentVariableKey.packageScoped("com.kiyori.openai_web_search", "API_KEY")

    @Test
    fun `partial failure commits global store to baseline and keeps unsaved package draft for targeted retry`() = runBlocking {
        val baseline = mapOf(globalKey to "old-g", pkgKey to "old-p")
        val draft = mapOf(globalKey to "new-g", pkgKey to "new-p")
        val edits = packageEnvironmentEdits(baseline, draft)

        var globalCommitCount = 0
        var packageCommitCount = 0
        val firstResult = commitDualStoreEnvironmentEdits(
            edits = edits,
            commitGlobal = { globalCommitCount++ },
            commitPackage = {
                packageCommitCount++
                throw EnvironmentEditConflictException()
            },
        )

        assertTrue(firstResult is EnvironmentCommitResult.PartialFailure)
        val partial = firstResult as EnvironmentCommitResult.PartialFailure
        assertEquals(setOf(globalKey), partial.savedEdits.keys)
        assertEquals(setOf(pkgKey), partial.unsavedEdits.keys)
        assertEquals(EnvVarScope.PACKAGE, partial.failedScope)
        assertEquals(EnvironmentCommitFailureKind.CONFLICT, partial.failureKind)

        val updatedBaseline = applyCommittedEditsToBaseline(baseline, partial.savedEdits)
        assertEquals("new-g", updatedBaseline[globalKey])
        assertEquals("old-p", updatedBaseline[pkgKey])

        // Retry computes only the remaining unsaved package edit and does NOT re-commit global!
        val retryEdits = packageEnvironmentEdits(updatedBaseline, draft)
        assertEquals(setOf(pkgKey), retryEdits.keys)

        val retryResult = commitDualStoreEnvironmentEdits(
            edits = retryEdits,
            commitGlobal = { globalCommitCount++ },
            commitPackage = { packageCommitCount++ },
        )
        assertTrue(retryResult is EnvironmentCommitResult.AllSaved)
        assertEquals(1, globalCommitCount)
        assertEquals(2, packageCommitCount)
    }

    @Test
    fun `global io error stops before package commit and leaves all edits unsaved`() = runBlocking {
        val edits = mapOf(
            globalKey to EnvironmentValueEdit("", "g1"),
            pkgKey to EnvironmentValueEdit("", "p1"),
        )
        var packageCalled = false
        val result = commitDualStoreEnvironmentEdits(
            edits = edits,
            commitGlobal = { throw IOException("disk full") },
            commitPackage = { packageCalled = true },
        )
        assertTrue(result is EnvironmentCommitResult.Failed)
        val failed = result as EnvironmentCommitResult.Failed
        assertEquals(EnvVarScope.GLOBAL, failed.failedScope)
        assertEquals(EnvironmentCommitFailureKind.IO_ERROR, failed.failureKind)
        assertEquals(setOf(globalKey, pkgKey), failed.unsavedEdits.keys)
        assertEquals(false, packageCalled)
    }
}
