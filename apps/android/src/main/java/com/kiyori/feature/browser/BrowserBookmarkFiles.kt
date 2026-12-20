package com.kiyori.feature.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkArchive
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.isValidWebSessionBookmarkArchive
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.browser.browser.BookmarkArchiveIO
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream

internal data class BrowserBookmarkFiles(
    val busy: Boolean,
    val export: (snapshot: () -> WebSessionBookmarkArchive) -> Unit,
    val importFromFile: (secret: Boolean) -> Unit,
    val copy: (snapshot: () -> WebSessionBookmarkArchive, publish: (String) -> Unit) -> Unit,
)

private val BookmarkFileJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

internal fun decodeBookmarkArchive(raw: String): WebSessionBookmarkArchive {
    BookmarkArchiveIO.checkText(raw)
    val archive = BookmarkFileJson.decodeFromString<WebSessionBookmarkArchive>(raw.removePrefix("\uFEFF"))
    require(isValidWebSessionBookmarkArchive(archive)) { "书签备份格式无效" }
    return archive
}

@OptIn(ExperimentalSerializationApi::class)
internal fun encodeBookmarkArchive(
    archive: WebSessionBookmarkArchive,
    clipboard: Boolean,
): BookmarkArchiveIO.Buffer {
    require(isValidWebSessionBookmarkArchive(archive)) { "书签目录或地址无效" }
    // 一个 UTF-16 单元最多编码成三个 UTF-8 字节。编码结束后再核对准确字符数。
    val limit = if (clipboard) BookmarkArchiveIO.CLIPBOARD_CHARS * 3 else BookmarkArchiveIO.MAX_BYTES
    return BookmarkArchiveIO.Buffer(limit).also { BookmarkFileJson.encodeToStream(archive, it) }
}

private enum class BookmarkPicker { IMPORT_NORMAL, IMPORT_SECRET, EXPORT }

/** 未持有选择请求时拒绝迟到结果。不可用当前空间或新一轮书签列表代替原目标。 */
@Composable
internal fun rememberBrowserBookmarkFiles(
    notify: (String) -> Unit,
    onImport: suspend (WebSessionBookmarkArchive, Boolean) -> Unit,
): BrowserBookmarkFiles {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importArchive by rememberUpdatedState(onImport)
    val feedback by rememberUpdatedState(notify)
    var working by remember { mutableStateOf(false) }
    var picker by rememberSaveable { mutableStateOf<BookmarkPicker?>(null) }
    // Activity 重建可恢复目标空间。多 MiB 的书签快照绝不能写入 savedInstanceState。
    var pendingExport by remember { mutableStateOf<BookmarkArchiveIO.Buffer?>(null) }

    fun runTransfer(failureMessage: String, action: suspend () -> Unit) {
        if (working || picker != null) return
        working = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (limit: BookmarkArchiveIO.LimitExceeded) {
                feedback(failureMessage)
            } catch (failure: Exception) {
                KiyoriLogger.w("BrowserBookmarks", "Transfer failed: ${failure.javaClass.simpleName}")
                feedback("书签操作失败，请检查备份格式和文件访问权限")
            } finally {
                working = false
            }
        }
    }

    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (picker != BookmarkPicker.EXPORT) return@rememberLauncherForActivityResult
        val buffer = pendingExport
        pendingExport = null
        picker = null
        if (uri == null) return@rememberLauncherForActivityResult
        if (buffer == null) {
            feedback("界面已重新创建，原备份未写入，请重新导出")
            return@rememberLauncherForActivityResult
        }
        runTransfer("备份超过 16 MiB，请按文件夹导出") {
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入所选文件")
                output.use { buffer.copyTo(it) }
            }
            feedback("书签备份已保存")
        }
    }

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val secret = when (picker) {
            BookmarkPicker.IMPORT_SECRET -> true
            BookmarkPicker.IMPORT_NORMAL -> false
            else -> return@rememberLauncherForActivityResult
        }
        picker = null
        if (uri == null) return@rememberLauncherForActivityResult
        runTransfer("书签备份超过 16 MiB，未导入") {
            val archive = withContext(Dispatchers.IO) {
                val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
                decodeBookmarkArchive(input.use(::readBrowserBookmarkArchiveText))
            }
            importArchive(archive, secret)
            feedback(if (secret) "书签已导入秘密空间" else "书签已导入普通空间")
        }
    }

    return BrowserBookmarkFiles(
        busy = working || picker != null,
        export = { snapshot ->
            runTransfer("备份超过 16 MiB，请按文件夹导出") {
                pendingExport = withContext(Dispatchers.Default) { encodeBookmarkArchive(snapshot(), clipboard = false) }
                picker = BookmarkPicker.EXPORT
                try {
                    exportFile.launch("Kiyori-bookmarks.json")
                } catch (failure: Exception) {
                    pendingExport = null
                    picker = null
                    throw failure
                }
            }
        },
        importFromFile = { secret ->
            if (!working && picker == null) {
                picker = if (secret) BookmarkPicker.IMPORT_SECRET else BookmarkPicker.IMPORT_NORMAL
                try {
                    importFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (failure: Exception) {
                    picker = null
                    KiyoriLogger.w("BrowserBookmarks", "Picker failed: ${failure.javaClass.simpleName}")
                    feedback("无法打开文件选择器")
                }
            }
        },
        copy = { snapshot, publish ->
            runTransfer("备份较大，请使用“导出书签文件”") {
                val text = withContext(Dispatchers.Default) {
                    encodeBookmarkArchive(snapshot(), clipboard = true).clipboardText()
                }
                publish(text)
                feedback("书签已复制到剪贴板")
            }
        },
    )
}

internal fun readBrowserBookmarkArchiveText(input: InputStream): String = BookmarkArchiveIO.read(input)
