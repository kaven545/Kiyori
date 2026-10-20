# GitHub 账号与 OAuth 登录契约

适用于“设置 → 我的账号 → GitHub”、兼容 GitHub 详情页及扩展市场登录。
`GitHubAuthPreferences` 是唯一凭据与账号状态所有者；UI、OAuth 协调器和市场只消费或委托它。
真实服务与设备验收记录见[设置专项](../../TODO/kiyori_settings_information_architecture/index.md#2026-10-20-github-账号登录深度完善)。

## 页面与操作

- 未连接时点击账号行选择 GitHub 官方授权；已连接时点击查看头像、用户名、ID、简介、公开统计、登录时间及已知到期时间。
- “重新验证登录”使用当前令牌重新请求 `/user`；验证成功更新资料与验证时间，不改变登录时间。
- “切换账号 / 重新授权”完成新账号验证后整体替换；失败或取消保留原账号。授权页请求 GitHub 账号选择器，不清除浏览器 Cookie。
- “移除本地账号”须确认；删除本机凭据和待完成登录，使市场退出。已发布内容、浏览器登录与 GitHub 远端授权不被删除；撤销授权由“管理 GitHub 授权”进入网站操作。
- 浏览器授权优先展示；内嵌页面为用户显式选择的另一方式，不在失败后自动切换。GitHub Cookie 不等于 API 令牌，不从浏览器导入 Cookie 冒充 OAuth 登录。
- 页面展示读取中、未连接、已连接、需重新授权、存储失败、等待浏览器及操作中状态。401 标记凭据失效并保留身份供重登；网络、限流及服务器失败不清除账号。
- 当前构建缺少 OAuth client ID 或 secret 时禁止发起请求并显示配置缺失，不用字符串 `null` 请求 GitHub。
- “个人访问令牌登录”是显式独立入口，不依赖 OAuth 配置；仅支持 classic PAT，输入遮蔽且不保存到进程恢复状态。
  通过 `/user` 及 GitHub 返回的 `X-OAuth-Scopes` 验证同样四项权限后才提交；不信任用户声明的权限、不静默使用细粒度令牌。
  用户自行在 GitHub 创建与撤销令牌，页面提示仅授必要权限并设置到期时间。账号记录登录方式，管理入口区分 OAuth 授权与 PAT。

## OAuth 与并发

`GitHubOAuthCoordinator` 组合以下步骤，设置与市场共用此流程：

1. 使用 `SecureRandom` 生成独立 state 与 PKCE verifier；只保存最近一次待授权会话。
2. 授权 URL 带 `state`、`redirect_uri`、`code_challenge`、`code_challenge_method=S256` 与 `prompt=select_account`。
3. 严格校验 `kiyori://github-oauth-callback` 的 scheme、authority、空 path 与无 fragment，拒绝重复/空 state 或 code。
4. 在一个事务内比较 state、入口类型和 10 分钟有效期并消费回调。错 state 不清理真正的会话；重复或过期回调不换码。
5. 单次 POST 换码携带原 verifier 与 redirect URI；不自动重试，不跟随 HTTP 重定向。
6. 用候选令牌调用 `/user` 验证身份；校验 bearer、scope、用户 ID 与到期时间后一次提交完整账号。

新登录、取消和退出使旧代际失效。换码、刷新和清理回调提交前复核代际；晚到结果不能复活已退出账号或覆盖新账号。
已消费的授权码不自动重放；失败需要重新授权。取消传播到 HTTP call，文件提交与状态发布作为不可中断的短事务完成。
外部待回调会话设备加密保存，可跨进程恢复；内嵌页关闭后取消对应会话，旧清理不影响后来会话。

## 权限与有效性

继续请求 `notifications,public_repo,user:email,read:user`，不扩大既有权限。
scope 接受逗号或空白分隔，并理解 GitHub 归一化后的父权限：`user` 包含资料及邮箱，`repo` 包含公开仓库及通知。
缺少权限保留原账号并提示重新授权；旧记录不因字符串逐项比较被误判。
已知 OAuth `expires_in` 转为本机到期时间，到期后不再向调用方提供令牌。PAT 不虚构本机到期时间，服务端 401 时标记失效。
此流程不自动刷新或降为游客；到期须重新授权或重新验证新令牌。

## 凭据、迁移与备份

`GitHubAccountSession` 是 owner 内部的事务引擎，`GitHubAccountStore` 使用 AndroidKeyStore AES-256-GCM、固定 AAD 与 `AtomicFile`，
将账号和待回调会话保存在 `noBackupFilesDir/accounts/github.v1`。设置仅接收不含令牌和 verifier 的 `GitHubAccountState`。

首次读取将旧 `github_auth_preferences` DataStore 整体写入加密存储，再清除旧明文键。持久空记录是迁移标记，退出后不会从旧备份复活账号。
迁移读取/解密/写入失败明确显示错误，不降级到明文；用户可重试或显式移除。
系统云备份、设备迁移和应用快照均排除旧凭据文件；恢复历史快照时也跳过旧 GitHub 凭据及临时文件，新记录天然不进入这些备份。
历史已导出的快照不由本轮追溯删除。

认证响应、错误正文、授权 URL、code、state、verifier、令牌和 OAuth secret 不写日志或 SavedState。
错误按配置、回调、凭据、权限、限流、网络、服务器、响应及存储分类，展示固定脱敏信息。
内嵌登录停用控制台记录，禁止文件/内容访问、混合内容与第三方 Cookie；TLS 错误取消，主框架仅允许 GitHub HTTPS 或精确回调。
不会清理全局 Cookie，避免影响共享浏览器与其他账号。

## 构建 OAuth 配置与排障

GitHub 网页授权需要开发者注册的 OAuth App。该 App 的回调地址必须为
`kiyori://github-oauth-callback`，Client ID 与 Client Secret 必须来自同一个 App。
在 [GitHub Developer settings](https://github.com/settings/developers) 管理自己的 App，
将两项配置写入根目录被忽略的 `local.properties`，格式见 [配置模板](../../../local.properties.example)。
Java properties 的值不加引号；不能填写 `null` 或模板占位值，不能用 GitHub CLI/API 令牌替代 OAuth App 配置。

也可成对设置 `GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET` 环境变量。只要设置其中一个环境变量，
两项都从环境读取，不与本机文件混用；不完整配置或非法占位值在 Gradle 配置阶段报错，错误不回显值。
两项均缺失的开发/PR 构建仍可编译，生成空字符串，页面明确显示 OAuth 不可用。
缺少自有 OAuth App 配置不能仅靠修改客户端启用 GitHub 网页授权，PAT 是用户显式选择的另一种登录方式。

交付需要网页授权的 APK 前执行：

```powershell
.\gradlew.bat :app:verifyGitHubOAuthConfiguration :app:assembleDebug --no-daemon --console=plain
```

检查只证明配置存在且格式可读，真实 App 有效性、注册回调和授权换码仍需 GitHub 现场验证。
修改本机配置后必须重新构建并安装新 APK，运行中的旧包不会读取开发机文件。
`Android Build` 工作流读取仓库 secrets `KIYORI_GITHUB_CLIENT_ID`、`KIYORI_GITHUB_CLIENT_SECRET`，
映射到上述 `GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET` 环境变量并在构建前执行配置检查，
不再读取上游 Operit secrets，也不把这两项写入 runner 配置文件。
PR 检查保留无秘密构建，不伪装成具备网页授权的安装包。

安装包中的 client secret 不能视为服务端秘密；引入服务端换码或设备授权属于独立架构与外部配置变更。

## 验证边界与来源

本地行为测试覆盖 state、PKCE、scope、消费互斥、失败/取消、代际、迁移与认证 HTTP 分类。
AndroidKeyStore 实际加解密、普通浏览器返回、进程恢复、两步验证/通行密钥和内嵌交互需要真实 Android 与账号现场；本地测试和 APK 构建不替代它们。

2026-10-20 核对的官方来源：[OAuth 授权流程](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/authorizing-oauth-apps)、
[OAuth scope 与归一化](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/scopes-for-oauth-apps)。
[个人访问令牌](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
说明 PAT 的权限、安全与到期约束；本入口沿用现有市场的 classic scope 契约。
