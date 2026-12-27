import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";
import { compileExample } from "./compile_typescript.mjs";

// 与其他扩展夹具一样独立编译候选源码，避免意外测到旧的分发副本。请求终止于假 toolCall。
const remote = compileExample(new URL("../../extensions/remote_kiyori/src/packages/remote_kiyori.ts", import.meta.url));
const jsTools = await readFile(new URL(
    "../../apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsTools.kt", import.meta.url
), "utf8");
const adapters = [...jsTools.matchAll(/^( +)http: \(options\) => \{[\s\S]*?^\1\},/gm)];
assert.equal(adapters.length, 1, "Review the Tools.Net.http adapter");

const marker = "SYNTHETIC_PRIVATE_CONTENT";
const generatedId = "9c478f9a-c1cc-48c0-8d7b-4a512cb5d07e";
const base = "https://remote.invalid:8094";

function load(reply) {
    const calls = [];
    const logs = [];
    const context = vm.createContext({
        Error, exports: {},
        console: { error: (...args) => logs.push(args) },
        getEnv: name => ({ REMOTE_KIYORI_BASE_URL: base, REMOTE_KIYORI_TOKEN: marker })[name],
        Java: { type: name => {
            assert.equal(name, "java.net.URI");
            return class {
                constructor(raw) { this.uri = new URL(raw); }
                getScheme() { return this.uri.protocol.slice(0, -1); }
                getHost() { return this.uri.hostname; }
                getPort() { return Number(this.uri.port); }
                getRawAuthority() { return this.uri.host; }
                getRawUserInfo() { return null; }
                getRawQuery() { return null; }
                getRawFragment() { return null; }
                getRawPath() { return this.uri.pathname; }
            };
        } },
        toolCall: async (name, params) => {
            calls.push({ name, params: JSON.parse(JSON.stringify(params)) });
            return reply();
        }
    });
    vm.runInContext("const Tools = { Net: {" + adapters[0][0] + "} };", context);
    vm.runInContext(remote, context);
    return { tools: context.exports, calls, logs };
}

test("remote sync chat submits once with recovery and redirects disabled", async () => {
    for (const [timeout, write, read] of [[1401, 2, 7], [42000, 15, 47], [2147478000, 15, 2147483]]) {
        const { tools, calls } = load(() => ({
            statusCode: 200,
            content: JSON.stringify({ success: true, request_id: "r1", chat_id: "c1", ai_response: "reply" })
        }));
        const result = await tools.remote_kiyori_chat({
            message: "hello", request_id: "r1", timeout_ms: timeout, stop_after: false
        });
        assert.equal(result.success, true);
        assert.equal(result.requestId, "r1");
        assert.equal(result.chatId, "c1");
        assert.equal(result.aiResponse, "reply");
        assert.equal(result.remoteBaseUrl, base);
        assert.equal(calls.length, 1);
        assert.equal(calls[0].name, "http_request");
        const { params } = calls[0];
        assert.equal(params.url, base + "/api/external-chat");
        assert.equal(params.method, "POST");
        assert.equal(JSON.parse(params.headers).Authorization, "Bearer " + marker);
        assert.deepEqual(JSON.parse(params.body), {
            message: "hello", request_id: "r1", timeout_ms: timeout, response_mode: "sync", stop_after: false
        });
        assert.equal(params.retry_on_connection_failure, false);
        assert.equal(params.follow_redirects, false);
        assert.equal(params.write_timeout, write);
        assert.equal(params.read_timeout, read);
        assert.equal(params.connect_timeout, Math.min(10, Math.ceil(timeout / 1000)));
    }
});

test("health GET does not inherit submission options", async () => {
    const { tools, calls } = load(() => ({
        statusCode: 200,
        content: JSON.stringify({ status: "ok", version_name: "1", port: 8094, enabled: true, service_running: true })
    }));
    assert.equal((await tools.remote_kiyori_test_connection()).success, true);
    assert.equal(calls.length, 1);
    const { params } = calls[0];
    assert.equal(params.method, "GET");
    assert.equal(params.url, base + "/api/health");
    for (const key of ["body", "retry_on_connection_failure", "follow_redirects", "write_timeout"]) {
        assert.equal(Object.hasOwn(params, key), false);
    }
});

test("local validation fails before invoking the bridge", async () => {
    const { tools, calls } = load(() => { throw new Error("unexpected request"); });
    const result = await tools.remote_kiyori_chat({ message: " " });
    assert.equal(result.success, false);
    assert.match(result.error, /^INVALID_REQUEST:/);
    const overflow = await tools.remote_kiyori_chat({ message: "hello", request_id: "r1", timeout_ms: 2147478001 });
    assert.match(overflow.error, /^INVALID_REQUEST:/);
    assert.equal(overflow.requestId, "r1");
    assert.equal(calls.length, 0);
});

const failure = JSON.stringify({
    success: false, error: marker, request_id: "r1", chat_id: marker, ai_response: marker
});
for (const [label, statusCode, content, outcome] of [
    ["auth refusal", 401, failure, "SUBMISSION_REJECTED"],
    ["request rejected", 400, failure, "SUBMISSION_REJECTED"],
    ["remote execution failure", 200, failure, "REMOTE_FAILURE"],
    ["redirect", 307, failure, "SUBMISSION_UNKNOWN"],
    ["timeout", 408, failure, "SUBMISSION_UNKNOWN"],
    ["upstream unavailable", 503, failure, "SUBMISSION_UNKNOWN"],
    ["empty receipt", 204, "", "SUBMISSION_UNKNOWN"],
    ["accepted without completion", 202, '{"success":true,"request_id":"r1"}', "SUBMISSION_UNKNOWN"],
    ["missing receipt ID", 200, '{"success":true}', "SUBMISSION_UNKNOWN"],
    ["non-string receipt ID", 200, '{"success":true,"request_id":1}', "SUBMISSION_UNKNOWN"],
    ["malformed receipt", 200, marker, "SUBMISSION_UNKNOWN"],
    ["missing result", 200, "{}", "SUBMISSION_UNKNOWN"],
    ["unrelated receipt", 200, '{"success":true,"request_id":"different"}', "SUBMISSION_UNKNOWN"],
    ["invalid result type", 200, '{"success":"true"}', "SUBMISSION_UNKNOWN"],
    ["lost receipt", undefined, undefined, "SUBMISSION_UNKNOWN"]
]) {
    test("remote chat handles " + label + " without retrying or exposing diagnostics", async () => {
        const { tools, calls, logs } = load(() => {
            if (statusCode === undefined) throw Object.assign(new Error(marker), { name: marker, stack: marker });
            return { statusCode, content };
        });
        const result = await tools.remote_kiyori_chat({ message: marker, request_id: "r1" });
        assert.equal(calls.length, 1);
        assert.equal(result.success, false);
        assert.equal(result.requestId, "r1");
        assert.equal(result.httpStatus, statusCode);
        assert.equal(result.error.split(":")[0], outcome);
        const diagnostics = JSON.stringify({ result, logs });
        assert.ok(!diagnostics.includes(marker));
        assert.ok(!diagnostics.includes(base));
    });
}

test("a successful response without a caller ID needs the server UUID and allows nullable fields", async () => {
    for (const id of [generatedId, "", marker]) {
        const { tools, calls } = load(() => ({
            statusCode: 200, content: JSON.stringify({ success: true, request_id: id, chat_id: null, ai_response: null })
        }));
        const result = await tools.remote_kiyori_chat({ message: "hello" });
        assert.equal(result.success, id === generatedId);
        assert.equal(result.requestId, id === generatedId ? id : "");
        if (!result.success) assert.match(result.error, /^SUBMISSION_UNKNOWN:/);
        assert.equal(calls.length, 1);
    }
});

test("failure keeps only protocol-generated UUIDs when no caller ID exists", async () => {
    for (const id of [generatedId, marker]) {
        const { tools } = load(() => ({ statusCode: 200, content: JSON.stringify({ success: false, request_id: id }) }));
        const result = await tools.remote_kiyori_chat({ message: "hello" });
        assert.equal(result.requestId, id === generatedId ? id : "");
        assert.match(result.error, /^REMOTE_FAILURE:/);
    }
});
