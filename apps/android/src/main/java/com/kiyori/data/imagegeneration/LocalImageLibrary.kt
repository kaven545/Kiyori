package com.kiyori.data.imagegeneration

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager

internal data class LocalImageLibraryState(val models: List<LocalImageModel> = emptyList(), val busy: Boolean = false,
    val bytes: Long = 0, val message: String? = null, val error: String? = null,
    val totalBytes: Long = 0, val pendingDownloadBytes: Long = 0, val installedModelId: String? = null,
    val downloadModelId: String? = null, val pendingDownloads: Map<String, Long> = emptyMap())

/** 主进程唯一模型目录投影；传输服务调用同一 owner，worker 从固定目录获取加锁快照。 */
internal class LocalImageLibrary private constructor(context: Context) {
    private val app = context.applicationContext
    private val mutableState = MutableStateFlow(LocalImageLibraryState())
    val state = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val catalog: List<LocalImageDownloadSpec> = LocalImageDownloadCatalog.all(app)
    private val cancelled = AtomicBoolean(false)
    private var revision = 0L
    init { refresh() }
    @Synchronized fun refresh() {
        if (mutableState.value.busy) return
        val expected = ++revision
        scope.launch {
            try {
                val models = store(app).list()
                val pending = pendingDownloads()
                synchronized(this@LocalImageLibrary) {
                    if (revision == expected) mutableState.value = mutableState.value.copy(models = models, error = null, pendingDownloadBytes = pending[LocalImageDownloadCatalog.anima.modelId] ?: 0, pendingDownloads = pending)
                }
            } catch (failure: Exception) {
                synchronized(this@LocalImageLibrary) { if (revision == expected) fail(failure) }
            }
        }
    }
    @Synchronized fun import(uri: Uri, name: String, format: LocalImageFormat, soc: String): Boolean {
        if (mutableState.value.busy) return false
        revision++
        cancelled.set(false)
        mutableState.value = mutableState.value.copy(busy = true, bytes = 0, totalBytes = 0, message = "正在导入并校验", error = null, installedModelId = null)
        scope.launch {
            try {
                var last = 0L
                val model = requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                    store(app).importZip(input, name, format, soc, cancelled::get) { bytes, _ ->
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - last > 200) { last = now; mutableState.value = mutableState.value.copy(bytes = bytes) }
                    }
                }
                mutableState.value = LocalImageLibraryState(store(app).list(), message = "已导入 ${model.name}", installedModelId = model.id,
                    pendingDownloadBytes = downloader().pendingBytes(), pendingDownloads = pendingDownloads())
            } catch (failure: Exception) { fail(failure); mutableState.value = mutableState.value.copy(busy = false) }
        }
        return true
    }
    fun cancel() { cancelled.set(true) }
    private fun downloader(spec: LocalImageDownloadSpec = LocalImageDownloadCatalog.anima) = LocalImageModelDownload(store(app), spec)
    private fun pendingDownloads() = catalog.associate { it.modelId to downloader(it).pendingBytes() }.filterValues { it > 0 }
    @Synchronized fun consumeInstalled(id: String) {
        if (mutableState.value.installedModelId == id) mutableState.value = mutableState.value.copy(installedModelId = null)
    }
    fun downloadAnima(source: LocalImageDownloadSource): Boolean = download(LocalImageDownloadCatalog.anima.modelId, source)
    @Synchronized fun download(modelId: String, source: LocalImageDownloadSource): Boolean {
        val spec = catalog.singleOrNull { it.modelId == modelId } ?: error("ANIMA_LOCAL_CATALOG_INVALID")
        require(spec.unsupportedReason() == null) { "ANIMA_DEVICE_UNSUPPORTED" }
        if (mutableState.value.busy) return false
        revision++; cancelled.set(false)
        mutableState.value = mutableState.value.copy(busy = true, bytes = 0, totalBytes = spec.archiveBytes, downloadModelId = modelId,
            message = "准备下载 ${spec.name}", error = null, installedModelId = null)
        scope.launch {
            try {
                val factory = KiyoriNetworkProxyManager.getInstance(app).connectionFactoryBlocking(KiyoriNetworkModule.DOWNLOADS)
                var last = 0L
                val result = downloader(spec).install(currentLocalImageSoc(), source, cancelled::get, { phase, done, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - last >= 200 || mutableState.value.message != phase || done == total) {
                        last = now; mutableState.value = mutableState.value.copy(message = phase, bytes = done, totalBytes = total)
                    }
                }) { url, output, offset, total, stop, update ->
                    LocalImageModelTransfer.receive(url, output, offset, total, stop, update,
                        allowSmallFullResponse = spec.resources.isNotEmpty(), connectionFactory = factory)
                }
                mutableState.value = LocalImageLibraryState(store(app).list(), message = "${spec.name} 已安装，可以开始生图。",
                    error = if (result.cleanupPending) "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" else null,
                    pendingDownloadBytes = downloader().pendingBytes(), installedModelId = result.model.id, pendingDownloads = pendingDownloads())
            } catch (failure: Exception) {
                fail(if (cancelled.get()) java.util.concurrent.CancellationException("ANIMA_OPERATION_CANCELLED") else failure)
                refreshPending()
                mutableState.value = mutableState.value.copy(busy = false)
            }
        }
        return true
    }
    @Synchronized fun clearDownload(modelId: String = LocalImageDownloadCatalog.anima.modelId) {
        val spec = catalog.singleOrNull { it.modelId == modelId } ?: return
        if (mutableState.value.busy) return
        revision++; mutableState.value = mutableState.value.copy(busy = true, error = null, installedModelId = null)
        scope.launch {
            try { downloader(spec).clear(); mutableState.value = mutableState.value.copy(busy = false, pendingDownloadBytes = downloader().pendingBytes(), pendingDownloads = pendingDownloads(),
                message = "未完成下载已清理，已安装模型和作品保留。") }
            catch (failure: Exception) { fail(failure); mutableState.value = mutableState.value.copy(busy = false) }
        }
    }
    private fun refreshPending() {
        try { mutableState.value = mutableState.value.copy(pendingDownloadBytes = downloader().pendingBytes(), pendingDownloads = pendingDownloads()) }
        catch (failure: Exception) { fail(failure) }
    }
    @Synchronized fun delete(id: String) {
        if (mutableState.value.busy) return
        revision++
        mutableState.value = mutableState.value.copy(busy = true, error = null)
        scope.launch {
            try { store(app).delete(id); mutableState.value = LocalImageLibraryState(store(app).list(), message = "模型文件已删除，作品保留",
                pendingDownloadBytes = downloader().pendingBytes(), pendingDownloads = pendingDownloads()) }
            catch (failure: Exception) { fail(failure); mutableState.value = mutableState.value.copy(busy = false) }
        }
    }
    private fun fail(failure: Exception) {
        val code = failure.message?.takeIf { it.matches(Regex("ANIMA_[A-Z0-9_]+")) } ?: "ANIMA_LOCAL_LIBRARY_FAILED"
        KiyoriLogger.e("LocalImageLibrary", "$code (${failure.javaClass.simpleName}; cause=${failure.cause?.javaClass?.simpleName ?: "none"})")
        mutableState.value = mutableState.value.copy(error = code, message = null)
    }
    fun reportImportFailure(failure: Exception) = fail(failure)
    companion object {
        @Volatile private var instance: LocalImageLibrary? = null
        fun get(context: Context): LocalImageLibrary = instance ?: synchronized(this) { instance ?: LocalImageLibrary(context).also { instance = it } }
        fun store(context: Context) = LocalImageModelStore(com.kiyori.platform.storage.KiyoriPaths.localImageModelsDir(context))
        fun inputs(context: Context) = com.kiyori.platform.storage.KiyoriPaths.localImageInputsDir(context)
        /** 统一作品不能调用只接受 Harem 编译桶的导出尺寸检查；这里读取已发布 PNG 的 IHDR。 */
        fun resultDimensions(image: File): Pair<Int, Int> {
            val header = ByteArray(24)
            java.io.DataInputStream(image.inputStream()).use { it.readFully(header) }
            val data = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.BIG_ENDIAN)
            require(header.take(8).toByteArray().contentEquals(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10)) &&
                data.getInt(8) == 13 && data.getInt(12) == 0x49484452) { "ANIMA_PNG_INVALID" }
            val width = data.getInt(16); val height = data.getInt(20)
            require(width in 8..8192 && height in 8..8192 && width.toLong() * height <= 16_777_216) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
            return width to height
        }
        fun input(context: Context, id: String): File {
            require(id.matches(Regex("[a-f0-9-]{36}"))) { "ANIMA_LOCAL_INPUT_INVALID" }
            return File(inputs(context), "$id.png")
        }
        /** 按尺寸先检查再解码；不保留外部 URI，不把大图塞进 Binder。 */
        fun importImage(context: Context, uri: Uri): String {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            require(options.outWidth in 1..2048 && options.outHeight in 1..2048) { "ANIMA_LOCAL_INPUT_TOO_LARGE" }
            val image = context.contentResolver.openInputStream(uri).use { requireNotNull(BitmapFactory.decodeStream(it)) }
            try {
                require(image.width <= 2048 && image.height <= 2048) { "ANIMA_LOCAL_INPUT_TOO_LARGE" }
                val id = UUID.randomUUID().toString()
                val target = input(context, id)
                try { target.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
                catch (failure: Throwable) { target.delete(); throw failure }
                return id
            } finally { image.recycle() }
        }
    }
}
