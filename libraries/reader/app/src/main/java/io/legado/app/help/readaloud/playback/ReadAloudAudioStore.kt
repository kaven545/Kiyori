package io.legado.app.help.readaloud.playback

import io.legado.app.data.appDb
import io.legado.app.data.entities.ReadAloudAudioDownload
import io.legado.app.embedded.appCtx
import io.legado.app.utils.MD5Utils
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * 听书音频的下载区。
 *
 * 文件按书放在 `filesDir/readAloudAudio/<bookUrl 的 md5>/`，文件名沿用朗读缓存那一套
 * （引擎 + 语速 + 句子文本的 md5，`.mp3`）。正因为名字一致，朗读侧只要在这两个目录里
 * 找到同名文件就直接播，不用再联网——「下载过的章节点朗读就是播下载好的」。
 *
 * 为什么不共用 `externalCacheDir/httpTTS`：那一个是**缓存**，退出朗读会按设置清、
 * 系统存储紧张也会回收，下载的东西不能被清掉；而且删除要能精确到章，所以文件名清单
 * 记在 `read_aloud_audio_downloads` 表里（文件名是内容哈希，反推不出属于哪一章）。
 */
object ReadAloudAudioStore {

    /**
     * 无声占位音频的大小：合成失败时落的那份 `R.raw.silent_sound`，字节数和资源完全一致。
     *
     * 认不出它就会被它骗：一句合成失败留下 2160 字节的空壳，之后朗读在缓存或下载区
     * 认到同名文件，当成「已经有音频了」不再重新合成，这一句永远只有 0.1 秒空白。
     */
    private const val SILENT_SOUND_BYTES = 2160L

    /** 这份文件是不是无声占位（不是真音频）。 */
    fun isSilentPlaceholder(file: File?): Boolean =
        file != null && file.length() == SILENT_SOUND_BYTES

    /** 下载进度：章节和句子两条，界面要同时显示。 */
    data class Progress(
        val running: Boolean = false,
        val bookUrl: String = "",
        val chapterTotal: Int = 0,
        val chapterDone: Int = 0,
        val currentChapter: String = "",
        val sentenceTotal: Int = 0,
        val sentenceDone: Int = 0,
        val failed: Int = 0,
    ) {
        val chapterFraction: Float
            get() = if (chapterTotal <= 0) 0f else chapterDone.toFloat() / chapterTotal
        val sentenceFraction: Float
            get() = if (sentenceTotal <= 0) 0f else sentenceDone.toFloat() / sentenceTotal
    }

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress

    /** 开一批下载：只写内存状态，界面点下按钮立刻就能看到「进行中」。 */
    fun beginDownload(bookUrl: String, chapterTotal: Int) {
        _progress.value = Progress(
            running = true,
            bookUrl = bookUrl,
            chapterTotal = chapterTotal.coerceAtLeast(1),
        )
    }

    /**
     * 进度一律走原子改写。
     *
     * 章级（一章开始/结束）和句级（每合成完一句）更新来自不同协程，
     * 「读 value 再 copy 回去」会互相覆盖：章数回退、失败数被旧快照抹掉。
     */
    fun updateProgress(transform: (Progress) -> Progress) {
        _progress.update(transform)
    }

    fun finishProgress() {
        _progress.update { it.copy(running = false) }
    }

    private fun dirOf(bookUrl: String): File = File(
        appCtx.filesDir,
        "readAloudAudio".plus(File.separator).plus(MD5Utils.md5Encode16(bookUrl)),
    )

    private fun File.isDownloadedAudio() = isFile && length() > 0L && !isSilentPlaceholder(this)

    /** 旧下载沿用原文件名和占位判据。新下载在提交前不会出现在这个路径。 */
    fun downloadedFile(bookUrl: String?, fileName: String): File? {
        if (bookUrl.isNullOrEmpty()) return null
        val file = File(dirOf(bookUrl), "$fileName.mp3")
        return file.takeIf { it.isDownloadedAudio() }
    }

    /** 把合成在缓存目录里的那份复制进下载区（缓存会被清，下载区不会）。 */
    suspend fun saveFrom(bookUrl: String, fileName: String, source: File): File? =
        publishDownload(source, File(dirOf(bookUrl), "$fileName.mp3"))

    private class Publication {
        val mutex = Mutex()
        var users = 0
    }

    private val publications = mutableMapOf<File, Publication>()

    internal suspend fun publishDownload(
        source: File,
        target: File,
        open: suspend (File) -> InputStream = { it.inputStream() },
    ): File? {
        // 等待者也占用登记。持锁者取消时，后来者仍须在同一把锁上排队。
        val publication = synchronized(publications) {
            publications.getOrPut(target) { Publication() }.also { it.users++ }
        }
        try {
            return publication.mutex.withLock {
                currentCoroutineContext().ensureActive()
                if (target.isDownloadedAudio()) return@withLock target
                stageDownload(source, target, open)
            }
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            return null
        } catch (_: SecurityException) {
            currentCoroutineContext().ensureActive()
            return null
        } finally {
            synchronized(publications) {
                publication.users--
                if (publication.users == 0) publications.remove(target)
            }
        }
    }

    private suspend fun stageDownload(
        source: File,
        target: File,
        open: suspend (File) -> InputStream,
    ): File? {
        val context = currentCoroutineContext()
        val path = source.toPath()
        val before = Files.readAttributes(path, BasicFileAttributes::class.java)
        val expected = before.size()
        if (!before.isRegularFile || expected <= 0L || expected == SILENT_SOUND_BYTES) return null
        val dir = target.parentFile ?: return null
        Files.createDirectories(dir.toPath())
        val part = File.createTempFile("sentence-", ".part", dir)
        var published = false
        try {
            var copied = 0L
            open(source).use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        context.ensureActive()
                        if (count < 0) break
                        if (count == 0 || count > expected - copied) return null
                        output.write(buffer, 0, count)
                        copied += count
                    }
                }
            }
            // 必须等读写双方都成功关闭。源被清理、改写或替换时不能把片段当完整音频。
            context.ensureActive()
            val after = Files.readAttributes(path, BasicFileAttributes::class.java)
            if (copied != expected || part.length() != expected || after.size() != expected ||
                before.lastModifiedTime() != after.lastModifiedTime() || before.fileKey() != after.fileKey()
            ) return null
            context.ensureActive()
            // 不支持原子移动就交给上层计为失败，保留旧下载，禁止直接复制到正式名。
            Files.move(
                part.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
            published = true
            return target
        } finally {
            if (!published) part.delete()
        }
    }

    suspend fun list(bookUrl: String): List<ReadAloudAudioDownload> =
        appDb.readAloudAudioDownloadDao.getForBook(bookUrl)

    suspend fun downloadedChapters(bookUrl: String): Set<Int> =
        appDb.readAloudAudioDownloadDao.getDownloadedChapters(bookUrl).toSet()

    /** 订阅：目录页的听书下载图标要跟着下载进度亮起来。 */
    fun flowDownloadedChapters(bookUrl: String): Flow<Set<Int>> =
        appDb.readAloudAudioDownloadDao.flowDownloadedChapters(bookUrl).map { it.toSet() }

    suspend fun record(bookUrl: String, chapterIndex: Int, title: String, files: List<String>) {
        appDb.readAloudAudioDownloadDao.upsert(
            ReadAloudAudioDownload(
                bookUrl = bookUrl,
                chapterIndex = chapterIndex,
                title = title,
                files = files.joinToString(","),
                createTime = System.currentTimeMillis(),
            )
        )
    }

    /** 删掉一章的下载音频与记录，返回删掉的句子数。 */
    suspend fun delete(bookUrl: String, chapterIndex: Int): Int {
        val row = appDb.readAloudAudioDownloadDao.getOne(bookUrl, chapterIndex) ?: return 0
        val dir = dirOf(bookUrl)
        row.fileNames.forEach { File(dir, "$it.mp3").delete() }
        appDb.readAloudAudioDownloadDao.delete(bookUrl, chapterIndex)
        return row.sentenceCount
    }

    /** 删掉若干章的下载音频，返回删掉的句子数（目录页长按菜单用）。 */
    suspend fun deleteChapters(bookUrl: String, chapterIndices: Collection<Int>): Int =
        chapterIndices.sumOf { delete(bookUrl, it) }

    /** 整本书的下载音频全清（书架/缓存管理里用）。 */
    suspend fun deleteBook(bookUrl: String): Int {
        val rows = appDb.readAloudAudioDownloadDao.getForBook(bookUrl)
        val dir = dirOf(bookUrl)
        rows.flatMap { it.fileNames }.forEach { File(dir, "$it.mp3").delete() }
        appDb.readAloudAudioDownloadDao.deleteForBook(bookUrl)
        return rows.sumOf { it.sentenceCount }
    }
}
