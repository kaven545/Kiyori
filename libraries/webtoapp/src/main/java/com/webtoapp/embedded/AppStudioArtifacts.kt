package com.webtoapp.embedded

import android.content.Context
import com.android.apksig.ApkVerifier
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.core.apkbuilder.BuildHistoryEntry
import com.webtoapp.core.apkbuilder.BuildHistoryReader
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

data class BuildCleanupResult(
    val removedCount: Int,
    val keptCount: Int,
    val freedBytes: Long,
)

object AppStudioArtifacts {
    fun verifyApk(file: File) {
        require(file.isFile && file.length() > 0) { "INVALID_ARGUMENT: APK 文件不存在或为空" }
        try {
            ZipFile(file).use { zip ->
                require(zip.getEntry("AndroidManifest.xml") != null && zip.getEntry("classes.dex") != null) {
                    "INVALID_ARGUMENT: 文件不是完整 APK"
                }
            }
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (error: Exception) {
            throw IllegalArgumentException("INVALID_ARGUMENT: 文件不是有效的 APK 压缩包", error)
        }
        val verified = ApkVerifier.Builder(file).build().verify()
        require(verified.isVerified) { "INVALID_ARGUMENT: APK 签名校验失败" }
    }

    suspend fun sha256(file: File): String {
        val operation = currentCoroutineContext()
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                operation.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun readMetadataOrNull(file: File): JSONObject? {
        val sidecar = File(file.parentFile, file.nameWithoutExtension + ".build.json")
        if (!sidecar.isFile) return null
        return runCatching { JSONObject(sidecar.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun metadata(file: File): JSONObject =
        readMetadataOrNull(file) ?: throw IllegalStateException("构建元数据缺失：${file.nameWithoutExtension}.build.json")

    /**
     * 统一清理指定项目的内部历史构建 APK 与 sidecar 记录，保留最近 [keepCount] 份；
     * 仅操作内部 `built_apks`，绝不触碰公开导出目录中的用户交付物。
     * 正确处理 APK 已被外部移除但 `.build.json` 仍残留的孤立记录。
     */
    fun deleteProjectBuilds(
        context: Context,
        packageName: String,
        appName: String,
        keepCount: Int,
    ): BuildCleanupResult {
        require(keepCount >= 0) { "INVALID_ARGUMENT: keep_count 不能为负数" }
        val reader = BuildHistoryReader(context)
        val entries = reader.listFor(packageName, appName)
        val removed = entries.drop(keepCount)
        val builder = ApkBuilder(context)
        var freedBytes = 0L
        removed.forEach { entry ->
            freedBytes += deleteHistoryEntry(builder, reader, entry)
        }
        return BuildCleanupResult(
            removedCount = removed.size,
            keptCount = entries.size - removed.size,
            freedBytes = freedBytes,
        )
    }

    fun deleteHistoryEntry(
        builder: ApkBuilder,
        reader: BuildHistoryReader,
        entry: BuildHistoryEntry,
    ): Long {
        var freed = 0L
        val apkFile = entry.apkPath?.let(::File)
        if (apkFile != null && apkFile.exists()) {
            val size = apkFile.length()
            check(builder.deleteApk(apkFile)) { "无法删除构建产物：${apkFile.name}" }
            freed += size
        }
        reader.deleteRecord(entry)
        return freed
    }

    fun formatExportDisplayName(appName: String, versionName: String?): String {
        val base = appName.trim().ifBlank { "WebApp" }
        val ver = versionName?.trim().orEmpty()
        return if (ver.isNotBlank()) "${base}_v$ver" else base
    }

    fun safeName(name: String): String =
        name.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').ifBlank { "WebApp" }.take(48)
}
