import assert from 'node:assert/strict';
import test from 'node:test';
import { executionHost } from './host_runtime_support.mjs';

test('Android execution loader resolves dotted TypeScript output, nested relatives, JSON and directory modules', async () => {
  const host = executionHost({
    'dist/ui/configuration.ui.js': 'exports.value = require("../shared/model.v2").name;',
    'dist/shared/model.v2.js': 'exports.name = require("../data/settings.ui").name;',
    'dist/data/settings.ui.json': '{"name":"configured"}',
    'dist/ui/group.ui/index.js': 'exports.value = "directory";',
  });
  const response = await host.execute('exports.run = () => [require("./configuration.ui").value, require("./group.ui").value];',
    'run', {}, 'dist/ui/index.ui.js');
  assert.equal(response.success, true, JSON.stringify(response));
  assert.deepEqual(response.result, ['configured', 'directory']);
});

test('Android loader honors exact resources and explicit extensions without silently trying another file', async () => {
  const host = executionHost({
    'dist/module.ui': 'exports.value = "exact";',
    'dist/module.ui.js': 'throw new Error("wrong module");',
    'dist/invalid.json': '{broken',
    'dist/invalid.json.js': 'exports.value = "must not load";',
  });
  const response = await host.execute('exports.run = () => require("./module.ui").value;');
  assert.equal(response.result, 'exact');
  const invalid = await host.execute('exports.run = () => require("./invalid.json");');
  assert.equal(invalid.success, false);
  assert.equal(host.reads.some(read => read.path === 'dist/invalid.json.js'), false);
  const missing = await host.execute('exports.run = () => require("./missing.ui");');
  assert.equal(missing.success, false);
  assert.match(missing.result.message, /Cannot resolve module "\.\/missing.ui"/);
});

test('resolved dotted modules share cache identity and execution failures do not read directory candidates', async () => {
  const host = executionHost({
    'dist/value.ui.js': 'globalThis.fixtureLoads = (globalThis.fixtureLoads || 0) + 1; exports.value = globalThis.fixtureLoads;',
    'dist/broken.ui.js': 'throw new Error("MODULE_EXECUTION_FAILED");',
    'dist/broken.ui/index.js': 'exports.value = "must not load";',
  });
  const cached = await host.execute('exports.run = () => [require("./value.ui").value, require("./value.ui.js").value];');
  assert.equal(cached.success, true, JSON.stringify(cached));
  assert.deepEqual(cached.result, [1, 1]);
  const broken = await host.execute('exports.run = () => require("./broken.ui");');
  assert.equal(broken.success, false);
  assert.match(broken.result.message, /MODULE_EXECUTION_FAILED/);
  assert.equal(host.reads.some(read => read.path === 'dist/broken.ui/index.js'), false);
});
