package com.kiyori.platform.util

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ImagePoolPersistenceTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var root: File
    private lateinit var otherRoot: File

    @Before fun initialize() {
        root = temporary.newFolder("first")
        otherRoot = temporary.newFolder("other")
        ImagePoolManager.maxPoolSize = 20
        ImagePoolManager.maxDiskEntries = 256
        ImagePoolManager.maxDiskBytes = 256L * 1024L * 1024L
        ImagePoolManager.initialize(root, preloadNow = false)
    }

    @After fun clean() {
        ImagePoolManager.clear()
        ImagePoolManager.maxPoolSize = 20
        ImagePoolManager.maxDiskEntries = 256
        ImagePoolManager.maxDiskBytes = 256L * 1024L * 1024L
        ImagePoolManager.maxMemoryBytes = 24L * 1024L * 1024L
    }

    private fun add(): String {
        val bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)
        return try {
            ImagePoolManager.addImageFromBitmap(bitmap, "image/png").also { assertNotEquals("error", it) }
        } finally { bitmap.recycle() }
    }

    private fun reopen(preload: Boolean = false) {
        ImagePoolManager.initialize(otherRoot, preloadNow = false)
        assertEquals(0, ImagePoolManager.size())
        ImagePoolManager.initialize(root, preloadNow = preload)
    }

    @Test fun reopeningWithoutPreloadRestoresExactModelImage() {
        val id = add()
        val before = ImagePoolManager.getImage(id)
        reopen()
        assertEquals(0, ImagePoolManager.size())
        assertEquals(before, ImagePoolManager.getImage(id))
    }

    @Test fun reopeningWithPreloadPreservesImage() {
        val id = add()
        reopen(preload = true)
        assertEquals(1, ImagePoolManager.size())
        assertNotNull(ImagePoolManager.getImage(id))
    }

    @Test fun diskLimitAlsoAppliesWhenOldEntriesAreNotLoaded() {
        ImagePoolManager.maxDiskEntries = 2
        val oldest = add()
        val kept = add()
        // 固定磁盘时间，避免快速注册时毫秒时间戳相同导致淘汰顺序不确定。
        File(OperitPaths.imagePoolDir(root), "$oldest.meta").setLastModified(1000)
        File(OperitPaths.imagePoolDir(root), "$kept.meta").setLastModified(2000)
        reopen()
        val latest = add()
        assertNull(ImagePoolManager.getImage(oldest))
        assertNotNull(ImagePoolManager.getImage(kept))
        assertNotNull(ImagePoolManager.getImage(latest))
        assertEquals(2, OperitPaths.imagePoolDir(root).listFiles { file -> file.extension == "meta" }!!.size)
    }

    @Test fun explicitRemovalRemainsRemovedAfterReopen() {
        val id = add()
        ImagePoolManager.removeImage(id)
        reopen()
        assertNull(ImagePoolManager.getImage(id))
    }

    @Test fun newlySavedImageSurvivesDiskLimitEvenIfClockMovedBackwards() {
        ImagePoolManager.maxDiskEntries = 1
        val old = add()
        File(OperitPaths.imagePoolDir(root), "$old.meta").setLastModified(System.currentTimeMillis() + 60_000)
        reopen()
        val current = add()
        assertNotNull(ImagePoolManager.getImage(current))
        assertNull(ImagePoolManager.getImage(old))
        reopen()
        assertNotNull(ImagePoolManager.getImage(current))
    }

    @Test fun memoryLruLimitDoesNotDeleteDiskHistory() {
        ImagePoolManager.maxPoolSize = 1
        val first = add()
        val second = add()
        assertEquals(1, ImagePoolManager.size())
        val metas = OperitPaths.imagePoolDir(root).listFiles { file -> file.extension == "meta" }!!
        assertEquals(2, metas.size)
        assertNotNull(ImagePoolManager.getImage(first))
        assertNotNull(ImagePoolManager.getImage(second))
    }

    @Test fun diskTrimPrefersActiveMemoryImagesOverOldUnloadedEntries() {
        ImagePoolManager.maxDiskEntries = 2
        val oldA = add()
        val oldB = add()
        reopen()
        val activeA = add()
        val activeB = add()
        assertNotNull(ImagePoolManager.getImage(activeA))
        assertNotNull(ImagePoolManager.getImage(activeB))
        assertNull(ImagePoolManager.getImage(oldA))
        assertNull(ImagePoolManager.getImage(oldB))
        val metas = OperitPaths.imagePoolDir(root).listFiles { file -> file.extension == "meta" }!!
        assertEquals(2, metas.size)
    }

    @Test fun diskByteBudgetIsBoundedAndKeepsNewestEntry() {
        ImagePoolManager.maxDiskEntries = 256
        ImagePoolManager.maxDiskBytes = 1L
        val first = add()
        val second = add()
        assertNotNull(ImagePoolManager.getImage(second))
        assertNull(ImagePoolManager.getImage(first))
        val metas = OperitPaths.imagePoolDir(root).listFiles { file -> file.extension == "meta" }!!
        assertEquals(1, metas.size)
    }

    @Test fun clearingRemainsEffectiveAfterReopen() {
        val id = add()
        ImagePoolManager.clear()
        reopen()
        assertNull(ImagePoolManager.getImage(id))
    }

    @Test fun idsCannotReadOrDeleteOutsidePoolDirectory() {
        val outside = File(root, "outside.dat").apply { writeText("private") }
        val outsideMeta = File(root, "outside.meta").apply { writeText("{}") }
        assertNull(ImagePoolManager.getImage("../outside"))
        ImagePoolManager.removeImage("../outside")
        assertEquals("private", outside.readText())
        assertTrue(outsideMeta.exists())
    }

    @Test fun trimMemoryAndByteBudgetEvictRamWithoutDeletingDiskHistory() {
        val first = add()
        val second = add()
        val firstSnapshot = ImagePoolManager.getImage(first)
        assertNotNull(firstSnapshot)
        assertEquals(2, ImagePoolManager.size())
        assertTrue(ImagePoolManager.memoryBytes() > 0L)

        // trimMemory 仅释放 RAM，不得删除历史消息引用的磁盘文件。
        ImagePoolManager.trimMemory()
        assertEquals(0, ImagePoolManager.size())
        assertEquals(0L, ImagePoolManager.memoryBytes())
        assertEquals(firstSnapshot, ImagePoolManager.getImage(first))
        assertNotNull(ImagePoolManager.getImage(second))

        // 收缩字节预算只淘汰内存中最旧项，磁盘上仍可重新懒加载。
        ImagePoolManager.maxMemoryBytes = 1L
        assertEquals(1, ImagePoolManager.size())
        assertEquals(firstSnapshot, ImagePoolManager.getImage(first))
    }
}
