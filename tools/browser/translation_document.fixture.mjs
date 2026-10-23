import assert from 'node:assert/strict';
import vm from 'node:vm';

let input = '';
for await (const chunk of process.stdin) input += chunk;
const scripts = JSON.parse(input);
function page(entries) {
  const observers = [], records = [], listeners = new Map();
  function node(entry) {
    let data = entry.text;
    const item = {isConnected: true, parentElement: {
      closest: () => entry.excluded || false, getClientRects: () => entry.hidden ? [] : [{}],
    }};
    Object.defineProperty(item, 'data', {get: () => data, set: value => { data = value; records.push({type: 'characterData', target: item}); }});
    return item;
  }
  const nodes = entries.map(node);
  const sandbox = {window: {
    addEventListener: (type, fn) => listeners.set(type, fn),
    removeEventListener: (type, fn) => { if (listeners.get(type) === fn) listeners.delete(type); },
  }, MutationObserver: class {
    constructor(callback) { this.callback = callback; observers.push(this); }
    observe() { this.active = true; }
    disconnect() { this.active = false; }
  }, NodeFilter: {SHOW_TEXT: 4}, getComputedStyle: () => ({display: 'block', visibility: 'visible'})};
  sandbox.document = {body: {}, documentElement: {}, createTreeWalker: () => {
    const connected = nodes.filter(n => n.isConnected);
    let index = -1;
    return {nextNode() { index++; return index < connected.length; }, get currentNode() { return connected[index]; }};
  }};
  const context = vm.createContext(sandbox);
  return {nodes, sandbox, listeners, run: script => vm.runInContext(script, context),
    append(entry) { const item = node(entry); nodes.push(item); records.push({type: 'childList', target: sandbox.document.body}); return item; },
    flush() { const batch = records.splice(0); observers.filter(o => o.active).forEach(o => o.callback(batch)); },
    attributes() { records.push({type: 'attributes', target: sandbox.document.body}); },
  };
}

const p = page([{text: 'hello'}, {text: 'world'}, {text: 'password', excluded: true}, {text: 'invisible', hidden: true}, {text: '123 !'}, {text: '\ue600\uf101\u200b'}]);
assert.equal(p.run(scripts.capture).texts.length, 2);
assert.equal(p.run(scripts.apply), 2);
assert.equal(p.nodes[0].data, '<img src=x onerror=alert(1)>');
assert.equal(p.nodes[1].data, '世界');
assert.equal(p.nodes[2].data, 'password');
assert.equal(p.run(scripts.capture).texts.length, 0);
p.nodes[1].data = 'updated by website';
const updated = p.run(scripts.capture);
assert.equal(updated.texts.length, 1);
assert.equal(updated.texts[0].text, 'updated by website');
assert.equal(p.run(scripts.restore), true);
assert.equal(p.nodes[0].data, 'hello');
assert.equal(p.nodes[1].data, 'updated by website');
assert.equal(p.run(scripts.restore), false);

const q = page([{text: 'hello'}, {text: 'world'}]);
q.run(scripts.capture);
q.nodes[1].data = 'new content';
assert.equal(q.run(scripts.apply), 1);
assert.equal(q.nodes[1].data, 'new content');
assert.equal(q.run(scripts.capture).texts.length, 1);

const r = page([{text: 'hello'}]);
r.run(scripts.capture);
assert.equal(r.run(scripts.staleApply), -1);
assert.equal(r.nodes[0].data, 'hello');
r.run(scripts.discard);
assert.equal(r.run(scripts.capture).texts.length, 1);
delete r.sandbox.window.__kiyoriPageTranslationV1;
assert.equal(r.run(scripts.apply), -1);

const partial = page([{text: 'hello'}, {text: 'world'}]);
partial.run(scripts.capture);
assert.equal(partial.run(scripts.partialApply), 1);
assert.equal(partial.nodes[0].data, 'first');
assert.equal(partial.nodes[1].data, 'world');
assert.equal(partial.run(scripts.secondApply), 1);
assert.equal(partial.nodes[1].data, 'second');
partial.run(scripts.restore);
assert.deepEqual(partial.nodes.map(n => n.data), ['hello', 'world']);

const large = page(Array.from({length: 801}, () => ({text: 'hello'})));
const bounded = large.run(scripts.capture);
assert.equal(bounded.texts.length, 800);
assert.equal(bounded.more, true);
large.run(scripts.discard);
assert.equal(large.run(scripts.capture).texts.length, 800, 'cancelled nodes do not consume the lifetime budget twice');

const dynamic = page([{text: 'hello'}, {text: 'world'}]);
dynamic.run(scripts.capture);
dynamic.run(scripts.poll);
dynamic.run(scripts.apply);
dynamic.flush();
assert.equal(dynamic.run(scripts.poll).dirty, false, 'our translation must not reschedule itself');
dynamic.run(scripts.pause);
dynamic.flush();
assert.deepEqual(dynamic.nodes.map(n => n.data), ['hello', 'world']);
assert.equal(dynamic.run(scripts.apply), -1, 'late results cannot apply in original mode');
const fresh = dynamic.append({text: 'new paragraph'});
dynamic.flush();
assert.equal(dynamic.run(scripts.poll).dirty, true);
assert.equal(dynamic.run(scripts.capture).texts.length, 0, 'original mode must not collect new text');
dynamic.run(scripts.resume);
assert.equal(dynamic.nodes[1].data, '世界', 'resume uses the existing translated node');
const added = dynamic.run(scripts.capture);
assert.equal(added.texts.length, 1);
assert.equal(added.texts[0].text, 'new paragraph');
dynamic.run(scripts.applyNew);
assert.equal(fresh.data, '新段落');
dynamic.flush(); dynamic.run(scripts.poll);
dynamic.nodes[0].data = 'website update';
dynamic.flush();
assert.equal(dynamic.run(scripts.poll).dirty, true);
assert.equal(dynamic.run(scripts.capture).texts[0].text, 'website update');
dynamic.run(scripts.pause); dynamic.run(scripts.resume);
assert.equal(dynamic.nodes[0].data, 'website update', 'cached old translation cannot overwrite site changes');
dynamic.listeners.get('touchstart')({touches: [{clientX: 20, clientY: 100}]});
dynamic.listeners.get('touchmove')({touches: [{clientX: 22, clientY: 50}]});
assert.equal(dynamic.run(scripts.poll).scroll, 1);
dynamic.listeners.get('touchmove')({touches: [{clientX: 80, clientY: 49}]});
assert.equal(dynamic.run(scripts.poll).scroll, 1, 'horizontal gesture does not collapse the bar');
dynamic.run(scripts.restore);
assert.equal(dynamic.listeners.size, 0, 'all document listeners are released');
assert.equal(fresh.data, 'new paragraph');

const revealEntry = {text: 'revealed later', hidden: true};
const reveal = page([revealEntry]);
assert.equal(reveal.run(scripts.capture).texts.length, 0);
reveal.run(scripts.poll);
revealEntry.hidden = false; reveal.attributes(); reveal.flush();
assert.equal(reveal.run(scripts.poll).dirty, true);
assert.equal(reveal.run(scripts.capture).texts.length, 1);

const recycled = page([{text: 'hello'}, {text: 'world'}]);
recycled.run(scripts.capture); recycled.run(scripts.apply);
recycled.nodes[0].isConnected = false;
assert.equal(recycled.run(scripts.capture).texts.length, 0);
assert.equal(recycled.nodes[0].data, 'hello', 'detached nodes must not retain translation after pruning');
recycled.nodes[0].isConnected = true;
assert.equal(recycled.run(scripts.capture).texts[0].text, 'hello', 'reinserted node keeps original cache key');
recycled.nodes[1].isConnected = false;
recycled.run(scripts.restore);
assert.equal(recycled.nodes[1].data, 'world', 'close also restores nodes held off-document by a website');
const offlineUpdate = page([{text: 'hello'}]);
offlineUpdate.run(scripts.capture); offlineUpdate.run(scripts.apply);
offlineUpdate.nodes[0].isConnected = false; offlineUpdate.nodes[0].data = 'offline website update';
offlineUpdate.run(scripts.restore);
assert.equal(offlineUpdate.nodes[0].data, 'offline website update', 'never overwrite a website update to a detached node');
console.log('translation DOM lifecycle passed');
