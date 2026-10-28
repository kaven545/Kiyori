package com.kiyori.runtime.browser.browser

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], manifest = Config.NONE, application = Application::class)
class BrowserDownloadFileNamePolicyTest {
    @Test
    fun `APK URL keeps its suffix when server declares generic binary`() {
        val url = "https://example.com/releases/app.apk?signature=abc#download"
        assertEquals("app.apk", resolveBrowserDownloadFileName(url, null, "application/octet-stream"))
    }

    @Test
    fun `response filename wins over opaque URL and generic MIME`() {
        assertEquals(
            "Kiyori release.apk",
            resolveBrowserDownloadFileName(
                "https://example.com/download?id=1",
                "attachment; filename=\"Kiyori release.apk\"",
                "application/octet-stream",
            ),
        )
    }

    @Test
    fun `extended response filename decodes UTF8 and takes precedence`() {
        assertEquals(
            "应用+测试.apk",
            resolveBrowserDownloadFileName(
                "https://example.com/download.bin",
                "attachment; filename=legacy.bin; filename*=UTF-8''%E5%BA%94%E7%94%A8+%E6%B5%8B%E8%AF%95.apk",
                "application/octet-stream",
            ),
        )
    }

    @Test
    fun `quoted filename preserves plus semicolon and escaped quote`() {
        assertEquals(
            "app+test;_release.apk",
            resolveBrowserDownloadFileName(
                "https://example.com/download",
                "attachment; filename=\"app+test;\\\"release.apk\"; size=12",
                "application/octet-stream",
            ),
        )
    }

    @Test
    fun `extended filename supports declared charset and percent encoded plus`() {
        assertEquals("café+.apk", resolveBrowserDownloadFileName(
            "https://example.com/download", "attachment; filename*=ISO-8859-1'en'caf%E9%2B.apk", null,
        ))
        assertEquals("app+100%.apk", resolveBrowserDownloadFileName(
            "https://example.com/download", "attachment; filename*=UTF-8''app+100%25.apk", null,
        ))
    }

    @Test
    fun `invalid extended filename does not discard a valid regular filename`() {
        assertEquals("app.apk", resolveBrowserDownloadFileName(
            "https://example.com/download", "attachment; filename=app.apk; filename*=UTF-8''broken%ZZ", null,
        ))
        assertEquals("app.apk", resolveBrowserDownloadFileName(
            "https://example.com/download", "attachment; filename=app.apk; filename*=invalid''broken", null,
        ))
    }

    @Test
    fun `URL decodes only the path and preserves plus and compound suffix`() {
        assertEquals(
            "资料+包.tar.gz",
            resolveBrowserDownloadFileName(
                "https://example.com/%E8%B5%84%E6%96%99+%E5%8C%85.tar.gz?name=wrong.bin",
                null,
                "application/octet-stream",
            ),
        )
    }

    @Test
    fun `concrete conflicting MIME does not change an explicit suffix`() {
        assertEquals("model.gguf", resolveBrowserDownloadFileName("https://example.com/model.gguf", null, "application/zip"))
        assertEquals("archive.zip", resolveBrowserDownloadFileName("https://example.com/archive.zip", null, "text/plain"))
        assertEquals("firmware.bin", resolveBrowserDownloadFileName("https://example.com/firmware.bin", null, "application/vnd.android.package-archive"))
    }

    @Test
    fun `missing suffix uses normalized APK MIME for URL and inline names`() {
        val mime = " Application/Vnd.Android.Package-Archive; charset=UTF-8 "
        assertEquals("download.apk", resolveBrowserDownloadFileName("https://example.com/download", null, mime))
        assertEquals("inline.apk", completeBrowserDownloadFileName("inline", mime))
        assertEquals("report.pdf", completeBrowserDownloadFileName("report", "application/pdf"))
    }

    @Test
    fun `unknown content uses bin only when no suffix is available`() {
        assertEquals("download.bin", resolveBrowserDownloadFileName("https://example.com/", null, null))
        assertEquals("download.bin", resolveBrowserDownloadFileName("https://example.com/", null, "application/x-unknown-test"))
        assertEquals("app.apk", resolveBrowserDownloadFileName("https://example.com/app.apk", null, null))
    }

    @Test
    fun `unusable disposition still uses the URL filename`() {
        assertEquals("app.apk", resolveBrowserDownloadFileName("https://example.com/app.apk", "attachment; filename=\"\"", "application/octet-stream"))
        assertEquals("app.apk", resolveBrowserDownloadFileName("https://example.com/app.apk", "attachment", "application/octet-stream"))
    }

    @Test
    fun `response names cannot escape destination or contain control characters`() {
        val name = resolveBrowserDownloadFileName(
            "https://example.com/download",
            "attachment; filename=\"../bad\u0001.apk\"",
            "application/octet-stream",
        )
        assertTrue(name.endsWith(".apk"))
        assertTrue(name.none { it == '/' || it == '\\' || it.isISOControl() })
    }

    @Test
    fun `long names remain bounded while keeping their suffix`() {
        val name = resolveBrowserDownloadFileName("https://example.com/${"a".repeat(300)}.apk", null, "application/octet-stream")
        assertEquals("${"a".repeat(176)}.apk", name)
        assertTrue(name.endsWith(".apk"))
    }

    @Test
    fun `generic MIME resolves by suffix for SAF system downloads and opening`() {
        assertEquals("application/vnd.android.package-archive", resolveBrowserDownloadMimeType("app.APK", "APPLICATION/OCTET-STREAM; charset=utf-8"))
        assertEquals("application/zip", resolveBrowserDownloadMimeType("archive.zip", "application/octet-stream"))
        assertEquals("application/pdf", resolveBrowserDownloadMimeType("report.pdf", null))
        assertEquals("application/octet-stream", resolveBrowserDownloadMimeType("model.unknown-test", null))
        assertEquals("text/plain", resolveBrowserDownloadMimeType("app.apk", " Text/Plain; charset=UTF-8 "))
    }
}
