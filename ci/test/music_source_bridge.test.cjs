const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const bridge = fs.readFileSync(path.resolve(__dirname, '../../apps/android/src/main/assets/music/lx_bridge.js'), 'utf8');
function runtime() {
  const context = vm.createContext({ NativeInterface: { secret: true } });
  const run = code => vm.runInContext(code, context, { timeout: 1000 });
  run(bridge);
  return { run, poll: () => JSON.parse(run('__musicPoll()')) };
}
test('removes native host and does not expose Node or process APIs', () => {
  const { run } = runtime();
  assert.equal(run('typeof NativeInterface'), 'undefined');
  assert.equal(run('typeof require'), 'undefined');
  assert.equal(run('typeof process'), 'undefined');
});
test('forwards callback status body and cancellation without stale requests', () => {
  const { run, poll } = runtime();
  run(`globalThis.calls=[];
    const cancel=lx.request('https://example.org/canceled',{},()=>calls.push('bad')); cancel();
    lx.request('https://example.org/song',{},(error,response,body)=>calls.push([error,response.statusCode,body]));`);
  const state = poll();
  assert.equal(state.requests.length, 1);
  run(`__musicReply(${state.requests[0].id},{statusCode:403,body:'denied'},'')`);
  assert.deepEqual(JSON.parse(run('JSON.stringify(calls)')), [[null, 403, 'denied']]);
  assert.equal(poll().requests.length, 0);
});
test('async source request resolves through explicit host replies', async () => {
  const { run, poll } = runtime();
  run(`lx.send(lx.EVENT_NAMES.inited,{status:true,sources:{wy:{actions:['musicUrl'],qualitys:['128k']}}});
    lx.on(lx.EVENT_NAMES.request,()=>new Promise((resolve,reject)=>lx.request('https://example.org/url',{},(err,r,b)=>err?reject(err):resolve(b.url))));
    __musicAction({action:'musicUrl',source:'wy',info:{type:'128k'}});`);
  await new Promise(resolve => setImmediate(resolve));
  const state = poll();
  assert.equal(state.initialized.status, true);
  run(`__musicReply(${state.requests[0].id},{statusCode:200,body:{url:'https://example.org/song.mp3'}},'')`);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(poll().result.value, 'https://example.org/song.mp3');
});
test('source failures are sanitized and request allocation is bounded', async () => {
  const { run, poll } = runtime();
  run(`lx.send('inited',{status:true}); lx.on('request',()=>Promise.reject(Error('private credential'))); __musicAction({});`);
  await new Promise(resolve => setImmediate(resolve));
  assert.ok(poll().failure);
  assert.doesNotMatch(poll().failure, /private credential/);
  assert.throws(() => run(`for(let i=0;i<9;i++)lx.request('https://example.org',{},()=>{});`), /Request limit/);
});
test('timer cancellation and capacity preserve bounded polling', () => {
  const { run, poll } = runtime();
  run('globalThis.called=false; const id=setTimeout(()=>called=true,0); clearTimeout(id);');
  poll(); assert.equal(run('called'), false);
  assert.throws(() => run('for(let i=0;i<65;i++)setTimeout(()=>{},100000);'), /Timer limit/);
});
