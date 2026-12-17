package com.kiyori.runtime.chat

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProtocol
import com.kiyori.platform.services.core.FailedCompactionRetry
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.api.chat.llmprovider.ProviderToolHistoryProtocolException
import com.kiyori.runtime.api.chat.llmprovider.ProviderToolHistoryViolation
import com.kiyori.runtime.api.chat.llmprovider.StructuredToolCallBridge
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSummaryTranscriptFormatterTest {
    @Test
    fun formatsFortyFourInterleavedToolRoundsWithoutAnyProtocolMarkup() {
        val rawAssistant =
            buildString {
                append("<think>internal reasoning that must not leak</think>\n")
                append("<meta provider=\"deepseek\">opaque</meta>\n")
                append("<status type=\"working\">searching</status>\n")
                repeat(44) { idx ->
                    val callId = "call_%02d_abc".format(idx)
                    if (idx % 2 == 0) {
                        append(
                            """<tool_MeEM name="package_proxy" provider_name="DEEPSEEK" provider_call_id="$callId">""" +
                                """<param name="tool_name">brave_search:web_search</param>""" +
                                """<param name="params">{&quot;q&quot;:&quot;query $idx&quot;}</param>""" +
                                """</tool_MeEM>"""
                        )
                        append("\n")
                        append(
                            """<tool_result_0a5955 name="brave_search:web_search" status="success" provider_tool_name="package_proxy" provider_call_id="$callId">""" +
                                """<content>result body $idx</content></tool_result_0a5955>"""
                        )
                    } else {
                        append(
                            """<tool_dmq0 name="read_file" provider_call_id="$callId">""" +
                                """<param name="path">/tmp/file_$idx.txt</param>""" +
                                """</tool_dmq0>"""
                        )
                        append("\n")
                        append(
                            """<tool_result_d2d8de name="read_file" status="error" provider_call_id="$callId">""" +
                                """<error>not found $idx</error></tool_result_d2d8de>"""
                        )
                    }
                    append("\n")
                }
                append("Final assistant answer.")
            }

        val formatted = ConversationSummaryTranscriptFormatter.formatMessageForSummary(rawAssistant)

        assertFalse(ChatMarkupRegex.containsAnyToolLikeTag(formatted))
        assertFalse(formatted.contains("internal reasoning that must not leak"))
        assertFalse(formatted.contains("<meta"))
        assertFalse(formatted.contains("<status"))
        assertTrue(formatted.contains("[Tool Call: brave_search:web_search]"))
        assertTrue(formatted.contains("[Tool Result: brave_search:web_search | status=success]"))
        assertTrue(formatted.contains("[Tool Call: read_file]"))
        assertTrue(formatted.contains("[Tool Result: read_file | status=error]"))
        assertTrue(formatted.contains("result body 0"))
        assertTrue(formatted.contains("not found 43"))
        assertTrue(formatted.contains("Final assistant answer."))
        assertEquals(44, formatted.lines().count { it.startsWith("[Tool Call:") })
        assertEquals(44, formatted.lines().count { it.startsWith("[Tool Result:") })
        assertTrue(formatted.contains("""params={"q":"query 0"}"""))
    }

    @Test
    fun escapesLiteralAndTruncatedToolMarkupInsidePlainTextAndToolResults() {
        val raw =
            """Discussion about <tool_abc name="shell"> and truncated <tool_result_xyz """ +
                """<tool_result_111 name="read_file" status="success"><content>""" +
                """code snippet: <tool_foo name="bar"><param name="x">1</param></tool_foo>""" +
                """</content></tool_result_111>"""

        val formatted = ConversationSummaryTranscriptFormatter.formatMessageForSummary(raw)

        assertFalse(ChatMarkupRegex.containsAnyToolLikeTag(formatted))
        assertTrue(formatted.contains("&lt;tool_abc"))
        assertTrue(formatted.contains("&lt;tool_result_xyz"))
        assertTrue(formatted.contains("&lt;tool_foo"))
    }

    @Test
    fun sanitizeSummaryPromptTurnsProducesValidProviderMessagesWithoutToolCalls() {
        val assistantWithFortyFourTools =
            buildString {
                repeat(44) { idx ->
                    val callId = "call_$idx"
                    append(
                        """<tool_x$idx name="search" provider_call_id="$callId">""" +
                            """<param name="q">topic $idx</param></tool_x$idx>"""
                    )
                    append(
                        """<tool_result_r$idx name="search" status="success" provider_call_id="$callId">""" +
                            """<content>ok $idx</content></tool_result_r$idx>"""
                    )
                }
            }

        val summaryTurns =
            listOf(
                PromptTurn(kind = PromptTurnKind.SYSTEM, content = "You are a summarizer."),
                PromptTurn(kind = PromptTurnKind.USER, content = "#1: search everything"),
                PromptTurn(kind = PromptTurnKind.ASSISTANT, content = "#2: $assistantWithFortyFourTools"),
                PromptTurn(
                    kind = PromptTurnKind.TOOL_CALL,
                    content = """<tool_orphan name="orphan" provider_call_id="c_orphan"></tool_orphan>""",
                ),
                PromptTurn(
                    kind = PromptTurnKind.TOOL_RESULT,
                    content = """<tool_result_orphan name="orphan" status="success"><content>done</content></tool_result_orphan>""",
                ),
                PromptTurn(kind = PromptTurnKind.USER, content = "Please summarize the conversation."),
            )

        // 先用原始单条 AI 历史复现事故，再验证带额外 Hook 轮次的摘要请求。
        val original = summaryTurns.take(3) + summaryTurns.last()
        val failure = try {
            StructuredToolCallBridge.buildMessagesJson(original, false)
            throw AssertionError("Expected missing tool results in the unprojected history")
        } catch (e: ProviderToolHistoryProtocolException) {
            e
        }
        assertEquals(ProviderToolHistoryViolation.MISSING_TOOL_RESULT, failure.violation)
        assertTrue(failure.message.orEmpty().contains("Missing 44 tool results at user_boundary"))

        val sanitized = ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(summaryTurns)
        assertEquals(sanitized, ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(sanitized))

        assertTrue(sanitized.none { it.kind == PromptTurnKind.TOOL_CALL || it.kind == PromptTurnKind.TOOL_RESULT })
        sanitized
            .filter { it.kind != PromptTurnKind.SYSTEM }
            .forEach { turn ->
                assertFalse(ChatMarkupRegex.containsAnyToolLikeTag(turn.content))
            }

        // Compiles cleanly through the strict structured tool-call bridge without triggering
        // MISSING_TOOL_RESULT at user_boundary, and emits zero tool_calls / role=tool messages.
        val compiledMessages = JSONArray(StructuredToolCallBridge.buildMessagesJson(sanitized, false))
        assertTrue(compiledMessages.length() >= 4)
        for (i in 0 until compiledMessages.length()) {
            val msg = compiledMessages.getJSONObject(i)
            assertFalse(msg.has("tool_calls"))
            assertFalse(msg.optString("role") == "tool")
        }
        assertEquals("system", compiledMessages.getJSONObject(0).getString("role"))
    }

    @Test
    fun repeatedSanitizationPreservesTheAnswerAfterLiteralReasoningTagsInResults() {
        val raw = """<think>hidden</think><tool_result name="read_file"><content>example: <think></content></tool_result>Final answer"""
        val transcript = ConversationSummaryTranscriptFormatter.formatMessageForSummary(raw)
        val history = listOf(PromptTurn(PromptTurnKind.ASSISTANT, transcript))
        assertFalse(transcript.contains("hidden"))
        assertTrue(transcript.contains("example: &lt;think>"))
        assertTrue(transcript.endsWith("Final answer"))
        assertEquals(history, ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(history))
    }

    @Test
    fun hookContentAndDialogueReviewCannotReintroduceToolHistory() {
        val turns = listOf(
            PromptTurn(PromptTurnKind.SYSTEM, "Quote <tool_x> literally"),
            PromptTurn(PromptTurnKind.ASSISTANT, """<think id="1">secret</think><search/>answer"""),
            PromptTurn(PromptTurnKind.USER, "<status/>visible<meta>private</meta><status>busy</status>"),
        )
        val sanitized = ConversationSummaryTranscriptFormatter.sanitizeSummaryPromptTurns(turns)
        assertTrue(sanitized.none { ChatMarkupRegex.containsAnyToolLikeTag(it.content) })
        assertEquals("answer", sanitized[1].content)
        assertEquals("visible", sanitized[2].content)
        val review = buildSummaryDialogueReview("Review\n", listOf("user" to "Explain <tool_x>"))
        assertTrue(ConversationCompactionContract.requireSafeSummaryCheckpoint(review).contains("&lt;tool_x>"))
    }

    @Test
    fun failedCompactionCanOnlyBeSkippedOnceForSameManualSendWithinWindow() {
        val retry = FailedCompactionRetry()
        val route = ConversationCompactionRouteIdentity(
            "config", 0, "DEEPSEEK", ApiProtocol.OPENAI_CHAT_COMPLETIONS, "model",
        )
        val snapshot = ConversationCompactionSnapshot("chat", 1L, 2L, 2L, null, "a".repeat(64), route, 2)
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot.copy(chatId = "other"), true, 919, 1000))
        assertTrue(retry.consume(snapshot, true, 919, 1000))
        assertFalse(retry.consume(snapshot, true, 919, 1000))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot, true, 920, 1000))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot, true, 0, 1000))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot, true, 50, 0))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot, false, 500, 1000))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot.copy(routeIdentity = route.copy(modelIndex = 1)), true, 500, 1000))
        retry.record(snapshot)
        assertFalse(retry.consume(snapshot.copy(rangeDigest = "b".repeat(64)), true, 500, 1000))
        assertFalse(retry.consume(snapshot, true, 500, 1000))
    }
}
