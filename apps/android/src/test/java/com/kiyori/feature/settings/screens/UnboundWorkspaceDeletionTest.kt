package com.kiyori.feature.settings.screens

import com.kiyori.data.repository.deleteUnboundWorkspaceDirectories
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnboundWorkspaceDeletionTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun partialFailureKeepsBoundAndOutOfRootDirectories() {
        val root = temporary.newFolder("workspace")
        val free = File(root, "free").apply { mkdir(); resolve("draft.txt").writeText("draft") }
        val bound = File(root, "bound").apply { mkdir(); resolve("keep.txt").writeText("keep") }
        val outside = temporary.newFolder("outside")
        val result = deleteUnboundWorkspaceDirectories(setOf(free.path, bound.path, outside.path), listOf(root), listOf(bound.path))
        assertEquals(setOf(free.path), result.deletedPaths)
        assertEquals(setOf(bound.path, outside.path), result.failedPaths)
        assertFalse(free.exists())
        assertTrue(bound.resolve("keep.txt").exists())
        assertTrue(outside.exists())
    }

    @Test fun rootNestedTargetAndParentOfBoundWorkspaceAreRejected() {
        val root = temporary.newFolder("workspace")
        val parent = File(root, "parent").apply { mkdir() }
        val nested = parent.resolve("nested").apply { mkdir() }
        val result = deleteUnboundWorkspaceDirectories(setOf(root.path, parent.path, nested.path), listOf(root), listOf(nested.path))
        assertEquals(emptySet<String>(), result.deletedPaths)
        assertEquals(setOf(root.path, parent.path, nested.path), result.failedPaths)
        assertTrue(nested.exists())
    }

    @Test fun childOfBoundWorkspaceCannotBeDeleted() {
        val root = temporary.newFolder("workspace")
        val child = root.resolve("child").apply { mkdir() }
        val result = deleteUnboundWorkspaceDirectories(setOf(child.path), listOf(root), listOf(root.path))
        assertTrue(result.deletedPaths.isEmpty())
        assertEquals(setOf(child.path), result.failedPaths)
        assertTrue(child.isDirectory)
    }

    @Test fun alreadyMissingItemCanBeRemovedFromStaleList() {
        val root = temporary.newFolder("workspace")
        val missing = root.resolve("missing")
        val file = root.resolve("file.txt").apply { writeText("keep") }
        val result = deleteUnboundWorkspaceDirectories(setOf(missing.path, file.path), listOf(root), emptyList())
        assertEquals(setOf(missing.path), result.deletedPaths)
        assertEquals(setOf(file.path), result.failedPaths)
        assertTrue(file.isFile)
    }
}
