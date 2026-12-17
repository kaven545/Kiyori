import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';
import test from 'node:test';
import { compileExample } from './compile_typescript.mjs';

const root = new URL('../../', import.meta.url);
const script = await readFile(new URL('apps/android/src/main/assets/packages/music.js', root), 'utf8');
const source = await readFile(new URL('extensions/music.ts', root), 'utf8');
const bridgeSource = await readFile(new URL('apps/android/src/main/java/com/kiyori/runtime/tools/javascript/JsTools.kt', root), 'utf8');
const requestBody = bridgeSource.slice(bridgeSource.indexOf('request: async (action, options = {}) =>'), bridgeSource.indexOf('                    play: (options) =>', bridgeSource.indexOf('request: async (action, options = {}) =>'))).trim().replace(/,$/, '');

function load(native = async () => '{}') {
    const calls = [];
    const context = vm.createContext({ exports: {}, toolCall: async (name, params) => { calls.push({ name, params }); return native(name, params); } });
    vm.runInContext(`globalThis.Tools = { System: { music: { ${requestBody} } } };`, context);
    vm.runInContext(script, context);
    return { api: context.exports, calls };
}
const plain = value => JSON.parse(JSON.stringify(value));

test('metadata, shipped script and export surface agree', async () => {
    const compiled = compileExample(new URL('extensions/music.ts', root));
    assert.equal(compiled, script);
    assert.equal(await readFile(new URL('extensions/music.js', root), 'utf8'), script);
    const metadata = JSON.parse(source.match(/\/\* METADATA\s*([\s\S]*?)\*\//)[1]);
    const shipped = JSON.parse(script.match(/\/\* METADATA\s*([\s\S]*?)\*\//)[1]);
    assert.deepEqual(metadata, shipped);
    const { api, calls } = load();
    for (const tool of metadata.tools) assert.equal(typeof api[tool.name], 'function');
    assert.equal(metadata.enabledByDefault, true);
    assert.match((await api.help()).references, /30 分钟/);
    assert.equal(calls.length, 0);
});

test('search to selected play preserves exact refs and distinguishes acceptance', async () => {
    const { api, calls } = load(async (_name, { request }) => {
        const req = JSON.parse(request);
        return JSON.stringify(req.action === 'search' ? { tracks: [{ track_ref: 'a', artist: 'A' }, { track_ref: 'b', artist: 'B' }] }
            : { accepted: true, playback_confirmed: false, status: { state: 'resolving' } });
    });
    const found = await api.search({ query: 'song', platform: 'tx', page: 2, __operit_package_name: 'music', __operit_package_chat_id: 'private' });
    const played = await api.play({ track_refs: [found.tracks[1].track_ref], start_index: 0 });
    assert.deepEqual(JSON.parse(calls[0].params.request), { query: 'song', platform: 'tx', page: 2, action: 'search' });
    assert.deepEqual(JSON.parse(calls[1].params.request), { track_refs: ['b'], start_index: 0, action: 'play' });
    assert.equal(played.playback_confirmed, false);
    assert.equal(calls.length, 2);
});

test('lyrics continuation and translation use same snapshot without changing playback', async () => {
    const { api, calls } = load(async () => JSON.stringify({ lyric_ref: 'snapshot', next_offset: 256, complete: false }));
    const first = await api.lyrics({ track_ref: 'song', limit: 256 });
    await api.lyrics({ lyric_ref: first.lyric_ref, offset: first.next_offset });
    await api.lyrics({ lyric_ref: first.lyric_ref, kind: 'translation' });
    assert.deepEqual(calls.map(call => JSON.parse(call.params.request).action), ['lyrics', 'lyrics', 'lyrics']);
    assert.equal(JSON.parse(calls[1].params.request).offset, 256);
});

test('native failure propagates once without auto retry or alternate song', async () => {
    const { api, calls } = load(async () => { throw new Error('STALE_TRACK_REF: refresh'); });
    await assert.rejects(api.play({ track_refs: ['expired'] }), /STALE_TRACK_REF/);
    assert.equal(calls.length, 1);
});

test('zero, false, queue identity and unknown arguments survive strict native validation', async () => {
    const { api, calls } = load();
    await api.enqueue({ track_refs: ['song'], next: false });
    await api.control({ command: 'seek', position_ms: 0, expected_entry_id: 'entry' });
    await api.control({ command: 'volume', volume: 0 });
    await api.control({ command: 'remove', entry_id: 'entry' });
    await api.search({ query: 'x', typo: true });
    assert.equal(JSON.parse(calls[0].params.request).next, false);
    assert.equal(JSON.parse(calls[1].params.request).position_ms, 0);
    assert.equal(JSON.parse(calls[2].params.request).volume, 0);
    assert.equal(JSON.parse(calls[3].params.request).entry_id, 'entry');
    assert.equal(JSON.parse(calls[4].params.request).typo, true);
});

test('queries default to empty options and invalid options fail before host call', async () => {
    const { api, calls } = load();
    for (const name of ['capabilities', 'status', 'queue', 'library', 'lyrics', 'comments']) await api[name]();
    assert.deepEqual(calls.map(call => JSON.parse(call.params.request).action), ['capabilities', 'status', 'queue', 'library', 'lyrics', 'comments']);
    await assert.rejects(api.play(null), /参数必须是对象/);
    await assert.rejects(api.search([]), /参数必须是对象/);
    assert.equal(calls.length, 6);
});

test('discover, manage_library, comments and extended controls forward exact payloads', async () => {
    const { api, calls } = load();
    await api.discover({ kind: 'charts', platform: 'wy', __operit_chat_id: 'secret' });
    await api.manage_library({ command: 'create_playlist', name: '深夜编程' });
    await api.comments({ track_ref: 'ref1', sort: 'hot', page: 1 });
    await api.control({ command: 'speed', speed: 1.25 });
    await api.control({ command: 'sleep_timer', minutes: 30 });
    await api.control({ command: 'move', entry_id: 'e1', to_index: 0 });
    assert.deepEqual(JSON.parse(calls[0].params.request), { kind: 'charts', platform: 'wy', action: 'discover' });
    assert.deepEqual(JSON.parse(calls[1].params.request), { command: 'create_playlist', name: '深夜编程', action: 'manage_library' });
    assert.deepEqual(JSON.parse(calls[2].params.request), { track_ref: 'ref1', sort: 'hot', page: 1, action: 'comments' });
    assert.deepEqual(JSON.parse(calls[3].params.request), { command: 'speed', speed: 1.25, action: 'control' });
    assert.deepEqual(JSON.parse(calls[4].params.request), { command: 'sleep_timer', minutes: 30, action: 'control' });
    assert.deepEqual(JSON.parse(calls[5].params.request), { command: 'move', entry_id: 'e1', to_index: 0, action: 'control' });
});
