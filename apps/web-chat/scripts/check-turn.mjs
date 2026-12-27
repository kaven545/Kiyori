import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { stripTypeScriptTypes } from 'node:module';

// 加载真实 API、状态转换和视图模型。仅替换同步的 Hook 存储与网络，页面挂载和渲染另验。
const base = new URL('../src/ui/features/chat/', import.meta.url);
const moduleUrl = (source) => 'data:text/javascript;base64,' +
  Buffer.from(stripTypeScriptTypes(source)).toString('base64');
async function load(path, imports = {}) {
  let source = await readFile(new URL(path, base), 'utf8');
  for (const [key, url] of Object.entries(imports)) {
    source = source.replace("'" + key + "'", JSON.stringify(url));
  }
  return moduleUrl(source);
}
const hooks = moduleUrl(`
  let slots = [];
  let index = 0;
  export function reset() { slots = []; }
  export function render(hook) { index = 0; return hook(); }
  export function useState(initial) {
    const key = index++;
    if (!(key in slots)) slots[key] = typeof initial === 'function' ? initial() : initial;
    return [slots[key], (value) => {
      slots[key] = typeof value === 'function' ? value(slots[key]) : value;
    }];
  }
  export function useRef(initial) { return useState(() => ({ current: initial }))[0]; }
  export function useMemo(compute) { return compute(); }
  export function useEffect() {}
`);
const turn = await load('util/turnState.ts');
const api = await load('util/chatApi.ts', { './turnState': turn });
const { reset, render } = await import(hooks);
const { decodeUpload } = await import(turn);
const { useChatViewModel } = await import(await load('viewmodel/ChatViewModel.ts', {
  react: hooks,
  '../util/chatApi': api,
  '../util/turnState': turn,
  '../util/ConfigurationStateHolder': await load('util/ConfigurationStateHolder.ts'),
  './UiStateDelegate': await load('viewmodel/UiStateDelegate.ts', { '../util/chatApi': api })
}));
const frame = (event, fields = {}, chat_id = 'A') =>
  'event: ' + event + '\ndata: ' + JSON.stringify({ event, chat_id, ...fields }) + '\n\n';
const busy = frame('error', { error: 'Conversation is busy processing another turn' });
const done = frame('assistant_done', {
  message: { id: 'reply', sender: 'assistant', content_raw: 'answer', timestamp: 1, attachments: [] }
});
const uploaded = { attachment_id: 'one', file_name: 'a.txt', mime_type: 'text/plain', file_size: 1 };
const view = () => render(useChatViewModel);

function deferred() {
  let finish;
  const waiting = new Promise((resolve) => { finish = resolve; });
  return { waiting, finish };
}

function intercept(matches, respond) {
  const fallback = globalThis.fetch;
  globalThis.fetch = (path, request) =>
    matches(path) ? respond(request) : fallback(path, request);
}

function fixture(stream, chat = 'A', create = () => Response.json({ id: 'A' })) {
  reset();
  const posts = [];
  globalThis.fetch = async (path, request) => {
    if (path === '/api/web/chats') return create();
    if (path === '/api/web/uploads') return Response.json(uploaded);
    if (path.endsWith('/messages/stream')) {
      assert.equal(request.method, 'POST');
      posts.push(JSON.parse(request.body));
      return stream(request.signal);
    }
    if (path.includes('/messages')) return Response.json({ messages: [] });
    return Response.json(null);
  };
  if (chat) view().selectChat(chat);
  view().setMessageInput('question');
  return posts;
}

function sendQueue() {
  view().queueDraftMessage();
  return view().sendPendingQueueMessage(view().pendingQueueMessages[0].id);
}

async function interruption() {
  for (const stream of [
    () => { throw new TypeError('fetch failed'); },
    () => new Response(new ReadableStream({ start(controller) { controller.error(new Error('disconnect')); } })),
    () => new Response('event: start\ndata: {broken}\n\n'),
    () => new Response('event: start\ndata: {}'),
    () => new Response(new Uint8Array([0xff])),
    ...[null, {}, { id: 'x', file_name: 'x', mime_type: 'image/png', file_size: -1 },
      { id: 'x', file_name: 'x', mime_type: 'image/png', asset_url: true }
    ].map((attachment) => () => new Response(frame('assistant_done', {
      message: { id: 'reply', sender: 'assistant', content_raw: 'answer', timestamp: 1, attachments: [attachment] }
    }))),
    () => new Response(frame('error', { error: 'unknown server error' })),
    () => new Response(null, { status: 503 })
  ]) {
    const posts = fixture(stream);
    await sendQueue();
    assert.equal(view().sendStatusNotice.kind, 'unknown');
    assert.equal(view().pendingQueueMessages[0].status, 'unconfirmed');
    await view().sendPendingQueueMessage(view().pendingQueueMessages[0].id);
    assert.equal(posts.length, 1);
  }
  const blocked = (signal) => new Promise((_, reject) =>
    signal.addEventListener('abort', () => reject(signal.reason), { once: true }));
  const dispatched = fixture(blocked);
  const stop = sendQueue();
  view().cancelCurrentMessage();
  await stop;
  assert.equal(dispatched.length, 1);
  assert.equal(view().pendingQueueMessages[0].status, 'unconfirmed');

  let finishCreate;
  const waiting = fixture(() => assert.fail('unexpected stream'), null,
    () => new Promise((resolve) => { finishCreate = resolve; }));
  const creating = sendQueue();
  view().cancelCurrentMessage();
  finishCreate(Response.json({ id: 'A' }));
  await creating;
  assert.equal(waiting.length, 0);
  assert.equal(view().pendingQueueMessages[0].status, 'queued');

  fixture(() => new Response(frame('start') + busy));
  await sendQueue();
  assert.equal(view().pendingQueueMessages.length, 0);
  assert.equal(view().sendStatusNotice.kind, 'unknown');
  fixture(() => new Response(done + busy));
  await sendQueue();
  assert.equal(view().pendingQueueMessages.length, 0);
  assert.equal(view().sendStatusNotice, null);

  fixture(() => new Response(frame('assistant_done', {
    message: { id: 'reply', sender: 'assistant', content_raw: '', timestamp: 1,
      attachments: [{ id: 'media_pool:1', file_name: 'Audio', mime_type: 'audio/*', file_size: 0,
        content: null, asset_url: null }] }
  })));
  await sendQueue();
  assert.equal(view().pendingQueueMessages.length, 0);
  assert.equal(view().sendStatusNotice, null);
}

async function ownership() {
  fixture(() => new Response(busy));
  const old = sendQueue();
  view().selectChat('B');
  await old;
  assert.equal(view().sendStatusNotice, null);
  view().selectChat('A');
  assert.equal(view().pendingQueueMessages[0].status, 'failed');
  assert.equal(view().sendStatusNotice.kind, 'rejected');

  fixture(() => new Response(frame('start', {}, 'B') + done));
  await sendQueue();
  assert.equal(view().pendingQueueMessages[0].status, 'unconfirmed');
  fixture(() => new Response(done));
  const returning = sendQueue();
  view().selectChat('B');
  view().selectChat('A');
  await returning;
  assert.deepEqual(view().messages, []);
  assert.equal(view().pendingQueueMessages.length, 0);

  let finishStream;
  fixture(() => new Promise((resolve) => { finishStream = resolve; }));
  const beforeJump = sendQueue();
  const fetchPage = globalThis.fetch;
  let historyReads = 0;
  globalThis.fetch = (path, request) => {
    if (path.includes('/messages?')) historyReads++;
    return fetchPage(path, request);
  };
  await view().showLatestMessages();
  finishStream(new Response(done));
  await beforeJump;
  assert.equal(historyReads, 1);
  assert.deepEqual(view().messages, []);
  assert.equal(view().pendingQueueMessages.length, 0);

  const historical = {
    messages: [{ id: 'older', sender: 'assistant', content_raw: 'earlier', timestamp: 31, attachments: [] }],
    has_more_before: true, has_more_after: true
  };
  fixture(() => assert.fail('unexpected send'));
  const locating = deferred();
  intercept((path) => path.endsWith('/messages/reveal'), () => locating.waiting);
  const reveal = view().revealMessageForCurrentChat(31);
  await view().showLatestMessages();
  locating.finish(Response.json(historical));
  assert.equal(await reveal, false);
  assert.deepEqual(view().messages, []);

  for (const direction of ['before', 'after']) {
    fixture(() => assert.fail('unexpected send'));
    intercept((path) => path.endsWith('/messages/reveal'), () => Response.json(historical));
    assert.equal(await view().revealMessageForCurrentChat(31), true);
    const page = deferred();
    intercept((path) => path.includes(direction + '_timestamp='), () => page.waiting);
    const pending = direction === 'before' ? view().loadOlderMessages() : view().loadNewerMessages();
    assert.ok(view().isLoadingHistoryBefore || view().isLoadingHistoryAfter);
    await view().showLatestMessages();
    assert.equal(view().isLoadingHistoryBefore, false);
    assert.equal(view().isLoadingHistoryAfter, false);
    page.finish(direction === 'before' ? Response.json(historical) :
      Response.json({ error: 'stale' }, { status: 401 }));
    await pending;
    assert.deepEqual(view().messages, []);
    assert.equal(view().token, 'fixture');
    assert.equal(view().error, null);
  }

  fixture(() => Response.json({ error: 'unauthorized' }, { status: 401 }));
  const prior = sendQueue();
  view().setTokenDraft('new-fixture');
  view().submitToken();
  view();
  await prior;
  assert.equal(view().token, 'new-fixture');
  assert.equal(view().sendStatusNotice, null);
}

async function upload() {
  for (const invalid of [{ attachment_id: ' ' }, { file_size: -1 }, { mime_type: '' }, { expires_at: NaN }]) {
    assert.throws(() => decodeUpload({ ...uploaded, ...invalid }));
  }
  const posts = fixture(() => Response.json({
    error: 'expired', expired_attachment_ids: ['one']
  }, { status: 400 }), null);
  await view().uploadFiles([new File(['x'], 'a.txt')]);
  await view().sendMessage();
  assert.equal(view().selectedChatId, 'A');
  assert.equal(view().draftUploads[0].status, 'expired');
  assert.equal(view().messageInput, 'question');
  assert.deepEqual(posts.map((post) => post.attachment_ids), [['one']]);

  fixture(() => new Response(frame('start') + done), null);
  await view().uploadFiles([new File(['x'], 'a.txt')]);
  await view().sendMessage();
  assert.equal(view().draftUploads.length, 0);
  assert.equal(view().messageInput, '');

  const isUpload = (path) => path === '/api/web/uploads';
  const files = [new File(['x'], 'a.txt'), new File(['y'], 'b.txt')];
  const mixed = fixture(() => new Response(done));
  const retry = deferred();
  let calls = 0;
  intercept(isUpload, () => {
    calls++;
    if (calls === 1) return Response.json(uploaded);
    if (calls === 2) return Response.json({ ...uploaded, attachment_id: undefined });
    return retry.waiting;
  });
  await view().uploadFiles(files);
  assert.deepEqual(view().draftUploads.map((item) => item.status), ['ready', 'failed']);
  assert.equal(view().isBusy, false);
  await view().sendMessage();
  assert.equal(mixed.length, 0);
  const failedId = view().draftUploads[1].localId;
  const retrying = view().retryPendingUpload(failedId);
  await view().retryPendingUpload(failedId);
  assert.equal(calls, 3);
  assert.equal(view().isBusy, true);
  assert.equal(view().inputProcessingStage, 'uploading');
  retry.finish(Response.json({ ...uploaded, attachment_id: 'two' }));
  await retrying;
  assert.equal(view().isBusy, false);
  assert.equal(view().inputProcessingStage, 'idle');
  await view().sendMessage();
  assert.deepEqual(mixed.map((post) => post.attachment_ids), [['one', 'two']]);
  assert.equal(view().draftUploads.length, 0);

  fixture(() => assert.fail('unexpected send'));
  const removed = deferred();
  const signals = [];
  intercept(isUpload, ({ signal }) => {
    signals.push(signal);
    return removed.waiting;
  });
  const batch = view().uploadFiles(files);
  const [active, queued] = view().draftUploads;
  view().removePendingUpload(queued.localId);
  view().removePendingUpload(active.localId);
  assert.equal(signals[0].aborted, true);
  assert.equal(view().isBusy, false);
  const nextUpload = deferred();
  intercept(isUpload, ({ signal }) => {
    signals.push(signal);
    return nextUpload.waiting;
  });
  const replacement = view().uploadFiles([files[0]]);
  removed.finish(Response.json({ error: 'late' }, { status: 401 }));
  await batch;
  assert.equal(signals.length, 2);
  assert.equal(view().token, 'fixture');
  assert.equal(view().isBusy, true);
  nextUpload.finish(Response.json(uploaded));
  await replacement;
  assert.equal(view().isBusy, false);
  assert.deepEqual(view().draftUploads.map((item) => item.status), ['ready']);

  const creating = deferred();
  fixture(() => new Response(done), null, () => creating.waiting);
  const pendingSend = sendQueue();
  const uploading = deferred();
  let started = 0;
  intercept(isUpload, () => ++started === 1 ? uploading.waiting :
    Response.json({ ...uploaded, attachment_id: 'two' }));
  const migrating = view().uploadFiles(files);
  creating.finish(Response.json({ id: 'A' }));
  await pendingSend;
  assert.equal(view().selectedChatId, 'A');
  assert.equal(view().isBusy, true);
  assert.equal(view().inputProcessingStage, 'uploading');
  view().selectChat('B');
  uploading.finish(Response.json(uploaded));
  await migrating;
  assert.equal(view().draftUploads.length, 0);
  assert.equal(view().isBusy, false);
  view().selectChat('A');
  assert.deepEqual(view().draftUploads.map((item) => item.attachmentId), ['one', 'two']);
}

async function splitFrames() {
  const { streamMessage } = await import(api);
  const text = (frame('start') + frame('assistant_delta', { delta: '书🌿' }) + done).replaceAll('\n', '\r\n');
  const bytes = new TextEncoder().encode(text);
  // 逐字节切分覆盖 UTF-8、CRLF 分隔符及多帧交界。一次性传入作为对照。
  for (const size of [1, 2, 7, bytes.length]) {
    const posts = fixture(() => new Response(new ReadableStream({
      start(controller) {
        for (let i = 0; i < bytes.length; i += size) controller.enqueue(bytes.slice(i, i + size));
        controller.close();
      }
    })));
    const events = [];
    await streamMessage('fixture', 'A', { message: 'question', attachment_ids: [], return_tool_status: false }, {
      onDispatch: () => events.push('dispatch'),
      onEvent: (event) => events.push(event.delta ?? event.event)
    }, new AbortController().signal);
    assert.equal(posts.length, 1);
    assert.deepEqual(events, ['dispatch', 'start', '书🌿', 'assistant_done']);
  }
}

const cases = { interruption, ownership, upload, splitFrames };
const selected = process.argv.slice(2);
const originalFetch = globalThis.fetch;
const originalWindow = globalThis.window;
try {
  globalThis.window = { localStorage: { getItem: () => 'fixture', setItem() {}, removeItem() {} } };
  if (selected.length === 0) {
    for (const run of Object.values(cases)) await run();
  } else {
    assert.equal(selected.length, 2);
    assert.equal(selected[0], '--case');
    assert.ok(Object.hasOwn(cases, selected[1]));
    await cases[selected[1]]();
  }
} finally {
  globalThis.fetch = originalFetch;
  if (originalWindow === undefined) delete globalThis.window;
  else globalThis.window = originalWindow;
}
