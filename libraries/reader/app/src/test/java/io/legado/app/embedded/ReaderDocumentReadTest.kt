package io.legado.app.embedded

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import io.legado.app.constant.BookType
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.repository.ImportBookSettingsRepository
import io.legado.app.domain.gateway.ImportBookSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.domain.gateway.ReadSettingsGateway
import io.legado.app.domain.model.settings.ReadSettings
import io.legado.app.domain.model.settings.OtherSettings
import io.legado.app.help.book.isNotShelf
import io.legado.app.help.config.AppConfigStore
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.localBook.EpubFile
import io.legado.app.model.localBook.TextFile
import io.legado.app.support.InMemoryAppDatabaseFixture
import io.legado.app.support.ShadowReaderPfdHelper
import kotlinx.coroutines.flow.flowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import splitties.init.injectAsAppCtx

/** 真实 URI/Room 交接回归；不以 Intent extras 断言代替主键、进度和书架语义。 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35],
    shadows = [ShadowReaderPfdHelper::class], instrumentedPackages = ["me.ag2s.base"])
class ReaderDocumentReadTest {
    private val ownerField = ReaderContextOwner::class.java.getDeclaredField("installed").apply { isAccessible = true }
    private var previousContext: Any? = null
    private lateinit var database: InMemoryAppDatabaseFixture
    private lateinit var provider: SourceProvider

    @Before fun setUp() {
        val application = RuntimeEnvironment.getApplication()
        previousContext = ownerField.get(null)
        // 与原版内存 Room fixture 相同，仅替换测试静态缓存，不增加生产回退/测试入口。
        ownerField.set(null, ReaderContext(application))
        appCtx.injectAsAppCtx()
        AppConfigStore.init(appCtx)
        database = InMemoryAppDatabaseFixture(appCtx)
        stopKoin()
        startKoin { modules(module {
            single<ReadSettingsGateway> { object : ReadSettingsGateway {
                override val currentSettings = ReadSettings()
                override val settings = flowOf(currentSettings)
                override suspend fun update(transform: (ReadSettings) -> ReadSettings) = Unit
            } }
            single<ImportBookSettingsGateway> { ImportBookSettingsRepository() }
            single<OtherSettingsGateway> { object : OtherSettingsGateway {
                override val currentSettings = OtherSettings()
                override val settings = flowOf(currentSettings)
                override suspend fun update(transform: (OtherSettings) -> OtherSettings) = Unit
            } }
        }) }
        provider = SourceProvider().apply {
            attachInfo(application, ProviderInfo().apply { authority = AUTHORITY; exported = false })
        }
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)
    }

    @After fun tearDown() {
        EpubFile.clear()
        TextFile.clear()
        if (::provider.isInitialized) provider.closeDescriptors()
        if (::database.isInitialized) database.close()
        stopKoin()
        ownerField.set(null, previousContext)
    }

    @Test fun temporaryReadReusesIdentityProgressAndChaptersAcrossSourceRevision() {
        val uri = provider.source("one", "小说.txt", "第一章\n原始内容")
        val book = LocalBook.openDocumentForReading(uri)
        assertTrue(book.isNotShelf)
        assertEquals(uri.toString(), book.bookUrl)
        assertEquals(1, appDb.bookDao.allBookCount)
        book.durChapterIndex = 3
        book.durChapterPos = 24
        appDb.bookDao.update(book)
        appDb.bookChapterDao.insert(BookChapter(bookUrl = book.bookUrl, url = "chapter", title = "已解析目录", index = 3))
        val revision = book.latestChapterTime
        provider.source("one", "小说.txt", "第一章\n修订内容")
        val reopened = LocalBook.openDocumentForReading(uri)
        assertTrue(reopened.isNotShelf)
        assertEquals(3, reopened.durChapterIndex)
        assertEquals(24, reopened.durChapterPos)
        assertEquals(revision, reopened.latestChapterTime)
        assertEquals("已解析目录", appDb.bookChapterDao.getChapter(book.bookUrl, 3)?.title)
        assertEquals(1, appDb.bookDao.allBookCount)
    }

    @Test fun startupMaintenanceCannotDeleteTxtHandoffAndOriginalTextIsReadable() {
        val uri = provider.source("startup-txt", "启动交接.txt", "第一章\n文档阅读正文。\n第二章\n继续阅读。")
        val handedOff = LocalBook.openDocumentForReading(uri)
        val remote = Book(bookUrl = "https://example.invalid/preview", name = "在线预览", type = BookType.text or BookType.notShelf)
        appDb.bookDao.insert(remote)
        // 与 MainViewModel 启动维护相同的真实 Room 操作，在正文读取之前完成。
        appDb.bookDao.deleteNotShelfBook()
        val resolved = requireNotNull(appDb.bookDao.getBook(handedOff.bookUrl))
        assertTrue(resolved.isNotShelf)
        assertNull(appDb.bookDao.getBook(remote.bookUrl))
        val chapters = TextFile.getChapterList(resolved)
        assertTrue(chapters.isNotEmpty())
        assertTrue(chapters.joinToString("\n") { TextFile.getContent(resolved, it) }.contains("文档阅读正文。"))
    }

    @Test fun existingShelfMembershipIsKeptAndSameNamedUrisRemainDistinct() {
        val first = provider.source("one", "同名.txt", "第一本")
        val second = provider.source("two", "同名.txt", "第二本")
        appDb.bookDao.insert(Book(bookUrl = first.toString(), type = BookType.text or BookType.local,
            name = "用户书名", group = 8, durChapterPos = 42))
        val existing = LocalBook.openDocumentForReading(first)
        assertFalse(existing.isNotShelf)
        assertEquals("用户书名", existing.name)
        assertEquals(8L, existing.group)
        assertEquals(42, existing.durChapterPos)
        assertTrue(LocalBook.openDocumentForReading(second).isNotShelf)
        assertEquals(2, appDb.bookDao.allBookCount)
    }

    @Test fun emptyAndUnsupportedDocumentsDoNotCreateBookRecords() {
        listOf(provider.source("empty", "空.txt", ""), provider.source("office", "办公.docx", "内容")).forEach {
            assertThrows(IllegalArgumentException::class.java) { LocalBook.openDocumentForReading(it) }
        }
        assertEquals(0, appDb.bookDao.allBookCount)
    }

    @Test fun epubDocumentUsesOriginalMetadataContentsAndSingleBookIdentity() {
        val entries = linkedMapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
            """.trimIndent(),
            "OEBPS/book.opf" to """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="book-id" version="2.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="book-id">reader-document-fixture</dc:identifier>
                    <dc:title>EPUB 文档交接</dc:title><dc:creator>测试作者</dc:creator><dc:language>zh</dc:language>
                  </metadata>
                  <manifest><item id="chapter" href="chapter.xhtml" media-type="application/xhtml+xml"/></manifest>
                  <spine><itemref idref="chapter"/></spine>
                </package>
            """.trimIndent(),
            "OEBPS/chapter.xhtml" to """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml"><head><title>第一章</title></head>
                <body><h1>第一章</h1><p>由原版 EPUB 引擎读取的正文。</p></body></html>
            """.trimIndent(),
        )
        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                entries.forEach { (path, text) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        val uri = provider.source("epub", "原文档.epub", bytes)
        val book = LocalBook.openDocumentForReading(uri)
        appDb.bookDao.deleteNotShelfBook()
        assertNotNull(appDb.bookDao.getBook(book.bookUrl))
        assertTrue(book.isNotShelf)
        assertEquals("EPUB 文档交接", book.name)
        assertEquals("测试作者", book.author)
        val chapters = EpubFile.getChapterList(book)
        assertEquals(1, chapters.size)
        assertEquals("第一章", chapters.single().title)
        assertTrue(EpubFile.getContent(book, chapters.single()).orEmpty().contains("由原版 EPUB 引擎读取的正文。"))
        assertEquals(uri.toString(), LocalBook.openDocumentForReading(uri).bookUrl)
        assertEquals(1, appDb.bookDao.allBookCount)
    }

    class SourceProvider : ContentProvider() {
        private val sources = mutableMapOf<String, Pair<File, String>>()
        private val descriptors = mutableListOf<ParcelFileDescriptor>()
        fun closeDescriptors() = descriptors.forEach { it.close() }
        fun source(id: String, name: String, text: String): Uri = source(id, name, text.toByteArray(Charsets.UTF_8))
        fun source(id: String, name: String, bytes: ByteArray): Uri {
            val file = File(requireNotNull(context).cacheDir, "reader-source-$id").apply { writeBytes(bytes) }
            sources[id] = file to name
            return Uri.parse("content://$AUTHORITY/book/$id")
        }
        override fun onCreate() = true
        override fun getType(uri: Uri) =
            if (sources.getValue(requireNotNull(uri.lastPathSegment)).second.endsWith(".epub")) "application/epub+zip" else "text/plain"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
            val (file, name) = sources.getValue(requireNotNull(uri.lastPathSegment))
            val columns = projection?.map { it }?.toTypedArray() ?: arrayOf(OpenableColumns.DISPLAY_NAME)
            return MatrixCursor(columns).apply { addRow(columns.map { when (it) {
                OpenableColumns.DISPLAY_NAME -> name
                OpenableColumns.SIZE -> file.length()
                Document.COLUMN_LAST_MODIFIED -> file.lastModified()
                Document.COLUMN_MIME_TYPE -> getType(uri)
                else -> null
            } }) }
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            require(mode == "r")
            return ParcelFileDescriptor.open(sources.getValue(requireNotNull(uri.lastPathSegment)).first, ParcelFileDescriptor.MODE_READ_ONLY)
                .also { descriptors += it }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("read only")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = error("read only")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = error("read only")
    }

    private companion object { const val AUTHORITY = "reader.test.documents" }
}
