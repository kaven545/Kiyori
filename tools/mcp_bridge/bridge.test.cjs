const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { on, once } = require('node:events');
const { createInterface } = require('node:readline');
const fs = require('node:fs');
const http = require('node:http');
const net = require('node:net');
const path = require('node:path');
const { createRequire } = require('node:module');
const { randomUUID } = require('node:crypto');
const os = require('node:os');
const { test } = require('node:test');
const root = path.resolve(__dirname, '../..');
const mcpRequire = createRequire(path.join(root, 'tools/mcp_bridge/package.json'));
const { Server } = mcpRequire('@modelcontextprotocol/sdk/server/index.js');
const { ListToolsRequestSchema, CallToolRequestSchema } = mcpRequire('@modelcontextprotocol/sdk/types.js');

function server() {
  const instance = new Server({ name: 'local-audit-server', version: '1.0.0' }, { capabilities: { tools: {} } });
  instance.setRequestHandler(ListToolsRequestSchema, async request => request.params?.cursor === 'second'
    ? { tools: [{ name: 'echo_second', inputSchema: { type: 'object' } }] }
    : { tools: [{ name: 'echo', description: 'Local audit echo', inputSchema: { type: 'object', properties: { value: { type: 'string' } } } }], nextCursor: 'second' });
  const pair = Promise.withResolvers();
  const waiting = new Set();
  let callCount = 0;
  instance.setRequestHandler(CallToolRequestSchema, async request => {
    const value = request.params.arguments?.value ?? '';
    callCount++;
    if (value === 'report-count') return { content: [{ type: 'text', text: String(callCount) }] };
    if (value === 'wait-for-stop') await new Promise(() => {});
    if (value === 'pair-a' || value === 'pair-b') {
      // 两个真实请求都已到达同一 helper 后才放行，不依赖进程调度或 sleep。
      waiting.add(value);
      if (waiting.size === 2) pair.resolve();
      await pair.promise;
    }
    return value === 'fail'
      ? { content: [{ type: 'text', text: 'deliberate local tool error' }], isError: true }
      : { content: [{ type: 'text', text: value }] };
  });
  return instance;
}

async function childMode() {
  if (process.argv[2] === '--stdio') {
    const { StdioServerTransport } = mcpRequire('@modelcontextprotocol/sdk/server/stdio.js');
    await server().connect(new StdioServerTransport());
    return true;
  }
  if (process.argv[2] === '--bridge') {
    const Bridge = require(path.join(root, 'apps/android/src/main/assets/bridge/index.js')).default;
    const bridge = new Bridge({ port: 0, host: '127.0.0.1', registryPath: path.join(process.cwd(), 'registry.json') });
    bridge.start();
    // 只在测试子进程中推进指定服务的闲置期，不等待真实五分钟，也不改调用超时。
    const ageAndCollect = name => {
      const entry = bridge.serviceRegistry.get(name);
      if (entry?.lastUsed !== undefined) entry.lastUsed -= bridge.IDLE_TIMEOUT_MS + 1;
      bridge.checkIdleServices();
    };
    process.on('message', ({ name }) => {
      ageAndCollect(name);
      process.send({ active: bridge.serviceHelpers.has(name) });
    });
    // 在真实 bundle 已派发命令、子进程还不能回包的同一个 data 回调周期注入空闲事件。
    // 下一条同步 list 命令结束后再注入一次，验证空闲回收仍然有效。
    bridge.server.on('connection', socket => {
      let injected = false;
      socket.on('data', () => {
        if (injected) {
          socket.emit('timeout');
          return;
        }
        for (const pending of [bridge.pendingRequests, ...bridge.pendingSpawnRequests.values()]) {
          for (const request of pending.values()) {
            if (request.socket === socket && request.id === 'deadline-probe') {
              request.timestamp -= request.timeoutMs + 1;
              bridge.checkSpawnTimeouts();
              return;
            }
            if (request.socket === socket && request.id === 'disconnect-probe') {
              socket.once('close', () => process.send({ remaining: pending.size }));
              return;
            }
            if (request.socket === socket && request.id === 'helper-probe') {
              const name = 'busy-helper';
              bridge.serviceRegistry.get(name).lastUsed = Date.now();
              ageAndCollect(name);
              return;
            }
            if (request.socket === socket && request.id === 'idle-probe') {
              injected = true;
              socket.emit('timeout');
              return;
            }
          }
        }
      });
    });
    bridge.server.once('listening', () => console.log('SMOKE_READY ' + bridge.server.address().port));
    return true;
  }
  return false;
}

async function withPeer(port, run) {
  const peer = net.connect(port, '127.0.0.1');
  const lines = createInterface({ input: peer });
  const read = async () => {
    const [line] = await once(lines, 'line', { signal: AbortSignal.timeout(5000) });
    return JSON.parse(line);
  };
  try {
    await once(peer, 'connect');
    await run(peer, read, lines);
  } finally {
    lines.close();
    peer.destroy();
  }
}

function toolFrame(name, value) {
  return Buffer.from(JSON.stringify({ command: 'toolcall', id: 'same', params: { name, method: 'echo', params: { value } } }) + '\n');
}

async function verifyBridge(t) {
  const temporary = fs.mkdtempSync(path.join(os.tmpdir(), 'kiyori-mcp-test-'));
  const child = spawn(process.execPath, [__filename, '--bridge'], { cwd: temporary, stdio: ['ignore', 'pipe', 'pipe', 'ipc'] });
  let logs = ''; // 仅保留本地夹具日志，失败时用于诊断。
  let socket;
  let command;
  const activeServices = new Set();
  const servers = [];
  const transports = [];
  try {
    const port = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('Bridge startup timeout')), 10000);
      child.stdout.on('data', chunk => { logs += chunk; const found = /SMOKE_READY (\d+)/.exec(logs); if (found) { clearTimeout(timer); resolve(Number(found[1])); } });
      child.stderr.on('data', chunk => { logs += chunk; });
      child.once('exit', code => { clearTimeout(timer); reject(new Error('Bridge exited ' + code)); });
    });
    socket = net.connect(port, '127.0.0.1');
    await once(socket, 'connect');
    let buffer = '';
    let sequence = 0;
    const pending = new Map();
    socket.setEncoding('utf8');
    socket.on('data', chunk => {
      buffer += chunk;
      for (let index; (index = buffer.indexOf('\n')) >= 0;) {
        const message = JSON.parse(buffer.slice(0, index)); buffer = buffer.slice(index + 1);
        const resolve = pending.get(message.id); if (resolve) { pending.delete(message.id); resolve(message); }
      }
    });
    command = (name, params) => new Promise((resolve, reject) => {
      const id = String(++sequence);
      const timeout = setTimeout(() => { pending.delete(id); reject(new Error('Command timeout: ' + name)); }, 15000);
      pending.set(id, response => { clearTimeout(timeout); resolve(response); });
      socket.write(JSON.stringify({ command: name, id, params }) + '\n');
    });
    const checks = [];
    for (const type of ['stdio', 'httpStream', 'sse']) {
      await t.test(type, async transportTest => {
        const name = 'audit-' + type;
        let registration;
        if (type === 'stdio') {
          registration = { name, command: process.execPath, args: [__filename, '--stdio'], cwd: temporary };
        } else {
          let transport;
          if (type === 'httpStream') {
            const { StreamableHTTPServerTransport } = mcpRequire('@modelcontextprotocol/sdk/server/streamableHttp.js');
            transport = new StreamableHTTPServerTransport({ sessionIdGenerator: randomUUID, enableJsonResponse: true });
            await server().connect(transport);
          }
          const endpoint = http.createServer(async (request, response) => {
            try {
              if (type === 'httpStream') await transport.handleRequest(request, response);
              else if (request.method === 'GET') {
                const { SSEServerTransport } = mcpRequire('@modelcontextprotocol/sdk/server/sse.js');
                transport = new SSEServerTransport('/message', response);
                transports.push(transport);
                await server().connect(transport);
              } else await transport.handlePostMessage(request, response);
            } catch (error) { if (!response.headersSent) response.writeHead(500); response.end(String(error)); }
          });
          await new Promise(resolve => endpoint.listen(0, '127.0.0.1', resolve));
          servers.push(endpoint);
          if (type === 'httpStream') transports.push(transport);
          registration = { name, type: 'remote', endpoint: `http://127.0.0.1:${endpoint.address().port}/mcp`, connectionType: type };
          assert.equal((await command('register', registration)).success, true);
        }
        activeServices.add(name);
        const ready = await command('spawn', registration);
        assert.equal(ready.success, true, JSON.stringify(ready) + '\n' + logs);
        assert.equal(ready.result.ready, true);
        const listed = await command('listtools', { name });
        assert.equal(listed.success, true);
        assert.equal(listed.result.tools[0].name, 'echo');
        assert.equal(listed.result.tools[1].name, 'echo_second');
        const value = 'verified-' + type;
        const echoed = await command('toolcall', { name, method: 'echo', params: { value } });
        assert.equal(echoed.success, true, JSON.stringify(echoed));
        assert.equal(echoed.result.content[0].text, value);
        const failed = await command('toolcall', { name, method: 'echo', params: { value: 'fail' } });
        assert.equal(failed.success, false);
        assert.equal(failed.error.message, 'deliberate local tool error');
        if (type === 'stdio') {
          await transportTest.test('same client id on two sockets stays isolated', async () => {
            await Promise.all(['pair-a', 'pair-b'].map(value => withPeer(port, async (peer, read) => {
              peer.write(toolFrame(name, value));
              const result = await read();
              assert.equal(result.id, 'same');
              assert.equal(result.result.content[0].text, value);
            })));
          });
          await transportTest.test('UTF-8 argument split inside a code point', () => withPeer(port, async (peer, read) => {
            const value = '中😀文';
            const frame = toolFrame(name, value);
            const split = frame.indexOf('😀') + 2;
            // 等待前一条完整命令回应，保证两半不会在同一 data 回调里解码。
            const probe = JSON.stringify({ command: 'listtools', id: 'probe', params: { name } }) + '\n';
            peer.write(Buffer.concat([Buffer.from(probe), frame.subarray(0, split)]));
            assert.equal((await read()).id, 'probe');
            peer.write(frame.subarray(split));
            assert.equal((await read()).result.content[0].text, value);
          }));
        }
        assert.equal((await command('shutdown', { name })).success, true);
        activeServices.delete(name);
        checks.push({ transport: type, ready: true, listtools: true, toolcall: true, toolErrorPreserved: true, shutdown: true });
      });
    }
    assert.equal(checks.length, 3);
    t.diagnostic('Bundled bridge verified on stdio, Streamable HTTP and SSE.');
    await t.test('concurrent startup shares discovery and cannot run tools before ready', async discovery => {
      const name = 'discovering';
      const entered = Promise.withResolvers();
      const release = Promise.withResolvers();
      const calls = [];
      const instance = server();
      instance.setRequestHandler(ListToolsRequestSchema, async () => {
        entered.resolve();
        await release.promise;
        return { tools: [{ name: 'echo', inputSchema: { type: 'object' } }] };
      });
      instance.setRequestHandler(CallToolRequestSchema, async request => {
        const text = request.params.arguments.value;
        calls.push(text);
        return { content: [{ type: 'text', text }] };
      });
      const { StreamableHTTPServerTransport } = mcpRequire('@modelcontextprotocol/sdk/server/streamableHttp.js');
      const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: randomUUID, enableJsonResponse: true });
      transports.push(transport);
      await instance.connect(transport);
      const endpoint = http.createServer((request, response) => transport.handleRequest(request, response));
      servers.push(endpoint);
      await new Promise(resolve => endpoint.listen(0, '127.0.0.1', resolve));
      const registration = { name, type: 'remote', connectionType: 'httpStream',
        endpoint: 'http://127.0.0.1:' + endpoint.address().port + '/mcp' };
      activeServices.add(name);
      assert.equal((await command('register', registration)).success, true);
      const starting = command('spawn', { name });
      const waiting = [starting];
      let overflow;
      let denied;
      try {
        await Promise.race([entered.promise, starting.then(() => assert.fail('spawn returned before discovery'))]);
        waiting.push(command('spawn', { name }));
        assert.equal((await command('list', { name })).result.ready, false);
        await discovery.test('a shorter deadline only settles the expiring socket', () => withPeer(port, async (peer, read) => {
          peer.write(JSON.stringify({ command: 'spawn', id: 'deadline-probe', params: { name, timeoutMs: 15000 } }) + '\n');
          const response = await read();
          assert.equal(response.id, 'deadline-probe');
          assert.equal(response.success, false);
          assert.match(response.error.message, /within 15s/);
        }));
        await discovery.test('disconnection removes only its own waiter', async () => {
          const closed = once(child, 'message', { signal: AbortSignal.timeout(5000) });
          await withPeer(port, async (peer, read) => {
            peer.write(JSON.stringify({ command: 'spawn', id: 'disconnect-probe', params: { name } }) + '\n' +
              JSON.stringify({ command: 'list', id: 'barrier', params: { name } }) + '\n');
            assert.equal((await read()).id, 'barrier');
          });
          assert.deepEqual((await closed)[0], { remaining: 2 });
        });
        while (waiting.length < 32) waiting.push(command('spawn', { name }));
        overflow = command('spawn', { name });
        denied = await command('toolcall', { name, method: 'echo', params: { value: 'before' } });
      } finally {
        release.resolve();
        for (const response of await Promise.all(waiting)) {
          assert.equal(response.success, true, response.error?.message);
          assert.equal(response.result.ready, true);
          assert.equal(response.result.toolCount, 1);
        }
      }
      assert.match((await overflow).error.message, /too many pending/i);
      assert.deepEqual(calls, []);
      assert.equal(denied.success, false);
      assert.match(denied.error.message, /not ready/i);
      assert.equal(denied.error.data.bridgeState, 'NOT_READY');
      const accepted = await command('toolcall', { name, method: 'echo', params: { value: 'after' } });
      assert.equal(accepted.result.content[0].text, 'after');
      assert.deepEqual(calls, ['after']);
      assert.equal((await command('shutdown', { name })).success, true);
      activeServices.delete(name);
    });
    await t.test('service discovery omits private connection settings', async () => {
      const marker = 'private-fixture-only';
      await withPeer(port, async (peer, read) => {
        peer.write(marker + '\n');
        const response = await read();
        assert.equal(response.error.code, -32700);
        assert.equal(JSON.stringify(response).includes(marker), false);
      });
      const registrations = [
        { name: 'preview-local', type: 'local', command: marker, args: [marker], cwd: marker, env: { FIXTURE: marker } },
        { name: 'preview-remote', type: 'remote', endpoint: 'http://127.0.0.1/' + marker,
          bearerToken: marker, headers: { 'X-Fixture': marker } },
      ];
      for (const registration of registrations) {
        assert.equal((await command('register', registration)).success, true);
      }
      const listing = await command('list', {});
      assert.equal(listing.success, true);
      assert.equal(JSON.stringify(listing).includes(marker), false);
      assert.equal(logs.includes(marker), false);
      for (const { name, type } of registrations) {
        const summary = listing.result.services.find(service => service.name === name);
        assert.equal(summary.type, type);
        assert.equal(summary.active, false);
        assert.equal(summary.ready, false);
        assert.equal(summary.toolCount, 0);
        assert.deepEqual(summary.tools, []);
        assert.equal(JSON.stringify(await command('list', { name })).includes(marker), false);
        assert.equal((await command('unregister', { name })).success, true);
      }
    });
    const local = { name: 'lifecycle', type: 'local', command: process.execPath, args: [__filename, '--stdio'], cwd: temporary };
    await t.test('stopping during startup settles every caller against the same generation', async () => {
      const name = 'stop-during-startup';
      activeServices.add(name);
      await withPeer(port, async (peer, _read, lines) => {
        const frames = [
          { command: 'spawn', id: 'first', params: { ...local, name } },
          { command: 'spawn', id: 'second', params: { name } },
          { command: 'unspawn', id: 'stop', params: { name } },
        ];
        // 同一帧批次触发停止，子进程无法在命令之间发布 ready。
        const replies = [];
        peer.write(frames.map(frame => JSON.stringify(frame) + '\n').join(''));
        for await (const [line] of on(lines, 'line', { signal: AbortSignal.timeout(5000) })) {
          const reply = JSON.parse(line);
          replies.push(reply);
          if (reply.id === 'stop') break;
        }
        assert.deepEqual(replies.map(reply => reply.id), ['first', 'second', 'stop']);
        assert.equal(replies[2].success, true);
        for (const reply of replies.slice(0, 2)) {
          assert.equal(reply.success, false);
          assert.match(reply.error.message, /stopped during startup/i);
        }
      });
      assert.equal((await command('shutdown', { name })).success, true);
      activeServices.delete(name);
    });
    await t.test('unnamed calls require a unique registration even when only one helper remains active', async () => {
      const names = ['routing-a', 'routing-b'];
      const params = { method: 'echo', params: { value: 'report-count' } };
      const spawnNamed = async name => {
        activeServices.add(name);
        assert.equal((await command('spawn', { ...local, name })).success, true);
      };
      try {
        await spawnNamed(names[0]);
        assert.equal((await command('toolcall', params)).result.content[0].text, '1');
        const invalid = [];
        for (const name of [null, '', '  ', false, 0, {}]) {
          invalid.push(await command('toolcall', { ...params, name }));
        }
        await spawnNamed(names[1]);
        invalid.push(await command('toolcall', params));
        const first = await command('toolcall', { ...params, name: names[0] });
        assert.equal((await command('unspawn', { name: names[0] })).success, true);
        invalid.push(await command('toolcall', params));
        const second = await command('toolcall', { ...params, name: names[1] });
        assert.equal(first.result.content[0].text, '2');
        assert.equal(second.result.content[0].text, '1');
        for (const result of invalid) {
          assert.equal(result.success, false);
          assert.equal(result.error.code, -32602);
        }
      } finally {
        for (const name of names) {
          await command('shutdown', { name });
          activeServices.delete(name);
        }
      }
    });
    await t.test('unused ready helper expires and a restarted helper owns a fresh idle period', async () => {
      const name = 'unused-helper';
      activeServices.add(name);
      assert.equal((await command('spawn', { ...local, name })).success, true);
      const reply = once(child, 'message', { signal: AbortSignal.timeout(5000) });
      child.send({ name });
      assert.equal((await reply)[0].active, false, 'unused helper was not reclaimed');
      assert.equal((await command('listtools', { name })).success, true);
      assert.equal((await command('spawn', { name })).success, true);
      const entry = (await command('list', {})).result.services.find(entry => entry.name === name);
      assert.ok(entry.lastUsed >= entry.created);
      assert.equal(entry.ready, true);
      assert.equal((await command('shutdown', { name })).success, true);
      activeServices.delete(name);
    });
    await t.test('helper idle collection skips pending spawn and tool and renews after reply', async () => {
      const name = 'busy-helper';
      activeServices.add(name);
      for (const operation of ['spawn', 'toolcall']) {
        const params = operation === 'spawn' ? { ...local, name } :
          { name, method: 'echo', params: { value: 'idle-boundary' } };
        await withPeer(port, async (peer, read) => {
          peer.write(JSON.stringify({ command: operation, id: 'helper-probe', params }) + '\n');
          const response = await read();
          assert.equal(response.success, true, operation + ' lost during idle collection');
          if (operation === 'toolcall') assert.equal(response.result.content[0].text, 'idle-boundary');
        });
        const entry = (await command('list', {})).result.services.find(entry => entry.name === name);
        assert.ok(entry.lastUsed >= entry.created, 'idle period was not renewed');
      }
      assert.equal((await command('shutdown', { name })).success, true);
      activeServices.delete(name);
    });
    for (const operation of ['spawn', 'toolcall']) {
      await t.test('idle timeout protects an outstanding ' + operation + ' and then recycles the socket', async () => {
        const name = 'idle-' + operation;
        activeServices.add(name);
        const params = operation === 'spawn' ? { ...local, name, timeoutMs: 180000 } :
          { name, method: 'echo', params: { value: 'long-task' } };
        if (operation === 'toolcall') assert.equal((await command('spawn', { ...local, name })).success, true);
        await withPeer(port, async (peer, read) => {
          const ended = once(peer, 'end', { signal: AbortSignal.timeout(5000) });
          peer.write(JSON.stringify({ command: operation, id: 'idle-probe', params }) + '\n');
          const result = await Promise.race([read(), ended.then(() => null)]);
          assert.ok(result, 'idle timer closed an active ' + operation);
          assert.equal(result.id, 'idle-probe');
          assert.equal(result.success, true);
          if (operation === 'spawn') assert.equal(result.result.ready, true);
          else assert.equal(result.result.content[0].text, 'long-task');
          peer.write(JSON.stringify({ command: 'list', id: 'done', params: { name } }) + '\n');
          assert.equal((await read()).id, 'done');
          await ended;
        });
        assert.equal((await command('shutdown', { name })).success, true);
        activeServices.delete(name);
      });
    }
    await t.test('unspawn preserves registration and permits immediate restart', async () => {
      const { name } = local;
      activeServices.add(name);
      assert.equal((await command('spawn', local)).success, true);
      assert.equal((await command('unspawn', { name })).success, true);
      const stopped = await command('list', { name });
      assert.equal(stopped.success, true);
      assert.equal(stopped.result.active, false);
      assert.equal(stopped.result.ready, false);
      const denied = await command('toolcall', { name, method: 'echo', params: { value: 'after stop' } });
      assert.equal(denied.success, false);
      assert.equal(denied.error.data.bridgeState, 'INACTIVE');
      assert.equal((await command('spawn', { name })).result.ready, true);
      assert.equal((await command('unregister', { name })).success, true);
      activeServices.delete(name);
      assert.equal((await command('listtools', { name })).success, false);
    });
    await t.test('re-registration only retires the helper on configuration change', async () => {
      const name = 'reload';
      const registration = { ...local, name, env: { FIXTURE: 'one' } };
      assert.equal((await command('register', registration)).success, true);
      assert.equal((await command('spawn', { name })).result.ready, true);
      assert.equal((await command('register', registration)).success, true);
      assert.equal((await command('list', { name })).result.ready, true);
      assert.equal((await command('register', { ...registration, env: { FIXTURE: 'two' } })).success, true);
      assert.equal((await command('list', { name })).result.active, false);
      assert.equal((await command('listtools', { name })).success, false);
      assert.equal((await command('shutdown', { name })).success, true);
      assert.equal((await command('list', { name })).success, false);
    });
    await t.test('reset settles pending tools and never restores a stopped registration', async () => {
      const name = 'reset-lifecycle';
      assert.equal((await command('spawn', { ...local, name })).result.ready, true);
      const pendingCall = command('toolcall', { name, method: 'echo', params: { value: 'wait-for-stop' } });
      assert.equal((await command('reset', {})).success, true);
      activeServices.clear();
      const result = await pendingCall;
      assert.equal(result.success, false);
      assert.match(result.error.message, /outcome unknown/i);
      assert.equal(result.error.data.bridgeState, 'HELPER_STOPPED');
      assert.equal((await command('list', { name })).success, false);
      assert.equal((await command('spawn', { ...local, name })).result.ready, true);
      assert.equal((await command('unspawn', { name })).success, true);
      assert.equal((await command('reset', {})).success, true);
      // 旧实现会在 100 ms 后无条件回填已清除的注册项。
      await new Promise(resolve => setTimeout(resolve, 250));
      assert.deepEqual((await command('list', {})).result.services, []);
    });
  } finally {
    for (const name of activeServices) {
      try { await command('shutdown', { name }); }
      catch (error) { t.diagnostic('Fixture shutdown failed: ' + error.message); }
    }
    socket?.destroy();
    child.kill('SIGTERM');
    await Promise.race([once(child, 'exit'), new Promise(resolve => setTimeout(resolve, 2000))]);
    for (const transport of transports) await transport.close();
    for (const endpoint of servers) { endpoint.closeAllConnections(); endpoint.close(); }
    fs.rmSync(temporary, { recursive: true, force: true });
  }
}
if (['--bridge', '--stdio'].includes(process.argv[2])) {
  childMode().catch(error => { console.error(error); process.exitCode = 1; });
} else {
  test('bundled MCP bridge preserves transport, tool and error semantics', { timeout: 60000 }, verifyBridge);
}
