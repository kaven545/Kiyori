package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MyObjectBox
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.tools.javascript.getJsToolsDefinition
import io.objectbox.BoxStore
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/**
 * 覆盖记忆库 AI 工具协议、安全边界、预算控制、并发修订校验与 JS 桥接契约。
 */
class MemoryToolContractAndSecurityTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun callerCardIdSpoofingIsRejectedWithPolicyDenied() = withToolFixture { executor, _, _ ->
        val spoofed = tool(
            "query_memory",
            "query" to "*",
            "caller_card_id" to "card-other",
        )
        val result = ToolExecutionManager.withToolRuntimeContext(
            ToolExecutionManager.ToolRuntimeContext(callerCardId = "card-owner")
        ) {
            executor.invokeSuspend(spoofed)
        }
        assertFalse(result.success)
        assertTrue(result.error.orEmpty().contains("POLICY_DENIED"))
    }

    @Test
    fun queryMemorySupportsVisibilityRejectsConflictEnforcesCharBudgetAndExcludesAiDisabled() =
        withToolFixture { executor, repository, _ ->
            val active = requireNotNull(repository.createMemory("活跃事实", "这是可被 AI 检索的较长正文内容 1234567890"))
            val archived = requireNotNull(repository.createMemory("归档事实", "这是归档正文"))
            repository.setArchived(archived.id, true)
            val paused = requireNotNull(repository.createMemory("停用事实", "这是对 AI 暂停使用的记忆"))
            repository.setAiEnabled(paused.id, false)

            // 1. visibility=all + include_archived 冲突参数必须报错
            val conflictResult = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "query_memory",
                        "query" to "*",
                        "visibility" to "all",
                        "include_archived" to "true",
                    )
                )
            }
            assertFalse(conflictResult.success)
            assertTrue(conflictResult.error.orEmpty().contains("Do not combine visibility with include_archived"))

            // 2. include_archived=true 返回活跃 + 归档（但仍排除 AI 停用条目）
            val allVisible = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "query_memory",
                        "query" to "*",
                        "include_archived" to "true",
                    )
                )
            }
            assertTrue(allVisible.success)
            val data = allVisible.result as MemoryQueryResultData
            val returnedUuids = data.memories.map { it.uuid }.toSet()
            assertTrue(active.uuid in returnedUuids)
            assertTrue(archived.uuid in returnedUuids)
            assertFalse("停用 AI 使用的记忆不得出现在 query_memory 中", paused.uuid in returnedUuids)

            // 3. 严格 char_budget：过小预算返回 BUDGET_TOO_SMALL 且不污染 snapshot
            val tightResult = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "query_memory",
                        "query" to "*",
                        "char_budget" to "10",
                    )
                )
            }
            assertFalse(tightResult.success)
            assertTrue(tightResult.error.orEmpty().contains("BUDGET_TOO_SMALL"))
        }

    @Test
    fun getMemoryByTitleEnforcesAiEnabledChunkMutualExclusionAndReinforceFlag() =
        withToolFixture { executor, repository, _ ->
            val normal = requireNotNull(repository.createMemory("测试条目", "正文内容"))
            val paused = requireNotNull(repository.createMemory("私密草稿", "不对 AI 开放"))
            repository.setAiEnabled(paused.id, false)

            // 1. AI 停用条目拒绝通过 get_memory_by_title 读取
            val denied = runAsBoundCard {
                executor.invokeSuspend(tool("get_memory_by_title", "uuid" to paused.uuid))
            }
            assertFalse(denied.success)
            assertTrue(denied.error.orEmpty().contains("disabled for AI"))

            // 2. chunk_index 与 chunk_range 同时传入必须拒绝
            val badSelector = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "get_memory_by_title",
                        "uuid" to normal.uuid,
                        "chunk_index" to "0",
                        "chunk_range" to "0-1",
                    )
                )
            }
            assertFalse(badSelector.success)
            assertTrue(badSelector.error.orEmpty().contains("Specify only one"))

            // 3. reinforce=false 不递增 recallCount
            val beforeRecall = MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(normal.id))).recallCount
            val fetched = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "get_memory_by_title",
                        "uuid" to normal.uuid,
                        "reinforce" to "false",
                    )
                )
            }
            assertTrue(fetched.success)
            val afterRecall = MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(normal.id))).recallCount
            assertEquals(beforeRecall, afterRecall)
        }

    @Test
    fun updateMemoryRejectsMixedChunkParamsAndEnforcesExpectedRevisionCas() =
        withToolFixture { executor, repository, _ ->
            val mem = requireNotNull(repository.createMemory("可修订事实", "版本 1"))
            val rev1 = MemoryCognitivePolicy.revision(requireNotNull(repository.findMemoryById(mem.id)))

            // 1. chunk_index 与元数据字段混用直接拒绝
            val mixed = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "update_memory",
                        "uuid" to mem.uuid,
                        "chunk_index" to "0",
                        "new_content" to "修改分块",
                        "ai_enabled" to "false",
                    )
                )
            }
            assertFalse(mixed.success)
            assertTrue(mixed.error.orEmpty().contains("chunk_index"))

            // 2. 正确的 expected_revision 原子更新成功且修订号递增
            val ok = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "update_memory",
                        "uuid" to mem.uuid,
                        "new_content" to "版本 2",
                        "expected_revision" to rev1.toString(),
                    )
                )
            }
            assertTrue(ok.success)
            assertTrue((ok.result as StringResultData).value.contains("status: committed"))

            // 3. 过期的 expected_revision 被 CAS 拒绝
            val conflict = runAsBoundCard {
                executor.invokeSuspend(
                    tool(
                        "update_memory",
                        "uuid" to mem.uuid,
                        "new_content" to "过期覆写",
                        "expected_revision" to rev1.toString(),
                    )
                )
            }
            assertFalse(conflict.success)
            assertTrue(conflict.error.orEmpty().contains("REVISION_CONFLICT"))
        }

    @Test
    fun memoryFoldersValidatesPaginationBeforeMutating() = withToolFixture { executor, repository, _ ->
        val result = runAsBoundCard {
            executor.invokeSuspend(
                tool(
                    "memory_folders",
                    "action" to "create",
                    "folder_path" to "ShouldNotExist",
                    "offset" to "-5",
                )
            )
        }
        assertFalse(result.success)
        assertTrue(result.error.orEmpty().contains("offset"))
        assertFalse(
            "非法分页参数必须在创建目录之前校验，不能留下副作用目录",
            repository.getAllFolderPaths().contains("ShouldNotExist"),
        )
    }

    @Test
    fun jsToolsMemoryBridgePreservesEmptyStringsBooleansAndZeroValues() {
        val js = getJsToolsDefinition()
        assertTrue(js.contains("options.folderPath !== undefined && options.folderPath !== null"))
        assertTrue(js.contains("options.aiEnabled !== undefined && options.aiEnabled !== null"))
        assertTrue(js.contains("options.pinned !== undefined && options.pinned !== null"))
        assertTrue(js.contains("options.credibility !== undefined && options.credibility !== null"))
        assertTrue(js.contains("options.visibility !== undefined && options.visibility !== null"))
        assertTrue(js.contains("options.expectedRevision !== undefined && options.expectedRevision !== null"))
    }

    private fun tool(name: String, vararg params: Pair<String, String>): AITool =
        AITool(name = name, parameters = params.map { ToolParameter(it.first, it.second) })

    private suspend fun <T> runAsBoundCard(block: suspend () -> T): T =
        ToolExecutionManager.withToolRuntimeContext(
            ToolExecutionManager.ToolRuntimeContext(callerCardId = "card-owner")
        ) {
            block()
        }

    private fun withToolFixture(
        block: suspend (MemoryQueryToolExecutor, MemoryRepository, BoxStore) -> Unit
    ) = runBlocking(Dispatchers.IO) {
        val profile = "tool-contract-${UUID.randomUUID()}"
        val context = mock(Context::class.java)
        val preferences = mock(SharedPreferences::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences)

        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        val storesField = ObjectBoxManager::class.java.getDeclaredField("stores").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stores = storesField.get(ObjectBoxManager) as MutableMap<String, BoxStore>
        stores[profile] = store

        val cardManager = mock(CharacterCardManager::class.java)
        val ownerCard = CharacterCard(
            id = "card-owner",
            name = "Owner",
            memoryProfileBindingMode = CharacterCardMemoryProfileBindingMode.FIXED_PROFILE,
            memoryProfileId = profile,
        )
        `when`(cardManager.getCharacterCard("card-owner")).thenReturn(ownerCard)

        val cardManagerField = CharacterCardManager::class.java.getDeclaredField("INSTANCE").apply {
            isAccessible = true
        }
        val previousCardManager = cardManagerField.get(null)
        cardManagerField.set(null, cardManager)

        val logging = mockStatic(Log::class.java)
        try {
            val executor = MemoryQueryToolExecutor(context)
            val repository = MemoryRepository(context, profile)
            val reposField = MemoryQueryToolExecutor::class.java.getDeclaredField("memoryRepositories").apply {
                isAccessible = true
            }
            @Suppress("UNCHECKED_CAST")
            val repoMap = reposField.get(executor) as MutableMap<String, MemoryRepository>
            repoMap[profile] = repository

            block(executor, repository, store)
        } finally {
            cardManagerField.set(null, previousCardManager)
            store.closeThreadResources()
            ObjectBoxManager.close(profile)
            logging.close()
        }
    }
}
