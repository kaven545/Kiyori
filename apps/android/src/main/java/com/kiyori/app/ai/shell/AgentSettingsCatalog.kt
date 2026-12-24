package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.R
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsDetail
import com.kiyori.design.theme.KiyoriSemanticTone

internal enum class AgentSettingsGroupId(
    @StringRes val titleRes: Int,
    val tone: KiyoriSemanticTone,
) {
    AI(R.string.agent_group_ai, KiyoriSemanticTone.BLUE),
    CAPABILITIES(R.string.agent_group_capabilities, KiyoriSemanticTone.ORANGE),
    CHAT_APPEARANCE(R.string.agent_group_chat_appearance, KiyoriSemanticTone.PURPLE),
    GENERAL(R.string.agent_group_general, KiyoriSemanticTone.GREEN),
}

internal data class AgentSettingsRowSpec(
    val id: String,
    val group: AgentSettingsGroupId,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val icon: ImageVector,
    val detail: KiyoriSettingsDetail,
    val anchor: KiyoriSettingsAnchor? = null,
    val keywords: String,
)

internal data class AgentSettingsGroupSpec(
    val id: AgentSettingsGroupId,
    val entries: List<AgentSettingsRowSpec>,
)

/**
 * 静态智能体设置目录：4 组共 21 个唯一一级导航项（AI 4 + 能力 7 + 对话外观 4 + 通用 6）。
 * 仅持有静态元数据，不持有 Context、Flow、Composable 或运行态凭据。
 */
internal val agentSettingsGroups: List<AgentSettingsGroupSpec> = listOf(
    AgentSettingsGroupSpec(
        id = AgentSettingsGroupId.AI,
        entries = listOf(
            AgentSettingsRowSpec(
                id = "models",
                group = AgentSettingsGroupId.AI,
                titleRes = R.string.agent_row_models,
                descriptionRes = R.string.agent_row_models_desc,
                icon = Icons.Outlined.AutoAwesome,
                detail = KiyoriSettingsDetail.MODEL_CONFIG,
                keywords = "API Key APIKEY 密钥 接口 模型 服务商 地址 provider 供应商 端点 模型列表 请求参数 连接测试 DeepSeek OpenAI MNN 本地模型 下载 参数 请求头 密钥池 headers protocol",
            ),
            AgentSettingsRowSpec(
                id = "agents",
                group = AgentSettingsGroupId.AI,
                titleRes = R.string.agent_row_agents,
                descriptionRes = R.string.agent_row_agents_desc,
                icon = Icons.Outlined.Memory,
                detail = KiyoriSettingsDetail.ENGINE_MANAGEMENT,
                keywords = "智能体管理 运行时 引擎管理 engine runtime Kiyori Codex Antigravity DSH DeepSeek Harness acp app-server 工具连接 上下文与统计 额度 快速模式",
            ),
            AgentSettingsRowSpec(
                id = "tools",
                group = AgentSettingsGroupId.AI,
                titleRes = R.string.agent_row_permissions,
                descriptionRes = R.string.agent_row_permissions_desc,
                icon = Icons.Outlined.Shield,
                detail = KiyoriSettingsDetail.TOOL_PERMISSION,
                keywords = "AI 工具授权 工具权限 权限 允许 询问 禁止 例外 全局开关 tool permission allow ask forbid security 单项规则 Root su KernelSU Magisk",
            ),
            AgentSettingsRowSpec(
                id = "persona",
                group = AgentSettingsGroupId.AI,
                titleRes = R.string.agent_row_personalization,
                descriptionRes = R.string.agent_row_personalization_desc,
                icon = Icons.Outlined.Person,
                detail = KiyoriSettingsDetail.AGENT_PERSONALIZATION,
                keywords = "个性化 角色卡 提示词 个人偏好 用户资料 称呼 user.md 虚拟形象 avatar 拟人回复 表情 waifu selfie 可视化回答 visual answers 标签市场 人设卡",
            ),
        ),
    ),
    AgentSettingsGroupSpec(
        id = AgentSettingsGroupId.CAPABILITIES,
        entries = listOf(
            AgentSettingsRowSpec(
                id = "screen",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_screen_control,
                descriptionRes = R.string.agent_row_screen_control_desc,
                icon = Icons.Outlined.TouchApp,
                detail = KiyoriSettingsDetail.SCREEN_CONTROL_SETTINGS,
                keywords = "AI 控屏 手机操控 手机自动化 小窗接管 主屏接管 虚拟屏 虚拟屏幕 码率 截图 格式 质量 缩放 无障碍 UI_CONTROLLER 控屏模型 状态指示器 彩虹边框 screen control virtual display",
            ),
            AgentSettingsRowSpec(
                id = "delegation",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_subagent,
                descriptionRes = R.string.agent_row_subagent_desc,
                icon = Icons.Outlined.AccountTree,
                detail = KiyoriSettingsDetail.SUBAGENT_SETTINGS,
                keywords = "子智能体 子代理 subagent 委派 深度 并发 权限 审批 预算 白名单 模型选择 delegation concurrent depth",
            ),
            AgentSettingsRowSpec(
                id = "memory",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_memory,
                descriptionRes = R.string.agent_row_memory_desc,
                icon = Icons.Outlined.Bookmarks,
                detail = KiyoriSettingsDetail.MEMORY_SETTINGS,
                keywords = "记忆 记忆库 知识库 自动更新 自动提取 检索权重 向量 云端嵌入 embedding 重建索引 memory library",
            ),
            AgentSettingsRowSpec(
                id = "extensions",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_extensions,
                descriptionRes = R.string.agent_row_extensions_desc,
                icon = Icons.Outlined.Extension,
                detail = KiyoriSettingsDetail.EXTENSIONS_PACKAGES,
                keywords = "扩展 插件 工具包 ToolPkg Skills MCP 市场 Hook 超时 网页等待 extensions packages plugins hook timeout",
            ),
            AgentSettingsRowSpec(
                id = "workflows",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_workflows,
                descriptionRes = R.string.agent_row_workflows_desc,
                icon = Icons.Outlined.Hub,
                detail = KiyoriSettingsDetail.WORKFLOWS,
                keywords = "工作流 自动化 定时任务 调度 workflow schedule automation",
            ),
            AgentSettingsRowSpec(
                id = "terminal",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_terminal,
                descriptionRes = R.string.agent_row_terminal_desc,
                icon = Icons.Outlined.Terminal,
                detail = KiyoriSettingsDetail.TERMINAL_SETTINGS,
                keywords = "终端 环境 Ubuntu Linux rootfs 安装 工具链 镜像源 APT PIP NPM Rust SSH FTP 虚拟键盘 字体 帧率 chroot 缓存 terminal setup",
            ),
            AgentSettingsRowSpec(
                id = "env",
                group = AgentSettingsGroupId.CAPABILITIES,
                titleRes = R.string.agent_row_env_vars,
                descriptionRes = R.string.agent_row_env_vars_desc,
                icon = Icons.Outlined.Code,
                detail = KiyoriSettingsDetail.ENV_VARIABLES_SETTINGS,
                keywords = "环境变量 env 搜索 Key OpenAI 搜索 DeepSeek 搜索 和风天气 QWEATHER 远程电脑 WINDOWS_AGENT 凭据 包级 全局",
            ),
        ),
    ),
    AgentSettingsGroupSpec(
        id = AgentSettingsGroupId.CHAT_APPEARANCE,
        entries = listOf(
            AgentSettingsRowSpec(
                id = "style",
                group = AgentSettingsGroupId.CHAT_APPEARANCE,
                titleRes = R.string.agent_row_chat_style,
                descriptionRes = R.string.agent_row_chat_style_desc,
                icon = Icons.AutoMirrored.Outlined.Chat,
                detail = KiyoriSettingsDetail.CHAT_STYLE_SETTINGS,
                keywords = "对话样式 气泡 经典 液态玻璃 水玻璃 九宫格 头像 思考过程 元信息 方案库 主题方案 预设 折叠工具 工具折叠 chat style bubble scheme tool collapse",
            ),
            AgentSettingsRowSpec(
                id = "background",
                group = AgentSettingsGroupId.CHAT_APPEARANCE,
                titleRes = R.string.agent_row_chat_background,
                descriptionRes = R.string.agent_row_chat_background_desc,
                icon = Icons.Outlined.Wallpaper,
                detail = KiyoriSettingsDetail.CHAT_BACKGROUND_SETTINGS,
                keywords = "对话背景 聊天背景 壁纸 图片 视频 透明度 模糊 静音 循环 background wallpaper",
            ),
            AgentSettingsRowSpec(
                id = "chrome",
                group = AgentSettingsGroupId.CHAT_APPEARANCE,
                titleRes = R.string.agent_row_chat_chrome,
                descriptionRes = R.string.agent_row_chat_chrome_desc,
                icon = Icons.Outlined.ViewAgenda,
                detail = KiyoriSettingsDetail.CHAT_CHROME_SETTINGS,
                keywords = "输入框 顶栏 悬浮 透明 玻璃材质 叠加模式 图标颜色 input bar top header",
            ),
            AgentSettingsRowSpec(
                id = "layout",
                group = AgentSettingsGroupId.CHAT_APPEARANCE,
                titleRes = R.string.agent_row_chat_layout,
                descriptionRes = R.string.agent_row_chat_layout_desc,
                icon = Icons.Outlined.FormatLineSpacing,
                detail = KiyoriSettingsDetail.LAYOUT_ADJUSTMENT_SETTINGS,
                keywords = "文字与排版 排版调整 行高 字距 段距 边距 紧凑 阅读 typography line height spacing padding",
            ),
        ),
    ),
    AgentSettingsGroupSpec(
        id = AgentSettingsGroupId.GENERAL,
        entries = listOf(
            AgentSettingsRowSpec(
                id = "input",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_interaction,
                descriptionRes = R.string.agent_row_interaction_desc,
                icon = Icons.Outlined.Keyboard,
                detail = KiyoriSettingsDetail.AGENT_INTERACTION_SETTINGS,
                keywords = "对话与输入 启动时新建对话 Enter 发送 回车 长粘贴 转文件 阈值 屏幕常亮 keep screen on enter send paste file",
            ),
            AgentSettingsRowSpec(
                id = "voice",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_voice,
                descriptionRes = R.string.agent_row_voice_desc,
                icon = Icons.Outlined.Mic,
                detail = KiyoriSettingsDetail.VOICE_WAKEUP_SETTINGS,
                keywords = "语音与唤醒 语音唤醒 唤醒词 后台监听 麦克风 个人模板 声纹 自动附加 语音模型 wake word microphone",
            ),
            AgentSettingsRowSpec(
                id = "backgroundWork",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_notify_bg,
                descriptionRes = R.string.agent_row_notify_bg_desc,
                icon = Icons.Outlined.Notifications,
                detail = KiyoriSettingsDetail.AGENT_NOTIFICATION_SETTINGS,
                keywords = "通知与后台 回复通知 提醒 声音 震动 振动 后台保活 前台服务 常驻 隐藏最近任务卡片 keep alive notification sound vibration recents",
            ),
            AgentSettingsRowSpec(
                id = "artifacts",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_artifacts,
                descriptionRes = R.string.agent_row_artifacts_desc,
                icon = Icons.Outlined.Folder,
                detail = KiyoriSettingsDetail.ARTIFACT_STORAGE_SETTINGS,
                keywords = "AI 产物 产物存储 保存位置 目录 Android Ubuntu 路径 导出 下载 artifact storage path directory",
            ),
            AgentSettingsRowSpec(
                id = "lan",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_lan,
                descriptionRes = R.string.agent_row_lan_desc,
                icon = Icons.Outlined.Lan,
                detail = KiyoriSettingsDetail.EXTERNAL_HTTP_CHAT_SETTINGS,
                keywords = "局域网与自动化 HTTP Web 服务 端口 令牌 curl Tasker 广播 intent external chat LAN",
            ),
            AgentSettingsRowSpec(
                id = "usage",
                group = AgentSettingsGroupId.GENERAL,
                titleRes = R.string.agent_row_usage,
                descriptionRes = R.string.agent_row_usage_desc,
                icon = Icons.Outlined.BarChart,
                detail = KiyoriSettingsDetail.TOKEN_USAGE_STATISTICS,
                keywords = "用量与费用 AI 用量 费用 token 请求 汇率 自定义定价 账单 usage cost pricing statistics exchange rate",
            ),
        ),
    ),
)

internal val allAgentSettingsRows: List<AgentSettingsRowSpec> =
    agentSettingsGroups.flatMap { it.entries }
