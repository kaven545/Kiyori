import assert from 'node:assert/strict';
import test from 'node:test';
import vm from 'node:vm';
import { build } from 'esbuild';
import { readFile } from 'node:fs/promises';

async function load(entry, globals) {
    const code = entry.startsWith('asset:')
        ? { outputFiles: [{ text: await readFile(new URL(`../../apps/android/src/main/assets/packages/${entry.slice(6)}.js`, import.meta.url), 'utf8') }] }
        : await build({ entryPoints: [new URL(`../../extensions/${entry}.ts`, import.meta.url).pathname.replace(/^\/(?=[A-Za-z]:)/, '')], bundle: true, write: false, platform: 'neutral', format: 'cjs', target: 'es2020', logLevel: 'silent' });
    const results = [], logs = [];
    const exported = {};
    const context = vm.createContext({ exports: exported, module: { exports: exported }, complete: value => results.push(value), console: { log() {}, warn() {}, error: (...args) => logs.push(args) }, ...globals });
    vm.runInContext(code.outputFiles[0].text, context);
    return { results, logs, exports: context.module.exports, async invoke(name, params) {
        const before = results.length;
        await context.module.exports[name](params);
        assert.equal(results.length, before + 1);
        return JSON.parse(JSON.stringify(results.at(-1)));
    } };
}

for (const prefix of ['', 'asset:']) {
    test(`${prefix || 'source:'} explicit swipe duration reaches the selected executor`, async () => {
        const calls = [];
        const host = await load(`${prefix}automatic_ui_base`, { Tools: { UI: { swipe: async (...args) => { calls.push(args); return {}; } } } });
        assert.equal((await host.invoke('swipe', { start_x: 10, start_y: 20, end_x: 30, end_y: 40, duration: 850 })).success, true);
        assert.deepEqual(calls, [[10, 20, 30, 40, 850]]);
    });
    test(`${prefix || 'source:'} unified phone tasks delegate once and preserve actual completion and target`, async () => {
        const calls = [];
        const host = await load(`${prefix}automatic_ui_base`, { Tools: { UI: { runSubAgent: async (...args) => {
            calls.push(args); return { executionSuccess: false, executionError: 'Target window not observed' };
        } } } });
        const result = await host.invoke('run_task', { intent: ' play the requested video ', target_app: 'tv.danmaku.bili', max_steps: '25' });
        assert.equal(host.exports.main, undefined);
        assert.equal(result.success, false);
        assert.match(result.message, /Target window/);
        assert.deepEqual(calls, [['play the requested video', 25, undefined, 'tv.danmaku.bili']]);
        for (const max_steps of [0, null, '3.2', '30suffix', true])
            assert.equal((await host.invoke('run_task', { intent: 'inspect', max_steps })).success, false);
        assert.equal(calls.length, 1);
    });
    test(`${prefix || 'source:'} UI screenshots use the selected native UI executor without shell or storage tools`, async () => {
        const paths = [];
        const host = await load(`${prefix}automatic_ui_base`, {
            Tools: { UI: { captureScreenshot: async () => '/data/user/0/com.kiyori/cache/ui-screenshots/frame.png' } },
            NativeInterface: { registerImageFromPath: path => { paths.push(path); return '<link type="image" id="frame"></link>'; } },
        });
        const result = await host.invoke('get_page_screenshot_image', {});
        assert.equal(result.success, true);
        assert.equal(result.data.file_path, paths[0]);
        assert.match(result.data.image_link, /id="frame"/);
    });

    test(`${prefix || 'source:'} screenshot rejection and failed image registration never become success`, async () => {
        for (const denied of [true, false]) {
            const host = await load(`${prefix}automatic_ui_base`, {
                Tools: { UI: { captureScreenshot: async () => { if (denied) throw new Error('Android screenshot code=3'); return '/cache/frame.png'; } } },
                NativeInterface: { registerImageFromPath: () => '[image registration failed]' },
            });
            const result = await host.invoke('get_page_screenshot_image', {});
            assert.equal(result.success, false);
            assert.match(result.message, denied ? /code=3/ : /注册失败/);
        }
    });

    test(`${prefix || 'source:'} normalized task parameters preserve virtual identity and host failure`, async () => {
        const calls = [];
        const host = await load(`${prefix}automatic_ui_base`, { Tools: { UI: { runSubAgent: async (...args) => {
            calls.push(args); return { executionSuccess: false, executionError: 'maximum steps reached', agentId: args[2] };
        } } } });
        for (const limit of [25, '25', ' 25 ']) {
            const result = await host.invoke('run_task', { intent: 'inspect', max_steps: limit, agent_id: 'virtual-one' });
            assert.equal(result.success, false);
            assert.equal(result.data.agentId, 'virtual-one');
        }
        assert.deepEqual(calls.map(c => c[1]), [25,25,25]);
        for (const limit of ['', '25x', null, 0, 1.5, true, Infinity, NaN])
            assert.equal((await host.invoke('run_task', { intent: 'inspect', max_steps: limit })).success, false);
        assert.equal(calls.length,3);
    });

    test(`${prefix || 'source:'} rejected run_task preserves structured automation summary and non-Error details`, async () => {
        const structuredFailure = {
            executionSuccess: false,
            executionMessage: 'UI automation subagent run summary:\nSteps executed: 4 / 30\nFinished: false\nFinal message: Completion unverified: video paused',
            executionError: 'Completion unverified: video paused',
            executionSteps: 4,
            agentId: 'default',
        };
        for (const rejection of [
            Object.assign(new Error('Completion unverified: video paused'), { data: structuredFailure }),
            { name: 'Error', message: 'Completion unverified: video paused', data: structuredFailure },
        ]) {
            const host = await load(`${prefix}automatic_ui_base`, {
                Tools: { UI: { runSubAgent: async () => { throw rejection; } } },
            });
            const result = await host.invoke('run_task', { intent: 'play latest video', target_app: 'tv.danmaku.bili' });
            assert.equal(result.success, false);
            assert.match(result.message, /Steps executed: 4 \/ 30/);
            assert.doesNotMatch(result.message, /未知错误/);
            assert.equal(result.data.executionSteps, 4);
            assert.equal(result.data.agentId, 'default');
        }

        const stepHost = await load(`${prefix}automatic_ui_base`, {
            Tools: { UI: { tap: async () => { throw { name: 'Error', message: 'Accessibility service disconnected' }; } } },
        });
        const stepResult = await stepHost.invoke('tap', { x: 100, y: 200 });
        assert.equal(stepResult.success, false);
        assert.match(stepResult.message, /Accessibility service disconnected/);
        assert.doesNotMatch(stepResult.message, /未知错误/);
    });

    test(`${prefix || 'source:'} wait bounds duration, get_page_info forwards format/detail, and click_element forwards text selector`, async () => {
        const slept = [];
        const pageCalls = [];
        const clickCalls = [];
        const host = await load(`${prefix}automatic_ui_base`, {
            Tools: {
                System: { sleep: async ms => { slept.push(ms); } },
                UI: {
                    getPageInfo: async (format, detail) => { pageCalls.push([format, detail]); return { packageName: 'tv.danmaku.bili' }; },
                    clickElement: async params => { clickCalls.push(params); return { success: true }; },
                },
            },
        });

        const okWait = await host.invoke('wait', { seconds: 2.5 });
        assert.equal(okWait.success, true);
        assert.deepEqual(slept, [2500]);
        for (const badSeconds of [-1, 10.5, 'abc', NaN]) {
            assert.equal((await host.invoke('wait', { seconds: badSeconds })).success, false);
        }

        const pageRes = await host.invoke('get_page_info', { format: 'json', detail: 'minimal' });
        assert.equal(pageRes.success, true);
        assert.deepEqual(pageCalls, [['json', 'minimal']]);

        const clickRes = await host.invoke('click_element', { text: '影视飓风', partialMatch: true });
        assert.equal(clickRes.success, true);
        assert.deepEqual(clickCalls, [{ text: '影视飓风', partialMatch: true }]);
    });

    test(`${prefix || 'source:'} run_task supports launch_mode, virtual_screen shortcut, and deduplicates executionMessage in data`, async () => {
        const calls = [];
        const host = await load(`${prefix}automatic_ui_base`, {
            Tools: {
                UI: {
                    runSubAgent: async (...args) => {
                        calls.push(args);
                        return {
                            executionSuccess: true,
                            executionMessage: 'UI automation subagent run summary:\nScreen: virtual',
                            executionError: null,
                            executionSteps: 3,
                            agentId: args[2] ?? 'default',
                            displayId: 2,
                        };
                    },
                },
            },
        });

        const res = await host.invoke('run_task', {
            intent: '给当前视频点赞',
            target_app: 'previous',
            launch_mode: 'resume',
            virtual_screen: true,
        });
        assert.equal(res.success, true);
        assert.match(res.message, /UI automation subagent run summary/);
        assert.equal(res.data.executionMessage, undefined);
        assert.equal(res.data.executionSteps, 3);
        assert.equal(res.data.agentId, 'virtual_default');
        assert.equal(res.data.displayId, 2);
        assert.deepEqual(calls, [['给当前视频点赞', undefined, 'virtual_default', 'previous', 'resume']]);

        const badMode = await host.invoke('run_task', { intent: 'inspect', launch_mode: 'bogus' });
        assert.equal(badMode.success, false);
        assert.equal(calls.length, 1);

        // Phone Automation 2.0: B01 TARGET_CONFLICT & invalid boolean validation
        const conflictDefaultVirtual = await host.invoke('run_task', {
            intent: '打开设置',
            agent_id: 'default',
            virtual_screen: true,
        });
        assert.equal(conflictDefaultVirtual.success, false);
        assert.match(conflictDefaultVirtual.message, /TARGET_CONFLICT/);

        const conflictCustomMain = await host.invoke('run_task', {
            intent: '打开设置',
            agent_id: 'task_a',
            virtual_screen: false,
        });
        assert.equal(conflictCustomMain.success, false);
        assert.match(conflictCustomMain.message, /TARGET_CONFLICT/);

        const blankAgentId = await host.invoke('run_task', {
            intent: '打开设置',
            agent_id: '   ',
        });
        assert.equal(blankAgentId.success, false);
        assert.match(blankAgentId.message, /TARGET_CONFLICT/);

        const badBool = await host.invoke('run_task', {
            intent: '打开设置',
            virtual_screen: 'maybe',
        });
        assert.equal(badBool.success, false);
        assert.match(badBool.message, /TARGET_CONFLICT/);
        assert.equal(calls.length, 1);
    });

    test(`${prefix || 'source:'} list_recent_apps parses JSON snapshot and app_launch forwards launch_mode/display_id`, async () => {
        const recentLimits = [];
        const launchCalls = [];
        const host = await load(`${prefix}automatic_ui_base`, {
            Tools: {
                System: {
                    listRecentApps: async limit => {
                        recentLimits.push(limit);
                        return JSON.stringify({
                            count: 1,
                            apps: [{ package_name: 'tv.danmaku.bili', app_label: '哔哩哔哩', task_id: 42, display_id: 0 }],
                        });
                    },
                    startApp: async (...args) => {
                        launchCalls.push(args);
                        return { success: true, packageName: args[0] };
                    },
                },
            },
        });

        const recentRes = await host.invoke('list_recent_apps', { limit: '5' });
        assert.equal(recentRes.success, true);
        assert.deepEqual(recentLimits, [5]);
        assert.equal(recentRes.data.count, 1);
        assert.equal(recentRes.data.apps[0].package_name, 'tv.danmaku.bili');

        assert.equal((await host.invoke('list_recent_apps', { limit: 0 })).success, false);
        assert.equal((await host.invoke('list_recent_apps', { limit: 25 })).success, false);

        const launchRes = await host.invoke('app_launch', { package_name: 'tv.danmaku.bili', launch_mode: 'resume', display_id: 2 });
        assert.equal(launchRes.success, true);
        assert.deepEqual(launchCalls, [['tv.danmaku.bili', undefined, 'resume', '2']]);
    });
}

test('phone task completion callback failures never submit a second terminal result', async () => {
    let completions = 0;
    const host = await load('automatic_ui_base', { Tools: { UI: { runSubAgent: async () => ({ executionSuccess: true }) } }, complete() { completions++; throw new Error('callback failed'); } });
    await assert.rejects(host.exports.run_task({ intent: 'task' }), /callback failed/);
    assert.equal(completions,1);
});

test('context limiter rejects malformed counts and awaits the real persistence outcome', async () => {
    const writes = [];
    let release;
    const host = await load('context_limiter_c/src/packages/ctx_limiter_c', { Tools: { SoftwareSettings: { writeEnvironmentVariable: async (...args) => { writes.push(args); await new Promise(resolve => release = resolve); } } }, getEnv: () => '5abc' });
    for (const n of [0, -1, 1.5, '5abc', true, false, null, [5], Infinity, NaN, Number.MAX_SAFE_INTEGER + 1]) {
        assert.equal((await host.invoke('set_floor_limit', { n })).success, false);
    }
    assert.equal(writes.length, 0);
    const before = host.results.length;
    let finished = false;
    const pending = host.exports.set_floor_limit({ n: 12 }).then(() => finished = true);
    await Promise.resolve();
    assert.equal(finished, false);
    assert.equal(host.results.length, before);
    release();
    await pending;
    assert.equal(host.results.length, before + 1);
    assert.equal(host.results.at(-1).floor_limit, 12);
    assert.equal((await host.invoke('get_floor_limit')).floor_limit, 5);
});
test('context limiter persistence rejection returns one diagnostic failure without logging private details', async () => {
    const host = await load('context_limiter_c/src/packages/ctx_limiter_c', { Tools: { SoftwareSettings: { writeEnvironmentVariable: async () => { throw new Error('PRIVATE_SETTING_SENTINEL'); } } } });
    const result = await host.invoke('set_floor_limit', { n: 12 });
    assert.equal(result.success, false);
    assert.equal(result.error, 'WRITE_FAILED');
    assert.doesNotMatch(JSON.stringify(host.logs), /PRIVATE_SETTING_SENTINEL/);
});
