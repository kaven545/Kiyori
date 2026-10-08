package com.kiyori.platform.accounts.bilibili

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class BilibiliAccountApiTest {
    private fun api(body: String, status: Int = 200, inspect: (Request) -> Unit = {}) = BilibiliAccountApi(
        OkHttpClient.Builder().addInterceptor { chain ->
            inspect(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").body(body.toResponseBody()).build()
        }.build(),
    )

    @Test fun generateUsesSignedTvPostWithoutBrowserHeadersOrAccountCookie() = runBlocking {
        val result = api("""{"code":0,"data":{"url":"https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/auth?auth_code=fixture","auth_code":"fixture"}}""") { request ->
            assertEquals("POST", request.method)
            assertEquals("passport.bilibili.com", request.url.host)
            assertEquals("/x/passport-tv-login/qrcode/auth_code", request.url.encodedPath)
            assertEquals("android_hd", request.url.queryParameter("mobi_app"))
            assertNotNull(request.url.queryParameter("sign"))
            assertNull(request.header("Cookie"))
            assertNull(request.header("Referer"))
            assertEquals("android64", request.header("app-key"))
        }.generateQr()
        assertEquals("fixture", result.key)
    }

    @Test fun pollingUsesTopLevelCodeWithNullData() = runBlocking {
        val result = api("""{"code":86090,"data":null}""") { request ->
            assertEquals("fixture", request.url.queryParameter("auth_code"))
        }.pollQr("fixture")
        assertEquals(BilibiliQrStatus.SCANNED, result.status)
        assertNull(result.credential)
    }

    @Test fun confirmedScanReadsJsonCookiesWithoutSetCookie() = runBlocking {
        val result = api("""{"code":0,"data":{"cookie_info":{"cookies":[{"name":"SESSDATA","value":"fixture,raw"}]}}}""").pollQr("fixture")
        assertEquals("SESSDATA=fixture,raw", result.credential!!.header)
    }

    @Test fun verificationSendsCookieOnlyToNavAndRequiresRealIdentity() = runBlocking {
        val account = api("""{"code":0,"data":{"isLogin":true,"mid":42,"uname":"测试","level_info":{"current_level":6},"vipStatus":1}}""") { request ->
            assertEquals("https://api.bilibili.com/x/web-interface/nav", request.url.toString())
            assertEquals("SESSDATA=fixture", request.header("Cookie"))
        }.verify(BilibiliCookiePolicy.parse("SESSDATA=fixture"))
        assertEquals(42, account.uid)
        assertTrue(account.vip)
        assertEquals(6, account.level)
        try {
            api("""{"code":0,"data":{"isLogin":false,"mid":0}}""").verify(BilibiliCookiePolicy.parse("SESSDATA=fixture"))
            fail()
        } catch (_: BilibiliLoggedOutException) { }
    }

    @Test fun serverErrorBodyAndMalformedJsonNeverLeakIntoErrorMessages() = runBlocking {
        listOf("private_fixture", """{"code":-400,"message":"private_fixture"}""", "a".repeat(262_145)).forEach { body ->
            try { api(body).generateQr(); fail() } catch (error: BilibiliAccountException) {
                assertFalse(error.message!!.contains("private_fixture"))
            }
        }
    }

    @Test fun qrRejectsExternalConfirmationUrlAndRedirects() = runBlocking {
        try {
            api("""{"code":0,"data":{"url":"https://attacker.example/auth","auth_code":"fixture"}}""").generateQr()
            fail()
        } catch (_: BilibiliAccountException) { }
        try { api("", 302).generateQr(); fail() } catch (_: BilibiliAccountException) { }
        val longUrl = "https://passport.bilibili.com/" + "a".repeat(2_048)
        try {
            api("""{"code":0,"data":{"url":"$longUrl","auth_code":"fixture"}}""").generateQr()
            fail()
        } catch (_: BilibiliAccountException) { }
    }
}
