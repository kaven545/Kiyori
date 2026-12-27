package io.legado.app.data.repository.manga

import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

class LocalMangaLoaderTest {

    @Test
    fun `directory subfolders become chapters and pages use natural order`() {
        val root = Files.createTempDirectory("local-manga-test").toFile()
        val cache = Files.createTempDirectory("local-manga-cache").toFile()
        try {
            val chapterOne = root.resolve("Chapter 1").apply { mkdirs() }
            chapterOne.resolve("10.jpg").writeBytes(byteArrayOf(1))
            chapterOne.resolve("2.jpg").writeBytes(byteArrayOf(2))
            val chapterTwo = root.resolve("Chapter 2").apply { mkdirs() }
            chapterTwo.resolve("1.png").writeBytes(byteArrayOf(3))
            val book = Book(
                type = BookType.local or BookType.image,
                bookUrl = root.absolutePath,
                name = "Comic",
                originName = root.name,
            )

            LocalMangaLoader(cache).use { loader ->
                assertTrue(loader.canRead(book) { error("directory opened as file") })
                assertTrue(loader.canRead(book.copy(bookUrl = root.toURI().toString())) {
                    error("file URI directory opened as file")
                })
                val page = chapterOne.resolve("2.jpg")
                assertTrue(loader.canRead(book.copy(bookUrl = page.absolutePath)))
                assertTrue(loader.canRead(book.copy(bookUrl = page.toURI().toString())))
                assertFalse(loader.canRead(book.copy(bookUrl = root.resolve("missing").absolutePath)))
                val chapters = loader.chapters(book)
                assertEquals(listOf("Chapter 1", "Chapter 2"), chapters.map { it.title })
                val pages = loader.load(book, chapters.first()).pages
                assertEquals(
                    listOf("2.jpg", "10.jpg"),
                    pages.map { it.imageUrl.substringAfterLast('/') })
                assertFalse(loader.load(book, chapters.last()).pages.isEmpty())
            }
        } finally {
            root.deleteRecursively()
            cache.deleteRecursively()
        }
    }

    @Test
    fun `every file probe closes even on EOF failure or cancellation`() {
        val book = Book(bookUrl = "comic.cbz", originName = "comic.cbz")
        LocalMangaLoader(File("unused")).use { loader ->
            var opened = 0
            var closed = 0
            fun probe(readByte: () -> Int) = loader.canRead(book) {
                opened++
                object : InputStream() {
                    override fun read() = readByte()
                    override fun close() {
                        closed++
                    }
                }
            }
            assertTrue(probe { 0 })
            assertFalse(probe { -1 })
            assertFalse(probe { throw IOException() })
            assertThrows(CancellationException::class.java) {
                probe { throw CancellationException() }
            }
            assertEquals(4, opened)
            assertEquals(opened, closed)
        }
    }
}
