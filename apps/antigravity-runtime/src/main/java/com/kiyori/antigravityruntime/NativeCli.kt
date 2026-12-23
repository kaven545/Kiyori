package com.kiyori.antigravityruntime

import com.kiyori.platform.engines.acp.AcpAgentCapabilities
import com.kiyori.platform.engines.acp.AcpConfigOption
import com.kiyori.platform.engines.acp.AcpConnection
import com.kiyori.platform.engines.acp.AcpSessionClient
import com.kiyori.platform.engines.acp.AcpSessionInfo
import com.kiyori.platform.engines.acp.AcpStdioTransport
import java.io.File
import java.io.IOException
import com.kiyori.engine.ipc.antigravity.LoginInput
import com.kiyori.engine.ipc.antigravity.ProbeFailure
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.FilterInputStream
import kotlinx.coroutines.isActive
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

// Android 可能在子进程退出或线程收到信号时中断管道读取。只续读未完成的字节；
// 不重发 stdin 上的授权码、ACP 请求，取消、超时及持续中断仍由原调用者处理。
internal class CliPipe(input: InputStream, private val active: () -> Boolean) : FilterInputStream(input) {
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        var retries = 0
        while (true) {
            try {
                return super.read(bytes, offset, length)
            } catch (e: InterruptedIOException) {
                if (!active() || Thread.currentThread().isInterrupted || e is java.net.SocketTimeoutException) throw e
                if (e.bytesTransferred in 1..length) return e.bytesTransferred
                if (e.bytesTransferred != 0 || ++retries > 3) throw e
            }
        }
    }
}

internal data class AcpHandshakeEvidence(
    val capabilities: AcpAgentCapabilities,
    val session: AcpSessionInfo? = null,
    val thoughtsByModel: Map<String, AcpConfigOption?> = emptyMap(),
    val bashStatus: BashStatus? = null,
)

internal enum class BashStatus(val label: String) {
    READY("Bash 已就绪"),
    MISSING("Bash 不可用，请检查配套包"),
    LINK_FAILED("Bash 命令链接不可用，请检查配套组件"),
}

internal interface Cli {
    suspend fun version()
    suspend fun handshake(requireSession: Boolean): AcpHandshakeEvidence
    suspend fun signedIn(): Boolean
    suspend fun logout()
    suspend fun login(answer: suspend (String) -> String)
}

internal class NativeCli(
    private val executable: File,
    private val home: File,
    private val temp: File,
    private val version: String,
    private val relayPort: Int,
    private val relaySecret: String,
    private val launchProcess: (ProcessBuilder) -> Process = { it.start() },
) : Cli {
    private val workspace = File(home, "empty-workspace")
    private var bashStatus: BashStatus? = null

    internal fun startInteractiveAcp(sessionWorkspace: File): Process =
        start(listOf("acp"), merge = false, workingDir = sessionWorkspace)

    private fun start(
        args: List<String>, merge: Boolean, workingDir: File = workspace,
    ): Process {
        if (!executable.canExecute()) throw ProbeFailure("找不到可执行的 ARM64 程序，请检查安装包")
        listOf(home, workingDir, temp).forEach {
            if (!it.isDirectory && !it.mkdirs()) throw ProbeFailure("无法创建验证目录")
        }
        val builder = ProcessBuilder(listOf(executable.absolutePath) + args)
            .directory(workingDir).redirectErrorStream(merge)
        // 仅传 Android 系统环境，禁止继承其他来源的 API Key、代理、插件目录或登录方式。
        val env = builder.environment()
        env.keys.retainAll(setOf("ANDROID_ROOT", "ANDROID_DATA", "ANDROID_RUNTIME_ROOT",
            "ANDROID_TZDATA_ROOT", "ANDROID_I18N_ROOT", "ANDROID_ART_ROOT", "ANDROID_CONSCRYPT_ROOT"))
        env["HOME"] = home.absolutePath
        env["TMPDIR"] = temp.absolutePath
        // ACP itself only needs Android's system shell. Bash is a separate command
        // capability. Never put an unverified directory on PATH, or turn a link
        // failure into a failure to send plain text. Probes use this exact path too.
        env["PATH"] = "/system/bin"
        env["SHELL"] = "/system/bin/sh"
        if (args.singleOrNull() == "acp") {
            val binary = File(executable.parentFile, "libbash.so")
            bashStatus = try {
                if (!binary.isFile || !binary.canExecute()) BashStatus.MISSING else {
                    val bash = installShellLink(binary, temp)
                    env["PATH"] = "/system/bin:${bash.parent}"
                    BashStatus.READY
                }
            } catch (_: Exception) {
                BashStatus.LINK_FAILED
            }
        }
        env["LANG"] = "en_US.UTF-8"
        env["NO_COLOR"] = "1"
        require(relayPort in 1..65535 && relaySecret.matches(Regex("[a-f0-9]{48}")))
        val proxy = "http://kiyori:$relaySecret@127.0.0.1:$relayPort"
        for (name in listOf("HTTPS_PROXY", "HTTP_PROXY", "https_proxy", "http_proxy")) env[name] = proxy
        env["NO_PROXY"] = "localhost,127.0.0.1,::1"
        try {
            return launchProcess(builder)
        } catch (error: IOException) {
            // 仅保留系统错误号，避免将启动目录或命令行显示到检查页。
            val errno = Regex("error=([0-9]+)").find(error.message.orEmpty())?.groupValues?.get(1)
            throw ProbeFailure(when (errno) {
                "2" -> "系统找不到程序或动态链接器 · ENOENT"
                "8" -> "系统无法加载此架构的程序 · ENOEXEC"
                "13" -> "系统拒绝执行程序 · EACCES"
                else -> "无法创建原生进程 · errno ${errno ?: "未知"}"
            })
        }
    }

    private suspend fun <T> runCli(
        vararg args: String,
        timeout: Long,
        merge: Boolean = true,
        block: suspend CoroutineScope.(Process) -> T,
    ): T = withContext(Dispatchers.IO) {
        coroutineScope {
            val process = start(args.toList(), merge)
            try {
                // 阻塞读放在子任务中。超时先终止原生进程，释放管道，再等待读任务退出。
                withTimeout(timeout) { block(this@coroutineScope, process) }
            } finally {
                if (process.isAlive) process.destroy()
                if (!process.waitFor(800, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    if (!process.waitFor(2, TimeUnit.SECONDS)) throw ProbeFailure("原生进程未退出")
                }
                runCatching { process.outputStream.close() }
                runCatching { process.inputStream.close() }
                runCatching { process.errorStream.close() }
            }
        }
    }

    private suspend fun command(vararg args: String, inspect: (String) -> Unit = {}): Int =
        runCli(*args, timeout = 30_000) { process ->
            async {
                process.outputStream.close()
                CliPipe(process.inputStream) { isActive }.bufferedReader().useLines { lines -> lines.forEach(inspect) }
                process.waitFor()
            }.await()
        }

    suspend fun readQuota(): String = runCli("usage", "--json", timeout = 25_000, merge = false) { process ->
        launch { process.errorStream.use { stream ->
            val buffer = ByteArray(4096)
            while (isActive && stream.read(buffer) >= 0) Unit
        } }
        async {
            process.outputStream.close()
            val data = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            CliPipe(process.inputStream) { isActive }.use { input ->
                while (isActive) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(data.size() + n <= 256 * 1024)
                    data.write(buffer, 0, n)
                }
            }
            check(process.waitFor() == 0)
            data.toString("UTF-8")
        }.await()
    }

    override suspend fun version() {
        var matched = false
        val exit = command("--version") { line -> if (line.trim() == version) matched = true }
        if (exit != 0) throw ProbeFailure("启动异常，退出码 $exit")
        if (!matched) throw ProbeFailure("程序版本与锁定版本不一致")
    }

    override suspend fun logout() {
        val exit = command("logout")
        if (exit != 0) throw ProbeFailure("官方退出失败，退出码 $exit")
    }

    override suspend fun signedIn(): Boolean = when (val exit = command("login", "--status")) {
        0 -> true
        1 -> false
        else -> throw ProbeFailure("查询登录状态失败，退出码 $exit")
    }

    override suspend fun handshake(requireSession: Boolean) = probe(requireSession, catalog = false)

    suspend fun discoverCatalog() = probe(requireSession = true, catalog = true)

    private suspend fun probe(requireSession: Boolean, catalog: Boolean): AcpHandshakeEvidence =
        runCli("acp", timeout = 90_000, merge = false) { process ->
            launch {
                val bytes = ByteArray(4096)
                try {
                    val stderr = CliPipe(process.errorStream) { isActive }
                    while (stderr.read(bytes) >= 0) { /* 只排空，不保存诊断原文。 */ }
                } catch (e: IOException) {
                    // 取消或关闭 ACP 时，系统可先关闭 stderr，再通知后台读任务。
                    if (process.isAlive) throw e
                }
            }
            val transport = AcpStdioTransport(CliPipe(process.inputStream) { isActive }, process.outputStream)
            val connection = AcpConnection(transport, this, { _, _ -> }, { null })
            try {
                connection.start()
                val client = AcpSessionClient(connection)
                val caps = client.initialize(30_000)
                val session = if (requireSession) {
                    // 只建立空会话以验证官方认证并读取真实模型目录。禁止发送 prompt，禁止提供文件和终端能力。
                    client.createSession(workspace.absolutePath, timeoutMs = 55_000)
                } else {
                    null
                }
                // thought_level belongs to the selected model. Probe only on this disposable,
                // prompt-free catalog session. Never mutate the user's active conversation.
                val model = session?.configOptions?.firstOrNull { it.id == "model" || it.category == "model" }
                val levels = if (catalog && session != null && model != null) {
                    model.options.distinctBy { it.value }.sortedByDescending { it.value == model.currentValue }
                        .associate { option ->
                            val updated = if (option.value == model.currentValue) session.configOptions
                            else client.setConfigOption(session.sessionId, model.id, option.value)
                            check(updated.singleOrNull { it.id == model.id }?.currentValue == option.value) {
                                "MODEL_UNCONFIRMED"
                            }
                            option.value to updated.firstOrNull { it.id == "thought_level" || it.category == "thought_level" }
                        }
                } else emptyMap()
                AcpHandshakeEvidence(caps, session, levels, bashStatus)
            } finally {
                process.outputStream.close()
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly()
                connection.close()
            }
        }

    override suspend fun login(answer: suspend (String) -> String) =
        runCli("login", "--no-browser", timeout = 15 * 60_000L) { process ->
            val challenge = CompletableDeferred<String>()
            val exit = async {
                val reader = CliPipe(process.inputStream) { isActive }.bufferedReader()
                try {
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!challenge.isCompleted) LoginInput.challenge(line)?.let { challenge.complete(it) }
                    }
                } catch (e: InterruptedIOException) {
                    if (!challenge.isCompleted || !isActive || Thread.currentThread().isInterrupted) throw e
                    // 拿到地址后 stdout 只需排空。读管道中断不能提前销毁仍在交换凭据的进程。
                    // 由下面的退出码、独立状态查询和空会话决定结果，外层仍可超时或取消。
                }
                val result = process.waitFor()
                if (!challenge.isCompleted) {
                    challenge.completeExceptionally(ProbeFailure("未获得 Google 授权地址，退出码 $result"))
                }
                result
            }
            val url = withTimeout(30_000) { challenge.await() }
            // 用户停留在浏览器时 CLI 也可能提前退出，不能让已失效的授权继续等待输入。
            val input = async { answer(url) }
            val code = try {
                select<String> {
                    exit.onAwait { throw ProbeFailure("授权进程提前退出，退出码 $it") }
                    input.onAwait { it }
                }
            } finally {
                input.cancel()
            }
            if (!LoginInput.validCode(code)) throw ProbeFailure("授权码格式不正确")
            // 一次写入完整行并关闭 stdin，防止 BufferedWriter.close 在刷新失败后重复提交。
            val packet = (code + "\n").toByteArray(Charsets.US_ASCII)
            try {
                process.outputStream.write(packet)
                process.outputStream.flush()
                process.outputStream.close()
            } finally {
                packet.fill(0)
            }
            val status = withTimeout(90_000) { exit.await() }
            if (status != 0) throw ProbeFailure("官方登录未完成，退出码 $status")
        }
}

internal fun installShellLink(binary: File, temp: File): File {
    check(binary.isAbsolute && binary.isFile && binary.canExecute())
    // Android can expose the same app data through different parent paths.
    // Check the actual child directory without canonicalizing /data/app ancestors.
    val tools = File(temp, "acp-bin")
    check(!java.nio.file.Files.isSymbolicLink(temp.toPath()))
    check(tools.isDirectory || tools.mkdir())
    check(!java.nio.file.Files.isSymbolicLink(tools.toPath()))
    val bash = File(tools, "bash")
    val path = bash.toPath()
    check(tools.list()?.all { it == "bash" } == true)
    if (java.nio.file.Files.isSymbolicLink(path) && java.nio.file.Files.readSymbolicLink(path) != binary.toPath()) {
        // APK updates can move nativeLibraryDir. Only replace our own stale symlink.
        java.nio.file.Files.delete(path)
    }
    if (!java.nio.file.Files.isSymbolicLink(path)) java.nio.file.Files.createSymbolicLink(path, binary.toPath())
    check(java.nio.file.Files.readSymbolicLink(path) == binary.toPath())
    check(java.nio.file.Files.isSameFile(path, binary.toPath()) && bash.canExecute())
    return bash
}
