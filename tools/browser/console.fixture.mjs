import assert from 'node:assert/strict';
import vm from 'node:vm';

let input = '';
for await (const part of process.stdin) input += part;
const cases = JSON.parse(input);
const messages = [];
const context = vm.createContext({document: {title: 'Fixture page'}, console: {log: (...args) => messages.push(args)}});
vm.runInContext('window = globalThis', context);
// 模拟严格 CSP：生产包装不得依赖动态 eval/Function 编译用户文本。
vm.runInContext("eval = Function = () => { throw new Error('unsafe-eval blocked'); }", context);
const evaluate = script => vm.runInContext(script, context, {timeout: 1000});
const poll = item => JSON.parse(JSON.stringify(evaluate(item.poll)));
const flush = () => new Promise(resolve => setImmediate(resolve));
const results = [];
for (const [index, item] of cases.entries()) {
  assert.equal(evaluate(item.start), true);
  await flush();
  if (index === 14) {
    assert.equal(poll(item).status, 'pending');
    evaluate(item.release);
    evaluate("window.finish('late result')");
    await flush();
    assert.equal(poll(item).status, 'missing');
    assert.equal(evaluate(`Object.hasOwn(window, ${JSON.stringify(item.key)})`), false);
    continue;
  }
  const result = poll(item);
  assert.equal(result.status, 'done');
  results[index] = result;
  evaluate(item.release);
  assert.equal(poll(item).status, 'missing');
}
assert.equal(results[0].text, '"Fixture page"');
assert.match(results[1].text, /"answer": 42/);
assert.equal(results[2].text, '1');
assert.equal(messages.length, 1);
assert.equal(results[3].text, 'undefined');
assert.equal(results[3].type, 'undefined');
assert.equal(results[4].text, 'null');
assert.equal(results[4].type, 'null');
assert.equal(results[5].text, '9007199254740993n');
assert.match(results[6].text, /Circular/);
assert.match(results[7].text, /Getter/);
assert.equal(results[7].ok, true);
assert.match(results[8].text, /输出已截断/);
assert.ok(results[8].text.length <= 12032);
assert.equal(results[9].ok, false);
assert.match(results[9].text, /rejected fixture/);
assert.equal(results[10].ok, false);
assert.match(results[10].text, /sync fixture/);
assert.equal(results[11].ok, true);
assert.match(results[11].text, /error value/);
assert.equal(results[12].text, '"Fixture page"');
assert.match(results[13].text, /输出已截断/);
assert.equal(results[15].text, '2');
assert.equal(results[16].text, 'Map {"answer" => 42}');
assert.equal(results[17].text, 'Set {1, 2, 3}');
assert.equal(results[18].text, '2026-11-09T00:00:00.000Z');
const navigated = vm.createContext({window: {}});
assert.equal(JSON.parse(JSON.stringify(vm.runInContext(cases[0].poll, navigated))).status, 'missing');
assert.throws(() => evaluate(cases[0].start.replace('document.title', 'const = invalid')), {name: 'SyntaxError'});
console.log('console execution passed: values, promises, errors, bounds, CSP, exactly-once, release and navigation');
