package com.kiyori.data.model

import com.ai.assistance.operit.data.model.MyObjectBox

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.data.model.DocumentChunk
import com.ai.assistance.operit.data.model.Embedding
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryExportData
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemoryTag
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.kiyori.data.repository.MemoryRepository
import io.objectbox.BoxStore
import java.io.File
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.*

class MemoryRepositoryCompatibilityTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun concurrentCreatesHaveOneWinnerAndNoOrphanTags() = withRepository { repository, store ->
        val outcomes = coroutineScope {
            (1..8).map { index -> async(Dispatchers.IO) {
                runCatching { repository.createMemory("同名", "正文 $index", tags = listOf("标签$index")) }
            } }.awaitAll()
        }
        assertEquals(1, outcomes.count { it.isSuccess })
        assertEquals(1L, store.boxFor(Memory::class.java).count())
        assertEquals(1L, store.boxFor(MemoryTag::class.java).count())
    }

    @Test fun archivedDiaryCannotBeReopenedByStaleSnapshot() = withRepository { repository, store ->
        val memory = requireNotNull(repository.createMemory("日记", "开篇", libraryKind = "diary"))
        repository.setArchived(memory.id, true)
        try {
            repository.appendDiaryEntry(memory, "不能写入")
            fail("stale snapshot bypassed archive")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("归档"))
        }
        val current = store.boxFor(Memory::class.java).get(memory.id)
        assertTrue(current.archived)
        assertFalse(current.content.contains("不能写入"))
    }

    @Test fun staleGenericSaveCannotOverwriteNewerEdit() = withRepository { repository, _ ->
        val memory = requireNotNull(repository.createMemory("标题", "原文"))
        repository.updateMemory(memory, "标题", "新修订")
        memory.content = "旧快照"
        try {
            repository.saveMemory(memory)
            fail("stale save accepted")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("修改"))
        }
        assertEquals("新修订", repository.findMemoryById(memory.id)?.content)
    }

    private fun withRepository(
        storeDirectory: File? = null,
        block: suspend (MemoryRepository, BoxStore) -> Unit,
    ) = runBlocking(Dispatchers.IO) {
        val profile = "test-${UUID.randomUUID()}"
        val context = mock(Context::class.java)
        val preferences = mock(SharedPreferences::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences)
        val store = MyObjectBox.builder().directory(storeDirectory ?: temporary.newFolder()).build()
        // 只替换测试空间的 Android 建库入口，Repository 使用真实 native Box 和事务。
        val field = ObjectBoxManager::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stores = field.get(ObjectBoxManager) as MutableMap<String, BoxStore>
        stores[profile] = store
        // Android 日志由测试桩接收；数据库和仓库逻辑保持真实。同步 IO 路径在同一线程开关库。
        val logging = mockStatic(Log::class.java)
        try { block(MemoryRepository(context, profile), store) }
        finally {
            store.closeThreadResources()
            ObjectBoxManager.close(profile)
            logging.close()
        }
    }

    private fun documentWithVector(repository: MemoryRepository, store: BoxStore, title: String = "资料"): Memory {
        val memories = store.boxFor(Memory::class.java)
        val document = Memory(title = title, content = "摘要", isDocumentNode = true)
        memories.put(document)
        val body = "完整证据"
        val chunk = DocumentChunk(
            content = body,
            embedding = Embedding(floatArrayOf(1f, 2f)),
            embeddingModelKey = MemoryLibraryPolicy.modelKey(repository.loadCloudEmbeddingConfig()),
            embeddingContentHash = MemoryLibraryPolicy.digest(body),
        ).also { it.memory.target = document }
        store.boxFor(DocumentChunk::class.java).put(chunk)
        return memories.get(document.id)
    }

    @Test fun archiveBeforeRebuildAndDeletionDuringBuildSurviveReopen() {
        val directory = temporary.newFolder()
        var archivedId = 0L
        var deletedId = 0L
        var archivedAt = 0L
        var revision = 0
        withRepository(directory) { repository, store ->
            val memories = store.boxFor(Memory::class.java)
            val stale = documentWithVector(repository, store)
            archivedId = stale.id
            repository.setArchived(stale.id, true)
            val current = memories.get(stale.id)
            archivedAt = current.updatedAt.time
            revision = MemoryCognitivePolicy.revision(current)
            assertThrows(IllegalStateException::class.java) { repository.rebuildDocumentChunkIndex(stale) }
            assertNull(memories.get(stale.id).chunkIndexFilePath)

            val removed = documentWithVector(repository, store, "已删文档")
            deletedId = removed.id
            assertThrows(IllegalStateException::class.java) {
                repository.rebuildDocumentChunkIndex(removed) { memories.remove(removed.id) }
            }
            assertNull(memories.get(removed.id))
            assertFalse(temporary.root.walkTopDown().any { it.name.endsWith(".hnsw") })
        }
        val reopened = MyObjectBox.builder().directory(directory).build()
        try {
            val memories = reopened.boxFor(Memory::class.java)
            val archived = memories.get(archivedId)
            assertTrue(archived.archived)
            assertEquals(archivedAt, archived.updatedAt.time)
            assertEquals(revision, MemoryCognitivePolicy.revision(archived))
            assertNull(archived.chunkIndexFilePath)
            assertNull(memories.get(deletedId))
        } finally {
            reopened.closeThreadResources()
            reopened.close()
        }
    }

    @Test fun editDuringRebuildPreservesPreviousFileAndRejectsLateClear() = withRepository { repository, store ->
        val memories = store.boxFor(Memory::class.java)
        val document = documentWithVector(repository, store)
        assertEquals(1, repository.rebuildDocumentChunkIndex(document))
        val stale = memories.get(document.id)
        val previous = File(requireNotNull(stale.chunkIndexFilePath))
        val originalBytes = previous.readBytes()
        // 保持同一时间戳，确认正文指纹也参与最后的事务校验。
        assertThrows(IllegalStateException::class.java) {
            repository.rebuildDocumentChunkIndex(stale) {
                memories.put(memories.get(stale.id).apply { content = "用户新编辑" })
            }
        }
        store.boxFor(DocumentChunk::class.java).removeAll()
        assertThrows(IllegalStateException::class.java) { repository.rebuildDocumentChunkIndex(stale) }
        val edited = memories.get(stale.id)
        assertEquals("用户新编辑", edited.content)
        assertEquals(stale.updatedAt, edited.updatedAt)
        assertEquals(previous.absolutePath, edited.chunkIndexFilePath)
        assertArrayEquals(originalBytes, previous.readBytes())
        assertFalse(temporary.root.walkTopDown().any { it.name.startsWith("doc_index_pending_") })
    }

    @Test fun pathOnlyWriteRetainsAccessAndClearsOnlyItsOwnFile() = withRepository { repository, store ->
        val memories = store.boxFor(Memory::class.java)
        val document = documentWithVector(repository, store)
        val access = Date(document.lastAccessedAt.time + 1234)
        assertEquals(1, repository.rebuildDocumentChunkIndex(document) {
            memories.put(memories.get(document.id).apply { lastAccessedAt = access })
        })
        val indexed = memories.get(document.id)
        val file = File(requireNotNull(indexed.chunkIndexFilePath))
        assertTrue(file.isFile)
        assertEquals(access, indexed.lastAccessedAt)
        store.boxFor(DocumentChunk::class.java).removeAll()
        assertEquals(0, repository.rebuildDocumentChunkIndex(indexed))
        val cleared = memories.get(document.id)
        assertNull(cleared.chunkIndexFilePath)
        assertEquals(access, cleared.lastAccessedAt)
        assertEquals(document.updatedAt, cleared.updatedAt)
        assertFalse(file.exists())
    }

    @Test fun staleClearCannotEraseAnotherDocumentsIndexOrReplacementPath() = withRepository { repository, store ->
        val memories = store.boxFor(Memory::class.java)
        val owner = documentWithVector(repository, store)
        assertEquals(1, repository.rebuildDocumentChunkIndex(owner))
        val foreign = File(requireNotNull(memories.get(owner.id).chunkIndexFilePath))
        val originalBytes = foreign.readBytes()
        val other = Memory(title = "旧备份", isDocumentNode = true)
        memories.put(other)
        val stale = memories.get(other.id)
        memories.put(memories.get(other.id).apply { chunkIndexFilePath = foreign.absolutePath })
        assertThrows(IllegalStateException::class.java) { repository.rebuildDocumentChunkIndex(stale) }
        val replaced = memories.get(other.id)
        assertEquals(foreign.absolutePath, replaced.chunkIndexFilePath)
        assertEquals(0, repository.rebuildDocumentChunkIndex(replaced))
        assertNull(memories.get(other.id).chunkIndexFilePath)
        assertArrayEquals(originalBytes, foreign.readBytes())
    }

    @Test fun rejectedEmbeddingResponsesDoNotInvalidateCurrentIndex() = withRepository { repository, store ->
        val memories = store.boxFor(Memory::class.java)
        val chunks = store.boxFor(DocumentChunk::class.java)
        val document = documentWithVector(repository, store)
        val stale = chunks.all.single()
        val config = repository.loadCloudEmbeddingConfig()
        val result = Embedding(floatArrayOf(3f, 4f))
        val current = chunks.get(stale.id).apply {
            content = "新内容"
            embeddingContentHash = MemoryLibraryPolicy.digest(content)
        }
        chunks.put(current)
        assertEquals(1, repository.rebuildDocumentChunkIndex(document))
        val owner = memories.get(document.id)
        val index = File(requireNotNull(owner.chunkIndexFilePath))
        val bytes = index.readBytes()
        assertFalse(repository.saveRebuiltEmbedding(document, stale, result, config))
        assertFalse(repository.saveRebuiltEmbedding(owner, current, null, config))
        assertEquals(current.embedding, chunks.get(stale.id).embedding)
        assertArrayEquals(bytes, index.readBytes())
        chunks.remove(stale.id)
        assertFalse(repository.saveRebuiltEmbedding(owner, current, result, config))
        assertNull(chunks.get(stale.id))
        memories.put(memories.get(owner.id).apply { archived = true })
        assertFalse(repository.saveRebuiltEmbedding(owner, null, result, config))
        assertTrue(memories.get(owner.id).archived)
        assertArrayEquals(bytes, index.readBytes())
    }

    @Test fun onlyCommittedEmbeddingInvalidatesItsCurrentOwnerIndex() = withRepository { repository, store ->
        val memories = store.boxFor(Memory::class.java)
        val chunks = store.boxFor(DocumentChunk::class.java)
        val document = documentWithVector(repository, store)
        val original = chunks.all.single()
        val config = repository.loadCloudEmbeddingConfig()
        val result = Embedding(floatArrayOf(3f, 4f))
        assertEquals(1, repository.rebuildDocumentChunkIndex(document))
        val index = File(requireNotNull(memories.get(document.id).chunkIndexFilePath))
        assertTrue(repository.saveRebuiltEmbedding(document, original, result, config))
        assertEquals(result, chunks.get(original.id).embedding)
        assertFalse(index.exists())
        assertEquals(1, repository.rebuildDocumentChunkIndex(memories.get(document.id)))
        val bytes = index.readBytes()
        assertFalse(repository.saveRebuiltEmbedding(document, original, original.embedding, config))
        assertArrayEquals(bytes, index.readBytes())
        assertEquals(result, chunks.get(original.id).embedding)
    }

    @Test fun legacyStatisticsCrossBatchBoundariesWithoutLosingRecords() = withRepository { repository, store ->
        val memories = (0..259).map { Memory(title = "旧条目 $it", content = "正文", embedding = Embedding(floatArrayOf(1f, 2f))) }
        store.boxFor(Memory::class.java).put(memories)
        store.boxFor(DocumentChunk::class.java).put((0..129).map { DocumentChunk(content = "区块 $it") })
        val usage = repository.getEmbeddingDimensionUsage()
        assertEquals(260, usage.memoryTotal)
        assertEquals(260, usage.memoryMissing)
        assertEquals(260, usage.memoryDimensions.single().count)
        assertEquals(130, usage.chunkTotal)
        assertEquals(130, usage.chunkMissing)
    }

    @Test fun localCreateEditArchivePreserveIdentityAndTags() = withRepository { repository, store ->
        val memory = requireNotNull(repository.createMemory("标题", "正文", tags = listOf("项目", "项目", " 决策 "), category = "decision"))
        assertEquals(setOf("项目", "决策"), store.boxFor(Memory::class.java).get(memory.id).tags.map { it.name }.toSet())
        val updated = requireNotNull(repository.updateMemory(memory, "新标题", "新正文", newTags = listOf("事实")))
        assertEquals(memory.uuid, updated.uuid)
        assertEquals(listOf("事实"), store.boxFor(Memory::class.java).get(memory.id).tags.map { it.name })
        repository.setArchived(memory.id, true)
        assertTrue(store.boxFor(Memory::class.java).get(memory.id).archived)
        repository.setArchived(memory.id, false)
        assertFalse(store.boxFor(Memory::class.java).get(memory.id).archived)
    }

    @Test fun legacyDocumentBackupRoundTripRetainsChunksAndDefaults() = withRepository { repository, store ->
        val box = store.boxFor(Memory::class.java)
        val document = Memory(title = "旧资料", content = "摘要", isDocumentNode = true)
        box.put(document)
        store.boxFor(DocumentChunk::class.java).put(DocumentChunk(content = "完整证据").also { it.memory.target = document })
        val encoded = repository.exportMemoriesToJson()
        val decoded = kotlinx.serialization.json.Json.decodeFromString<MemoryExportData>(encoded)
        val item = decoded.memories.single()
        assertEquals("knowledge", item.libraryKind)
        assertEquals("other", item.category)
        assertEquals(listOf("完整证据"), item.chunks)
        val result = repository.importMemoriesFromJson(encoded, ImportStrategy.CREATE_NEW)
        assertEquals(1, result.newMemories)
        val restored = box.all.first { it.id != document.id }
        assertNotEquals(document.uuid, restored.uuid)
        assertTrue(restored.isDocumentNode)
        assertEquals("完整证据", restored.documentChunks.single().content)
    }

    @Test fun scoredAndBrowseTitleSortUseLocaleAndStableIds() = withRepository { repository, store ->
        val records = listOf("重庆", "北京", "大连", "阿里", "北京").map {
            Memory(title = it, content = "locator", folderPath = UUID.randomUUID().toString())
        }
        store.boxFor(Memory::class.java).put(records)
        val collator = java.text.Collator.getInstance(java.util.Locale.getDefault())
        val expected = records.sortedWith(Comparator<Memory> { a, b -> collator.compare(a.title, b.title) }.thenBy { it.id })
        for (query in listOf("*", "locator")) {
            val result = repository.searchMemories(query, semanticWeight = 0f, edgeWeight = 0f, sortBy = MemorySearchSort.TITLE)
            assertEquals(expected.map { it.id }, result.map { it.id })
        }
    }

    @Test fun indexedChunkReadsMatchOnlyTheRequestedDocumentAndInclusiveRange() = withRepository { repository, store ->
        val first = Memory(title = "First", isDocumentNode = true)
        val other = Memory(title = "Other", isDocumentNode = true)
        store.boxFor(Memory::class.java).put(listOf(first, other))
        val chunks = store.boxFor(DocumentChunk::class.java)
        for (document in listOf(other, first)) {
            chunks.put((129 downTo 0).map { index ->
                DocumentChunk(content = "${document.title} $index", chunkIndex = index).also { it.memory.target = document }
            })
        }
        assertEquals(130, repository.getTotalChunkCount(first.id))
        assertEquals("First 129", repository.getChunkByIndex(first.id, 129)?.content)
        assertNull(repository.getChunkByIndex(first.id, 130))
        assertTrue(repository.getChunksByRange(first.id, 2, 1).isEmpty())
        assertEquals(listOf("Other 127", "Other 128", "Other 129"),
            repository.getChunksByRange(other.id, 127, 129).map { it.content })
    }

    @Test fun textAndTagSearchRespectKindArchiveAndDocumentWildcards() = withRepository { repository, store ->
        val box = store.boxFor(Memory::class.java)
        val ordinary = Memory(title = "普通条目", content = "nebula evidence")
        ordinary.tags.add(MemoryTag(name = "quasar"))
        val archived = Memory(title = "nebula archived", archived = true)
        val document = Memory(title = "资料", content = "摘要", isDocumentNode = true)
        box.put(listOf(ordinary, archived, document))
        store.boxFor(DocumentChunk::class.java).put(DocumentChunk(content = "alpha middle omega TN2520 *").also { it.memory.target = document })
        assertEquals(listOf(ordinary.id), repository.searchMemories("nebula", semanticWeight = 0f, edgeWeight = 0f).map { it.id })
        assertEquals(listOf(ordinary.id), repository.searchMemories("quasar", semanticWeight = 0f, edgeWeight = 0f).map { it.id })
        assertTrue(repository.searchMemories("nebula", libraryKind = "knowledge", semanticWeight = 0f, edgeWeight = 0f).isEmpty())
        assertEquals(listOf(document.id), repository.searchMemories("alpha*omega", libraryKind = "knowledge", semanticWeight = 0f, edgeWeight = 0f).map { it.id })
        for (query in listOf("TN-2520", "TN 2520", "\\*")) {
            assertEquals(listOf(document.id), repository.searchMemories(query, semanticWeight = 0f, edgeWeight = 0f).map { it.id })
        }
        assertEquals(listOf(archived.id), repository.searchMemories("nebula", archived = true, semanticWeight = 0f, edgeWeight = 0f).map { it.id })
    }

    @Test fun folderRenameAndRemovalCoverDescendantsWithoutDeletingContent() = withRepository { repository, store ->
        val box = store.boxFor(Memory::class.java)
        val parent = Memory(title = "父目录条目", folderPath = "项目")
        val child = Memory(title = "子目录资料", folderPath = "项目/资料", isDocumentNode = true)
        val sibling = Memory(title = "相近名称", folderPath = "项目备份")
        box.put(listOf(parent, child, sibling))
        val chunk = DocumentChunk(content = "保留正文").also { it.memory.target = child }
        store.boxFor(DocumentChunk::class.java).put(chunk)
        assertTrue(repository.renameFolder("项目", "新项目"))
        assertEquals("新项目/资料", box.get(child.id).folderPath)
        assertEquals("项目备份", box.get(sibling.id).folderPath)
        repository.deleteFolder("新项目")
        assertNull(box.get(parent.id).folderPath)
        assertNull(box.get(child.id).folderPath)
        assertEquals("项目备份", box.get(sibling.id).folderPath)
        assertEquals("保留正文", store.boxFor(DocumentChunk::class.java).get(chunk.id).content)
        assertEquals(3L, box.count())
    }

    @Test fun cognitivePinBiTemporalSupersedeRecallNeighborsAndBackupRoundTrip() = withRepository { repository, _ ->
        val now = System.currentTimeMillis()
        val oldFact = requireNotNull(
            repository.createMemory(
                title = "服务器端口",
                content = "旧端口 8080",
                pinned = true,
                validFromMs = now - 86_400_000L,
                validUntilMs = now + 86_400_000L,
            )
        )
        assertTrue(com.ai.assistance.operit.data.model.MemoryCognitivePolicy.isPinned(requireNotNull(repository.findMemoryById(oldFact.id))))
        val beforeUpdated = requireNotNull(repository.findMemoryById(oldFact.id)).updatedAt.time
        val recalls = repository.recordRecall(oldFact.id)
        assertEquals(1, recalls)
        val afterRecall = requireNotNull(repository.findMemoryById(oldFact.id))
        assertEquals(beforeUpdated, afterRecall.updatedAt.time)
        assertEquals(1, com.ai.assistance.operit.data.model.MemoryCognitivePolicy.read(afterRecall).recallCount)

        // 新事实替代旧事实：自动建 supersedes 边、关闭旧有效期、归档旧条目
        val newFact = requireNotNull(
            repository.createMemory(
                title = "服务器端口（新版）",
                content = "新端口 9090",
                pinned = true,
                supersedesUuid = oldFact.uuid,
                archiveSuperseded = true,
            )
        )
        val reloadedOld = requireNotNull(repository.findMemoryById(oldFact.id))
        assertTrue(reloadedOld.archived)
        assertEquals(newFact.uuid, com.ai.assistance.operit.data.model.MemoryCognitivePolicy.read(reloadedOld).supersededByUuid)

        val neighbors = repository.getMemoryNeighbors(newFact.id)
        assertEquals(1, neighbors.size)
        assertEquals("supersedes", neighbors.single().type)
        assertEquals(oldFact.id, neighbors.single().peer.id)

        // 仅查置顶活跃记忆只返回新事实
        val pinnedActive = repository.searchMemories("*", pinnedOnly = true, semanticWeight = 0f, edgeWeight = 0f)
        assertEquals(listOf(newFact.id), pinnedActive.map { it.id })

        // JSON 导出导入完整保留认知属性
        val exported = repository.exportMemoriesToJson()
        val imported = repository.importMemoriesFromJson(exported, ImportStrategy.CREATE_NEW)
        assertEquals(2, imported.newMemories)
        val allPinned = repository.searchMemories("*", pinnedOnly = true, semanticWeight = 0f, edgeWeight = 0f)
        assertEquals(2, allPinned.size)
    }

    @Test fun uuidMergeRedirectsLinksDropsSelfLoopsAndArchivesOriginals() = withRepository { repository, _ ->
        val a = requireNotNull(repository.createMemory("条目A", "内容A", tags = listOf("t1"), pinned = true))
        val b = requireNotNull(repository.createMemory("条目B", "内容B", tags = listOf("t2")))
        val c = requireNotNull(repository.createMemory("外部关联", "内容C"))
        repository.linkMemories(a, b, "related")
        repository.linkMemories(a, c, "supports")

        val merged = requireNotNull(
            repository.mergeMemoriesByUuids(
                sourceUuids = listOf(a.uuid, b.uuid),
                newTitle = "合并条目",
                newContent = "整合内容",
                newTags = listOf("t3"),
                folderPath = "归整",
            )
        )
        assertTrue(requireNotNull(repository.findMemoryById(a.id)).archived)
        assertTrue(requireNotNull(repository.findMemoryById(b.id)).archived)
        assertTrue(com.ai.assistance.operit.data.model.MemoryCognitivePolicy.isPinned(merged))
        val neighbors = repository.getMemoryNeighbors(merged.id)
        assertEquals(1, neighbors.size)
        assertEquals(c.id, neighbors.single().peer.id)
    }
}
