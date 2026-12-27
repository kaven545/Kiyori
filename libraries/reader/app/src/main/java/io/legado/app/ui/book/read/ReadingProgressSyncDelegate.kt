package io.legado.app.ui.book.read

import io.legado.app.R
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.data.repository.BookRepository
import io.legado.app.domain.gateway.ProgressReadResult
import io.legado.app.domain.gateway.ReadingProgressPull
import io.legado.app.domain.usecase.GetReadingProgressUseCase
import io.legado.app.feature.reader.core.semantic.ReaderSemanticLocation
import io.legado.app.feature.reader.core.source.ReaderChapterSourceParser
import io.legado.app.feature.reader.platform.AndroidReaderHtmlSemanticTextResolver
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.isImage
import io.legado.app.help.book.isPdf
import io.legado.app.help.readaloud.cast.CastAssignmentStore
import io.legado.app.model.ReadBook
import io.legado.app.ui.config.readConfig.ReadConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一次点击只读一次。弹框持有原候选，确认时重新核对书架、目录和位置。 */
internal class MenuProgressPull(
    private val local: BookProgress,
    private val remote: ReadingProgressPull,
    private val currentBook: () -> Boolean,
    private val validTarget: suspend (BookProgress) -> Boolean,
    private val showConfirmation: (BookProgress, MenuProgressPull) -> Unit,
    private val navigate: (BookProgress) -> Unit,
    private val toast: (Int) -> Unit,
) {
    private var pending: BookProgress? = null

    private suspend fun current(): Boolean {
        currentCoroutineContext().ensureActive()
        return currentBook() && remote.isCurrent()
    }

    suspend fun pull() {
        if (!current()) return
        val result = withContext(Dispatchers.IO) { remote.read() }
        if (!current()) return
        when (result) {
            ProgressReadResult.Absent -> toast(R.string.not_available)
            ProgressReadResult.Failed -> toast(R.string.download_error)
            is ProgressReadResult.Found -> {
                val candidate = with(result.progress) {
                    BookProgress(name, author, durChapterIndex, durChapterPos, durChapterTime, durChapterTitle)
                }
                val order = compareValuesBy(candidate, local, BookProgress::durChapterIndex, BookProgress::durChapterPos)
                if (!valid(candidate)) return
                when {
                    order > 0 -> applyCandidate(candidate)
                    order == 0 -> toast(R.string.sync_book_progress_success)
                    else -> {
                        pending = candidate
                        showConfirmation(candidate, this)
                    }
                }
            }
        }
    }

    fun dismiss() {
        pending = null
    }

    suspend fun confirm(progress: BookProgress) {
        if (pending !== progress) return
        pending = null
        if (current() && valid(progress)) applyCandidate(progress)
    }

    private suspend fun valid(progress: BookProgress): Boolean {
        val valid = try {
            progress.name == local.name && progress.author == local.author &&
                progress.durChapterIndex >= 0 && progress.durChapterPos >= 0 && validTarget(progress)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!current()) return false
        if (!valid) toast(R.string.download_error)
        return valid
    }

    private fun applyCandidate(candidate: BookProgress) {
        navigate(candidate)
        toast(R.string.sync_book_progress_success)
    }
}

/**
 * 云端阅读进度同步域：让 [ReadBookUiState.isReadingProgressSyncConfigured] 反映**当前**
 * 的云端可用性，而不是开书那一瞬间的快照。
 *
 * `AppWebDav` 的 WebDAV 初始化走网络（校验授权 + 建目录），只由 App 启动时的设置流触发。
 * 开书早于初始化完成、或初始化失败一次，`syncFromReadBook` 投影出的 false 就没有任何路径
 * 会被纠正——阅读界面的「拉取云端进度 / 覆盖云端进度」永久消失。上游是 View 菜单，
 * `onPrepareOptionsMenu` 每次开菜单都重算 `AppWebDav.isOk`；Compose 侧没有这个时机，
 * 故在这里订阅状态流，并在开菜单时补一次初始化。
 *
 * 与 [ReadReplaceRuleDelegate] 同形，自己开订阅，不需要宿主显式 `start`。
 */
class ReadingProgressSyncDelegate(
    private val scope: CoroutineScope,
    private val getReadingProgressUseCase: GetReadingProgressUseCase,
    private val bookRepository: BookRepository,
    private val dialog: () -> ReadBookDialog?,
    private val ask: (BookProgress) -> Unit,
    private val toast: (Int) -> Unit,
    private val host: Host,
) {
    private var job: Job? = null
    private var confirmation: MenuProgressPull? = null

    fun pull() {
        if (dialog() != null) return
        job?.cancel()
        dismiss()
        val book = ReadBook.book ?: return
        val url = book.bookUrl
        val snapshot = ReadBook.snapshot.value
        val generation = ReadBook.readerPaginationGeneration
        val saved = BookProgress(book)
        val local = saved.copy(durChapterIndex = ReadBook.durChapterIndex, durChapterPos = ReadBook.durChapterPos)
        val count = ReadBook.chapterSize
        val remote = getReadingProgressUseCase.beginPull(local.name, local.author)
        if (remote == null || !ReadBook.inBookshelf || book.isImage || book.isPdf) {
            toast(R.string.download_error)
            return
        }
        val request = MenuProgressPull(
            local, remote,
            currentBook = {
                ReadBook.book === book && book.bookUrl == url && ReadBook.inBookshelf &&
                    ReadBook.snapshot.value === snapshot && ReadBook.readerPaginationGeneration == generation &&
                    ReadBook.chapterSize == count && ReadBook.durChapterIndex == local.durChapterIndex &&
                    ReadBook.durChapterPos == local.durChapterPos && BookProgress(book) == saved
            },
            validTarget = { validTarget(url, book, count, it) },
            showConfirmation = { progress, owner ->
                if (dialog() == null) {
                    confirmation = owner
                    ask(progress)
                }
            },
            navigate = ReadBook::setProgress,
            toast = toast,
        )
        job = scope.launch { request.pull() }
    }

    fun confirm(progress: BookProgress) {
        if ((dialog() as? ReadBookDialog.SureSyncProgress)?.progress !== progress) return
        val request = confirmation ?: return
        confirmation = null
        job = scope.launch { request.confirm(progress) }
    }

    fun dismiss() {
        confirmation?.dismiss()
        confirmation = null
    }

    private suspend fun validTarget(url: String, book: Book, count: Int, progress: BookProgress): Boolean {
        val index = progress.durChapterIndex
        if (index !in 0 until count || index >= ReadBook.simulatedChapterSize) return false
        val match = bookRepository.getShelfBookSummaries().singleOrNull {
            it.name == progress.name && it.author == progress.author
        }
        if (match?.bookUrl != url || bookRepository.getChapterCount(url) != count) return false
        val chapter = bookRepository.getChapter(url, index) ?: return false
        val input = ReadBook.readerChapterInputFor(index)?.takeIf {
            it.book === book && it.chapter.bookUrl == url && it.chapter.url == chapter.url
        }
        return withContext(Dispatchers.IO) {
            val processor = ContentProcessor.get(book)
            val settings = processor.captureSettings()
            val title = chapter.getDisplayTitle(
                processor.getTitleReplaceRules(), book.getUseReplaceRule(settings.replaceEnableDefault),
                chineseConverterType = settings.chineseConverterType,
            )
            if (!progress.durChapterTitle.isNullOrBlank() &&
                progress.durChapterTitle != title && progress.durChapterTitle != chapter.title
            ) return@withContext false
            val content = input?.source?.semanticContent ?: run {
                // 仅检查已落盘的正文。通用读取会修复空缓存或打开远程归档，呈现层也可能重新读源。
                val file = BookHelp.getChapterContentFile(book, chapter)
                if (!file.isFile || file.length() == 0L) return@withContext false
                val raw = file.readBytes().decodeToString(throwOnInvalidSequence = true)
                if (raw.isEmpty()) return@withContext false
                val body = processor.getContent(book, chapter, raw, includeTitle = false,
                    paragraphIndent = null, settings = settings, includePresentation = false)
                ReaderChapterSourceParser.parse(
                    chapterIndex = index, title = "", paragraphs = body.textList,
                    includeTitle = false,
                    adaptSpecialStyle = settings.adaptSpecialStyle,
                    htmlSemanticTextResolver = AndroidReaderHtmlSemanticTextResolver,
                    castLabels = if (ReadConfig.multiRoleCast) CastAssignmentStore.labelsForChapter(url, index) else emptyMap(),
                ).semanticContent
            }
            ReaderSemanticLocation.isValidOffset(content, progress.durChapterPos)
        }
    }

    /** 把云端可用性写回 UiState（菜单可见性直接读它）。 */
    fun interface Host {
        fun setSyncConfigured(configured: Boolean)
    }

    /** 订阅云端可用性变更（StateFlow 会立刻回放当前值，晚订阅也不会漏掉初始态）。 */
    fun start() {
        scope.launch {
            getReadingProgressUseCase.isConfiguredFlow.collect(host::setSyncConfigured)
        }
    }

    /** 打开阅读菜单时补齐云端配置（上游 `onPrepareOptionsMenu` 的重算时机）。初始化走网络，故在 IO。 */
    fun ensureConfigured() {
        scope.launch(Dispatchers.IO) {
            getReadingProgressUseCase.ensureConfigured()
        }
    }

    /**
     * 菜单点击路径用：必须**等**初始化结束再落真正的读写，否则首次点击会撞上
     * `authorization` 仍为空而被静默丢弃（上传只返回 false，界面上没有任何反馈）。
     */
    suspend fun ensureConfiguredNow() {
        withContext(Dispatchers.IO) {
            getReadingProgressUseCase.ensureConfigured()
        }
    }
}
