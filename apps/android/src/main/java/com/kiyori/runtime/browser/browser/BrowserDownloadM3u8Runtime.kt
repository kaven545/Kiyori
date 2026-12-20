package com.kiyori.runtime.browser.browser

import com.kiyori.platform.protocol.HlsManifest
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

internal data class BrowserM3u8DownloadResult(
    val finalUrl: String,
    val mimeType: String,
    val isPackage: Boolean,
    val storedBytes: Long,
)

/**
 * The playlist and its sidecar files are one atomic browser-download artifact. Keeping the
 * resource directory beside the playlist is required because the rewritten playlist stores local
 * file URIs; leaving either half behind would create an apparently completed but unusable task.
 */
internal suspend fun downloadBrowserM3u8(
    playlistUrl: String,
    headers: Map<String, String>,
    transport: BrowserDownloadTransport,
    packageOffline: Boolean,
    m3u8ThreadCount: Int,
    outputPlaylistFile: File,
    packageDirectory: File,
    onChunk: (Int) -> Unit = {},
    isCancelled: () -> Boolean = { false },
    filterAds: Boolean = false,
    publishedDirectory: File = packageDirectory,
): BrowserM3u8DownloadResult {
    require(playlistUrl.isNotBlank()) { "Browser M3U8 playlist URL is blank" }
    require(!filterAds || packageOffline) { "HLS 广告过滤需要启用完整离线包装；仅保存远程播放列表无法过滤媒体" }
    require(isSupportedBrowserDownloadM3u8ThreadCount(m3u8ThreadCount)) {
        "Unsupported browser download M3U8 thread count: $m3u8ThreadCount"
    }

    var createdDirectory = false
    var createdPlaylist = false
    val reportedBytes = AtomicLong(0L)
    val report: (Int) -> Unit = { bytes ->
        if (bytes != 0) {
            reportedBytes.addAndGet(bytes.toLong())
            onChunk(bytes)
        }
    }

    fun writePlaylist(bytes: ByteArray) {
        outputPlaylistFile.parentFile?.mkdirs()
        check(outputPlaylistFile.createNewFile()) { "播放列表暂存文件已存在" }
        createdPlaylist = true
        outputPlaylistFile.writeBytes(bytes)
    }

    return try {
        ensureBrowserM3u8Active(isCancelled)
        var playlist =
            transport.readTextWithRetry(
                url = playlistUrl,
                headers = headers,
                hlsManifest = true,
                isCancelled = isCancelled,
            )
        require(isValidBrowserM3u8Playlist(playlist.content)) {
            "远程内容不是有效的 M3U8 播放列表"
        }
        var variantDepth = 0
        val visitedPlaylistUrls = mutableSetOf(playlist.finalUrl)
        if (packageOffline) {
            while (true) {
                currentCoroutineContext().ensureActive()
                ensureBrowserM3u8Active(isCancelled)
                val variant = selectHighestBandwidthBrowserM3u8Variant(playlist.content, playlist.finalUrl)
                    ?: break
                val externalRenditions =
                    browserM3u8ExternalRenditionUrls(
                        content = playlist.content,
                        baseUrl = playlist.finalUrl,
                        variant = variant,
                    )
                if (externalRenditions.isNotEmpty()) {
                    throw IOException(
                        "当前 M3U8 使用独立音轨、画面或字幕清单，无法生成完整离线包",
                    )
                }
                if (variantDepth >= MAX_BROWSER_M3U8_VARIANT_DEPTH) {
                    throw IOException(
                        "Browser M3U8 master playlist exceeds the supported depth of " +
                            "$MAX_BROWSER_M3U8_VARIANT_DEPTH",
                    )
                }
                require(visitedPlaylistUrls.add(variant.url)) {
                    "Browser M3U8 master playlist contains a cycle"
                }
                val variantHeaders = transport.scopeHeadersForTarget(
                    sourceUrl = playlist.finalUrl,
                    targetUrl = variant.url,
                    sourceHeaders = playlist.effectiveHeaders,
                )
                playlist =
                    transport.readTextWithRetry(
                        url = variant.url,
                        headers = variantHeaders,
                        hlsManifest = true,
                        isCancelled = isCancelled,
                    )
                require(visitedPlaylistUrls.add(playlist.finalUrl) || playlist.finalUrl == variant.url) {
                    "Browser M3U8 master playlist redirects into a cycle"
                }
                require(isValidBrowserM3u8Playlist(playlist.content)) {
                    "远程内容不是有效的 M3U8 播放列表"
                }
                variantDepth += 1
            }
        }

        if (!packageOffline) {
            currentCoroutineContext().ensureActive()
            ensureBrowserM3u8Active(isCancelled)
            val playlistBytes = playlist.content.toByteArray(StandardCharsets.UTF_8)
            writePlaylist(playlistBytes)
            reportPlaylistBytes(playlistBytes.size.toLong(), report)
            return BrowserM3u8DownloadResult(
                finalUrl = playlist.finalUrl,
                mimeType = playlist.mimeType,
                isPackage = false,
                storedBytes = playlistBytes.size.toLong(),
            )
        }

        // 先完成纯清单校验，不为无法包装的输入创建目录或请求任何子资源。
        val rewrite = rewriteBrowserM3u8MediaPlaylist(
            content = if (filterAds) filterBrowserM3u8Ads(playlist.content) else playlist.content,
            baseUrl = playlist.finalUrl,
            packageDirectoryUri = packageDirectoryUri(publishedDirectory),
        )
        currentCoroutineContext().ensureActive()
        ensureBrowserM3u8Active(isCancelled)
        require(packageDirectory.mkdirs()) { "无法独占创建 HLS 离线资源目录" }
        createdDirectory = true
        val mediaPlaylist = playlist
        val next = AtomicInteger()
        // 有限数量的工作协程按需领取资源。无批次屏障，慢分片不会挡住后续空闲槽位。
        coroutineScope {
            List(minOf(m3u8ThreadCount, rewrite.resources.size)) {
                async(Dispatchers.IO) {
                    val worker = currentCoroutineContext()
                    while (true) {
                        worker.ensureActive()
                        ensureBrowserM3u8Active(isCancelled)
                        val resource = rewrite.resources.getOrNull(next.getAndIncrement()) ?: break
                        val destination = File(packageDirectory, resource.localFileName)
                        val headersForResource = transport.scopeHeadersForTarget(
                            sourceUrl = mediaPlaylist.finalUrl,
                            targetUrl = resource.sourceUrl,
                            sourceHeaders = mediaPlaylist.effectiveHeaders,
                        )
                        val bytes = transport.downloadResourceWithRetry(
                            url = resource.sourceUrl,
                            headers = headersForResource,
                            destination = destination,
                            onChunk = report,
                            // 子任务失败会取消同组协程，外层任务此时可能仍处于活动状态。
                            isCancelled = { !worker.isActive || isCancelled() },
                        )
                        if (bytes < resource.minimumBytes) {
                            throw IOException("HLS 资源长度不足，无法覆盖清单声明的字节范围")
                        }
                    }
                }
            }.awaitAll()
        }
        currentCoroutineContext().ensureActive()
        ensureBrowserM3u8Active(isCancelled)
        require(isCompleteBrowserM3u8Package(rewrite, packageDirectory)) {
            "M3U8 离线包资源不完整"
        }
        val playlistBytes = rewrite.playlistContent.toByteArray(StandardCharsets.UTF_8)
        writePlaylist(playlistBytes)
        reportPlaylistBytes(playlistBytes.size.toLong(), report)
        BrowserM3u8DownloadResult(
            finalUrl = playlist.finalUrl,
            mimeType = playlist.mimeType,
            isPackage = true,
            storedBytes = playlistBytes.size.toLong() + browserM3u8DirectorySizeBytes(packageDirectory),
        )
    } catch (error: Throwable) {
        // 只回收本次成功创建的对象，解析失败或目录竞争时不得触及原有文件。
        cleanupBrowserM3u8Artifacts(
            outputPlaylistFile.takeIf { createdPlaylist },
            packageDirectory.takeIf { createdDirectory },
            reportedBytes,
            onChunk,
        )
        throw error
    }
}

internal fun packageDirectoryUri(directory: File): String =
    ("file://" + directory.toURI().rawPath).let { uri ->
        if (uri.endsWith('/')) uri else "$uri/"
    }

internal fun browserM3u8PackageDirectoryFor(playlistFile: File): File =
    File(playlistFile.parentFile, browserM3u8PackageDirectoryName(playlistFile.name))

internal fun deleteBrowserM3u8PackageDirectory(packageDirectory: File) {
    if (packageDirectory.exists() && !packageDirectory.deleteRecursively()) {
        throw IOException("Unable to remove browser M3U8 package directory: ${packageDirectory.absolutePath}")
    }
}

internal fun browserM3u8DirectorySizeBytes(directory: File): Long =
    if (!directory.exists()) {
        0L
    } else {
        directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

internal fun isCompleteBrowserM3u8Package(
    rewrite: BrowserM3u8RewriteResult,
    packageDirectory: File,
): Boolean =
    rewrite.resources.isNotEmpty() &&
        rewrite.resources
            .map(BrowserM3u8ResourcePlan::localFileName)
            .distinct()
            .size == rewrite.resources.size &&
        rewrite.resources.all { resource ->
            val file = File(packageDirectory, resource.localFileName)
            file.isFile && file.length() >= resource.minimumBytes
        }

internal fun renameBrowserM3u8Package(
    currentPlaylistFile: File,
    renamedPlaylistFile: File,
) {
    require(currentPlaylistFile.exists()) { "当前文件不存在" }
    require(renamedPlaylistFile.absolutePath != currentPlaylistFile.absolutePath) { "文件名未发生变化" }
    require(!renamedPlaylistFile.exists()) { "目标文件已存在" }
    val currentDirectory = browserM3u8PackageDirectoryFor(currentPlaylistFile)
    val renamedDirectory = browserM3u8PackageDirectoryFor(renamedPlaylistFile)
    require(currentDirectory.isDirectory) { "M3U8离线包目录不存在" }
    require(!renamedDirectory.exists()) { "目标文件名的M3U8离线包已存在" }
    val original = currentPlaylistFile.inputStream().use { HlsManifest.read(it) }
    val oldPrefix = packageDirectoryUri(currentDirectory)
    val legacyPrefix = currentDirectory.toURI().toString()
    val newPrefix = packageDirectoryUri(renamedDirectory)
    val rewrittenPlaylist = HlsManifest.rewriteReferences(original) { uri ->
        when {
            uri.startsWith(oldPrefix) -> newPrefix + uri.removePrefix(oldPrefix)
            uri.startsWith(legacyPrefix) -> newPrefix + uri.removePrefix(legacyPrefix)
            else -> uri
        }
    }.toByteArray(StandardCharsets.UTF_8)

    require(currentPlaylistFile.renameTo(renamedPlaylistFile)) { "重命名失败" }
    try {
        if (currentDirectory.exists()) {
            require(currentDirectory.renameTo(renamedDirectory)) { "M3U8离线包重命名失败" }
        }
        renamedPlaylistFile.writeBytes(rewrittenPlaylist)
    } catch (error: Throwable) {
        runCatching { renamedPlaylistFile.writeText(original, StandardCharsets.UTF_8) }
        runCatching {
            if (renamedDirectory.exists()) {
                renamedDirectory.renameTo(currentDirectory)
            }
        }
        runCatching { renamedPlaylistFile.renameTo(currentPlaylistFile) }
        throw error
    }
}

private fun cleanupBrowserM3u8Artifacts(
    outputPlaylistFile: File?,
    packageDirectory: File?,
    reportedBytes: AtomicLong,
    onChunk: (Int) -> Unit,
) {
    runCatching { outputPlaylistFile?.delete() }
    packageDirectory?.let { runCatching { deleteBrowserM3u8PackageDirectory(it) } }
    var remaining = reportedBytes.getAndSet(0L).coerceAtLeast(0L)
    while (remaining > 0L) {
        val delta = minOf(remaining, Int.MAX_VALUE.toLong()).toInt()
        onChunk(-delta)
        remaining -= delta.toLong()
    }
}

private fun ensureBrowserM3u8Active(isCancelled: () -> Boolean) {
    if (isCancelled()) {
        throw CancellationException("Browser M3U8 download cancelled")
    }
}

private fun reportPlaylistBytes(bytes: Long, report: (Int) -> Unit) {
    var remaining = bytes
    while (remaining > 0L) {
        val delta = minOf(remaining, Int.MAX_VALUE.toLong()).toInt()
        report(delta)
        remaining -= delta.toLong()
    }
}
