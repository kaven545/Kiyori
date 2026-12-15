package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.api.chat.enhance.ConversationInputProjection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class RelayToolCompatibilityTest {
    private fun responseEvent(type: String) = JSONObject().put("type", type)
    private fun responseCall(id: String, arguments: String = "{}") = JSONObject()
        .put("type", "function_call").put("id", "fc_$id").put("call_id", id)
        .put("name", "lookup").put("arguments", arguments)
    private fun completed(vararg calls: JSONObject) = responseEvent("response.completed")
        .put("response", JSONObject().put("id", "resp_fixture").put("status", "completed")
            .put("output", JSONArray(calls.toList())))
    private fun sse(events: List<JSONObject>) = events.joinToString("") { "data: $it\n\n" }

    @Test fun responsesParallelToolsAndLateReasoningStayOutsideOneAnother() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val first = responseCall("a", "{\"text\":\"haha\"}")
                val second = responseCall("b", "{\"nested\":{\"enabled\":true,\"items\":[1,2]}}")
                val events = listOf(
                    responseEvent("response.reasoning_text.delta").put("output_index", 0)
                        .put("content_index", 0).put("delta", "Plan."),
                    responseEvent("response.output_item.added").put("output_index", 1)
                        .put("item", JSONObject(first.toString()).put("arguments", "")),
                    responseEvent("response.output_item.added").put("output_index", 2)
                        .put("item", JSONObject(second.toString()).put("arguments", "")),
                    responseEvent("response.function_call_arguments.delta").put("output_index", 1)
                        .put("delta", "{\"text\":\""),
                    responseEvent("response.function_call_arguments.delta").put("output_index", 2)
                        .put("delta", second.getString("arguments")),
                    responseEvent("response.function_call_arguments.delta").put("output_index", 1).put("delta", "ha"),
                    responseEvent("response.function_call_arguments.delta").put("output_index", 1).put("delta", "ha"),
                    responseEvent("response.function_call_arguments.delta").put("output_index", 1).put("delta", "\"}"),
                    responseEvent("response.reasoning_text.done").put("output_index", 0)
                        .put("content_index", 0).put("text", "Plan. Refined."),
                    responseEvent("response.output_text.delta").put("delta", "I will look up both."),
                    responseEvent("response.reasoning_text.delta").put("output_index", 0)
                        .put("content_index", 0).put("delta", " Late reasoning."),
                    completed(first, second),
                )
                server.enqueue(MockResponse().setBody(sse(events)))
                server.start()
                val output = StringBuilder()
                StreamProvider(server.url("/v1/responses").toString(), true).sendMessage(mock(),
                    listOf(PromptTurn(PromptTurnKind.USER, "look up")), emptyList(), true, true, null)
                    .collect { output.append(it) }
                val invocations = com.kiyori.runtime.api.chat.enhance.ToolExecutionManager.extractToolInvocations(output.toString())
                assertEquals(listOf("a", "b"), invocations.map { it.providerCallId })
                assertEquals("haha", invocations[0].tool.parameters.single().value)
                assertTrue(output.indexOf("</think>") < output.indexOf("<tool_"))
                assertTrue(output.contains("<think> Late reasoning.</think>"))
                val closed = output.toString() + invocations.joinToString("") {
                    "\n<tool_result name=\"lookup\" provider_call_id=\"${it.providerCallId}\"><content>ok</content></tool_result>"
                } + "\nFinal report"
                assertEquals(closed, com.kiyori.runtime.chat.AssistantReplayHistoryProjector.requireClosed(closed, "assistant_completion"))
                val saved = com.kiyori.platform.services.core.MessageProcessingDelegate.projectFailedAssistantMessage(
                    com.ai.assistance.operit.data.model.ChatMessage(sender = "ai", timestamp = 1L), closed, null, 2L,
                )
                assertEquals(closed, saved?.content)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun failedResponsesNeverPublishExecutableToolsOrRepeatPost() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val tool = responseCall("a")
            for (ending in listOf("response.failed", "response.incomplete", "response.cancelled", "eof", "done")) {
                MockWebServer().use { server ->
                    val prefix = sse(listOf(
                        responseEvent("response.output_text.delta").put("delta", "Received answer."),
                        responseEvent("response.output_item.added").put("output_index", 1).put("item", tool),
                        responseEvent("response.function_call_arguments.done").put("output_index", 1).put("arguments", "{}"),
                    ))
                    val suffix = when (ending) {
                        "eof" -> ""
                        "done" -> "data: [DONE]\n\n"
                        else -> sse(listOf(responseEvent(ending).put("response", JSONObject().put("status", "failed"))))
                    }
                    server.enqueue(MockResponse().setBody(prefix + suffix))
                    server.start()
                    val output = StringBuilder()
                    val context = mock<Context>()
                    whenever(context.getString(any())).thenReturn("failed")
                    val result = runCatching {
                        StreamProvider(server.url("/v1/responses").toString(), true).sendMessage(context,
                            listOf(PromptTurn(PromptTurnKind.USER, "look up")), emptyList(), true, true, null)
                            .collect { output.append(it) }
                    }
                    assertTrue("$ending must fail", result.isFailure)
                    assertEquals("Received answer.", output.toString())
                    assertEquals(1, server.requestCount)
                }
            }
        }
    }

    @Test fun nonStreamingChatPlacesReasoningAndTextBeforeTools() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val response = JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "tool_calls")
                    .put("message", JSONObject().put("reasoning_content", "Plan.").put("content", "Working.")
                        .put("tool_calls", JSONArray().put(fragment(0, "lookup", "{}", "a"))))))
                server.enqueue(MockResponse().setBody(response.toString()))
                server.start()
                val output = StringBuilder()
                StreamProvider(server.url("/v1/chat/completions").toString()).sendMessage(mock(),
                    listOf(PromptTurn(PromptTurnKind.USER, "lookup")), emptyList(), true, false, null)
                    .collect { output.append(it) }
                val closed = output.toString() + "\n<tool_result name=\"lookup\" provider_call_id=\"a\"><content>ok</content></tool_result>"
                assertEquals(closed, com.kiyori.runtime.chat.AssistantReplayHistoryProjector.requireClosed(closed, "assistant_completion"))
                assertTrue(output.indexOf("Working.") < output.indexOf("<tool_"))
            }
        }
    }

    @Test fun responsesCancellationDoesNotFlushBufferedTools() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val call = responseCall("a")
                server.enqueue(MockResponse().setBody(sse(listOf(
                    responseEvent("response.output_item.added").put("output_index", 1).put("item", call),
                    responseEvent("response.output_text.delta").put("delta", "Received."),
                    completed(call),
                ))))
                server.start()
                val provider = StreamProvider(server.url("/v1/responses").toString(), true)
                val context = mock<Context>()
                whenever(context.getString(any())).thenReturn("cancelled")
                val output = StringBuilder()
                val result = runCatching {
                    provider.sendMessage(context, listOf(PromptTurn(PromptTurnKind.USER, "lookup")),
                        emptyList(), true, true, null).collect {
                        output.append(it)
                        provider.cancelStreaming()
                    }
                }
                assertTrue(result.isFailure)
                assertEquals("Received.", output.toString())
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun responsesInvalidOrDisabledToolGroupFailsWithoutPublishingAnyCall() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            for (streaming in listOf(true, false)) for (native in listOf(true, false)) {
                MockWebServer().use { server ->
                    val terminal = completed(responseCall("a"), responseCall("b", if (native) "{" else "{}"))
                    val body = if (streaming) sse(listOf(terminal)) else terminal.getJSONObject("response").toString()
                    server.enqueue(MockResponse().setBody(body))
                    server.start()
                    val context = mock<Context>()
                    whenever(context.getString(any())).thenReturn("failed")
                    val output = StringBuilder()
                    val result = runCatching {
                        StreamProvider(server.url("/v1/responses").toString(), true, native).sendMessage(context,
                            listOf(PromptTurn(PromptTurnKind.USER, "lookup")), emptyList(), true, streaming, null)
                            .collect { output.append(it) }
                    }
                    assertTrue(result.isFailure)
                    assertFalse(output.contains("<tool"))
                    assertEquals(1, server.requestCount)
                }
            }
        }
    }

    @Test fun responsesReasoningThenToolIsExecutableAndReplayClosed() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val call = JSONObject().put("type", "function_call").put("id", "fc_a")
                    .put("call_id", "call_a").put("name", "use_package")
                    .put("arguments", "{\"package_name\":\"search_fixture\"}")
                val events = listOf(
                    JSONObject().put("type", "response.reasoning_text.delta").put("output_index", 0)
                        .put("content_index", 0).put("delta", "I will activate search."),
                    JSONObject().put("type", "response.output_item.added").put("output_index", 1)
                        .put("item", JSONObject(call.toString()).put("arguments", "")),
                    JSONObject().put("type", "response.function_call_arguments.done").put("output_index", 1)
                        .put("arguments", call.getString("arguments")),
                    JSONObject().put("type", "response.completed").put("response", JSONObject()
                        .put("id", "resp_fixture").put("status", "completed").put("output", JSONArray().put(call))),
                )
                server.enqueue(MockResponse().setBody(events.joinToString("") { "data: $it\n\n" }))
                server.start()
                val output = StringBuilder()
                StreamProvider(server.url("/v1/responses").toString(), responses = true).sendMessage(mock(),
                    listOf(PromptTurn(PromptTurnKind.USER, "search")), emptyList(), true, true, null)
                    .collect { output.append(it) }
                val visible = com.kiyori.platform.util.ChatUtils.removeThinkingContent(output.toString())
                assertTrue("Native tool was swallowed by thinking: $output", visible.contains("provider_call_id=\"call_a\""))
                val completed = output.toString() +
                    "\n<tool_result name=\"use_package\" provider_call_id=\"call_a\"><content>activated</content></tool_result>\nFinal answer"
                assertEquals(completed, com.kiyori.runtime.chat.AssistantReplayHistoryProjector.requireClosed(completed, "assistant_completion"))
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun proxyHistoryKeepsNestedJsonTypesRatherThanDoubleEncodingTheObject() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val xml = "<tool name=\"package_proxy\" provider_call_id=\"proxy_a\"><param name=\"tool_name\">browser:inspect</param>" +
                "<param name=\"params\">{\"options\":{\"enabled\":false,\"indices\":[1,2]},\"target\":\"123\"}</param></tool>"
            val call = RequestProvider(true).parseXmlToolCalls(xml).second!!.getJSONObject(0)
            val args = JSONObject(call.getJSONObject("function").getString("arguments"))
            val params = args.getJSONObject("params")
            assertFalse(params.getJSONObject("options").getBoolean("enabled"))
            assertEquals(2,params.getJSONObject("options").getJSONArray("indices").getInt(1))
            assertEquals("123",params.getString("target"))
            assertEquals("123",com.kiyori.runtime.tools.PackageProxyParams.replayValue("read_file","path","123"))
            assertThrows(IllegalArgumentException::class.java) {
                RequestProvider(true).parseXmlToolCalls(xml.replace("{\"options\":{\"enabled\":false,\"indices\":[1,2]},\"target\":\"123\"}","[]"))
            }
        }
    }

    @Test fun packageCatalogReachesNativeSchemaWithoutAddingExtraCallableTools() {
        val source = listOf(ToolPrompt("use_package","Activate a package."), ToolPrompt("read_file","Read."))
        val catalog = "Available packages:\n- browser_fixture : inspect tabs\n- terminal_fixture : run a fixture"
        val tools = com.kiyori.runtime.config.PackageDiscoveryCatalog.attach(source,catalog)
        val provider = RequestProvider(true)
        val definitions = provider.buildToolDefinitions(tools)
        val activation = (0 until definitions.length()).map { definitions.getJSONObject(it).getJSONObject("function") }
            .single { it.getString("name") == "use_package" }
        assertTrue(activation.getString("description").contains("browser_fixture"))
        assertTrue(activation.getString("description").contains("terminal_fixture"))
        assertEquals(2,definitions.length())
        assertEquals("",source.first().details)
        assertEquals(source[1],tools[1])
    }

    private fun fragment(index: Int, name: String = "", args: String = "", id: String = "") =
        JSONObject().put("index", index).put("id", id).put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", args))

    @Test fun interleavedCallsAndRepeatedFragmentsKeepExactArgumentsAndNames() {
        val state = ChatToolCallAccumulator()
        state.delta(JSONArray().put(fragment(0, "read_", "{\"text\":\"", "a"))
            .put(fragment(1, "list_files", "{", "b")))
        state.delta(JSONArray().put(fragment(0, "file", "ha")))
        state.delta(JSONArray().put(fragment(1, args = "}")))
        state.delta(JSONArray().put(fragment(0, args = "ha")))
        state.delta(JSONArray().put(fragment(0, args = "\"}")))
        val result = state.complete()
        assertEquals(2, result.size)
        assertEquals("read_file", result[0].getJSONObject("function").getString("name"))
        assertEquals("{\"text\":\"haha\"}", result[0].getJSONObject("function").getString("arguments"))
        assertEquals("{}", result[1].getJSONObject("function").getString("arguments"))
        assertTrue(state.complete().isEmpty())
    }

    @Test fun snapshotsCompletePrefixesOnceAndRejectConflictingOrMissingCalls() {
        val state = ChatToolCallAccumulator()
        state.delta(JSONArray().put(fragment(0,"read_file","{\"path\":","a")))
        val snapshot = JSONArray().put(fragment(0,"read_file","{\"path\":\"a\"}","a"))
        state.snapshot(snapshot)
        assertEquals(1, state.complete().size)
        state.snapshot(snapshot)
        assertTrue(state.complete().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { state.snapshot(JSONArray()) }
        assertThrows(IllegalArgumentException::class.java) {
            state.snapshot(JSONArray().put(fragment(0,"read_file","{\"path\":\"b\"}","a")))
        }
    }

    @Test fun malformedGroupCannotPublishAnyCall() {
        for (bad in listOf("", "{", "[]")) {
            val state = ChatToolCallAccumulator()
            state.delta(JSONArray().put(fragment(0,"first","{}","a"))
                .put(fragment(1,"second",bad,"b")))
            assertTrue(runCatching { state.complete() }.isFailure)
        }
        val state = ChatToolCallAccumulator()
        state.delta(JSONArray().put(fragment(0,"first","{}","a")))
        assertThrows(IllegalArgumentException::class.java) {
            state.delta(JSONArray().put(fragment(0,id="other")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChatToolCallAccumulator().delta(JSONArray().put(fragment(-1)))
        }
    }

    @Test fun deepseekBudgetFinalizationClosesHistoryAndOffersNoNewTools() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val history = listOf(
                PromptTurn(PromptTurnKind.SYSTEM, "original"),
                PromptTurn(PromptTurnKind.USER, "read"),
                PromptTurn(PromptTurnKind.TOOL_CALL, "<think>reasoning</think>\n<tool name=\"read_file\" provider_call_id=\"call_a\"><param name=\"path\">a.txt</param></tool>"),
                PromptTurn(PromptTurnKind.TOOL_RESULT, "<tool_result name=\"read_file\" provider_call_id=\"call_a\"><content>done</content></tool_result>"),
            )
            val budget = com.ai.assistance.operit.api.chat.ConversationTurnBudget()
            repeat(63) { assertTrue(budget.tryBeginProviderHop()) }
            val final = budget.nextStep(true, emptyList(), emptyList())
            assertTrue(final.answerOnly)
            for (stream in listOf(true, false)) {
                val wire = RequestProvider(true).request(final.project(history), stream)
                assertFalse(wire.has("tools"))
                assertFalse(wire.has("tool_choice"))
                val messages = wire.getJSONArray("messages")
                assertEquals(4, messages.length())
                assertTrue(messages.getJSONObject(0).getString("content").contains(final.guidance))
                assertEquals("reasoning", messages.getJSONObject(2).getString("reasoning_content"))
                assertEquals("call_a", messages.getJSONObject(2).getJSONArray("tool_calls").getJSONObject(0).getString("id"))
                assertEquals("call_a", messages.getJSONObject(3).getString("tool_call_id"))
                assertEquals("original", history.first().content)
            }
        }
    }

    @Test fun genericDeepseekRequestPreservesReasoningInNativeAndXmlModes() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val original = listOf(
                PromptTurn(PromptTurnKind.USER, "read"),
                PromptTurn(PromptTurnKind.TOOL_CALL, "<think>reasoning</think>\n<tool name=\"read_file\" provider_call_id=\"call_a\"><param name=\"path\">a.txt</param></tool>"),
                PromptTurn(PromptTurnKind.TOOL_RESULT, "<tool_result name=\"read_file\" provider_call_id=\"call_a\"><content>done</content></tool_result>"),
            )
            for (native in listOf(true,false)) for (stream in listOf(true,false)) {
                val provider = RequestProvider(native)
                val request = provider.request(ConversationInputProjection.toolMode(original,native),stream)
                assertEquals("disabled",request.getJSONObject("thinking").getString("type"))
                val messages = request.getJSONArray("messages")
                val assistant = messages.getJSONObject(1)
                assertEquals("reasoning",assistant.getString("reasoning_content"))
                assertFalse(assistant.optString("content").contains("<think>"))
                assertEquals(native,assistant.has("tool_calls"))
                assertEquals(if(native) "tool" else "user",messages.getJSONObject(2).getString("role"))
            }
        }
    }

    @Test fun genericDeepseekRequestDoesNotReplayCompletedTurnReasoning() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val history = listOf(
                PromptTurn(PromptTurnKind.USER, "old question"),
                PromptTurn(PromptTurnKind.ASSISTANT, "<think>old hidden reasoning</think>\nold answer"),
                PromptTurn(PromptTurnKind.USER, "new question"),
                PromptTurn(PromptTurnKind.ASSISTANT, "<think>active reasoning</think>\nactive answer"),
            )
            for (native in listOf(true, false)) for (stream in listOf(true, false)) {
                val messages = RequestProvider(native).request(history, stream).getJSONArray("messages")
                val historical = messages.getJSONObject(1)
                assertFalse(historical.has("reasoning_content"))
                assertEquals("old answer", historical.getString("content"))
                assertFalse(historical.getString("content").contains("<think>"))

                val active = messages.getJSONObject(3)
                assertEquals("active reasoning", active.getString("reasoning_content"))
                assertEquals("active answer", active.getString("content"))
            }
        }
    }

    @Test fun knownRelayAliasGetsDeepseekResponsesContractWithoutOfficialPrivileges() {
        for (name in listOf("deepseek-v4-flash","deepseek/deepseek-v4-flash","deepseek-flash")) {
            val profile = ModelCapabilityResolver.resolve(ApiProviderType.OPENAI_RESPONSES_GENERIC,name,"https://relay.example/v1/responses")
            assertEquals("deepseek-responses-at-most-once-v2",profile.profileId)
            assertEquals(ProviderContractAuthority.OPENAI_COMPATIBLE,profile.providerContractAuthority)
            assertEquals(ExecutionPersistenceCapability.RESPONSES_AT_MOST_ONCE,profile.executionPersistence)
        }
        assertFalse(DeepSeekModelContract.applies(ApiProviderType.OPENAI,"my-deepseek-wrapper"))
        assertFalse(DeepSeekModelContract.applies(ApiProviderType.OPENAI,"deepseek-r1-distill-qwen"))
    }

    @Test fun actualStreamingProviderHandlesFullSnapshotsAndInterleavedTools() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val deltas = listOf(
                JSONArray().put(fragment(0,"read_","{\"path\":\"","a")),
                JSONArray().put(fragment(1,"list_files","{}","b")),
                JSONArray().put(fragment(0,"file","a.txt\"}")),
            )
            val full = JSONArray().put(fragment(0,"read_file","{\"path\":\"a.txt\"}","a"))
                .put(fragment(1,"list_files","{}","b"))
            val snapshot = JSONObject().put("choices",JSONArray().put(JSONObject()
                .put("delta",JSONObject()).put("message",JSONObject().put("tool_calls",full)).put("finish_reason","tool_calls")))
            val prefixes = listOf("",deltas.joinToString("") {
                "data: " + JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("tool_calls",it)))) + "\n\n"
            })
            for (prefix in prefixes) MockWebServer().use { server ->
                val lateSnapshot = JSONObject(snapshot.toString()).apply {
                    getJSONArray("choices").getJSONObject(0).getJSONObject("message").put("content", "Ready.")
                }
                server.enqueue(MockResponse().setBody(prefix + "data: $snapshot\n\ndata: $lateSnapshot\n\ndata: [DONE]\n\n"))
                server.start()
                val output = StringBuilder()
                StreamProvider(server.url("/v1/chat/completions").toString()).sendMessage(mock(),
                    listOf(PromptTurn(PromptTurnKind.USER,"read")),emptyList(),false,true,null)
                    .collect { output.append(it) }
                assertEquals(1,Regex("provider_call_id=\"a\"").findAll(output).count())
                assertEquals(1,Regex("provider_call_id=\"b\"").findAll(output).count())
                assertTrue(output.contains("a.txt"))
                assertTrue(output.indexOf("Ready.") < output.indexOf("<tool_"))
                assertEquals(1,server.requestCount)
            }
        }
    }

    @Test fun streamingToolArgumentsWithoutUsageAreCountedOnce() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val args = """{"path":"a.txt"}"""
            MockWebServer().use { server ->
                val chunk = JSONObject().put("choices", JSONArray().put(JSONObject()
                    .put("delta", JSONObject().put("tool_calls", JSONArray().put(
                        JSONObject()
                            .put("index", 0)
                            .put("id", "call_1")
                            .put("type", "function")
                            .put("function", JSONObject()
                                .put("name", "read_file")
                                .put("arguments", args)),
                    )))
                    .put("finish_reason", JSONObject.NULL)))
                server.enqueue(MockResponse().setBody(
                    "data: $chunk\n\n" +
                        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n" +
                        "data: [DONE]\n\n",
                ))
                server.start()
                val provider = StreamProvider(server.url("/v1/chat/completions").toString())
                val output = StringBuilder()
                provider.sendMessage(
                    mock(),
                    listOf(PromptTurn(PromptTurnKind.USER, "read")),
                    emptyList(),
                    false,
                    true,
                    null,
                    onTokensUpdated = { _, _, outputTokens ->
                        if (outputTokens > 0) assertEquals(provider.outputTokenCount, outputTokens)
                    },
                ).collect { output.append(it) }

                assertTrue(output.contains("provider_call_id=\"call_1\""))
                assertEquals(ChatUtils.estimateTokenCount(args), provider.outputTokenCount)
            }
        }
    }

    @Test fun truncatedStreamingToolsAreNeverPublishedOrRetried() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            for (ending in listOf("",",\"finish_reason\":\"length\"")) MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"tool_calls\":[" +
                    fragment(0,"read_file","{}","a") + "]}" + ending + "}]}\n\n"))
                server.start()
                val context = mock<Context>()
                whenever(context.getString(any())).thenReturn("failed")
                val output = StringBuilder()
                val failed = runCatching {
                    StreamProvider(server.url("/v1/chat/completions").toString()).sendMessage(context,
                        listOf(PromptTurn(PromptTurnKind.USER,"read")),emptyList(),false,true,null)
                        .collect { output.append(it) }
                }.isFailure
                assertTrue(failed)
                assertFalse(output.contains("<tool"))
                assertEquals(1,server.requestCount)
            }
        }
    }

    private class RequestProvider(native: Boolean) : OpenAIProvider("https://relay.example/v1/chat/completions",
        SingleApiKeyProvider("test"),"deepseek-v4-flash",OkHttpClient(),providerType=ApiProviderType.OPENAI_GENERIC,enableToolCall=native) {
        fun request(history: List<PromptTurn>,stream: Boolean): JSONObject {
            val buffer = Buffer()
            createRequestBody(mock(),history,emptyList(),false,stream,null,false).writeTo(buffer)
            return JSONObject(buffer.readUtf8())
        }
    }

    private class StreamProvider(url: String, responses: Boolean = false, native: Boolean = true) : OpenAIProvider(url,SingleApiKeyProvider("test"),
        "test",OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
        endpointProtocol = if (responses) com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES
            else com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_CHAT_COMPLETIONS, enableToolCall=native) {
        override val useResponsesApi = responses
        override val supportsResponsesStreamResumption = false
        override val responseExecutionDispatcher = Dispatchers.Unconfined
        override fun createRequestBody(context: Context,chatHistory: List<PromptTurn>,modelParameters: List<ModelParameter<*>>,
            enableThinking: Boolean,stream: Boolean,availableTools: List<ToolPrompt>?,preserveThinkInHistory: Boolean): RequestBody =
            createJsonRequestBody("{\"model\":\"test\",\"stream\":true}")
    }
}
