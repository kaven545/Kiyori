---
title: 步骤 2：JavaScript workspace 与锁文件
status: resolved
document_type: implementation-step
For_Agent: 未经用户明确授权，不执行编译、构建、测试或发布命令
step: 2
depends_on:
  - 01_baseline_and_contracts.md
fork_repository: "git@github.com:Nyashiiro/Operit-follow-up.git"
last_reviewed: 2026-09-17
---

# 步骤 2：JavaScript workspace 与锁文件

[上一步：基线与构建契约](01_baseline_and_contracts.md) · [返回总计划](index.md) · [下一步：外部制品清单](03_external_artifact_manifest.md)

## 结论

2026-09-17 确定 **npm 是仓库自有 JavaScript 包的唯一包管理器**，原计划的 pnpm 迁移取消。
本步骤不再是待办，保留本文件以说明决策依据与当前边界。

## 决策依据

- npm 是唯一有实际锁文件、且已接入门禁的方案：根 `package-lock.json`、`apps/web-chat/package-lock.json`
  和 `extensions/toolpkg_wasm_demo/package-lock.json` 全部受跟踪，两条 CI lane 都执行 `npm ci`。
- `pnpm-workspace.yaml` 从未携带 `packages` 列表，也从未生成 `pnpm-lock.yaml`；
  其唯一内容 `allowBuilds: esbuild` 与根 `package.json` 的 `allowScripts` 完全重复。
- 两套包管理器同时存在会让 `node_modules` 安装树在一次 CI 任务中相互覆盖，
  这正是步骤 1 要消除的不确定输入。
- 迁移到 pnpm 需要同时改写三个 lockfile、两条 workflow、`pr_check.py` 路径触发器和
  `tools/example_packages` 的安装树复用逻辑，收益不足以抵消风险。

## 当前实现

- 根 `package.json` 持有私有开发工具依赖与 `build:*` / `test:*` 脚本入口。
- `web-chat` 与 `extensions/toolpkg_wasm_demo` 各自持有独立 manifest 和 lockfile，
  由 `npm --prefix <目录> ci` 安装，不进入根安装树。
- `tools/mcp_bridge` 使用 npm 串联自己的 build、bundle 和 copy 脚本。
- `tools/example_packages/sync_example_packages.py` 复用根 npm 安装树，不另行安装依赖。
- 仓库不再包含 `pnpm-workspace.yaml`；`.github/workflows/android-build.yml` 的路径过滤器与
  `ci/script/pr_check.py` 的 `TOOLPKG_PATTERNS` 同步删除了该路径。

## 保留的边界

- 第三方源码、Git 子模块、用户模板和独立 examples 不由根 manifest 管理。
- 受管理包的隐式可见依赖尚未逐个审计；`npm ci` 的扁平 `node_modules` 不阻止未声明 import。
- 尚未引入静态检查阻止受管理目录出现 `pnpm-lock.yaml` 或 `yarn.lock`。

## 验证

- `npm ci --no-audit --no-fund` 与 `npm --prefix web-chat ci` 在两条 workflow 中已长期执行。
- 本轮未重新执行 Node 侧安装与打包命令，仅删除无消费者的 `pnpm-workspace.yaml` 及其路径引用。
