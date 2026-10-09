# 全项目目录架构与磁盘清理审计

本记录保存 2026-10-09 全项目目录调查、实际整理和验收；状态入口为[架构专项](index.md)，
长期规则归[仓库布局](../../doc-src/dev-core/REPOSITORY_LAYOUT.md)与
[仓库架构](../../doc-src/architecture/repository_architecture.md)。
当前状态：目录与构建架构整理已实施，native/hybrid 实构建和实际 APK 审计通过；
首批 12 个旧生成目录与第二批 60 个旧缓存/历史文件均由用户本机删除并已实地复核；
剩余实验差异与有效输入复核进入续轮，整体部分完成，不能宣称全仓垃圾已清空。

## 任务契约与基线

用户要求先完整理解全部目录/子目录与磁盘占用，优化根目录、源码、命名与构建产物，
删除无用下载和历史安装包，验证后全部提交推送。范围覆盖全仓，重点为 `build`、
`apps/android/build`、`work`、`libraries`。不重命名稳定协议、JNI/AIDL、数据库及第三方原文，
不新增平行状态所有者，不升级依赖，不操作设备或发布。

- 基线为 `main / d8ce128a88ca92b657b1495e3bd0b1ff48e5f942`；起点有 23 个产物集中相关修改。
- 父仓起点跟踪 5,233 个文件；terminal 为独立干净 gitlink `3563bb08`；可选夜间子模块未初始化。
- fetch 后本地/跟踪 main 为 0/0；既有修改均保留，最终候选需重新审计。
- 完整磁盘枚举不跟随链接，保留逐目录 JSON、所有大于 20 MiB 文件及链接清单到仓库外的任务控制面。
- 首轮枚举 47,595 个目录、521,902 个文件、47.480 GiB，读取错误为 0；主 `.git` 对象不计入。
  该首轮包含实验 checkout 的 Git 文件，正式 inventory 工具则统一排除所有 Git 对象。
  统计为文件逻辑长度，不能当作 NTFS 实际已释放块或磁盘可用空间。

## 根目录与空间归属

| 区域 | 首轮占用 | 架构职责与结论 |
| --- | --- | --- |
| `apps` | 8.473 GiB | 原生 Android、Add-to-app、Flutter runner、WebChat；以平台/入口划分，已有职责合理 |
| `libraries` | 8.891 GiB | 八个原生 Android 库及 terminal 固定子模块；主要占用来自旧 build/.cxx，源码和打包输入保留 |
| `work` | 18.510 GiB | 历史实验、下载、APK、构建快照、审计与恢复脚本；先移出有效办公输入再清理 |
| `build` | 6.998 GiB | 当前 Android/Windows 产物与旧摘要归档；只保留当前输出，取消历史包复制 |
| `target` | 3.261 GiB | Cargo workspace 可重建输出，不是 Rust 源码 |
| `.gradle` | 0.858 GiB | 本机 Gradle 状态；旧 9.7.1 占 0.683 GiB，按进程及工具链核对后可清理 |
| `tools` | 0.163 GiB | 宿主工具与独立辅助工程；node_modules/build 可重建，源码/锁/固定补丁保留 |
| `extensions` | 0.162 GiB | 分发脚本/ToolPkg/类型/桌面代理；提交的生成 JS 是分发输入，不能仅按后缀删 |
| `.venv` | 0.080 GiB | 当前仓库 Python 运行时，受保护 |
| `node_modules` | 0.034 GiB | 当前本机 npm 依赖，可重建但不作为历史垃圾无差别清空 |
| `.dart_tool` | 0.034 GiB | Dart 解析/hooks 状态；有效 selected toolchain 与生成状态需随工具准备重建 |
| `docs` | 0.006 GiB | 权威契约、专项及历史证据；保持稳定入口与历史事实 |
| `config`、`ci`、`buildSrc`、`crates`、`packages`、`gradle` | 小型源码/合同 | 职责分别为机器合同、检查、构建任务、Rust、Dart、Wrapper/依赖坐标，禁止归并成杂物目录 |

根文件按生态保留：Gradle 的 settings/build/properties/Wrapper，Cargo 的 workspace/lock/toolchain，
Dart 的 pubspec/lock/analysis，npm 的 package/lock，统一工具链快照、编辑器/Git 策略、许可证及
根文档。把这些入口迁入额外 `src` 或 `config` 会破坏工具默认发现，不能由“根文件多”推导需要搬家。
本机 `local.properties` 与缓存始终忽略。

## 源码与所有权审查

Android 主 `com.kiyori` 源码共 1,622 个跟踪文件，归属如下：

| 层 | 文件数 | 子目录职责 |
| --- | --- | --- |
| `app` | 64 | ai、shell、startup、theme，应用装配与导航 |
| `feature` | 686 | 领域展示；chat、files、browser、documents、player、bilibili、settings、extensions、knowledge、workflows 等 |
| `runtime` | 503 | api、tools、browser、player、chat、extensions、avatar、performance、subpack、workspace 等执行与生命周期 |
| `data` | 100 | api、audit、backup、collects、exporter、mcp、preferences、repository、skill |
| `platform` | 152 | Android、accounts、bilibili、browser、files、lifecycle、logging、network、permission/服务、storage、terminal、window 等宿主事实 |
| `integration` | 23 | ai、externalchat、http/bridge 适配 |
| `ui` | 65 | common/components，共享展示，不拥有业务数据 |
| `design` | 23 | theme 语义 token、配色、字体/主题 |
| `capability` | 6 | ai、browser、extensions、files、settings 跨领域消费者契约 |

`src/compatibility` 保留系统入口、反射、JNI/AIDL 与持久化类身份；main 中第三方绑定及 vendor
目录保留上游结构。`src/main/cpp` 为自有 JNI/流处理/办公桥等源，`res`/`assets` 遵循 Android 生态。
按[ownership](../../../config/architecture/package-ownership.toml)及实际消费者审查，
不把已有 `util`/`manager` 类仅因名字进行跨层移动，也不以刷新保护 hash 掩盖边界变化。

Rust 的四个 crate 为 `kiyori_core`、`kiyori_ffi`、`kiyori_search`、`kiyori_search_jni`；
core 的 assistant/responses/request/tools、transport/sse 是实际领域与协议实现；FFI 与 JNI
是消费同一核心的薄桥，不合并为第二算法 owner。Dart 的 `kiyori_app`、`kiyori_bridge`、
`kiyori_platform` 有真实消费者，runner/module 只装配它们；generated 与 hook 有明确生成入口。
WebChat 保持自己的 src/ui/features、组件和 npm 构建，扩展保持发布输入与类型来源。
全部跟踪路径无 Windows 大小写冲突。

文件命名遵循各语言：Kotlin/Java 类型 PascalCase 与小写包，Dart/Rust/Python 为 snake_case，
React 组件 PascalCase，Android 资源下划线，正式新文档 snake_case；稳定入口与第三方原文保留。
此轮发现的失效 CMake 测试仍调用不存在的旧文件/函数且误搜索 `tools/cmake` 可执行文件，已修复。

## 实施的目录合同

```text
Kiyori/
├── apps/、libraries/、crates/、packages/   有明确生态/领域归属的源码
├── extensions/、tools/、buildSrc/          分发扩展、宿主工具、构建逻辑
├── ci/、config/、docs/、gradle/            验证、机器合同、权威文档、Gradle 输入
├── build/
│   ├── android/<Gradle模块ID>/             当前中间产物、生成资源、APK/AAR
│   └── windows/x64/                       当前 Windows CMake bundle
├── .cxx/android/<Gradle模块ID>/
│   ├── sources/                          内容寻址下载源码与归档
│   └── staging/<配置>/<AGP hash>/<ABI>/    CMake/Ninja、依赖编译树
└── work/                                 短期实验/报告，不作正式构建输入
```

- Android `layout.buildDirectory` 已有本轮起点改动，相关脚本/CI/文档同步纳入交付。
- 当前 Debug APK 始终原位 `build/android/app/outputs/apk/debug/app-debug.apk`，核验写旁车，
  同变体覆盖；不再复制到版本/摘要目录。native/hybrid 为同安装身份的显式构建模式。
- CMake staging 使用根 `.cxx` 而非临时 build，遵守
  [AGP 官方限制](https://developer.android.com/reference/tools/gradle-api/9.4/com/android/build/api/dsl/Cmake)。
- 下载源码按模块/摘要复用；依赖 binary directory 跟随当前 `CMAKE_BINARY_DIR`，隔离配置/ABI。
  原实现把 binary 放共享源缓存，可造成不同配置互写 cache/objects；离线声明测试覆盖隔离。
  首次完整构建暴露 Windows 对象路径预警，binary 子目录改用配置内唯一依赖名，
  不重复 40 位 SHA；下载源码仍保留完整摘要身份。
- 办公运行时从 `work/office-runtime-20260918-vm` 复制到约定输入
  `apps/android/libs/office-runtime-arm64`；192 文件、222,191,795 bytes，迁移前后汇总 SHA-256
  `db25e1318c23bf90d8b672e21f3449f356bb1e1f9b1bc311e82924ee57e7408d` 一致。
  本机 `local.properties` 已切换；输入与配置都不提交。
- 新增只读 `tools/environment/repository_inventory.py`，全量记录每个子目录的总字节/文件数、
  Git 跟踪字节/文件数、大文件与链接；不跟随链接，排除 Git 对象，失败显式报告。
- 补充 `.pytest_cache` 忽略，并修正工具索引/正式架构的旧输出路径。

## 清理判断与实际阻塞

| 目标 | 依据与处理 |
| --- | --- |
| `apps/android/build` | 旧 Gradle 输出；无父仓跟踪，当前全部消费新路径；待删除 |
| `libraries/*/build` | 已被根 Gradle ID 输出替代；源码、固定 jniLibs、assets 保留；待删除 |
| 模块 `.cxx` 与 `apps/android/src/main/cpp/.cxx` | 旧 native 下载/编译区；完整新构建通过后可清理，不跟随其中链接 |
| `build/artifacts` | 两份旧 hybrid 摘要归档约 1.161 GiB，核验脚本不再产生；待删除 |
| `work/build-checkpoints` | 两份 5.421 GiB 旧中间产物快照，无当前消费者；待删除 |
| `work` 历史 APK、release 备份、直播下载、文档预览、编译实验 | 用户本轮要求清理；有效输入已迁出，历史结论留正式文档；具体源码实验差异先审查 |
| `apps/kiyori/build/windows` | Windows 构建已进入根 build，旧 bundle 待删除 |
| `target`、旧 Gradle 版本状态、Python bytecode | 可重建，按当前占用/进程审查后清理；有效环境/依赖不无差别删除 |

第一次实际执行使用 PowerShell 原生命令，校验解析绝对路径位于仓库、目标不是链接、
目标无 Git 跟踪，精确选定 `apps/android/build`、`build/artifacts`、`work/build-checkpoints`。
工具在创建进程前拒绝，错误为 `blocked by policy`。没有执行删除，已删除字节为 0；
没有改用 Python/cmd/其他工具绕过拒绝。磁盘清理必须由允许删除的执行环境完成，
本轮继续完成独立架构与交付，整体保持部分完成。

正式 inventory 排除全部 Git 对象后的观察为 50,667 目录、47.884 GiB / 551,656 文件，
work 为 15.975 GiB；其中新根 `.cxx` 正在重建。它与首轮包含实验 Git 数据的口径不同，
不能把统计差异当作已删除空间。精确旧 build 目标共 15,204,436,298 bytes，
机器清单保存到任务控制面 `architecture_cleanup_pending_20261009.json`。
`work` 中 38 个嵌套 checkout 已审查；播放器实验的 depinfo/buildall/FFmpeg/路径补丁
对应正式 `ci/script/build_player_native_closure.py` 的物化流程，删除前仍须核对完整差异，
避免把独有实验修改仅凭目录名称判断为垃圾。

双模式构建结束后按正式工具同一口径重查：51,759 目录、556,971 文件、49.727 GiB，
64 个链接、读取错误 0。`work` 15.975 GiB、`libraries` 8.891 GiB、`apps` 8.680 GiB、
`build` 7.422 GiB、新根 `.cxx` 4.151 GiB；三个曾尝试清理的目标仍完整存在。
新 native 缓存与迁出的办公输入已生成，而旧目录没有删除，因此本轮没有空间释放证据。

### 2026-10-09 用户执行首批清理后的复核

上述删除为 0 是用户执行之前的历史观察。用户在本机 PowerShell 7.6.6 先预览、再以
`-Execute` 执行固定 12 个目标的审查脚本；本轮随后逐目标核验，全部实际不存在。
审计文件逻辑长度合计减少 15,204,436,298 bytes（14.160 GiB），不能等同 NTFS 已释放块。
同口径 inventory 为 35.567 GiB / 401,042 文件，64 链接、读取错误 0；`work` 为
10.554 GiB，`libraries` 为 6.236 GiB，`apps` 为 3.757 GiB，`build` 为 6.261 GiB。
当前 APK SHA-256 保持 `f6dd80f6fe2e8dd338b5f86d1014ed8a705b181681b0508f7bc86bea2c481416`，
办公输入 192 文件逐个与来源摘要一致，`local.properties` 消费正式 libs 目录，terminal 工作树干净。

默认 Git 认证另已在本机仓库配置修复：同账号已有 keyring 授权避免被环境 PAT 覆盖，
默认凭据经 GitHub API 核验含 `repo/workflow`，普通 fetch/push 成功；不修改或提交凭据。

剩余旧模块 `.cxx` 与源码目录 `.cxx` 合计 7,973,338,336 bytes（7.426 GiB），当前根 `.cxx`
仍是有效构建缓存，须保留。剩余历史 APK、测试下载及已迁出的重复办公输入记录到仓库外
`architecture_cleanup_batch2_20261009.json`；带链接的旧缓存需先按链接本身审查，不能使用
无边界递归删除。平台仍拒绝第二批删除脚本生成命令，本轮只保存只读清单，未执行第二批删除。
播放器实验 checkout 的独有修改继续保留，尚未以有损删除代替完整差异复核。
第二批只读清单共 60 个精确目标（12 目录、48 文件），11,992,319,717 bytes（11.169 GiB），
包括上述旧缓存、历史 APK/测试媒体、重复办公输入，不包含有效根缓存或播放器实验 checkout。

首批清理后规定 native Debug 构建 2m16s / 239 tasks（20 executed、219 up-to-date）通过，
当前 APK 字节/摘要不变；实际 `audit_android.py` 与 Ubuntu packaging 重新通过，证明当前
主构建不再消费已删除的旧输出。本轮文档检查 569 文件零问题、差异空白检查通过。

### 2026-10-09 第二批用户清理后的现场验收

用户执行仓库外 `cleanup-kiyori-reviewed-20261009.ps1 -Apply`，日志报告移除 60 个目标。
本轮按原清单逐项复核，60 个目标全部不存在；不重新生成或执行相同删除任务。
清单中的 `pending` 文件名及旧 `blocked_by_policy_not_executed` 元数据是历史状态。
本节补充新的现场事实，前文删除被拒和删除为零的观察保留。

正式 inventory 与第二轮后测使用相同口径：不跟随链接、排除全部 Git 对象，统计文件逻辑长度。
本轮为 25,446 目录、280,374 文件、26,547,431,465 bytes（24.724 GiB），31 链接、零错误。
相比第二轮后测 38,243,550,103 bytes / 401,156 文件净减少 11,696,118,638 bytes
（10.893 GiB）；清单原目标合计 11,992,319,717 bytes（11.169 GiB），两者差异包括期间
构建/盘点生成变化，不能将任一数字当作 NTFS 实际可用空间增加。

| 有效区域 | 本轮占用 | 处理 |
| --- | --- | --- |
| `work` | 6.811 GiB | 剩余实验、恢复与验证材料，逐项核对 |
| `build` | 6.587 GiB | 当前平台构建与实际 APK，保留 |
| 根 `.cxx` | 4.151 GiB | 当前 native staging 与固定源码，保留 |
| `target` | 3.261 GiB | Cargo 标准输出，保留 |
| `apps` | 2.444 GiB | 实现、平台工程与正式本机输入，保留 |
| `libraries` | 0.123 GiB | 原生实现、固定子模块与输入，保留 |
| `.venv` | 0.080 GiB | 仓库 Python 入口，保留 |

当前 APK 580,128,722 bytes，SHA-256
`a382b221f6e24deabafe7e4a72e54f935bdc8eb19e08fc39196734a2e2a6566c`；正式办公运行时
`apps/android/libs/office-runtime-arm64` 的 192 文件仍在，旧 `work/office-runtime-*` 已不存在。
实际构建/输入与包体验收在续轮完成后回填；上述存在性与摘要核对不代替必要构建。

### 2026-10-09 续轮实际清理与最终构建复核

三份 `work/player-native-build` / `player-native-build2` / `player-native-build3` 经逐文件
恢复性审查后实际删除，文件逻辑长度 1,088,207,226 bytes（1.014 GiB），四个 SDK junction
只删除链接本身，外部 SDK 保留。58,121 文件有保留 build4 相同副本，107 不同文件另存并
核对摘要；详细实验分类见 [25 号](25_repository_naming_and_cleanup.md#实施与实验分类)。
此前 60 项再次核对不存在，未重复执行；旧测试空目录和两份已迁入 tools 的 5,135 bytes
宿主源码副本删除被策略拒绝，未执行，手动入口另存控制面，不阻断构建与交付。

串行 AndroidTest 编译和完整 native Debug 后，最终 inventory 为 23,032 目录、222,579
文件、25,463,657,545 bytes（23.715 GiB），27 链接、零错误；`work` 为 6,225,414,227 bytes
（5.798 GiB），根 `.cxx`、`target` 和 `.venv` 保持有效，build 为 6.591 GiB。
相对本轮清理前 26,547,431,465 bytes 净减少 1,083,773,920 bytes（1.009 GiB）；与精确
删除树长度的差异主要为 AndroidTest 编译产物，不能当作 NTFS 已释放块或磁盘可用空间。
相对第二轮后测同口径 38,243,550,103 bytes，净减少 12,779,892,558 bytes（11.902 GiB）。

有效输入 211 文件、523,741,704 bytes 在实际清理和最终构建后 SHA-256 完全一致；办公
192 文件在正式目录，实际 APK 中 14 办公 native 库和 177 资源通过独立打包摘要审计。
完整 native Debug 1m58s / 239 tasks，实际 APK 为 580,128,722 bytes，SHA-256 保持
`a382b221f6e24deabafe7e4a72e54f935bdc8eb19e08fc39196734a2e2a6566c`；可信签名、身份、
native/DEX 模式、ELF/ZIP 16 KB、C++ 与辅助 APK 均通过实际审计。
这些证据完成已删目标的主构建/输入复核，不宣称完整播放器源码重建或现场验收已完成。

## 验收与后续

- 定向 CMake/Android export/mode/audit 测试 22/22 通过，包含失效路径修复及编译树隔离。
- 完整 architecture `phase=m03`、formal readiness 通过；首次 native Debug 完整构建
  21m16s / 239 tasks 成功，真实使用根 `.cxx`。缩短对象路径后的双模式验证另行记录。
- inventory/ownership/PR 范围测试 29/29 通过；两组定向合计 51 项。
  CMake 隔离测试在缩短路径后重新执行 2/2 通过。
- 文档 569 文件零问题；目录更新只有 `docs/CATALOG.md` 新增一行，TODO catalog 无需变更。
  两个 Actions workflow 通过本机 actionlint 1.7.12（未运行 shellcheck），不代表远端 Actions 已执行。
- 中英文 README 构建路径段落的 1280/390 px 预览已本轮实际查看，换行正常，能力/安装/导航一致；
  本轮只改变对应路径，五项修改依据在构建专项新增记录中。
- hybrid 首次命令因 PowerShell 未引用点号 property 而报 `Task '.flutter.foundation=true' not found`，
  未进入编译；改用受管 `build_android.py --foundation` 后，13m14s / 292 tasks
  （45 executed、15 from cache、232 up-to-date）成功。实际 hybrid APK 为
  622,165,115 bytes，SHA-256
  `eabb5b53a37bf73c9229aa439ea82650d309143aeca2b6c928572e93efec1071`；
  身份、唯一 launcher、V2 单 signer、73 native、ELF/ZIP 16 KB、C++/JNI/DEX 模式与辅助 APK
  均通过 `audit_android.py --foundation`，随后串行恢复默认 native 当前产物。
- 最终默认 native 通过受管入口串行执行规定 `:app:assembleDebug --no-daemon --console=plain`，
  2m52s / 239 tasks（30 executed、15 from cache、194 up-to-date）成功。当前 APK 为
  `build/android/app/outputs/apk/debug/app-debug.apk`，579,358,723 bytes，SHA-256
  `f6dd80f6fe2e8dd338b5f86d1014ed8a705b181681b0508f7bc86bea2c481416`。
  `audit_android.py` 实际审计通过：`com.kiyori / 0.1.0 / 1 / arm64-v8a / minSdk 26 / targetSdk 36`，
  唯一 launcher、V2 单 signer、70 native、ELF/ZIP 16 KB、唯一 C++ runtime、符号闭合、
  搜索 JNI、native DEX 模式与两个辅助 APK 均符合合同。APK、摘要旁车及 `build-info.json`
  字节/模式/摘要一致。Ubuntu packaging 检查通过，当前 Resolute rootfs 唯一且与来源摘要一致，
  无已退役 Noble rootfs；最终日志没有 Windows `cannot be safely` 对象路径预警。
- Windows 路径接线为本轮起点已有改动，保留其正式构建专项的观察；此轮没有重跑 Windows
  构建或 UI，不能把 Android 双模式验收解释为 Windows 现场验收。
- 交付前精确暂存 33 个文件，排除本机输入、构建/恢复产物、敏感内容、链接和异常大文件；
  terminal 独立工作树干净、gitlink 未改。候选提交执行 hygiene、Markdown links 和 fresh clone，
  正常推送 `origin/main` 后独立核对本地/跟踪/远端 ref；最终 SHA 与结果以 Git 历史和本轮
  任务日记为准，不循环把提交自身 SHA 写回候选树。
- 现场交互、设备安装、远端 Actions 与发布不在本轮范围，其他专项 verification_pending 保持。
- 磁盘清理最后验证需重新 inventory，对照精确目标不存在、保留输入摘要一致和实际剩余占用。
