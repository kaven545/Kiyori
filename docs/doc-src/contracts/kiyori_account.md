# Kiyori 账号、设备与模型工具授权

## 所有权

独立 Kiyori Server 持有账号、卡密、套餐、设备、变更审计和权益授权。Android 主进程 `KiyoriAccountRepository` 持有自己的会话和已验证票据。哔哩哔哩、豆包、GitHub 和 Bangumi 使用现有独立所有者。

应用网络使用 `APP_SERVICES` 路由，账号请求无需任何模块授权。本机账号数据写入 Android Keystore 加密的 no-backup 存储。P-256 设备私钥留在 Android Keystore，按账号隔离。失去密钥后可以在同账号下登记新设备并换绑已有授权，旧卡不再可兑换。

## 注册与登录

- 账号输入弹窗由窗口统一避让输入法，字段正文在剩余高度内滚动，不重复插入 IME 占位。注册填齐用户名、邮箱、六位码和密码后可点击提交；不满足至少 10 个 Unicode 字符、最多 512 UTF-8 字节的密码在字段旁显示错误，不发送注册请求。发码冷却不阻止已有验证码提交，正在请求时禁止重复操作。
- 新注册需要唯一用户名、唯一邮箱、该邮箱的短时一次性验证码和密码。已有账号用原用户名登录，在账户页以原密码和邮件验证码补绑；已验证邮箱也可在同一流程下以当前密码与新邮箱验证码换绑。用户 UUID、显示 UID、设备和权益不随补绑或换绑变化。
- 「用户名或邮箱」共用登录接口。已验证邮箱可登录同一账号。用户以现用密码确认用户名或密码修改。用户名变化不影响 UID、昵称、设备或授权。已验证邮箱可通过独立的一次性验证码找回当前用户名，或同时重置密码。尚无已验证邮箱的旧账号保留受限运维恢复路径。
- 修改或重置密码撤销该账号全部在线会话和未用找回码，Android 在确认本机改密成功后清理本机加密会话并打开登录表单。其他设备已签发的离线票据仍受原有效期约束。管理员使用独立密码及 TOTP，其登记材料由运维受控交付。
- 服务端策略声明邮箱注册、补绑、换绑、账号管理、邮箱找回、设备自助管理、会话管控、安全动态和自助换绑能力。Android 的注册和找回入口始终可见，旧 API、运营关闭、SMTP 不可用和网络失败各有状态提示。Android 的签名与验证规则不依赖 SMTP。
- 用户可在 Android 客户端或同源 Web 账号中心（`https://kiyori.newapi.com.cn/`）自助重命名设备、凭当前密码撤销非当前设备（同步解绑授权并撤销该设备会话）、查看移动端与网页端活跃会话并一键下线其他设备，以及查看近期安全动态。管理控制台保留在 `/admin` 独立身份与会话边界下。

默认构建连接 `https://kiyori.newapi.com.cn`，并随包分发票据签名的公开校验密钥。测试实例使用配对的 `kiyori.accountOrigin` 和 `kiyori.accountTicketKeys` 覆盖，后者为逗号分隔的 `kid=Base64url-SPKI` 信任集合。Debug 可以显式使用 loopback HTTP 或标准模拟器测试地址。构建可以把两项同时显式留空以停用账号接入，图片生成的已有数据入口仍可访问。

## 业务准入

- 当前阶段不对未绑定激活码的账户限制任何模块与功能（`KiyoriEntitlementCatalog` 中全部模块的 `enforcedLocally = false`），`KiyoriAccountRepository.requireEntitlement`、`KiyoriEntitlementProvider` 与图片生成路由均直接放行；激活码兑换、设备管理、票据校验与跨进程仲裁基础设施保留，待后续按需启用。
- `toolbox.model` 对应图片生成工作台的画布、批量、图执行、采样、放大、人像编辑和图像诊断；启用限制后可在 Nightmare HTTP、Agent 和宿主调试命令执行新推理前检查权限。图片产物、模型管理和基础 AI 对话继续可用。
- 首次激活向服务端兑换，Android 验证 ES256、信任 key ID、票据 schema、issuer、audience、账号、设备、当前公钥、期限和已知 revision 后才授权。公开 UID 是展示标识。
- 设备证明使用服务端限定目的的一次性挑战，按账号会话、设备及操作载荷签名。客户端通过持久化幂等 UUID 恢复兑换，存储只记卡摘要和幂等键。原始卡密不写应用日志或保存状态。解绑和换绑使用现有持有者会话、当前设备证明及授权修订号。
- 激活码首次兑换后对应一份账号授权。账号可在已登记设备上解绑或换绑，不会重新兑换卡密或延长授权。每份授权和每台设备各至多一个当前绑定。切换后旧设备无法续签，目标设备等到其他设备票据的安全失效时刻后才能领票。客户端显示服务端返回的最早可用时间。
- `:nightmare` 通过非导出同 UID ContentProvider 调用实际准入。登录或激活后，从发起流程进入原工作台。长任务在准入时校验，退出账号、撤销或过期作用于新的任务。
- 新签票据的服务端默认上限为四小时，运维可按换机时效配置；客户端接受的协议上限仍为七天。票据期限不能超过授权到期。每次执行前检查以请求发起时间为锚点的单调时钟、票据到期和当前公钥，避免响应传输延长本机有效期。重启、更改设备密钥、回拨时间或未知信任 key 时需要联网刷新。本地门禁属于产品授权控制，其强度受 APK 与设备执行环境约束。

## 模块化权益与激活码扩展基础

- **跨领域能力契约**：`com.kiyori.capability.entitlement` 定义稳定模块标识规则（`KiyoriModuleId`，正则与服务端 `modules.key` 约束一致）、权威内置目录投影（`KiyoriEntitlementCatalog`）、只读准入状态机（`KiyoriEntitlementAccess`）及激活码规范化/剪贴板提取/脱敏工具（`KiyoriActivationCodeFormatter`）。业务模块只消费该能力契约，不接触凭据或 HTTP 实现。
- **动态模块目录同步**：服务端提供只读 `GET /api/v1/catalog/modules`（并在 `GET /api/v1/auth/registration` 声明 `module_catalog_enabled`），`owner` 管理员可在 `/admin/plans` 凭 TOTP 在线注册新模块标识、调整展示名与启停状态并打包至新套餐版本；Android 客户端在线同步展示名，离线时回退本地内置映射。当前客户端仅对 `toolbox.model` 强制准入。
- **通用跨进程准入与复用 UI**：`KiyoriEntitlementProvider` 面向同 UID 子进程支持任意合法模块标识查询（保持 `allowed` 布尔返回与 `:nightmare` 完全兼容）；`com.kiyori.ui.components` 提供共用 `KiyoriActivationCodeField`（自动大写、连字符规范化与聊天/邮件文本智能粘贴提取）、`KiyoriEntitlementStatusPill` 与 `KiyoriEntitlementGateSheet`，供未来任意授权模块一键接入激活引导。
- 智能粘贴仅在用户点击时提取剪贴板首项的文本。只将识别出的完整激活码写入输入框，空值、非文本和不匹配的内容均保留原输入并给出提示，不解引用剪贴板 URI。手动编辑仍按原格式规范化。校验状态使用前置图标槽，粘贴按钮的位置不随输入变化。

## 运行与验收

参见 [账号使用说明](../../user-guide/kiyori_account.md) 和 [专项记录](../../TODO/kiyori_account_license/index.md)。服务端接口以独立仓库的 OpenAPI 为准。生产源和签名公钥由部署者提供，已有第三方账号数据不会被迁移到新服务。
