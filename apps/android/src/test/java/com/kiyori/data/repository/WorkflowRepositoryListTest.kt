package com.kiyori.data.repository

import com.kiyori.platform.storage.KiyoriPaths
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class WorkflowRepositoryListTest {
    @Test
    fun unreadableWorkflowDirectoryReportsFailureAndRecoversAfterRetry() = runBlocking {
        val repository = WorkflowRepository(RuntimeEnvironment.getApplication())
        val directory = KiyoriPaths.workflowDir()
        assertEquals(emptyList<Any>(), repository.getAllWorkflows().getOrThrow())

        assertTrue(directory.delete())
        directory.writeText("Blocks workflow directory creation")
        try {
            assertTrue(repository.getAllWorkflows().isFailure)
        } finally {
            assertTrue(directory.delete())
        }

        assertEquals(emptyList<Any>(), repository.getAllWorkflows().getOrThrow())
    }
}
