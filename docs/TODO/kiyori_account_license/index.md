# Kiyori 账号、卡密与模型授权

## 2026-12-27 本机清理与服务器注销

- W004 / G253 处理 F33-01，按[退出与本机清理](../../doc-src/contracts/kiyori_account.md#退出与本机清理)
  分开确认存储和远端结果。覆盖主动退出、改密、取消及仅重试本机清理。
- V33-01、V47-04 保持 `verification_pending`。本轮仅静态审阅，未运行测试、构建、文档检查
  或设备验证。后续运行 `KiyoriAccountTransitionTest`、`KiyoriTicketVerifierTest` 和
  `KiyoriEntitlementCatalogTest`，核实删除受阻、离线、终止进程后重读、重试与页面提示。
  刷新跨过票据截止时间的 F33-09 另验。

## 2026-12-10 企业级账号中心、自助安全与双端体验升级

- 服务端（`Kiyori-CN/Kiyori-Server` `main` 提交 `03f6382`、`8d7c5b9`）在零数据库迁移下新增邮箱换绑（校验当前密码 + 新邮箱验证码并注销旧找回码）、设备重命名、凭当前密码自助撤销非当前设备、活跃会话列表与单会话/全端下线、近期安全动态与分场景双版本 HTML+纯文本验证码邮件；根路径 `/` 上线同源「Kiyori 账号中心」Web 门户（`/login`、`/register`、`/recover`、`/account/*`），`/admin` 全面升级为企业级管理控制台（含语义状态徽章、按状态过滤的上下文操作模态、用户 360° 详情页、一次性卡密保险箱、近期审计流与浅/深色切换），严格保持零外部 CDN 与 `style-src 'self'; script-src 'self'` CSP。
- 服务端验收：隔离 PostgreSQL 18.7 上 `go vet ./...`、`go test -race -count=1 -v ./...` 12 项全部通过（含新增 `TestPortalAndSelfServiceSecurityHTTP` 与分场景邮件模板测试）；`projectsctl update kiyori-server` 滚动部署成功，Nginx 更新移除根路径重定向并覆盖新认证限流路径；公网浏览器实测 `https://kiyori.newapi.com.cn/`、`/recover`、`/admin/login` 均返回 HTTP 200，0 控制台 CSP 报错，暗黑主题与条件字段切换正常。
- Android 端升级 `KiyoriAccountRepository` 接入新能力标志、设备重命名、自助撤销设备、活跃会话与安全动态；重构「设置 → 我的账号」身份卡（头像首字母、可一键复制 UID、语义状态标签、未绑邮箱提醒、第三方账号连接分区），新增沉浸式全屏认证流（登录/注册/找回流内切换、实时密码强度条）与可拖拽底部抽屉（授权详情、设备管理、活跃会话、安全动态），并补全中英文账号资源各 160 项键名一致。
- Android 验收：`KiyoriAccountInputDialogTest`、`AccountCapabilitiesTest`、`AccountDeviceTest`、`KiyoriTicketVerifierTest`、`KiyoriSettingsSearchTest` 及字段合同测试全部通过（20/20；`KiyoriDialogAndFieldContractTest` 中 `onlyTheSharedSkeletonCallsMaterialAlertDialog` 存在与本轮无关的既有 `KiyoriImageGenerationChrome.kt` 告警，未越权修改）；最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 52s），产物 `build/android/app/outputs/apk/debug/app-debug.apk` 大小 690,208,544 字节，SHA-256 为 `ca97fea8cfca6320623cbf5e15abe87372d7b1e290b08c8a178b18a1fed1fe07`。Android 真机现场联调与真实 SMTP 收信交互保持 `verification_pending`。

- 密码策略与管理员自助改密补充（`Kiyori-Server` `main` 提交 `337f578`）：用户及管理员密码最低长度统一调整为 10 个 Unicode 字符（UTF-8 上限仍为 512 字节）；管理控制台新增 `/admin/security`「账号安全」页面，所有管理员角色均可凭当前密码 + 6 位 TOTP 动态口令自助修改密码并立即撤销全部管理员会话，生产 PostgreSQL 已授予 `kiyori_app` 对 `admin_users.password_hash` 的列级更新权限并通过 `projectsctl update kiyori-server` 上线；隔离 PostgreSQL 18.7 竞态测试 12/12 通过，Android 9/10 字符边界 JVM 测试及最终串行 `:app:assembleDebug`（1m 11s，APK 大小 690,208,544 字节，SHA-256 `f443ac0d62fda42f3186ea087711cc8aaab66e5f034ed74357ebe47c50471564`）全部通过。Android 真机现场与真实 SMTP 收信交互仍保持 `verification_pending`。

- 管理员独立安全体系与全端视觉打磨（`Kiyori-Server` `main` 提交 `a8ff3a4`、`07ae008`）：保持 `admin_users` 与 `users` 物理隔离，执行迁移前备份（`20261210-125413`）并事务性应用只增列迁移 `004_admin_email_and_security.sql` 与 `admin_email_verifications` 授权；`/admin/security` 升级为 4 卡片管理员安全中心（独立安全邮箱绑定/换绑、密码修改、活跃后台会话与一键退出其他会话、`owner` 专属下级管理员团队启停/撤销会话），新增 `/admin/recover` 邮箱+TOTP 双因子管理员密码找回与高危管理异步告警邮件；用户门户新增账号安全健康度评分、个人数据 JSON 导出（`/account/export.json`）及全站矢量 SVG 图标，修复 HTML5 `v` 标志正则转义。隔离 PostgreSQL 18.7 竞态测试 12/12 通过，生产上线 `07ae008` 且 `/readyz` 返回 204，浏览器实测 `/admin/login`、`/admin/recover`、`/account` 正常。Android 端补齐身份卡安全态势徽章（P-256 硬件密钥 / 已验证邮箱）、授权抽屉离线票据剩余时长倒计时，统一哔哩哔哩登录弹窗为 `KiyoriUiShapes.dialog`，双语资源各 164 项键名一致；最终串行 `:app:assembleDebug` 成功（2m 28s，APK 大小 690,209,300 字节，SHA-256 `7a1c158d002d1374dda64e0b840e47e87332bdd113403eedcffb2835fda42427`）。Android 真机现场与真实 SMTP 收信交互保持 `verification_pending`。

- 模块化权益与激活码扩展底座（`Kiyori-Server` `main` 提交 `768b4c8`）：零表结构迁移新增公开 `GET /api/v1/catalog/modules`（并在 `GET /api/v1/auth/registration` 声明 `module_catalog_enabled`）及 `/admin/plans` 中 `owner` 专属 TOTP 保护的模块目录可视化配置（`POST /admin/modules`，写入 `module.upsert` 审计并发送安全告警邮件）；生产库授予 `kiyori_app` 对 `modules` 的 `INSERT, UPDATE` 权限，隔离 PostgreSQL 18.7 竞态测试 12/12 通过并经 `projectsctl update kiyori-server` 滚动上线（公网 `/readyz` 204，`/api/v1/catalog/modules` 返回启用模块目录）。Android 端新增 `com.kiyori.capability.entitlement`（`KiyoriModuleId` / `KiyoriEntitlementCatalog` / `KiyoriEntitlementAccess` / `KiyoriActivationCodeFormatter`）、将 `KiyoriEntitlementProvider` 升级为通用模块标识跨进程鉴权（保持 `toolbox.model` 兼容）、新增共用 `KiyoriActivationCodeField`（智能剪贴板提取与自动规范化）与 `KiyoriEntitlementGateSheet` 统一激活引导抽屉，并接入 `KiyoriAccountSection` / `KiyoriAccountSheets`（中英文账号资源各 168 项键名一致）；新增 `KiyoriEntitlementCatalogTest` 与 `AccountCapabilitiesTest` 全部通过，最终串行 `:app:assembleDebug` 成功（2m 17s，APK 大小 688,522,728 字节，SHA-256 `fa575eb85ca5dc7e2fb8619296f5b0610a7e5c03950db7db468cd06bd3495d02`）。真机现场联调保持 `verification_pending`。

## 2026-12-09 我的账号与后台管理体验

- Android 从 `883c368` 起按身份、设备授权、账号安全组织同一账号入口，为设备列表提供就地重试，补齐设置搜索。沿用现有账号仓库、设置组件、主题和第三方账号入口。
- 服务端从 `504aa21` 起改善同源后台登录、资源筛选、翻页和移动端呈现。保留鉴权、写操作确认与数据模型。两端可独立回退界面提交。
- 验收使用账号定向 JVM 测试、最终 Debug APK、Go 测试与 vet，并分别核验推送后的远端引用。
- Android 账号表单、服务能力、设备投影、票据和设置搜索共 18 项测试通过。新增用例覆盖显式空字段、缺失字段和已撤销设备的绑定及活动信息。中英文账号资源各 103 项，键名一致。
- 最终 Debug APK 构建与实包审计通过，文件大小 680,732,480 字节，SHA-256 为 `ff26f6059fbaa5176df5dba7618336a91de2b16ea92bd7f68642fb840f947a98`。无 ADB 设备，真机联调为 `verification_pending`。
- 服务端提交 `6e1d955` 已推送。隔离 PostgreSQL 与 HTTPS 回归 10 项、Go vet 和 [GitHub CI](https://github.com/Kiyori-CN/Kiyori-Server/actions/runs/48337029730) 通过。Chrome 检查登录与用户列表的 360、1280 像素布局、表单、筛选与导航。验收时生产仍运行 `504aa21`，本机就绪返回 204，共享 Nginx 已在本轮开始前停用，公网验收待恢复入口后进行。

## 2026-12-09 注册表单修复

- 目标与范围：基线 `442f7a61703f101f96ca57197b1a78c0a15de8ea`，保留已有账号管理变更；移除正文重复 IME padding，修复注册填齐仍灰按钮的无反馈体验，不改服务端密码策略或生产服务。
- 实现：窗口统一键盘避让，正文有界滚动；密码要求紧邻字段，填齐可点击并在提交时显示密码错误；发码倒计时不阻止注册，在途请求仍防重入。
- 本机回归：`KiyoriAccountInputDialogTest` 4 项、`AccountCapabilitiesTest` 3 项、`KiyoriTicketVerifierTest` 3 项及文档相关 26 项，共 36 项通过，失败/错误/跳过均为 0。表单回归覆盖 11/12 个 Unicode 字符、UTF-8 上限、发码冷却、忙碌和 IME Insets 下正文不重复缩小。原生字段沿用现有测试的手动帧时钟，首轮 Espresso idle 超时已按测试宿主问题纠正。
- 文档检查 620 文件 0 问题，正式开发准备 PASS；候选树本地化检查 `errors=0 warnings=0`，账号中英资源各 96 项且键名一致。HONOR 输入法实机和真实注册仍为 `verification_pending`。
- 最终串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 52s）；标准 APK `build/android/app/outputs/apk/debug/app-debug.apk` 为 680,731,240 字节，SHA-256 `61968b652509d91d4307755fb2f773c1523eb2df7af7ceac02c4f03f3511306c`。实包审计通过：`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`、独立证书锚点、V2 签名、80 个 native 库的 16 KB ELF/ZIP 对齐、C++ 闭合、运行时 JNI 与单一启动入口。审计报告位于忽略的 `work/account-document-fix-apk-audit.json`，`deviceVerified=false`。
- 回滚边界：仅回退本轮精确差异，保留基线未提交账号实现，不变更账号数据与协议。

状态为 `verification_pending`。本专项根据双专项开发任务书建立。应用使用仓库已存在的设置、网络与图片生成 owner。常规构建和测试不连接生产账号服务。

## 阶段与验收

| 阶段 | 所有权及证据 |
| --- | --- |
| 调查 | Android 基线 `6243d2acb6ebbfaa0bdeb56eec303e1e3527fa43`。工具箱没有既有「模型工具」条目，选定图片生成的新渲染操作，保留本地结果、模型管理和 AI 配置 |
| 服务端 | 独立 Go/PostgreSQL 仓库管理身份、一次性卡密、设备证明、授权和审计。管理后台采用同源服务端模板表单。真实 PostgreSQL 18.3 运行并验证了迁移、并发、幂等及会话复用 |
| Android | 账号与既有第三方登录同页，`APP_SERVICES` 路由，设备 P-256、有限期票据。同 UID 桥接保护图片生成实际执行 |
| 联合验收 | 需要配置测试源和公钥并在 Android 上验证登录、激活、离线、变更撤销、进程重建及新任务准入 |
| 发布 | 部署源、生产签名公钥的分发及政策由运营方独立准备。继续核对真机结果和生产运维边界 |

## 2026-12-09 恢复验收

- TLS 与 PostgreSQL 18.3 测试穿过真实后台和公开 API，覆盖管理员 TOTP 登录、CSRF 拒绝、安全 Cookie、一次性 CSV 发卡、重试不重导、邀请码注册、P-256 设备证明、卡密兑换和重试、ES256 票据中的设备和模块声明。数据库回归另外覆盖并发兑换、迁移、会话轮换与复用撤销。
- 服务端私有仓库 `Kiyori-CN/Kiyori-Server` 的 `main` 为 `75cc622b7ed404a0fc702e27570260664b095e97`。GitHub Actions `48236234769` 的 PostgreSQL、竞态检测、`go vet` 和 Compose 配置校验通过。宿主依赖扫描未报告漏洞。
- Android JVM 验证票据过期边界、设备公钥更换、旧修订、未知 key 和签名篡改。生成期测试核对画布、调试命令和 HTTP 入口均在执行前检查权益。工作台、账户详情及换绑的 Android 现场流程仍需设备复验。
- 首次宿主联调使用服务端运维文档的独立 HTTPS 测试源、临时卡和测试签名公钥。后续按用户授权上线 `https://kiyori.newapi.com.cn`。公网 `/readyz` 返回 204，注册策略、模块与后台登录入口可达，Android 默认构建同时配对该源和公开校验密钥。现场还需复查离线期限、注销及撤销后的新任务准入、旧版本覆盖升级和各主题界面。

## 邮箱认证与自助换绑

- 本轮起点为 Android `442f7a61703f101f96ca57197b1a78c0a15de8ea` 和服务端 `75cc622b7ed404a0fc702e27570260664b095e97`。在本地服务端副本与 Android 实现，生产上线单独验收。
- 先扩展 PostgreSQL 的已验证邮箱、验证码与票据期限记录，再接入 HTTP、邮件配送和 Android 的注册、登录、补绑、解绑、换绑。保留旧账号和已兑换授权。管理员密码与 TOTP 独立轮换，旧后台会话一并撤销。
- 换绑立即切换当前绑定，新设备在旧票据安全失效后取得票据。旧库迁移按历史最长七天与传输余量保护已签发票据，默认新票据降为四小时。上线需重新授予运行账号权限、核对 SMTP 及 CA，按服务端运维说明准备停写窗口与备份。
- 验收覆盖旧库升级、验证码用途和并发消费、双标识登录、旧账号补绑、权限隔离、修订冲突、换绑等待窗口、旧设备续签拒绝，以及 Android Debug 实包。真实发信和两设备现场联调保持 `verification_pending`。
- 2026-12-09，本地隔离 PostgreSQL 18.3 上 `go test -count=1 -v ./...` 通过 8 项，包含 HTTPS 接口联调与本地 SMTP TLS 接收验证。`go vet ./...` 和两种 Compose 配置校验通过。运行角色具备新版就绪查询所需权限，旧邀请码写权限和管理员密钥更新权限均未开放。
- 2026-12-09，Android `KiyoriTicketVerifierTest` 三项通过。最终 `:app:assembleDebug` 通过，APK 校验为 `com.kiyori`、`0.1.0 / 1` 并通过 v2 签名验证，SHA-256 为 `8645988e5507ee5ab733bcf2b85ceacfcdbfe79ef10e15a951ab73ea39dab47c`。两仓库交付为本地未提交变更。

## 注册入口与账号恢复

- 本轮起点的生产镜像 `75cc622b7ed404a0fc702e27570260664b095e97` 只返回旧注册开关，数据库迁移仅到 `001_initial.sql`。新版保留注册和找回入口，并按旧接口、运营关闭、缺少邮件配送与网络失败显示可执行的状态。
- 先扩展验证码用途和运行角色授权，再接入用户名、密码与邮箱找回接口，最后接入 Android 表单。验证账号身份保持、原密码校验、用户名冲突、恢复用途隔离、并发消费、邮箱不存在响应和全会话撤销。新凭据管理依赖 `003_account_recovery.sql`。
- 2026-12-09 已获授权创建线上管理员，并用真实站点验证登录、概览、退出。登记材料按本机受限文件交付，远端临时副本清理。管理员配置与服务版本上线分别验收。
- 2026-12-09，生产备份在隔离库完成恢复演练，并先验证了新版运行账号权限、三项迁移和就绪接口，再停写取得回滚快照并上线 `afc2301b3c20b5caacfc4bc6ec0f25cfb72b4b40`。公网 `/readyz` 返回 204，后台引导可见，交付的二维码与密码在新版公网经过登录、概览与注销复验。SMTP 尚未配置，生产策略返回 `email_unavailable`。账号管理和自助换绑能力已开放。
- 2026-12-09，隔离 PostgreSQL 与 HTTPS 回归通过 10 项，Android 账号用例通过 6 项。最终 Debug APK 的 SHA-256 为 `ea071e182544f3d0333d8f43414207a540b2cd89573f199271ae376fec3ac510`，通过 v2 签名检查与账号入口代码核验。真实 SMTP 发信和 Android 设备交互保持 `verification_pending`。

职责和配置见 [账号与权益](../../doc-src/contracts/kiyori_account.md)。VPN 的运行与验收独立，见 [应用代理专项](../application_network_proxy/index.md)。
