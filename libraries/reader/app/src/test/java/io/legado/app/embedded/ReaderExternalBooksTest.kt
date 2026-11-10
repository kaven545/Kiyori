package io.legado.app.embedded

import android.app.Application
import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderExternalBooksTest {
    private val context get() = ReaderContext(RuntimeEnvironment.getApplication())

    @Test fun registeredShelfContentAndNetworkBooksKeepTheirExternalApi() {
        val local = Book(bookUrl = "content://books.provider/book.epub", type = BookType.local,
            customCoverUrl = "content://books.provider/cover.png")
        ReaderExternalBooks.requireSave(context, local.copy(durChapterIndex = 7), local)
        ReaderExternalBooks.requireSave(context,
            Book(bookUrl = "https://example.invalid/book", origin = "https://example.invalid",
                coverUrl = "https://example.invalid/cover.jpg"), null)
        ReaderExternalBooks.requireFileName("小说与漫画 [1].epub")
    }

    @Test fun temporaryDocumentCannotBeReadOverwrittenOrPromotedThroughExternalApi() {
        val draft = Book(bookUrl = "content://host.reader.documents/book/draft.txt",
            type = BookType.local or BookType.notShelf)
        assertThrows(IllegalArgumentException::class.java) { ReaderExternalBooks.requireVisible(draft) }
        assertThrows(IllegalArgumentException::class.java) { ReaderExternalBooks.requireSave(context, draft, null) }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderExternalBooks.requireSave(context, draft.copy(type = BookType.local), draft)
        }
    }

    @Test fun newExternalBooksCannotReadHostFilesOrSmuggleUnregisteredCoverUris() {
        val host = RuntimeEnvironment.getApplication()
        val privateFile = File(host.filesDir, "secret.txt").absolutePath
        listOf(
            Book(bookUrl = privateFile, type = BookType.local),
            Book(bookUrl = "content://${host.packageName}.reader.documents/book/draft.txt", type = BookType.local),
            Book(bookUrl = "https://example.invalid/book", coverUrl = privateFile),
            Book(bookUrl = "https://example.invalid/book", customCoverUrl = "content://other.provider/private"),
        ).forEach { book ->
            assertThrows(book.toString(), IllegalArgumentException::class.java) {
                ReaderExternalBooks.requireSave(context, book, null)
            }
        }
    }

    @Test fun uploadNamesCannotEscapeTheSelectedBookDirectory() {
        listOf("", " ", ".", "..", "../host.txt", "/data/private", "a\\b.txt", "file:book.txt", "a\u0000.txt").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { ReaderExternalBooks.requireFileName(it) }
        }
    }
}
