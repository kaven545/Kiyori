package com.kiyori.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryAutoSaveCandidate
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MyObjectBox
import com.kiyori.data.repository.memory.MemoryActivityType
import com.kiyori.data.repository.memory.MemoryProposal
import com.kiyori.data.repository.memory.MemoryProposalAction
import com.kiyori.data.repository.memory.MemoryProposalStatus
import io.objectbox.BoxStore
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/**
 * 覆盖记忆库重构后的核心不变量与回归测试：
 * 1. 同名事实替代单事务原子提交 + 双时间点历史查询（as_of）
 * 2. 未来生效替代不提前归档旧事实
 * 3. 统一合并实现：源校验、同名目标覆盖、关系重定向与源归档
 * 4. 归档恢复 / 移动目录 / 删除目录的标题冲突原子校验
 * 5. AI 使用开关对检索与图谱邻居的隔离
 * 6. 导入预览与 CREATE_NEW 两阶段 UUID 重映射（含 cog.supersedes / cog.superseded_by）
 * 7. GovernanceStore 待确认提案、拒绝指纹防重、批准修订校验与活动撤销
 * 8. 自动保存候选超时租约恢复
 */
class MemoryWriteAtomicityAndGovernanceTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun sameTitleSupersessionIsAtomicAndPreservesHistoricalAsOfQuery() = withRepository { repository, store ->
        val oldTime = 1_700_000_000_000L
        val oldFact = requireNotNull(
            repository.createMemory(
                title = "项目交付顺序",
                content = "旧结论：先给 APK 位置，再说改动。",
                validFromMs = oldTime,
                folderPath = "Kiyori",
            )
        )

        // This fixture represents an entry that was actually recorded in the past, not just backdated.
        oldFact.createdAt = Date(oldTime)
        oldFact.updatedAt = Date(oldTime)
        store.boxFor(Memory::class.java).put(oldFact)
        val times = oldFact.properties.filter { it.key in setOf(
            MemoryCognitivePolicy.PROP_RECORDED_AT, MemoryCognitivePolicy.PROP_CONTENT_FROM,
        ) }
        times.forEach { it.value = oldTime.toString() }
        store.boxFor(com.ai.assistance.operit.data.model.MemoryProperty::class.java).put(times)

        val newFact = requireNotNull(
            repository.createMemory(
                title = "项目交付顺序",
                content = "新结论：先给验证结论，再列改动，最后给 APK 位置。",
                folderPath = "Kiyori",
                supersedesUuid = oldFact.uuid,
                archiveSuperseded = true,
            )
        )

        val reloadedOld = requireNotNull(repository.findMemoryById(oldFact.id))
        val oldSnap = MemoryCognitivePolicy.read(reloadedOld)
        val newSnap = MemoryCognitivePolicy.read(newFact)

        assertTrue(reloadedOld.archived)
        assertFalse(newFact.archived)
        assertEquals(newFact.uuid, oldSnap.supersededByUuid)
        assertNotNull(oldSnap.supersededAtMs)
        assertEquals(oldFact.uuid, newSnap.supersedesUuid)
        assertEquals(1, newSnap.revision)

        // 当前有效检索仅命中新结论
        val currentHits = repository.searchMemories(
            query = "项目交付顺序",
            folderPath = "Kiyori",
            excludeExpired = true,
            aiUsableOnly = true,
            relevanceThreshold = 0.0,
        )
        assertEquals(listOf(newFact.uuid), currentHits.map { it.uuid })

        // 历史时间点（替代发生前 1 秒）仍能命中已被替代并归档的旧结论
        val beforeSupersession = requireNotNull(oldSnap.supersededAtMs) - 1_000L
        assertTrue(oldSnap.isValidAt(beforeSupersession))
        val historicalHits = repository.searchMemories(
            query = "项目交付顺序",
            folderPath = "Kiyori",
            validAtMs = beforeSupersession,
            excludeExpired = true,
            aiUsableOnly = true,
            relevanceThreshold = 0.0,
        )
        assertEquals(listOf(oldFact.uuid), historicalHits.map { it.uuid })
    }

    @Test
    fun futureScheduledSupersessionDoesNotPrematurelyArchiveOldFact() = withRepository { repository, _ ->
        val now = System.currentTimeMillis()
        val futureStart = now + 7L * 24 * 60 * 60 * 1000L
        val current = requireNotNull(
            repository.createMemory(
                title = "当前默认模型",
                content = "使用模型 A",
                validFromMs = now - 60_000L,
            )
        )
        val upcoming = requireNotNull(
            repository.createMemory(
                title = "下周切换模型",
                content = "下周起改用模型 B",
                validFromMs = futureStart,
                supersedesUuid = current.uuid,
                archiveSuperseded = true,
            )
        )

        val reloadedCurrent = requireNotNull(repository.findMemoryById(current.id))
        val currentSnap = MemoryCognitivePolicy.read(reloadedCurrent)
        val upcomingSnap = MemoryCognitivePolicy.read(upcoming)

        assertFalse("未来生效替代不得提前归档当前仍在生效的旧条目", reloadedCurrent.archived)
        assertEquals(futureStart, currentSnap.supersededAtMs)
        assertEquals(futureStart - 1L, currentSnap.validUntilMs)
        assertTrue(currentSnap.isValidAt(now))
        assertTrue(upcomingSnap.isUpcoming(now))
        assertFalse(upcomingSnap.isValidAt(now))
        assertTrue(upcomingSnap.isValidAt(futureStart + 1_000L))
    }

    @Test
    fun unifiedMergeValidatesSourcesSupportsSameTitleAndRedirectsLinks() = withRepository { repository, _ ->
        val a = requireNotNull(repository.createMemory("构建规范 A", "使用 assembleDebug", folderPath = "Dev"))
        val b = requireNotNull(repository.createMemory("构建规范 B", "禁止使用 daemon", folderPath = "Dev"))
        val c = requireNotNull(repository.createMemory("外部参考", "发布 checklist", folderPath = "Dev"))
        val diary = requireNotNull(repository.createMemory("今日日记", "记录", libraryKind = MemoryLibraryPolicy.DIARY))
        repository.linkMemories(a, c, "related", 0.9f, "指向外部参考")

        // 非普通记忆源必须拒绝
        try {
            repository.mergeMemoriesByUuids(
                sourceUuids = listOf(a.uuid, diary.uuid),
                newTitle = "非法合并",
                newContent = "不应该成功",
                newTags = emptyList(),
                folderPath = "Dev",
            )
            fail("expected diary source to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("普通记忆"))
        }

        // 允许合并成其中一个源的原标题，并在单事务内重定向关系与归档源条目
        val merged = requireNotNull(
            repository.mergeMemoriesByUuids(
                sourceUuids = listOf(a.uuid, b.uuid),
                newTitle = "构建规范 A",
                newContent = "合并结果：assembleDebug --no-daemon",
                newTags = listOf("build"),
                folderPath = "Dev",
            )
        )
        assertEquals("构建规范 A", merged.title)
        assertTrue(requireNotNull(repository.findMemoryById(a.id)).archived)
        assertTrue(requireNotNull(repository.findMemoryById(b.id)).archived)
        assertEquals(merged.uuid, MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(a.id))).supersededByUuid)
        assertEquals(merged.uuid, MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(b.id))).supersededByUuid)

        val mergedNeighbors = repository.getMemoryNeighbors(merged.id, includeArchived = false)
        assertTrue("外部关系应重定向到合并后的新条目", mergedNeighbors.any { it.peer.uuid == c.uuid })
    }

    @Test
    fun restoreMoveAndDeleteFolderRejectActiveTitleCollisions() = withRepository { repository, _ ->
        val first = requireNotNull(repository.createMemory("重复标题", "版本 1", folderPath = "A"))
        repository.setArchived(first.id, true)
        requireNotNull(repository.createMemory("重复标题", "版本 2", folderPath = "A"))

        // 恢复归档条目时同目录已有同名活跃条目 -> 拒绝
        try {
            repository.setArchived(first.id, false)
            fail("expected restore collision to fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("已存在"))
        }

        // 移动目录到已有同名活跃条目的目录 -> 拒绝
        val inB = requireNotNull(repository.createMemory("重复标题", "目录 B 版本", folderPath = "B"))
        try {
            repository.moveMemoriesToFolder(listOf(inB.id), "A")
            fail("expected move collision to fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("已存在") || expected.message.orEmpty().contains("已有"))
        }

        // 删除目录将条目并入根目录时若根目录已有同名活跃条目 -> 拒绝
        requireNotNull(repository.createMemory("重复标题", "根目录版本", folderPath = ""))
        try {
            repository.deleteFolder("B")
            fail("expected deleteFolder root collision to fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("重名"))
        }
    }

    @Test
    fun aiEnabledToggleIsolatesEntryFromAiSearchAndNeighbors() = withRepository { repository, _ ->
        val enabled = requireNotNull(repository.createMemory("核心架构", "Kotlin Compose 架构说明"))
        val paused = requireNotNull(repository.createMemory("草稿想法", "Kotlin Compose 临时草稿"))
        repository.linkMemories(enabled, paused, "related", 0.8f)

        repository.setAiEnabled(paused.id, false)
        val reloadedPaused = requireNotNull(repository.findMemoryById(paused.id))
        assertFalse(MemoryCognitivePolicy.isAiEnabled(reloadedPaused))

        val aiHits = repository.searchMemories(
            query = "Kotlin Compose",
            aiUsableOnly = true,
            relevanceThreshold = 0.0,
        )
        assertEquals(listOf(enabled.uuid), aiHits.map { it.uuid })

        val aiDisabledOnlyHits = repository.searchMemories(
            query = "*",
            aiDisabledOnly = true,
            relevanceThreshold = 0.0,
        )
        assertEquals(listOf(paused.uuid), aiDisabledOnlyHits.map { it.uuid })

        val aiVisibleNeighbors = repository.getMemoryNeighbors(
            memoryId = enabled.id,
            includeArchived = false,
            includeAiDisabled = false,
        )
        assertTrue(aiVisibleNeighbors.isEmpty())

        val userVisibleNeighbors = repository.getMemoryNeighbors(
            memoryId = enabled.id,
            includeArchived = true,
            includeAiDisabled = true,
        )
        assertEquals(1, userVisibleNeighbors.size)
    }

    @Test
    fun importPreviewAndCreateNewRemapsSupersessionUuids() = withRepository { repository, store ->
        val oldFact = requireNotNull(repository.createMemory("接口规范", "旧版本"))
        val newFact = requireNotNull(
            repository.createMemory(
                title = "接口规范",
                content = "新版本",
                supersedesUuid = oldFact.uuid,
                archiveSuperseded = true,
            )
        )

        val exportedJson = repository.exportMemoriesToJson()
        val preview = repository.previewImportJson(exportedJson)
        assertEquals(2, preview.totalMemories)
        assertEquals(2, preview.existingUuidCount)
        assertEquals(0, preview.newUuidCount)

        val importResult = repository.importMemoriesFromJson(exportedJson, ImportStrategy.CREATE_NEW)
        assertEquals(2, importResult.newMemories)

        val all = store.boxFor(Memory::class.java).all
        assertEquals(4, all.size)
        val copies = all.filter { it.uuid != oldFact.uuid && it.uuid != newFact.uuid }
        assertEquals(2, copies.size)
        val copiedOld = copies.single { it.content == "旧版本" }
        val copiedNew = copies.single { it.content == "新版本" }

        assertNotEquals(oldFact.uuid, copiedOld.uuid)
        assertNotEquals(newFact.uuid, copiedNew.uuid)
        assertEquals(
            "CREATE_NEW 副本的 cog.supersedes 必须指向新分配的副本 UUID，而非原条目",
            copiedOld.uuid,
            MemoryCognitivePolicy.read(copiedNew).supersedesUuid,
        )
        assertEquals(
            "CREATE_NEW 副本的 cog.superseded_by 必须指向新分配的副本 UUID，而非原条目",
            copiedNew.uuid,
            MemoryCognitivePolicy.read(copiedOld).supersededByUuid,
        )
    }

    @Test
    fun governanceProposalLifecycleRejectDedupeAndUndoWorkEndToEnd() = withRepository { repository, _ ->
        val original = requireNotNull(
            repository.createMemory("回答风格", "简洁回答", folderPath = "Prefs")
        )

        // 1. 提交一条待确认更新提案
        val proposal = requireNotNull(
            repository.governanceStore.enqueueProposal(
                MemoryProposal(
                    action = MemoryProposalAction.UPDATE,
                    targetUuid = original.uuid,
                    targetTitle = original.title,
                    targetContentSnapshot = original.content,
                    targetRevision = MemoryCognitivePolicy.revision(original),
                    proposedTitle = "回答风格",
                    proposedContent = "先给结论，再列关键依据",
                    proposedCategory = "preference",
                    proposedFolderPath = "Prefs",
                    proposedTags = listOf("style"),
                    reason = "用户在对话中纠正了回答偏好",
                    sourceRef = MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED,
                    evidenceFingerprint = "fp-update-style-1",
                )
            )
        )
        assertEquals(1, repository.governanceStore.pendingProposals().size)

        // 2. 批准提案（保留历史版本） -> 原子生成新版本并归档旧版本
        val approved = repository.approveProposal(
            proposalId = proposal.proposalId,
            overrideContent = "先给验证结论，再列改动，最后给路径",
            keepHistory = true,
        )
        assertEquals("先给验证结论，再列改动，最后给路径", approved.content)
        assertTrue(requireNotNull(repository.findMemoryById(original.id)).archived)
        assertEquals(original.uuid, MemoryCognitivePolicy.read(approved).supersedesUuid)
        assertEquals(0, repository.governanceStore.pendingProposals().size)

        // 3. 拒绝另一条提案后，相同证据指纹不得重复打扰用户
        val rejected = requireNotNull(
            repository.governanceStore.enqueueProposal(
                MemoryProposal(
                    action = MemoryProposalAction.CREATE,
                    proposedTitle = "噪声记忆",
                    proposedContent = "一次性临时指令",
                    reason = "自动提取",
                    evidenceFingerprint = "fp-noise-once",
                )
            )
        )
        assertTrue(repository.rejectProposal(rejected.proposalId))
        assertEquals(MemoryProposalStatus.REJECTED, repository.governanceStore.findProposal(rejected.proposalId)?.status)
        assertNull(
            "已被拒绝的证据指纹再次提案时应被抑制",
            repository.governanceStore.enqueueProposal(
                MemoryProposal(
                    action = MemoryProposalAction.CREATE,
                    proposedTitle = "噪声记忆",
                    proposedContent = "一次性临时指令",
                    reason = "再次提取",
                    evidenceFingerprint = "fp-noise-once",
                )
            )
        )

        // 4. 活动撤销：停用 AI -> 撤销恢复允许 AI 使用
        repository.setAiEnabled(approved.id, false)
        val pauseEvent = repository.governanceStore.activities.value.first {
            it.type == MemoryActivityType.AI_DISABLED && it.targetUuid == approved.uuid
        }
        repository.undoActivity(pauseEvent.eventId)
        assertTrue(MemoryCognitivePolicy.isAiEnabled(requireNotNull(repository.findMemoryById(approved.id))))
    }

    @Test
    fun staleProcessingAutoSaveCandidatesRecoverToPending() = withRepository { _, store ->
        val profile = "autosave-${UUID.randomUUID()}"
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        val field = ObjectBoxManager::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stores = field.get(ObjectBoxManager) as MutableMap<String, BoxStore>
        stores[profile] = store

        try {
            val candidateRepo = MemoryAutoSaveCandidateRepository(context, profile)
            val box = store.boxFor(MemoryAutoSaveCandidate::class.java)
            val now = 2_000_000_000L
            val staleId = box.put(
                MemoryAutoSaveCandidate(
                    chatId = "chat-1",
                    triggerMessageTimestamp = 1000L,
                    createdAt = Date(now - 30 * 60 * 1000L),
                    updatedAt = Date(now - 30 * 60 * 1000L),
                    status = MemoryAutoSaveCandidate.STATUS_PROCESSING,
                )
            )
            val freshId = box.put(
                MemoryAutoSaveCandidate(
                    chatId = "chat-2",
                    triggerMessageTimestamp = 2000L,
                    createdAt = Date(now - 60_000L),
                    updatedAt = Date(now - 60_000L),
                    status = MemoryAutoSaveCandidate.STATUS_PROCESSING,
                )
            )

            val recovered = candidateRepo.recoverStaleProcessingCandidates(
                staleThresholdMs = 15 * 60 * 1000L,
                nowMs = now,
            )
            assertEquals(1, recovered)
            assertEquals(MemoryAutoSaveCandidate.STATUS_PENDING, box.get(staleId).status)
            assertEquals(MemoryAutoSaveCandidate.STATUS_PROCESSING, box.get(freshId).status)
        } finally {
            stores.remove(profile)
        }
    }

    private fun withRepository(block: suspend (MemoryRepository, BoxStore) -> Unit) = runBlocking(Dispatchers.IO) {
        val profile = "atomicity-${UUID.randomUUID()}"
        val context = mock(Context::class.java)
        val preferences = mock(SharedPreferences::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences)
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        val field = ObjectBoxManager::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stores = field.get(ObjectBoxManager) as MutableMap<String, BoxStore>
        stores[profile] = store
        val logging = mockStatic(Log::class.java)
        try {
            block(MemoryRepository(context, profile), store)
        } finally {
            store.closeThreadResources()
            ObjectBoxManager.close(profile)
            logging.close()
        }
    }
}
