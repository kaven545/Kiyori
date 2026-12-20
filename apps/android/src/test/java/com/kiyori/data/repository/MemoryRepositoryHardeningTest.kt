package com.kiyori.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.data.model.*
import io.objectbox.BoxStore
import java.util.UUID
import java.util.concurrent.Callable
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.*
import org.mockito.ArgumentMatchers.any as anyArgument

/** 使用真实 ObjectBox 数据和仓储，只在事务入口注入取消以命中原宽泛 catch。 */
class MemoryRepositoryHardeningTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun mergeAndBulkDeleteRethrowTransactionCancellation() = withRepository { repository, store ->
        val box = store.boxFor(Memory::class.java)
        val memories = listOf(Memory(title = "甲", content = "甲正文"), Memory(title = "乙", content = "乙正文"))
        box.put(memories)
        val transactionStore = spy(store)
        doAnswer { throw CancellationException("transaction-cancel") }.`when`(transactionStore).runInTx(anyArgument(Runnable::class.java))
        MemoryRepository::class.java.getDeclaredField("store").apply { isAccessible = true; set(repository, transactionStore) }
        expectCancellation { repository.mergeMemories(listOf("甲", "乙"), "合并", "正文", emptyList(), "") }
        expectCancellation { repository.deleteMemoriesByUuids(memories.map { it.uuid }.toSet()) }
        assertEquals(2L, box.count())
        assertTrue(box.all.none { it.archived })
    }

    @Test fun importRethrowsCancellationAndPreservesInvalidInputError() = withRepository { repository, store ->
        val transactionStore = spy(store)
        doAnswer { throw CancellationException("import-cancel") }.`when`(transactionStore)
            .callInTx(anyArgument<Callable<MemoryImportResult>>())
        MemoryRepository::class.java.getDeclaredField("store").apply { isAccessible = true; set(repository, transactionStore) }
        expectCancellation { repository.importMemoriesFromJson("""{"version":"2.0","memories":[],"links":[],"exportDate":1796169600000}""") }
        try { repository.importMemoriesFromJson("invalid-json"); fail("invalid JSON accepted") }
        catch (error: Exception) { assertFalse(error is CancellationException) }
        assertEquals(0L, store.boxFor(Memory::class.java).count())
    }

    @Test fun semanticWeightedScoreRejectsSubFloorCosineNoise() = withRepository { repository, _ ->
        val weights = MemoryRepository.ResolvedSearchWeights(
            scoreMode = MemoryScoreMode.BALANCED,
            effectiveKeywordWeight = 0.5,
            effectiveTagWeight = 0.5,
            effectiveSemanticWeight = 0.45f,
            effectiveEdgeWeight = 0.2,
            semanticKeywordNormFactor = 1.0,
        )
        val noise = repository.computeSemanticWeightedScore(
            rank = 1,
            baseImportance = 0.8f,
            similarity = MemoryRepository.MIN_SEMANTIC_COSINE_SIMILARITY - 0.05f,
            resolvedWeights = weights,
        )
        assertEquals(0.0, noise, 0.0)

        val valid = repository.computeSemanticWeightedScore(
            rank = 1,
            baseImportance = 0.8f,
            similarity = 0.65f,
            resolvedWeights = weights,
        )
        assertTrue(valid > 0.0)
    }

    private suspend fun expectCancellation(block: suspend () -> Unit) {
        try { block(); fail("CancellationException was swallowed") }
        catch (_: CancellationException) { }
    }

    private fun withRepository(block: suspend (MemoryRepository, BoxStore) -> Unit) = runBlocking(Dispatchers.IO) {
        val profile = "hardening-${UUID.randomUUID()}"
        val context = mock(Context::class.java)
        val preferences = mock(SharedPreferences::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences)
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        val field = ObjectBoxManager::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val stores = field.get(ObjectBoxManager) as MutableMap<String, BoxStore>
        stores[profile] = store
        val logging = mockStatic(Log::class.java)
        try { block(MemoryRepository(context, profile), store) }
        finally { store.closeThreadResources(); ObjectBoxManager.close(profile); logging.close() }
    }
}
