package com.kiyori.app.ai.shell

import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import java.util.Locale

internal sealed interface KiyoriSettingsSearchTarget {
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

/** 仅投影现有设置目录；结果进入原页面，搜索不读取或改写设置值。 */
internal fun buildKiyoriSettingsSearchCatalog(resolveString: (Int) -> String): List<KiyoriSettingsSearchEntry> = buildList {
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
        if (target != null) addEntry("home.${entry.action}", entry.title, "设置", "打开${entry.title}设置", target)
    }
    kiyoriAiAssistantSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val screen = when (entry.action) {
            KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG -> KiyoriSettingsDetail.MODEL_CONFIG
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
        addEntry("ai.${entry.action}", resolveString(entry.titleRes), "设置 › AI 助手 › ${resolveString(group.titleRes)}",
            resolveString(entry.descriptionRes), detail(screen), when (entry.action) {
                KiyoriAiAssistantSettingsAction.OPEN_MODEL_CONFIG -> "API Key APIKEY 密钥 接口 模型 地址 token"
                else -> ""
            })
    } }
    kiyoriToolboxSpeechSettings.forEach { entry ->
        addEntry("toolbox.${entry.detail}", resolveString(entry.titleRes), "设置 › 工具箱 › 语音转换",
            resolveString(entry.descriptionRes), detail(entry.detail), entry.keywords)
    }
    listOf("工具箱布局", "常用工具", "AI 抽屉快捷工具", "管理分组", "恢复工具颜色", "恢复默认分组与排序").forEachIndexed { index, title ->
        addEntry("toolbox.layout.$index", title, "设置 › 工具箱", "管理工具箱布局、快捷入口与外观", page(KiyoriSettingsRoute.MINI_APPS), "胶囊 列表 排序 配色 抽屉")
    }
    addEntry("toolbox.anima.models", "图片生成模型管理", "设置 › 工具箱 › 本地生图",
        "下载源、模型安装与删除、档位适配状态", page(KiyoriSettingsRoute.ANIMA_MODELS), "Anima Nightmare NPU 天玑 9400 Harem 生图 量化 模型库 图片生成")
    addEntry("toolbox.reading.settings", "阅读设置与书源管理", "设置 › 工具箱 › 影音与阅读",
        "阅读排版、翻页、缓存代理、AI 翻译与书源管理", page(KiyoriSettingsRoute.MINI_APPS), "Legado 小说 漫画 书架 听书")
    kiyoriAppearanceSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val screen = when (entry.action) {
            KiyoriAppearanceSettingsAction.OPEN_LANGUAGE -> KiyoriSettingsDetail.LANGUAGE_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_THEME -> KiyoriSettingsDetail.THEME_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_GLOBAL_DISPLAY -> KiyoriSettingsDetail.GLOBAL_DISPLAY_SETTINGS
            KiyoriAppearanceSettingsAction.OPEN_LAYOUT_ADJUSTMENT -> KiyoriSettingsDetail.LAYOUT_ADJUSTMENT_SETTINGS
        }
        addEntry("appearance.${entry.action}", entry.title, "设置 › 界面定制 › ${group.title}", entry.description,
            detail(screen), if (entry.action == KiyoriAppearanceSettingsAction.OPEN_THEME) "深色 浅色 字体 壁纸 背景 颜色" else "")
    } }
    kiyoriDataSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val screen = when (entry.action) {
            KiyoriDataSettingsAction.OPEN_BACKUP -> KiyoriSettingsDetail.CHAT_BACKUP_SETTINGS
            KiyoriDataSettingsAction.OPEN_CHAT_HISTORY -> KiyoriSettingsDetail.CHAT_HISTORY_SETTINGS
        }
        addEntry("data.${entry.action}", entry.title, "设置 › 数据备份 › ${group.title}", entry.description, detail(screen))
    } }
    kiyoriBrowserSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        val route = when (entry.action) {
            KiyoriBrowserSettingsAction.OPEN_HOME_CUSTOMIZATION -> KiyoriSettingsRoute.BROWSER_HOME_CUSTOMIZATION
            KiyoriBrowserSettingsAction.OPEN_PLUGIN_PERMISSIONS -> KiyoriSettingsRoute.BROWSER_PLUGIN_PERMISSIONS
            KiyoriBrowserSettingsAction.OPEN_WEB_TEXT_SIZE -> KiyoriSettingsRoute.BROWSER_TEXT_SIZE
            KiyoriBrowserSettingsAction.OPEN_PASSWORD_MANAGER -> KiyoriSettingsRoute.BROWSER_PASSWORD_MANAGER
            else -> KiyoriSettingsRoute.BROWSER
        }
        addEntry("browser.${entry.action}", entry.title, "设置 › 网页浏览器 › ${group.title}", entry.description, page(route))
    } }
    kiyoriDownloadSettingsGroups.forEach { group -> group.entries.forEach { entry ->
        addEntry("download.${entry.action}", entry.title, "设置 › 下载管理 › ${group.title}", entry.description, page(KiyoriSettingsRoute.DOWNLOAD))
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
        addEntry("player.${entry.action}", entry.title, "设置 › 视频播放器 › ${group.title}", entry.description, page(KiyoriSettingsRoute.PLAYER), keywords)
    } }
    listOf(
        Triple("subtitle", KIYORI_PLAYER_DETAIL_SUBTITLE, "大小 颜色 描边 字体 ASS 语言优先"),
        Triple("audio", KIYORI_PLAYER_DETAIL_AUDIO, "声道 响度均衡 音量增强"),
        Triple("danmaku", KIYORI_PLAYER_DETAIL_DANMAKU, "弹幕 屏蔽 弹弹Play B站 透明度 字号"),
        Triple("controls", KIYORI_PLAYER_DETAIL_CONTROLS, "时钟 电量 网速 自动隐藏 片头 片尾 进度线"),
    ).forEach { (id, title, keywords) ->
        addEntry("player.experience.$id", title, "设置 › 视频播放器 › 播放体验", "打开播放器$title", page(KiyoriSettingsRoute.PLAYER), keywords)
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
        addEntry("more.${entry.action}", entry.title, "设置 › 更多功能 › ${group.title}", entry.description, page(route))
    } }
    FileSettingsPanel.entries.forEach { panel ->
        addEntry("files.$panel", panel.title, "设置 › 文件管理器", "打开文件管理器设置", page(KiyoriSettingsRoute.FILE_MANAGER))
    }
    addEntry("files.open", "按格式设置默认打开方式", "设置 › 文件管理器", "文件格式、默认应用与每次询问", page(KiyoriSettingsRoute.FILE_MANAGER))
    addEntry("account.kiyori", "Kiyori 账号", "设置 › 我的账号", "登录、注册、找回账号、设备会话与本机授权", detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS), "密码 邮箱 换绑邮箱 UID 卡密 激活 设备 换绑 重命名 撤销 会话 下线 安全动态 昵称 网页账号中心")
    addEntry("account.doubao", "豆包账号", "设置 › 我的账号", "登录豆包以使用语音服务", detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS), "语音 豆包 Doubao")
    addEntry("account.bilibili", "哔哩哔哩账号", "设置 › 我的账号", "登录、Cookie 与浏览器导入", detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS), "B站 Bilibili")
    addEntry("account.github", "GitHub 账号", "设置 › 我的账号", "连接或退出 GitHub", detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS))
    addEntry("account.bangumi", "Bangumi 账号", "设置 › 我的账号", "Access Token、Cookie 与浏览器登录；与番剧共用账号", detail(KiyoriSettingsDetail.ACCOUNT_CONNECTIONS_SETTINGS), "bgm 追番 令牌")
    listOf("自动匹配在线歌曲", "资料匹配平台", "播放音质", "播放模式", "音量", "播放速度", "封面旋转", "显示歌词翻译",
        "歌词对齐方式", "允许通过拖拽歌词调整播放进度", "保持屏幕常亮", "歌词字号", "歌词时间偏移", "点击歌曲播放整个列表",
        "显示歌曲封面", "显示歌曲来源", "显示专辑名称", "显示歌曲时长", "显示搜索历史", "清空搜索历史", "清空播放历史")
        .forEachIndexed { index, title -> addEntry("music.$index", title, "设置 › 音乐播放器", "打开音乐播放器设置", page(KiyoriSettingsRoute.MUSIC)) }
    listOf(
        KiyoriSettingsRoute.AD_BLOCK_URL_RULES to "网址规则",
        KiyoriSettingsRoute.AD_BLOCK_ELEMENT_RULES to "元素规则",
        KiyoriSettingsRoute.AD_BLOCK_ALLOW_LIST to "白名单",
        KiyoriSettingsRoute.AD_BLOCK_SUBSCRIPTIONS to "订阅管理",
    ).forEach { (route, title) -> addEntry("adblock.$route", title, "设置 › 广告拦截器", "管理广告过滤$title", page(route)) }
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
