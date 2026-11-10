package io.legado.app.embedded

import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.webkit.ProcessGlobalConfig
import androidx.webkit.WebViewFeature
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** 仅供阅读进程在任何 WebView 或 CookieManager 初始化前调用。 */
internal object ReaderWebView {
    private const val suffix = "kiyori_reader"

    @Volatile
    private var configured = false

    @Synchronized
    fun configure(context: Context) {
        if (configured) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WebView.setDataDirectorySuffix(suffix)
        } else {
            check(WebViewFeature.isStartupFeatureSupported(
                context, WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX
            )) { "当前 WebView 无法为阅读使用独立数据目录" }
            ProcessGlobalConfig.apply(ProcessGlobalConfig().setDataDirectorySuffix(context, suffix))
        }
        configured = true
    }

    fun requireConfigured() {
        check(configured) { "阅读 WebView 必须先配置独立数据目录" }
    }

    fun clearDataDirectories(context: Context) {
        requireConfigured()
        val base = File(context.applicationInfo.dataDir).toPath()
        clearReaderWebViewDirectory(base.resolve("app_webview_$suffix"))
        clearReaderWebViewDirectory(base.resolve("app_hws_webview_$suffix"))
    }
}

internal fun clearReaderWebViewDirectory(root: Path) {
    if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) return
    if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
        throw IOException("阅读 WebView 数据路径不是独立目录")
    }
    val expectedRoot = root.parent.toRealPath().resolve(root.fileName)
    // 不跟随链接，不删除仍由当前 WebView 进程持有的锁。
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            // Windows junction 可能被报告为目录，即使未请求 FOLLOW_LINKS。
            if (dir.toRealPath() != expectedRoot.resolve(root.relativize(dir))) {
                throw IOException("阅读 WebView 目录包含跳转路径")
            }
            return FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            if (file != root.resolve("webview_data.lock")) Files.delete(file)
            return FileVisitResult.CONTINUE
        }

        override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
            if (exc != null) throw exc
            if (dir != root) Files.delete(dir)
            return FileVisitResult.CONTINUE
        }
    })
}
