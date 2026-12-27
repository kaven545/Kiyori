package io.legado.app.domain.usecase

import android.content.Context
import android.net.Uri
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.BookSourceRepository
import io.legado.app.domain.gateway.DownloadCacheSettingsGateway
import io.legado.app.help.http.decompressed
import io.legado.app.help.http.newCallResponseBody
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.http.text
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.isAbsUrl
import io.legado.app.utils.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.StringReader
import kotlin.coroutines.coroutineContext

class ImportBookshelfUseCase(
    private val context: Context,
    private val bookRepository: BookRepository,
    private val bookSourceRepository: BookSourceRepository,
    private val downloadCacheSettingsGateway: DownloadCacheSettingsGateway,
) {
    private val importing = Mutex()

    suspend fun import(str: String, groupId: Long) = importFrom(groupId) { str }

    suspend fun import(uri: Uri, groupId: Long) = importFrom(groupId) { uri.readText(context) }

    private suspend fun importFrom(
        groupId: Long,
        read: suspend () -> String,
    ): BookshelfImportReport = withContext(Dispatchers.IO) {
        if (!importing.tryLock()) {
            return@withContext BookshelfImportReport(issue = BookshelfImportIssue.BUSY)
        }
        try {
            val semaphore by lazy {
                Semaphore(downloadCacheSettingsGateway.currentSettings.threadCount.coerceAtLeast(1))
            }
            importBookshelfEntries<BookSourcePart, Book>(
                read = {
                    var text = read().trim()
                    val visited = mutableSetOf<String>()
                    while (text.isAbsUrl()) {
                        ensureActive()
                        require(visited.add(text))
                        text = okHttpClient.newCallResponseBody {
                            url(text)
                        }.decompressed().text().trim()
                    }
                    text
                },
                exists = { bookRepository.getBook(it.name, it.author) != null },
                sources = { bookSourceRepository.getAllEnabledPart() },
                search = { part, entry ->
                    semaphore.withPermit {
                        // 沿用 preciseSearchAwait 的过滤和首条终止，保留空结果与异常的区别。
                        val source = checkNotNull(part.getBookSource())
                        ensureActive()
                        WebBook.searchBookAwait(
                            source, entry.name,
                            filter = { name, author, _ -> entry.matches(name, author) },
                            shouldBreak = { it > 0 },
                        ).firstOrNull()?.let {
                            ensureActive()
                            it.toBook()
                        }
                    }
                },
                save = { book ->
                    if (groupId > 0) book.group = groupId
                    val existing = bookRepository.getBook(book.bookUrl)
                    ensureActive()
                    if (existing != null) {
                        bookRepository.update(book)
                    } else {
                        bookRepository.insert(book)
                    }
                    // Room 的 update 返回 Unit，查询和写入之间原记录可能已经被删除。
                    val stored = checkNotNull(bookRepository.getBook(book.bookUrl))
                    check(stored.name == book.name && stored.author == book.author)
                    if (groupId > 0) check(stored.group == groupId)
                }
            )
        } finally {
            importing.unlock()
        }
    }
}

enum class BookshelfImportIssue { BUSY, READ, INVALID, EMPTY, SOURCES, CHECK, SAVE_UNCONFIRMED }

data class BookshelfImportReport(
    val saved: Int = 0,
    val skipped: Int = 0,
    val unmatched: Int = 0,
    val searchFailed: Int = 0,
    val issue: BookshelfImportIssue? = null,
    val remaining: Int = 0,
)

internal data class BookshelfEntry(val name: String, val author: String) {
    fun matches(candidateName: String, candidateAuthor: String) =
        candidateName == name && candidateAuthor == author
}

private suspend fun decodeEntries(json: String): List<BookshelfEntry> {
    val entries = mutableListOf<BookshelfEntry>()
    JsonReader(StringReader(json)).use { reader ->
        reader.strictness = Strictness.STRICT
        reader.beginArray()
        while (reader.hasNext()) {
            coroutineContext.ensureActive()
            reader.beginObject()
            val seen = mutableSetOf<String>()
            var name: String? = null
            var author = ""
            while (reader.hasNext()) {
                val field = reader.nextName()
                if (field != "name" && field != "author" && field != "intro") {
                    reader.skipValue()
                    continue
                }
                require(seen.add(field))
                if (field != "name" && reader.peek() == JsonToken.NULL) {
                    reader.nextNull()
                    continue
                }
                // nextString 也能读取数字，必须先检查原始类型。
                require(reader.peek() == JsonToken.STRING)
                val value = reader.nextString()
                when (field) {
                    "name" -> name = value
                    "author" -> author = value
                }
            }
            reader.endObject()
            require(!name.isNullOrBlank())
            entries.add(BookshelfEntry(name, author))
        }
        reader.endArray()
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
    return entries
}

private suspend inline fun <T> importStep(block: () -> T): Result<T> {
    coroutineContext.ensureActive()
    return try {
        val result = block()
        coroutineContext.ensureActive()
        Result.success(result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        coroutineContext.ensureActive()
        Result.failure(failure)
    }
}

internal suspend fun <Source, Match : Any> importBookshelfEntries(
    read: suspend () -> String,
    exists: suspend (BookshelfEntry) -> Boolean,
    sources: suspend () -> List<Source>,
    search: suspend (Source, BookshelfEntry) -> Match?,
    save: suspend (Match) -> Unit,
): BookshelfImportReport {
    val json = importStep { read() }.getOrElse {
        return BookshelfImportReport(issue = BookshelfImportIssue.READ)
    }
    val entries = importStep { decodeEntries(json) }.getOrElse {
        return BookshelfImportReport(issue = BookshelfImportIssue.INVALID)
    }
    if (entries.isEmpty()) return BookshelfImportReport(issue = BookshelfImportIssue.EMPTY)

    val seen = mutableSetOf<BookshelfEntry>()
    var enabled: List<Source>? = null
    var report = BookshelfImportReport()
    for ((index, entry) in entries.withIndex()) {
        coroutineContext.ensureActive()
        val remaining = entries.size - index
        val duplicate = !seen.add(entry) || importStep { exists(entry) }.getOrElse {
            return report.copy(issue = BookshelfImportIssue.CHECK, remaining = remaining)
        }
        if (duplicate) {
            report = report.copy(skipped = report.skipped + 1)
            continue
        }
        val parts = enabled ?: importStep { sources().also { check(it.isNotEmpty()) } }.getOrElse {
            return report.copy(issue = BookshelfImportIssue.SOURCES, remaining = remaining)
        }.also { enabled = it }

        var failed = false
        var found: Match? = null
        for (part in parts) {
            found = importStep { search(part, entry) }.getOrElse {
                failed = true
                null
            }
            if (found != null) break
        }
        val book = found
        if (book == null) {
            report = if (failed) report.copy(searchFailed = report.searchFailed + 1)
            else report.copy(unmatched = report.unmatched + 1)
            continue
        }
        importStep { save(book) }.getOrElse {
            // 抛错前可能已经写入，停止并留待按主键复核。
            return report.copy(
                issue = BookshelfImportIssue.SAVE_UNCONFIRMED,
                remaining = remaining - 1,
            )
        }
        report = report.copy(saved = report.saved + 1)
    }
    return report
}
