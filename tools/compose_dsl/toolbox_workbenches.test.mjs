import assert from 'node:assert/strict';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import test from 'node:test';

const extensions = new URL('../../extensions/', import.meta.url);
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};

function searchHost(service = {}) {
  const url = new URL('openai_web_search/dist/ui/index.ui.js', extensions);
  const state = new Map(), refs = new Map(), calls = [], errors = [];
  const context = vm.createContext({ exports: {}, getLang: () => 'zh',
    Error, console: { error: (...args) => errors.push(args) },
    ToolPkg: { services: { openAIWebSearch: {
      getStatus: async () => ({ status: {} }),
      search: request => { calls.push(request); return service.search(request); },
      cancel: id => service.cancel(id),
    } } },
  });
  // Unit fixtures share one VM global with imported configuration and shared helpers.
  // Exact Android candidate resolution is covered by module_resolution.test.mjs.
  const load = file => {
    const exports = {};
    vm.runInContext(`(function(exports, require) { ${readFileSync(file, 'utf8')}\n})`, context)(exports,
      id => load(new URL(`${id}.js`, file)));
    return exports;
  };
  context.require = id => load(new URL(`${id}.js`, url));
  vm.runInContext(readFileSync(url, 'utf8'), context);
  const ctx = {
    useState(key, initial) { if (!state.has(key)) state.set(key, initial); return [state.get(key), value => state.set(key, value)]; },
    useRef(key, initial) { if (!refs.has(key)) refs.set(key, { current: initial }); return refs.get(key); },
    UI: new Proxy({}, { get: (_, type) => (props, children = []) => ({ type, props, children }) }),
    callTool: async (...args) => calls.push(args),
  };
  const render = () => context.exports.default(ctx);
  const nodes = root => !root || typeof root !== 'object' ? [] : [root, ...[
    ...(Array.isArray(root.children) ? root.children : []), root.props?.label,
  ].flatMap(nodes)];
  const button = label => nodes(render()).find(node => ['Button', 'TextButton', 'FilterChip'].includes(node.type) &&
    (node.props.text === label || nodes(node).some(child => child.type === 'Text' && child.props.text === label)));
  return { state, calls, errors, render, nodes, button, chunks: context.exports.searchTextChunks,
    domains: context.exports.searchDomains };
}

const answer = query => ({ query, answer: 'answer', all_sources: [], warnings: [], mode: 'fixture',
  execution_diagnostics: { total_elapsed_ms: 10 } });

test('search starts only after explicit action and synchronously excludes duplicate events', async () => {
  const request = deferred(); request.promise.requestId = 'one';
  const host = searchHost({ search: () => request.promise });
  await host.render().props.onLoad();
  assert.equal(host.calls.length, 0);
  assert.equal(host.errors.length, 0);
  host.state.set('searchQuery', '  Compose 布局  ');
  const click = host.button('搜索').props.onClick;
  const running = click(); await click();
  assert.equal(host.calls.length, 1);
  assert.equal(host.calls[0].query, 'Compose 布局');
  assert.equal(host.button('OpenAI 搜索').props.enabled, false);
  request.resolve(answer('Compose 布局')); await running;
  assert.equal(host.state.get('searchBusy'), false);
  assert.equal(host.state.get('searchResult').query, 'Compose 布局');
  assert.deepEqual(Array.from(host.state.get('searchHistory')), ['Compose 布局']);
});

test('invalid domain never reaches the search service and ordinary errors remain visible', async () => {
  const host = searchHost({ search: async () => { throw { message: 'binding unavailable', code: 'NOT_READY' }; } });
  host.state.set('searchQuery', 'q'); host.state.set('searchDomains', 'https://example.com');
  await host.button('搜索').props.onClick();
  assert.equal(host.calls.length, 0);
  assert.match(host.state.get('searchError'), /example.com/);
  host.state.set('searchDomains', 'example.org，example.com');
  await host.button('搜索').props.onClick();
  assert.equal(host.calls.length, 1);
  assert.deepEqual(Array.from(host.calls[0].allowed_domains), ['example.org', 'example.com']);
  assert.match(host.state.get('searchError'), /NOT_READY.*binding unavailable/);
  assert.equal(host.state.get('searchBusy'), false);
  assert.equal(host.errors.length, 1);
});

test('late cancellation response cannot change a newer request', async () => {
  const first = deferred(), second = deferred(), cancellation = deferred();
  first.promise.requestId = 'first'; second.promise.requestId = 'second';
  let count = 0;
  const host = searchHost({ search: () => ++count === 1 ? first.promise : second.promise,
    cancel: id => { assert.equal(id, 'first'); return cancellation.promise; } });
  host.state.set('searchQuery', 'first');
  const running = host.button('搜索').props.onClick();
  const cancelling = host.button('取消搜索').props.onClick();
  first.resolve(answer('first')); await running;
  host.state.set('searchQuery', 'second');
  const newer = host.button('搜索').props.onClick();
  cancellation.resolve({ cancelled: true }); await cancelling;
  assert.equal(host.state.get('searchNotice'), '');
  assert.equal(host.state.get('searchBusy'), true);
  second.resolve(answer('second')); await newer;
  assert.equal(host.state.get('searchResult').query, 'second');
});

test('long answers preserve surrogate pairs CRLF and all source links', async () => {
  const host = searchHost({ search: async () => ({ ...answer('fixture'),
    answer: 'a'.repeat(1599) + '😀' + '\r\n' + '末尾'.repeat(2000),
    all_sources: [{ source_id: '1', title: '官方来源', url: 'https://example.org/', type: 'url' }],
  }) });
  const text = 'a'.repeat(1599) + '😀' + 'b'.repeat(1597) + '\r\n' + 'c'.repeat(3000);
  const chunks = host.chunks(text);
  assert.equal(chunks.join(''), text);
  chunks.forEach(chunk => { assert.equal(/[\uD800-\uDBFF]$/.test(chunk), false); assert.equal(chunk.endsWith('\r'), false); });
  host.state.set('searchQuery', 'fixture'); await host.button('搜索').props.onClick();
  await host.button('查看来源').props.onClick();
  assert.equal(host.calls.at(-1)[0], 'execute_intent');
  assert.equal(host.calls.at(-1)[1].uri, 'https://example.org/');
  const displayed = host.nodes(host.render()).filter(node => node.type === 'Text').map(node => node.props.text).join('');
  assert.ok(displayed.includes('末尾'.repeat(2000)));
});

test('per-query options are validated and frozen; history restores all options without sending a request', async () => {
  const request = deferred(); request.promise.requestId = 'options';
  const host = searchHost({ search: () => request.promise });
  host.state.set('advancedSearch', true);
  host.state.set('searchQuery', '  查询  ');
  host.state.set('searchDomains', 'EXAMPLE.ORG; example.org，docs.example.org');
  host.state.set('blockedSearchDomains', 'excluded.example.org');
  host.state.set('searchContext', 'high'); host.state.set('searchUseLocation', true);
  const reset = host.button('恢复默认参数').props.onClick;
  const running = host.button('搜索').props.onClick();
  await reset(); // 已捕获的旧回调同样必须检查同步锁。
  assert.equal(host.state.get('searchContext'), 'high');
  assert.deepEqual(JSON.parse(JSON.stringify(host.calls[0])), { query: '查询', allowed_domains: ['example.org', 'docs.example.org'],
    blocked_domains: ['excluded.example.org'], context_size: 'high', use_configured_location: true });
  request.resolve(answer('查询')); await running;
  await host.button('恢复默认参数').props.onClick();
  assert.equal(host.state.get('searchUseLocation'), false);
  await host.button('查询').props.onClick();
  assert.equal(host.state.get('searchContext'), 'high');
  assert.equal(host.state.get('searchUseLocation'), true);
  assert.equal(host.state.get('blockedSearchDomains'), 'excluded.example.org');
  assert.equal(host.calls.length, 1);
  await host.button('清空会话记录').props.onClick();
  assert.equal(host.state.get('searchHistoryRequests').length, 0);
});

test('domain conflicts, oversized queries and malformed labels never reach the service', async () => {
  const host = searchHost({ search: async () => answer('q') });
  host.state.set('searchQuery', 'q'); host.state.set('searchDomains', 'docs.example.org');
  host.state.set('blockedSearchDomains', 'example.org');
  await host.button('搜索').props.onClick();
  assert.match(host.state.get('searchError'), /冲突/);
  host.state.set('searchDomains', `${'a'.repeat(64)}.org`); host.state.set('blockedSearchDomains', '');
  await host.button('搜索').props.onClick();
  assert.match(host.state.get('searchError'), /example.com/);
  host.state.set('searchDomains', ''); host.state.set('searchQuery', 'x'.repeat(8001));
  await host.button('搜索').props.onClick();
  assert.match(host.state.get('searchError'), /8000/);
  assert.equal(host.calls.length, 0);
  assert.throws(() => host.domains(Array.from({ length: 101 }, (_, i) => `host${i}.org`).join(',')));
});

test('all sources stay reachable after answer preview and filters never modify the underlying evidence', async () => {
  const sources = Array.from({ length: 8 }, (_, i) => ({ source_id: `${i + 1}`, title: `官方资料 ${i + 1}`,
    url: `https://example.org/${i + 1}`, type: 'url' }));
  const host = searchHost({ search: async () => ({ ...answer('q'), all_sources: sources, cited_sources: [sources[6]] }) });
  host.state.set('searchQuery', 'q'); await host.button('搜索').props.onClick();
  assert.equal(host.nodes(host.render()).filter(node => node.type === 'TextButton' && host.nodes(node).some(child => child.props?.text === '查看来源')).length, 3);
  await host.button('浏览全部来源').props.onClick();
  assert.equal(host.nodes(host.render()).filter(node => node.type === 'TextButton' && host.nodes(node).some(child => child.props?.text === '查看来源')).length, 8);
  await host.button('仅显示正文引用').props.onClick();
  assert.equal(host.nodes(host.render()).filter(node => node.props?.text === 'https://example.org/7').length, 1);
  host.state.set('searchSourceFilter', '不存在');
  assert.ok(host.nodes(host.render()).some(node => node.props?.text === '没有符合筛选条件的来源。'));
  assert.equal(host.state.get('searchResult').all_sources.length, 8);
});

test('a failed subsequent search keeps the earlier answer clearly identified', async () => {
  let count = 0;
  const host = searchHost({ search: async () => { if (++count === 1) return answer('first'); throw new Error('second failed'); } });
  host.state.set('searchQuery', 'first'); await host.button('搜索').props.onClick();
  host.state.set('searchQuery', 'second'); await host.button('搜索').props.onClick();
  assert.equal(host.state.get('searchResult').query, 'first');
  assert.ok(host.nodes(host.render()).some(node => /下方保留上次成功结果/.test(node.props?.text ?? '')));
});

test('every shipped plugin registration has the expected toolbox surface and office retains only its document route', async () => {
  const entries = [];
  const deepStub = new Proxy(() => undefined, { get: () => deepStub });
  for (const directory of readdirSync(extensions, { withFileTypes: true }).filter(item => item.isDirectory())) {
    const manifestUrl = new URL(`${directory.name}/manifest.json`, extensions);
    if (!existsSync(manifestUrl)) continue;
    const manifest = JSON.parse(readFileSync(manifestUrl, 'utf8'));
    if (!manifest.main) continue;
    const main = new URL(`${directory.name}/${manifest.main}`, extensions);
    const calls = [];
    const module = { exports: {} };
    const context = vm.createContext({ module, exports: module.exports, console: { log() {}, error() {} }, Java: deepStub, Icons: deepStub,
      require: () => new Proxy({}, { get: (_, property) => property === '__esModule' ? false : () => undefined }),
      ToolPkg: new Proxy({}, { get: (_, method) => specification => calls.push({ method, specification }) }),
    });
    vm.runInContext(readFileSync(main, 'utf8'), context, { timeout: 1000 });
    if (typeof module.exports.registerToolPkg !== 'function') continue;
    await module.exports.registerToolPkg();
    entries.push(...calls.filter(call => call.method === 'registerToolboxUiModule' ||
      call.method === 'registerNavigationEntry' && call.specification.surface === 'toolbox').map(call => directory.name));
    if (directory.name === 'office_suite') {
      assert.ok(calls.some(call => call.method === 'registerUiRoute' && call.specification.route === 'toolpkg.office_suite.office_console'));
    }
  }
  assert.deepEqual(entries.sort(), ['deepseek_web_search', 'linux_ssh', 'message_insert', 'openai_web_search', 'qqbot', 'remote_kiyori', 'windows_control', 'worldbook']);
});
