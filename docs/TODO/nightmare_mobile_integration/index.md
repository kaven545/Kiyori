---
status: verification_pending
---

# Nightmare Mobile 图片生成完整内置

## 目标与当前阶段

2026-11-12 用户确认：重做工具箱现有“图片生成”，完整内置 Nightmare Mobile，保留其 UI、交互及功能；先准备兼容、接线、环境、依赖与工具链，再逐项验收。后续才统一 Kiyori UI。本专项是该替换任务的唯一状态入口，旧专项仍保存旧引擎及数据的历史证据。

- 基线：Kiyori `main` / `4c40bc325571d1a6fe1f9a0bcfff34f2fd3ec4fd`，开始时工作树干净。
- 固定参考：`AbrahamPaulJ/nightmare-mobile@8e6f9a7d42a6cd32bf86a73f7d3293f54cc244f3`，源码版本 `1.6.294`。
- 名称与身份：继续使用“图片生成”、`toolbox.anima_local_generation` 及 `native.anima_local_generation`；不增加第二工具，不改变宿主包名与版本策略。
- 非目标：重新设计 UI、统一主题、另写简化执行器、迁移/删除旧模型与作品、改变模型/精度/画布冒充等价、发布、设备操作及范围外改动。
- 当前状态：原版全量源码已内置，兼容生成、入口及进程/存储/分享/通知适配已实现，原版 JVM 全量回归已有通过证据；最终定向回归、标准 Debug 构建与模块 APK 核验已通过。所有真实 UI 对照、生成、热稳定、前后台及真实网络均待验收。

## 权威入口

- [Kiyori UI 与管理交互](04_kiyori_ui.md)：最新增量为无侧滑入口、快捷模型、固定筛选、预览系统栏和工作流长按管理；现场保持 `verification_pending`。
- [源码研究与兼容方案](01_source_and_architecture.md)
- [功能与验收矩阵](02_parity_and_validation.md)
- [环境、依赖与构建准备](03_environment_and_build.md)
- `libraries/nightmare/upstream.json`：原版文件及依赖、原生制品来源锁。
- `tools/nightmare_mobile/integration.py`：准备、来源审计及生成兼容层的唯一入口。
- [旧图片生成合同](../../doc-src/architecture/anima_local_generation.md)：已有文件与运行时的历史兼容边界。

## 实施阶段

| 阶段 | 交付与完成信号 | 状态 |
| --- | --- | --- |
| P0 源码与环境 | 固定原版源码/测试/资产、依赖与制品；形成调用链、风险、对照矩阵；准备工具可以重复运行 | completed（核心固定制品、两个 JNI 原源码构建） |
| P1 模块与接线 | 同 APK library，原版 Activity/主题/资源，独立进程、存储、权限及分享；原工具入口与设置来源正确返回；Debug APK 核验 | 构建/实包接线通过；现场返回 verification_pending |
| P2 原版创作闭环 | 画布/流程/模型/作品/设置、下载导入、插件及图片生成执行链完整；原版相关回归通过 | 原版实现已接入、JVM 已通过，verification_pending |
| P3 扩展能力 | LoRA、ControlNet、参考图、图像编辑、蒙版/修复、人像、翻译/描述/标签、视频及 API/Agent 按原版接入验收 | 原版实现已接入，verification_pending |
| P4 原版一致性 | 同设备/语言/字体/尺寸/主题截图对照，功能与输出矩阵，取消、故障、前后台和重复任务；差异归零或逐项公开记录 | verification_pending |
| P5 旧实现退出 | 所有入口切换后删除已失效 UI 和接线；只保留有消费者的数据/工具链；历史资产保持可恢复 | completed：23 个旧 UI、7 个旧执行链源文件及专属测试退出；旧执行库/资产不再入包，旧数据/传输与转换工具保留 |

阶段必须按实际证据更新；编译通过不能将 P2–P4 直接标为完成。原版不支持的芯片和模型组合不自行放开或降级。

## 验证与回滚

1. 来源审计核对固定源码、完整文件集合、资产字节、修改允许清单与第三方归属。
2. 对进程/存储、资源映射、入口返回和协议进行定向验证；移植原版已有测试，不重写断言来制造通过。
3. 串行执行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`，核验 APK 中的原版组件、资源、JNI/native、单 launcher、minSdk 与宿主身份。
4. 按功能矩阵记录 JVM、构建、真机、网络及人工视觉证据；必要现场缺失保留 `verification_pending`。
5. 不删除旧模型/作品，不自动转换持久化；本轮变更可按精确文件差异撤回。入口切换与模块依赖同步回滚，不混用两套后端。

## 授权与风险

- 已授权本地源码适配、环境/依赖准备、工具箱替换与本地构建；2026-11-12 当前续做明确授权完成后提交并推送 `origin/main`。发布、设备及外部账号操作不在本轮范围。
- 原版 CC BY-NC 4.0 与宿主 GPL 的合并分发许可兼容问题未解决。保留原许可、NOTICE 与来源；模块/进程隔离不构成授权结论。公开分发前必须单独解决，不把本地技术验证当作许可批准。
- 宿主与原版的 Compose/AndroidX/ONNX 同一 APK 只能解析一套类。采用已固定宿主工具链，不降级宿主；编译差异通过最小兼容层处理，渲染/数值一致性须实测。
- 原版 target 35、minSdk 31，宿主 target 36、minSdk 26。Android 12 以下保留宿主可安装，图片生成明确说明自身 Android 12 门槛；不能通过 overrideLibrary 假装旧系统可运行。
- 大模型按原版按需下载，不预下载所有权重。环境完整与所有模型已安装分别表述。

## 本轮证据

- 2026-11-12：本地原版 main 生产文件 258 项、测试文件 454 项。GitHub 官方 compare 确认 `v1.6.293...8e6f9a7d` 的变化不包含 native 实现。
- 官方 `v1.6.293` APK：29,503,926 字节，SHA-256 `a79d7aedca16048d1368880b454d58f698e1a402136ca7e4311935ae45ec6f17`；原生制品与 1.6.294 UI 源码分别追溯，不伪称存在 1.6.294 发布包。
- 原版 Foxlet 源码固定 `3e6b7b006ff3837e45338eeac16698a504a51d02`；原版 QuickJS-ng 固定 `v0.16.2`。1010 个原版快照文件、36 个 Foxlet 文件和 13 个原生制品条目已通过完整集合与摘要审计，重复准备不会重写或放行被篡改的来源锁。
- 2026-11-12 `work/nightmare-test-07.log`：原版及兼容层 JVM 共 1696 项，0 失败、0 错误、6 跳过，含独立 JVM 的全屏作品测试。后续通知命名空间增量另行回归，不以该记录代替最终状态。
- Python 集成/DEX 解析测试 7 项通过；宿主 CI/文档/APK 审计相关测试 58 项通过；架构检查器行为测试 119 项通过。
- `work/nightmare-architecture-02.log`：本次删除与新增的所有权/消费者接线已通过；完整架构检查仍有 2 项基线错误（ARCH041 BrowserConsoleSheet、ARCH043 BrowserBookmarkFiles），已用基线 HEAD 核对原有 import 与缺失快照，不在本轮扩大修改。
- 最终宿主回归首次遇到旧 Anima 构建选择 Ninja 版本不符；本机锁定版 1.13.2 已存在，通过进程内 `KIYORI_NINJA_EXECUTABLE` 显式选择后重跑，不修改全局工具链或工具锁。
- 原发布 nmjs/nmqnn 为 4KB 对齐；没有放宽宿主 16KB 检查。现用原 C/C++ 和 CMake、原 QuickJS v0.16.2 归档、QAIRT2.49 头文件重建；`work/nightmare-jni-build.log` 和 `work/nightmare-jni-audit.log` 证明两库 PT_LOAD 均为 16384，3+14 个 JNI 导出与官方原库完全相同。此为构建/ABI证据，真实数值及 NPU 现场仍待验证。
- `work/nightmare-final-regression-02.log`：完整 Gradle 命令成功，原版/兼容层 1697 项、0 失败、6 条件跳过，宿主 4 个相关测试类共 24 项通过。完整原版 XML 另存 `work/nightmare-full-regression-02.zip`，防止后续定向回归覆盖证据；最后目录并发修正由独立定向回归覆盖。
- 6 项跳过分别为 Windows FileProvider URI 操作、真实 Int8GGUF 文件转换、真实 Anima29 转换、外部照片 Parser 参考，以及两个需要真实 LoRA/targets 的数值对照。没有把这些项目计作真机或真实模型通过。
- 原版语言卡片原本操作全应用 LocaleManager；内置后改接专属语言偏好/资源上下文，防止改变 Kiyori 语言。该适配晚于上述全量回归，另行运行原设置相关测试及隔离测试；最终 APK 必须包含该改动。

## 本轮续做计划与边界

2026-11-12 从同一基线恢复，既有工作区差异均对应该专项，不丢弃上轮实现。

1. 已确认上轮标准构建生成 APK 后，因新旧三个同名 DSP 资产而在严格包装检查失败；不放宽检查。
2. 消费者审计确认旧 Coordinator/LAN/worker/LocalDream 无产品入口，移除其 7 个生产文件、
   6 个专属测试及旧生成服务声明，退出旧 Local Dream/Anima QNN Gradle 制品接线与 CI 调用。
   已有模型/作品/偏好、格式解析、传输服务和显式转换工具保留；共享 MNN/Rust JNI ABI 仍随宿主存在。
3. 最终定向回归覆盖原设置页、模块语言/通知/存储与保留的旧数据授权；串行构建标准 Debug APK。
4. 实包审计同时要求新模块类/组件/资源/11项原字节与17个重建JNI导出存在、16KB ELF/ZIP 合规，
   并拒绝旧生成执行库/资产残留。完成源码与暂存允许清单、凭据/产物审查后提交推送 `main`。
5. 同设备原版 UI/真实模型/下载/分享/插件/视频/生命周期对照继续保留 `verification_pending`；
   本轮不安装、不改设备、不预下载全部模型、不宣称原样一致性验收完成。

回滚点仍为本轮起点 `4c40bc325571d1a6fe1f9a0bcfff34f2fd3ec4fd`；提交后需要回退时采用精确修复或 revert，
不重写远端历史。旧用户文件没有迁移和删除。

### 续做验证记录

- `work/nightmare-full-regression-02.zip` 内 198 份 XML 重新核对：1697 项、0 失败/错误、6 条件跳过。
- `work/nightmare-resume-regression.log`：最终语言/存储/通知隔离、原设置截图与独立全屏共 14 项，
  0 失败、1 项 Windows FileProvider 条件跳过；保留的旧数据授权及宿主目录/布局共 49 项通过。
- 集成脚本 10 项、宿主 CI/文档/APK 检查器 59 项、架构检查器 119 项通过；正式开发准备通过，
  文档检查 605 项、0 问题。原全量及本轮定向证据分别保留，不把不同运行的数量相加宣称全量。
- 已审阅旧生成服务移除的 manifest 语义变化，更新精确快照后定向 `check_manifest` 通过。
  完整架构扫描另有 ARCH041 BrowserConsoleSheet、ARCH043 BrowserBookmarkFiles 两项既有问题；
  已直接核对基线 `4c40bc32` 的对应 import，未将其修改混入本轮。
- 新增仅针对来源锁目录的 `.gitattributes`：保留原版 CRLF/空白，防止 Git 规范化破坏摘要。
  Git 索引内 1010 个 Nightmare 与 36 个 Foxlet 文件逐字节核验，0 不符；适配代码继续正常空白检查。
- 暂存允许清单已排除 work/build/.cxx、APK/SO/AAR、私密配置和凭据；高置信密钥模式扫描无发现。
  远端当前确认为原私有仓库 `Kiyori-CN/Kiyori`，不创建公开分发物，许可兼容边界保持未解决。

- `work/nightmare-final-assemble.log`：最终标准 `:app:assembleDebug --no-daemon --console=plain`
  成功（1m11s，331 个 actionable tasks），单 launcher、脚本代理/播放器包装检查通过；
  不再出现新旧 DSP 同名冲突。
- `build/reports/android/nightmare-release-candidate-audit.json`：实际 APK 的 12 个关键类定义与 5 个独立组件、
  原资产/字体/许可、11 项发布原生条目字节、两个 16KB JNI 的 3+14 个导出与 C++ 符号闭合通过；
  旧执行库/资产缺席。主 APK SHA-256：
  `4f0a5aa352b67a5e01cfecd717493e520920fdf09ca6b3e174de3d5df7019e3a`。

- 最后宿主审计发现新旧 `libcdsprpc.so` 可选声明重复；已退出旧 HMX 声明，由 Nightmare 模块
  唯一声明，并同步源 manifest 语义快照。最终重建和两套 APK 审计均通过。
- `build/reports/android/nightmare-host-release-candidate-audit.json`：完整宿主包身份、V2 签名、
  ZIP 16KB 对齐、全部 80 个 ARM64 原生库 ELF 对齐/C++ 符号闭合、图片处理独立运行时、
  companion 与旧执行链退出检查通过。使用锁定 JDK27+35，主包签名与既有配置证书及上次
  交付一致（`d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`）；
  companion 使用各自固定证书，不将默认 Android debug 证书误当主包签名。

## Kiyori 界面融合增量

2026-11-12 用户更新目标：修复工具箱胶囊首帧和图片生成启动黑屏，检查 AI/工具箱层级，
将图片生成全部界面统一为 Kiyori，移除上游品牌展示及赞助入口。
此前原样复刻要求不再作为当前视觉目标；功能、数据、来源及许可边界继续有效。
设计、覆盖清单与本轮验证见[界面融合](04_kiyori_ui.md)。当前实现与验收分别记录，不沿用旧截图结论。

后续增量将模型、工作流、作品、设置改为 AI 同款独立管理页；侧栏为彩色计数、工作流列表与底栏，
设备状态集中到第二行设备按钮的实时底抽屉。设置改为分组首页和分类详情，保留原选项/回调。
该轮范围、基线、Back 层级和设备采样合同仍在[界面融合](04_kiyori_ui.md)记录。

最新管理页增量将“模型 / 工作流 / 作品”改为固定小型顶栏，原导入加号位于同一行右端，
正文卡片、筛选和分类收紧。设置页继续使用原工作台标题；验证与交付证据仍由界面融合分项维护。

## 下一验收门槛

技术接入、旧入口替换、环境复现与本地构建/实包核验已完成；本专项整体保留 `verification_pending`。
用户已报告前一 APK 可下载模型并生图；本轮 UI 增量仍需在获准的真实设备上复测冷/热启动、
工具箱胶囊首帧、UI/手势/返回、相同模型/精度/画布参数出图，以及分享/插件/视频、前后台与连续任务。
当前视觉目标为 Kiyori 融合，不再要求原版 UI 一致；功能对照与性能结论仍须记录设备和参数。
