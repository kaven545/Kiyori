package com.kiyori.data.anima

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import com.kiyori.runtime.anima.AnimaModelTransferService
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.util.HttpMultiPartDownloader
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

internal data class AnimaModelRow(val catalog: AnimaCatalogEntry, val installed: Boolean, val damaged: Boolean = false,
    val supportedSteps: List<Int> = listOf(8, 12), val pendingBytes: Long = 0, val pendingDamaged: Boolean = false)
internal data class AnimaModelLibraryState(
    val models: List<AnimaModelRow> = AnimaModelCatalog.entries.map { AnimaModelRow(it, false) },
    val operation: String? = null,
    val completedBytes: Long = 0,
    val totalBytes: Long = 0,
    val errorCode: String? = null,
    val cancellable: Boolean = false,
)

internal data class AnimaModelSettings(
    val downloadSource: String = AnimaDownloadSource.DEFAULT,
    val selectedModelId: String = AnimaModelCatalog.harem1mp.id,
)

/** 主进程唯一模型库 owner；页面只发命令和观察状态，不随重组重复下载。 */
internal class AnimaModelRepository private constructor(context: Context) {
    private val app = context.applicationContext
    private val preferences = app.getSharedPreferences("anima_models", Context.MODE_PRIVATE)
    private val mutableSettings = MutableStateFlow(AnimaModelSettings(
        downloadSource = preferences.getString("download_source", null)?.let(AnimaDownloadSource::normalize)
            ?: AnimaDownloadSource.DEFAULT,
        selectedModelId = preferences.getString("selected_model", null)
            ?.takeIf { id -> AnimaModelCatalog.entries.any { it.id == id } } ?: AnimaModelCatalog.harem1mp.id,
    ))
    val settings: StateFlow<AnimaModelSettings> = mutableSettings.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store = AnimaModelStore(KiyoriPaths.animaModelsDir(app))
    private val transferRoot = KiyoriPaths.animaTransfersDir(app)
    private val mutableState = MutableStateFlow(AnimaModelLibraryState())
    val state: StateFlow<AnimaModelLibraryState> = mutableState.asStateFlow()
    private var active: AtomicBoolean? = null
    private var transferSession: AnimaModelTransferSession? = null
    private val ready = CompletableDeferred<Unit>()

    init {
        operate("恢复模型库", cancellable = false, finished = { ready.complete(Unit) }) { _ ->
            store.recoverInterruptedTransactions()
            // 仅清理本 owner 私有目录内自己命名的传输文件；不触碰用户选择的原始文档。
            transferRoot.listFiles().orEmpty().filter { it.name.matches(Regex("transfer-[a-f0-9-]+\\.zip")) }
                .forEach { require(it.canonicalFile.parentFile == transferRoot.canonicalFile && !java.nio.file.Files.isSymbolicLink(it.toPath()))
                    require(it.delete()) { "ANIMA_TRANSFER_CLEANUP_FAILED" } }
        }
    }

    fun importArchive(uri: Uri, modelId: String) = afterRecovery { transfer("导入模型", modelId,
        validate = { require(uri.scheme == "content") { "ANIMA_IMPORT_DOCUMENT_REQUIRED" } }) { catalog, destination, cancel, progress ->
        app.contentResolver.openInputStream(uri).use { input ->
            require(input != null) { "ANIMA_IMPORT_UNREADABLE" }
            destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                var count = 0L
                while (true) {
                    checkCancelled(cancel)
                    val size = input.read(buffer)
                    if (size < 0) break
                    count += size
                    require(count <= catalog.archiveBytes) { "ANIMA_ARCHIVE_TOO_LARGE" }
                    output.write(buffer, 0, size)
                    progress(count, catalog.archiveBytes)
                }
            }
        }
    } }

    fun downloadArchive(address: String, modelId: String) = afterRecovery { transfer("下载模型", modelId,
        validate = { downloadUri(address) }) { catalog, destination, cancel, progress ->
        val uri = downloadUri(address)
        val connectionFactory = KiyoriNetworkProxyManager.getInstance(app).connectionFactoryBlocking(KiyoriNetworkModule.DOWNLOADS)
        val metadata = HttpMultiPartDownloader.probeDownload(uri.toASCIIString(), connectionFactory = connectionFactory)
        checkCancelled(cancel)
        // 已知长度不匹配时先停止，避免镜像指向错误大文件后才在安装阶段失败。
        // 未声明长度的流继续遵守逐块上限与最终 SHA-256 校验。
        require(metadata.contentLength < 0 || metadata.contentLength == catalog.archiveBytes) { "ANIMA_ARCHIVE_SIZE_MISMATCH" }
        var count = 0L
        HttpMultiPartDownloader.downloadSegment(
            url = uri.toASCIIString(), dest = destination,
            connectionFactory = connectionFactory,
            isCancelled = { cancel.get() },
            onChunk = { bytes ->
                count += bytes
                require(count <= catalog.archiveBytes) { "ANIMA_ARCHIVE_TOO_LARGE" }
                progress(count.coerceAtLeast(0), catalog.archiveBytes)
            },
        )
    } }

    fun delete(id: String) = afterRecovery { operate("删除模型") { cancel -> checkCancelled(cancel); store.delete(id) } }

    fun deletePending(id: String) = afterRecovery { operate("清理未完成下载") { cancel ->
        checkCancelled(cancel); store.deletePending(id)
    } }

    @Synchronized fun selectModel(id: String) {
        require(AnimaModelCatalog.entries.any { it.id == id }) { "ANIMA_UNKNOWN_MODEL" }
        require(active == null) { "ANIMA_MODEL_BUSY" }
        preferences.edit().putString("selected_model", id).apply()
        mutableSettings.value = mutableSettings.value.copy(selectedModelId = id)
    }

    @Synchronized fun saveDownloadSource(address: String) {
        val normalized = AnimaDownloadSource.normalize(address)
        preferences.edit().putString("download_source", normalized).apply()
        mutableSettings.value = mutableSettings.value.copy(downloadSource = normalized)
    }

    fun downloadSelected(modelId: String) {
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == modelId }
        if (catalog == null) {
            synchronized(this) { mutableState.value = mutableState.value.copy(errorCode = "ANIMA_MODEL_UNKNOWN") }
            return
        }
        val source = settings.value.downloadSource
        if (catalog.directorySource) {
            afterRecovery { downloadDirectory(catalog, source) }
            return
        }
        // 参考源没有本工程的归档，不发出注定 404 的多 GB 下载，更不伪装为兼容模型。
        if (AnimaDownloadSource.isReferenceDirectory(source)) {
            synchronized(this) { mutableState.value = mutableState.value.copy(errorCode = "ANIMA_SOURCE_FORMAT_UNSUPPORTED") }
            return
        }
        downloadArchive(AnimaDownloadSource.archiveUrl(source, catalog), modelId)
    }

    private fun downloadDirectory(catalog: AnimaCatalogEntry, source: String) = operate("下载并安装模型") { cancel ->
        val installed = store.inspect(catalog.id)
        val manifest = app.assets.open(AnimaHaremManifest.ASSET).use { AnimaModelManifest.parse(it.readBytes(), catalog) }
        val complete = app.assets.open(AnimaHaremManifest.EXTRA_ASSET).use { AnimaModelManifest.parse(it.readBytes(), catalog) }
        // 先检查APK配套资源存在且保持gzip格式，不能下载数GB后才发现打包处理改变了资源。
        manifest.files.mapNotNull { it.bundledAsset }.forEach { asset ->
            app.assets.open(asset).use { require(it.read() == 0x1f && it.read() == 0x8b) { "ANIMA_BUNDLED_ASSET_INVALID" } }
        }
        if (installed == null) {
            val baseBytes = manifest.totalBytes - store.pendingBytes(catalog.id)
            require(transferRoot.usableSpace >= baseBytes + AnimaHaremManifest.EXTRA_BYTES + 512L * 1024 * 1024) {
                "ANIMA_INSTALL_SPACE_REQUIRED"
            }
        } else {
            if (installed.manifest.json.contentEquals(complete.json)) return@operate
            require(installed.manifest.json.contentEquals(manifest.json)) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
            AnimaModelStore.requireExtraStepSpace(installed.directory, complete.files.drop(manifest.files.size),
                installed.directory.usableSpace, cancelled = { cancel.get() })
        }
        withForegroundTransfer(cancel) {
            // 保持既有下载事务的34文件身份，不能直接换扩展清单而破坏断点续传。
            // 基础模型原子发布后才追加配方；取消/失败仍保留已安装的8/12步。
            if (installed == null) store.installDirectory(manifest, cancelled = { cancel.get() },
                progress = throttledProgress(), receive = directoryReceiver(source, cancel))
            checkCancelled(cancel)
            mutableState.value = mutableState.value.copy(operation = "补全 6 / 10 步配方", completedBytes = 0,
                totalBytes = AnimaHaremManifest.EXTRA_BYTES)
            store.installExtraSteps(complete, cancelled = { cancel.get() }, progress = throttledProgress(),
                receive = directoryReceiver(source, cancel))
        }
    }

    fun installExtraSteps() = afterRecovery { operate("安装额外采样步数") { cancel ->
        val manifest = app.assets.open(AnimaHaremManifest.EXTRA_ASSET).use {
            AnimaModelManifest.parse(it.readBytes(), AnimaModelCatalog.harem1mp)
        }
        withForegroundTransfer(cancel) {
            store.installExtraSteps(manifest, cancelled = { cancel.get() }, progress = throttledProgress(),
                receive = directoryReceiver(settings.value.downloadSource, cancel))
        }
    } }

    private fun directoryReceiver(source: String, cancel: AtomicBoolean): (AnimaModelFile, File, Long, (Long) -> Unit) -> Unit {
        val connectionFactory = KiyoriNetworkProxyManager.getInstance(app).connectionFactoryBlocking(KiyoriNetworkModule.DOWNLOADS)
        return { record, output, offset, progress ->
                checkCancelled(cancel)
                val bundled = record.bundledAsset
                if (bundled != null) {
                    GZIPInputStream(app.assets.open(bundled)).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var skipped = 0L
                        while (skipped < offset) {
                            checkCancelled(cancel)
                            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), offset - skipped).toInt())
                            require(count > 0) { "ANIMA_BUNDLED_ASSET_INVALID" }
                            skipped += count
                        }
                        var count = offset
                        java.io.FileOutputStream(output, offset > 0).buffered().use { target ->
                            while (true) {
                                checkCancelled(cancel)
                                val bytes = input.read(buffer)
                                if (bytes < 0) break
                                count += bytes
                                require(count <= record.bytes) { "ANIMA_MODEL_FILE_TOO_LARGE" }
                                target.write(buffer, 0, bytes)
                                progress(count)
                            }
                        }
                    }
                } else {
                    val uri = downloadUri(AnimaDownloadSource.directoryFileUrl(source, record.path))
                    val metadata = HttpMultiPartDownloader.probeDownload(uri.toASCIIString(), connectionFactory = connectionFactory)
                    checkCancelled(cancel)
                    require(metadata.contentLength < 0 || metadata.contentLength == record.bytes) { "ANIMA_MODEL_FILE_SIZE_MISMATCH" }
                    var count = offset
                    HttpMultiPartDownloader.downloadSegment(
                        url = uri.toASCIIString(), dest = output, connectionFactory = connectionFactory,
                        startInclusive = offset, endInclusive = if (offset > 0) record.bytes - 1 else null,
                        append = offset > 0, isCancelled = { cancel.get() },
                        onChunk = { bytes -> count += bytes; progress(count) },
                    )
                }
        }
    }

    @Synchronized fun cancel() { if (mutableState.value.cancellable) {
        active?.set(true)
        transferSession?.cancel()
    } }

    @Synchronized internal fun foregroundTransfer(id: String): AnimaModelTransferSession? =
        transferSession?.takeIf { it.id == id && !it.finished.isCompleted }

    private fun afterRecovery(action: () -> Unit) {
        // SAF 回执可早于重建后的恢复完成。命令和目标身份由本 owner 保留，不能静默丢弃。
        if (ready.isCompleted) action() else scope.launch { ready.await(); action() }
    }

    private fun transfer(label: String, modelId: String, validate: () -> Unit,
        copy: (AnimaCatalogEntry, File, AtomicBoolean, (Long, Long) -> Unit) -> Unit) = operate(label) { cancel ->
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == modelId }
            ?: throw IllegalArgumentException("ANIMA_MODEL_UNKNOWN")
        require(!catalog.directorySource) { "ANIMA_DIRECTORY_MODEL_REQUIRED" }
        require(store.inspect(catalog.id) == null) { "ANIMA_MODEL_ALREADY_INSTALLED" }
        validate()
        // 归档与解包事务同时存在；先为两者留足空间，避免下载数 GB 后才发现不能安装。
        require(transferRoot.usableSpace >= catalog.archiveBytes * 2 + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
        val file = File(transferRoot, "transfer-${UUID.randomUUID()}.zip")
        try {
            withForegroundTransfer(cancel) {
                copy(catalog, file, cancel, throttledProgress())
                checkCancelled(cancel)
                AnimaDiagnostics.record("phase", label, catalog.id,
                    done = mutableState.value.completedBytes, total = mutableState.value.totalBytes)
                mutableState.value = mutableState.value.copy(operation = "校验并安装模型", completedBytes = 0, totalBytes = 0)
                store.install(file, catalog, cancelled = { cancel.get() }, progress = throttledProgress())
            }
        } finally {
            require(!file.exists() || file.delete()) { "ANIMA_TRANSFER_CLEANUP_FAILED" }
        }
    }

    private fun withForegroundTransfer(cancel: AtomicBoolean, action: () -> Unit) {
        checkCancelled(cancel)
        val session = AnimaModelTransferSession(cancel)
        synchronized(this) { transferSession = session }
        try {
            try {
                ContextCompat.startForegroundService(app, Intent(app, AnimaModelTransferService::class.java)
                    .setAction(AnimaModelTransferService.START).putExtra(AnimaModelTransferService.ID, session.id))
            } catch (failure: Exception) {
                session.abort("ANIMA_TRANSFER_FOREGROUND_FAILED")
                throw IllegalStateException("ANIMA_TRANSFER_FOREGROUND_FAILED", failure)
            }
            // 先确认通知和前台类型已建立，再打开数 GB 的输入；禁止失败后静默继续后台传输。
            try { runBlocking { withTimeout(10_000) { session.foregroundReady.await() } } }
            catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
                session.abort("ANIMA_TRANSFER_FOREGROUND_FAILED")
                throw IllegalStateException("ANIMA_TRANSFER_FOREGROUND_FAILED", failure)
            }
            checkCancelled(cancel)
            action()
        } catch (failure: Exception) {
            session.failureCode?.let { throw IllegalStateException(it, failure) }
            throw failure
        } finally {
            synchronized(this) { if (transferSession === session) transferSession = null }
            session.finished.complete(Unit)
        }
    }

    @Synchronized private fun operate(label: String, cancellable: Boolean = true,
        finished: () -> Unit = {}, action: (AtomicBoolean) -> Unit) {
        if (active != null) {
            mutableState.value = mutableState.value.copy(errorCode = "ANIMA_MODEL_BUSY")
            KiyoriLogger.w("AnimaModelRepository", "Rejected overlapping model operation")
            return
        }
        val cancel = AtomicBoolean(false)
        active = cancel
        mutableState.value = mutableState.value.copy(operation = label, completedBytes = 0, totalBytes = 0,
            errorCode = null, cancellable = cancellable)
        scope.launch {
            var error: String? = null
            try {
                AnimaDiagnostics.record("transfer_start", label)
                action(cancel)
            } catch (failure: Exception) {
                // URI、镜像查询参数和私有路径不进入页面或日志。
                error = if (failure.message?.matches(Regex("ANIMA_TRANSFER_[A-Z0-9_]+")) == true) failure.message
                    else if (cancel.get() || failure is CancellationException || failure is InterruptedException) "ANIMA_OPERATION_CANCELLED"
                    else failure.message?.takeIf(AnimaFailure.codePattern::matches) ?: "ANIMA_MODEL_OPERATION_FAILED"
                AnimaDiagnostics.record("failure", mutableState.value.operation ?: label, done = mutableState.value.completedBytes,
                    total = mutableState.value.totalBytes, failure = AnimaFailure.classify(failure, label).copy(code = requireNotNull(error)))
                KiyoriLogger.w("AnimaModelRepository", "$label: $error (${failure.javaClass.simpleName})")
            } finally {
                val completed = mutableState.value.completedBytes
                val total = mutableState.value.totalBytes
                val rows = AnimaModelCatalog.entries.map { catalog ->
                    val row = try {
                        val installed = store.inspect(catalog.id)
                        AnimaModelRow(catalog, installed != null, supportedSteps = installed?.manifest?.supportedSteps ?: listOf(8, 12))
                    }
                    catch (_: Exception) { AnimaModelRow(catalog, installed = true, damaged = true) }
                    if (catalog.directorySource) try { row.copy(pendingBytes = store.pendingBytes(catalog.id)) }
                    catch (failure: Exception) {
                        AnimaDiagnostics.recordFailure("读取下载缓存", "ANIMA_DIRECTORY_PART_INVALID", failure)
                        row.copy(pendingDamaged = true)
                    } else row
                }
                synchronized(this@AnimaModelRepository) {
                    active = null
                    mutableState.value = AnimaModelLibraryState(models = rows, errorCode = error ?: mutableState.value.errorCode)
                    finished()
                }
                if (error == null) AnimaDiagnostics.record("transfer_complete", label, done = completed, total = total)
            }
        }
    }

    private fun throttledProgress(): (Long, Long) -> Unit {
        var last = 0L
        return { done, total ->
            val now = System.nanoTime()
            if (now - last >= 100_000_000L || done == total) {
                last = now
                mutableState.value = mutableState.value.copy(completedBytes = done, totalBytes = total)
            }
        }
    }

    companion object {
        @Volatile private var instance: AnimaModelRepository? = null
        fun get(context: Context): AnimaModelRepository = instance ?: synchronized(this) {
            instance ?: AnimaModelRepository(context).also { instance = it }
        }
        private fun checkCancelled(cancel: AtomicBoolean) {
            if (cancel.get() || Thread.currentThread().isInterrupted) throw CancellationException("ANIMA_OPERATION_CANCELLED")
        }
        private fun downloadUri(address: String): URI {
            val uri = try { URI(address.trim()) } catch (failure: java.net.URISyntaxException) {
                throw IllegalArgumentException("ANIMA_DOWNLOAD_HTTPS_REQUIRED", failure)
            }
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawFragment == null) {
                "ANIMA_DOWNLOAD_HTTPS_REQUIRED"
            }
            return uri
        }
    }
}
