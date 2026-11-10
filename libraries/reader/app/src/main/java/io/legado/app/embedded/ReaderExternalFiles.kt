package io.legado.app.embedded

import android.content.Context
import android.net.Uri
import android.os.Environment
import io.legado.app.help.readerScriptFile
import java.io.File
import java.nio.file.Path

/** 外部 API 可操作阅读数据，但不能借同 UID 的控制器任意读取宿主私有文件。 */
internal object ReaderExternalFiles {
    fun requireLocation(context: Context, location: String, registeredContent: Boolean = false) {
        // 先识别绝对文件路径。桌面 JVM 上的盘符不是 URI scheme；Android 的 /data
        // 路径也必须经过同一规范路径校验，不能用字符串前缀判断归属。
        val absoluteFile = File(location).takeIf { it.isAbsolute }
        // 原始路径不能先交给 Uri：Uri 的平台实现可能改写路径形式，导致校验看到的
        // 与调用方提交的路径不同。目录跳转、链接和未创建的末级文件都按原始 Path 检查。
        val uri = if (absoluteFile == null) Uri.parse(location) else null
        when (uri?.scheme?.lowercase()) {
            "https", "http" -> require(!uri.host.isNullOrBlank()) { "无效网络地址" }
            "data" -> require(location.startsWith("data:image/", ignoreCase = true)) { "仅支持图片 data URI" }
            "content" -> {
                require(registeredContent || uri.authority == "${context.packageName}.legado.fileProvider") {
                    "本地内容需先经阅读导入授权"
                }
            }
            null, "file" -> {
                require(uri?.authority.isNullOrEmpty()) { "不支持远端文件 URI" }
                val file = (absoluteFile ?: File(if (uri?.scheme == null) location else requireNotNull(uri.path)))
                    .toPath().toAbsolutePath()
                require(file.none { it.toString() == ".." || it.toString() == "." }) { "文件路径不能包含目录跳转" }
                val readerRoots = listOfNotNull(context.filesDir, context.cacheDir,
                    context.getExternalFilesDir(null), context.externalCacheDir)
                for (root in readerRoots) {
                    val base = root.canonicalFile.toPath()
                    if (file != base && file.startsWith(base)) {
                        resolveWithin(root, file)
                        return
                    }
                }
                val shared = Environment.getExternalStorageDirectory().canonicalFile.toPath()
                require(file.startsWith(shared) && file != shared) { "禁止访问宿主私有文件" }
                val resolved = resolveWithin(shared.toFile(), file)
                // 共享存储中的 Android/data 仍包含宿主与其它应用的专属目录。
                require(!resolved.startsWith(shared.resolve("Android"))) { "禁止通过外部 API 读取应用专属目录" }
            }
            else -> throw IllegalArgumentException("不支持的阅读资源地址")
        }
    }

    private fun resolveWithin(root: File, file: Path): Path = try {
        // 即使末级文件尚不存在，也逐段解析已有目录。只做 canonicalFile 会漏掉
        // 前面的 junction，导致外部请求能探测或创建宿主路径下的文件。
        readerScriptFile(root, root.canonicalFile.toPath().relativize(file).joinToString("/")).toPath()
    } catch (error: SecurityException) {
        throw IllegalArgumentException("阅读资源路径越界", error)
    }
}
