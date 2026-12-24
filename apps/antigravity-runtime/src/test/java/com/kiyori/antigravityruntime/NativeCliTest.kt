package com.kiyori.antigravityruntime

import java.io.File
import com.kiyori.engine.ipc.antigravity.ProbeFailure
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeCliTest {
    @get:Rule val dir = TemporaryFolder()
    private val children = mutableListOf<Process>()
    private fun fixture(version: String = "test", breakDrain: Boolean = false, executable: File? = null): NativeCli {
        val java = File(System.getProperty("java.home"), if (File.separatorChar == '\\') "bin/java.exe" else "bin/java")
        val classes = File(requireNotNull(FakeCli::class.java.protectionDomain).codeSource.location.toURI())
        return NativeCli(executable ?: java, dir.root, File(dir.root, "tmp"), version, 12345, "a".repeat(48)) { builder ->
            val args = builder.command().drop(1)
            if (args == listOf("acp")) {
                assertEquals("/system/bin/sh", builder.environment()["SHELL"])
                assertEquals("/system/bin", builder.environment()["PATH"])
            }
            assertEquals("http://kiyori:${"a".repeat(48)}@127.0.0.1:12345", builder.environment()["HTTPS_PROXY"])
            assertEquals(builder.environment()["HTTPS_PROXY"], builder.environment()["http_proxy"])
            assertNull(builder.environment()["GEMINI_API_KEY"])
            assertEquals(dir.root.absolutePath, builder.environment()["HOME"])
            builder.command(listOf(java.absolutePath, "-cp", classes.absolutePath, FakeCli::class.java.name) + args)
            // Windows JVM 启动需要系统变量。这里没有联网或使用真实账号。
            System.getenv("SystemRoot")?.let { builder.environment()["SystemRoot"] = it }
            val child = builder.start().also(children::add)
            if (breakDrain && args == listOf("login", "--no-browser")) InterruptedDrain(child) else child
        }
    }

    @Test(timeout = 15000) fun brokenBashDirectoryDoesNotBlockProbeOrInteractiveAcp() = runBlocking {
        val install = dir.newFolder("install")
        val cliFile = File(install, "libantigravity_cli.so")
        val command = File(install, "libbash.so")
        for (f in listOf(cliFile, command)) {
            assertTrue(f.createNewFile())
            f.setExecutable(true)
            assertTrue(f.canExecute())
        }
        val tools = dir.newFolder("tmp", "acp-bin")
        val other = File(tools, "unknown").apply { createNewFile() }
        val cli = fixture(executable = cliFile)
        assertEquals(BashStatus.LINK_FAILED, cli.handshake(false).bashStatus)
        val process = cli.startInteractiveAcp(dir.newFolder("chat"))
        try {
            process.outputStream.bufferedWriter().use { it.write("""{"method":"initialize"}""") }
            assertTrue(process.waitFor(5, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
            assertTrue(process.inputStream.bufferedReader().readLine().contains("protocolVersion"))
            assertTrue(other.isFile)
        } finally {
            process.destroyForcibly()
        }
    }

    @Test fun shellPathRejectsUnrelatedExecutables() {
        val java = File(System.getProperty("java.home"), if (File.separatorChar == '\\') "bin/java.exe" else "bin/java")
        val temp = dir.newFolder("tmp").canonicalFile
        val tools = File(temp, "acp-bin").apply { mkdir() }
        File(tools, "unknown").createNewFile()
        assertTrue(runCatching { installShellLink(java, temp) }.isFailure)
        assertTrue(File(tools, "unknown").isFile)
    }

    @Test fun imagesStayInsideCurrentSessionAndWorkspace() {
        val home = dir.newFolder("no_backup").canonicalFile
        val space = File(home, "workspace").apply { mkdir() }
        val image = File(home, "official/.gemini/antigravity-cli/brain/session/cup.jpg")
        requireNotNull(image.parentFile).mkdirs()
        image.createNewFile()
        assertEquals(image, verifiedImageFile(home, space, "session", image.path))
        assertNull(verifiedImageFile(home, space, "other", image.path))
        assertNull(verifiedImageFile(home, space, "session", File(space, "../official/.gemini/antigravity-cli/brain/session/cup.jpg").path))
        val local = File(space, "local.png").apply { createNewFile() }
        assertEquals(local, verifiedImageFile(home, space, "session", "local.png"))
        assertNull(verifiedImageFile(home, space, "session", "sub/../local.png"))
        assertNull(verifiedImageFile(home, space, "session", "local\u0000.png"))
        assertNull(verifiedImageFile(home, space, "session", File(home, "official/key.jpg").apply { createNewFile() }.path))
        assertNull(verifiedImageFile(home, space, "../session", image.path))
        assertNull(verifiedImageFile(home, space, "session", File(space, "secret.json").apply { createNewFile() }.path))
    }

    @Test fun privateMountAliasIsLimitedToThisPackageAndUserZero() {
        val root = "/data/user/0/com.kiyori.antigravityruntime/no_backup"
        val alias = root.replace("/user/0/", "/data/")
        val suffix = "/official/.gemini/antigravity-cli/brain/current/cup.jpg"
        assertEquals(root + suffix, privateImagePath(root, alias + suffix))
        assertEquals(alias + suffix, privateImagePath(alias, root + suffix))
        assertNull(privateImagePath(root.replace("/0/", "/10/"), alias + suffix))
        assertNull(privateImagePath(root, alias.replace("runtime/", "runtime.clone/") + suffix))
        assertNull(privateImagePath(root, alias + "_old" + suffix))
    }

    @Test fun nativePipesLoginAndSession() = runBlocking {
        val cli = fixture()
        cli.version()
        cli.handshake(false)
        assertFalse(cli.signedIn())
        cli.login { url ->
            assertEquals("https://accounts.google.com/?sample", url)
            "fake-code"
        }
        assertTrue(cli.signedIn())
        cli.handshake(true)
        assertEquals(6, children.size)
        assertTrue(children.all { !it.isAlive })
    }

    // 保留真实 stdin 和进程退出，只在子进程发出 URL 后持续中断 stdout 读取。
    private class InterruptedDrain(private val child: Process) : Process() {
        private val stdout = object : java.io.FilterInputStream(child.inputStream) {
            private var ready = false
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (ready) throw java.io.InterruptedIOException()
                val count = super.read(bytes, offset, length)
                ready = (offset until offset + count).any { bytes[it] == 10.toByte() }
                return count
            }
        }
        override fun getInputStream() = stdout
        override fun getErrorStream() = child.errorStream
        override fun getOutputStream() = child.outputStream
        override fun waitFor() = child.waitFor()
        override fun exitValue() = child.exitValue()
        override fun destroy() = child.destroy()
        override fun destroyForcibly() = child.destroyForcibly()
    }

    @Test fun brokenDrainAfterChallengeDoesNotKillLogin() = runBlocking {
        val cli = fixture(breakDrain = true)
        cli.login { kotlinx.coroutines.delay(100); "fake-code" }
        assertTrue(cli.signedIn())
        assertEquals(2, children.size)
        assertTrue(children.none { it.isAlive })
    }

    @Test fun timeoutReapsLoginProcess() = runBlocking {
        val cli = fixture()
        val result = withTimeoutOrNull(1500) {
            cli.login { kotlinx.coroutines.awaitCancellation() }
            true
        }
        assertNull(result)
        assertTrue(children.single().waitFor(1, TimeUnit.SECONDS))
    }

    @Test fun interruptedReadResumesWithoutReplayingAndHonorsCancellation() {
        val source = object : java.io.ByteArrayInputStream("ok".toByteArray()) {
            var paused = true
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (paused) { paused = false; throw java.io.InterruptedIOException() }
                return super.read(bytes, offset, length)
            }
        }
        val pipe = CliPipe(source) { true }
        assertEquals("ok", pipe.readBytes().decodeToString())
        source.paused = true
        assertThrows(java.io.InterruptedIOException::class.java) { CliPipe(source) { false }.readBytes() }
    }

    @Test fun versionMismatchFails() {
        assertThrows(ProbeFailure::class.java) { runBlocking { fixture("other").version() } }
    }
}
