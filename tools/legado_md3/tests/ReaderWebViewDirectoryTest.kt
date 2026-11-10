package io.legado.app.embedded

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

fun main(args: Array<String>) {
    val appData = Files.createTempDirectory(Path.of(args.single()), "webview-cleanup-")
    val host = Files.createDirectory(appData.resolve("app_webview"))
    val hostCookie = Files.writeString(host.resolve("Cookies"), "host cookie")
    val reader = Files.createDirectory(appData.resolve("app_webview_kiyori_reader"))
    val lock = Files.writeString(reader.resolve("webview_data.lock"), "process lock")
    val content = Files.createDirectory(reader.resolve("Default"))
    Files.writeString(content.resolve("Cookies"), "reader cookie")

    clearReaderWebViewDirectory(reader)
    check(Files.readString(hostCookie) == "host cookie")
    check(Files.readString(lock) == "process lock")
    check(!Files.exists(content))
    clearReaderWebViewDirectory(appData.resolve("app_hws_webview_kiyori_reader"))

    val link = reader.resolve("linked-host")
    if (System.getProperty("os.name")?.startsWith("Windows") == true) {
        check(ProcessBuilder("cmd.exe", "/c", "mklink", "/J", link.toString(), host.toString()).start().waitFor() == 0)
        val result = runCatching { clearReaderWebViewDirectory(reader) }
        check(result.exceptionOrNull() is IOException ||
            (result.isSuccess && Files.notExists(link, LinkOption.NOFOLLOW_LINKS)))
        val fakeRoot = appData.resolve("app_hws_webview_kiyori_reader")
        check(ProcessBuilder("cmd.exe", "/c", "mklink", "/J", fakeRoot.toString(), host.toString()).start().waitFor() == 0)
        check(runCatching { clearReaderWebViewDirectory(fakeRoot) }.exceptionOrNull() is IOException)
    } else {
        Files.createSymbolicLink(link, host)
        clearReaderWebViewDirectory(reader)
    }
    check(Files.readString(hostCookie) == "host cookie")
    check(Files.readString(lock) == "process lock")
    println("Reader WebView cleanup: scoped data, missing directory, active lock and linked host passed")
}
