import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createRequire } from 'node:module';
import vm from 'node:vm';
import test from 'node:test';

const source = name => readFileSync(new URL(`../../apps/android/src/main/assets/packages/${name}.js`, import.meta.url), 'utf8');
const require = createRequire(import.meta.url);

test('one screenshot request carries both CSS dimensions and preserves physical capture metadata', async () => {
    const calls = [];
    const metadata = { width: 1170, height: 2532, clientWidthCss: 390, clientHeightCss: 844,
        frameCopies: 2, viewportStitched: true, fullPageStitched: false };
    const sandbox = { exports: {}, Tools: { Net: { browserTakeScreenshot: async options => {
        calls.push(options);
        return JSON.stringify(metadata);
    } } } };
    vm.runInNewContext(source('browser'), sandbox);
    const shot = await sandbox.exports.screenshot({ width: 390, height: 844, selector: '#c' });
    assert.deepEqual(JSON.parse(JSON.stringify(shot)), metadata);
    assert.equal(calls[0].width, 390);
    assert.equal(calls[0].height, 844);
    assert.equal(calls[0].selector, '#c');
    for (const options of [{ width: 390 }, { height: 844 }, { width: 0, height: 2 }, { width: 1.5, height: 5 },
        { width: '390', height: 844 }, { width: 390, height: Infinity }]) {
        await assert.rejects(sandbox.exports.screenshot(options), /positive integer CSS/);
    }
    assert.equal(calls.length, 1);
});

test('browser screenshot delegates to real host capture and returns image metadata without base64', async () => {
    const calls = [];
    const metadata = { path: '/sdcard/shot.png', width: 390, height: 844, bytes: 1234 };
    const sandbox = { exports: {}, Tools: { Net: { browserTakeScreenshot: async options => { calls.push(options); return JSON.stringify(metadata); } } } };
    vm.runInNewContext(source('browser'), sandbox);
    assert.deepEqual(JSON.parse(JSON.stringify(await sandbox.exports.screenshot({ path: 'shot.png', selector: '#game' }))), metadata);
    assert.equal(calls[0].structured, true);
    assert.equal(calls[0].selector, '#game');
    assert.equal(calls[0].filename, 'shot.png');
    await assert.rejects(sandbox.exports.screenshot({ fullPage: true, selector: 'canvas' }), /cannot/);
    await assert.rejects(sandbox.exports.screenshot({ fullPage: 'false' }), /boolean/);
    assert.equal(calls.length, 1);
});

test('browser small content stays inline; large content has a readable preview and exact saved source', async () => {
    let output = 'Waited for 1.5 second(s).';
    const files = [];
    const sandbox = { exports: {}, KIYORI_CLEAN_ON_EXIT_DIR: '/clean', Tools: {
        Net: { browserWaitFor: async () => output },
        Files: { mkdir: async () => {}, write: async (path, content) => files.push({ path, content }) },
    } };
    vm.runInNewContext(source('browser'), sandbox);
    assert.equal(await sandbox.exports.wait_for({ time: 1.5 }), output);
    assert.equal(files.length, 0);
    output = '页面😀'.repeat(7000);
    const result = await sandbox.exports.wait_for({ time: 1.5 });
    assert.equal(files.length, 1);
    assert.equal(files[0].content, output);
    assert.match(result, /inline_budget=24000 UTF-16/);
    assert.ok(result.includes(output.slice(0, 280)));
    assert.ok(result.length < 1000);
});

function smoke(t, html, options = {}) {
    const directory = mkdtempSync(join(tmpdir(), 'kiyori-smoke-'));
    t.after(() => rmSync(directory, { recursive: true, force: true }));
    const entry = join(directory, 'index.html'), logPath = join(directory, 'smoke.json');
    writeFileSync(entry, html);
    const code = source('code_runner');
    const start = code.indexOf('function webappSmokeRuntime(');
    const end = code.indexOf('async function webapp_smoke(', start);
    assert.ok(start > 0 && end > start);
    let result;
    const runtime = vm.runInNewContext(code.slice(start, end) + '; webappSmokeRuntime', { require, console: { log: value => { result = JSON.parse(value); } } });
    runtime({ entry, logPath, frames: 60, ...options });
    assert.deepEqual(JSON.parse(readFileSync(logPath)).crashes, result.crashes);
    return result;
}

test('Canvas smoke observes closure state through render calls and scheduled clicks', t => {
    const result = smoke(t, `<canvas id="game"></canvas><script>(()=>{
      const c=document.getElementById('game'), ctx=c.getContext('2d'); let started=false, n=0;
      c.addEventListener('pointerdown',()=>{started=true});
      function loop(){ if(started && ++n===10) ctx.fillText('STAGE CLEAR',0,0); requestAnimationFrame(loop); }
      requestAnimationFrame(loop);
    })();</script>`, { clicks: [{ x: 10, y: 20, frame: 5 }], expect: ['STAGE CLEAR'] });
    assert.equal(result.ok, true, JSON.stringify(result));
    assert.equal(result.observed['STAGE CLEAR'].firstFrame, 14);
    assert.equal(result.framesRun, 60);
});

test('Canvas smoke detects the clear-pending regression instead of claiming an unobserved game-over', t => {
    for (const broken of [true, false]) {
        const result = smoke(t, `<canvas></canvas><script>(()=>{
          const ctx=document.querySelector('canvas').getContext('2d'); let pending=0;
          function clearBullets(){ ${broken ? 'pending=0;' : ''} }
          function hit(){ pending=3; clearBullets(); }
          function tick(){ if(pending && --pending===0)ctx.fillText('GAME OVER',0,0); requestAnimationFrame(tick); }
          hit(); requestAnimationFrame(tick);
        })();</script>`, { expect: ['GAME OVER'] });
        assert.equal(result.ok, !broken);
        assert.equal(result.missing.length, broken ? 1 : 0);
    }
});

test('multiple RAF callbacks, cancellation, virtual timers and window identity work together', t => {
    const result = smoke(t, `<canvas></canvas><script>
      if(window!==globalThis || window.requestAnimationFrame!==requestAnimationFrame)throw Error('window mismatch');
      if(!window.PointerEvent)throw Error('pointer feature detection failed');
      document.querySelector('canvas').addEventListener('pointerdown',event=>event.stopPropagation());
      document.addEventListener('pointerdown',()=>{throw Error('event propagation was not stopped')});
      const id=requestAnimationFrame(()=>{throw Error('cancel failed')}); cancelAnimationFrame(id);
      requestAnimationFrame(()=>console.log('ONE')); requestAnimationFrame(()=>console.log('TWO'));
      setTimeout(()=>console.log('TIMER'),20); Promise.resolve().then(()=>console.log('PROMISE'));
    </script>`, { clicks: [{x: 1, y: 1}], expect: ['ONE', 'TWO', 'TIMER', 'PROMISE'] });
    assert.equal(result.ok, true, JSON.stringify(result));
});

test('unsupported Canvas methods, runtime errors and infinite RAF callbacks fail explicitly', t => {
    for (const code of ["document.querySelector('canvas').getContext('2d').madeUpApi()", "throw Error('actual failure')", "requestAnimationFrame(()=>{while(true){}})"]) {
        const result = smoke(t, `<canvas></canvas><script>${code}</script>`);
        assert.equal(result.ok, false);
        assert.equal(result.crashes.length, 1);
        assert.match(result.crashes[0], /Unsupported Canvas API|actual failure|timed out/);
    }
});

test('network/module scripts are rejected rather than skipped as a passing test', t => {
    for (const html of ['<script type="module">export{}</script>', '<script src="https://example.com/app.js"></script>']) {
        assert.throws(() => smoke(t, html), /Unsupported/);
    }
});

test('compiled packages equal bundled assets', () => {
    for (const name of ['browser', 'code_runner']) {
        assert.equal(source(name), readFileSync(new URL(`../../extensions/${name}.js`, import.meta.url), 'utf8'));
    }
});

test('empty visible DOM text never falls back to the Canvas script source', () => {
    const kotlin = readFileSync(new URL('../../apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserToolSupport.kt', import.meta.url), 'utf8');
    const start = kotlin.indexOf('const inlineLeafText =');
    const end = kotlin.indexOf('const hasAccessibleLabelHint', start);
    const inlineLeafText = vm.runInNewContext(kotlin.slice(start, end) + '; inlineLeafText', { normalize: value => String(value ?? '').trim() });
    assert.equal(inlineLeafText({ tagName: 'BODY', innerText: '', textContent: 'const HUGE_SCRIPT = "..."' }), '');
    assert.equal(inlineLeafText({ tagName: 'BUTTON', innerText: '开始', textContent: 'hidden source' }), '开始');
});

test('browser and host advertise the same character budget', () => {
    const host = readFileSync(new URL('../../apps/android/src/main/java/com/kiyori/runtime/tools/ToolExecutionLimits.kt', import.meta.url), 'utf8');
    const budget = Number(host.match(/MAX_INLINE_TOOL_RESPONSE_CHARS = ([\d_]+)/)[1].replaceAll('_', ''));
    assert.equal(budget, Number(source('browser').match(/MAX_INLINE_BROWSER_TEXT_CHARS = (\d+)/)[1]));
});

test('watch is observational while expect defines a required state', t => {
    const result = smoke(t, '<script>console.log("alive")</script>', { watch: ['Uncaught'], expect: ['alive'] });
    assert.equal(result.ok, true);
    assert.equal(result.observed.Uncaught.count, 0);
});

test('full smoke package validates inputs and serializes a working Node preset', async t => {
    mkdirSync(join(process.cwd(), 'work'), { recursive: true });
    const directory = mkdtempSync(join(process.cwd(), 'work', 'smoke-package-'));
    t.after(() => rmSync(directory, { recursive: true, force: true }));
    const posix = path => path.replaceAll('\\', '/').replace(/^[A-Za-z]:/, '');
    const entry = join(directory, 'index.html');
    writeFileSync(entry, '<canvas></canvas><script>requestAnimationFrame(()=>console.log("PASSED"))</script>');
    const writes = new Map(), calls = [], completions = [];
    const sandbox = { exports: {}, console: { error() {} }, getArtifactPath: () => posix(directory), complete: value => completions.push(value),
        Tools: { Files: { write: async (path, content) => { writes.set(path, content); return { successful: true }; } },
            System: { terminal: { create: async () => ({ sessionId: 'fixture' }), exec: async (_id, command) => {
                calls.push(command);
                let output = 'OK';
                if (command.includes('node  $HOME/.code_runner/node/temp_script_node_')) {
                    const script = [...writes].find(([path]) => path.includes('temp_script_node_'))?.[1];
                    assert.ok(script);
                    output = '';
                    vm.runInNewContext(script, { require, console: { log: value => { output += value; } } });
                }
                return { sessionId: 'fixture', exitCode: 0, output };
            } } } } };
    vm.runInNewContext(source('code_runner'), sandbox);
    await sandbox.exports.webapp_smoke({ entry: posix(entry), frames: 20, expect: ['PASSED'] });
    assert.equal(completions.at(-1).success, true, JSON.stringify(completions));
    assert.equal(completions.at(-1).data.ok, true);
    assert.equal(completions.at(-1).data.observed.PASSED.count, 1);
    const count = calls.length;
    await sandbox.exports.webapp_smoke({ entry: posix(entry), frames: -1 });
    assert.equal(completions.at(-1).success, false);
    assert.equal(calls.length, count);
});
