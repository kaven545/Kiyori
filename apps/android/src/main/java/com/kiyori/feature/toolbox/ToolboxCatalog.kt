package com.kiyori.feature.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.data.preferences.defaultToolboxGroups
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import java.util.Locale

internal const val DOCUMENT_TOOL_ID = "kiyori.document_workbench"
internal const val MUSIC_TOOL_ID = "kiyori.music"
internal const val READING_TOOL_ID = "kiyori.reading"
internal const val TOOLBOX_FAVORITES_GROUP = "favorites"

internal enum class ToolboxCategory {
    CONTENT, TEXT, IMAGE, AI, DEVELOPMENT, DEVICE, EXTENSION;
    val title: String get() = defaultToolboxGroups.first { it.id == name }.title
}

internal data class ToolboxItem(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val category: ToolboxCategory,
    val entry: NavigationEntrySpec? = null,
    val keywords: String = "",
) {
    fun matches(query: String): Boolean = query.trim().split(Regex("\\s+")).all { word ->
        listOf(title, description, keywords, entry?.title.orEmpty()).any { it.contains(word, ignoreCase = true) }
    }
}

private data class ToolPresentation(val title: String?, val category: ToolboxCategory, val keywords: String = "",
    val description: String? = null, val icon: ImageVector? = null)
private val pluginPresentations = mapOf(
    "linux_ssh" to ToolPresentation("SSH 连接", ToolboxCategory.DEVICE, "Linux SSH 远程 tmux", "管理 SSH 连接与远程终端会话", Icons.Outlined.Dns),
    "windows_control" to ToolPresentation("连接电脑", ToolboxCategory.DEVICE, "Windows PC Agent", "连接 Windows、检查状态与管理授权", Icons.Outlined.Computer),
    "remote_kiyori" to ToolPresentation("连接 Kiyori", ToolboxCategory.DEVICE, "远程 Android 手机", "连接另一台运行 Kiyori 的设备", Icons.Outlined.Devices),
    "message_insert" to ToolPresentation("对话上下文", ToolboxCategory.AI, "额外信息注入 时间 天气 通知 记忆", "选择在对话中提供的设备信息与记忆", Icons.Outlined.Tune),
    "qqbot" to ToolPresentation("QQ 机器人", ToolboxCategory.AI, "QQ Bot 自动回复", "管理机器人连接、监听与自动回复", Icons.Outlined.Forum),
    "worldbook" to ToolPresentation("世界书", ToolboxCategory.AI, "世界书管理 角色 关键词", "整理角色知识、触发词与注入规则", Icons.Outlined.Book),
    "openai_web_search" to ToolPresentation("OpenAI 搜索", ToolboxCategory.AI, "联网搜索 Web Search 网页 引用 来源", "搜索网页、阅读回答并核对来源", Icons.Outlined.Language),
    "deepseek_web_search" to ToolPresentation("DeepSeek 搜索", ToolboxCategory.AI, "DeepSeek 深度求索 联网搜索 Web Search 网页 结果 来源 关键词 网站", "搜索网页并查看结果列表、摘要与来源", Icons.Outlined.Language),
)
private val presentations = mapOf(
    "toolbox.anima_local_generation" to ToolPresentation("图片生成", ToolboxCategory.IMAGE, "Nightmare Mobile 节点 工作流 本地图片生成 Anima SD1.5 SDXL Z-Image FLUX Qwen LoRA ControlNet 视频 生图 本地 离线 NPU 骁龙 天玑 CPU GPU 模型", "原版 Nightmare Mobile 本地图片与视频创作工作台"),
    "toolbox.image_editor" to ToolPresentation(
        "图片编辑",
        ToolboxCategory.IMAGE,
        "图片编辑 修图 相册编辑 裁剪 旋转 镜像 拉直 透视 调节 调色 曝光 对比度 曲线 HSL 滤镜 涂鸦 画笔 形状 文字 马赛克 虚化 隐私遮挡 水印 图层 贴图 拼接 拼图 长图 缩小 压缩 尺寸 缩放 放大 超分 AI RealSR NCNN MNN RealESRGAN RealCUGAN 降噪 格式转换 批量 JPEG PNG WebP",
        "统一专业图片编辑器：裁剪、调色、曲线、滤镜、涂鸦、文字、马赛克、虚化、水印、拼图、尺寸压缩、批量处理与本地 AI 超分",
        icon = Icons.Outlined.PhotoFilter,
    ),
    "toolbox.memory_library" to ToolPresentation("记忆库", ToolboxCategory.AI, "记忆 日记 知识 文档 关系图谱 memory diary knowledge", "分层管理个人记忆、日记、知识库与关系图谱"),
    "toolbox.anime" to ToolPresentation("番剧", ToolboxCategory.CONTENT, "Kazumi 动漫 番组 推荐 时间表 追番 规则 搜索 历史", "番剧索引、追番时间表、多源规则解析与在线播放"),
    "toolbox.bilibili" to ToolPresentation("哔哩哔哩", ToolboxCategory.CONTENT, "哔哩番剧 哔哩视频 B站 bilibili bilibilias bangumi 推荐 热门 动漫 国创 番剧 影视 电影 电视剧 纪录片 综艺 我的 搜索 点赞 投币 收藏 历史 追番 追剧 稍后再看 投稿 视频 音频 字幕 下载", "推荐、热门、番剧与影视浏览，支持字幕解析与离线下载"),
    "toolbox.text_to_speech" to ToolPresentation(
        "文本转语音",
        ToolboxCategory.TEXT,
        "朗读 TTS 中转器 系统语音引擎 HTTP TTS OpenAI 语音合成 转换文件 导出",
        "统一语音合成与 TTS 中转器：提供系统 TTS 引擎与本地 HTTP 中转供阅读及其他软件调用，支持文本与文件合成导出",
    ),
    "toolbox.speech_to_text" to ToolPresentation("语音转文字", ToolboxCategory.TEXT, "转录 听写 STT", "本地与在线语音实时听写、音视频转录及文本导出"),
    "toolbox.ffmpeg_toolbox" to ToolPresentation(
        "剪辑",
        ToolboxCategory.CONTENT,
        "剪辑 音视频处理 视频转换 FFmpeg 剪映 视频剪辑 音频剪辑 多轨 时间轴 转场 调色 滤镜 字幕 配乐 混音 画中画 GIF 转换 压缩 AI协同",
        "专业多轨音视频剪辑工作台：支持时间轴精剪、调色滤镜、转场、字幕、混音、AI 协同剪辑与 FFmpeg 终端",
        icon = Icons.Outlined.ContentCut,
    ),
    "toolbox.question_bank" to ToolPresentation(
        "题库",
        ToolboxCategory.CONTENT,
        "题库 刷题 搜题 医学 考研 306 699 执业医师 主治 三基 错题 收藏 笔记 模拟 测试 背题 试卷 考试 导入 建库 AI 讲题 question bank",
        "通用与医学全能本地题库：支持导入 SQLite/XLSX/DOCX/JSON/CSV/ZIP、手动与 AI 建库、四模式刷题、极速搜题与 AI 助教",
        icon = Icons.AutoMirrored.Outlined.MenuBook,
    ),
    "toolbox.html_packager" to ToolPresentation("应用工坊", ToolboxCategory.DEVELOPMENT, "应用工坊 网页打包 WebToApp 网址 URL HTML 前端 APK AAB 签名 Android Windows 应用 导出", "将网址、HTML 或前端项目封装为独立 Android / Windows 应用"),
    "toolbox.default_assistant_guide" to ToolPresentation("默认助手", ToolboxCategory.DEVICE, "默认助手设置 系统 语音 手势", "配置系统默认数字助手与快捷手势唤起"),
    "toolbox.token_config" to ToolPresentation("模型服务商", ToolboxCategory.AI, "API 密钥 获取密钥 模型配置 用量 充值 官网", "常用模型服务商导航、密钥获取与用量充值入口"),
    "toolbox.network_proxy" to ToolPresentation("网络代理", ToolboxCategory.DEVICE, "网络 代理 VPN Mihomo Clash 订阅 分流", "应用内代理与系统 VPN 统一管理，支持节点订阅与规则分流"),
    "toolbox.auto_glm_one_click" to ToolPresentation("手机自动化设置", ToolboxCategory.AI, "手机操作模型 执行器", "配置手机操作视觉模型、执行器与无障碍权限"),
    "toolbox.auto_glm_tool" to ToolPresentation("手机自动化", ToolboxCategory.AI, "任务 模型配置 执行器 屏幕操作", "通过 AI 视觉与内置无障碍服务自动执行手机跨应用任务"),
    "toolbox.terminal" to ToolPresentation("命令终端", ToolboxCategory.DEVELOPMENT, "Linux Ubuntu", "内置 Ubuntu 终端与交互式 PTY 命令行环境"),
    "toolbox.shell_executor" to ToolPresentation("命令执行器", ToolboxCategory.DEVELOPMENT, "Shell", "快捷执行单条 Shell 命令并查看标准输出与退出码"),
    "toolbox.ui_debugger" to ToolPresentation("界面调试", ToolboxCategory.DEVELOPMENT, "UI 控件", "检查屏幕节点层级与控件属性，辅助手机自动化调试"),
    "toolbox.logcat" to ToolPresentation("日志控制台", ToolboxCategory.DEVELOPMENT, "Logcat 应用日志 模块 扩展 诊断 导出 筛选", "实时筛选、诊断与导出应用运行及扩展执行日志"),
    "toolbox.runtime_performance" to ToolPresentation("性能监控", ToolboxCategory.DEVICE, "Scene 性能诊断 CPU GPU 内存 温度 电池 功耗 游戏 FPS 帧时间 悬浮窗 记录 CSV", "设备与应用性能监控、目标图层帧时间、悬浮窗记录及 Kiyori 运行诊断", icon = Icons.Outlined.Speed),
    "toolbox.sql_viewer" to ToolPresentation("数据库工具", ToolboxCategory.DEVELOPMENT, "SQL SQLite", "只读检查与执行本地 SQLite 数据库诊断查询"),
    "toolbox.tool_tester" to ToolPresentation("工具测试", ToolboxCategory.DEVELOPMENT, description = "独立调试与验证内置及扩展工具的输入输出契约"),
    "toolbox.app_permissions" to ToolPresentation("应用权限管理", ToolboxCategory.DEVICE, description = "集中查看与管理设备已安装应用的系统权限状态"),
    "toolbox.process_limit_remover" to ToolPresentation("幻象进程限制", ToolboxCategory.DEVICE, description = "解除 Android 后台幻象进程数上限，保障终端稳定运行"),
)

/** 顶栏与目录共用同一名称投影；插件的参数身份同样参与匹配，不误用同路由的其他入口。 */
internal fun toolboxRouteTitle(items: List<ToolboxItem>, routeId: String, args: Map<String, Any?> = emptyMap()): String? =
    items.firstOrNull { it.entry?.matchesRoot(routeId, args) == true }?.title

/** 注册目录是可用工具的唯一来源；文档入口委托 Shell 现有 Workspace，不构造第二条运行时路由。 */
internal fun buildToolboxCatalog(entries: List<NavigationEntrySpec>): List<ToolboxItem> =
    listOf(ToolboxItem(DOCUMENT_TOOL_ID, "文档", "Office 办公文档阅读、编辑与文本工作台", Icons.Outlined.Description,
        ToolboxCategory.CONTENT, keywords = "Word Excel PPT PDF Markdown 文档工作台 办公"),
        ToolboxItem(MUSIC_TOOL_ID, "音乐", "本地音乐、直链播放与队列", Icons.Outlined.MusicNote,
            ToolboxCategory.CONTENT, keywords = "音乐播放器 播放 音频 music"),
        ToolboxItem(READING_TOOL_ID, "阅读", "Legado MD3 书源、小说、漫画与有声书", Icons.Outlined.Book,
            ToolboxCategory.CONTENT, keywords = "TXT EPUB 电子书 书架 书源 订阅 朗读 legado md3 小说 漫画 有声书")) +
        entries.filter { it.surface == NavigationSurface.TOOLBOX && it.entryId !in setOf(DOCUMENT_TOOL_ID, MUSIC_TOOL_ID, READING_TOOL_ID) }
            .distinctBy { it.entryId }.map { entry ->
                val presentation = presentations[entry.entryId] ?: pluginPresentations[entry.ownerPackageName?.removePrefix("com.kiyori.")]
                ToolboxItem(entry.entryId, presentation?.title ?: entry.title, presentation?.description ?: entry.description.orEmpty(), presentation?.icon ?: entry.icon,
                    presentation?.category ?: declaredToolboxCategory(entry.category), entry, presentation?.keywords.orEmpty())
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

internal fun searchToolboxItems(items: List<ToolboxItem>, preferences: ToolboxDisplayPreferences, query: String): List<ToolboxItem> =
    preferences.layout.orderedGroups().flatMap { orderedToolboxGroup(items, it.id, preferences) }
        .filter { it.matches(query) }

/** 可见槽位按新顺序填回；停用扩展占据的隐藏槽位不被擦除，新工具追加。 */
internal fun mergeToolboxVisibleOrder(stored: List<String>, visible: List<String>): List<String> {
    val pending = ArrayDeque(visible.distinct())
    val visibleIds = visible.toSet()
    return buildList {
        stored.distinct().forEach { id -> add(if (id in visibleIds) pending.removeFirst() else id) }
        addAll(pending)
    }
}

/** 拖拽目标以稳定 ID 解析，避免列表插入说明行或扩展更新后使用过期下标。 */
internal fun moveToolboxItem(ids: List<String>, from: String, to: String): List<String> {
    val result = ids.distinct().toMutableList()
    val source = result.indexOf(from)
    val target = result.indexOf(to)
    if (source >= 0 && target >= 0) result.add(target, result.removeAt(source))
    return result
}

internal enum class ToolboxMove { FIRST, LAST, PREVIOUS, NEXT }

internal fun moveToolboxItem(ids: List<String>, id: String, move: ToolboxMove): List<String> {
    val unique = ids.distinct()
    val index = unique.indexOf(id)
    if (index < 0) return unique
    val target = when (move) {
        ToolboxMove.FIRST -> 0
        ToolboxMove.LAST -> unique.lastIndex
        ToolboxMove.PREVIOUS -> (index - 1).coerceAtLeast(0)
        ToolboxMove.NEXT -> (index + 1).coerceAtMost(unique.lastIndex)
    }
    return moveToolboxItem(unique, id, unique[target])
}
