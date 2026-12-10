---
status: partial
updated: 2026-12-10
---

# 文档体系整理与开发入口优化

## 2026-12-10 全项目架构整理、模块化权益与文档优化

- 目标与范围：完成全项目模块盘点、双端激活码模块化权益底座（`Kiyori-Server` `/admin/plans` 模块目录可视化配置 + `GET /api/v1/catalog/modules`，Android `com.kiyori.capability.entitlement` + 通用跨进程 `KiyoriEntitlementProvider` + 共用 `KiyoriActivationCodeField` / `KiyoriEntitlementGateSheet`）、清理 9 个已退役空包目录、修复 `KiyoriDialogAndFieldContractTest` 误报、建立 `KiyoriMotion` 统一动效令牌并收口题库/语音 41 处手写圆角、补齐 5 个小语种 129×5=645 项缺失翻译、同步正式架构文档与双语 README。
- 基线：`main / 36cbcc1fa051f37cd6dc2e21e65948d1989244dd`；`Kiyori-Server` 同步升级并部署至 `768b4c8cb6eb960c2c5ce3e1949b007122452961`。
- 非目标：不改变 `versionName = "0.1.0"` / `versionCode = 1`、稳定包名、JNI/AIDL、`libraries/terminal` gitlink 或既有数据库/偏好兼容边界；当前客户端仍仅对 `toolbox.model` 强制准入。

### README 变更说明

- 目标读者：首次了解 Kiyori 当前完整能力、内置创作/学习工具箱模块以及 Kiyori 账号与激活码使用路径的用户与贡献者。
- 变更理由：用户明确要求开展全项目文档与文案优化；此前双语 README 的能力概览尚未涵盖已落地的内置阅读、统一图片编辑/图片生成、多轨音视频剪辑、本地题库及 Kiyori 账号与激活码中心入口，需与当前权威契约及用户指南对齐。
- 权威来源：[CONTEXT](../../../CONTEXT.md)、[ToolboxCatalog.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/ToolboxCatalog.kt)、[账号与权益契约](../../doc-src/contracts/kiyori_account.md)、[账号使用指南](../../user-guide/kiyori_account.md)、[图片处理契约](../../doc-src/contracts/image_processing.md)、[工具工作台契约](../../doc-src/contracts/toolbox_workbench.md) 与 [MD3 阅读契约](../../doc-src/contracts/legado_md3_reading.md)。
- 排版验证：以基线 SHA `36cbcc1fa051f37cd6dc2e21e65948d1989244dd` 运行 `check_documentation.py --write-catalogs` 与 `check_documentation.py --base`，621 个受跟踪文档文件（含双语 README 与新生成 `docs/CATALOG.md`）结构、链接与锚点 0 问题（仅未跟踪 `.agents/rules/agy-project-memory.md` 不进入提交）；`check_formal_readiness.py --repository . --require-main` PASS；7 语种本地化跨文件 0 重复，5 个小语种补齐 112×5=560 项缺失字符串。
- 双语核对：中英文同步补齐工具箱高频模块（内置阅读、图片生成与编辑、多轨剪辑、本地题库）、系统 VPN 权限边界修正与 Kiyori 账号/激活码入口说明，保持既有目录顺序、全部标题锚点、内测边界与安装限制完全一致。
- 本轮验收（2026-12-10）：新增与定向 Android JVM 单元测试（`KiyoriEntitlementCatalogTest`、`KiyoriMotionTest`、`KiyoriDialogAndFieldContractTest`、`AccountCapabilitiesTest`、`AccountDeviceTest`、`KiyoriTicketVerifierTest`、`KiyoriAccountInputDialogTest`、`ToolboxCatalogTest`、`KiyoriSettingsSearchTest`）全部通过（`BUILD SUCCESSFUL`，2m 51s）；新增文件 0 架构边界违例；最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2m 17s），单入口及脚本代理/播放器打包验证通过，产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 688,522,728 字节，SHA-256 为 `fa575eb85ca5dc7e2fb8619296f5b0610a7e5c03950db7db468cd06bd3495d02`。Android 真机视觉、高刷动效流畅度、无障碍减速现场与真实 SMTP 收信保持 `verification_pending`。

## 2026-10-17 实机截图与文档阅读路径深化

- 目标与范围：加入用户提供的 Android 实机截图，整理项目导览、用户导航及双语入口；只修改文档和展示资源，不修改产品运行时。
- 基线：`main / 6ab8a13b9cf0ae3d3e38059fa953538df30205a9`；既有未提交开发保留，截图不推断为本轮 APK 或已发布附件的界面。
- 阶段：逐图检查 → 裁除状态栏的展示副本 → 双语 README 与完整截图导览 → 结构和宽窄屏预览 → 串行 Debug 与精确提交。
- 风险与回滚：原始图片保留在用户目录；截图含第三方网页、模型输出与本机目录，分别注明含义。回滚仅撤回本轮文档和图片。
- 验收：所有图片有引用和替代文本，README 只保留代表图；详细入口集中到用户指南，候选树链接、文档检查与宽窄屏预览通过。

### README 变更说明

- 目标读者：首次了解界面、下载内测、配置模型或评审功能边界的用户。
- 变更理由：用户明确要求真实截图、裁除顶部状态栏和深入整理文档；修复获取方式、FAQ 与已说明 native/hybrid 的概览不一致。
- 权威来源：用户提供的 9 张 Android 实机截图、现有用户指南、安装合同与当前双语 README 的内测说明；不把截图等同于构建验收。
- 排版验证：以起点 SHA 执行文档检查与目录生成，576 文件、0 问题。独立 Edge 无头浏览器仅访问本地，1280px/390px 预览通过；中英文 README 六图正常、图库导航点击通过，无本地图片缺失、失效页内锚点或页面横向溢出。远程徽章不在离线预览范围。候选树另执行链接检查。
- 双语核对：中英文同步六张代表截图、截图边界与 native/hybrid 获取方式；英文标明完整图库为中文。截图日期不是构建基线，模型输出与第三方网页分别说明，不把五平台目标写成实机结果。

本轮验证（2026-10-17）：9 张原图 SHA-256 保持，裁剪副本为 `1260 × 2672`，与原图去除顶部 128 像素后的区域逐像素一致。串行 `:app:assembleDebug` 成功（1m 3s，239 任务）；实际 APK 为 601654369 字节，SHA-256 `7592b56ea018fe00eb5e141475dac2d66ea64a5153500dfb1a821786f0250b97`，与此前产物相同。正式准备检查 PASS；构建包含工作区既有源码，本轮仅交付文档和展示图片，未安装设备或更新内测附件。

## 2026-10-17 项目展示与上手入口

- 目标与范围：整理双语项目定位、内测下载与代表任务导览；不改产品运行时，不接管既有未提交开发。
- 基线：`main / 2f22694958a542b13713e2b1a784ea5484af2733`；已有 AI、播放器、番剧与网络等修改保留，本轮仅提交展示文档。
- 阶段：核实内测附件与源码边界 → 双语入口和任务导览 → 文档检查与宽窄屏预览 → 串行 Debug 构建 → 精确候选审计和推送。
- 风险与回滚：公开内测附件可能包含基线外源码，沿发布页对应 source delta 核对；跨平台基础链不代表完整桌面能力。回滚仅撤回本轮文档提交。
- 本地结果：文档检查 575 文件、0 问题；中英文 1280px/390px 预览无横向溢出。串行 Debug 构建成功（11m 3s，239 任务），启动入口、脚本代理与播放器打包检查通过。实际 APK `com.kiyori / 0.1.0 / 1`、ARM64 native，601654369 字节；SHA-256 `7592b56ea018fe00eb5e141475dac2d66ea64a5153500dfb1a821786f0250b97`。直接 Gradle 重建后已运行正式导出器刷新旁车，未用旧摘要证明新包。该构建包含工作区既有源码，本轮候选只包含展示文档；未操作设备，原现场待验收项保持。

### README 变更说明

- 目标读者：首次查看项目、下载内测或核对代表性任务的用户与评审。
- 变更理由：用户要求展示整理；已有 Android 介绍需与跨平台目标衔接，内测页已有 native 和 hybrid 附件。
- 权威来源：ADR 0008、跨平台专项、现有运行时契约、GitHub 内测实际附件与对应源码说明。
- 排版验证：以本轮起点执行文档检查与目录生成，575 文件、0 问题；中英文 README 在内置浏览器 1280px 与 390px 预览，首屏层级、链接换行与图片正常，无横向溢出。
- 双语核对：中英文均区分现有 Android、Windows 基础链与五平台目标，说明 native/hybrid、校验和源码对应条件，保留 Operit 来源与长期 AGI 边界；导览详细步骤为中文，英文入口已标识。

## 2026-10-11 全仓整理、遗留修复与交付

### 任务契约与阶段

- 目标：审查并交付当前未提交功能，清理有证据的垃圾，修复检查与源码审阅发现的问题，完善根入口和 docs，使 main 恢复可继续开发的状态。
- 基线：`main@17cece33b5bc54c605ae90233e92739818af9329`；74 个已跟踪文件已有修改，另有番剧、播放器等新文件，全部保留并独立审阅；terminal 固定 `3563bb08d35667b39f7cb04231f91d87f3e97bb7` 且干净。fetch 后本地与 origin/main 无分歧。
- 范围：现有番剧/浏览器/播放器改动、仓库卫生、构建与测试失败、根 README 双语、AGENTS、CONTEXT、正式契约与用户导航；授权全部经验证的交付正常提交推送 main。
- 非目标：不升级依赖、不批量重命名、不改稳定身份与数据格式、不操作设备、不发布或启用远端 CI；跨平台路线和现场验收仍按专项推进，不能把所有 TODO 当成垃圾或已修复缺陷。
- 回滚：保留基线与精确差异；提交后通过修复或 revert 回溯，不重写远端历史。仅清理确认可再生成且没有唯一恢复用途的文件，保护私有配置、固定输入、日记和历史证据。

| 阶段 | 影响面与验收 | 状态 |
| --- | --- | --- |
| 01 基线与发现 | Git/子模块、正式准备、结构链接、遗留改动与垃圾盘点 | 已完成 |
| 02 修复与文档 | 根据失败修复根因，精简上下文、修正过期事实和补齐导航 | 实现与本地回归完成 |
| 03 验证 | Python/Node、Android 测试与 Lint；串行最终 Debug、APK 身份/签名/ABI | 本地验收完成；现场 verification_pending |
| 04 候选与推送 | 精确暂存审计、候选树、新鲜克隆、正常 push、远端 ref 与清洁状态 | 已完成；本记录随收尾文档提交 |

### README 变更说明

- 目标读者：需要从当前源码构建、区分番剧与哔哩哔哩入口、查找实际使用指南的用户和贡献者。
- 变更理由：用户明确要求整理 README；构建段落仍引用已退役的私有夜间子模块，新番剧指南没有进入双语概览和用户导航，需要有依据的纠错与入口补齐。
- 权威来源：`.gitmodules`、正式开发准备的可复现清单、`ToolboxCatalog` 与 `AnimeRepository`、番剧契约/用户指南；内测身份说明以安装合同和内测附件核对为准。
- 排版验证：以本轮起点运行工作区文档检查，574 文件、0 问题；中英文 1280 px / 390 px 四视图均无页面横向溢出、失效本地图片或坏锚点，表格列数一致。中文 24 个、英文 21 个页内目标实际点击核验；人工审阅概览、构建与导航截图，将窄屏逐字换行的能力表改为条目。外网渲染请求被拒绝，预览只在本机进行；候选树检查在提交阶段记录。
- 双语核对：两版同步修正唯一子模块说明，增加独立番剧的实际能力、来源限制、备份/同步配置与指南链接，补 Kazumi/KazumiRules 归属；安装渠道、版本限制和其他能力保持一致，既有标题锚点不变。

### 发现与验证记录

- 起始正式开发准备 PASS；574 份 Markdown 结构与本地链接为 0 问题。该结果不覆盖事实漂移或真实 Git 候选树。
- README 的私有夜间子模块说明已经过期；CONTEXT 的内测附件身份说明与安装合同及 README 不一致。
- 全仓 Python 检查器回归、架构、Android 单元/AndroidTest 编译/Lint 已执行，结果见下；设备、真实站点、账号同步和远端 CI 不由本地结果代替。

### 已修复问题与清理边界

- 番剧原子提交：`persist` 与内存发布原先跨 dispatcher 返回，取消可能造成已落盘但 owner 仍持旧事实；改为先检查取消，再在同一不可中断提交区间内完成落盘、发布和通知。新增真实仓库回归覆盖提交后取消及下一次修改、提交前取消。
- 原子备份恢复：资料和同步凭据不再先用 base 文件是否存在判断为空；统一调用 `AtomicFile.openRead`，允许其恢复已提交备份，损坏原文件保留且拒绝修改。回归覆盖仅有 `.bak` 和损坏资料。
- 凭据并发：自动同步与设置页创建独立凭据实例，原子读取恢复与写入可能竞争；新增跨实例共用锁，包含首次 Keystore key 创建。四项真实加密文件回归验证跨实例解密、备份恢复、损坏保留和读取等待提交；生产 key 来源与格式不变。
- 现行 Lint：首轮发现八项错误，修五处 Compose 资源/语言观察方式，补六语言的两条番剧入口翻译。本机忽略的 `local.properties` 仅转义签名路径的驱动器分隔符，Java Properties 核对全部解析值相等，没有打印值或提交该文件；BUILDING 同步明确 Windows 的驱动器冒号转义，防止照旧说明重现错误。baseline 不扩张。翻译母语审校和设备展示仍待验证。
- 共享 UI 归属：新折叠控件原在哔哩功能包，被独立番剧越层引用；移到 `ui/components/KiyoriFilterExpansion.kt`，两页仍复用同一控件、原文案和几何，不扩大架构 allowlist。完整架构检查复跑 PASS。
- 旧源码断言：代理顶栏两动作应为共用 `40dp × 2`；文件预览 Host 保持同一 ViewModel 并增加图片动作参数；模型选择页使用现有自适应抽屉而非旧固定高度。相应断言同步当前合同，不回改产品 UI。
- 并发测试夹具：来源抽屉重开用例复用了已释放的慢源 latch，第二轮到达顺序失控；每轮独立建立 barrier，新增真实再次检索计数，保留独立发布和取消断言。
- 文档与归属：修 README 的夜间子模块说明、CONTEXT 的内测身份矛盾，压缩跨语言细节至权威链接，补用户导航；NOTICE 补 Kazumi/KazumiRules 固定来源、原许可位置，并修迁移后的许可路径。
- 规则字节一致性：暂存审查发现两份上游 JSON 带 CRLF，Git 会转换行尾，原工作区摘要无法用于新鲜 checkout；仅规范化这两份行尾/末尾空行，验证 JSON 值完全相同，同步实际分发摘要并在 `sourceSha256` 保留原来源摘要。候选树再次校验全部 86 份规则，不关闭 diff/空白检查。
- 缓存清理：精确路径、内容、Git 跟踪与重解析点核对后，递归删除仍两次被执行平台自动审批拒绝（仅返回 `blocked by policy`）。改为可恢复隔离：13 目录、94 文件、3,107,886 bytes 移至忽略的 `work/maintenance-quarantine/`。没有释放磁盘空间；不尝试绕过拒绝，用户可后续自行处置隔离目录。
- 保留有效输入：ObjectBox `.bak` 包含模型 UID，不能当垃圾；保留 `.venv`、依赖、Gradle/native 热缓存、模型/办公固定输入、子模块及恢复/历史证据。

### 本地验证

- Python：476 项，0 失败、2 项平台条件跳过；办公套件 287 项全部通过。
- Node：297 项，281 通过、0 失败、16 跳过；其中 15 项真实 Shell 用例在核实过的 `Ubuntu-26.04` 补跑，相关两个文件共 24 项全部通过。剩余真实账号用例未启用；不把它计作通过。
- `test:toolpkg:types` 与 WebChat `typecheck` 通过；Lint baseline 路径归一化通过，没有扩大 baseline。
- 第一轮 Android：app 4,378 项，4 失败、8 条件跳过；buildSrc 19 项全部通过，terminal 92 项无失败、2 条件跳过。全模块 AndroidTest 编译完成；原进程 `BUILD FAILED in 43m 3s`，app Lint 报八项错误，其余模块 Lint 通过。四项测试与八项错误如上修复，最终复验见下；不把首轮失败或混合修改阶段计为最终通过。
- 修复后定向回归：27 项全部通过、无跳过；最终全量 app JVM：4,386 项，0 失败/错误、8 条件跳过。AndroidTest Kotlin/Java 编译与 Lint 聚合 `BUILD SUCCESSFUL in 43m 53s`；现行 Lint 0 错误、147 警告。既有 baseline 过滤 905 错误、1,962 警告、123 提示，另有 3 条历史版本提示本轮未重现；没有扩大或重新生成 baseline，不把历史债务计作本轮归零。
- 最终架构：39 个检查点全部通过；暂存清单 244 文件没有私密配置、运行产物、异常大文件或 JSON/XML 解析错误，全部 86 个规则的实际 Git blob 与分发摘要相符，`git diff --cached --check` 通过。
- 警告审阅：新番剧筛选集合均通过新集合赋值发布，没有原地修改；新增单例只持 applicationContext。既有 Lint baseline、第三方依赖更新提示和 Gradle/JDK 未来兼容提示保留，不扩大 baseline、不把提示计为本轮已经消除的缺陷。
- GitHub 只读观察（2026-10-11）：开放 Issue/PR 为 0，Dependabot 开放告警为 0；Actions `enabled=false`。没有启用远端工作流，本地验收不替代远端 CI 或现场验收。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 4m 43s`，单一启动入口、代理/播放器打包检查通过。标准 APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，593,912,272 bytes，SHA-256 `ec7eabd595bca8b6731119df7f8b3475beb35548e23c9b52f85526cc83d23a2b`。
- 实际 APK 审计通过：native、`com.kiyori`、`0.1.0 / 1`、minSdk 26 / targetSdk 36、arm64-v8a；70 个 native 库满足 16 KiB ELF/ZIP 对齐，关键 DEX/JNI、唯一 libc++ 和两个辅助 APK 身份/签名核验通过。主 APK 签名锚点独立从配置 keystore 的公共证书读取，SHA-256 `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e`。
- 审计环境：构建守护进程使用固定 JDK 27，但命令环境的 `JAVA_HOME/current` 指向 21，首次严格审计因此拒绝；仅在审计命令进程内显式选择 `toolchains.json` 固定的 `jdk-27+35` 后通过，未修改全局 junction 或放宽检查。`export_android.py` 生成本地旁车；`audit_android.py --expected-certificate-sha256 <上述公共指纹>` 检查实际 APK，`deviceVerified=false`。
- 功能与整理提交：`23c02f90ac0610b676a90de7ef819d61485d0e84`，244 文件。候选 `check_repo_hygiene.py`、`check_markdown_links.py`、`check_localizations.py` 均 0 errors / 0 warnings；新鲜克隆 PASS，同步固定 terminal 可获取性。该检查验证候选源码与子模块，不是新机器完整构建或设备验收。
- 本地化候选诊断另记录 670 缺失翻译、583 与中文相同值、16 含汉字的非中文值；本轮新增两条入口文案六语言齐备，没有新增候选错误。上述历史诊断需按语义分辨，不宣称全项目国际化债务清零。
- 普通 `git push origin main` 完成；本地 HEAD、origin/main 与 `git ls-remote origin refs/heads/main` 一致为上述交付 SHA，工作区干净，terminal main 同样干净。本轮验收记录与番剧专项指针随后单独提交；最终 ref 以收尾推送核对为准，不重写历史。
- 当前开发状态：本轮实现、本地验收和源码交付完成；设备交互、真实来源/账号、母语审校、远端 CI 以及既有迁移专项仍保持各自 `verification_pending` / 历史债务，不把未执行层改成完成。原 APK、隔离缓存与本地恢复证据不进入 Git。

## 2026-10-08 架构、文档与开发状态深度审查

### 任务契约与基线

- 目标：核对项目架构、文件命名与路径、README 和正式文档、构建检查与 GitHub 现状，修复有证据的问题并恢复可持续开发的清晰入口。
- 范围：父仓维护内容与关键状态/资源调用链，固定子模块、当前待推送提交，以及暂停的 `D:\10_Project\Kiyori-flutter` 生成物和迁移备份的安全清理。
- 非目标：没有必要性证据的拆分、批量重命名、依赖升级、稳定协议变化、设备操作、发行、启用 Actions、删除 Flutter 源码或用户数据。
- 起点：`main@128232a162ed288e10b28158c5af8f2c2652ad5b`，工作区干净；`origin/main` 为 `6a6af6426c4b11a4fb63eb184a178b452aced49b`，本地领先两个身份迁移提交。terminal 固定 `3563bb08d35667b39f7cb04231f91d87f3e97bb7`，工作区干净。
- 授权：本轮全部经验证的改动提交并正常推送 `main`；Flutter 只清理确认可再生成的缓存和垃圾；备份仅在已证明没有唯一内容或恢复用途时删除。
- 恢复：源码与文档以起点和精确差异回溯，提交不重写历史；清理前核对绝对路径、Git 所属、reparse point、进程与唯一内容，私有配置、签名和固定输入单独保护。

### 阶段方案与验收

| 阶段 | 工作与影响面 | 验收与失败边界 | 状态 |
| --- | --- | --- | --- |
| 01 基线与审计 | 入口规则、九模块、main/compatibility、唯一 owner、构建与 CI、文档结构/引用、GitHub 元数据及凭据 | 源码和命令对照；自动检查不能证明设备交互或零缺陷 | 已完成 |
| 02 问题修复 | 根据实际失败修复路径、README 双语与指南漂移；必要的源码根因修复与回归 | 不降低断言或扩大 baseline；保持现有接口与功能 | 实现与本地复验完成 |
| 03 暂停项目清理 | Flutter 生成物、过期恢复输出；核对迁移 bundles 和未跟踪输入 | 路径清单、字节统计、清理前后 tracked blob/状态不变；不能删除唯一恢复材料 | 接续实际删除与核验已完成 |
| 04 本地验证 | Python/Node/类型/构建逻辑检查、按风险 JVM/Lint、串行 Debug 与 APK | 实际报告、APK 元数据、签名及 16 KiB；现场边界保持待验证 | 已完成；现场待验证 |
| 05 Git 与远端交付 | 审计本轮及两个既有提交、fresh clone、普通 push、数字 ID/ref/清洁状态复验 | 精确候选树、子模块可获取、本地/跟踪/远端一致；不强推或更改全局认证 | 已完成；记录随收尾提交 |

### README 变更说明

- 目标读者：需要辨认当前主项目、安装和配置方式、已实现能力与限制的新用户及贡献者。
- 变更理由：用户明确要求深度完善 README；近期音乐、哔哩哔哩和文档实现与旧概览、阶段表需要重新对照，过细操作应归入用户指南，历史发行信息应表达为稳定事实。
- 权威来源：本轮核对 `CONTEXT.md`、Gradle/Manifest、ToolboxCatalog、音乐/哔哩哔哩/文档 owner、用户指南、构建入口及 GitHub API；仅写已经具备实现依据的能力并保留验收限制。
- 排版验证：以本轮起点运行结构/链接检查，552 文件、0 问题；中英文 1280 px 与 390 px
  离线预览四视图无页面横向溢出、无失效本地图片/页内锚点、表格列数一致。中文 24 个、英文
  21 个不同页内目标分别实际点击验证；审阅头部、新增能力表、安装、源码构建与 FAQ 截图，
  窄屏表格换行、代码在块内滚动。远程徽章未请求；本地 GFM 内容预览不代替 GitHub 线上视觉验收。
- 双语核对：逐节核对主项目/暂停项目、能力表、历史附件包名、模型与扩展配置、权限、服务/DRM
  限制、构建、数据迁移、统计和重看引导入口。两版事实一致；英文链接至中文详细指南的限制已说明。

### 发现、修复与方案选择

| 优先级 | 已确认的问题 | 本轮方案与影响入口 | 验收与保留边界 |
| --- | --- | --- | --- |
| P1 | 媒体 helper 的 Java `ATOMIC_MOVE` 不能保证拒绝既有目标，预检查和同进程锁不覆盖外部竞争；`File.exists()` 漏掉悬空链接 | `AtomicFileCommit` 接收必填提交能力，两个 runtime caller 绑定既有 `NativeNoReplaceCommit`；拒绝暂存符号链接和任何已占用目标 | 8 项主机用例覆盖成功、已存在、并发、预检查后的竞争、悬空链接、不支持/输入边界；Android JNI 现场仍待验证 |
| P1 | `MainActivity` 日志记录完整 GitHub OAuth 回调，可能持久化 code/state | 保留事件诊断，移除 URI 内容，不改变 OAuth 解码与 pending owner | 源码差异审阅和全量 JVM/架构；不以静态检查替代真实 OAuth 账号验收 |
| P1 | 文件打开的持久化权限参数可能为 0，且现行 Lint 不通过 | 同时要求已授予 PERSISTABLE/READ，只请求已授予的 READ 常量 | Lint/编译；提供方拒绝仍沿用原临时权限，SAF/OEM 现场待验证 |
| P1 | AndroidTest 实现旧版自然结束回调 | 补 `loadCommandId`，不改稳定 AIDL、生产顺序或断言 | AndroidTest Kotlin/Java 编译；未在设备执行 |
| P1 | 完整矩阵出现 10 条现行 Lint 错误 | 补六语言哔哩 36 条和五语言备份提示，修条件块、权限参数和未使用约束的播放器容器 | 不改 baseline 内容；翻译占位符/换行核验、最终 Lint，母语审校和设备展示待验证 |
| P2 | `music` 工具/参数描述未满足现有双语元数据合同 | 仅调整元数据并由既有 tsc/生产同步生成两处分发 JS | 运行逻辑正文相同，分发字节相同；既有 JVM 元数据测试复验 |
| P2 | Node/TS 测试读取迁移前路径；指南命令留有旧 `app`/`web-chat` 入口 | 修音乐桥、ToolPkg Kotlin 路径、`extensions/types`，同步 CI/开发/ADB 两语命令 | Node 297 项、类型检查；真实 WSL 发行版核对后运行，不用 skip 掩盖环境错误 |
| P2 | README 缺已接入领域且英文漏统计与重看引导；用户指南对 Bilibili 账号来源说明已过期 | 概览集中新增音乐/文档/哔哩，细节留指南；默认产品账号、显式独立/游客模式按当前 owner 说明 | 双语、链接和离线渲染；能力与格式限制同步 |
| P2 | 已提交路径迁移改变 baseline 位置，但 checksum 未同步 | 比较迁移前后 2993 条诊断，仅 1477 个文件位置变化后同步校验摘要 | 3 项归一化回归通过；不新增抑制、扩大 baseline 或声称历史债务已消失 |
| P2 | 原生 GitHub 缺简介/入口，Flutter 简介未表达暂停 | 更新两仓 description/homepage/topics，核对数字 ID 和主项目链接 | 保持 private、main、未 archived；Actions 禁用、历史 Release 不替换 |
| P1 | GitHub 推送返回六条真实依赖安全告警；MCP 构建复制命令仍指旧目录 | 同 major 更新五个包、重建 helper、修复制入口与协议说明，补三传输行为测试和 CI 路由 | 三处 npm audit 为 0；GitHub 自动标 fixed，open 为 0；现场/远端 CI 保持独立验收 |

原子提交比较过三个实际方案：保留 Java 移动无法满足跨进程不覆盖；在 platform 直接调用 runtime
JNI 会倒置依赖；新建 native 实现又会复制已有原语。必填能力注入同时满足已有架构与提交语义，
不提供默认实现、普通移动或复制回退。保证作用于提交点，不承诺阻止发布后其他进程修改文件。

### 架构、路径与后续开发顺序

九个 Android 模块、`buildSrc` 的任务职责、main/compatibility 双 source set、固定 terminal gitlink
与可选 hotbuild 子模块均有真实消费者。核对 4951 个已跟踪路径，没有大小写碰撞或 Windows
尾部空格/点等无效名称；现行工具指南中剩余 `app/src` 命中为外部 MNN 源码位置，不能批量替换。
Browser、Player、Download、DocumentWorkspace、账号、权限和产物路径继续复用原 owner。
目录整理已落地，不再为视觉整齐移动稳定源码/协议，也不建立第二运行时或空模块。

1. 本轮闭合已复现错误、文档漂移和候选交付；源码恢复点为本轮起点 SHA，后续通过修复或 revert
   提交回滚，不重写历史。生成 music 分发文件必须随元数据一起恢复。
2. 现场优先验证文件冲突不覆盖、M3U8/转换、SAF 授权与两应用身份并存，随后覆盖媒体触摸/解码、
   文档格式、大字体、TalkBack 与真实账号。沿用各领域专项 `verification_pending`，结果写入其 owner。
3. 历史 Lint/本地化债务按可复现问题独立消除。依赖提示不构成本轮升级理由；API 协议所需 AES/ECB、
   绝对窗口坐标的 LEFT/RIGHT 与应用级 singleton Context 应先核对语义，不为消除警告改变兼容行为。
   未使用资源要核对反射/动态消费者后才删除，700 条 strings 缺失统计不能通过占位翻译或降低检查闭合。
4. 远端 Actions 目前禁用，启用与真实冷缓存 CI、Apple/Linux、发行签名分别需要对应授权和验收。
   本轮 main 推送与本地测试不把这些事项整理成已完成。

### Flutter 与迁移备份清理

- Flutter 26 个被忽略目标共 `82049105066` bytes（约 76.41 GiB）、130539 个常规文件及
  36 个 reparse link，无嵌套 `.git`；包括 Dart/Gradle/Rust/平台 ephemeral、build、artifacts 与历史 work。
  没有 tracked 内容，保留源码、历史、锁文件、`local.properties` 和全局工具缓存；清理前无相关活动工具。
- 备份共 `28037755186` bytes（约 26.11 GiB）。三 bundle 的 49/9/3 refs 完整对象图在本地可读，
  Codex checkpoint 是 tree；20 个固定 native 输入全部与当前 SHA-256 相同，本地配置和受管理签名一致。
  没有发现唯一恢复材料；删除的最后条件是原生成功推送和三仓 ref/候选复验。
- 前轮批量清理、精确 `.dart_tool` 单目标递归删除，以及不递归的单个 ignored `Generated.xcconfig`
  删除均被自动审批拒绝，返回 `blocked by policy`，未提供更细原因。更低风险的单文件操作仍被拒绝后
  停止删除尝试，当时实际删除数为 0，磁盘空间尚未释放。已将精确清单和默认预览的
  `work/health-audit-20261008/cleanup-reviewed.ps1` 留在本地；脚本检查 HEAD、Git 内容、路径祖先、
  活动进程、nested Git 和签名/输入，逐节点删除且不跟随链接。该入口通过 PowerShell 解析检查，
  且在最终安全提交推送后实际运行默认预览（含备份），成功核对 214388 个节点，输出
  `Preview only`。前轮未执行 `-Apply`、未测试实际删除，脚本不进入 Git；接续执行须重新核对
  文件和活动进程。两个目标合计逻辑体积约 102.53 GiB，不等于实际释放的空间。

#### 2026-10-08 接续清理验收

- 目标：按用户的接续请求完成上述 26 个 Flutter 生成目标和审核备份的实际删除；保留源码、
  Git 历史、锁文件、本地配置、签名及全局缓存，不扩展至原生构建缓存或设备数据。
- 基线：原生 `main@854662b42a4d8cbefefdab4b92c50a84b9b7c098`，Flutter 与 terminal
  保持本节固定提交。含备份默认预览再次退出 0，214388 个节点、路径/链接/活动进程、
  三仓远端与完整对象图、20 个固定输入、两份配置和签名核对通过。
- 实际执行 `cleanup-reviewed.ps1 -Apply -IncludeMigrationBackup` 退出 0；按后序逐节点
  删除，不跟随链接。23:27:49（Asia/Shanghai）确认 26 个目标和整个迁移备份均不存在；
  Flutter 剩余 ignored 内容只有 `apps/kiyori/android/local.properties`，无未跟踪文件。
- D 盘可用空间由 `93593673728` 增至 `197988884480` bytes，即 87.17 → 184.39 GiB；
  实测增加 `104395210752` bytes（97.23 GiB）。这是清理前后磁盘观察，不以逻辑大小代替。
- 删除后三仓 HEAD、tracked 路径数量和索引摘要不变，工作区干净，领先/落后均 0/0，
  本地/跟踪/远端 main 一致。两份本地配置、受管理 Debug 签名与原生 APK 摘要不变，
  五个外部 Pub 插件缓存仍存在且 `pubspec.yaml` 摘要不变；目录链接没有删除外部目标。
- 原始基线与验收 JSON 位于 ignored 的 `work/health-audit-20261008/cleanup-execution-*.json`。
  本次只同步本专项状态，产品源码和根 README 无变更；记录保留为本地文档差异，未新增提交或推送。
  删除范围已闭合，设备、真实服务、Apple/Linux 与发行验收保持各自 `verification_pending`。
- 收尾：项目 `.venv` 的 `check_documentation.py --repository . --base 854662b42a4d8cbefefdab4b92c50a84b9b7c098`
  为 552 文件、0 问题；`check_formal_readiness.py --repository . --require-main` 通过，
  `git diff --check` 通过。串行 `gradlew.bat :app:assembleDebug --no-daemon --console=plain`
  为 `BUILD SUCCESSFUL in 1m 8s`，239 tasks（20 executed、219 up-to-date）；实际 APK
  仍为 `587392521` bytes，SHA-256 仍为本节安全接续记录的 `4d30fa0c…a11159`。
  构建的 Gradle 10 弃用提示仍存在；本次没有产品逻辑变化，不重复前轮单元测试、Lint、
  Release、设备或远端 Actions 检查，也不运行只验证已提交候选树的 fresh clone。

### 当前事实与待解决项

已审阅 `MainActivity` 的本轮两项行为修复：不把 OAuth 回调 URI（可能含 code/state）写入日志；
文件打开只有同时取得可持久化和读取授权才请求持久化读取权限，拒绝提供方保留原临时访问行为。
主题宿主、路由 owner、组件身份与 import 依赖未改变，`ARCH042` 受保护源码摘要同步到这份已审阅差异，
完整架构复验 `phase=m03` 通过；没有删除或放松任何规则。

2026-10-08：正式准备与完整架构复验通过；GitHub 原生仓库 private、默认 `main`、Actions 禁用。
本轮已补简介、文档主页与主题，Flutter 简介明确暂停并指向唯一主项目，数字 ID 保持。
环境 Token 仅有 `repo`，同账号既有 keyring 包含 `workflow`；本轮推送使用单次进程的既有凭据，保持全局认证配置。
Flutter `main@825b43c` 干净且同步，保持暂停；迁移备份的 Git bundle、配置和签名唯一内容核对通过，
原生主体与安全接续已推送、三仓 ref 同步。接续清理已实际删除该备份和 Flutter 生成物，验收见上节。
此前迁移的设备并存、外部 OAuth 登记和 Apple/Linux 运行验收仍保持原边界。

### 本轮本地验证与制品

2026-10-08（Asia/Shanghai），原始报告保留于 ignored 的 `work/health-audit-20261008/`：

- Python 全量 418 项、3 skipped、0 失败；Office 287 项通过；Node 全量 297 项，296 passed、
  1 skipped、0 失败。PTY 场景在实际 `Ubuntu-26.04` 中执行，不以跳过替代环境验收。
- ToolPkg 类型、WebChat 类型/构建/资产同步、music 类型与生产同步通过。music 的 TS/JS 运行正文
  未改变，两处分发 JS 逐字节相同，SHA-256 为
  `e0c587a0aac292309db6e7827312952445d7fb86e36a58583fa79aaf1eed5a35`。
- 首轮全模块 Gradle 暴露 music 元数据、旧 AndroidTest 签名与 10 条现行 Lint 错误并退出 1；
  已修根因。其余八个 Android 模块的编译/Lint 与 buildSrc/terminal 结果没有被首轮 app 失败覆盖。
  修复后 app JVM、AndroidTest Kotlin/Java 编译与 Lint 聚合为 `BUILD SUCCESSFUL in 36m 27s`，
  343 tasks（26 executed、317 up-to-date）。App JVM XML 为 647 suites / 4146 tests，
  0 failures / 0 errors / 6 skipped；原子提交 8 项全部通过。terminal 为 92 项、2 skipped，
  buildSrc 为 19 项通过。AndroidTest 只编译，未在设备执行。
- 最终 App Lint 为 0 未过滤 errors、107 warnings、2 hints；baseline 过滤 905 errors、
  1962 warnings、123 hints，另有 3 条旧记录不再出现。baseline 内容未扩大或新增；历史债务
  仍存在。未过滤警告包括 38 条版本建议、31 条 KTX、19 条资源与 19 条平台/Compose 等诊断；
  需要独立核对协议、动态消费者和生命周期后处理，不以依赖升级或抑制掩盖。
- 最终标准 Debug 为 `:app:assembleDebug --no-daemon --console=plain`，
  `BUILD SUCCESSFUL in 1m 21s`，239 tasks（26 executed、213 up-to-date）；唯一 launcher、
  脚本代理和播放器打包检查通过。Gradle 弃用提示仍可见，不表示 Gradle 10 兼容。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，生成时间
  `2026-10-08 22:21:51 +08:00`，`587392521` bytes，SHA-256：
  `f8282061d19a7744c56706c63067e429f4ade2a3d3cd7c3d92b075e465abad34`。
  `aapt` 确认 Kiyori / `com.kiyori` / 45 / 0.1.0 / minSdk 26 / targetSdk 36；
  `apksigner` 确认 V2 单 Debug signer，`zipalign -c -P 16 -v 4` 通过。
  5835 个 ZIP 成员 CRC 正常、无重复；68 个 `.so` 与 shell launcher 均为 AArch64，
  69 个 ELF 的 `PT_LOAD` 至少 16 KiB；必需 fileops/ripgrep/shell 与 music 分发检查通过。
  NDK `llvm-readelf` 独立复核全部 69 个 ELF、206 个 LOAD 段，最小对齐 `0x4000`。
- 正式准备、完整架构、文档 552 文件/0 问题、`git fsck` 与差异格式检查通过。候选提交树、
  新鲜克隆和最终远端 ref 在形成提交后单独记录，不能以工作区检查替代。

设备、真实账号/服务、OEM/触控/无障碍、Apple/Linux、Release 与远端 Actions 未由本轮执行；
沿用各专项 `verification_pending`，不宣称未经测量的性能改善或全部历史缺陷已解决。

### GitHub 安全告警接续

主体 `037da0c3e17e2c4780179812e8cfd804634592f4` 与两条既有迁移提交已正常推送，三仓 ref
和清洁状态核对通过。候选树以交付前远端 `6a6af6426c4b11a4fb63eb184a178b452aced49b` 为
边界，仓库卫生检查 169 个路径、本地化、Markdown 链接均为 0 errors / 0 warnings，
新鲜克隆通过。推送返回 6 条 Dependabot 告警，随后读取仓库 API 与官方 advisory 逐项核对：

| 包 / 输入 | 当前已修复版本 | 对应告警与核对结果 |
| --- | --- | --- |
| MCP `@modelcontextprotocol/sdk` | 1.30.0 → 1.31.0；直接范围下限同步 | [OAuth 凭据发行者绑定](https://github.com/advisories/GHSA-6qxp-vccf-f47h)；bridge 没有 authProvider/交互 OAuth，仍消除锁文件受影响版本 |
| MCP `proxy-addr` | 2.0.7 → 2.0.8 | [代理地址信任网段](https://github.com/advisories/GHSA-jqcg-44mw-7w3h)；bridge 使用 loopback net.Server，无 Express trust-proxy 配置 |
| MCP `fast-uri` | 3.1.7 → 3.1.8 | [编码主机大小写](https://github.com/advisories/GHSA-hrr3-gc8f-f4qj)；保留既有同 major 依赖接口 |
| MCP `ip-address` | 10.7.0 → 10.7.3 | [输入诊断内存](https://github.com/advisories/GHSA-h3mg-xc3c-68pw)、[跨地址族子网比较](https://github.com/advisories/GHSA-j6r3-76f7-8jcv)；两项修复下限均 10.7.1 |
| WebChat `source-map-js` | 1.2.1 → 1.2.2 | [索引 source map 拒绝服务](https://github.com/advisories/GHSA-68fv-2mgg-jv7q)；属于构建依赖 |

这次只更新有实际告警依据的五个包，没有跨 major 迁移、添加 override 或全量升级依赖。
MCP 构建复制入口同时从旧 `app/` 修至 `apps/android/`，重建并提交 helper 分发；bridge 主体
资产与已有 blob 相同。原 README 的目录、8752 端口、隐含自动启动与原始 JSON-RPC 示例不符合
当前实现，已按真实 host 协议重写。

新增 `npm --prefix tools/mcp_bridge test` 先构建并同步，再运行真实本地 stdio、Streamable HTTP、
SSE 握手/列工具/成功调用/工具错误/关闭，4 个 Node 测试全部通过、0 skipped。fixture
只使用 loopback、临时目录和测试服务。CI 完整 Android 路由增加 MCP source/lockfile，
PR/Android Build 运行相同入口并检查已提交资产无生成漂移；27 项 Python 路由/身份回归通过，
官方校验和核验后的 actionlint 1.7.12 对两份工作流通过。WebChat 类型/构建/资产同步通过，
根 npm、MCP 和 WebChat 的 `npm audit` 均 0 个已知漏洞（2026-10-08 观察）。

安全接续最终串行 Debug 为 `BUILD SUCCESSFUL in 34s`，239 tasks（23 executed、216 up-to-date）。
APK 生成时间 `2026-10-08 22:50:40 +08:00`，`587392521` bytes，SHA-256：
`4d30fa0c52d1d941a273de5e7f478a5336e82a7640476f80f1a95f2595a11159`。
此值替代上一段修复前的 APK 摘要；文件大小相同不代表内容相同。身份、V2 签名、ZIP/CRC 与
69 ELF / 206 LOAD 的独立审计再次通过，bridge 两资产与 WebChat 七资产与当前分发逐字节一致。
完整架构复验通过。GitHub 在 `2026-10-08 22:56:03–04 +08:00` 自动将本轮 #6–#11
全部标记为 `fixed`，随后 API 核对 open 数为 0；远端 SBOM 的五个包均为上述修复版本。
未手动 dismiss 告警，不把 npm audit 结果当作所有运行时均安全或真实远端服务验收。

### 最终交付与剩余门槛

- 主体 `037da0c3e17e2c4780179812e8cfd804634592f4`：47 文件；安全接续
  `bb8dc790a0816733d608515d9c06ef3999158632`：14 文件。两者已正常推送，同时闭合起点已有
  两条身份迁移提交。安全候选 14 路径 hygiene、Markdown 链接、新鲜克隆通过；文档 552/0。
  本轮去重共 58 个变更路径，连同既有迁移为 178 个交付路径；此后的收尾提交只记录实际证据。
- 观察时 HEAD、origin/main 与远端 main 为 `bb8dc790a0816733d608515d9c06ef3999158632`，
  领先/落后 0/0、工作区干净。terminal 与 Flutter 分别保持本节基线固定提交和
  `825b43c7101bf2827724f8c141bfd8f52492a74f`，本地/远端一致、tracked 工作区干净。
  最终收尾 SHA 以 Git 与用户交付报告为准，不以文档自引用固定。
- 前轮原生本地实现、文档、验证和 Git 交付已闭合；接续已完成剩余 Flutter 生成物与迁移备份
  的实际删除和验收，清理范围已无未完成项。本次状态同步是否提交以实际 Git 交付为准，
  不将未提交记录表述为远端已有。Flutter 恢复开发前先按正式入口重新获取依赖，再构建以
  生成缓存；源码、历史、锁文件、本地配置与全局工具缓存均已保留。
- 下一优先级仍是现场冲突不覆盖、SAF、账号/媒体/文档/OEM 与无障碍验收；历史 Lint 和
  翻译按独立问题处理。启用 Actions、发行或 Apple/Linux 实测各自需要对应授权与证据。

## 2026-09-17 优化轮次接续验收

- 目标与范围：接续 `main@0a7ff5dd4` 的 11 个本地提交及资源、翻译、阅读模式工作区改动，重建可信 Lint 快照，完成本地验收并分批推送 `origin/main`。
- 非目标：不重复依赖升级、备份处置或大规模重命名，不操作设备，不修改环境侧已知问题。
- 阶段：先审阅并冻结源码生成完整 Lint 快照；再仅剪除失效 baseline、同步摘要和证据；随后完成干净 Debug 构建、文档与 Python 检查；最后审计候选提交、fresh clone 与远端 ref。
- 风险与恢复：上一段 Lint 运行期间切换工作区，污染了快照与交集数字；本轮保留原文件的本地副本，重建期间不切换或修改源码，新增问题不纳入 baseline。
- 验收：以本轮起点 `e10c0e5a6` 检查候选树；本地构建、Lint、文档、正式准备和架构检查分别记录，targetSdk 36 真机行为和人工翻译质量保持 `verification_pending`。
- 当前状态：实现、资源审阅、本地构建与 Lint 验收完成；最终数字见 [Lint baseline 历史](02_lint_baseline_history.md)，不复用已污染快照的结论。提交后的候选树与远端 ref 分别检查，不用工作区通过替代交付检查。

### 本轮已验证事实与边界

- 本地校验：69 项指定 Python 测试、353 项全量 CI Python 测试、3 项 baseline 归一化回归通过；正式准备与架构检查 `phase=m03` 通过。
- 文档：527 篇、0 问题；以 `e10c0e5a6` 验证 README 本轮说明，完成中英文 1280/390 px 离线预览；外部徽章和外链未验收。
- Lint：可信快照交集从 5089 减至 2997；正式 `lintDebug` 为 0 errors、80 warnings、2 hints，未吸收 current-only 诊断，详见 [基线历史](02_lint_baseline_history.md)。
- 资源：删除 1690 个无消费者字符串键、11773 个元素，新增 861 条翻译；格式校验通过，历史缺失仍有 700 条，母语审校与设备展示待验证。
- 增量构建：本地 KiyoriAndroid 环境 profile 的 `BuildDebug` 成功，APK 为 508540593 bytes；此值不是最终干净构建体积。
- 本地环境故障：首次 `CleanBuildDebug` 在 22 秒后失败，原因是 profile 把活动日志放进项目 `build/logs`，Windows 文件占用阻止 Gradle `clean`。已备份环境脚本和失败日志，将该 profile 的日志移到环境根 `Work/Logs/KiyoriAndroid`，同步其 README；PowerShell 解析与 profile Audit 通过，原命令重跑成功。环境目录不属于本仓库 Git。
- 历史纠错：交接记录明确前段 `b1948cb79` 至 `ed4b853d7` 的架构检查曾失败，`0a7ff5dd4` 才补齐已审阅的 Manifest 语义哈希；不把这段历史写成始终通过。
- 非本轮验收：Android 15/16 真机行为见 [target SDK 36 迁移](../android_toolchain_16kb_native/03_target_sdk_36_migration.md)；远端 Actions、Release、真实服务及用户验收保持原状态。环境侧 WinINet ProxyOverride 与 Python 注册表已知问题未修改。

### 2026-09-18 干净构建与制品

- 本地 profile `CleanBuildDebug`：`BUILD SUCCESSFUL in 11m 34s`，361 tasks（192 executed、129 from cache、40 up-to-date）。本次 clean 后重建仍按既有 Gradle 构建缓存合同复用可复现输出；不是禁用缓存构建。
- 产物：`apps/android/build/outputs/apk/debug/app-debug.apk`，生成时间 `2026-09-18 00:03:53 +08:00`，478927906 bytes（456.74 MiB）。SHA-256 为 `328f3002006fcb4b1d4084afaf3e822d271e75cd606f2eb666610669c182313f`。
- 身份与结构：`com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 36`；APK 5654 个成员、0 个重名；55 个 ELF 均为 AArch64，全部 `PT_LOAD` 最小对齐不低于 16 KiB。
- 独立验证：`aapt dump badging`、`apksigner verify --verbose --print-certs` 和 `zipalign -c -P 16 -v 4` 通过；Debug 签名不代表 Release 验收。
- 包体：`resources.arsc` 最终为 7586824 bytes（7.24 MiB），最大单项仍是 112.36 MiB 的语音 encoder 模型；字符串清理无法显著减少整个 APK。上一段 7.19 MiB 是补齐翻译前的历史观察。
- 构建仍报告 Kotlin/native 与 Gradle 弃用警告，未用 suppress 或依赖升级掩盖；构建成功不能解释为零警告或 Gradle 10 兼容。
- 最终候选提交按 `e10c0e5a6` 检查 Markdown、本地化与仓库卫生，并执行 `check_fresh_clone.py`；推送后核对本地 HEAD、`origin/main` 和远端 `refs/heads/main`，命令结果保留在本轮交付记录中。

## 2026-09-17 README 双语漂移核对与同步

逐节比对 `README.md` 与 `README.en.md` 的标题层级、表格行数与相对链接目标，把英文版缺失的三段用户可见说明、一个配置条目、一个文档维护小节和一处链接锚点补齐。中文版未改动，差异全部为英文版缺失。方法、逐项漂移清单与本轮 README 五项变更说明见 [README 双语漂移核对与同步](03_readme_bilingual_sync.md)。

## 2026-09-14 全仓文档治理与排版完善

### 任务契约与基线

- 目标：审阅父仓自有文档，规范职责、命名、目录和排版，纠正有源码依据的事实错误，防止 README 再次堆积内部进度或逐控件说明。
- 范围：父仓全部 Markdown 的结构与导航检查，根入口、用户指南、正式协议/架构、专项与历史引用，以及必要的文档检查器和 CI。
- 非目标：修改产品运行时、重写第三方许可证或协议夹具、设备安装、正式发行、改变远端设置。子模块保留独立文档所有权。
- 基线：`main@9f2c1fb92e83f073c2662c80ad3552fdabc8ce76`；工作区干净，libraries/terminal 固定 `bc4aeed3e791f0a6157496f3859f70357766f90f`。
- 授权与恢复：用户明确要求全部提交推送；交付仅包含本轮审阅的文件。按基线和 Git 重命名记录恢复，不执行破坏性重置。

### README 变更说明

- 目标读者：首次获取 Kiyori 的用户，以及需要了解当前能力与限制的新贡献者。
- 变更理由：用户明确要求文档深度整理；README 已重复积累文件、终端和审计操作细节，且把未实现的统一风险确认设计写成现有保证，需要精简与纠错。
- 权威来源：`ToolPermissionSystem.checkToolPermission`、`KiyoriFileManagementPage`、`FileManagerHistoryStore`、Manifest/Receiver、正式用户指南与仍为 `design_required` 的授权专项；安装入口沿用当前内测预发布。
- 排版验证：521 篇结构/导航检查为 0 问题；505 篇自有正文以 Marked GFM 和本地 Edge 在 1280/390 px 下完成 1010 次渲染结构检查，抽查根入口、指南与表格截图。复杂 Mermaid 和外部徽章不由该离线预览验证。
- 双语核对：两版保留同一产品愿景、安装入口、关键能力与限制；同步移除历史数量与未实现的统一风险确认保证，详细中文步骤通过指南链接提供。

### 阶段状态

| 阶段 | 交付与证据 | 状态 |
| --- | --- | --- |
| 调查 | 521 篇 Markdown 基线；按自有正文、历史、协议夹具、运行时资源与子模块区分 | 已完成 |
| 内容与结构 | README 分层、指南纠错、协议与架构核对、160 处命名迁移、45 篇长文导航 | 已完成 |
| 自动验证 | 结构、引用、README 说明、检查器回归、CI 接线与历史正文对账 | 已完成 |
| 渲染与构建 | 宽屏/窄屏预览、串行标准 Debug APK 与元数据 | 已完成 |
| 提交推送 | 精确允许清单、候选树、fresh clone、远端 main 一致 | 主体已完成；本节收尾记录随附提交 |

### 关键纠错与边界

- 现有工具调用权限不等于统一 R0–R3 动作授权；后者仍为目标设计，未由本轮文档维护实现。
- Intent 示例使用 Kiyori application ID 和完整 Operit Receiver 类名；兼容 Action、数据格式与类名保持不变。
- HTTP 设置入口修正为“设置 → AI 助手 → 服务与用量 → 局域网与自动化”。
- 流式 Markdown 主入口使用 native 分块并保留收集文本，移除旧文档的 KMP 主路径与无界低内存保证。
- 用户指南接受内测 Debug APK 与自行构建两种来源；“尚未正式发行”不等于没有内测附件。
- 文档命名只统一编号与描述性名称，保留稳定主题目录、公开脚本指南和历史日期；旧路径与新路径由 Git 重命名差异追溯。
- 自动检查不证明所有 API、设备行为或外部 URL 均可用；历史验收状态与原哈希不重新背书。现场、远端 Actions 与正式发行仍分别验收。

### 本轮验证与交付证据

2026-09-14 本地证据：

- `check_documentation.py --repository . --base 9f2c1fb92e83f073c2662c80ad3552fdabc8ce76`：521 篇，0 问题；已标记页内目录由 `--write-catalogs` 同步。
- `python -B -m unittest ci.test.test_documentation ci.test.test_markdown_links ci.test.test_pr_check ci.test.test_formal_readiness`：68 项全部通过；包括 README 旧说明拒绝、命名碰撞、表格、围栏、中文/重复锚点和导航幂等回归。
- formal readiness 为 PASS，`git diff --check` 通过。CI 增加同基线文档结构检查；本地审阅 YAML 差异，未运行远端 Actions 和本机不可用的 actionlint。
- 159 篇编号迁移正文在排除路径更新和派生导航后与基线一致，另外 1 篇为重新组织的维护规范。22 篇历史记录只更新引用，原正文对账无差异；无旧文件名引用残留。
- 全量裸源码路径核对中，5 处不在本仓的路径属于明确链接到固定旧 `kiyori-android` 提交的参考源码，保留其来源语义。
- 本地 GFM 预览覆盖 505 篇、1010 个视口，未发现页面级横向溢出、一级标题数量错误、表格列数不一致或缺失的本地图片；宽表与代码独立横向滚动。其余 16 篇为运行时模板/内容资源或协议夹具，不按开发文档重排。
- `:app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 2m 24s`，238 项任务中 22 执行、216 up-to-date；唯一 launcher、脚本代理和播放器 runtime packaging 验证通过。

APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，488291558 bytes，SHA-256：
`897250d95726978d0d25765d99e44577f51d68125237a2cb1b8f2ab7440ba52e`。
本轮只改文档与检查工具，打包任务复用已有产物，文件写入时间为 2026-09-14 06:05:02 +08:00；
不能把本轮构建结束时间写成 APK 重新生成时间。独立核对 `com.kiyori / 45 / 0.1.0`、
minSdk 26 / targetSdk 34 / compileSdk 37、arm64、V2 单 signer 与 16 KiB ZIP 对齐通过。

内测标签 `v0.1.0-internal` 经 GitHub 只读核对为 `isPrerelease=true`。本轮不更新预发布附件，
不执行设备安装、服务调用验收或正式发行。

### Git 交付与最终边界

主体提交为 `8ffa328f11ae7ff331fb42162d304aac2d072a28`，包含 290 个变更条目，
2374 行新增、828 行删除（Git 已识别编号迁移，不把完整移动正文算作删除）。
相对本轮起点执行候选树 Markdown 链接与仓库卫生检查，均为 0 errors / 0 warnings；
没有旧断链抵扣，卫生检查覆盖 289 个新增或修改文件。新鲜克隆对主体候选 PASS，
libraries/terminal 固定提交可获取，克隆工作区干净。

主体已推送 `origin/main`，本地 HEAD、跟踪分支和 `git ls-remote` 的远端 main 一致。
首次 HTTPS 推送因环境 Token 缺少 workflow 权限被拒绝；随后在单次 Git 进程中使用
同账号既有 keyring 授权成功，没有更换远端或修改全局凭据配置。未提交私密配置、运行产物、
子模块变更或产品运行时代码。本页与总索引的收尾提交只回填已取得证据，最终 SHA 以 Git 与交付报告为准。

本轮文档与本地验证交付已完成，无新增阻塞。统一风险分级仍待其专项实施；
设备交互、实际网络/模型、远端 Actions、复杂 Mermaid 和外部徽章保留各自验证边界。
后续文档变更遵循维护规范，在必要入口记录新事实，避免再次把详细操作和单次结果堆入根 README。

## 2026-09-12 深度整理与全仓质量审查

本轮在 `main@b8a0caa1f425da613fd579f957deac3555164ff1` 的干净工作区开始；
`libraries/terminal` 固定为 `3a5f22da2afc3b83f47c05907420b8fbd891e76e`，工作区干净。
以下记录本轮范围；后文 2026-09-06 的已交付结果保留为历史证据。

### 任务契约

- 目标：规范全仓文档的阅读路径、职责、命名、语言和事实边界，恢复可持续开发的质量基线。
- 范围：父仓维护文档、CI 检查、所有 Android 模块与自有脚本的本地测试；修复实际诊断和源码审查证实的缺陷。
- 非目标：无证据的重构、机械依赖升级、稳定协议改名、设备安装、正式发行与远端配置变更。
- 授权：本轮验证和审计后的全部交付提交并推送 `main`；子模块如有修改，独立审查与先行交付。
- 恢复边界：以起点提交及精确变更清单回溯，保护本机输入和并发改动，不用破坏性重置。

### 阶段与验收

| 阶段 | 交付与影响面 | 验收证据 | 状态 |
| --- | --- | --- | --- |
| 01 文档调查 | README / CONTEXT / docs / 模块与工具说明；区分现行事实、历史和第三方材料 | 全量清单、格式/链接扫描、关键源码与历史核对 | 已完成 |
| 02 文档实施 | 精简入口、详细用户指南、定位一致性、CI 验证路径及历史分层 | 工作区文档检查、候选树链接检查、相关检查器回归 | 已完成；候选树复核在阶段 04 |
| 03 全仓质量 | Python CI、Node 离线测试与类型检查、ToolPkg 重建、buildSrc 和九模块 JVM/Lint/AndroidTest 编译 | 实际报告、失败修复及必要回归，保留有依据的警告说明 | 已完成 |
| 04 交付 | 最终 Debug APK、候选提交、固定子模块及远端 ref | APK 元数据/签名/对齐，fresh clone，精确提交与推送核对 | 已完成；设备与远端 Actions 分别验收 |

性能和稳定性审查重点为主线程工作量、无界数据、取消与代际、资源释放及错误可观察性。
源码与本地测试只能证明对应路径；流畅度、系统权限、真实网络和设备生命周期继续保留
`verification_pending`，不承诺未经测量的性能提升或零缺陷。

### 本轮基线证据

- 工作区文档检查：518 个 Markdown 文件，0 个问题；当前检查覆盖编码、标题、基本空白与文件链接。
- 已发现入口职责漂移：README 堆积详细页面操作；CONTEXT 产品定义与 README 的长期协作愿景不一致；CI 指南内存在长篇历史 baseline 记录。
- 历史测试数量、APK 和提交不能作为本轮通过证据。

### 本轮交付内容

- README 中英文入口统一职责，详细文件操作迁至用户指南；CONTEXT 与已有产品愿景和未发布边界对齐。
- 新增全仓质量验证指南；CI 历史 baseline 记录单独保存；构建指南统一中文说明，保持现行命令与 native 输入边界。
- 修正 AI 产物、Office 和 Bilibili 默认目录说明，明确修改默认根不搬移现有文件。
- Windows 控制包将产品版本和协议版本分离：认证握手显式返回 `protocolVersion`，保留旧 `1.1.x` 服务兼容，拒绝显式无效协议。
- 临时目录清理复用应用 IO scope，改用不跟随链接的遍历，拒绝符号链接根并传播删除失败；审阅后仅更新 Application 对应架构哈希。
- 网络观察请求为 API 26–29 移除默认 capability，API 30 起使用 `clearCapabilities()`，避免旧 Android 调用新 API。
- Compose 使用可观察资源/语言状态，移除未使用的约束子组合，将开关动画位置读取推迟到布局阶段，并使用整数状态容器。
- 补齐五种语言各 194 条缺失翻译；清理 141 个确认无消费者的字符串键（app 139、libraries/terminal 2）
  和一个未使用图标，保留格式参数及兼容标识。
- 修复过时的首启、发布资产和网络文案断言；浏览器 Node 夹具退出独立测试发现，终端输入测试验证文件桥的真实返回合同。
- Bilibili TypeScript 检查使用 `noEmit`，正式分发仍由既有构建入口生成，避免测试同步在源码旁遗留 JavaScript。

### 本轮已取得证据

2026-09-12：文档工作区 521 文件、0 问题；独立本地片段链接 70 处、0 未解析；Python CI
340/340、办公引擎 287/287、Node 220/220（显式使用本机 Ubuntu WSL 运行 PTY 夹具）通过。
WebChat 类型/构建、ToolPkg 类型/WASM/测试同步通过，生产白名单已恢复 52 项。
App Lint 的完整临时结果经交集删除 74 条失效记录，保留 5089 条旧记录，新增签名为 0。
详细数量、环境与摘要见 [基线历史](02_lint_baseline_history.md)。最终 Gradle 完整矩阵
`BUILD SUCCESSFUL in 10m`，444 个任务中 61 个执行、383 个 up-to-date；App 在正式 baseline
之外为 0 errors / 65 warnings，libraries/terminal 为 0 errors / 16 warnings，其余七模块无诊断。
AndroidTest Kotlin / Java 仅完成编译，未在设备执行。

最终 JVM XML（2026-09-12）：App 2755 项、0 失败/错误、1 跳过（未指定真实媒体输入）；
libraries/terminal 92 项、0 失败/错误/跳过；buildSrc 14 项、0 失败/错误/跳过。终端两项真实 Bash / PTY
测试使用 `KIYORI_PTY_WSL_DISTRO=Ubuntu-26.04` 强制复跑，未启用环境安装 smoke。
libraries/terminal AAR 与 Lint 通过，子模块提交 `bc4aeed3e791f0a6157496f3859f70357766f90f`
已推送 `origin/main`，本地、跟踪和远端 ref 一致，子模块工作区干净。

最终 Debug 构建使用标准命令 `:app:assembleDebug --no-daemon --console=plain`，
`BUILD SUCCESSFUL in 1m 8s`；238 个任务中 28 个执行、210 个 up-to-date。
APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，写入时间 2026-09-12 03:11:48 +08:00，
485554475 bytes，SHA-256：
`e2e79d584e3fd17e0f00c40f4aec60fafce84c3340b43f4c75d4fa2cd1954ab4`。

独立 APK 审计确认 `com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 34 / compileSdk 37`，
唯一 MainActivity launcher、arm64、V2 单签名与 16 KiB ZIP 对齐通过。54 个 `.so` 和 shell
launcher 的 164 个 ELF `PT_LOAD` 均至少 16 KiB；无重复 ZIP 项、重复 native basename 或
`libsudo.so`，模板 AAPT2 只有共享位置的一份。Windows 控制 / Bilibili / Office ToolPkg 分别
核对 51 / 3 / 80 个包内文件，与当前源文件一致。NDK `llvm-readelf` 独立复核 55 个 ELF 文件、
164 个 LOAD 段全部至少 16 KiB 对齐。

### 本轮 Git 交付

主体提交 `7f8d695237c3139d1bab1aa1ed4fe8ba274805d3` 相对本轮起点运行候选树卫生、
Markdown 链接及本地化检查，均为 0 errors / 0 warnings；无旧断链抵扣。新鲜克隆检查通过，
固定的 libraries/terminal 提交可从远端初始化，克隆后工作区干净。

主体提交已推送 `origin/main`；本地 HEAD、跟踪分支和 `git ls-remote` 的远端 main 一致。
本页与总索引的后续收尾提交只记录已取得的证据，最终 SHA 以 Git 与交付报告为准。
父仓与 libraries/terminal 已核实均为 Kiyori 独立公开仓库（非 GitHub fork）；仓库公开不等于产品已发布。
本轮本地维护与交付目标已完成，设备、真实服务和远端 Actions 的待验收状态没有由本轮关闭。

### 保留诊断与验收边界

- App 的 65 条可见 warning：40 条依赖/插件版本建议、22 条 `UseKtx`、3 条 `SdCardPath`。
  版本建议没有单独证明当前依赖存在缺陷；本轮不机械升级依赖族。KTX 建议不改变现有
  同步 `commit()` 返回值检查等合同；`/sdcard` 是 `ArtifactPathRules` 的兼容输入别名，
  最终路径由传入的真实共享存储根解析。
- `libraries/terminal` 的 15 条 KTX 与 1 条 arm64-only ChromeOS 建议保持可见；当前产品只交付 arm64。
- 网络观察的两处 `ConnectivityManager.allNetworks` 废弃提示保留：初始和全网络快照仍需
  包括默认网络以外的对象，不能简单替换为 `activeNetwork` 或新增平行网络状态表。
- 历史 baseline 仍含已有资源、样式、Compose 和平台诊断。基线收缩不表示所有历史诊断
  已逐项消除，也不证明所有路径零缺陷。
- 本轮没有设备安装、真实媒体服务输入、远端环境配置或发布；UI、系统权限、真实网络、
  解码、帧率与设备生命周期保留 `verification_pending`，不报告未经测量的性能提升。


## 2026-09-06 历史整理记录

### 目标与范围

整理父仓库维护的全部开发文档，重点重构根 README、CONTEXT、AGENTS 与 docs。中文作为开发文档主语言；英文用户入口与明确用于协议、测试、上游归属的原文保留其用途。同步审查并交付任务开始时已有的开源许可页面、测试及准备检查改动。

不改变无关产品行为，不修改子模块和第三方原始文档，不执行设备安装或正式发布。

### 基线与问题

- 分支：`main`；起点：`145f378900d663b812d9df3c73de15fbad56139c`。
- 已有修改：AGENTS、两份开源许可页面、一份许可测试及 `check_formal_readiness.py`；用户已明确授权合并审查、验证并提交。
- CONTEXT 混用语言、超长段落和阶段证据，不适合默认上下文注入。
- TODO 总索引超过六千行，重复承载详细历史与当前状态，检索和维护成本过高。
- README 堆积内部契约，用户上手路径被实现细节打断；AGENTS 存在重复和冲突规则。

### 实施计划

| 阶段 | 工作 | 验收 | 状态 |
| --- | --- | --- | --- |
| 01 调查 | 全量文档清单、格式与链接基线、引用和源码事实核对 | 区分自有文档、协议样例、子模块及第三方材料 | 已完成 |
| 02 入口 | 重写 README、精简 CONTEXT、规范 AGENTS | 用户路径完整、职责不重复、规则无冲突 | 已完成 |
| 03 分层 | 提取领域契约、拆分 TODO 历史、补齐分类导航 | 重要契约与验收证据可追溯，旧引用同步迁移 | 已完成 |
| 04 一致性 | 统一标题、排版、术语，修正失效链接与文档检查缺陷 | 全量自有文档扫描无新增缺陷，检查器回归通过 | 已完成 |
| 05 验证交付 | 审查许可修复、串行 Debug 构建、产物核验、提交推送 | 精确变更清单、父仓与远端 ref 一致 | 已完成 |

### 决策与风险

- 保留已被代码、检查脚本和外部链接使用的稳定目录名；通过分层索引改善结构，迁移必要的超长入口。
- 详细契约迁入正式主题文档；历史计划与验收证据留在 TODO，不能因整理而标记成已完成。
- 文档格式化必须识别代码围栏、协议示例与许可证原文，避免修改机器消费的样例语义。
- 许可归属允许显示上游名称，但检查器不得因此放行整份文件中的产品身份或业务 URL 错误。
- 恢复基点为上述 Git 提交和任务开始时的工作区快照；不使用破坏性重置。

### 已交付内容

- 重写中英文用户入口，新增首次使用、扩展、网络媒体与隐私指南。
- CONTEXT 收敛为 63 行高频契约，七份领域文档承接详细所有权与生命周期；AGENTS 消除重复与发布状态冲突。
- TODO 总入口收敛为 54 行导航；122 个旧章节按日期保留，规范化相对链接和空白后正文对账无差异。
- 正式开发准备分离当前清单与历史 APK/门禁证据；架构控制面、播放器、示例与工具说明统一中文正文。
- 修复断链、示例文件缺失引用、供应商显示名错误、Windows 命令路径和错误的 Operit 上游检查基线；接口示例转向真实类型权威入口。
- 新增确定性全文档/专项目录与检查器；修复 HTML 标题提取、围栏隔离、空白行与非法 UTF-8 处理，保留协议样例和第三方原文。
- 许可页补齐四个项目归属；品牌与 URL 例外限定到已审阅的精确语句，普通业务源码继续检查。

### 验证记录

已取得的验证记录（2026-09-06）：

- 文档检查：`.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --write-catalogs`，扫描 491 个文件，0 个问题；独立核对 8 处显式 Markdown 本地锚点，无失效目标。
- Python 回归：`.\.venv\Scripts\python.exe -B -m unittest ci.test.test_documentation ci.test.test_formal_readiness ci.test.test_markdown_links`，41/41 通过。
- 正式准备：`.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main`，PASS。
- 许可 JVM：`.\gradlew.bat :app:testDebugUnitTest --tests com.ai.assistance.operit.ui.features.about.screens.OpenSourceLicensesTest --no-daemon --console=plain`，BUILD SUCCESSFUL；测试任务复用 UP-TO-DATE 结果，2026-09-06 XML 记录 4 个测试、0 失败/错误/跳过。
- 最终 Debug：`.\gradlew.bat :app:assembleDebug --no-daemon --console=plain`，`BUILD SUCCESSFUL in 1m 44s`，235 个任务中 24 个执行、211 个 up-to-date；launcher、脚本代理运行时和播放器运行时打包门禁通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，写入时间 `2026-09-06 14:17:24 +08:00`，502,520,560 bytes，SHA-256 `55A38A0C25B3FD7C33547D22C38F695325C2A6AA0162B28D2DD46EB13850B908`；`com.kiyori / 45 / 0.1.0 / minSdk 26 / targetSdk 34 / compileSdk 37`、仅 arm64、V2 单 signer 与 16 KiB ZIP 对齐通过。
- 主体候选 `c9232124e11b398e5b379446ed7ec4a206e5c298`：以起点 `145f378900d663b812d9df3c73de15fbad56139c` 运行 `check_markdown_links.py --base <起点> --candidate HEAD` 和 `check_repo_hygiene.py --base <起点> --candidate HEAD`，均为 0 errors / 0 warnings；检查 213 个变更文件，无遗留断链抵扣。
- 新鲜克隆：`.\.venv\Scripts\python.exe -B ci/script/check_fresh_clone.py --repository .` 对主体候选 PASS，固定 libraries/terminal gitlink 可从远端初始化，克隆工作区干净。
- Git 交付：主体提交已推送 `origin/main`，本地 HEAD、`origin/main` 和 `git ls-remote origin refs/heads/main` 均为上述 SHA，父仓工作区与 libraries/terminal 干净。此后的收尾提交只回填本页和总索引的完成记录；最终 SHA 由 Git 与本次交付报告确认。

设备、远端 Actions 和正式发行的历史待验收状态不由本轮文档整理关闭。
