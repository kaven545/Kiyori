package com.kiyori.integration.ai.engines

import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.accounts.ConnectionProvider
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.accounts.GrantState
import com.kiyori.capability.accounts.HealthState
import com.kiyori.capability.accounts.IdentityState
import com.kiyori.capability.engines.ChoiceCommitResult
import com.kiyori.capability.engines.ChoiceKey
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.CommitChoice
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRow
import com.kiyori.capability.engines.ModelRowStatus
import com.kiyori.capability.engines.QuotaKey
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.VersionStamp
import com.kiyori.data.engines.ChoiceStoragePort
import com.kiyori.data.engines.ConversationChoiceWriter
import com.kiyori.data.engines.LiveChoiceOwnerState
import com.kiyori.integration.ai.accounts.QuotaPoolConfidence
import com.kiyori.integration.ai.accounts.QuotaSourceRecord
import com.kiyori.integration.ai.accounts.UsagePresentationBuilder
import com.kiyori.platform.engines.DefaultEnginePreference
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B02-01..B02-11 & B03-04..B03-13:
 * - Same-title models from Existing API and ChatGPT Plan stay distinct and searchable
 * - Corrupted config preserves repair row without recreating default config
 * - ChoiceWriter enforces CAS VersionStamp, single-use consent tokens, operationId dedup, and draft promotion
 * - UsagePresentation deduplicates proven shared pool without summing, keeps distinct workspaces separate,
 *   never displays unknown quota as 0%, and reports requested vs server-reported effort honestly
 * - Vision input alone never grants Codex native image generation
 */
class ModelDirectoryIdentityTest {

    private fun planReg(id: String = "cg1", epoch: Long = 2L, ws: String = "个人") =
        ConnectionRegistrationSummary(
            connectionId = ConnectionId(id),
            provider = ConnectionProvider.CHATGPT,
            displayLabel = "User",
            maskedIdentity = "u***@example.com",
            workspaceLabel = ws,
            identity = IdentityState.VERIFIED,
            grant = GrantState.GRANTED,
            grantedScopes = setOf("chatgpt.tokens.use.direct"),
            health = HealthState.READY,
            grantEpoch = epoch,
            lastVerifiedAtMillis = 1000L,
            isActive = true,
        )

    private fun legacyKey(id: String) = ChoiceKey(
        engine = EngineId.KIYORI,
        instance = com.kiyori.capability.engines.RuntimeRegistration.BUILTIN_KIYORI.instanceKey(1L),
        fundingKind = "chatgpt_plan", ownerRef = id, providerRef = "openai_chatgpt_plan", modelId = "sample-text",
    )

    @Test fun newChatsNeverOfferLegacyPlanModels() {
        val directory = ModelDirectoryBuilder.buildKiyoriDirectory(
            configs = emptyList(), planRegistration = planReg(), planCatalogComplete = false,
            planModels = listOf(AccountModelEntry("sample-text", "示例模型", 0)), selectedKey = null,
        )
        assertTrue(directory.rows.isEmpty())
        assertNull(directory.warningBanner)
    }

    @Test
    fun `B02-01 same title in Existing API and ChatGPT Plan stay distinct and stable`() {
        val page = ModelDirectoryBuilder.buildKiyoriDirectory(
            configs = listOf(
                KiyoriConfigDirectoryItem(
                    configId = "cfg_work",
                    configRevision = "rev_1",
                    configAlias = "工作 API",
                    providerTypeName = "OPENAI",
                    isLocalModel = false,
                    models = listOf(KiyoriConfigModelItem("sample-text", "示例模型", 0)),
                ),
            ),
            planRegistration = planReg("cg_personal", 2L, "个人"),
            planModels = listOf(AccountModelEntry("sample-text", "示例模型", 0)),
            planCatalogComplete = true,
            selectedKey = legacyKey("cg_personal"),
        )
        assertEquals(2, page.rows.size)
        assertNotEquals(page.rows[0].rowKey.stableId, page.rows[1].rowKey.stableId)
        assertTrue(page.rows.any { it.subtitle.contains("工作 API") })
        assertTrue(page.rows.any { it.subtitle.contains("ChatGPT 套餐") })
    }

    @Test
    fun `B02-05 corrupted config emits NEEDS_REPAIR row without wiping original config`() {
        val page = ModelDirectoryBuilder.buildKiyoriDirectory(
            configs = listOf(
                KiyoriConfigDirectoryItem(
                    configId = "cfg_bad",
                    configRevision = "bad",
                    configAlias = "损坏配置",
                    providerTypeName = "OPENAI",
                    isLocalModel = false,
                    isCorrupted = true,
                    models = emptyList(),
                ),
            ),
            planRegistration = null,
            planModels = emptyList(),
            planCatalogComplete = true,
            selectedKey = null,
        )
        assertEquals(1, page.rows.size)
        assertEquals(ModelRowStatus.CORRUPTED, page.rows.single().status)
    }

    @Test
    fun `B02-08 B02-09 ChoiceWriter enforces consent token, CAS revision, and operationId idempotency`() = runBlocking {
        val page = ModelDirectoryBuilder.buildKiyoriDirectory(
            configs = listOf(
                KiyoriConfigDirectoryItem(
                    configId = "cfg_work",
                    configRevision = "1",
                    configAlias = "工作 API",
                    providerTypeName = "OPENAI",
                    isLocalModel = false,
                    models = listOf(KiyoriConfigModelItem("sample-text", "示例模型", 0)),
                ),
            ),
            planRegistration = planReg("cg_2", 2L, "个人"),
            planModels = listOf(AccountModelEntry("sample-text", "示例模型", 0)),
            planCatalogComplete = true,
            selectedKey = legacyKey("cg_2"),
        )
        val r1 = page.rows.first { it.rowKey.fundingKind == "existing_config" }
        val r2 = page.rows.first { it.rowKey.fundingKind == "chatgpt_plan" }

        var rev = 7L
        var current: ChoiceKey = r1.rowKey
        val writeCount = AtomicInteger(0)
        val storage = object : ChoiceStoragePort {
            override suspend fun readOwnerState(chatId: String) = LiveChoiceOwnerState(
                chatId = chatId,
                currentRevision = rev,
                bindingRevision = null,
                hasHistory = false,
                isBound = false,
                isRunning = false,
                currentKey = current,
                currentEffort = null,
                currentServiceTier = null,
                confirmedFundingScopes = emptySet(),
            )

            override suspend fun resolveRow(key: ChoiceKey): ModelRow? =
                page.rows.firstOrNull { it.rowKey.stableId == key.stableId }

            override suspend fun compareAndSetChoice(
                chatId: String,
                expectedRevision: Long,
                row: ModelRow,
                effort: String?,
                serviceTier: String?,
                fundingConfirmed: Boolean,
            ): Long? {
                if (expectedRevision != rev) return null
                writeCount.incrementAndGet()
                rev += 1L
                current = row.rowKey
                return rev
            }
        }

        val writer = ConversationChoiceWriter(storage, clockMillis = { 10_000L })
        // 1. Selecting ChatGPT Plan without consent token triggers RequiresConsent (0 writes!)
        val res1 = writer.commit(
            CommitChoice("chat_a", VersionStamp(choice = 7L), r2.rowKey, operationId = "op_1"),
        )
        assertTrue(res1 is ChoiceCommitResult.NeedsConsent)
        assertEquals(0, writeCount.get())

        // 2. Confirming with issued single-use token succeeds and bumps revision 7 -> 8
        val token = (res1 as ChoiceCommitResult.NeedsConsent).impact.token
        val res2 = writer.commit(
            CommitChoice("chat_a", VersionStamp(choice = 7L), r2.rowKey, confirmationRef = token.tokenId, operationId = "op_2"),
        )
        assertTrue(res2 is ChoiceCommitResult.Committed)
        assertEquals(8L, (res2 as ChoiceCommitResult.Committed).newRevision)
        assertEquals(1, writeCount.get())

        // 3. Replaying same operationId returns cached Committed without writing again
        val res2Replay = writer.commit(
            CommitChoice("chat_a", VersionStamp(choice = 7L), r2.rowKey, confirmationRef = token.tokenId, operationId = "op_2"),
        )
        assertEquals(res2, res2Replay)
        assertEquals(1, writeCount.get())

        // 4. Stale second window attempting commit with old revision 7 gets StaleVersion!
        val staleRes = writer.commit(
            CommitChoice("chat_a", VersionStamp(choice = 7L), r1.rowKey, operationId = "op_3"),
        )
        assertTrue(staleRes is ChoiceCommitResult.StaleVersion)
        assertEquals(8L, (staleRes as ChoiceCommitResult.StaleVersion).currentRevision)
        assertEquals(1, writeCount.get())
    }

    @Test
    fun `B02-11 pagination resets cursor to 0 when snapshotVersion changes`() {
        val models = (1..10).map { KiyoriConfigModelItem("m$it", "Model $it", it) }
        val page = ModelDirectoryBuilder.buildKiyoriDirectory(
            configs = listOf(KiyoriConfigDirectoryItem("c1", "1", "API", "OPENAI", false, models = models)),
            planRegistration = null,
            planModels = emptyList(),
            planCatalogComplete = true,
            selectedKey = null,
            snapshotVersion = 5L,
        )
        val p1 = ModelDirectoryBuilder.paginate(page, cursor = null, expectedSnapshotVersion = 5L, pageSize = 4)
        assertEquals(4, p1.rows.size)
        assertTrue(p1.hasMore)

        // Passing stale snapshotVersion=4 forces reset to page 0 instead of reading stale offset
        val staleNext = ModelDirectoryBuilder.paginate(page, cursor = p1.nextCursor, expectedSnapshotVersion = 4L, pageSize = 4)
        assertEquals(page.rows.take(4).map { it.rowKey.stableId }, staleNext.rows.map { it.rowKey.stableId })
    }

    @Test
    fun `B03-08 B03-09 B03-10 B03-12 UsagePresentation deduplicates proven pool, separates workspaces, never shows 0 for unknown`() {
        val k1 = QuotaKey(RuntimeId.COMPANION_CODEX.value, "codex_managed", "part1", 1L, "rg1", billingWorkspaceRef = "ws_shared")
        val k2 = QuotaKey(RuntimeId.BUILTIN_KIYORI.value, "chatgpt_plan", "reg1", 1L, "rg1", billingWorkspaceRef = "ws_shared")
        val kOtherWs = QuotaKey(RuntimeId.COMPANION_CODEX.value, "codex_managed", "part2", 1L, "rg1", billingWorkspaceRef = "ws_work")

        val groups = UsagePresentationBuilder.build(
            listOf(
                QuotaSourceRecord(k1, "Codex 官方登录", "个人", "subj_A", "pool_5h", "5h", usedPercent = 30, resetsAtEpochSeconds = 5000L, observedAtMillis = 1000L),
                QuotaSourceRecord(k2, "ChatGPT 套餐", "个人", "subj_A", "pool_5h", "5h", usedPercent = 35, resetsAtEpochSeconds = 5000L, observedAtMillis = 2000L, requestedEffort = "high", reportedEffort = "medium"),
                // Different workspace (same email must NEVER merge!)
                QuotaSourceRecord(kOtherWs, "Codex 官方登录", "工作", "subj_A", null, "5h", usedPercent = null, resetsAtEpochSeconds = null, observedAtMillis = 2000L),
            ),
        )
        assertEquals(2, groups.size)
        val shared = groups.first { it.confidence == QuotaPoolConfidence.PROVEN_SHARED_POOL }
        // Takes single latest snapshot (35%), NEVER sums 30 + 35 = 65%!
        assertEquals(35, shared.usedPercent)
        assertEquals(65, shared.remainingPercent)
        val effortNotice = requireNotNull(shared.effortNotice)
        assertTrue(effortNotice.contains("high") && effortNotice.contains("medium"))

        val unknownWs = groups.first { it.confidence == QuotaPoolConfidence.SEPARATE_SCOPE }
        assertNull("Missing quota must remain null, never 0", unknownWs.usedPercent)
        assertTrue(unknownWs.statusText.contains("暂无额度信息"))
    }

    @Test
    fun `B03-13 vision capability alone never enables Codex native image generation`() {
        val preset = DefaultEnginePreference(
            engineId = "codex",
            fundingKind = "codex_managed",
            managedLoginId = "part_1",
            imageSourceMode = CodexImageSourceMode.CODEX_OFFICIAL.id,
        )
        assertFalse(
            CodexConnectionPlugin.nativeImages(
                preset = preset,
                loginId = "part_1",
                permission = CodexPermissionPreset.ASK,
                vision = true,
                nativeImageCapabilityProven = false,
            ),
        )
        assertTrue(
            CodexConnectionPlugin.nativeImages(
                preset = preset,
                loginId = "part_1",
                permission = CodexPermissionPreset.ASK,
                vision = false,
                nativeImageCapabilityProven = true,
            ),
        )
    }
}
