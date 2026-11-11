package com.kiyori.feature.browser

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.isValidWebSessionBookmarkArchive
import com.kiyori.platform.logging.KiyoriLogger
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class BrowserBookmarkFiles(
    val busy: Boolean,
    val export: (WebSessionBookmarkArchive) -> Unit,
    val importFromFile: (secret: Boolean) -> Unit,
)

private const val BOOKMARK_ARCHIVE_FILE_LIMIT = 16 * 1024 * 1024
private val BookmarkFileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

/** 文件选择器只交接用户主动选择的备份；解析通过后整体交给原书签 owner 合并。 */
@Composable
internal fun rememberBrowserBookmarkFiles(onImport: (WebSessionBookmarkArchive, Boolean) -> Unit): BrowserBookmarkFiles {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importArchive by rememberUpdatedState(onImport)
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<WebSessionBookmarkArchive?>(null) }
    var pendingImportSecret by remember { mutableStateOf(false) }
    fun notify(text: String) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val archive = pendingExport
        pendingExport = null
        if (uri == null || archive == null) busy = false
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bytes = BookmarkFileJson.encodeToString(archive).toByteArray(Charsets.UTF_8)
                    require(bytes.size <= BOOKMARK_ARCHIVE_FILE_LIMIT) { "书签备份超过 16 MiB，请按文件夹分别导出" }
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入所选文件")
                    output.use { it.write(bytes) }
                }
                notify("书签备份已保存")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                KiyoriLogger.w("BrowserBookmarks", "Export failed: ${error.javaClass.simpleName}")
                notify(error.message?.takeIf { error is IllegalArgumentException } ?: "导出失败，请检查保存位置")
            } finally { busy = false }
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) busy = false
        else {
            val secret = pendingImportSecret
            scope.launch {
                try {
                    val archive = withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
                        val text = input.use(::readBrowserBookmarkArchiveText)
                        BookmarkFileJson.decodeFromString<WebSessionBookmarkArchive>(text).also {
                            require(isValidWebSessionBookmarkArchive(it)) { "书签备份格式无效" }
                        }
                    }
                    importArchive(archive, secret)
                    // owner 异步持久化；这里仅确认解析和交接，不能提前声称保存成功。
                    notify("书签备份已验证，已提交合并")
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) {
                    KiyoriLogger.w("BrowserBookmarks", "Import failed: ${error.javaClass.simpleName}")
                    notify("导入失败，请选择有效且不超过 16 MiB 的 Kiyori JSON 书签备份")
                } finally { busy = false }
            }
        }
    }
    return BrowserBookmarkFiles(busy, export = { archive ->
        if (!busy) {
            busy = true
            pendingExport = archive
            try { exportFile.launch("Kiyori-bookmarks.json") }
            catch (error: Exception) {
                busy = false; pendingExport = null
                KiyoriLogger.w("BrowserBookmarks", "Export picker failed: ${error.javaClass.simpleName}")
                notify("无法打开文件选择器")
            }
        }
    }, importFromFile = { secret ->
        if (!busy) {
            busy = true; pendingImportSecret = secret
            try { importFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            catch (error: Exception) {
                busy = false
                KiyoriLogger.w("BrowserBookmarks", "Import picker failed: ${error.javaClass.simpleName}")
                notify("无法打开文件选择器")
            }
        }
    })
}

/** 限制实际流读取量，不能信任文件提供方声明的大小或整文件 readBytes。 */
internal fun readBrowserBookmarkArchiveText(input: InputStream): String {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = input.read(buffer, 0, minOf(buffer.size, BOOKMARK_ARCHIVE_FILE_LIMIT + 1 - bytes.size()))
        if (read < 0) break
        bytes.write(buffer, 0, read)
        require(bytes.size() <= BOOKMARK_ARCHIVE_FILE_LIMIT) { "书签备份超过 16 MiB" }
    }
    return bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
}
