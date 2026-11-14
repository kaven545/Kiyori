# Kiyori 仓库布局

本文说明 Kiyori 根目录、Gradle 模块、子模块、生成目录和本机构建输入的职责。目录是否可以删除应由 Git 跟踪状态、忽略规则、构建来源和进程占用共同判断，不能只依据名称。

跨平台基础接入增加 `apps/kiyori`、`apps/flutter_module`、`packages/`、`crates/`、
Cargo/pub workspace 和根 `toolchains.json`；目标归属及过渡目录退出条件见
[跨平台目录规范](cross_platform_repository_layout.md)。当前原生模块仍负责主产品业务；
显式混合 Debug 构建另含 `:flutter` 与 `:flutterFoundation`，普通构建包含下列十三个模块。

## 根目录总览

```text
Kiyori/
├── .github/              GitHub Actions、Issue 与 PR 模板
├── apps/
│   ├── android/          Android 主应用
│   ├── flutter_module/   显式 Add-to-app 过渡入口
│   ├── kiyori/           Flutter 五平台 runner，当前优先 Windows
│   └── web-chat/         React、Vite 与 TypeScript WebChat
├── buildSrc/             Gradle 自定义任务实现与行为测试，不进入 APK
├── ci/                   可复现检查、脚本与测试
├── config/               机器可读架构与工程合同
├── crates/               Rust workspace，领域核心、FFI 与共享搜索
├── docs/                 正式文档、任务计划、资源与许可证
├── extensions/           内置扩展、脚本与 ToolPkg 示例
├── gradle/               Gradle Wrapper 与版本目录
├── libraries/
│   ├── dragonbones/      DragonBones Android/JNI 模块
│   ├── fbx/              FBX Android/JNI 模块
│   ├── llama/            llama.cpp Android/JNI 模块
│   ├── mmd/              MMD Android/JNI 模块
│   ├── mnn/              MNN Android/JNI 模块
│   ├── nightmare/        固定 Nightmare 原版、Foxlet 与图片生成兼容层
│   ├── quickjs/          QuickJS Android/JNI 模块
│   ├── reader/           固定 Legado MD3 源码、book 与 rhino 内嵌模块
│   ├── shower/           Shower 虚拟显示客户端模块
│   └── terminal/         KiyoriTerminalCore Git 子模块
├── packages/             Dart workspace 的共享展示、FFI 与平台协议
└── tools/
    ├── cmake/            跨模块 CMake 支持
    └── …                 开发、构建与诊断工具
```

本机生成区与源码区分开：`build/<平台>/` 保存当前编译/安装产物，根 `.cxx/android/<模块ID>/`
保存 native staging 与下载源码，`work/` 只保存显式实验和短期报告。
使用 `tools/environment/repository_inventory.py` 可递归统计全部文件夹、文件字节与链接；
它不跟随 Junction/符号链接、不包含 Git 对象、不删除内容，读取错误会非零退出。

根 `settings.gradle.kts` 当前声明十三个 Android 模块：

```text
:app
:dragonbones
:terminal
:mnn
:nightmare
:llama
:mmd
:fbx
:showerclient
:quickjs
:reader
:reader:book
:reader:rhino
```

## 主要目录

### `apps/android/`

主 Android application 模块。它负责应用壳、浏览器、AI 集成、设置、下载、播放器宿主、工具系统、Android 资源和最终 APK 组装。

模块逻辑名称由根 settings 显式映射到物理目录，`:app` 对应 `apps/android/`，
`:showerclient` 对应 `libraries/shower/`；其他库的逻辑名称与目录末级名称一致。
移动目录不会改变既有 Gradle 任务名称。

设备 JS 合同资产位于 `src/androidTest/js/`，按 `runtime/browser`、`runtime/ffmpeg`、
`runtime/javascript` 与 `platform/tts_cleaner`、`platform/waifu_splitter` 划分，
共享测试 harness 只有 `lib/harness.js`。这不是 JVM 包树，也不是 APK 生产 assets；
ADB runner 显式选择入口并先 bundle，文档示例与相对依赖必须随路径迁移闭合。
探针反射当前类或保留的兼容类，不靠测试目录名称推断 Java 身份或 application ID。

主源码位于 `src/main/java/com/kiyori/`，按已有职责归入 `app`、`feature`、`runtime`、
`data`、`ui`、`design`、`capability`、`integration` 和 `platform`。
工具箱目录与偏好留在 `feature/toolbox`；音乐呈现归入其 `music/` 子包，参数工作台按
`screens/<领域>/` 划分，继续复用 `ui/components` 的表单、输入、section 与完整输出。
`src/compatibility/java/` 与 `src/compatibility/aidl/` 保存仍受 Android 系统组件、
JNI/AIDL、插件 Java 桥及持久化类型约束的稳定身份；这些源码由主 source set 编译。
Gradle namespace 和这些稳定类名目前保留原值，applicationId 为 `com.kiyori`。

`apps/android/build.gradle.kts` 配置第三方制品净化、ToolPkg 生成、native 输入验证、单 launcher 检查和 APK runtime packaging 验证。拆分构建实现时必须保持任务输入、输出和验证合同不变。

自定义任务类型由 [`buildSrc/`](../../../buildSrc/README.md) 持有；应用脚本只注册这些
任务、供应固定输入并连接 Android Variant Sources。播放器输入/包体断言和依赖净化配置仍由
app 持有。运行时包层次与依赖方向见 [仓库与源码架构](../architecture/repository_architecture.md)。

### `buildSrc/`

Gradle 自动编译的辅助工程，源码采用 `com.kiyori.buildlogic.tasks` 包；任务类与文件同名。
生产白名单归档、Rust/NDK 构建、Mihomo 准备和 launcher 检查可以在独立测试中验证。
该目录没有 Android 插件或运行时业务依赖，测试版本复用根 version catalog。
`buildSrc` 变更会触发 Gradle 脚本重新配置，CI 按完整 Android 构建范围处理。

### `ci/`

仓库级可复现检查入口。`ci/script/` 保存检查与准备脚本，`ci/test/` 保存相应单元测试。GitHub Actions 负责准备外部工具链并调用这些入口；详细合同见 [`ci/README.md`](../../../ci/README.md)。

### `config/`

机器可读架构和关键文件合同，包括模块所有权、稳定标识、关键哈希及边界检查输入。修改受保护文件时必须同步核对相应清单。

### `docs/`

文档总入口见 [`docs/README.md`](../../README.md)。`doc-src/` 是长期正式文档源，`TODO/` 保存专项计划和待验收状态，`assets/` 保存文档资源。

### `extensions/`

脚本、ToolPkg、WASM、桌面代理和集成示例。部分目录同时提交 TypeScript 源码和确定性生成的 JavaScript/分发文件；修改时必须使用对应构建入口验证生成结果一致。

### `libraries/terminal/`

[KiyoriTerminalCore](https://github.com/Kiyori-CN/KiyoriTerminalCore) Git 子模块，也是 `:terminal` Gradle 模块。父仓库只记录固定 gitlink；修改和交付时必须先完成子模块审计、提交和推送，再更新父仓库 gitlink。

### `tools/`

保存仓库开发、构建、诊断和资产生成工具，包括示例包同步、native ripgrep、Shower 工具、MCP bridge 和其他宿主辅助入口。

`tools/anima/` 另保存 Anima 的共用 C++ 数值内核：宿主验证器和 Android
`libraries/mnn/anima.cmake` 编译同一份源码，避免复制两套数学实现。Gradle/native
模块所有权仍在 `libraries/mnn/`；模型、SDK、编译缓存与实验报告均不属于该源码目录。

完整目录、入口与副作用见 [工具索引](../../../tools/README.md)。本地化脚本位于
`tools/localization/`，环境检查/修复位于 `tools/environment/`。工具不因被 CI 调用就迁入
`ci/`；CI 编排仍调用其唯一入口。既有 [工具重整记录](../../TODO/tools_directory_reorganization/index.md)
维护迁移证据，[构建系统草稿](../../TODO/refactor_building_sys/index.md) 描述尚未实施的额外变更。

### `apps/web-chat/`

React、Vite 和 TypeScript 前端。源码位于 `apps/web-chat/`，生成的 `apps/web-chat/dist/` 与同步到 Android assets 的内容均为构建输出，不提交到 Git。

## Native 与功能模块

- `libraries/dragonbones/`：DragonBones 骨骼动画与 JNI 渲染。
- `libraries/fbx/`：基于 ufbx 的 FBX 解析与渲染集成。
- `libraries/llama/`：llama.cpp 本地大语言模型运行时。
- `libraries/mmd/`：MMD 模型、Bullet 物理与渲染集成。
- `libraries/mnn/`：MNN 本地推理与语音相关 native 能力。
- `libraries/quickjs/`：QuickJS JNI runtime 与宿主桥。
- `libraries/shower/`：Shower 虚拟显示、输入、截图和视频客户端。

这些模块的 `build/` 与 `.cxx/` 是可再生成输出，但模块源码、固定第三方源码、CMake 配置和打包输入不是缓存。

## Git 子模块

根 `.gitmodules` 只声明 `libraries/terminal/`：常规 Android 构建所需的 KiyoriTerminalCore。
旧 Operit 夜间补丁工具及其未初始化的 release gitlink 已退役；当前 APK 构建与审计
使用 `tools/cross_platform/`，不维护上游自动发布链。

不得直接删除 gitlink 路径或把未初始化子模块误判为无用空目录。

## 本地生成目录

以下内容通常被 Git 忽略并可由工具重新生成：

- `.gradle/`、`.gradle-user-home-*/`、`.kotlin/`
- 根 `build/android/<Gradle模块ID>/` 与 `build/windows/` 是当前平台编译/产物入口；
  安装包位置与其他平台的接线边界见[平台输出合同](cross_platform_validation.md#产物模式与命名)
- 构建逻辑 `buildSrc/build/`、Flutter 工具内部 `apps/kiyori/build/` 和独立工具工程的 `build/`
- 根 `.cxx/android/<Gradle模块ID>/staging/`：CMake/Ninja 配置，必须在 Gradle 临时 build 之外
- 根 `.cxx/android/<Gradle模块ID>/sources/`：固定下载源码与归档；编译目录另按配置/ABI 隔离
- `node_modules/`、`apps/web-chat/node_modules/`、`apps/web-chat/dist/`
- Python `__pycache__/` 与 `*.pyc`
- `target/`（根 Cargo workspace；代码搜索位于 `crates/`）
- `work/` 中经确认无恢复价值的临时审计产物

迁移前的 `apps/android/build/`、`libraries/*/build/`、模块 `.cxx/`、
`apps/android/src/main/cpp/.cxx/` 和 `build/artifacts/` 是旧生成路径，当前主构建不再消费。
先核对输入与进程后按精确清单清理；它们存在不表示仍是有效构建入口。

清理前必须确认没有 Gradle、Kotlin、CMake、Node、Python 或 IDE 进程正在使用目标。Windows 下还要检查 Junction、符号链接和其他 reparse point，避免递归操作越过仓库边界。

## 受保护的本地构建输入

以下路径虽然通常被 Git 忽略，但可能是构建所需的本机输入，不能通过通用清理命令删除：

- `apps/android/libs/`：固定 AAR/JAR 输入。
- `apps/android/libs/office-runtime-arm64/`：默认的已验证办公运行时，不能存放在临时 `work/`。
- `apps/android/src/main/assets/models/`：本地语音或推理模型。
- `apps/android/src/main/assets/subpack/`：Android/Windows 子包。
- `apps/android/src/main/jniLibs/`：由依赖准备流程物化的 native 库。
- `.venv/`：仓库自有 Python 检查入口使用的本地环境。

这些输入应由正式依赖准备脚本、固定来源、哈希和许可证合同管理。`git clean -X` 会同时列出缓存与这些输入，因此不适合作为本仓库的一键清理方式。

## 命名原则

命名遵循对应生态，不把多语言仓库统一改成同一种大小写风格：

| 对象 | 约定 | 示例与保留边界 |
| --- | --- | --- |
| 根入口 | 生态标准文件名 | `README.md`、`AGENTS.md`、`CONTEXT.md`、`LICENSE`、Wrapper、`buildSrc` |
| Android 模块 | 稳定的小写职责名 | `app`、`quickjs`、`showerclient`；模块 ID 不为排版改名 |
| Kotlin/Java 包 | 小写领域层级，与目录相符 | `com.kiyori.platform.permission` |
| Kotlin/Java 文件 | 主要类型的 PascalCase 名称；扩展/组合文件使用明确主题 | `BuildNativeRipgrepTask.kt`，避免 `Utils2.kt`、`NewManager.kt` |
| Android 资源 | Android 要求的小写下划线与已有领域前缀 | `kiyori_onboarding_*`；已使用资源 key 不因展示文案变化改名 |
| Python/Shell 与工具目录 | 描述性 `snake_case` | `tools/localization/check_strings.py` |
| Web/Node | 沿用子工程的组件与模块约定 | React 组件 PascalCase，已有 `.test.mjs` / `.live.mjs` 区分离线与真实服务 |
| 配置 | 遵守消费工具的约定 | `package-ownership.toml`、`libs.versions.toml`、`package-lock.json` |
| 正式文档与 TODO | 新主题小写 `snake_case`；编号使用两位；稳定入口保留 | `23_repository_structure_and_build_logic.md`、已有 `BUILDING.md` 与 `docs/TODO` |

兼容 namespace、AIDL、JNI、Intent、authority、数据库、公开安装 URL 和协议标识不因目录
整理机械改名。第三方源码保留上游名称；新工具声明 owner、输入、输出、权限、测试与文档。
禁止只按大小写制造重名路径，避免 Windows 与 Linux checkout 行为不同；不提前创建只有
`.gitkeep` 的架构占位目录，实际实现进入时再建立职责边界。

## 根文件职责

| 文件 | 唯一用途 |
| --- | --- |
| `settings.gradle.kts` | Gradle 工程身份、模块清单与仓库解析策略 |
| `build.gradle.kts` | 根插件声明与明确的聚合任务 |
| `gradle.properties` | 共享 Gradle/Android 属性，不保存本机凭据 |
| `gradle/libs.versions.toml` | Android 与构建测试使用的依赖坐标/版本 |
| `package.json`、`package-lock.json` | 私有 Node 开发工具及唯一的 npm 锁定树；npm 是仓库自有 JavaScript 包的唯一包管理器 |
| `.editorconfig`、`.gitattributes` | 编辑器编码/空白与 Git 换行、二进制处理 |
| `.gitignore` | 本机配置、缓存、生成物与受保护输入的跟踪边界 |
| `.gitmodules` | 固定 Git 子模块路径与来源 |
| `local.properties.example` | 无凭据的本机构建配置样例 |
| `LICENSE`、`NOTICE` | 项目许可与第三方归属，不是品牌重命名对象 |

`res/` 等仅在本机出现而未被 Git 跟踪的目录不构成仓库接口；处理前单独确认内容与来源。
`git status` 干净不表示这些目录可以删除。
