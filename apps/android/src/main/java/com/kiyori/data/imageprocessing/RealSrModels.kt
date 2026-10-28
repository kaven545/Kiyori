package com.kiyori.data.imageprocessing

import android.content.Context
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import org.json.JSONObject

internal data class RealSrFile(val path: String, val bytes: Long, val sha256: String, val offset: Long, val compressedBytes: Long, val method: Int)
internal data class RealSrModel(val id: String, val name: String, val description: String, val engine: String, val scale: Int, val noise: Int,
    val modelPath: String, val files: List<RealSrFile>) {
    val downloadBytes: Long get() = files.sumOf { it.compressedBytes }
    val installedBytes: Long get() = files.sumOf { it.bytes }
}
internal data class RealSrCatalog(val url: String, val archiveBytes: Long, val models: List<RealSrModel>) {
    companion object {
        fun read(context: Context): RealSrCatalog = parse(context.assets.open("image_processing/models.json").bufferedReader().use { it.readText() })
        fun parse(text: String): RealSrCatalog {
            val json = JSONObject(text); require(json.getInt("version") == 1)
            val url = json.getString("url")
            require(url == "https://github.com/tumuyan/RealSR-NCNN-Android/releases/download/1.13.2/RealSR-NCNN-Android-GUI-armv8a-1.13.2.apk")
            val total = json.getLong("archiveBytes"); require(total == 278113887L)
            val array = json.getJSONArray("models")
            val models = (0 until array.length()).map { index ->
                val item = array.getJSONObject(index); val rows = item.getJSONArray("files")
                val files = (0 until rows.length()).map { i -> val row = rows.getJSONObject(i)
                    RealSrFile(row.getString("path"), row.getLong("bytes"), row.getString("sha256"), row.getLong("offset"), row.getLong("compressedBytes"), row.getInt("method")).also {
                        require(it.path.matches(Regex("models-[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+")) && ".." !in it.path)
                        require(it.bytes in 1..80_000_000 && it.compressedBytes in 1..80_000_000 && it.offset > 0 && it.offset + it.compressedBytes <= total)
                        require(it.sha256.matches(Regex("[a-f0-9]{64}")) && it.method in listOf(0, 8))
                    }
                }
                RealSrModel(item.getString("id"), item.getString("name"), item.getString("description"), item.getString("engine"), item.getInt("scale"), item.getInt("noise"), item.getString("modelPath"), files).also {
                    require(it.id.matches(Regex("[A-Za-z0-9_.-]+")) && it.engine in listOf("mnn", "realsr", "realcugan") && it.scale in 2..4 && it.noise in -1..3)
                    require(files.size == if (it.engine == "mnn") 1 else 2)
                    require(if (it.engine == "mnn") it.modelPath == files.first().path else files.all { file -> file.path.substringBefore('/') == it.modelPath })
                }
            }
            require(models.isNotEmpty() && models.map { it.id }.distinct().size == models.size)
            return RealSrCatalog(url, total, models)
        }
    }
}

/** 对固定 ZIP 数据段做 Range 断点下载；只解码清单指定的单文件，绝不执行远端 APK。 */
internal object RealSrTransfer {
    fun receive(catalog: RealSrCatalog, record: RealSrFile, part: File, cancelled: () -> Boolean,
        progress: (Long) -> Unit, factory: (URL) -> URLConnection) {
        fun checkStop() { if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("已取消") }
        val offset = part.length()
        require(offset in 0..record.compressedBytes) { "下载断点无效，请删除此模型后重试。" }
        if (offset == record.compressedBytes) return
        checkStop()
        val start = record.offset + offset; val end = record.offset + record.compressedBytes - 1
        val connection = factory(URL(catalog.url)) as HttpURLConnection
        try {
            connection.setRequestProperty("Range", "bytes=$start-$end")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.connectTimeout = 15_000; connection.readTimeout = 15_000; connection.instanceFollowRedirects = true
            require(connection.responseCode == 206) { "模型服务器未接受分段下载（HTTP ${connection.responseCode}）。" }
            require(connection.url.protocol == "https" && connection.getHeaderField("Content-Range") == "bytes $start-$end/${catalog.archiveBytes}" &&
                connection.getHeaderField("Content-Encoding").let { it == null || it.equals("identity", true) }) { "模型下载范围与固定清单不符。" }
            var count = offset
            connection.inputStream.use { input -> part.outputStreamIfAppending(offset).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) { checkStop(); val size = input.read(buffer); if (size < 0) break
                    count += size; require(count <= record.compressedBytes) { "模型下载超出长度。" }; output.write(buffer, 0, size); progress(count) }
                output.fd.sync()
            } }
            check(count == record.compressedBytes) { "模型下载未完成，可点击下载继续。" }
        } finally { connection.disconnect() }
    }
    private fun File.outputStreamIfAppending(offset: Long) = java.io.FileOutputStream(this, offset > 0)

    fun unpack(record: RealSrFile, part: File, pending: File, cancelled: () -> Boolean) {
        require(part.length() == record.compressedBytes)
        val digest = MessageDigest.getInstance("SHA-256")
        val inflater = if (record.method == 8) Inflater(true) else null
        try {
            part.inputStream().use { compressed ->
                val input = if (inflater != null) InflaterInputStream(compressed, inflater) else compressed
                input.use { stream -> pending.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024); var count = 0L
                    while (true) {
                        if (cancelled()) throw CancellationException("已取消")
                        val size = stream.read(buffer); if (size < 0) break
                        count += size; require(count <= record.bytes) { "模型解压超出长度。" }; digest.update(buffer, 0, size); output.write(buffer, 0, size)
                    }
                    require(count == record.bytes && digest.digest().hex() == record.sha256) { "模型 SHA-256 校验失败，请删除该模型的下载数据后重试。" }
                    output.fd.sync()
                } }
            }
        } finally { inflater?.end() }
    }

    fun hash(file: File, cancelled: () -> Boolean): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(128 * 1024)
        while (true) { if (cancelled()) throw CancellationException("已取消")
            val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        digest.digest().hex()
    }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

internal class RealSrModels(private val context: Context, val catalog: RealSrCatalog, private val cancelled: () -> Boolean) {
    private val root = KiyoriPaths.imageProcessingModelsDir(context)
    fun directory(model: RealSrModel): File = File(root, MessageDigest.getInstance("SHA-256").digest(model.id.toByteArray()).take(10).joinToString("") { "%02x".format(it) })
    fun ready(model: RealSrModel): Boolean = model.files.all { File(directory(model), it.path).let { file -> file.isFile && file.length() == it.bytes } }
    fun pendingBytes(model: RealSrModel): Long = model.files.sumOf { File(directory(model), "${it.path}.part").length() }

    fun <T> withLease(model: RealSrModel, action: (File) -> T): T = RandomAccessFile(File(root, ".models.lock"), "rw").use { file ->
        val lock = try { file.channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }
        requireNotNull(lock) { "另一个图片超分任务正在使用模型，请稍后重试。" }
        lock.use { action(directory(model)) }
    }

    fun verify(model: RealSrModel, directory: File) {
        model.files.forEach { record -> val file = File(directory, record.path)
            require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() == record.bytes && RealSrTransfer.hash(file, cancelled) == record.sha256) { "模型缺失或校验失败，请重新下载。" }
        }
    }

    fun install(model: RealSrModel, progress: (Long, Long) -> Unit) = withLease(model) { directory ->
        require(root.usableSpace > model.installedBytes + model.downloadBytes + 32L * 1024 * 1024) { "模型安装空间不足。" }
        val factory = KiyoriNetworkProxyManager.getInstance(context).connectionFactoryBlocking(KiyoriNetworkModule.DOWNLOADS)
        var completed = 0L
        model.files.forEach { record ->
            val target = File(directory, record.path); requireNotNull(target.parentFile).mkdirs()
            if (target.isFile && target.length() == record.bytes && RealSrTransfer.hash(target, cancelled) == record.sha256) {
                completed += record.compressedBytes; progress(completed, model.downloadBytes)
            } else {
                val part = File(target.parentFile, "${target.name}.part")
                val pending = File(target.parentFile, "${target.name}.pending")
                try {
                    RealSrTransfer.receive(catalog, record, part, cancelled, { progress(completed + it, model.downloadBytes) }, factory)
                    RealSrTransfer.unpack(record, part, pending, cancelled)
                    if (cancelled()) throw CancellationException("已取消")
                    Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    check(part.delete()) { "模型已安装，但下载临时文件清理失败。" }
                    completed += record.compressedBytes
                } finally { pending.delete() }
            }
        }
        verify(model, directory)
    }

    fun delete(model: RealSrModel) = withLease(model) { directory ->
        if (directory.exists()) {
            Files.walk(directory.toPath()).use { paths -> paths.forEach { require(!Files.isSymbolicLink(it)) { "模型目录包含不安全链接，已停止删除。" } } }
            check(directory.deleteRecursively()) { "模型删除未完成，请重试。" }
        }
    }
}
