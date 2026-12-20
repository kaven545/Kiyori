import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import vm from 'node:vm';

async function loadCodeRunner(handler) {
    const completions = [], calls = [], writes = [];
    let last = { stdout: '', stderr: '' };
    const context = vm.createContext({
        exports: {}, console: { error() {} }, complete: value => completions.push(value),
        getArtifactPath: env => { assert.equal(env, 'linux'); return '/workspace'; },
        Tools: {
            Files: {
                write: async (path, content, append, env) => {
                    writes.push({ path, content, append, env });
                    return { successful: true };
                },
                read: async options => {
                    const target = typeof options === 'string' ? options : options.path;
                    const content = target.endsWith('/stderr') ? last.stderr : target.endsWith('/stdout') ? last.stdout : '';
                    return { path: target, content, size: content.length, env: 'linux' };
                },
            },
            System: { terminal: {
                create: async (name, cwd) => ({ sessionId: 'code_runner_session' }),
                exec: async (sessionId, command, timeoutMs) => {
                    calls.push({ sessionId, command, timeoutMs });
                    const reply = (exitCode, stdout = '', stderr = '', timedOut = false) => {
                        last = { stdout, stderr };
                        return { sessionId, exitCode, output: stdout + stderr, timedOut };
                    };
                    const custom = handler?.(command, reply);
                    if (custom !== undefined) return custom;
                    if (command.includes('node --version')) return reply(0, 'v22.0.0\n');
                    if (command.includes('[ -f $HOME/.code_runner/node/package.json ]')) return reply(0, 'OK\n');
                    if (command.includes('readlink -f -- ')) return reply(0, '/project/file\n');
                    if (command.includes('test -f ')) return reply(0, '');
                    if (command.includes('cat ')) return reply(0, '');
                    if (command.includes('mkdir ') || command.startsWith('rm ') || command.includes(' && rm ')) return reply(0, '');
                    if (/exec 3>/.test(command)) return reply(0, 'ok\n');
                    return reply(0, 'OK\n');
                },
            } },
        },
    });
    vm.runInContext(await readFile(new URL('../../apps/android/src/main/assets/packages/code_runner.js', import.meta.url), 'utf8'), context);
    return { tools: context.exports, completions, calls, writes, run: async (tool, params) => { await context.exports[tool](params); return completions.at(-1); } };
}

const finish = (command, reply, failed = false) => {
    if (failed) return reply(2, 'partial\n', 'boom\n');
    return reply(0, 'hello\n');
};

const scriptCases = [
    {
        tool: 'run_go', language: 'go', phase: 'go run',
        handler: (command, reply, failed) => {
            if (command.includes('go build')) return reply(0, '');
            if (/exec 3>/.test(command) && command.includes('/main')) return finish(command, reply, failed);
            return undefined;
        },
    },
    {
        tool: 'run_ruby', language: 'ruby', phase: 'ruby run',
        handler: (command, reply, failed) => {
            if (/exec 3>/.test(command) && command.includes('ruby ')) return finish(command, reply, failed);
            return undefined;
        },
    },
    {
        tool: 'run_javascript_node', language: 'javascript', phase: 'node run',
        handler: (command, reply, failed) => {
            if (/exec 3>/.test(command) && command.includes('node ')) return finish(command, reply, failed);
            return undefined;
        },
    },
];

for (const spec of scriptCases) {
    test(`${spec.tool} success returns legacy data plus aligned stdout/stderr/exitCode/timedOut`, async () => {
        const { run, calls } = await loadCodeRunner((command, reply) => spec.handler(command, reply, false));
        const result = await run(spec.tool, { script: 'print hello' });
        assert.equal(result.success, true, JSON.stringify(result));
        assert.equal(result.data, 'hello');
        assert.equal(result.stdout, 'hello\n');
        assert.equal(result.stderr, '');
        assert.equal(result.exitCode, 0);
        assert.equal(result.exit_code, 0);
        assert.equal(result.timedOut, false);
        assert.equal(result.timed_out, false);
        assert.equal(result.language, spec.language);
        assert.equal(result.phase, spec.phase);
        assert.equal(typeof result.durationMs, 'number');
        assert.equal(Object.hasOwn(result, 'output'), false);
        assert.ok(calls.length > 0);
    });

    test(`${spec.tool} failure returns nonzero exitCode, stderr and structured data`, async () => {
        const { run } = await loadCodeRunner((command, reply) => spec.handler(command, reply, true));
        const result = await run(spec.tool, { script: 'intentional failure' });
        assert.equal(result.success, false, JSON.stringify(result));
        assert.equal(result.exitCode, 2);
        assert.equal(result.exit_code, 2);
        assert.equal(result.stdout, 'partial\n');
        assert.equal(result.stderr, 'boom\n');
        assert.equal(result.timedOut, false);
        assert.equal(result.timed_out, false);
        assert.equal(result.language, spec.language);
        assert.equal(result.phase, spec.phase);
        assert.equal(result.data.exitCode, 2);
        assert.equal(result.data.stderr, 'boom\n');
        assert.match(result.message, new RegExp(`${spec.phase} 执行失败`));
        assert.match(result.message, /boom/);
    });
}

test('Go compile failure reports compiler stderr with exitCode and retains the temporary source', async () => {
    const { run, calls } = await loadCodeRunner((command, reply) => {
        if (/exec 3>/.test(command) && command.includes('go build')) return reply(1, '', 'main.go:2:1: syntax error\n');
        return undefined;
    });
    const result = await run('run_go', { script: 'package main\nfunc main( {' });
    assert.equal(result.success, false);
    assert.equal(result.exitCode, 1);
    assert.equal(result.exit_code, 1);
    assert.equal(result.stderr, 'main.go:2:1: syntax error\n');
    assert.equal(result.phase, 'go compile');
    assert.equal(result.script_preview.retained, true);
    assert.ok(!calls.some(call => call.command.includes('rm -rf /tmp/code_runner_go_')), 'failed compile must keep its retained source directory');
});

test('runner timeouts expose exitCode=-1 and timedOut=true with partial output', async () => {
    const { run } = await loadCodeRunner((command, reply) => {
        if (/exec 3>/.test(command) && command.includes('ruby ')) return reply(-1, 'started\n', '', true);
        return undefined;
    });
    const result = await run('run_ruby', { script: 'sleep forever' });
    assert.equal(result.success, false);
    assert.equal(result.exitCode, -1);
    assert.equal(result.exit_code, -1);
    assert.equal(result.timedOut, true);
    assert.equal(result.timed_out, true);
    assert.equal(result.stdout, 'started\n');
    assert.equal(result.stderr, '');
    assert.match(result.message, /超时/);
    assert.match(result.message, /started/);
});

test('ES5 scripts return structured success and failure envelopes while preserving legacy data', async () => {
    const { run } = await loadCodeRunner();
    const success = await run('run_javascript_es5', { script: "console.log('hello'); return 1 + 41;" });
    assert.equal(success.success, true, JSON.stringify(success));
    assert.equal(success.data, 'hello\nReturn value: 42');
    assert.equal(success.stdout, 'hello\nReturn value: 42');
    assert.equal(success.stderr, '');
    assert.equal(success.exitCode, 0);
    assert.equal(success.exit_code, 0);
    assert.equal(success.timedOut, false);
    assert.equal(success.timed_out, false);
    assert.equal(success.language, 'javascript');
    assert.equal(success.phase, 'javascript es5');
    assert.equal(typeof success.durationMs, 'number');

    const completion = await run('run_javascript_es5', { script: "1 + 41" });
    assert.equal(completion.data, 'Return value: 42');

    const failure = await run('run_javascript_es5', { script: "console.log('before'); throw new Error('es5 boom');" });
    assert.equal(failure.success, false, JSON.stringify(failure));
    assert.equal(failure.exitCode, 1);
    assert.equal(failure.exit_code, 1);
    assert.equal(failure.stdout, 'before');
    assert.match(failure.stderr, /es5 boom/);
    assert.equal(failure.timedOut, false);
    assert.equal(failure.timed_out, false);
    assert.equal(failure.language, 'javascript');
    assert.match(failure.message, /Script execution failed: es5 boom/);
    assert.match(failure.message, /before/);
    assert.equal(failure.data.exitCode, 1);
    assert.match(failure.data.stderr, /es5 boom/);
});

test('ES5 file execution has the same structured envelope and keeps user files', async () => {
    const { run, calls, writes } = await loadCodeRunner((command, reply) => {
        if (command.startsWith("cat '")) return reply(0, "console.log('from file'); throw new Error('file boom');");
        return undefined;
    });
    const result = await run('run_javascript_file', { file_path: '/project/main.js' });
    assert.equal(result.success, false, JSON.stringify(result));
    assert.equal(result.exitCode, 1);
    assert.equal(result.stdout, 'from file');
    assert.match(result.stderr, /file boom/);
    assert.equal(result.timedOut, false);
    assert.ok(calls.some(call => call.command.startsWith("cat '/project/main.js'")));
    assert.ok(!calls.some(call => call.command.includes('rm ') && call.command.includes('/project/main.js')));
});

test('Go, Ruby and Node file runners also return camelCase aliases with legacy snake_case fields', async () => {
    for (const spec of [
        {
            tool: 'run_go_file', language: 'go', phase: 'go run', file: '/project/main.go',
            handler: (command, reply, failed) => {
                if (/exec 3>/.test(command) && command.includes('go build')) return failed ? reply(1, '', 'compile error\n') : reply(0, '');
                if (/exec 3>/.test(command) && command.includes('code_runner_go_exec_')) return failed ? reply(2, '', 'panic\n') : reply(0, 'file ok\n');
                return undefined;
            },
        },
        {
            tool: 'run_ruby_file', language: 'ruby', phase: 'ruby run', file: '/project/main.rb',
            handler: (command, reply, failed) => (/exec 3>/.test(command) && command.includes('ruby ') ? (failed ? reply(2, '', 'file boom\n') : reply(0, 'file ok\n')) : undefined),
        },
        {
            tool: 'run_javascript_node_file', language: 'javascript', phase: 'node run', file: '/project/main.js',
            handler: (command, reply, failed) => (/exec 3>/.test(command) && command.includes('node ') ? (failed ? reply(2, '', 'file boom\n') : reply(0, 'file ok\n')) : undefined),
        },
    ]) {
        const ok = await loadCodeRunner((command, reply) => spec.handler(command, reply, false));
        const success = await ok.run(spec.tool, { file_path: spec.file });
        assert.equal(success.success, true, `${spec.tool}: ${JSON.stringify(success)}`);
        assert.equal(success.data, 'file ok');
        assert.equal(success.stdout, 'file ok\n');
        assert.equal(success.stderr, '');
        assert.equal(success.exitCode, 0);
        assert.equal(success.exit_code, 0);
        assert.equal(success.timedOut, false);
        assert.equal(success.timed_out, false);
        assert.equal(success.language, spec.language);
        assert.equal(success.phase, spec.phase);

        const bad = await loadCodeRunner((command, reply) => spec.handler(command, reply, true));
        const failure = await bad.run(spec.tool, { file_path: spec.file });
        assert.equal(failure.success, false, `${spec.tool}: ${JSON.stringify(failure)}`);
        assert.notEqual(failure.exitCode, 0);
        assert.equal(failure.exit_code, failure.exitCode);
        assert.ok(failure.stderr.length > 0, spec.tool);
        assert.equal(failure.timedOut, false);
        assert.equal(failure.timed_out, false);
        assert.equal(failure.language, spec.language);
    }
});

test('webapp_smoke accepts selector-only, x/y-only and combined clicks; validation errors guide x/y usage', async () => {
    const { tools, completions, calls } = await loadCodeRunner((command, reply) => {
        if (/exec 3>/.test(command) && command.includes('node ')) return reply(0, '{"ok":true,"framesRun":1}\n');
        return undefined;
    });
    for (const click of [{ selector: '#btn', frame: 0 }, { x: 180, y: 565, frame: 0 }, { selector: '#btn', x: 180, y: 565, frame: 0 }]) {
        await tools.webapp_smoke({ entry: '/workspace/index.html', frames: 10, width: 360, height: 600, clicks: [click] });
        assert.equal(completions.at(-1).success, true, JSON.stringify({ click, result: completions.at(-1) }));
        assert.equal(completions.at(-1).data.ok, true);
    }
    const before = calls.length;
    const invalidCases = [
        'not-an-array', [null], [{}], [{ x: 180 }], [{ y: 565 }], [{ x: '180', y: 565 }], [{ x: Infinity, y: 1 }],
        [{ selector: '' }], [{ selector: 3 }], [{ selector: '#btn', x: 180 }], [{ frame: 10, x: 1, y: 1 }],
        Array.from({ length: 101 }, () => ({ selector: '#btn' })),
    ];
    for (const clicks of invalidCases) {
        await tools.webapp_smoke({ entry: '/workspace/index.html', frames: 10, clicks });
        const failure = completions.at(-1);
        assert.equal(failure.success, false, JSON.stringify({ clicks, failure }));
        assert.match(failure.message, /x\/y|x and y|\(missing [xy]\)/i, JSON.stringify({ clicks, message: failure.message }));
        assert.match(failure.message, /x/, JSON.stringify(clicks));
        assert.match(failure.message, /y/, JSON.stringify(clicks));
    }
    assert.equal(calls.length, before, 'invalid clicks must fail before terminal work');
});

test('smoke decodes the independent capture and keeps diagnostics when decoding fails', async () => {
    const {run, calls} = await loadCodeRunner((command,reply) => {
        if (/exec 3>/.test(command) && command.includes('node ')) return reply(0,'{"ok":true,"framesRun":1}\n','warning\n');
    });
    const result = await run('webapp_smoke', {entry:'/workspace/a.html',frames:1});
    assert.equal(result.success,true);
    assert.equal(result.data.stderrPreview,'warning\n');
    const before = calls.length;
    for (const check of [{frame:1,kind:'text',selector:'p',equals:'x'},{frame:0,kind:'other'},{frame:0,kind:'canvasOp',op:'putImageData',minCount:0}]) {
        const invalid = await run('webapp_smoke',{entry:'/workspace/a.html',frames:1,checks:[check]});
        assert.equal(invalid.success,false);
    }
    assert.equal(calls.length,before);
    const broken = await loadCodeRunner((command,reply) => {
        if (/exec 3>/.test(command) && command.includes('node ')) return reply(0,'{"ok":');
    });
    const failure = await broken.run('webapp_smoke',{entry:'/workspace/a.html',frames:1});
    assert.equal(failure.success,false);
    assert.equal(failure.streams_retained,true);
    assert.equal(failure.script_preview.retained,true);
});
