import fs from "node:fs/promises";
import path from "node:path";
import { randomUUID } from "node:crypto";
import { fileURLToPath } from "node:url";

const webRoot = fileURLToPath(new URL("..", import.meta.url));
const readerRoot = path.resolve(webRoot, "../..");
const dist = path.join(webRoot, "dist");
const target = path.join(readerRoot, "app/src/main/assets/web/vue");

async function optionalStat(file) {
  try { return await fs.lstat(file); }
  catch (error) { if (error.code === "ENOENT") return null; throw error; }
}

async function checkTree(directory) {
  const stat = await fs.lstat(directory);
  if (stat.isSymbolicLink() || !stat.isDirectory()) throw new Error(`拒绝非普通目录：${directory}`);
  for (const entry of await fs.readdir(directory, { withFileTypes: true })) {
    const file = path.join(directory, entry.name);
    if (entry.isSymbolicLink()) throw new Error(`拒绝链接资源：${file}`);
    if (entry.isDirectory()) await checkTree(file);
    else if (!entry.isFile()) throw new Error(`拒绝特殊资源：${file}`);
  }
}

async function sync() {
  // 只允许替换本 reader 目录下的固定生成目标，不跟随 junction 或符号链接。
  if (await fs.realpath(readerRoot) !== readerRoot) throw new Error("阅读器根目录包含链接");
  await checkTree(dist);
  const html = await fs.readFile(path.join(dist, "index.html"), "utf8");
  if (!html.trim()) throw new Error("构建入口为空，保留原资源");
  await checkTree(path.join(dist, "assets"));
  let parent = readerRoot;
  for (const part of ["app", "src", "main", "assets", "web"]) {
    parent = path.join(parent, part);
    const stat = await optionalStat(parent);
    if (stat && (stat.isSymbolicLink() || !stat.isDirectory())) throw new Error(`拒绝链接目标：${parent}`);
    if (!stat) await fs.mkdir(parent);
  }
  const existing = await optionalStat(target);
  if (existing) await checkTree(target);
  const staged = await fs.mkdtemp(path.join(parent, ".vue-stage-"));
  const backup = path.join(parent, `.vue-backup-${randomUUID()}`);
  try {
    await fs.cp(dist, staged, { recursive: true });
    await checkTree(staged);
    if (existing) await fs.rename(target, backup);
    try { await fs.rename(staged, target); }
    catch (error) {
      // 安装失败时恢复旧输入；恢复本身失败则保留备份并显式报告，不能吞错后继续打包。
      if (existing) {
        try { await fs.rename(backup, target); }
        catch (restoreError) { throw new AggregateError([error, restoreError], `资源恢复失败，备份保留在 ${backup}`); }
      }
      throw error;
    }
    if (existing) await fs.rm(backup, { recursive: true });
    console.log(`已同步阅读器 Web 资源：${target}`);
  } finally {
    await fs.rm(staged, { recursive: true, force: true });
  }
}

await sync();
