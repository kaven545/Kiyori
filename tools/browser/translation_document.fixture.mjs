import assert from 'node:assert/strict';
import vm from 'node:vm';

let input = '';
for await (const chunk of process.stdin) input += chunk;
const scripts = JSON.parse(input);
function page(entries) {
  const nodes = entries.map(entry => ({data: entry.text, isConnected: true, parentElement: {
    closest: () => entry.excluded || false,
    getClientRects: () => entry.hidden ? [] : [{}],
  }}));
  const sandbox = {window: {}, NodeFilter: {SHOW_TEXT: 4}, getComputedStyle: () => ({display: 'block', visibility: 'visible'})};
  sandbox.document = {body: {}, createTreeWalker: () => {
    let index = -1;
    return {nextNode() { index++; return index < nodes.length; }, get currentNode() { return nodes[index]; }};
  }};
  const context = vm.createContext(sandbox);
  return {nodes, sandbox, run: script => vm.runInContext(script, context)};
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
console.log('translation DOM lifecycle passed');
