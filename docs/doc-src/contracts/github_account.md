# GitHub 账号与 OAuth 登录契约

适用于“设置 → 我的账号 → GitHub”、兼容 GitHub 详情页及扩展市场登录。
`GitHubAuthPreferences` 是唯一凭据与账号状态所有者；UI、OAuth 协调器和市场只消费或委托它。
真实服务与设备验收记录见[设置专项](../../TODO/kiyori_settings_information_architecture/index.md#2026-10-20-github-账号登录深度完善)。

## 页面与操作

- 未连接时点击账号行选择 GitHub 官方授权；已连接时点击查看头像、用户名、ID、简介、公开统计、登录时间及已知到期时间。
- “重新验证登录”使用当前令牌重新请求 `/user`；验证成功更新资料与验证时间，不改变登录时间。
- “切换账号 / 重新授权”完成新账号验证后整体替换；失败或取消保留原账号。授权页请求 GitHub 账号选择器，不清除浏览器 Cookie。
- “移除本地账号”须确认；删除本机凭据和待完成登录，使市场退出。已发布内容、浏览器登录与 GitHub 远端授权不被删除；撤销授权由“管理 GitHub 授权”进入网站操作。
- 验证码设备授权为默认推荐入口：获取验证码后主动打开 GitHub 官方页面确认；切换浏览器或离开弹窗后仍等待授权，成功后账号自动更新。返回“我的账号”可继续查看同一验证码与等待状态，无需 Client Secret 或个人令牌。
- 网页回调与内嵌页面为显式可选方式，完整配置 ID/secret 后才显示，不在失败后自动切换。GitHub Cookie 不等于 API 令牌，不从浏览器导入 Cookie 冒充 OAuth 登录。
- 页面展示读取中、未连接、已连接、需重新授权、存储失败、等待浏览器及操作中状态。401 标记凭据失效并保留身份供重登；网络、限流及服务器失败不清除账号。
- 缺少 Client ID 时禁用设备授权；只缺 secret 不影响设备授权。网页回调缺少完整配置时不展示对应入口，不用字符串 `null` 请求 GitHub。
- “个人访问令牌登录”是显式独立入口，不依赖 OAuth 配置；仅支持 classic PAT，输入遮蔽且不保存到进程恢复状态。
  通过 `/user` 及 GitHub 返回的 `X-OAuth-Scopes` 验证同样四项权限后才提交；不信任用户声明的权限、不静默使用细粒度令牌。
  用户自行在 GitHub 创建与撤销令牌，页面提示仅授必要权限并设置到期时间。账号记录登录方式，管理入口区分 OAuth 授权与 PAT。

## OAuth 与并发

设备授权使用 `POST /login/device/code` 获取一次性 `device_code`、用户验证码、官方验证地址、有效期与轮询间隔，
随后以 device grant 轮询 `/login/oauth/access_token`，两步均不发送 secret。只接受固定
`https://github.com/login/device` 地址；复制验证码与打开浏览器均由用户主动操作，不把验证码写入日志或进程恢复状态。
`GitHubAuthPreferences` 持有唯一进程内 `GitHubDeviceLoginSession`，弹窗仅订阅其展示状态；
设备码与 Codex 复用同一操作区，按请求开始时的截止时间倒计时。可以复制并打开、单独复制、打开普通标签或指定外部浏览器。普通标签覆盖原弹窗，点左上角返回继续同一任务。外部 OAuth 显式指定浏览器，避免重新进入作为默认浏览器的 Kiyori。启动失败保留验证码并显示错误。
返回键或点击弹窗外部只收起展示，不停止请求和轮询；重新进入登录弹窗复用活动会话，不重复获取验证码。
只有明确点击“取消登录”或账号页的“取消待完成的登录”才停止本次设备任务；导航离开设置不视为取消。
账号行展示等待状态并可继续查看或取消，后台失败/过期在返回账号页时可见；失败后须主动重新获取。
`device_code` 只存在 owner 的任务协程内存中，验证码不写日志或 SavedState；成功、失败或取消后清除展示码，进程退出后不恢复轮询。

首次轮询也等待服务端 interval；`authorization_pending` 保持等待，`slow_down` 将间隔至少增加 5 秒并服从更长服务端值。
有效期从请求开始按单调时钟计时，包含网络、等待和身份验证；超时取消在途 HTTP。
拒绝、设备授权禁用、无效配置、到期、限流或网络错误明确终止，不自动重试或切换登录方式。
成功仍验证 bearer、服务端 scope、非空令牌、身份与令牌到期时间后整体提交。
设备授权复用原 owner 代际，每次轮询前与提交时核对，清理仅作用于本轮，不能覆盖后来的登录或退出。
主动改用网页回调、内嵌授权、PAT 或移除本地账号时，先取消并等待设备任务清理，再执行原账号事务。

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

标准构建使用 `GitHubOAuthBuildConfiguration.DEFAULT_CLIENT_ID` 中的 Kiyori 公开应用标识。
它不是凭据，可随源码和 APK 分发；普通用户只需在 GitHub 确认授权，无需各自创建 OAuth App 或 PAT。
应用维护者须开启 **Enable Device Flow**；`device_flow_disabled` 明确提示配置问题。

自定义构建可以仅设置 `GITHUB_CLIENT_ID` 覆盖设备授权应用身份；显式空值禁用设备授权。
可选网页回调授权另需 `GITHUB_CLIENT_SECRET`，两项来自同一个 App，回调地址必须为 `kiyori://github-oauth-callback`。
在 [GitHub Developer settings](https://github.com/settings/developers) 管理自己的 App，
将自定义配置写入根目录被忽略的 `local.properties`，格式见 [配置模板](../../../local.properties.example)。
Java properties 的值不加引号；不能填写 `null` 或模板占位值，不能用 GitHub CLI/API 令牌替代 OAuth App 配置。

也可设置 `GITHUB_CLIENT_ID`、可选的 `GITHUB_CLIENT_SECRET` 环境变量。只要设置其中一个环境变量，
两项都从环境读取，不与本机文件混用；单独提供 secret 或非法占位值在 Gradle 配置阶段报错，错误不回显值。
没有覆盖值的开发/PR 构建使用公开默认 ID，secret 为空；不把无秘密构建误判为设备授权不可用。
PAT 仍是显式独立入口。

交付需要设备授权的 APK 前执行：

```powershell
.\gradlew.bat :app:verifyGitHubOAuthConfiguration :app:assembleDebug --no-daemon --console=plain
```

检查只证明 Client ID 存在且格式可读；设备授权是否开启及真实登录仍需 GitHub 现场验证，不证明可选网页回调已配置。
修改本机配置后必须重新构建并安装新 APK，运行中的旧包不会读取开发机文件。
`Android Build` 与 PR 使用同一个公开默认 ID，不依赖仓库 OAuth secrets；构建前检查设备授权 ID。
不改变远端 Actions 开关，不把本地构建通过写成远端 CI 或网页登录验收通过。

安装包中的 client secret 不能视为服务端秘密；默认设备授权无需该字段。服务端换码不在本次实现范围。

## 验证边界与来源

本地行为测试覆盖设备协议状态/间隔/到期/取消、UI 订阅销毁与恢复、重复进入复用、后台失败与重试、state、PKCE、scope、消费互斥、失败、代际、迁移与认证 HTTP 分类。
AndroidKeyStore 实际加解密、普通浏览器返回、进程恢复、两步验证/通行密钥和内嵌交互需要真实 Android 与账号现场；本地测试和 APK 构建不替代它们。

2026-10-21 核对的官方来源：[OAuth 与设备授权流程](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/authorizing-oauth-apps)、
[OAuth scope 与归一化](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/scopes-for-oauth-apps)。
[个人访问令牌](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
说明 PAT 的权限、安全与到期约束；本入口沿用现有市场的 classic scope 契约。
