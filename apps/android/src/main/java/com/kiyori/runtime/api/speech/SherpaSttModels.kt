package com.kiyori.runtime.api.speech

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.logging.KiyoriLogger
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** 单个 Sherpa NCNN 语音模型文件的固定校验清单。 */
data class SherpaSttModelFileSpec(
    val name: String,
    val bytes: Long,
    val sha256: String,
)

/** 用户显式选择的模型下载来源；不做静默回退切换。 */
enum class SherpaSttModelSource(
    val displayName: String,
    val baseUrl: String,
) {
    HF_MIRROR(
        displayName = "HF-Mirror 国内镜像",
        baseUrl = "https://hf-mirror.com/csukuangfj/sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13/resolve/main",
    ),
    HUGGING_FACE(
        displayName = "HuggingFace 官方源",
        baseUrl = "https://huggingface.co/csukuangfj/sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13/resolve/main",
    ),
}

enum class SherpaSttModelPhase {
    NOT_INSTALLED,
    DOWNLOADING,
    VERIFYING,
    IMPORTING,
    READY,
    ERROR,
}

data class SherpaSttModelState(
    val phase: SherpaSttModelPhase = SherpaSttModelPhase.NOT_INSTALLED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = SherpaSttModels.TOTAL_BYTES,
    val resumableBytes: Long = 0L,
    val currentFileName: String? = null,
    val selectedSource: SherpaSttModelSource = SherpaSttModelSource.HF_MIRROR,
    val errorMessage: String? = null,
    val inUseCount: Int = 0,
) {
    val isReady: Boolean get() = phase == SherpaSttModelPhase.READY
    val isBusy: Boolean
        get() = phase == SherpaSttModelPhase.DOWNLOADING ||
            phase == SherpaSttModelPhase.VERIFYING ||
            phase == SherpaSttModelPhase.IMPORTING
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * 本地 Sherpa NCNN 流式语音模型的唯一按需交付与生命周期所有者：
 * - 负责固定清单校验、Range 断点续传、SHA-256 逐文件验证、原子安装、离线包导入、空间回收与运行租约；
 * - 已有用户磁盘中已解包的完整模型会直接识别为 READY，无需重复下载；
 * - 绝不静默切换到任何云端 STT 服务。
 */
object SherpaSttModels {
    private const val TAG = "SherpaSttModels"
    const val MODEL_DIR_NAME = "sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13"
    const val MODEL_DISPLAY_NAME = "Sherpa NCNN 中英双语流式模型 (Zipformer)"
    const val ASSET_MODEL_DIR = "models/$MODEL_DIR_NAME"
    const val ERROR_CODE_MODEL_NOT_INSTALLED = -1001
    const val MODEL_NOT_INSTALLED_MESSAGE =
        "本地 Sherpa NCNN 语音模型尚未下载（约 134.8 MiB），请先在「语音转文字」页面或设置中下载或导入离线模型。"

    val FILES: List<SherpaSttModelFileSpec> = listOf(
        SherpaSttModelFileSpec(
            name = "decoder_jit_trace-pnnx.ncnn.param",
            bytes = 439L,
            sha256 = "cb88f5894978fd3e85369d2f8ea55621809fceb2b5158243fb0cd025eb4f1aaf",
        ),
        SherpaSttModelFileSpec(
            name = "joiner_jit_trace-pnnx.ncnn.param",
            bytes = 490L,
            sha256 = "46c339f3869136c2f6d9d9d6983a6cbc2bfbcd0e3dab0f76ae25e9477f00a360",
        ),
        SherpaSttModelFileSpec(
            name = "tokens.txt",
            bytes = 56_317L,
            sha256 = "a8e0e4ec53810e433789b54a5c0134a7eaa2ffca595a6334d54c00da858841d3",
        ),
        SherpaSttModelFileSpec(
            name = "encoder_jit_trace-pnnx.ncnn.param",
            bytes = 161_888L,
            sha256 = "97ad0954fb2cb4730f87a7eb66401b024f756752ece246e4b2063f870ebf3e18",
        ),
        SherpaSttModelFileSpec(
            name = "decoder_jit_trace-pnnx.ncnn.bin",
            bytes = 6_412_296L,
            sha256 = "dc4df2d8e1ddee1b90ac72a2de982eb1d320ee6c9a70e1dee4d23d9acfc8b978",
        ),
        SherpaSttModelFileSpec(
            name = "joiner_jit_trace-pnnx.ncnn.bin",
            bytes = 7_350_724L,
            sha256 = "0e6c4370017394de5d74128756233d2e4451209e63ac2abd525da3b089e8bee1",
        ),
        SherpaSttModelFileSpec(
            name = "encoder_jit_trace-pnnx.ncnn.bin",
            bytes = 127_364_056L,
            sha256 = "4ed65f05b78c0106d3d176018ab01e26a15c200604490d3d49b08cc75a122dd0",
        ),
    )

    val FILES_BY_NAME: Map<String, SherpaSttModelFileSpec> = FILES.associateBy { it.name }
    val TOTAL_BYTES: Long = FILES.sumOf { it.bytes }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transferMutex = Mutex()
    private val activeLeases = AtomicInteger(0)
    private var activeTask: Job? = null
    private val leaseLock = Any()

    private val _state = MutableStateFlow(SherpaSttModelState())
    val state: StateFlow<SherpaSttModelState> = _state.asStateFlow()

    fun modelDirectory(context: Context): File =
        File(KiyoriPaths.sherpaNcnnModelsDir(context), MODEL_DIR_NAME)

    internal fun stagingDirectory(targetDir: File): File =
        File(targetDir.parentFile ?: targetDir, ".$MODEL_DIR_NAME.staging")

    /** 检查模型目录是否已完整就绪（供已有用户无缝识别，无需重复下载）。 */
    fun isInstalled(modelDir: File): Boolean =
        modelDir.isDirectory && FILES.all { spec ->
            val file = File(modelDir, spec.name)
            file.isFile && file.length() == spec.bytes
        }

    fun isInstalled(context: Context): Boolean = isInstalled(modelDirectory(context))

    /** 若模型已安装则返回目录；否则返回 null（不触发网络请求）。 */
    fun resolveReadyModelDir(context: Context): File? {
        val dir = modelDirectory(context)
        return dir.takeIf(::isInstalled)
    }

    /** 检查 APK 内是否仍携带预置模型资源（兼容离线定制构建）。 */
    fun hasBundledAssets(context: Context): Boolean =
        runCatching {
            val entries = context.assets.list(ASSET_MODEL_DIR)?.toSet().orEmpty()
            FILES.all { it.name in entries }
        }.getOrDefault(false)

    /** 刷新模型安装状态与可续传字节数。 */
    fun refreshStatus(context: Context) = refreshStatus(context, afterCancellation = false)

    private fun refreshStatus(context: Context, afterCancellation: Boolean) {
        val previous = _state.value
        val dir = modelDirectory(context)
        val ready = isInstalled(dir)
        val partial = computeResumableBytes(stagingDirectory(dir))
        _state.update { current ->
            if (!afterCancellation && (current.isBusy || current.phase != previous.phase)) return@update current
            current.copy(
                phase = if (ready) SherpaSttModelPhase.READY else SherpaSttModelPhase.NOT_INSTALLED,
                downloadedBytes = if (ready) TOTAL_BYTES else partial,
                resumableBytes = if (ready) 0L else partial,
                currentFileName = null,
                errorMessage = if (ready) null else current.errorMessage,
                inUseCount = activeLeases.get(),
            )
        }
    }

    fun selectSource(source: SherpaSttModelSource) {
        _state.update { it.copy(selectedSource = source) }
    }

    fun dismissError() {
        _state.update { current ->
            if (current.phase == SherpaSttModelPhase.ERROR) {
                current.copy(phase = SherpaSttModelPhase.NOT_INSTALLED, errorMessage = null)
            } else {
                current.copy(errorMessage = null)
            }
        }
    }

    /** 语音识别期间持有租约，防止用户同时删除正在被原生引擎映射的模型文件。 */
    fun acquireLease(): Closeable = synchronized(leaseLock) {
        val count = activeLeases.incrementAndGet()
        _state.update { it.copy(inUseCount = count) }
        var closed = false
        Closeable {
            synchronized(leaseLock) {
                if (!closed) {
                    closed = true
                    val next = activeLeases.decrementAndGet().coerceAtLeast(0)
                    _state.update { it.copy(inUseCount = next) }
                }
            }
        }
    }

    /** Register before dispatch. Cancellation retains ownership until cleanup has finished. */
    @Synchronized
    private fun startTransfer(
        context: Context,
        phase: SherpaSttModelPhase,
        transfer: suspend () -> Unit,
    ) {
        if (activeTask?.isCompleted == false || state.value.isReady || state.value.isBusy) return
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                _state.update { it.copy(phase = phase, errorMessage = null, currentFileName = null) }
                transfer()
            } catch (cancelled: CancellationException) {
                // A regular refresh ignores busy phases. This is the only worker allowed to finish its own phase.
                refreshStatus(context, afterCancellation = true)
                throw cancelled
            } catch (error: Exception) {
                KiyoriLogger.i(TAG, "Model preparation failed: ${error.javaClass.simpleName}")
                _state.update { it.copy(phase = SherpaSttModelPhase.ERROR, errorMessage = "模型准备失败，请检查存储空间后重试。") }
            }
        }
        activeTask = task
        task.start()
    }

    fun startDownload(
        context: Context,
        source: SherpaSttModelSource = _state.value.selectedSource,
    ) {
        val app = context.applicationContext
        startTransfer(app, SherpaSttModelPhase.DOWNLOADING) {
            val factory = KiyoriNetworkProxyManager.getInstance(app)
                .connectionFactoryBlocking(KiyoriNetworkModule.DOWNLOADS)
            currentCoroutineContext().ensureActive()
            downloadInternal(modelDirectory(app), source, factory)
        }
    }

    @Synchronized
    fun cancelActiveTask(@Suppress("UNUSED_PARAMETER") context: Context) {
        activeTask?.cancel()
    }

    fun startOfflineImport(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        startTransfer(app, SherpaSttModelPhase.IMPORTING) {
            importFromUrisInternal(app, uris)
        }
    }

    suspend fun deleteInstalledModel(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        transferMutex.withLock {
            synchronized(leaseLock) {
                runCatching {
                    check(activeLeases.get() == 0 && state.value.isReady)
                    val dir = modelDirectory(context.applicationContext)
                    val names = FILES.map { it.name }
                    deleteSherpaFiles(stagingDirectory(dir), names, includeParts = true)
                    deleteSherpaFiles(dir, names, includeParts = false)
                }.also { refreshStatus(context) }
            }
        }
    }

    internal suspend fun downloadInternal(
        targetDir: File,
        source: SherpaSttModelSource,
        connectionFactory: (URL) -> URLConnection,
    ): Boolean = transferMutex.withLock {
        if (isInstalled(targetDir)) {
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.READY,
                    downloadedBytes = TOTAL_BYTES,
                    resumableBytes = 0L,
                    currentFileName = null,
                    errorMessage = null,
                )
            }
            return@withLock true
        }
        val staging = stagingDirectory(targetDir)
        try {
            if (!staging.isDirectory && !staging.mkdirs()) {
                throw IOException("无法创建模型暂存目录：${staging.absolutePath}")
            }
            ensureFreeSpace(staging, TOTAL_BYTES + 32L * 1024L * 1024L)
            val initialCompleted = computeResumableBytes(staging)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.DOWNLOADING,
                    selectedSource = source,
                    downloadedBytes = initialCompleted,
                    resumableBytes = initialCompleted,
                    currentFileName = null,
                    errorMessage = null,
                )
            }

            var verifiedPrefixBytes = 0L
            for (spec in FILES) {
                currentCoroutineContext().ensureActive()
                val stagedFile = File(staging, spec.name)
                if (stagedFile.isFile && stagedFile.length() == spec.bytes && sha256Of(stagedFile) == spec.sha256) {
                    verifiedPrefixBytes += spec.bytes
                    _state.update {
                        it.copy(
                            phase = SherpaSttModelPhase.DOWNLOADING,
                            downloadedBytes = verifiedPrefixBytes,
                            currentFileName = spec.name,
                        )
                    }
                    continue
                }
                val partFile = File(staging, "${spec.name}.part")
                if (partFile.length() > spec.bytes) {
                    partFile.delete()
                }
                _state.update { it.copy(phase = SherpaSttModelPhase.DOWNLOADING, currentFileName = spec.name) }
                downloadSingleFile(
                    url = URL("${source.baseUrl}/${spec.name}"),
                    spec = spec,
                    partFile = partFile,
                    connectionFactory = connectionFactory,
                ) { fileReceived ->
                    _state.update {
                        it.copy(
                            downloadedBytes = (verifiedPrefixBytes + fileReceived).coerceAtMost(TOTAL_BYTES),
                            currentFileName = spec.name,
                        )
                    }
                }
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(phase = SherpaSttModelPhase.VERIFYING, currentFileName = spec.name) }
                val actualHash = sha256Of(partFile)
                if (partFile.length() != spec.bytes || actualHash != spec.sha256) {
                    partFile.delete()
                    throw IOException("模型文件 ${spec.name} SHA-256 校验失败，已清理损坏片段，请重试。")
                }
                atomicMove(partFile, stagedFile)
                verifiedPrefixBytes += spec.bytes
                _state.update { it.copy(downloadedBytes = verifiedPrefixBytes) }
            }

            currentCoroutineContext().ensureActive()
            publishVerifiedStagingDir(staging, targetDir)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.READY,
                    downloadedBytes = TOTAL_BYTES,
                    resumableBytes = 0L,
                    currentFileName = null,
                    errorMessage = null,
                )
            }
            KiyoriLogger.i(TAG, "Sherpa NCNN 模型按需下载并校验完成 (${source.name})")
            true
        } catch (cancelled: CancellationException) {
            val partial = computeResumableBytes(staging)
            _state.update {
                it.copy(
                    phase = if (isInstalled(targetDir)) SherpaSttModelPhase.READY else SherpaSttModelPhase.NOT_INSTALLED,
                    downloadedBytes = partial,
                    resumableBytes = partial,
                    currentFileName = null,
                )
            }
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.i(TAG, "Model download failed: ${error.javaClass.simpleName}")
            val partial = computeResumableBytes(staging)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.ERROR,
                    downloadedBytes = partial,
                    resumableBytes = partial,
                    currentFileName = null,
                    errorMessage = "模型下载失败，请检查网络或尝试切换镜像源。",
                )
            }
            false
        }
    }

    private suspend fun downloadSingleFile(
        url: URL,
        spec: SherpaSttModelFileSpec,
        partFile: File,
        connectionFactory: (URL) -> URLConnection,
        onProgress: (Long) -> Unit,
    ) {
        val existingOffset = partFile.length().takeIf { it in 0L until spec.bytes } ?: 0L
        if (partFile.length() == spec.bytes) {
            onProgress(spec.bytes)
            return
        }
        val connection = connectionFactory(url) as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (existingOffset > 0L) {
                connection.setRequestProperty("Range", "bytes=$existingOffset-")
            }
            val code = connection.responseCode
            val resumeAccepted = existingOffset > 0L && code == HttpURLConnection.HTTP_PARTIAL
            if (code != HttpURLConnection.HTTP_OK && !resumeAccepted) {
                throw IOException("模型服务器返回 HTTP $code（${spec.name}）")
            }
            val append = resumeAccepted
            var written = if (append) existingOffset else 0L
            if (!append && partFile.exists()) {
                partFile.delete()
            }
            onProgress(written)

            connection.inputStream.use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var lastReportBytes = written
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > spec.bytes) {
                            throw IOException("文件 ${spec.name} 下载长度超出固定清单限制。")
                        }
                        output.write(buffer, 0, read)
                        if (written - lastReportBytes >= 256 * 1024 || written == spec.bytes) {
                            lastReportBytes = written
                            onProgress(written)
                        }
                    }
                    output.flush()
                    runCatching { output.fd.sync() }
                }
            }
            if (written != spec.bytes) {
                throw IOException("文件 ${spec.name} 下载中断（已接收 $written / ${spec.bytes} 字节），可点击继续下载。")
            }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun importFromUrisInternal(context: Context, uris: List<Uri>) = transferMutex.withLock {
        val targetDir = modelDirectory(context)
        val staging = File(targetDir.parentFile ?: targetDir, ".$MODEL_DIR_NAME.import")
        try {
            if (staging.exists()) deleteSherpaFiles(staging, FILES.map { it.name }, false)
            if (!staging.mkdirs()) throw IOException("无法创建离线导入暂存目录")
            ensureFreeSpace(staging, TOTAL_BYTES + 32L * 1024L * 1024L)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.IMPORTING,
                    downloadedBytes = 0L,
                    currentFileName = null,
                    errorMessage = null,
                )
            }

            if (uris.size == 1) {
                val uri = uris.first()
                val displayName = queryDisplayName(context, uri).lowercase()
                when {
                    displayName.endsWith(".tar.bz2") || displayName.endsWith(".tbz2") -> {
                        context.contentResolver.openInputStream(uri)?.use { raw ->
                            extractTarArchive(
                                TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(raw))),
                                staging,
                            )
                        } ?: throw IOException("无法打开选中的 .tar.bz2 归档文件")
                    }
                    displayName.endsWith(".tar") -> {
                        context.contentResolver.openInputStream(uri)?.use { raw ->
                            extractTarArchive(TarArchiveInputStream(BufferedInputStream(raw)), staging)
                        } ?: throw IOException("无法打开选中的 .tar 归档文件")
                    }
                    displayName.endsWith(".zip") -> {
                        context.contentResolver.openInputStream(uri)?.use { raw ->
                            extractZipArchive(ZipInputStream(BufferedInputStream(raw)), staging)
                        } ?: throw IOException("无法打开选中的 .zip 归档文件")
                    }
                    else -> importIndividualUris(context, uris, staging)
                }
            } else {
                importIndividualUris(context, uris, staging)
            }

            verifyAllStagedFiles(staging)
            currentCoroutineContext().ensureActive()
            publishVerifiedStagingDir(staging, targetDir)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.READY,
                    downloadedBytes = TOTAL_BYTES,
                    resumableBytes = 0L,
                    currentFileName = null,
                    errorMessage = null,
                )
            }
            KiyoriLogger.i(TAG, "Sherpa NCNN 模型离线导入并校验完成")
        } catch (cancelled: CancellationException) {
            runCatching { deleteSherpaFiles(staging, FILES.map { it.name }, false) }
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.i(TAG, "Model import failed: ${error.javaClass.simpleName}")
            deleteSherpaFiles(staging, FILES.map { it.name }, false)
            _state.update {
                it.copy(
                    phase = SherpaSttModelPhase.ERROR,
                    currentFileName = null,
                    errorMessage = "离线模型导入失败，请确认选择了完整的 7 个模型文件或官方 .tar.bz2 / .zip 包。",
                )
            }
        }
    }

    internal suspend fun importFromTarBz2Stream(input: InputStream, targetDir: File) = transferMutex.withLock {
        val staging = File(targetDir.parentFile ?: targetDir, ".$MODEL_DIR_NAME.import")
        try {
            if (staging.exists()) deleteSherpaFiles(staging, FILES.map { it.name }, false)
            if (!staging.mkdirs()) throw IOException("无法创建离线导入暂存目录")
            extractTarArchive(TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(input))), staging)
            verifyAllStagedFiles(staging)
            currentCoroutineContext().ensureActive()
            publishVerifiedStagingDir(staging, targetDir)
        } finally {
            if (staging.exists()) deleteSherpaFiles(staging, FILES.map { it.name }, false)
        }
    }

    private suspend fun extractTarArchive(tar: TarArchiveInputStream, staging: File) {
        var importedBytes = 0L
        tar.use { stream ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = stream.nextEntry ?: break
                if (entry.isDirectory || entry.isSymbolicLink || entry.isLink) continue
                val baseName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                val spec = FILES_BY_NAME[baseName] ?: continue
                _state.update { it.copy(currentFileName = spec.name) }
                copyBoundedVerified(stream, File(staging, spec.name), spec) { delta ->
                    importedBytes += delta
                    _state.update { it.copy(downloadedBytes = importedBytes.coerceAtMost(TOTAL_BYTES)) }
                }
            }
        }
    }

    private suspend fun extractZipArchive(zip: ZipInputStream, staging: File) {
        var importedBytes = 0L
        zip.use { stream ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = stream.nextEntry ?: break
                if (entry.isDirectory) continue
                val baseName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                val spec = FILES_BY_NAME[baseName] ?: continue
                _state.update { it.copy(currentFileName = spec.name) }
                copyBoundedVerified(stream, File(staging, spec.name), spec) { delta ->
                    importedBytes += delta
                    _state.update { it.copy(downloadedBytes = importedBytes.coerceAtMost(TOTAL_BYTES)) }
                }
            }
        }
    }

    private suspend fun importIndividualUris(context: Context, uris: List<Uri>, staging: File) {
        var importedBytes = 0L
        for (uri in uris) {
            currentCoroutineContext().ensureActive()
            val name = queryDisplayName(context, uri)
            val spec = FILES_BY_NAME[name] ?: continue
            _state.update { it.copy(currentFileName = spec.name) }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                copyBoundedVerified(stream, File(staging, spec.name), spec) { delta ->
                    importedBytes += delta
                    _state.update { it.copy(downloadedBytes = importedBytes.coerceAtMost(TOTAL_BYTES)) }
                }
            } ?: throw IOException("无法读取所选文件：$name")
        }
    }

    private suspend fun copyBoundedVerified(
        input: InputStream,
        destination: File,
        spec: SherpaSttModelFileSpec,
        onBytes: (Long) -> Unit,
    ) {
        if (destination.exists()) throw IOException("Duplicate model entry")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        FileOutputStream(destination).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > spec.bytes) {
                    throw IOException("文件 ${spec.name} 大小超出预期，拒绝导入。")
                }
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                onBytes(read.toLong())
            }
            output.flush()
            runCatching { output.fd.sync() }
        }
        val actualHash = digest.digest().toHex()
        if (total != spec.bytes || actualHash != spec.sha256) {
            destination.delete()
            throw IOException("文件 ${spec.name} SHA-256 校验不匹配，请确认使用官方 Sherpa NCNN 模型包。")
        }
    }

    private suspend fun verifyAllStagedFiles(staging: File) {
        _state.update { it.copy(phase = SherpaSttModelPhase.VERIFYING) }
        val missing = FILES.filter { spec ->
            val f = File(staging, spec.name)
            !f.isFile || f.length() != spec.bytes
        }
        if (missing.isNotEmpty()) {
            throw IOException("离线包缺少必要模型文件：${missing.joinToString(", ") { it.name }}")
        }
        for (spec in FILES) {
            currentCoroutineContext().ensureActive()
            val hash = sha256Of(File(staging, spec.name))
            if (hash != spec.sha256) {
                throw IOException("模型文件 ${spec.name} 完整性校验失败。")
            }
        }
    }

    private fun publishVerifiedStagingDir(staging: File, targetDir: File) {
        if (!targetDir.isDirectory && !targetDir.mkdirs()) {
            throw IOException("无法创建模型安装目录：${targetDir.absolutePath}")
        }
        for (spec in FILES) {
            atomicMove(File(staging, spec.name), File(targetDir, spec.name))
        }
        if (staging.list()?.isEmpty() == true) staging.delete()
    }

    private fun computeResumableBytes(staging: File): Long {
        if (!staging.isDirectory) return 0L
        return FILES.sumOf { spec ->
            val staged = File(staging, spec.name)
            val part = File(staging, "${spec.name}.part")
            when {
                staged.isFile && staged.length() == spec.bytes -> spec.bytes
                part.isFile -> part.length().coerceIn(0L, spec.bytes)
                else -> 0L
            }
        }
    }

    private fun ensureFreeSpace(dir: File, requiredBytes: Long) {
        val available = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrNull() ?: return
        if (available < requiredBytes) {
            val needMiB = requiredBytes / (1024 * 1024)
            val availMiB = available / (1024 * 1024)
            throw IOException("可用存储空间不足：需要约 ${needMiB} MiB，当前剩余 ${availMiB} MiB。")
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("").ifBlank { uri.lastPathSegment?.substringAfterLast('/').orEmpty() }
    }

    private fun atomicMove(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    internal suspend fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
