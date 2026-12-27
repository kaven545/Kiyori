---
status: partial
---

# Kazumi 番剧模块

## 当前范围

### W006 弹幕服务凭据草稿（G143 / F19-01）

- 全局设置与播放面板共用 `PlayerDanmakuSettingsUi`。仅调整 AppId 与 AppSecret 的编辑生命周期，保留服务地址、展开状态及正式凭据的存储方式。
- 在两个入口用合成标记检查恢复快照和重建结果，核对收起、保存、清除及失败时的草稿行为。仅用模拟存储验证委托，真机重建和正式存储另验。
- W003 为验收前置。V19-01 的多宿主旋转、分屏与重建现场，以及 V19-02 的 `DanmakuInputRestorationTest` 均为 `verification_pending`。如需撤回展示调整，保留草稿禁存约束和回归用例。

### 2026-12-10 girigirilove 同名线路崩溃与 HONOR 日志复核

- 基线：干净的 `main@e0bac360c40466ce3b4d410cf6fc3b918161ca0e`。用户授权修复崩溃、主动审查关联缺陷，分析应用及代理日志，完成验证、提交并推送；原始报告和日志只在本机读取。
- 目标与范围：修复详情观看抽屉、规则独立来源页的重复线路名身份冲突及选错线路，核查本次代理出站、番剧检索和天气失败；保留所有线路、原始线路/集数索引、历史、下载、规则与唯一播放器/网络 owner。
- 计划与验收：真实 Compose 布局复现 → 两入口统一索引选择与操作取消 → 规则解析/布局/网络回归 → 文档、正式准备、串行 Debug APK 及实包核验 → 精确候选提交、新鲜克隆与远端 ref 核对。无设备连接，真实 HONOR 播放和原网络出站保持 `verification_pending`。
- 根因证据：新增真实布局回归在修复前抛出与报告完全一致的 `Key "chs" was already used`。两个入口原先都用名称作 LazyRow key，并以 `indexOfFirst` 按名称选路；同名线路既会崩溃，也无法选择第二条。线路名属于外部展示值，不能去重合并或覆盖原线路身份。
- 日志事实：应用导出含 24 条番剧源检索错误（12 源各两次），均为 TLS EOF；天气出现两轮短暂连接失败后的重试及最终失败。代理导出显示本地控制器和 mixed-port 正常，但相关目标经同一订阅兜底策略组出站超时，随后客户端握手连接关闭。此证据不能把远端不可达归为规则解析、证书校验或核心进程崩溃。
- 时序边界（Asia/Shanghai）：原始崩溃为02:01旧主进程，新增日志为02:04重启后的另一主进程；代理行的 UTC 时间加8小时后与应用日志对齐。核心02:04:30就绪，源站检索在02:04:39及02:04:47失败。代理导出结束于02:05:05，未包含应用02:06的第二轮天气失败；两份日志不是同一时间窗口，亦未记录原崩溃当时的完整页面状态。
- 应用日志复核：未见新增 ANR、原生崩溃或工具包加载错误。Root 状态由未确认授权变为已授权，重复探测日志本身不证明权限失效；无证据支持改动权限或禁用检测。天气重试使用相同端点和路由，后续仍失败，不能靠修改 TLS 版本、绕过证书或硬编码直连恢复。
- 代理日志复核：共 `102 INFO / 42 WARNING / 27 ERROR`；42 次核心告警均为同一兜底策略组的 `context deadline exceeded`。27 次请求错误均 `callCancelled=false`，分别是 24 次源站检索、2 次天气和1次 Bangumi 请求；另有16次 INFO 取消，不算连接故障。核心出站告警与请求错误属于不同层次，不能累加为69次业务请求失败。
- 实现增量：重复线路追加原始编号，仅按原索引选择；切线取消旧解析。番剧网络诊断区分 TLS EOF、证书校验、DNS 与嵌套超时，提示检查命中策略组/节点。代理日志补全控制器实际返回的所有策略组选择链，包含默认兜底组；没有新增重试、切换节点、关闭证书校验或自动直连。
- 风险与回滚：仅撤销本轮精确差异即可回滚，无数据迁移、依赖或版本调整；不变更用户节点/策略，不绕过 TLS、不自动直连或更换站点。缺少设备及其实际节点出站条件时不宣称网络连接已修复。
- 定向回归（2026-12-10）：最终9组 JVM/Robolectric 共 **130 项通过，0 失败/错误/跳过**，包括完整 `AnimeScreenTest` 36、规则解析36、播放交接6、播放器一致性4、内置规则3、代理日志13、代理矩阵5、代理策略17及天气模型10。旧实现的重复键回归先失败，修复后两入口均可选择第二条同名线路，真实规则夹具保留所有线路与选集。证据为忽略的 `work/anime-log-regression-20261210.log` 与测试 XML。
- 静态检查：正式开发准备 PASS；文档620文件零问题，`git diff --check` 通过。根 README、版本、依赖、终端子模块、用户账号与代理配置均无变更。
- 最终串行 Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（1m58s / 332 tasks），唯一 launcher、脚本代理和播放器包体验证通过。APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，686838188字节，SHA-256 `f7f200799f7e68ab6a0629773a5ae5594339f31a1ed328dbe209c2424871d8ff`。
- 实包审计：`tools/android/audit_android.py` 通过，独立 signingReport 确认预期签名锚点，V2签名、80个native库的16 KB ELF/ZIP对齐、JNI和动态依赖闭包通过；报告 `work/anime-apk-audit-20261210.json`，`deviceVerified=false`。
- 当前阶段：本地修复、日志分析及上述验证完成；按11文件精确清单提交推送，候选提交后的克隆、链接与远端ref结果另记任务日记。HONOR实际播放、订阅兜底组最终节点及其出站连通性保持 `verification_pending`，不把诊断增强写作节点连接已恢复。

### 2026-12-02 真机番剧源修复（Android Harmony DOM 崩溃与联合相对 XPath）

问题与根因：

- 真机检索实测发现全部 XPath 番剧源（`7sefun`、`AGE`、`DM84`、`MXdm`、`akianime`、`baimao`、`mutefun` 及各 API 源的 XPath 选集页）报错 `DocumentImpl.getUserDataMap(NodeImpl) on a null object reference`。根因为 Jsoup `W3CDom.fromJsoup` 在根 `Document` 上调用 `setUserData`，在 Android Apache Harmony `DocumentImpl` 中触发空指针（桌面 JVM Xerces 不会复现）。
- `ezdmw` 等规则的相对联合 XPath（`/self::*[...] | /self::*[...]`）在标准 JAXP 下会从文档根求值而非当前节点。
- 网络 `IOException` 报错过于笼统，难以区分超时、DNS、TLS 握手或代理问题。

修复改动：

- 在 `AnimeRuleEngine.kt` 移除 `W3CDom` 依赖，改为 `jsoupToW3CDocument` 直接构建无 `setUserData` 调用的 W3C DOM，并清洗 Vue/Alpine 等非 XML 1.0 属性名与非法控制字符；同时新增 `normalizeRelativeXPath` 对非文档节点下的顶层联合分支前导 `/` 与 `//` 统一补全 `.`。
- 在 `AnimeNetwork.kt` 细化网络异常中文诊断文案（区分超时、DNS、TLS/SSL 握手、连接被拒等）并提示切换代理分流或用自带浏览器打开官网。
- 在 `AnimeRuleEngineTest.kt` 新增模拟 Android Harmony `DocumentImpl.setUserData` 抛 NPE 的动态代理回归与 `ezdmw` 联合相对 XPath 回归。

外部站点实况（非客户端故障，2026-12-02 实网探测观察）：`LMM`（`www.lmm22.com`）`/index.php/ajax/suggest` 上游返回 HTTP 404 JS 加载页、`ezdmw` 上游提示“网站维护中”、`xfdmneo` 上游返回 HTTP 500、`dalvdm` 触发 Cloudflare 403、`aafun`/`mgnacg`/`moonci` 依赖网络/代理线路（直连环境下可能 TLS 中断）。

本地验证（2026-12-02）：

- 定向 JVM 回归（`AnimeRuleEngineTest` 34、`AnimeBundledRulesTest` 3、`AnimeSourcePlaybackTest` 6）：共 43 项通过，0 失败，0 跳过，零编译警告。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 28s），`verifySingleDebugLauncher`、`verifyDebugScriptProxyRuntimePackaging`、`verifyDebugPlayerRuntimePackaging` 全部通过；实际产物 `build/android/app/outputs/apk/debug/app-debug.apk`（692,771,293 字节，SHA-256 `258898d088d4b673db63ee84212cbef52a406ae856d64e66ef8ec490ad8d321b`）。
- 真实 Android 设备重新安装实测保持 `verification_pending`。

### 2026-12-02 Kazumi API 9、活跃番剧源、官网直达与代理规则模式全链路重构

本轮目标：深度重构工具箱“番剧”体验与规则兼容性，全面对齐上游 Kazumi v2.4.7（`66caffa212ef`）与 KazumiRules（`64ea35976c38`），彻底解决大量番剧源失效及更新失败问题，增加直达内置浏览器访问番剧源官网入口，并打通“番剧 ↔ 内置浏览器 ↔ 视频播放器 ↔ 内置网络代理（规则模式）”四方联动全链路。

核心改动：

- **网络代理全链路闭环**：`KiyoriApplication` 启动即注册浏览器网站直连策略；`AnimeNetwork` 拆分进程级共享 `APP_SERVICES`（Bangumi/规则仓库/同步）与 `BROWSER`（番剧源抓取/选集/媒体探针，同步共享浏览器站点直连、UA 与 Cookie）；`AnimeBrowserResolver` 在隐藏嗅探与 POST 验证前显式等待 `KiyoriNetworkProxyManager.awaitStartupReconciliation()` 并补充 Performance Resource 候选采集；`PlayerMediaTransportResolver` 与 `PlayerMediaStreamBridge` 切换为动态 `PLAYER` 路由 + 连接退役守卫，并新增非破坏性 `#EXTM3U` 首部 peek 探测，彻底杜绝无后缀/伪装 MIME 的 HLS 分片逃逸出代理规则模式与广告过滤链路。
- **Kazumi API 9 与活跃番剧源修复**：规则引擎升级至 API 1–9，支持 `searchApiConfig.sourceTemplate`、Dart `xpath_selector` CSS 风格属性谓词（`*=`/`^=`/`$=`/`~=`，适配 TvTFun 等最新规则）、HTTP 403/429/503 与 `cf-mitigated: challenge` 挑战页识别以及默认 Referer/Accept-Language；随包快照更新为最新 18 个官方活跃维护源（移除 70 个 `deprecated: true` 死源），启动自动升级旧版内置源并自动停用遗留废弃源；规则仓库对齐 Kazumi v2.4.7 提供 `gh-proxy`/`ghfast`/`GitCode`/`GitHub 直连` 镜像及基于 `index.json` 的 4 路并发智能批量更新。
- **UI 体验、官网直达与代理联动**：新增 `AnimeProxyBridge` 只读投影唯一 `KiyoriNetworkProxyManager`，在规则页、单源页、来源抽屉、规则管理与我的页提供实时代理状态条、四方链路诊断弹窗及规则模式单源分流菜单；全链路新增直达自带浏览器打开番剧源官网/详情页/本集网页入口；新增首页与详情页“继续观看”横幅、时间表今日定位与计数、来源抽屉“仅看有结果”过滤与本会话有效源标记、长篇 50 集分段条与失效旧源一键清理。

本地验证（2026-12-02）：

- 定向 JVM 与 Compose 测试（`com.kiyori.feature.anime.*`、`PlayerMediaProxyBridgePolicyTest`、`KiyoriNetworkProxyPolicyTest`）：157 项通过，0 失败，2 条件跳过（Live 联网探针）。
- 正式准备检查 PASS，文档检查 617 文件 / 0 问题，`git diff --check` 通过，本轮修改文件零架构边界违规。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（2m 04s），唯一启动器、脚本代理与播放器包体校验通过；实际 APK `build/android/app/outputs/apk/debug/app-debug.apk`（692,771,293 字节，SHA-256 `cf718e264986aa3beb0781ee68a6a3af883bf737e1e5125be02644219a55a484`）包内 18 条活跃规则全部匹配 `snapshot.json` SHA-256。
- 真实设备播放、Mihomo 规则模式真机分流与第三方站点在线验证保持 `verification_pending`。

### 2026-10-13 设置账号接入与我的细节完善

本轮目标：在设置“我的账号”加入 Bangumi，共用原账号与加密凭据；统一番剧我的及子页的视觉层级、导航、表单反馈和结果状态。
按顺序接入账号与设置搜索，完善本地概览和分组，修正嵌套子页返回、同步表单草稿与预览、存储清理确认、以图搜番空结果反馈。
保持游客、规则与原浏览器/播放器/下载 owner，沿用现有主题，不提交推送或操作设备、远端收藏。
基线仍为 `main@2f22694958a542b13713e2b1a784ea5484af2733`，已有工作全部保留；增量回滚/审阅起点为 `work/anime-mine-refine-20261013/baseline`。
验证：账号、同步、Compose 导航和设置搜索定向回归；深浅主题与窄屏大字体截图；文档检查与串行 Debug APK。
当前状态：实现与本地验证完成，现场验收 `verification_pending`。

- 设置“我的账号”新增 Bangumi 行，设置搜索可定位 Bangumi/追番令牌；与番剧共用同一账号实例、登录界面和加密 owner。原账号写入/退出在提交后立即发布状态，避免切线程时取消导致两入口短暂不一致。
- 完善本地概览与语义分组、登录方式选择/显隐/取消、子页父级返回、同步草稿保护与重读失败提示、完整懒加载预览、WebDAV 输入校验、清理记录数确认和以图搜番空结果反馈。
- 定向回归（2026-10-13）：账号 10、资料互通 12、凭据 5、Compose 32、设置搜索 5、设置页面 27，共 91 项通过，失败/错误/跳过均 0；原始 XML 留在 `work/anime-mine-refine-20261013/verification-91`。最后标签/文案调整后，32 项 Compose 再次通过。
- 截图审阅覆盖深浅主题、320 dp 窄屏及 1/2 倍字体；测试同时设置系统 fontScale/scaledDensity，保证原生 Dialog 也使用大字体。实际发现并修正 UA 浮动标签换行挤压，WebDAV 标签同步收短；登录、设置账号、完整预览、空结果与错误字段截图位于 `build/android/app/outputs/anime-ui-qa`。
- 最终串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m06s）；APK 601654369 字节，`com.kiyori / 0.1.0 / 1`，v2 签名与 16 KB zipalign 核验通过。SHA-256：`E30184617BBBAEA5FB78B9F42006487019AD7C834CA8C439F26DBDF041D985E5`。
- 文档检查 574 文件/0 问题，正式准备与 `git diff --check` 通过；根 README 未修改，无新增文档，不执行新鲜克隆检查。既有工作保留，未提交推送、未操作设备或真实账号写入。
- 待验收：Android 的设置/番剧/浏览器返回、软键盘与触控、链接播放，真实账号手动/自动同步和 WebDAV 服务；本地证据不关闭这些边界。

### 2026-10-13 我的账号、链接播放与资料互通

本轮契约：参考哔哩哔哩顶部账号卡片，提供可选 Bangumi Access Token / Cookie / 浏览器 Cookie 登录，默认推荐令牌，
保留游客检索、追番、播放与备份；账号下方提供视频链接解析播放。
按用户补充拆分为追番同步、多设备同步，保留以图搜番、规则管理、存储管理，底部设置交给 Shell 的设置首页。
历史、下载快捷入口保留。子页围绕本地资料与账号同步完善，不复制播放器、浏览器或设置 owner。

实施顺序：账号协议与加密凭据兼容；卡片、登录和链接播放；同步策略预览、并发资料保护与存储分组；
定向账号/同步/Compose 回归、文档检查与串行 Debug APK。旧站 Cookie 携带原登录 UA，
凭据仅发往 Bangumi 原站，不进入镜像、备份、日记或日志。登录不隐含上传。
官方依据为 Bangumi `dev-docs/api.yaml` 与 `server-private` 的认证和收藏实现；
同步页面参考本地 Kazumi `2768c230407d5fd8a57716160ba1a85a99161581` 的
`pages/settings/sync/sync_settings_page.dart`、`bangumi_sync_page.dart`，保持 Kiyori 原 owner 与主题。

基线 `main@2f22694958a542b13713e2b1a784ea5484af2733`，已有番剧、播放器、网络及 AI 未提交工作全部保留；
本轮回滚以 `work/anime-mine-20261013/baseline` 为增量审阅起点，不 reset/clean。
不提交、推送、安装或操作设备。真实账号写入、浏览器 Cookie 现场获取、页面触控与播放仍需现场验收。
当前状态：实现与本地验证完成，现场验收 `verification_pending`。

- 账号原站只读实测：Access Token 的 v0/me 与 p1/me 均 HTTP 200，v0 动画收藏分页返回有效 total/data 与 ISO 更新时间；所提供旧站 Cookie 使用内置安卓 UA 后 p1/me HTTP 200。仅记录状态和字段形状，不保存凭据、身份或收藏内容，未执行账号写入。
- 本地定向回归（2026-10-13）：`AnimeBangumiAccountTest` 8、`AnimeLibraryParityTest` 12、`AnimeScreenTest` 28、`AnimeSyncCredentialsTest` 5，共 53 项通过，0 失败/错误/跳过。覆盖 Cookie 原始编码与 UA、令牌兼容、原站请求、p1/v0 解析、评分保留、来源条目排除、删除与并发编辑、完整条目资料保留、原子配置更新、精简菜单及统一设置入口。
- Compose 截图覆盖深浅主题和 1/2 倍字体；审阅首页、令牌登录、追番同步、多设备同步及存储页面。截图位于 `build/android/app/outputs/anime-ui-qa`，属于本地 Robolectric 证据。
- 串行 `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m40s），标准 APK `build/android/app/outputs/apk/debug/app-debug.apk` 已核验 `com.kiyori`、`0.1.0/1`，签名及 16 KB zipalign 检查通过；使用当前完整工作区构建，保留其他既有改动。
- 文档结构检查与正式准备检查通过；未新增文档，不修改根 README，不执行候选提交/新鲜克隆检查。
- 待验收：真实账号写入及自动追番同步、WebDAV 真实服务、Android 浏览器 Cookie 获取、链接解析与 mpv 播放、触控与页面返回。游客使用无需登录，登录不隐含远端上传。

### 2026-10-13 无应用代理的 Bangumi 资料访问

- 核对 Kazumi 本地源码与当前官方网络实现：提供直连、ECH、镜像；新镜像搜索/评论带应用签名，不复制其凭据。Kiyori 本轮实现明确的公开 v0 镜像与图片加速，ECH、原站评论和账号同步保留现有边界。
- 本机关闭 HTTP 环境代理的读取探测：`api.bgmapi.com` 公开条目、POST 搜索、周历返回 HTTP 200 且结构正确；`api.bgm.tv` 同次探测超时。该结果不等同 Android/所有运营商可达。
- `AnimeRepository` 持有本机访问方式；列表、详情和封面使用同一设置，失败不自动换源。用户/账号/凭据请求不外发到公共镜像。
- 验证队列：URL/凭据边界 JVM 回归、Debug APK；Android 首次加载、封面与网络切换保持 `verification_pending`。
- 本地证据（2026-10-13）：7 项访问方式/凭据/接口错误/本机偏好回归通过；使用应用 User-Agent、关闭 HTTP 环境代理获取公开条目 HTTP 200，封面加速返回 HTTP 200 `image/jpeg`。镜像对缺少适当 User-Agent 的探测可返回 403，不能将任意探针与实际应用请求混为一谈。
- 本轮 Debug 构建与 APK 签名、对齐及摘要已核验，统一证据见[播放器与规则代理收尾](../kiyori_browser_product_completion/index.md#2026-10-13-播放器体验与规则代理)；Android 无代理首次加载与封面保持待验收，未提交推送。
- 性能续修：来源抽屉搜索采用 12 路有界网络并发，DOM/XPath/JSON 解析移入 2–4 路后台 CPU 调度；每次解析复用 XPath 表达式，缓存规则排序和来源分组，避免每行扫描全部结果。保持全部启用规则、独立失败、到达顺序、验证与关闭取消。新增回归覆盖 12 路完整结果、大列表解析和调用线程响应；本轮 9 组 146 项播放器/番剧/哔哩回归零失败。实际 Android 帧时间、真实站点吞吐保持 `verification_pending`。

### 2026-10-11 全仓验收与 Git 交付

本专项现有实现已随全仓提交 `23c02f90ac0610b676a90de7ef819d61485d0e84` 正常推送 `main`。
以下较早记录中的“不提交、推送”与旧 APK 摘要保留其当轮授权和观察意义，不能作为当前交付状态。
共享折叠控件当前归属 `ui/components/KiyoriFilterExpansion.kt`，两个索引复用同一 UI 控件；
资料提交取消窗口、AtomicFile 备份恢复及跨实例凭据读写互斥已修复并有八项新增回归。
最终全量 app JVM 4,386 项无失败、8 条件跳过，AndroidTest 编译、现行 Lint 与实际 native Debug
APK 审计通过。完整验收、签名指纹、APK SHA-256 和清理边界统一见
[全仓整理记录](../documentation_system_refinement/index.md)，不在此重复维护摘要。
设备播放、真实来源、账号同步和高密度弹幕现场验收继续为 `verification_pending`。

### 2026-10-11 个人页、追番、规则与弹幕体验

本轮目标：统一独立番剧和哔哩番剧索引的“更多筛选 / 收起更多”箭头、较小字号和紧凑间隙；
重新设计追番、规则、我的与自有子页，删除“关于番剧”。追加重点为参考 Kazumi 弹幕设置和屏蔽编辑器，
接通来源过滤、字重、描边、彩色、海量模式和倍速跟随，不能只增加无效开关。

参考：本地 Kazumi `2768c230407d5fd8a57716160ba1a85a99161581` 的 `my_space_view.dart`、
`danmaku_settings.dart`、`danmaku_shield_editor.dart` 和 `player_item.dart`。
视觉消费 Kiyori 现有搜索框、表面颜色和圆角；播放器偏好、下载任务、番剧资料继续由原 owner 持有。

实施顺序：

1. 两个索引入口、我的统计/双入口/设置分组，以及追番与规则的紧凑查询。
2. 历史批量卡片、下载分组/中文任务状态、来源搜索、规则编辑分区、以图搜番、同步与存储分组。
3. 弹幕设置与运行时贯通，屏蔽规则逐条编辑、正则验证、恢复默认确认及真实绘制预览。
4. 定向行为与窄屏/双倍字号 Compose 核对、文档检查和串行 Debug APK 构建。

基线为 dirty `main@17cece33b`。原番剧目录与文档未跟踪，另有既有跨平台、浏览器和播放器改动；
全部保留。回滚只撤销本轮增量，不 reset/clean；不提交、推送或操作设备。
共享播放/网络/下载/主题设置继续复用原页面，避免复制设置体系。
风险为批量选择命中、窄屏大字体、弹幕高密度性能与旧偏好兼容；设备播放与账号同步保持 `verification_pending`。

本轮代码与本地验证完成，设备交互状态为 `verification_pending`。实现结果：

- 两个索引共用 `BiliFilterExpansion`；“更多筛选 / 收起更多”与上下箭头使用 labelMedium、30dp 最小视觉高度、零纵向内容内边距。
- 我的页改为观看概览、同排历史/下载、内容与播放和资料与连接分组；所有设置入口保留，删除关于页及其路由。
  历史/追番批量点击封面选取；规则启用状态筛选、单行操作菜单、四区编辑器；同步/存储/图片检索分卡。
- 弹幕来源、显示、样式、屏蔽与恢复默认共用原 owner。新增来源筛选、字重、描边、彩色、海量模式、倍速跟随；
  XML/JSON 解析、过滤、排版与 Canvas 贯通，旧偏好可读。屏蔽新增/删除写原同步账本，正则先验证；恢复默认需确认。
  样式预览使用真实绘制层且不构造播放请求。修复测试发现的空媒体请求、画布零尺寸、深色组标题颜色和无效JSON草稿切区风险。
- 2026-10-11 `:app:testDebugUnitTest` 定向 AnimeScreenTest / PlayerCompanionPolicyTest / AnimePlayerParityTest：
  42 项，0失败/错误/跳过，BUILD SUCCESSFUL（2m58s），`work/anime-ui-tests-verified.log`。
  最后显示修正复测 2 项，0失败/错误/跳过，BUILD SUCCESSFUL（2m9s），`work/anime-ui-display-tests.log`。
  最终规则编辑器与分集评论布局复测1项通过（53s），`work/anime-ui-editor-final-test.log`。
  Compose 深浅色、320dp与双倍字号截图位于 `build/android/app/outputs/anime-ui-qa`，人工复核我的、追番、规则、历史、同步、存储和弹幕预览/样式/屏蔽。
- 正式准备 PASS，架构 m03 PASS，文档574文件0问题，`git diff --check`通过。
- 串行 `:app:assembleDebug --no-daemon --console=plain` BUILD SUCCESSFUL（1m41s），`work/anime-ui-assemble.log`。
  唯一启动器、脚本代理及播放器包体检查通过；`export_android.py`核验实际身份、native模式及稳定字节。
  APK：`build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-11 02:41:31（Asia/Shanghai），598565572字节，
  SHA-256 `fe70f571e2b740f9236cf30855fffd8870c046c4900bd0fe783f6eb16742cb46`。

保留 dirty main 基线；未提交推送、未改 Kazumi、未安装或操作设备。没有新增阻塞。
真实Android弹幕高密度/倍速/硬件绘制、系统大字体触控、弹幕服务凭据和账号同步仍待现场验收；本地截图不替代设备证据。

### 2026-10-11 真实播放链路与来源抽屉

目标：全页遮罩与顶部展开；修复截图中的来源名被错误文字挤成竖排，来源按首次有效结果到达排序；
优化来源/选集子页、返回保留结果；核验“葬送的芙莉莲”真实规则检索、播放页解析与媒体请求。
自动解析保持隐藏，共享浏览器提供本集网页手动嗅探入口，退出恢复番剧详情与抽屉。
阶段：源码/截图与真实网络探针 → 抽屉和返回状态 → 规则/媒体解析 → 定向测试/截图 → 串行Debug。
影响番剧、浏览器宿主装配和媒体解析契约；复用唯一WebSession与PlayerSession。
基线dirty main@17cece33b，保留全部已有工作；不提交推送、不改Kazumi、不安装或操作设备。
风险为解析URL/头部/Cookie、iframe/MSE、广告片段、取消和并发排序、浏览器历史与返回所有权。
回滚只撤销本轮增量；验收按源码、真实HTTP、JVM、构建和设备分别记录，现场保持verification_pending。

2026-10-11本轮结果（Asia/Shanghai）：

- 已实现详情全页遮罩和顶部展开、首次结果到达排序、短错误状态与独立完整错误、来源身份及紧凑选集。
  返回来源保留结果；本集网页在原番剧树上层取得共享浏览器租约，顶栏返回/关闭恢复原详情和抽屉。
  自动解析不创建后台悬浮锚点；临时WebSession从人工窗口/历史/恢复投影排除，并在取消时释放。
- 修复XPath章节Cookie与相对链接基准、嵌套MacCMS JSON/百分号与Base64、Artplayer配置和视频元素候选。
  候选采用真实Range样本验证，4并发/单次6秒/总30秒，头部变化可重验；网页与错误响应拒绝作为媒体。
  嵌入浏览器设置/下载设置连接原Shell导航；对应Shell增量经审阅后更新受保护hash快照，未放宽架构允许集合。
- `work/anime-deep-tests.log`：56项，0失败/错误/跳过，7m45s；其中生产Kotlin网络探针对86条规则搜索
  “葬送的芙莉莲”，18来源返回搜索结果，14来源解析出剧集列表，部分后续播放页请求失败。
  `work/anime-live/kotlin-report.json`保留实际请求/解析观察，原规则快照未改动；该数字不代表全部来源可播放。
- 最终 `:app:testDebugUnitTest` 定向番剧UI/规则/播放及BrowserHome导航与媒体探针：
  61项，0失败/错误/跳过，BUILD SUCCESSFUL（3m26s），`work/anime-deep-final-tests.log`。
  MockWebServer验证Range/Referer/Cookie、HTML拒绝、凭据重定向拒绝和取消；
  浅深色320dp双倍字号截图复核来源错误、顶部展开和选集，目录`build/android/app/outputs/anime-ui-qa`。
- 生产媒体验证得到9ciyuan、MXdm、WYDM的HLS清单；FQDM媒体证书过期而被拒绝。
  Python/FFmpeg初次继承宿主HTTP代理返回403；只在本次探针进程移除代理以匹配Kotlin直连后，
  三源均返回206和有效HLS，FFprobe识别H.264/AAC、1080p/720p、约1594秒。
  FFmpeg对三源各实际解码1秒音视频，全部exit0；报告`work/anime-live/ffprobe-direct-report.json`
  和`decode-direct-report.json`。应用代理配置保持原样，此证据不替代Android播放器、动态WebView或整集验收。
- 架构检查PASS（m03），正式准备检查PASS，文档574文件0问题，`git diff --check`通过。
- 最终 `:app:assembleDebug --no-daemon --console=plain` BUILD SUCCESSFUL（1m58s），
  `work/anime-deep-assemble.log`；唯一启动器、脚本代理与播放器包体核验通过。
  `export_android.py`核验`com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，598565572字节。
  APK为`build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-11 01:27:13，
  SHA-256 `4d90106b06d3746d0a3b3aabdadb2b3b583cdf7e78bb628941e3cd5ec290d1ea`。
  导出器未独立检查签名或设备。

本轮源码、网络和构建交付完成，整体状态为`verification_pending`。用户明确仅做上述验证，
未安装APK或操作MuMu；Android动态iframe/验证码、隐藏WebView挂载、浏览器实际返回、mpv与硬件解码仍待现场验收。
失效域名、过期证书、HTTP拒绝和无结果来源按真实失败展示，不宣称86源全部修复。
保留dirty main@17cece33b，未提交推送，未修改参考Kazumi。下一验收为目标Android设备的本集网页、
嗅探播放及回原番剧抽屉，另按具体失效站点继续维护规则，不能以本地构建替代现场。

### 2026-10-11 共用搜索历史与播放来源抽屉

目标：搜索历史直接复用浏览器全屏搜索同一块UI，包括标签、编辑/清空/完成、删除草稿和清空确认；
无痕按钮复用同一组件，映射现有番剧privateMode。数据仍由AnimeRepository持有，不复制浏览器历史。
“制作人员”标签改“制作”。开始观看打开浏览器同款可拖动抽屉，全部启用源并行检索、逐源发布状态和结果；
来源分组、首个结果自动展开、独立重试/验证码、搜索词与别名、线路选集沿用Kazumi来源面板关系。
列表和选集减少间距；检索/解析选集不弹等待对话框，进度在抽屉内部。关闭抽屉取消网络与选集解析。

阶段：共用组件抽取 → 独立来源请求/状态发布 → 紧凑抽屉与Back → UI/状态测试及截图 → 串行Debug。
影响番剧、浏览器历史共用呈现和测试；不更换持久owner或规则协议，不改参考仓库，不操作设备。
基线dirty main@17cece33b，保留全部既有改动，不提交推送。风险：浏览器重复历史身份、删除草稿回滚、
来源并发取消与代际、慢源阻塞、空规则、验证码、抽屉大字体视口和返回。

2026-10-11本轮证据：

- 最终 `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.AnimeScreenTest'
  --tests 'com.kiyori.feature.browser.WebSessionSearchUiPolicyTest' --no-daemon --console=plain`：
  BUILD SUCCESSFUL（2m22s），番剧24项、浏览器4项，共28项，0失败/错误/跳过；
  日志 `work/anime-common-final-tests.log`。覆盖共用历史、编辑删除草稿/Back回滚/完成提交、清空确认、
  抽屉立即打开、独立来源状态/重试/关闭、原集数播放下载。真实本地MockWebServer快慢源用例确认
  慢源未返回时快源结果已经可见，关闭并重开不会发布旧请求结果。
- 浅深色390dp常规字体和320dp双倍字体截图已复核，历史标签/编辑、来源分组、管理项换行及选集正常。
  截图目录 `build/android/app/outputs/anime-ui-qa`；`anime-real-parallel-source-search.png`
  为本地快慢源网络夹具，不代表真实站点播放验收。
- `check_architecture_boundaries.py --repository .` PASS（m03）；正式准备检查PASS；
  文档574文件0问题；`git diff --check`通过。初次架构检查发现番剧引用浏览器私密按钮，
  已将按钮下沉为领域无关共用UI后复测通过，未扩展架构允许清单。
- 最终 `:app:assembleDebug --no-daemon --console=plain` BUILD SUCCESSFUL（1m43s），
  日志 `work/anime-shared-source-assemble.log`，唯一启动器、脚本代理与播放器包体核验通过。
  `export_android.py` 实际核验为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，598565572字节；
  APK `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-11 00:25:00（Asia/Shanghai），
  SHA-256 `02520bf79423aad8939a75da609db68bac55a70a1bcc3d4f9c860bdb03d250c4`。
  导出器未独立检查签名或设备。

本轮实现、本地验证及Debug交付完成；真实站点检索/验证码/播放、系统键盘、触控与抽屉拖动仍为
`verification_pending`，无新增阻塞。保留dirty main@17cece33b，未提交推送或操作设备。
最短下一验收为现场检查搜索历史编辑/无痕、开始观看立即打开抽屉、逐源结果与关闭取消、选集播放下载。

### 2026-10-10 全屏搜索与筛选抽屉

目标：根顶栏搜索进入全屏搜索历史页，移除搜索正文的排序/以图搜番/筛选/隐藏选项和高级语法提示。
提交后保留同一搜索顶栏，正文首行显示“搜索结果：n部番剧”、排序图标、筛选图标。
排序支持热度/匹配/评分/排名；筛选复用索引题材/年份/月份/星期/评分，沿用题材/月/星期多选。
抽屉直接复用浏览器历史/下载的 `KiyoriDraggableBottomDrawer` 与部分展开比例；草稿应用后统一查询，
关闭丢弃未应用草稿，重置只重置草稿。隐藏看过/抛弃移入抽屉。数量显示当前已加载且筛选可见条目，随分页增长，
不把Bangumi未投影的原始总数冒充最终筛选数量。高级输入仍可解析，但不在初始页展示语法说明。

计划：核对浏览器与Kazumi → 搜索历史/结果状态及抽屉 → 定向查询/交互/视觉验证 → 串行Debug构建。
风险：草稿触发多次请求、旧分页污染、输入编辑返回历史、抽屉取消/Back、大字体视口与底部操作。
影响文件为番剧UI与契约/指南，保持唯一AnimeRepository/Network与分页owner；不改浏览器、参考Kazumi或设备。
基线dirty `main@17cece33b`，保留全部既有未提交工作；本轮不提交推送。
2026-10-10本地验证：`AnimeScreenTest` 21项、0失败/错误/跳过，BUILD SUCCESSFUL（2m01s），
日志 `work/anime-search-verified-tests.log`。覆盖搜索初始正文移除、顶栏不变、结果可见计数、
草稿无网络请求/应用一次查询/取消保留、多标签与真实月份星期投影、排序取消旧响应及Back关闭抽屉。
浅深色390dp常规/320dp双倍字体截图已复核。中间失败为退出动画期间Back仍被消费及夹具时钟不一致，
已分离visible/mounted并同步测试动画时钟，最终复测通过。以图搜番移至“我的”，保留识别链路。
`check_formal_readiness.py --repository . --require-main` PASS；文档574文件0问题；`git diff --check`通过。
最终 `:app:assembleDebug --no-daemon --console=plain` BUILD SUCCESSFUL（1m39s），
日志 `work/anime-search-assemble.log`；唯一启动器、脚本代理、播放器包体核验通过。
`export_android.py` 实际产物核验为 `com.kiyori / 0.1.0 / 1 / arm64-v8a / native`，598565572字节，
APK `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-10 23:47:55（Asia/Shanghai），
SHA-256 `57eb7176cce5d8515dcca274dc03dd6abb596d1e8305855e5fbe751b90726394`。
导出器未独立检查签名或设备。实现、本地验证与构建已交付，设备键盘/触控/拖动/Back仍为
`verification_pending`，无新增阻塞；dirty main@17cece33b保留，未提交推送。

### 2026-10-10 详情布局与自动分页

目标（按用户最终确认）：索引恢复展开/收起，展开后按题材/年份/月份/星期/评分/排序排列；
“全部季度”改为“全部月份”，提供全年1月至12月，位于年份下方，星期位于月份下方。
题材、月份、星期支持点击添加/再次点击取消，“全部”清空该行；年份、评分与排序单选。
题材按接口且关系组合，月份与星期按或关系组合，不混淆多日期条件的交集和并集。
索引、搜索与详情评论触底自动分页。
详情直接依据本地 Kazumi 的 `info_page.dart`、`bangumi_info_card.dart`、`info_tabview.dart`
和 `source_sheet.dart`，采用封面柔化背景、资料头部、概览/吐槽/角色/关联/制作人员五标签，
开始观看进入独立来源/选集底部面板。标签名称同原版为概览/吐槽/角色/关联/制作人员。
顶栏收纳资料操作，保留评分、追番、别名及全部播放下载能力。
最终追加优化：删除追番下方评分与吐槽，改为 Kazumi 填充追番按钮；右栏资料与按钮和封面共用高度，
按钮底边齐平；五标签均分可用宽度、直接衔接封面，概览标签减少间距。大字体按实测文字同步增高头部。

阶段：核对参考 → 扩展筛选与可取消自动分页 → 详情与来源面板 → 定向交互/视觉验证 →
串行 Debug APK 构建与实际产物核验。影响限于番剧 UI、分页状态及契约/指南。
基线为 dirty `main@17cece33b`；全部既有工作保留，不提交推送，不修改参考仓库，不操作设备。
风险重点：筛选/导航取消、空筛选页推进、分页错误反复请求、评论末页、标签滚动位置、
窄屏大字体和底部面板返回。验证使用实际 Compose 夹具及 MockWebServer，现场保持 `verification_pending`。
回滚只针对本轮增量差异，不回退既有番剧实现。

筛选依据：月份使用真实首播月份，选定年份通过 `air_date` 请求所选月份的包围区间，
再投影月份并集；全部年份按每页首播日期投影。索引不再复用季度窗口；高级搜索与时间表的
季度语义保留。星期同样使用首播日期，不伪造不被接口支持的条件。
2026-10-10 核对 [Bangumi 官方 v0 schema](https://github.com/bangumi/api/blob/master/open-api/v0.yaml)
和 Kazumi `search_filter_sheet.dart`：搜索条件没有地区或完结状态。
用户提到的这两项属于可选增强，本轮不使用标签或年份近似，不显示无效筛选；可靠接入需另有权威数据契约。

2026-10-10 本轮证据：

- 最终月份与详情版本运行 `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.*' --no-daemon --console=plain`：
  79项中78项通过，唯一失败定位为Material按钮可见底边4dp偏差；修正产品布局后运行
  `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.AnimeScreenTest' --no-daemon --console=plain`：
  BUILD SUCCESSFUL（2m07s），20项、0失败/错误/跳过。其余59项含26项规则/查询验证此前通过，
  最终相关改动已全部复测通过。日志分别为 `work/anime-final-tests.log` 和 `work/anime-final-ui-tests.log`。
  覆盖全年月份横滑/多选/清空、折叠保留、真实首播月份/非连续月份并集、首播星期、原始分页偏移、
  空筛选页自动继续、触底/加载/失败重试、标签独立位置、人物/关联点击与来源选集播放下载。
  几何断言覆盖封面与按钮底边、五标签均分宽度及与封面直接衔接；浅深色390dp常规字体和320dp双倍字体截图已复核。
- `check_architecture_boundaries.py --repository .`：PASS（m03）；
  `check_formal_readiness.py --repository . --require-main`：PASS；
  `check_documentation.py --repository .`：574文件、0问题；`git diff --check`通过。
- 最终 `:app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL（1m49s），
  唯一启动器、脚本代理与播放器包体核验通过。`export_android.py` 实际包/旁车核验：
  `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native、598565572字节；
  APK为 `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-10 23:03:54（Asia/Shanghai），
  SHA-256 `d6e27523fa633f546e1b9f4604238b967e3ba2119eecabbc85a4090579f40dee`。
  构建日志为 `work/anime-final-assemble.log`；导出器未独立检查签名或设备运行。
- 中间验证失败为JVM面板/提示资源未挂载、JUnit方法返回类型和海报主线程等待；
  均已定位修正并复测，不以中间结果代替最终证据。实际图片夹具仅为本地几何海报，不冒充在线封面。

本地功能/构建交付完成；真实Android触控、系统Back、底部面板键盘/动画、横屏、真实验证码/解码
与用户视觉认可仍为 `verification_pending`。没有Release、全量Lint、候选提交/新鲜克隆、远端CI或设备操作。
保留dirty main@17cece33b，不提交、不推送。最短下一验收为用户现场检查多选筛选、触底分页、
五标签滚动、开始观看/切源/播放/下载和Back链；新增本地阻塞为无。

### 2026-10-10 索引与源页面改造

本轮目标：顶栏按设置首页几何依次显示搜索、历史、下载、刷新；底栏依次为索引、时间表、
追番、规则、我的。索引参考哔哩哔哩番剧索引的横向筛选行和三列封面。
规则根页显示全部已导入来源，进入每个源可直接搜索和选集，不以 Bangumi 索引为前提。
完整内置 KazumiRules 当前快照，来源与许可证随资源保存。

实施阶段：导航与筛选 → 内置规则并入唯一 AnimeRepository → 独立源搜索/选集/历史身份 →
管理操作收纳 → 定向行为/Compose 验证 → 串行 Debug 构建及 APK 核验。
影响限于番剧领域及其契约/指南；保留 main@17cece33b 的全部既有工作，不提交推送、不操作设备。
独立源条目使用明确来源身份，不伪造 Bangumi ID，不参与 Bangumi 收藏同步或请求其分集资料。
主要风险为内置源覆盖用户修改、删除源被重新填入、请求取消与来源返回错位；定向测试验证这些边界。
回滚只针对本轮差异，不能回退已有未提交番剧实现。现场交互及第三方源播放保持 verification_pending。

本轮实现：根顶栏复用设置 40dp/22dp 几何，动作按搜索/历史/下载/刷新排列；五栏导航与
哔哩索引筛选行接线。规则根页改为源列表，管理区折叠导入/仓库，每源操作收进菜单。
独立源检索与选集直接执行该源规则，来源追番/历史/下载沿用原 owner；本地负 ID 和
原始引用随 schema 1 备份往返，Bangumi 同步与分集请求明确排除源内条目。
完整内置官方 `fce5e15a2e6b57500912d41b3f1c65bb3eb7d392` 的 86 个源、摘要清单和 MIT LICENSE。
初始化只补缺项，保留用户同名修改、禁用、顺序和删除事实。空 XPath 按实际
`xpath_selector 3.0.2` 的无步骤执行语义返回当前节点，修复官方 XY 等规则兼容性，未改原 JSON。

2026-10-10 本地验收：

- `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.*' --no-daemon --console=plain`：
  最终 BUILD SUCCESSFUL（1m 17s），74 项、0 失败、0 错误、0 跳过。
  包括完整 86 源解析/请求构造、内置合并保留/幂等/删除标记、来源身份备份与 Bangumi 隔离，
  独立源搜索/选集/返回只请求选定站点，顶栏动作顺序/40dp尺寸与五栏/50dp高度。
- 真实 Compose 渲染包含浅色/深色、390dp普通字体、320dp两倍字体，更新索引/规则五栏截图，
  补充来源卡片、源内搜索与选集截图，输出 `build/android/app/outputs/anime-ui-qa/`。
  最终宿主挂载真实 assets；早期初始化报错截图已被最后一轮覆盖。截图使用离线/测试夹具。
- 正式准备 PASS；文档检查 574 文件、0 问题；`git diff --check` 通过。
  新来源日志实际消费者与筛选组件依赖逐项登记，日志边界检查器三项定向 unittest 通过。
  最终 `check_architecture_boundaries.py --repository . --require-main`：PASS（phase=m03）。
- `:app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL（2m 4s），
  唯一启动器、脚本代理与播放器包体核验通过；实际 APK 包内 86 原 JSON 摘要全部匹配，
  快照清单与 MIT LICENSE 存在。`export_android.py` 已核验标准 APK 并刷新旁车。
  首次构建因本机构建进程未找到 CMake 4.4.4 失败；按 BUILDING 指向已有准确 CMake/Ninja，
  `local.properties` 保持忽略，仅当前进程补 PATH，未安装工具或更换合同版本。
  标准 APK `build/android/app/outputs/apk/debug/app-debug.apk`：2026-10-10 21:49:54（Asia/Shanghai），
  `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native 模式、598565572 字节；
  SHA-256 `7328465272f190470b0cc442d302c363b3f7bcfb0d522589784979b795f64a86`。

本地实现与 Debug 产物已交付，整体仍为 `verification_pending`：未运行设备触控、系统 Back、IME、
在线验证码、真实视频解码与离线回放，也未验证全部第三方站点可用性或取得用户视觉认可。
未提交推送、未安装设备；无候选提交，不运行新鲜克隆检查。下一门为 Android 现场检验
“规则 → 任一源 → 源内搜索 → 选集播放/下载 → 历史/追番返回”及索引筛选触控。

### 2026-10-10 崩溃与三列封面修复

本轮目标为修复报告 `42518574-c87b-45d3-a92f-d22c7224d9d8` 的代理订阅编辑主题缺失，
以及 `daf6f85e-413a-4cb6-893d-f7f40c310ec6` 的规则页重复 `7sefun` key；
将推荐、时间表、搜索、追番、历史和详情关联封面统一为哔哩哔哩卡片的固定三列。
基线 `main@17cece33b`，保留既有未提交功能与跨平台工作，不提交推送、不操作设备。

计划：在代理入口提供完整设置主题，区分规则安装/仓库列表身份；复用 `BangumiCoverCard`，
清理旧自适应/列表显示分支，保留旧备份布局字段、历史续播和批量管理。
风险为兄弟弹窗主题遗漏、同名规则跨区段冲突及窄屏大字体封面/操作裁切。
回滚依据 `work/crash-cover-baseline/` 本轮编辑前快照，只回滚本轮明确文件。
验收：真实 Compose 回归覆盖订阅编辑、同名规则仓库、三列几何/浅深主题/大字体及操作；
文档/差异检查、串行 Debug 构建与实际 APK 核验。设备复测与视觉认可保留 `verification_pending`。

本轮最终本地证据（2026-10-10）：

- `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.AnimeScreenTest' --no-daemon --console=plain`：
  15 项、0 失败/错误/跳过，最终源码测试报告生成于 20:41；最后增量检查同输入命中 UP-TO-DATE。
  覆盖代理订阅弹窗浅/深主题、`7sefun` 安装/仓库同屏及筛选、三列坐标、320dp 两倍字体、
  文字颜色、旧布局偏好、追番批量勾选、历史续播和删除。日志 `work/crash-cover-tests-final.log`。
- Compose 截图在 `build/android/app/outputs/anime-ui-qa/`；人工复核三列、历史/批量操作、
  订阅弹窗与深色正文。数据为离线夹具，空图片区域不代表联网封面加载结果。
  首轮几何断言误用标题坐标（列宽余数使海报高度差 1–2px），改为封面起点；
  截图发现 Column 下深色标题错误后，显式提供主题正文色，并增加实际 TextLayoutResult 颜色断言。
- `check_architecture_boundaries.py --repository .`：PASS（phase=m03）；精确登记
  `BangumiCoverCard` 共用依赖与代理页面主题消费者。主题检查器夹具清理失效 onboarding
  颜色消费者，`python -B -m unittest ci.test.test_architecture_boundaries -k m05a1`：2 项通过。
- `check_formal_readiness.py --repository . --require-main`：PASS；
  `check_documentation.py --repository .`：574 文件、0 问题；`git diff --check` 通过。
- 首次直接构建因进程 PATH 未激活 CMake 4.4.4 失败；确认本机已安装后，用既有
  `tools/cross_platform/activate.ps1 -Platform Android` 激活当前进程，再运行
  `tools/cross_platform/build_android.py`，串行执行标准 `:app:assembleDebug`：
  BUILD SUCCESSFUL（1m47s），唯一启动器、脚本代理及播放器包体校验通过。
  未安装或降级工具链、未改全局环境；前一次构建退出后才重试。
- 标准 APK `build/android/app/outputs/apk/debug/app-debug.apk`，20:50 核验：
  `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native 模式、590916749 字节，
  SHA-256 `94fdb635350672a08cd34f0aecb2bb84e06ed71681d611069d1b56ef139b7ab7`。
  实际文件 SHA 与 `build-info.json` 一致；旁车记录 dirty `main@17cece33b` 和本次构建时间。

本地修复与产物验证完成；设备上两处原崩溃场景、真实图片加载及视觉认可仍为
`verification_pending`。未提交推送、未操作设备；未形成候选提交，不运行新鲜克隆检查。

### 2026-10-10 逐项功能复刻第二批

用户要求“继续任务，逐步完成全部复刻”。本轮仍以 Kazumi `2768c230` 为只读来源，
Kiyori `main@17cece33b` 为 Git 基线；既有跨平台与 MMD 差异全部保留，不提交推送或操作设备。
上一段的功能收口只代表已实现主链路，不能代表完整功能对照已通过。

本批实现扩展到搜索历史与高级检索、收藏/规则批量管理、持久别名、评分吐槽、角色资料、
离线身份与续播、规则表单、Syncplay、HLS 广告策略、账号冲突策略及可选自动同步。
以同一 `AnimeRepository` 扩展可选 schema 1 字段，旧备份继续可读；屏蔽词归原播放器设置 owner。
随后运行定向数据/网络/Compose 回归，串行构建标准 Debug APK并核验。
风险为旧备份合并丢字段、隐私模式被远端改写、评分意外外发、选集倒序改变真实集数身份。
回滚仅限本批番剧文件和专项/契约/指南；不回滚既有未提交工作。

功能对照以用户可用行为为粒度；表中“已有实现”不代表设备或账号验收通过。

| Kazumi 来源与行为 | Kiyori 当前映射 | 本批状态/剩余边界 |
| --- | --- | --- |
| `pages/popular`、`pages/timeline`：推荐、标签、每周/季度 | Bangumi 推荐与日期投影 | 已有实现；联网与触控现场待验证 |
| `pages/search`、`utils/search_parser.dart`：名称/ID、多标签、日期/季度、评分/排名/星期、排序 | 高级 token 与现有筛选菜单 | 本批实现；定向数据/网络测试通过 |
| `repositories/search_history_repository.dart`：最近 10 条、去重、删除/清空、隐私 | 同一番剧资料 owner，删除时间戳与本机隐私设置 | 本批实现；隐私不随备份覆盖 |
| `pages/search/image_search_page.dart`：文件/网址识别及片段 | trace.moe 与原 PlayerSession | 已有实现；真实识别现场待验证 |
| `pages/collect/collect_library_query.dart`：多词名称/别名检索、状态/排序/布局 | 原追番 owner 和共用网格/列表 | 本批补持久偏好、状态计数、稳定排序和批量修改/移除 |
| `pages/history/history_list_query.dart`：检索、日期分组与管理 | 同一历史 owner；按最近条目分组与批量删除 | 本批补管理和离线任务身份；在线/离线共用集数进度 |
| `pages/info/source_alias_dialog.dart`：别名选取/自定义检索 | 同一资料 owner 的别名时间戳与共享来源搜索词 | 本批补持久编辑、删除和备份合并；空列表表示明确删除 |
| `pages/info/rating_review_dialog.dart`：评分、吐槽、标签、编辑/发布 | 本地保存/明确确认后 Bangumi 写入，旧状态不清空远端评价 | 本批实现；真实账号写入未执行 |
| `pages/info/character_page.dart`：角色完整资料/吐槽 | 角色简介、图片、完整评论数组与错误重试 | 本批实现；Next 评论 API 返回数组，未伪造分页 |
| `pages/info/info_actions_menu.dart`：复制标题/封面/外部条目 | 详情动作与系统文件选择器保存 PNG | 本批实现；文件与外部打开现场待验证 |
| `pages/plugin_editor`：导入/编辑/分享/测试/仓库、版本更新、批量/排序 | API 1–8 执行器，同一 JSON 草稿表单 | 本批补表单/新建、更新全部、防降级、批量启停/移除/导出、顺序与仓库筛选 |
| `pages/video/episode_selection_panel.dart`：选集、定位当前集、下载 | 原 PlayerSession 队列、详情选集 | 倒序与精确进度；播放器原队列已有当前项自动滚动 |
| `services/video_source`：共享 WebView/legacy iframe 解析 | 原 WebSession 媒体发现与 Cookie 作用域 | 已有实现；跨域/验证码现场待验证 |
| `services/download`：缓存队列、并发/暂停/重试/离线 | 原 BrowserDownloadManager 与本机任务 ID 关联 | 本批补离线队列/进度、番剧/来源/线路分组及整组操作；文件/URI 不随备份传递 |
| `pages/settings`：主题、播放、弹幕、超分、操作、代理、下载配置 | Kiyori 原设置 owner | 已复用播放/主题/弹幕，补下载与应用代理入口；独立壳选项不接管 Kiyori 全局导航 |
| `services/player`：定时、截图、Syncplay、HLS | Kiyori 原播放器、媒体桥接与协议适配 | 定时/截图原能力；本批补 Syncplay、在线/下载 HLS 策略；真实房间/TLS/播放现场待验收 |
| `services/sync`：本地/WebDAV/Bangumi | schema 1 条件合并、加密凭据及原屏蔽词 owner | 本批补三种冲突策略、明确开关的自动同步和内容选择；真实账号/ETag 并发待验收 |
| `pages/player/episode_comments_*`：分集简介、评论、排序/切集 | Bangumi 集数列表与原播放器面板 | 已实现完整评论/回复、切集、排序与独立错误；320dp双倍字体 UI 回归通过 |
| `player_item_panel`：外部播放/远程投屏 | 原 PlayerSession 外部交互边界 | 已接系统播放器选择和 SSDP/SOAP；真实局域网/外部应用待验收 |
| `player_danmaku_controller`、弹幕设置：自动匹配/缓存/偏移/正则/简繁 | 原 PlayerCompanions / PlayerSettingsStore | 已补条目/集数匹配缓存、正则、行间距与转换；官方鉴权需 Kiyori 自有凭据，真实服务待验收 |
| 独立 Flutter 壳、应用更新器、多平台输出、独立播放器/代理 | Kiyori 原壳、正式跨平台专项和唯一 owner | 按已接受集成边界不移植第二运行时 |

本批已补齐表内当前 Android 功能接线，但不能报告“全部复刻验收完成”；
设备、WebDAV/Bangumi 账号、Syncplay、DLNA、弹幕鉴权及第三方站点未执行项保持 `verification_pending`。

本批中间验证：第一次完整复测 42 项通过；扩展后 54 项、53 通过，唯一失败是新增状态计数
改变标签后旧 UI 测试仍点击「想看」，已按当前「想看 (0)」标签修正严格选择断言。
评分弹窗截图此前只绘制主窗口导致空白，已补绘制真实弹窗，320dp/两倍字体操作可见。
以上均为中间证据，最终源码新增媒体桥接、屏蔽同步及规则表单后正在重新验证。

### 2026-10-10 第二批最终本地验证

本批继续补齐分集评论、外部播放器、SSDP/SOAP 投屏、下载分组与整组管理，
播放器原 owner 增加按条目/集数的弹幕匹配与缓存、完整弹幕剧集检索、本地回显、
正则屏蔽、行间距和中文转换；我的统计按条目/集数去重，下载数来自实际任务。
规则播放页模板提供独立开关。修复 HLS key/map URI 引用，过滤选项与远程清单模式冲突明确报错。
原设置 owner 加密保存本应用弹弹Play凭据，只用于官方域名；不复制参考应用凭据。

新功能在 `AnimeFeatureHost` 通过既有 integration 层装配；正式登记番剧所有权、
视频应用查询与多播权限，以及四个唯一日志 owner 消费者。旧冻结列表仍逐项校验，
检查器与夹具同步补本批消费者，没有禁用架构检查或扩大整个宿主访问权限。

最终源码 2026-10-10 本地证据：

- `:app:testDebugUnitTest` 定向范围为 `com.kiyori.feature.anime.*`、
  `BiliHubNavigationTest`、`PlayerMediaProxyBridgePolicyTest`、`PlayerCompanionPolicyTest`、
  `BrowserDownloadM3u8*`：BUILD SUCCESSFUL（1m55s），86 项、0 失败/错误/跳过。
  日志 `work/anime-parity-tests-release-candidate.log`；XML 来自实际最终运行。
- Compose 新增分集评论/规则表单 320dp 两倍字体截图，复核正文、回复及保存/取消；
  评论面板显式 Surface 内容色，暗色正文可读。截图在 `build/android/app/outputs/anime-ui-qa/`。
- `check_architecture_boundaries.py --repository .`：PASS（phase=m03）；
  `python -B -m unittest ci.test.test_architecture_boundaries -k m05b`：3 项通过，
  `-k manifest`：8 项通过。中间失败为漏登记实际功能依赖和旧夹具消费数量，已补齐后重跑。
- 新评论 UI 夹具首次失败因转发丢 `subject_id` 查询参数，修正后严格断言通过；
  曾有主窗口截图正文颜色错误，已修正并复核，不用中间截图作为最终质量证据。
- `check_formal_readiness.py --repository . --require-main`：PASS；
  `check_documentation.py --repository . --write-catalogs`：574 文件、0 问题；`git diff --check` 通过。

真实 Android WebView/验证码、解码连播、离线资源权限、Syncplay/TLS、DLNA设备、
外部播放器、弹弹Play自有鉴权、WebDAV ETag及Bangumi账号写入未执行；不操作设备或账号。
未形成候选提交，不运行新鲜克隆检查；没有提交推送、Release、全量Lint、远端CI或发布。
`:app:assembleDebug --no-daemon --console=plain` 已串行完成，唯一启动器、脚本代理与播放器包体检查通过。
`tools/cross_platform/export_android.py` 核验标准 APK 并刷新 `build-info.json`：
`com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native 模式、590916749 字节，
SHA-256 `886c7b8388188ce7dd12f476b2635b60152de8163e77b69563b4a9f705e61e3b`。
产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-10 20:14 导出核验；
旁车确认 dirty `main@17cece33b`。独立签名审计和设备安装未执行。

本批本地实现与产物验证完成，整体保持 `partial` / 现场 `verification_pending`。
最短下一验收为用户指定 Android 现场完成来源播放/切集/续播/下载离线/弹幕，
再明确指定账号、Syncplay 房间和 DLNA 设备验证外部互操作。没有新的本地阻塞。

### 2026-10-10 功能续做收口

承接上一工作段的功能代码，当前基线仍为 `main@17cece33b`，所有既有修改保留。
上一工作段最后一次测试在 Kotlin 编译阶段失败；其早期通过数字不能代表最终源码。

本工作段已复核全部番剧代码及 Kazumi 参考执行链，修复导航取消、验证码来源身份、
规则备份合并、媒体请求作用域与搜索分页等边界；固定源码后运行定向规则/网络/备份测试和
真实 Compose 渲染，再串行构建 Debug APK，核对实际产物与更新本专项。
参考仓库只读，不提交推送，不操作设备；构建不关闭 WebView/解码/账号现场验收。

已发现并修正的功能问题：v0 搜索实际忽略 `air_weekday`，改为首播日期筛选并保留原始分页
偏移；每周放送使用 Kazumi 同样调用的 Next 日历。原始规则 JSON、持久资料、共享播放器及
浏览器/下载状态所有权不变。另修复仅单侧存在的旧规则禁用状态、加载失败后的虚假空备份、
重复规则/超限合并、媒体头大小写覆盖和切集/关闭时的进度尾段落盘。

官方 `aafun` 使用裸 XPath `//`；已按 Kazumi 锁定的 `xpath_selector 3.0.2` 源码语义
返回当前根节点，不改写导入规则。规则、详情和批量下载操作使用可换行布局，窄屏大字体不丢操作。

本工作段 2026-10-10 验证证据：

- `:app:testDebugUnitTest --tests 'com.kiyori.feature.anime.*' --tests 'com.kiyori.feature.toolbox.BiliHubNavigationTest' --no-daemon --console=plain`：
  BUILD SUCCESSFUL（2m 23s），34 项、0 失败、0 错误；规则/网络/备份 23 项、Compose 10 项、路由 1 项。
  覆盖旧请求取消、空筛选页继续分页、规则重复/容量边界、原始 JSON 与分享格式、请求头和选择器。
- Compose 渲染输出 23 张截图，覆盖浅色/深色、390dp 默认字体、320dp 两倍字体、四栏目、搜索、
  内容网格、详情选集和已安装规则；底栏保持 50dp，操作横向不越界、文字无纵向裁切。
  截图位于 `build/android/app/outputs/anime-ui-qa/`；详情/规则截图使用测试夹具，不代表在线数据。
- 当前编译类核验公共仓库 16 条规则全部可导入并生成搜索/章节请求，2 条实际 API 规则响应夹具
  验证搜索、章节与播放页地址。只读公共 API 核验推荐、搜索、7 天日历、剧集、制作人员、角色及评论。
  v0 搜索的省略/周一/周日请求返回相同总数与首批 ID，确认不能用 `air_weekday` 实现筛选。
- 首次复测失败包含新增分页用例的错误预期和 JVM Compose 弹窗宿主缺少 Android 资源；已修正测试
  宿主资源/弹窗树与异步异常报告，并保留原有严格断言。以上通过数字来自最后一次完整复测。
- `:app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL（3m 56s），唯一启动器、
  脚本代理及播放器包体检查通过；`tools/cross_platform/export_android.py` 核验标准产物和旁车。
  APK 为 `build/android/app/outputs/apk/debug/app-debug.apk`，2026-10-10 18:29:03（Asia/Shanghai），
  `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native 模式、586806693 字节；
  SHA-256 `9467d64400fe2ebf2452c1bc7ece7c0e074fc7a4c1dd2b5fc07d4ef0b08c8563`。
- `check_documentation.py --repository . --write-catalogs`：574 文件、0 问题；
  `check_formal_readiness.py --repository . --require-main`：PASS；`git diff --check`：通过。
  没有候选提交，未运行新鲜克隆检查；未运行 Release、全量 Lint、远端 CI、独立签名审计或设备安装。

当前功能代码与本地验证已收口，交付状态仍为 `verification_pending`：真实 Android WebView、
跨域 iframe/验证码、mpv 解码/连播、后台进度、离线下载包装、WebDAV/Bangumi 账号读写，以及
触控/系统 Back/IME/横屏和用户视觉认可未验收。未操作模拟器或设备；无新增本地阻塞。
下一验收门为在用户选定 Android 现场完成“导入规则 → 搜索来源 → 选集播放 → 切集/续播 →
下载离线回放”，再使用用户指定账号/服务器核验同步冲突和收藏读写。仍不提交、不推送。

2026-10-10 用户继续授权完整功能接入。当前任务不再限于框架：以本地 Kazumi
`2768c230407d5fd8a57716160ba1a85a99161581` 为功能来源，沿用哔哩哔哩视觉组件，
接入 Bangumi 推荐/搜索/时间表/详情、持久追番/历史、规则仓库和导入/编辑/导出、
XPath/API 规则执行与播放页解析、内置 PlayerSession 队列、原下载管理器、设置及同步备份。
不改参考仓库、不提交推送、不安装设备、不新增播放器/下载器/代理 owner。

### 本轮计划与验收

1. 核对规则 API 8、分享编码、XPath/API 模板、Bangumi 请求、视频解析与原 owner 合同。
2. 建立番剧领域唯一持久 owner 与可取消网络/规则执行；原 JSON 字段保留，错误可见，
   不自动切换规则、仓库镜像或播放内核；以本地夹具验证导入和解析边界。
3. 接通实际列表、详情、来源搜索、线路/选集、追番与历史；播放页复用共享 WebSession，
   将真实媒体地址和请求头提交原 PlayerSession，按实际播放器事实记录进度。
4. 完成规则仓库管理、文件/文本/URL 导入、编辑/导出、下载与离线回放、共用设置和备份同步。
5. 定向功能测试、只读 API/规则仓库核验、Compose 视觉复核、文档检查和串行 assembleDebug；
   标准 APK 核验后记录设备/第三方站点不可离线覆盖的 `verification_pending`。

风险：第三方站点变化、验证码/跨域 iframe、旧结果写入新页面、临时播放 URL 持久化、
队列切集与进度身份错配。回滚仅限本轮番剧文件和明确接线，不改已有跨平台工作。
本轮基线 `main@17cece33b5bc54c605ae90233e92739818af9329`；既有所有未提交修改保留。

### 第一阶段历史范围

2026-10-10 用户确认先完成框架并查看效果，再进行功能接入。工具箱“影音阅读”新增独立
“番剧”入口；现有“哔哩哔哩”与旧番剧兼容路由保留。当前阶段只包含页面、展示会话和导航，
不接入网络数据、规则执行、播放、下载、账号、持久追番及同步，不修改参考仓库，不提交推送。

## 来源与差异

功能结构参考本地 Kazumi，基线 `2768c230407d5fd8a57716160ba1a85a99161581`：

| 来源 | 本轮映射 |
| --- | --- |
| `lib/pages/menu/menu.dart` | 推荐、时间表、追番、我的四个根栏目 |
| `lib/pages/popular/popular_page.dart`、`lib/utils/constants.dart` | 热门番组、题材筛选、搜索与历史入口 |
| `lib/pages/timeline/timeline_week_selector.dart` | 星期切换 |
| `lib/pages/collect/collect_library_controls.dart`、`collect_library_query.dart` | 追番状态、排序、卡片/列表切换 |
| `lib/pages/my/my_page.dart`、`my_space_view.dart` | 规则、历史、下载、主题、播放、弹幕、同步、存储及关于入口 |

视觉明确采用本项目“哔哩哔哩”模块的 `BiliTopBar`、`BiliSearchTopBar` 和共用
`KiyoriBottomBarRow/Item`，保持同一标题字号、返回位置、紧凑操作图标和 50dp 底栏；
底栏栏目数量按 Kazumi 保持四项。颜色沿用 MaterialTheme 与语义图标色。
不移植 Kazumi 的独立播放器、下载器、代理、更新器或第二应用壳。

## 实施计划

1. 在现有 `ScreenRouteRegistry` 注册 `toolbox.anime`，目录明确归入 CONTENT；
   `Screen.Anime` 使用内嵌顶栏，继续由 Shell/Router 保留工具箱来源和返回链。
2. 新增 `feature/anime` 展示框架，栏目与子页只持有可恢复的展示状态；
   空内容不伪造番剧、评分、观看记录或统计，不以无限加载代替尚未提供的能力。
3. 验证路由独立性、栏目/筛选状态恢复、子页 Back、后台 Back 隔离与真实 Compose 几何，
   输出浅色、深色及大字体截图供视觉复核。
4. 同步产品壳契约与开发索引，运行文档检查，串行构建并核验标准 Debug APK。

主要风险为新入口误合并旧哔哩偏好、重复顶栏/底栏 inset、后台页面抢占 Back 与大字体裁切。
回滚范围仅为本轮入口注册、`feature/anime`、资源和文档；不回滚既有用户修改。

## 后续功能阶段

按 Kazumi 实际调用链依次实施 Bangumi 元数据与搜索、详情与选集、追番/历史持久化、
规则管理与源解析，再委托 Kiyori 唯一 PlayerSession 和下载所有者完成播放/下载，最后接入同步。
各阶段需先核对错误、取消、会话代际与授权边界，不把本轮空页面当成功能完成。

## 第一阶段验收证据

本轮基线为 `main@17cece33b`。既有修改：跨平台专项、构建指南、`libraries/mmd/CMakeLists.txt`，
保留且不纳入本轮实现。

2026-10-10 已实现独立入口、四栏目、题材/星期/追番状态筛选、排序与布局切换、搜索提交提示、
个人子页和来源返回。栏目滚动与筛选使用展示会话保存，不引入业务 owner。

- `:app:testDebugUnitTest --tests com.kiyori.feature.anime.AnimeScreenTest --tests com.kiyori.feature.toolbox.BiliHubNavigationTest`：
  6 项通过、0 失败；覆盖入口独立性、旧哔哩路由、栏目切换、筛选保留、子页 Back、搜索、后台 Back。
- 实际 Compose 渲染：390dp 默认字体、320dp 两倍字体，浅色/深色，四栏目与搜索共 20 张截图；
  四个底栏槽位内容高度均为 50dp，文字没有纵向裁切。截图在
  `build/android/app/outputs/anime-ui-qa/`；人工复核推荐、个人、搜索及大字体时间表。
- JVM 手动宿主使用可控 Recomposer 帧时钟并完整测量/绘制；前期失败来自未驱动重组与
  Lazy 可见项语义，已修正测试宿主后完整复测通过，未削弱断言或产品功能。
- `check_documentation.py --repository . --write-catalogs`：572 文件、0 问题，派生目录仅增加本专项。
- `check_formal_readiness.py --repository . --require-main`：PASS；`git diff --check`：通过。
- `:app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL（4m 7s），唯一启动器、
  脚本代理及播放器包体核验通过。`export_android.py` 核验标准 APK 并刷新旁车：
  `com.kiyori`、`0.1.0 / 1`、`arm64-v8a`、native 模式、586806693 字节；
  SHA-256 `bd6d9009b2b31613fffc542b59b7514884085474320521fc5401d87a6b77665c`。
  产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，签名独立审计及设备安装未执行。

设备触控、系统 Back、IME、横屏与视觉认可保持 `verification_pending`，本轮未操作模拟器或设备。
以上仅为第一阶段的历史观察，不代表后续功能代码已经完成验收。
