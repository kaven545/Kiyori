package com.kiyori.platform.accounts.bilibili

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class BilibiliAccountTest {
    @Test fun cookiePreservesEncodingAndEqualsAndFiltersTracking() {
        assertEquals("SESSDATA=fixture%2C+==; bili_jct=csrf", BilibiliCookiePolicy.parse(
            "Cookie: SESSDATA=fixture%2C+==; bili_jct=csrf; buvid3=tracking",
        ).header)
        assertEquals("SESSDATA=a,b,c", BilibiliCookiePolicy.parse("SESSDATA=a,b,c").header)
    }

    @Test fun cookieRejectsInjectionMissingAndConflictingSessions() {
        listOf("", "bili_jct=fixture", "SESSDATA=a\r\nHost: attacker", "SESSDATA=a; SESSDATA=b", "SESSDATA=\"a\"", "SESSDATA=" + "a".repeat(16_384)).forEach {
            assertThrows(BilibiliAccountException::class.java) { BilibiliCookiePolicy.parse(it) }
        }
    }

    @Test fun qrCookiesAreReadFromJsonAndNeverSplitInjectedValues() {
        assertEquals("SESSDATA=a,b,c", BilibiliCookiePolicy.fromQrCookies(JSONArray("""[{"name":"SESSDATA","value":"a,b,c"}]""")).header)
        assertThrows(BilibiliAccountException::class.java) {
            BilibiliCookiePolicy.fromQrCookies(JSONArray("""[{"name":"SESSDATA","value":"a; bili_jct=b"}]"""))
        }
    }

    @Test fun qrStatusHasExplicitTerminalAndUnknownStates() {
        assertEquals(BilibiliQrStatus.WAITING, BilibiliCookiePolicy.qrStatus(86101))
        assertEquals(BilibiliQrStatus.SCANNED, BilibiliCookiePolicy.qrStatus(86090))
        assertEquals(BilibiliQrStatus.EXPIRED, BilibiliCookiePolicy.qrStatus(86038))
        assertEquals(BilibiliQrStatus.CONFIRMED, BilibiliCookiePolicy.qrStatus(0))
        assertThrows(BilibiliAccountException::class.java) { BilibiliCookiePolicy.qrStatus(500) }
    }

    @Test fun credentialStringRepresentationIsRedacted() {
        assertFalse(BilibiliCookiePolicy.parse("SESSDATA=private_fixture").toString().contains("private_fixture"))
    }

    @Test fun tvSignatureMatchesIndependentFixture() {
        val result = signedTvParameters(mapOf("local_id" to "0", "mobi_app" to "android_hd", "platform" to "android"), 1_790_000_000)
        assertEquals("dfca71928277209b", result["appkey"])
        assertEquals("1790000000", result["ts"])
        assertEquals("7d33f522bff90af595b709f667ce24cc", result["sign"])
    }

    @Test fun failedValidationAndFailedSavePreservePreviousAccount() = runBlocking {
        val storage = MemoryStorage()
        val api = FakeApi()
        val repository = BilibiliAccountRepository(storage, api)
        repository.login("SESSDATA=first")
        api.failure = BilibiliLoggedOutException()
        try { repository.login("SESSDATA=second"); fail() } catch (_: BilibiliLoggedOutException) { }
        assertEquals("SESSDATA=first", storage.record!!.credential.header)
        api.failure = null
        storage.failWrite = true
        try { repository.login("SESSDATA=second"); fail() } catch (_: BilibiliAccountException) { }
        assertEquals("SESSDATA=first", repository.requireCredential().header)
    }

    @Test fun cancellationDuringVerificationNeverCommits() = runBlocking {
        val storage = MemoryStorage()
        val api = FakeApi()
        val repository = BilibiliAccountRepository(storage, api)
        repository.login("SESSDATA=first")
        val entered = CompletableDeferred<Unit>()
        api.wait = entered
        val job = launch { repository.login("SESSDATA=second") }
        entered.await()
        job.cancelAndJoin()
        assertEquals("SESSDATA=first", repository.requireCredential().header)
        repository.logout()
        assertNull(repository.account.value)
        assertNull(storage.record)
    }

    @Test fun networkFailurePreservesValidityButServerLogoutInvalidates() = runBlocking {
        val api = FakeApi()
        val repository = BilibiliAccountRepository(MemoryStorage(), api)
        repository.login("SESSDATA=first")
        api.failure = BilibiliAccountException("network")
        try { repository.refresh(); fail() } catch (_: BilibiliAccountException) { }
        assertTrue(repository.account.value!!.valid)
        api.failure = BilibiliLoggedOutException()
        try { repository.refresh(); fail() } catch (_: BilibiliLoggedOutException) { }
        assertFalse(repository.account.value!!.valid)
        try { repository.requireCredential(); fail() } catch (_: BilibiliLoggedOutException) { }
    }

    @Test fun switchAndRemoveKeepOtherCredentialsAndNeverAutoSelect() = runBlocking {
        val storage = MemoryStorage()
        val api = FakeApi()
        val repo = BilibiliAccountRepository(storage, api)
        repo.login("SESSDATA=first")
        repo.rename(42, "个人")
        api.uid = 99
        repo.login("SESSDATA=second")
        repo.switchTo(42)
        assertEquals("SESSDATA=first", repo.requireCredential().header)
        val restarted = BilibiliAccountRepository(storage, api)
        restarted.load()
        assertEquals("个人", restarted.accounts.value.first().note)
        restarted.logout()
        assertNull(restarted.account.value)
        assertFalse(storage.directory.credentials.containsKey(42L))
        assertEquals(2, restarted.accounts.value.size)
        restarted.switchTo(99)
        restarted.disconnect(42, remove = true)
        assertEquals(1, restarted.accounts.value.size)
        assertEquals("SESSDATA=second", restarted.requireCredential().header)
    }

    private class MemoryStorage : BilibiliAccountStorage {
        var directory = BilibiliDirectory()
        val record get() = directory.active
        var failWrite = false
        override fun read() = directory
        override fun write(directory: BilibiliDirectory) { if (failWrite) error("storage"); this.directory = directory }
        override fun clear() { directory = BilibiliDirectory() }
    }

    private class FakeApi : BilibiliLoginApi {
        var uid = 42L
        var failure: Exception? = null
        var wait: CompletableDeferred<Unit>? = null
        override suspend fun generateQr() = BilibiliQrChallenge("https://passport.bilibili.com/", "fixture")
        override suspend fun pollQr(key: String) = BilibiliQrResult(BilibiliQrStatus.WAITING)
        override suspend fun verify(credential: BilibiliCredential): BilibiliAccount {
            failure?.let { throw it }
            wait?.let { it.complete(Unit); CompletableDeferred<Unit>().await() }
            return BilibiliAccount(uid, "测试账号", 5, false, 100)
        }
    }
}
