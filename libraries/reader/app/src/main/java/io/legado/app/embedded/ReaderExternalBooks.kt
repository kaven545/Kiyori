package io.legado.app.embedded

import android.content.Context
import io.legado.app.data.entities.Book
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isNotShelf

/** Provider 与 Web 管理共用检查；临时文档不能因为共用阅读数据库就被外部接口导出。 */
internal object ReaderExternalBooks {
    fun requireVisible(book: Book?) {
        require(book?.isNotShelf != true) { "文档临时阅读不对外共享" }
    }

    fun requireSave(context: Context, book: Book, stored: Book?) {
        requireVisible(book)
        requireVisible(stored)
        if (book.isLocal) ReaderExternalFiles.requireLocation(context, book.bookUrl,
            registeredContent = stored != null && !stored.isNotShelf && stored.bookUrl == book.bookUrl)
        listOfNotNull(book.coverUrl, book.customCoverUrl).filter { it.isNotBlank() }.forEach { location ->
            ReaderExternalFiles.requireLocation(context, location,
                registeredContent = stored != null && !stored.isNotShelf &&
                    (stored.coverUrl == location || stored.customCoverUrl == location))
        }
    }

    fun requireFileName(name: String) {
        require(name.isNotBlank() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() }) { "书籍文件名不能包含路径" }
    }
}
