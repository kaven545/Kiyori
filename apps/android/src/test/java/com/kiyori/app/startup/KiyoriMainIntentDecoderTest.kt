package com.kiyori.app.startup

import android.content.Intent
import android.net.Uri
import com.kiyori.app.shell.KiyoriShellExternalDestination
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class KiyoriMainIntentDecoderTest {
    @Test fun `notification chat identity is decoded without attachment processing`() {
        val intent = mock<Intent>()
        whenever(intent.action).thenReturn(KiyoriMainIntentContract.ACTION_OPEN_CHAT)
        whenever(intent.getStringExtra(KiyoriMainIntentContract.EXTRA_OPEN_CHAT_ID)).thenReturn("  origin-chat  ")
        val result = decodeKiyoriMainIntent(intent)
        assertEquals(KiyoriMainIntentCommand.OpenChat("origin-chat"), result.command)
        assertFalse(result.processPendingSharedContent)
        whenever(intent.getStringExtra(KiyoriMainIntentContract.EXTRA_OPEN_CHAT_ID)).thenReturn(" ")
        assertEquals(KiyoriMainIntentCommand.None, decodeKiyoriMainIntent(intent).command)
    }

    @Test fun `audio and video VIEW do not produce attachment processing`() {
        listOf("content", "file", "https").forEach { scheme ->
            listOf("audio/mpeg", "video/mp4").forEach { mime ->
                val uri = mock<Uri>()
                whenever(uri.scheme).thenReturn(scheme)
                val intent = mock<Intent>()
                whenever(intent.action).thenReturn(Intent.ACTION_VIEW)
                whenever(intent.data).thenReturn(uri)
                whenever(intent.type).thenReturn(mime)
                assertEquals(KiyoriMainIntentCommand.OpenFile(uri), decodeKiyoriMainIntent(intent).command)
                assertFalse(decodeKiyoriMainIntent(intent).processPendingSharedContent)
            }
        }
    }

    @Test fun `file requests are consumed by exact identity`() {
        val pending = KiyoriMainPendingRequests()
        val request = com.kiyori.feature.files.models.FileManagerOpenRequest(
            2, "content://provider/2", "song.mp3", com.kiyori.feature.files.models.FileManagerOpenKind.MUSIC)
        pending.recordFileOpen(request)
        pending.consumeFileOpen(1)
        assertEquals(request, pending.fileOpenRequest)
        pending.consumeFileOpen(2)
        assertEquals(null, pending.fileOpenRequest)
    }
    @Test
    fun `local html VIEW routes by explicit MIME or untyped file extension`() {
        assertTrue(isKiyoriLocalHtmlView("content", "text/html; charset=utf-8", "/opaque/42"))
        assertTrue(isKiyoriLocalHtmlView("FILE", null, "/Download/页面.HTM"))
        assertTrue(isKiyoriLocalHtmlView("content", "application/xhtml+xml", "/42"))
        assertTrue(isKiyoriLocalHtmlView("file", "application/octet-stream", "/index.html"))
        assertFalse(isKiyoriLocalHtmlView("https", "text/html", "/page"))
        assertFalse(isKiyoriLocalHtmlView("content", "text/plain", "/index.html"))
        assertFalse(isKiyoriLocalHtmlView("content", null, "/42"))
        assertFalse(isKiyoriLocalHtmlView("file", null, "/index.html.txt"))
    }

    @Test
    fun `content html opens browser without becoming shared attachment`() {
        val uri = mock<Uri>()
        whenever(uri.scheme).thenReturn("content")
        whenever(uri.path).thenReturn("/document/42")
        whenever(uri.toString()).thenReturn("content://documents/document/42")
        val intent = mock<Intent>()
        whenever(intent.action).thenReturn(Intent.ACTION_VIEW)
        whenever(intent.data).thenReturn(uri)
        whenever(intent.type).thenReturn("text/html")
        assertEquals(KiyoriMainIntentCommand.OpenFile(uri), decodeKiyoriMainIntent(intent).command)
    }
    @Test
    fun `player and download commands preserve priority and trimmed task id`() {
        val restartIntent = mock<Intent>()
        whenever(restartIntent.action)
            .thenReturn(KiyoriMainIntentContract.ACTION_RESTART_PLAYER_AFTER_CRASH)
        whenever(
            restartIntent.getLongExtra(
                KiyoriMainIntentContract.EXTRA_PLAYER_RUNTIME_GENERATION,
                0L,
            )
        ).thenReturn(17L)

        val restart = decodeKiyoriMainIntent(restartIntent)

        assertEquals(
            KiyoriMainIntentCommand.RestartPlayer(runtimeGeneration = 17L),
            restart.command,
        )
        assertFalse(restart.processPendingSharedContent)

        val downloadIntent = mock<Intent>()
        whenever(downloadIntent.action)
            .thenReturn(KiyoriMainIntentContract.ACTION_OPEN_KIYORI_DOWNLOAD_TASK)
        whenever(
            downloadIntent.getStringExtra(
                KiyoriMainIntentContract.EXTRA_KIYORI_DOWNLOAD_TASK_ID
            )
        ).thenReturn(" task-17 ")

        val download = decodeKiyoriMainIntent(downloadIntent)

        assertEquals(
            KiyoriMainIntentCommand.OpenDownloadedTask(taskId = "task-17"),
            download.command,
        )
        assertFalse(download.processPendingSharedContent)
    }

    @Test
    fun `shell settings and route commands keep existing resolution order`() {
        val shellIntent = mock<Intent>()
        whenever(shellIntent.action)
            .thenReturn(KiyoriMainIntentContract.ACTION_OPEN_KIYORI_DOWNLOAD_SETTINGS)
        assertEquals(
            KiyoriMainIntentCommand.OpenShellDestination(
                KiyoriShellExternalDestination.DOWNLOAD_SETTINGS
            ),
            decodeKiyoriMainIntent(shellIntent).command,
        )

        val settingsIntent = mock<Intent>()
        whenever(settingsIntent.action)
            .thenReturn(KiyoriMainIntentContract.ACTION_OPEN_SETTINGS_SHORTCUT)
        assertEquals(
            KiyoriMainIntentCommand.OpenSettingsShortcut,
            decodeKiyoriMainIntent(settingsIntent).command,
        )

        val routeIntent = mock<Intent>()
        whenever(routeIntent.action).thenReturn("com.kiyori.action.WIDGET")
        whenever(
            routeIntent.getStringExtra(ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID)
        ).thenReturn(" editor ")
        whenever(
            routeIntent.getStringExtra(
                ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ARGS_JSON
            )
        ).thenReturn("""{"path":"/tmp/file"}""")

        assertEquals(
            KiyoriMainIntentCommand.OpenRoute(
                routeId = "editor",
                routeArgsJson = """{"path":"/tmp/file"}""",
            ),
            decodeKiyoriMainIntent(routeIntent).command,
        )
    }

    @Test
    fun `OAuth redirect is decoded before view content`() {
        val authUri = mock<Uri>()
        whenever(authUri.scheme).thenReturn("kiyori")
        whenever(authUri.host).thenReturn("github-oauth-callback")
        whenever(authUri.toString()).thenReturn("kiyori://github-oauth-callback?state=expected&code=test")
        val intent = mock<Intent>()
        whenever(intent.action).thenReturn(Intent.ACTION_VIEW)
        whenever(intent.data).thenReturn(authUri)

        val decoding = decodeKiyoriMainIntent(intent)

        assertEquals(
            KiyoriMainIntentCommand.CompleteGitHubAuth(authUri),
            decoding.command,
        )
        assertFalse(decoding.processPendingSharedContent)
    }

    @Test
    fun `other product OAuth schemes never complete native authentication`() {
        listOf("kiyori-android", "kiyori-flutter", "operit").forEach { scheme ->
            val authUri = mock<Uri>()
            whenever(authUri.scheme).thenReturn(scheme)
            whenever(authUri.host).thenReturn("github-oauth-callback")
            whenever(authUri.toString()).thenReturn("$scheme://github-oauth-callback?state=expected&code=test")
            val intent = mock<Intent>()
            whenever(intent.action).thenReturn(Intent.ACTION_VIEW)
            whenever(intent.data).thenReturn(authUri)

            assertFalse(decodeKiyoriMainIntent(intent).command is KiyoriMainIntentCommand.CompleteGitHubAuth)
        }
    }

    @Test
    fun `view command distinguishes browser URL file URI and missing data`() {
        val browserUri = mock<Uri>()
        whenever(browserUri.scheme).thenReturn("HTTPS")
        whenever(browserUri.toString()).thenReturn("https://example.com/path")
        val browserIntent = mock<Intent>()
        whenever(browserIntent.action).thenReturn(Intent.ACTION_VIEW)
        whenever(browserIntent.data).thenReturn(browserUri)

        val browser = decodeKiyoriMainIntent(browserIntent)

        assertEquals(
            KiyoriMainIntentCommand.OpenBrowser("https://example.com/path"),
            browser.command,
        )
        assertFalse(browser.processPendingSharedContent)

        val fileUri = mock<Uri>()
        whenever(fileUri.scheme).thenReturn("content")
        val fileIntent = mock<Intent>()
        whenever(fileIntent.action).thenReturn(Intent.ACTION_VIEW)
        whenever(fileIntent.data).thenReturn(fileUri)

        assertEquals(
            KiyoriMainIntentCommand.OpenFile(fileUri),
            decodeKiyoriMainIntent(fileIntent).command,
        )

        val emptyViewIntent = mock<Intent>()
        whenever(emptyViewIntent.action).thenReturn(Intent.ACTION_VIEW)
        assertEquals(
            KiyoriMainIntentCommand.None,
            decodeKiyoriMainIntent(emptyViewIntent).command,
        )
        assertFalse(
            decodeKiyoriMainIntent(emptyViewIntent)
                .processPendingSharedContent
        )
    }

    @Test
    fun `single and multiple share commands preserve URI and nonblank text`() {
        val singleUri = mock<Uri>()
        val singleIntent = mock<Intent>()
        whenever(singleIntent.action).thenReturn(Intent.ACTION_SEND)
        @Suppress("DEPRECATION")
        whenever(
            singleIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        ).thenReturn(singleUri)
        whenever(singleIntent.getStringExtra(Intent.EXTRA_TEXT)).thenReturn("shared text")

        assertEquals(
            KiyoriMainIntentCommand.ShareSingle(singleUri, "shared text"),
            decodeKiyoriMainIntent(singleIntent).command,
        )

        val firstUri = mock<Uri>()
        val secondUri = mock<Uri>()
        val multipleIntent = mock<Intent>()
        whenever(multipleIntent.action).thenReturn(Intent.ACTION_SEND_MULTIPLE)
        @Suppress("DEPRECATION")
        whenever(
            multipleIntent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        ).thenReturn(arrayListOf(firstUri, secondUri))
        whenever(multipleIntent.getStringExtra(Intent.EXTRA_TEXT)).thenReturn(" ")

        val multiple = decodeKiyoriMainIntent(multipleIntent)

        assertEquals(
            KiyoriMainIntentCommand.ShareMultiple(
                uris = listOf(firstUri, secondUri),
                text = null,
            ),
            multiple.command,
        )
        assertTrue(multiple.processPendingSharedContent)
    }
}
