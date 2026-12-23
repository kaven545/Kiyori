# 哔哩哔哩产品账号

## 使用入口

设置首页 → 我的账号 → 哔哩哔哩账号。原有 GitHub 账号不受影响。

- **扫码登录**：获取二维码，用哔哩哔哩官方客户端扫描并确认。同一手机可点“打开哔哩哔哩确认”；未安装官方客户端时显示提示。国际版客户端可能不支持 TV 确认。
- **Cookie 登录**：粘贴包含 `SESSDATA` 的单行 Cookie 请求头，点击“验证并登录”。输入默认遮蔽，不自动读取剪贴板、不写入界面恢复状态。
- **从 Kiyori 浏览器获取并登录**：先在 Kiyori 的普通浏览模式登录哔哩哔哩，再点击此按钮。仅取默认 WebView CookieManager 中 `https://www.bilibili.com/` 的 Cookie；不读取无痕 Profile、外部浏览器或其他应用数据，不改变浏览器的登录状态。
- Cookie 面板提供“打开 Kiyori 浏览器登录”，沿用主 Activity 的浏览器导航请求。用户在普通模式登录后返回面板显式导入；网页登录、换号和退出不会自动覆盖产品账号，产品账号也不自动写回网页。
- 验证通过后按 UID 新增或更新本机账号并选中。已有账号可添加备注并直接切换。退出清除当前条目的凭据并保留资料，移除同时删除资料和备注。两者不影响浏览器或官方客户端。退出当前账号不会自动选中其他账号。

## 所有权与凭据

`BilibiliAccountRepository` 是产品账号唯一所有者。Compose 只消费不含凭据的当前账号和列表投影；登录控制器仅管理一次可见面板的操作，不持久化第二份账号。

账号与凭据通过 Android Keystore AES-256-GCM 加密并以 `AtomicFile` 写入 `noBackupFilesDir/accounts/bilibili.v1`。沿用原有密钥、AAD 与文件位置。兼容版本 1 的单记录，首次修改时写为版本 2 的账号集合与当前 UID。每次写入由 Keystore 生成新 IV。账号和指针一起提交，成功后才更新界面，不导出、不备份。解密或持久化失败明确显示，用户可移除损坏的本地记录后重新登录。

Cookie 仅保留 `SESSDATA / bili_jct / DedeUserID / DedeUserID__ckMd5 / sid`，保留原始编码，拒绝换行、冲突字段和超长输入；扫码从 JSON Cookie 数组取值。不会将账号凭据写入日志、异常原文、URL、脚本环境、工具结果或公共下载参数。

原生工具和 `com.kiyori.bilibili_toolkit` 在宿主内部复用该仓库，仍需满足目标 URL、方法、能力授权与凭据发送白名单。插件保持默认关闭，只有已启用的该工具包及活动调用能使用专用桥；JavaScript 无法读取凭据。

插件环境变量 `BILIBILI_ACCOUNT_SOURCE` 提供 `settings`（默认设置账号）、`cookie`（独立 `BILIBILI_COOKIE`）、`guest`（游客）。空值等价于 `settings`；旧独立 Cookie 保留但不隐式优先，用户需显式选择 `cookie` 才使用。配置页显示设置账号状态并复用同一登录面板。
每次官方 API 请求从所选 owner 读取当前账号，不复制 Cookie 到环境变量或缓存另一份产品凭据。设置账号未登录允许公开请求；已失效、损坏或独立 Cookie 缺失明确报错，不自动切换来源。公开资源与短链请求不需要读取账号。

## 登录协议与生命周期

[哔哩哔哩模块](bilibili_library.md)的五个栏目与设置复用同一登录弹窗和账号；账号变更清理列表代际。
账号列表只读，不执行点赞、投币、收藏或历史删除等远端写操作。

原生[哔哩番剧](bilibili_bangumi.md)及选择设置账号的 ToolPkg 宿主通过 `credentialForNativeRequest` 读取当前凭据，仅发送到固定官方 API；未登录返回空凭据用于公开浏览，已失效账号明确报错。

- TV 生成：`POST https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code`；TV 轮询：同域 `/x/passport-tv-login/qrcode/poll`。排序签名参数按参考项目放入 query，空表单 POST；公开客户端协议常量不是用户凭据。
- 顶层 `code`：`86101` 等待、`86090` 待确认、`86038` 过期、`0` 成功。成功后从 `cookie_info.cookies` 提取 Cookie，并请求 `https://api.bilibili.com/x/web-interface/nav` 验证 `isLogin` 与有效 UID，再原子保存。当前仅消费 Web Cookie，不保存尚无使用者的 access/refresh token。
- 所有请求走 `APP_SERVICES` 应用网络路由；关闭自动重定向和连接重试，20 秒请求超时、256 KiB 响应上限。未知状态、风控与网络失败停止并显示错误，不静默切换登录通道或直连。
- 二维码本机生成，最多三分钟，每三秒串行轮询。刷新/切换/关闭撤销旧请求并校验代际。进入后台取消网络轮询；回到前台继续检查同一个未过期二维码，期限不延长。
- 登录验证与写入受同一互斥锁保护，验证取消不提交；一旦开始原子提交，文件与状态一起完成。新凭据验证失败或保存失败均保持旧账号。刷新只有明确未登录才标记失效，网络失败保留原记录并报错。

## 参考与验收

协议、状态与同机确认路径参考小喵 Player（GPL-3.0）与 BILIBILIAS（Apache-2.0），精确提交、文件及验证证据见 [专项记录](../../TODO/bilibili_toolkit/index.md)。实现沿用 Kiyori 的 Kotlin、OkHttp、设置主题及本地加密边界，不引入 Flutter、Ktor 或新运行时。

浏览器 Cookie 读取依据 [Android CookieManager API](https://developer.android.com/reference/android/webkit/CookieManager#getCookie(java.lang.String))。自动化验证不代替真实账号、Android Keystore、同机客户端与设备视觉验收；待验收项在专项中保留 `verification_pending`。
