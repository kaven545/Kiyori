package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.ArtifactKind
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.RuntimeLifecycleState
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.capability.engines.RuntimeStatusTone
import com.kiyori.capability.engines.WorkspaceBackendKind
import com.kiyori.capability.engines.WorkspaceFileId
import com.kiyori.data.engines.ArtifactIndex
import com.kiyori.data.engines.WorkspaceRootRepository
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.accounts.deepseek.DshSessionTransport
import com.kiyori.platform.engines.CompanionRuntimeProbeResult
import com.kiyori.platform.engines.dsh.DshGatewayTransport
import com.kiyori.platform.engines.dsh.DshJournalCodec
import com.kiyori.platform.engines.dsh.DshMuxSubscribeFrame
import com.kiyori.runtime.engines.codex.HostBudgetTier
import com.kiyori.runtime.engines.codex.HostCallBudget
import java.io.ByteArrayInputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the unified five-axis runtime status projection, logical WorkspaceFileId URI/prefix
 * decoding, stable WorkspaceRootRepository lookup, ArtifactIndex scoping, multi-tier HostCallBudget
 * with loop guard, and upstream-aligned DSH Gateway prompt/selectModel/mux wire contracts.
 */
class RuntimeArchitectureAndWiringTest {

    @Test
    fun `RuntimeStatusProjection keeps DSH honest until sessionTransportVerified and keeps Antigravity preview-only`() {
        val dshPairedOnly = RuntimeStatusProjection.projectDsh(
            checking = false,
            hostAvailable = true,
            accountSignedIn = true,
            probe = DshSessionCapabilityProbe(
                hostPaired = true,
                accountSignedIn = true,
                sessionProtocolSupported = true,
                sessionTransportVerified = false,
                availableModels = listOf("deepseek-reasoner"),
            ),
        )
        assertEquals(RuntimeLifecycleState.PROTOCOL_UNVERIFIED, dshPairedOnly.lifecycleState)
        assertEquals(RuntimeStatusTone.WARNING, dshPairedOnly.tone)
        assertFalse(dshPairedOnly.canStartConversation)

        val dshVerified = RuntimeStatusProjection.projectDsh(
            checking = false,
            hostAvailable = true,
            accountSignedIn = true,
            probe = DshSessionCapabilityProbe(
                hostPaired = true,
                accountSignedIn = true,
                sessionProtocolSupported = true,
                sessionTransportVerified = true,
                availableModels = listOf("deepseek-reasoner"),
            ),
        )
        assertEquals(RuntimeLifecycleState.READY, dshVerified.lifecycleState)
        assertEquals(RuntimeStatusTone.SUCCESS, dshVerified.tone)
        assertTrue(dshVerified.canStartConversation)

        val agy = RuntimeStatusProjection.projectAntigravityPreview()
        assertEquals(EngineId.ANTIGRAVITY, agy.engineId)
        assertEquals(RuntimeLifecycleState.PREVIEW_ONLY, agy.lifecycleState)
        assertFalse(agy.canStartConversation)

        val codexReady = RuntimeStatusProjection.projectCodex(
            checking = false,
            probe = CompanionRuntimeProbeResult(
                state = RuntimeInstallState.READY,
                packageName = "com.kiyori.codexruntime",
                cliVersion = "0.178.0",
            ),
            hasOfficialLogin = true,
            hasLegacyPlanOnly = false,
            activeWorkspaceLabel = "Personal",
        )
        assertEquals(RuntimeLifecycleState.READY, codexReady.lifecycleState)
        assertTrue(codexReady.canStartConversation)
    }

    @Test
    fun `WorkspaceFileId encodes and decodes kiyori URIs and root-prefixed paths while rejecting traversal`() {
        val id = WorkspaceFileId("ws_abc123", "src/main/App.kt")
        val uri = id.toLogicalUri()
        assertEquals("kiyori://workspace/ws_abc123/src/main/App.kt", uri)
        assertEquals(id, WorkspaceFileId.parseLogicalUri(uri))
        assertNull(WorkspaceFileId.parseLogicalUri("kiyori://workspace/ws_abc123/../secret.txt"))

        val prefixed = WorkspaceFileId.parseRootPrefixedPath(
            raw = "ws_abc123:docs/README.md",
            knownRootKeys = setOf("ws_abc123", "ws_other"),
        )
        assertEquals(WorkspaceFileId("ws_abc123", "docs/README.md"), prefixed)
        assertNull(WorkspaceFileId.parseRootPrefixedPath("unknown_root:docs/README.md", setOf("ws_abc123")))
    }

    @Test
    fun concurrentWorkspaceDiscoveryDoesNotCreateCompetingRoots() {
        val repo = WorkspaceRootRepository()
        val start = java.util.concurrent.CyclicBarrier(7)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(7)
        try {
            val results = List(7) {
                workers.submit<String> {
                    start.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    repo.getOrRegisterLocalRootSync("chat:c", "workspace", WorkspaceBackendKind.ANDROID_DIRECT,
                        "android", "/workspace", "/workspace").rootKey
                }
            }
            val keys = results.map { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }.distinct()
            assertEquals(keys.single(), repo.matchLongestVerifiedMount("/workspace/image.jpg", "android")?.first?.rootKey)
        } finally {
            workers.shutdownNow()
        }
    }

    @Test
    fun `WorkspaceRootRepository returns identical stable rootKey for same physical dir`() {
        val repo = WorkspaceRootRepository()
        val r1 = repo.getOrRegisterLocalRootSync(
            ownerScopeRef = "chat:c1",
            alias = "workspace",
            backendKind = WorkspaceBackendKind.ANDROID_DIRECT,
            environmentKey = "android",
            verifiedDisplayPath = "/storage/emulated/0/Download/Kiyori/workspace",
            hostPhysicalPath = "/storage/emulated/0/Download/Kiyori/workspace",
        )
        val r2 = repo.getOrRegisterLocalRootSync(
            ownerScopeRef = "chat:c1",
            alias = "workspace",
            backendKind = WorkspaceBackendKind.ANDROID_DIRECT,
            environmentKey = "android",
            verifiedDisplayPath = "/storage/emulated/0/Download/Kiyori/workspace",
            hostPhysicalPath = "/storage/emulated/0/Download/Kiyori/workspace",
        )
        assertEquals(r1.rootKey, r2.rootKey)
        assertEquals("/storage/emulated/0/Download/Kiyori/workspace", repo.resolveHostAbsolutePath(r1.rootKey))
        assertNull(repo.resolveHostAbsolutePath("root_0"))
    }

    @Test
    fun `HostCallBudget supports multi-tier capacities and trips consecutive identical failure loop guard`() {
        val std = HostCallBudget.forTier(HostBudgetTier.STANDARD)
        assertEquals(256, std.limit)
        assertEquals(64, HostCallBudget.forTier(HostBudgetTier.FAST).limit)
        assertEquals(1024, HostCallBudget.forTier(HostBudgetTier.DEEP).limit)

        repeat(4) {
            assertFalse(std.recordOutcome("kiyori_call_extension", "args_hash", success = false, errorCode = "HTTP_422"))
        }
        assertTrue(std.recordOutcome("kiyori_call_extension", "args_hash", success = false, errorCode = "HTTP_422"))
        assertTrue(std.isRetryLoopTripped())

        assertFalse(std.recordOutcome("kiyori_call_extension", "args_hash", success = true))
        assertFalse(std.isRetryLoopTripped())
    }

    @Test
    fun `DSH Gateway sends official request content blocks, decodes composite selectModel, and builds mux frame`() = runBlocking {
        var lastMethod: String? = null
        var lastParams: JSONObject? = null
        val transport = object : DshSessionTransport {
            override val isHostAvailable: Boolean = true
            override val origin: String = "http://127.0.0.1:3080"
            override val hostEpoch: Long = 3L
            override suspend fun probeSessionCapability(): DshSessionCapabilityProbe =
                DshSessionCapabilityProbe(hostPaired = true, accountSignedIn = true, sessionProtocolSupported = true)

            override suspend fun callSessionRpc(method: String, params: JSONObject): Result<Any?> {
                lastMethod = method
                lastParams = params
                return when (method) {
                    "session/selectModel" -> Result.success(
                        JSONObject().put(
                            "selected",
                            JSONObject().put("provider", "deepseek").put("model", "deepseek-reasoner"),
                        ),
                    )
                    "session/prompt" -> Result.success(JSONObject().put("accepted", true).put("turnId", "turn_99"))
                    else -> Result.success(JSONObject())
                }
            }
        }
        val gateway = DshGatewayTransport(transportProvider = { transport }, codec = DshJournalCodec())

        val sel = gateway.selectModel("sess-1", "deepseek-reasoner", provider = "deepseek").getOrThrow()
        assertTrue(sel.selected)
        assertEquals("deepseek", sel.provider)
        assertEquals("deepseek-reasoner", sel.modelId)
        assertEquals("deepseek", lastParams?.optString("provider"))

        val ack = gateway.submitPrompt("sess-1", "req-1", "Hello DSH", mode = "queue").getOrThrow()
        assertTrue(ack.accepted)
        assertEquals("turn_99", ack.turnId)
        assertEquals("session/prompt", lastMethod)
        val reqObj = lastParams?.optJSONObject("request")
        assertNotNull(reqObj)
        assertEquals("sess-1", reqObj?.optString("sessionId"))
        val contentArr = reqObj?.optJSONArray("content")
        assertEquals(1, contentArr?.length())
        assertEquals("text", contentArr?.getJSONObject(0)?.optString("type"))
        assertEquals("Hello DSH", contentArr?.getJSONObject(0)?.optString("text"))

        val muxWire = DshMuxSubscribeFrame(
            streamId = "sub_1",
            sessionId = "sess-1",
            sinceSeq = 4L,
        ).toWireJson()
        assertEquals("subscribe", muxWire.optString("op"))
        assertEquals("session/follow", muxWire.optString("method"))
        assertEquals("sess-1", muxWire.getJSONObject("params").getJSONObject("address").optString("sessionId"))
        assertTrue(muxWire.getJSONObject("params").optBoolean("assistantStream"))
    }

    @Test
    fun `ArtifactIndex isolates readable file handles per chat`() = runBlocking {
        val dir = Files.createTempDirectory("kiyori_art_wire_test").toFile()
        try {
            val index = ArtifactIndex(storageRootDir = dir)
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            )
            val handle = index.registerStream(
                chatId = "chat_A",
                turnKey = "hosted:run_1",
                originKey = "img_1",
                kind = ArtifactKind.GENERATED_IMAGE,
                declaredMime = "image/png",
                inputStream = ByteArrayInputStream(pngBytes),
                width = 16,
                height = 16,
            ).getOrThrow()

            assertNotNull(index.getReadableFileForChat("chat_A", handle.artifactId))
            assertNull(index.getReadableFileForChat("chat_B", handle.artifactId))
        } finally {
            dir.deleteRecursively()
        }
    }
}
