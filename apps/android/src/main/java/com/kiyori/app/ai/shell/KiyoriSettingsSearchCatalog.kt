package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import java.util.Locale

internal sealed interface KiyoriSettingsSearchTarget {
    data class Tool(val destination: ToolSettingsDestination) : KiyoriSettingsSearchTarget
    data class Page(val route: KiyoriSettingsRoute) : KiyoriSettingsSearchTarget
    data class Detail(val detail: KiyoriSettingsDetail) : KiyoriSettingsSearchTarget
}

internal data class KiyoriSettingsSearchEntry(
    val id: String,
    val title: String,
    val path: String,
    val description: String,
    val target: KiyoriSettingsSearchTarget,
    val keywords: String = "",
)

internal fun assistantSearchId(action: KiyoriAiAssistantSettingsAction): String = "ai.$action"

/** Scope search to static labels and aliases. Model names, wake words and credentials stay out. */
internal fun assistantSettingsCatalog(
    resolveString: (Int) -> String,
): List<KiyoriSettingsSearchEntry> = buildList {
    val settingsRoot = resolveString(R.string.settings_title)
    kiyoriAiAssistantSettingsGroups.forEach { group ->
        group.entries.forEach { entry ->
            val screen = when (entry.action) {
                KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG -> KiyoriSettingsDetail.MODEL_CONFIG
                KiyoriAiAssistantSettingsAction.OPEN_ENGINE_MANAGEMENT -> KiyoriSettingsDetail.ENGINE_MANAGEMENT
                KiyoriAiAssistantSettingsAction.OPEN_FUNCTIONAL_CONFIG -> KiyoriSettingsDetail.FUNCTIONAL_CONFIG
                KiyoriAiAssistantSettingsAction.OPEN_MODEL_PROMPTS -> KiyoriSettingsDetail.MODEL_PROMPTS_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_USER_PREFERENCES -> KiyoriSettingsDetail.USER_PREFERENCES_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_AVATAR_SETTINGS -> KiyoriSettingsDetail.AVATAR_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE -> KiyoriSettingsDetail.WAIFU_MODE_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS -> KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_CONTEXT_SUMMARY -> KiyoriSettingsDetail.CONTEXT_SUMMARY_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS -> KiyoriSettingsDetail.TOOL_PERMISSION
                KiyoriAiAssistantSettingsAction.OPEN_TOKEN_USAGE -> KiyoriSettingsDetail.TOKEN_USAGE_STATISTICS
                KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT -> KiyoriSettingsDetail.EXTERNAL_HTTP_CHAT_SETTINGS
                KiyoriAiAssistantSettingsAction.OPEN_ARTIFACT_STORAGE -> KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS
            }
            add(KiyoriSettingsSearchEntry(assistantSearchId(entry.action), resolveString(entry.titleRes), "$settingsRoot › ${resolveString(R.string.kiyori_ai_settings_title)} › ${resolveString(group.titleRes)}",
                resolveString(entry.descriptionRes), KiyoriSettingsSearchTarget.Detail(screen), when (entry.action) {
                    KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG ->
                        "API Key APIKEY 密钥 接口 模型 地址 token provider 供应商 端点 模型列表 请求参数 连接测试 DeepSeek OpenAI MNN 本地模型 下载 参数 请求头 密钥池 headers protocol"
                    KiyoriAiAssistantSettingsAction.OPEN_ENGINE_MANAGEMENT ->
                        "engine runtime codex dsh acp app-server 引擎管理 智能体运行时 运行时 默认引擎 代码开发 补丁 隔离 诊断 快速 快速模式 设备码 工具连接 Codex引擎连接 上下文与统计 5 小时额度 周额度 companion 现有 API 套餐 ChatGPT 套餐 官方登录 配对 连接本机"
                    KiyoriAiAssistantSettingsAction.OPEN_FUNCTIONAL_CONFIG ->
                        "function model 功能模型 分配 对话 总结 记忆 多媒体识别 摘要 嵌入 embedding 视觉 语音"
                    KiyoriAiAssistantSettingsAction.OPEN_MODEL_PROMPTS ->
                        "角色卡 提示词 人设 群组 标签 标签市场 人设卡 生成 prompt role character card persona tag market"
                    KiyoriAiAssistantSettingsAction.OPEN_USER_PREFERENCES ->
                        "用户资料 user.md 个人资料 偏好 用户上下文 profile user preferences"
                    KiyoriAiAssistantSettingsAction.OPEN_AVATAR_SETTINGS ->
                        "虚拟形象 模型 3D 动作 情绪 映射 预览 avatar model emotion animation preview"
                    KiyoriAiAssistantSettingsAction.OPEN_WAIFU_MODE ->
                        "回复与表情 分句 节奏 标点 表情 自拍 自定义回复 自定义提示词 waifu selfie emoticon reply prompt 自定义表情 表情包 分组"
                    KiyoriAiAssistantSettingsAction.OPEN_VOICE_WAKEUP_SETTINGS ->
                        "语音唤醒 唤醒词 后台监听 语音响应 麦克风 wake word voice wakeup microphone 个人模板 语音模型 录音 自动附加"
                    KiyoriAiAssistantSettingsAction.OPEN_CONTEXT_SUMMARY ->
                        "上下文 自动总结 窗口 规则 历史 媒体保留 context summary token window retention 子代理 并发 深度 subagent"
                    KiyoriAiAssistantSettingsAction.OPEN_TOOL_PERMISSIONS ->
                        "AI 工具授权 工具权限 允许 询问 禁止 例外 全局开关 tool permission allow ask forbid security 例外规则 单项规则"
                    KiyoriAiAssistantSettingsAction.OPEN_TOKEN_USAGE ->
                        "AI 用量 费用 token 请求 汇率 自定义定价 账单 usage cost pricing statistics exchange rate"
                    KiyoriAiAssistantSettingsAction.OPEN_EXTERNAL_HTTP_CHAT ->
                        "局域网 自动化 HTTP Web 服务 端口 令牌 curl Tasker 广播 intent external chat LAN"
                    KiyoriAiAssistantSettingsAction.OPEN_ARTIFACT_STORAGE ->
                        "AI 产物 保存位置 目录 Android Ubuntu 路径 导出 下载 artifact storage path directory"
                }))
        }
    }
}

internal fun assistantSearchResults(
    catalog: List<KiyoriSettingsSearchEntry>,
    query: String,
): List<KiyoriAiAssistantSettingsEntrySpec> {
    val byId = kiyoriAiAssistantSettingsGroups.flatMap { it.entries }.associateBy { assistantSearchId(it.action) }
    return searchKiyoriSettings(catalog, query).map { byId.getValue(it.id) }
}

/** 仅投影现有设置目录；结果进入原页面，搜索不读取或改写设置值。 */
internal fun buildKiyoriSettingsSearchCatalog(resolveString: (Int) -> String): List<KiyoriSettingsSearchEntry> = buildList {
    val settingsRoot = resolveString(R.string.settings_title)
    val toolboxRoot = resolveString(R.string.toolbox)
    fun page(route: KiyoriSettingsRoute) = KiyoriSettingsSearchTarget.Page(route)
    fun detail(destination: KiyoriSettingsDetail) = KiyoriSettingsSearchTarget.Detail(destination)
    fun addEntry(id: String, title: String, path: String, description: String, target: KiyoriSettingsSearchTarget, keywords: String = "") {
        add(KiyoriSettingsSearchEntry(id, title, path, description, target, keywords))
    }
    kiyoriSettingsHomeGroups.flatten().forEach { entry ->
        val target = when (entry.action) {
            KiyoriSettingsHomeAction.NONE -> null
            KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS -> detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS)
            KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT -> detail(KiyoriSettingsDetail.SETTINGS)
            KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS -> detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS)
            KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS -> detail(KiyoriSettingsDetail.DATA_MANAGEMENT_SETTINGS)
            KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS -> page(KiyoriSettingsRoute.BROWSER)
            KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS -> page(KiyoriSettingsRoute.DOWNLOAD)
            KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS -> page(KiyoriSettingsRoute.PLAYER)
            KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS -> page(KiyoriSettingsRoute.MUSIC)
            KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS -> page(KiyoriSettingsRoute.FILE_MANAGER)
            KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS -> page(KiyoriSettingsRoute.MINI_APPS)
            KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS -> page(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW)
            KiyoriSettingsHomeAction.OPEN_MORE_FEATURES -> page(KiyoriSettingsRoute.MORE_FEATURES)
        }
        if (target != null) addEntry("home.${entry.action}", entry.title, settingsRoot, "打开${entry.title}设置", target)
    }
    addAll(assistantSettingsCatalog(resolveString))
    kiyoriToolboxSpeechSettings.forEach { entry ->
        addEntry("toolbox.${entry.detail}", resolveString(entry.titleRes), "$settingsRoot › $toolboxRoot › ${resolveString(R.string.ks_speech)}",
            resolveString(entry.descriptionRes), detail(entry.detail), entry.keywords)
    }
    ToolboxPanel.entries.forEach { panel ->
        addEntry("toolbox.panel.${panel.name}", resolveString(panel.title), "$settingsRoot › $toolboxRoot",
            resolveString(panel.description), page(panel.route), panel.aliases)
    }
    addEntry("toolbox.reset", resolveString(R.string.ks_reset), "$settingsRoot › $toolboxRoot",
        resolveString(R.string.ks_colors_ex), page(KiyoriSettingsRoute.MINI_APPS), "恢复默认分组与排序 恢复工具颜色 配色 reset")
    addEntry("toolbox.anima.models", resolveString(R.string.ks_models), "$settingsRoot › $toolboxRoot › ${resolveString(R.string.ks_creation)}",
        resolveString(R.string.ks_models_ex), page(KiyoriSettingsRoute.ANIMA_MODELS), "Anima Nightmare NPU 天玑 9400 Harem 生图 量化 模型库 图片生成")
    ToolSettingsDestination.entries.forEach { target ->
        val section = if (target == ToolSettingsDestination.ENGINE) R.string.ks_creation else R.string.ks_reading
        addEntry("toolbox.${target.id}", resolveString(target.title), "$settingsRoot › $toolboxRoot › ${resolveString(section)}",
            resolveString(target.description), KiyoriSettingsSearchTarget.Tool(target), target.aliases)
    }
    kiyoriAppearanceSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val screen = when (entry.action) {
            KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> KiyoriSettingsDetail.LANGUAGE_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_THEME -> KiyoriSettingsDetail.THEME_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY -> KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT -> KiyoriSettingsDetail.LAYOUT_ADJUSTMENT_SETTINGS
        }
        val appearanceKeywords = when (entry.action) {
            KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> "语言 跟随系统 中文 English language follow system locale"
            KiyoriAppearanceSettingsAction.OPEN_THEME -> "深色 浅色 字体 壁纸 背景 颜色 方案库 主题方案 预设 导出 导入 theme scheme preset"
            KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY -> "对话 输入 通知 动效 帧率 可视化回答 截图 display notifications visual answers"
            KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT -> "排版 行高 字距 段距 边距 紧凑 舒展 typography line height spacing"
        }
        addEntry("appearance.${entry.action}", resolveString(entry.titleRes),
            "$settingsRoot › ${resolveString(R.string.kiyori_appearance_settings_title)} › ${resolveString(group.titleRes)}",
            resolveString(entry.descriptionRes),
            detail(screen), appearanceKeywords)
    } }
    kiyoriDataSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val screen = when (entry.action) {
            KiyoriDataSettingsAction.OPEN_BACKUP -> KiyoriSettingsDetail.CHAT_BACKUP_SETTINGS
            KiyoriDataSettingsAction.OPEN_CHAT_HISTORY -> KiyoriSettingsDetail.CHAT_HISTORY_SETTINGS
        }
        addEntry("data.${entry.action}", resolveString(entry.titleRes),
            "$settingsRoot › ${resolveString(R.string.kiyori_data_settings_title)} › ${resolveString(group.titleRes)}",
            resolveString(entry.descriptionRes), detail(screen))
    } }
    kiyoriBrowserSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val route = when (entry.action) {
            KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION -> KiyoriSettingsRoute.BROWSER_HOME_CUSTOMIZATION
            KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS -> KiyoriSettingsRoute.BROWSER_PLUGIN_PERMISSIONS
            KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE -> KiyoriSettingsRoute.BROWSER_TEXT_SIZE
            KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER -> KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER
            else -> KiyoriSettingsRoute.BROWSER
        }
        addEntry("browser.${entry.action}", entry.title, "$settingsRoot › 网页浏览器 › ${group.title}", entry.description, page(route))
    } }
    kiyoriDownloadSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        addEntry("download.${entry.action}", entry.title, "$settingsRoot › 下载管理 › ${group.title}", entry.description, page(KiyoriSettingsRoute.DOWNLOAD))
    } }
    kiyoriPlayerSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val keywords =
            when (entry.action) {
                KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K,
                KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K,
                -> "Anime4K 超分 FSR CAS SSim 写实超分 动漫旗舰 着色器 画质"
                KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION,
                KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION,
                KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED,
                -> "插帧 二倍插帧 多倍插帧 3x 4x 5x 满帧 光流 MEMC VFI 伪影 切镜 字幕保护 帧率浮标 120fps 144fps"
                KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND -> "硬解 软解 MediaCodec hwdec"
                KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE -> "GPU Next Vulkan OpenGL libplacebo 渲染"
                else -> ""
            }
        addEntry("player.${entry.action}", entry.title, "$settingsRoot › 视频播放器 › ${group.title}", entry.description, page(KiyoriSettingsRoute.PLAYER), keywords)
    } }
    listOf(
        Triple("subtitle", KIYORI_PLAYER_DETAIL_SUBTITLE, "大小 颜色 描边 字体 ASS 语言优先"),
        Triple("audio", KIYORI_PLAYER_DETAIL_AUDIO, "声道 响度均衡 音量增强"),
        Triple("danmaku", KIYORI_PLAYER_DETAIL_DANMAKU, "弹幕 屏蔽 弹弹Play B站 透明度 字号"),
        Triple("controls", KIYORI_PLAYER_DETAIL_CONTROLS, "时钟 电量 网速 自动隐藏 片头 片尾 进度线"),
    ).forEach { (id, title, keywords) ->
        addEntry("player.experience.$id", title, "$settingsRoot › 视频播放器 › 播放体验", "打开播放器$title", page(KiyoriSettingsRoute.PLAYER), keywords)
    }
    kiyoriMoreFeaturesSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val route = when (entry.action) {
            KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS -> KiyoriSettingsRoute.PERMISSIONS
            KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS -> KiyoriSettingsRoute.STORAGE_PATHS
            KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW -> KiyoriSettingsRoute.ONBOARDING_REVIEW
            KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY -> KiyoriSettingsRoute.NETWORK_PROXY
            KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE -> KiyoriSettingsRoute.LOG_CONSOLE
            KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE -> KiyoriSettingsRoute.OPEN_SOURCE_LICENSES
            KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT -> KiyoriSettingsRoute.USER_AGREEMENT
            KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY -> KiyoriSettingsRoute.PRIVACY_POLICY
        }
        addEntry("more.${entry.action}", entry.title, "$settingsRoot › 更多功能 › ${group.title}", entry.description, page(route))
    } }
    FileSettingsPanel.entries.forEach { panel ->
        addEntry("files.$panel", panel.title, "$settingsRoot › ${resolveString(R.string.file_manager_title)}", "打开文件管理器设置", page(KiyoriSettingsRoute.FILE_MANAGER))
    }
    addEntry("files.open", "按格式设置默认打开方式", "$settingsRoot › ${resolveString(R.string.file_manager_title)}", "文件格式、默认应用与每次询问", page(KiyoriSettingsRoute.FILE_MANAGER))
    val accountRoot = "$settingsRoot › ${resolveString(R.string.kiyori_account_settings_title)}"
    val kiyoriAccountTitle = resolveString(R.string.kiyori_account_title)
    val kiyoriAccountPath = "$accountRoot › $kiyoriAccountTitle"
    val accessGroupTitle = resolveString(R.string.kiyori_account_access_group)
    val securityGroupTitle = resolveString(R.string.kiyori_account_security_group)
    val accessPath = "$kiyoriAccountPath › $accessGroupTitle"
    val securityPath = "$kiyoriAccountPath › $securityGroupTitle"
    addEntry(
        "account.kiyori",
        kiyoriAccountTitle,
        accountRoot,
        "登录、注册、找回账号、设备会话与本机授权",
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_DETAIL),
        "密码 邮箱 换绑邮箱 UID 卡密 激活 设备 换绑 重命名 撤销 会话 下线 安全动态 昵称 网页账号中心",
    )
    addEntry(
        "account.kiyori.access",
        accessGroupTitle,
        kiyoriAccountPath,
        resolveString(R.string.kiyori_account_access_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
        "授权 卡密 激活 设备 会话 刷新",
    )
    addEntry(
        "account.kiyori.security",
        securityGroupTitle,
        kiyoriAccountPath,
        resolveString(R.string.kiyori_account_security_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "昵称 用户名 邮箱 密码 安全动态 网页账号中心 退出登录",
    )
    addEntry(
        "account.kiyori.devices",
        resolveString(R.string.kiyori_account_devices),
        accessPath,
        resolveString(R.string.kiyori_account_devices_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
        "设备管理 重命名 撤销 迁移 换绑",
    )
    addEntry(
        "account.kiyori.sessions",
        resolveString(R.string.kiyori_account_sessions),
        accessPath,
        resolveString(R.string.kiyori_account_sessions_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
        "活跃会话 下线 退出其他设备 网页端",
    )
    addEntry(
        "account.kiyori.redeem",
        resolveString(R.string.kiyori_account_redeem),
        accessPath,
        resolveString(R.string.kiyori_account_redeem_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_ACCESS),
        "卡密 激活码 兑换 授权",
    )
    addEntry(
        "account.kiyori.activity",
        resolveString(R.string.kiyori_account_activity),
        securityPath,
        resolveString(R.string.kiyori_account_activity_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "安全动态 登录记录 设备记录 操作记录",
    )
    addEntry(
        "account.kiyori.password",
        resolveString(R.string.kiyori_account_change_password),
        securityPath,
        resolveString(R.string.kiyori_account_security_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "修改密码 登录密码 当前密码 新密码",
    )
    addEntry(
        "account.kiyori.email",
        resolveString(R.string.kiyori_account_change_email),
        securityPath,
        resolveString(R.string.kiyori_account_email_unbound_hint),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "绑定邮箱 更换邮箱 换绑邮箱 安全邮箱 验证码",
    )
    addEntry(
        "account.kiyori.username",
        resolveString(R.string.kiyori_account_change_username),
        securityPath,
        resolveString(R.string.kiyori_account_security_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "修改用户名 账号名 登录名",
    )
    addEntry(
        "account.kiyori.nickname",
        resolveString(R.string.kiyori_account_nickname),
        securityPath,
        resolveString(R.string.kiyori_account_security_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "昵称 显示名称 资料",
    )
    addEntry(
        "account.kiyori.logout",
        resolveString(R.string.kiyori_account_logout),
        securityPath,
        resolveString(R.string.kiyori_account_security_summary),
        detail(KiyoriSettingsDetail.KIYORI_ACCOUNT_SECURITY),
        "退出登录 退出账号 注销本机",
    )
    addEntry(
        "account.gemini.web", "Gemini", "$accountRoot › Google", "管理独立网页空间",
        detail(KiyoriSettingsDetail.GEMINI_WEB), "谷歌 网页 会话 多账号",
    )
    addEntry(
        "account.chatgpt.web", "ChatGPT", "$accountRoot › OpenAI", "管理独立网页空间",
        detail(KiyoriSettingsDetail.CHATGPT_WEB), "网页 会话 多账号",
    )
    addEntry(
        "account.codex", "Codex", "$accountRoot › OpenAI", "管理客户端授权和默认账号",
        detail(KiyoriSettingsDetail.CODEX_ACCOUNTS), "官方登录 设备码 多账号 工作区 切换 额度",
    )
    addEntry(
        "account.deepseek.web", "DeepSeek Chat", "$accountRoot › DeepSeek", "管理独立网页空间",
        detail(KiyoriSettingsDetail.DEEPSEEK_WEB), "深度求索 网页 会话 多账号",
    )
    addEntry(
        "account.google",
        resolveString(R.string.kiyori_account_provider_google),
        accountRoot,
        resolveString(R.string.kiyori_account_provider_google_desc),
        detail(KiyoriSettingsDetail.GOOGLE_ACCOUNT_DETAIL),
        "Google 谷歌 账号 Drive 云端",
    )
    addEntry(
        "account.chatgpt",
        "ChatGPT 历史授权",
        accountRoot,
        "管理已绑定对话的旧套餐授权",
        detail(KiyoriSettingsDetail.CHATGPT_ACCOUNT_DETAIL),
        "ChatGPT OpenAI 套餐 订阅 工作区 历史",
    )
    addEntry(
        "account.deepseek",
        "DeepSeek Harness",
        accountRoot,
        resolveString(R.string.kiyori_account_provider_deepseek_desc),
        detail(KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL),
        "DeepSeek DSH Host 账号 余额 API 密钥",
    )
    addEntry(
        "account.doubao",
        resolveString(R.string.kiyori_account_provider_doubao),
        accountRoot,
        "登录豆包以使用语音服务",
        detail(KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL),
        "语音 豆包 Doubao",
    )
    addEntry(
        "account.bilibili",
        resolveString(R.string.kiyori_account_provider_bilibili),
        accountRoot,
        "登录、Cookie 与浏览器导入",
        detail(KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL),
        "B站 Bilibili",
    )
    addEntry(
        "account.github",
        resolveString(R.string.kiyori_account_provider_github),
        accountRoot,
        "连接或退出 GitHub",
        detail(KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL),
    )
    addEntry(
        "account.bangumi",
        resolveString(R.string.kiyori_account_provider_bangumi),
        accountRoot,
        "Access Token、Cookie 与浏览器登录；与番剧共用账号",
        detail(KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL),
        "bgm 追番 令牌",
    )
    listOf("自动匹配在线歌曲", "资料匹配平台", "播放音质", "播放模式", "音量", "播放速度", "封面旋转", "显示歌词翻译",
        "歌词对齐方式", "允许通过拖拽歌词调整播放进度", "保持屏幕常亮", "歌词字号", "歌词时间偏移", "点击歌曲播放整个列表",
        "显示歌曲封面", "显示歌曲来源", "显示专辑名称", "显示歌曲时长", "显示搜索历史", "清空搜索历史", "清空播放历史")
        .forEachIndexed { index, title -> addEntry("music.$index", title, "$settingsRoot › 音乐播放器", "打开音乐播放器设置", page(KiyoriSettingsRoute.MUSIC)) }
    listOf(
        KiyoriSettingsRoute.AD_BLOCK_URL_RULES to "网址规则",
        KiyoriSettingsRoute.AD_BLOCK_ELEMENT_RULES to "元素规则",
        KiyoriSettingsRoute.AD_BLOCK_ALLOW_LIST to "白名单",
        KiyoriSettingsRoute.AD_BLOCK_SUBSCRIPTIONS to "订阅管理",
    ).forEach { (route, title) -> addEntry("adblock.$route", title, "$settingsRoot › 广告拦截器", "管理广告过滤$title", page(route)) }

    // 显示与行为页内的高频定位项：目标已由 DETAILS 路由映射到 Screen.GlobalDisplaySettings。
    listOf(
        Triple(R.string.experimental_virtual_display, R.string.experimental_virtual_display_description,
            "虚拟屏幕 自动化 ADB Shizuku virtual display virtual screen automation"),
        Triple(R.string.enable_background_keep_alive, R.string.enable_background_keep_alive_description,
            "后台保活 前台服务 常驻 通知 keep alive background foreground service"),
        Triple(R.string.root_execution_mode_title, R.string.root_execution_mode_description,
            "Root su KernelSU Magisk 执行模式 权限 自定义命令 custom su command"),
        Triple(R.string.toolpkg_hook_timeout_title, R.string.toolpkg_hook_timeout_description,
            "ToolPkg Hook 超时 插件 前置 timeout plugin"),
    ).forEachIndexed { index, (titleRes, descriptionRes, keywords) ->
        addEntry(
            "display.$index",
            resolveString(titleRes),
            "$settingsRoot › ${resolveString(R.string.kiyori_appearance_settings_title)} › ${resolveString(R.string.kiyori_appearance_settings_group_display_title)}",
            resolveString(descriptionRes),
            detail(KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS),
            keywords,
        )
    }
}

/** 多词必须全部命中；标题优先于路径、说明和别名，目录顺序作为稳定次序。 */
internal fun searchKiyoriSettings(entries: List<KiyoriSettingsSearchEntry>, rawQuery: String): List<KiyoriSettingsSearchEntry> {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    if (query.isEmpty()) return emptyList()
    val tokens = query.split(Regex("\\s+"))
    return entries.mapNotNull { entry ->
        val title = entry.title.lowercase(Locale.ROOT)
        val searchable = "${entry.title} ${entry.path} ${entry.description} ${entry.keywords}".lowercase(Locale.ROOT)
        if (!tokens.all(searchable::contains)) null else entry to when {
            title == query -> 0
            title.startsWith(query) -> 1
            title.contains(query) -> 2
            tokens.all(title::contains) -> 3
            else -> 4
        }
    }.sortedBy { it.second }.map { it.first }
}
