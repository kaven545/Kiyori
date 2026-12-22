package com.kiyori.codexruntime

import com.kiyori.engine.ipc.CodexIssue
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A probe is deliberately independent of an account, a user workspace and the network. */
internal object CodexStartup {
    fun check(
        executable: File?,
        home: File,
        expected: String,
        launch: (ProcessBuilder) -> Process = { it.start() },
    ): String {
        if (executable == null || !executable.isFile) return CodexIssue.BINARY_NOT_BUNDLED.name
        if (!executable.canExecute()) return CodexIssue.BINARY_NOT_EXECUTABLE.name
        val work = File(home, "work")
        for (dir in listOf(work, File(home, "codex_home"), File(home, "tmp"))) {
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return CodexIssue.BINARY_HOME_FAILED.name
        }
        val builder = ProcessBuilder(executable.absolutePath, "--version").directory(work)
        builder.environment().apply {
            clear()
            putAll(RuntimePolicy.localEnvironment(home))
        }
        return try {
            val child = launch(builder)
            try {
                if (!child.waitFor(8, TimeUnit.SECONDS)) return CodexIssue.BINARY_TIMEOUT.name
                val exit = child.exitValue()
                if (exit != 0) return CodexIssue.binaryFailure("BINARY_EXIT_$exit")
                val line = child.inputStream.bufferedReader().use { it.readLine() }
                if (line == "codex-cli $expected") "READY" else CodexIssue.BINARY_VERSION_MISMATCH.name
            } finally {
                if (child.isAlive) child.destroyForcibly()
                child.inputStream.close()
                child.errorStream.close()
                child.outputStream.close()
            }
        } catch (_: IOException) {
            CodexIssue.BINARY_LAUNCH_FAILED.name
        } catch (_: SecurityException) {
            CodexIssue.BINARY_NOT_EXECUTABLE.name
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            CodexIssue.BINARY_START_FAILED.name
        }
    }
}
