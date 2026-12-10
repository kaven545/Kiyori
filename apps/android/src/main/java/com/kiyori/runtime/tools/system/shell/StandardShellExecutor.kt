package com.kiyori.runtime.tools.system.shell

import android.content.Context
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.runtime.tools.system.ShellIdentity
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 仅以应用自身身份执行 Android Shell 源码，不改变权限路由。 */
class StandardShellExecutor(private val context: Context) : ShellExecutor {
    override fun getPermissionLevel() = AndroidPermissionLevel.STANDARD
    override fun isAvailable() = true
    override fun hasPermission() = ShellExecutor.PermissionStatus.granted()
    override fun initialize() = Unit
    override fun requestPermission(onResult: (Boolean) -> Unit) = onResult(true)

    override suspend fun executeCommand(command: String, identity: ShellIdentity): ShellExecutor.CommandResult {
        AppLogger.d("StandardShellExecutor", "Executing standard command (${ShellCommandDiagnostics.describe(command)})")
        return try {
            executeStandardShellCommand(command)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e("StandardShellExecutor", "Error executing standard command", error)
            ShellExecutor.CommandResult(false, "", "Error: ${error.message}", -1)
        }
    }

    override suspend fun startProcess(command: String): ShellProcess {
        var started: Process? = null
        try {
            return withContext(Dispatchers.IO) {
                startStandardShell(command).also { started = it }.let(::StandardShellProcess)
            }
        } catch (error: Throwable) {
            // withContext 返回时可因取消丢弃结果；仍须释放刚创建但尚未交给调用方的进程。
            withContext(NonCancellable + Dispatchers.IO) { started?.let(::closeStandardProcess) }
            throw error
        }
    }
}

// 接口传递的是 Shell 源码。Runtime.exec(String) 不解释引号，mkdir '/path' 会真的
// 收到带单引号的路径；赋值、空参数和转义也不能靠操作符探测决定如何执行。
internal fun standardShellArguments(command: String) = arrayOf("/system/bin/sh", "-c", command)

private fun startStandardShell(command: String): Process =
    ProcessBuilder(*standardShellArguments(command)).start()

internal suspend fun executeStandardShellCommand(
    command: String,
    timeoutMs: Long = 30_000,
    startProcess: (String) -> Process = ::startStandardShell,
): ShellExecutor.CommandResult = withContext(Dispatchers.IO) {
    val process = startProcess(command)
    try {
        // 非交互命令没有输入方。关闭 stdin，避免读取到 EOF 才退出的程序永远等待。
        process.outputStream.close()
        withTimeoutOrNull(timeoutMs) {
            // 先启动两个读取器，再等待退出。否则大 stdout/stderr 会填满管道并阻塞子进程。
            // finally 位于 scope 内：超时/取消先终止进程、关闭管道，再等待读取器结束。
            coroutineScope {
                val stdout = async { readStandardOutput(process, process.inputStream) }
                val stderr = async { readStandardOutput(process, process.errorStream) }
                try {
                    val exitCode = runInterruptible { process.waitFor() }
                    ShellExecutor.CommandResult(exitCode == 0, stdout.await(), stderr.await(), exitCode)
                } finally {
                    closeStandardProcess(process)
                }
            }
        } ?: ShellExecutor.CommandResult(false, "", "Command timed out after $timeoutMs milliseconds", -1)
    } finally {
        closeStandardProcess(process)
    }
}

private suspend fun readStandardOutput(process: Process, stream: InputStream): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    // 管道 read 不保证响应线程中断。只读取已就绪的字节，避免后台子进程继承管道后
    // readText 永久等待 EOF，也避免取消清理与阻塞 read 争抢流锁。退出后排空已产生的输出。
    while (true) {
        currentCoroutineContext().ensureActive()
        val available = shellPipeIo { stream.available() }
        if (available > 0) {
            val read = shellPipeIo { stream.read(buffer, 0, minOf(available, buffer.size)) }
            if (read < 0) break
            bytes.write(buffer, 0, read)
        } else if (!process.isAlive) {
            break
        } else {
            delay(10)
        }
    }
    return bytes.toString(Charsets.UTF_8.name())
}

private fun closeStandardProcess(process: Process) {
    if (process.isAlive) {
        process.destroy()
        // destroy 是异步请求；收口前确认当前进程退出，不把仍在运行的命令报告为已取消。
        if (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            check(process.waitFor(1, TimeUnit.SECONDS)) { "Shell process did not terminate after forced cancellation" }
        }
    }
    listOf(process.outputStream, process.inputStream, process.errorStream).forEach { stream ->
        runCatching { stream.close() }.onFailure { error ->
            AppLogger.w("StandardShellExecutor", "Unable to close process pipe", error)
        }
    }
}

/** Flow 使用背压发送每行；进程退出不代表消费者已读完，调用方须等待两个流正常结束。 */
internal class StandardShellProcess(private val process: Process) : ShellProcess {
    init {
        process.outputStream.close()
    }

    override val stdout = shellLines(process.inputStream) { process.isAlive }
    override val stderr = shellLines(process.errorStream) { process.isAlive }
    override val isAlive get() = process.isAlive
    override fun destroy() = closeStandardProcess(process)
    override suspend fun waitFor(): Int = runInterruptible(Dispatchers.IO) { process.waitFor() }

}

// 普通身份与 Shizuku 共用背压读取，按字节保留跨块 UTF-8 与 CR/LF 边界。
// 不阻塞等待换行或 EOF，使流取消不依赖子进程是否及时关闭继承的管道。
internal fun shellLines(stream: InputStream, isAlive: () -> Boolean): Flow<String> = flow {
    stream.use {
        val line = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var afterCr = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val available = shellPipeIo { stream.available() }
            if (available == 0) {
                if (!isAlive()) break
                delay(10)
                continue
            }
            val count = shellPipeIo { stream.read(buffer, 0, minOf(available, buffer.size)) }
            if (count < 0) break
            for (index in 0 until count) {
                val byte = buffer[index]
                if (byte == 10.toByte() && afterCr) {
                    afterCr = false
                    continue
                }
                afterCr = byte == 13.toByte()
                if (afterCr || byte == 10.toByte()) {
                    emit(line.toString(Charsets.UTF_8.name()))
                    line.reset()
                } else {
                    line.write(byte.toInt())
                }
            }
        }
        if (line.size() > 0) emit(line.toString(Charsets.UTF_8.name()))
    }
}.flowOn(Dispatchers.IO)

// 取消检查和实际 I/O 之间，清理方仍可能关闭管道。此时保留取消语义；活跃任务的
// I/O 错误必须继续传播，不能把截断输出伪装成正常 EOF 或成功结果。
private suspend inline fun <T> shellPipeIo(block: () -> T): T = try {
    block()
} catch (error: IOException) {
    currentCoroutineContext().ensureActive()
    throw error
}
