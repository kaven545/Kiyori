package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.ai.assistance.operit.core.tools.MemoryLinkResultData
import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.kiyori.platform.network.KiyoriScriptNetworkCallIdentity
import com.kiyori.runtime.tools.javascript.JsNativeInterfaceDelegates
import org.json.JSONObject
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
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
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
    fun trustedScriptMetadataStaysOutOfMemoryCommandsWithoutWeakeningTheRoleOrNetworkContracts() =
        withToolFixture { executor, repository, _ ->
            val key = KiyoriScriptNetworkCallIdentity.INTERNAL_PACKAGE_PARAMETER
            val trusted = KiyoriScriptNetworkCallIdentity.trustedParameters("extended_memory_tools", eligible = true)
            fun parse(name: String, vararg fields: Pair<String, Any>) =
                JsNativeInterfaceDelegates.parseToolCall("default", name,
                    JSONObject(mapOf(key to "forged", "caller_card_id" to "card-owner") + fields).toString(), trusted)
            assertEquals("extended_memory_tools", parse("http_request").params[key])
            assertFalse(key in parse("update_user_preferences").params)
            assertFalse(key in parse("update_user_profile").params)
            suspend fun call(name: String, vararg fields: Pair<String, Any>) = runAsBoundCard {
                val request = parse(name, *fields)
                assertFalse(key in request.params)
                assertFalse(request.aiTool.parameters.any { it.name == key })
                executor.invokeSuspend(request.aiTool)
            }
            suspend fun ok(name: String, vararg fields: Pair<String, Any>) =
                call(name, *fields).also { assertTrue("$name: ${it.error}", it.success) }.result
            assertFalse(call("memory_folders", "__operit_unknown" to "fake").success)
            assertFalse(call("memory_folders", "caller_card_id" to "another").success)
            assertFalse(runAsBoundCard { executor.invokeSuspend(tool("memory_folders", key to "spoof")) }.success)
            ok("memory_folders", "action" to "list")
            ok("create_memory", "title" to "Plan", "content" to "start", "library_kind" to "diary", "phase" to "plan")
            ok("create_memory", "title" to "Choice", "content" to "v1", "category" to "decision")
            val a = repository.findMemoriesByTitle("Plan").single().uuid
            val b = repository.findMemoriesByTitle("Choice").single().uuid
            ok("append_diary", "uuid" to a, "content" to "done", "phase" to "closed")
            ok("update_memory", "uuid" to b, "content" to "v2", "pinned" to true)
            assertEquals("v2", repository.findMemoryByUuid(b)?.content)
            val link = ok("link_memories", "source_uuid" to a, "target_uuid" to b, "weight" to 0.4) as MemoryLinkResultData
            val id = requireNotNull(link.linkId)
            ok("query_memory_links", "link_id" to id)
            ok("update_memory_link", "link_id" to id, "weight" to 0.7)
            ok("delete_memory_link", "link_id" to id)
            assertFalse(call("query_memory_links", "link_id" to id).success)
            ok("move_memory", "uuids" to b, "target_folder_path" to "Project")
            assertEquals("Project", repository.findMemoryByUuid(b)?.folderPath)
            assertTrue(ok("memory_folders", "action" to "stats").toString().contains("total=2"))
            ok("delete_memory", "uuids" to "$a,$b", "preview" to true)
            val query = ok("query_memory", "query" to "*") as MemoryQueryResultData
            assertEquals(2, query.total)
            assertEquals("closed", query.memories.single { it.uuid == a }.diaryStatus)
            ok("get_memory_by_title", "uuid" to b, "reinforce" to false)
            ok("delete_memory", "uuids" to "$a,$b")
            assertNull(repository.findMemoryByUuid(a))
            assertNull(repository.findMemoryByUuid(b))
        }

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
            assertEquals("版本 2", repository.findMemoryById(mem.id)?.content)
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
        val created = runAsBoundCard {
            executor.invokeSuspend(tool("memory_folders", "action" to "create", "folder_path" to "LegacyFolder"))
        }
        assertTrue(created.error, created.success)
        assertTrue("LegacyFolder" in repository.getAllFolderPaths())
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

    @Test
    fun strictArgumentsAndNoOpDoNotCommitOrReinforce() = withToolFixture { executor, repository, _ ->
        val m = requireNotNull(repository.createMemory("CaseTitle", "body"))
        val revision = MemoryCognitivePolicy.revision(m)
        suspend fun call(name: String, vararg fields: Pair<String, String>) =
            runAsBoundCard { executor.invokeSuspend(tool(name, *fields)) }
        for ((key, value) in listOf("importance" to "-0.1", "credibility" to "NaN", "pinned" to "1",
            "category" to "fiction", "ai_enabled" to "unknown", "importance" to "1.00000001")) {
            val result = call("update_memory", "uuid" to m.uuid, key to value)
            assertFalse("$key must be validated", result.success)
        }
        assertFalse(call("create_memory", "title" to "d", "content" to "d", "library_kind" to "diary", "phase" to "closed").success)
        assertFalse(call("create_memory", "title" to "d", "content" to "d", "phase" to "plan").success)
        assertFalse(call("query_memory", "query" to "*", "limit" to "101").success)
        assertFalse(call("update_memory", "uuid" to m.uuid).success)
        assertFalse(call("get_memory_by_title", "uuid" to m.uuid, "chunk_index" to "1").success)
        assertFalse(call("get_memory_by_title", "title" to "casetitle").success)
        assertTrue(call("get_memory_by_title", "title" to " CaseTitle ", "reinforce" to "false").success)
        val result = call("update_memory", "uuid" to m.uuid, "content" to "body")
        assertTrue(result.error, result.success)
        assertTrue(result.result.toString().contains("unchanged"))
        val after = MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(m.id)))
        assertEquals(revision, after.revision)
        assertEquals(0, after.recallCount)
    }

    @Test
    fun linkMutationsAreUniqueVisibleAndReportStoredIdentity() = withToolFixture { executor, repository, _ ->
        val a = requireNotNull(repository.createMemory("A", "a"))
        val b = requireNotNull(repository.createMemory("B", "b"))
        suspend fun call(name: String, vararg fields: Pair<String, String>) =
            runAsBoundCard { executor.invokeSuspend(tool(name, *fields)) }
        val ends = arrayOf("source_uuid" to a.uuid, "target_uuid" to b.uuid)
        val result = call("link_memories", *ends, "weight" to "0")
        assertTrue(result.error, result.success)
        val receipt = result.result as com.ai.assistance.operit.core.tools.MemoryLinkResultData
        assertEquals(a.uuid, receipt.sourceUuid)
        assertEquals(b.uuid, receipt.targetUuid)
        assertTrue(requireNotNull(receipt.linkId) > 0L)
        assertFalse(call("link_memories", *ends, "weight" to "0.9").success)
        assertFalse(call("link_memories", *ends, "weight" to "NaN").success)
        assertTrue(call("link_memories", *ends, "link_type" to "contradicts").success)
        val locator = "link_id" to receipt.linkId.toString()
        assertFalse(call("update_memory_link", locator, "new_link_type" to "contradicts").success)
        assertEquals(0f, requireNotNull(repository.findLinkById(requireNotNull(receipt.linkId))).weight)
        assertTrue(call("query_memory_links", locator).success)
        assertFalse(call("query_memory_links", "link_id" to "9999999").success)
        assertFalse(call("delete_memory_link", *ends, "link_id" to "typo").success)
        repository.setAiEnabled(b.id, false)
        assertFalse(call("query_memory_links", locator).success)
        assertFalse(call("delete_memory_link", locator).success)
        assertFalse(call("update_memory_link", locator, "weight" to "1").success)
        assertFalse(call("update_memory", "uuid" to b.uuid, "ai_enabled" to "true").success)
        repository.setAiEnabled(b.id, true)
        assertTrue(call("delete_memory_link", locator).success)
        assertFalse(call("query_memory_links", locator).success)
    }

    @Test
    fun checkedBatchDeletionAndFolderStatsRespectPrivacy() = withToolFixture { executor, repository, _ ->
        val a = requireNotNull(repository.createMemory("A", "a", folderPath = "docs", tags = listOf("tag")))
        val b = requireNotNull(repository.createMemory("B", "b", folderPath = "private", aiEnabled = false))
        val ids = "uuids" to "${a.uuid},${b.uuid}"
        suspend fun call(name: String, vararg fields: Pair<String, String>) =
            runAsBoundCard { executor.invokeSuspend(tool(name, *fields)) }
        val duplicate = call("create_memory", "folder_path" to "private", "title" to "B", "content" to "collision")
        assertFalse(duplicate.success)
        assertFalse(duplicate.error.orEmpty().contains(b.uuid))
        val stats = call("memory_folders", "action" to "stats")
        assertTrue(stats.error, stats.success)
        assertTrue(stats.result.toString().contains("tag=tag count=1"))
        assertFalse(stats.result.toString().contains("private"))
        assertFalse(call("memory_folders", "action" to "delete", "path" to "private").success)
        assertFalse(call("delete_memory", ids).success)
        assertFalse(call("delete_memory", "uuids" to "${a.uuid},missing").success)
        assertTrue(repository.findMemoryByUuid(a.uuid) != null)
        repository.setAiEnabled(b.id, true)
        val preview = call("delete_memory", ids, "preview" to "true")
        assertTrue(preview.error, preview.success)
        assertTrue(repository.findMemoryByUuid(a.uuid) != null)
        val deleted = call("delete_memory", ids)
        assertTrue(deleted.error, deleted.success)
        assertTrue(deleted.result.toString().contains("title=A"))
        assertTrue(repository.findMemoryByUuid(a.uuid) == null && repository.findMemoryByUuid(b.uuid) == null)
    }

    @Test
    fun queryDistinguishesNoMatchesAndKeepsIdentifiersAheadOfPopularPartialMatches() =
        withToolFixture { executor, repository, _ ->
            suspend fun query(text: String, vararg fields: Pair<String, String>): MemoryQueryResultData {
                val result = runAsBoundCard { executor.invokeSuspend(tool("query_memory", "query" to text, *fields)) }
                assertTrue(result.error, result.success)
                return result.result as MemoryQueryResultData
            }
            assertEquals("EMPTY_LIBRARY", query("*").emptyReason)
            val key = requireNotNull(repository.createMemory("记录", "编号 QZX-901 到货", importance = 0.01f))
            repeat(8) { repository.createMemory("QZX-901$it", "QZX-901$it", importance = 1f, pinned = true) }
            val all = query("*", "limit" to "1")
            assertEquals(9, all.total)
            assertEquals(9, all.inScope)
            assertEquals(9, all.librarySize)
            assertTrue(all.hasMore)
            assertTrue(all.toString().contains("Matches: 9 / 9"))
            assertNull(query("*", "as_of" to "2001-01-01").librarySize)
            assertNull(query("*", "folder_path" to "(root)").librarySize)
            val hit = query("QZX-901", "limit" to "1").memories.single()
            assertEquals(key.uuid, hit.uuid)
            assertTrue(hit.exactMatch)
            assertTrue(requireNotNull(hit.score) > 0)
            assertEquals("BELOW_THRESHOLD", query("QZX-901", "threshold" to "99999").emptyReason)
            assertEquals("FILTERED_OUT", query("*", "category" to "decision").emptyReason)
            assertEquals("NO_MATCH", query("zzq-978601").emptyReason)
            assertTrue(query("*", "as_of" to "2001-01-01").memories.isEmpty())
        }

    @Test
    fun issuedCursorsBindSelectionAndNamedSetsExplicitlyShareHistory() =
        withToolFixture { executor, repository, _ ->
            repeat(6) { repository.createMemory("SQLite $it", "short", tags = listOf("db")) }
            suspend fun call(vararg fields: Pair<String, String>) =
                runAsBoundCard { executor.invokeSuspend(tool("query_memory", *fields)) }
            suspend fun page(vararg fields: Pair<String, String>) = call(*fields).also {
                assertTrue(it.error, it.success)
            }.result as MemoryQueryResultData

            assertFalse(executor.validateParameters(tool("query_memory")).valid)
            assertFalse(executor.validateParameters(tool("query_memory", "tags" to "db", "threshold" to "1")).valid)
            assertTrue(executor.validateParameters(tool("query_memory", "tags" to "db")).valid)
            assertFalse(call("start_time" to "2024-02-30").success)
            assertFalse(call("start_time" to "2024-01-01", "end_time" to "2023-12-31").success)
            assertEquals(6, page("start_time" to "2000-01-01", "end_time" to "2100-01-01").total)
            assertFalse(call().success)
            assertFalse(call("query" to "").success)
            assertFalse(call("pinned_only" to "false").success)
            assertFalse(call("query" to "*", "threshold" to "0.1").success)
            assertFalse(call("tags" to "db", "threshold" to "1").success)
            val filtered = page("tags" to "db")
            assertEquals(6, filtered.total)
            assertNull(filtered.threshold)
            assertEquals("EMPTY_AT_TIME", page("as_of" to "2000-01-01").emptyReason)
            val q = "query" to "SQLite"
            val first = page(q, "limit" to "1")
            val cursor = "snapshot_id" to requireNotNull(first.snapshotId)
            assertEquals("query", first.snapshotMode)
            assertTrue(first.toString().contains("Returned: 1, unseen: 5"))
            assertTrue(first.hasMore)
            assertTrue(call(q, "snapshot_id" to "mq1_unknown").error.orEmpty().contains("SNAPSHOT_EXPIRED"))
            assertTrue(call("query" to "SQL*", cursor).error.orEmpty().contains("SNAPSHOT_MISMATCH"))
            assertTrue(call(q, "sort_by" to "title", cursor).error.orEmpty().contains("SNAPSHOT_MISMATCH"))
            assertTrue(call(q, "tags" to "db", cursor).error.orEmpty().contains("SNAPSHOT_MISMATCH"))
            assertTrue(call(q, cursor, "char_budget" to "40").error.orEmpty().contains("BUDGET_TOO_SMALL"))
            val next = page(q, cursor, "limit" to "10", "char_budget" to "900")
            assertTrue(next.toString().length <= 900)
            assertEquals(6, next.total)
            assertEquals(1, next.excludedBySnapshotCount)
            assertTrue(next.memories.isNotEmpty() && next.hasMore)
            val last = page(q, cursor)
            assertFalse(last.hasMore)
            assertEquals(6, (first.memories + next.memories + last.memories).map { it.uuid }.distinct().size)

            // Resuming an issued mq1_ cursor by snapshot_id alone (omitting query & filters) inherits the original selection.
            val firstQueryless = page(q, "limit" to "2")
            val cursorQueryless = "snapshot_id" to requireNotNull(firstQueryless.snapshotId)
            assertTrue(executor.validateParameters(tool("query_memory", cursorQueryless)).valid)
            val resumedQueryless = page(cursorQueryless, "limit" to "2")
            assertEquals(6, resumedQueryless.total)
            assertEquals(2, resumedQueryless.excludedBySnapshotCount)
            assertEquals(2, resumedQueryless.memories.size)
            assertTrue(resumedQueryless.hasMore)
            assertTrue(
                (firstQueryless.memories + resumedQueryless.memories).map { it.uuid }.distinct().size == 4
            )
            assertTrue(call("snapshot_id" to "mq1_missing_resume").error.orEmpty().contains("SNAPSHOT_EXPIRED"))

            val named = "snapshot_id" to "research"
            val shared = page(q, named, "limit" to "1")
            assertEquals("shared", shared.snapshotMode)
            assertTrue(shared.toString().contains("no prior history"))
            assertEquals(5, page("query" to "SQL*", named).memories.size)
        }

    @Test
    fun lexicalEvidenceRespectsBoundariesEscapesAndTitlePrivacy() =
        withToolFixture { executor, repository, _ ->
            suspend fun search(text: String) = runAsBoundCard {
                executor.invokeSuspend(tool("query_memory", "query" to text))
            }.also { assertTrue(it.error, it.success) }.result as MemoryQueryResultData
            suspend fun read(title: String) = runAsBoundCard {
                executor.invokeSuspend(tool("get_memory_by_title", "title" to title, "reinforce" to "false"))
            }
            repository.createMemory("MixedCase", "编号 TN-2520")
            repository.createMemory("Long", "TN25200")
            repository.createMemory("Other", "TN 2521")
            for (q in listOf("TN2520", "tn-2520", "TN 2520")) {
                assertEquals("MixedCase", search(q).memories.single().title)
            }
            assertTrue(read("mixedcase").error.orEmpty().contains("TITLE_CASE_MISMATCH"))
            repository.createMemory("PrivateName", "private", aiEnabled = false)
            assertFalse(read("privatename").error.orEmpty().contains("TITLE_CASE_MISMATCH"))
            repository.createMemory("Literal", "a*b")
            repository.createMemory("Wildcard", "a---b")
            assertEquals("Literal", search("a*b").memories.first().title)
            assertEquals("Literal", search("a\\*b").memories.single().title)
            assertEquals("Literal", search("\\*").memories.single().title)
            repository.createMemory("记忆库接口清单", "记录")
            assertTrue(search("量子纠缠火箭发动机采购清单").memories.isEmpty())
            assertTrue(search("清单").memories.isNotEmpty())
        }

    @Test
    fun boundedPagesAreExactAndConcurrentQueriesNeverReturnTheSameEntry() =
        withToolFixture { executor, repository, _ ->
            repeat(6) { repository.createMemory("item $it", "text ".repeat(200)) }
            val snapshot = "k".repeat(120)
            suspend fun page(budget: Int, count: Int = 2) = runAsBoundCard {
                executor.invokeSuspend(tool("query_memory", "query" to "*", "snapshot_id" to snapshot,
                    "limit" to count.toString(), "char_budget" to budget.toString()))
            }
            assertFalse(page(50).success)
            val first = page(1600)
            assertTrue(first.error, first.success)
            val data = first.result as MemoryQueryResultData
            assertTrue(data.toString().length <= 1600)
            assertEquals(1, data.memories.size)
            assertEquals(1, data.omittedByBudgetCount)
            val pages = coroutineScope {
                List(5) {
                    async { page(1600, 1).result as MemoryQueryResultData }
                }.map { it.await() }
            }
            val ids = (pages + data).flatMap { it.memories }.map { it.uuid }
            assertEquals(6, ids.size)
            assertEquals(6, ids.toSet().size)
            assertEquals("SNAPSHOT_EXHAUSTED", (page(1600).result as MemoryQueryResultData).emptyReason)
        }

    @Test
    fun inlineKnowledgeChunksUseDocumentBoundariesAndRejectOutOfRangeReads() =
        withToolFixture { executor, repository, _ ->
            val note = requireNotNull(repository.createMemory("note", "甲".repeat(2100) + "查找标识 QZX-901", libraryKind = "knowledge"))
            suspend fun read(vararg fields: Pair<String, String>) = runAsBoundCard {
                executor.invokeSuspend(tool("get_memory_by_title", "uuid" to note.uuid, *fields))
            }
            assertFalse(read("chunk_index" to "0").success)
            assertFalse(read("chunk_range" to "2-1").success)
            assertFalse(read("chunk_range" to "1-9999").success)
            assertFalse(read("limit" to "5").success)
            val result = read("query" to "QZX-901", "limit" to "1", "reinforce" to "false")
            assertTrue(result.error, result.success)
            assertTrue(result.result.toString().contains("QZX-901"))
            assertTrue(result.result.toString().contains("Match UTF-16 ["))
            assertFalse(result.result.toString().contains("甲".repeat(2000)))
            assertEquals(0, MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(note.id))).recallCount)
            assertTrue(read("chunk_index" to "1").success)
            assertEquals(1, MemoryCognitivePolicy.read(requireNotNull(repository.findMemoryById(note.id))).recallCount)
        }

    @Test
    fun metadataAndLifecycleRoundTripThroughTheActualToolResults() =
        withToolFixture { executor, repository, _ ->
            suspend fun call(name: String, vararg fields: Pair<String, String>) =
                runAsBoundCard { executor.invokeSuspend(tool(name, *fields)) }
            val create = call("create_memory", "title" to "decision", "content" to "body", "category" to "decision",
                "source" to "meeting", "content_type" to "text/markdown", "pinned" to "true", "valid_until" to "2032-01-01")
            assertTrue(create.error, create.success)
            val selected = call("query_memory", "query" to "*", "category" to "decision", "pinned_only" to "true")
            val item = (selected.result as MemoryQueryResultData).memories.single()
            assertEquals("decision", item.category)
            assertEquals("meeting", item.source)
            assertEquals("text/markdown", item.contentType)
            assertTrue(item.pinned)
            assertTrue(item.validUntil != null)
            assertTrue(call("update_memory", "uuid" to item.uuid, "archived" to "true", "valid_until" to "", "pinned" to "false").success)
            val archived = call("query_memory", "query" to "*", "visibility" to "archived")
            val latest = (archived.result as MemoryQueryResultData).memories.single()
            assertTrue(latest.archived)
            assertTrue(latest.validUntil == null)
            assertFalse(latest.pinned)
            val diary = requireNotNull(repository.createMemory("day", "begin", libraryKind = "diary"))
            val closed = call("append_diary", "uuid" to diary.uuid, "phase" to "closed")
            assertTrue(closed.success)
            assertTrue(closed.result.toString().contains("timestamp only"))
            assertFalse(call("append_diary", "uuid" to diary.uuid, "content" to "unexpected").success)
            val read = call("get_memory_by_title", "uuid" to diary.uuid)
            assertEquals("closed", (read.result as MemoryQueryResultData).memories.single().diaryStatus)
            assertTrue(call("append_diary", "uuid" to diary.uuid, "phase" to "progress",
                "content" to "step", "reopen" to "true").success)
            val active = call("get_memory_by_title", "uuid" to diary.uuid)
            assertEquals("active", (active.result as MemoryQueryResultData).memories.single().diaryStatus)

            // Validation errors are specific and actionable for blank title/content and initial diary phase.
            val blankTitle = call("create_memory", "title" to "   ", "content" to "body")
            assertFalse(blankTitle.success)
            assertTrue(blankTitle.error.orEmpty().contains("title cannot be empty"))
            val blankContent = call("create_memory", "title" to "nonblank", "content" to "   ")
            assertFalse(blankContent.success)
            assertTrue(blankContent.error.orEmpty().contains("content cannot be blank"))
            val closedNewDiary = call("create_memory", "title" to "d-closed", "content" to "body", "library_kind" to "diary", "phase" to "closed")
            assertFalse(closedNewDiary.success)
            assertTrue(closedNewDiary.error.orEmpty().contains("Opening phase for a new diary"))
            assertFalse(closedNewDiary.error.orEmpty().contains("for diary only"))

            // memory_folders(action=stats) uses (root) consistently with query_memory(folder_path=(root)).
            val stats = call("memory_folders", "action" to "stats")
            assertTrue(stats.error, stats.success)
            assertTrue(stats.result.toString().contains("folder=(root)"))
            assertFalse(stats.result.toString().contains("folder=/ "))
        }

    private fun tool(name: String, vararg params: Pair<String, String>): AITool =
        AITool(name = name, parameters = params.map { ToolParameter(it.first, it.second) })

    private suspend fun <T> runAsBoundCard(block: suspend () -> T): T =
        ToolExecutionManager.withToolRuntimeContext(
            ToolExecutionManager.ToolRuntimeContext(callerCardId = "card-owner")
        ) {
            block()
        }

    // Mockito static mocks are thread-local. Install one per active worker, including IO resumptions.
    private class AndroidTestLog : AbstractCoroutineContextElement(Key), ThreadContextElement<Boolean> {
        companion object Key : CoroutineContext.Key<AndroidTestLog>
        private val active = ThreadLocal<org.mockito.MockedStatic<Log>>()
        @Volatile var store: BoxStore? = null
        override fun updateThreadContext(context: CoroutineContext): Boolean {
            if (active.get() != null) return false
            active.set(mockStatic(Log::class.java))
            return true
        }
        override fun restoreThreadContext(context: CoroutineContext, oldState: Boolean) {
            if (oldState) {
                // A suspended coroutine may resume on a different IO worker. Release each
                // cached reader before returning its owning thread to the pool.
                store?.takeUnless { it.isClosed }?.closeThreadResources()
                active.get()?.close()
                active.remove()
            }
        }
    }

    private fun withToolFixture(
        block: suspend (MemoryQueryToolExecutor, MemoryRepository, BoxStore) -> Unit
    ) = runBlocking(Dispatchers.IO + AndroidTestLog()) {
        val profile = "tool-contract-${UUID.randomUUID()}"
        val context = mock(Context::class.java) { call ->
            if (call.method.name == "getString") "Test folder"
            else org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        }
        val preferences = mock(SharedPreferences::class.java) { call ->
            when (call.method.name) {
                "getFloat", "getInt", "getLong", "getBoolean", "getString" -> call.arguments[1]
                else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
            }
        }
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(temporary.root)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences)

        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        val workers = requireNotNull(coroutineContext[AndroidTestLog])
        workers.store = store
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
            workers.store = null
            ObjectBoxManager.close(profile)
        }
    }
}
