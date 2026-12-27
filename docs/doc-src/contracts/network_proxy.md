# 应用网络路由契约

适用于 AI、工具、Browser、下载、播放器、脚本及应用在线服务。用户配置见 [网络与媒体指南](../../user-guide/network_and_media.md)，详细设计与现场证据见 [应用代理专项](../../TODO/application_network_proxy/index.md)。

## 单一配置与路由

- 主进程 `KiyoriNetworkProxyManager` 持有加密 schema-6 配置与唯一 Mihomo。`AI_SERVICES / AI_TOOLS / BROWSER / DOWNLOADS / PLAYER / SCRIPTS / APP_SERVICES` 统一遵循 `RULE / GLOBAL / DIRECT`。schema 2–5 迁移到默认 `APP_ONLY`。
- `RULE` 在保留的订阅规则前应用自定义匹配；`GLOBAL` 使用 `KIYORI_APP_PROXY`；`DIRECT` 只绕过应用内代理，仍遵循 Android 系统 VPN 和 HTTP/PAC 代理。
- Android 实际应用于 Kiyori 默认网络的系统 VPN，或 Android 默认 HTTP/PAC 代理接管时，所有原本需要内嵌代理的模块临时切到系统网络路径，停止唯一 Mihomo 并清除 WebView 覆盖；持久化的 `enabled` 与路由配置保持不变，外部路由关闭后自动恢复。按应用分流并排除 Kiyori 的 VPN 不触发暂停。
- 仅传统 JsEngine 脚本可按已安装包设置 `INHERIT / DIRECT / PROXY`，包含停用但可执行的包；ToolPkg 属于 `AI_TOOLS`，不冒充传统脚本。
- 当前网站显式禁用 Kiyori 内嵌代理对该完整域名及其子域名生效，但不绕过仍适用于 Kiyori 的 Android 系统 VPN 或 HTTP/PAC 代理。
- 网站配置从当前文档已观察、未被广告规则拦截的 HTTP(S) 请求列出跨域资源，可逐项添加或移除直连域名。规则仍属于唯一 `WebSessionBrowserSettingsStore`，不猜测父域、不自动扩大旁路、不复制代理配置。AndroidX `ProxyController` 进程共享且按请求目标匹配，因此同一域名在其他标签也直连，主站规则不会隐式覆盖第三方 CDN/iframe。应用完成后仅刷新仍处于原文档的受影响会话；失败写入浏览器诊断并提示，不能误刷新后来选中的标签。
- 加密配置跨进程读取时同时比较文件 metadata 与加密头/随机 IV，避免播放器进程读到旧保存结果。
- 非导出同 UID 的 `KiyoriNetworkProxyBridgeProvider`（`${applicationId}.network.proxy.bridge`）向 `:nightmare` 与 `:reader` 独立进程提供主进程 Mihomo 代理端点与路由快照桥接；隔离进程不自行启动第二份 Mihomo 实例，也不持有解密后的订阅凭据。
- `testActiveProxyConnection` 仅在配置校验与核心就绪阶段持有 `mutationMutex`，真实 20 秒 HTTP 连通性探测在锁外执行，避免测速期间阻塞全应用其他模块的代理路由查询。
- 下载任务在 HEAD、Range、分段和重试之间冻结一个路由快照；URLConnection 与 OkHttp 使用相同的 loopback/私网旁路规则。

## 计划推理与题库向量

ChatGPT 计划推理与题库嵌入请求使用 `AI_SERVICES`，由 `KiyoriNetworkProxyManager.applyDynamicRoute`
统一安装动态代理选择和连接复用前的路由复核。显式直连、私网旁路与 Android 系统代理候选顺序仍由原路由策略决定。
生产进程未安装应用上下文或路由装配失败时终止本次请求，取消向上传递。题库仅缓存成功装配的客户端，
装配失败不计入嵌入服务的网络重试，后续请求可重新装配。请求期间动态读取配置时返回的
`CONFIG_MISSING` 或 `CONFIG_INVALID` 也会立即终止本次向量请求，下一次调用重新读取配置。

计划推理保留官方地址、请求头白名单、禁止自动重试及禁止跳转。题库仍独立管理并发上限、连接池与超时。

## 订阅与进程边界

- 导入边界明确分类单文档 UTF-8 Clash/Mihomo YAML mapping、逐行 URI 节点列表，以及标准或 URL-safe Base64 编码的 URI 列表。URI 当前转换 VLESS、Hysteria2/Hy2、Trojan 和无插件 Shadowsocks；未知协议或字段计入“不支持”，无效凭据、端口与编码计入“拒绝”，零可用节点不保存。摘要保存输入格式、可用、隔离、拒绝和不支持数量。
- VLESS 仅保留可验证的 TCP、WebSocket、gRPC、TLS 与 Reality 字段；Hysteria2 保留 SNI、证书跳过、证书指纹、Salamander 混淆和端口跳跃。未知字段不静默丢弃。YAML 继续拒绝重复键、无有效出站和非法 provider。
- 订阅 URL、清洗后的 YAML 和控制器密钥由 Android Keystore 加密，保存在 no-backup 私有目录。
- 内嵌核心的 mixed-port 和 Controller 只监听随机回环端口，Controller 使用独立高熵凭据。生产 TUN 只由系统 VPN profile 注入。订阅不能开启 TUN、LAN 入站或增加 Controller。GeoIP/GeoSite 使用随 APK 固定的离线数据，保留相应订阅、自定义和逻辑规则。ASN 与远程 rule-provider 依赖仍明确计数排除。校验、probe、主运行目录在 `-t` 前复制并验证 SHA-256，`geodata-mode=true / geo-auto-update=false`，不在启动时下载数据库。
- 离线数据固定为 MetaCubeX/meta-rules-dat `4a2afc7ba1b88bff15c3f8f54a45fc6f9ed4bab3`；大小、摘要、来源与许可证随 `assets/network/geodata/NOTICE.txt` 分发。数据缺失、损坏或不存在的分类由校验明确拒绝，不改成默认代理/直连。升级前已丢弃的规则需显式更新订阅重新导入。
- 订阅 DNS 的 CN/gfw fallback 判断、独立节点解析与可用 GeoSite nameserver-policy 保留；无 TUN 的应用 mixed-port 采用 `redir-host`，不保留 fake-IP 地址范围。`respect-rules=false` 保持解析不重新进入业务路由图。
- RULE 中命中 DIRECT 仍由核心转发 CONNECT/TCP，核心退出会中断该连接；它不同于模块 DIRECT 绕过内置核心。
- 内嵌核心从固定版本源码构建，输入与验证见 [Mihomo 构建契约](../../../tools/mihomo_runtime/README.md)。
  Linux splice 的读、写 `EINTR` 只继续原系统调用，保留当前字节位置，不终止连接或重发应用请求；
  其他传输错误仍由原路径处理。每条复制流各方向最多记录一次 EINTR 处理日志。
  非 splice 原始 TCP `read` / UDP `recvmsg` 同样在 EINTR 后继续原调用，不向上返回伪连接失败；
  EAGAIN、EOF、关闭和超时保留原语义。核心转发结束按方向记录本机客户端端口和受控原因分类，
  `copy_complete` 不等于 AI 协议完成，不记录目标地址、正文或异常原文。
- launcher 的 Linux `PDEATHSIG` 绑定创建子进程的父线程。主核心、probe 与配置校验均由专用创建线程启动，
  该线程等待子进程退出，避免协程 worker 回收误停核心；既有 runtime 保持唯一 Process 与停止所有权。
  创建/等待线程中断不代表停止授权，启动异常原样返回，宿主进程死亡仍由 launcher 终止核心。
- 设置页临时订阅探测在 IO 块内交还资源句柄；取消跨调度器返回或测速后，仍以不可取消清理
  关闭该探测进程并清除私有目录。取消保持取消语义，不冒充订阅下载失败或主核心错误。
- 自定义规则独立保存，订阅更新只替换订阅规则；不覆盖自定义规则。
- 外部系统 VPN 活跃时不与内嵌核心同时承载应用流量，避免 Clash TUN 再次接管 Mihomo 出站形成嵌套代理；应用请求使用 Android 默认网络。Android 配有静态 HTTP 代理或 PAC 时遵循平台 `ProxySelector` 的实时结果和候选顺序；模块 `DIRECT` 也仍受 Android 系统网络及系统代理影响。
- 承载应用请求的主内嵌核心只在外部系统路由未作用于 Kiyori 时运行，使用订阅经清洗后的出站和 DNS；运行配置不注入旧回环 SOCKS 中继、固定解析器或 `dialer-proxy`。历史加密配置中的 `allowConcurrentSystemVpn` 仅为解码兼容字段，不再决定运行时出站。订阅节点探测属于用户显式发起的隔离诊断，不改变主请求的自动接管状态。
- 首次 URL 导入在没有 active subscription 时使用 Android 系统网络，因此可以由系统 VPN 或系统 HTTP/PAC 代理提供可达性；已有活动订阅且需要内嵌代理时，更新必须使用当前 Kiyori 路由，失败不会静默改走直连。外部 Clash 只开放本机 mixed-port、没有接入 Android VPN/TUN 且未配置系统 HTTP/PAC 代理时，Kiyori 不扫描或自动接管该端口。

## 启动与恢复

- 调用者取消的 I/O 记录为 INFO 并保留原异常；OkHttp call timeout 同样可能取消 Call，含 `InterruptedIOException` 的错误仍按真实失败记录与分类。核心控制面健康快照不证明目标站点出站可达。
- 订阅 `dns.fallback-filter.geosite` 在已有非空 fallback 解析器时按 [Mihomo DNS 语义](https://wiki.metacubex.one/config/dns/#geosite) 迁至 `nameserver-policy`；已有显式 geosite 策略优先，保留其他过滤器及解析器。不添加新解析器或静默改变代理节点。

- manager 持有单一 readiness state 与 generation，不能永久缓存第一次成功或失败。
- 每次请求复用只核对主核心进程存活和配置身份；不执行短超时 Controller/端口探测，
  不因某个请求的一次控制面超时停止所有连接。启动就绪检查与既有后台连续健康检查继续生效，
  请求本身的连接失败原样返回，不自动重发；日志中的健康字段仍是最近探测快照。
- `enabled=true` 只允许在当前订阅存在、清洗配置非空且具有 root route 时持久化；从关闭切到开启、导入、替换、切换和编辑订阅均在保存前用包含订阅规则与当前自定义规则的 RULE runtime 执行 Mihomo `-t`。
- 应用默认网络 callback 与系统代理变化广播合并网络、VPN 能力、静态 HTTP 代理及 PAC 变化，在既有 `mutationMutex` 内重读最新配置后协调。外部路由接管时停止核心、清理 WebView 覆盖；路由消失后重启核心并恢复 WebView 覆盖，不修改已保存设置。
- 路由解析与协调在锁内重新读取 Android 当前默认网络；核心启动和 WebView 覆盖安装完成后再次核对外部接管状态。启动期间路由改变时停止旧核心，尚未发送的请求明确失败，不发布停机端点或自动重发。外部路由修订号保留被请求路径观察到的往返变化；失败不消费对应修订，后续通知仍可协调。WebView 清理失败或取消时仍执行核心停止，并保留原失败。
- OkHttp 与订阅请求在系统接管期间遵循 Android `ProxySelector`，保留 PAC 返回的多个候选及回退顺序；连接复用守卫只接受当前候选集合中的物理路由。播放器经主进程桥接以使用相同的系统代理选择；TUN-only 路径继续使用默认 Android 网络。
- 首个真实 WebView 完成 provider、能力和脚本桥初始化后安装进程代理覆盖；就绪前阻止远程主文档，包括恢复、Back、Forward、Refresh。`about:`、`file:` 等本地文档不等待。
- 协调失败使导航明确失败；之后成功配置会发布新 generation，允许后续导航。
- `UNEXPECTED_PROCESS_EXIT` 与连续两次 `HEALTH_CHECK_FAILED` 进入同一恢复协调；显式关闭、VPN 冲突、配置替换和启动失败不冒充该触发器。
- 在既有 `mutationMutex` 中重读配置与 VPN；每失败 generation 一次、五分钟最多两次。限额后保持 `ERROR`，不换节点、不静默直连。
- 核心退出立即使旧 WebView 端点失效。相同健康端点不重复安装覆盖；generation 失败清除缓存。代理关闭后的协调可正常完成，过期 deferred 不能写回新状态。
- ProxyController 安装与清理回调有五秒超时；恢复只影响新媒体请求，既有下载保留原任务路由证据。
- 动态 OkHttp 客户端发送请求前复核已复用连接的实际 proxy；若配置或 runtime endpoint 已变化，
  当前 exchange 明确失败且不发送请求。不能直接关闭池化 socket，因为 HTTP/2 上可能仍有其他
  流；先标记该连接不再接收新 exchange，再由 OkHttp 在已有流释放后关闭连接，避免旧连接
  持续被选中。`OkHttpConnectionRetirement` 隔离固定 OkHttp 5.5.1 的内部 ABI 调用：公共
  `evictAll` 只处理空闲连接，不能完成此操作。升级依赖必须通过真实 HTTP/2 并发流与新连接回归。

## 系统 VPN

- 设置与工具箱打开同一网络代理页面。总开关打开后可明确选择系统 VPN，确认说明后调用 Android 授权。磁贴可断开自身 VPN，断开状态的磁贴打开 Kiyori 代理页。进程重建不会自动重新建立 VPN。
- 前台 `KiyoriSystemVpnService` 建立 IPv4、IPv6 默认路由，按全部、仅选中或排除选中应用三种模式配置 Android 包分流。仅选中列表为空时拒绝连接。Kiyori 自身 UID 排除，原有模块、站点和本机 HTTP/PAC 语义继续适用。独立 isolated UID 和不同 Android 厂商的默认网络更新仍需设备验证。
- FD 由受控 Unix socket 用 `SCM_RIGHTS` 交给现有子进程 launcher。发送方核对同 UID，launcher 核对父进程 UID/PID、帧和 TUN 类型，复制到预留 FD 198。Android 持有原 FD，Mihomo 持有传入的副本，协调器串行停止核心并关闭 Android FD。更换应用分流重建 TUN，既有连接可能中断。
- 使用传入的 FD 时，Android `VpnService.Builder` 已应用包分流。Mihomo 跳过默认的特权包数据库初始化，同时保留自行管理路由或包规则时的原路径。
- VPN 专用 profile 使用 gVisor、1500 MTU、IPv4/IPv6 与 redir-host DNS，接管进入 TUN 的 UDP/TCP 53。应用自带加密 DNS 遵循其传输和规则。系统 DIRECT 仍经过 TUN，脚本的显式代理继续走 mixed-port。应用内 profile 不注入 TUN。
- VPN 显示已连接要求 Controller 报告该 FD 的 TUN 已启用且 mixed-port 就绪。系统撤销、第三方接管或核心中止时清除本轮连接。默认恢复系统路由，平台 Always-on 与 lockdown 未开放。

## 播放器传输与诊断

- 主进程 PlayerSession 每个 HTTP(S) 请求解析一次 `PLAYER` 路由，并持有 `PlayerMediaStreamBridge`。桥接只监听 `127.0.0.1`，覆盖 mpv `http-proxy` 无法代理 HTTPS 的路径。`PLAYER` 与 `BROWSER` 共用网站设置的显式直连域名判断；HLS 子清单、分片、外部音轨及重定向按实际目标域名选路，不复制域名 registry，不绕过系统 HTTP/PAC。
- `:player` 只接收已解析目标与 transport ID，不创建代理 manager、不观察或修改 Mihomo；系统网络快照中 `proxy=absent` 不等于应用路由直连。
- 分段下载必须收到 `206`；服务端忽略 Range 返回 `200` 时明确失败，不能把完整响应写入分段文件。
- 主进程日志记录 generation、就绪、端口健康、耗时、核心尾行和明确停止原因；播放器进程只记录被动网络与 native 证据。
- 核心 INFO 日志记录 TCP 实际命中的规则及出站链；请求失败同时记录 `callCancelled` 和 runtime phase。
  最后一次端口健康快照不能证明停机后的核心仍运行，`route=RULE` 也不能代替实际 DIRECT/节点命中证据。
- 控制器初始快照及策略选择变化时，记录各策略组的实际选择链与 runtime generation，包含未显式覆盖的订阅默认组。日志使用控制器返回的快照，不把 PUT 前的缓存或根组选择当作其他规则组的实际节点；该快照与本地健康检查均不构成目标站点可达性证明。
- 动态 OkHttp 路由将收到响应头前和读取正文时的失败分别记录为 `REQUEST_OR_HEADERS`、`RESPONSE_BODY`，
  模式标签固定为请求开始时的配置。正文观察不预读、不重试，保留原超时与异常，同一正文读取/关闭失败只记一次；
  正常 EOF 仍由协议层判断是否语义完成，代理层不伪造完成事件。
- 日志保留最近 1000 条进程内记录，导出标明进程/PID；URL 凭据、路径、Bearer、secret/password/token、UUID 和私有路径先脱敏。
- 相同核心控制台事件以首次出现的单调时间为起点，在固定一秒窗口内合并，交错输出也可合并；保留首次时间、末次时间与包含首次事件的 `repeatCount`。仅去除原生日志前缀时间参与指纹计算，指纹在脱敏前计算且不保留原文；客户端端口等关联字段仍区分事件。超过原始消息长度上限的输出不合并。HTTP/TLS 请求失败逐条保留，不因脱敏后文本相同而合并；丢弃数仅统计容量淘汰的记录，不包含合并次数。
- 日志页按记录首次出现顺序倒序展示，支持级别筛选及来源、正文、本地时间和导出 UTC 时间搜索。复制与导出始终包含全部保留记录并保持首次出现的正序，界面明确说明其不受筛选影响；筛选无结果仍可清空全部日志。结构化核心级别优先于消息关键词，relay 受控终止分类保留独立严重程度。

## 验证边界

自然退出的触发来源、真实订阅、HTTPS/Range/HLS 和长期稳定性以专项设备证据为准。运行时重新启动不能证明上游网络质量问题已经解决。
