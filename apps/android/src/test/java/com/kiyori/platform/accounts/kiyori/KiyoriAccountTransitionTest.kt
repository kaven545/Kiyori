package com.kiyori.platform.accounts.kiyori

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KiyoriAccountTransitionTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun incompleteLocalRemovalStillAttemptsRevocationOnceWithoutPublishingSignedOut() = runBlocking {
        val states = mutableListOf<AccountView>()
        var attempts = 0
        finishAccountExit(
            clear = {
                assertEquals("logout_pending", states.single().state)
                throw SecurityException()
            },
            revoke = {
                attempts++
                assertEquals(SessionCleanup.UNCONFIRMED, states.last().exit?.local)
            },
        ) { states += it.view(configured = true) }
        assertEquals(1, attempts)
        assertEquals("local_cleanup_unconfirmed", states.last().state)
        assertEquals(SessionRevocation.CONFIRMED, states.last().exit?.remote)
        states.forEach {
            assertFalse(it.state == "signed_out")
            assertNull(it.uid)
            assertNull(it.deviceId)
            assertTrue(it.modules.isEmpty())
            assertNull(it.offlineUntil)
        }
    }

    @Test fun retryOnlyClearsLocalFilesAndPreservesUnknownRemoteOutcome() = runBlocking {
        val states = mutableListOf<AccountExit>()
        var attempts = 0
        finishAccountExit(
            clear = { false },
            revoke = { attempts++; throw IOException() },
        ) { states += it }
        val failure = states.last()
        assertEquals(AccountExit(SessionCleanup.UNCONFIRMED, SessionRevocation.UNCONFIRMED), failure)
        finishAccountExit(clear = { true }, revoke = null, priorRevocation = failure.remote) { states += it }
        assertEquals(1, attempts)
        assertEquals(SessionCleanup.CLEARED, states.last().local)
        assertEquals("remote_logout_unconfirmed", states.last().state)
        assertFalse(states.any { it.state == "signed_out" })
    }

    @Test fun cancellationLeavesLocalResultAndUnconfirmedRemoteWithoutReplay() = runBlocking {
        val states = mutableListOf<AccountExit>()
        val failure = CancellationException("cancelled")
        var attempts = 0
        try {
            finishAccountExit(
                clear = { true },
                revoke = { attempts++; throw failure },
            ) { states += it }
            fail("Cancellation was swallowed")
        } catch (actual: CancellationException) {
            assertSame(failure, actual)
        }
        assertEquals(1, attempts)
        assertEquals(AccountExit(SessionCleanup.CLEARED, SessionRevocation.UNCONFIRMED), states.last())
        assertFalse(states.last().pending)
    }

    @Test fun passwordChangeNeedsOnlyConfirmedLocalCleanup() = runBlocking {
        val states = mutableListOf<AccountExit>()
        finishAccountExit(clear = { false }, revoke = null) { states += it }
        assertEquals("local_cleanup_unconfirmed", states.last().state)
        finishAccountExit(clear = { true }, revoke = null) { states += it }
        assertEquals("signed_out", states.last().state)
        assertTrue(states.all { it.remote == SessionRevocation.NOT_REQUESTED })
    }

    @Test fun localConfirmationRequiresAbsenceOfAllAtomicFileNames() {
        for (suffix in listOf("", ".bak", ".new")) {
            val base = File(files.newFolder(), "kiyori.v1")
            assertTrue(accountFilesAbsent(base))
            File(base.path + suffix).writeText("fixture")
            assertFalse(accountFilesAbsent(base))
        }
    }
}
