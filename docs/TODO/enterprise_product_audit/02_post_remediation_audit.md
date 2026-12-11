---
status: completed
observed_on: 2026-12-11
baseline: 97b6c0005543c8a43988a7fa2e1207ce8495489b
---

# Kiyori 第二轮企业级深度审计：整改复核与回归分析

本报告审计 Gemini 整改后的实际实现。审计基线为 `main` / `97b6c0005543c8a43988a7fa2e1207ce8495489b`，观察日期为 **2026-12-11，Asia/Shanghai**。起点工作区干净；相对父提交 `298b3a20c34b390bcba98b07616c50de0a6d1018`，整改涉及 59 个文件、5,488 行增加和 1,394 行删除。

**结论：上一轮有多项实质改进，但“F01–F32 全部完成”不能作为当前质量结论。** 本轮登记 **24 项问题：P1 13 项，P2 11 项**。其中既有新增整改回归，也有仍未闭合的旧问题，以及恢复审计后补查的下载链路问题；这些编号不是“24 个互不相关的新漏洞”，不与第一轮 32 项简单相加。最紧急的是备份/恢复确定性失败、失败回滚丢失旧数据，以及异步任务的受理与持久化承诺不一致。

当前没有足够证据新增 P0。安全问题均明确列出攻击前提；本轮没有在用户设备、局域网或公网实施攻击。**报告完成不表示所列产品问题已修复。** 本轮不修改产品代码、不升级依赖、不提交、不推送、不部署。

## 目录

- [1. 审计合同、方法与证据边界](#1-审计合同方法与证据边界)
- [2. 第一轮 F01–F32 关闭程度复核](#2-第一轮-f01f32-关闭程度复核)
- [3. 第二轮问题总表](#3-第二轮问题总表)
- [4. 数据完整性与恢复](#4-数据完整性与恢复)
- [5. 异步任务与持久化](#5-异步任务与持久化)
- [6. 工作区与外部边界](#6-工作区与外部边界)
- [7. 聊天身份、前端状态与协议](#7-聊天身份前端状态与协议)
- [8. 配置、工作流与诊断](#8-配置工作流与诊断)
- [9. 资源配额、虚拟工作区与下载](#9-资源配额虚拟工作区与下载)
- [10. 实验、命令与证据索引](#10-实验命令与证据索引)
- [11. 企业级整改设计与实施顺序](#11-企业级整改设计与实施顺序)
- [12. Gemini 交接要求与验收矩阵](#12-gemini-交接要求与验收矩阵)
- [13. 验证状态、产物与剩余边界](#13-验证状态产物与剩余边界)
- [14. 跨领域覆盖与企业级建设路线](#14-跨领域覆盖与企业级建设路线)
- [15. 修复批次的评审与交付模板](#15-修复批次的评审与交付模板)

## 1. 审计合同、方法与证据边界

### 1.1 范围与交付

目标是核实整改是否兑现原有契约，发现修复引入的回归，并把下一轮工作具体化为可复现问题、根因、建议和验收条件。重点覆盖备份恢复、文件共享、工作区 HTTP 代理、外部 Intent、异步任务、WebChat 回合身份、SSE、上传、模型配置、向量索引与日志；恢复后补查浏览器下载、扩展引擎生命周期、主进程初始化、记忆重建、Rust/JNI 边界和 CI/构建配置。第 14 节给出覆盖深度，避免把入口抽查说成完整模块验收。

本轮先审查整改差异，再跟踪关键调用方、状态所有者、错误路径和原有测试。对合适的问题直接执行当前产品方法；Android 生命周期、浏览器 Cookie、DNS 等跨环境问题辅以受控语义实验，保留平台验收边界。没有机械运行全仓全部测试，也没有对未检查模块作整体无缺陷保证。

本轮仓库交付只包含本报告、专项索引及派生文档目录。本地实验位于被 Git 忽略的 `work/audits/enterprise_round2/`；实验使用合成文本和临时目录，不读取用户真实数据库、密钥或聊天内容。任务日记只用于本机恢复。

### 1.2 证据等级与优先级

| 标记 | 含义 | 能证明什么 |
| --- | --- | --- |
| E1 | 当前源码与完整调用链证据 | 分支、状态所有权、错误处理或边界缺口确实存在 |
| E2 | 当前方法或实际前端函数的本地复现 | 指定输入/故障下的实际行为；不能自动外推为设备现场 |
| E2-M | 受控环境中的机制实验 | SQLite、Cookie、DNS 分离等机制成立；Android/OEM/真实网络仍需验收 |
| V | 待现场验证 | 设备调度、浏览器执行、崩溃窗口、容量/性能或外部互操作尚无现场结论 |

P1 表示影响核心可用性、数据完整性或重要安全边界，建议在继续扩展相关能力前完成。P2 表示条件性一致性、健壮性或运营问题，应纳入近期整改。优先级不等于已成功远程利用，不使用缺少部署前提的 CVSS 分数制造精确感。

**特别注意：新增探针故意断言“缺陷仍然存在”。15 项 JVM 探针通过是复现成功，不能作为产品正确性通过。** 修复后应把相应探针转化为预期正确行为的正式回归测试。

恢复确认：中断时已形成前 22 项初稿、13 项 JVM 探针、3 项前端实验，文档检查及最终构建尚未收尾。恢复时 HEAD 未变，工作区只包含本专项报告与目录改动。恢复后补充 R2-23/24 和跨领域建设路线，重跑定向实验并检查最终产物；保留中断前历史，不把它改写成此前已经全部交付。

### 1.3 已确认的积极变化

以下修改有真实代码支撑，应保留并完善：工作区改为回环监听；移除普通浏览器 Cookie 的无条件转发；POST 正文不再被误当成本地文件路径；外部 Intent 增加默认关闭开关和认证；取消无目标结果广播；外部 Bearer 和题库向量密钥迁入 Keystore 密文存储；附件增加令牌代际和活动内容响应头；本地文件改为流式输出；新建聊天直接返回 chatId；WebChat 不再经共享输入栏提交附件；无终态 EOF 会报错；App Studio 集成去掉破坏性迁移；未固定的 Eruda 外部注入被移除。

这些改进分别消除了第一轮的若干具体根因。本报告提出的新问题不意味着上述改进无效，也不建议撤销整个整改提交。

## 2. 第一轮 F01–F32 关闭程度复核

“已修复”在本表指原问题对应代码路径的静态/本地关闭，不包含未进行的设备或生产验收。“部分”表示关键防护存在，但原风险链仍有缺口；“回归”表示整改引入了阻断正常功能的新问题。历史原报告保留在 [第一轮报告](01_audit_report.md)。

| 原编号 | 原问题方向 | 二轮判断 | 当前依据与剩余边界 |
| --- | --- | --- | --- |
| F01 | 工作区代理附加浏览器 Cookie | 原根因已修复 | 不再调用全局 CookieManager 附加登录态；新代理重定向与租约 Cookie 另见 R2-11、R2-12 |
| F02 | postData 文本被当作本地文件路径 | 已修复 | 直接按 Content-Length 有界读取原始正文；原有 reader 测试本轮复跑通过 |
| F03 | 工作区服务暴露与访问授权 | 部分 | 回环、Origin、随机租约已接入；Cookie 并非端口隔离能力，见 R2-12 |
| F04 | 外部聊天广播未认证 | 原根因已修复 | 外部开关、令牌比较及内部进程 nonce 已接入；多 App 设备验证保留 |
| F05 | 隐式广播泄露聊天结果 | 原根因已修复 | 结果要求 PendingIntent 或明确目标包；没有旧的无目标结果分发 |
| F06 | 工作流 Intent 授权 | 部分 | 外部认证已接入；认证前消费去重状态可污染合法请求，见 R2-19 |
| F07 | LAN 明文 HTTP 暴露 | 部分 | 默认回环，LAN 需显式开启；启用后仍为明文 HTTP，不能表述为已提供 TLS |
| F08 | 附件能力 URL 不随令牌撤销 | 主要修复 | 注册、清理、读取比较 tokenGeneration；轮换与在途流的设备行为仍待验证 |
| F09 | 活动附件同源执行 | 主要修复 | 活动 MIME/扩展名响应增加 sandbox CSP、nosniff 和 attachment；浏览器行为仍待验证 |
| F10 | JSON 正文无读取预算 | 已修复 | 读取器在读取前检查长度并检查提前 EOF；6 项既有 reader 测试通过 |
| F11 | 上传后检查才限制资源 | 部分 | 增加 parseBody 前总长度与配额检查；并发没有配额预留，见 R2-21 |
| F12 | 大文件整体读入内存 | 部分 | 本地文件与注册附件流式化；虚拟工作区仍读取完整 Base64，HEAD 也如此，见 R2-22 |
| F13 | 凭据明文与备份边界 | 部分 | 外部 Bearer/向量 key 迁移、系统备份排除已落地；模型配置仍含明文 key，原始快照没有继承系统 XML 排除，需明确导出契约 |
| F14 | 敏感日志 | 部分 | MCP token 前缀日志已移除，统一脱敏已接入；JSON 转义绕过见 R2-20 |
| F15 | 归档资源预算 | 部分 | MCP ZipFile 路径改善；Skill/Room 的未知压缩长度及 RawSnapshot 缺口见 R2-13 |
| F16 | 通用 FileProvider 授权范围 | 部分 | 两个文件 UI 入口接入 guard；工具入口仍直接授权，私有路径黑名单也不匹配实际布局，见 R2-14 |
| F17 | 数据库备份一致性 | 出现回归 | VACUUM INTO 方向正确；ZIP fsync 必然在流关闭后执行，旧 SQLite 分支自锁，见 R2-01、R2-03 |
| F18 | 数据库恢复事务性 | 出现回归且未闭环 | 解压 fsync 错误、失败回滚清理、应用 schema 校验和崩溃恢复仍有缺口，见 R2-01、R2-02、R2-05 |
| F19 | 原始快照与存活数据 owner | 部分 | 增加文件级回滚、成功后不可取消的重启弹窗；写入前 owner 静默与完整候选验证未闭合，见 R2-02、R2-04、R2-05 |
| F20 | 损坏模型配置静默覆盖 | 核心覆盖路径已修复，体验未闭环 | updateConfigInternal 会拒绝覆盖；读取仍返回默认，诊断/重置 API 没有 UI 消费者，见 R2-18 |
| F21 | 向量空间身份不充分 | 主要修复 | endpoint + model + schema 指纹进入构建、查询及缓存键；未进行真实上游向量质量验收 |
| F22 | 向量矩阵/清单发布窗口 | 主要修复 | 新代际文件及 active_generation 原子指针已接入；增量仍在当前代际追加，不能泛称所有文件永久不可变；断电验收保留 |
| F23 | App Studio 破坏性迁移 | 源码集成规则已修复 | integration.py 精确删除两处 destructive migration 配置；历史数据库升级/降级现场未验收 |
| F24 | 并发新建聊天猜测 ID | 原根因已修复 | 直接返回创建的稳定 chatId，并传给发送步骤；未以列表差集推断身份 |
| F25 | WebChat 污染共享草稿/附件 | 原根因已修复 | 显式 messageTextOverride 与 attachmentsOverride；不消费共享编辑器状态 |
| F26 | 前端旧请求覆盖新状态 | 部分 | bootstrap、conversation、older-page 有守卫；newer-page 与其他操作仍有漏点，见 R2-16 |
| F27 | SSE 无终态 EOF 被当成功 | 原根因已修复，协议仍需完善 | 缺终态会报错、残尾不派发；分块预算与终态完成条件见 R2-17 |
| F28 | 旧流关闭取消新回合 | 部分 | cancelMessage 内部验证 expectedTurnId 有效；HTTP 层仍猜测本请求拥有哪个 turn，见 R2-15 |
| F29 | 异步任务不可恢复/重复执行 | 部分且引入新失败模式 | 已落地 job store，但持久化、淘汰、实例生命周期及回调调度存在 R2-06 至 R2-09 |
| F30 | 长流每块全量投影 | 有实质优化，性能验收未完成 | 普通增量不再每块全量序列化；结构化投影节流且限长；全链路仍需设备 profile，不能以注释的 O(1) 代替测量 |
| F31 | 非安全上下文剪贴板异常 | 原根因已修复 | clipboard.ts 检查 secure context/能力，捕获拒绝并给出反馈；LAN HTTP 自动复制仍按限制不可用 |
| F32 | 零引用归档工具残留 | 已清理 | ArchiveUtil.kt 已删除；不将删除动作视为其他解压入口已安全 |

第一轮 O04 的外部 Eruda 注入与 O09 的版本文档漂移已有对应修订。其余企业级建设建议仍需维护者单独排序；本报告不将未实施的建议归入“已完成”。

## 3. 第二轮问题总表

| 编号 | 优先级 | 问题 | 证据 | 主要关系 |
| --- | --- | --- | --- | --- |
| R2-01 | P1 | 备份 ZIP 与恢复解压在关闭文件描述符后 fsync | E2 | F17/F18 新回归 |
| R2-02 | P1 | 回滚失败后仍删除回滚目录，丢失旧数据副本 | E2 + E1 | F18/F19 未闭环 |
| R2-03 | P1 | 旧 SQLite 备份分支在写事务内 checkpoint 自锁 | E2-M + E1 | F17 新回归 |
| R2-04 | P1 | 原始快照恢复未暂停所有数据 owner | E1 + V | F19 残留 |
| R2-05 | P1 | 恢复候选缺少应用级 schema/内容校验 | E2 + E1 | F18/F19 残留 |
| R2-06 | P1 | job store 写失败/读损坏仍对外报告新受理 | E2 | F29 新失败模式 |
| R2-07 | P1 | 活跃任务被历史容量淘汰，同 requestId 再次受理 | E2 | F29 未闭环 |
| R2-08 | P1 | HTTP server 重建产生多个 job store owner | E2 + E1 | F29 新失败模式 |
| R2-09 | P2 | 回调 FAILED 无重启调度，重投缺少单飞约束 | E2 + E1 | F29 未闭环 |
| R2-10 | P1 | SSRF 校验 DNS 与连接 DNS 未绑定 | E2-M + E1 | 代理加固缺口 |
| R2-11 | P1 | 手工重定向重复附加 Authorization 等敏感头 | E1 | 代理加固回归 |
| R2-12 | P2 | 工作区租约 Cookie 可跨端口发送 | E2-M + E1 | F03 新边界缺口 |
| R2-13 | P1 | 归档预算仍漏 RawSnapshot 和未知压缩长度 | E2 + E1 | F15 部分修复 |
| R2-14 | P2 | 共享 guard 未覆盖工具入口且路径名单漂移 | E1 | F16 部分修复 |
| R2-15 | P1 | HTTP SSE 仍通过全局流变化猜测提交回合 | E1 + V | F28 未闭环 |
| R2-16 | P2 | loadNewerMessages 仍可把旧会话消息混入新会话 | E2 | F26 残留 |
| R2-17 | P2 | SSE 预算依赖网络分块，终态后仍等待 EOF | E2 | 协议加固缺口 |
| R2-18 | P2 | 损坏模型配置的阻写、提示与修复未接成闭环 | E1 | F20 部分修复 |
| R2-19 | P2 | 工作流认证前写入去重表，可抢占合法 trigger_id | E1 | F06 新失败模式 |
| R2-20 | P2 | 正则 JSON 脱敏漏出转义引号后的密钥尾部 | E2 | F14 未闭环 |
| R2-21 | P2 | 上传配额检查与提交分离，缺少在途预留 | E1 | F11 部分修复 |
| R2-22 | P2 | 虚拟工作区大文件与 HEAD 仍全量 Base64 读取 | E1 | F12 残留 |
| R2-23 | P1 | 下载重定向及最终 URL 请求跨站继承原始凭据 | E2 + E1 | 扩展审计新发现 |
| R2-24 | P2 | 下载取消不能打断阻塞网络读取，重试也未绑定取消 | E2 + E1 | 扩展审计新发现 |

## 4. 数据完整性与恢复

### R2-01：备份和恢复在关闭底层流后 fsync

**P1；E2；确定性整改回归。**

证据：[RoomDatabaseBackupManager.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseBackupManager.kt) 第 267–286 行；[RoomDatabaseRestoreManager.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseRestoreManager.kt) 第 298–318 行。

两处都采用以下生命周期：外层 `FileOutputStream.use`，内层 `ZipOutputStream(BufferedOutputStream(fos)).use` 或 `BufferedOutputStream(fos).use`，退出内层后执行 `fos.fd.sync()`。关闭包装流也关闭底层 fos，因此 sync 面对已关闭的文件描述符。

本轮通过反射直接调用当前两个私有产品方法，输入为十余字节合成内容；**两处均抛 `java.io.SyncFailedException: sync failed`**。备份探针实际创建了 ZIP，但方法返回失败；恢复探针确实把 entry 写到了暂存文件，但在后续校验/切换前失败。这不是“偶发低磁盘问题”，正常输入即可触发。

影响包括手动/自动 Room 备份无法成功发布，以及含合法数据库 entry 的 Room 恢复无法完成。VACUUM 快照方案本身的正确性不能消除后续打包必败。既有“交换文件回滚”单元测试不执行这两条流路径，19 项通过不能覆盖此回归。

建议把耐久同步置于底层描述符仍有效的窗口。ZIP 必须先完成中心目录和所有待写字节，再 flush 底层、sync，再关闭；仅在 ZIP `finish()` 之前 sync 也不完整。普通恢复输出则先 flush 包装缓冲，再在包装流关闭前 sync。应明确输出流的唯一关闭责任，不用吞 `SyncFailedException` 伪装修复。

验收：真正执行一个小型 SQLite 数据库的“快照 → ZIP → 恢复 → 重开 Room”往返；断言发布文件可打开、校验通过、数据一致；分别覆盖自动备份、用户导出、用户恢复和错误清理路径。保留本探针对当前错误的复现，再改成成功断言。

### R2-02：回滚失败后清理掉最后一份旧数据库

**P1；Room 路径 E2，RawSnapshot 路径 E1。**

证据：`RoomDatabaseFileSwapTransaction.commitWithRollback` 第 90–106 行；[RawSnapshotBackupManager.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt) 第 384–389、730–744 行。

Room catch 中对旧 DB/WAL/SHM 的恢复使用 `runCatching`，只把失败放入 suppressed exceptions，然后无条件 `rollbackDir.deleteRecursively()`。RawSnapshot 也把回滚复制失败附加到原异常，而 finally 仍删除 rollbackDir。记录错误不能弥补被清理的数据。

本轮向真实 Room 协调器注入两个故障：新 WAL 放置失败；旧 DB 从回滚目录搬回也失败。最终目标 DB 不存在，递归检查临时目录也找不到内容为 `OLD_DB` 的任何文件。旧 WAL/SHM 恢复并不能重建已丢失的主库。本实验只使用临时合成文件。

触发条件是提交失败叠加回滚失败，例如持续 I/O 故障、权限/路径状态变化等。无需假定两个独立小概率异常；同一磁盘故障完全可能同时破坏正向和回滚操作。另一边界是进程在多文件 rename 之间终止：当前没有持久恢复阶段记录或启动时恢复入口；普通 catch 不能覆盖进程终止。

建议建立持久阶段与恢复清单；回滚未全部成功时保留 rollbackDir 和 manifest，禁止继续清理其旧数据。错误应返回“需要恢复/人工介入”的明确状态，启动时在数据库打开前处理未完成事务。保留副本属于失败恢复契约，不是静默降级。只在确认新代际成功、或旧代际完整恢复后，才允许清理。

验收：逐次注入每个 move/copy 失败及回滚失败；任何失败点后至少保留完整可识别的旧代际；增加进程终止后重启恢复测试，不能只验证一次 WAL move 失败。

### R2-03：旧 SQLite 备份分支在写事务内执行 checkpoint

**P1；E1 + E2-M。**

证据：`RoomDatabaseBackupManager.captureConsistentSnapshot` 第 128–164 行。版本支持 `VACUUM INTO` 时走新快照；否则先 `beginTransaction()`，随后在同一数据库上执行 `PRAGMA wal_checkpoint(TRUNCATE)`。

本轮用独立临时 WAL 数据库执行同形 SQL：事务外 checkpoint 返回 `(0, 0, 0)`；`BEGIN EXCLUSIVE` 后执行相同语句，SQLite 3.53.4 返回 **`database table is locked`**。这个实验验证事务和 checkpoint 的冲突机制；没有伪称已经运行旧版 Android SQLite。产品恰把冲突序列放进 `<3.27.0` 分支，仍需在最低支持 Android 的实际引擎上验收。

SQLite 官方说明 FULL/RESTART/TRUNCATE checkpoint 需要 writer lock，并区分同连接冲突的 SQLITE_LOCKED。这与新增“先拿写事务，再 checkpoint”顺序不兼容。[SQLite checkpoint 文档](https://www.sqlite.org/c3ref/wal_checkpoint_v2.html)、[SQLite 错误码](https://www.sqlite.org/rescode.html#locked)。

建议明确旧引擎的一致性快照策略：由应用层写入暂停协调器覆盖所有 writer，在无活动数据库写事务时完成 checkpoint，并在整个文件捕获窗口维持暂停；或选择经项目支持、能真正提供一致性快照的数据库接口。不能简单把 checkpoint 移到事务前，然后在没有应用层屏障时复制 live DB，否则重新引入第一轮并发快照问题。这里需要设计比较和最小支持版本证据，不能用新的无声 fallback 代替。

验收：强制覆盖两条版本分支；在最低支持引擎、持续写入和长读事务下，结果只能是经验证的一致快照或明确失败；不得卡死，也不得得到混合 DB/WAL。

### R2-04：原始快照恢复缺少覆盖所有 owner 的写入暂停

**P1；E1；并发破坏程度 V。**

证据：`RawSnapshotBackupManager.restoreFromBackupUri` 第 301–306、332–390 行只关闭 Room 与 ObjectBox，然后覆盖 files、external_files、shared_prefs、datastore、databases。`ChatBackupSettingsScreen.kt` 第 1231–1285 行把成功后的重启弹窗改为不可取消。

强制重启提示位于替换成功之后，没有暂停在替换期间仍运行的 DataStore、SharedPreferences、题库 SQLite、设置收集器、日志和后台服务。RawSnapshot 的 mutex 只序列化它自己的调用，不是全应用写屏障。内存中的旧配置仍可能异步刷回磁盘；持有旧 inode/连接的数据组件也不会因覆盖路径而自动切换到新代际。

此外，备份入口的写入协调也不能由“关闭了部分数据库”推导为全应用一致性。恢复失败时，仅弹出错误不能证明所有已关闭 owner、缓存和收集器已回到可用状态。

建议建立 restore maintenance 状态，统一拒绝新聊天、配置写入、上传和后台持久化；等待已有写入完成并关闭对应 owner，再切换数据。可考虑把下一次启动早期作为恢复执行窗口，在正常数据 owner 初始化前完成；这是候选架构，需要结合 Android 启动和可恢复性评估。无论选择哪个方案，都应定义维护状态持有者、进入失败时的退出规则，以及恢复后何时允许重新打开数据。

验收：快照恢复期间并行触发设置修改、题库操作、聊天写入和服务事件；验证所有写入被有序阻止/排空。恢复重启后读取的配置与数据库必须来自同一个候选快照；恢复失败后旧数据仍可用。该问题本轮没有进行真实设备竞争实验。

### R2-05：物理完整性不等于应用级兼容，原始快照甚至接受非数据库内容

**P1；RawSnapshot 候选/复制路径 E2；Room 兼容校验 E1。**

证据：`RawSnapshotBackupManager.extractZipToWorkDir` 第 410–484 行只在解压后检查 manifest 格式版本和包名；替换方法第 679–727 行直接复制 payload。`RoomDatabaseRestoreManager.validateStagedSqliteDatabase` 第 265–295 行检查 SQLite magic、integrity_check 和 `user_version in 1..26`。

本轮构造合法 manifest、合法 ZIP、`payload/databases/app_database = NOT_A_SQLITE_DATABASE`，直接执行实际 extract 方法及实际替换方法。候选被接受，旧合成文件被替换成非 SQLite 内容，两个方法均未报错。实验没有调用真实 Android 恢复界面，也没有碰用户数据；它证明正常成功路径上缺少应用数据库验证。

Room 分支比 RawSnapshot 更严格，但任意自洽 SQLite 数据库都可以设置 `PRAGMA user_version=26`。物理 integrity_check 为 ok 不证明存在 Room master identity、所需表/索引/列或正确迁移链；范围包含旧版本也不证明应用拥有每个起点的可用迁移。若只有下一次打开正式 Room 才发现不兼容，旧代际回滚副本此时已经清理。

建议在提交前对已知数据库执行应用所有者提供的只读/隔离验证或可回滚迁移验证，检查 Room identity、表结构及实际支持迁移路径；原始快照应有受支持数据清单和完整性描述，区别数据库、配置、普通文件与设备绑定秘密。未知或不受支持数据库应明确拒绝，不能用 SQLite magic 作为通用业务契约。ZIP CRC 校验本身已由 ZIP 读取器提供，不要把本问题误写成“ZIP 没有 CRC”。

验收：合法 ZIP 中的随机文本数据库、自洽错误 schema、过高版本、缺迁移链、损坏 WAL、错误 Room identity，都应在正式数据被替换前拒绝。正常旧备份应完成隔离迁移并验证业务数据。

## 5. 异步任务与持久化

### R2-06：持久化失败仍返回 NewlyAccepted，损坏存储被静默重建

**P1；E2。**

证据：[ExternalChatAsyncJobStore.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatAsyncJobStore.kt) 第 67–85、154–185、204–231 行；[ExternalChatHttpServer.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatHttpServer.kt) 第 244–278 行。

`tryAccept` 先改内存，再调用 `persistLocked()`；后者捕获所有普通 I/O 异常，只写日志，不把失败返回受理方。HTTP 因此继续启动生成并返回 202。`recordResult` 等写入同样无法向调用者报告是否耐久。load 时先置 `loaded=true`，解析损坏 JSON 后只记日志，接着使用空 map 接收新任务并覆盖原文件。

实际复现一：把合成存储父路径设为普通文件，使任何 jobs.json 写入失败；两个新 store 实例都对同 requestId 返回 NewlyAccepted，磁盘从未形成记录。实际复现二：jobs.json 写入 `{BROKEN_JSON`；新受理成功并覆盖损坏原文。实验只对 Android Log 使用宿主测试 stub；文件系统、序列化及产品 store 方法均真实执行。

这会让调用者得到“已接受”的外观，却没有可恢复的受理记录；进程结束后重试可再次消耗模型或工具副作用。日志存在不等于客户端被告知未知状态。损坏重建还破坏了幂等历史和取证材料。

建议受理事务提交成功后才返回 202，写入失败显式失败且不得启动执行；内存变更也应与提交结果一致。读取损坏时进入明确不可受理状态，保留原文件和受控恢复入口。结果保存与回调 outbox 的提交边界应统一。可评估复用现有数据库事务，而不是继续为 JSON 文件添加第二套事务系统。

验收：无空间、父路径异常、rename/fsync 失败、损坏/截断记录、取消和进程终止；客户端只能观察到耐久接受或明确拒绝，不能收到伪 202。不得用 catch 后返回成功或重置为空来消除错误。

### R2-07：历史容量淘汰会删除仍在运行的幂等记录

**P1；E2。**

证据：`ExternalChatAsyncJobStore.pruneLocked` 第 189–201 行及 `MAX_STORED_JOBS=128`。过期和容量裁剪都不区分任务状态；容量裁剪还在插入前执行，瞬时可保留 129 条。

本轮通过真实 store 先受理并标记 req-0 为 running，再受理 req-1 至 req-128，随后重试 req-0，结果为 **NewlyAccepted**。不需要等待 24 小时。队列插入序未随任务更新移动；很早创建但仍活跃的任务最先被淘汰。

旧执行协程仍可能在运行；其完成时 `recordResult` 可能找不到原记录，或把结果写进同名新任务。由此同时出现重复生成、结果丢失或两次执行交叉更新。24 小时 TTL 对长任务/未投递结果也有同类语义问题。

建议分离“活跃受理上限”和“终态历史保留策略”：活跃记录不可因展示历史容量被删除；超过并发/排队容量应拒绝新受理。幂等保留窗口应写入 API 契约，至少覆盖活跃执行和约定重试窗口。长期幂等可使用轻量 tombstone，不能宣称无限期 exactly-once。

验收：边界 127/128/129、持续活跃更新、长任务、未完成回调和时钟跳变；相同请求在承诺窗口内只产生一条执行，状态及结果不会丢失。单独修正 `>` 为 `>=` 不能修复此问题。

### R2-08：server 重建让 job store 出现多个竞争 owner

**P1；存储覆盖 E2，生命周期可达性 E1。**

证据：`ExternalChatHttpServer` 第 49、56、77–91、259 行；[AIForegroundService.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/api/chat/AIForegroundService.kt) 第 850–923 行；store 第 63–65、154–156、207 行。

每个 HTTP server 创建自己的 map、lock 和 store 实例，使用同一 JSON 文件与固定 `.tmp` 路径。切换端口或 LAN 设置会 stop 旧 server 并 new 一个；`stopServer` 只关闭监听，没有取消/移交旧 server 在共享 serviceScope 中启动的生成/回调任务。新实例 load 又把 accepted/running 一律改为 interrupted，尽管旧协程可能仍活着。

本轮用两个真实 store 实例先分别加载空状态，再由 A 受理 req-A、B 受理 req-B；重新加载后 req-A 消失，req-B 存在。这不是单纯文件写入原子性问题：即使每次 rename 都原子，陈旧整库快照仍会覆盖新记录。并发时固定 tmp 还引入额外竞争。

建议让任务仓储和执行调度属于服务/应用生命周期的唯一 owner，HTTP server 仅作为请求适配器。监听端口切换不应重建任务真相源，也不应模拟“进程崩溃恢复”。确需多实例时使用数据库事务与明确执行租约，不能仅加实例内 synchronized。

验收：长任务生成中多次切端口、切 LAN、关闭/重启监听；状态不可假 interrupted，已接受任务不可消失，旧协程不得覆盖新仓储。另行验证真正进程重启的恢复逻辑。

### R2-09：回调重试不是持续 outbox，失败状态没有恢复调度

**P2；E2 + E1。**

证据：store 第 117–151 行；server 第 77–81、245–250、499–558 行。三次尝试失败后状态为 CALLBACK_FAILED；启动恢复仅查询 CALLBACK_PENDING。实际 store 实验确认：完成结果、三次失败、重启后，结果仍存在，但 pendingRedeliveryJobs 为空。

只有客户端再次 POST 相同 requestId 才会触发 FAILED 结果重投；每次重投 attempts 从 1 重新计数。多个重复 POST 还可各自 launch 投递同一结果，没有 compare-and-set/执行租约。另一方面，进程若在对端成功接收后、保存 DELIVERED 前终止，恢复时仍会重投，这是典型至少一次投递边界，不能宣称 exactly-once。

另一个恢复边界：ensureLoadedLocked 把进程终止前的 accepted/running 改成 interrupted，但没有构造该任务的失败 result；pendingRedeliveryJobs 又要求 result 非空。因此这些受理后中断的任务不会仅因服务重启就进入结果回调。状态查询能看到 interrupted 是实际改善，但“可查询状态”和“承诺的结果回调能恢复”仍需分别定义与验收。

建议明确区分临时失败、永久失败、待人工重试；维护 nextAttemptAt、累计尝试、退避上限和投递单飞约束。HTTP 4xx 是否永久失败应按实际状态分类，不能把 429 与不可恢复参数错误统一永久结束。回调携带稳定 deliveryId/requestId，并要求接收端幂等。若产品只承诺三次尽力投递，应文档化，不宣称后台持续恢复。

验收：网络中断超过三次后恢复、429/5xx、重复提交、服务监听重启和“对端已接收但本机未落盘”的崩溃窗口；观察可解释的状态与重复投递语义。

## 6. 工作区与外部边界

### R2-10：DNS 预检结果没有绑定到真正建立的连接

**P1；E1 + E2-M；真实网络利用 V。**

证据：[WorkspaceServerSecurity.kt](../../../apps/android/src/main/java/com/kiyori/feature/chat/webview/workspace/WorkspaceServerSecurity.kt) 第 149–165 行仅返回 `Allowed(uri)`；[LocalWebServer.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt) 第 77–84、830–831、866–876、894–899 行。

校验通过 `InetAddress.getAllByName` 检查一组地址，但丢弃地址集合；OkHttp 随后用自己的 DNS/代理路径按主机名建立连接。两次解析、缓存过期、不同 resolver 或配置代理都可能让实际目标与预检目标不同。逐跳再次调用同样的预检并不能解决每一跳的检查/使用分离。

受控实验对实际 validator 注入公网地址 `8.8.8.8`，获得 Allowed；随后使用独立连接 resolver 将同一合成主机解析到测试用回环 ServerSocket，成功读到 SYNTHETIC 响应。全过程只在本机，未发送公网请求。实验验证“Allowed 没有携带/约束连接地址”；没有证明 Android 系统 DNS 缓存上已实施 DNS rebinding。

利用前提是能让可信工作区请求攻击者控制的域名，并能影响最终解析/代理路由。当前默认回环监听和预览认证缩小了入口，但不能把 SSRF 校验视为已闭合。

建议把地址策略放到实际连接解析/路由层，连接只使用已验证地址；同时保持正确 Host、TLS SNI 和证书校验。对配置的 HTTP/SOCKS 代理必须定义策略执行位置；不能假设本地 DNS 预检约束了远端代理解析。禁止通过取消证书校验或把域名替换成裸 IP 破坏 TLS 来“修复”。地址表也应核对：注释声称拦截 192.0.0.0/24、198.18.0.0/15，但第 183–185 行没有相应分支。

验收：预检公网/连接私网、混合 A/AAAA、连接重试、多地址轮询、重定向和启用项目网络代理的组合；在真实 Android 和选用代理模式上证明最终连接不能到禁用地址。

### R2-11：手工重定向跨源转发敏感头，且允许 HTTPS 降为 HTTP

**P1；E1。**

证据：`LocalWebServer` 第 869–873 行在每一跳重用原 session.headers；第 878–905 行手动跟随重定向。`BLOCKED_PROXY_REQUEST_HEADERS` 第 34–48 行排除了 Cookie 和工作区 token，却没有排除 Authorization、X-API-Key 等调用方凭据。目标 validator 同时接受 http 和 https，没有重定向降级策略。

触发示例：工作区对公网 A API 发请求并显式携带合成 Bearer，A 返回跳转到不同公网 B；新循环再次从原请求附加 Authorization，B 收到给 A 的凭据。A 本身正常但被控制的跳转、开放重定向或配置误用都可能触发。若下一跳为 HTTP，凭据还可经过明文链路。这里泄露的是调用者显式传入的认证头，**不是已经被移除的全局浏览器 Cookie**。

建议用 scheme/host/effective-port 的 origin 比较决定头部能否继承；跨源删除敏感认证与站点私有头，默认拒绝有凭据请求的 HTTPS→HTTP。仅维护一个越来越长的 denylist 不充分，可优先保留允许的业务头，再明确授权敏感头的目标 origin。307/308 保留请求体也需考虑其中凭据/业务数据跨源发送的授权。

验收：两个隔离测试 origin，覆盖同源跳转、跨主机、跨端口、降级、301/302/303/307/308、循环及超限；B 不得收到 A 的认证头。普通同源兼容行为需保留。

### R2-12：HttpOnly 租约 Cookie 不是端口隔离能力

**P2；E1 + E2-M；具体 WebView 组合 V。**

证据：`LocalWebServer` 第 466–496 行接受 cookieToken，并设置 `__kiyori_ws_lease=...; HttpOnly; SameSite=Strict; Path=/`。lease 持有者得到完整工作区读取和代理能力。

Cookie 的作用域按 host/path 等规则匹配，**不按端口隔离**。本轮 Java CookieManager 机制实验把同形 Cookie 存在 `127.0.0.1:18093`，随后对 `127.0.0.1:19999` 生成请求头，仍包含合成租约。RFC 6265 明确说明同一 host 各端口共享 Cookie。[RFC 6265，Cookie 作用域与弱机密性](https://www.rfc-editor.org/rfc/rfc6265#section-8.5)。

若预览 WebView 向同 host 的另一个本地服务发送符合浏览器 Cookie 规则的请求，该服务可直接从 HTTP 请求头读到 lease；HttpOnly 只限制脚本读取，不能阻止服务端收取 Cookie。SameSite 不建立同主机不同端口的隔离。利用依赖诱导此类请求/导航、存在另一个接收服务等前提，不是“任意外部 App 已自动获得 token”。

同 host 同 port 的工作区切换还应验证：旧文档、并行预览、后台视图和浏览器历史是否能继承新 Cookie。当前 Compose 对 workspacePath/env 使用 key 并销毁旧视图，是已有防护，不能忽略它而宣称旧页面必然存活；多窗口/在途窗口仍需现场证据。

建议不要把共享 host 的 Cookie 作为端口私有的授权能力。评估由宿主持有文档租约、仅为受控子资源附加租约的拦截方案，或独立可信资源 origin；所有请求都要绑定预期 workspace/lease，不能动态把“当前服务器 token”赋给未知旧文档。选型需考虑 WebView 子资源、导航和虚拟工作区兼容性，不宜直接换成到处可泄露的 URL token。

验收：同 host 不同端口服务、双预览、工作区切换、历史返回、并行请求及浏览器进程恢复；证明其他服务收不到授权能力，旧文档不能自动继承新租约。

### R2-13：归档预算只覆盖部分入口，流式 ZIP 未知长度跳过压缩比

**P1；E1 + E2。**

证据：[ArchiveExtractionBudget.kt](../../../apps/android/src/main/java/com/kiyori/platform/storage/ArchiveExtractionBudget.kt) 第 33–56 行只在 compressedSize>0 时检查比例；[SkillManager.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/skill/SkillManager.kt) 第 491–526 行在读取 entry 正文前捕获 compressedSize；Room restore 第 219–236、298–313 行相同；RawSnapshot 第 293–295、410–466 行没有此预算。

常见的带 data descriptor 的流式 ZIP，在读取正文前 `ZipEntry.compressedSize=-1`，entry 读取结束后才有真实值。实际探针使用 Java ZipOutputStream 生成 2 MiB 零字节 entry，真实压缩比超过 100；按产品同形调用捕获 -1 后传入实际 budget，整个文件被接受，没有比例拒绝。**单文件/总字节上限仍有效，不能把这个局部缺口说成 Skill 路径无限解压。** MCP 使用 ZipFile 中央目录，已知压缩长度的路径不受这个特定缺陷影响。

更完整的资源缺口在 RawSnapshot：导入先无界复制输入到 cache，然后所有 payload 文件无单项、总量、数量或剩余空间预算。Room 路径的未知 entry 通过 `closeEntry()` 跳过时，解压消耗也不进入 onBytesWritten。仅“加了 budget 类”不能覆盖这些消费者。

建议为每个入口定义压缩输入、条目数、实际解压字节、单文件、全局磁盘和时间/取消预算；未知长度不能自动信任。可在受限缓存后使用中央目录，或按实际压缩流字节计量；至少在 entry 结束时补验真实比例，同时保留实时字节硬上限。跳过条目也要考虑解压 CPU，避免为忽略内容执行无界排空。

验收：中央目录 ZIP、data descriptor、ZIP64、未知 entry、目录洪泛、重复名、极高比例、截断流、超大压缩输入和低磁盘空间；失败时输出 staging 可清理、正式数据不变。阈值需按备份/插件实际数据规模分别设计，不能统一用 64 MiB 误伤正常数据库。

### R2-14：FileProvider guard 不是统一授权边界，保护名单与目录所有者不一致

**P2；E1。**

证据：[FileProviderShareGuard.kt](../../../apps/android/src/main/java/com/kiyori/platform/storage/FileProviderShareGuard.kt) 第 15–30、48–70 行；[StandardFileSystemTools.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardFileSystemTools.kt) 第 4098–4154、4220–4282 行；[PathValidator.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/builtin/PathValidator.kt) 第 8–30 行；[file_paths.xml](../../../apps/android/src/main/res/xml/file_paths.xml) 第 4–10 行。

两个文件 UI 使用 guarded URI，但 openFile/shareFile 工具仍直接 `FileProvider.getUriForFile`，随后授予 READ_URI_PERMISSION。PathValidator 只检查非空与绝对路径，不拦 app files 内 DataStore。provider 的 files-path 覆盖整个 files 目录，因此例如 files/datastore 下的内部配置仍可被这类入口授权。

另一个错位：guard 阻止 files/conversation_audit，而 [KiyoriPaths.kt](../../../apps/android/src/main/java/com/kiyori/platform/storage/KiyoriPaths.kt) 第 45、105、192–198 行的实际私有审计路径位于 `files/Kiyori/conversation-audit/v1`。仅写字符串黑名单容易与状态所有者漂移。审计 payload 本身可能加密，不能由路径可共享直接推导明文聊天已泄露。

触发需要执行工具/用户打开分享并实际发出 URI 授权；FileProvider 非 exported 本身仍是防护。本轮没有将其描述成无授权跨 App 任意读文件。databases/no_backup 不在 files-path 内，也不能泛称所有内部目录都通过此 provider 暴露。

建议共享只允许明确导出区和用户选择的普通文件；统一 URI/授权服务并检查所有直接 FileProvider 调用。私有目录规则引用 KiyoriPaths 所有者或统一分类，避免复制路径名字。必要时把私有数据与可共享目录分离，缩小 XML 根范围。

验收：文件 UI、系统打开、工具分享、附件、脚本 UI 等所有授权入口；覆盖 canonical path、符号链接及真正 files/datastore、Kiyori/conversation-audit 目录。普通导出文件和 APK 安装仍应可用。

## 7. 聊天身份、前端状态与协议

### R2-15：冻结 turnId 的取消 API 没有解决提交身份仍靠猜的问题

**P1；E1；实际并发时序 V。**

证据：`WebChatHttpBridge.handleStream` 第 1205–1207、1243–1268、1328–1348、1393–1397 行；[MessageProcessingDelegate.kt](../../../apps/android/src/main/java/com/kiyori/platform/services/core/MessageProcessingDelegate.kt) 第 993–1013 行；[MessageCoordinationDelegate.kt](../../../apps/android/src/main/java/com/kiyori/platform/services/core/MessageCoordinationDelegate.kt) 第 749–776 行。

HTTP 层先读 preflightStream/preflightTurnId，再调用返回 Unit 的 sendUserMessage，随后轮询“不同于旧 stream 的当前 stream”，最后读取当前 activeTurnId 作为本请求绑定身份。这个接口没有返回 Accepted/Busy 或提交 receipt。底层忙时只写日志并 return，也不把拒绝传回 HTTP。

可达时序：两个 HTTP 请求 A/B 同聊天，在真正 responseStream 发布前都读取相同 preflight；A 被接受并开始执行；B 触发底层 busy return；随后二者都观察到 A 的新流和 turnId。B 可能把 A 的输出当作自己响应，且 B 断开时用“正确的 A turnId”取消 A。另一个窗口是读 stream 与读 activeTurnId 之间切换回合，得到不同代际的二元组。最终结果还从 chatId 查询最新 assistant，而不是本次 receipt。

新的 expectedTurnId 检查确实能防止“拿着旧 turnId 直接取消新 turn”的那类错误，问题在于当前 HTTP 层可能一开始就拿错身份。不要删掉已有检查，也不要通过延长轮询时间解决身份问题。

建议在唯一回合 owner 中原子受理，返回稳定的 `submissionId/chatId/turnId/stream` 或明确 Busy/Rejected；HTTP 只消费自己 receipt 的状态、输出和终态。取消也引用同一 receipt。请求输入冻结、执行身份、终态查询必须形成一条链，不能靠全局“当前值发生变化”关联。

验收：两个请求同时发同一聊天、压缩/摘要等待、busy 拒绝、流尚未发布就断开、旧流关闭、新回合开始、终态取消息；B 绝不读取/取消 A。建议用可控调度器和 barrier 测试，不只靠手工快速点击。

### R2-16：loadNewerMessages 漏了代际和令牌守卫，旧分页混入新会话

**P2；E2。**

证据：[ChatViewModel.ts](../../../apps/web-chat/src/ui/features/chat/viewmodel/ChatViewModel.ts) 第 979–1002 行；对比同文件第 951–975 行的 loadOlderMessages。后者检查 token/chatId/pageGen，前者 await 之后直接 setMessages，并在 catch 中不带 expectedToken 调用 handleApiFailure。

本轮从当前 TypeScript 文件提取实际 loadNewerMessages 函数，移除类型后执行。A 发起请求，显示状态先切到 B，再让 A 的旧 Promise 返回；最终可见 ID 为 `[B-current, A-late]`。没有重写分页算法；只是用可控 Promise 和 state setter 替代 React/网络现场。

相同漏点使旧令牌请求的 401 可能清除新令牌。选择器同步、上传回写和部分操作也没有统一请求上下文；不能只修 bootstrap/conversation 后就宣称全链路无旧请求污染。发送 finally 仍无代际校验地清 busy/streaming 和 streamAbortRef，新旧任务交错应纳入检查，但本轮未把所有这些附加分支宣称已现场复现。

建议给所有可变状态异步入口使用统一 request context（tokenGeneration、chatId、operationGeneration），成功、失败、finally 都校验；分页前后两个方向使用独立或明确定义的代际。Abort 用于资源释放，状态守卫用于正确性，二者不能相互替代。

验收：A→B→A、令牌轮换、前后分页并发、旧 401、上传晚返回、旧流 finally 在新流启动后到达；状态不得跨上下文写入，错误不得注销新会话。

### R2-17：SSE 缓冲上限取决于网络分块，终态仍不结束读取

**P2；E2。**

证据：[chatApi.ts](../../../apps/web-chat/src/ui/features/chat/util/chatApi.ts) 第 37、414–475 行。每次 decoder 输出后先检查 `buffer.length + chunkText.length > 2 MiB`，然后才解析其中可能包含的多个完整事件；收到 assistant_done/error 只设布尔值，reader 继续读到 EOF。

实际运行当前 streamMessage：同一份 2,400,290 字节合法 SSE，包含六个各约 400 KB 的完整 delta 和一个 done。作为一个 ReadableStream chunk 输入时，零事件派发即报 StreamInterruptedError；拆为 8 KiB chunks 则 7 事件成功。协议行为不应由传输分块决定。另一个实验发送完整 done 但暂不关闭流，40ms 后 Promise 仍等待 EOF；关闭后才 resolve。40ms 只是确定性时序窗口，不是实际延迟性能指标。

此外服务端最终 message 可以超过单事件 2 MiB 限制，而协议没有协商/拒绝契约；TextDecoder 使用 fatal:false 会替换非法 UTF-8。当前已能正确拒绝无终态 EOF和未闭合尾帧，应保留这两个修复。

建议按完整帧逐步消费并只限制尚未完成的单事件缓冲；定义最大事件/总响应预算并与服务端最终快照一致。终态若即表示结束，应取消 reader 并结束 Promise；若协议要求等连接关闭，则必须定义终态后超时/额外事件规则。遇协议错误或主动终止应 cancel，而不只是 releaseLock。UTF-8 错误策略也应明确。

验收：任意字节边界、UTF-8 跨块、多个事件合块、CRLF、超大单事件、合法大累计响应、终态后不断流、无终态 EOF、残缺尾帧和异常后资源取消。避免只用三组短 ASCII 样例代表完整状态机验证。

## 8. 配置、工作流与诊断

### R2-18：损坏模型配置仍以默认值展示，阻写异常和修复入口未闭环

**P2；E1。**

证据：[ModelConfigManager.kt](../../../apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt) 第 171、178–219、236–249 行。readConfig 解析失败仍返回 fresh/default ModelConfigData；updateConfigInternal 会抛 CorruptedModelConfigException；新增 corruptedConfigIdsFlow 和 resetCorruptedConfig 只在定义文件出现，没有 UI 消费者。

拒绝覆盖原始 JSON 是正确修复，解决了第一轮最危险的数据被默认值覆盖的问题。但用户读取时仍看到默认配置，无法区分“真的未配置”和“持久记录损坏”；尝试编辑则失败，没有同一闭环的诊断、备份原文、修复/重置入口。相关调用者是否统一处理新异常，也不能由定义了异常类推导已经完成；本轮没有制造用户真实损坏记录或声称已观察进程崩溃。

建议把配置读取结果建模为 Ready/Missing/Corrupted，而不是靠另一个没有消费者的旁路 Flow 隐藏错误；在模型选择/编辑入口明确显示不可用原因，提供原文保留后的显式修复或重置操作。新异常必须在 UI/工具/API 边界转成可诊断结果，避免协程未处理失败。重置须遵循既有授权和用户数据保留契约。

验收：损坏默认配置、普通配置、字段版本不兼容、局部更新和显式重置；原文不被静默覆盖，用户能看到正确状态并完成恢复，调用方不出现未处理异常。

### R2-19：未认证工作流请求可以预占去重 ID

**P2；E1。**

证据：[WorkflowRepository.kt](../../../apps/android/src/main/java/com/kiyori/data/repository/WorkflowRepository.kt) 第 677–705 行在判断是否匹配已授权节点之前调用 workflowTriggerDedup.tryRecord；节点/global token 的最终准入在第 712 行之后。全局 workflow limiter 也在第 686 行、最终授权之前消耗。

外部 Intent 集成开启时，无 token/错误 token 的请求虽然不会执行工作流，却仍可把 `action:triggerId` 写入去重表。若攻击者知道/猜到合法 trigger_id，后续合法请求会因重复被丢弃。持续发送非法请求还能占用合法请求共用的时间窗预算。入口默认关闭是实际防护，不能省略此前提。

建议先以无副作用方式识别候选触发器和认证主体，再在成功认证后为该主体/工作流消费业务去重与执行额度。入口级防滥用可另有低成本拒绝预算，但不能与已认证执行预算共享不可区分状态。trigger_id 的命名空间应包括认证主体或目标工作流，避免不同节点之间互相占用。

验收：错误 token 先发同 action/trigger_id，再发正确 token；正确请求仍可执行一次。多个节点 token、不同工作流相同 ID、内部 nonce 与外部请求、非法洪泛后的合法请求都应覆盖。

### R2-20：JSON 正则脱敏遇到转义引号会漏出秘密尾部

**P2；E2。**

证据：[KiyoriLogRedactor.kt](../../../apps/android/src/main/java/com/kiyori/platform/logging/KiyoriLogRedactor.kt) 第 23–26、44–47 行。JSON_SECRET_REGEX 用 `[^\"]+` 识别 JSON 字符串内容，不能区分转义引号和字符串终止。

实际调用 redact，输入为合成 `{"api_key":"SYNTHETIC_HEAD\"SYNTHETIC_SECRET_TAIL"}`；输出仍包含 SYNTHETIC_SECRET_TAIL。常见 provider key 模式可能碰巧再次被替换，但普通自定义密钥不受该模式保护，不能依赖 key 恰好以 sk- 开头。

建议在结构化日志边界按字段过滤，尽量不要先把整个含密钥对象序列化再做正则。对必须接收混合文本的入口，字符串识别应正确处理 JSON escape、转义反斜杠和多段敏感值；保留长度/类型等诊断信息，删除值本身。不要为了测试通过把所有日志内容整体清空。

验收：转义引号、反斜杠、Unicode、多个敏感字段、query/Authorization/header、异常及堆栈路径；既断言秘密不出现，也断言必要的非敏感诊断仍在。

## 9. 资源配额、虚拟工作区与下载

### R2-21：上传配额没有原子预留，检查不能限制在途资源

**P2；E1。**

证据：`WebChatHttpBridge.handleUpload` 第 1072–1084、1105–1136 行。代码先计算已完成 uploads map 的大小/字节，parseBody 后再次检查，然后复制并写入 map。ConcurrentHashMap 仅保证单次操作线程安全，不让“sum → check → copy → put”成为事务。

多个认证请求可同时看到同一个剩余容量，分别通过检查；parseBody 的临时文件也不计入 map。在请求完成前关闭/重建 HTTP server 时，新 bridge 的 map 为空，而旧缓存上传文件仍可能在磁盘，配额真相源再次与实际占用分离。异常发生在 storedFile 复制后、登记前，也没有以该目标文件为对象的完整失败清理。

需要认证令牌和并发上传条件；单请求已有 26 MiB 请求/25 MiB 文件限制，不应描述为任何未认证者都可无限上传。问题是总量和数量承诺在并发、失败和重启时不能成立。

建议在解析前原子预留请求预算，计入 active bytes/count；在 finally 释放预留或原子转换为持久对象占用。存储 owner 应能在监听重启后识别既有缓存和过期对象；必要时复用一个进程级 upload store。计费需覆盖临时/正式副本峰值，并按真实可用空间拒绝。

验收：在仅剩一个上传名额/少量字节时并发两个请求；超额者必须在写大量数据之前被拒绝。覆盖断流、复制异常、登记前失败、服务监听重启和过期清理。

### R2-22：虚拟工作区仍全量读取 Base64，HEAD 未节省读取成本

**P2；E1。**

证据：`LocalWebServer.serveWorkspaceFileViaTool` 第 521–558 行先执行 read_file_binary 得到完整 Base64 并解码为 bytes；第 560–569 行才检查 HEAD。与本地磁盘流式路径不同，SAF/repo/Linux 等非空 environment 仍走此分支。

一次大文件请求会同时持有工具结果字符串、Base64 字符串及解码 byte[] 等数据；HEAD 也执行完整底层文件读取和解码。HTML 注入的 MAX_HTML_INJECT_BYTES 判断位于全量读取之后，不能作为文件内存预算。攻击前提是拥有工作区租约并请求该环境中的大文件；常规视频/大资源也会触发，没有必要把它包装成攻击才视为缺陷。

建议让虚拟文件系统提供 metadata/stat、范围读取或有界流，并在任何读取前按文件信息、请求方法和预算分流。HEAD 只取元数据；Range 到底能否由后端支持应明确返回，不通过全量读完再切片伪装节省资源。不同环境使用同一产品语义，但不能强行套用本地 FileInputStream。

验收：本地、SAF/repo、Linux 分别测试 HEAD、Range、大文件与取消；HEAD 不读取正文，大文件峰值内存不随文件大小线性增长，超限明确报错。需要真实 backend/设备测量，此轮未执行。

### R2-23：浏览器下载跨站继承捕获的 Cookie，最终 URL 还重新附加原始认证头

**P1；实际 transport 方法 E2，浏览器到下载器调用链 E1。**

证据：[BrowserDownloadSupport.kt](../../../apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadSupport.kt) 第 3274–3294、3366–3391 行从当前浏览器 profile 为原始 URL 捕获 Cookie；第 876 行将 headers 冻结进任务；第 1948、2009、2022、2083、2100 行把探测的 finalUrl 与原任务 headers 组合用于真正下载。[BrowserDownloadTransport.kt](../../../apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadTransport.kt) 第 130–131 行自动跟随重定向，第 546–576 行只移除 Range/If-Range/Accept-Encoding，没有将凭据绑定到原始目标。

本轮直接调用当前 transport，使用两个本机 HTTP origin：A 为 `127.0.0.1:<portA>`，B 为 `localhost:<portB>`，A 返回 302 到 B。给 A 的合成 `Cookie: hostOnly=SYNTHETIC_COOKIE` 和 `X-Api-Key: SYNTHETIC_KEY` 均被 B 收到。随后按 manager 的真实模式，把 probe.finalUrl 与原 headers 再次传给实际下载方法；B 又收到 `Authorization: Bearer SYNTHETIC_AUTH`。只使用临时服务与合成值，测试结束关闭全部 socket。

两个窗口必须同时修：自动重定向对显式 Cookie/私有头的传播，以及后续把原始认证头重新附给 finalUrl。即使 HTTP 库在一次自动跳转时删除 Authorization，也不能保护第二次由应用重新构造的请求。这不同于 R2-11 的工作区代理问题：本路径主动取得了浏览器站点 Cookie，不能以“工作区已不读 CookieManager”关闭下载问题。

触发前提是用户/工具启动含凭据的下载，原站返回跨站跳转，或源 URL/媒体清单把资源引到其他 origin；接收方必须能够接收该请求。没有证据证明所有下载会泄漏，也没有在真实网站上验证账号接管。Bilibili companion 双流专用入口会明确拒绝 Cookie/Authorization，这是已有防护，但普通浏览器下载不受该专用检查覆盖。

建议把请求头与其获授权的 origin/profile 一起保存为请求身份。每一跳重新判断可转发字段，跨站不得继承原站 Cookie、Authorization 或私有认证头；需要目标站登录态时由所属 profile 为目标 URL 重新取其合法 Cookie，不能跨 profile 借用。probe 返回值还需携带安全的后续请求身份，不能只有 finalUrl。HLS/DASH 的 playlist、key、map、segment、音频和字幕 URL 都需要相同规则；检查各子资源消费者后再关闭该项。不要用完全取消重定向或删除所有 Referer 来破坏正常 CDN 场景。

验收：原站登录 Cookie、普通自定义认证头、同站跳转、跨 host/port、HTTPS 降级、探测后实际下载、暂停续传、HLS 子资源跨域；以两个隔离 origin 记录实际收到的头。原站认证只到达原授权站点，目标站认证来自目标站，普通无凭据 CDN 下载仍正常。真实 WebView profile、HTTPS 和系统 DownloadManager 分支另行验收。

### R2-24：取消标记不能中断正在阻塞的下载读取

**P2；阻塞正文读取 E2，暂停/删除/运行时停止影响 E1；Android 时延 V。**

证据：`BrowserDownloadSupport.pauseTask/cancelTask` 第 1710–1734 行只设置 stopAction 并 cancel Job；第 1945 行的 transport 只在 use 退出时关闭；第 2075–2107 行将取消投影为轮询函数。`BrowserDownloadTransport` 第 354–355、411、483 行执行同步网络调用；第 516–519 行在 `input.read` 之前检查取消；第 579–628 行重试循环没有取消参数，退避使用 Thread.sleep。`close()` 的 cancelAll 在第 348–351 行有效，但当前控制路径没有在取消当时调用它。

实际探针让本机服务器先返回合法响应头，再用 latch 挂起正文。客户端第一次取消轮询返回 false 并进入 read 后设置取消标记；200ms 检查时下载尚未退出。放开正文后，下一次轮询才抛取消并完成清理。200ms 只证明“取消不能主动唤醒 read”，不是手机上已测得的最大延迟。代码 readTimeout 为 90s，probe 及 IOException 重试还可能跨多次等待，因此不能承诺点击取消后马上释放网络与任务槽位。

影响包括暂停按钮迟迟不进入终态、delete 的 job.join 等待、网络政策切换后旧下载仍暂时占用资源，以及后台停止响应迟缓。已有读循环检查、失败回滚、长度校验和 transport.close 均有价值；不能把它们删掉或把停止状态提前伪造为“资源已释放”。

建议由每个任务唯一 transport/Call 注册表持有在途请求，将协程取消或显式停止绑定到这些 Call 的 cancel，并在重试前和退避中响应取消。同步 API 可通过可取消桥接或经过验证的中断方案接入，必须证明能唤醒 OkHttp 阻塞读。取消只针对该任务，不能对共用其他任务的 client 执行全局 cancelAll。定义“收到停止请求”“网络已停止”“暂存状态已发布”三个可观察阶段，终态在资源与状态完成交接后发布。

验收：DNS/连接、TLS、响应头等待、正文停滞、重试退避、HLS 多分片及合并阶段分别取消；不再发送新的重试、不影响其他下载，所有 Call/线程/任务槽位有界释放，续传数据与进度保持一致。具体停止延迟目标由目标设备和网络基线确定，并记录 p95/p99。

## 10. 实验、命令与证据索引

### 10.1 本地实验位置与约束

本机目录：`work/audits/enterprise_round2/`，被 `/work/` 忽略，不属于默认提交文件。以下是可恢复实验材料，交给另一台机器时不能只发送报告后假定这些文件也存在；报告已内嵌关键输入、算法、结果与源码定位。

| 文件 | 用途 |
| --- | --- |
| src/Round2RegressionProbeTest.kt | 13 项产品方法/机制负面探针 |
| src/Round2DownloadProbeTest.kt | 2 项真实下载 transport 的回环负面探针 |
| audit.init.gradle | 将 ignored Kotlin 探针接入本地 test source set；Android Log 使用默认 stub，未改产品源码 |
| jvm-verification.log | 最后一轮 32 项 JVM 检查构建日志 |
| resumed-jvm.log | 恢复后 54 项 JVM 检查日志，包括下载既有测试与新增探针 |
| sqlite_probe.py | 临时 WAL 数据库、事务内外 checkpoint 对照 |
| web-probe.mjs | 直接执行当前 streamMessage 和提取的 loadNewerMessages |
| web-probe.jsonl | 三项前端复现结果 |
| web-probe.stderr | Node stripTypeScriptTypes 实验 API 提示；不是产品错误 |

首次 Gradle 探针接线把 Kotlin 目录加到了 Java source set，导致 no tests found；随后按 AGP Kotlin source set 接线修正。该首次失败没有计入“通过”；最后的 XML 确认实际运行了探针。报告不隐藏接线失败，也不把它列为产品问题。

### 10.2 最终 JVM 检查结果

```text
WorkspaceServerSecurityTest       4 tests, 0 failures, 0 errors, 0 skipped
EnterpriseSecurityHardeningTest   9 tests, 0 failures, 0 errors, 0 skipped
ExternalChatRequestBodyReaderTest 6 tests, 0 failures, 0 errors, 0 skipped
Round2RegressionProbeTest        13 tests, 0 failures, 0 errors, 0 skipped
BrowserDownloadTransportTest     20 tests, 0 failures, 0 errors, 0 skipped
Round2DownloadProbeTest           2 tests, 0 failures, 0 errors, 0 skipped
TOTAL                           54 tests, 0 failures, 0 errors, 0 skipped
BUILD SUCCESSFUL in 1m 20s
345 actionable tasks: 15 executed, 330 up-to-date
```

中断前已执行前四组共 32 项；恢复后顺序执行六组共 54 项，检查了每组实际 XML，均未跳过。15 项探针输出如下。true/false 表达被验证的缺陷事实，不是安全验收结果。

```text
R2_BACKUP_CLOSED_FD=java.io.SyncFailedException: sync failed
R2_RESTORE_CLOSED_FD=java.io.SyncFailedException: sync failed
R2_ROLLBACK_OLD_DB_SURVIVES=false
R2_RAW_INVALID_DATABASE_PLACED=true
R2_FAILED_PERSIST_ACCEPTED_TWICE=true
R2_CORRUPT_STORE_OVERWRITTEN=true
R2_ACTIVE_REQUEST_ACCEPTED_TWICE=true
R2_CROSS_INSTANCE_ACCEPTED_JOB_LOST=true
R2_FAILED_CALLBACK_NOT_SCHEDULED=true
R2_PREFLIGHT_PUBLIC_CONNECTION_LOOPBACK=true
R2_COOKIE_SENT_TO_OTHER_PORT=true
R2_OVER_RATIO_ZIP_ACCEPTED=2097152
R2_ESCAPED_SECRET_TAIL_VISIBLE=true
R2_DOWNLOAD_CROSS_HOST_COOKIE=true
R2_DOWNLOAD_FINAL_URL_ORIGINAL_AUTH=true
R2_DOWNLOAD_CANCEL_WAITING_FOR_READ=true
```

原有 19 项整改测试及 20 项下载 transport 测试全部通过，同时仍能复现上述问题，说明现有测试的覆盖范围不足；不能由此推论所有既有测试无价值。中断前 JVM 探针编译出现一条审计探针自身的 nullable parentFile 访问警告；不属于产品诊断，本轮不为此改产品编译规则。

### 10.3 前端与 SQLite 结果

```json
{"probe":"SSE_CHUNK_BOUNDARY","byteLength":2400290,"coalesced":{"ok":false,"count":0,"error":"StreamInterruptedError"},"fragmented":{"ok":true,"count":7}}
{"probe":"SSE_TERMINAL_WITHOUT_EOF","afterTerminal":"still_waiting_for_EOF"}
{"probe":"NEWER_PAGE_STALE_WRITE","visibleMessageIds":["B-current","A-late"]}
{"sqlite_version":"3.53.4","outside_transaction":[[0,0,0]],"inside_write_transaction":"database table is locked"}
```

前端探针使用 Node 的类型移除功能执行当前文件，没有启动浏览器或仿造 React 渲染验收。DNS 探针在临时回环 ServerSocket 上运行并主动关闭，没有持续后台服务或公网连接。

### 10.4 可重跑命令

以下命令以 Windows 仓库根目录为起点，使用本轮实际入口；只有本机 ignored 实验材料存在时，探针命令才可直接运行。

```powershell
.\.venv\Scripts\python.exe -B work/audits/enterprise_round2/sqlite_probe.py
node work/audits/enterprise_round2/web-probe.mjs
.\gradlew.bat :app:testDebugUnitTest --tests com.kiyori.integration.http.Round2RegressionProbeTest --tests com.kiyori.integration.http.EnterpriseSecurityHardeningTest --tests com.kiyori.integration.http.ExternalChatRequestBodyReaderTest --tests com.kiyori.feature.chat.webview.workspace.WorkspaceServerSecurityTest --init-script work/audits/enterprise_round2/audit.init.gradle --no-daemon --console=plain
.\gradlew.bat :app:testDebugUnitTest --tests com.kiyori.runtime.browser.browser.Round2DownloadProbeTest --tests com.kiyori.runtime.browser.browser.BrowserDownloadTransportTest --init-script work/audits/enterprise_round2/audit.init.gradle --no-daemon --console=plain
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
```

WebChat 类型检查在 `apps/web-chat` 下运行 `npm run typecheck`，结果 PASS。本轮没有为复审执行 sync:android-assets，也没有主动升级依赖。

## 11. 企业级整改设计与实施顺序

### 11.1 第一批：先恢复可用的数据保护能力

先完成 R2-01、R2-02、R2-03、R2-05。它们共同决定“用户是否能备份、恢复以及失败时是否仍有旧数据”。修改流生命周期后立即做实际往返，不能只跑 swap 协调器测试；回滚失败保留副本和隔离候选兼容校验必须一起进入恢复验收。

R2-04 涉及数据 owner 协调，建议独立设计变更，明确恢复窗口与所有数据仓储的关闭/打开责任。不要同时重构全部数据库层，也不要继续在 UI 弹窗上叠加“必须重启”来代表 writer 已停。

### 11.2 第二批：形成唯一任务仓储与可解释的交付语义

将 R2-06、R2-07、R2-08 作为一个根因组处理：唯一持久化 owner、事务受理、活跃任务不可被历史淘汰、HTTP 监听与任务执行解耦。R2-09 在此基础上完成 outbox；避免在旧 JSON store 之外再建一套并行“幂等缓存”。

建议的受理顺序是：验证输入/授权 → 在唯一仓储事务中判重和容量检查 → 耐久记录 Accepted → 调度一次执行 → 保存结果和待投递状态 → 交付/查询。状态更新需包含执行代际或版本条件，防止旧协程写进新任务。幂等窗口、任务过期、取消与回调重复都应写入 API 契约。

### 11.3 第三批：闭合实际连接与文档授权边界

R2-10、R2-11 属于实际出站连接策略；R2-12 属于预览能力的作用域，不能混为一个“再加 token 检查”的补丁。应分别明确公网/私网目标政策、代理模式、跨源凭据继承和 WebView 文档租约。R2-14 需要统一共享授权入口与目录所有权。

不要通过禁用所有网络功能、取消 TLS 校验、关闭全部外部入口或把任意错误回退成成功来缩小测试范围。任何确有必要的产品限制调整，应有明确说明和兼容设计。

### 11.4 第四批：回合 receipt 与前端请求上下文

R2-15 的正确接口应由回合 owner 返回受理身份；R2-16 的正确边界应覆盖所有异步写状态路径；R2-17 需要可执行协议状态机。三者应共享稳定的 request/submission/turn 身份，但不引入第二个“当前回合”状态源。

改动后先验证双请求和旧结果晚到，再测普通成功流。错误、取消、busy、客户端断连和服务端生成完成是不同状态，不能一律转成“发送成功”或“请重试”。

### 11.5 第五批：资源预算、配置恢复与诊断完善

R2-13、R2-21、R2-22 用真实存储与 in-flight 预留形成预算，不只在操作完成后计数；R2-18 让错误状态进入用户可完成的恢复流程；R2-19 让授权在状态副作用之前生效；R2-20 将脱敏前移到结构化日志边界。

配套优化建议如下，属于后续设计目标，不是本轮已实现能力：

| 方向 | 建议 | 可量化结果 |
| --- | --- | --- |
| 大任务持久化成本 | 评估每次全量重写 128 条含完整响应的 JSON 的放大；按事务增量写任务与 outbox | 接受/状态更新 p95、每任务写入字节、fsync 次数 |
| 流式渲染 | 对长纯文本、代码、工具/XML 分别 profile；记录解析与 React 提交次数 | 10k/100k/1M 字符时 CPU、峰值内存、首字/滚动延迟 |
| 恢复运营能力 | 恢复前空间估算、阶段状态、未完成事务恢复与数据代际展示 | 失败点后的恢复时间、旧数据可找回率 |
| 观测质量 | 用 requestId/turnId/generation 关联故障，记录状态转换与耗时 | 不含秘密的完整关联链；可区分拒绝、未知提交、已提交未投递 |
| 维护成本 | 权限、路径、预算和状态归属引用唯一所有者 | 新增入口无需复制黑名单；测试覆盖实际消费者 |

不在没有测量时承诺全链路 O(1)、零内存增长、100% 恢复或 exactly-once。企业级目标应变成可测契约，而不是扩大状态缓存数量或增加更多 catch。

### 11.6 下载问题与实施依赖

R2-23 应与第三批网络授权同时设计，但下载使用自己的 owner 和 transport，不应把两套运行时强行合并。抽取共享的纯 origin/头部策略是候选；真实 Cookie 查询与 profile 生命周期仍归浏览器，任务调度与 Call 取消仍归下载器。R2-24 可与资源预算批次并行安排在计划中，但本轮没有委派并行实施。

存在实际取舍的决策应先写清契约：

| 决策 | 候选及主要代价 | 本轮建议与决定条件 |
| --- | --- | --- |
| 任务仓储 | JSON：迁移小但需自己实现事务/损坏恢复/并发；复用数据库：需 schema 与迁移但已有事务能力 | 优先评估现有数据库事务；先证明耐久接受、唯一 owner 和 outbox 能在同一提交中成立 |
| 恢复执行窗口 | 存活进程维护模式：用户流程短但须暂停所有 owner；启动早期恢复：更容易隔离但需可恢复启动协议 | 按能否证明全 owner 静默选择；不能以点击恢复后弹重启框代替隔离 |
| 工作区租约 | Cookie：子资源兼容好但共享 host 边界不足；宿主拦截/隔离 origin：需处理导航、虚拟后端与多窗口 | 先做最小真实 WebView 原型和威胁模型，证明文档身份不自动继承后再替换 |
| 出站访问策略 | 名称预检：简单但不能约束连接；连接层策略：可约束实际地址但须处理代理/DNS/TLS | 策略下沉到实际连接路径；保留 Host、SNI、证书验证，不用裸 IP 绕过 TLS |
| 流终态 | done 即结束：及时且易取消；done 后等 EOF：可检查尾部但需明确连接关闭/超时契约 | 由协议 owner 选择并同步服务端；客户端不应无限等 EOF，也不应默默接受不允许的尾部事件 |

建议的恢复阶段见下图；这是待实现设计，当前代码没有完整事务日志：

```mermaid
flowchart TD
    A[接收候选到有界暂存区] --> B[校验格式、业务结构与迁移路径]
    B --> C[进入维护窗口并排空数据 owner]
    C --> D[记录恢复阶段及新旧代际位置]
    D --> E[切换文件并确认耐久状态]
    E --> F[隔离重开并验证业务数据]
    F --> G[完成提交后清理旧代际]
    D --> H[失败或进程终止]
    E --> H
    F --> H
    H --> I[保留旧代际和阶段记录]
    I --> J[下次打开 owner 前继续恢复或回滚]
```

文件 rename 的原子性不自动覆盖多文件事务；Room DB/WAL、配置、ObjectBox 与向量索引之间也不是同一事务。阶段记录及回滚策略应按真实数据清单设计，不能把图中的一个框当作已经存在的平台能力。

## 12. Gemini 交接要求与验收矩阵

### 12.1 执行要求

Gemini 应先读取当前 AGENTS.md、CONTEXT 和本轮基线差异，再按优先级分批实施。保留已生效的安全修复，不要回退整次整改。每批修复写清根因、影响入口、数据/接口兼容、验证结果和剩余现场边界；产品版本仍遵循项目 `0.1.0 / 1` 策略。

不要把所有问题一次改完后只跑 assembleDebug。测试应驱动失败路径：每个实际修复至少有一项能在修复前失败、修复后通过的行为验证；不要只重复本报告的代码结构。备份恢复必须有真实小库往返，持久化必须有写失败/崩溃，身份必须有可控并发，网络必须验证实际目标和凭据。

若采用新数据库表、数据迁移、公开协议或新的维护启动模式，先形成兼容/回滚设计。不能擅自把“审计建议”当成已获全部实施、发布或设备操作授权。提交、推送与部署仍按当前用户授权执行。

### 12.2 最低验收矩阵

| 根因组 | 最小正向验证 | 最小负向/并发验证 | 可关闭条件 |
| --- | --- | --- | --- |
| R2-01/03 备份流与快照 | 当前与旧引擎小库备份后可重开 | 流关闭顺序、并发写、checkpoint busy/locked | 所有支持分支成功或明确失败，无伪成功 |
| R2-02 回滚 | 整代际替换成功、旧代际恢复成功 | 每个 move/copy 点、回滚再次失败、终止重启 | 至少一份完整代际可恢复，清理不毁证据 |
| R2-04/05 恢复窗口/验库 | 正常旧备份迁移恢复 | 并行配置/聊天写，错误 schema/identity/WAL | 候选验证先于正式替换，owner 静默有证据 |
| R2-06/07/08 幂等受理 | 一次受理执行查询 | 磁盘失败、损坏库、129 活跃、监听重建 | 耐久接受，承诺窗口内无重复/丢失 |
| R2-09 outbox | 正常投递与状态查询 | 429/5xx/断网、重启、并发重投、提交窗口终止 | 投递语义明确，重试有 owner、重复可去重 |
| R2-10/11 出站代理 | 允许目标同源请求 | DNS 变化、代理模式、跨源/降级重定向 | 实际连接受政策约束，敏感头不越界 |
| R2-12 文档租约 | 正常主页面/子资源 | 跨端口、双窗口、切换、历史返回 | lease 不流向其他服务/旧文档 |
| R2-13 归档预算 | 合法大备份/正常插件 | descriptor/ZIP64/洪泛/高比例/低空间 | 所有入口实际预算闭合，无误伤的阈值证据 |
| R2-14 分享 | 普通导出与 APK 打开 | 实际内部目录、工具入口、符号链接 | 每个授予入口引用统一授权规则 |
| R2-15 receipt | 单次请求正确流与终态 | 同 chat 双请求、busy、断连、摘要等待 | 请求与回合身份可证明，不猜当前状态 |
| R2-16 前端上下文 | 正常加载/双向分页 | A→B→A、换 token、旧 401/旧 finally | 任何旧状态回写被拒绝，资源被释放 |
| R2-17 SSE | 多分块、多事件、合法长响应 | 残尾、无终态、终态不断流、超限、非法编码 | 与网络 chunk 无关，错误和完成可解释 |
| R2-18 配置 | 正常读取修改 | 损坏与显式恢复 | 原文保留、状态可见、用户恢复可完成 |
| R2-19/20 授权/日志 | 合法触发与有用诊断 | 非法抢占、JSON escape、异常日志 | 未授权请求不污染业务状态，秘密不出日志 |
| R2-21/22 资源 | 普通上传/各环境文件 | 并发最后配额、重建、HEAD/Range 大文件 | 磁盘/内存预算计入在途占用，HEAD 无正文读取 |
| R2-23 下载凭据 | 登录站点下载、普通 CDN | 跨 origin、探测后请求、HLS 子资源 | 原凭据不越界，目标认证按合法 scope 获取 |
| R2-24 下载停止 | 正常暂停/继续/取消 | 阻塞连接/读、重试退避、任务并发 | Call 有界退出，无新重试，不取消其他任务 |

### 12.3 建议给 Gemini 的直接任务文本

> 基于 `97b6c0005543c8a43988a7fa2e1207ce8495489b` 之后的当前 Kiyori 源码复核 `02_post_remediation_audit.md`。先独立复现 R2-01、R2-02、R2-03、R2-05 至 R2-08，不以原 19 项测试或 Debug 构建通过作为否定依据。按数据保护、唯一任务 owner、连接授权、回合 receipt、前端状态、资源预算的顺序修复，保留已经生效的安全防护。每批提供修复前失败/修复后通过的行为证据、实际文件清单、兼容与回滚说明；未做设备或真实网络验收就保留 verification_pending。不要使用吞错、默认重建、静默 fallback、广泛禁用功能、空壳测试或第二套状态源来“关闭”问题。不要擅自提交、推送、部署或升级产品版本。

> 本报告恢复后增加了 R2-23/24 下载问题：同时验证自动跳转与 probe.finalUrl 后的新请求，不能只依赖 HTTP 库自动删除 Authorization；用停滞正文测试证明取消真正释放 Call。第 14 节的 G01–G12 是后续企业级建设候选，应按测量与产品目标选择，不能为了“企业级”进行无关重构或批量升级。收到本报告仅作为复核输入，具体实施范围以维护者交给你的当前指令为准。

## 13. 验证状态、产物与剩余边界

### 13.1 本轮验证状态

| 检查 | 结果 | 解释 |
| --- | --- | --- |
| Git 起点 | main / 97b6c000…，干净 | 未覆盖 Gemini 已提交修改 |
| formal readiness --require-main | PASS | 工程准备合同，不是功能验收 |
| WebChat typecheck | PASS | 类型检查，不是浏览器 UI 验收 |
| 原有整改及下载 JVM 测试 | 39/39 PASS | 既有断言仍成立 |
| 新增隔离 JVM 缺陷探针 | 15/15 复现成功 | 证明指定缺陷存在；合计 54 项 JVM 检查 |
| 前端实际函数探针 | 3/3 复现成功 | 分块、终态等待、旧分页回写 |
| SQLite 事务机制实验 | 已复现自锁 | 当前宿主 SQLite；旧 Android 待验收 |
| 文档与派生目录检查 | PASS：639 文件、0 问题 | write-catalogs 与基线检查；最终只读复核见专项索引 |
| 串行 Debug APK | BUILD SUCCESSFUL：1m 32s | 429 项任务：40 执行、389 复用；实际产物已核验 |

### 13.2 实际 APK 与签名核验

2026-12-11 完成本轮串行构建，未复用第一轮哈希作为当前证据：

| 项目 | 实际结果 |
| --- | --- |
| 命令 | `.\gradlew.bat :app:assembleDebug --no-daemon --console=plain` |
| 日志 | 本机 ignored `work/audits/enterprise_round2/final-assemble-debug.log` |
| 产物 | `build/android/app/outputs/apk/debug/app-debug.apk` |
| 大小 | **569,038,976 bytes，542.68 MiB** |
| SHA-256 | `255949f75edf1c1d143cf901d81a52de62973d6ec64718e77a663855a3cc1abb` |
| 包与版本 | `com.kiyori / versionName 0.1.0 / versionCode 1`；output-metadata 与 aapt2 一致 |
| 类型与 SDK | Debug；target 36；output-metadata 的 minSdkVersionForDexing 为 26 |
| ABI | aapt2 与 ZIP 条目均为 arm64-v8a |
| 包装校验 | 单 Debug launcher、脚本代理与 player runtime 包装任务通过 |
| 签名完整性 | 合同 Build Tools 的 apksigner verify：Verifies，v2 true，一个 signer |
| 观察到的 signer SHA-256 | `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` |

签名检查证明该 APK 的签名完整性并记录观察到的证书；本轮没有用独立发行信任锚确认该证书的所有者/正式发布资格，也没有安装验证。未独立运行完整 APK 审计器、逐库 ELF/16 KB/所有辅助 APK 复核；本次包装任务通过不能替代这些更广的验收。

构建仍提示 debugCompileClasspath/debugRuntimeClasspath 在配置期解析以及 Gradle 10 兼容弃用。它们属于有证据的构建维护入口，应定向定位责任插件/脚本后治理，本轮没有升级依赖、关闭告警或为了消除提示改工具链。

可复查 APK 清单脚本为本机 ignored `work/audits/enterprise_round2/artifact_summary.py`，结果在 `final-artifact-summary.json`。它只读取 ZIP 元数据与 aapt2，不解压、安装或执行 APK。具体包体分析见第 14.4 节。

### 13.3 未覆盖边界

未进行真机、MuMu、多 App 广播、OEM 后台生命周期、真实 DNS rebinding、LAN 抓包、TLS 代理、断电、长期运行、全量大题库、产品真实模型/向量上游调用或用户数据库恢复。未扫描所有第三方依赖的最新 CVE，未做 Release/R8 全量验收，也未进行生产配置或多租户部署审计；不能据此报告这些方向安全或不安全。

本轮使用公开官方文档仅核对 SQLite checkpoint 与 Cookie 作用域机制，访问日期为 2026-12-11；未将项目源码、私密配置、原始日记或用户数据发送给外部模型/无关服务。任务日记按既定授权进行向量索引时，仅使用 remote_redacted 内容和已配置路线，不包含本地探针代码或原始日志。代码结论以本轮 SHA 和当前文件行号为准，后续修改后应重新定位，不能继续套用旧行号。

本报告及本地验证的交付完成，与 24 项产品整改完成是两个状态。后续维护者应以逐项验收矩阵关闭发现；涉及设备与网络的项目在补齐证据前保留 `verification_pending`。

## 14. 跨领域覆盖与企业级建设路线

### 14.1 覆盖地图与结论边界

“不限制方向”在本轮落实为主动按数据、安全、执行身份、资源、生命周期和交付路径扩展调查；它不意味着已经对每个源文件、所有第三方库和所有设备组合完成穷尽证明。下面保留未覆盖项，便于 Gemini 继续，而不是把没有发现错误的模块标成“安全通过”。

| 领域 | 本轮深度与入口 | 已得到的结论 | 仍缺的证据 |
| --- | --- | --- | --- |
| 备份/恢复 | 核心方法与失败路径深审；Room/RawSnapshot | R2-01–05，实际方法复现流关闭、回滚数据丢失及候选误接收 | 真实 Room 往返、最低引擎、进程终止、用户数据迁移 |
| 异步外部任务 | store、server、service 重建链路深审 | R2-06–09；不能仅凭文件 rename 认为受理耐久且单 owner | 真正进程重启、磁盘故障、收费生成/工具副作用 |
| 工作区 HTTP | 校验、代理重定向、租约和文件消费者深审 | R2-10–13/22；防护存在但连接/文档身份未闭合 | 真实 WebView Cookie、代理/DNS、SAF/Linux 后端 |
| 外部 Intent/工作流 | receiver、repository、认证与去重顺序 | 外部默认关闭及认证已接入，R2-19 仍有状态污染 | 多 App 广播、OEM 后台、PendingIntent 互操作 |
| WebChat | 实际流函数、分页函数、上传和回合 owner | R2-15–17/21；前端函数实验能复现旧分页及分块问题 | 完整浏览器 UI、移动网络、真实长流/多窗口 |
| 下载 | 浏览器入口 → manager → transport；补跑 20 项既有测试 | R2-23/24；已有 Range/长度/失败回退写入等防护应保留 | 系统 DownloadManager、HLS/DASH 全子资源、后台 Job/OEM |
| 题库向量 | 第一轮整改差异与空间/代际发布路径 | endpoint/model/schema 身份有改善；增量文件并非永久不可变 | 大题库吞吐、质量、取消、断电、配额收费边界 |
| 记忆/知识 | [MemoryRepository](../../../apps/android/src/main/java/com/kiyori/data/repository/MemoryRepository.kt) 的模型/内容标记及 2386–2580 行重建路径抽查 | 已有每空间重建 Mutex、模型 key、内容核对后事务写回；不能重复报“完全没有身份隔离” | 大库峰值、删除/编辑并发、任务恢复、真实召回质量 |
| ToolPkg/扩展 | [ToolPkgManager](../../../apps/android/src/main/java/com/kiyori/runtime/extensions/toolpkg/ToolPkgManager.kt) 125–255 行引擎释放；MCP/Skill 归档消费者 | 已有 engine 身份匹配释放和 clear/destroy 清理；归档消费者差异见 R2-13 | 恶意脚本资源隔离、热重载压力、权限撤销到实际宿主执行 |
| Rust/JNI | [runtime JNI](../../../crates/kiyori_runtime_jni/src/lib.rs) 170–235 行与 [search JNI](../../../crates/kiyori_search_jni/src/lib.rs) 160–205 行入口抽查 | 存在 panic 隔离、字符串预算及异常保留，不能仅搜索 unwrap/unsafe 就断言崩溃缺陷 | 完整协议 fuzz、OOM、真实 ABI、句柄并发、设备 JNI 检查 |
| 启动/多进程 | [KiyoriApplication](../../../apps/android/src/main/java/com/kiyori/app/KiyoriApplication.kt) 的进程路由、首屏前后初始化 | 已有 process 分流与延迟初始化；没有实测不能宣称主线程已无 I/O 或启动达到某耗时 | 冷/热启动 trace、首屏可交互、恢复启动、内存压力 |
| 账号与权益 | [KiyoriAccountRepository](../../../apps/android/src/main/java/com/kiyori/platform/accounts/kiyori/KiyoriAccountRepository.kt) 接口/本地 owner 边界抽查 | Android 与独立服务端边界存在；未以过去部署记录证明当前线上健康 | 服务端鉴权、撤销/离线票据、时钟/重放、真实网络及生产 |
| 播放/Office/阅读/图片生成 | 本轮仅核对 CONTEXT 的进程、数据与 owner 合同 | 没有足够新证据登记运行时缺陷，也没有现场通过结论 | Binder/Surface、native 内存、媒体损坏输入、模型质量/温升 |
| 工程/CI | toolchains、Gradle variant、两份 workflow、formal readiness 与实际 APK | 本地准备/构建可验证；workflow 中存在 JVM/Lint 接线 | 远端是否启用与实际执行、Release/R8、签名与发行安装 |
| 隐私/许可证/供应链 | 凭据存储及部分来源/固定输入边界；正式验收清单 | 发现具体安全边界，不等于完成法律或合规审查 | 全依赖清单、许可证兼容、制品来源、当前 CVE/采购要求 |

### 14.2 G01–G12 建设候选

以下不新增到 24 项缺陷计数。它们是有现有架构依据的改进方向，部分能力可能已分散存在，需要先盘点后补齐。建议先完成数据与身份正确性，再扩大性能与产品能力；不能为了指标提高而降低权限、数据一致性或可观察性。

**G01：把恢复能力作为产品能力验收，而不是把生成 ZIP 作为完成。**

围绕 R2-01–05 建立“受支持数据清单 → 候选验证 → 维护窗口 → 提交/回滚 → 重开验收”的单一协议。每类数据写清权威 owner、持久化格式、是否设备绑定、能否跨安装恢复、派生索引能否重建。恢复前显示来源、日期、预计空间、受影响模块与不可迁移凭据；成功后验证对象数量和关键关系，失败提供可继续的恢复状态。衡量有效恢复成功率、故障后旧代际可找回率、恢复时长、峰值临时空间；不可将用户不知道的静默丢弃字段算成功。

**G02：建立执行身份和副作用的端到端账本。**

复用 AI 执行/工具账本所有者，以 requestId/submissionId/turnId/toolInvocationId/attempt/deliveryId 关联受理、授权、执行、持久化与回调。不同身份承担不同责任，不把一个字符串兼任所有主键。模型响应到达、工具执行完成、Room 已提交和用户已看到结果是不同事实。针对非幂等外部动作保留未知提交状态与核对入口；不能在网络超时后自动重做并声称 exactly-once。衡量重复副作用、跨会话污染、无法解释终态的数量，正确性要求为零；现场测试覆盖进程终止及回调丢失。

幂等契约还应明确请求身份的作用域、保留窗口、相同 ID 不同正文/附件/回调的处理规则。可用已冻结输入的摘要拒绝冲突，而不是把不同业务请求静默当作同一次成功；摘要不能包含可还原秘密的日志材料。此项属于建议补齐的协议设计，本轮没有把所有冲突组合登记为已复现缺陷。

**G03：建立 APK、运行时数据和内存三份独立预算。**

APK 大小、解压后的安装占用、模型下载、题库/记忆索引、浏览器缓存以及 native 峰值不是同一个指标。先按实际 APK 的 lib/assets/dex/res 和最大条目量化，再定位可选输入、重复打包、未压缩策略和符号/资源。`apps/android/build.gradle.kts` 第 544–545、570–571 行的 release/nightly 当前都关闭 minify/shrink；这是优化评估入口，不是直接打开两个开关的理由。反射、JNI、脚本注册、序列化、Office/阅读/图片生成入口需要保留规则及 Release 行为验证。大型引擎是否按需交付涉及离线能力、下载可信性和安装契约，须单独设计，不能删除功能伪装瘦身。

**G04：用代表性任务测量主线程和多进程开销。**

首屏可见、首屏可交互、第一次打开浏览器、第一次调用工具、长对话恢复和图片引擎冷启动分别测量。已有首屏前后初始化拆分应保留；用 trace 定位同步磁盘/Keystore/解析/类加载/IPC，再决定延迟、缓存或后台化。记录主进程及 :player/:reader/:webtoapp/:nightmare 的 PSS/native/Java heap，区分常驻与短时峰值。优化前后用相同 APK 类型、设备温度、数据规模和网络条件对照，给出 p50/p95，不从日志几行耗时推导整个启动体验。

**G05：建立统一资源预约、取消与公平调度。**

上传、下载分片、归档、向量批次和模型推理分别由各自 owner 计入 in-flight、持久对象和清理待办，聚合为用户可理解的资源状态。显式停止、会话切换、系统停止、权限撤销和进程终止使用各自语义，避免“所有异常都是取消”或“取消了协程就已停网络”。同一资源不能在多个 map 中各算一份真相。量化停止时延、超额受理、并发任务公平性、后台耗电；OOM/低空间/热限制要有可诊断失败，不能静默降级输出质量。

**G06：完善知识检索的质量和成本闭环。**

题库和记忆系统都要冻结嵌入模型空间、输入修订与索引代际，但保留各自真实存储 owner。为合成中文/混合文本、重复段、长文、过期事实、删除文档、同名记忆建立可复用数据集；比较关键词、向量和混合搜索的 recall@k、排序与引用准确度。记录分块数量、每次重建调用数/字节/成本以及取消后的剩余请求，不以“返回一个非空数组”作为质量通过。MemoryRepository 已有模型与内容身份核对，后续应验证这些机制在并发修改和真实失败时成立，不能重新建另一套索引注册表。

**G07：让扩展权限可解释、可撤销且有资源边界。**

以 [扩展合同](../../doc-src/contracts/extensions_workspace.md) 和 [AI 执行合同](../../doc-src/contracts/ai_execution.md) 为基础，盘点脚本/ToolPkg/Skill/MCP 的安装来源、启用状态、声明权限、宿主接口和生命周期。权限提示展示实际目标/动作/影响及本次或持久授权范围；网页/检索内容只能成为任务数据，不能自动升级为宿主授权。测试授权后改参数、等待时撤销、包更新换代码、旧 callback 晚到、卸载后残留任务。当前 ToolPkg 已有身份检查释放，不应回退成只按 contextKey 盲删新引擎；恶意无限循环/内存/网络隔离仍需真实运行时专项验证。

**G08：统一秘密分类、保留和导出规则。**

系统自动备份 XML、用户原始快照、文件分享、诊断日志和扩展环境是不同出口，排除一个出口不保护其余出口。例：browser_download_tasks.json 在系统备份 XML 中已排除，但任务 toJson 第 370–376 行仍包含原始 headers；RawSnapshot 自己遍历 filesDir，仅按自身名单跳过，不能继承 Android XML。后者是否允许用户显式导出认证信息必须形成明确契约，不能把此路径说成系统自动泄漏。完成/过期任务是否仍需保存 Cookie/签名 URL、能否改为凭据引用或要求重新授权，应由浏览器 owner 决定。建立合成敏感值测试，覆盖所有实际出口；同时验证诊断仍足够有用。Keystore 设备绑定数据不应被当成可在其他安装自动恢复的明文配置。

**G09：建立以故障为中心的可观测性。**

复用 KiyoriLogger、代理日志和对话审计，不再新增第二套全局日志 owner。记录稳定关联 ID、状态转换、耗时、预算和脱敏错误分类；对凭据和正文采用结构化分类，导出前提供范围与预览。区分用户拒绝、系统取消、网络超时、服务端拒绝、提交未知、数据损坏和程序错误。对错误洪泛做有界聚合且保留首次/末次时间和丢弃数量；聚合不能把不同请求合成一个事实。指标包括无关联错误、无法恢复任务、诊断缺失以及敏感值残留，不能通过抹掉日志降低错误数量。

**G10：建立任务级 UX、无障碍和大屏验收。**

围绕“提出目标 → 授权 → 执行可见 → 取消/接管 → 产物可找 → 失败可恢复”设计代表任务。检查长错误文本、键盘遮挡、Back、进程恢复、旋转、折叠/分屏、字体放大、读屏焦点、触控目标、对比度与非颜色反馈。损坏配置 R2-18 和恢复事务状态应进入这个流程，不能只加异常类。每一项需截图/交互记录、设备与 APK 标识；本轮没有 UI 现场证据，不能据源码资源声称满足无障碍标准。设计可沿用现有 Material token/组件，不借审计之名全面重做界面。

**G11：把交付证据与当前候选提交绑定。**

每批固定 base/head、精确文件、工具链、测试清单、APK 哈希/证书/包名以及未验收边界；保留 machine-readable 测试结果和足以复现的合成夹具。本轮 39 项既有测试通过而 15 项负面探针仍成立，说明重点是行为和失败路径，不是继续堆字符串断言。CI workflow 文件存在不证明远端启用或实际成功；本轮没有查询或更改远端。候选提交形成后再运行 fresh-clone，避免用 HEAD 的干净副本替当前未提交文档背书。先增加能抓住本次根因的测试，再按影响面安排混沌/长期/设备测试。

**G12：建立来源、许可证与版本变更的可追溯输入。**

沿用 toolchains.json、Cargo.lock、npm lock、固定 native 输入及上游集成清单。生成实际随 APK 分发的依赖/制品清单，记录版本或提交、来源、摘要、许可证、用途、所属进程和更新责任者；同时盘点 APK 中已有可执行代码和模型资源。当前 CVE、许可证兼容及供应商要求需要专门查询权威来源，本报告没有完成这类全量核查。更新应按实际风险与兼容测试安排，不做无差别升级，不把私有签名或 API key 放进报告/制品清单。产品版本继续遵守固定 0.1.0/1，不拿递增版本代替构建追溯。

### 14.3 建议的质量仪表盘

先采样现状并确认目标设备/数据规模，再由维护者确定性能阈值。下表是测量合同，不是当前已经达到的 SLO，也不是要求立即接入外部遥测服务。

| 目标 | 指标与维度 | 数据获取与验收方式 |
| --- | --- | --- |
| 数据可靠 | 有效恢复成功率；失败后完整旧代际保留；恢复 RTO/RPO | 合成小库/大库、逐步骤故障、进程终止重启；说明哪些最近写入可丢失 |
| 执行正确 | 重复副作用、跨聊天输出/取消、伪 202、丢失受理记录 | 可控并发和耐久故障注入；正确性错误目标为零，样本规模必须披露 |
| 交互性能 | 冷启动可见/可交互、首字、输入响应、长流滚动 | 区分中端手机/旗舰/平板、冷/热、数据规模、Debug/发行候选；p50/p95 |
| 停止能力 | 停止请求到 Call/线程/任务槽位释放的延迟 | 停滞连接、读、重试及多任务；p95/p99 和最坏路径 |
| 资源效率 | PSS/native/Java 峰值、临时磁盘、APK/安装/模型空间 | 相同代表任务前后比较；按进程、资源 owner 和在途对象拆分 |
| 网络安全 | 越界目标、越界凭据、旧租约继续有效的次数 | 两个隔离 origin、DNS/代理矩阵、profile/令牌切换；目标为零 |
| 知识质量 | recall@k、引用准确度、陈旧/删除结果、重建成本 | 冻结数据集/模型配置与查询集；报告关键词/向量/混合差异 |
| 可维护性 | 新失败路径能否复现、证据是否绑定候选、未验收项老化 | 测试 XML、产物摘要和专项状态；不要用主观完成百分比 |

质量门槛按用户任务决定：持续开发先保证可恢复与不串身份，再提高吞吐/包体/体验；正式发行另外完成设备、签名、隐私、许可证与安装升级验收。上述维度不能靠单次 Debug 构建一并关闭。

### 14.4 本轮 APK 包体实测与优化顺序

以下是上述 SHA-256 对应 APK 的 ZIP 条目统计。stored bytes 表示条目在 APK 中的压缩/存储字节，不包括 ZIP 头、中央目录、对齐和签名等额外空间；不能把各项直接当作安装后的磁盘或运行时内存。raw 条目总计 1,153,846,307 bytes，同样不是实测安装占用。

| 类别 | stored bytes | MiB | 含义 |
| --- | --- | --- | --- |
| lib/ | 196,798,527 | 187.68 | 所有随包 native 库，加载与安装策略需分别评估 |
| assets/ | 180,061,026 | 171.72 | 终端输入、插件、导出模板、字体及其他功能资产 |
| classes*.dex | 148,167,937 | 141.30 | 全部 DEX，不能只看 classes.dex |
| res/ | 5,755,208 | 5.49 | 编译后资源条目，资源瘦身只能覆盖其中一部分 |

前三类合计占整个 APK 文件 **92.27%**。这给优化排序提供了量级依据，但不说明其中有多少可以安全删除。最大的条目包括：

| 条目 | raw bytes | stored bytes | 优化前必须核对的消费者/契约 |
| --- | --- | --- | --- |
| lib/arm64-v8a/liblo-native-code.so | 195,620,848 | 76,533,288 | Office 引擎功能、来源输入、ABI 和文档格式覆盖 |
| assets/ubuntu-resolute-arm64-kiyori-v1.tar.xz | 53,788,140 | 53,801,858 | 终端离线安装/恢复与固定输入契约 |
| assets/packages/apktool.toolpkg | 26,948,349 | 26,955,898 | 生产插件白名单、离线工具与导出流程 |
| lib/arm64-v8a/libkiyori_mihomo.so | 46,297,256 | 18,572,654 | 唯一代理 core、网络规则与 VPN |
| lib/arm64-v8a/libonnxruntime.so | 36,307,776 | 14,826,800 | 实际模型消费者、算子/平台与离线能力 |
| classes34.dex | 46,063,112 | 12,200,617 | 类来源与可达性，结合全部 DEX 归因后评估 R8 |
| assets/subpack/windows.zip | 11,412,717 | 11,412,717 | 当前 ExportDialogs.kt 749–757 行仍用于 Windows 导出模板 |

已压缩 tar.xz/toolpkg 的 ZIP stored 略大于 raw 可以来自压缩方式及开销，不能据此认定内容损坏。`windows.zip` 具有 Android 内的真实导出消费者，不能因文件名包含 Windows 或产品专注 Android 就批量删除；应先明确是否仍支持该导出能力，再设计移除或按需获取。

建议先做制品到功能的归因，再比较候选方案：DEX 以保留规则完整的发行候选验证 R8；native 以功能/算子裁剪和来源构建能力评估，不修改预编译 ELF 猜测裁剪；大资产的按需获取需有固定摘要、来源、取消/续传、空间预约、离线提示与恢复策略。改动前后对比 APK、实际安装占用、冷启动和代表任务，不能只减少压缩包尺寸却增加每次启动下载或破坏离线能力。

## 15. 修复批次的评审与交付模板

Gemini 或后续维护者每批使用以下最小记录，可直接放入本专项对应整改分项，不再创建平行状态源：

```text
批次 / 问题编号：
基线与最终 HEAD；未提交文件清单：
原触发输入、故障或并发时序：
根因及唯一状态 owner：
实现方案与关键取舍：
影响的 UI/API/数据/备份/进程/工具入口：
兼容、数据保留和失败回滚方式：
修复前失败证据：
修复后正向、负向、并发与恢复证据：
设备/代理/浏览器/生产等尚未完成的验证：
APK 包名、版本、SHA-256、构建类型与签名核验：
结论：已关闭 / 部分关闭 / verification_pending / 不成立（附反证）
```

“不成立”是允许的结论，但需指出当前代码中实际阻断触发链的条件，并以调用链或行为证据支撑；仅说“测试通过”“这是 Android 特性”“库会处理”或“用户不该这样做”不构成反证。某项经后续代码修复后，也应记录新的 SHA，不能反过来证明本审计基线没有问题。

关闭规则应逐项执行：

1. 修复根因和全部相关消费者，而不是只改报告提到的第一处函数。
2. 有修复前能失败、修复后通过的有效行为证据，并覆盖本项最危险失败路径。
3. 检查成功路径兼容性，尤其是正常备份、CDN 下载、普通文件分享、长流和现有插件。
4. 产品语义改变时同步权威合同；本专项保留日期、基线与验证记录。
5. 现场证据缺失就标 verification_pending；报告完成、代码合并、本地构建和产品验收分别记录。
6. 提交、推送、部署、安装和设备动作继续遵循当前用户授权；审计文档本身不授予这些权限。

建议接收方首先独立复现 R2-01/02/06/07 和 R2-23，再进入按根因分组的整改。这五类问题分别代表流生命周期、失败恢复、耐久接受、幂等保留和凭据作用域，能最快检验整改方法是否真的从“加防护代码”提升为“验证状态与失败语义”。
