import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { spawnSync } from "node:child_process";

async function fixture(t) {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "kiyori-reader-web-sync-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const reader = path.join(root, "reader");
  const web = path.join(reader, "modules/web");
  const target = path.join(reader, "app/src/main/assets/web/vue");
  await fs.mkdir(path.join(web, "scripts"), { recursive: true });
  await fs.mkdir(path.join(web, "dist/assets"), { recursive: true });
  await fs.mkdir(target, { recursive: true });
  await fs.writeFile(path.join(web, "package.json"), '{"type":"module"}\n');
  await fs.copyFile(new URL("sync.js", import.meta.url), path.join(web, "scripts/sync.js"));
  await fs.writeFile(path.join(web, "dist/index.html"), '<script type="module" src="./assets/new.js"></script>');
  await fs.writeFile(path.join(web, "dist/assets/new.js"), "new bundle");
  await fs.writeFile(path.join(target, "old.js"), "previous bundle");
  const env = { ...process.env };
  delete env.GITHUB_ENV;
  return { root, reader, web, target, run: () => spawnSync(process.execPath, [path.join(web, "scripts/sync.js")], { env, encoding: "utf8" }) };
}

test("本地构建替换旧包且保留其他 Web 资源", async (t) => {
  const f = await fixture(t);
  const neighbour = path.join(f.target, "../help.txt");
  await fs.writeFile(neighbour, "keep");
  const result = f.run();
  assert.equal(result.status, 0, result.stderr);
  assert.equal(await fs.readFile(path.join(f.target, "assets/new.js"), "utf8"), "new bundle");
  await assert.rejects(fs.stat(path.join(f.target, "old.js")), { code: "ENOENT" });
  assert.equal(await fs.readFile(neighbour, "utf8"), "keep");
  assert.equal(await fs.readFile(path.join(f.web, "dist/assets/new.js"), "utf8"), "new bundle");
  assert.deepEqual((await fs.readdir(path.dirname(f.target))).sort(), ["help.txt", "vue"]);
});

test("缺失构建入口时退出失败并保留旧包", async (t) => {
  const f = await fixture(t);
  await fs.unlink(path.join(f.web, "dist/index.html"));
  assert.notEqual(f.run().status, 0);
  assert.equal(await fs.readFile(path.join(f.target, "old.js"), "utf8"), "previous bundle");
});

test("拒绝构建资源中的目录链接且不触碰外部目标", async (t) => {
  const f = await fixture(t);
  const outside = path.join(f.root, "outside");
  await fs.mkdir(outside);
  await fs.writeFile(path.join(outside, "keep.txt"), "keep");
  await fs.symlink(outside, path.join(f.web, "dist/assets/linked"), process.platform === "win32" ? "junction" : "dir");
  const result = f.run();
  assert.notEqual(result.status, 0);
  assert.match(result.stderr, /拒绝链接资源/);
  assert.equal(await fs.readFile(path.join(f.target, "old.js"), "utf8"), "previous bundle");
  assert.equal(await fs.readFile(path.join(outside, "keep.txt"), "utf8"), "keep");
});
