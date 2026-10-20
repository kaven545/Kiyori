import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';

function host(path, dependencies) {
  const state = new Map(), refs = new Map(), toasts = [], logs = [];
  const color = { copy: () => color };
  const modifier = new Proxy({}, { get: () => () => modifier });
  const context = vm.createContext({ exports: {}, require: dependencies, Error, getLang: () => 'en',
    Icons: new Proxy({}, { get: (_, key) => key }), console: { error: (...args) => logs.push(args) },
    ToolPkg: { services: { characterCard: { list: async () => [] } } },
  });
  vm.runInContext(readFileSync(new URL(`../../extensions/${path}`, import.meta.url), 'utf8'), context);
  const ctx = {
    useState(key, initial) { if (!state.has(key)) state.set(key, initial); return [state.get(key), value => state.set(key, value)]; },
    useRef(key, initial) { if (!refs.has(key)) refs.set(key, { current: initial }); return refs.get(key); },
    getEnv: () => '', MaterialTheme: { colorScheme: new Proxy({}, { get: () => color }) }, Modifier: modifier,
    showToast: text => toasts.push(text),
    UI: new Proxy({}, { get: (_, type) => (props, children = []) => ({ type, props, children }) }),
  };
  const render = () => context.exports.default(ctx);
  const nodes = root => !root || typeof root !== 'object' ? [] : [root, ...(root.children ?? []).flatMap(nodes)];
  const button = label => nodes(render()).find(node => ['Button', 'OutlinedButton', 'TextButton'].includes(node.type) &&
    (node.props.text === label || nodes(node).some(child => child.type === 'Text' && child.props.text === label)));
  return { state, render, button, nodes, toasts, logs, ctx };
}

function qqHost(ipc) {
  return host('qqbot/dist/ui/qqbot_settings/index.ui.js', name => name.includes('qqbot_common')
    ? { ENV_KEYS: { appId: 'APP_ID', appSecret: 'APP_SECRET' } }
    : { withContext: async (_name, _args, action) => await action(), ...ipc });
}

test('QQ automation validates numbers inside the visible action error boundary', async () => {
  let calls = 0;
  const page = qqHost({ qqbot_auto_reply_configure: async () => { calls++; } });
  page.state.set('pollIntervalInput', 'not a number');
  await page.button('Save Automation').props.onClick();
  assert.equal(calls, 0);
  assert.notEqual(page.state.get('errorMessage'), '');
  assert.equal(page.state.get('busyAction'), '');
});

test('QQ failed status refresh cannot produce a success banner after saving', async () => {
  let writes = 0;
  const page = qqHost({ qqbot_auto_reply_configure: async () => { writes++; return { success: true }; },
    qqbot_dashboard_status: async () => ({ success: false, error: 'status unavailable' }) });
  await page.button('Save Automation').props.onClick();
  assert.equal(writes, 1);
  assert.equal(page.state.get('successMessage'), '');
  assert.match(page.state.get('errorMessage'), /status unavailable/);
});

function worldbookHost(service) {
  const labels = new Proxy({}, { get: (_, key) => key });
  return host('worldbook/dist/ui/worldbook_manager/index.ui.js', name => name.includes('i18n')
    ? { resolveWorldBookI18n: () => labels }
    : { listWorldBookEntries: async () => [], ...service });
}

test('worldbook keeps priority zero rejects fractional depths and excludes duplicate saves', async () => {
  let finish;
  const calls = [];
  const page = worldbookHost({ createWorldBookEntry: params => { calls.push(params); return new Promise(resolve => { finish = resolve; }); } });
  page.state.set('view', 'create'); page.state.set('formName', 'sample'); page.state.set('formContent', 'full text');
  page.state.set('formPriority', '0'); page.state.set('formScanDepth', '1.5');
  await page.button('createEntryButton').props.onClick();
  assert.equal(calls.length, 0);
  assert.match(page.toasts.at(-1), /integers/);
  page.state.set('formScanDepth', '0');
  const click = page.button('createEntryButton').props.onClick;
  const saving = click(); await click();
  assert.equal(calls.length, 1);
  assert.equal(calls[0].priority, 0);
  assert.equal(page.button('buttonBack').props.enabled, false);
  await page.button('buttonBack').props.onClick();
  assert.equal(page.state.get('view'), 'create');
  finish({}); await saving;
  assert.equal(page.state.get('view'), 'list');
  assert.equal(page.state.get('saving'), false);
});

test('worldbook deletion waits for confirmation and cannot dismiss or duplicate an active delete', async () => {
  let finish;
  const calls = [];
  const page = worldbookHost({ deleteWorldBookEntry: id => {
    calls.push(id); return new Promise(resolve => { finish = resolve; });
  } });
  page.state.set('pendingDelete', { id: 'entry-1', name: 'Sample' });
  const dialog = () => page.nodes(page.render()).find(node => node.type === 'AlertDialog');
  assert.equal(calls.length, 0);
  dialog().props.dismissButton.props.onClick();
  assert.equal(page.state.get('pendingDelete'), null);
  page.state.set('pendingDelete', { id: 'entry-1', name: 'Sample' });
  const confirm = dialog().props.confirmButton.props.onClick;
  const deleting = confirm(); await confirm();
  assert.deepEqual(calls, ['entry-1']);
  dialog().props.onDismissRequest();
  assert.equal(page.state.get('pendingDelete').id, 'entry-1');
  assert.equal(dialog().props.confirmButton.props.enabled, false);
  finish({}); await deleting;
  assert.equal(page.state.get('pendingDelete'), null);
});

test('SSH invalid preview line counts cannot execute a command or create a remote window', async () => {
  const labels = new Proxy({}, { get: (_, key) => key });
  const page = host('linux_ssh/dist/linux_ssh_setup/index.ui.js', () => ({ resolveLinuxSshSetupI18n: () => labels }));
  const calls = [];
  const env = { LINUX_SSH_HOST: 'example.org', LINUX_SSH_PORT: '22', LINUX_SSH_USERNAME: 'user',
    LINUX_SSH_PASSWORD: 'fixture', LINUX_SSH_TIMEOUT_MS: '20000' };
  page.ctx.getEnv = key => env[key] ?? '';
  page.ctx.callTool = async (...args) => { calls.push(args); return { success: true }; };
  page.state.set('tmuxPanelExpanded', true); page.state.set('tmuxCommand', 'pwd');
  for (const invalid of ['1.5', '0', '-1', '5001', 'abc', '']) {
    page.state.set('tmuxLines', invalid);
    await page.button('tmuxSendCurrentTabButton').props.onClick();
    assert.equal(page.state.get('failed'), true);
    assert.match(page.state.get('output'), /invalidCaptureLines/);
    assert.equal(page.state.get('busy'), false);
  }
  assert.equal(calls.length, 0);
});
