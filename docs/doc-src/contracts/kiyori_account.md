# Kiyori 账号、设备与模型工具授权

## 所有权

独立 Kiyori Server 持有账号、卡密、套餐、设备、变更审计和权益授权。Android 主进程 `KiyoriAccountRepository` 持有自己的会话和已验证票据。哔哩哔哩、豆包、GitHub 和 Bangumi 使用现有独立所有者。

应用网络使用 `APP_SERVICES` 路由，账号请求无需任何模块授权。本机账号数据写入 Android Keystore 加密的 no-backup 存储。P-256 设备私钥留在 Android Keystore，按账号隔离。失去密钥后可以主动登录登记新设备并申请同账号迁移，旧卡不再可兑换。

默认构建连接 `https://kiyori.newapi.com.cn`，并随包分发票据签名的公开校验密钥。测试实例使用配对的 `kiyori.accountOrigin` 和 `kiyori.accountTicketKeys` 覆盖，后者为逗号分隔的 `kid=Base64url-SPKI` 信任集合。Debug 可以显式使用 loopback HTTP 或标准模拟器测试地址。构建可以把两项同时显式留空以停用账号接入，图片生成的已有数据入口仍可访问。

## 业务准入

- `toolbox.model` 保护图片生成工作台的画布、批量、图执行、采样、放大、人像编辑和图像诊断，也在 Nightmare HTTP、Agent 和宿主调试命令执行新推理前检查权限。图片产物、模型管理和基础 AI 对话继续可用。
- 首次激活向服务端兑换，Android 验证 ES256、信任 key ID、票据 schema、issuer、audience、账号、设备、当前公钥、期限和已知 revision 后才授权。公开 UID 是展示标识。
- 设备证明使用服务端限定目的的一次性挑战，按账号会话、设备及操作载荷签名。客户端通过持久化幂等 UUID 恢复兑换，存储只记卡摘要和幂等键。原始卡密不写应用日志或保存状态。
- `:nightmare` 通过非导出同 UID ContentProvider 调用实际准入。登录或激活后，从发起流程进入原工作台。长任务在准入时校验，退出账号、撤销或过期作用于新的任务。
- 离线票据最长七天，也不能超过限时授权到期。每次执行前再次检查单调时钟、票据到期和当前设备公钥，前台账号区定期刷新可用状态。重启、更改设备密钥、回拨时间或未知信任 key 时需要联网刷新。本地门禁属于产品授权控制，其强度受 APK 与设备执行环境约束。

## 运行与验收

参见 [账号使用说明](../../user-guide/kiyori_account.md) 和 [专项记录](../../TODO/kiyori_account_license/index.md)。服务端接口以独立仓库的 OpenAPI 为准。生产源和签名公钥由部署者提供，已有第三方账号数据不会被迁移到新服务。
