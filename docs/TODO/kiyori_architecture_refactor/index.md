---
fork: https://github.com/Kiyori-CN/Kiyori
upstream: https://github.com/AAswordman/Operit
status: partial
document_type: architecture-refactor-plan
plan_version: 4
baseline: 65d12a65dd7cb350b7589a7dbf99ede4e450280d
local_upstream_snapshot: f323d6c50fa661837fad06d4618462861779b562
backup_scope: repository_only
device_scope: excluded
approved_at: 2026-07-31
last_reviewed: 2026-12-17
---

# Kiyori 项目架构与 Operit 命名重构

## 2026-12-17 Android 架构边界修复

以 `main@e41c2babd` 的 52 条诊断为起点。先分离设置与聊天、宿主与功能页间的反向依赖，
再核对 Room 34、偏好、应用壳、主题、日志及路径的实际所有者，清理失效登记。
同领域调用按源码路径、符号及出现次数逐项审查，保留跨层拒绝规则及负向夹具。
不新增数据库迁移，不调整应用身份、版本、用户数据或终端 gitlink。回滚通过反向提交恢复本轮源码和契约。

验收覆盖架构正反例、全仓架构检查、相关 JVM 回归、文档与正式准备检查、Debug 实包及候选克隆。
真实设备交互、旧备份恢复和远端 CI 独立验收。

### 实现与复查

- 宿主接管第三方账号页，设置基础控件、模型能力和子智能体展示移到共享 UI。备份统计由数据层在 IO 线程完成，
  总数、最近五项和最近快照时间来自同一次 Room 备份枚举。设置页七套语言资源核对参数序号与类型，对话数量排除子智能体。
- 移除 35 条失效依赖，逐项登记 34 条同领域引用，其中 15 条来自文件筛选的显式模型导入。
  保留原有包归属与禁止依赖规则。重新核对账号路由、首页手势、Room 33 到 34 的现有迁移、偏好所有者及消费者快照。
- 16 组声明检查改为按文件批量匹配。检查器回归覆盖重复所有者、注释、字符串与文件更新。
  SQLite 测试直接加载八张对话表并验证删除级联，终端测试分别检查探测和登录命令的时区，Go 与 Rust 编译继续隔离工作目录。

### 2026-12-17 验证

- `check_architecture_boundaries.py --repository . --require-main --timings` 全部 40 组通过，基线 52 条诊断清零。
  `normalize_lint_baseline.py --check` 通过，仅表示路径规范检查通过。
- 启用 `tools/android/activate.ps1 -HostTests` 后执行 `python -B -m unittest discover -s ci/test -p "test_*.py"`，
  567 项通过。另两项使用 `KIYORI_OFFICE_TEST_WSL=Ubuntu-26.04` 单独验证原生会话、JNI 和参数传递，合计 569 项通过。
- `:app:testDebugUnitTest` 定向运行 47 类、368 项，零失败、零跳过。覆盖设置与导航、模型与子智能体、
  备份与迁移、文件筛选、语音回声、摘要压缩和外部取消等路径。
- `check_formal_readiness.py --repository . --require-main` 与串行 `:app:assembleDebug` 通过。
  `tools/android/audit_android.py` 使用独立证书锚点验证 V2 签名、唯一启动入口、90 个 ARM64 原生库及 16 KiB 对齐。
  本次 Debug APK 的 SHA-256 为 `68a4ab6987a963d6731779c62edf51c601723d75f09d8b8ca01d023914ba2043`。
- `verification_pending` 保留设备上的账号与设置交互、真实历史数据恢复、覆盖升级和远端 CI。

## 2026-11-04 依赖工具链、HONOR 生图与 UI 续轮

基线为干净 `main@e4c34505d63f53c185d695733529678603c7ad53`，基线 terminal gitlink
为 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`。用户授权继续深度治理，升级适用依赖、
环境与工具链至核实的最新稳定版，参照负一屏、工具箱和设置首页统一生图工具 UI，修复附带
HONOR BRT-AN00 诊断对应失败，最后提交推送。本节续接上一轮，既有验证不代表本轮通过。

计划与验收：

1. **实现与主平台构建完成**：逐项核实官方稳定版本与兼容条件，升级依赖和旁装工具链；预览版不选，
   保留必要的独立运行环境，不改变机器全局默认、产品版本或 Android target 行为合同。
2. **已修复，宿主回归通过**：原始 Anima 模型实际输入为单帧 NCTHW，原绑定按 NCHW 拒绝。
   已基于原始二进制元数据修复精确张量合同与错误归因，覆盖错误形状、类型及缓冲区边界。
   不改变模型、精度、步数、请求画布，不新增静默回退。
3. **实现及宿主布局验证完成**：复用首页共享主题、颜色、形状、标题与卡片系统统一五个生图页面，保留模型、
   历史、生成、取消、日志、参数及导入导出原 owner；检查窄屏、大字体、深色和宽屏布局。
4. **本地验证通过**：受影响平台回归、依赖安全检查、全量 Lint、串行 Debug 构建及实际 APK
   身份/签名/对齐/固定输入审计已收齐；按候选树审计、提交、新鲜克隆和正常推送的顺序交付
   `origin/main`。

主要影响 native 生图补丁与宿主测试、生图 Compose 页面、依赖清单/锁文件、工具链合同和 CI
入口。升级风险通过逐组验证及锁定归档摘要控制；源代码可用基线与反向补丁回滚，工具链采用
旁路版本目录避免覆盖现有环境。真实 HONOR 图执行、设备视觉、性能和覆盖升级保持
`verification_pending`；不安装/控制设备，不部署或发布附件，不以宿主元数据检查冒充生图成功。
HONOR 复测以原失败请求的模型、精度、画布及参数连续生成两次为准，核对两次均完成、
实际 PNG 尺寸及历史入库，并保留诊断；宿主截图不关闭设备视觉验收。

2026-11-04 本轮已确认的独立证据：

- Python 仓库回归 521 项（2 跳过、无失败），办公运行时 287 项、Anima 宿主 19 项通过；
  native 张量/映射/缓存生命周期的优化构建、ASan 与 UBSan 检查通过。
- Node 行为回归 322 项（306 通过、16 按条件跳过），MCP 三种回环传输 4 项通过；
  WebChat 类型检查、生产构建与资产同步通过，五个 Flutter 工程静态分析无问题。
- Rust 127 项测试与 Clippy 通过；Windows Debug 完整构建成功。以上均不代表设备验收。
- 实际九模块 Debug runtime/unit/instrumentation 解析图补查发现 Guava、Jackson 间接漏洞，
  已通过 Android/JVM 分变体约束与 Jackson BOM 修复；最终 506 个公开依赖身份 OSV 查询
  无已知漏洞。另一次 npm/Rust/Python/直接 Maven 清单扫描的 680 身份仅余
  `paste 1.0.15 / RUSTSEC-2024-0436` 上游停止维护公告，由 `tokenizers` 编译期引入；
  不将该结果描述为所有依赖零风险，也不擅自修改第三方源码绕过公告。
- QAIRT 在独立 Python 3.12 环境中配合新版 ONNX 实际转换，产物与既有基准逐字节一致；
  该用例不等于完整模型转换、HTP 执行或画质验收。
- Android 完整矩阵（最后一处浏览器截图线程调整前）：应用 4973 项、终端 92 项、buildSrc
  34 项，合计 5099 项，零失败/错误、16 项条件跳过；instrumentation 源码编译通过，
  未在设备执行。最后调整后重新构建 Debug，并执行浏览器及办公定向回归 522 项，
  零失败/错误、1 项真实服务测试条件跳过。生产办公资源准备使用本轮实际 APK 验证；
  实包资源测试与 OOXML 合同测试共 4 项均实际执行通过。
  Robolectric 原生制品下载限流已通过
  Maven Central 镜像解决，完整官方 SHA-1 与 ZIP CRC 核验通过，不变更运行库版本。
- 首次完整应用回归 4957 项中发现 11 项失败：10 项由宿主测试误选 Android PSL 资源导致，
  1 项由像素夹具修改只读 Bitmap 导致。已明确选择测试专用官方 OkHttp JVM 变体，并为
  受控像素创建独立可写副本；保留业务断言，44 项定向回归全部通过。
- 实际复核五页共 20 张窄屏大字体、深色、宽屏和 Anima 参考视口的宿主截图，修正工作台
  未提供默认前景色导致的深色黑字/黑图标，并增加真实文本布局颜色断言；标题栏在窄屏
  大字体下按共享组件规则省略长标题。设备视觉与触摸验收不由这些截图替代。
- 全量 Lint 改为离线执行，避免外网版本索引读取长期等待；未改变规则或扩大 baseline。
  依赖版本及安全公告另行核对。裁剪 API、测试 Resources 构造器、JDK/第三方反射与
  native 兼容性弃用警告继续如实保留，不以新增 suppression 或 JVM 放宽参数消除输出。
- 2026-11-04 再次通过 GitHub API 核实，父仓与终端远端均为 private、非 fork、默认分支
  `main`；父仓 Actions 仍为 `enabled=false`。本轮不更改远端设置，本地通过不代表远端 CI 通过。
- 最终离线 Lint 首次完成后报告 8 个错误：4 个线程约束、3 处固定 OkHttp 内部 API 显式
  opt-in、1 处播放器 Context 强转。已将浏览器/PhoneAgent 的截图编码、落盘及桌面快捷方式
  Binder 调用移至后台，拆开 Shower 的 PixelCopy 与 PNG 编码并保护取消时位图生命周期，
  明确同步 WebView 桥与调度器线程合同，播放器改用 `LocalActivity`。新增 7 项跨线程与取消回归，
  32 项定向回归及最终完整测试通过；后续完整 Lint 暴露 10 个调度合同传播错误，
  已依据同版本官方源码补齐主线程回调注解和显式 `Main.immediate` 边界，并将 PhoneAgent
  另一截图路径的解码、登记与回收纳入同一 IO 作用域。新增 6 项后台、异常、取消和主线程内联回归，
  18 项定向与最终完整测试通过；同版本 Lint 探针接受合法调度并检出 3 个刻意非法调用。
  下一轮 Lint 仅余浏览器截图分发的线程约束。截图继续在主线程捕获，产物路径解析、编码和写入显式
  交由 IO dispatcher；同版本探针只在旧的直接编码对照中复现错误。最终
  `gradlew.bat lintDebug --no-daemon --offline --console=plain` 九模块通过，零错误，
  主应用 120 条警告、终端 16 条警告，702 条既有 baseline 保持不变。
  线程合同见[运行性能](../../doc-src/architecture/runtime_performance.md#截图与网页桥线程)。
- 终端独立提交 `0bf2d1768c3f5ee1419b6dd9711874c8405431ea` 已正常推送 `origin/main`，
  本地、跟踪与远端 SHA 一致，工作树干净；父仓将固定该 gitlink。MINA 2.2.10 生成 JAR
  已核对无 trust-all 辅助类及其字节码引用，终端 Debug AAR 构建通过。
- 首次新工具链完整 APK 构建发现两个独立阻断：官方 Neuron SDK 下载中断，以及 POI 6.0.0
  lite schema 的嵌套枚举缺少 NestHost 导致 D8 拒绝。SDK 从现有固定归档恢复并重新校验
  完整 SHA-256；POI 改用同版本官方 full schema，增加嵌套类及 DOCX/XLSX 真实转换回归。
  不改变 SDK、POI 版本或既有不安全实现净化规则。三项办公回归通过；SDK 临时编译树缓存
  在 AGP 重建后再次失效，已将默认 SDK 输入移至持久 native 源码缓存并按摘要隔离。
  六项真实 CMake 下载、重建、损坏及显式 SDK 行为回归通过；后续完整构建实际通过。
- 完整 Debug APK 的身份、既有证书锚点、单入口、ARM64、ZIP/ELF 16 KB 对齐、C++ 闭包、
  JNI 与固定运行时输入审计通过。标准产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，
  `732497376` bytes，SHA-256 为 `a7336d29d72c19330e87be25fa22929d05306473cfa1819f4eb4c2d3d5a47cd1`。
  本轮最终架构边界与 595 文件文档检查通过；设备、覆盖升级、真实网络服务与远端 CI 仍未执行。

## 2026-11-03 全项目架构与质量优化

本轮基线为干净 `main@c0ec15bb53d3e384ea853b84e324f532b6e11ab0`，终端子模块固定
`3563bb08d35667b39f7cb04231f91d87f3e97bb7` 且干净。用户授权全项目与工具箱审查、
Lint、缺陷修复、目录命名和资源清理、包体与效率稳定性优化、页面功能完善，最终提交推送。
本节是本轮唯一进度入口，不以历史检查或构建结果代表当前验收。
模块/全部工具入口、方案取舍、体积分析及验收记录见[本轮审阅](26_project_quality_20261103.md)。

### 目标与验收

- 形成模块、工具入口、状态所有者及依赖边界清单，按证据选择重构和缺陷修复。
- 运行九个 Android 模块的 Lint、单元与测试源码编译矩阵；核对历史 baseline 内问题，
  不扩充 suppression、放宽断言或以局部 Lint 冒充全量通过。
- 审查资源和实际 APK 分布；只删除有来源、无消费者或可再生成且无占用的垃圾。
- 保留稳定 ID、数据、JNI/AIDL、版本 `0.1.0 / 1`、唯一运行时与状态所有者。
- 完成相关静态、行为、文档、完整 Debug APK 和候选树验证，再正常推送 `origin/main`。
  真机视觉、性能、权限、真实服务及覆盖升级单独保留 `verification_pending`。

### 方案与阶段

1. **已梳理**：模块、原生/扩展工具目录、状态 owner、构建输入及包体基线已记录。
2. **已实施并复核**：图片取消发布、媒体桥生命周期与 Context 修复，共享设置/语音/原图组件归位，
   账号网络分层及过期契约修正；最终完整架构检查通过。
3. **本地验证完成**：空基线九模块 Lint 与完整测试矩阵通过；正式 baseline 仅删失效项至 702 条。
   最后两处 factory 修复后的完整应用测试及正式 Lint 通过。原生来源固定、编译命令比较、
   串行完整 Debug 与同源重新打包通过；实际 APK 的身份、签名、16 KB 对齐和固定输入审计通过。
4. **交付封板**：本轮实现与本地验收冻结；按精确允许清单形成提交，再校验候选树、新鲜克隆，
   正常推送并核对本地与远端 SHA。Git 交付结果见本轮提交、任务日记和最终报告；不将工作区检查当成候选检查。

主实现已以 `17846b48a539cea97efb3d0eb8a35085addc03e3` 提交推送，候选与新鲜克隆检查通过。
推送后另核实 65 条 Dependabot open 告警（18 high），涉及五份宿主/桥接/WebChat 依赖清单，
其中 MCP bridge 会构建进入 APK assets，不能全部归为仅开发环境问题。
告警清单、兼容约束和关闭条件已补入本轮审阅；依赖安全治理、外部 Intent 授权和设备验收仍未完成。

依赖为固定工具链与本地 native/办公输入；不升级依赖、不改变模型精度或生成画布，
不安装/控制设备、不部署或发布附件。回滚使用起点和后续反向补丁；已推送变更以新提交撤销。
目录移动必须闭合源码、配置、测试和文档引用；包体优化必须保持功能输入与许可证完整。

## 2026-10-09 清理验收与实验归位续轮

基线为干净 `main / 6984b294e7cf29a99995e7f45b5842fdc132df01`，terminal 固定
`3563bb08` 且干净。用户已亲自执行第二批 60 项清理，本轮现场全部不存在；此前
`blocked by policy` 是删除前的历史，不再作为当前阻塞。清理后正式 inventory 为
25,446 目录、280,374 文件、24.724 GiB，31 链接、零读取错误，当前 APK 摘要保持。

计划：清理后统计与受保护输入 → 剩余实验源码/生成物/独有差异取证 → 有效宿主复现工具归位、
设备 JS 套件按领域迁移并修复失效消费者 → 精确垃圾清理与路径反查 → 定向验证、串行 native
Debug/实包审计 → 精确候选提交与正常推送 main。影响设备测试资产、ADB 说明、native 复现
工具及正式文档；不修改稳定 JNI/AIDL/Java 桥身份，不接管 Flutter/Rust 业务 owner。
回滚使用本轮基线和仓库外保存的实验差异；设备、发布、远端附件及全平台验收不在授权范围。
详细账目与本轮完成条件继续由 [24 号](24_repository_layout_and_cleanup.md) 和
[25 号](25_repository_naming_and_cleanup.md) 持有，不建立平行专项。

本轮落实 26 个 JS 测试资产和应用身份测试归位、真实类/包身份修复、独有 FFmpegKit 宿主
复现工具归位；三份重复播放器实验树经全部普通文件比对与不同文件恢复保存后实际清理，
逻辑长度 1.014 GiB。42 Python、29 JS 语法/18 实际 bundle/7 DEX 类型、4 宿主编排离线
检查、AndroidTest 编译、完整 native Debug 和实包/办公审计通过。受保护 211 输入摘要不变。
整体仍部分完成：空目录与两份旧宿主源码小副本删除被策略拒绝，保留手动处理入口；
build4/固定 framework/候选输出及其他 work 材料仍按真实恢复用途继续审查。

## 2026-10-09 第二轮全目录整理

本轮基线为干净的 `main / 56137e9600a587db5b1176a85972e0c017e0b6e2`。
用户授权全目录深度分析、自有命名/构建布局整理、已确认垃圾清理和全部提交推送。
执行计划：全目录与跟踪树对照 → 活动命名与文档归位 → 退役旧发布工具 →
精确清理 → 定向检查、hybrid/native 串行构建与实包审计 → 候选提交与远端核对。
影响模板、宿主工具、源码说明、布局文档及相关检查；不接管业务 owner，不升级工具链，
不改稳定组件/JNI/AIDL/数据格式，不安装设备。风险是链接越界、遗漏动态消费者与缓存误删；
通过路径/引用清单、有效输入摘要和实际构建控制。跟踪内容可由基线恢复，已验证可重建
垃圾不再复制归档。详细分析与验收见[第二轮目录与命名整理](25_repository_naming_and_cleanup.md)。

源码交付已收束：模板/文档归位、旧发布工具退役、ToolPkg 路径与临时文件修复、
终端盘点修复；32 项定向测试、WebChat、Java/Flutter 模板、完整架构/文档/正式准备、
hybrid→native 完整构建与双包审计通过。该阶段结束时整体部分完成：60 个已核实垃圾目标约
11.17 GiB 当时受执行平台删除策略阻止，随后用户已完成删除，见本页续轮；独有实验继续审查。
续轮已补齐 31 个图标分类并恢复可重复盘点，
验收见[图标专项](../icon_color_refinement/index.md)，不替代设备/远端验收。

后续实验审查发现第三方 mpvlibAndroid 构建脚本误套用宿主布局，恢复上游 `app/` 的
Gradle/JNI/NDK/AAR 路径；真实上游补丁幂等核对、38 项依赖测试及完整 Debug/实包审计
通过。具体证据与手动清理交接见上述 25 号记录。

2026-10-09 新的跨平台目标与实施状态统一进入
[Flutter/Dart/Rust 重构专项](../kiyori_cross_platform_refactor/index.md)。
本文继续保留已经交付的原生目录/包名迁移及历史验收，不作为跨平台已完成的证据。

## 2026-10-09 全项目目录与磁盘整理

本轮用户授权全目录分析、源码与产物职责整理、安全删除垃圾、最终全部提交推送。
基线 `main / d8ce128a88ca92b657b1495e3bd0b1ff48e5f942`，已有 23 个产物布局相关改动，
全部保留审阅；terminal 固定 `3563bb08`，工作树干净。
本轮不接管新业务、不改变稳定 JNI/AIDL/持久化身份，不升级工具链、不安装设备、不发布。

计划：全盘/跟踪目录与大小分析 → 输入来源及引用审查 → native/产物目录归位 →
精确清理 → 定向检查/串行完整 Debug/实际 APK 审计 → 候选提交与新鲜克隆 → main 正常推送。
回滚以本轮基线与保留的既有差异为起点，已推送修复使用新提交；被确认删除的可重建产物不再归档。
当前发现与清理阻塞、验收证据统一记录在
[目录架构与磁盘审计](24_repository_layout_and_cleanup.md)，不修改其他专项的设备验收状态。

本轮目录与构建整理已实施：Android 当前输出统一为根 `build/android/<模块ID>/`，
native 下载和 staging 归根 `.cxx`，依赖编译树按配置/ABI 隔离，APK 原位覆盖而不复制归档。
51 项定向测试、architecture/formal/docs、native/hybrid 完整构建及实际 APK 审计通过，
最终默认模式恢复 native。该阶段删除被执行平台 `blocked by policy` 拒绝，实际删除为 0；
随后用户已完成首批 12 个旧生成目录约 14.16 GiB 清理，24 号记录保留前后复核证据。

后续观察（2026-10-09）：用户已在本机执行首批 12 目录清理，全部不存在且有效 APK、
办公输入与 terminal 保持完整；同口径占用从 49.727 GiB 降至 35.567 GiB。
上述“删除为 0”保留为此前历史状态。默认 Git workflow 认证已修复；剩余旧 native 缓存、
历史安装包/下载与独有实验修改仍按完整范围继续审查，整体保持部分完成。

## 2026-10-09 README 构建入口核对

- 目标读者：从源码构建当前主 Android APK 的新贡献者。
- 变更理由：本轮构建编译器已切换 JDK 27，根入口仍要求 JDK 21 会使 buildSrc 工具链选择失败；只纠正中英文这一项前置要求。
- 权威来源：本轮 buildSrc/build.gradle.kts、toolchains.json 与同步更新的 BUILDING.md；进度与实际证据继续由跨平台专项维护。
- 排版验证：中英文构建段落已用 Markdig 渲染并在浏览器核对 1280 与 390 宽度；段落换行、代码横向滚动正常。已相对基线 854662b42a4d8cbefefdab4b92c50a84b9b7c098 执行结构/链接与目录检查，564 个文件零问题。
- 双语核对：本轮两份 README 各只改一处 JDK 21 为 JDK 27，已审阅差异和渲染；能力、安装渠道、限制、命令与导航一致，均未把跨平台计划写成已实现。

## 2026-10-08 Android 自有架构迁移

本轮以 `main@9f19e5e3a23082d3c52c99d2e69261f62813b2a5` 的干净工作区为起点。
当前用户要求覆盖整个 `Kiyori-Android` 的文件夹、模块归属和命名，参考
`D:\10_Project\Kiyori` 当前的架构与命名设计。参考仓库已有用户改动，保持只读。
以下计划取代历史方案中永久保留旧内部包根、禁止根目录迁移等与本轮范围冲突的取舍；
历史提交推送授权不适用于本轮。用户随后明确要求暂时中止重构，并授权在合适阶段
完成构建及全部提交推送；本轮仍不操作设备。

**收尾状态（2026-10-08）**：停止扩大目录、包名和模块迁移范围，当前只交付已经实施的
迁移及其引用、测试和文档修复。用户已再次明确授权全部提交推送到 `origin/main`。
架构、正式准备、Python、Node、WebChat 和文档检查已通过；最终 Debug APK 已构建并核验。
完整 JVM 仍有下述基线音乐元数据问题，迁移相关设置页断言已修复并通过定向复验。
本批交付范围至此冻结，候选与远端交付证据见对应 Git 提交及任务日记；
后续深度重构仍暂停，设备验收保持 `verification_pending`。

### 目标与边界

- 根目录按工程角色管理：`apps/` 承载 Android 与 WebChat 应用，`libraries/` 承载实际
  Android 库，`extensions/` 承载内置扩展与示例，`tools/` 承载开发与 CMake 工具。
- Android 继续使用模块化单体，保留九个 Gradle 模块的逻辑身份和依赖，不新增运行时或
  状态所有者。Kotlin 源码按 app、feature、runtime、data、ui、design、capability、
  integration、platform 分类；领域子目录只承载已有实现。
- 可迁移内部源码进入 `com.kiyori`。系统组件、JNI/AIDL、插件 Java 桥、持久化与
  序列化类型保留稳定类名，集中到有明确理由的 compatibility source set。
- UI、功能、资源正文、布局、applicationId `com.kiyori.android`、用户数据和外部协议
  不变；保留许可证、上游署名、外部市场和历史导入格式的准确名称。
- 不升级依赖、不重写业务、不修改参考项目、不修改终端子模块内部源码。

### 实施阶段

| 阶段 | 交付与验收 | 状态 |
| --- | --- | --- |
| K-01 盘点与基线 | 跟踪文件、真实模块、源码包、反射/native/组件/持久化身份及构建基线 | 基线检查与 Debug 通过；4950 个跟踪路径，九个 Android 模块 |
| K-02 工程目录 | 移动应用、库、扩展与 CMake 支持；闭合 Gradle、CI、工具和相对路径 | 本批完成；应用、八个库、扩展与工具路径归位，九个逻辑模块保持 |
| K-03 源码所有权 | 内部包与文件迁移、稳定兼容岛、完整模块目录、无行为变更对账 | 本批完成；1861 个生产正文与 503 个随包输入对账，兼容身份保持 |
| K-04 文档与检查 | 更新布局、架构、命名、兼容说明、机器快照及迁移回归 | 本批完成；架构、416 项 Python、551 份文档与 WebChat 类型检查通过 |
| K-05 验证与收尾 | 引用/兼容/行为审计、相关检查、串行 Debug、产物与 Git 状态核验 | 本地迁移收尾及 Debug 核验完成；Git 交付证据见提交与任务日记，基线音乐测试问题及设备验收保留 |

回滚基准为上述 HEAD。纯文件迁移保留来源映射，私有 `work/` 保存本轮操作清单与
验证记录；不使用 reset、clean 或覆盖不明文件。终端目录移动保持原 gitlink 和内部文件，
不将其当作源码重构。构建产生的绝对路径缓存按真实输入与派生物分别处理。

### README 变更说明

- 目标读者：从根入口定位源码、构建 Android 和 WebChat 的用户及贡献者。
- 变更理由：本轮改变实际源码、构建产物和工程导航路径，根入口中的旧路径需要闭合。
- 权威来源：根 settings、实际迁移清单、仓库布局和源码模块目录；不改变产品能力说明。
- 排版验证：以起点 SHA 检查 551 份文档，结构与链接零问题；中英文分别预览 1280px、390px，未发现横向溢出，导航表格可读。
- 双语核对：中英文构建入口、产物、模块与子模块路径已同步；能力、安装渠道及限制保持，修复路径替换误入英文普通名词的问题。

### 当前证据与未知项

参考架构采用“工程角色根目录 + 语言生态命名 + 单一状态所有者”，不要求把 Android
业务改写成 Flutter/Rust。本轮采用这些原则，保留 Kotlin/Compose、Gradle 和实际 native
模块。现有历史双包根方案在本轮仅保护真实兼容标识，不再为全部内部实现保留旧品牌路径。
迁移后架构与正式准备检查已通过；CI 初始化子模块、WebChat、Ubuntu 资产检查、
Node 与 JVM 源码合同测试已接入实际目录。修复机械替换误入 URL、协议名及扩展提示正文
的问题；扩展运行源码与起点一致，工程生成说明和测试路径按新目录更新。
`libraries/terminal` 内容与 gitlink 保持
`f260df669cda10d3ae09e60148dd128ebf808db3`，仅父仓库路径移动。

### 收尾验证与保留问题（2026-10-08）

- `.venv/Scripts/python.exe -B -m unittest discover -s ci/test`：416 项，0 失败，3 跳过。
- `node --test tools/example_packages/*.test.mjs`：283 项，267 通过，16 跳过，0 失败；没有执行 `.live.mjs` 外部服务测试。
- `npm --prefix apps/web-chat run typecheck` 与 `npm run build:webchat`：通过，构建资产同步到 Android。
- `:app:testDebugUnitTest` 完整回归：4140 项，2 失败、6 跳过、0 错误；其中设置页过时断言已修复，
  随后 `--tests com.kiyori.app.ai.shell.KiyoriSettingsPagesTest` 定向复验 27 项全部通过。
  另一失败为下述未修改的基线音乐元数据问题；没有将定向复验表述为重新通过全量测试。
- `:app:assembleDebug --no-daemon --console=plain`：最终串行构建通过，239 项任务；单一启动入口、
  脚本代理与播放器运行库打包检查通过。APK 签名 v2 与 `zipalign -c -P 16 4` 核验通过。
  产物为 `apps/android/build/outputs/apk/debug/app-debug.apk`，`com.kiyori.android`、`0.1.0 (45)`、
  arm64-v8a、minSdk 26，579804811 字节；2026-10-08 17:56:32（Asia/Shanghai）生成，
  SHA-256 `def8c62322c56b1ce6ca4b79e03e4dd425ad2d93a3d7aa3975095f2608e8c8db`。
- 架构、正式准备与文档检查通过；既有生产源码只变化包、导入、类型引用和四行尾随空白，资源、Manifest、随包资产保持。
- 候选级检查补齐子模块迁移支持：Markdown 检查按稳定注册名找到当前 checkout，再验证历史 gitlink，
  新增回归确认不会用新提交中的文件掩盖历史断链；相关 17 项测试通过。两个 TypeScript 配置只移除 BOM 与一行未启用配置的注释，
  使迁移后的严格 JSON 检查通过，不改变编译参数。
- 平台测试恢复它安装的 Application、Json 与启动时间，避免 mock 泄漏影响下载测试；测试路径及已过时的控件断言跟随实际 owner，生产 UI 不变。
- 已确认基线问题：`BuiltInPackageMetadataContractTest` 要求所有工具描述为双语对象，
  但 `music/help` 等既有描述是字符串。`extensions/music.js` 与随包副本相对起点逐字节不变，
  两者 SHA-256 为 `b6350a7acadc271664bd0ba7f6e4e3b9728543e45b0e786efb47978762238afe`。
  本轮不改变音乐文案或放宽断言；完整 JVM 不能宣称全绿，后续由音乐元数据专项补齐双语并验收。
- 设备视觉、系统服务、插件/JNI 实际调用与数据恢复未执行，保持 `verification_pending`；不由本地检查替代。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [2026-12-17 Android 架构边界修复](#2026-12-17-android-架构边界修复)
- [2026-11-04 依赖工具链、HONOR 生图与 UI 续轮](#2026-11-04-依赖工具链honor-生图与-ui-续轮)
- [2026-11-03 全项目架构与质量优化](#2026-11-03-全项目架构与质量优化)
- [2026-10-09 清理验收与实验归位续轮](#2026-10-09-清理验收与实验归位续轮)
- [2026-10-09 第二轮全目录整理](#2026-10-09-第二轮全目录整理)
- [2026-10-09 全项目目录与磁盘整理](#2026-10-09-全项目目录与磁盘整理)
- [2026-10-09 README 构建入口核对](#2026-10-09-readme-构建入口核对)
- [2026-10-08 Android 自有架构迁移](#2026-10-08-android-自有架构迁移)
- [2026-09-06 仓库结构与开发规范整理](#2026-09-06-仓库结构与开发规范整理)
- [v4 全项目重构当前计划](#v4-全项目重构当前计划)
- [v3 历史设计与实施记录](#v3-历史设计与实施记录)
- [当前结论](#当前结论)
- [已确认边界](#已确认边界)
- [现状证据](#现状证据)
- [候选方案比较](#候选方案比较)
- [目标结构概览](#目标结构概览)
- [总体实施原则](#总体实施原则)
- [与现有正式架构文档的关系](#与现有正式架构文档的关系)
- [计划文档](#计划文档)
- [已批准的设计决策](#已批准的设计决策)
- [v2 到 v3 的纠正](#v2-到-v3-的纠正)
- [当前状态](#当前状态)

</details>
<!-- doc-toc:end -->

## 2026-09-06 仓库结构与开发规范整理

本轮起点为 `main@3bf5015b11bc7603f8ecd543cad1d05f888debc1`，父仓库与 libraries/terminal
工作区均干净。范围是根目录、构建职责、工具入口、命名规范、架构检查和开发文档。
本轮完成本地实施、验证、提交和推送；不操作设备，设备验收仍按各领域状态单独记录。
详细盘点、取舍与验收见 [仓库规范化实施记录](23_repository_structure_and_build_logic.md)。

| 阶段 | 交付物与退出条件 | 状态 |
| --- | --- | --- |
| R-01 | 根目录、九个 Android 模块、工具、文档与兼容边界盘点；确认实际问题 | DONE；491 份文档检查通过，发现 7 项首启旧架构断言、构建任务混杂和工具记录漂移 |
| R-02 | 提取构建任务，保持任务名、输入输出、Variant API 与打包断言；补行为验证 | DONE；buildSrc 行为测试通过，Debug 构建成功 |
| R-03 | 工具目录命名和入口归位；清理确定的跟踪缓存；修复失效架构检查 | DONE；工具迁移、缓存清理和 ARCH009/ARCH010 扫描范围已闭合 |
| R-04 | 正式文档、目录与 CI 同步；相关检查通过并核验 Debug APK | DONE；文档 495 文件、Python 316/316、架构/正式准备和 APK 审计通过 |

本轮工程整理不关闭下方 v4 全领域运行时重构或设备验收。各自状态继续由实际证据裁定。

## v4 全项目重构当前计划

2026-09-05 起，本入口是全项目 A-G 重构的唯一进度权威。具体设计、全域源码地图、问题与
工作项追踪见 [v4 全域设计与实施契约](22_full_project_design_and_execution.md)。旧 M-00 至
QD 系列记录保留为历史证据，不能把旧测试数量、APK、终端 gitlink 或阶段状态当作当前结果。

本次覆盖 Kiyori 全部功能及 `libraries/terminal`，在 `main` 上执行经验证的阶段提交，最终交付到
Kiyori 自有父子仓库 `origin/main`。旧版“不推送”“libraries/terminal 暂不纳入”“安全分支”和
“迁移前后必须同步上游”不再适用。保留选择性上游维护，功能同步不与本次重构混合。
应用未发布，但 `com.kiyori` 身份、签名、当前数据、备份、外部协议和离线功能保持不变。

| ID | 目标与退出条件 | 状态 / 当前证据 |
| --- | --- | --- |
| A-01 | 父子源码可恢复；功能、依赖、APK、检查及运行指标有同口径基线 | 本地基线已建立；父子 bundle 和恢复克隆 fsck 通过；运行性能待设备 |
| A-02 | 全领域入口、状态、数据、失败路径和五条跨域链有源码证据 | 入口及关键链已盘点；各领域深入审查随 D 工作项继续，不能据此封板 |
| B-01 | 目标边界、迁移矩阵、兼容分类、风险和验收闭合 | v4 设计已形成；重大外部契约变更不在内部迁移中隐含执行 |
| C-01 | 修复基线契约失配，恢复可信架构/JVM/Lint检查 | 架构 19→16→12→0；主题批次 ARCH050 反例、290 Python、13 JVM、Debug/APK 通过；Lint 55 缺译错误及 35 无用资源警告已清除，标签数 plurals 已入 APK；最终 Lint 与历史高风险 baseline 继续审查 |
| C-02 | 人工/AI 共用唯一 Browser Runtime，去除非共享构造与下载反向依赖 | 构造与下载能力边界本地验证通过：WorkspaceConfig 与 WorkspaceDownloadDispatcher 均在 core.workspace，WebView 仅依赖能力接口，BrowserWorkspaceDownloadDispatcher 仍适配唯一 BrowserDownloadManager；App JVM、Python、architecture、formal/fresh-clone、Debug/APK 通过，设备待验证 |
| C-03 | 数据/工具不依赖具体 UI；状态和错误边界有测试 | 市场身份/记忆图事实提取已通过领域 JVM、250 项 Python、ownership 和 Debug/APK；MCP 参数解析与默认工具冷流已通过 43 项相关 JVM、architecture、Debug/APK；WorkspaceConfig、下载请求模型、规则读取器和变更处理组已迁移到 core.workspace，App JVM、architecture、Debug/APK 通过，权限继续实施 |
| D-01 | 应用壳、首启、设置、权限、设计系统边界及恢复 | 状态栏窗口作用域/Compose 观察本地验证通过：29 JVM、257 Python、ARCH048、Debug/APK；其余首启、导航和权限继续审查，设备待验证 |
| D-02 | 浏览器、搜索/历史/书签、广告/脚本及下载/播放完整链 | Browser WebSession userscript attach/detach generation guard 本地验证通过；其余会话、脚本、下载与播放链继续实施，设备待验证 |
| D-03 | AI 协议/流、会话、工具、角色、记忆、工作流完整链 | 待实施，依赖 C-03；保留请求至多一次与工具终态合同 |
| D-04 | ToolPkg/MCP/Skill/市场、WebChat/Mini App 注册与调用完整链 | MCP 注册代际/连接发布、工具至多一次、客户端/执行器取消、Socket 资源关闭、正文日志治理、参数解析、默认冷流与 ToolPkg clear 引擎释放本地验证通过：44 项相关 JVM、architecture、Debug/APK；workspace 等继续实施，设备待验证 |
| D-05 | 文件/SAF/备份、网络/代理/DNS、终端/Ubuntu/PTY完整链 | 文件目录生命周期本地验证通过：23 JVM、ownership、Debug/APK；文件操作/搜索一致性及其余领域继续实施，设备待验证 |
| D-06 | 语音/本地推理/虚拟角色生命周期和 native 边界 | STT/TTS 配置实例所有权与 Next 首次迁移已在本批实现：统一配置读取、缓存替换与 reset，删除 STT 静默替代引擎路径，新安装无 legacy TTS key 时启用 `builtin-next-tts`；23 项定向 JVM、真实服务音频解码和 Debug/APK 审计通过，native/lease/页面生命周期及同步读取性能、设备播放仍待治理 |
| E-01 | 构建输入/生成出口唯一，可复现；必要模块隔离有收益依据 | 已有输入与包体盘点；任务实现及各工具链待治理 |
| F-01 | 资源/并发/缓存缺陷闭环，性能与包体同口径对比 | 基线 APK 483709823 bytes；运行性能待设备，不以构建时间代替 |
| G-01 | 文档权威收束、兼容/依赖对账、全项目检查及最终 APK | 子模块 Markdown 误报已修复，本地全仓断链 1→0、299 Python、Debug/APK 通过；最终权威整理和全域总回归继续实施 |
| G-02 | 精确交付审计、父子 main 推送、local/tracking/remote ref 一致 | 待 G-01；libraries/terminal 有修改先交付子仓库 |
| G-03 | 设备/性能/数据恢复验收 | verification_pending；无设备操作授权 |

当前执行顺序：完成 A/B 设计记录，解决 C-01/C-02 代表链，然后依赖拓扑推进 C-03 与全部 D
领域。E/F 在受影响领域同步执行，G 汇总验收。某领域无须修改必须留下实际实现、依赖和
测试依据；范围内已确认缺陷不能移到“以后优化”以关闭工作项。

当前观察（2026-09-05 续接批次）：父 `main@21ab6afa38a18053f50b669f6e071622363caea9`
与本地 `origin/main` 分歧为 0/0，libraries/terminal 工作树干净。续接时父仓已有 PackageManager
代际、稳定标识快照和三份文档共五个跟踪文件修改及一个未跟踪测试，均保留并复核；本轮
继续本地修改与验证；当前用户已授权本轮提交推送。上轮仅检查源码的刷新测试已补为行为与接线测试，
外部缓存/registry 发布纳入同一锁，入队前登记请求，主动缓存失效推进代际。相关 JVM 12/12、
architecture `phase=m03`、formal readiness、diff 检查通过；Debug 构建 1m34s，235 tasks /
23 executed，APK 512626322 bytes，SHA-256
`DD2DC23A2F8EE041D8A02AACC8055D3FC2B2EAB9CC916CD76F20221F8DCEA0BC`，Debug V2 单 signer
与 16 KiB ZIP 对齐通过。当前批次加入 Next 默认 profile、legacy key 检测和 HTTP 速率模式；
真实端点 `http://5.45.99.149:8075/tts` 返回可解码 MP3。最终 APK 为 `512626322` bytes，
SHA-256 `27AA7E31E3DC1DD64622CB4AB376601B846F5E85E6BEC2B127ABE1950209405A`，44 DEX、
53 个 arm64 native library、54 个 AArch64 ELF、唯一 launcher、Debug V2 单 signer 与 16 KiB ZIP
对齐通过。此前全量 Lint
与各领域的旧验证记录保留其时点，不作为本轮全项目验收；G-01 总回归及设备验收仍未关闭。

## v3 历史设计与实施记录

以下章节及旧分项中的“当前”只表示其记录时点。有效实现和兼容合同继续保留，状态与本次
范围由上面的 v4 总计划裁定；首启通知/权限尤其遵守以下取代关系。

> 首启相关的旧 M-04D/M-05D 通知权限与 PermissionGuide 记录已被
> `docs/TODO/kiyori_first_run_experience/` 的 Kiyori 首启权限中心取代。历史章节中的
> `KiyoriMainNotificationPermissionCoordinator`、`PermissionGuideScreen` 和旧协议版本仅用于
> 迁移审计，不是当前 owner，也不得据此恢复启动后第二次授权。

## 当前结论

本项目适合重构，但不适合一次性重写、全局替换或立即拆分 Gradle 模块。

推荐采用双包根架构：

- `com.kiyori` 只承载 Kiyori 产品所有权明确的应用壳、产品功能、设计系统、平台能力与集成层
- `com.ai.assistance.operit` 保留 Operit AI 子系统、生态协议、序列化类型、外部反射入口、
  JNI/AIDL 和需要稳定类名的 Android 兼容入口
- 两个包根通过稳定 capability 合同和 `integration.operit` 适配层连接
- 任一浏览器、播放器、下载、设置或 AI 状态只允许一个 owner，迁移时只移动所有权，不复制实现

这不是品牌妥协。Android application ID 已是 `com.kiyori`，Kiyori 继续拥有产品身份；保留的
Operit 标识用于准确表达 AI 子系统来源、外部生态或运行时兼容合同。

## 已确认边界

- Kiyori 尚未发布
- 必须保留当前开发数据
- 后续继续同步 Operit AI
- 首阶段不修改 Gradle `namespace`
- libraries/terminal 暂不纳入
- 正式实施时允许本地安全分支、里程碑提交和 Git bundle
- 不推送远端
- 备份范围是 `D:\10_Project\Kiyori` 当前仓库、本地未提交文件、必要私有开发配置和基线 APK
- 不连接或操作手机、模拟器、ADB，也不把应用运行数据作为本轮源码重构前置条件
- 方案阶段已结束；当前已按批准范围完成 M-00、G-00、M-01、M-02、M-03 与
  M-04A1/M-04A2/M-04B1/M-04B2/M-04B3/M-04B4/M-04B5/M-04B6/M-04B7/M-04C/M-04D1/
  M-04D2/M-04D3/M-04D4/M-04D5/M-04D6/M-04D7/M-04D8/M-04D9/M-04E；M-04 已完成
  总封板；M-05A1、M-05A2、M-05A3 已完成 design/app/platform owner 迁移与本地总封板；
  M-05B、M-05C、M-05D、M-05E 已封板；M-05 design/theme/platform 阶段完成

## 现状证据

实施前源码基线为 `main@62464b05`，与 `origin/main` 一致；当前 `main` 已通过已审计的本地
里程碑提交向前推进，`origin/main` 仍未改变且没有执行推送。M-01 只在原包内完成
`OperitApplication -> KiyoriApplication` 纯改名，G-00 与后续加固门禁、测试和恢复证据已落地。
`libraries/terminal` gitlink 始终为 `8d5c2c22`，`tools/hotbuild/upstream-release` 始终保持未初始化状态。

主应用在 `com.ai.assistance.operit` 下约有 1146 个 Kotlin/Java 文件，一级分布为：

```text
com/ai/assistance/operit/
├── ui/             534
├── core/           266
├── data/           130
├── api/             76
├── util/            76
├── services/        23
├── integrations/    17
├── plugins/         14
├── widget/           7
└── provider/         3
```

当前依赖不是单向分层。主要跨层导入包括 `ui -> data` 630、`ui -> core` 481、
`core -> data` 214、`data -> core` 36、`core -> ui` 35、`services -> ui` 14。
在这些环存在时立即拆 Gradle 模块，会把包重构变成编译系统、依赖注入和资源拆分的复合风险。

Kiyori 与已刷新 `upstream/main@0921f749` 自共同基线后有 85 个同文件修改重叠，热点包括
`OperitApp.kt`、`MainActivity.kt`、`Theme.kt`、AI 对话、设置、工作流、Markdown 和构建文件。
因此未来同步不能继续把整个旧包根视为同一种所有权。

## 候选方案比较

### 方案 A：全局改名并整体移动到 `com.kiyori`

不采用。

它会同时改变数千个 import、序列化 FQCN、JNI 导出符号、AIDL、WorkManager worker 类名、
Android 组件名、ToolPkg Java bridge、脚本示例和上游补丁路径。即使能够编译，也无法证明已有
开发数据、系统角色、定时任务和插件互操作没有损坏。

### 方案 B：只改显示品牌，源码永久留在旧结构

不采用。

它能减少短期冲突，但 Kiyori 产品壳、浏览器、播放器和设置会继续埋在 AI 工具与旧 UI 目录中，
新功能仍会加深职责混杂，无法从结构上控制未来债务。

### 方案 C：双包根、兼容岛和分阶段迁移

推荐采用。

它允许 Kiyori 产品代码获得清晰目录，同时保留 Operit AI 的上游可识别性和生态兼容标识。
迁移可以按功能域逐步进行，每个里程碑都能独立构建、验证、提交和回滚。

## 目标结构概览

```text
apps/android/src/main/java/
├── com/kiyori/
│   ├── apps/android/
│   ├── capability/
│   ├── design/
│   ├── feature/
│   ├── integration/
│   └── platform/
└── com/ai/assistance/operit/
    ├── api/
    ├── core/
    ├── data/
    ├── plugins/
    ├── services/
    ├── ui/
    └── compatibility entrypoints
```

详细目录与依赖方向见
[目标包结构与依赖规则](02_target_package_architecture.md)。

## 总体实施原则

1. 先增加特征测试和架构门禁，再移动文件。
2. 一个提交只处理一种风险：纯移动、符号重命名、依赖反转或行为调整不能混在同一提交。
3. 迁移使用移动和单一委派，不复制状态 owner，不保留第二实现。
4. 数据文件名、DataStore、SharedPreferences、数据库、备份格式、Intent action、URI scheme、
   ToolPkg ID、序列化类型名和 native 名称默认不变。
5. 每个里程碑从干净工作树开始，完成静态检查、针对性测试、Debug 构建、APK 核验和差异反查。
6. 大领域迁移前后各同步一次 Operit AI；文件移动过程中不夹入上游功能同步。
7. 任何需要改变数据、协议、Android 外部组件名或 namespace 的事项单独立项，不作为目录整理附带动作。

## 与现有正式架构文档的关系

当前 [Kiyori 产品壳与导航架构](../../doc-src/architecture/kiyori_product_shell_and_navigation.md)
和 Browser TODO 仍把长期 Browser 目录写在 `com.ai.assistance.operit` 下。方案在
`ready_for_approval` 阶段不替代它们；本轮实施也没有移动 Browser、Player 或设置源码。

方案批准后的第一阶段已完成权威文档同步、G-00 门禁和 M-01 原包改名；下一源码里程碑前仍需
按本方案更新对应 Browser / Player TODO 的当前所有权记录。已有行为合同继续有效，包括单一
Browser Runtime、单一 PlayerSession、人工 UI 与 AI 共用状态、无第二数据 owner，以及现有
Back、presentation 和 Surface lease 规则。

`refactor_building_sys` 中的 Feature 模块隔离仍是独立草稿。本方案只规定先消除包级依赖环，
不把该草稿中的 Gradle 模块拆分视为已批准工作。

## 计划文档

1. [当前架构与命名分类账](01_current_architecture_and_naming_ledger.md)
2. [目标包结构与依赖规则](02_target_package_architecture.md)
3. [分阶段迁移顺序](03_migration_sequence.md)
4. [Operit AI 上游同步策略](04_upstream_sync_strategy.md)
5. [开发数据、备份与回滚](05_data_backup_and_rollback.md)
6. [验证矩阵与批准门禁](06_validation_and_approval_gate.md)
7. [源码所有权与文件迁移矩阵](07_file_ownership_and_migration_matrix.md)
8. [兼容合同与稳定标识清单](08_compatibility_contract_inventory.md)
9. [工作区、基线与备份作战手册](09_workspace_preflight_and_backup_runbook.md)
10. [里程碑执行模板与首批规格](10_milestone_execution_template.md)
11. [风险登记与停止条件](11_risk_register_and_stop_conditions.md)
12. [最终批准与实施就绪清单](12_approval_and_implementation_readiness.md)
13. [架构门禁与机器可读所有权规范](13_architecture_guard_specification.md)
14. [验证命令目录](14_validation_command_catalog.md)
15. [M-01 Application 原包改名精确影响清单](15_m01_application_rename_exact_manifest.md)
16. [M-00 权威文档同步精确清单](16_m00_document_authority_update_manifest.md)
17. [M-02 Application 全局访问平台化精确清单](17_m02_application_platform_access_manifest.md)
18. [M-03 KiyoriApplication 包迁移精确清单](18_m03_application_package_move_manifest.md)
19. [M-04 根组合与 Shell 精确实施清单](19_m04_root_composition_and_shell_manifest.md)
20. [M-05 Design 与 Platform 精确实施清单](20_m05_design_and_platform_manifest.md)
21. [Stage 4 前质量债务与开发就绪精确清单](21_quality_debt_and_stage4_readiness_manifest.md)

## 已批准的设计决策

用户已于 2026-07-31 授权在最终深度检查通过后正式实施，以下六项均按方案 v3 执行：

1. 是否批准双包根方案作为后续重构的唯一总体方向。
2. 是否同意把 Gradle `namespace` 视为独立的可选最终阶段，而不是本次重构的完成条件。
3. 是否同意 Android 系统可能持久化的旧组件 FQCN 保留为小型兼容入口，真实实现迁入 Kiyori 包。
4. 是否批准纯本地仓库备份方案：仓库外工作树快照、私有配置允许清单、安全分支、Git bundle、
   基线 APK 和临时恢复校验；不复制整个构建目录，也不涉及任何设备。
5. 是否批准在第一应用源码里程碑前先完成 G-00：机器可读所有权、稳定合同 snapshot 和
   M-01 允许差异门禁。
6. 第一应用源码里程碑是否按精确影响清单只在原包内处理
   `OperitApplication -> KiyoriApplication`，不移动包路径，也不同时修改
   `MainActivity`、`OperitApp`、主题或任何功能域。

## v2 到 v3 的纠正

方案 v2 曾得到方向性批准，但在任何安全分支、bundle、提交或源码变更发生前，用户明确纠正：
“开发数据”只指当前项目文件夹的开发状态，不需要手机、模拟器或连接设备；随后要求继续完善方案。

因此：

- v2 没有进入实施
- v2 中把设备备份设为源码写入硬门禁的内容作废
- v3 以纯本地仓库备份代替设备备份
- v3 增加 G-00 与 M-01 精确影响清单
- v3 已于 2026-07-31 获得实施授权

## 当前状态

本方案 v3 已获批准。M-00 与 G-00 已完成并提交；M-01 已在原包内完成
`OperitApplication -> KiyoriApplication` 纯改名，102 项门禁测试、771 项 JVM 单测、
Debug APK 和精确差异验证通过。M-01 保持独立本地提交，后续 G-00 加固另行提交并通过
bundle fresh-clone 的 102 项门禁回归。M-02 已完成四个窄 platform 合同、13 个 concrete
Application 消费者替换、ARCH017、合同测试与完整验证；Python `107/107`、JVM
`773/773`、Debug APK、v2 签名、16 KB 对齐和 player native packaging 均通过。
M-03 已把唯一 Application 移到 `com.kiyori.app.KiyoriApplication`，以 ARCH018 锁定
package-only 迁移、43 个过渡 Operit import、Manifest 与当时 6 个 Lint 路径；Python
`109/109`、JVM `773/773`、Debug APK、v2 签名、16 KB 对齐和 player native packaging
均通过。后续 M-04 完整 lint 再生成证明其中 1 条 `AppBundleLocaleChanges` 已失效，
当前 ARCH018 锁定旧路径 0、新路径 5。M-04A1 已拆出 Operit host CompositionLocal
合同，M-04A2 已把唯一根组合纯移动
并改名为 `com.kiyori.app.KiyoriApp`；M-04B1 已把 8 个 AI route/stack policy 符号移入
`com.kiyori.integration.operit.navigation`。M-04B2 已把 Browser exit presentation
contract 移入 `com.kiyori.capability.browser.presentation`，并把唯一纯 Shell
state/back owner 移到 `com.kiyori.app.shell`；旧 state 路径已删除，root 的过渡 Operit
import 从 45 降到 35。ARCH022/ARCH023、Python `117/117`、JVM `773/773`、Debug APK、
v2 签名、16 KB 对齐和 player native packaging 均通过。M-04B3 已把唯一
`KiyoriAppShell` host 纯移动到 `com.kiyori.app.shell`；ARCH024 锁定规范化源码、17 个
Operit import、唯一 helper owner、root 和测试接线。Python `119/119`、JVM `773/773`
与 Debug APK 审计通过。M-04B4 已把唯一 Modal AI Drawer host 纯移动到
`com.kiyori.app.shell`；ARCH025 锁定规范化源码、13 个 Operit import、唯一 owner、
App Shell 挂载和测试接线。Python `121/121`、JVM `773/773` 与 Debug APK 审计通过。
M-04B5 已把 primary destination presentation 声明组提取到
`com.kiyori.app.shell.KiyoriPrimaryNavigation`；ARCH026、Python `123/123`、
JVM `773/773` 与 Debug APK 审计通过。M-04B6 已把 Software Home 完整声明组提取到
`com.kiyori.app.shell.KiyoriSoftwareHome`；ARCH027、Python `125/125`、
JVM `773/773` 与 Debug APK 审计通过，旧 `KiyoriShellPages.kt` 只剩 Browser Search
声明组。M-04B7 已将这组代码提取到
`com.kiyori.app.shell.KiyoriBrowserSearch`，删除旧路径；ARCH028、Python `127/127`、
JVM `773/773`、Debug APK 与制品审计通过，APK SHA-256 为
`F104A5778C17FA518350FA22420E1073DF1A5FDC0540BF0119C7D3CDD8BBD0BF`。
M-04C 已把 route catalog、唯一 PackageManager-backed
navigation revision、ToolPkg listener、gateway lifecycle 和 route-root helper 移入
`com.kiyori.integration.operit.navigation`；ARCH029、Python `129/129`、JVM `775/775`
与 Debug APK 审计通过，APK SHA-256 为
`71A860FF9957FCAAB290669449159F8269F145C6C904FB94E8E2E3E0942FC402`。M-04D1 已新增
唯一 `com.kiyori.app.startup.KiyoriMainPendingRequests`，把 13 个分散字段收口为一个
Activity 持有的状态 owner，并保持 request ID 不匹配时不消费、分享失败时只清文件而保留
文字、OAuth take-and-clear 和 current navigation 不随 shortcut 消费清除的既有语义。
ARCH030、Python `131/131` 与 3 条新 JVM 合同测试通过；完整 JVM、formal readiness 和
Debug APK 封板均通过。完整 JVM 为 `778/778`，APK SHA-256 为
`3C0FA7301EF846C90D24CCCB0A4A0492D3A2E7374F9B24182640B17A89423F96`。当前进入
M-04D2，仅提取纯 Intent decoder；namespace、数据、协议、UI 行为、功能、libraries/terminal 和
设备均未改变或操作。
M-04D2 已把所有 long/string/parcelable/data payload 读取、action 优先级、OAuth/route/
Browser/share 分类移动到 `com.kiyori.app.startup.KiyoriMainIntentDecoder`，并让
MainActivity 的 10 个公开 action/extra 常量继续桥接同一字面值。decoder 不改写 Intent，
不调用 runtime、Toast、日志、lifecycle 或 request-ID；ARCH031 与 Python `133/133`
通过。完整 JVM 为 `783/783`，Debug APK SHA-256 为
`E4F53F4646191A935453252D8B0ACF0093F46F1F609648B437462771018B411F`。当前进入 M-04D3
display coordinator。M-04D3 已把 sustained-performance、refresh-rate mode/rate 选择和
hardware acceleration 迁入无状态唯一 coordinator；ARCH032 与 Python `135/135` 通过，
完整 JVM 为 `786/786`，Debug APK SHA-256 为
`53038237D9B31087CBE6BB1172B7943E988F62809366AA3C2798C716EE848E16`。当前进入 M-04D4
shared-content coordinator。M-04D4 已把 pending→SharedFileHandler 转交迁入唯一
lifecycle-bound coordinator，两个状态 owner 均未复制；ARCH033 与 Python `137/137`
通过，完整 JVM 为 `789/789`，formal readiness、lint baseline normalization、
Markdown links、`git diff --check` 与 Debug APK 封板均通过；APK SHA-256 为
`AE11A63373B55A7B7A65F59C07C00886ECFEF1D23083CED92CC8D96C498DFC45`。当前进入
M-04D5。M-04D5 已把最近任务可见性恢复移入无状态
`KiyoriMainTaskVisibilityCoordinator`，原两个调用时机保持；ARCH034、Python
`139/139`、3 条纯策略测试、完整 JVM `792/792`、完整 architecture、formal readiness
与 Debug APK 封板均通过；APK SHA-256 为
`F246315DBCCF89522C7AB2C14EA96E67234A79D8F76B84A05F5352409AE743BB`。下一独立切片
M-04D6 已把方向状态、纯 reducer 与确认对话框迁入唯一
`KiyoriMainOrientationCoordinator`，Activity 保留 lifecycle dispatch、Plugin Loading
hide 顺序与 `recreate()`；ARCH035、4 条方向行为测试、完整 architecture、Python
`141/141`、完整 JVM `796/796`、formal readiness 与 Debug APK 封板均通过；APK
SHA-256 为 `8E8BA68316543E9685743C3C0D893CC74484E3C2243B0DA71F103195C4209149`。当前进入
M-04D7。M-04D7 已把 MainActivity 启动阶段 notification permission launcher、纯决策、
rationale/request/result 处理迁入唯一 `KiyoriMainNotificationPermissionCoordinator`，
并保持 onCreate 前注册时机；ARCH036、4 条纯决策测试、完整 architecture、Python
`144/144`、完整 JVM `800/800`、formal readiness、lint、Markdown、diff 与 Debug APK
封板均通过，APK SHA-256 为
`555D0222EC1DDF9B58C69E1A6EF4CE931CADD4BDCC32C1BC157B9A47625E0D0B`。本次完整 lint
再生成删除 `51` 条失效历史记录，保留 `5792` 条，不吸收 `328` 条 current-only 问题；
ARCH018 当前锁定 Application lint 路径旧 0、新 5。M-04D8 已把 agreement /
permission-guide / content 三态 resolver、唯一 `showPermissionGuide` UI 投影与启动门禁
presentation 迁入 `KiyoriMainStartupGateCoordinator`；两个既有 preference owner、
Agreement/Permission 页面实现、300/500 ms 时序、plugin loading 与 content host 均保持。
ARCH037 正反向夹具 2/2、定向 JVM 7/7、完整 architecture、Python `146/146`、完整 JVM
`807/807`、formal readiness、lint baseline normalization、255 个 working-tree Markdown
文件、`git diff --check` 与 Debug APK 封板均通过；APK 大小为 `470053617` bytes，
SHA-256 为 `1F5835C63B6946182E3F004EF5EC75CC930E9C8F54A380C67237E9587600DDDF`。
主机文件系统 mtime 报告未来值 `2026-08-02 00:53:05 +08:00`，与权威任务日期
`2026-08-01` 不一致，只作为本机时钟异常记录。M-04D9 已完成只读边界收敛、ARCH038
失败优先证据与最小生产实现：新增无持久状态的一次性 content request projection 和唯一
`KiyoriMainContentHost`，并让 MainActivity 只挂载一次该 host。
`PluginLoadingState`、`setContent`、主题、startup gate、插件启动、方向对话框、lifecycle
和 Android/runtime side effect 均保留原 owner。ARCH020、ARCH030、ARCH033 已同步迁移
到新的 content-host owner；ARCH019 至 ARCH038、完整 Python `148/148`、完整 JVM
`134 suites / 810/810`、formal readiness、lint baseline normalization、255 个
working-tree Markdown 文件、`git diff --check` 与 Debug APK 封板均通过。APK 大小为
`470058476` bytes，SHA-256 为
`A568EBDF498CD531E3E799BBD6A763E36269E6C1008A524F45B8E5B510ABE26F`。严格
`:app:lintDebug` 仍报告既有未基线化债务 `31 errors / 289 warnings / 8 hints`，但 D9
source/test current-only 为 0、MainActivity 仅有既有 locale warning，baseline 保持
5792 条、stale 0、current-only 328 且未吸收新问题。M-04D9 已封板。

M-04E 已完成。MainActivity 继续作为稳定 Android launcher 与
lifecycle/runtime side-effect 执行边界，不移动、不复制；精确 ownership record
`operit-main-activity-compatibility` 已替代唯一到期 ARCH001 例外。ARCH039 锁定精确
owner 字段、稳定 package/FQCN/Manifest MAIN/LAUNCHER、32 条项目 import、
`com.kiyori.feature` 零依赖、唯一 content host 和旧例外清零，并证明精确文件 record
覆盖宽泛目录 owner、重叠宽泛 glob 继续失败。E2 只处理 M-04 owner 内可证明行为不变的
API/Compose lint，严格 lint 从 `31 errors / 289 warnings / 8 hints` 收口到
`27 errors / 287 warnings / 2 hints`；M-04 errors/hints 为 0，两条剩余 warning 分别转入
M-05 design/platform 和明确的 bundle/locale 发布策略。lint baseline 结构化交集为
`5792 retained / 0 stale / 316 current-only`，SHA-256 不变。

M-04 总封板通过 ARCH019 至 ARCH039、完整 Python `152/152`、完整 JVM
`134 suites / 810/810`、formal readiness、255 个 working-tree Markdown 文件、
`git diff --check` 与 Debug APK 审计。APK 为 `468983182` bytes，SHA-256
`81F6BA9436031AB20CBFB30C23F111A927FF0913D422A4BC602BBDD1CDEC38D5`；
package/version/label、SDK、Application、稳定 launcher、多进程、arm64 native、
player packaging、Debug v2 签名和 16 KB 对齐均保持。当前进入 M-05：先完成
design/theme/platform 的精确 ownership 清单、行为合同、风险与失败优先门禁，再做最小
owner 迁移；不整体移动 `util`，不复制主题偏好、权限事实或生命周期状态。

M-05 只读审计已确认旧 `ui/theme` 的纯 design、preference host、system-bar、AI 字体和
glass 必须拆分。M-05A1 已完成三个纯 `com.kiyori.design.theme` owner、11 个生产消费者、
偏好 adapter、测试拆分、ownership 许可和三份 SHA snapshot；旧 Browser/Settings theme
路径已删除。ARCH040 已取得缺少 `KiyoriColorSchemes.kt` 的 failure-first 证据，正反向
fixture 与真实实现 gate 通过。M-05A1 批准的两条 Kiyori design import 使 M-04B App Shell
规范化 hash 与完整项目 import snapshot 发生预期变化；ARCH024 输入校验已同步为项目根
约束并继续精确比较全部 import。封板通过完整 architecture、Python `154/154`、JVM
`135 suites / 810 tests`、formal readiness、lint `5792/0/316`、A1 影响文件 0 issues、
256 个 working-tree Markdown、diff、规定 Debug 构建和 APK 静态审计。APK 为
`471291682` bytes，SHA-256
`B8CD99D49D3F93745282C4E04F7FD7C158A875BE8897FF17161EC4D2C7F93646`；身份、SDK、
Application、稳定 launcher、多进程、arm64 53 native、零重复 basename、Debug v2 和
16 KB 对齐全部保持。M-05A1 已封板。M-05A2 已把纯 enum/data/color resolver 与 Compose
`MaterialTheme` adapter 拆为两个 `com.kiyori.design.theme` owner，锁定全部浅深色值、
枚举顺序、稳定 ID 映射、底栏 `#FFC153`、天气 `#C57C00/#FFD166`、`0.5f` luminance
阈值、55 个显式 import 消费文件、98 条 import 与测试所有权；旧
`ui/theme/KiyoriSemanticTheme.kt` 已删除，不保留 compatibility facade。M-04B AI Drawer、
Primary Navigation 与 Software Home 的精确项目 import/hash snapshot 随批准的 owner 迁移
同步。ARCH025/026/027/040/041、完整 architecture、Python `156/156`、JVM
`135 suites / 810 tests`、formal/fresh-clone readiness 通过。新鲜 full lint 暴露的
`27 errors / 287 warnings / 2 hints` 均不位于 A2 实际改动行；两个新 design 文件 0 命中，
baseline 交集保持 `5792/0/316`。规定 Debug 构建与 APK 静态审计通过，APK 为
`471292358` bytes，SHA-256
`60D613A5F9BFBD019296E21E05547DF16B0789FCDE73FF2699AFBAC415A8BBC0`；身份、SDK、
Application、稳定 launcher、多进程、arm64 53 native、零重复 basename、Debug v2 与
16 KB 对齐全部保持。M-05A2 已封板。M-05A3 已新增 pure design
`KiyoriTheme/KiyoriTypography`、app preference/font/Glass host 与 platform Application
system-bar owner，删除旧 `Theme.kt`、`OperitTheme`、`Theme.Operit` 和旧 root-theme test。
固定 Typography 与纯 `applyFontFamilyToTypography` 已迁入 design；Type 的配置字体、文件读取、
日志与 AI 局部字体适配保持原 owner。Liquid/Water Glass 算法与 PlayerActivity fullscreen
system-bar 不迁不改；M-05A3 历史封板 hash 为
`AEF88E8F34DD08098D858E4E5D3F36CBF1867AE36E6C44B96346F6A0BC11A756`，QD-04
ARCH042 hash 曾为 `0958C96D76C5C30E98EA84F08AC29CA576FA263C497AD1976BFEF9B4E326B7CA`；
2026-08-28 默认视频播放器增量后的当前保护值为
`61247CB0F9C67385C39574C2F11A48A810AD97A6A119FDF6B851850CF0354CA9`。
ARCH040/041/042、
完整 architecture `phase=m03`、Python `158/158`、JVM `134 suites / 810 tests`、
formal/fresh-clone readiness、fresh lint 影响面和 Debug APK 审计通过；baseline 交集为
`5792/0/316`。APK 为 `477957302` bytes，SHA-256
`9373518AEB8FA8BD2C02DCFDE5741833653A2D76AFE270D2C27F4D2BF88C0074`，身份、SDK、组件、
arm64 53 native、Debug v2 和 16 KB 对齐保持。M-05A3 已封板。M-05B 已新增唯一
`com.kiyori.platform.logging.KiyoriLogger` 与 `KiyoriLogTextFormatter`，把旧 AppLogger
收口为无状态兼容 facade，并让 8 个 Kiyori app owner 直接使用 platform logger；Operit
消费者、Provider bind、日志导出和两个 static-mock 合同保持旧入口。ARCH043
failure-first、正反向 fixture、真实 gate、ownership 与 ARCH018/020/032～037 已通过，
完整 architecture `phase=m03`、Python `160/160`、JVM
`135 suites / 813 tests`、formal/fresh-clone readiness、Markdown 和 diff 通过。full lint
保持既有 `27 errors / 287 warnings / 2 hints`；新 logging owner 为 0 命中，baseline
只删除迁移后失效的旧 `AppLogger.kt` `StaticFieldLeak`，结果为 `5791/0/316`。规定
Debug 构建和 APK 静态审计通过，APK 为 `477957302` bytes，SHA-256
`3A9BCBC711DB1FB735C3828AA1751F80B347C8C1FC7E34E783F16FFD96D631A1`；身份、SDK、
组件、多进程、arm64 53 native、10 个播放器目标库、Debug v2 与 16 KB 对齐保持。M-05B
已封板。M-05C 已把 callback 注册、current Activity 弱引用、activity/started count 与
foreground boolean 收口到唯一 `KiyoriActivityLifecycle`，把 keep-screen-on、plugin、
External Chat、microphone、PlayerCrash、VirtualDisplay 与 Shower 收口到唯一 Operit
integration；旧 `ActivityLifecycleManager` 完整 ABI 与 13 个 FQCN consumer 保持。ARCH044
failure-first、正反向 fixture、真实/完整 architecture、Python `162/162`、JVM
`136 suites / 817 tests`、readiness、fresh lint 影响面、Markdown、diff 与 Debug APK
审计通过。fresh full lint 保持既有 `27 errors / 287 warnings / 2 hints`，M-05C 四条路径
为 0 命中。APK 为 `477957302` bytes，SHA-256
`3792DD58C87D1DDD4F977BB8CD4B4407458EB911EC17CB0CB48CB8876184D2D3`，身份、SDK、
组件、多进程、arm64 53 native、10 个播放器目标库、Debug v2 与 16 KB 对齐保持。M-05C
已封板。M-05D 已新增唯一
`com.kiyori.platform.permission.KiyoriNotificationPermissionCapability`，把 API 33、
system grant/rationale、RequestPermission launcher 与 action resolver 从 app coordinator
迁入 platform；`OperitNotificationPermissionResources` 只桥接原两个 `R.string` ID。旧
`KiyoriMainNotificationPermissionCoordinator` 保持一参数构造、`checkAndRequest()`、
MainActivity 早注册/单调用、6 条日志和 2 个 Toast，且不再直接 import `R` 或系统权限 API；
其到期 ARCH004 exception 已删除。ARCH045 failure-first、ARCH036/045 正反向 fixture、
真实/完整 architecture、生产 Kotlin 编译、4 条 platform policy tests 与实施前后精确
javap、完整 Python `164/164`、完整 JVM `136 suites / 817 tests`、formal/fresh-clone
readiness、Markdown、diff、lint baseline normalization 与敏感签名扫描均通过。fresh full
lint 保持既有 `27 errors / 287 warnings / 2 hints`，四条 M-05D 路径为 0 命中。规定 Debug
构建和 APK 审计通过：APK 为 `477957302` bytes，SHA-256
`BB370BC2602880CA4DCE488F67DA4AB9F105C1CFF07A0E4D2FF31A3D3CC38B34`，身份、SDK、
组件、多进程、arm64 53 native、10 个播放器目标库、Debug v2 与 16 KB 对齐保持。M-05D
已封板。M-05E 已新增唯一 `KiyoriPaths` 与纯 `KiyoriBackupPaths`，旧
`OperitPaths` / `OperitBackupDirs` 保留完整 ABI 纯委派；目录、大小写、层级、plugin ID、
raw snapshot、备份格式和旧布局扫描保持。ARCH046、最终完整 architecture、Python
`166/166`、JVM `137 suites / 822 tests`、readiness、fresh lint、Markdown、diff、敏感审计
与 Debug APK 审计通过。APK 为 `477957302` bytes，SHA-256
`E6A5E78CFB4441399DC36D83583BF6F441441E3736A85A17759695D73ACF790C`。M-05E 已封板，
M-05 design/theme/platform 阶段完成。精确路径、消费者、非目标、
ARCH040/ARCH041/ARCH042/ARCH043/ARCH044/ARCH045/ARCH046、风险和验证见
[M-05 Design 与 Platform 精确实施清单](20_m05_design_and_platform_manifest.md)。

M-02 至 M-05 已形成 checkpoint
`6b6493a0bfd12072116e45fb733d551fad13e32b`，fresh clone 与 formal readiness 均通过。
当前先执行
[Stage 4 前质量债务与开发就绪精确清单](21_quality_debt_and_stage4_readiness_manifest.md)：
把 `317` 条 current-only Lint 按正确性、行为保持型现代化、资源、Android/Browser
平台合同和依赖五批收口；current-only 已在 QD-05 归零，继续清理完整 Kotlin 编译警报并
审计当前 `5776` 条历史 baseline 中项目自有的高风险项。完成该
质量门禁后再进入阶段 4 Browser 产品域。

2026-09-05 D-04 ToolPkg 生命周期小批：`ToolPkgManager.clear()` 现在在清空容器/子包索引的
同时原子移除并销毁其全部 `JsEngine` 执行上下文，manager 仍可继续获取新上下文；此前仅清
索引会遗留 QuickJS 线程和旧运行时。`ToolPkgManagerTest` 新增释放、索引清空及重新获取合同，
定向 JVM `ToolPkgManagerTest` 强制重跑通过（159 tasks / 159 executed），architecture
`phase=m03` 通过。真实 ToolPkg 安装、卸载竞争、进程死亡、设备和长时间运行仍为
`verification_pending`；本批规定 Debug 构建与静态 APK 审计已完成：`app-debug.apk` 为
`485671424` bytes，SHA-256 `B57C3C99FAE0DEF6377FFEA2D95C98B77773A23263D6F9040195467BA6F01A6C`，
包名/版本/SDK 为 `com.kiyori / 45 / 0.1.0 / 26 / 34 / 37`，唯一 launcher、arm64-v8a、
Debug V2 单 signer 与 16 KiB ZIP 对齐均通过。

2026-09-05 D-02 Browser 用户脚本生命周期小批：`WebSessionUserscriptManager.attachSession()`
现在以具体 `WebView` 和单调 generation 登记待处理 attach；`detachSession()` 在同一锁内推进
generation 并撤销 pending 项，主线程消费时必须通过 identity/generation 校验。这样非主线程
attach 与会话关闭交错时，旧 WebView 不会在销毁后重新注册 document-start/message bridge。
`BrowserInteractionContractTest` 新增时序合同；定向测试、architecture、formal/fresh-clone、
Markdown、diff 与 Debug/APK 证据均通过。Debug APK 为 `488708183` bytes，SHA-256
`6E0967EAEC84D8483328CABEB8B0C899AE50433C067A3D8AA3957BB8AFC362B1`，包名/版本/SDK 为
`com.kiyori / 45 / 0.1.0 / 26 / 34 / 37`，唯一 launcher、arm64-v8a、Debug V2 单 signer
与 16 KiB ZIP 对齐通过。真实 WebView provider、脚本安装卸载竞争、设备和长时间运行仍为
`verification_pending`。

2026-09-05 D-04 Skill 生命周期小批：`SkillManager` 以单一 `mutationLock` 串行化扫描、删除、导入
和内容读取。扫描先在局部 Map 中完成，再一次性发布不可变技能/错误快照；技能与错误快照的获取也在
同一临界区内完成，避免并发刷新、删除或导入时观察到半成品或已删除目录的旧引用。该批不改变 Skill
目录、`SKILL.md` 格式、导入协议、可见性偏好和系统提示词内容。`SkillManagerLifecycleContractTest` 定向
JVM 测试、architecture `phase=m03`、formal readiness、fresh clone、Markdown links 和 Debug/APK 静态
核验均已通过；APK 为 `485671424` bytes，SHA-256 `34186C829E2A5647001BCA35D3B2E9BBCADD432D4AA5462F635D554B63156E86`，
身份/唯一 launcher/Debug v2/16 KiB 对齐保持。真实 Android 文件系统、进程死亡、设备和长时间运行仍为
`verification_pending`。

2026-09-05 D-04 PackageManager 刷新代际小批：`getAvailablePackages(forceRefresh=true)` 触发的异步
扫描在入队前经 `PackageScanPublicationGate` 登记单调请求代际，复用 `initLock` 发布外部缓存、
asset snapshot、registry 和 runtime 更新。旧扫描不能穿过主动失效边界；行为与接线测试及
ToolPkgManager 相关测试共 12/12，architecture、formal readiness、差异和 Debug/APK 已验证，
具体产物见本文件顶部续接记录。真实文件操作、安装卸载事务、进程死亡、设备和长时间运行保持
`verification_pending`。
2026-09-05 D-02 Browser 用户脚本 attach/detach 竞态收口：在 pending generation 校验之外，
`WebSessionUserscriptManager` 现在用同一把 `pendingSessionAttachmentLock` 覆盖主线程 attach
从 pending 消费、旧 binding 清理、WebView provider bridge/document-start 注册到新 binding 发布的
整个临界区；`detachSession()` 先取得该锁推进 generation 并撤销 pending，再清理最终 binding。
这消除了 detach 已经开始后旧 attach 仍发布新脚本 binding 的窗口。定向
`BrowserInteractionContractTest` 通过；规定 Debug 构建通过，`app-debug.apk` 为 `488708094`
bytes，SHA-256 `D282CA97EA75490453902C929681E8262EB937D262E0B7DB0C176BBEB698C2EC`，身份、
唯一 launcher、arm64-v8a、Debug V2 单 signer 和 16 KiB ZIP 对齐保持。真实 WebView provider、
脚本安装卸载竞争、设备和长时间运行仍为 `verification_pending`。
