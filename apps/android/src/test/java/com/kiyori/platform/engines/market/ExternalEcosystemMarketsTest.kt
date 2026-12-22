package com.kiyori.platform.engines.market

import com.kiyori.runtime.engines.codex.CodexEngineAdapter
import com.kiyori.runtime.engines.codex.CodexRpcPeer
import com.kiyori.runtime.engines.codex.ManagedCodexLogin
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalEcosystemMarketsTest {
    @Test
    fun `login completion matcher handles early notification and ignores foreign loginId`() = runBlocking {
        val matcher = ManagedCodexLogin.LoginCompletionMatcher()
        // Foreign completion arrives early
        matcher.onNotification(JSONObject().put("loginId", "other_login").put("success", true))
        // Expected completion arrives BEFORE bindExpectedLoginId (race condition)
        matcher.onNotification(JSONObject().put("loginId", "my_login").put("success", true))
        matcher.bindExpectedLoginId("my_login")
        val completed = kotlinx.coroutines.withTimeout(1_000L) { matcher.await() }
        assertEquals("my_login", completed.getString("loginId"))
        assertTrue(completed.getBoolean("success"))
    }

    @Test
    fun `validates browser oauth urls, parses rate limits with missing windows, and parses full model metadata`() {
        assertEquals(
            "https://auth.openai.com/authorize?client_id=test",
            ManagedCodexLogin.validateBrowserAuthorizeUrl("https://auth.openai.com/authorize?client_id=test"),
        )
        assertTrue(runCatching { ManagedCodexLogin.validateBrowserAuthorizeUrl("http://auth.openai.com/authorize") }.isFailure)
        assertTrue(runCatching { ManagedCodexLogin.validateBrowserAuthorizeUrl("https://user@auth.openai.com/authorize") }.isFailure)
        assertTrue(runCatching { ManagedCodexLogin.validateBrowserAuthorizeUrl("https://auth.openai.com.evil.test/authorize") }.isFailure)

        val limits = ManagedCodexLogin.parseRateLimits(
            JSONObject("""{"limitId":"plus","primary":{"usedPercent":42.5,"windowDurationMins":300,"resetsAt":1800000000}}"""),
            nowMillis = 1_000L,
        )
        assertEquals("plus", limits.limitId)
        assertEquals(42.5, limits.primary?.usedPercent ?: -1.0, 0.01)
        assertEquals(300L, limits.primary?.windowDurationMins)
        assertEquals(1_800_000_000L, limits.primary?.resetsAtEpochSeconds)
        assertNull(limits.secondary)
        assertNull(limits.creditsBalance)

        val meta = CodexEngineAdapter.parseRuntimeModelMetadata(
            JSONObject(
                """{
                    "id":"gpt-5.2-codex",
                    "model":"gpt-5.2-codex",
                    "displayName":"GPT-5.2 Codex",
                    "hidden":false,
                    "defaultReasoningEffort":"high",
                    "supportedReasoningEfforts":[{"reasoningEffort":"medium"},{"reasoningEffort":"high"}],
                    "inputModalities":["text","image"]
                }""",
            ),
        )!!
        assertEquals("GPT-5.2 Codex", meta.displayName)
        assertEquals(listOf("medium", "high"), meta.supportedReasoningEfforts)
        assertEquals("high", meta.defaultReasoningEffort)
        assertTrue("image" in meta.inputModalities)
    }

    @Test
    fun `codex market client enforces local marketplaceKinds, preserves partial load errors, and paginates search`() = runBlocking {
        val s2cIn = PipedInputStream()
        val s2cOut = PipedOutputStream(s2cIn)
        val c2sIn = PipedInputStream()
        val c2sOut = PipedOutputStream(c2sIn)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val receivedListParams = mutableListOf<JSONObject>()

        val peer = CodexRpcPeer(
            hostEpoch = 1L,
            input = s2cIn,
            output = c2sOut,
            scope = scope,
            onNotification = {},
            onServerRequest = {},
            onDisconnected = {},
        )
        peer.start()

        val server = launch(Dispatchers.IO) {
            c2sIn.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val req = JSONObject(line)
                    val id = req.getLong("id")
                    val method = req.getString("method")
                    val params = req.optJSONObject("params") ?: JSONObject()
                    val resp = when (method) {
                        "plugin/installed" -> JSONObject(
                            """{"id":$id,"result":{
                                "marketplaces":[{"name":"local","plugins":[{"id":"p1","name":"Weather","enabled":true}]}],
                                "marketplaceLoadErrors":["remote_hub: unreachable"]
                            }}""",
                        )
                        "plugin/list" -> {
                            receivedListParams += params
                            JSONObject(
                                """{"id":$id,"result":{
                                    "featuredPluginIds":["p_feat"],
                                    "marketplaces":[{"name":"builtin","path":"/local/mp","plugins":[{"id":"p_feat","name":"Featured Tool","description":"Built-in"}]}]
                                }}""",
                            )
                        }
                        "plugin/search" -> JSONObject(
                            """{"id":$id,"result":{"data":[{"id":"p_rem","name":"Git Helper","remoteMarketplaceName":"hub"}],"nextCursor":"c2"}}""",
                        )
                        else -> JSONObject("""{"id":$id,"error":{"code":-32601,"message":"unknown"}}""")
                    }
                    s2cOut.write((resp.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                    s2cOut.flush()
                }
            }
        }

        val installed = CodexPluginMarketClient.listInstalled(peer)
        assertEquals(1, installed.plugins.size)
        assertEquals(listOf("remote_hub: unreachable"), installed.loadErrors)

        val local = CodexPluginMarketClient.listLocalAndFeatured(peer)
        assertEquals(1, receivedListParams.size)
        assertEquals("local", receivedListParams.single().getJSONArray("marketplaceKinds").getString(0))
        assertTrue(local.plugins.single().featured)

        val searched = CodexPluginMarketClient.searchRemote(peer, "git", limit = 20)
        assertEquals(1, searched.plugins.size)
        assertEquals("c2", searched.nextCursor)
        assertTrue(runCatching { CodexPluginMarketClient.searchRemote(peer, "   ") }.isFailure)

        peer.close()
        server.cancel()
        scope.cancel()
    }

    @Test
    fun `dsh public market parses catalog without pairing and distinguishes audit mismatch, missing, and risk`() {
        val indexJson = """{
            "packages":[
                {"name":"pkg-clean","version":"1.2.0","description":"Good","category":"dev","size":4096,"integrity":"sha256-aaa"},
                {"name":"pkg-mismatch","version":"2.0.0","description":"Updated"},
                {"name":"pkg-risk","version":"1.0.0","description":"Risky","hasBuildScripts":true},
                {"name":"pkg-noaudit","version":"0.1.0","description":"Unaudited"}
            ]
        }"""
        val adaptJson = """{"packages":{"pkg-clean":{"status":"verified"}}}"""
        val auditJson = """{"packages":{
            "pkg-clean":{"version":"1.2.0","risk":"clean","summary":"OK"},
            "pkg-mismatch":{"version":"1.9.0","risk":"clean","summary":"Old version"},
            "pkg-risk":{"version":"1.0.0","risk":"high","summary":"Spawns shell"}
        }}"""
        val snapshot = DshPublicMarketClient.parseCatalog(indexJson, adaptJson, auditJson, nowMillis = 5_000L)
        val byName = snapshot.bundles.associateBy { it.packageName }
        assertEquals(ExternalPluginAuditStatus.CLEAN, byName["pkg-clean"]?.auditStatus)
        assertEquals("verified", byName["pkg-clean"]?.compatibilityTag)
        assertEquals(ExternalPluginAuditStatus.VERSION_MISMATCH, byName["pkg-mismatch"]?.auditStatus)
        assertEquals(ExternalPluginAuditStatus.RISK_FLAGGED, byName["pkg-risk"]?.auditStatus)
        assertTrue(byName["pkg-risk"]?.hasBuildScripts == true)
        assertEquals(ExternalPluginAuditStatus.AUDIT_MISSING, byName["pkg-noaudit"]?.auditStatus)
        assertFalse(byName["pkg-noaudit"]?.auditStatus == ExternalPluginAuditStatus.CLEAN)
    }
}
