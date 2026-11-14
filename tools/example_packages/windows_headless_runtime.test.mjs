import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import path from "node:path";
import { runtimeDependencyRoot } from "./prepare_runtime_test_dependencies.mjs";

// 使用生产会话投影和真实 xterm；仅替换 PTY 边界，绝不启动宿主命令或服务。
test("PC session projects ANSI, alternate buffers and resize with the pinned headless terminal", async t => {
  const source = fileURLToPath(new URL("../../extensions/windows_control/resources/pc_agent/kiyori-pc-agent/src/services/process-service.js", import.meta.url));
  const sourceRequire = createRequire(source);
  const dependencyRequire = createRequire(path.join(runtimeDependencyRoot("pc-agent"), "package.json"));
  const callbacks = {};
  const sizes = [];
  const pty = {
    pid: 123, onData(callback) { callbacks.data = callback; }, onExit(callback) { callbacks.exit = callback; },
    resize(cols, rows) { sizes.push([cols, rows]); }, kill() { callbacks.exit({ exitCode: 0 }); },
  };
  const context = vm.createContext({ module: { exports: {} }, process, Buffer, setTimeout, clearTimeout,
    require: name => name === "node-pty" ? { spawn: () => pty } : name === "child_process" ? {
      spawn() { throw new Error("Host processes are forbidden in the headless runtime regression"); },
    } : name === "@xterm/headless" ? dependencyRequire(name) : sourceRequire(name),
  });
  vm.runInContext(fs.readFileSync(source, "utf8"), context, { filename: source });
  const service = context.module.exports.createProcessService({ projectRoot: process.cwd(), logger: { info() {}, error() {} } });
  t.after(() => service.terminateAllSessions());
  const { sessionId } = service.startSession("cmd", "");
  const screen = () => service.readSession(sessionId, { viewMode: "screen" });
  callbacks.data("\x1b[2J\x1b[Hhello\r\n\x1b[31m红色\x1b[0m");
  assert.equal((await screen()).stdout, "hello\n红色");
  callbacks.data("\x1b[1;1H\x1b[2Kupdated");
  assert.equal((await screen()).stdout, "updated\n红色");
  callbacks.data("\x1b[?1049h\x1b[Halternate");
  assert.equal((await screen()).altScreen, true);
  assert.equal((await screen()).stdout, "alternate");
  callbacks.data("\x1b[?1049l");
  assert.equal((await screen()).altScreen, false);
  assert.equal((await screen()).stdout, "updated\n红色");
  service.resizeSession(sessionId, { cols: 80, rows: 24 });
  const resized = await screen();
  assert.deepEqual(sizes, [[80, 24]]);
  assert.equal(resized.screenCols, 80);
  assert.equal(resized.screenRows, 24);
  assert.equal(resized.stdout, "updated\n红色");
});
