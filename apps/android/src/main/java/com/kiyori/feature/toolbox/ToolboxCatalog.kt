package com.kiyori.feature.toolbox

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.data.preferences.defaultToolboxGroups
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import java.util.Locale

internal const val DOCUMENT_TOOL_ID = "kiyori.document_workbench"
internal const val MUSIC_TOOL_ID = "kiyori.music"
internal const val READING_TOOL_ID = "kiyori.reading"
internal const val WEATHER_TOOL_ID = "kiyori.weather"
internal const val TOOLBOX_FAVORITES_GROUP = "favorites"

internal enum class ToolboxCategory {
    CONTENT, TEXT, IMAGE, AI, DEVELOPMENT, DEVICE, EXTENSION;
    val title: String get() = defaultToolboxGroups.first { it.id == name }.title
}

private val toolboxWordSeparator = Regex("\\s+")

internal data class ToolboxItem(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val category: ToolboxCategory,
    val entry: NavigationEntrySpec? = null,
    val keywords: String = "",
) {
    fun matches(query: String): Boolean = query.trim().split(toolboxWordSeparator).all { word ->
        title.contains(word, ignoreCase = true) || description.contains(word, ignoreCase = true) ||
            keywords.contains(word, ignoreCase = true) || entry?.title?.contains(word, ignoreCase = true) == true
    }
}

private data class ToolPresentation(
    val title: String?,
    val category: ToolboxCategory,
    val keywords: String = "",
    val description: String? = null,
    val icon: ImageVector? = null,
    val titleEn: String? = null,
    val descriptionEn: String? = null,
)

private val pluginPresentations = mapOf(
    "linux_ssh" to ToolPresentation(
        title = "SSH 连接",
        category = ToolboxCategory.DEVICE,
        keywords = "Linux SSH 远程 tmux terminal remote",
        description = "管理 SSH 连接与远程终端会话",
        icon = Icons.Outlined.Dns,
        titleEn = "SSH Terminal",
        descriptionEn = "Manage remote Linux SSH connections and terminal sessions",
    ),
    "windows_control" to ToolPresentation(
        title = "连接电脑",
        category = ToolboxCategory.DEVICE,
        keywords = "Windows PC Agent remote desktop",
        description = "连接 Windows、检查状态与管理授权",
        icon = Icons.Outlined.Computer,
        titleEn = "Windows Remote",
        descriptionEn = "Connect to Windows PC Agent, check status, and manage authorization",
    ),
    "remote_kiyori" to ToolPresentation(
        title = "连接 Kiyori",
        category = ToolboxCategory.DEVICE,
        keywords = "远程 Android 手机 remote kiyori",
        description = "连接另一台运行 Kiyori 的设备",
        icon = Icons.Outlined.Devices,
        titleEn = "Remote Kiyori",
        descriptionEn = "Connect to another Android device running Kiyori",
    ),
    "message_insert" to ToolPresentation(
        title = "对话上下文",
        category = ToolboxCategory.AI,
        keywords = "额外信息注入 时间 天气 通知 记忆 context injection",
        description = "选择在对话中提供的设备信息与记忆",
        icon = Icons.Outlined.Tune,
        titleEn = "Context Injection",
        descriptionEn = "Choose live device info and context snippets injected into chat",
    ),
    "qqbot" to ToolPresentation(
        title = "QQ 机器人",
        category = ToolboxCategory.AI,
        keywords = "QQ Bot 自动回复 onebot",
        description = "管理机器人连接、监听与自动回复",
        icon = Icons.Outlined.Forum,
        titleEn = "QQ Bot",
        descriptionEn = "Manage OneBot/QQ Bot connection, listeners, and auto-replies",
    ),
    "worldbook" to ToolPresentation(
        title = "世界书",
        category = ToolboxCategory.AI,
        keywords = "世界书管理 角色 关键词 worldbook lorebook",
        description = "整理角色知识、触发词与注入规则",
        icon = Icons.Outlined.Book,
        titleEn = "Worldbook",
        descriptionEn = "Organize character lore, trigger keywords, and injection rules",
    ),
)

/** 规范化内置与 Operit 插件容器 ID（仅匹配官方 com.kiyori.* / com.operit.* 或确切内置短名，第三方同名不继承官方展示身份）。 */
private fun resolvePluginPresentation(ownerPackageName: String?): ToolPresentation? {
    val raw = ownerPackageName?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    val isOfficialNamespace =
        raw.startsWith("com.kiyori.") || raw.startsWith("com.operit.") || !raw.contains('.')
    if (!isOfficialNamespace) return null
    val withoutPrefix = raw
        .removePrefix("com.kiyori.")
        .removePrefix("com.operit.")
    val withoutBundle = withoutPrefix.removeSuffix("_bundle")
    val canonicalKey =
        when (withoutBundle) {
            "windows", "windows_control" -> "windows_control"
            "linux_ssh" -> "linux_ssh"
            "remote_kiyori" -> "remote_kiyori"
            "message_insert" -> "message_insert"
            "qqbot" -> "qqbot"
            "worldbook" -> "worldbook"
            else -> withoutBundle
        }
    return pluginPresentations[canonicalKey] ?: pluginPresentations[withoutPrefix]
}
private val presentations = mapOf(
    "toolbox.anima_local_generation" to ToolPresentation(
        "图片生成",
        ToolboxCategory.IMAGE,
        "Nightmare Mobile 节点 工作流 本地图片生成 Anima SD1.5 SDXL Z-Image FLUX Qwen LoRA ControlNet 视频 生图 本地 离线 NPU 骁龙 天玑 CPU GPU 模型",
        "原版 Nightmare Mobile 本地图片与视频创作工作台",
        titleEn = "Image Studio",
        descriptionEn = "On-device Nightmare Mobile image & video generation workbench",
    ),
    "toolbox.image_editor" to ToolPresentation(
        "图片编辑",
        ToolboxCategory.IMAGE,
        "图片编辑 修图 相册编辑 裁剪 旋转 镜像 拉直 透视 调节 调色 曝光 对比度 曲线 HSL 滤镜 涂鸦 画笔 形状 文字 马赛克 虚化 隐私遮挡 水印 图层 贴图 拼接 拼图 长图 缩小 压缩 尺寸 缩放 放大 超分 AI RealSR NCNN MNN RealESRGAN RealCUGAN 降噪 格式转换 批量 JPEG PNG WebP",
        "统一专业图片编辑器：裁剪、调色、曲线、滤镜、涂鸦、文字、马赛克、虚化、水印、拼图、尺寸压缩、批量处理与本地 AI 超分",
        icon = Icons.Outlined.PhotoFilter,
        titleEn = "Photo Editor",
        descriptionEn = "Pro photo editor with crop, curves, filters, markup, blur, watermark, batch compress, and on-device AI upscale",
    ),
    "toolbox.memory_library" to ToolPresentation(
        "记忆库",
        ToolboxCategory.AI,
        "记忆 日记 知识 文档 关系图谱 memory diary knowledge",
        "分层管理个人记忆、日记、知识库与关系图谱",
        titleEn = "Memory Library",
        descriptionEn = "Manage layered personal memory, diary, knowledge base, and relation graph",
    ),
    "toolbox.anime" to ToolPresentation(
        "番剧",
        ToolboxCategory.CONTENT,
        "Kazumi 动漫 番组 推荐 时间表 追番 规则 搜索 历史",
        "番剧索引、追番时间表、多源规则解析与在线播放",
        titleEn = "Anime",
        descriptionEn = "Anime catalog, release calendar, multi-source rules, and playback",
    ),
    "toolbox.bilibili" to ToolPresentation(
        "哔哩哔哩",
        ToolboxCategory.CONTENT,
        "哔哩番剧 哔哩视频 B站 bilibili bilibilias bangumi 推荐 热门 动漫 国创 番剧 影视 电影 电视剧 纪录片 综艺 我的 搜索 点赞 投币 收藏 历史 追番 追剧 稍后再看 投稿 视频 音频 字幕 下载",
        "推荐、热门、番剧与影视浏览，支持字幕解析与离线下载",
        titleEn = "Bilibili",
        descriptionEn = "Browse feeds, bangumi & cinema with subtitle extraction and offline downloads",
    ),
    "toolbox.text_to_speech" to ToolPresentation(
        "文本转语音",
        ToolboxCategory.TEXT,
        "朗读 TTS 中转器 系统语音引擎 HTTP TTS OpenAI 语音合成 转换文件 导出",
        "统一语音合成与 TTS 中转器：提供系统 TTS 引擎与本地 HTTP 中转供阅读及其他软件调用，支持文本与文件合成导出",
        titleEn = "Text to Speech",
        descriptionEn = "Unified TTS engine & local HTTP relay for reading aloud and exporting audio",
    ),
    "toolbox.speech_to_text" to ToolPresentation(
        "语音转文字",
        ToolboxCategory.TEXT,
        "转录 听写 STT",
        "本地与在线语音实时听写、音视频转录及文本导出",
        titleEn = "Speech to Text",
        descriptionEn = "Live local/online dictation, audio-video transcription, and text export",
    ),
    "toolbox.ffmpeg_toolbox" to ToolPresentation(
        "剪辑",
        ToolboxCategory.CONTENT,
        "剪辑 音视频处理 视频转换 FFmpeg 剪映 视频剪辑 音频剪辑 多轨 时间轴 转场 调色 滤镜 字幕 配乐 混音 画中画 GIF 转换 压缩 AI协同",
        "专业多轨音视频剪辑工作台：支持时间轴精剪、调色滤镜、转场、字幕、混音、AI 协同剪辑与 FFmpeg 终端",
        icon = Icons.Outlined.ContentCut,
        titleEn = "Media Studio",
        descriptionEn = "Multi-track video & audio editor with timeline, effects, subtitles, AI collaboration, and FFmpeg",
    ),
    "toolbox.question_bank" to ToolPresentation(
        "题库",
        ToolboxCategory.CONTENT,
        "题库 刷题 搜题 医学 考研 306 699 执业医师 主治 三基 错题 收藏 笔记 模拟 测试 背题 试卷 考试 导入 建库 AI 讲题 question bank",
        "通用与医学全能本地题库：支持导入 SQLite/XLSX/DOCX/JSON/CSV/ZIP、手动与 AI 建库、四模式刷题、极速搜题与 AI 助教",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
        titleEn = "Question Bank",
        descriptionEn = "Local study & exam bank supporting import, practice modes, fast search, and AI tutor",
    ),
    "toolbox.html_packager" to ToolPresentation(
        "应用工坊",
        ToolboxCategory.DEVELOPMENT,
        "应用工坊 网页打包 WebToApp 网址 URL HTML 前端 APK AAB 签名 Android Windows 应用 导出",
        "将网址、HTML 或前端项目封装为独立 Android / Windows 应用",
        titleEn = "App Workshop",
        descriptionEn = "Package URLs, HTML, or web frontends into standalone Android / Windows apps",
    ),
    "toolbox.default_assistant_guide" to ToolPresentation(
        "默认助手",
        ToolboxCategory.DEVICE,
        "默认助手设置 系统 语音 手势",
        "配置系统默认数字助手与快捷手势唤起",
        titleEn = "Default Assistant",
        descriptionEn = "Configure Android default digital assistant and gesture launch",
    ),
    "toolbox.token_config" to ToolPresentation(
        "模型服务商",
        ToolboxCategory.AI,
        "API 密钥 获取密钥 模型配置 用量 充值 官网",
        "常用模型服务商导航、密钥获取与用量充值入口",
        titleEn = "Model Providers",
        descriptionEn = "Quick directory for AI model providers, API keys, and usage portals",
    ),
    "toolbox.network_proxy" to ToolPresentation(
        "网络代理",
        ToolboxCategory.DEVICE,
        "网络 代理 VPN Mihomo Clash 订阅 分流",
        "应用内代理与系统 VPN 统一管理，支持节点订阅与规则分流",
        titleEn = "Network Proxy",
        descriptionEn = "In-app proxy and system VPN manager with subscriptions and routing rules",
    ),
    "toolbox.terminal" to ToolPresentation(
        "命令终端",
        ToolboxCategory.DEVELOPMENT,
        "Linux Ubuntu",
        "内置 Ubuntu 终端与交互式 PTY 命令行环境",
        titleEn = "Terminal",
        descriptionEn = "Built-in Ubuntu Linux terminal and interactive PTY shell",
    ),
    "toolbox.shell_executor" to ToolPresentation(
        "命令执行器",
        ToolboxCategory.DEVELOPMENT,
        "Shell",
        "快捷执行单条 Shell 命令并查看标准输出与退出码",
        titleEn = "Shell Executor",
        descriptionEn = "Run one-shot shell commands with stdout and exit code diagnostics",
    ),
    "toolbox.ui_debugger" to ToolPresentation(
        "界面调试",
        ToolboxCategory.DEVELOPMENT,
        "UI 控件",
        "检查屏幕节点层级与控件属性，辅助手机自动化调试",
        titleEn = "UI Inspector",
        descriptionEn = "Inspect screen node hierarchy and view attributes for UI automation",
    ),
    "toolbox.logcat" to ToolPresentation(
        "日志",
        ToolboxCategory.DEVELOPMENT,
        "日志 日志控制台 Logcat 应用日志 模块 扩展 阅读崩溃 图片生成日志 播放诊断 网页调试 诊断 导出 筛选",
        "统一查看、筛选与导出应用、扩展、阅读、阅读崩溃及图片生成日志",
        titleEn = "Logs",
        descriptionEn = "Filter, inspect, and export unified app, extension, reader, and image generation logs",
    ),
    "toolbox.runtime_performance" to ToolPresentation(
        "性能监控",
        ToolboxCategory.DEVICE,
        "Scene 性能诊断 CPU GPU 内存 温度 电池 功耗 游戏 FPS 帧时间 悬浮窗 记录 CSV",
        "设备与应用性能监控、目标图层帧时间、悬浮窗记录及 Kiyori 运行诊断",
        icon = Icons.Outlined.Speed,
        titleEn = "Performance Monitor",
        descriptionEn = "Live CPU/GPU/memory/battery telemetry, frame-time overlay, and CSV recording",
    ),
    "toolbox.sql_viewer" to ToolPresentation(
        "数据库工具",
        ToolboxCategory.DEVELOPMENT,
        "SQL SQLite",
        "检查、查询并在二次确认后维护本地 SQLite 数据库",
        titleEn = "SQLite Viewer",
        descriptionEn = "Inspect, query, and manage local SQLite databases with write confirmation",
    ),
    "toolbox.tool_tester" to ToolPresentation(
        "工具测试",
        ToolboxCategory.DEVELOPMENT,
        description = "独立调试与验证内置及扩展工具的输入输出契约",
        titleEn = "Tool Tester",
        descriptionEn = "Debug and verify built-in and extension tool contracts directly",
    ),
    "toolbox.app_permissions" to ToolPresentation(
        "应用权限管理",
        ToolboxCategory.DEVICE,
        description = "集中查看与管理设备已安装应用的系统权限状态",
        titleEn = "App Permissions",
        descriptionEn = "Inspect and manage Android permissions across installed apps",
    ),
    "toolbox.process_limit_remover" to ToolPresentation(
        "幻象进程限制",
        ToolboxCategory.DEVICE,
        description = "解除 Android 后台幻象进程数上限，保障终端稳定运行",
        titleEn = "Phantom Process Limit",
        descriptionEn = "Relax Android phantom process limits for stable background terminals",
    ),
)

/** 顶栏与目录共用同一名称投影；插件的参数身份同样参与匹配，不误用同路由的其他入口。 */
internal fun toolboxRouteTitle(items: List<ToolboxItem>, routeId: String, args: Map<String, Any?> = emptyMap()): String? =
    items.firstOrNull { it.entry?.matchesRoot(routeId, args) == true }?.title

/** 注册目录是可用工具的唯一来源；文档入口委托 Shell 现有 Workspace，不构造第二条运行时路由。 */
internal fun buildToolboxCatalog(
    entries: List<NavigationEntrySpec>,
    locale: Locale = Locale.getDefault(),
): List<ToolboxItem> {
    val useEnglish = locale.language.equals("en", ignoreCase = true)
    return listOf(
        ToolboxItem(
            DOCUMENT_TOOL_ID,
            if (useEnglish) "Documents" else "文档",
            if (useEnglish) "Office documents & text workbench" else "Office 办公文档阅读、编辑与文本工作台",
            Icons.Outlined.Description,
            ToolboxCategory.CONTENT,
            keywords = "Word Excel PPT PDF Markdown 文档工作台 办公 document"
        ),
        ToolboxItem(
            MUSIC_TOOL_ID,
            if (useEnglish) "Music" else "音乐",
            if (useEnglish) "Local music, streaming & playback queue" else "本地音乐、直链播放与队列",
            Icons.Outlined.MusicNote,
            ToolboxCategory.CONTENT,
            keywords = "音乐播放器 播放 音频 music"
        ),
        ToolboxItem(
            READING_TOOL_ID,
            if (useEnglish) "Reader" else "阅读",
            if (useEnglish) "Legado MD3 books, comics & audiobooks" else "Legado MD3 书源、小说、漫画与有声书",
            Icons.Outlined.Book,
            ToolboxCategory.CONTENT,
            keywords = "TXT EPUB 电子书 书架 书源 订阅 朗读 legado md3 小说 漫画 有声书 reading"
        ),
        ToolboxItem(
            WEATHER_TOOL_ID,
            if (useEnglish) "Weather" else "天气",
            if (useEnglish) "Live weather, 24h curve, AQI, alerts & multi-city forecasts" else "实时天气、24 小时曲线、空气质量、预警与多城市预报",
            Icons.Outlined.WbSunny,
            ToolboxCategory.CONTENT,
            keywords = "天气 预报 空气质量 AQI 预警 和风 温度 降雨 降水 紫外线 weather"
        )
    ) +
        entries.filter { it.surface == NavigationSurface.TOOLBOX && it.entryId !in setOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID, WEATHER_TOOL_ID) }
            .distinctBy { it.entryId }.map { entry ->
                val presentation = presentations[entry.entryId] ?: resolvePluginPresentation(entry.ownerPackageName)
                val resolvedTitle =
                    if (useEnglish) presentation?.titleEn ?: presentation?.title ?: entry.title
                    else presentation?.title ?: entry.title
                val resolvedDesc =
                    if (useEnglish) presentation?.descriptionEn ?: presentation?.description ?: entry.description.orEmpty()
                    else presentation?.description ?: entry.description.orEmpty()
                ToolboxItem(
                    entry.entryId,
                    resolvedTitle,
                    resolvedDesc,
                    presentation?.icon ?: entry.icon,
                    presentation?.category ?: declaredToolboxCategory(entry.category),
                    entry,
                    presentation?.keywords.orEmpty()
                )
            }
}

/** 仅接受明确的用途声明；未知标签不猜测归属，也不自动创建用户分组。 */
internal fun declaredToolboxCategory(category: String): ToolboxCategory = when (category.trim().lowercase(Locale.ROOT)) {
    "content", "内容处理", "影音阅读" -> ToolboxCategory.CONTENT
    "text", "文本处理" -> ToolboxCategory.TEXT
    "image", "图片处理" -> ToolboxCategory.IMAGE
    "ai", "ai 助手" -> ToolboxCategory.AI
    "development", "开发调试" -> ToolboxCategory.DEVELOPMENT
    "device", "设备管理" -> ToolboxCategory.DEVICE
    else -> ToolboxCategory.EXTENSION
}

internal fun orderedToolboxFavorites(items: List<ToolboxItem>, ids: List<String>): List<ToolboxItem> {
    val byId = items.associateBy { it.id }
    return ids.distinct().mapNotNull(byId::get)
}

internal fun toolboxGroupId(tool: ToolboxItem, preferences: ToolboxDisplayPreferences): String =
    preferences.layout.assignments[tool.id] ?: tool.category.name

internal fun orderedToolboxGroup(items: List<ToolboxItem>, group: String, preferences: ToolboxDisplayPreferences,
    ids: List<String> = preferences.categoryOrders[group].orEmpty()): List<ToolboxItem> {
    val available = items.filter { toolboxGroupId(it, preferences) == group }
    val ordered = orderedToolboxFavorites(available, ids)
    val known = ids.toSet()
    return ordered + available.filter { it.id !in known }
}

/** 完整目录供设置与快捷入口使用，工作台只投影用户选择展示的工具。 */
internal fun List<ToolboxItem>.visibleOnWorkbench(display: ToolboxDisplayPreferences): List<ToolboxItem> =
    if (display.hiddenToolIds.isEmpty()) this else filterNot { it.id in display.hiddenToolIds }

internal fun orderedToolboxGroups(
    items: List<ToolboxItem>,
    preferences: ToolboxDisplayPreferences,
): Map<ToolboxGroup, List<ToolboxItem>> {
    val groups = items.groupBy { toolboxGroupId(it, preferences) }
    return preferences.layout.orderedGroups().associateWith { group ->
        orderedToolboxGroup(groups[group.id].orEmpty(), group.id, preferences)
    }
}

internal fun searchToolboxItems(
    items: List<ToolboxItem>,
    preferences: ToolboxDisplayPreferences,
    query: String,
): List<ToolboxItem> {
    val ordered = orderedToolboxGroups(items, preferences).values.flatten()
    return if (query.isBlank()) ordered else ordered.filter { it.matches(query) }
}

/** 投影最近使用工具列表，自动过滤已卸载或已隐藏工具。 */
internal fun recentToolboxItems(
    items: List<ToolboxItem>,
    recentIds: List<String>,
): List<ToolboxItem> = orderedToolboxFavorites(items, recentIds)

/**
 * 工具箱与 AI 抽屉快捷入口共用的唯一路由分发器，避免在多处重复硬编码 `when (tool.id)` 映射。
 */
internal fun openToolboxEntry(
    context: Context,
    tool: ToolboxItem,
    onOpenDocument: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenWeather: () -> Unit,
    onOpenRegisteredTool: (ToolboxItem) -> Unit,
) {
    when (tool.id) {
        DOCUMENT_TOOL_ID -> onOpenDocument()
        MUSIC_TOOL_ID -> onOpenMusic()
        WEATHER_TOOL_ID -> onOpenWeather()
        READING_TOOL_ID -> com.kiyori.integration.reading.ReaderLauncher.openShelf(context)
        "toolbox.anima_local_generation" -> com.kiyori.integration.imagegeneration.NightmareLauncher.open(context)
        "toolbox.html_packager" -> com.kiyori.integration.webtoapp.WebToAppLauncher.open(context)
        "toolbox.runtime_performance" -> com.kiyori.integration.performance.PerformanceMonitorLauncher.open(context)
        else -> onOpenRegisteredTool(tool)
    }
}
