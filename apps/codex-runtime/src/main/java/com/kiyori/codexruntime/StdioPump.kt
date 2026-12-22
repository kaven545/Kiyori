package com.kiyori.codexruntime

import android.os.ParcelFileDescriptor
import com.kiyori.engine.ipc.AgentRuntimeContractVersion
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pumps raw protocol bytes between the child app-server process and the Binder pipe FDs,
 * while continuously draining stderr into a bounded redacted ring buffer so child pipes never stall.
 */
internal class StdioPump(
    private val scope: CoroutineScope,
    private val process: Process,
    private val incomingFromHost: ParcelFileDescriptor,
    private val outgoingToHost: ParcelFileDescriptor,
    private val onStopped: (Int?, String?) -> Unit,
) {
    private val closed = AtomicBoolean(false)
    private val stopNotified = AtomicBoolean(false)
    private val stderrRing = ArrayDeque<String>()
    private var stderrBytes = 0
    private val jobs = mutableListOf<Job>()

    fun start() {
        jobs += scope.launch(Dispatchers.IO) {
            var failureReason: String? = null
            try {
                ParcelFileDescriptor.AutoCloseInputStream(incomingFromHost).use { hostIn ->
                    process.outputStream.use { procIn ->
                        copyBounded(hostIn, procIn)
                    }
                }
            } catch (error: Throwable) {
                failureReason = "HOST_TO_PROC_PIPE_ERROR:${error.javaClass.simpleName}"
            } finally {
                if (failureReason != null) {
                    signalStopped(failureReason)
                }
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            var failureReason: String? = null
            try {
                process.inputStream.use { procOut ->
                    ParcelFileDescriptor.AutoCloseOutputStream(outgoingToHost).use { hostOut ->
                        copyBounded(procOut, hostOut)
                    }
                }
            } catch (error: Throwable) {
                failureReason = "PROC_TO_HOST_PIPE_ERROR:${error.javaClass.simpleName}"
            } finally {
                signalStopped(failureReason)
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            try {
                process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        recordRedactedStderr(line)
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun signalStopped(reason: String?) {
        if (!stopNotified.compareAndSet(false, true)) return
        // Close pipes first so blocked peer streams unblock immediately, then wait with a hard bound.
        close()
        val exitCode = runCatching {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroy()
                if (!process.waitFor(1, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                }
            }
            if (!process.isAlive) process.exitValue() else null
        }.getOrNull()
        onStopped(exitCode, reason)
    }

    @Synchronized
    fun redactedStderrSummary(): List<String> = stderrRing.toList()

    @Synchronized
    private fun recordRedactedStderr(raw: String) {
        val redacted = redactSensitiveTokens(raw).take(512)
        val delta = redacted.toByteArray(Charsets.UTF_8).size
        while (stderrBytes + delta > AgentRuntimeContractVersion.MAX_STDERR_RING_BYTES && stderrRing.isNotEmpty()) {
            stderrBytes -= stderrRing.removeFirst().toByteArray(Charsets.UTF_8).size
        }
        stderrRing.addLast(redacted)
        stderrBytes += delta
    }

    private fun copyBounded(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (!closed.get()) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            output.flush()
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Close FDs first so blocking stream read/write calls wake up reliably.
        runCatching { incomingFromHost.close() }
        runCatching { outgoingToHost.close() }
        runCatching { process.outputStream.close() }
        runCatching { process.inputStream.close() }
        jobs.forEach { it.cancel() }
    }

    companion object {
        private val secretPattern = Regex("(Bearer\\s+[A-Za-z0-9._-]+|sk-[A-Za-z0-9_-]{8,}|eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+)")

        internal fun redactSensitiveTokens(line: String): String =
            secretPattern.replace(line, "[REDACTED]")
    }
}
