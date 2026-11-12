package com.abrah.nightmare.embedded

import com.abrah.nightmare.*
import com.abrah.nightmare.canvas.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WorkflowManagementTest {
    @get:Rule val temp = TemporaryFolder()
    private fun seed(dir: File): WorkflowStore = WorkflowStore(dir).also { store ->
        listOf("甲", "乙", "丙").forEachIndexed { i, name ->
            store.save(name, img2imgWorkflow(), NODE_TYPES)
            store.file(name).setLastModified(1000L + i)
        }
        store.save("current", img2imgWorkflow(), NODE_TYPES)
    }

    @Test fun orderSurvivesReloadResaveRenameAndDeleteWithoutChangingJsonOrTimestamps() {
        val dir = temp.newFolder()
        val store = seed(dir)
        val bytes = store.file("甲").readBytes()
        store.move("甲", 0)
        assertEquals(listOf("甲", "丙", "乙"), WorkflowStore(dir).saved().map { it.name })
        assertEquals(1000L, store.file("甲").lastModified())
        assertArrayEquals(bytes, store.file("甲").readBytes())
        assertNull(store.rename("丙", "新名"))
        assertEquals("改名必须保留顺序槽位", listOf("甲", "新名", "乙"), WorkflowOrder(dir).read())
        store.save("甲", img2imgWorkflow(), NODE_TYPES)
        assertEquals(listOf("甲", "新名", "乙"), WorkflowStore(dir).saved().map { it.name })
        assertTrue(store.delete("新名"))
        store.save("新名", img2imgWorkflow(), NODE_TYPES)
        assertEquals(listOf("甲", "乙", "新名"), store.saved().map { it.name })
        assertFalse(store.saved().any { it.name == "current" })
    }

    @Test fun moveRejectsMissingOrInvalidTargetsAndRenameNeverOverwrites() {
        val dir = temp.newFolder()
        val store = seed(dir)
        store.move("甲", 1)
        val before = store.saved()
        val original = store.file("乙").readBytes()
        assertNotNull(store.rename("甲", "乙"))
        assertArrayEquals(original, store.file("乙").readBytes())
        for ((name, index) in listOf("不存在" to 0, "甲" to -1, "甲" to 99)) {
            try { store.move(name, index); fail("must reject invalid move") } catch (_: IllegalArgumentException) { }
        }
        assertEquals(before, store.saved())
        assertTrue(store.delete("不存在"))
    }

    @Test fun renamingAndDeletingWithoutACustomOrderNeverCreatesMetadata() {
        val dir = temp.newFolder()
        val store = seed(dir)
        assertNull(store.rename("甲", "新名"))
        assertTrue(store.delete("乙"))
        // 草稿也复用 WorkflowStore；切换流程不应为了不存在的顺序执行额外同步写盘。
        assertFalse(File(dir, ".kiyori-workflow-order").exists())
        assertEquals(listOf("丙", "新名"), store.saved().map { it.name })
    }

    @Test fun failedMetadataWriteKeepsTheFileAndFailedRenameRollsBack() {
        val dir = temp.newFolder()
        val store = seed(dir)
        // A nonempty directory at the exact metadata target deterministically rejects writes.
        val blocked = File(dir, ".kiyori-workflow-order")
        blocked.mkdirs(); File(blocked, "block").writeText("fixture")
        try { store.move("甲", 0); fail("write must fail") } catch (_: java.io.IOException) { }
        assertNotNull(store.rename("甲", "新名"))
        assertTrue(store.file("甲").isFile)
        assertFalse(store.file("新名").exists())
        try { store.delete("乙"); fail("metadata failure must not delete") } catch (_: java.io.IOException) { }
        assertTrue(store.file("乙").isFile)
    }
}
