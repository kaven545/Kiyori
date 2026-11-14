package io.legado.app.embedded

import android.app.Application
import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import io.legado.app.utils.externalFiles
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderExternalFilesTest {
    @Test fun hostFileEntryKeepsTheOriginalReaderRootAndExplicitComponent() {
        val host = RuntimeEnvironment.getApplication()
        assertEquals(ReaderContext(host).externalFiles.canonicalFile,
            LegadoReaderRuntime.fileManagerRoot(host).canonicalFile)
        val component = requireNotNull(ReaderHost.filesIntent(host).component)
        assertEquals(host.packageName, component.packageName)
        assertEquals("com.kiyori.feature.reading.ReaderHostFilesActivity", component.className)
    }

    @Test fun readerResourcesAndApprovedContentRemainAccessible() {
        val reader = ReaderContext(RuntimeEnvironment.getApplication())
        listOf("https://example.invalid/cover.jpg", "data:image/png;base64,aGVsbG8=",
            File(reader.filesDir, "cover.jpg").absolutePath,
            "content://${reader.packageName}.legado.fileProvider/reader-cache/image.jpg").forEach {
            ReaderExternalFiles.requireLocation(reader, it)
        }
        ReaderExternalFiles.requireLocation(reader, "content://books.provider/book.epub", registeredContent = true)
    }

    @Test fun arbitraryHostPathsAndUnregisteredContentAreRejected() {
        val host = RuntimeEnvironment.getApplication()
        val reader = ReaderContext(host)
        listOf(File(host.filesDir, "secret.jpg").absolutePath,
            File(reader.filesDir, "../secret.jpg").absolutePath,
            "file:///data/data/${host.packageName}/shared_prefs/private.xml",
            "content://${host.packageName}.reader.documents/book/draft.txt",
            "content://other.provider/private",
            "data:text/plain;base64,c2VjcmV0", "javascript:alert(1)").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { ReaderExternalFiles.requireLocation(reader, it) }
        }
        // Robolectric 的真实磁盘会跨测试进程保留；每次使用自己的目录并移除链接本身，
        // 避免前一次断言留下的 junction 让重跑在 mklink 阶段误失败。
        val scratch = Files.createTempDirectory(reader.filesDir.toPath(), "external-files-")
        val link = scratch.resolve("linked-host")
        try {
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) {
                check(ProcessBuilder("cmd.exe", "/c", "mklink", "/J", link.toString(),
                    host.filesDir.absolutePath).start().waitFor() == 0)
            } else Files.createSymbolicLink(link, host.filesDir.toPath())
            // 不预先解析链接或要求末级文件存在，避免测试先规范化路径后掩盖真实入口问题。
            listOf(link.resolve("secret.jpg").toString(), link.resolve("missing/secret.jpg").toString(),
                link.resolve("secret.jpg").toUri().toString()).forEach { location ->
                assertThrows(location, IllegalArgumentException::class.java) {
                    ReaderExternalFiles.requireLocation(reader, location)
                }
            }
        } finally {
            Files.deleteIfExists(link)
            Files.deleteIfExists(scratch)
        }
    }
}
