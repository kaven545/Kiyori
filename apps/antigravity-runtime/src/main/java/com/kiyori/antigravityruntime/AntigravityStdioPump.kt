package com.kiyori.antigravityruntime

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
 * Pumps ACP v1 newline-delimited JSON-RPC bytes between the child `agy acp` process and
 * Binder PFD pipes while continuously draining stderr into a bounded redacted ring.
 */
internal class AntigravityStdioPump(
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
                CliPipe(process.inputStream) { !closed.get() }.use { procOut ->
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
                CliPipe(process.errorStream) { !closed.get() }.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (!closed.get()) {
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
        close()
        val exitCode = runCatching {
            if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) {
                process.destroy()
                if (!process.waitFor(1000, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
            if (!process.isAlive) process.exitValue() else null
        }.getOrNull()
        onStopped(exitCode, reason)
    }

    @Synchronized
    private fun recordRedactedStderr(raw: String) {
        val redacted = secretPattern.replace(raw, "[REDACTED]").take(512)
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
        runCatching { incomingFromHost.close() }
        runCatching { outgoingToHost.close() }
        runCatching { process.outputStream.close() }
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        jobs.forEach { it.cancel() }
    }

    companion object {
        private val secretPattern = Regex(
            "(Bearer\\s+[A-Za-z0-9._-]+|ya29\\.[A-Za-z0-9._-]+|1//[A-Za-z0-9._-]+|eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+)",
        )
    }
}
