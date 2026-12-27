package com.kiyori.runtime.browser.browser

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserDownloadPublicationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun staleWorkerPendingDeletionAndOtherTasksHaveIndependentDecisions() {
        val old = Job()
        val active = BrowserDownloadActiveControl(Job())
        assertFalse(active.tryBeginCommit(old, pendingDeletion = false))
        assertFalse(active.tryBeginCommit(active.job, pendingDeletion = true))
        assertFalse(active.publishing)
        assertTrue(active.markStop(BrowserDownloadWorkerStopAction.PAUSE))
        assertFalse(active.tryBeginCommit(active.job, pendingDeletion = false))
        val other = BrowserDownloadActiveControl(Job())
        assertTrue(other.tryBeginCommit(other.job, pendingDeletion = false))
        assertFalse(other.tryBeginCommit(other.job, pendingDeletion = false))
        for (action in BrowserDownloadWorkerStopAction.entries) {
            assertFalse(other.markStop(action))
            other.cancelStoppedWorker("late")
        }
        assertNull(other.stopAction)
        assertTrue(other.job.isActive)
        old.cancel()
        active.job.cancel()
        other.job.cancel()
    }

    @Test fun stoppingBeforeTheFinalMovePreservesSingleAndMergedParts() {
        val first = folder.newFile("first").apply { writeText("one") }
        val second = folder.newFile("second").apply { writeText("two") }
        val destination = folder.root.resolve("published")
        for (parts in listOf(listOf(first), listOf(first, second))) {
            val control = BrowserDownloadActiveControl(Job())
            val publication = BrowserDownloadPublication(control.job) { worker ->
                // 最后一次复制完成，停止已登记，但 transport 与 Job 还没有收到 cancel。
                assertTrue(control.markStop(BrowserDownloadWorkerStopAction.CANCEL))
                control.tryBeginCommit(worker, pendingDeletion = false)
            }
            assertThrows(CancellationException::class.java) {
                publication.publishFile(parts, destination) { _, _ -> fail("unexpected move") }
            }
            assertFalse(destination.exists())
            assertEquals(setOf("first", "second"), folder.root.list().orEmpty().toSet())
            assertEquals("one", first.readText())
            assertEquals("two", second.readText())
            control.job.cancel()
        }
    }

    @Test fun cancellationDuringCopyOnlyRemovesTheExclusiveStage() {
        val part = folder.newFile("part").apply { writeBytes(ByteArray(192 * 1024)) }
        val destination = folder.newFolder("public").resolve("published")
        var checks = 0
        assertThrows(CancellationException::class.java) {
            BrowserDownloadFiles.publish(listOf(part), destination, {
                if (++checks == 4) throw CancellationException("copy stopped")
            }) { _, _ -> fail("unexpected move") }
        }
        assertEquals(4, checks)
        assertEquals(192L * 1024, part.length())
        assertTrue(requireNotNull(destination.parentFile?.list()).isEmpty())
    }

    @Test fun hlsDirectoryAndManifestKeepTheFirstGrantUntilCompletion() {
        val control = BrowserDownloadActiveControl(Job())
        var grants = 0
        val publication = BrowserDownloadPublication(control.job) { worker ->
            grants++
            control.tryBeginCommit(worker, pendingDeletion = false)
        }
        val part = folder.newFile("playlist.part").apply { writeText("offline") }
        val output = folder.root.resolve("playlist.m3u8")
        publication.begin()
        assertFalse(control.markStop(BrowserDownloadWorkerStopAction.DELETE_RECORD))
        control.cancelStoppedWorker("delete requested")
        publication.publishFile(listOf(part), output) { source, target ->
            assertFalse(control.markStop(BrowserDownloadWorkerStopAction.RUNTIME_SUSPEND))
            Files.move(source, target)
        }
        assertEquals(1, grants)
        assertEquals("offline", output.readText())
        assertNull(browserDownloadStoppedStatus(BrowserDownloadStatus.COMPLETED, control.stopAction))
        control.job.cancel()
    }

    @Test fun safStopWinsBeforeCreationAndWriteFailureOnlyCleansTheCreatedDocument() {
        val stopped = BrowserDownloadActiveControl(Job())
        stopped.markStop(BrowserDownloadWorkerStopAction.PAUSE)
        val denied = BrowserDownloadPublication(stopped.job) { stopped.tryBeginCommit(it, pendingDeletion = false) }
        var creates = 0
        assertThrows(CancellationException::class.java) {
            denied.publishDocument(create = { creates++; "new" }, remove = { fail("nothing to remove") }) { it }
        }
        assertEquals(0, creates)
        stopped.job.cancel()

        val control = BrowserDownloadActiveControl(Job())
        val publication = BrowserDownloadPublication(control.job) { control.tryBeginCommit(it, pendingDeletion = false) }
        val writeError = IOException("provider write failed")
        val removals = mutableListOf<String>()
        val failure = assertThrows(IOException::class.java) {
            publication.publishDocument<String, Unit>(
                create = {
                    assertTrue(control.publishing)
                    creates++
                    "new"
                },
                remove = { removals += it; throw SecurityException("provider permission") },
            ) {
                assertFalse(control.markStop(BrowserDownloadWorkerStopAction.CANCEL))
                throw writeError
            }
        }
        assertSame(writeError, failure)
        assertEquals(1, creates)
        assertEquals(listOf("new"), removals)
        assertTrue(failure.suppressed.single() is BrowserDownloadCleanupFailure)
        val message = browserDownloadSafeErrorMessage(failure)
        assertTrue(message.contains("provider write failed") && message.contains("清理"))
        assertFalse(message.contains("provider permission"))
        control.job.cancel()
    }

    @Test fun cancellationBeforeLazyStartSettlesOnlyOnce() = runBlocking {
        val job = launch(start = CoroutineStart.LAZY) { fail("worker started") }
        val control = BrowserDownloadActiveControl(job)
        val events = mutableListOf<BrowserDownloadStatus>()
        job.invokeOnCompletion {
            browserDownloadStoppedStatus(BrowserDownloadStatus.QUEUED, control.stopAction)?.let { events.add(it) }
        }
        control.markStop(BrowserDownloadWorkerStopAction.PAUSE)
        control.markStop(BrowserDownloadWorkerStopAction.CANCEL)
        control.cancelStoppedWorker("stop")
        assertFalse(job.start())
        job.join()
        assertEquals(listOf(BrowserDownloadStatus.CANCELED), events)
        assertFalse(control.tryBeginCommit(job, pendingDeletion = false))
    }

    @Test fun unsuccessfulSafCreationDoesNotGivePermissionToRemoveAnotherDocument() {
        val control = BrowserDownloadActiveControl(Job())
        val publication = BrowserDownloadPublication(control.job) { control.tryBeginCommit(it, pendingDeletion = false) }
        assertThrows(IOException::class.java) {
            publication.publishDocument<String, Unit>(
                create = { throw IOException("no document was returned") },
                remove = { fail("unexpected removal") },
                write = { fail("unexpected write") },
            )
        }
        assertFalse(control.markStop(BrowserDownloadWorkerStopAction.CANCEL))
        assertNull(browserDownloadStoppedStatus(BrowserDownloadStatus.FAILED, control.stopAction))
        control.job.cancel()
    }

    private fun downloadingTask() =
        BrowserDownloadTaskRecord(
            id = "fixture", sessionId = null, type = BROWSER_DOWNLOAD_TYPE_HTTP, sourceUrl = null,
            destinationPath = "output", fileName = "output", headers = emptyMap(),
            createdAt = 1, updatedAt = 1, mimeType = null, status = BrowserDownloadStatus.DOWNLOADING,
            totalBytes = 1, downloadedBytes = 1, speedBytesPerSecond = 0, supportsResume = false,
            threadCount = 1, errorMessage = null, completedAt = null,
        )

    @Test fun acceptedStopBeatsAnErrorEvenWhenTheWorkerHasNotBeenCancelledYet() {
        for (action in BrowserDownloadWorkerStopAction.entries) {
            val live = downloadingTask()
            val control = BrowserDownloadActiveControl(Job())
            assertNull(control.stopAction)
            assertTrue(control.markStop(action))
            assertTrue(control.job.isActive)
            assertFalse(live.failIfRunning(control, false, "late failure"))
            assertEquals(BrowserDownloadStatus.DOWNLOADING, live.status)
            assertNull(live.errorMessage)
            control.job.cancel()
        }
        val failed = downloadingTask()
        assertTrue(failed.failIfRunning(null, false, "first"))
        assertFalse(failed.failIfRunning(null, false, "duplicate"))
        assertEquals("first", failed.errorMessage)
        assertNull(browserDownloadStoppedStatus(failed.status, BrowserDownloadWorkerStopAction.PAUSE))
        assertFalse(downloadingTask().copy(status = BrowserDownloadStatus.COMPLETED).failIfRunning(null, false, "late"))
    }

    @Test fun recordDeletionDuringPublicationStillAllowsExactlyOneFailureReceipt() {
        val live = downloadingTask()
        val control = BrowserDownloadActiveControl(Job())
        assertFalse(live.failIfRunning(control, true, "deleting before publication"))
        assertTrue(control.tryBeginCommit(control.job, pendingDeletion = false))
        assertFalse(control.markStop(BrowserDownloadWorkerStopAction.DELETE_RECORD))
        assertTrue(live.failIfRunning(control, true, "write failed"))
        assertFalse(live.failIfRunning(control, true, "late"))
        assertEquals("write failed", live.errorMessage)
        assertEquals(BrowserDownloadStatus.FAILED, live.status)
        control.job.cancel()
    }

    @Test fun stopSurvivesPersistenceBeforeWorkerExitWithoutChangingTheLiveRecord() {
        val live = downloadingTask()
        assertEquals(BrowserDownloadStatus.PAUSED, live.forPersistence(BrowserDownloadWorkerStopAction.PAUSE).status)
        assertEquals(BrowserDownloadStatus.QUEUED, live.forPersistence(BrowserDownloadWorkerStopAction.RUNTIME_SUSPEND).status)
        assertEquals(BrowserDownloadStatus.DOWNLOADING, live.status)
        assertSame(live, live.forPersistence(null))
        val completed = live.copy(status = BrowserDownloadStatus.COMPLETED)
        assertSame(completed, completed.forPersistence(BrowserDownloadWorkerStopAction.CANCEL))
    }

    @Test fun publishingHidesStopActionsAndNeverGrantsFileDeletion() {
        val downloading = downloadingTask()
        val (before, during) = buildBrowserDownloadUiState(
            listOf(downloading, downloading.copy(id = "publishing", publishing = true).snapshot()),
        ).tasks
        assertTrue(before.canPause && before.canCancel)
        assertFalse(during.canPause)
        assertFalse(during.canCancel)
        assertTrue(during.canDelete)
        assertFalse(during.canDeleteFile)
    }
}
