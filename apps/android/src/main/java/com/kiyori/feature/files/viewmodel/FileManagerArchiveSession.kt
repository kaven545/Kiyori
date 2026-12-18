package com.kiyori.feature.files.viewmodel

import android.content.Context
import androidx.compose.runtime.*
import com.kiyori.data.preferences.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerArchiveLocation
import com.kiyori.runtime.tools.builtin.standard.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class FileManagerArchiveState(
    val location: FileManagerArchiveLocation,
    val entries: List<ManagedArchiveEntry> = emptyList(), val rows: List<FileItem> = emptyList(),
    val loading: Boolean = true, val error: String? = null, val needsPassword: Boolean = false,
    val password: String = "", val rememberPassword: Boolean = false, val fingerprint: String? = null,
) {
    val path get() = location.path
    val name get() = location.name
    val environment get() = location.environment
    val directory get() = location.directory
    val outputPath get() = location.outputLocation.path
    val outputEnvironment get() = location.outputLocation.environment
}

/** 每个窗格各有一个读取会话；位置/历史和可见投影仍由 FileManagerViewModel 管理。 */
internal class FileManagerArchiveSession(private val context: Context, private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val stateChanged: (FileManagerArchiveState?) -> Unit,
    private val navigate: (FileManagerArchiveLocation) -> Unit,
) {
    private var current by mutableStateOf<FileManagerArchiveState?>(null)
    var state: FileManagerArchiveState?
        get() = current
        private set(value) { current = value; stateChanged(value) }
    private var job: Job? = null
    private var generation by mutableLongStateOf(0L)
    // 请求代际需可观察：快速失败时 UI 可能看不到中间 loading，仍应允许再次弹出密码表单。
    val requestVersion: Long get() = generation
    // 仅保存当前会话的输入，历史位置与磁盘记录不包含密码。
    private val inputs = mutableMapOf<Pair<String, String?>, Pair<String, Boolean>>()
    // ARC-07: 记录因加密正文触发密码输入时的待打开条目，输入正确密码后直接恢复打开，不再仅重载目录。
    private var pendingEntryOpen: Pair<String, (String, String) -> Unit>? = null
    private val cacheRoot by lazy {
        val base = java.io.File(context.cacheDir, "archive-preview").apply { mkdirs() }.toPath().toRealPath()
        val current = base.resolve(previewProcessId)
        Files.list(base).use { children -> children.filter { it != current }.forEach { old ->
            Files.walk(old).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        } }
        Files.createDirectories(current)
    }

    fun open(location: FileManagerArchiveLocation, refresh: Boolean = false) {
        val old = state
        val sameSource = old != null && old.path == location.path && old.environment == location.environment
        val input = inputs[location.path to location.environment]
        job?.cancel(); val id = ++generation
        pendingEntryOpen = null
        val captured = if (sameSource) old.copy(location = location, loading = true, error = null, needsPassword = false)
            else FileManagerArchiveState(location, password = input?.first.orEmpty(), rememberPassword = input?.second ?: false)
        state = captured
        job = scope.launch {
            try {
                val loaded = withContext(dispatcher) {
                    val source = resolve(captured)
                    val fingerprint = inspectManagedTree(source).fingerprint
                    val entries = if (!refresh && sameSource && old.fingerprint == fingerprint) old.entries
                        else listArchiveLazyVault(source, captured) { ensureActive() }
                    check(inspectManagedTree(source).fingerprint == fingerprint) { "读取期间压缩包已经变化，请刷新后重试" }
                    require(location.directory.isEmpty() || entries.any { it.name.trimEnd('/') == location.directory && it.directory || it.name.startsWith("${location.directory}/") }) {
                        "归档内没有此目录，请返回上一级或刷新"
                    }
                    val rows = archiveDirectoryRows(entries, location.directory, "").map { entry ->
                        ensureActive()
                        FileItem(entry.name.substringAfterLast('/'), entry.directory, entry.size)
                    }
                    captured.copy(entries = entries, rows = rows, fingerprint = fingerprint, loading = false)
                }
                if (generation == id) state = loaded
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (generation == id) state = captured.copy(loading = false,
                entries = emptyList(), rows = emptyList(), fingerprint = null, error = safeError(error), needsPassword = error is ArchivePasswordException) }
        }
    }
    private fun resolve(s: FileManagerArchiveState): Path = Paths.get(StandardFileSystemTools(context)
        .resolveManagedContentPath(s.path, s.environment ?: "android"))
    private fun vaultPasswordsOrError(s: FileManagerArchiveState): Pair<List<String>, String?> = try {
        archivePasswordCandidates(ArchivePasswordVault(context).read(), s.name) to null
    } catch (error: Exception) {
        emptyList<String>() to "密码箱无法读取（原记录已保留），请手动输入密码"
    }
    // ARC-09: 普通归档不提前访问密码箱；仅当归档本身要求密码时再按需读取。
    private fun listArchiveLazyVault(source: Path, s: FileManagerArchiveState, active: () -> Unit): List<ManagedArchiveEntry> {
        if (s.password.isNotEmpty()) return listManagedArchive(source, listOf(s.password), active)
        return try {
            listManagedArchive(source, emptyList(), active)
        } catch (needPass: ArchivePasswordException) {
            val (vaultPasswords, vaultError) = vaultPasswordsOrError(s)
            if (vaultError != null) throw ArchivePasswordVaultFallbackException(vaultError)
            if (vaultPasswords.isEmpty()) throw needPass
            listManagedArchive(source, vaultPasswords, active)
        }
    }
    private fun extractEntryLazyVault(
        source: Path,
        destination: Path,
        s: FileManagerArchiveState,
        entryName: String,
        active: () -> Unit,
    ): Boolean {
        if (s.password.isNotEmpty()) {
            return extractManagedArchive(source, destination, listOf(s.password), false,
                { from, to -> Files.move(from, to) }, active, entryName, maxBytes = 256L * 1024 * 1024)
        }
        return try {
            extractManagedArchive(source, destination, emptyList(), false,
                { from, to -> Files.move(from, to) }, active, entryName, maxBytes = 256L * 1024 * 1024)
        } catch (needPass: ArchivePasswordException) {
            val (vaultPasswords, vaultError) = vaultPasswordsOrError(s)
            if (vaultError != null) throw ArchivePasswordVaultFallbackException(vaultError)
            if (vaultPasswords.isEmpty()) throw needPass
            extractManagedArchive(source, destination, vaultPasswords, false,
                { from, to -> Files.move(from, to) }, active, entryName, maxBytes = 256L * 1024 * 1024)
        }
    }
    fun load() {
        val currentState = state ?: return
        // ARC-05: 拒绝静默截断，超长密码显式报错。
        if (currentState.password.length > ArchivePasswordVault.MAX_PASSWORD_LENGTH) {
            state = currentState.copy(error = "密码长度不能超过 ${ArchivePasswordVault.MAX_PASSWORD_LENGTH} 个字符")
            return
        }
        // ARC-07: 若之前是点击加密条目触发密码输入，则直接恢复打开该条目。
        val pending = pendingEntryOpen
        if (pending != null && currentState.entries.isNotEmpty()) {
            openEntry(pending.first, pending.second)
            return
        }
        open(currentState.location, refresh = true)
    }
    fun clearPendingEntry() { pendingEntryOpen = null }
    fun password(value: String) {
        // ARC-05: 保留完整输入供校验，禁止静默截断为 1024 字符。
        state = state?.copy(password = value)
        state?.let { inputs[it.path to it.environment] = it.password to it.rememberPassword }
    }
    fun remember(value: Boolean) {
        state = state?.copy(rememberPassword = value)
        state?.let { inputs[it.path to it.environment] = it.password to it.rememberPassword }
    }
    fun close() { job?.cancel(); generation++; pendingEntryOpen = null; state = null }
    fun dispose() { close(); inputs.clear() }
    fun openEntry(name: String, openContent: (String, String) -> Unit) {
        val captured = state ?: return
        if (captured.loading) return
        if (captured.password.length > ArchivePasswordVault.MAX_PASSWORD_LENGTH) {
            state = captured.copy(error = "密码长度不能超过 ${ArchivePasswordVault.MAX_PASSWORD_LENGTH} 个字符")
            return
        }
        val fullName = listOf(captured.directory, name).filter { it.isNotEmpty() }.joinToString("/")
        val entry = captured.entries.firstOrNull { it.name == fullName && !it.directory } ?: return
        val isNestedArchive = entry.name.substringAfterLast('.').lowercase() in setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst", "tgz", "tbz2", "txz")
        // ARC-12: 提取前先校验嵌套深度上限，避免白白解压占用预览缓存。
        if (isNestedArchive && captured.location.depth >= 8) {
            state = captured.copy(error = "嵌套压缩包超过 8 层，请解压后继续浏览")
            return
        }
        job?.cancel(); val id = ++generation
        state = captured.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val (output, usedPassword) = withContext(dispatcher) { previewCacheMutex.withLock {
                    val source = resolve(captured)
                    check(inspectManagedTree(source).fingerprint == captured.fingerprint) { "压缩包已经变化，请刷新后重试" }
                    val cached = Files.walk(cacheRoot).use { paths -> paths.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
                        .mapToLong { Files.size(it) }.sum() }
                    require(cached + maxOf(entry.size, 256L * 1024 * 1024) <= 1024L * 1024 * 1024) { "预览缓存空间已达上限，请先解压到自选目录后打开，或重启应用释放旧副本" }
                    val directory = Files.createTempDirectory(cacheRoot, "entry-")
                    val destination = directory.resolve("content")
                    try {
                        val decrypted = extractEntryLazyVault(source, destination, captured, entry.name) { ensureActive() }
                        destination.resolve(entry.name) to decrypted
                    } catch (failure: Throwable) {
                        // ARC-12: 提取失败或取消时清理本次空/临时目录，不留下无用占用。
                        runCatching { Files.walk(directory).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) } }
                        throw failure
                    }
                } }
                if (id == generation) {
                    pendingEntryOpen = null
                    state = captured.copy(loading = false, needsPassword = false, error = null)
                    // ARC-08: 仅当本次读取实际使用并校验了手输密码时才记住密码。
                    if (captured.rememberPassword && captured.password.isNotEmpty() && usedPassword) {
                        try { withContext(dispatcher) { ArchivePasswordVault(context).remember(captured.name, captured.password) } }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { state = state?.copy(error = "文件已验证并打开，但密码未能保存；请在密码管理箱中重试") }
                    }
                    if (id != generation) return@launch
                    if (isNestedArchive) {
                        navigate(FileManagerArchiveLocation(output.toString(), name, null, parent = captured.location))
                    } else openContent(output.toString(), name)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == id) {
                    val isPassErr = error is ArchivePasswordException || error is ArchivePasswordVaultFallbackException
                    if (isPassErr) pendingEntryOpen = name to openContent
                    state = captured.copy(loading = false, error = safeError(error), needsPassword = isPassErr)
                }
            }
        }
    }
    private class ArchivePasswordVaultFallbackException(message: String) : IllegalStateException(message)
    private fun safeError(error: Exception): String = error.message ?: "无法读取压缩包，请检查格式、权限与文件完整性"
    companion object {
        private val previewProcessId = java.util.UUID.randomUUID().toString()
        // 两栏共享进程缓存配额；计量与提取必须串行，否则两个预览会同时越过上限。
        private val previewCacheMutex = Mutex()
    }
}

/** 生成隐含目录；由读取调度器执行，UI 和主线程不扫描整包。 */
internal fun archiveDirectoryRows(entries: List<ManagedArchiveEntry>, directory: String, query: String): List<ManagedArchiveEntry> {
    val prefix = if (directory.isEmpty()) "" else "$directory/"
    val result = linkedMapOf<String, ManagedArchiveEntry>()
    entries.forEach { entry ->
        if (entry.name.startsWith(prefix)) {
            val relative = entry.name.removePrefix(prefix)
            if (relative.isNotEmpty()) {
                val child = relative.substringBefore('/')
                val name = prefix + child
                val candidate = if ('/' in relative) ManagedArchiveEntry(name, true, 0) else entry
                if (name !in result || relative == child) result[name] = candidate
            }
        }
    }
    return result.values.filter { it.name.substringAfterLast('/').contains(query, true) }
        .sortedWith(compareByDescending<ManagedArchiveEntry> { it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}
