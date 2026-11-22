# 跨平台仓库目录与依赖规范

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [当前与目标](#当前与目标)
- [目标归属图](#目标归属图)
- [包内规范](#包内规范)
- [依赖方向](#依赖方向)
- [生成物、资源与私有状态](#生成物资源与私有状态)
- [当前路径的迁移顺序](#当前路径的迁移顺序)
- [Operit 标识清理规则](#operit-标识清理规则)

</details>
<!-- doc-toc:end -->

## 当前与目标

现有有效布局见[仓库布局](REPOSITORY_LAYOUT.md)；本文补充跨平台目标，
不把规划中的目录标记为现有实现。推进状态见[专项](../../TODO/kiyori_cross_platform_refactor/index.md)。
目录服从语言生态和职责，不能通过建立大量空包证明架构完成。

## 目标归属图

```text
Kiyori/
├── apps/
│   ├── android/                    # 过渡原生 Android 宿主，接管完成后退出
│   │   └── foundation/             # R1 显式 Debug 构建中的 Activity 适配薄层
│   ├── flutter_module/             # 过渡 Add-to-app 启动薄层，无业务/存储副本
│   ├── kiyori/                     # 唯一 Flutter 产品 runner，优先 Windows
│   │   ├── lib/main.dart           # 启动并装配同一 kiyori_app
│   │   ├── android/                # 最终 Android runner，切换前不冒充主产品
│   │   ├── windows/
│   │   ├── ios/
│   │   ├── macos/
│   │   └── linux/
│   └── web-chat/                   # 当前实际交付的独立 WebChat，单独评估退出
├── packages/
│   ├── kiyori_app/                 # 共享应用壳、装配、features 与页面
│   ├── kiyori_bridge/              # Dart 服务外观、生成式 FFI、Native Assets hook
│   ├── kiyori_ui/                  # 设计 token、排版、组件；有真实代码后建立
│   ├── kiyori_platform/            # 有限的基础系统能力
│   └── kiyori_<capability>/        # browser/media/terminal/documents，按实际需要建立
├── crates/
│   ├── kiyori_core/                # 领域、应用服务、存储、平台端口
│   ├── kiyori_ffi/                 # DTO、句柄、事件、桥接装配
│   ├── kiyori_runtime_jni/         # Android 共享协议薄适配，无配置/网络/数据库副本
│   └── kiyori_<adapter>/           # 推理/脚本/审计等有独立依赖的适配
├── libraries/                      # 当前原生库和固定子模块；不得先移动 vendor 树
├── extensions/                     # 将来由 Kiyori 交付的扩展
├── sdk/                            # 将来真实公开的扩展 SDK
├── tools/                          # 项目开发入口，cross_platform/ 统一选择/检查/构建
├── buildSrc/                       # 过渡宿主的自定义 Gradle task 类型
├── config/                         # 机器合同、清单、架构快照
├── ci/                             # 与本地共用的检查，运行器只负责环境装配
├── tests/fixtures/                 # 仅确实跨语言复用的夹具
├── docs/                           # 保持现有 doc-src/TODO/user-guide/legal 分层
├── work/                           # 忽略：本机报告、实验、日志，不作生产输入
├── pubspec.yaml / pubspec.lock     # Dart workspace 与唯一解析结果
├── Cargo.toml / Cargo.lock         # Cargo workspace 与唯一解析结果
├── rust-toolchain.toml             # 固定编译器、组件、实际需要的 target
└── toolchains.json                 # 最新稳定版本快照与平台准备状态
```

`kiyori_app` 的共享必要性来自 Android module 与桌面 runner 的同时使用。
两入口仅注入宿主能力、生命周期和初始化参数；不复制页面、Controller、资源和业务模型。
最终 Android 切换后删除 module，继续保留共享展示包。五平台 runner 使用 Flutter 标准目录，
插件遵循其标准 android/windows/ios/macos/linux 目录，不建立五份产品。

当前 `android/foundation` 保存内部 Activity、宿主观察 channel 与 Manifest，通过
`kiyori.flutter.foundation=true` 接入主宿主 Debug source set 与 Flutter 依赖；
直接消费宿主内部 owner。`foundation/manifest` 仅承载可合并的 Activity Manifest 与 Flutter
依赖，不保存适配源码，不覆盖 app 原有 Debug Manifest 或 receivers。与 module 一同在最终接管后退出。
这条验证入口不复制现有 Debug receivers，不新增 launcher，也不接管业务数据。

`kiyori_platform` 已有真实消费者：共享内部页经类型化服务外观调用宿主观察 channel。
Android delegate 只投影已有 Browser Runtime/Terminal，查询实际系统文件授权。
Windows 尚未实现此 channel，普通 Windows 入口不请求 Android 观察；不能伪造 Android 能力。

## 包内规范

```text
packages/kiyori_app/lib/src/
├── app/                            # 启动、路由、来源返回、装配、窗口
├── features/<domain>/
│   ├── presentation/               # 页面与领域组件
│   ├── application/                # 展示 Controller、订阅与 UI 用例协调
│   └── <domain>.dart               # 仅必要的公开外观
└── shared/                         # 有两个以上真实消费者的展示代码

crates/kiyori_core/src/
├── runtime.rs                      # 核心装配与生命周期
├── <domain>/                       # 模型、用例、端口，按实际复杂度进一步拆分
├── storage/                        # 事务、schema、迁移与 repository 实现
└── lib.rs                          # 明确的公共导出
```

初期无需为简单模块填满上述子目录。Dart 文件/包使用 `lower_snake_case`，
类型使用 `UpperCamelCase`；Rust crate/module 使用 `snake_case`，类型沿 Rust 标准。
Kotlin/Java 的新代码使用 `com.kiyori` 和按职责的 package；C/C++ 使用清晰领域目录。
禁止用 `common`、`utils`、`manager` 作为无归属代码的长期容器。

## 依赖方向

| 消费端 | 允许依赖 | 禁止依赖 |
| --- | --- | --- |
| app/module runner | `kiyori_app`、受审查的宿主初始化 | 独立业务数据库、彼此 runner |
| `kiyori_app` | bridge 外观、UI、平台界面契约 | 另一个产品入口、生成 FFI 的私有细节 |
| bridge | 生成绑定、核心 DTO 外观、构建 hook | app 页面、权限决策 |
| Rust core | 领域内部模块、明确的数据/基础库 | Flutter、FFI crate、Activity、平台 UI |
| Rust FFI | core、需要装配的平台 adapter | Dart 页面、另一个存储 owner |
| 平台能力插件 | 平台 interface、真实引擎 | 跨领域页面、另一平台实现内部 |

按能力拆插件；只有具体发行/依赖隔离需要时再采用 federated 多包结构。
所有包必须有消费者、负责人、公开边界与验证入口。

## 生成物、资源与私有状态

| 生成物所有者 | 当前唯一位置 | 命名与清理边界 |
| --- | --- | --- |
| Android Gradle | `build/android/<完整模块ID>/` | Debug APK 原位 `app/outputs/apk/debug/app-debug.apk`；同变体覆盖，摘要/构建信息用旁车 |
| Android CMake | `.cxx/android/<完整模块ID>/{sources,staging}/` | sources 内容寻址；编译树按配置/ABI隔离，staging 不进入 Gradle clean 的临时 build |
| Windows runner | `build/windows/x64/` | CMake 配置继续以 Debug/Release 隔离，不另建历史安装包目录 |
| Cargo CLI | 根 `target/` | Cargo 标准 workspace 缓存，非可分发安装包；目标 triple/profile 由 Cargo 隔离 |
| Flutter Native Assets | Flutter 管理的 `.dart_tool/` 与 build 资产目录 | 由 hook 依赖图失效，不与 Cargo CLI target 手动合并或复制 |
| Apple/Linux runner | 对应宿主接线后使用 `build/<平台>/` | 目前未验证，不创建空产物目录或伪造 bundle |
| 独立工具/生成器 | `buildSrc/build/`、工具工程自身 build/dist | 遵守所属工具生态；已跟踪的扩展 dist 可能是正式分发输入 |

归一化的是产物职责和消费者，不强迫所有生态缓存改成一个根目录。历史 APK、下载与
试验副本只在明确实验期间保存到 work；源仓内不得重新引入按版本/摘要复制的长期包仓。
本机完整目录审计与源码职责清单结合使用，保留有效 AAR、模型、办公运行时和开发环境。

- `.android/`、`.ios/`、`.dart_tool/`、`build/`、Cargo `target/` 与平台 ephemeral 目录忽略。
  `.android` 只能由 Flutter 生成，不能复制为人工维护的宿主。
- FFI 生成文件采用固定生成器并集中在 bridge `src/generated/` 和 FFI 生成模块；
  校验其确定性，禁止手改。生成器输入与锁文件是构建输入。
- 资源仅有一个来源；字体/图标/文案/主题先审查来源和现有行为，再迁入所属包。
- SDK 路径、签名、Keystore、Cookie、模型、下载、日志、机器配置不进入发布树。
  使用既有受管环境、忽略的 `local.properties` 和明确外部输入。
- `work/` 不是依赖源，正式构建不可偷偷读取实验产物；正式 AAR 等若作为输入，
  必须有受控生成任务、哈希和构建失效规则。

## 当前路径的迁移顺序

| 当前路径/身份 | 处理 | 删除/变更条件 |
| --- | --- | --- |
| `apps/android`、根 Gradle 与 `buildSrc` | 过渡主 APK 的唯一宿主构建入口 | 最终 Flutter Android 接管所有入口与后台能力 |
| `libraries/terminal` | 固定子模块；先以 adapter 复用 | 子模块独立审查、交付和 gitlink 固定，不混入本轮 |
| 其他 `libraries` 与引擎制品 | 按实际能力保留；优先闭合插件边界 | 调用/JNI/ABI/许可与生命周期验证后逐项归位 |
| 代码搜索 | 已迁入 `crates/kiyori_search` 与薄 `kiyori_search_jni`，根锁文件统一；Dart 经原 FFI 共享同一算法 | 原 tools 实现与旧 JNI 类/库名同步退出，授权和路径映射仍归调用 owner |
| Android `com.ai.assistance.operit` namespace/JNI/AIDL | 记录稳定消费者，逐边界迁移 | 所有生成类型、资源、反射、跨进程调用闭合 |
| 旧持久化/扩展标识 | 集中 importer/兼容协议边界 | 数据转换或明确的兼容终止设计已验收 |
| `docs/doc-src`、`docs/TODO`、`docs/legal` | 保留当前权威层级 | 不为目标树展示进行无关搬家 |

## Operit 标识清理规则

新增 Kiyori 自有生产文件不得引入旧名称或路径。分类清单必须区分：活动自有实现、
旧数据读取、对外 wire/ABI、第三方原文和历史证据。例外必须精确到文件/标识/消费者/退出阶段，
不使用全目录永久豁免。导入边界只读取旧格式，写入 Kiyori 格式。
许可证与来源原文不做名称替换；Git 历史不重写。

每次移动闭合 imports、Gradle/Cargo/pub workspace、Manifest/JNI、资源、脚本、CI、
测试夹具和正式文档。先迁移有效实现，再删除旧源；不同时保留两个活动路径。
现有架构快照只随已审查的边界变化更新，不能靠更新哈希隐藏行为变化。
