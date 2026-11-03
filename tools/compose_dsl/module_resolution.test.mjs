import assert from 'node:assert/strict';
import test from 'node:test';
import { executionHost, nodes, packageModules } from './host_runtime_support.mjs';

const status = {
  toolpkg_id: 'openai_web_search', tool_name: 'search', local_valid: true,
  provider_contract: 'RESPONSES_HOSTED_OFFICIAL', endpoint_host: 'api.example.org', model: 'fixture', mode: 'live',
  reasoning_effort: null, context_size: null, return_token_budget: null, max_output_tokens: null,
  queue_timeout_seconds: 30, timeout_seconds: 90, max_concurrent_requests: 1, requests_per_minute: null,
  header_names: [], api_key_configured: true, api_key_revision: null, auth_scheme_present: true,
  auth_scheme_kind: 'bearer', chat_provider_independent: true,
  readiness: Object.fromEntries(['provider_contract', 'endpoint', 'model', 'credential', 'auth', 'extra_headers',
    'search_options', 'admission', 'compatibility'].map(key => [key, { state: 'ready', error_code: null, message: null }])),
  compatibility: { required: false, state: 'not_required', tested_at_epoch_millis: null, response_id: null,
    evidence_mode: null, schema_revision: null, error_code: null, http_status: null, message: null,
    provider_error_type: null, provider_error_code: null, provider_request_id: null },
};

function searchHost(service) {
  const read = packageModules('openai_web_search');
  const host = executionHost({ 'dist/ui/configuration.ui.js': read('dist/ui/configuration.ui.js'),
    'dist/shared.js': read('dist/shared.js') }, { ToolPkg: { services: { openAIWebSearch: service } } });
  return { ...host, start: state => host.render(read('dist/ui/index.ui.js'), 'dist/ui/index.ui.js', { state }) };
}

function button(response, label) {
  assert.equal(response.success, true, JSON.stringify(response));
  const found = nodes(response.result.tree).find(node => ['Button', 'TextButton', 'FilterChip'].includes(node.type) &&
    (node.props.text === label || nodes(node).some(child => child.type === 'Text' && child.props.text === label)));
  assert.ok(found, label);
  return found.props.onClick;
}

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

test('real search module and configuration render through Android execution and Compose bridges', async () => {
  const read = packageModules('openai_web_search');
  const host = executionHost({
    'dist/ui/configuration.ui.js': read('dist/ui/configuration.ui.js'),
    'dist/shared.js': read('dist/shared.js'),
  }, { ToolPkg: { services: { openAIWebSearch: {} } } });
  const source = read('dist/ui/index.ui.js');
  const query = await host.render(source, 'dist/ui/index.ui.js');
  assert.equal(query.success, true, JSON.stringify(query));
  assert.ok(nodes(query.result.tree).some(node => node.type === 'TextField' && node.props.label === '想查什么？'));
  const advanced = await host.render(source, 'dist/ui/index.ui.js', { state: { advancedSearch: true } });
  assert.equal(advanced.success, true, JSON.stringify(advanced));
  const controls = nodes(advanced.result.tree).filter(node => ['FilterChip', 'Button', 'TextButton', 'TextField'].includes(node.type));
  assert.ok(controls.length >= 12);
  controls.forEach(node => assert.equal(node.props.shape?.cornerRadius, 12, node.type));
  const settings = await host.render(source, 'dist/ui/index.ui.js', { state: { workbenchTab: 1 } });
  assert.equal(settings.success, true, JSON.stringify(settings));
  assert.ok(nodes(settings.result.tree).some(node => node.type === 'Text' && /配置|设置/.test(node.props.text)));
  nodes(settings.result.tree).filter(node => ['FilterChip', 'Button', 'TextButton', 'TextField'].includes(node.type))
    .forEach(node => assert.equal(node.props.shape?.cornerRadius, 12, node.type));
  assert.ok(host.reads.some(read => read.path === 'dist/ui/configuration.ui.js'));
  assert.ok(host.reads.some(read => read.path === 'dist/shared.js'));
});

test('connection details preserve credential revision and all authentication presence states', async () => {
  for (const [present, label] of [[true, '是'], [false, '否'], [null, '未报告']]) {
    const host = searchHost({});
    const rendered = await host.start({ workbenchTab: 1, configurationDetails: true,
      status: { ...status, api_key_revision: 'fixture-revision', auth_scheme_present: present } });
    assert.equal(rendered.success, true, JSON.stringify(rendered));
    const texts = nodes(rendered.result.tree).filter(node => node.type === 'Text').map(node => node.props.text);
    for (const text of ['密钥配置版本', 'fixture-revision', '认证方案已配置', label]) assert.ok(texts.includes(text), text);
  }
});

test('root lifecycle initializes either search tab exactly once without running a search or probe', async () => {
  for (const workbenchTab of [0, 1]) {
    let reads = 0;
    const host = searchHost({ getStatus: async () => { reads++; return { success: true, status }; } });
    const initial = await host.start({ workbenchTab });
    assert.equal(initial.success, true, JSON.stringify(initial));
    assert.equal(reads, 0);
    const loaded = await host.action(initial.result.tree.props.onLoad);
    assert.equal(loaded.success, true, JSON.stringify(loaded));
    assert.equal(loaded.result.state.status.endpoint_host, 'api.example.org');
    assert.equal(reads, 1);
    const repeated = await host.action(loaded.result.tree.props.onLoad);
    assert.equal(repeated.success, true, JSON.stringify(repeated));
    assert.equal(reads, 1);
    const configuration = await host.action(button(repeated, '服务配置'));
    assert.equal(configuration.success, true, JSON.stringify(configuration));
    assert.ok(nodes(configuration.result.tree).some(node => node.props?.text === 'api.example.org'));
    assert.equal(reads, 1);
  }
});

test('status failures remain visible and retry on explicit action; duplicate initialization is excluded', async () => {
  let reads = 0, finish;
  const pending = new Promise(resolve => { finish = resolve; });
  const host = searchHost({ getStatus: async () => {
    if (++reads === 1) throw { code: 'STATUS_UNAVAILABLE', message: 'status read failed' };
    return pending;
  } });
  const initial = await host.start({});
  const failed = await host.action(initial.result.tree.props.onLoad);
  assert.match(failed.result.state.error, /STATUS_UNAVAILABLE.*status read failed/);
  assert.equal(failed.result.state.loading, false);
  assert.equal(failed.result.state.statusLoading, false);
  const retry = button(failed, '重新读取服务状态');
  const running = host.action(retry);
  await host.action(retry);
  assert.equal(reads, 2);
  finish({ success: true, status });
  const restored = await running;
  assert.equal(restored.success, true, JSON.stringify(restored));
  assert.equal(restored.result.state.error, '');
  assert.equal(restored.result.state.status.endpoint_host, 'api.example.org');
});

test('late tab actions cannot switch the page while a search is active', async () => {
  let finish;
  const request = new Promise(resolve => { finish = resolve; });
  request.requestId = 'fixture';
  const host = searchHost({ search: () => request });
  const initial = await host.start({ searchQuery: 'test' });
  const switchTab = button(initial, '服务配置');
  const running = host.action(button(initial, '搜索'));
  const blocked = await host.action(switchTab);
  assert.equal(blocked.success, true, JSON.stringify(blocked));
  assert.equal(blocked.result.state.workbenchTab, 0);
  finish({ query: 'test', answer: 'complete', all_sources: [], warnings: [], mode: 'live',
    execution_diagnostics: { total_elapsed_ms: 10 } });
  const completed = await running;
  assert.equal(completed.success, true, JSON.stringify(completed));
  assert.equal(completed.result.state.searchResult.answer, 'complete');
});

test('probe completion does not hide a failed status refresh behind a success message', async () => {
  let reads = 0, probes = 0;
  const host = searchHost({
    getStatus: async () => {
      if (++reads > 1) throw { message: 'refresh failed', code: 'STATUS_REFRESH_FAILED' };
      return { success: true, status };
    },
    runCompatibilityProbe: async () => { probes++; return { success: true }; },
  });
  const initial = await host.start({ workbenchTab: 1 });
  const loaded = await host.action(initial.result.tree.props.onLoad);
  const expanded = await host.action(button(loaded, '兼容性诊断（可选）'));
  const probed = await host.action(button(expanded, '运行可能计费的兼容探测'));
  assert.equal(probed.success, true, JSON.stringify(probed));
  assert.equal(probes, 1);
  assert.equal(probed.result.state.message, '');
  assert.match(probed.result.state.error, /STATUS_REFRESH_FAILED.*refresh failed/);
  assert.equal(probed.result.state.probing, false);
});

test('manual status refresh replaces the cached connection and stale refresh handlers respect the search lock', async () => {
  let reads = 0, finish;
  const request = new Promise(resolve => { finish = resolve; }); request.requestId = 'busy';
  const host = searchHost({
    getStatus: async () => ({ success: true, status: { ...status, model: `model-${++reads}` } }),
    search: () => request,
  });
  const initial = await host.start({ workbenchTab: 1 });
  const loaded = await host.action(initial.result.tree.props.onLoad);
  const refresh = button(loaded, '刷新服务状态');
  const updated = await host.action(refresh);
  assert.equal(updated.result.state.status.model, 'model-2');
  const query = await host.action(button(updated, 'OpenAI 搜索'));
  const typed = nodes(query.result.tree).find(node => node.type === 'TextField' && node.props.key === 'query');
  const ready = await host.action(typed.props.onValueChange, 'a query');
  const running = host.action(button(ready, '搜索'));
  await host.action(refresh);
  assert.equal(reads, 2);
  finish({ query: 'a query', answer: 'ok', all_sources: [], warnings: [], mode: 'live', execution_diagnostics: { total_elapsed_ms: 1 } });
  assert.equal((await running).success, true);
});
