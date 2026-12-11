---
status: completed
observed_on: 2026-12-11
baseline: 97b6c0005543c8a43988a7fa2e1207ce8495489b
---

# Kiyori 第三轮企业级深度审计：恢复协议、交付语义与资源生命周期

观察日期：**2026-12-11，Asia/Shanghai**。本轮针对第二轮整改后的**实际未提交工作区**，不把相同 HEAD 当成相同源码。前轮报告为 [第二轮审计](02_post_remediation_audit.md)，其历史发现与实验结果不改写。

**结论：第二轮整改有实质进展，但数据恢复与执行交付尚未形成完整协议。** 本轮登记 **18 项发现：P1 9 项、P2 9 项**，主要集中在恢复屏障、恢复日志、结果提交、代理路径、异步状态回写，以及恢复后扩查的崩溃诊断和图片素材保留。没有新增有充分证据的 P0。

这些编号不代表 18 个已经在用户设备/线上成功利用的漏洞。其中包括仍未关闭的第二轮问题、新的失败路径、资源约束缺口，以及 **R3-12 一项生产尚未接入的潜在策略问题**。旧问题与新问题不能简单累加；严重性、证据和触发前提分别列明。

本轮仅调查、运行本地合成实验和编写报告；**不修改产品实现，不提交推送，不安装、不部署、不操作设备或真实账号**。报告完成不表示产品整改完成。

## 目录

- [1. 进度确认、基线与任务合同](#1-进度确认基线与任务合同)
- [2. 第二轮 24 项关闭程度复核](#2-第二轮-24-项关闭程度复核)
- [3. 第三轮问题总表](#3-第三轮问题总表)
- [4. 恢复协议与维护窗口](#4-恢复协议与维护窗口)
- [5. 任务结果与回调交付](#5-任务结果与回调交付)
- [6. 网络路径与凭据身份](#6-网络路径与凭据身份)
- [7. 回合结果与前端状态](#7-回合结果与前端状态)
- [8. 配置恢复、文件分享、附件与诊断](#8-配置恢复文件分享附件与诊断)
- [9. 虚拟文件读取、图片素材与扩展覆盖](#9-虚拟文件读取图片素材与扩展覆盖)
- [10. 实验、命令与本轮验证](#10-实验命令与本轮验证)
- [11. 整改设计、依赖与验收矩阵](#11-整改设计依赖与验收矩阵)
- [12. Gemini 交接与关闭规则](#12-gemini-交接与关闭规则)
- [13. 实际产物、最终树与剩余边界](#13-实际产物最终树与剩余边界)
- [14. 企业级建设的具体工程路线](#14-企业级建设的具体工程路线)
- [15. 覆盖清单、排除项与后续审计任务](#15-覆盖清单排除项与后续审计任务)
- [16. 机制参考与交付核对清单](#16-机制参考与交付核对清单)

## 1. 进度确认、基线与任务合同

### 1.1 第二轮实际进度

第三轮开始时，`main` HEAD 仍为 `97b6c0005543c8a43988a7fa2e1207ce8495489b`。工作区有 **39 个修改/未跟踪输入文件**：32 个已跟踪修改、7 个未跟踪文件；内容包括第二轮报告、整改实现、新增 owner/协调器和正式回归测试。

专项索引记录第二轮 R2-01–R2-24 全部实施、本地 54 项 JVM 回归、5 项前端行为检查及 Debug 构建通过，设备/真实网络项保留 verification_pending。本轮检查了实际测试 XML：六组共 54 项，确实无失败、错误或跳过，时间为本机当日 19:02 左右；这支持“执行过这批测试”，不支持“所有产品路径全部正确”。

本轮重新执行同一批正式测试，并加入独立负面探针。恢复后又复跑 4 项图片编辑正式回归，合计 58 项既有回归。测试仍通过与新缺陷存在可以同时成立；后文不把前轮测试贬为无价值，也不以它们否定未被覆盖的错误路径。

中断时，日记最新事件仍指向“写报告”，但磁盘已经有 15 项报告草稿和 65 项检查日志；最终文档检查、APK 与状态回填没有完成。恢复后没有重复从零审计：核对起点摘要、实际实现和实验，再新增 R3-16–18，补充工程路线、覆盖清单和交付核验。专项入口原有 `completed` 属于先前审计阶段，不能解释成第三轮已经完成或第二轮产品问题全部关闭。

### 1.2 冻结输入的方法

本机 ignored `work/audits/enterprise_round3/baseline.json` 记录起点文件路径、大小和原始字节 SHA-256。清单自身 SHA-256：

```text
0e727d4a68ee1400ae136df35c72dd7bc11cf198ea3d98fe35294ef7800e2aaa
```

代表性源码摘要如下。第三轮结论适用于这些工作区字节及其消费者；维护者后续修改后必须重新定位，不得只凭 HEAD 相同沿用行号。

| 文件 | 起点 SHA-256 |
| --- | --- |
| DataMaintenanceCoordinator.kt | `9b308c65307486c7bd5fd797794273a6859f22ba21aba7420144442ec33073ef` |
| RoomDatabaseRestoreManager.kt | `619f743e5354758435de83f9b603c0067af561c0fc125591631fbdc8eb1b6ad8` |
| RawSnapshotBackupManager.kt | `5f1498af0970eb9292b9144ffd6aa343b5f022a17bcfa8531c716a41b37b4acf` |
| ExternalChatAsyncJobStore.kt | `b5d2d795f7b564d88f22e12c7956ee8347d5a978a945d5271d472df6292640e2` |
| WebChatHttpBridge.kt | `32249a0f55638e743e8a64d94c3262cc5acbc025072badf64bd2f9d76792744a` |
| BrowserDownloadTransport.kt | `d25af36503f81307c8f57b1a57c813a1e4b4764f1af57f230959a62b791b01d4` |
| ChatViewModel.ts | `622e9e979e432007aab657eb6b0bcfd993315f2554c1b33709482ab3ebbab286` |
| ModelConfigManager.kt | `534e3905392805b09834db4ab78801f2b6fa824f9c6c8ba8284993842016280f` |

本轮写入仅新增第三轮报告、更新专项索引及派生目录；合成探针位于 ignored work，不改变正式测试和产品源码。收尾再次比较起点摘要，防止把他人后续写入或本轮实验混入产品基线。

### 1.3 计划、优先级与证据

路线为：核对整改声明和输入 → 追踪新协调器的实际消费者 → 复跑正式回归 → 故障/并发实验 → 深查相邻入口 → 独立报告与关闭矩阵 → 文档及串行 Debug 核验。非目标包括源码修复、依赖升级、Git 交付、设备/服务/生产操作。文档回滚只需处理本轮文档差异，不能回退用户整改代码。

| 标记 | 含义 | 边界 |
| --- | --- | --- |
| E1 | 当前源码与可达调用链 | 证明分支/状态/消费者缺口存在，不冒充现场复现 |
| E2 | 直接调用实际方法/函数的合成实验 | 证明指定输入/失败点下的行为；说明替代了哪些 Android/网络依赖 |
| E2-M | 机制实验 | 如 HTTP proxy 绕过目标 DNS，证明机制，未执行真实 SSRF |
| V | 现场待验证 | Android/OEM、多进程、代理实网、崩溃/断电或性能验收尚未运行 |

P1 优先处理数据完整性、执行正确性和重要访问边界；P2 为条件性一致性、资源、兼容性或潜在实现问题。优先级不等于利用成功，也不以缺乏部署前提的精确分数营造确定感。

**新增 14 项 JVM 探针故意断言缺陷存在。它们通过表示复现成功，不表示产品验收通过。** 前端还执行了 6 个正向条件和 2 个负面场景。R3-12 的注入 provider 特别列为潜在路径，不能与实际生产路径混为一谈。恢复后 3 个新探针覆盖崩溃原文持久化、诊断导出转义尾部和损坏图片草稿的素材 GC。

## 2. 第二轮 24 项关闭程度复核

“原根因关闭”仅针对原发现的具体代码路径和本地证据；不隐含真机、真实代理网络、所有接口或整个模块已经验收。第二轮报告保持历史状态，本表是第三轮当前判断。

| 二轮编号 | 三轮判断 | 当前证据与剩余边界 |
| --- | --- | --- |
| R2-01 包装流关闭后 sync | 原根因关闭 | NonClosingOutputStream 及 finish/flush/sync 顺序接入；正式实际方法回归通过 |
| R2-02 回滚失败清理旧副本 | 原删除缺陷关闭，恢复协议部分 | 不完整回滚会保留副本；日志时序、恢复准入与失败屏障仍有 R3-01–03 |
| R2-03 写事务内 checkpoint | 自锁序列已移除，一致性仍待 | 事务外 checkpoint 加前后 WAL 检查；应用屏障覆盖不足见 R3-01，最低引擎现场未做 |
| R2-04 全 owner 静默 | 未完整关闭 | 新协调器存在，常规 DataStore/Room/ObjectBox 消费者并未因此全部受控，见 R3-01 |
| R2-05 恢复候选业务校验 | Room 明显改善，其他候选部分 | 已接真实 Room 隔离迁移；非 app_database 的魔数检查不足，见 R3-04 |
| R2-06 伪受理/损坏覆盖 | 原根因关闭 | 写前提交、显式异常与损坏保留已有正式验证；执行结果提交后的处理缺口见 R3-05 |
| R2-07 活跃记录被淘汰 | 原根因关闭 | 活跃/待投递受保护，历史与活跃上限分离；积压总预算见 R3-06 |
| R2-08 server 多个 store | 原根因关闭 | 生产使用按 canonical path 的 shared store，监听重建不创建独立 map |
| R2-09 回调恢复调度 | 部分 | 增加 interrupted 结果、持久退避、稳定 deliveryId、进程内单飞；结果/回调状态写失败后的调度仍见 R3-05 |
| R2-10 DNS 与连接分离 | 直连路径改善，代理路径未关闭 | 新 Dns 约束直连解析，但 HTTP proxy 不用目标 Dns，见 R3-07 |
| R2-11 重定向原认证头 | 原示例根因关闭 | 工作区逐跳过滤已知敏感头并限制有凭据降级/跨站正文重放；私有认证头需业务契约 |
| R2-12 跨端口 Cookie | 原 Cookie 根因关闭，现场待验收 | Cookie 授权移除，改为捕获的头部租约；WebView 导航/多窗口/历史仍需现场矩阵 |
| R2-13 归档预算遗漏 | 主要接入完成，兼容待验收 | RawSnapshot、流式 descriptor、跳过条目已接预算；合法高压缩备份、低空间及阈值需要往返验证 |
| R2-14 分享入口未统一 | 部分 | 原工具入口已改 guard；附件打开入口仍直接授予，见 R3-13 |
| R2-15 猜测提交回合 | 受理/流身份改善，终态未闭合 | 专属 receipt 已接生产，最终消息和超时仍查全局状态，见 R3-08 |
| R2-16 前端旧结果 | 原 newer-page 样例关闭，全入口部分 | 定向重跑确认分页守卫有效；定位入口及其错误回写仍见 R3-09 |
| R2-17 SSE 分块与等待 EOF | 原根因关闭 | 同一 2.4 MB 流合块/拆块一致，终态 cancel、缺终态和非法 UTF-8 均按新规则处理 |
| R2-18 损坏配置体验 | UI 状态已接，恢复流程部分 | 编辑页可见 Corrupted 和重置；备份失败仍重置、敏感副本位置见 R3-10/11；其他读取仍消费 displayConfig fallback |
| R2-19 认证前去重 | 原根因关闭 | authorizedMatches 在业务限流/去重之前形成，dedup key 加主体/工作流/节点命名空间 |
| R2-20 转义引号漏日志 | 普通 logger 原样例关闭，诊断消费者未闭合 | 正式测试验证主脱敏器；另一套诊断规则仍漏转义值尾部，见 R3-16/17；不宣称任意秘密都能正则识别 |
| R2-21 无原子上传预约 | 原竞争根因关闭，生命周期仍需完善 | 新进程级 store 预约/提交已接实际上传；附件被消费后仍按缓存 TTL 删除，见 R3-14 |
| R2-22 虚拟文件全量读 | 部分 | HEAD 元数据路径改善；GET 无元数据/变化后仍可能先全读，见 R3-15 |
| R2-23 下载原站凭据 | 原单跳泄漏关闭，接线需完善 | effectiveHeaders 已进入主下载/HLS；目标 Cookie provider 仅测试接入且多跳有潜在错误，见 R3-12 |
| R2-24 阻塞读取取消 | 本地原根因关闭 | 正式回归在正文仍停滞时收到取消，manager 接入 transport；OEM/后台阶段仍待验证 |

本轮没有用一种模糊“已修复”覆盖上述不同结论，也没有因为发现残留问题否定整批整改。

## 3. 第三轮问题总表

| 编号 | 优先级 | 问题 | 证据 | 关系/性质 |
| --- | --- | --- | --- | --- |
| R3-01 | P1 | 维护屏障覆盖不足，不完整回滚后连受控写入也重新开放 | E1 + E2 | R2-04 残留及失败状态缺口 |
| R3-02 | P1 | 日志不是 write-ahead，崩溃窗口先破坏正式文件再有记录 | E2 + E1 | R2-02 扩展恢复协议 |
| R3-03 | P1 | 恢复失败未阻止开库，缺旧副本也可能报告恢复成功 | E2 + E1 | 新恢复入口缺口 |
| R3-04 | P1 | 非主 Room 候选只验魔数，伪 SQLite 可通过 | E2 + E1 | R2-05 部分修复 |
| R3-05 | P1 | 结果/回调状态持久化失败被适配层吸收，任务可永久 running 或停止投递 | E2 + E1 | 执行已发生后的耐久交付 |
| R3-06 | P2 | 活跃/历史上限不限制待投递 outbox 的总量和字节 | E2 | 新容量边界 |
| R3-07 | P1 | HTTP proxy 路径绕过目标 pinned DNS | E2-M + E1 | R2-10 未闭合 |
| R3-08 | P1 | receipt 没绑定最终消息，HTTP 终态仍查“最新 AI”并回退全局状态 | E1 + V | R2-15 未闭合 |
| R3-09 | P2 | 消息定位晚返回覆盖新聊天，旧 401 清除新令牌 | E2 | R2-16 漏掉消费者 |
| R3-10 | P2 | 备份损坏配置失败后仍无条件重置，且缺少记录级 CAS | E2 + E1 | 新恢复 UI 失败路径 |
| R3-11 | P2 | 配置原文副本进入普通 files/errors，绕过原 DataStore 备份排除 | E1 | 新敏感数据副本 |
| R3-12 | P2 | 下载 Cookie provider 未接生产，启用后的返跳策略还存在 scope 错配 | E1 + E2 | 未接入路径；不作当前泄漏结论 |
| R3-13 | P2 | 附件 UI 直接 FileProvider 授权，仍绕过统一分享 guard | E1 | R2-14 未覆盖入口 |
| R3-14 | P2 | 上传缓存无消费者租约，交给回合的路径仍可被 TTL 删除 | E2 + E1 | 附件资源生命周期 |
| R3-15 | P2 | 虚拟 GET 在元数据失败或文件变化后仍先无界全读 | E1 | R2-22 资源预算残留 |
| R3-16 | P2 | 崩溃报告在脱敏前保存异常、播放器与系统退出原文 | E2 + E1 | 独立诊断持久化出口 |
| R3-17 | P1 | 崩溃展示/导出使用旧脱敏器，转义 JSON 秘密尾部仍可见 | E2 + E1 | R2-20 未覆盖的消费者 |
| R3-18 | P1 | 图片 GC 把损坏草稿当作没有引用，保留清单却删除素材 | E2 + E1 | 扩查发现的数据保留缺口 |

## 4. 恢复协议与维护窗口

### R3-01：维护屏障尚未控制所有 writer，失败后还重新放行

**P1；覆盖情况 E1，失败后的状态 E2。**

证据：[DataMaintenanceCoordinator.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/DataMaintenanceCoordinator.kt) 第 84–145 行；[ModelConfigManager.kt](../../../apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt) 第 163–167、267–281 行；[AppDatabase.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/db/AppDatabase.kt) 第 845–864 行；[RawSnapshotBackupManager.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt) 第 384–482 行。

实际搜索 DataMaintenanceCoordinator 的消费者，正常写入的 withWriteAccess 目前主要在 ExternalChatAsyncJobStore。模型配置仍直接 DataStore.edit；既有 Room DAO 持有者、配置收集器和其他存储不会因为一个新全局变量而自动停止。AppDatabase.getDatabase 在 INSTANCE 为空时运行恢复并新建实例，没有拒绝维护期间重新打开。关闭 Room/ObjectBox 是必要动作，但没有证明 writer 已排空，也没有防止别的入口再次打开。

第二个确定缺口位于异常退出：withExclusiveMaintenance 仅在 block 成功且 keepLockedAfterSuccess 时设置 restartRequiredReason；发生 RestoreRollbackIncompleteException 时 finally 恢复 previousReason、解锁。本轮直接调用此方法抛合成不完整回滚异常，随后 isMaintenanceActive=false，真实 withWriteAccess 允许新的写入。即使某 writer 已接屏障，也会在数据代际未恢复完整时重新获准。

影响是恢复中或恢复失败后，旧内存配置、重新打开的数据库或尚在进行的动作继续写入新/混合文件；还可能触发正在进行的恢复与 AppDatabase.getDatabase 的自动恢复互相竞争。多进程场景更不能由一个 process-local 锁证明安全；本轮未执行真实多进程竞争。

建议由明确的维护状态机控制准入：Entering、Quiescent、Replacing、RestartRequired、RecoveryRequired；区分完整回滚与不完整回滚。维护意图在排空前生效；owner 的开始写入、持有写租约和重新打开均进入同一协议。长期 suspend/跨线程写入不能随意套线程所属的 ReentrantReadWriteLock；先选择启动早期恢复或有明确租约的运行期维护设计，再接全部真实 writer。不要只在多个入口复制 assertWritable，检查后继续异步写会重新产生窗口。

验收：并发配置 edit、已持有 DAO 写、重新 getDatabase、ObjectBox/题库写以及一个已接屏障的任务；恢复中必须拒绝/排空，失败后只允许明确安全路径。不完整回滚必须维持 RecoveryRequired，完整回滚经 owner 重开验证后才能恢复正常。

### R3-02：Room 先搬旧库再写日志，RawSnapshot 只按目录补记

**P1；Room 实际协调器中断注入 E2，RawSnapshot E1。**

证据：[RoomDatabaseRestoreManager.kt](../../../apps/android/src/main/java/com/kiyori/data/backup/RoomDatabaseRestoreManager.kt) 第 94–120 行，先 move 旧 DB/WAL/SHM，随后第 118 行才 persistJournal；RawSnapshot 第 398–450 行初始日志 entries 为空，replaceDirContentsWithRollback 一整个目录返回后才补记，第 865–878 行在目录内部先复制旧文件再覆盖目标。

本轮使用真实 RoomDatabaseFileSwapTransaction，回调执行第一次 Files.move 后抛一个 Error 表示停止执行，让普通 catch(Exception) 不再模拟正常回滚。结果：正式 DB 消失、旧副本仍在 rollback 目录、固定 journal 不存在，recoverPendingJournal 返回 false。这个实验明确证明停止点的文件/日志状态；没有伪称进行了断电或完整 Android 进程终止。

RawSnapshot 初始空日志不会保护同一目录内部的多个覆盖。如果在修改 files/ 的中间终止，已产生的 rollbackRecords 还只是内存，持久日志未包含这些文件。旧副本存在并不等于启动恢复知道如何找回。恢复副本本身复制后也应具有明确的耐久确认，不能只同步随后写入的新文件。

建议把日志改成真正 write-ahead：在改变任何正式路径前持久记录意图与阶段；区分旧目标尚在、旧副本已耐久、目标已替换和事务已提交。RawSnapshot 不应只在目录边界补记。启动依据可恢复记录决定前滚/回滚，成功后先确认提交与清理状态，不依赖“文件存在就算恢复”的推断。fsync 文件、rename 和多文件事务是不同层次，需在 Android 文件系统上验证目录元数据与终止窗口。

验收：每个旧文件 move 前后、每次新文件写入前后、每个 journal 更新及清理前后终止。下一次启动在打开业务 owner 前，必须能唯一判定并恢复完整新代际或旧代际；未知状态不得自动建空库。

### R3-03：损坏/不完整恢复不会封锁开库，缺备份还可能“成功”

**P1；实际恢复方法 E2，启动调用链 E1。**

证据：DataMaintenanceCoordinator.kt 中 RestoreTransactionRecovery 的 readJournal、runStartupRecoveryIfNeeded、recoverPendingJournal（约第 238–338 行）；KiyoriApplication 第 178 行和 AppDatabase 第 853–861 行。

readJournal 将损坏 JSON 记录日志后返回 null；recoverPendingJournal 返回 false。恢复入口无返回状态向上传递，也不抛“恢复未完成”错误；主进程继续初始化，getDatabase 继续 build。文件保留是实质改善，但没有阻止错误代际被正常打开和继续写入。

另一个分支：existedBefore=true 时，如果 backup 缺失但 target.isFile=true，代码既不验证目标身份，也不设置失败。实际实验创建内容为 NEW_GENERATION 的目标、缺失的 OLD_DB 副本和 needs_recovery 日志，真实方法返回 true，删除日志，目标内容仍为 NEW_GENERATION。这里只知道“有一个文件”，不知道它是否旧代际或完整文件。

成功/回滚清理中对 journal.delete、rollbackDir.deleteRecursively 的结果也普遍忽略。如果旧 journal 未删而副本已清理，下次启动又进入上述模糊分支。不能把日志消息“Recovered”当成恢复正确性的证据。

建议返回强类型 NoPending/Recovered/RecoveryRequired/CorruptedJournal，并由所有数据 owner 的打开入口强制消费。缺旧副本只能在持久阶段和校验能证明目标已经正确恢复时接受；否则保留现场并阻止普通启动。清理错误独立记录并可重试，不删除最后证据。提供诊断/恢复 UI，避免用户只能反复崩溃重启；不是吞错后继续使用，也不是自动删除日志。

验收：截断 JSON、缺副本且目标缺失、缺副本但目标为新/损坏/已恢复旧文件、部分回滚、清理失败。必须证明“是否允许开库”与恢复结论一致；未完成时所有普通 writer 不可运行。

### R3-04：其他数据库候选仍只有魔数检查

**P1；实际 validator E2，RawSnapshot 放置链 E1。**

证据：SqliteCandidateValidator.validateSqliteFileHeader/validateStagedDatabasesDirectory（DataMaintenanceCoordinator.kt 后半部分）；RawSnapshot 第 326–336 行仅对名为 app_database 的文件调用完整 Room 校验，其余数据库主要走上述目录 validator。

本轮创建 100 字节文件：前 16 字节是 `SQLite format 3\0`，后 84 字节全零。真实 validateStagedDatabasesDirectory 正常返回；同形文件由宿主 SQLite 执行 integrity_check 则报 `DatabaseError: file is not a database`。魔数识别了文件种类提示，未证明它是可打开的数据库。

因此“随机文本已拒绝”不能关闭全部原始快照候选安全。主 Room 的完整校验已显著改善，应保留；其他数据库、配置和 ObjectBox 需要各自 owner 的兼容合同，不能对全部数据库只检查统一头部。合法 SQLite 的物理完整性、schema、业务关系及迁移支持也仍是不同层次。

建议建立受支持数据清单，按 owner 对候选做隔离打开/完整性/迁移或明确拒绝；未知文件不能冒充已验证数据库。不要把所有文件都当 SQLite，也不要因为名字不认识直接静默丢弃。校验成功后再触碰正式代际。

验收：正确魔数但无效页面、自洽错误 schema、不受支持版本、孤立/错误 WAL、损坏配置与 ObjectBox、正常历史快照。所有拒绝发生在正式文件修改前，合法支持输入仍能完整往返。

## 5. 任务结果与回调交付

### R3-05：正确抛出的结果提交错误被 HTTP 适配层吸收

**P1；store 状态 E2，适配层后续行为 E1。**

证据：[ExternalChatHttpServer.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatHttpServer.kt) 第 305–326、593–619 行；[ExternalChatAsyncJobStore.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/ExternalChatAsyncJobStore.kt) 第 168–185、406–441 行。

本轮确认 tryAccept 先落盘后改内存，原伪 202 根因已修复。新问题在执行结束后：server 将 recordResult 包在 runCatching，写失败只记录错误，persisted=null 就结束该协程，没有持续保存结果的 owner、错误状态或恢复调度。markRunning 失败也只警告后继续执行。回调 delivered/retry 状态保存失败同样只记日志并返回或停止循环。

实际 store 实验：受理并标 running 成功，临时把其父路径变成普通文件阻断结果写入，得到正确的 AsyncJobPersistenceException；恢复文件系统后，当前 store 仍为 running、result=null、outbox 为空。结合 server 调用链，执行完的真实结果没有重试保存路径。直到另一次显式操作或进程恢复前，查询可以一直呈现 running；重启最多生成“中断/结果未知”，无法找回已经丢弃的结果。

影响不只是显示状态：模型或工具副作用可能已发生，调用者只能看到旧状态；长期占用活跃槽位会降低服务容量。不能为了让状态漂亮而重新执行任务，也不能把持久化错误改成返回成功。

建议由任务 owner 持有 ExecutionFinishedPendingCommit 等明确状态和有界的结果提交恢复流程，保证真实结果在耐久提交前不会从唯一内存责任者消失。持久化持续不可用时停止新受理、暴露存储故障并保留可恢复材料。结果与 outbox 在同一可恢复提交中发布；回调投递状态保存失败保持至少一次语义并安全重试。明确无法保证的断电窗口与未知副作用核对流程。

验收：执行完成时磁盘满/路径错误/rename 失败/维护中、投递成功但状态写失败、重试状态写失败，随后磁盘恢复。应保存原结果并完成可解释终态，绝不重新生成；没有永久 running、无 owner 的提交待办或伪 delivered。

### R3-06：outbox 不在总量和字节预算内

**P2；E2。**

证据：ExternalChatAsyncJobStore 的 tryAccept 第 128–146 行只检查 isExecutionActive；第 63–64 行把待回调结果列为受保护；pruneTerminalHistoryLocked 仅裁剪不受保护记录。

本轮以 maxActiveJobs=1、maxTerminalHistoryJobs=2 调用实际 store，依次受理 40 个任务并记录完成结果但不投递。40 个 outbox 任务全部保留，新受理持续成功。保护未交付结果是正确方向；问题是没有与该承诺配套的总待交付条目/字节预算，不能用活跃数或历史数解释真实占用上限。

当前回调有有限尝试，不应写成“正常网络下所有任务永远增长”。但在回调停滞、批量完成、重投或时钟变化期间，积压可以远超两个配置值；每次又序列化整个 map，结果正文大时放大内存、写盘和锁持有时间。触发需要已认证请求及相应任务吞吐，并非匿名者可直接写无限记录。

建议在受理时同时预约执行容量、预期结果/队列预算，并定义无法预测结果大小时的硬上限及明确错误。outbox 满时拒绝新受理，不能淘汰已有受理承诺；将任务状态/outbox 以现有事务存储增量更新。按字节、条目、最老待交付年龄与提交耗时监测，不只统计 running。

验收：只剩最后一个结果名额时并发受理、回调持续不可达、大结果、manual redelivery、时钟变化和重启。预算不超约定，已有结果不丢，新请求在产生副作用前得到明确背压。

## 6. 网络路径与凭据身份

### R3-07：HTTP proxy 不使用目标主机的 pinned DNS

**P1；E2-M + E1；真实 SSRF 利用 V。**

证据：[LocalWebServer.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/features/chat/webview/LocalWebServer.kt) 第 79–85 行仍 applyKiyoriNetworkProxy，958–967 行仅在新 client 上替换 Dns；[WorkspaceServerSecurity.kt](../../../apps/android/src/main/java/com/kiyori/feature/chat/webview/workspace/WorkspaceServerSecurity.kt) 第 166–191 行；[KiyoriNetworkProxyManager.kt](../../../apps/android/src/main/java/com/kiyori/platform/network/KiyoriNetworkProxyManager.kt) 第 1464–1467 行保留 scoped proxy selector。

机制实验使用真实 createPinnedValidatingDns 和 OkHttp：目标合成域名绑定允许地址，client 配置到本机 HTTP proxy fixture。proxy 收到 `http://public.example.invalid/target` 形式的绝对请求并返回 SYNTHETIC；目标 Dns 的计数为 **0**。实验没有让 proxy 访问任何真实私网服务，只证明该请求路径未使用客户端目标 DNS。

所以直连防 rebinding 有实际改善，但不能宣称替换 Dns 后所有代理模式都受同一地址策略约束。实际目的地可能由 HTTP/SOCKS 代理、CONNECT 路径或代理核心的 DNS/规则决定。利用仍要求可信工作区发起目标请求、攻击者控制相关名称/路由及代理能到达禁区，不能省略这些条件。

建议明确每种出站路线的策略执行点：直连约束真实连接地址；代理由可信代理执行同等策略，或为此能力提供不绕过地址约束的受控路线。保留产品用户选择的代理语义，不得擅自全局 DIRECT、换节点、取消证书校验或裸 IP 破坏 Host/SNI。若某模式不能证明约束，明确拒绝该模式的请求并告知原因，选型需维护者确认兼容合同。

验收：DIRECT、HTTP proxy、HTTPS CONNECT、SOCKS、系统代理及项目实际 Mihomo 模式；记录最终连接目标和策略拒绝证据，覆盖混合 A/AAAA、重试与重定向。只断言 Dns.lookup 返回公网 IP 不能关闭此项。

### R3-12：目标 Cookie 刷新没有生产消费者，多跳策略启用后也不安全

**P2；未接线 E1，可选 provider 路径 E2；不作当前生产泄漏结论。**

证据：[BrowserDownloadSupport.kt](../../../apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadSupport.kt) 第 2262–2279 行创建 transport 时没有传 targetCookieProvider；[BrowserDownloadTransport.kt](../../../apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserDownloadTransport.kt) 第 232–305 行在多跳中一直传 initialOrigin；[OutboundCredentialPolicy.kt](../../../apps/android/src/main/java/com/kiyori/platform/network/OutboundCredentialPolicy.kt) 第 108–123 行同源直接返回现有 headers，否则剥离并取目标 Cookie。

正式回归中的目标 Cookie 来自测试注入的 lambda，不能证明 Android 实际下载会为目标站点取登录态。生产未接入时，原站凭据剥离是有效的；但目标站点需要当前 profile 的合法 Cookie 时会缺认证。这是声明和真实接线之间的缺口，普通无登录 CDN 不一定受影响。

如果后续按当前接口直接接线，还会遇到多跳错误。本轮用实际 transport 注入合成 provider，路线 A→B→A：第一跳得到 B_ONLY Cookie；第二跳用 initialOrigin=A 判断返回 A 是同源，直接保留已变成 B 身份的 headers，A 最终收到 B_ONLY。完整本机实验已复现。**当前生产构造器的 provider 为空，因此不能把这个注入实验写成生产已经泄露 B Cookie。**

建议先给 headers 明确当前所属 origin/profile，而不是一边改变内容一边继续声称属于 initialOrigin；每一跳从上一步身份进行剥离/重取。再由浏览器 profile owner 接入合法目标 Cookie，明确后台下载、原 session 消失、隐私模式和 profile 切换的规则；禁止借用“当前活动标签”的另一个账号。HLS 子资源及 probe.effectiveHeaders 一并使用同一身份合同。

验收：生产构造器的真实 profile 取 Cookie 路径，以及 A→B、A→B→A、A→B→C、同源、降级和 session/profile 失效。各 origin 只能收到自己的 Cookie；跨站原始认证头仍不回流，目标登录下载保持正常。

## 7. 回合结果与前端状态

### R3-08：专属 receipt 仍未携带专属最终消息

**P1；E1；真实并发/背压现场 V。**

证据：[WebChatHttpBridge.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/WebChatHttpBridge.kt) 第 1216–1253 行已正确使用受理 receipt；第 1358–1375 行等待终态超时后调用 awaitFinalState(chatId)，正常终态又调用 latestAssistantMessage(chatId)。该方法第 1879–1897 行从聊天最近十条里挑第一条 ai，没有 submission/turn/message 身份过滤。[ChatTurnSubmission.kt](../../../apps/android/src/main/java/com/kiyori/platform/services/core/ChatTurnSubmission.kt) 只有 turnId、streamDeferred 和 terminalStateDeferred。

可达时序：A 的 owner 已完成并允许同 chat 的 B 开始，A 的 HTTP 消费者因网络/管道背压尚未完成最终投影；B 的消息已经持久化，A 再查 latestAssistantMessage 得到 B。即使 A 的终态 Deferred 正确，也不能证明“chat 最新消息”属于 A。timeout 回到全局 processing state 又重新引入另一代回合状态的依赖。

这不是对新受理锁的否定：Busy/Accepted 与专属 stream 已解决原来很大一部分猜测问题。剩余问题是终态结果身份没有贯穿到底。新增正式并发测试调用的 ChatTurnAdmissionCoordinator 在生产 MessageProcessingDelegate 中没有作为 owner 使用；生产另有 admissionLock 实现，因此该纯协调器测试不能单独证明真实提交、摘要、取消和收尾链路正确。

建议由真实回合 owner 在原持久化确认后完成 receipt 的终态快照，含稳定 message ID/回合关联和成功/失败/取消事实。HTTP 查询必须限定本次身份；超时返回本次提交未确认/查询本次状态，不回到全局“当前回合”。不新增另一套权威历史仓储，不用延长 timeout 或锁住整个聊天直到慢客户端断开来掩盖身份缺口。

验收：A 完成、HTTP 人为背压、B 完成后才放行 A；断言 A 的 delta、done、取消、错误都属于 A。加摘要等待、busy、receipt 超时、客户端断连及服务重建，验证实际生产 delegate/Room writer，而不是只测试平行的纯协调器。

### R3-09：消息定位入口仍能覆盖新会话、注销新令牌

**P2；E2。**

证据：[ChatViewModel.ts](../../../apps/web-chat/src/ui/features/chat/viewmodel/ChatViewModel.ts) 第 1774–1788 行 revealMessageForCurrentChat，await revealMessageWindow 后直接 setMessages；catch 不传 expectedToken 调用 handleApiFailure。对比第 993–1028 行已经加守卫的 loadNewerMessages。

本轮从当前 TS 文件提取实际定位函数、移除类型后执行，网络用可控 Promise 替代。A 发起定位，当前可见列表已切 B，再返回 A，列表被整体替换成 A-late。第二个实验使用实际 handleApiFailure，令 tokenRef 已是 NEW_TOKEN，让旧定位返回 401；由于调用没有 expectedToken，当前 token 被清空。没有重写算法，也没有假装启动浏览器。

修复 newer-page 的成功案例已独立重跑，应保留。问题是代际政策仍按函数局部补丁扩散；选择器、刷新和其他操作的相同模式应一起盘点，但没有逐项复现的分支不在本报告冒充已证实漏洞。

建议把消息窗口定位、分页、加载都纳入统一请求上下文，成功、错误、finally 校验 token/chat/operation generation；401 只影响发起它的有效凭据代际。Abort 用于释放资源，不能代替状态守卫。

验收：A→B→A、旧定位晚成功、旧 401、新 token 已登录、定位与普通分页并行。可见消息、分页标记、滚动模式和令牌均不得被旧请求改写；验证实际函数/组件状态。

## 8. 配置恢复、文件分享、附件与诊断

### R3-10：原文备份失败仍重置损坏配置

**P2；实际恢复 API E2；并发覆盖风险 E1。**

证据：ModelConfigManager 第 237–251 行 backupAndResetCorruptedConfig 把备份写入放进 runCatching.getOrNull，随后无条件 resetCorruptedConfig；第 255–271 行直接写入 fresh config。UI [ModelConfigScreen.kt](../../../apps/android/src/main/java/com/kiyori/feature/settings/screens/ModelConfigScreen.kt) 第 348–357 行调用该流程，备份为空仍可以显示已恢复。

本轮用实际 ModelConfigManager、内存 DataStore 接口实现和 mock Context 的资源/路径（不使用真实用户配置），将 filesDir 指向一个普通文件。原文备份写失败，API 返回 backupFile=null，却已覆盖唯一的损坏原文。文件操作和产品恢复方法真实执行；不据此宣称验证了 Android DataStore 的磁盘损坏恢复。

另外，读取原文、写备份和重置不在同一个记录级 CAS 中。用户确认界面打开后若记录已修复或被别的操作改变，当前方法没有要求“仍等于已确认损坏的那份原文”，可能覆盖新值。原始配置读取的其他消费者仍通过 displayConfig 使用 fallback，也不能只凭编辑页有 banner 就宣称运行时已全面区分 Corrupted。

建议备份失败就停止重置并保留原文，向用户给出可操作的错误；保存成功且可复读后，以预期原文/修订 CAS 完成显式重置。必要时把待恢复副本和状态放在同一 owner 的事务内。用户明确选择放弃原文的操作应是独立确认，不能由 I/O 异常暗中替代。

验收：路径异常、无空间、写/同步失败、备份存在但读不回、确认后配置变更及正常恢复。失败不丢原文，CAS 冲突不覆盖新配置，UI 不显示伪备份成功。

### R3-11：敏感原文副本绕开原备份排除路径

**P2；E1；实际系统备份/跨设备行为 V。**

证据：ModelConfigManager 第 242–244 行把完整 rawJson 写到 `files/Kiyori/errors/corrupted_model_config_*.json`；[backup_rules.xml](../../../apps/android/src/main/res/xml/backup_rules.xml) 和 [data_extraction_rules.xml](../../../apps/android/src/main/res/xml/data_extraction_rules.xml) 排除 model_configs.preferences_pb 等原 DataStore 路径，没有排除该新 errors 副本；Manifest 当前 allowBackup=true。

损坏 JSON 仍可能包含可恢复的 API Key、端点和其他秘密。新增明文副本扩展了秘密的存储与系统备份候选面；对原 DataStore 的排除不会自动传递。FileProviderShareGuard 已阻止 errors 分享，这是有效防护，但它与系统备份规则是不同出口。

没有实际读取用户 key、执行系统云备份或证明私密内容已外流。风险取决于是否触发该恢复流程、原文内容以及设备/备份配置。用户原始快照是否允许显式携带这类副本也应单独定义，不能默默继承系统 XML。

建议把恢复原文当作秘密存储，使用既有设备加密/noBackup owner、最小保留时间和显式删除流程；必要的跨设备恢复需另有用户可理解的加密导出协议。补充所有出口的合成敏感值检查，不只给新文件追加一个永远增长的路径黑名单。

验收：产生损坏配置恢复副本后，盘点自动备份、设备迁移、原始快照、分享、日志和扩展导出。设备绑定副本不会悄悄进入无预期的出口，清理保留策略有证据，原文仍能按授权恢复。

### R3-13：附件打开仍直接授予内部文件 URI

**P2；E1；跨 App 实际授权 V。**

证据：[AttachmentViewerDialog.kt](../../../apps/android/src/main/java/com/kiyori/feature/chat/components/attachments/AttachmentViewerDialog.kt) 第 145–150 行把 attachment.id 解释为已有 File，第 385 行进入 openFile，第 428–439 行直接 FileProvider.getUriForFile 并附 FLAG_GRANT_READ_URI_PERMISSION。[file_paths.xml](../../../apps/android/src/main/res/xml/file_paths.xml) 仍包含整个 files 根；[FileProviderShareGuard.kt](../../../apps/android/src/main/java/com/kiyori/platform/storage/FileProviderShareGuard.kt) 没有成为此调用的消费者。

如果附件路径指向本应受 guard 保护的 files 内数据，用户点击外部打开后，该入口仍可能创建并授予 URI。provider 非 exported 是真实防护，因此这不是匿名外部 App 任意读私有目录；还需要附件路径进入界面、用户操作和目标接收应用。固定临时相机文件等受控 FileProvider 用途不能仅因使用 API 就被判为漏洞，本轮已排除这类搜索误报。

建议用统一授权服务覆盖真正接受可变文件路径并向外部授权的入口，包括附件打开；允许导出副本和合法用户文件，私有事实通过 owner 生成明确导出物。不因拦截分享破坏应用内部查看，不以删除整个 FileProvider 功能代替修复。

验收：保护目录中的合成文件经附件打开应被拒绝，普通导出附件和相机临时文件保持正常；覆盖真实 canonical 路径、同名普通文件、符号链接及实际接收端读权限。

### R3-14：已交给回合的上传文件仍被缓存 TTL 删除

**P2；store E2，消费链 E1。**

证据：[WebChatUploadQuotaStore.kt](../../../apps/android/src/main/java/com/kiyori/integration/http/WebChatUploadQuotaStore.kt) 第 84–99、132–141 行 get/查询配额都会按 createdAt 删除过期文件；WebChatHttpBridge 第 1194–1214 行只取 AttachmentInfo 并冻结列表，没有 acquire/transfer；[AIMessageManager.kt](../../../apps/android/src/main/java/com/kiyori/runtime/chat/AIMessageManager.kt) 第 299–309 行普通附件直接把原 filePath 写入引用。

实际实验提交一个合成上传，get 得到将交给聊天的 AttachmentInfo，然后推进注入时钟超过 TTL，调用无关 currentOccupiedBytes；原路径文件被删除。测试使用 100ms 合成 TTL，不声称实机默认如此；生产默认为 30 分钟。

未使用上传过期后拒绝新提交是合理行为。缺口是“已接受消费”和“未使用缓存”没有不同生命周期：接近过期时提交、长任务稍后读文件或历史重新打开，路径会失效。已经打开的文件描述符未必因删除立即中断，不能泛称任何在途读取立刻失败；风险是后续重新打开或还没开始读取。

建议接受回合时把附件转移/复制到已有工作区或产物 owner，并在耐久确认后释放上传缓存；或使用有上限、可恢复的消费者租约，不能永久 pin 泄漏磁盘。TTL 只回收无引用缓存，删除和配额释放都应与真实文件占用一致。

验收：上传后接近 TTL 提交，执行中跨 TTL，另一个上传触发清理，模型/工具延迟读取，历史打开与回合取消；未消费对象按期回收，已接受引用保持有效，任务结束后无残留永久占用。

### R3-16：崩溃诊断在脱敏前持久化原文

**P2；实际 store 方法 E2；Android 原子文件实现和系统备份 V。**

证据：[GlobalExceptionHandler.kt](../../../apps/android/src/main/java/com/kiyori/platform/util/GlobalExceptionHandler.kt) 第 14–19 行将原始异常直接交给 createFatalReport；[CrashReportStore.kt](../../../apps/android/src/main/java/com/kiyori/platform/util/crash/CrashReportStore.kt) 第 27–43 行只做异常格式化，第 55–80 行只截断后写盘，第 187–200 行序列化并写入 AtomicFile；[KiyoriLogTextFormatter.kt](../../../apps/android/src/main/java/com/kiyori/platform/logging/KiyoriLogTextFormatter.kt) 不执行脱敏。updateReport 也没有写入前的敏感字段规范化。

实验用实际 KiyoriLogTextFormatter 生成含 `password=<合成值>` 的异常文本，确认当前 KiyoriLogRedactor 能清除它，再调用实际 CrashReportStore.createReport。Context mock 只提供独立临时目录；AtomicFile 的构造通过 Mockito 替换为该目录的普通文件读写，真实记录构建、JSON 编码、文件锁及 store 流程保持。生成的报告对象和磁盘 JSON 都包含合成原值。实验没有触发真实崩溃、读取用户凭据，亦不证明 Android AtomicFile 的耐久行为。

有效防护是报告位于应用私有目录、最多保留 5 份，而且展示/导出另外调用诊断脱敏器。它们没有改变“秘密已先进入普通 files/crash-reports”的事实。异常消息、系统退出描述和播放器日志可能带 URL、认证头或请求片段；只有出现这类内容才产生具体秘密副本。当前系统备份 XML 未专门排除 crash-reports，但未执行系统备份，不能声称已上传或外泄。

建议在 CrashReportStore 的统一写边界，对 create、update、状态更新重写都使用已定义的结构化敏感字段合同；异常先有界格式化，再按有界文本规则脱敏，保留错误类型、帧与关联 ID。对历史原文的处理应是可审查迁移或清理策略，不能无声改写用户唯一诊断证据。确需保留额外原始证据时，用独立、明确授权且设备加密的诊断流程，不能把普通崩溃当作授权。为报告、附件和系统备份分别定义保留/出口规则。

验收：合成 Authorization、Cookie、JSON 密钥、URL 签名分别出现在 throwable、cause、playerJournal、exitDescription、processStateSummary 中；检查**实际磁盘 JSON**、更新后记录、历史记录及各导出面。所有不允许保留的值都不能先落盘再仅在 UI 隐藏，非敏感堆栈仍可用于定位问题。与 R3-17 分别关闭：修好导出不能代替持久化治理。

### R3-17：崩溃导出仍会泄露转义 JSON 值尾部

**P1；实际展示/导出投影 E2；外部接收现场 V。**

证据：[KiyoriDiagnosticRedactor.kt](../../../apps/android/src/main/java/com/kiyori/platform/logging/KiyoriDiagnosticRedactor.kt) 第 6 行使用 `"[^\"]*"` 形式匹配双引号值，没有识别 JSON 转义；[CrashReportViewModel.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/error/CrashReportViewModel.kt) 第 32–41 行的 CrashReportDetails.exportText、exception 等消费这套规则；[CrashReportActivity.kt](../../../apps/android/src/compatibility/java/com/ai/assistance/operit/ui/error/CrashReportActivity.kt) 第 112、126 行将 exportText 交给复制/分享，保存同样使用该投影。

最小输入为一条含转义引号的合成 JSON：

```json
{"api_key":"HEAD\"SYNTHETIC_DIAGNOSTIC_TAIL_2468"}
```

本轮实际创建 CrashReportRecord，再读取 CrashReportDetails(record).exportText；结果仍包含完整合成尾部。作为对照，同一输入经过已整改的 KiyoriLogRedactor 后不含该尾部。这证明 R2-20 的有效修复只到达普通日志消费者，另一套诊断脱敏器仍保留相同根因。没有实际调用系统剪贴板、分享目标或发送给任何人。

触发前提是异常/播放器诊断等进入报告的文本含相应敏感值，且值含转义引号等该规则处理错误的结构；随后用户查看、复制、保存或分享报告。不能把它描述成匿名网络读取任意凭据，也不能认为用户主动分享诊断就同意分享秘密。Logcat 预览/导出和 Compose DSL 失败面板也消费该类，需一并验证；普通 KiyoriLogger 已先脱敏的行不因此自动重新泄露。

建议复用唯一秘密识别策略，诊断层可在其上增加路径/个人信息规则，但不能维护另一份更弱的密钥正则。优先结构化字段脱敏，再处理混合文本；准确处理 JSON 转义、单引号日志和 URL，保持长度预算、幂等性及可诊断性。不以“把全部错误文本清空”、隐藏分享按钮或更短截断关闭问题。

验收：实际 CrashReportDetails、复制/保存/分享消费者、Logcat 和失败面板运行同一组合夹具，覆盖转义引号、连续反斜杠、Unicode 转义字段名、嵌套 JSON、截断输入、大小写和多行。必须给出磁盘/显示/导出分别的结果；不要求正则猜出任意没有上下文的随机字符串秘密，但已声明支持的字段和值编码必须一致。

## 9. 虚拟文件读取、图片素材与扩展覆盖

### R3-15：元数据失败后的 GET 仍无界读取正文

**P2；E1；真实后端内存 V。**

证据：LocalWebServer 第 544–572 行只在成功得到 FileInfoData 时检查 size；元数据失败的分支仅对 HEAD 返回错误。GET 继续第 574–595 行 read_file_binary，获得整个 Base64 字符串后，第 597–605 行才按估算长度拒绝或解码。

所以 HEAD 不再读取整文件是有效修复，但 GET 的内存上限没有完整下沉到读取器。未实现/失败的 file_info、返回未知大小，或 stat 后文件变大时，都可能先分配巨量工具结果与 Base64，再发现超限。后置拒绝能避免部分解码分配，不能撤回已经占用的正文内存。

建议虚拟文件 owner 提供有界读取/流或范围读取，并在底层达到预算时停止；metadata 无法确认时明确报错或使用已授权且同样有界的接口，不能无声退回完整读取。GET、HEAD、Range 和取消在各环境分别定义能力，限制与用户提示一致。

验收：file_info 失败、未知大小、stat 后增长、后端返回错误类型、超大正文及取消；证明在分配完整 Base64 之前停止。真实 SAF/repo/Linux 后端需测峰值内存，本轮没有用静态字数推算 PSS 结果。

### R3-18：损坏图片草稿保留清单，素材却可能被其他操作 GC

**P1；实际 store 方法 E2，生产触发调用链 E1；设备图片编辑 V。**

证据：[ImageDraftStore.kt](../../../apps/android/src/main/java/com/kiyori/data/imageprocessing/ImageDraftStore.kt) 第 317–334 行仅为成功解码的草稿/备份登记素材引用；UnsupportedSchema 会安全返回并跳过 GC，但 Corrupted 被忽略。第 351–356 行永久删除未登记素材。第 362–368、406–410 行的水印预设/批量队列损坏还分别变为空列表/null，其 `.bak` 并没有参与这些读取。生产 [ImageEditorViewModel.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/imageprocessing/ImageEditorViewModel.kt) 第 1497–1500、1609–1613、1693–1698 行在删除水印、删除其他草稿或丢弃新编辑时调用 GC。

最小实验先实际 saveDraft 一个仅存在主清单、引用合成素材的文档。第一次 GC 返回 0，素材仍在，证明此文件的引用原本可识别。随后只截掉 JSON 的最后一个闭合字符，loadDraft 返回 Corrupted；再次 GC 返回 1，素材文件消失，损坏清单仍保留。整个过程只操作临时文本文件，不解码真实图片、不修改用户草稿。水印/队列的相邻路径为源码证据，没有把它们冒充已分别实验。

缺陷不在于 GC 应永久保留所有垃圾，而是把“无法建立引用集合”错误等同于“已经证明无引用”。用户可能还有可修复 JSON、较新或外部备份，但损坏草稿此刻独有的素材已被永久删除。触发无需用户确认删除那份损坏草稿，删除其他对象即可进入该扫描。有效防护包括未知高版本停 GC、活跃 session lease、成功解码 `.bak` 引用保护，应全部保留；它们不保护未打开且解码失败的独有引用。

建议让扫描返回 Complete / Incomplete / Unsupported 等明确状态；引用图不完整时停止破坏性回收并报告阻塞对象。需要回收空间时，使用有容量/保留期的可恢复隔离区或用户明确确认的损坏对象删除合同；不能直接永久清除，也不能用宽松正则解析坏 JSON 当成完整引用证明。预设/批量队列的损坏、备份恢复和替换失败同样应保持未知状态，不能先清空为“无任务”。

验收：仅主清单损坏、主/备都损坏、主损坏但备份缺少最新素材、未知 schema、队列/预设损坏、读取 I/O 失败，与删除其他草稿、批量导出和 lease 更新并发。原始可恢复素材在引用无法确认时仍可找回；正常无引用素材继续有界回收，显式彻底删除有准确清单，不能只通过禁用全部 GC 获得“测试通过”。

### 9.1 相邻领域的检查与未登记项

本轮进一步读取 MemoryRepository 的编辑、重建与检索调用链。曾检查“索引操作在数据库提交之前是否发布了未提交内容”的候选问题：当前 addMemoryToIndexInternal 第 499–510 行只使派生索引失效，并未发布新正文，且查询/写入共享 indexLock。没有把这一模式直接登记为数据污染缺陷。

有依据的性能机会是该文件第 696–748 行：findNearest 的 k 使用整个 availableCount，随后批量取所有实体并重新计算 cosine。应测量真实规模下的查询/锁持有/内存成本，再设计有预算候选集、过滤和重排，保留召回质量；不能未经质量评估只把 k 写死为一个小数。没有运行真实向量服务或大库，本轮将其作为优化候选，不混入 18 项缺陷。

扩展方面核对了前轮引擎身份释放和归档消费者；没有把所有直接 FileProvider 调用认定为任意分享，固定相机/安装临时文件有不同合同。账号、播放器、Office、阅读、图片生成本轮未开展完整协议/设备审计，不以“未发现”替这些领域签署通过结论。

工程方向继续以实际候选、任务身份、故障语义和恢复证据为核心。第二轮的 APK/性能路线仍可参考，但包体与设备性能需绑定本轮实际产物，不能复用旧哈希或把 Debug 当发行包。

## 10. 实验、命令与本轮验证

### 10.1 实验材料及隔离

材料位于本机 ignored `work/audits/enterprise_round3/`，不属于默认提交文件。所有故障注入只操作创建的临时目录；本机 HTTP fixtures 结束即关闭，没有公网攻击、持续后台服务或真实用户数据。

| 文件 | 作用 |
| --- | --- |
| baseline.py / baseline.json | 起点输入摘要与最终产品变化比较 |
| read.py | 定向带行号读取辅助，不修改产品 |
| audit.init.gradle | 把 ignored Kotlin 探针接入本地 test source set，Android Log 使用默认 stub |
| src/Round3DataProbeTest.kt | 5 项恢复日志、维护异常、候选校验负面探针 |
| src/Round3JobProbeTest.kt | 3 项 outbox、结果提交与上传 TTL 探针 |
| src/Round3NetworkProbeTest.kt | 2 项 HTTP proxy 和可选 Cookie provider 机制探针 |
| src/Round3ConfigProbeTest.kt | 1 项实际恢复 API 的备份失败探针；Context mock，DataStore 为内存接口实现 |
| src/Round3CrashProbeTest.kt | 2 项实际 store/导出投影探针；AtomicFile 以临时普通文件 I/O 替换，未执行设备崩溃 |
| src/Round3ImageProbeTest.kt | 1 项损坏草稿引用和真实 GC 探针；纯合成清单与素材 |
| web-probe.mjs / web-probe.log | 实际 TS 函数的 6 个正向条件和 2 个负面场景 |
| jvm-verification.log / jvm-final.log | 中断前首批 63 项及 65 项检查日志，保留原观察 |
| jvm-resume.log / jvm-complete.log / jvm-delivery.log | 恢复后 66、67 项和最终 72 项检查日志；最终含 4 项图片正式回归 |

没有把旧轮全部探针直接当作本轮成功测试：修复后应通过的是新的正向断言；第三轮新增负面断言清楚写出预期缺陷。交给其他机器时，不能假定 ignored 文件已随 Git 获得，本报告已保留关键输入/方法/结果，接收者应自行重建正式回归。

### 10.2 最终 JVM 结果

```text
WorkspaceServerSecurityTest          4 tests, 0 failures, 0 errors, 0 skipped
EnterpriseSecurityHardeningTest      9 tests, 0 failures, 0 errors, 0 skipped
ExternalChatRequestBodyReaderTest    6 tests, 0 failures, 0 errors, 0 skipped
Round2AuditVerificationTest         13 tests, 0 failures, 0 errors, 0 skipped
BrowserDownloadTransportTest        20 tests, 0 failures, 0 errors, 0 skipped
Round2DownloadVerificationTest       2 tests, 0 failures, 0 errors, 0 skipped
Round3DataProbeTest                  5 tests, 0 failures, 0 errors, 0 skipped
Round3JobProbeTest                   3 tests, 0 failures, 0 errors, 0 skipped
Round3NetworkProbeTest               2 tests, 0 failures, 0 errors, 0 skipped
Round3ConfigProbeTest                1 test,  0 failures, 0 errors, 0 skipped
ImageDraftStoreAndFaultTest          4 tests, 0 failures, 0 errors, 0 skipped
Round3CrashProbeTest                 2 tests, 0 failures, 0 errors, 0 skipped
Round3ImageProbeTest                 1 test,  0 failures, 0 errors, 0 skipped
TOTAL                              72 tests, 0 failures, 0 errors, 0 skipped
BUILD SUCCESSFUL in 1m 12s
345 actionable tasks: 15 executed, 330 up-to-date
```

58 项正式回归断言继续成立；14 项第三轮负面探针通过说明下列事实被复现。最终数量按 `build/android/app/test-results/testDebugUnitTest/TEST-*.xml` 逐文件核对，不仅取 Gradle 成功行；最终 13 组，零失败、错误和跳过。

```text
R3_OLD_DB_MOVED_WITHOUT_JOURNAL=true
R3_MISSING_BACKUP_REPORTED_RECOVERED=true
R3_CORRUPT_RECOVERY_RETURNS_NORMALLY=true
R3_INCOMPLETE_ROLLBACK_WRITES_REOPENED=true
R3_INVALID_SQLITE_WITH_MAGIC_ACCEPTED=true
R3_RESULT_COMMIT_FAILURE_LEAVES_RUNNING=true
R3_OUTBOX_EXCEEDS_ACTIVE_AND_HISTORY_LIMITS=40
R3_HTTP_PROXY_BYPASSES_PINNED_TARGET_DNS=true
R3_OPTIONAL_PROVIDER_RETURN_HOP_WRONG_COOKIE=true
R3_FAILED_CONFIG_BACKUP_STILL_RESETS=true
R3_SUBMITTED_ATTACHMENT_PATH_DELETED_BY_TTL=true
R3_CRASH_STORE_PERSISTS_UNREDACTED_SYNTHETIC_SECRET=true
R3_CRASH_EXPORT_ESCAPED_JSON_SECRET_SUFFIX_VISIBLE=true
R3_RETAINED_CORRUPT_DRAFT_ASSET_DELETED_BY_GC=true
```

Mockito 测试出现 JVM class sharing 提示；Node 出现 stripTypeScriptTypes experimental API 提示，它们属于本地探针环境，不登记为产品缺陷，也没有为隐藏提示修改构建规则。

### 10.3 前端与候选数据库实验

正向条件：2.4 MB 合块流与 8 KiB 拆块流均 7 个事件；done 后主动 cancel；缺终态 EOF 报错；非法 UTF-8 报错；旧 newer-page 不写入新聊天。两个负面场景：实际定位函数把 A-late 覆盖到 B 列表；旧定位 401 清除 NEW_TOKEN。前端实验替换 fetch/Promise/state setter，不等同于浏览器端到端验收。

伪数据库实验使用标准 sqlite3 在临时文件上执行 integrity_check，错误为 `file is not a database`；同形字节被产品目录 validator 接受。它没有包含真实数据库 schema 或用户记录。

### 10.4 可重跑命令

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*Round3*ProbeTest' --tests '*Round2AuditVerificationTest' --tests '*Round2DownloadVerificationTest' --tests '*BrowserDownloadTransportTest' --tests '*WorkspaceServerSecurityTest' --tests '*EnterpriseSecurityHardeningTest' --tests '*ExternalChatRequestBodyReaderTest' --tests '*ImageDraftStoreAndFaultTest' --init-script work/audits/enterprise_round3/audit.init.gradle --no-daemon --console=plain
node work/audits/enterprise_round3/web-probe.mjs
npm --prefix apps/web-chat run typecheck
.\.venv\Scripts\python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository . --write-catalogs
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
.\.venv\Scripts\python.exe -B work/audits/enterprise_round3/baseline.py --compare
```

探针命令依赖本机 ignored 材料。WebChat typecheck 与 formal readiness 本轮已通过；文档和最终 APK 核验见第 13 节。未执行 sync:android-assets，未改生成资源或现有锁文件。

## 11. 整改设计、依赖与验收矩阵

### 11.1 第一批：把恢复做成可恢复协议

优先 R3-01–04。单独修改 journal 字段或再加一层 try/catch 不足以解决问题，应先明确恢复何时运行、谁阻止打开业务 owner、每个文件状态如何耐久记录，以及终止后由谁恢复。启动早期执行更易证明 owner 尚未打开；运行期维护需要全部 writer/reader/open 路径和子进程协作，成本明显更高。

| 决策 | 方案 A | 方案 B | 选择依据 |
| --- | --- | --- | --- |
| 恢复窗口 | 正常运行前执行待恢复事务 | 活进程中进入维护模式 | 能否证明全部 owner 静默；用户流程、进程/后台复杂度与恢复 UI |
| 文件事务 | 逐路径 write-ahead 状态及可恢复切换 | 可行时按完整数据代际原子切换 | 文件系统/多目录边界、设备空间与旧数据可找回性 |
| 失败准入 | RecoveryRequired 拒绝普通开库/写 | 已证明完整回滚后重开 owner | 缺文件/损坏日志不能自动归为“无需恢复” |
| 候选校验 | owner 提供隔离校验/迁移 | 明确拒绝不受支持输入 | 不用统一 SQLite magic 冒充所有数据合同 |

建议的状态关系如下，图表示待实现合同，不是现有代码已达到的保证：

```mermaid
stateDiagram-v2
    [*] --> Validating
    Validating --> Rejected: 候选不兼容或超预算
    Validating --> EnteringMaintenance: 候选有效
    EnteringMaintenance --> Quiescent: 全 owner 排空并禁止重开
    Quiescent --> Replacing: write-ahead 状态已确认
    Replacing --> CommitConfirmed: 完整新代际验证并确认
    CommitConfirmed --> RestartRequired
    Replacing --> RollingBack: 执行失败
    RollingBack --> OldGenerationConfirmed: 完整旧代际验证
    RollingBack --> RecoveryRequired: 回滚不完整
    Replacing --> RecoveryRequired: 进程中止或状态不明
    RecoveryRequired --> RollingBack: 启动早期恢复
    OldGenerationConfirmed --> [*]
    Rejected --> [*]
```

失败/重启测试必须覆盖“正式文件第一次被改变之前”的准备阶段；没有日志的旧副本不能靠 UI 提示找回。清理属于协议最后阶段，删除失败不应使旧日志在新代际上错误回滚。

### 11.2 第二批：结果提交、背压与 receipt 贯通

R3-05/06/08 应共享执行身份设计，但继续复用现有任务/Room/回合 owner。受理耐久、执行结果待提交、结果已持久化、回调已发送、投递状态已保存分别是不同事实。结果写失败必须有仍负责它的 owner，不能为恢复结果再次执行工具。

为每个提交返回可查询的稳定身份和有界结果，终态引用其消息/快照；HTTP 是消费者，不持有第二份“当前回合”。慢客户端可以滞后，但不能改变结果归属或占住整个聊天直到它消费完成。outbox 满时在新受理之前背压，不删除未交付承诺。

### 11.3 第三批：网络/凭据与状态消费者闭环

R3-07 的关键是代理路线的实际策略执行点，R3-12 是 header 的 origin/profile 语义。先列 route/profile 矩阵和实际消费者，再决定接线；不能直接启用测试 lambda 形式的 Cookie 查询。

R3-09/13/14/15 的共同问题是消费者没有使用 owner 的完整合同：异步响应没有上下文，分享没有授权分类，附件没有消费租约，虚拟读取没有底层预算。应修真实消费者，不再用一个新 helper 的测试代表全链路接入。

### 11.4 第四批：诊断与素材回收的完整出口

R3-16/17 应审查写入前、展示前和导出前的实际消费者，并统一秘密识别策略；诊断展示所需的路径脱敏可额外存在，但不应弱化认证信息处理。报告对象、状态更新、播放器证据回填与旧记录读取都进入闭环。新增字段时由结构化分类默认决定是否可输出，不能等出现另一条泄漏样例才追加正则。

R3-18 的修复先明确“引用扫描不完整”的语义，再处理草稿、预设和批量队列。禁用整个 GC 会引入无限磁盘增长；自动删除坏清单又抹去恢复机会。优先保护未知引用并提供可恢复清理、清晰阻塞对象与有上限的隔离保留。将损坏数据、残留数据和可删除垃圾分别表示，不能都投影为 empty/null。

### 11.5 最低验收矩阵

| 问题组 | 必测正向 | 必测失败/并发 | 关闭信号 |
| --- | --- | --- | --- |
| R3-01 | 各 writer 在正常状态可用 | 维护期间已有/新写、重开、失败回滚 | 所有影响 owner 有准入证据；不完整恢复始终封锁 |
| R3-02/03 | 新/旧完整代际分别可确认 | 每步终止、坏日志、缺副本、清理失败 | 启动只打开已确认代际，无模糊“成功” |
| R3-04 | 各支持 owner 的历史快照 | 正确魔数假库、错 schema/WAL/配置 | 所有候选验证先于正式修改 |
| R3-05 | 执行→结果→回调 | 结果与投递状态写失败后恢复 | 原结果可恢复，无重复执行/永久 running |
| R3-06 | 正常排队和投递 | outbox 最后预算并发、停滞、大结果 | 条目/字节有硬边界，受理承诺不被删除 |
| R3-07 | 各支持代理正常访问 | 目标地址变化、CONNECT/SOCKS、代理重解析 | 最终目的地受实际策略约束 |
| R3-08 | 同 chat 连续两回合 | A HTTP 背压后 B 完成、超时/取消 | A 全部事件与终态只属于 A |
| R3-09 | 定位、分页、换 token | A→B→A、旧成功/401/finally | 无旧上下文状态回写或注销 |
| R3-10/11 | 原文保存、显式重置、恢复 | 备份失败、CAS 冲突、出口盘点 | 原文不丢，秘密无未授权副本出口 |
| R3-12 | 目标 profile 登录下载 | A→B→A、失效 session、降级/CDN | 生产接线有证据、Cookie 从不跨 scope |
| R3-13 | 普通附件外部打开 | 实际保护路径、符号链接、接收端 | 每个可变路径授权都执行统一规则 |
| R3-14 | 未用缓存过期、已用附件可读 | 接近 TTL 受理、延迟读、取消/历史 | 消费与回收有明确交接，容量有界 |
| R3-15 | 各环境 HEAD/GET/Range | stat 失败、变化、超大、取消 | 完整正文分配前预算能停止读取 |
| R3-16 | 普通堆栈、播放器证据和更新 | 合成秘密落入各字段、原记录重写 | 磁盘与备份候选中无不允许保留的原值 |
| R3-17 | 正常诊断仍能查看/复制/导出 | JSON 转义、混合文本、截断、多层 cause | 所有实际出口使用同一正确密钥规则 |
| R3-18 | 正常孤立素材回收、正常 lease 保护 | 坏清单/坏备份、队列/预设损坏、并发删除 | 未知引用不被永久删除，清理仍有容量边界 |

## 12. Gemini 交接与关闭规则

### 12.1 建议的直接任务文本

> 先读取当前 AGENTS.md、CONTEXT 和 `03_third_round_audit.md`。第三轮基线是 HEAD `97b6c0005543c8a43988a7fa2e1207ce8495489b` 加未提交第二轮整改工作区，不能只 checkout 同一个 SHA 就声称复现了当前代码。保留现有用户改动和已经有效的安全修复。先独立复现 R3-01–05，再按恢复协议、结果/receipt、网络与消费者生命周期分批整改；R3-16–18 的诊断和素材数据保留也进入高优先级批次。R3-12 只有注入可选 Cookie provider 才复现返跳泄漏，生产尚未接入，禁止夸大为当前泄漏，也禁止照现接口直接接线。每批提供修复前失败/修复后通过的实际行为证据、完整消费者、兼容/数据保留/回滚设计。不得以 helper 单测、吞错、延长超时、全局 DIRECT、删功能或新建第二状态源关闭问题。真机/代理/崩溃/Release 缺证据就保留 verification_pending。工程优化按第14节先测量再决定，不把建议当成已存在缺陷。实施、提交推送、设备和部署范围以维护者当前明确授权为准。

### 12.2 逐项交付要求

每项保留：起点源码身份、触发输入/时序、根因及唯一 owner、影响消费者、方案取舍、数据/接口兼容、失败恢复方式、修复前后行为证据、最终 APK 身份与未做现场验证。可以判“不成立”，但必须指出当前实现中阻断触发链的实际条件，不能只引用旧的通过数量。

关闭 R3-01–04 必须做可恢复的小库/配置往返和逐步骤终止，不仅测一次正常 ZIP；关闭 R3-05/08 必须证明执行/回合终态身份，不能只看页面最后有一条文字；关闭 R3-07/12 必须观察实际连接/请求头，不能只测试纯地址函数；关闭 R3-09/13/14/15 必须执行真实消费者。

建议建立一批可重复的合成故障夹具并进入正式测试，继续保持测试断言与实现结构独立。不要把“14 项负面探针都通过”直接复制成整改验收；修复后这些负面断言理应失败，需改成正确行为断言。18 项发现不是一项一个探针的机械对应：一项可能需要多个故障点，一次实验也可能支持同一根因的多个证据层次。

## 13. 实际产物、最终树与剩余边界

### 13.1 本轮交付检查

| 项目 | 结果与含义 |
| --- | --- |
| 正式准备 | PASS：身份、固定输入、工具链/CI 合同；不是功能验收 |
| WebChat typecheck | PASS；未修改或重新同步前端资源 |
| 定向 JVM | 72 项，0 失败/错误/跳过；58 正式回归 + 14 负面探针 |
| 前端实验 | 6 正向条件成立，2 负面场景复现；非浏览器现场 |
| 文档/目录/链接 | PASS：640 个 Markdown 文件、0 问题；派生目录仅补第三轮入口 |
| 串行 Debug / APK 身份 | PASS：1m 8s；429 任务，38 执行、391 复用；实际身份见下表 |
| 完整 APK 审计 | PASS：独立当前配置 keystore 公共证书锚点、签名、ZIP/ELF 16 KB、native/DEX/辅助输入等合同 |
| 产品输入摘要对照 | PASS：HEAD 未变，起点产品输入字节无变化；未改产品代码 |

本轮串行 Debug 日志为 ignored `work/audits/enterprise_round3/assemble-debug.log`。包任务部分为 UP-TO-DATE 属于正常复用；随后完整审计读取的是实际 APK，不能把“本轮重新执行了 assemble”写成“每一条源码重新编译”。

| 产物属性 | 实际观察 |
| --- | --- |
| 路径 | `build/android/app/outputs/apk/debug/app-debug.apk` |
| 大小 | **569,038,976 bytes，542.68 MiB** |
| SHA-256 | `a84f6b0c21dfb4afd41c81a20495e75b3990624fbb015e53f3ed8741766bcf89` |
| 身份 | `com.kiyori / versionName 0.1.0 / versionCode 1` |
| SDK / ABI | minSdk 26、targetSdk 36；arm64-v8a |
| 签名 | V2 单 signer；与当前本地配置 keystore 导出的公共证书一致 |
| 公共证书 SHA-256 | `d6c7f39104454f2ce8842d45cc2d1b9247999a87fbbe0e0b69692571dc44fd1e` |
| Native / DEX | 88 个 native library 条目；50 个 DEX；native 单 C++ runtime、动态符号/JNI 及 ZIP/ELF 16 KB 等合同通过 |
| 审计证据 | ignored `work/audits/enterprise_round3/apk-audit.json` 与 `final-artifact-summary.json` |
| 设备 | `deviceVerified=false`；没有安装、启动或用户体验结论 |

公共证书由 `ExportConfiguredSigningCertificate.java` 从当前配置 keystore 只读导出，未输出配置、密码或私钥；不是从待验 APK 抄一个 digest 自证。它说明产物符合该本地签名配置，不证明正式发行资格或商店信任。工具选择最初因 Shell Java 为 21 而被审计器拒绝；改用仓库 `select_gradle_jdk.ps1 -ManagedOnly` 返回的固定 `27.0.1.0.2+1` 后通过，没有放宽校验、安装 JDK 或修改系统 current。Gradle Wrapper 自己已选择固定 JDK，因此前面的构建结果不受该 Shell 审计环境差异否定。

可复跑的完整审计入口（需保留本机合成材料及当前已授权的配置读取条件）：

```powershell
$env:JAVA_HOME = & .\tools\android\select_gradle_jdk.ps1 -ManagedOnly
$auditSignerHash = & "$env:JAVA_HOME\bin\java.exe" work/audits/enterprise_round3/ExportConfiguredSigningCertificate.java
.\.venv\Scripts\python.exe -B tools/android/audit_android.py build/android/app/outputs/apk/debug/app-debug.apk --expected-certificate-sha256 $auditSignerHash --report work/audits/enterprise_round3/apk-audit-rerun.json
```

report 路径必须是未存在的新文件，审计器拒绝覆盖旧证据。首次误选默认 debug keystore 路径时没有找到该文件，随后按 Gradle 实际 signingConfig 解析当前配置；没有创建、替换或修改任何 keystore。

### 13.2 尚未执行的验证

未运行真机/MuMu、真实多进程恢复、硬断电、完整 Room/其他 owner 历史迁移、真实代理核心 DNS 重解析、外部 App 授权接收、系统云备份、全量大库和长期性能测试。未调用真实模型/向量产品上游，未操作任何生产服务、账号、远端仓库或 CI 配置。Release/R8、发行签名信任锚、安装升级和第三方依赖最新 CVE/许可证全量审查不在本轮已验收范围。

本轮源码结论与本地实验不需要向外部模型发送项目代码；任务日记仅按既定授权使用 remote_redacted 内容维护索引，未发送原始日志、探针代码、配置、用户数据或原始日记。第二轮官方机制参考保留于其报告，本轮新增网络结论直接由本机工具行为证明。

### 13.3 交付状态

第三轮审计的完成条件是报告、证据、文档与本地构建核验齐备；产品整改是另一项工作。本轮不覆盖、暂存或提交第二轮实现。最终应保留完整既有工作区和第三轮文档，按基线清单核验所有产品输入没有被本轮修改。

收尾实际变更只涉及第三轮报告、专项索引与 docs/CATALOG 派生入口；第二轮报告、产品源码、正式测试及 `.agents/project-memory` 保持恢复起点已有字节。探针、日志、公开证书和摘要仅位于 ignored `work/audits/enterprise_round3/`。未修改根 README/CONTEXT、锁文件、工具链或 CI；无 commit、push、fetch、部署、安装或设备变更。工作区仍有第二轮未提交实现，不能描述为干净。

## 14. 企业级建设的具体工程路线

### 14.1 先定义产品承诺，再选择工程投入

“企业级”在本项目中的可验证含义，应首先是用户数据可保留、任务执行可解释、权限可撤销、资源有边界、失败可恢复、交付可追溯。它不自动要求把个人 Android 应用改成微服务、增加多租户服务端、提高产品版本号或引入新框架。那些改变需要真实使用场景和独立决策。

第一、二轮的 O01–O12、G01–G12 保留为广泛候选；本节基于第三轮新证据把它们收敛为具体工作包。除对应 R3 缺陷外，下列均为**设计/优化建议**，没有已测得的收益承诺，也不计入 18 项发现。实现前确认相同能力是否已由现有 owner 持有，避免新增第二数据源。

| 工作包 | 现有依据 | 预期交付 | 风险与完成信号 |
| --- | --- | --- | --- |
| E01 数据分级与恢复协议 | R3-01–04/10/11/18 | 一份按 owner 的数据清单、恢复状态机、逐步骤中断夹具 | 不能仅正常恢复一次；每种受支持数据都有完整新/旧代际证明 |
| E02 端到端执行身份 | R3-05/06/08，既有 AI/工具账本 | 受理、执行、结果提交、投递的单一关联合同 | 不重做未知副作用；慢客户端不改变结果身份 |
| E03 有预算的知识检索 | MemoryRepository 全量 k 和锁内重排 | 可复跑语料、召回/延迟/内存对照、候选预算方案 | 不能以牺牲召回质量换取表面速度 |
| E04 代表任务性能基线 | 已有进程分流和延迟初始化，多 native 引擎 | 启动、交互、取消、多进程 PSS/温升证据 | 先定位再改；Debug 与可发布优化构建分开比较 |
| E05 制品与运行输入治理 | 实际 APK、固定 native 输入、Release 关闭裁剪 | 组成/来源/许可证清单、体积预算、兼容 Release 夹具 | 不删除仍有消费者的功能，不能只开 R8 就交付 |
| E06 秘密与诊断出口 | R3-11/13/16/17；原日志/备份 owner | 统一分类、保留和实际出口组合测试 | 秘密先于持久化处理；诊断仍能定位失败 |
| E07 生命周期资源协议 | R3-12/14/15/18，下载取消已改善 | profile、附件、素材、虚拟读取和取消的交接合同 | 每一对象有 owner、租约、预算、清理结果与恢复路径 |
| E08 任务级 UX 与设备矩阵 | 原生 Shell/共享运行时，既有现场待验收 | 少量高价值旅程、错误恢复和可访问性证据 | 不以截图或编译证明真实 Back/权限/接管已验收 |
| E09 故障可观测与容量模型 | 任务/outbox/恢复/日志已有 owner | 关联 ID、状态/预算指标、故障诊断视图 | 不记录秘密；不把“网络错误”覆盖所有失败语义 |
| E10 测试和交付可移植性 | ignored 审计探针、既有 CI/固定工具链 | 正式回归、可复跑合成夹具、候选提交证据包 | helper 通过不能代表生产接线；远端实际执行独立确认 |

### 14.2 E01：数据清单必须覆盖原文、派生数据与设备凭据

下表是**建议补全的恢复矩阵**，不是本轮已经对每类数据完成往返的声明。状态入口应继续由正式合同持有，实施时不能复制出另一个永远需要同步的总表。

| 数据类别与 owner | 应定义的恢复/迁移语义 | 必须保留的边界 |
| --- | --- | --- |
| AppDatabase 的聊天、执行与工具事实 | schema/identity 校验、迁移、DB/WAL 同代际、引用闭合 | 未知执行状态不能因恢复变为“可安全重做” |
| ModelConfigManager / DataStore | 配置修订、损坏记录、显式原文保存和 CAS 重置 | API Key 与普通展示配置分级；缺凭据不能伪装已恢复 |
| MemoryRepository / ObjectBox | 空间、实体、文档块和关系一致；派生向量可重建 | 模型/端点/内容指纹与索引代际不能混用 |
| QuestionBankDatabase / VectorIndex | catalog 与 study_state 的来源、关系、学习进度及索引合同 | 题图与私有笔记不是可随意丢弃的缓存；保护原 UID/引用 |
| ImageDraftStore | 清单、素材、预设、队列和发布未知状态整体保留 | “坏清单仍存在”不等于素材可恢复；见 R3-18 |
| BrowserDownloadManager / uploads | 任务、分片、已发布文件与被消费附件分别交接 | Cookie/profile 与临时路径不应无条件持久继承 |
| ConversationAudit / CrashReportStore | 审计真实性、设备加密、可验证导出和诊断保留 | 不用重新生成的事件替代原事实；原文秘密先分类 |
| 账号、代理和设备绑定凭据 | 同设备恢复、跨安装/跨设备恢复、重新授权分别定义 | Keystore 密文复制成功不等于目标安装可解密 |

恢复 UI 应先展示来源、支持数据、影响范围、空间需求和不可迁移项，再显示可验证阶段：校验中、等待静默、替换中、回滚中、需恢复、需重启。恢复失败要提供仍保留哪些副本、如何导出脱敏诊断以及下一步允许什么操作；不能只弹成功/失败 Toast 后继续写混合代际。

### 14.3 E03：全量候选检索是明确测量入口

实际 [MemoryRepository.kt](../../../apps/android/src/main/java/com/kiyori/data/repository/MemoryRepository.kt) 第 696–748 行，在两个候选函数中将 k 设为 availableCount，批量取回全部候选实体并重新计算 cosine，且这些动作位于 indexLock 内。这是有源码依据的扩大成本路径；本轮没有大库测试，不宣称已产生某个延迟、内存峰值或 ANR。

建议先做不使用真实用户数据、可固定随机种子的 1k/10k/100k 规模语料；这些是测试梯度建议，不是当前容量承诺。分别测索引打开/构建、ANN 查询、实体读取、余弦重排、过滤、图扩展和序列化，记录锁等待与持有时间。把“冷索引重建”和“热查询”分开，否则优化结果无法解释。

候选方案有真实取舍：

| 方案 | 优点 | 失败模式与约束 |
| --- | --- | --- |
| 保持全量精排作为质量基准 | 结果可对照，改动小 | 规模增长的实体/向量读取和锁占用仍存在 |
| 有预算候选集后精排 | 减少读取/计算量 | 过滤后不足、过期 embedding 和多样性可能降低召回；需要有界扩大候选策略及显式质量指标 |
| 过滤可下推时先缩范围 | 避免读到本次无权/无关数据 | 必须保持空间、归档和权限语义，不能漏掉应参与的内容 |
| 缓存可复用句柄或投影 | 减少重复打开/分配 | 必须绑定索引代际与生命周期；旧句柄不能跨重建继续读取 |

先按相同查询集比较 recall@k、排序/引用正确性、p50/p95、实体读取数、峰值内存及重建调用成本。目标应是相同或维护者接受的质量下减少资源；不通过直接把 k 改成 10 来宣称“企业级优化”。任何需要真实外部向量 API、模型费用或用户语料的验证按当前授权独立执行，本轮没有调用。

### 14.4 E04/E05：启动、包体、R8 与多进程分别验收

当前 [KiyoriApplication.kt](../../../apps/android/src/main/java/com/kiyori/app/KiyoriApplication.kt) 已有按进程路由、首屏 prerequisite 与后续初始化拆分；新增恢复逻辑又在主进程 onCreate 进入。继续优化必须观察实际 trace：正常冷启动和恢复启动的 I/O、Keystore、解析、类加载、ContentProvider 和 IPC 成本分别定位。不能仅因 onCreate 行数多就机械后台化，也不能让业务 owner 先打开后才异步恢复。

建议建立以下固定旅程，保留数据规模、设备温度、构建模式、网络条件和样本数：

| 旅程 | 核心指标 | 正确性条件 |
| --- | --- | --- |
| 普通冷启动/热启动/恢复启动 | 首帧、可交互时刻、主线程 I/O、p50/p95 | 不能显示可操作界面却尚未完成必要准入 |
| 首次进入浏览器与首次 AI 工具 | 可用时刻、页面/工具等待、Java/native 分配 | 实际共享 owner，不因提速新建独立运行时 |
| 长对话恢复与流式回复 | 帧耗时、列表内存、SSE 字节、投影次数 | 保持工具闭合及本回合身份 |
| 下载暂停/取消和大文件预览 | 停止时延、活跃 Call/FD、峰值内存 | 取消真实网络，底层达到预算就停止 |
| 图片/Office/播放器/阅读进退 | 各进程 PSS/native heap、退出后残留、温升 | Binder/Surface/会话释放归真实 owner，前台体验保持 |

Release/nightly 的 isMinifyEnabled 和 isShrinkResources 当前均为 false（[build.gradle.kts](../../../apps/android/build.gradle.kts) 第 544–545、570–571 行）。这是单独评估入口。R8、资源裁剪和 Baseline/Startup Profile 是不同机制；Android 官方对 Profile 生成构建与最终优化构建有不同要求，应分别设计和验证，不能直接把一个开关加在 Debug 上就套用收益数字。[Android Baseline Profiles 官方说明](https://developer.android.com/topic/performance/baselineprofiles/overview)

包体优化先以本轮实际 APK 的压缩/原始条目分别建账。第二轮“native/assets/DEX 为主”的测量可指导方向，不能复用它的绝对字节和哈希当作当前产物。按需交付大引擎涉及离线使用、下载完整性、来源、许可证、升级和回滚；保留仍有实际消费者的 Anima/Office/阅读/图片等输入，不按文件名或体积直接删除。

本轮直接读取上述 SHA-256 APK 的 ZIP 条目，结果如下。百分比以整个 APK 文件字节为分母，ZIP/对齐/签名等额外元数据未分配到下表，所以总和不必为 100%。原始条目合计约 1,100.57 MiB，**不是**安装占用或内存实测。

| 类别 | 条目数 | 压缩字节 | 压缩 MiB | 原始 MiB | APK 文件占比 |
| --- | --- | --- | --- | --- | --- |
| Native | 88 | 196,798,527 | 187.68 | 464.08 | 34.58% |
| Assets | 1,449 | 180,061,529 | 171.72 | 219.07 | 31.64% |
| DEX | 50 | 148,248,928 | 141.38 | 389.23 | 26.05% |
| res/resources.arsc | 2,552 | 11,869,304 | 11.32 | 14.17 | 2.09% |
| 其他条目 | 10,160 | 6,109,406 | 5.83 | 14.01 | 1.07% |

Native、assets、DEX 合计 **92.28%**。五个最大压缩条目是 `liblo-native-code.so`（76,533,288 bytes）、Resolute rootfs（53,801,858）、`apktool.toolpkg`（26,955,898）、`libkiyori_mihomo.so`（18,572,654）和 `libonnxruntime.so`（14,826,800）。这支持先审大引擎/输入交付和 DEX 保留规则，不能把小图标压缩当主要收益来源；也不能据此直接删掉这些仍有消费者的资源。新脚本只读取元数据，没有解压或执行包中内容。

### 14.5 E06/E07：出口和租约应形成组合合同

秘密保护不只是一份正则。对每个 owner 应列出创建、内存使用、落盘、错误记录、备份、迁移、分享、扩展暴露和删除的全过程；系统备份 XML、用户原始快照、FileProvider 和诊断导出各有不同执行点。R3-11/16 表明新增“错误副本”会绕过原路径排除；R3-13/17 表明消费者没有统一使用保护策略。

资源租约则要包含身份、来源、字节/条目预算、被接受的消费者、到期/取消语义和回收结果。上传缓存交给回合后何时成为产物、下载跟随哪个 profile、图片 undo/export/batch 如何保护素材，都需要明确交接。删除失败时不能先释放配额再忘记文件；扫描失败不能宣称对象无引用；用户清理应看见真实占用及不能安全回收的原因。

这两类合同适合在现有 owner 上补充类型和边界，不能以一个无限增长的全局注册 map 代替生命周期，也不应把所有文件访问集中到一个巨型服务造成第二状态源。

### 14.6 E08：用户能完成的任务才是产品验收单位

建议把以下场景作为少量稳定的设备旅程，而不是为每个按钮建立脆弱脚本：

1. 从软件首页进入 AI，附加文件，授权一次工具，看到执行和产物；切换页面后返回仍是同一任务。
2. 长回复中暂停/取消、网络断开/恢复、服务实例重建，错误属于本次回合，既不静默重做也不串新回合。
3. 浏览器登录会话交给下载，跨站 CDN 与 profile 切换都遵循原账号边界；暂停后资源确实停止。
4. 小型多模块数据备份、恢复、重启和检查；中断后普通 UI 不继续写入未确认数据。
5. 编辑图片后撤销、导出、返回、进程恢复；损坏清单和未知版本不会导致其他素材被清除。
6. 大题库/记忆下搜索、学习进度、附件打开与历史恢复；低空间和后台限制有可诊断状态。

每条覆盖手机/平板或分屏、键盘、Back、字体放大和读屏焦点中的相关组合。旋转、窗口尺寸和被系统回收分别属于不同生命周期事件；不能只用同一个模拟器截图概括。用户现场问题的接受条件应直接包含原症状复测。本轮没有操作设备，全部仍是后续验收要求。

### 14.7 E09/E10：质量指标与交付证据

以下是**建议仪表盘**，不是已经接入的 telemetry，也不要求上传用户数据。先复用现有日志/对话审计，在本地形成脱敏汇总；需要远端采集时另行定义用户选择、目的、字段和保留。

| 类别 | 指标 | 解释/目标形成方式 |
| --- | --- | --- |
| 数据 | 恢复拒绝、完整回滚、RecoveryRequired、无法确认代际 | 先区分可恢复与损坏；确认数据丢失目标为零 |
| 执行 | 重复副作用、串回合结果、结果提交待办、最老 outbox | 正确性错误目标为零；积压按容量预算告警 |
| 网络/资源 | 活跃 Call/FD、预约/实际字节、取消耗时、清理失败 | 门限来自支持设备和工作负载，不能先写好看数字 |
| 性能 | 启动/交互/检索 p50/p95、峰值 Java/native/PSS | 同构建/设备/数据规模可比较，报告样本量 |
| 隐私 | 合成秘密出口残留、未知分类、错误诊断完整性 | 已定义禁止出口的合成秘密残留为零 |
| 交付 | 输入摘要、候选提交、APK/证书/ABI、远端实际检查 | 构建可定位到源码；本地成功与远端成功分别记账 |

测试应保留已通过的正常路径，并为每项缺陷加入实际 owner/消费者的失败和竞争夹具。此次 ignored 探针适合调查，不能成为只在一台机器存在的长期质量资产；整改时将合成夹具以正式测试结构接入，再删除对本机路径的依赖。不要将 72 个检查压成一个“全绿”徽章掩盖其中 14 个负面断言。

## 15. 覆盖清单、排除项与后续审计任务

### 15.1 第三轮实际覆盖

| 领域 | 本轮深度 | 结果与边界 |
| --- | --- | --- |
| 维护/Room/RawSnapshot | 深审实际事务、启动消费者、合成中断与坏候选 | R3-01–04；完整 Android 历史迁移/断电待验 |
| 异步任务/HTTP/outbox | 深审受理/执行/结果/回调消费者，实际 store 失败注入 | R3-05/06；没有真实收费模型/工具副作用测试 |
| 工作区/代理/虚拟文件 | 当前防护和消费者、实际 HTTP proxy 机制实验 | R3-07/15；真实 Mihomo/SAF/Linux 待验 |
| WebChat/回合/上传 | receipt、终态投影、实际 TS 函数、配额生命周期 | R3-08/09/14；浏览器/手机并发现场待验 |
| 下载/认证/取消 | transport 和生产构造器、HLS 消费者、正式回归 | R3-12；可选 provider 才触发实验，不是当前泄漏 |
| 配置/备份出口/分享 | 实际恢复 API、DataStore 写入、FileProvider 消费者 | R3-10/11/13；系统备份和接收 App 未执行 |
| 崩溃诊断/日志 | fatal→store→details→复制/分享/保存，实际 JSON 和投影实验 | R3-16/17；设备崩溃与所有编码不作已验收 |
| 图片草稿/素材 | store、schema、备份、lease、GC 与 UI 触发链 | R3-18；4 项既有回归通过，未解码真实图片 |
| 记忆/知识 | 编辑/索引/检索的锁、内容/模型身份抽查 | 找到 E03 测量入口；未运行大库/真实向量服务 |
| 账号/权益 | Android repository、加密存储、票据/本地目录和 Provider 抽查 | 看到序列化、禁止重定向、设备绑定与同 UID 边界；不证明线上正确 |
| 启动/构建/CI | 进程路由、首屏分层、既有脚本、实际本地 APK | 本地证据单独记录；远端 CI/Release/安装未验 |
| Rust/JNI/扩展 | 本轮主要复用正式合同，核对相邻 consumers | 未新增完整 JNI fuzz/恶意扩展隔离审计 |
| 播放/Office/阅读/图片生成 | 仅核对 owner/进程和相邻诊断、交付边界 | 没有完整媒体协议/native/模型质量结论 |

没有用“未发现”给浅覆盖领域签署安全或稳定性通过。广度体现在主动覆盖不同信任、数据和生命周期边界；穷尽所有代码、第三方和设备组合不是本轮可声称的结果。

### 15.2 明确排除或修正的候选结论

- **记忆索引在 DB 提交前发布未提交正文**：当前检查的方法主要使派生索引失效，且读写共享锁；证据不足，不登记。
- **图片未知高版本草稿被 GC 删除素材**：当前已针对 UnsupportedSchema 安全返回；R3-18 仅针对 Corrupted/扫描不完整分支，不把已有防护漏读成缺陷。
- **所有 FileProvider 调用都泄露私有文件**：固定相机/安装临时文件和可变附件路径有不同合同；只登记实际越过 guard 的可变入口。
- **下载当前已经泄露目标站 Cookie**：生产没有 targetCookieProvider；返跳实验是潜在路径，必须保留此限定。
- **没绑定激活码仍可生成就是账号绕过**：[KiyoriEntitlementContract.kt](../../../apps/android/src/main/java/com/kiyori/capability/entitlement/KiyoriEntitlementContract.kt) 明确当前不启用本地限制，repository 依合同放行；不能擅自将产品策略改成付费门禁。
- **全部账号操作都存在晚响应跨账户覆盖**：检查到主要会话变更经 Mutex 串行；未找到足以登记该泛化结论的时序。仍需单独检查 UI、取消和持久化故障。
- **旧测试通过说明新发现不成立**：58 项正式回归与 14 项负面探针覆盖不同条件；两类事实不矛盾。
- **主线程存在文件操作就已实测 ANR**：本轮无启动 trace/ANR 现场；只列具体测量入口，不编造耗时。
- **代码固定依赖版本就已安全/许可证合规**：来源锁和实际制品审计只是证据之一；本轮没有全依赖 CVE/许可证审查。

### 15.3 后续审计可直接领取的任务

| 后续任务 | 必要输入/范围 | 最低交付 |
| --- | --- | --- |
| Android 恢复演练 | 有可恢复备份的测试安装、小型多 owner 夹具、明确进程操作授权 | 逐步骤终止证据、重启准入、最终实体/引用对账 |
| 实际代理连接边界 | 支持的 DIRECT/HTTP/CONNECT/SOCKS/Mihomo 配置与合成目标 | 最终地址/头部捕获，不触及真实内网业务 |
| WebChat 双客户端并发 | 当前 APK、本机浏览器、慢消费/旧 token/切会话夹具 | A/B 身份、终态、取消和错误归属证据 |
| 多进程资源压力 | 目标设备、允许操作的播放器/Office/阅读/图片引擎 | Binder/Surface/FD/native heap、停止和重建的前后证据 |
| 扩展与能力授权 | 包来源、版本/代码身份、实际宿主 handler | 更新/卸载/撤销后旧回调、资源限额与副作用身份 |
| 检索质量/成本 | 脱敏或合成语料、固定查询和相关性标注 | 召回/排序、成本、取消、并发编辑/删除一致性 |
| 发行候选 | 明确候选提交、独立可信签名、完整输入来源 | fresh clone、Release/R8、安装/升级/恢复与供应链清单 |

这些是后续工作定义，不是本轮新授权。尤其不能因为报告提出设备、外部网络或发行演练就直接操作用户现场、付费端点、远端服务或发布账号。

## 16. 机制参考与交付核对清单

### 16.1 本轮实际核对的官方机制资料

以下在线资料于 2026-12-11 核对，用于约束设计建议。**Kiyori 缺陷结论仍以当前源码及本地实验为依据**，不能由通用文档推导某个设备已经故障或泄露。

- SQLite 说明回滚日志在修改数据库文件之前的耐久确认，以及崩溃后依据日志恢复的关系。本项目自己搬移/覆盖数据库和多 owner 文件不自动继承 SQLite 单一事务的保证。[SQLite Atomic Commit](https://www.sqlite.org/atomiccommit.html)
- Android Auto Backup 的默认候选包含普通内部 files，而 cache/code-cache/no-backup 有不同规则；按具体 include/exclude 和系统行为验收。此资料支持 R3-11/16 的出口盘点，不证明任何一份报告已上传。[Android Auto Backup](https://developer.android.com/identity/data/autobackup)
- Android 将 Baseline/Startup Profiles 的生成与最终优化构建区分，建议按真实用户路径测量；不把官方示例提升比例当成 Kiyori 的预期收益。[Android Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview)

### 16.2 Gemini 每批整改的交付模板

```text
问题编号与当前源码身份：
触发输入/时序及未满足时不成立的条件：
根因、权威 owner、完整生产消费者：
候选方案与最终取舍：
最小完整修改清单：
接口/数据/权限兼容，存量状态和回滚方式：
修复前失败证据，修复后正确行为证据：
失败、取消、并发、进程恢复和资源上限结果：
正式测试与实际 Debug APK/签名/摘要：
设备/代理/服务/Release 仍未验证项：
结论：关闭 / 部分关闭 / 不成立（附阻断条件）/ verification_pending
Git 提交、推送和部署：仅按本次明确授权逐项报告
```

每批评审同时反向检查：是否把失败改为无声默认值，是否把保护 helper 留在没有消费者的位置，是否通过删除数据/功能或弱化断言获得绿色，是否引入新的并行 owner，是否在取消/超时后重新执行未知副作用，是否让新诊断副本/缓存绕过原安全策略。

### 16.3 本轮完成定义

本报告的“审计完成”只表示恢复进度、18 项发现、R2-01–24 关闭矩阵、定向证据、建设路线、覆盖/未知边界、文档和本地构建已对账。它不表示 18 项产品问题已经修复，也不表示企业级目标或正式发行已经验收。后续任何实施应保留本轮报告作为观察记录，并建立新的整改与验证状态，不回写成“发现从未存在”。
