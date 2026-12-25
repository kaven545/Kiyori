package com.kiyori.app.ai.shell

import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import java.util.Locale

internal sealed interface KiyoriSettingsSearchTarget {
    data class Tool(val destination: ToolSettingsDestination) : KiyoriSettingsSearchTarget
    data class Page(val route: KiyoriSettingsRoute) : KiyoriSettingsSearchTarget
    data class Detail(
        val detail: KiyoriSettingsDetail,
        val anchor: KiyoriSettingsAnchor? = null,
    ) : KiyoriSettingsSearchTarget
}

internal data class KiyoriSettingsSearchEntry(
    val id: String,
    val title: String,
    val path: String,
    val description: String,
    val target: KiyoriSettingsSearchTarget,
    val keywords: String = "",
)

internal fun agentSearchId(rowId: String): String = "ai.$rowId"

/**
 * 智能体设置统一静态搜索目录：覆盖 4 组 21 个一级导航入口及深层字段定位锚点。
 * 只索引静态名称、说明与别名，绝不索引模型名、唤醒词、记忆正文或凭据明文。
 */
internal fun assistantSettingsCatalog(
    resolveString: (Int) -> String,
): List<KiyoriSettingsSearchEntry> = buildList {
    val settingsRoot = resolveString(R.string.settings_title)
    val agentRoot = resolveString(R.string.agent_settings_title)
    fun detail(d: KiyoriSettingsDetail, anchor: KiyoriSettingsAnchor? = null) =
        KiyoriSettingsSearchTarget.Detail(d, anchor)

    agentSettingsGroups.forEach { group ->
        val groupTitle = resolveString(group.id.titleRes)
        group.entries.forEach { row ->
            add(
                KiyoriSettingsSearchEntry(
                    id = agentSearchId(row.id),
                    title = resolveString(row.titleRes),
                    path = "$settingsRoot › $agentRoot › $groupTitle",
                    description = resolveString(row.descriptionRes),
                    target = detail(row.detail, row.anchor),
                    keywords = row.keywords,
                ),
            )
        }
    }

    val aiGroupPath = "$settingsRoot › $agentRoot › ${resolveString(R.string.agent_group_ai)}"
    val capGroupPath = "$settingsRoot › $agentRoot › ${resolveString(R.string.agent_group_capabilities)}"
    val lookGroupPath = "$settingsRoot › $agentRoot › ${resolveString(R.string.agent_group_chat_appearance)}"
    val genGroupPath = "$settingsRoot › $agentRoot › ${resolveString(R.string.agent_group_general)}"
    val kiyoriPath = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)} › Kiyori"
    val personaPath = "$aiGroupPath › ${resolveString(R.string.agent_row_personalization)}"
    val screenPath = "$capGroupPath › ${resolveString(R.string.agent_row_screen_control)}"
    val memoryPath = "$capGroupPath › ${resolveString(R.string.agent_row_memory)}"
    val extPath = "$capGroupPath › ${resolveString(R.string.agent_row_extensions)}"
    val termPath = "$capGroupPath › ${resolveString(R.string.agent_row_terminal)}"
    val envPath = "$capGroupPath › ${resolveString(R.string.agent_row_env_vars)}"
    val stylePath = "$lookGroupPath › ${resolveString(R.string.agent_row_chat_style)}"
    val chromePath = "$lookGroupPath › ${resolveString(R.string.agent_row_chat_chrome)}"
    val notifyPath = "$genGroupPath › ${resolveString(R.string.agent_row_notify_bg)}"
    val permPath = "$aiGroupPath › ${resolveString(R.string.agent_row_permissions)}"

    // 深层字段与二级页精准直达（同一页不同锚点用唯一 ID 区分，不互相吞并）
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.kiyori",
            title = "Kiyori",
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)}",
            description = resolveString(R.string.agents_kiyori_subtitle),
            target = detail(KiyoriSettingsDetail.KIYORI_AGENT_SETTINGS),
            keywords = "Kiyori 内置 智能体 运行时 对话模型",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.codex",
            title = "Codex",
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)}",
            description = resolveString(R.string.kiyori_account_service_codex_desc),
            target = detail(KiyoriSettingsDetail.CODEX_SETTINGS),
            keywords = "Codex 外部 智能体 运行时 CLI 快速模式 思考强度",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.codex_connection",
            title = resolveString(R.string.codex_connection_title),
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)} › Codex",
            description = "管理 Codex 访问宿主能力的工具连接授权",
            target = detail(KiyoriSettingsDetail.ENGINE_TOOL_CONNECTION),
            keywords = "Codex 工具连接 宿主能力 引擎连接",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.antigravity",
            title = "Antigravity",
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)}",
            description = "管理 Antigravity 智能体模型、强度、权限与自检",
            target = detail(KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT, KiyoriSettingsAnchor.ANTIGRAVITY_MODELS),
            keywords = "Antigravity agy 外部 智能体 运行时 Google 模型 额度",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.antigravity_connection",
            title = resolveString(R.string.antigravity_connection_title),
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)} › Antigravity",
            description = "管理 Antigravity 访问宿主能力的工具连接授权",
            target = detail(KiyoriSettingsDetail.ANTIGRAVITY_TOOL_CONNECTION),
            keywords = "Antigravity 工具连接 宿主能力 agy",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.dsh",
            title = "DeepSeek Harness",
            path = "$aiGroupPath › ${resolveString(R.string.agent_row_agents)}",
            description = "查看 DeepSeek Harness 本机服务连接与协议状态",
            target = detail(KiyoriSettingsDetail.DSH_RUNTIME_SETTINGS),
            keywords = "DeepSeek Harness DSH 实验 智能体 运行时 本机服务",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.functional_config",
            title = resolveString(R.string.kiyori_ai_settings_function_models),
            path = kiyoriPath,
            description = resolveString(R.string.kiyori_ai_settings_function_models_desc),
            target = detail(KiyoriSettingsDetail.FUNCTIONAL_CONFIG),
            keywords = "功能模型 模型分配 分配 对话 总结 记忆 视觉 音频 视频 文件绑定 function model",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.ui_controller_model",
            title = "控屏模型",
            path = "$kiyoriPath › ${resolveString(R.string.kiyori_ai_settings_function_models)}",
            description = "为 AI 控屏指定具备识图能力的功能模型（UI_CONTROLLER）",
            target = detail(KiyoriSettingsDetail.FUNCTIONAL_CONFIG, KiyoriSettingsAnchor.FUNCTIONAL_UI_CONTROLLER),
            keywords = "UI_CONTROLLER 控屏模型 识图 视觉模型 AutoGLM 手机操控",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.context_summary",
            title = resolveString(R.string.kiyori_ai_settings_context_summary),
            path = kiyoriPath,
            description = resolveString(R.string.kiyori_ai_settings_context_summary_desc),
            target = detail(KiyoriSettingsDetail.CONTEXT_SUMMARY_SETTINGS),
            keywords = "上下文 自动总结 窗口 阈值 规则 context summary token window",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.history_media",
            title = "历史媒体保留",
            path = "$kiyoriPath › ${resolveString(R.string.kiyori_ai_settings_context_summary)}",
            description = "设置历史图片与音视频在上下文中的保留轮数",
            target = detail(KiyoriSettingsDetail.CONTEXT_SUMMARY_SETTINGS, KiyoriSettingsAnchor.CONTEXT_HISTORY_MEDIA),
            keywords = "历史媒体 图片保留 媒体保留 轮数 retention image media",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.request_limit",
            title = resolveString(R.string.kiyori_request_limit_title),
            path = kiyoriPath,
            description = resolveString(R.string.kiyori_request_limit_note),
            target = detail(KiyoriSettingsDetail.KIYORI_AGENT_SETTINGS, KiyoriSettingsAnchor.KIYORI_REQUEST_LIMIT),
            keywords = "请求上限 请求次数 每轮 32 64 128 256 预算 chat request limit",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.prompts_roles",
            title = resolveString(R.string.kiyori_ai_settings_prompts_roles),
            path = personaPath,
            description = resolveString(R.string.kiyori_ai_settings_prompts_roles_desc),
            target = detail(KiyoriSettingsDetail.MODEL_PROMPTS_SETTINGS),
            keywords = "角色卡 提示词 人设 群组 标签 标签市场 人设卡 生成 prompt role character card persona tag market",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.user_profile",
            title = resolveString(R.string.kiyori_ai_settings_user_profile),
            path = personaPath,
            description = resolveString(R.string.kiyori_ai_settings_user_profile_desc),
            target = detail(KiyoriSettingsDetail.USER_PREFERENCES_SETTINGS),
            keywords = "用户资料 个人档案 个人文档 user.md 偏好 用户上下文 profile user preferences",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.global_user_name",
            title = resolveString(R.string.global_user_name),
            path = personaPath,
            description = "设置对话中使用的默认用户称呼与全局头像",
            target = detail(KiyoriSettingsDetail.AGENT_PERSONALIZATION, KiyoriSettingsAnchor.PERSONALIZATION_USER_NAME),
            keywords = "称呼 用户名 全局头像 全局显示 显示与行为 display name avatar",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.visual_answers",
            title = resolveString(R.string.visual_answers_title),
            path = personaPath,
            description = resolveString(R.string.visual_answers_desc),
            target = detail(KiyoriSettingsDetail.AGENT_PERSONALIZATION, KiyoriSettingsAnchor.PERSONALIZATION_VISUAL_ANSWERS),
            keywords = "可视化回答 图表 卡片 密度 全局显示 显示与行为 visual answers density",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.waifu_mode",
            title = resolveString(R.string.kiyori_ai_settings_reply_expression),
            path = personaPath,
            description = resolveString(R.string.kiyori_ai_settings_reply_expression_desc),
            target = detail(KiyoriSettingsDetail.WAIFU_MODE_SETTINGS),
            keywords = "拟人回复 回复与表情 分句 节奏 标点 表情 自拍 自定义表情 表情包 waifu selfie emoticon",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.avatar",
            title = resolveString(R.string.kiyori_ai_settings_avatar),
            path = personaPath,
            description = resolveString(R.string.kiyori_ai_settings_avatar_desc),
            target = detail(KiyoriSettingsDetail.AVATAR_SETTINGS),
            keywords = "虚拟形象 模型 3D Live2D 动作 情绪 预览 avatar model emotion animation",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.root_execution",
            title = resolveString(R.string.root_execution_mode_title),
            path = permPath,
            description = resolveString(R.string.root_execution_mode_description),
            target = detail(KiyoriSettingsDetail.TOOL_PERMISSION, KiyoriSettingsAnchor.PERMISSION_ROOT),
            keywords = "Root su KernelSU Magisk libsu exec 执行模式 自定义命令 custom su command 全局显示 显示与行为",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.virtual_display",
            title = resolveString(R.string.experimental_virtual_display),
            path = screenPath,
            description = resolveString(R.string.experimental_virtual_display_description),
            target = detail(KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS, KiyoriSettingsAnchor.SCREEN_CONTROL_VIRTUAL_DISPLAY),
            keywords = "虚拟屏幕 小窗 码率 状态指示器 彩虹边框 无障碍适配 Shizuku ADB 全局显示 显示与行为 virtual display bitrate",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.screenshot",
            title = resolveString(R.string.global_display_screenshot_settings),
            path = screenPath,
            description = "配置控屏识图截图格式（PNG / JPG）、质量与分辨率缩放",
            target = detail(KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS, KiyoriSettingsAnchor.SCREEN_CONTROL_SCREENSHOT),
            keywords = "截图 PNG JPG 压缩质量 分辨率缩放 screenshot quality scale 全局显示 显示与行为",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.subagent_limits",
            title = "委派深度与并发上限",
            path = "$capGroupPath › ${resolveString(R.string.agent_row_subagent)}",
            description = "配置子智能体递归深度、并发数量、权限与预算",
            target = detail(KiyoriSettingsDetail.SUBAGENT_SETTINGS, KiyoriSettingsAnchor.SUBAGENT_LIMITS),
            keywords = "子代理 并发 深度 递归 预算 白名单 subagent depth concurrent",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.memory_cloud",
            title = "云端嵌入与索引",
            path = memoryPath,
            description = "配置记忆库云端 Embedding 端点、模型与向量索引重建",
            target = detail(KiyoriSettingsDetail.MEMORY_SETTINGS, KiyoriSettingsAnchor.MEMORY_CLOUD_EMBEDDING),
            keywords = "云端嵌入 向量 索引 embedding vector rebuild",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.extension_params",
            title = "扩展运行参数",
            path = extPath,
            description = "调整 ToolPkg Hook 超时与访问网页等待时间",
            target = detail(KiyoriSettingsDetail.EXTENSIONS_PACKAGES, KiyoriSettingsAnchor.EXTENSION_RUN_PARAMS),
            keywords = "Hook 超时 网页等待 ToolPkg visitWebWait toolpkg_hook_timeout 全局显示 显示与行为",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.terminal_setup",
            title = "Ubuntu 安装与工具链",
            path = termPath,
            description = "安装与管理 Ubuntu 环境、Python、Node.js 与开发工具链",
            target = detail(KiyoriSettingsDetail.TERMINAL_SETUP),
            keywords = "Ubuntu 安装 rootfs 工具链 Python Node setup linux",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.terminal_ssh_mirrors",
            title = "SSH、FTP 与镜像源",
            path = termPath,
            description = "在终端与环境中管理软件源镜像、SSH、FTP、虚拟键盘与缓存",
            target = detail(KiyoriSettingsDetail.TERMINAL_SETTINGS),
            keywords = "SSH FTP 镜像源 APT PIP NPM Rust 虚拟键盘 chroot 缓存",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.env_search_keys",
            title = "搜索服务与扩展凭据",
            path = envPath,
            description = "在环境变量中管理 OpenAI / DeepSeek 搜索 Key、和风天气与远程电脑配置",
            target = detail(KiyoriSettingsDetail.ENV_VARIABLES_SETTINGS, KiyoriSettingsAnchor.ENV_SEARCH_GROUP),
            keywords = "搜索 Key OpenAI DeepSeek 和风天气 QWEATHER 远程电脑 WINDOWS_AGENT env",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.theme_schemes",
            title = resolveString(R.string.ki_theme_tab_schemes),
            path = stylePath,
            description = "浏览、应用、导入导出便携对话主题方案",
            target = detail(KiyoriSettingsDetail.CHAT_STYLE_SETTINGS, KiyoriSettingsAnchor.STYLE_SCHEMES),
            keywords = "方案库 主题方案 预设 导入 导出 scheme preset",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.tool_collapse",
            title = resolveString(R.string.tool_collapse_mode_title),
            path = stylePath,
            description = resolveString(R.string.tool_collapse_mode_desc),
            target = detail(KiyoriSettingsDetail.CHAT_STYLE_SETTINGS, KiyoriSettingsAnchor.STYLE_TOOL_COLLAPSE),
            keywords = "折叠工具 工具折叠 工具调用过程 只读 全部 全局显示 显示与行为 tool collapse",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.chat_input_style",
            title = resolveString(R.string.input_style_title),
            path = chromePath,
            description = resolveString(R.string.input_style_desc),
            target = detail(KiyoriSettingsDetail.CHAT_CHROME_SETTINGS, KiyoriSettingsAnchor.CHROME_INPUT),
            keywords = "输入框 悬浮 透明 玻璃 input bar floating glass",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.chat_topbar_style",
            title = resolveString(R.string.theme_chat_header_transparent),
            path = chromePath,
            description = resolveString(R.string.theme_chat_header_transparent_desc),
            target = detail(KiyoriSettingsDetail.CHAT_CHROME_SETTINGS, KiyoriSettingsAnchor.CHROME_TOPBAR),
            keywords = "顶栏 透明 叠加 图标颜色 top bar header overlay",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.notify_sound",
            title = resolveString(R.string.enable_reply_notification_sound),
            path = notifyPath,
            description = resolveString(R.string.enable_reply_notification_sound_description),
            target = detail(KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS, KiyoriSettingsAnchor.NOTIFY_SOUND),
            keywords = "通知声音 回复通知 提醒 震动 振动 全局显示 显示与行为 notification sound vibration",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.keep_alive",
            title = resolveString(R.string.enable_background_keep_alive),
            path = notifyPath,
            description = resolveString(R.string.enable_background_keep_alive_description),
            target = detail(KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS, KiyoriSettingsAnchor.NOTIFY_KEEP_ALIVE),
            keywords = "后台保活 前台服务 常驻 全局显示 显示与行为 keep alive background service",
        ),
    )
    add(
        KiyoriSettingsSearchEntry(
            id = "ai.field.hide_recents",
            title = resolveString(R.string.hide_runtime_task_view),
            path = notifyPath,
            description = resolveString(R.string.hide_runtime_task_view_description),
            target = detail(KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS, KiyoriSettingsAnchor.NOTIFY_HIDE_RECENT),
            keywords = "最近任务 隐藏任务卡片 忙碌 全局显示 显示与行为 hide recents task view",
        ),
    )
}

/** 直接返回匹配的静态搜索条目，彻底避免字段级命中通过首页表反查崩溃。 */
internal fun assistantSearchResults(
    catalog: List<KiyoriSettingsSearchEntry>,
    query: String,
): List<KiyoriSettingsSearchEntry> = searchKiyoriSettings(catalog, query)

/** 仅投影现有设置目录；结果进入原页面，搜索不读取或改写设置值。 */
internal fun buildKiyoriSettingsSearchCatalog(resolveString: (Int) -> String): List<KiyoriSettingsSearchEntry> = buildList {
    val settingsRoot = resolveString(R.string.settings_title)
    val toolboxRoot = resolveString(R.string.toolbox)
    fun page(route: KiyoriSettingsRoute) = KiyoriSettingsSearchTarget.Page(route)
    fun detail(destination: KiyoriSettingsDetail, anchor: KiyoriSettingsAnchor? = null) =
        KiyoriSettingsSearchTarget.Detail(destination, anchor)
    fun addEntry(id: String, title: String, path: String, description: String, target: KiyoriSettingsSearchTarget, keywords: String = "") {
        add(KiyoriSettingsSearchEntry(id, title, path, description, target, keywords))
    }
    // 严格由唯一事实源 kiyoriSettingsHomeSections 驱动首页与系统设置索引，不再遍历第二套重复目录。
    kiyoriSettingsHomeSections.forEach { section ->
        val sectionPath = if (section.title.isNotBlank()) "$settingsRoot › ${section.title}" else settingsRoot
        section.entries.forEach { entry ->
            val title = entry.titleRes?.let(resolveString) ?: entry.title
            when (entry.action) {
                KiyoriSettingsHomeAction.NONE -> Unit
                KiyoriSettingsHomeAction.OPEN_ACCOUNT_CONNECTIONS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理 Kiyori 账号、模型服务商与第三方平台连接",
                    detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS),
                    "账号 我的账号 登录 授权 account",
                )
                KiyoriSettingsHomeAction.OPEN_AI_ASSISTANT -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理智能体引擎、模型配置、角色提示词与交互能力",
                    detail(KiyoriSettingsDetail.SETTINGS),
                    "AI 助手 智能体 智能体设置 agent assistant",
                )
                KiyoriSettingsHomeAction.OPEN_VOICE_CENTER -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "统一管理语音识别、语音合成、语音唤醒、朗读与听书及语音工作台",
                    page(KiyoriSettingsRoute.VOICE_CENTER),
                    "语音 语音设置 语音服务 识别 合成 唤醒 朗读 听书 听写 语音转文字 文字转语音 STT ASR TTS voice speech",
                )
                KiyoriSettingsHomeAction.OPEN_READING_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "打开内置阅读器书架、排版、书源与听书设置",
                    KiyoriSettingsSearchTarget.Tool(ToolSettingsDestination.READER),
                    "阅读 阅读设置 书架 书源 听书 reader reading",
                )
                KiyoriSettingsHomeAction.OPEN_BROWSER_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理浏览器主页、脚本扩展、广告拦截与网站数据",
                    page(KiyoriSettingsRoute.BROWSER),
                    "网页浏览器 浏览器 上网 广告拦截 browser",
                )
                KiyoriSettingsHomeAction.OPEN_FILE_MANAGER_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理文件浏览、默认打开方式与存储目录",
                    page(KiyoriSettingsRoute.FILE_MANAGER),
                    "文件管理器 文件管理 存储 files",
                )
                KiyoriSettingsHomeAction.OPEN_DOWNLOAD_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理下载目录、并发与网络策略",
                    page(KiyoriSettingsRoute.DOWNLOAD),
                    "下载管理 文件下载器 下载 download",
                )
                KiyoriSettingsHomeAction.OPEN_MUSIC_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理音乐播放、音质、歌词与封面匹配",
                    page(KiyoriSettingsRoute.MUSIC),
                    "音乐播放器 音乐 音频 歌单 歌词 music",
                )
                KiyoriSettingsHomeAction.OPEN_PLAYER_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理视频解码、渲染引擎、字幕、弹幕与播放体验",
                    page(KiyoriSettingsRoute.PLAYER),
                    "视频播放器 视频播放 播放器 播放诊断 player video",
                )
                KiyoriSettingsHomeAction.OPEN_MINI_APP_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理工具箱布局、分组、收藏与快捷入口",
                    page(KiyoriSettingsRoute.MINI_APPS),
                    "工具箱 小工具 快捷入口 toolbox",
                )
                KiyoriSettingsHomeAction.OPEN_APPEARANCE_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "自定义全局主题模式、强调色、材质、主题包与语言",
                    detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS),
                    "外观 主题 界面定制 主题包 appearance",
                )
                KiyoriSettingsHomeAction.OPEN_STORAGE_PATHS -> addEntry(
                    "system.storage_cleanup",
                    title,
                    sectionPath,
                    "查看存储路径、工作区、下载目录与产物占用并管理清理",
                    page(KiyoriSettingsRoute.STORAGE_PATHS),
                    "存储与清理 存储 清理 缓存 磁盘 空间 目录 产物 更多功能 storage cleanup cache paths",
                )
                KiyoriSettingsHomeAction.OPEN_DATA_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "备份与恢复对话、偏好与配置数据",
                    detail(KiyoriSettingsDetail.DATA_MANAGEMENT_SETTINGS),
                    "数据备份 备份与恢复 聊天记录 backup",
                )
                KiyoriSettingsHomeAction.OPEN_PERMISSIONS -> addEntry(
                    "more.${KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS}",
                    title,
                    sectionPath,
                    "查看并授权应用权限、系统访问及无障碍 / Shizuku / Root 等高级设备能力",
                    page(KiyoriSettingsRoute.PERMISSIONS),
                    "权限 权限管理 系统权限 无障碍 Shizuku 通知 存储 更多功能 permissions",
                )
                KiyoriSettingsHomeAction.OPEN_NETWORK_PROXY -> addEntry(
                    "more.${KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY}",
                    title,
                    sectionPath,
                    "管理应用内 Mihomo 订阅、节点测速、策略组与模块分流规则",
                    page(KiyoriSettingsRoute.NETWORK_PROXY),
                    "代理 Mihomo 节点 订阅 分流 更多功能 proxy vpn",
                )
                KiyoriSettingsHomeAction.OPEN_LOG_CONSOLE -> addEntry(
                    "more.${KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE}",
                    title,
                    sectionPath,
                    "统一查看、筛选与导出应用、扩展、阅读、阅读崩溃与图片生成日志，并直达当前会话诊断",
                    page(KiyoriSettingsRoute.LOG_CONSOLE),
                    "日志 日志控制台 诊断 诊断与日志 崩溃 阅读崩溃 图片生成 图片生成日志 播放诊断 网页调试 排查 导出 更多功能 diagnostics logs console crash",
                )
                KiyoriSettingsHomeAction.OPEN_ONBOARDING_REVIEW -> addEntry(
                    "more.${KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW}",
                    title,
                    sectionPath,
                    "随时回顾核心入口与功能分布，保留已有数据与授权",
                    page(KiyoriSettingsRoute.ONBOARDING_REVIEW),
                    "重新查看首次引导 引导 首次引导 使用引导 新手 更多功能 onboarding",
                )
                KiyoriSettingsHomeAction.OPEN_ABOUT_KIYORI -> addEntry(
                    "system.about",
                    title,
                    sectionPath,
                    "查看版本信息、开源许可、用户协议与隐私政策",
                    page(KiyoriSettingsRoute.ABOUT),
                    "关于 关于 Kiyori 版本 许可 协议 隐私政策 开源 更多功能 about version license legal",
                )
                KiyoriSettingsHomeAction.OPEN_AD_BLOCK_SETTINGS -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "管理广告过滤规则与订阅",
                    page(KiyoriSettingsRoute.AD_BLOCK_OVERVIEW),
                    "广告拦截 广告拦截器 adblock",
                )
                KiyoriSettingsHomeAction.OPEN_MORE_FEATURES -> addEntry(
                    "home.${entry.action}",
                    title,
                    sectionPath,
                    "打开更多系统设置",
                    page(KiyoriSettingsRoute.MORE_FEATURES),
                    "更多功能 more features",
                )
            }
        }
    }
    // 语音中心子入口索引（不与既有 STT / TTS / 唤醒详情 ID 冲突）
    val voiceRootPath = "$settingsRoot › $KIYORI_VOICE_CENTER_PAGE_TITLE"
    addEntry(
        "voice.read_aloud",
        "朗读与听书",
        "$voiceRootPath › 对话与阅读",
        "配置阅读器音色池、多角色识别与背景音乐",
        page(KiyoriSettingsRoute.VOICE_CENTER),
        "朗读 听书 有声书 音色池 多角色 背景音乐 read aloud audiobook",
    )
    addEntry(
        "voice.stt_workbench",
        "语音转文字",
        "$voiceRootPath › 语音工具",
        "从语音中心打开本地与在线语音实时听写与转录工作台",
        page(KiyoriSettingsRoute.VOICE_CENTER),
        "语音转文字 听写 转录 STT ASR dictation",
    )
    addEntry(
        "voice.tts_workbench",
        "文字转语音",
        "$voiceRootPath › 语音工具",
        "从语音中心打开文本与文件语音合成导出工作台",
        page(KiyoriSettingsRoute.VOICE_CENTER),
        "文字转语音 文本转语音 合成 试听 朗读 TTS",
    )
    addAll(assistantSettingsCatalog(resolveString))
    kiyoriToolboxSpeechSettings.forEach { entry ->
        addEntry("toolbox.${entry.detail}", resolveString(entry.titleRes), "$settingsRoot › ${resolveString(R.string.ks_speech)}",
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
    // 全局「界面定制」完整索引（主题模式、强调色、表面材质、主题包、界面细节、动效与语言）
    val appearanceRoot = "$settingsRoot › ${resolveString(R.string.kiyori_appearance_settings_title)}"
    val themePath = "$appearanceRoot › ${resolveString(R.string.appearance_group_theme)}"
    val surfaceShapePath = themePath
    val themePackPath = themePath
    val textLangPath = "$appearanceRoot › ${resolveString(R.string.appearance_group_text_lang)}"
    val displayMotionPath = "$appearanceRoot › ${resolveString(R.string.appearance_group_display_motion)}"
    val interfaceDetailPath = displayMotionPath
    val relatedAppearancePath = "$appearanceRoot › ${resolveString(R.string.appearance_group_related)}"

    addEntry(
        "appearance.theme_mode",
        "主题模式",
        themePath,
        "切换跟随系统、浅色模式与深色模式",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "深色 浅色 跟随系统 暗黑 夜间 日间 theme mode dark light system",
    )
    addEntry(
        "appearance.accent_presets",
        "强调色预设",
        themePath,
        "在雾蓝、黛青、暮紫、松石、琥珀与石墨等预设强调色之间切换",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "强调色 配色 预设 雾蓝 黛青 暮紫 松石 琥珀 石墨 accent preset color",
    )
    addEntry(
        "appearance.custom_hue",
        "自定义色相",
        themePath,
        "通过色相滑块自定义全局强调色并实时保持对比度可读性",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "自定义色相 自定义颜色 取色器 色相 强调色 custom hue color picker oklch",
    )
    addEntry(
        "appearance.wallpaper_color",
        "壁纸取色",
        themePath,
        "从系统壁纸动态提取主色调并应用至全软件界面",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "壁纸取色 动态取色 莫奈 Material You wallpaper color dynamic monet",
    )
    addEntry(
        "appearance.surface_material",
        "表面材质",
        surfaceShapePath,
        "在晨雾玻璃、宣纸、扁平、描边与浮雕表面材质之间切换",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "表面材质 晨雾玻璃 宣纸 扁平 描边 浮雕 surface material glass paper flat outlined elevated",
    )
    addEntry(
        "appearance.corner_scale",
        "圆角比例",
        surfaceShapePath,
        "全局调整卡片、输入框与控件的圆角曲率比例",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME),
        "圆角比例 卡片圆角 方正 柔和 形状 corner scale radius shape",
    )
    addEntry(
        "appearance.theme_packs",
        "主题包",
        themePackPath,
        "浏览并预览内置及自定义主题包（纸墨书卷、竹韵青瓷、极夜终端、落樱手账等）",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS),
        "主题包 皮肤 纸墨书卷 竹韵青瓷 极夜终端 落樱手账 琥珀咖啡馆 theme pack showcase",
    )
    addEntry(
        "appearance.theme_pack_import_edit",
        "导入与编辑主题包",
        themePackPath,
        "导入、导出、分享或可视化编辑声明式主题包配置",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS),
        "导入主题包 导出主题包 编辑主题包 JSON 分享 import export edit theme pack",
    )
    addEntry(
        "appearance.feature_icon_style",
        "功能图标风格",
        interfaceDetailPath,
        "切换全局功能图标样式（柔和着色、单色、线性或鲜明填充）",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_ICON_STYLE),
        "功能图标风格 图标样式 柔和着色 单色 线性 鲜明填充 feature icon style monochrome outlined",
    )
    addEntry(
        "appearance.table_tint",
        "表格底色风格",
        interfaceDetailPath,
        "设置 Markdown 与内容表格的着色方式（跟随主题、柔和填充或无底色）",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT),
        "表格底色 表格风格 着色 填充 无底色 table tint markdown",
    )
    addEntry(
        "appearance.compact_density",
        "紧凑信息密度",
        interfaceDetailPath,
        "在列表与详情卡片中采用更紧凑的垂直间距以呈现更多信息",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_COMPACT_DENSITY),
        "紧凑密度 信息密度 列表间距 行高 compact density spacing",
    )
    addEntry(
        "appearance.dynamic_media_accent",
        "媒体封面动态取色",
        interfaceDetailPath,
        "控制音乐与媒体播放器的封面动态取色策略（柔和氛围、跟随全局或关闭）",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_INTERFACE),
        "媒体封面 动态取色 音乐封面 氛围取色 dynamic media accent cover",
    )
    addEntry(
        "appearance.${KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT}",
        resolveString(R.string.appearance_row_global_font),
        textLangPath,
        resolveString(R.string.appearance_row_global_font_desc),
        detail(KiyoriSettingsDetail.GLOBAL_FONT_SETTINGS),
        "字体 全局字体 字号 缩放 font scale custom font",
    )
    addEntry(
        "appearance.${KiyoriAppearanceSettingsAction.OPEN_LANGUAGE}",
        resolveString(R.string.kiyori_appearance_settings_language_title),
        textLangPath,
        resolveString(R.string.kiyori_appearance_settings_language_desc),
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_LANGUAGE),
        "语言 应用语言 跟随系统 中文 English language follow system locale",
    )
    addEntry(
        "appearance.${KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE}",
        resolveString(R.string.appearance_row_chat_appearance_link),
        relatedAppearancePath,
        resolveString(R.string.appearance_row_chat_appearance_link_desc),
        detail(KiyoriSettingsDetail.SETTINGS, KiyoriSettingsAnchor.AGENT_APPEARANCE_GROUP),
        "对话外观 气泡 背景 输入框 排版 chat appearance",
    )
    addEntry(
        "appearance.reading_settings_bridge",
        "阅读排版与外观",
        relatedAppearancePath,
        "前往阅读器调整书籍正文排版、背景主题、翻页与字距行高",
        KiyoriSettingsSearchTarget.Tool(ToolSettingsDestination.READER),
        "阅读设置 阅读排版 书籍主题 正文字体 翻页 reading settings reader appearance bridge",
    )
    addEntry(
        "appearance.reduce_transparency",
        "降低透明度",
        displayMotionPath,
        "提高玻璃卡片与弹层不透明度以增强文本对比度与可读性",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_INTERFACE),
        "降低透明度 不透明 磨砂 高对比 无障碍 reduce transparency accessibility",
    )
    addEntry(
        "appearance.reduce_motion",
        "减弱动效",
        displayMotionPath,
        "简化页面切换、按压缩放与聚焦高亮动画以减少视觉干扰",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_INTERFACE),
        "减弱动效 减少动画 无障碍 省电 reduce motion animation accessibility",
    )
    addEntry(
        "appearance.haptics",
        "触觉反馈",
        displayMotionPath,
        "开关按键、开关切换与长按菜单的震动触感反馈",
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_HAPTICS),
        "触觉反馈 震动 振动 触感 点击反馈 haptics vibration tactile",
    )
    addEntry(
        "display.status_bar",
        resolveString(R.string.theme_statusbar_hidden),
        displayMotionPath,
        resolveString(R.string.theme_statusbar_hidden_desc),
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_INTERFACE),
        "状态栏 隐藏状态栏 全屏 statusbar",
    )
    addEntry(
        "display.nav_animation",
        resolveString(R.string.enable_navigation_animation),
        displayMotionPath,
        resolveString(R.string.enable_navigation_animation_description),
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS, KiyoriSettingsAnchor.APPEARANCE_INTERFACE),
        "页面切换动画 动效 导航动画 animation motion",
    )
    addEntry(
        "display.fps",
        resolveString(R.string.show_fps_counter),
        displayMotionPath,
        resolveString(R.string.show_fps_counter_description),
        detail(KiyoriSettingsDetail.APPEARANCE_SETTINGS),
        "帧率 浮标 FPS 全局显示 显示与行为 fps counter",
    )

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
            KiyoriBrowserSettingsAction.OPEN_AD_BLOCK -> KiyoriSettingsRoute.AD_BLOCK_OVERVIEW
            else -> KiyoriSettingsRoute.BROWSER
        }
        val extraKeywords = if (entry.action == KiyoriBrowserSettingsAction.OPEN_AD_BLOCK) {
            "广告拦截 广告拦截器 规则 过滤 屏蔽 白名单 订阅 adblock"
        } else {
            "浏览器 网页浏览器"
        }
        addEntry("browser.${entry.action}", entry.title, "$settingsRoot › 浏览器 › ${group.title}", entry.description, page(route), extraKeywords)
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
    // 法律与开源子入口保留在关于之下；权限、存储、代理、日志与引导已由唯一首页分区直接产出，避免重复索引。
    kiyoriMoreFeaturesSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val (route, extraKeywords) = when (entry.action) {
            KiyoriMoreFeaturesSettingsAction.OPEN_OPEN_SOURCE ->
                KiyoriSettingsRoute.OPEN_SOURCE_LICENSES to "开源 许可证 协议 更多功能 licenses open source"
            KiyoriMoreFeaturesSettingsAction.OPEN_USER_AGREEMENT ->
                KiyoriSettingsRoute.USER_AGREEMENT to "用户协议 服务条款 法律 更多功能 agreement terms"
            KiyoriMoreFeaturesSettingsAction.OPEN_PRIVACY_POLICY ->
                KiyoriSettingsRoute.PRIVACY_POLICY to "隐私 隐私政策 数据保护 更多功能 privacy policy"
            KiyoriMoreFeaturesSettingsAction.OPEN_PERMISSIONS,
            KiyoriMoreFeaturesSettingsAction.OPEN_STORAGE_PATHS,
            KiyoriMoreFeaturesSettingsAction.OPEN_ONBOARDING_REVIEW,
            KiyoriMoreFeaturesSettingsAction.OPEN_NETWORK_PROXY,
            KiyoriMoreFeaturesSettingsAction.OPEN_LOG_CONSOLE,
            -> return@forEach
        }
        addEntry("more.${entry.action}", entry.title, "$settingsRoot › 帮助与关于 › 关于 Kiyori", entry.description, page(route), extraKeywords)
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
        "account.codex",
        resolveString(R.string.kiyori_account_service_codex),
        accountRoot,
        resolveString(R.string.kiyori_account_service_codex_desc),
        detail(KiyoriSettingsDetail.CODEX_ACCOUNTS),
        "OpenAI Codex 官方登录 设备码 多账号 工作区 切换 额度",
    )
    addEntry(
        "account.antigravity",
        "Antigravity",
        accountRoot,
        "通过官方运行时登录 Google 账号并检查连接",
        detail(KiyoriSettingsDetail.ANTIGRAVITY_ACCOUNT),
        "Google 登录 Antigravity agy ACP 代理 运行时 自检",
    )
    addEntry(
        "account.deepseek",
        resolveString(R.string.kiyori_account_service_deepseek_harness),
        accountRoot,
        resolveString(R.string.kiyori_account_service_deepseek_desc),
        detail(KiyoriSettingsDetail.DEEPSEEK_ACCOUNT_DETAIL),
        "DeepSeek DSH Host 账号 余额 API 密钥",
    )
    addEntry(
        "account.doubao",
        resolveString(R.string.kiyori_account_service_doubao),
        accountRoot,
        resolveString(R.string.kiyori_account_service_doubao_desc),
        detail(KiyoriSettingsDetail.DOUBAO_ACCOUNT_DETAIL),
        "语音 豆包 Doubao",
    )
    addEntry(
        "account.github",
        resolveString(R.string.kiyori_account_service_github),
        accountRoot,
        resolveString(R.string.kiyori_account_service_github_desc),
        detail(KiyoriSettingsDetail.GITHUB_ACCOUNT_DETAIL),
        "GitHub 扩展市场 发布 OAuth",
    )
    addEntry(
        "account.bilibili",
        resolveString(R.string.kiyori_account_service_bilibili),
        accountRoot,
        resolveString(R.string.kiyori_account_service_bilibili_desc),
        detail(KiyoriSettingsDetail.BILIBILI_ACCOUNT_DETAIL),
        "B站 Bilibili 扫码 Cookie 多账号",
    )
    addEntry(
        "account.bangumi",
        resolveString(R.string.kiyori_account_service_bangumi),
        accountRoot,
        resolveString(R.string.kiyori_account_service_bangumi_desc),
        detail(KiyoriSettingsDetail.BANGUMI_ACCOUNT_DETAIL),
        "bgm 追番 令牌 Bangumi 番剧",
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
    ).forEach { (route, title) -> addEntry("adblock.$route", title, "$settingsRoot › 浏览器 › 广告拦截", "管理广告过滤$title", page(route), "广告拦截 广告拦截器 adblock") }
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
