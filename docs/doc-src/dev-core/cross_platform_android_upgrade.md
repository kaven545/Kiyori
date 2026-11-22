# Android 连续构建、覆盖升级与数据迁移

> 历史文档：2026-11-22 被 [ADR 0009](../decisions/0009_android_focus_and_flutter_retirement.md) 取代。
> 下文保留旧方案与观察证据，不再作为当前开发、环境准备或数据接管要求。
> 当前入口为 [Android 专注专项](../../TODO/android_focus/index.md)。

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [保证范围](#保证范围)
- [安装身份](#安装身份)
- [数据分类清单](#数据分类清单)
- [迁移状态机](#迁移状态机)
- [回滚](#回滚)
- [最小升级演练](#最小升级演练)
- [最终 Android 主入口切换](#最终-android-主入口切换)

</details>
<!-- doc-toc:end -->

## 保证范围

迁移阶段保留 `apps/android` 为主产品宿主，完整 APK 包含全部未迁移领域。
Flutter 页与 Rust 服务按领域接入，不要求未重构模块同步改写。
每阶段闭合构建与相关业务验证后可生成新的完整 APK。
“可覆盖安装”“启动成功”“旧数据可继续使用”是三个独立验收项。

当前基线身份、签名摘要与产物记录放入[专项](../../TODO/kiyori_cross_platform_refactor/index.md)，
不把本方案中的条件当作真实设备安装证据。

## 安装身份

| 项目 | 合同 |
| --- | --- |
| `applicationId` | 主产品持续为 `com.kiyori`；module 使用独立库 namespace，不能成为另一个产品 |
| 签名 | 与目标设备已安装包证书兼容；Debug 标签或文件名不能证明同证书 |
| `versionCode` | 未发布开发期固定为 `1`，不按构建或内测交付递增；普通覆盖安装仍要求不低于设备已安装版本 |
| minSdk / ABI | 初期保持 Android 26 与实际支持的 ARM64；增加 ABI 必须验证所有 native 输入 |
| targetSdk | 工具链最新不自动改变系统行为；SDK 37 行为差异专项审查后再提高目标版本 |
| 数据目录 | 覆盖安装可保留目录，但新代码必须正确解释旧数据、密钥和权限事实 |
| 外部入口 | Provider authority、Intent、Service、receiver、URI grant、AIDL/JNI 与反射逐项闭合 |

[官方签名规则](https://developer.android.com/studio/publish/app-signing)与
[版本规则](https://developer.android.com/studio/publish/versioning)是安装兼容依据。
本机 APK 证书和设备 APK 必须实际比对。不得用 `-d`、卸载重装或重新签名来冒充覆盖升级通过。

2026-10-09 用户决定将未发布内测的构建号从 `45` 重置为 `1`，产品版本仍为 `0.1.0`。
这次重置不满足旧 `45` 安装的普通覆盖升级条件，即使包名和签名相同也属于版本降级。
先核对旧安装来源并完成可恢复备份；卸载会删除应用私有数据，备份导入和数据恢复需独立验收。
后续开发构建与内测交付始终保持 `versionName = "0.1.0"`、`versionCode = 1`；
Flutter 保持 `0.1.0+1`，自有 Dart/Rust 库保持 `0.1.0`。按源码提交、构建时间与完整 SHA-256
识别不同构建，文件名相同不表示内容相同。历史 APK、版本和审计摘要不改写。

同日将内置无障碍支持从 `1.7 / 6`、Desktop 从 `1.0 / 1` 重置为 `0.1.0 / 1`；
Shower 自有辅助应用也保持 `0.1.0 / 1`。终端为 Android Library，无独立安装版本，随宿主分发。
无障碍支持与 Desktop 的旧签名不同于当前宿主 Debug 密钥，重置后的辅助 APK 使用当前 Debug
密钥重新签名；旧辅助安装不能普通覆盖，需用户明确备份必要数据、卸载对应辅助应用、重新安装，
并重新启用无障碍服务。只卸载辅助应用不等于卸载主应用，主应用旧 `45` 的降级限制单独成立。
本机静态核验不代表这些设备迁移操作已验收。

无障碍安装器比较已安装 base APK 与内置 APK 的 SHA-256，在固定版本下仍能识别不同内容；
更新提示表示应同步内置构建，不能证明可覆盖安装。Shizuku、Ubuntu、FFmpeg/Mihomo 等第三方或
系统版本、协议/API、数据库 schema 和 rootfs 修订号保留实际含义，不重置为产品版本。

参考仓的 `com.kiyori.flutter` 与低版本序列只能用于参考；不作为主产品升级包。
最终 Flutter runner 在接管之前不能用同身份并行读写现有数据。

## 数据分类清单

| 数据/事实 | 转换方式 | 验证要求 |
| --- | --- | --- |
| 对话、消息、角色、模型配置 | 旧 owner 导出稳定 schema，Rust 导入事务 | ID、时间、工具闭合、原始/展示分离、数量和关系 |
| 执行恢复、工具账本、工作流 | 保留操作身份、已知提交与 unknown 状态 | 不因重新启动或导入重复执行副作用 |
| 不可变审计、加密 payload、seal | 按原协议读取/验证；重新表示须保留完整来源与链关系 | 校验链、修订、附件、加密引用，禁止伪造旧 seal |
| DataStore/Preferences、主题与阅读偏好 | 明确 key/type/default 映射 | 不用新默认覆盖旧显式选择，保留 justify/零段距等语义 |
| ObjectBox/SQLite 等数据库 | 通过原 API/正式导出读；不让 Rust 直接猜二进制 | schema 版本、事务、主外键和异常输入 |
| 文件工作区、产物、备份、文档草稿/进度 | 保留 resource ID 与实际文件，映射新的路径规则 | 相对/绝对路径、名称冲突、内容摘要、草稿与修订 |
| API Key、账号、Cookie、Keystore | 既有安全 owner 解密/转移或明确重新授权 | 不落明文、不误换设备绑定密钥、不混用 browser profile |
| SAF、系统权限、后台任务与句柄 | 系统事实重新查询，持久授权单独处理 | URI grant 有效、撤销可见，不能从备份伪造权限 |
| 派生缓存、搜索/向量索引 | 基于已保全原始数据重建 | 不把缓存缺失当成原始数据丢失 |
| 旧扩展/ToolPkg/Skill/MCP | 按 wire 与宿主能力审查兼容 importer | 明确支持范围，未实现能力不宣称成功 |

旧名称只在精确 importer 和来源资料中保留。新写入使用 Kiyori schema，
不长期维持两套写路径；不在转换时擅自删除用户文件。

## 迁移状态机

```mermaid
stateDiagram-v2
    [*] --> Pending
    Pending --> Prepared: 停止写入并建立恢复点
    Prepared --> Importing: 空间/密钥/版本检查通过
    Importing --> Validating: 事务提交候选结果
    Validating --> Activated: 数量/关系/摘要校验通过
    Activated --> [*]: 原子 owner 接管并发布快照
    Prepared --> Failed: 预检失败
    Importing --> Failed: 转换或写入失败
    Validating --> Failed: 内容校验失败
    Failed --> Prepared: 明确恢复/重试同一迁移身份
```

迁移记录包含 source version、target schema、migration_id、阶段和非敏感校验结果。
写入新库/候选目录，验证后原子启用；旧数据恢复点保留到兼容验收完成。
事务、journal 与可重复安全步骤保证掉电/崩溃后不会重复导入或部分启用。
磁盘不足、文件锁、解密失败、未知 schema、权限撤销和损坏输入均要明确失败，不能清空重建。

## 回滚

代码回滚和数据回滚分开：旧 APK 可能无法读取新 schema，且低 versionCode 通常不可覆盖。
准备阶段以同身份、兼容签名的较高版本修复包作为正常恢复方案。
需要恢复旧数据时，停止新写入并验证恢复点；已产生的新数据有明确导出/合并策略。
不能承诺 Git revert 就恢复用户数据，也不能把自动切回旧 owner 当成恢复设计。

## 最小升级演练

1. 在代表性测试设备准备指定来源版本、签名与明确的数据样本，记录实际 metadata。
2. 样本覆盖对话工具历史、设置、账号安全引用、SAF、文档草稿、浏览器、下载与后台任务。
3. 构建新完整 APK，检查身份、证书、版本、Manifest、ABI、库冲突与 16 KB 对齐。
4. 使用正常覆盖安装，保留数据；启动后核对全部样本及相关未迁移模块。
5. 演练中断迁移、低空间、撤销授权和崩溃重启；检验同 migration_id 的恢复。
6. 验证修复包/数据恢复方案，记录失败与恢复状态，不只记录“安装成功”。

设备操作需用户明确授权目标与范围；本机静态审计和构建不能替代上述演练。

## 最终 Android 主入口切换

切换前核对 Application、launcher、深链、分享/文件打开、通知、前台服务、权限、
provider、`:player`、系统媒体、悬浮窗、进程重启、插件注册、native 输出及签名。
所有旧调用方已访问新 owner，数据接管和升级演练通过后，将主 APK 装配转入 Flutter runner。
最后删除过渡 module、失效 Compose 入口、旧 namespace 消费者与不再需要的 Gradle 模块。
尚有实际用途的原生适配继续保留在 Kiyori 命名的能力边界内。
