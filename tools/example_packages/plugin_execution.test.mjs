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
