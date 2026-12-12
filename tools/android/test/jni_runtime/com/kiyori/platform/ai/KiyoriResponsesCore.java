package com.kiyori.platform.ai;

import java.nio.file.Path;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** 真实 JVM/JNI ABI 回归：Unicode、异常、请求不变性与同进程失败后恢复。 */
public final class KiyoriResponsesCore {
    private static native String compileRequest(String source, boolean plainReasoningReplay);
    private static native String compileModelRequest(String source, String configuration);
    private static native String resolveModelProfile(String source);
    private static native String projectUsage(String source);
    private static native String observeUsage(String previous, String update);
    private static native String applyRequestFeatures(String source);
    private static native int classifyHttpFailure(int status, boolean resume);
    private static native String compileToolDiscovery(String source, boolean enabled);
    private static native String compilePromptCacheKey(String source);
    private static native String coordinateToolInvocation(String source);
    private static native String classifyCancellationReceipt(String source);
    private static native long openCommittedStream(String execution);
    private static native String committedStreamAction(long handle, int operation, String payload);
    private static native void closeCommittedStream(long handle);

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void rejects(String source, String code) {
        try {
            compileRequest(source, false);
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalStateException error) {
            require(code.equals(error.getMessage()), "Unexpected diagnostic: " + error.getMessage());
        }
    }

    // 夹具回填原 operation、resource、generation 和 attempt，模拟同一账本事务读取的回执。
    private static String transition(String snapshot, String action) {
        String payload = action.equals("complete") || action.equals("fail") ? "\"42\"" : "null";
        return coordinateToolInvocation(snapshot.substring(0, snapshot.length() - 1)
            + ",\"snapshot\":" + snapshot + ",\"action\":\"" + action + "\",\"payload\":" + payload + "}");
    }

    private static void verifyToolCancellation(String registered) {
        String approved = transition(registered, "approve");
        String denied = transition(approved, "deny");
        require(transition(denied, "claim").contains("\"decision\":\"denied\""), "Revoked approval still executable");
        String cancelledBeforeClaim = transition(approved, "request_cancel");
        for (String state : new String[]{cancelledBeforeClaim, transition(cancelledBeforeClaim, "recover")}) {
            for (String command : new String[]{"complete", "fail"}) {
                try {
                    transition(state, command);
                    throw new AssertionError("Unclaimed tool accepted an owner result");
                } catch (IllegalStateException expected) {
                    require("TOOL_INVOCATION_INVALID_TRANSITION".equals(expected.getMessage()), "Unexpected claim diagnostic");
                }
            }
        }
        String running = transition(approved, "claim");
        require(running.contains("\"decision\":\"execute\""), "First claim rejected");
        String unknown = transition(transition(running, "request_cancel"), "recover");
        require(transition(unknown, "claim").contains("\"decision\":\"unknown\""), "Unknown attempt reclaimed");
        String completed = transition(unknown, "complete");
        require(transition(completed, "claim").contains("\"decision\":\"reuse\""), "Late owner result lost");
    }

    private static void expectReceiptError(long handle, String receipt, String expectedCode) {
        try {
            committedStreamAction(handle, 1, receipt);
            throw new AssertionError("Bad JNI receipt accepted, expected " + expectedCode);
        } catch (IllegalStateException expected) {
            require(expectedCode.equals(expected.getMessage()), "Unexpected receipt diagnostic: " + expected.getMessage());
        }
    }

    private static void verifyRejectedBridgeInput(String badReceipt, String expectedCode) {
        long handle = openCommittedStream("rejected-input");
        try {
            String created = "{\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"id\":\"r\"}}";
            String candidate = committedStreamAction(handle, 0, created);
            String receipt = candidate.substring(0, candidate.length() - 1) + ",\"duplicate\":false}";
            expectReceiptError(handle, badReceipt, expectedCode);
            expectReceiptError(handle, receipt, "RESPONSES_COMMIT_CLOSED");
            require(committedStreamAction(handle, 4, "").contains("\"lastAppliedSequence\":-1"),
                    "Rejected receipt advanced the cursor");
        } finally {
            closeCommittedStream(handle);
        }
    }

    // 所有流使用完全相同的远端 ID 和正文。跨会话回执只能由本地执行身份拒绝。
    private static void verifyConcurrentStreams() throws Exception {
        int workers = 8;
        var executor = Executors.newFixedThreadPool(workers);
        var phase = new CyclicBarrier(workers);
        var tasks = new Future<?>[workers];
        var receipts = new String[workers];
        String created = "{\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"id\":\"shared\"}}";
        try {
            for (int i = 0; i < workers; i++) {
                final int worker = i;
                tasks[i] = executor.submit(() -> {
                    for (int round = 0; round < 32; round++) {
                        long handle = openCommittedStream("parallel-" + worker + "-" + round);
                        try {
                            String prepared = committedStreamAction(handle, 0, created);
                            String receipt = prepared.substring(0, prepared.length() - 1) + ",\"duplicate\":false}";
                            receipts[worker] = receipt;
                            phase.await(10, TimeUnit.SECONDS);
                            switch ((round + worker) % 4) {
                                case 0 -> {
                                    closeCommittedStream(handle);
                                    expectReceiptError(handle, receipt, "RESPONSES_JNI_SESSION_CLOSED");
                                }
                                case 1 -> {
                                    expectReceiptError(handle, receipts[(worker + 1) % workers], "RESPONSES_COMMIT_IDENTITY_CONFLICT");
                                    expectReceiptError(handle, receipt, "RESPONSES_COMMIT_CLOSED");
                                }
                                case 2 -> {
                                    expectReceiptError(handle, null, "RESPONSES_JNI_INVALID_STRING");
                                    expectReceiptError(handle, receipt, "RESPONSES_COMMIT_CLOSED");
                                }
                                default -> {
                                    committedStreamAction(handle, 1, receipt);
                                    require(committedStreamAction(handle, 4, "").contains("\"lastAppliedSequence\":0"),
                                            "Neighbor failure invalidated a healthy stream");
                                }
                            }
                        } finally {
                            closeCommittedStream(handle);
                        }
                        phase.await(10, TimeUnit.SECONDS);
                    }
                    return null;
                });
            }
            for (var task : tasks) task.get(45, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            require(executor.awaitTermination(10, TimeUnit.SECONDS), "JNI workers did not stop");
        }
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of(args[0]).toAbsolutePath().toString());
        verifyConcurrentStreams();
        verifyRejectedBridgeInput("{}", "RESPONSES_JNI_INVALID_RECEIPT");
        verifyRejectedBridgeInput(null, "RESPONSES_JNI_INVALID_STRING");
        verifyRejectedBridgeInput(String.valueOf('\uD800'), "RESPONSES_JNI_INVALID_STRING");
        verifyRejectedBridgeInput(" ".repeat(16 * 1024 * 1024 + 1), "RESPONSES_REQUEST_LIMIT");
        String usage = projectUsage("""
            {"input_tokens":"1e2","input_tokens_details":{"cached_tokens":60,"cache_write_tokens":20},
             "output_tokens":15,"output_tokens_details":{"reasoning_tokens":12}}
            """);
        require(usage.contains("\"actualInputTokens\":20") && usage.contains("\"cacheMetricState\":\"REPORTED\""), "Usage JNI changed cache partition");
        require(usage.contains("\"reasoningTokens\":12") && usage.contains("\"cacheWriteTokensReported\":true"), "Usage JNI lost detail coverage");
        require(projectUsage("{\"input_tokens\":\"1.00000000000000000001\"}").equals("{\"usage\":null}"), "Usage fraction was rounded");
        require(projectUsage("{}").equals("{\"usage\":null}"), "Missing usage became reported zero");
        String observed = observeUsage("{\"input_tokens\":100,\"input_tokens_details\":{\"cached_tokens\":80}}", "{\"output_tokens\":5,\"input_tokens_details\":false}");
        require(observed.contains("\"cacheMetricState\":\"INVALID\"") && observed.contains("\"cachedInputTokens\":0"), "Malformed details retained an old cache hit");
        require(observed.contains("\"snapshot\":"), "No recoverable usage snapshot");
        for (String[] invalid : new String[][]{{"[]", "{}"}, {"{}", "[]"}, {"{", "{}"}}) {
            try {
                observeUsage(invalid[0], invalid[1]);
                throw new AssertionError("Invalid usage snapshot accepted");
            } catch (IllegalStateException error) {
                require(error.getMessage().startsWith("MODEL_USAGE_INVALID_"), "Usage diagnostic leaked payload");
            }
        }
        String source = "{\"model\":\"model\",\"messages\":[{\"role\":\"user\",\"content\":\"中文😀\\u0000尾\"}],\"max_tokens\":128}";
        String result = compileRequest(source, false);
        require(result.contains("中文😀\\u0000尾"), "JNI Unicode/NUL changed");
        require(result.contains("\"max_output_tokens\":128"), "Output parameter lost");
        require(!result.contains("\"messages\""), "Chat messages not converted");
        rejects("[]", "RESPONSES_REQUEST_INVALID_FIELD");
        rejects(null, "RESPONSES_JNI_INVALID_STRING");
        rejects("{\"messages\":[{\"role\":\"user\",\"content\":\"" + '\uD800' + "\"}]}", "RESPONSES_JNI_INVALID_STRING");
        rejects("{", "RESPONSES_REQUEST_INVALID_FIELD");
        rejects("{\"messages\":[{\"role\":\"user\",\"content\":[{\"type\":\"input_video\"}]}]}", "RESPONSES_VIDEO_UNSUPPORTED");
        rejects(" ".repeat(16 * 1024 * 1024 + 1), "RESPONSES_REQUEST_LIMIT");
        require(result.equals(compileRequest(source, false)), "Failure poisoned next compilation");
        String configuration = """
            {"providerContract":"compatible","deepseekIdentity":false,"model":"gpt-6.1-sol",
             "endpoint":"https://api.openai.com/v1/responses","enableThinking":true,
             "thinkingQualityLevel":5,"stream":true,"toolCallEnabled":false}
            """;
        String chat = "{\"model\":\"gpt-6.1-sol\",\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"中文😀\\u0000尾\"}],\"temperature\":1}";
        String unified = compileModelRequest(chat, configuration);
        String placeholder = """
            {"model":"gpt-6.1-sol","stream":true,"messages":[
              {"role":"assistant","content":null},{"role":"user","content":"continue"}]}
            """;
        for (String wire : new String[]{compileRequest(placeholder, false), compileRequest(placeholder, true),
                compileModelRequest(placeholder, configuration)}) {
            require(!wire.contains("\"assistant\"") && wire.contains("\"continue\""), "Null assistant became text");
        }
        rejects("""
            {"messages":[{"role":"assistant","content":null,
              "tool_calls":[{"id":"missing","function":{"name":"lookup","arguments":"{}"}}]}]}
            """, "MISSING_TOOL_RESULT");
        String formatted = """
            {"model":"gpt-6.1-sol","stream":true,"messages":[],"response_format":{"type":"json_object"},
             "text":{"verbosity":"low","format":{"type":"json_schema","name":"native_shape","strict":true,
               "schema":{"type":"object","properties":{},"additionalProperties":false}}}}
            """;
        for (String wire : new String[]{compileRequest(formatted, false), compileModelRequest(formatted, configuration)}) {
            require(wire.contains("native_shape") && wire.contains("\"strict\":true") && wire.contains("\"verbosity\":\"low\""),
                    "Legacy alias overwrote explicit Responses format");
            require(!wire.contains("response_format") && !wire.contains("json_object"), "Chat alias leaked to Responses");
        }
        require(unified.contains("中文😀\\u0000尾") && unified.contains("\"effort\":\"max\""), "Unified compiler lost content or model intent");
        require(!unified.contains("temperature") && !unified.contains("background"), "Compatible identity gained unsupported fields");
        String official = compileModelRequest(chat, configuration.replace("compatible", "openai"));
        require(official.contains("\"background\":true") && official.contains("\"store\":false"), "Official execution contract lost");
        for (String invalid : new String[]{null, "{}", configuration.replace("5,", "1.5,"), " ".repeat(65537), "\"" + '\uD800' + "\""}) {
            try {
                compileModelRequest(chat, invalid);
                throw new AssertionError("Malformed unified configuration accepted");
            } catch (IllegalStateException expected) {
                require(expected.getMessage().startsWith("RESPONSES_"), "Unified configuration diagnostic leaked");
            }
        }
        try {
            compileModelRequest(chat, configuration.replace("\"enableThinking\":true", "\"enableThinking\":false"));
            throw new AssertionError("Required thinking disabled");
        } catch (IllegalStateException expected) {
            require(expected.getMessage().equals("MODEL_REQUEST_THINKING_REQUIRED"), "Unified model error lost");
        }
        require(unified.equals(compileModelRequest(chat, configuration)), "Unified failure poisoned later compilation");
        String profile = resolveModelProfile(configuration);
        require(profile.contains("\"model_family\":\"gpt-6.1-sol\"") && profile.contains("\"disabled\":false"), "Profile JNI diverged from compiler");
        require(profile.contains("\"official\":false") && profile.contains("\"background\":false"), "Profile JNI elevated compatible endpoint");
        String features = applyRequestFeatures("""
            {"request":{"temperature":1,"reasoning":{"summary":"detailed"}},
             "reasoningEffort":"max","reasoningSummaryEnabled":true,"encryptedReasoningEnabled":false,
             "background":false,"store":null,"stream":true,"modelFamily":"gpt-6.1-sol","official":false}
            """);
        require(!features.contains("temperature") && features.contains("\"summary\":\"detailed\"") && features.contains("\"effort\":\"max\""), "Feature-only JNI diverged from compiler");
        for (int status : new int[]{408, 409, 500, 503, 599}) {
            require(classifyHttpFailure(status, false) == 2, "Unsafe POST retry");
            require(classifyHttpFailure(status, true) == 1, "Same response GET policy changed");
        }
        require(classifyHttpFailure(429, false) == 1, "Explicit rejection policy changed");
        for (int status : new int[]{404, 410}) require(classifyHttpFailure(status, true) == 2, "Expired response retried");
        for (int status : new int[]{Integer.MIN_VALUE, -1, 0, 400, 65536, Integer.MAX_VALUE}) {
            require(classifyHttpFailure(status, false) == 0 && classifyHttpFailure(status, true) == 0, "Invalid status changed by narrowing");
        }
        String tools = compileToolDiscovery("[{\"type\":\"function\",\"name\":\"read_file\"}]", true);
        require(tools.contains("\"deferredFunctionCount\":0") && tools.contains("\"toolSearchAdded\":false"), "Discovery JNI DTO changed");
        String cacheInput = "{\"messages\":[{\"role\":\"system\",\"content\":\"中文😀\"},{\"role\":\"user\",\"content\":\"first\"}],\"model\":\"model\",\"namespace\":\"fixture\",\"toolCall\":false}";
        String cache = compilePromptCacheKey(cacheInput);
        require(cache.contains("kiyori_resp_"), "Cache JNI returned no key");
        require(cache.equals(compilePromptCacheKey(cacheInput.replace("first", "dynamic"))), "Cache key included dynamic input");
        require(!cache.equals(compilePromptCacheKey(cacheInput.replace("fixture", "other"))), "Cache namespace lost");
        long handle = openCommittedStream("execution-jni");
        try {
            String created = "{\"type\":\"response.created\",\"sequence_number\":1,\"response\":{\"id\":\"r\"}}";
            String candidate = committedStreamAction(handle, 0, created);
            require(!candidate.contains("textDelta"), "Uncommitted candidate leaked projection");
            require(candidate.contains("\"messageState\"") && candidate.contains("\"lastAppliedSequence\":1"), "Pending durable snapshot missing");
            require(committedStreamAction(handle, 4, "").contains("\"lastAppliedSequence\":-1"), "Pending snapshot advanced committed state");
            String receipt = candidate.substring(0, candidate.length() - 1) + ",\"duplicate\":false}";
            require(committedStreamAction(handle, 1, receipt).contains("\"generationFailed\":false"), "JNI receipt did not confirm");
            String committed = committedStreamAction(handle, 4, "");
            long restored = openCommittedStream("execution-jni");
            try {
                String replay = "{\"payloadJson\":\"" + created.replace("\\", "\\\\").replace("\"", "\\\"") + "\",\"receipt\":" + candidate + "}";
                require(committed.equals(committedStreamAction(restored, 3, replay)), "JNI readonly replay changed committed snapshot");
            } finally {
                closeCommittedStream(restored);
            }
        } finally {
            closeCommittedStream(handle);
            closeCommittedStream(handle);
        }
        for (boolean duplicate : new boolean[]{false, true}) {
            long identityHandle = openCommittedStream("identity-jni");
            try {
                String created = "{\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"id\":\"r\"}}";
                if (duplicate) {
                    String candidate = committedStreamAction(identityHandle, 0, created);
                    String receipt = candidate.substring(0, candidate.length() - 1) + ",\"duplicate\":false}";
                    committedStreamAction(identityHandle, 1, receipt);
                }
                String conflict = created.substring(0, created.length() - 1) + ",\"response_id\":\"other\"}";
                try {
                    committedStreamAction(identityHandle, 0, conflict);
                    throw new AssertionError("Conflicting response aliases accepted");
                } catch (IllegalStateException expected) {
                    require(expected.getMessage().equals(duplicate
                        ? "RESPONSES_COMMIT_IDENTITY_CONFLICT" : "RESPONSES_TOOL_IDENTITY_CONFLICT"),
                        "Wrong response identity diagnostic");
                }
                String committed = committedStreamAction(identityHandle, 4, "");
                require(committed.contains("\"lastAppliedSequence\":" + (duplicate ? "0" : "-1")),
                    "Identity conflict advanced durable cursor");
            } finally {
                closeCommittedStream(identityHandle);
            }
        }
        String cancelConfirmed = classifyCancellationReceipt("""
            {"responseId":"resp_1","receipt":"{\\"id\\":\\"resp_1\\",\\"status\\":\\"cancelled\\"}"}
            """);
        require(cancelConfirmed.contains("\"confirmed\":true"), "Cancellation receipt JNI rejected cancelled response");
        String cancelRunning = classifyCancellationReceipt("""
            {"responseId":"resp_1","receipt":"{\\"id\\":\\"resp_1\\",\\"status\\":\\"in_progress\\"}"}
            """);
        require(cancelRunning.contains("\"confirmed\":false"), "Cancellation receipt JNI confirmed active response");
        String registered = coordinateToolInvocation("""
            {"action":"register","request":{"provider":"openai","responseId":"resp_1","callId":"call_1",
             "localExecutionId":"exec_1","toolName":"read_file","argumentsJson":"{\\"b\\":2,\\"a\\":1}",
             "resourceIdentity":"session","generation":"gen_1"}}
            """);
        require(registered.contains("\"status\":\"PENDING\"") && registered.contains("\"decision\":\"await_authorization\""), "Tool coordination register JNI drifted");
        require(registered.contains("\"argumentsJson\":\"{\\\"a\\\":1,\\\"b\\\":2}\""), "Tool coordination canonical arguments drifted");
        verifyToolCancellation(registered);
        try {
            committedStreamAction(handle, 0, "{}");
            throw new AssertionError("Closed JNI handle accepted");
        } catch (IllegalStateException expected) {
            require(expected.getMessage().equals("RESPONSES_JNI_SESSION_CLOSED"), "Wrong stale handle diagnostic");
        }
        System.out.println("Rust runtime JNI: Unicode/NUL, conversion, rejection, limits, repeat, HTTP, discovery, cache, tool coordination, cancellation, committed lifecycle passed");
    }
}
