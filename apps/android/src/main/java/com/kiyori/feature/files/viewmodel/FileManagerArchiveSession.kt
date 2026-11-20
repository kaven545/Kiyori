package com.kiyori.feature.files.viewmodel

import android.content.Context
import androidx.compose.runtime.*
import com.kiyori.data.preferences.*
import com.kiyori.runtime.tools.builtin.standard.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.*

internal data class FileManagerArchiveState(val path: String, val name: String, val environment: String?,
    val entries: List<ManagedArchiveEntry> = emptyList(), val directory: String = "", val query: String = "",
    val loading: Boolean = true, val error: String? = null, val needsPassword: Boolean = false,
    val password: String = "", val rememberPassword: Boolean = false, val fingerprint: String? = null,
    val outputPath: String = path.substringBeforeLast('/'), val outputEnvironment: String? = environment)

/** 文件管理 ViewModel 持有唯一归档会话，UI 不负责读取、密码尝试或发布文件。 */
internal class FileManagerArchiveSession(private val context: Context, private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher, private val openContent: (String, String) -> Unit,
) {
    var state by mutableStateOf<FileManagerArchiveState?>(null); private set
    var vaultVisible by mutableStateOf(false)
    private var job: Job? = null
    private var generation = 0L
    private val parents = mutableListOf<FileManagerArchiveState>()
    // 条目副本可能仍由文档/播放器使用，关闭列表不删正在使用的副本；仅清理上次进程遗留缓存。
    private val cacheRoot by lazy {
        val base = java.io.File(context.cacheDir, "archive-preview").apply { mkdirs() }.toPath().toRealPath()
        val current = base.resolve(previewProcessId)
        // 不跟随链接，只清除前次进程的副本；本进程所有窗口共用一个目录，不能误删仍在播放的条目。
        Files.list(base).use { children -> children.filter { it != current }.forEach { old ->
            Files.walk(old).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        } }
        Files.createDirectories(current)
    }
    fun open(path: String, name: String, environment: String?, nested: Boolean = false) {
        val origin = state?.takeIf { nested }
        if (!nested) parents.clear()
        job?.cancel(); state = FileManagerArchiveState(path, name, environment,
            outputPath = origin?.outputPath ?: path.substringBeforeLast('/'),
            outputEnvironment = if (origin != null) origin.outputEnvironment else environment); load()
    }
    private fun resolve(s: FileManagerArchiveState): Path = Paths.get(StandardFileSystemTools(context)
        .resolveManagedContentPath(s.path, s.environment ?: "android"))
    private fun passwords(s: FileManagerArchiveState) = if (s.password.isNotEmpty()) listOf(s.password) else
        archivePasswordCandidates(ArchivePasswordVault(context).read(), s.name)
    fun load() {
        val captured = state ?: return
        job?.cancel(); val id = ++generation
        state = captured.copy(loading = true, error = null, needsPassword = false)
        job = scope.launch {
            try {
                val (entries, fingerprint) = withContext(dispatcher) {
                    val path = resolve(captured)
                    listManagedArchive(path, passwords(captured)) { ensureActive() } to inspectManagedTree(path).fingerprint
                }
                if (generation == id) state = state?.copy(entries = entries, fingerprint = fingerprint, loading = false)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (generation == id) state = captured.copy(loading = false,
                entries = emptyList(), fingerprint = null, error = safeError(error), needsPassword = error is ArchivePasswordException) }
        }
    }
    fun password(value: String) { state = state?.copy(password = value.take(1024)) }
    fun remember(value: Boolean) { state = state?.copy(rememberPassword = value) }
    fun query(value: String) { state = state?.copy(query = value) }
    fun enter(directory: String) { state = state?.copy(directory = directory, query = "", error = null) }
    fun back() {
        val s = state ?: return
        when { s.query.isNotEmpty() -> query(""); s.directory.isNotEmpty() -> enter(s.directory.substringBeforeLast('/', ""))
            parents.isNotEmpty() -> { job?.cancel(); generation++; state = parents.removeAt(parents.lastIndex) }
            else -> close() }
    }
    fun close() { job?.cancel(); generation++; state = null; parents.clear() }
    fun openEntry(entry: ManagedArchiveEntry) {
        val captured = state ?: return
        if (captured.loading) return
        if (entry.directory) { enter(entry.name); return }
        job?.cancel(); val id = ++generation
        state = captured.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val output = withContext(dispatcher) {
                    val source = resolve(captured)
                    check(inspectManagedTree(source).fingerprint == captured.fingerprint) { "压缩包已经变化，请关闭并重新打开" }
                    val cached = Files.walk(cacheRoot).use { paths -> paths.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
                        .mapToLong { Files.size(it) }.sum() }
                    require(cached + maxOf(entry.size, 256L * 1024 * 1024) <= 1024L * 1024 * 1024) { "预览缓存空间已达上限，请先解压到自选目录后打开，或重启应用释放旧副本" }
                    val directory = Files.createTempDirectory(cacheRoot, "entry-")
                    val destination = directory.resolve("content")
                    extractManagedArchive(source, destination, passwords(captured), false,
                        { from, to -> Files.move(from, to) }, { ensureActive() }, entry.name, maxBytes = 256L * 1024 * 1024)
                    destination.resolve(entry.name)
                }
                if (id == generation) {
                    state = captured.copy(loading = false, needsPassword = false)
                    if (captured.rememberPassword && captured.password.isNotEmpty()) {
                        try { withContext(dispatcher) { ArchivePasswordVault(context).remember(captured.name, captured.password) } }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { state = state?.copy(error = "文件已验证并打开，但密码未能保存；请在密码管理箱中重试") }
                    }
                    if (id != generation) return@launch
                    if (entry.name.substringAfterLast('.').lowercase() in setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst", "tgz", "tbz2", "txz")) {
                        require(parents.size < 8) { "嵌套压缩包超过 8 层，请解压后继续浏览" }
                        parents += captured.copy(loading = false)
                        open(output.toString(), entry.name.substringAfterLast('/'), null, nested = true)
                    } else openContent(output.toString(), entry.name.substringAfterLast('/'))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (generation == id) state = captured.copy(loading = false,
                error = safeError(error), needsPassword = error is ArchivePasswordException) }
        }
    }
    private fun safeError(error: Exception): String = when (error) {
        is ArchivePasswordException -> error.message.orEmpty()
        else -> "${error.message ?: "无法读取压缩包，请检查格式、权限与文件完整性"}"
    }
    companion object { private val previewProcessId = java.util.UUID.randomUUID().toString() }
}
