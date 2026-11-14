import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";
import { once } from "node:events";
import { fileURLToPath } from "node:url";
import { runtimeDependencyRoot } from "./prepare_runtime_test_dependencies.mjs";

// 使用独立数据和回环随机端口，验证真实 Express 运行时，不读取用户账本。
test("account book runtime preserves SPA routes and CRUD after Express upgrade", { timeout: 20000 }, async () => {
  const source = fileURLToPath(new URL("../../extensions/sidebar_account_book/resources/server_runtime/", import.meta.url));
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "kiyori-account-book-test-"));
  let child;
  let closed;
  try {
    fs.copyFileSync(path.join(source, "server.cjs"), path.join(directory, "server.cjs"));
    fs.mkdirSync(path.join(directory, "public"));
    fs.writeFileSync(path.join(directory, "public/index.html"), "<main>Account book fixture</main>");
    child = spawn(process.execPath, ["server.cjs", "--host", "127.0.0.1", "--port", "0", "--data-file", path.join(directory, "entries.json")], {
      cwd: directory, windowsHide: true, stdio: ["ignore", "pipe", "pipe"],
      env: { ...process.env, NODE_OPTIONS: "", NODE_PATH: path.join(runtimeDependencyRoot("account-book"), "node_modules") },
    });
    closed = once(child, "close");
    const base = await new Promise((resolve, reject) => {
      let output = "";
      let errors = "";
      const timer = setTimeout(() => reject(new Error(`Runtime startup timed out: ${errors}`)), 10000);
      child.stderr.on("data", data => { errors += data; });
      child.stdout.on("data", data => {
        output += data;
        if (!output.includes("\n")) return;
        clearTimeout(timer);
        try { resolve(JSON.parse(output.split("\n")[0]).url); } catch (error) { reject(error); }
      });
      child.once("error", error => { clearTimeout(timer); reject(error); });
      child.once("exit", () => { clearTimeout(timer); reject(new Error(`Runtime exited: ${errors}`)); });
    });
    const request = async (route, method = "GET", body) => {
      const response = await fetch(`${base}${route}`, {
        method, headers: { "Content-Type": "application/json" },
        body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(5000),
      });
      return { status: response.status, body: await response.json() };
    };
    assert.equal((await request("/api/health")).body.entryCount, 0);
    for (const route of ["/", "/books/2026/november"]) {
      const response = await fetch(`${base}${route}`, { signal: AbortSignal.timeout(5000) });
      assert.equal(response.status, 200);
      assert.match(await response.text(), /Account book fixture/);
    }
    const created = await request("/api/entries", "POST", { title: "Lunch", amount: 12.5, type: "expense", date: "2026-11-14" });
    assert.equal(created.status, 200);
    assert.equal(created.body.entry.amount, 12.5);
    const id = created.body.entry.id;
    assert.equal((await request(`/api/entries/${id}`, "PUT", { title: "Dinner", amount: 15 })).body.entry.title, "Dinner");
    assert.equal((await request("/api/entries")).body.entries.length, 1);
    assert.equal((await request(`/api/entries/${id}`, "DELETE")).body.success, true);
    assert.equal((await request(`/api/entries/${id}`, "DELETE")).status, 404);
    assert.equal((await request("/api/entries")).body.entries.length, 0);
  } finally {
    if (child && child.exitCode === null && child.signalCode === null) child.kill();
    if (closed) await closed;
    assert.equal(path.dirname(directory), os.tmpdir());
    assert.ok(path.basename(directory).startsWith("kiyori-account-book-test-"));
    fs.rmSync(directory, { recursive: true, force: true });
  }
});
