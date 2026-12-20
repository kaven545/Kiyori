import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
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

function smoke(t, html, options = {}, files = {}) {
    const directory = mkdtempSync(join(tmpdir(), 'kiyori-smoke-'));
    t.after(() => rmSync(directory, { recursive: true, force: true }));
    const entry = join(directory, 'index.html'), logPath = join(directory, 'smoke.json');
    writeFileSync(entry, html);
    for (const [name, content] of Object.entries(files)) {
        const target = join(directory, name);
        mkdirSync(dirname(target), { recursive: true });
        writeFileSync(target, content);
    }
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

test('DOM shim provides writable dataset, classList, attributes and body/html styles', t => {
    const result = smoke(t, `<!doctype html><html class="root"><head><style>
      html, body { margin: 0; padding: 0; height: 100%; }
      body { display: flex; flex-direction: column; }
      #board { flex: 1; width: 100%; }
      #btn { height: 48px; width: 100%; }
    </style></head><body class="phone" data-screen="game" style="margin:0">
      <canvas id="board"></canvas><button id="btn" data-role="next">下一步</button>
      <script>
        const root = document.documentElement;
        root.dataset.ready = '1';
        root.classList.add('ready');
        root.setAttribute('data-phase', 'boot');
        if (root.dataset.ready !== '1' || !root.classList.contains('ready') || root.getAttribute('data-phase') !== 'boot') throw new Error('dataset/classList shim failed');
        if (!Array.isArray(root.children) || root.children.length !== 2) throw new Error('html children lost');
        if (document.body.dataset.screen !== 'game' || document.body.className !== 'phone') throw new Error('body attributes lost');
        if (document.body.style.margin !== '0') throw new Error('body inline style lost');
        if (!document.body.classList.contains('phone')) throw new Error('body classList lost');
        const btn = document.getElementById('btn');
        if (btn.dataset.role !== 'next' || btn.textContent !== '下一步') throw new Error('button dataset/text failed');
        const ctx = document.getElementById('board').getContext('2d');
        ctx.fillText('READY', 1, 1);
        btn.addEventListener('click', event => {
          if (event.target !== btn) throw new Error('wrong click target');
          ctx.fillText('CLICKED', 1, 2);
        });
      </script>
    </body></html>`, { frames: 60, clicks: [{ frame: 15, selector: '#btn' }], expect: ['READY', 'CLICKED'] });
    assert.equal(result.ok, true, JSON.stringify(result));
    assert.equal(result.framesRun, 60);
    assert.deepEqual(result.crashes, []);
    assert.equal(result.observed.READY.firstFrame, 0);
    assert.equal(result.observed.CLICKED.firstFrame, 15);
});

test('CSS-positioned bottom button is hit by selector-only, x/y-only and combined clicks while canvas clicks stay on canvas', t => {
    const html = `<!doctype html><html><head><style>
      * { box-sizing: border-box; }
      html, body { margin: 0; padding: 0; width: 100%; height: 100%; overflow: hidden; }
      #stage { position: relative; width: 100%; height: 100%; }
      #game { display: block; width: 100%; height: 100%; }
      #btn { position: absolute; left: 50%; bottom: 0; transform: translateX(-50%); width: 180px; height: 51px; border: 0; }
    </style></head><body>
      <div id="stage"><canvas id="game"></canvas><button id="btn">下一步</button></div>
      <script src="web/app.js"></script>
    </body></html>`;
    const app = `
      const canvas = document.getElementById('game'), ctx = canvas.getContext('2d');
      let done = 1;
      function render() { ctx.clearRect(0, 0, 360, 600); ctx.fillText('完成 ' + done + ' / 3', 20, 40); }
      document.documentElement.dataset.ready = '1';
      document.getElementById('btn').addEventListener('click', () => { done = 2; render(); });
      canvas.addEventListener('click', () => ctx.fillText('CANVAS CLICK', 20, 80));
      render();
    `;
    for (const click of [{ frame: 30, selector: '#btn' }, { frame: 30, x: 180, y: 565 }, { frame: 30, x: 12, y: 12, selector: '#btn' }]) {
        const result = smoke(t, html, { frames: 120, width: 360, height: 600, clicks: [click], expect: ['完成 1 / 3', '完成 2 / 3'] }, { 'web/app.js': app });
        assert.equal(result.ok, true, JSON.stringify({ click, result }));
        assert.deepEqual(result.crashes, []);
        assert.equal(result.observed['完成 2 / 3'].firstFrame, 30, JSON.stringify(click));
        assert.equal(result.observed['完成 2 / 3'].count, 1);
    }
    const canvasOnly = smoke(t, html, { frames: 120, width: 360, height: 600, clicks: [{ frame: 30, x: 20, y: 20 }], watch: ['完成 2 / 3'], expect: ['CANVAS CLICK'] }, { 'web/app.js': app });
    assert.equal(canvasOnly.ok, true, JSON.stringify(canvasOnly));
    assert.equal(canvasOnly.observed['CANVAS CLICK'].firstFrame, 30);
    assert.equal(canvasOnly.observed['完成 2 / 3'].count, 0);
});

test('clicks bubble through DOM ancestors with correct currentTarget and stopPropagation', t => {
    const result = smoke(t, `<div id="outer"><div id="middle"><button id="btn">A</button></div><div id="stopWrap"><button id="stopBtn">B</button></div></div>
      <canvas id="c"></canvas><script>
        const ctx = document.getElementById('c').getContext('2d');
        const log = value => ctx.fillText(value, 0, 0);
        document.getElementById('btn').addEventListener('click', event => {
          if (event.target.id !== 'btn' || event.currentTarget.id !== 'btn') throw new Error('button currentTarget');
          log('BTN');
        });
        document.getElementById('middle').addEventListener('click', event => {
          if (event.target.id !== 'btn' || event.currentTarget.id !== 'middle') throw new Error('middle currentTarget');
          log('MIDDLE');
        });
        document.getElementById('outer').addEventListener('click', event => {
          if (event.currentTarget.id !== 'outer') throw new Error('outer currentTarget');
          log('OUTER');
        });
        document.getElementById('stopWrap').addEventListener('click', event => {
          if (event.currentTarget.id !== 'stopWrap' || event.target.id !== 'stopBtn') throw new Error('stopWrap currentTarget');
          log('STOPWRAP');
          event.stopPropagation();
        });
        document.getElementById('stopBtn').addEventListener('click', () => log('STOPBTN'));
        document.addEventListener('click', event => log(event.target.id === 'stopBtn' ? 'DOCUMENT-STOP-LEAK' : 'DOCUMENT'));
        window.addEventListener('click', event => log(event.target.id === 'stopBtn' ? 'WINDOW-STOP-LEAK' : 'WINDOW'));
      </script>`, { frames: 30, clicks: [{ frame: 5, selector: '#btn' }, { frame: 10, selector: '#stopBtn' }], watch: ['DOCUMENT-STOP-LEAK', 'WINDOW-STOP-LEAK'], expect: ['BTN', 'MIDDLE', 'OUTER', 'DOCUMENT', 'WINDOW', 'STOPBTN', 'STOPWRAP'] });
    assert.equal(result.ok, true, JSON.stringify(result));
    assert.deepEqual(result.crashes, []);
    assert.equal(result.observed.BTN.firstFrame, 5);
    assert.equal(result.observed.MIDDLE.firstFrame, 5);
    assert.equal(result.observed.OUTER.firstFrame, 5);
    assert.equal(result.observed.DOCUMENT.firstFrame, 5);
    assert.equal(result.observed.WINDOW.firstFrame, 5);
    assert.equal(result.observed.STOPBTN.firstFrame, 10);
    assert.equal(result.observed.STOPWRAP.firstFrame, 10);
    assert.equal(result.observed['DOCUMENT-STOP-LEAK'].count, 0);
    assert.equal(result.observed['WINDOW-STOP-LEAK'].count, 0);
});

test('flex-column layout and fixed positioning both resolve the bottom button hit area', t => {
    const script = `<script>
      const ctx = document.getElementById('game').getContext('2d'), btn = document.getElementById('btn');
      let done = 1;
      function render() { ctx.fillText('完成 ' + done + ' / 3', 20, 40); }
      btn.addEventListener('click', () => { done = 2; render(); });
      render();
    </script>`;
    const flex = smoke(t, `<style>
      html, body { margin: 0; padding: 0; height: 100%; }
      body { display: flex; flex-direction: column; }
      #game { flex: 1; width: 100%; display: block; }
      #btn { flex: 0 0 51px; width: 100%; border: 0; }
    </style><canvas id="game"></canvas><button id="btn">下一步</button>${script}`, { frames: 60, width: 360, height: 600, clicks: [{ frame: 3, x: 180, y: 565 }], expect: ['完成 2 / 3'] });
    assert.equal(flex.ok, true, JSON.stringify(flex));
    assert.equal(flex.observed['完成 2 / 3'].firstFrame, 3);

    const fixed = smoke(t, `<style>
      html, body { margin: 0; padding: 0; height: 100%; }
      #game { display: block; width: 100%; height: 100%; }
      #btn { position: fixed; left: 50%; bottom: 0; transform: translateX(-50%); width: 180px; height: 51px; border: 0; }
    </style><canvas id="game"></canvas><button id="btn">下一步</button>${script}`, { frames: 60, width: 360, height: 600, clicks: [{ frame: 4, x: 180, y: 565 }], expect: ['完成 2 / 3'] });
    assert.equal(fixed.ok, true, JSON.stringify(fixed));
    assert.equal(fixed.observed['完成 2 / 3'].firstFrame, 4);

    const autoHeightBar = smoke(t, `<style>
      html, body { margin: 0; padding: 0; height: 100%; }
      #game { display: block; width: 100%; height: 100%; }
      .controls { position: fixed; left: 0; right: 0; bottom: 0; display: flex; justify-content: center; padding: 12px 0; }
      #btn { width: 200px; height: 52px; border: 0; }
    </style><canvas id="game"></canvas><div class="controls"><button id="btn">下一步</button></div>${script}`, { frames: 60, width: 360, height: 600, clicks: [{ frame: 6, x: 180, y: 565 }], expect: ['完成 2 / 3'] });
    assert.equal(autoHeightBar.ok, true, JSON.stringify(autoHeightBar));
    assert.equal(autoHeightBar.observed['完成 2 / 3'].firstFrame, 6);
    const aboveBar = smoke(t, `<style>
      html, body { margin: 0; padding: 0; height: 100%; }
      #game { display: block; width: 100%; height: 100%; }
      .controls { position: fixed; left: 0; right: 0; bottom: 0; display: flex; justify-content: center; padding: 12px 0; }
      #btn { width: 200px; height: 52px; border: 0; }
    </style><canvas id="game"></canvas><div class="controls"><button id="btn">下一步</button></div>${script}`, { frames: 20, width: 360, height: 600, watch: ['完成 2 / 3'], expect: ['完成 1 / 3'], clicks: [{ frame: 6, x: 180, y: 510 }] });
    assert.equal(aboveBar.ok, true, JSON.stringify(aboveBar));
    assert.equal(aboveBar.observed['完成 2 / 3'].count, 0);
});

test('full smoke package validates inputs and serializes a working Node preset', async t => {
    mkdirSync(join(process.cwd(), 'work'), { recursive: true });
    const directory = mkdtempSync(join(process.cwd(), 'work', 'smoke-package-'));
    t.after(() => rmSync(directory, { recursive: true, force: true }));
    const posix = path => path.replaceAll('\\', '/').replace(/^[A-Za-z]:/, '');
    const entry = join(directory, 'index.html');
    writeFileSync(entry, '<canvas></canvas><script>requestAnimationFrame(()=>console.log("PASSED"))</script>');
    const writes = new Map(), calls = [], completions = [];
    let lastNodeOutput = '';
    const sandbox = { exports: {}, console: { error() {} }, getArtifactPath: () => posix(directory), complete: value => completions.push(value),
        Tools: { Files: {
            write: async (path, content) => { writes.set(path, content); return { successful: true }; },
            read: async options => {
                const target = typeof options === 'string' ? options : options.path;
                const content = target.endsWith('/stdout') ? lastNodeOutput : '';
                return { path: target, content, size: content.length, env: 'linux' };
            },
        },
            System: { terminal: { create: async () => ({ sessionId: 'fixture' }), exec: async (_id, command) => {
                calls.push(command);
                let output = 'OK';
                if (command.includes('node  $HOME/.code_runner/node/temp_script_node_')) {
                    const script = [...writes].find(([path]) => path.includes('temp_script_node_'))?.[1];
                    assert.ok(script);
                    output = '';
                    vm.runInNewContext(script, { require, console: { log: value => { output += value; } } });
                    lastNodeOutput = output;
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

test('RGBA8 writes are observed, unknown APIs caught by page code still limit coverage', t => {
    const r = smoke(t, `<canvas id="c"></canvas><script>
        const ctx = document.getElementById('c').getContext('2d');
        const a = ctx.createImageData(2,3);
        a.data[0] = 300;
        const b = ctx.createImageData(a);
        const data = new Uint8ClampedArray(24);
        const c = new ImageData(data, 2);
        if (a.data[0]!==255 || a.data.length!==24 || b.data[0]!==0 ||
            c.data!==data || c.height!==3 || !(a instanceof ImageData)) throw Error('buffer');
        ctx.putImageData(a,0,0,0,0,2,2);
        ctx.putImageData(a,0,0,100,100,1,1);
    </script>`, { frames: 2, checks: [{kind:'canvasOp', op:'putImageData', minCount:1, frame:0}] });
    assert.equal(r.ok, true, JSON.stringify(r));
    assert.equal(r.canvasOps.putImageData,1);
    assert.equal(r.assessment.outcome,'checked');
    assert.equal(r.logFile.path, r.logPath);
    assert.equal(r.logFile.environment,'linux');
    for(const [canvasStub,expr] of [['minimal','ctx.createImageData(1,1)'],['full','ctx.getImageData(0,0,1,1)'],['full','ctx.madeUp()']]){
        const failure=smoke(t, `<canvas></canvas><script>const ctx=document.querySelector('canvas').getContext('2d');
          try{`+expr+`}catch(e){} console.log('finished')</script>`, {canvasStub,expect:['finished']});
        assert.equal(failure.ok,false);
        assert.equal(failure.assessment.outcome,'incomplete');
        assert.equal(failure.unsupported.length,1);
    }
    for (const args of ['0,1','2.5,1','new Uint8ClampedArray(5),1','999999,999999']) {
        const result = smoke(t, '<script>new ImageData('+args+')</script>');
        assert.equal(result.ok,false);
    }
});

test('scheduled checks read the connected DOM at the specified frame only', t => {
    const html=`<h1>Static</h1><button id="b">A<b>B</b>C</button><script>
      const b=document.getElementById('b');
      b.append('D');
      b.onclick=()=>Promise.resolve().then(()=>b.setAttribute('data-active','yes'));
    </script>`;
    const result=smoke(t,html,{frames:3, clicks:[{selector:'#b',frame:1}], checks:[
        {frame:0,kind:'text',selector:'h1',equals:'Static'},
        {frame:0,kind:'text',selector:'#b',equals:'ABCD'},
        {frame:1,kind:'attribute',selector:'#b',name:'data-active',equals:'yes'},
    ],watch:['Static']});
    assert.equal(result.ok,true,JSON.stringify(result));
    assert.equal(result.observed.Static.count,0);
    assert.equal(result.assessment.requiredCount,3);
    assert.equal(smoke(t,html,{checks:[{frame:0,kind:'text',selector:'h1',equals:'Other'}]}).ok,false);
});

test('no click on blank canvas space or detached IDs, no commented or inert scripts', t => {
    const r=smoke(t,`<!-- <script>console.log('GHOST')</script> --><template><script>console.log("GHOST")</script></template>
        <canvas style="width:32px;height:32px"></canvas><div><button id="b">x</button></div><script>
        document.querySelector('canvas').onclick=()=>console.log('GHOST');
        const div=document.querySelector('div'); div.remove();
        if(document.getElementById('b')||document.querySelector('#b'))throw Error('stale');
        document.body.appendChild(div);
        if(!document.getElementById('b'))throw Error('not reattached');
        console.log('LIVE');
        </script>`,{clicks:[{x:330,y:720}],watch:['GHOST'],expect:['LIVE']});
    assert.equal(r.ok,true,JSON.stringify(r));
    assert.equal(r.observed.GHOST.count,0);
    assert.equal(smoke(t,`<button id="b">x</button><script>document.getElementById('b').remove()</script>`,{clicks:[{selector:'#b'}]}).ok,false);
});

test('cancel within RAF suppresses a later callback and new work waits one frame', t => {
    const r=smoke(t,`<script>
      requestAnimationFrame(()=>{cancelAnimationFrame(b);requestAnimationFrame(()=>console.log('NEXT'))});
      const b=requestAnimationFrame(()=>console.log('LATE'));
    </script>`,{frames:2,watch:['LATE'],expect:['NEXT']});
    assert.equal(r.observed.LATE.count,0);
    assert.equal(r.observed.NEXT.firstFrame,1);
});

test('widget bridge uses one activation, respects page keys and remeasures after reparenting', async () => {
    const file = '../../apps/android/src/main/java/com/kiyori/feature/chat/components/visual/VisualWidgetRuntime.kt';
    const bootstrap = readFileSync(new URL(file, import.meta.url), 'utf8')
        .split('<script>')[1].split('</script>')[0].replace('$encoded', 'bnVsbA==');
    const events = {}, queue = [], sent = [], calls = [];
    let vertical = false, focus, resize;
    const group = { querySelectorAll: () => tabs, getAttribute: () => vertical ? 'vertical' : 'horizontal' };
    const tabs = ['one', 'two', 'disabled', 'nested', 'hidden'].map(name => {
        const attrs = {};
        const tab = {
            disabled: name === 'disabled', hidden: name === 'hidden', classList: { toggle() {} },
            closest: selector => selector === '[role=tablist]' ? (name === 'nested' ? {} : group) :
                selector === '[role=tab]' ? tab : null,
            getAttribute: key => attrs[key], setAttribute: (key, value) => attrs[key] = value,
            focus: () => { focus = name; },
            click: () => { calls.push(name); events.click({ target: tab }); }
        };
        return tab;
    });
    const listen = (name, handler) => { events[name] = handler; };
    const window = { addEventListener: listen, VisualEvents: { postMessage: message => sent.push(message) } };
    const document = { addEventListener: listen, body: { getBoundingClientRect: () => ({ height: 360 }) } };
    vm.runInNewContext(bootstrap, { document, window, TextDecoder, atob,
        ResizeObserver: class { constructor(fn) { resize = fn; } observe() {} },
        requestAnimationFrame: fn => queue.push(fn) });
    events.DOMContentLoaded();
    const drain = () => { while (queue.length) queue.shift()(); };
    drain();
    resize();
    drain();
    events['kiyori:measure']();
    events['kiyori:measure']();
    drain();
    assert.deepEqual(sent, ['h:360', 'h:360']);
    const key = (target, key, options = {}) => events.keydown({ target, key,
        preventDefault() { this.defaultPrevented = true; }, ...options });
    for (const option of ['defaultPrevented', 'ctrlKey', 'shiftKey', 'isComposing']) key(tabs[0], 'ArrowRight', { [option]: true });
    key(tabs[0], 'ArrowDown');
    key(tabs[0], 'ArrowRight');
    assert.deepEqual(calls, ['two']);
    assert.equal(focus, 'two');
    assert.equal(tabs[1].getAttribute('aria-selected'), 'true');
    assert.equal(tabs[0].tabIndex, -1);
    vertical = true;
    key(tabs[1], 'ArrowDown');
    key(tabs[0], 'End');
    key(tabs[1], 'Home');
    assert.deepEqual(calls, ['two', 'one', 'two', 'one']);
    await window.openai.setWidgetState({ tab: 'one' });
    await assert.rejects(window.openai.setWidgetState('x'.repeat(16383)), /Invalid widget state/);
    window.VisualEvents.postMessage = () => { throw Error('bridge unavailable'); };
    await assert.rejects(window.openai.setWidgetState({ tab: 'two' }), /bridge unavailable/);
    assert.equal(window.openai.widgetState.tab, 'one');
});

const mathWidget = readFileSync(new URL('./fixtures/math-viz-widget.html', import.meta.url), 'utf8');

test('math widget completes progressive writes and all four panels on one version', t => {
    const outcome = smoke(t, mathWidget, { frames: 420, clicks: [
        { frame: 110, selector: '#mwZoom' }, { frame: 112, selector: '#mwUndo' },
        { frame: 120, selector: '#tabChaos' }, { frame: 145, selector: '#mwPlay' },
        { frame: 146, selector: '#mwStep' }, { frame: 148, selector: '#mwPlay' },
        { frame: 150, selector: '#tabFourier' }, { frame: 190, selector: '#tabPrime' },
    ], checks: [
        { frame: 0, kind: 'text', selector: '#mwTitle', equals: '数学的四种面孔' },
        { frame: 100, kind: 'canvasOp', op: 'putImageData', minCount: 3 },
        { frame: 100, kind: 'text', selector: '#mwStatus', equals: '绘制完成' },
        { frame: 111, kind: 'text', selector: '#mwBadge', equals: '×2.3' },
        { frame: 113, kind: 'text', selector: '#mwBadge', equals: '×1.0' },
        { frame: 130, kind: 'attribute', selector: '#tabChaos', name: 'aria-selected', equals: 'true' },
        { frame: 147, kind: 'text', selector: '#mwStatus', equals: '已暂停' },
        { frame: 160, kind: 'attribute', selector: '#mwCv', name: 'aria-label', equals: '方波逼近' },
        { frame: 191, kind: 'attribute', selector: '#tabPrime', name: 'aria-selected', equals: 'true' },
        { frame: 419, kind: 'text', selector: '#mwStatus', equals: '绘制完成' },
    ] });
    assert.equal(outcome.assessment.outcome, 'checked', JSON.stringify(outcome));
});

test('math widget restores slider, handles rejected saves and exposes drawing failures', t => {
    const bridge = '<script>window.openai={widgetState:{tab:"fourier",fourierN:17},setWidgetState:async()=>{throw Error("offline")}}</script>';
    const outcome = smoke(t, mathWidget.replace('<script>', bridge+'<script>'), { frames: 5,
        clicks: [{ selector: '#tabChaos', frame: 2 }],
        checks: [
            { frame: 0, kind: 'text', selector: '#mwNVal', equals: '17' },
            { frame: 0, kind: 'attribute', selector: '#tabFourier', name: 'aria-selected', equals: 'true' },
            { frame: 3, kind: 'text', selector: '#mwSave', equals: '本次设置未保存' },
        ] });
    assert.equal(outcome.ok, true, JSON.stringify(outcome));
    const minimal = smoke(t, mathWidget, { frames: 5, canvasStub: 'minimal', watch: ['绘制失败'] });
    assert.equal(minimal.assessment.outcome, 'incomplete');
    assert.ok(minimal.observed['绘制失败'].count > 0);
});

test('smoke evidence follows source dependencies, viewport and plan rather than temporary paths', t => {
    const html = '<script src="app.js"></script>';
    const run = (code, width = 390) => smoke(t, html, { width, frames: 2 }, {'app.js': code}).evidence;
    const first = run('void 0');
    assert.deepEqual(first, run('void 0'));
    assert.equal(first.entrySha256, run('void 1').entrySha256);
    assert.notEqual(first.sourceSha256, run('void 1').sourceSha256);
    assert.notEqual(first.planSha256, run('void 0', 240).planSha256);
    assert.equal(first.visualVerification, 'pending');
});

test('large reports preserve check failures and readable evidence in the log', t => {
    const r = smoke(t, '<canvas></canvas><script>const c=document.querySelector("canvas").getContext("2d");' +
        'for(let i=0;i<200;i++) c.fillText(i+"数".repeat(200),0,0)</script>',
        { frames: 2, expect: ['missing'] });
    assert.equal(r.detailsTruncated, true);
    assert.equal(r.assessment.outcome, 'assertion_failed');
    assert.ok(Buffer.byteLength(JSON.stringify(r)) < 30000);
    assert.ok(JSON.stringify(r).length < 22000);
    const log = JSON.parse(readFileSync(r.logFile.path));
    assert.equal(log.renderedText.length, 200);
    assert.deepEqual(log.evidence, r.evidence);
    assert.deepEqual(log.assessment, r.assessment);
});

test('math widget cancellations never zoom and a completed drawing has no queued work', t => {
    const instrumented = mathWidget.replace('syncUI();\nrestart(enter);', `
        syncUI();
        restart(enter);
        const send = (type,x) => cvs.dispatchEvent(new PointerEvent(type,{pointerId:1,button:0,clientX:x,clientY:20}));
        send('pointerdown',20); send('pointercancel',20); send('pointerup',20);
        send('pointerdown',20); send('pointermove',50); send('pointerup',20);
        if(fractal.canUndo()) throw Error('unexpected zoom');
        setTimeout(()=>console.log('fractal idle='+String(complete() && raf === null)),1700);
        setTimeout(()=>console.log('prime idle='+String(complete() && raf === null)),5400);
    `);
    const result = smoke(t, instrumented, {width:240, height:760, frames:360,
        clicks:[{selector:'#tabPrime',frame:120}], expect:['fractal idle=true','prime idle=true']});
    assert.equal(result.ok,true,JSON.stringify(result));
});

test('math widget fixed-time trajectories, harmonic table and spiral are reproducible', () => {
    // Extract the actual fixture closures. Replace only the drawing pass when checking the pendulum.
    const section = (from, to) => {
        const start = mathWidget.indexOf(from), end = mathWidget.indexOf(to, start);
        assert.ok(start >= 0 && end > start);
        return mathWidget.slice(start, end);
    };
    const integrator = section('var NP =', '  function draw(){') +
        section('  function tick(dt, ts){\n    if (!pend.length)', '    draw();') + '}\n';
    const pendulum = vm.runInNewContext(integrator + `
        (fps => {
            init();
            for(let frame=0; frame<fps*2; frame++) tick(1/fps);
            let reference=[2.4,2.4,0,0];
            for(let i=0;i<1920;i++) reference=rk4(reference,1/960);
            const error = Math.max(...pend[0].s.map((x,i)=>Math.abs(x-reference[i])));
            const energy = ([a,b,u,v]) => u*u + 0.5*v*v + u*v*Math.cos(a-b) - G*(2*Math.cos(a)+Math.cos(b));
            return { steps, error, energyDrift: Math.abs(energy(pend[0].s)-energy([2.4,2.4,0,0])), pend };
        })
    `, { SERIES:['red'], document:{getElementById:()=>({})} });
    const result = pendulum(60);
    assert.equal(result.steps, 960);
    assert.ok(result.error < 1e-5, String(result.error));
    assert.ok(result.energyDrift < 1e-5, String(result.energyDrift));
    for (const fps of [30,120]) assert.deepEqual(pendulum(fps), result);
    const table = vm.runInNewContext('let N;' + section('var period =', '  function enter(){') +
        'n=>{setN(n); return period}');
    for (const n of [3,9,20]) {
        const period = table(n);
        assert.equal(period[0],0);
        for (let i=0; i<512; i++) assert.ok(Math.abs(period[i]+period[i+512]) < 1e-12);
        const peak = Array.from({length:n},(_,k)=>4*(-1)**k/(Math.PI*(2*k+1))).reduce((a,b)=>a+b,0);
        assert.ok(Math.abs(period[256]-peak) < 1e-12);
    }
    const cells = vm.runInNewContext('var n,cells;' + section('function build(nn)', '  function reset(){') +
        'build(141);cells');
    assert.equal(cells.length,19881);
    assert.equal(cells.filter(c=>c.p).length,2248);
    assert.equal(new Set(cells.map(c=>c.x+','+c.y)).size,19881);
    assert.ok(cells.every(c=>Math.min(c.x,c.y)>=0 && Math.max(c.x,c.y)<141));
});
