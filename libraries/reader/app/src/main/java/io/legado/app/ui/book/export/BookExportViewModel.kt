package io.legado.app.ui.book.export

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookGroup
import io.legado.app.data.repository.BookGroupRepository
import io.legado.app.data.repository.BookRepository
import io.legado.app.domain.gateway.BookExportSettingsGateway
import io.legado.app.domain.model.settings.BookExportSettings
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isVideo
import io.legado.app.service.ExportBookService
import io.legado.app.utils.ACache
import io.legado.app.utils.FileDoc
import io.legado.app.utils.checkWrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

const val EXPORT_BOOK_PATH_CACHE_KEY = "exportBookPath"

data class BookExportItem(
    val book: Book,
    val cachedChapterCount: Int,
    val totalChapterCount: Int,
    val isLocalBook: Boolean,
    val isExporting: Boolean,
    val exportProgress: Int,
    val exportMessage: String?,
) {
    val bookUrl: String get() = book.bookUrl
    val hasExportableContent: Boolean get() = isLocalBook || cachedChapterCount > 0
    val cacheFraction: Float
        get() = if (totalChapterCount <= 0) {
            if (isLocalBook) 1f else 0f
        } else {
            (cachedChapterCount.toFloat() / totalChapterCount.toFloat()).coerceIn(0f, 1f)
        }
    val exportFraction: Float
        get() = if (!isExporting || totalChapterCount <= 0) {
            0f
        } else {
            (exportProgress.toFloat() / totalChapterCount.toFloat()).coerceIn(0f, 1f)
        }
}

data class BookExportUiState(
    val items: List<BookExportItem> = emptyList(),
    val groups: List<BookGroup> = emptyList(),
    val settings: BookExportSettings = BookExportSettings(),
    val exportDirPath: String = "",
    val exportDirDisplayName: String = "",
    val isExportDirWritable: Boolean = false,
    val selectedBookUrls: Set<String> = emptySet(),
    val isLoading: Boolean = true,
) {
    val exportFormatLabel: String get() = if (settings.exportType == 1) "EPUB" else "TXT"
    val isEpubFormat: Boolean get() = settings.exportType == 1
    val isCustomEpubExport: Boolean get() = settings.exportType == 1 && settings.enableCustomExport
    val activeExportCount: Int get() = items.count { it.isExporting }
    val exportableBookCount: Int get() = items.count { it.hasExportableContent }
}

sealed interface BookExportEffect {
    data class ShowMessage(val message: String) : BookExportEffect
}

class BookExportViewModel(
    private val bookRepository: BookRepository,
    private val bookGroupRepository: BookGroupRepository,
    private val bookExportSettingsGateway: BookExportSettingsGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BookExportUiState(
            settings = bookExportSettingsGateway.currentSettings,
        )
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<BookExportEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    private val cachedCountMap = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val exportRefreshTick = MutableStateFlow(0L)
    private var latestBooks: List<Book> = emptyList()

    init {
        refreshExportDirectory()

        viewModelScope.launch {
            bookExportSettingsGateway.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }

        viewModelScope.launch {
            ExportBookService.exportBookUpdateFlow.collect {
                exportRefreshTick.update { it + 1L }
            }
        }

        viewModelScope.launch {
            combine(
                bookRepository.getAllBooks(),
                bookGroupRepository.flowSelect(),
                cachedCountMap,
                exportRefreshTick,
            ) { books, groups, cacheMap, _ ->
                val exportableBooks = books.filterNot { it.isVideo }
                latestBooks = exportableBooks
                val items = exportableBooks.map { book ->
                    val isLocal = book.isLocal
                    val total = book.totalChapterNum.coerceAtLeast(0)
                    val cached = if (isLocal) {
                        total
                    } else {
                        (cacheMap[book.bookUrl] ?: 0).coerceAtMost(total.coerceAtLeast(cacheMap[book.bookUrl] ?: 0))
                    }
                    val progress = ExportBookService.exportProgress[book.bookUrl]
                    val msg = ExportBookService.exportMsg[book.bookUrl]
                    BookExportItem(
                        book = book,
                        cachedChapterCount = cached,
                        totalChapterCount = total,
                        isLocalBook = isLocal,
                        isExporting = progress != null,
                        exportProgress = progress ?: 0,
                        exportMessage = msg,
                    )
                }
                Triple(items, groups.filter { it.groupId > 0L }, exportableBooks)
            }.collect { (items, groups, books) ->
                val validUrls = items.mapTo(hashSetOf()) { it.bookUrl }
                _uiState.update { current ->
                    current.copy(
                        items = items,
                        groups = groups,
                        selectedBookUrls = current.selectedBookUrls.filterTo(linkedSetOf()) { it in validUrls },
                        isLoading = false,
                    )
                }
                if (cachedCountMap.value.isEmpty() && books.isNotEmpty()) {
                    refreshCachedCounts(books)
                }
            }
        }
    }

    fun refreshAll() {
        refreshExportDirectory()
        refreshCachedCounts(latestBooks)
        exportRefreshTick.update { it + 1L }
    }

    fun refreshExportDirectory() {
        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = ACache.get().getAsString(EXPORT_BOOK_PATH_CACHE_KEY).orEmpty()
            val writable = savedPath.isNotBlank() && runCatching {
                FileDoc.fromDir(savedPath).checkWrite()
            }.getOrDefault(false)
            val display = formatExportPathDisplay(savedPath)
            _uiState.update {
                it.copy(
                    exportDirPath = savedPath,
                    exportDirDisplayName = display,
                    isExportDirWritable = writable,
                )
            }
        }
    }

    fun saveExportDirectory(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            ACache.get().put(EXPORT_BOOK_PATH_CACHE_KEY, path)
            val writable = path.isNotBlank() && runCatching {
                FileDoc.fromDir(path).checkWrite()
            }.getOrDefault(false)
            val display = formatExportPathDisplay(path)
            _uiState.update {
                it.copy(
                    exportDirPath = path,
                    exportDirDisplayName = display,
                    isExportDirWritable = writable,
                )
            }
            if (writable) {
                _effects.tryEmit(BookExportEffect.ShowMessage("导出目录已更新：$display"))
            } else {
                _effects.tryEmit(BookExportEffect.ShowMessage("所选目录暂无写入权限，请重新选择"))
            }
        }
    }

    private fun refreshCachedCounts(books: List<Book>) {
        if (books.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val counts = HashMap<String, Int>(books.size)
            books.forEach { book ->
                counts[book.bookUrl] = if (book.isLocal) {
                    book.totalChapterNum.coerceAtLeast(0)
                } else {
                    runCatching { BookHelp.getChapterFiles(book).size }.getOrDefault(0)
                }
            }
            cachedCountMap.value = counts
        }
    }

    fun toggleBookSelection(bookUrl: String) {
        _uiState.update { state ->
            val next = state.selectedBookUrls.toMutableSet()
            if (!next.add(bookUrl)) next.remove(bookUrl)
            state.copy(selectedBookUrls = next)
        }
    }

    fun selectBookUrls(bookUrls: Collection<String>) {
        _uiState.update { state ->
            state.copy(selectedBookUrls = bookUrls.toCollection(linkedSetOf()))
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedBookUrls = emptySet()) }
    }

    fun setExportType(exportType: Int) {
        val normalized = if (exportType == 1) 1 else 0
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportType = normalized) }
        }
    }

    fun setExportCharset(charsetName: String): Boolean {
        val trimmed = charsetName.trim()
        val isSupported = trimmed.isNotEmpty() && runCatching { Charset.isSupported(trimmed) }.getOrDefault(false)
        if (!isSupported) {
            _effects.tryEmit(BookExportEffect.ShowMessage("不支持的文字编码：$trimmed"))
            return false
        }
        val canonical = runCatching { Charset.forName(trimmed).name() }.getOrDefault(trimmed)
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportCharset = canonical) }
        }
        return true
    }

    fun setUseReplace(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportUseReplace = enabled) }
        }
    }

    fun setNoChapterName(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportNoChapterName = enabled) }
        }
    }

    fun setExportPictureFile(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportPictureFile = enabled) }
        }
    }

    fun setEnableCustomExport(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(enableCustomExport = enabled) }
        }
    }

    fun setParallelExport(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(parallelExportBook = enabled) }
        }
    }

    fun setExportToWebDav(enabled: Boolean) {
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(exportToWebDav = enabled) }
        }
    }

    fun setBookExportFileName(rule: String?) {
        val normalized = rule?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(bookExportFileName = normalized) }
        }
    }

    fun setEpisodeExportFileName(rule: String) {
        val normalized = rule.trim()
        viewModelScope.launch {
            bookExportSettingsGateway.update { it.copy(episodeExportFileName = normalized) }
        }
    }

    companion object {
        fun formatExportPathDisplay(rawPath: String): String {
            if (rawPath.isBlank()) return "尚未选择导出目录"
            if (!rawPath.startsWith("content://")) {
                return rawPath
            }
            val decoded = runCatching { Uri.decode(rawPath) }.getOrDefault(rawPath)
            val primaryIdx = decoded.lastIndexOf("primary:")
            if (primaryIdx >= 0) {
                val relative = decoded.substring(primaryIdx + "primary:".length).trimStart('/')
                return if (relative.isEmpty()) "内部存储根目录" else "内部存储 / $relative"
            }
            val treeIdx = decoded.lastIndexOf("/tree/")
            if (treeIdx >= 0) {
                return decoded.substring(treeIdx + "/tree/".length)
            }
            return decoded
        }
    }
}
