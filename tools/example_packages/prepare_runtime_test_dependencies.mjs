import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath, pathToFileURL } from "node:url";

const repository = fileURLToPath(new URL("../../", import.meta.url));
const runtimes = {
  "account-book": "extensions/sidebar_account_book/resources/server_runtime",
  "pc-agent": "extensions/windows_control/resources/pc_agent/kiyori-pc-agent",
};

export function runtimeDependencyRoot(name) {
  if (!Object.hasOwn(runtimes, name)) throw new Error(`Unknown runtime test dependency set: ${name}`);
  return path.join(repository, "build/tooling/runtime-tests", name);
}

if (process.argv[1] && pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url) {
  const npm = process.env.npm_execpath;
  if (!npm || !fs.statSync(npm).isFile()) throw new Error("Run with npm run prepare:runtime-tests");
  for (const [name, source] of Object.entries(runtimes)) {
    const target = runtimeDependencyRoot(name);
    fs.mkdirSync(target, { recursive: true });
    // 消费真实运行时的唯一 manifest/lock；不在随包资源目录安装本机依赖。
    for (const file of ["package.json", "package-lock.json"]) {
      fs.copyFileSync(path.join(repository, source, file), path.join(target, file));
    }
    const result = spawnSync(process.execPath, [npm, "ci", "--prefix", target,
      "--ignore-scripts", "--no-audit", "--no-fund"], { stdio: "inherit", windowsHide: true });
    if (result.error) throw result.error;
    if (result.status !== 0) throw new Error(`Runtime test dependency installation failed: ${name} (${result.status})`);
  }
}
