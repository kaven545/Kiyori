import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { createContext, Script } from 'node:vm';

const repositoryRoot = new URL('../../', import.meta.url);
const readSource = (path) => readFileSync(new URL(path, repositoryRoot), 'utf8');

// Execute the production JS literals, rather than reimplementing the decoder or SDK.
function kotlinScript(path, functionName) {
    const source = readSource(path);
    const functionStart = source.indexOf(`fun ${functionName}(`);
    assert.ok(functionStart >= 0, `missing Kotlin function ${functionName}`);
    const scriptStart = source.indexOf('"""', functionStart) + 3;
    const scriptEnd = source.indexOf('""".trimIndent()', scriptStart);
    assert.ok(scriptStart > functionStart && scriptEnd > scriptStart, 'missing JS literal');
    return source.slice(scriptStart, scriptEnd);
}

const runtimeSource = kotlinScript(
    'apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsInitRuntimeScriptBuilder.kt',
    'buildRuntimeToolCallScript'
);
const toolsSource = kotlinScript(
    'apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsTools.kt',
    'getJsToolsDefinition'
);
const packageSources = [
    'extensions/super_admin.js',
    'apps/android/src/main/assets/packages/super_admin.js'
];
const plain = (value) => JSON.parse(JSON.stringify(value));
const terminalData = (sessionId = 'session-1', output = 'partial output') => ({
    command: 'sleep 10', output, exitCode: -1, sessionId, timedOut: true, sessionHealthy: true, sessionRecovered: false, contextPreserved: true
});
const timedOut = (data, dataType = 'terminal_command_result') => ({
    success: false, message: 'Command timed out after 3000ms', data, dataType
});
const final = (result) => ({ result, intermediate: [] });

function harness(handlers, packagePath = packageSources[0]) {
    let toolSessionId = 'chat-1';
    const requests = [];
    const savedFiles = new Map();
    const sandbox = {
        exports: {},
        console: { log() {}, error() {} },
        KIYORI_CLEAN_ON_EXIT_DIR: '/operit/clean',
        getToolSessionId: () => toolSessionId,
        getChatId: () => { throw new Error('terminal must use its tool-session identity'); },
        __operitToolPkgApi: {
            namespace: (_name, value) => value,
            method: () => ({ since: (_version, implementation) => implementation })
        }
    };
    sandbox.window = sandbox;
    sandbox.__operitExpose = (name, value) => { sandbox[name] = value; };
    const toolHandlers = {
        create_terminal_session: (params) => final({
            success: true,
            data: { sessionId: `session:${params.session_name}`, sessionName: params.session_name, isNewSession: false }
        }),
        make_directory: () => final({ success: true, data: 'OK' }),
        write_file: (params) => {
            savedFiles.set(params.path, params.content);
            return final({ success: true, data: 'OK' });
        },
        ...handlers
    };
    function dispatch(callbackId, intermediateCallbackId, name, paramsJson) {
        const params = JSON.parse(paramsJson);
        requests.push({ name, params, streaming: Boolean(intermediateCallbackId) });
        const handler = toolHandlers[name];
        assert.equal(typeof handler, 'function', `unexpected native tool ${name}`);
        const response = handler(params);
        for (const event of response.intermediate) {
            assert.ok(intermediateCallbackId, 'intermediate event needs a streaming caller');
            sandbox[intermediateCallbackId](event, !event.success);
        }
        sandbox[callbackId](response.result, !response.result.success);
    }
    sandbox.NativeInterface = {
        callToolAsyncForExecution: (callbackId, _executionId, _type, name, paramsJson) => dispatch(callbackId, '', name, paramsJson),
        callToolAsyncStreamingForExecution: (callbackId, intermediateCallbackId, _executionId, _type, name, paramsJson) =>
            dispatch(callbackId, intermediateCallbackId, name, paramsJson),
        callToolAsync: (callbackId, _type, name, paramsJson) => dispatch(callbackId, '', name, paramsJson),
        callToolAsyncStreaming: (callbackId, intermediateCallbackId, _type, name, paramsJson) =>
            dispatch(callbackId, intermediateCallbackId, name, paramsJson)
    };
    const context = createContext(sandbox);
    for (const [source, filename] of [
        [runtimeSource, 'runtime-tool-call.js'],
        [toolsSource, 'tools.js'],
        [readSource(packagePath), packagePath]
    ]) {
        new Script(source, { filename }).runInContext(context);
    }
    return {
        sdk: sandbox.Tools.System.terminal,
        tools: sandbox.exports,
        requests,
        savedFiles,
        setToolSessionId(value) { toolSessionId = value; }
    };
}

test('all three published terminal SDK paths return the original typed timeout data', async () => {
    const data = terminalData();
    const hiddenData = { command: 'sleep 10', output: 'hidden partial', exitCode: -1, executorKey: 'worker', timedOut: true };
    const h = harness({
        execute_in_terminal_session: () => final(timedOut(data)),
        execute_in_terminal_session_streaming: () => final(timedOut(data)),
        execute_hidden_terminal_command: () => final(timedOut(hiddenData, 'hidden_terminal_command_result'))
    });
    assert.equal(await h.sdk.exec('session-1', 'sleep 10', 3000), data);
    assert.equal(await h.sdk.execStreaming('session-1', 'sleep 10', { timeoutMs: 3000 }), data);
    assert.equal(await h.sdk.hiddenExec('sleep 10', { executorKey: 'worker', timeoutMs: 3000 }), hiddenData);
    assert.equal(h.requests.length, 3, 'a timeout must not trigger another tool execution');
});

test('streaming delivers chunks before returning the typed timeout result', async () => {
    const data = terminalData();
    const event = { type: 'chunk', sessionId: 'session-1', command: 'sleep 10', chunk: 'partial output' };
    const chunks = [];
    const h = harness({
        execute_in_terminal_session_streaming: () => ({ result: timedOut(data), intermediate: [{ success: true, data: event }] })
    });
    const result = await h.sdk.execStreaming('session-1', 'sleep 10', {
        timeoutMs: 3000,
        onIntermediateResult: (value) => chunks.push(value)
    });
    assert.equal(result, data);
    assert.deepEqual(chunks, [event]);
    assert.equal(h.requests[0].streaming, true);
});

test('untyped failures and non-timeout terminal failures still reject with their details', async () => {
    for (const envelope of [
        timedOut({ ...terminalData(), timedOut: false }),
        timedOut(terminalData(), 'other_result'),
        { success: false, message: 'missing session', data: 'session-1' }
    ]) {
        const h = harness({ execute_in_terminal_session: () => final(envelope) });
        await assert.rejects(h.sdk.exec('session-1', 'sleep 10', 3000), (error) => {
            assert.equal(error.message, envelope.message);
            assert.equal(error.data, envelope.data);
            return true;
        });
    }
});


for (const packagePath of packageSources) {
    test(`${packagePath}: timeout fails with evidence and never repeats the command`, async () => {
        const data = terminalData();
        const h = harness({ execute_in_terminal_session: () => final(timedOut(data)) }, packagePath);
        const result = await h.tools.terminal({ command: 'sleep 10', timeoutMs: 3000 });
        assert.equal(result.success, false);
        assert.equal(result.data.output, data.output);
        assert.equal(result.data.timedOut, true);
        assert.equal(result.data.contextPreserved, true);
        assert.equal(h.requests.filter(r => r.name === 'execute_in_terminal_session').length, 1);
    });
    test(`${packagePath}: nonzero exit retains output and actual shell recovery state`, async () => {
        const h = harness({ execute_in_terminal_session: () => final({ success: false, message: 'exit 3',
            dataType: 'terminal_command_result', data: { ...terminalData(), timedOut: false, exitCode: 3,
                output: 'before failure', sessionHealthy: true, sessionRecovered: true, contextPreserved: false } }) }, packagePath);
        const result = await h.tools.terminal({ command: 'exit 3', timeoutMs: 3000 });
        assert.equal(result.success, false);
        assert.equal(result.data.exitCode, 3);
        assert.equal(result.data.output, 'before failure');
        assert.equal(result.data.contextPreserved, false);
        assert.match(result.message, /Shell state lost.*Verify prior effects/);
        assert.equal(result.data.sessionRecovered, true);
        assert.equal(h.requests.filter(r => r.name === 'execute_in_terminal_session').length, 1);
    });
    test(`${packagePath}: independent execution scopes select independent terminal sessions`, async () => {
        const h = harness({ execute_in_terminal_session: p => final({success: true,
            data: {...terminalData(p.session_id), timedOut: false, exitCode: 0} }) }, packagePath);
        await h.tools.terminal({ command: 'echo one', timeoutMs: 3000 });
        h.setToolSessionId('subtask-two');
        await h.tools.terminal({ command: 'echo two', timeoutMs: 3000 });
        const sessions = h.requests.filter(r => r.name === 'execute_in_terminal_session').map(r => r.params.session_id);
        assert.notEqual(sessions[0], sessions[1]);
    });
}
