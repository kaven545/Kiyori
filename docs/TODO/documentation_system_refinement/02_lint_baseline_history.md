# Android Lint 基线历史

本文保留已记录的基线演进，2026-09-12 从 CI 入口迁入并补充本轮交集证据。
版本、数量与摘要只描述各次观察，不是当前报告。现行维护入口见 [CI 指南](../../../ci/README.md#android-lint-基线)。

## 2026-11-03 至 04 全项目质量轮次

起点为 `main@c0ec15bb53d3e384ea853b84e324f532b6e11ab0`，固定 AGP 9.4.1 / Gradle 9.8.1。
本轮修复源码、翻译、资源与架构位置后，以临时空基线运行九模块完整 `lintDebug`，
应用报告为 0 errors、913 warnings、4 hints；terminal 16 warnings，其余七模块零诊断。
这份完整快照不依赖正式 baseline 的过滤结果，不能将后续门槛通过解释为零警告。

官方 `:app:updateLintBaseline` 在冻结源码下生成
`build/android/app/lint-baseline-current.xml`，耗时 20m47s，917 项。
正式基线只求交集：第一轮 `retained=1093 / stale=1900 / current-only=252`；
继续修复后的最终交集为 `retained=702 / stale=391 / current-only=215`。
相对起点 2993 项共删除 2291 条失效记录，未吸收新增签名、未新增 suppression。
失效项包含源码修复、无消费者资源删除及旧路径/旧诊断签名变化，不能全部归因为缺陷修复。

最终归一化 SHA-256 为
`22364ca95ca4e553a35ad06553fbb2fa8dd4234e303284beba7444ca1bc9d145`，
`normalize_lint_baseline.py` 的预期摘要同步更新。完整快照后又修复两处 ViewModel factory
保留页面 Context 的问题；最终源码的正式 Lint、应用测试及 APK 证据见
[本轮审阅](../kiyori_architecture_refactor/26_project_quality_20261103.md)。
保留警告及安全、设备与真实服务边界也在该记录中逐类说明。

## 2026-10-08 工程路径迁移后的校验记录

深度检查发现 `cc34e0ecf` 将原 `app/lint-baseline.xml` 移至
`apps/android/lint-baseline.xml` 并同步源码位置，但校验脚本仍记录迁移前摘要。
逐项解析迁移前后 XML，2993 条诊断的顺序、ID、消息、代码摘录和位置行列均相同，
仅 1477 个 `location.file` 随 `main/compatibility` 归位变化；本轮没有新增、删除或放宽诊断。

本轮将已审阅文件的 SHA-256
`fe7a2605fd1b024bd23188800c9479a2b80b57de3cf69adebbf3f0d03a27b549`
同步至 `normalize_lint_baseline.py`。这只修复迁移遗漏，不代表历史技术债已经消除。
最终 Lint 结果记录在本专项的本轮审查证据中。

## 2026-09-25 可靠性与性能轮次交集

起点 `main@1e214b428f6011cdc9685a061e9615ccee06cc81`，AGP 9.3.1 / Gradle 9.7.1。
冻结源码后生成独立 `apps/android/build/lint-baseline-current.xml`，完整清单 3076 条；不将当前新诊断
合并到正式 baseline。结构化交集 `retained=2993 / stale=4 / current-only=83`，仅删除
1 条 ObsoleteSdkInt、2 条 FrequentlyChangingValue、1 条 UnusedResources 的失效记录。

新 SHA-256 为 `c039fdf3990e5911bb3193534c8e44d1bdfc1508df4fe69b7d6a6d227b792bfd`，
归一化检查与 3 项脚本测试通过。先前分析期间源码变化的一次运行已停止且未产出可用清单。
完整清单生成后，另修缩进和 URI KTX 两项；最终根 Lint 与 APK 以
[运行性能专项](../runtime_performance_refinement/index.md) 的实际收尾证据为准。

2993 条 baseline 仍包括历史 Compose 资源读取、翻译、命名和样式等技术债；本轮通过新增错误
门槛不表示全仓零问题。固定依赖版本、ARM64 范围、同步持久化返回值和 Application Context
相关提示分别保留审阅说明，不新增 suppression 或扩大基线。

## 2026-09-17 未使用字符串清理与翻译补齐

在 `main@0a7ff5dd4` 基础上删除 1690 个无消费者的字符串资源、补齐 861 条缺失翻译、
把浏览器阅读页的三处 `Context.getString` 改为 `stringResource` 之后，使用 AGP 9.3.1 /
Gradle 9.7.1 重新生成 `apps/android/build/lint-baseline-current.xml`。完整快照合计 3079 条，
多数仍是历史问题，不可表述为全仓零诊断。阅读进度参数由 `stringResource` 按资源 Locale 格式化。

上一段在分析期间切换工作区，产生了不可信的快照及 3009 条交集。本轮将两份受影响文件恢复到
已提交输入、移出旧 Lint 缓存，再冻结源码重建；分析前后 4535 个文件的 SHA-256 无变化。
`updateLintBaseline` 为 `BUILD SUCCESSFUL in 13m 28s`。

结构化交集为 `retained=2997 / stale=2092 / current-only=82`，baseline 条目由 5089 降至 2997。

| 删除的失效诊断 | 数量 | 变化来源 |
| --- | --- | --- |
| UnusedResources | 1661 | 删除无消费者的字符串资源 |
| TypographyEllipsis | 374 | 被删字符串中包含三个点省略号 |
| PluralsCandidate | 24 | 同上，随资源删除消失 |
| MissingTranslation | 6 | 6 个既未使用又缺翻译的键随删除消失 |
| LocalContextGetResourceValueCall | 6 | 旧诊断签名未再匹配；阅读页 3 处新增错误另由源码修复 |
| GradleDependency / SimilarGradleDependency | 16 / 2 | 依赖升级及当前版本提示变化，旧诊断签名失效 |
| NewerVersionAvailable | 2 | 当前版本提示变化，旧诊断签名失效 |
| AutoboxingStateCreation | 1 | 旧签名未再匹配；不归因为字符串删除 |

上一段交接记录的清理前报告为 176 个 error 不在 baseline 内，其中 173 个为
MissingTranslation、3 个为阅读页 LocalContextGetResourceValueCall；该历史结果不冒充本轮重跑。
本轮 `--prune-against` 只删除失效记录，82 条 current-only 保持可见、不进入 baseline，
其中没有 MissingTranslation 或 LocalContextGetResourceValueCall。正式 `:app:lintDebug`
为 `BUILD SUCCESSFUL in 24s`：0 errors、80 warnings、2 hints；baseline 过滤了
905 errors、1969 warnings、123 hints。历史错误仍是债务，本轮通过不能表述为无历史错误。

归一化 SHA-256 由 `cb2ead86…0e2d2495` 更新为
`20e1a7e399b2fddbe1b8dfb657e3ebfc164b729e1ad3ecbfa2d93340f78ef5d9`，
`ci/script/normalize_lint_baseline.py` 的 `EXPECTED_SHA256` 已同步。

资源差异独立解析核对为 1690 个键、11773 个元素删除、861 条翻译新增、0 条保留文本改写。
扫描 3377 个源码/工具文件并核对资源别名引用；六处 Python 同名 token 经审阅分别属于构建变量、
提示文本和 python-pptx API，不是 Android 资源消费者。861 条新增翻译及上一段覆盖的 1008 对
文案均通过占位符、换行和中文残留检查；该结构校验不能替代各语言母语审校或设备展示验收。
翻译沿用上一段人工编写结果，未运行依赖本机缺失配置的 `fill_missing_translations.py`。
`tools/localization/check_strings.py` 仍报告 700 条历史缺失、0 个重复项。

上一段记录的 `resources.arsc` 压缩体积为 8.42 → 7.19 MiB，仅约减少 1.23 MiB。
本轮主要收益是减少失效资源与 Lint 债务；模型、rootfs、ToolPkg 和 native 库才是 APK 主体，
不能把字符串清理描述为显著减包。干净构建的最终包体数据见本专项接续验收记录。

## 2026-09-12 全仓质量整理

在 `main@b8a0caa1f425da613fd579f957deac3555164ff1` 基础上完成源码、翻译与资源修复后，
使用 AGP 9.3.1 / Gradle 9.5.0 生成 `apps/android/build/lint-baseline-current.xml`。完整结果为
917 errors、4111 warnings、126 hints；其中多数是早已记录的历史问题，不能表述为全仓零诊断。

结构化交集为 `retained=5089 / stale=74 / current-only=65`：

| 删除的失效诊断 | 数量 |
| --- | --- |
| LocalContextGetResourceValueCall | 33 |
| TypographyEllipsis | 14 |
| UnusedResources | 9 |
| AutoboxingStateCreation | 5 |
| SdCardPath / MissingTranslation | 各 3 |
| NewerVersionAvailable / StaticFieldLeak / UseKtx | 各 2 |
| PluralsCandidate | 1 |

与本轮起点独立对比确认新增签名为 0；再次求交集为 stale=0。归一化 SHA-256：
`cb2ead863ecfbe118e2a2043363b3d840b083c78568ac396734a2fbb0e2d2495`。
65 条 current-only 保持可见，不进入 baseline；其保留原因见本轮专项记录。

## 2026-08 及更早记录

初始 baseline 使用 AGP 8.13.2 并启用依赖检查，从上游提交 `1fe3b5eddb1f5c6ed795465f80716dda8c36cc65` 生成，对应 [GitHub Actions 运行](https://github.com/luojiaping/Operit/actions/runs/29661867372)。

2026-07-24 在 AGP 9.3.1 下生成临时完整 baseline，与已审阅 baseline 求交集：原样保留 `5843` 条仍存在的记录，删除 `200` 条失效记录，不吸收 `30` 条当时可见问题。

2026-07-31 的 M-01 只把 6 个 `OperitApplication.kt` location 路径改为 `KiyoriApplication.kt`；2026-08-01 的 M-03 继续把这 6 个 location 路径移到 `com/kiyori/app/KiyoriApplication.kt`，两次均未改变 issue、message、line、column 或条目数量。

2026-08-01 在 M-04 根组合、Shell 与 MainActivity 职责拆分后重新生成完整 lint 结果，通过结构化交集删除当前工具链不再报告的 `51` 条历史记录，保留 `5792` 条原有记录，且不吸收 `328` 条 current-only 问题。

2026-08-02 的 M-05B 把 logger 的早期绑定状态从静态 Android `Context` 收敛为提前解析的 `filesDir: File`；新鲜完整 baseline 证明旧 `AppLogger.kt` 的 1 条 `StaticFieldLeak` 已失效，结构化交集只删除该记录，保留 `5791` 条且不吸收 `316` 条 current-only 问题。

2026-08-02 的 M-05E 把唯一 `SdCardPath` 既有记录从兼容 facade `OperitPaths.kt` 精确迁到唯一 owner `KiyoriPaths.kt`，只更新 location 与同一代码行中的 owner 常量名，不新增、删除或吸收 issue。

2026-08-02 的 QD-03 删除 3 个已无引用且缺少翻译的设置字符串，并把 1 个无引用英文数量字符串移出资源树；临时完整 baseline 为 `5845` 条，结构化交集只删除这 4 条失效记录，保留 `5787` 条原有记录，不吸收 `58` 条 current-only 警报。

2026-08-02 的 QD-04 为 reply-proxy 补齐 `WEB_MESSAGE_LISTENER` 正向 feature guard；临时完整 baseline 为 `5814` 条，结构化交集只删除对应 1 条失效 `RequiresFeature`，保留 `5786` 条，不吸收 `28` 条依赖警报。

2026-08-03 的 QD-05 升级并净化依赖后，fresh lint current-only 为 0；临时完整 baseline 为 `5776` 条，结构化交集删除 7 条已升级版本记录和 3 条失效版本目录记录。

2026-08-03 的 QD-06/QD-07 又完成 Locale、WebKit feature、receiver、Shizuku listener、URI flag、PTY 私有 API、native asset 与 Android 定时器根因清理；最终完整 baseline 为 `5606` 条，交集 `retained=5606 / stale=92 / current-only=0`。

2026-08-09 浏览器设置与 Lint 收口补齐 77 个五语言翻译键、Compose 可观察资源读取、KTX、Modifier、数量文案、无引用资源和 Media3 稳定版本，完整 Lint 为 `0 errors / 0 warnings / 0 hints`；结构化交集只删除 `39` 条失效记录，得到 `retained=5567 / stale=39 / current-only=0`。

2026-08-11 的全仓健康审计继续得到 `retained=5306 / stale=261 / current-only=2`，SHA-256 为 `9ecd07d023005a6732f2f56f110675ec6ac64bfec8c64107e8780b7c42396fe5`。

随后 `main@96259e2a` 的源码修复精确删除 26 条旧记录，baseline 为 `5280` 条，SHA-256 为 `a0950846d4d41eca6d7e3b302b21bd7c8317490fd2d9fb1c88e9ba57fd5cc00e`。

2026-08-14 的全项目整理把依赖声明收口到 version catalog，并删除重复资源；当前临时完整 baseline 为 `5279` 条，结构化交集 `retained=5256 / stale=24 / current-only=23`。24 条 stale 为 `GradleDependency 1 / NewerVersionAvailable 7 / UseTomlInstead 16`，23 条 current-only 继续保持可见且没有进入 baseline。

2026-08-18 的 AI 对话详情实现把 `ChatBackupSettingsScreen` 组合范围内的字符串读取统一改为 `LocalResources`，并同步修正 `MessageEditor` 的可观察资源读取；临时完整 baseline 与已审阅 baseline 的结构化交集为 `retained=5194 / stale=62 / current-only=29`，62 条 stale 全部是上述两个本任务文件的 `LocalContextGetResourceValueCall`，29 条 current-only 保持可见且未被吸收。当前归一化 SHA-256 为 `bec377afcf42f368fcac27c53ad624cdce21625f38ca63e2a8552597d023b097`。

2026-08-29 的 Operit v1.12.1 后续适配先修复当前改动与高风险运行时诊断，再生成构建目录临时完整 baseline。首次结构化交集删除 `29` 条已失效记录，保留 `5164` 条已审阅记录，不吸收 `74` 条当时的 current-only 诊断；随后源码继续清理 renderer 终止、WebKit feature、Compose 状态/资源与无引用多语言资源，第二次结构化交集仅再删除 `1` 条失效 `UseKtx` 记录，最终得到 `retained=5163 / stale=1 / current-only=35`。归一化 SHA-256 为 `b03b05c065fec1e90a0dee9dc70a8515e85ab05fc0526b007683faa10286aa1a`；35 条可见 warning 保持在正式 `lintDebug` 报告中，依赖族升级和同步 `SharedPreferences.commit()` 合同不由 lint 建议机械改写。
