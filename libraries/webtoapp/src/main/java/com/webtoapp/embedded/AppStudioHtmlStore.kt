package com.webtoapp.embedded

import com.webtoapp.data.model.HtmlConfig
import com.webtoapp.data.model.HtmlFile
import com.webtoapp.util.HtmlProjectHelper
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 新工程目录完全准备并校验成功后才交给数据库；任何失败或取消仅清理本次新建目录，
 * 绝不破坏已提交的旧版本工程。
 */
internal object AppStudioHtmlStore {
    private const val MAX_FILE_COUNT = 4_000
    private const val MAX_TOTAL_BYTES = 256L * 1024L * 1024L

    suspend fun prepare(
        context: android.content.Context,
        projectKey: String,
        entryFile: String,
        handoffDir: File?,
        inlineHtml: String?,
        inlineCss: String?,
        inlineJs: String?,
        enableJavaScript: Boolean = true,
        enableLocalStorage: Boolean = true,
        previous: HtmlConfig? = null,
        requireExplicitEntry: Boolean = false,
    ): HtmlConfig {
        val normalizedEntry = AppStudioInputs.relativeEntry(entryFile)
        val stagedSource = handoffDir?.let { File(it, "source") }?.takeIf { it.isDirectory }
        val oldSource = previous?.projectDir?.let(::File)?.takeIf { it.isDirectory }
        require(stagedSource != null || !inlineHtml.isNullOrBlank() || oldSource != null) {
            "INVALID_ARGUMENT: 必须提供 source_dir、html_file 或 html_content 之一"
        }
        val projectDir = File(File(context.filesDir, "html_projects"), projectKey)
        check(!projectDir.exists() && projectDir.mkdirs()) { "Cannot create new HTML project directory" }
        try {
            val source = stagedSource ?: oldSource
            var fileCount = 0
            var totalBytes = 0L
            source?.walkTopDown()?.forEach { file ->
                currentCoroutineContext().ensureActive()
                require(!Files.isSymbolicLink(file.toPath())) { "INVALID_ARGUMENT: 不允许符号链接" }
                val rel = file.relativeTo(source).invariantSeparatorsPath
                if (rel.isEmpty()) return@forEach
                val dest = AppStudioInputs.inside(projectDir, rel)
                if (file.isDirectory) {
                    check(dest.isDirectory || dest.mkdirs())
                } else {
                    fileCount++
                    require(fileCount <= MAX_FILE_COUNT) { "INVALID_ARGUMENT: HTML 工程文件数量超过 $MAX_FILE_COUNT 上限" }
                    totalBytes += file.length()
                    require(totalBytes <= MAX_TOTAL_BYTES) { "INVALID_ARGUMENT: HTML 工程总大小超过 256 MB 上限" }
                    dest.parentFile?.mkdirs()
                    file.copyTo(dest, overwrite = true)
                }
            }

            fun writeInline(name: String, content: String?) {
                if (content == null) return
                val target = AppStudioInputs.inside(projectDir, name)
                target.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
            }
            writeInline(normalizedEntry, inlineHtml)
            writeInline("styles.css", inlineCss)
            writeInline("script.js", inlineJs)

            val files = projectDir.walkTopDown()
                .filter { it.isFile }
                .map { file ->
                    val relName = file.relativeTo(projectDir).invariantSeparatorsPath
                    HtmlFile(
                        name = relName,
                        path = file.absolutePath,
                        type = HtmlProjectHelper.detectFileType(relName),
                    )
                }
                .toList()
                .sortedBy { it.name }

            require(files.isNotEmpty()) { "INVALID_ARGUMENT: HTML 工程目录为空" }
            val matchedExplicit = files.firstOrNull { it.name.equals(normalizedEntry, ignoreCase = true) }
            if (requireExplicitEntry && matchedExplicit == null) {
                throw IllegalArgumentException("INVALID_ARGUMENT: 指定的入口文件不存在：$normalizedEntry")
            }
            val resolvedEntry = when {
                matchedExplicit != null -> matchedExplicit.name
                files.any { it.name.equals("index.html", ignoreCase = true) } ->
                    files.first { it.name.equals("index.html", ignoreCase = true) }.name
                files.any { it.name.endsWith(".html", ignoreCase = true) || it.name.endsWith(".htm", ignoreCase = true) } ->
                    files.first { it.name.endsWith(".html", ignoreCase = true) || it.name.endsWith(".htm", ignoreCase = true) }.name
                else -> throw IllegalArgumentException("INVALID_ARGUMENT: 目录中未找到可用的 HTML 入口文件")
            }
            return HtmlConfig(
                projectId = projectKey,
                projectDir = projectDir.absolutePath,
                entryFile = resolvedEntry,
                files = files,
                enableJavaScript = enableJavaScript,
                enableLocalStorage = enableLocalStorage,
            )
        } catch (error: Throwable) {
            projectDir.deleteRecursively()
            throw error
        }
    }
}
