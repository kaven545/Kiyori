---
title: Kiyori 构建系统重构总计划
status: draft
document_type: refactoring-plan-index
execution_policy: 遵循当前任务授权与根 AGENTS.md；草稿不授予发布或设备权限
last_reviewed: 2026-08-14
---

# Kiyori 构建系统重构总计划

本目录是构建系统重构的工作草稿，不代表已经发布或最终确定的实现。每个编号文件对应一个可独立审查和提交的最小步骤，后一步只依赖已经完成的前一步。

## 当前实现与草稿边界

2026-11-22 已按 [Android 专注决策](../../doc-src/decisions/0009_android_focus_and_flutter_retirement.md)
退役 Flutter 与其他产品平台接入。下文日期记录中的 hybrid/Windows 产物和其他平台路径只作历史证据，
不构成继续适配要求；当前工具与构建入口以 [Android 专注专项](../android_focus/index.md)为准。

2026-09-06 的当前实现使用 npm lockfile、项目 `.venv`、九个 Android 模块，以及
`buildSrc` 自定义任务；宿主工具保留在 `tools/<职责>`。下文 pixi、`ci/tools`、
`tools_built-in`、新 feature 模块和 QA/Release 变体均是草稿目标，不是已存在入口。
尚未实施的目录不通过 `.gitkeep` 预建。本轮已落地部分见
[仓库规范化记录](../kiyori_architecture_refactor/23_repository_structure_and_build_logic.md)，
开发者应按 [构建指南](../../doc-src/dev-core/BUILDING.md) 执行当前命令。

## 目标

### 2026-10-09 平台产物集中与取消历史复制

本节记录当天前一轮的产物接线与验证。后续用户授权全仓目录整理及全部提交推送，
当前 native 目录归位、输入迁移、磁盘审计/删除阻塞与最终 Git 交付统一见
[全项目目录审计](../kiyori_architecture_refactor/24_repository_layout_and_cleanup.md)。
下述“无提交/推送”及产物摘要只描述前一轮观察，不作为后续交付状态。

- 本轮基线：`main` / `d8ce128a88ca92b657b1495e3bd0b1ff48e5f942`，起点工作区干净。
- 目标：Android 与 Windows 可安装产物进入根 `build/<平台>/`，同目标覆盖；取消 APK
  摘要归档和第二份包，明确 Linux/macOS/iOS 的后续路径合同。
- 范围：根 Gradle 模块输出约定、Android 核验旁车、Windows CMake/探针、脚本/CI 消费路径、
  构建与布局权威文档；不改变业务、版本、签名、设备、远端或 libraries/terminal gitlink。
- 计划与风险：先集中模块输出与路径消费方，再行为测试和串行 Android/Windows 实构建，
  最后核对并清理旧生成 APK；保留源码输入、缓存和具有独立用途的恢复基线。目录移动可能
  触发一次缓存重物化；使用标准 layout.buildDirectory，避免复制任务与第二产物 owner。
- 回滚：还原本轮源码路径约定后可重建旧位置；被清理生成包不做历史备份。
- 验收：主 APK 新路径与身份/摘要/签名一致；无摘要目录/复制 APK；Windows 完整 bundle
  生成在新路径；相关测试、文档与 CI 路径接线核对通过。
- 实际验证：41 项定向行为测试通过；正式准备 PASS；568 份文档零问题，双语变更段落
  宽屏/窄屏预览正常。新路径 native 构建 6m15s/239 tasks；hybrid 8m14s/292 tasks；
  最终恢复 native 1m46s/239 tasks。两模式均通过身份、V2 签名、ZIP/ELF 16 KiB、
  C++ 符号闭合与辅助 APK 审计；最终 Ubuntu 打包检查通过。
- 最终主 APK：`build/android/app/outputs/apk/debug/app-debug.apk`，579358843 bytes，
  SHA-256 `0664b7ed5b2f3f7af802d186d1dc8aa64a8865c7b88aa1f0c8433bf9a0bf9ab3`，
  `com.kiyori / 0.1.0 / 1 / arm64-v8a`；核验旁车同目录，工作区 dirty 如实记录。
- Windows 完整 bundle 已实构建至 `build/windows/x64/runner/Debug/`，核对 EXE、
  Flutter Engine、FFI DLL 和 data/assets。未运行产品 UI、设备安装或远端 Actions；
  Linux/macOS/iOS 为路径合同，尚未接入真实打包入口。
- 清理受阻：旧 `apps/android/build`、`build/artifacts/android` 和
  `apps/kiyori/build/windows` 共 6532589142 bytes，均无跟踪文件/重解析点，
  但递归删除以及缩小到三份精确旧 APK 的删除均被工具策略拒绝（`blocked by policy`）。
  它们当前仍在磁盘，构建链已不再生成/消费；不能声称历史包已清理。
- 本轮状态：实现与本地构建核验完成，旧生成目录清理待用户本机执行，因此任务部分完成。
  无提交、推送、部署；libraries/terminal 源码/gitlink 不变。新鲜克隆检查仅适用于候选提交，
  本轮未创建候选提交；本机没有 actionlint/Ruby/PyYAML，不宣称 YAML 专项/远端 CI 通过。

#### 本轮 README 变更说明

- 目标读者：从源码构建并查找安装包的用户和贡献者。
- 变更理由：构建输出路径改变，根上手命令旁的旧 APK 位置需要同步。
- 权威来源：根 build.gradle.kts 的 layout.buildDirectory 与 BUILDING/平台输出合同。
- 排版验证：只替换两种语言各一处代码路径；568 文件结构检查零问题。两版变更段落均以
  1280/390 px 视口渲染并查看，代码路径正常换行，无横向溢出。
- 双语核对：中英文均指向同一 build/android/app/outputs/apk/debug/app-debug.apk；其余说明不变。

仓库需要为 JavaScript assets、外部二进制、Android 模块、APK 变体和补丁发布建立唯一且可审计的构建输入。

用户可见能力、数据和对外接口保持稳定。内部构建入口完成迁移后，旧 npm 命令、旧 Gradle build type、目录扫描和过期说明会被删除。

## 步骤

1. [基线与构建契约](01_baseline_and_contracts.md)：记录现状，确定清单格式、工具版本和用户接口不变量
2. [JavaScript workspace 与锁文件](02_js_workspace_and_lockfile.md)：已结案，确定 npm 为唯一包管理器
3. [外部制品清单](03_external_artifact_manifest.md)：登记 AAR、JAR、JNI、models 和 subpack 的来源与所有者
4. [Gradle 输入规范化](04_gradle_input_normalization.md)：移除宽泛依赖扫描与不明确的 `.so` 选择规则
5. [工具目录迁移](05_tooling_directory_migration.md)：将脚本、宿主工具和应用内置工具迁入职责明确的目录
6. [pixi 与资产准备入口](06_pixi_and_asset_preparation.md)：统一 JS assets、制品校验和环境报告入口
7. [Android 能力契约](07_android_capability_contracts.md)：在现有 `:app` 内收束媒体、语音和导出边界
8. [Feature 模块隔离](08_feature_module_isolation.md)：将能力实现与制品移动到唯一 Android library 所有者
9. [变体、调试边界、签名与版本身份](09_variants_signing_and_versioning.md)：建立受控组合并隔离 debug 与 release 能力
10. [调试接口注册与数据救援 Shell](10_debug_interface_registry_and_data_rescue_shell.md)：移除外部通用执行并补充可扩展的内部调试入口
11. [APK 审计与补丁链](11_apk_audit_and_patch.md)：建立 APK 身份审计和补丁发布硬约束
12. [QA ADB 离线模拟](12_qa_adb_offline_simulation.md)：验证插件市场、差量更新和应用内弹窗通知推送
13. [构建流水线契约与平台适配](13_build_pipeline_contract_and_adapters.md)：为可视化 CI 和 GitHub Actions 提供稳定阶段边界
14. [文档同步与旧路径清理](14_documentation_and_cleanup.md)：更新正式开发文档并删除迁移期入口

## 构建流水线段落

构建由以下稳定阶段组成。平台可以隐藏未被 profile 选中的阶段，但不能改变阶段职责或依赖。

### 输入校验

1. `source_validate`：检查源码状态、配置 schema、批准变体和路径引用

### 环境与依赖准备

2. `environment_prepare`：准备固定工具链并输出环境报告
3. `dependency_prepare`：执行 npm 冻结安装（`npm ci`）并确认 Gradle 输入
4. `asset_prepare`：生成 web-chat、toolpkg、bridge assets 和清单
5. `artifact_verify`：校验 AAR、JAR、JNI、models 与 subpack

### 构建

6. `static_verify`：执行 profile 明确要求的静态检查
7. `test_execute`：执行 profile 明确要求的单元测试或集成测试
8. `android_assemble`：构建指定且已批准的 APK 或 AAB 变体

### 产物验证

9. `package_audit`：检查 APK 身份、签名、ABI、Manifest、assets 与 native 库
10. `qa_verify`：执行插件市场、差量更新、应用内弹窗通知推送的 ADB 离线模拟与 official-test 验证

### 补丁与发布

11. `patch_prepare`：校验基础与目标 APK，并生成、重建和核对补丁
12. `publish`：在明确授权下发布完整包、补丁、元数据和审计报告

`verify`、`build`、`qa` 与 `release` profile 显式选择上述阶段。每个阶段只调用一个 pixi task，并通过结构化报告交付状态与产物。

这些拟议 profile 必须保留完整的编译、构建、测试、审计、补丁和发布能力。执行权限来自当前
任务与项目规则，文档元数据不参与 profile 选择，也不改变构建脚本行为。

## QA debug 与 release 边界

- `qaFullDebug` 与 `qaLiteDebug` 是全量调试测试包，允许外部 ADB 提交代码、脚本路径和调试命令，以支持探索性与全自动调试
- QA debug 同时提供具名接口，用于稳定执行 ToolPkg 调试、包刷新、DSL dump 和 QA 场景
- `qaFullRelease` 保留 QA applicationId、QA release 签名、固定 official-test 服务配置、应用内部 Shell 和 release support 接口，但不包含外部 ADB 通用执行或任意 endpoint
- `prodFullRelease` 包含正式身份、正式服务配置、应用内部 Shell 和同一组 release support 接口
- 通用执行 receiver 与具名调试网关都只通过 debug source set、debug Manifest 和 debug 专属依赖引入
- 应用内部 ADB/Shell 模式继续使用内部 Shell executor，不受外部调试入口变化限制
- release 只保留日志输出、数据救援等明确注册的 external support command，并拒绝普通应用 UID 调用
- release 限制通过不编译 QA debug 通用执行实现、不合并 debug Manifest、不打包 debug assets、不解析 debug 依赖和不接受本机明文 endpoint 实现
- APK 审计必须检查 release 的 Manifest、DEX、action 字符串、assets、依赖图和网络配置，不能只检查 `BuildConfig.DEBUG`

## 执行约束

- 同一类输入只能有一个受版本控制的事实来源
- 每个二进制、asset 和 native 库只能有一个消费模块
- 文件缺失、hash 不符、签名不符、版本不递增或变体未批准时直接终止
- Gradle 不安装 JS 或 Python 依赖，不下载业务制品，也不发布网络资产
- QA debug 明确包含面向外部 ADB 的通用代码、脚本和调试命令执行入口
- 所有 release APK 不包含通用执行 receiver、QA debug 网关、debug assets 或 client secret
- 所有 release APK 都包含受限 external support 网关，并至少提供日志输出、数据救援路径和数据快照导出
- prod release 不包含 QA endpoint 与测试 OAuth 配置

## 目标模块目录

```text
/
	apps/android/
	ci/
		script/
		tools/
	core/
		capability-api/
	feature/
		media/
		speech/
		export/
	tools_built-in/
```

`:app` 保持为 application 壳。capability API 提供稳定契约，三个 feature 目录分别提供普通 Android library。

## 完成标记

每个步骤完成代码修改、文档同步和该步骤要求的验证后，在对应文件的一级标题末尾添加 `[DONE]`。只有十四个步骤都完成，才能归档本目录。
