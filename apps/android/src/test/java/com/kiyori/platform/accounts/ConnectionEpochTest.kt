package com.kiyori.platform.accounts

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.platform.accounts.secure.DeviceRegistrationStore
import com.kiyori.platform.accounts.secure.GrantCoordinator
import com.kiyori.platform.accounts.secure.RefreshFailureKind
import com.kiyori.platform.accounts.secure.RefreshResult
import com.kiyori.platform.accounts.secure.RegistrationCipher
import com.kiyori.platform.accounts.secure.StoredRegistrationRecord
import com.kiyori.platform.accounts.secure.TokenRefreshOutcome
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionEpochTest {
    private class TestXorCipher : RegistrationCipher {
        override fun encrypt(aad: ByteArray, plaintext: ByteArray): ByteArray {
            val tag = aad.fold(0x5A) { acc, b -> acc xor b.toInt() }.toByte()
            return ByteArray(plaintext.size + 1).apply {
                this[0] = tag
                for (i in plaintext.indices) this[i + 1] = (plaintext[i].toInt() xor tag.toInt()).toByte()
            }
        }

        override fun decrypt(aad: ByteArray, ciphertext: ByteArray): ByteArray {
            val expectedTag = aad.fold(0x5A) { acc, b -> acc xor b.toInt() }.toByte()
            require(ciphertext.isNotEmpty() && ciphertext[0] == expectedTag) { "AAD mismatch" }
            return ByteArray(ciphertext.size - 1) { i ->
                (ciphertext[i + 1].toInt() xor expectedTag.toInt()).toByte()
            }
        }
    }

    private fun newStore(): Pair<File, DeviceRegistrationStore> {
        val dir = createTempDirectory("kiyori_reg_test").toFile()
        return dir to DeviceRegistrationStore(dir, "com.kiyori.test", TestXorCipher())
    }

    @Test
    fun cancelledRefreshCannotStrandWaitersOrReuseARotatedToken() = runBlocking {
        val (dir, store) = newStore()
        try {
            var now = 100_000L
            val coordinator = GrantCoordinator(store) { now }
            val connId = ConnectionId("cgpt_concurrent")
            store.writeAtomic(
                ConnectionProvider.CHATGPT,
                StoredRegistrationRecord(
                    connectionId = connId.value,
                    providerId = ConnectionProvider.CHATGPT.stableId,
                    subject = "sub_1",
                    displayLabel = "User",
                    issuedClientId = "cid_1",
                    identityState = IdentityState.VERIFIED.name,
                    grantState = GrantState.GRANTED.name,
                    grantEpoch = 1L,
                    tokenVersion = 1L,
                    accessToken = "old_access",
                    refreshToken = "old_refresh",
                    expiresAtMillis = now + 30_000L, // Inside 90s refresh window
                ),
            )
            val leader = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                coordinator.acquireAccessToken(ConnectionProvider.CHATGPT, connId, 1L) {
                    kotlinx.coroutines.awaitCancellation()
                }
            }
            val follower = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                coordinator.acquireAccessToken(ConnectionProvider.CHATGPT, connId, 1L) { error("duplicate refresh") }
            }
            leader.cancel()
            val result = kotlinx.coroutines.withTimeout(2_000) { follower.await() }
            assertTrue(result is RefreshResult.Failed && result.kind == RefreshFailureKind.PERSISTENCE_FAILED)
            assertTrue(store.read(ConnectionProvider.CHATGPT, connId)?.rotationPending == true)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `coalesces 20 concurrent refreshes into a single network call and bumps tokenVersion once`() = runBlocking {
        val (dir, store) = newStore()
        try {
            var now = 100_000L
            val coordinator = GrantCoordinator(store) { now }
            val connId = ConnectionId("cgpt_concurrent")
            store.writeAtomic(
                ConnectionProvider.CHATGPT,
                StoredRegistrationRecord(
                    connectionId = connId.value,
                    providerId = ConnectionProvider.CHATGPT.stableId,
                    subject = "sub_1",
                    displayLabel = "User",
                    issuedClientId = "cid_1",
                    identityState = IdentityState.VERIFIED.name,
                    grantState = GrantState.GRANTED.name,
                    grantEpoch = 1L,
                    tokenVersion = 1L,
                    accessToken = "old_access",
                    refreshToken = "old_refresh",
                    expiresAtMillis = now + 30_000L, // Inside 90s refresh window
                ),
            )
            val networkCalls = AtomicInteger(0)
            val gate = CompletableDeferred<Unit>()

            val jobs = (1..20).map {
                async {
                    coordinator.acquireAccessToken(
                        provider = ConnectionProvider.CHATGPT,
                        connectionId = connId,
                        expectedGrantEpoch = 1L,
                    ) {
                        networkCalls.incrementAndGet()
                        gate.await()
                        TokenRefreshOutcome(
                            accessToken = "fresh_access_v2",
                            refreshToken = "fresh_refresh_v2",
                            expiresAtMillis = now + 3_600_000L,
                        )
                    }
                }
            }
            kotlinx.coroutines.delay(40)
            gate.complete(Unit)
            val results = jobs.awaitAll()
            assertEquals(1, networkCalls.get())
            assertTrue(results.all { it is RefreshResult.Success && it.lease.accessToken == "fresh_access_v2" && it.lease.tokenVersion == 2L })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `sign-out during in-flight refresh prevents late response from reviving session`() = runBlocking {
        val (dir, store) = newStore()
        try {
            val now = 100_000L
            val coordinator = GrantCoordinator(store) { now }
            val connId = ConnectionId("cgpt_race")
            store.writeAtomic(
                ConnectionProvider.CHATGPT,
                StoredRegistrationRecord(
                    connectionId = connId.value,
                    providerId = ConnectionProvider.CHATGPT.stableId,
                    subject = "sub_2",
                    displayLabel = "User",
                    issuedClientId = "cid_2",
                    identityState = IdentityState.VERIFIED.name,
                    grantState = GrantState.GRANTED.name,
                    grantEpoch = 1L,
                    tokenVersion = 1L,
                    accessToken = "old_access",
                    refreshToken = "old_refresh",
                    expiresAtMillis = now + 10_000L,
                ),
            )
            val refreshStarted = CompletableDeferred<Unit>()
            val allowFinish = CompletableDeferred<Unit>()
            val refreshJob = async {
                coordinator.acquireAccessToken(ConnectionProvider.CHATGPT, connId, 1L) {
                    refreshStarted.complete(Unit)
                    allowFinish.await()
                    TokenRefreshOutcome("late_token", "late_refresh", now + 3_600_000L)
                }
            }
            refreshStarted.await()
            coordinator.revokeLocalGrant(ConnectionProvider.CHATGPT, connId, keepIssuedClientForReauth = true)
            allowFinish.complete(Unit)

            val result = refreshJob.await()
            assertTrue(result is RefreshResult.Failed)
            assertEquals(RefreshFailureKind.INVALID_GRANT, (result as RefreshResult.Failed).kind)
            val persisted = store.read(ConnectionProvider.CHATGPT, connId)
            assertEquals(IdentityState.SIGNED_OUT.name, persisted?.identityState)
            assertEquals(null, persisted?.accessToken)
            assertEquals(2L, persisted?.grantEpoch)
        } finally {
            dir.deleteRecursively()
        }
    }
}
