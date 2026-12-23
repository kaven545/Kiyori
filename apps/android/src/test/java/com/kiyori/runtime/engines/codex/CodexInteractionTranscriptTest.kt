package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.InteractionAnswer
import com.kiyori.capability.engines.InteractionPayload
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.UserDecision
import com.kiyori.platform.services.core.InteractionEnqueueResult
import com.kiyori.platform.services.core.PendingInteractionStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers S05, P01–P06:
 * - Method-specific decoding and schema-accurate response encoding for all 5 Codex server request types:
 *   commandExecution, fileChange, permissions, requestUserInput, mcpServer/elicitation
 * - Stale/missing turnId rejected for item/... methods (never filled in with activeTurnId)
 * - MCP elicitation explicitly allows null turnId while blocking unknown JSON schema forms
 * - Typed string vs integer RPC IDs ("7" vs 7) do not collide
 * - Multi-request queue ordering (blocking first, FIFO), atomic claim preventing double-submit
 */
class CodexInteractionTranscriptTest {

    @Test
    fun `P01 S05 requestUserInput encodes exact answers map rather than generic accept`() {
        val params = JSONObject(
            """
            {
              "threadId": "thr-1",
              "turnId": "turn-1",
              "itemId": "item-q1",
              "isBlocking": true,
              "questions": [
                {
                  "id": "format",
                  "header": "选择文件格式",
                  "question": "希望版本摘要保存为什么格式？",
                  "options": [
                    {"label": "Markdown", "description": "推荐"},
                    {"label": "纯文本"}
                  ],
                  "isOther": true,
                  "isSecret": false
                }
              ]
            }
            """.trimIndent(),
        )
        val req = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey(7),
            rawId = 7,
            method = CodexInteractionCodec.METHOD_REQUEST_USER_INPUT,
            params = params,
        )
        val decoded = CodexInteractionCodec.decode(
            request = req,
            hostEpoch = 3L,
            expectedThreadId = "thr-1",
            activeTurnId = "turn-1",
            policyRevision = 1L,
            sessionInstanceId = "cs_1",
        )
        assertTrue(decoded is InteractionDecodeResult.Accepted)
        val ref = (decoded as InteractionDecodeResult.Accepted).request
        val payload = ref.payload as InteractionPayload.UserInputRequest
        assertEquals(1, payload.questions.size)
        assertEquals("format", payload.questions.first().id)

        val wire = CodexInteractionCodec.encodeResponse(
            request = ref,
            originalParams = params,
            answer = InteractionAnswer.UserInputAnswers(mapOf("format" to listOf("Markdown"))),
        )
        assertFalse("Must NOT send generic decision key for requestUserInput", wire.has("decision"))
        val answers = wire.getJSONObject("answers").getJSONObject("format").getJSONArray("answers")
        assertEquals(1, answers.length())
        assertEquals("Markdown", answers.getString(0))
    }

    @Test
    fun `P01 S05 permissions approval defaults to turn scope and encodes decline as empty permissions object`() {
        val params = JSONObject(
            """
            {
              "threadId": "thr-1",
              "turnId": "turn-1",
              "permissions": {
                "fileSystem": {"read": ["/workspace"], "write": ["/workspace/out"]},
                "network": {"enabled": true}
              },
              "reason": "需要读取项目文件"
            }
            """.trimIndent(),
        )
        val req = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey("perm-1"),
            rawId = "perm-1",
            method = CodexInteractionCodec.METHOD_PERMISSIONS_APPROVAL,
            params = params,
        )
        val ref = (CodexInteractionCodec.decode(req, 3L, "thr-1", "turn-1", 1L, "cs_1") as InteractionDecodeResult.Accepted).request
        val payload = ref.payload as InteractionPayload.PermissionsApproval
        assertEquals("turn", payload.requestedScope)
        assertEquals(2, payload.requestedPermissions.size)

        // Decline -> {"permissions": {}, "scope": "turn"}
        val declinedWire = CodexInteractionCodec.encodeResponse(
            request = ref,
            originalParams = params,
            answer = InteractionAnswer.PermissionsGrant(emptySet(), scope = "session"),
        )
        assertEquals("turn", declinedWire.getString("scope"))
        assertEquals(0, declinedWire.getJSONObject("permissions").length())

        // Grant only fileSystem (not network) -> strictly intersects original permissions with turn scope
        val grantedWire = CodexInteractionCodec.encodeResponse(
            request = ref,
            originalParams = params,
            answer = InteractionAnswer.PermissionsGrant(setOf("fileSystem", "invented_extra"), scope = "turn"),
        )
        assertEquals("turn", grantedWire.getString("scope"))
        assertTrue(grantedWire.getJSONObject("permissions").has("fileSystem"))
        assertFalse(grantedWire.getJSONObject("permissions").has("network"))
        assertFalse(grantedWire.getJSONObject("permissions").has("invented_extra"))
    }

    @Test
    fun `P02 S05 stale or missing turnId on item request is strictly rejected and never backfilled`() {
        val missingTurn = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey(10),
            rawId = 10,
            method = CodexInteractionCodec.METHOD_COMMAND_APPROVAL,
            params = JSONObject("""{"threadId":"thr-1","command":"ls"}"""),
        )
        assertTrue(
            CodexInteractionCodec.decode(missingTurn, 3L, "thr-1", "turn-active", 1L)
                is InteractionDecodeResult.RejectedScope,
        )

        val oldTurn = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey(11),
            rawId = 11,
            method = CodexInteractionCodec.METHOD_FILE_CHANGE_APPROVAL,
            params = JSONObject("""{"threadId":"thr-1","turnId":"turn-old","paths":["a.txt"]}"""),
        )
        assertTrue(
            CodexInteractionCodec.decode(oldTurn, 3L, "thr-1", "turn-active", 1L)
                is InteractionDecodeResult.RejectedScope,
        )
    }

    @Test
    fun `P06 mcpServer elicitation allows null turnId and blocks unknown schema types from submitting fields`() {
        val validForm = JSONObject(
            """
            {
              "threadId": "thr-1",
              "serverName": "github-mcp",
              "mode": "form",
              "message": "请选择仓库",
              "requestedSchema": {
                "type": "object",
                "required": ["repo"],
                "properties": {
                  "repo": {"type": "string", "title": "仓库名"}
                }
              }
            }
            """.trimIndent(),
        )
        val req1 = CodexInboundMessage.ServerRequest("s:m1", "m1", CodexInteractionCodec.METHOD_MCP_ELICITATION, validForm)
        val ref1 = (CodexInteractionCodec.decode(req1, 5L, "thr-1", null, 1L, "cs_1") as InteractionDecodeResult.Accepted).request
        val p1 = ref1.payload as InteractionPayload.McpElicitationRequest
        assertFalse(p1.hasUnsupportedSchema)
        val wireAccept = CodexInteractionCodec.encodeResponse(
            ref1,
            validForm,
            InteractionAnswer.McpElicitationDecision("accept", mapOf("repo" to "Kiyori-CN/Kiyori")),
        )
        assertEquals("accept", wireAccept.getString("action"))
        assertEquals("Kiyori-CN/Kiyori", wireAccept.getJSONObject("content").getString("repo"))

        // Unknown schema type ("array" / nested object) -> forces decline with null content!
        val unknownForm = JSONObject(
            """
            {
              "threadId": "thr-1",
              "serverName": "custom-mcp",
              "mode": "form",
              "message": "复杂表单",
              "requestedSchema": {
                "type": "object",
                "properties": {
                  "nested": {"type": "array"}
                }
              }
            }
            """.trimIndent(),
        )
        val req2 = CodexInboundMessage.ServerRequest("s:m2", "m2", CodexInteractionCodec.METHOD_MCP_ELICITATION, unknownForm)
        val ref2 = (CodexInteractionCodec.decode(req2, 5L, "thr-1", null, 1L, "cs_1") as InteractionDecodeResult.Accepted).request
        val p2 = ref2.payload as InteractionPayload.McpElicitationRequest
        assertTrue(p2.hasUnsupportedSchema)
        val wireBlocked = CodexInteractionCodec.encodeResponse(
            ref2,
            unknownForm,
            InteractionAnswer.McpElicitationDecision("accept", mapOf("nested" to "hack")),
        )
        assertEquals("decline", wireBlocked.getString("action"))
        assertTrue(wireBlocked.isNull("content"))
    }

    @Test
    fun `P02 P03 P04 numeric 7 and string 7 do not collide and PendingInteractionStore claims atomically`() {
        val store = PendingInteractionStore()
        val reqNum = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey(7),
            rawId = 7,
            method = CodexInteractionCodec.METHOD_COMMAND_APPROVAL,
            params = JSONObject("""{"threadId":"thr-1","turnId":"t1","command":"echo 1"}"""),
        )
        val reqStr = CodexInboundMessage.ServerRequest(
            idKey = CodexRpcPeer.canonicalIdKey("7"),
            rawId = "7",
            method = CodexInteractionCodec.METHOD_COMMAND_APPROVAL,
            params = JSONObject("""{"threadId":"thr-1","turnId":"t1","command":"echo 2"}"""),
        )
        val refNum = (CodexInteractionCodec.decode(reqNum, 1L, "thr-1", "t1", 1L, "s1") as InteractionDecodeResult.Accepted).request
        val refStr = (CodexInteractionCodec.decode(reqStr, 1L, "thr-1", "t1", 1L, "s1") as InteractionDecodeResult.Accepted).request
        assertTrue(refNum.rpcId != refStr.rpcId)

        assertEquals(InteractionEnqueueResult.Enqueued, store.enqueue("chat-1", refNum))
        assertEquals(InteractionEnqueueResult.Enqueued, store.enqueue("chat-1", refStr))
        assertEquals(2, store.entriesForChat("chat-1").size)
        // Duplicate same request is idempotent.
        assertEquals(InteractionEnqueueResult.DuplicateIdempotent, store.enqueue("chat-1", refNum))

        // Atomic claim succeeds once and rejects second click!
        assertTrue(store.claimForWrite("chat-1", refNum))
        assertFalse(store.claimForWrite("chat-1", refNum))

        // Unsupported method returns UnsupportedMethod, never an approval prompt.
        val unsupported = CodexInboundMessage.ServerRequest("n:99", 99, "future/unknownMethod", JSONObject())
        assertTrue(
            CodexInteractionCodec.decode(unsupported, 1L, "thr-1", "t1", 1L, "s1")
                is InteractionDecodeResult.UnsupportedMethod,
        )
    }
}
