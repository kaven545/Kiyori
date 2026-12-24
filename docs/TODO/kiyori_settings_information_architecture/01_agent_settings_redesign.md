---
document_type: todo-plan
status: planned
baseline: b31a9d913
observed: 2026-12-24
---

# 智能体设置重构与界面定制拆分方案

<!-- doc-toc:start -->
<details>
<summary>本页导航</summary>

- [目标、范围与状态](#目标范围与状态)
- [现状全景审计与精确源码定位](#现状全景审计与精确源码定位)
- [术语体系与 UI 视觉规范（对齐 dsh-Go）](#术语体系与-ui-视觉规范对齐-dsh-go)
- [重构后「设置 → 智能体」信息架构全景](#重构后设置--智能体信息架构全景)
- [「设置 → 界面定制」全软件瘦身方案](#设置--界面定制全软件瘦身方案)
- [精确文件变更清单与架构约束](#精确文件变更清单与架构约束)
- [分阶段串行实施路线与风险回滚](#分阶段串行实施路线与风险回滚)
- [验证矩阵与测试定位](#验证矩阵与测试定位)
- [待确认决策清单](#待确认决策清单)

</details>
<!-- doc-toc:end -->

## 目标、范围与状态

- **状态**：`planned`（方案细化完成，待开发者审阅讨论并拍板第 9 节决策项后进入分阶段实施）。
- **观察基线**：`main@b31a9d913`（2026-12-24）。
- **目标**：参考 `dsh-Go` 的设置信息架构与视觉克制语言，并结合 `Operit2` 的宽屏与分区经验，彻底重构 Kiyori 的「设置 → AI 助手」为「设置 → 智能体」，完成以下四项核心升级：
  1. 统一心智模型与术语：「AI 助手」更名为「智能体」，将 `Kiyori`、`Codex`、`Antigravity`、`DeepSeek Harness` 统一定义为「智能体」而非「运行时」；移除顶部冗余的「当前对话模型」卡片。
  2. 彻底收齐并重组全仓 AI 设置：按「**AI / 能力 / 外观 / 通用**」四张分组卡片重排所有 AI 相关设置；将仅适用于 Kiyori 的模型与执行编排项完整收拢进「智能体 → Kiyori」；将原本埋藏过深或散落各处的**扩展、控屏、子智能体、记忆、终端与环境、环境变量、工作流**全部升级为清晰可达的一级能力入口。
  3. 划清全软件与 AI 对话的外观边界：将「设置 → 界面定制」中所有仅作用于 AI 对话页的视觉、背景、输入栏、顶栏、排版、方案库与折叠设置全部迁入「设置 → 智能体 → 外观」；「设置 → 界面定制」瘦身为纯粹的全软件全局外观中心，彻底退役大杂烩式的 `GlobalDisplaySettingsScreen`。
  4. 复刻 `dsh-Go` 视觉规范：组标题外置卡片上方、同卡片一组一色圆底图标、二级页面降噪为线性图标、极简单行 52dp / 双行 64dp 节奏、右侧实时状态摘要与风险色提示。
- **非目标**：
  - 不更改底层数据存储 schema、DataStore 键名、Room 数据库、偏好 owner 所有权或备份兼容格式。
  - 不修改 `EngineId` 枚举持久化值、AIDL/IPC 协议、产品版本号（开发期固定 `0.1.0 / 1`）或 `libraries/terminal` 子模块源码（直接复用其公开 `SettingsScreen` / `TerminalSetup` 入口）。
  - 不改动与智能体无关的模块设置（浏览器、下载、播放器、音乐、文件管理、广告拦截、数据备份）。
- **权威参考来源**：
  - `dsh-Go` 设置枢纽与组件：`dsh-Go: app/lib/ui/settings/settings_screen.dart`、`dsh-Go: app/lib/ui/settings/settings_widgets.dart`、`dsh-Go: app/lib/ui/remote/agents_page.dart`、`dsh-Go: app/lib/ui/remote/agent_settings_page.dart`、`dsh-Go: app/lib/ui/settings/personalization_page.dart`、`dsh-Go: app/lib/ui/features/permission_page.dart`、`dsh-Go: app/lib/ui/phone/phone_control_screen.dart`、`dsh-Go: app/lib/ui/engine_settings/subagent_settings_page.dart`、`dsh-Go: app/lib/ui/settings/appearance/appearance_page.dart`、`dsh-Go: app/lib/ui/settings/interface_page.dart`、`dsh-Go: docs/guide/zh/10-settings.md`。
  - `Operit2` 宽屏与分组参考：`Operit2: apps/flutter/app/lib/ui/features/settings/screens/SettingsScreen.dart`、`Operit2: apps/flutter/app/lib/ui/features/settings/components/SettingsCategoryList.dart`、`Operit2: apps/flutter/app/lib/ui/features/settings/models/SettingsModels.dart`、`Operit2: apps/flutter/app/lib/ui/features/settings/appearance/AppearanceSettingsPanel.dart`。

## 现状全景审计与精确源码定位

以下事实均于 2026-12-24 直接核验自当前工作区源码，覆盖全仓所有 87 个 `AiScreens.kt` 路由及全部偏好 owner，作为拆分重构的唯一依据。

### 当前「设置 → AI 助手」入口与子页分布

- **设置首页入口**：`apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsHomePage.kt`（第 152–158 行定义 `KiyoriSettingsHomeEntry("AI 助手", ..., OPEN_AI_ASSISTANT)`，第 207–212 行定义 `"界面定制"`）。
- **AI 助手总览页**：`apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriApplicationSettingsPages.kt`（第 127–266 行 `kiyoriAiAssistantSettingsGroups`，第 392–636 行 `KiyoriAiAssistantSettingsPage`）。当前存在两处显著冗余：
  1. 第 499–579 行顶部渲染独立的「当前对话模型（`chat_assignment`）」卡片，仅反映 Kiyori 自身的 `FunctionType.CHAT` 绑定，与多智能体架构冲突。
  2. 4 组共 13 个入口混排了 Kiyori 专属项、跨智能体项和后台服务项，且卡片内每行图标颜色各异。
- **路由与详情映射**：
  - `apps/android/src/main/java/com/kiyori/capability/settings/navigation/KiyoriSettingsDetail.kt`（第 17–40 行）。
  - `apps/android/src/main/java/com/kiyori/app/ai/screens/AiScreens.kt`（`MemoryBase` 第 216 行、`Packages` 第 231 行、`Settings` 第 631 行、`AntigravityAccount` 第 804 行、`EngineManagement` 第 870 行、`KiyoriRuntime` 第 899 行、`DshRuntime` 第 925 行、`CodexSettings` 第 948 行、`EngineToolConnection` 第 973 行、`AntigravityToolConnection` 第 997 行、`AppearanceSettings` 第 1131 行、`Workflow` 第 1301 行、`TokenConfig` 第 1338 行、`ThemeSettings` 第 1656 行、`GlobalDisplaySettings` 第 1677 行、`LayoutAdjustmentSettings` 第 1698 行、`Terminal` 第 1919 行、`TerminalSetup` 第 1935 行）。
  - `apps/android/src/main/java/com/kiyori/app/KiyoriApp.kt`（第 1270–1310 行 `KiyoriSettingsDetail` 到 `Screen` 映射）。

### 当前四大「运行时」页面现状

| 当前页面 | 源码位置 | 现状问题 |
| --- | --- | --- |
| 运行时总目录 | `apps/android/src/main/java/com/kiyori/app/ai/shell/EngineManagementPage.kt` | 标题为「智能体运行时」，分为「新对话默认 / 独立运行时」；无法在此直接切换或配置默认启动智能体，底部文案仍绑定“运行时”术语 |
| Kiyori 详情 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriRuntimePage.kt` | 仅有 3 个链接行（模型与服务商、功能模型分配、工具权限管理），未收拢上下文与总结、历史媒体保留及单对话请求上限；与总览页存在重复入口 |
| Codex 详情 | `apps/android/src/main/java/com/kiyori/app/ai/shell/CodexSettingsPage.kt` | 结构较成熟（状态卡 + 新对话默认 + 权限与能力 + 回答与追问 + 工作区与诊断），但仍含“运行时”措辞及底部重复的“全局工具权限”链接 |
| Antigravity 详情 | `apps/android/src/main/java/com/kiyori/app/ai/shell/AntigravityAccountPage.kt` | 兼作账号页与智能体配置页（内嵌 `AntigravitySettings`、`AntigravityQuotaPanel` 与检查/网络诊断），文案多处称“官方运行时” |
| DeepSeek Harness 详情 | `apps/android/src/main/java/com/kiyori/app/ai/shell/DshRuntimePage.kt` | 仅展示状态与连接事实行，仍标注“运行环境 / 本机连接”，需统一到智能体详情风格 |

### 当前「界面定制」混合归属逐项审计

当前 `KiyoriAppearanceSettingsPage`（`KiyoriApplicationSettingsPages.kt` 第 268–317、641–800 行）包含 1 张快捷明暗卡 + 4 个入口，经逐行核对源码，其真实作用范围高度混杂：

1. **主题与样式**（`apps/android/src/main/java/com/kiyori/feature/settings/screens/ThemeSettingsScreen.kt` + `theme/ThemeSettingsTabs.kt` 7 个 Tab）：
   - `BASIC`（`theme/ThemeSettingsBasicTab.kt`）：明暗主题（`useSystemTheme` / `themeMode`）、隐藏系统状态栏（`statusBarHidden`）——**全软件全局**。
   - `FONT`（`theme/ThemeSettingsBasicTab.kt` `ThemeSettingsFontTab`）：自定义字体与全软件缩放（`useCustomFont` / `fontType` / `systemFontName` / `customFontPath` / `fontScale`）——**全软件全局**（源码第 76 行注释已明确不能绑定角色卡）。
   - `SCHEMES`（`theme/ThemeSchemesTab.kt` + `data/preferences/ThemeSchemeStore.kt`）：`PortableThemeScheme` 中 30+ 字段绝大多数为 AI 对话样式（风格、气泡颜色/圆角/内边距、头像形状、输入栏与顶栏样式、思考过程/模型名/耗时/Token 元信息）——**AI 对话专属**。
   - `CHAT`（`theme/ThemeSettingsChatTab.kt`）：对话风格（经典/气泡）、气泡颜色/液态玻璃/水玻璃/九宫格图片、用户与 AI 头像、消息元信息开关——**AI 对话专属**。
   - `BACKGROUND`（`theme/ThemeSettingsBackgroundTab.kt`）：对话背景图片/视频、透明度、模糊、静音循环（绑定角色卡）——**AI 对话专属**。
   - `INPUT`（`theme/ThemeSettingsInputTab.kt`）：输入框样式（经典/智能体）、透明/悬浮/玻璃材质——**AI 对话专属**。
   - `INTERFACE`（`theme/ThemeSettingsInterfaceTab.kt`）：对话顶栏透明、叠加模式、历史与画中画图标色——**AI 对话专属**。
2. **排版调整**（`apps/android/src/main/java/com/kiyori/feature/settings/screens/LayoutAdjustmentSettingsScreen.kt`）：全部 5 项参数（行高、字距、段距、对话左右边距、设置按钮右边距）均属于 `ChatLayoutProfile` 并只作用于 AI 对话 Markdown 渲染——**AI 对话专属**。
3. **全局显示**（`apps/android/src/main/java/com/kiyori/feature/settings/screens/GlobalDisplaySettingsScreen.kt`）：内部 3 个分区塞入了 23 个跨领域偏好项，**仅有 2 项属于全软件外观**，其余 21 项全属于智能体各领域（详见第 5 节完整迁移表）。
4. **语言**（`apps/android/src/main/java/com/kiyori/feature/settings/screens/LanguageSettingsScreen.kt`）：跟随系统或指定应用语言——**全软件全局**。

### 埋藏过深或缺失设置入口的七大核心 AI 能力

| 能力 | 当前真实源码位置 | 当前可达性问题 |
| --- | --- | --- |
| 扩展 | `apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageManagerScreen.kt`（路由 `Screen.Packages`） | 仅能从 AI 侧滑抽屉进入；`toolPkgHookTimeoutSeconds` 与 `visitWebWaitSeconds` 被孤立放在「全局显示」 |
| 控屏 | `apps/android/src/main/java/com/kiyori/runtime/extensions/plugins/screencontrol/NativeScreenControlPlugin.kt`、`PhoneAutomationTaskLogStore.kt`、`GlobalDisplaySettingsScreen.kt`（第 3 分区）、`FunctionalConfigScreen.kt`（`UI_CONTROLLER`） | 无独立设置页，虚拟屏、码率、截图质量/格式/缩放、状态指示器、无障碍模式全部散落在「全局显示」 |
| 子智能体 | `apps/android/src/main/java/com/kiyori/feature/chat/components/SubagentSettingsSheet.kt`（`SubagentSettingsContent`） | 在设置中仅作为一行小卡片藏在 `ContextSummarySettingsScreen.kt` 第 4 个 Tab（第 1014–1063 行），极难发现 |
| 记忆 | `apps/android/src/main/java/com/kiyori/feature/knowledge/screens/dialogs/MemoryLibrarySettingsSheet.kt`、`MemoryScreen.kt`（路由 `Screen.MemoryBase`） | 只能先进入记忆库再点右上角抽屉配置；设置首页与设置搜索完全不可达 |
| 终端与 Linux 环境 | `libraries/terminal/src/main/java/com/ai/assistance/operit/terminal/ui/SettingsScreen.kt`、`SetupScreen.kt`、`SSHConfigScreen.kt`、`TerminalFontConfigManager.kt`、`VirtualKeyboardConfigManager.kt`、`apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ToolboxScreen.kt`（`TerminalToolScreen`） | 包含 Ubuntu rootfs / 开发工具链安装、APT/PIP/NPM/Rust 镜像源、SSH 远程配置、本机 FTP 文件服务、共享 `/tmp`、Root `chroot` 挂载、终端字体/帧率/虚拟键盘与缓存清理，但目前只能先打开终端工具再点右上角齿轮，**设置首页和设置搜索完全找不到** |
| 环境变量 | `apps/android/src/main/java/com/kiyori/data/preferences/EnvPreferences.kt`、`apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageEnvironmentVariablesSheet.kt`、`PackageEnvironmentVariablesPolicy.kt` | 统一承载全局环境变量与包级凭据（OpenAI 搜索 API Key、DeepSeek 搜索 API Key、远程电脑 `WINDOWS_AGENT_*`、和风天气 `QWEATHER_*`、各类脚本包与 MCP 环境变量），但目前只藏在扩展页内弹层，**设置里没有独立入口也搜不到** |
| 工作流 | `apps/android/src/main/java/com/kiyori/feature/workflows/screens/WorkflowListScreen.kt`、`WorkflowScheduler.kt`（路由 `Screen.Workflow`） | 承载 AI 定时触发与多节点自动化编排，目前仅在 AI 侧滑抽屉有入口，未纳入「设置 → 智能体」能力目录与搜索 |

### 全仓其余 AI 关联设置归属边界核对（避免重复或错位）

除上述内容外，全仓还存在若干与 AI 协作相关的独立模块，按 `CONTEXT.md` 的唯一所有权边界明确处理方式：

| 模块 | 现有唯一归属 | 在「设置 → 智能体」中的处理方式 |
| --- | --- | --- |
| AI 账号（Codex / Antigravity / DeepSeek / 豆包） | 「设置 → 我的账号」（`KiyoriAccountConnectionsSettingsPage`） | 保持「我的账号」作为账号凭据唯一中心；在「智能体 → Codex / Antigravity / DeepSeek Harness」详情页内提供直达登录/管理跳转 |
| Codex / Antigravity 宿主工具连接 | `EngineToolConnectionPage.kt`（`Screen.EngineToolConnection` / `AntigravityToolConnection`） | 保持归属对应智能体详情页及「扩展 → 插件」内，不另建平行开关 |
| 语音合成（TTS）/ 语音转文字（STT） | 工具箱语音配置 owner（`TtsSettingsScreen.kt` / `SpeechToTextSettingsScreen.kt`） | 不转移 owner；在「设置 → 智能体 → 通用 → 语音与唤醒」中提供快捷跳转入口，用户一站找齐语音配置 |
| 对话历史治理与数据备份 | 「设置 → 数据备份」（`ChatBackupSettingsScreen.kt` / `ChatHistorySettingsScreen.kt`） | 保持在「数据备份」一级入口，不搬迁 |
| 网络代理（Mihomo）与系统权限总览 | 「设置 → 更多功能」（`KiyoriMoreFeaturesSettingsPage.kt`） | 保持在「更多功能」一级入口；在「智能体 → AI → 权限」与「智能体 → 能力 → 控屏」中提供直达系统权限的快捷行 |
| 模型服务商站点（`TokenConfig`） | 工具箱（`TokenConfigWebViewScreen.kt` / `UrlConfigManager.kt`） | 仅保存网站快捷方式、不接管模型连接，保持在工具箱 |
| 本地图片生成（Nightmare / Anima） | 工具箱（`AnimaLocalGeneration` / `:nightmare` 进程） | 保持在工具箱设置，不混入智能体 |

## 术语体系与 UI 视觉规范（对齐 dsh-Go）

### 统一术语映射

| 旧文案 | 新文案 | 说明与兼容边界 |
| --- | --- | --- |
| 设置 → AI 助手 | 设置 → **智能体** | 修改 `KiyoriSettingsHomePage.kt` 入口文案与 `kiyori_ai_settings_title` 资源；搜索目录保留「AI 助手」别名 |
| 智能体运行时 / 引擎管理 | **智能体** | `EngineManagementPage` 标题改为「智能体」，目录分组改为「内置智能体 / 外部智能体」（或统一卡片列表），不改 `EngineId` 枚举值 |
| Kiyori 内置运行时 | **Kiyori**（内置智能体） | 副标题说明「自带 · 始终可用」，删除“运行时”措辞 |
| Codex / Antigravity / DeepSeek Harness 运行时 | **Codex** / **Antigravity** / **DeepSeek Harness** 智能体 | 页面说明与状态提示统一称“智能体”或“配套组件” |
| 界面定制 → 全局显示 | **退役拆分** | 拆散迁入智能体各专属页及瘦身后的界面定制；保留兼容搜索别名与深链重定向 |

### 视觉与组件规范（1:1 复刻 dsh-Go）

对照 `dsh-Go: app/lib/ui/settings/settings_widgets.dart` 与 Kiyori 现有 `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsUi.kt`、`KiyoriSettingsLayoutRegressionTest.kt` 契约，在 Kiyori 原生 Compose 中沉淀统一组件（建议抽至 `KiyoriSettingsUi.kt` 或新文件 `KiyoriAgentSettingsPrimitives.kt`）：

| 视觉维度 | dsh-Go 原规范 | Kiyori Compose 落地规范 |
| --- | --- | --- |
| 顶栏与顶部区 | 大标题「设置」+ 顶部胶囊搜索框（`SearchCapsuleButton`）；无多余模型概览卡 | `KiyoriCollapsingSettingsPage(title = "智能体")` + 紧凑胶囊 `AssistantSearch`；**直接删除原 `chat_assignment` 当前对话模型卡片** |
| 分组容器 | `SettingsSection`：**组标题外置在圆角卡片上方**（左缩进 `24dp`，与卡片间距 `8dp`），组间垂直间距 `24dp`，底部可选单行 `footer` 脚注 | 新增 `KiyoriHubSettingsSection(title, footer, content)`：外置 `labelMedium` / `bodySmall` 次级色组标题（`padding(start = 24.dp, bottom = 8.dp)`），卡片水平外边距 `16dp`，卡片间距 `20.dp`，底部可选说明文字 |
| 图标着色 | `SettingsHues`：**同组所有行共享同一种浅色圆形底（`32dp`）+ 深色图标（`18dp`）** | 一级页按分组固定单个 `KiyoriSemanticTone`：AI 组 `BLUE`、能力组 `GREEN`（或 `CYAN`）、外观组 `PURPLE`、通用组 `ORANGE`（或 `CYAN`）；`CircleShape` 32dp 容器 + 18dp 图标 |
| 二级页图标 | `SettingsLineIcon`：`20dp` 无圆底线性图标（`onSurfaceVariant`），突出主次层级 | 在行组件中新增 `tinted: Boolean = true` 参数，一级枢纽传 `true`，二级详情页默认 `false` |
| 行高与对齐 | 单行 `minHeight = 52dp`，含副标题 `64dp`，左右内边距 `16dp`，图标与标题间距 `12dp`，行内分割线左缩进对齐标题 | `minHeight = 52.dp`（无副标题）/ `64.dp`（有副标题），遵守大字体自动增高与无障碍触控下限（`>= 48dp`）；保留 `KiyoriSettingsLayoutRegressionTest` 全部断言 |
| 右侧实时状态 | 每行右侧展示当前状态值（次级色 / 风险项用警告或错误色）+ `>` 箭头；高频开关直接内联 `Switch` 整行可点 | `value: String?` 与 `valueTone: KiyoriSemanticTone?`（常规次级色、风险态 `ORANGE`/`RED`、就绪态按需点缀）；开关行复用 `Role.Switch` 整行切换 |
| 宽屏约束 | 结合 `Operit2` 宽屏体验 | 大屏/平板居中约束最大内容宽度（如 `widthIn(max = 720.dp)`），避免长行左右跨度过大 |

## 重构后「设置 → 智能体」信息架构全景

### 一级枢纽页总览（`KiyoriAgentSettingsPage`，替代 `KiyoriAiAssistantSettingsPage`）

```text
设置 → 智能体
┌──────────────────────────────────────────────────────┐
│  🔍 搜索智能体设置（模型、终端、环境变量、控屏、记忆…）  │
└──────────────────────────────────────────────────────┘

  AI                                       [同组同色: BLUE]
┌──────────────────────────────────────────────────────┐
│ (○) 模型                                  3 个服务商 › │
│ (○) 智能体                                    Kiyori › │
│ (○) 权限                                    按需询问 › │
│ (○) 个性化                                默认角色卡 › │
└──────────────────────────────────────────────────────┘

  能力                                    [同组同色: GREEN]
┌──────────────────────────────────────────────────────┐
│ (○) 扩展                                 12 个已启用 › │
│ (○) 控屏                                      已就绪 › │
│ (○) 子智能体                           深度 2 · 并发 3 › │
│ (○) 记忆                                  自动更新开 › │
│ (○) 终端与环境                         Ubuntu · 已就绪 › │
│ (○) 环境变量                               已配置 6 项 › │
│ (○) 工作流                                  3 个流程 › │
└──────────────────────────────────────────────────────┘

  外观                                   [同组同色: PURPLE]
┌──────────────────────────────────────────────────────┐
│ (○) 对话样式与方案库                       气泡 · 方案 › │
│ (○) 对话背景                                  未设置 › │
│ (○) 输入框与顶栏                           智能体样式 › │
│ (○) 对话排版                                行高 1.4x › │
│ (○) 折叠工具调用过程                            全部 › │
└──────────────────────────────────────────────────────┘

  通用                                   [同组同色: CYAN]
┌──────────────────────────────────────────────────────┐
│ (○) 对话与输入                        Enter 发送 · 关 › │
│ (○) 语音与唤醒                           「开始对话」 › │
│ (○) 通知与提醒                                已开启 › │
│ (○) 后台保活                                 [ 开关 ] │
│ (○) 产物存储                                Download › │
│ (○) 局域网与自动化                            未运行 › │
│ (○) 用量与费用                              查看统计 › │
└──────────────────────────────────────────────────────┘
```

说明：

- 顶部搜索框输入关键词后，即时切换为扁平匹配结果列表（复用 `AssistantSearch` 与 `AssistantNoMatches`），覆盖全部 4 组及其子页内关键设置项，同时保留“AI 助手 / 运行时 / 全局显示 / Waifu / Ubuntu / SSH / env / 搜索 Key”等旧称与高频别名。
- 右侧摘要值全部来自现有只读 Flow / 本地状态快照，不触发额外网络请求。

### 卡片一：AI

#### 1. 模型（`Screen.ModelConfig`）

- **复用源码**：`apps/android/src/main/java/com/kiyori/feature/settings/screens/ModelConfigScreen.kt` 及 `sections/` 下现有组件。
- **职责**：集中管理所有自定义 API 服务商、API Key 池、端点与协议、模型列表、默认生成参数、自定义请求头、连接测试，以及本地 MNN / llama.cpp 模型下载管理（`MnnModelDownloadScreen.kt`）。
- **定位说明**：API 渠道与本地模型不仅驱动 Kiyori 主对话，也同时服务于总结、记忆嵌入/抽取、多模态识别、AI 控屏（`UI_CONTROLLER`）与语音专属模型，因此放在卡片一首行作为高频直达入口（与 `dsh-Go` 的 `AI → 模型` 一致；备选合并方案见第 9 节决策点 1）。

#### 2. 智能体（`Screen.EngineManagement` 重构为 `AgentDirectoryPage`）

参照 `dsh-Go: app/lib/ui/remote/agents_page.dart` 重构 `EngineManagementPage.kt`：

- **分组 1：默认智能体**（新建对话时默认选用的智能体，支持「Kiyori / Codex / Antigravity / DeepSeek Harness」或「跟随上次使用」，底部提示“已有对话保持各自绑定，空白对话可在输入框模型胶囊一键切换”）。
- **分组 2：可用智能体**（统一采用 `RuntimeStatusProjection` 单一真源 + 品牌语义色，彻底消除“独立运行时”措辞）：
  - **Kiyori**（副标题：`自带 · 始终可用`；状态徽章 `[默认]` / `[使用中]`；点击进入 **Kiyori 智能体专属页**）。
  - **Codex**（副标题：版本 + 登录账号/工作区或待配置原因；右侧状态点 + `>`；点击进入 `CodexSettingsPage`）。
  - **Antigravity**（副标题：CLI 版本 + Google 账号与模型数量；右侧状态点 + `>`；点击进入 `AntigravityAccountPage`）。
  - **DeepSeek Harness**（副标题：本机连接与协议验证摘要；右侧状态点 + `>`；点击进入 `DshRuntimePage`）。

**重点重排：「设置 → 智能体 → AI → 智能体 → Kiyori」（重构 `KiyoriRuntimePage.kt`）**

把**仅适用于 Kiyori 且与模型、上下文、推理执行直接相关**的全部配置集中整合到 Kiyori 专属页，按职责分为四组：

| 分组 | 内部项 | 对应现有能力 / Owner | 重排改进点 |
| --- | --- | --- | --- |
| 顶部概览 | Kiyori 智能体状态与当前主对话模型 | `FunctionalConfigManager`（`FunctionType.CHAT`）+ `ModelConfigManager` | 简洁展示当前默认对话模型与所属配置名，点按直接切换主对话模型或进入模型配置 |
| 模型与分配 | 1. **模型与 API**<br>2. **功能模型分配** | `ModelConfigScreen`、`FunctionalConfigScreen` | 将所有模型分配（对话、总结、记忆、多模态、文件绑定等）收拢在 Kiyori 下，不再散落在顶层首页 |
| 上下文与总结 | 1. **上下文窗口与自动总结**<br>2. **历史媒体保留** | 拆解重构 `ContextSummarySettingsScreen.kt`（原 Tab 0、Tab 1、Tab 2） | 移除原先硬塞在第 4 Tab 的子智能体入口；聚焦 Kiyori 自身的窗口大小、触发比例/Token 阈值、条数触发、自定义总结规则与图片/媒体保留轮数 |
| 执行上限 | **单对话请求上限**（内联分段选择器：`15 / 25 / 50 / 100 / 无限制`） | 原 `ContextSummarySettingsScreen.kt` 第 960–1011 行 `ChatRequestLimitSection`（owner：`ApiPreferences.chatRequestLimitFlow`） | 从上下文页深层 Tab 解放出来，直接放在 Kiyori 专属页作为清晰的一行分段控件 |
| 历史授权（条件） | **管理历史授权** | 仅 `hasPlan`（旧 ChatGPT 套餐遗留授权）为真时显示 | 保持现有条件渲染逻辑不变 |

**外部智能体页面同步微调**：

- `CodexSettingsPage.kt`：将文案中的“运行时”统一为“智能体 / 配套组件”；移除底部重复的「全局工具权限」链接（已统一收归卡片一「权限」）。
- `AntigravityAccountPage.kt`：统一顶部副标题与提示文案中的“官方运行时”为“Antigravity 智能体”。
- `DshRuntimePage.kt`：统一标题说明与“运行环境”为“DeepSeek Harness 智能体（实验）”，保持 `RuntimeStatusProjection.projectDsh` 单一状态真源。

#### 3. 权限（升级 `ToolPermissionSettingsScreen.kt` 为统一权限中心）

参照 `dsh-Go: app/lib/ui/features/permission_page.dart` 的清晰层级，整合 AI 工具审批与系统执行权限：

- **分组 1：工具调用默认策略**（复用 `ToolPermissionSystem.masterSwitchFlow`：`允许 / 询问 / 禁止`，选「允许」时给明确高风险色提示）。
- **分组 2：单项工具例外规则**（保留现有搜索、按级别筛选胶囊、展开覆盖与恢复默认逻辑）。
- **分组 3：设备与系统执行**
  - **控屏操作权限与保护**：右侧展示无障碍/控屏状态，点击直达「能力 → 控屏」。
  - **系统权限管理**：直达 `KiyoriSettingsRoute.PERMISSIONS`（集中查看通知、存储、无障碍、Shizuku、Root 状态）。
  - **Root 命令执行策略**（仅当 `AndroidPermissionPreferences.preferredPermissionLevelFlow == ROOT` 时显示，**从原 `GlobalDisplaySettingsScreen.kt` 迁入**）：`rootExecutionMode`（自动 / 强制 libsu / 强制 exec）与 `customSuCommand`。

#### 4. 个性化（新建聚合页 `KiyoriAgentPersonalizationPage.kt`）

参照 `dsh-Go: app/lib/ui/settings/personalization_page.dart` 的三段式结构，把原分散在总览页和全局显示中的全部个性化设置收拢为一页：

| 分组 | 控件 / 入口 | 数据 Owner 与现有页面 |
| --- | --- | --- |
| 关于你 | **个人偏好与用户档案**（右侧显示称呼或 `user.md` 摘要） | 合并 `UserPreferencesSettingsScreen.kt`（`user.md`）+ 原 `GlobalDisplaySettingsScreen.kt` 中的 `DisplayPreferencesManager.globalUserName`（在用户资料页顶部新增「称呼」字段，彻底统一） |
| 回答表现 | 1. **可视化回答**（**内联开关**，开启后下方展开密度选择：`精简 / 自动 / 丰富`）<br>2. **拟人回复与表情**（右侧显示 `已开启 / 未开启`） | 1. **从原 `GlobalDisplaySettingsScreen.kt` 迁入**，继续委托 `NativeVisualAnswerPlugin.setEnabledAsync` / `setDensityAsync` 与 `DisplayPreferencesManager`<br>2. 复用 `WaifuModeSettingsScreen.kt`（含分句节奏、标点、自定义提示词、自拍与 `CustomEmojiManagementScreen.kt`） |
| 角色与形象 | 1. **角色卡与提示词**（右侧显示当前生效角色/群组名）<br>2. **虚拟形象**（右侧显示当前形象名称） | 1. 复用 `ModelPromptsSettingsScreen.kt`（角色卡、群组、`TagMarketScreen.kt`、`PersonaCardGenerationScreen.kt`）<br>2. 复用 `KiyoriAvatarSettingsPage`（`KiyoriAssistantExperienceSettingsPages.kt` 第 103–249 行） |

### 卡片二：能力

#### 1. 扩展

- **主路径**：点击直接进入现有 `Screen.Packages`（`PackageManagerScreen.kt`），统一管理插件、ToolPkg、Skills、MCP 以及 Codex/Antigravity 宿主工具连接插件；返回遵循设置会话来源栈。
- **扩展运行参数收拢**：将原埋藏在 `GlobalDisplaySettingsScreen.kt`（第 364–413 行）的两项扩展级运行参数迁移至扩展管理页右上角「运行设置」底部抽屉，避免在设置目录多套一层壳：
  - `toolPkgHookTimeoutSeconds`（ToolPkg Hook 超时时间：1–60s，默认 10s）。
  - `visitWebWaitSeconds`（AI 访问网页等待时间：0–10s，默认 0s）。

#### 2. 控屏（新建独立页面 `KiyoriScreenControlSettingsPage.kt`）

对标 `dsh-Go: app/lib/ui/phone/phone_control_screen.dart`，将散落多处的 AI 控屏配置全部整合为唯一入口：

- **分组 1：状态与模型**
  - **控屏能力状态卡**：实时展示 `NativeScreenControlPlugin` 可用状态、无障碍 / 悬浮窗 / Shizuku 权限就绪情况，缺项一键跳转授权。
  - **控屏视觉模型（`UI_CONTROLLER`）**：展示当前绑定的模型名，未启用识图能力时用 `AssistantInlineBanner` 醒目提示；点击直达 `FunctionalConfigScreen` 并定位至 `UI_CONTROLLER`。
- **分组 2：虚拟屏与接管方式**（全部从 `GlobalDisplaySettingsScreen.kt` 迁入，沿用原 owner）
  - **实验性虚拟屏小窗接管**（`DisplayPreferencesManager.enableExperimentalVirtualDisplay`）
  - **隐藏运行时任务视图**（`DisplayPreferencesManager.hideRuntimeTaskView`）
  - **虚拟屏视频码率**（`DisplayPreferencesManager.virtualDisplayBitrateKbps`：`1.5 / 3 / 5 / 10 / 20 Mbps`）
  - **控屏状态指示样式**（`floating_chat_prefs` → `status_indicator_style`：全屏彩虹边框 / 顶部提示条）
  - **UI 无障碍辅助模式**（`UserPreferencesManager.uiAccessibilityMode`）
- **分组 3：识屏截图质量**（全部从 `GlobalDisplaySettingsScreen.kt` 迁入）
  - **截图格式**（`DisplayPreferencesManager.screenshotFormat`：PNG / JPG）
  - **JPG 压缩质量**（仅 JPG 时显示，`screenshotQuality`：50%–100%）
  - **截图分辨率缩放**（`screenshotScalePercent`：50%–100%）
- **分组 4：记录与诊断**
  - **控屏操作日志**：查看 `PhoneAutomationTaskLogStore` 历史记录。
  - **UI 调试器**：快捷入口指向既有 `toolbox.ui_debugger`。

#### 3. 子智能体（新建独立页面 `KiyoriSubagentSettingsPage.kt`）

对标 `dsh-Go: app/lib/ui/engine_settings/subagent_settings_page.dart`：

- 直接复用已完善实现的 `SubagentSettingsContent`（`apps/android/src/main/java/com/kiyori/feature/chat/components/SubagentSettingsSheet.kt` 第 124 行），包装为标准独立设置页：
  - 委派限制：最大深度（`subagentMaxDepthFlow`）、最大并发（`subagentMaxConcurrentFlow`）。
  - 权限与审批默认：默认权限档位、默认审批模式、允许嵌套委派、仅写入询问只读豁免。
  - 执行预算：单轮最大步数、Token 上限、超时秒数、防死循环熔断开关。
  - 模型白名单：允许子智能体自主选模开关 + 按服务商分组的候选模型列表（保留“首次开启待选态、至少保留一个模型”的原子校验逻辑）。
- 同步从 `ContextSummarySettingsScreen.kt` 移除第 4 个 Tab 中的 `SubagentEngineSettingsEntrySection`（第 1014–1063 行），消除隐蔽双入口。
- 对话内 `SubagentSettingsDrawer` 继续复用同一份 `SubagentSettingsContent`，保持唯一状态所有者。

#### 4. 记忆（新建独立页面 `KiyoriMemorySettingsPage.kt`）

打通「设置 → 智能体 → 能力 → 记忆」直达闭环：

- **顶部快捷卡片**：**打开记忆库**（直达 `Screen.MemoryBase` / `MemoryScreen.kt`，右侧显示当前空间名与自动更新状态）。
- **配置主体**：从 `MemoryLibrarySettingsSheet.kt` 抽离共享内容组件 `MemoryLibrarySettingsContent`（供本页与记忆库抽屉复用同一份状态与校验，绝不复制两套逻辑）：
  - **自动记忆与提取**：`ApiPreferences.enableMemoryAutoUpdateFlow` 总开关、自动提取间隔分钟数、提取审核模式（先审后存 / 自动存入）、默认启动视图类型、自定义提取规则。
  - **检索与评分**：检索预设、关键词/标签/向量/图谱/认知权重、衰减半衰期、置顶优先与试搜模拟。
  - **云端嵌入与索引**：`CloudEmbeddingConfig`（端点校验、API Key 遮罩、模型名）、向量维度占用统计与索引重建进度。

#### 5. 终端与环境（新建宿主包装路由 `Screen.TerminalSettings`，零修改子模块）

对标 `dsh-Go` 的本机 Linux / 远程主机配置思路，彻底释放 Kiyori 内置 Ubuntu 终端的全部配置能力：

- **技术约束核验**：`libraries/terminal` 为独立锁定的 gitlink 子模块；经源码核验，`libraries/terminal/src/main/java/com/ai/assistance/operit/terminal/ui/SettingsScreen.kt`（第 71 行）已是公开独立 Composable：
  ```kotlin
  @Composable
  fun SettingsScreen(
      onBack: () -> Unit,
      onNavigateToSetup: () -> Unit,
  )
  ```
- **零改子模块接入方案**：
  - 在 `AiScreens.kt` 新增 `Screen.TerminalSettings`（`navItem = NavItem.Settings`、`usesEmbeddedSettingsTopBar = false` 因终端设置页自带紧凑顶栏，或由新建宿主包装页 `KiyoriTerminalEnvironmentPage.kt` 聚合两块入口）：
    - **直接承载终端设置全量能力**：字体大小/字体路径/字体名与目标帧率（`TerminalFontConfigManager`）、虚拟键盘按键行定制（`VirtualKeyboardConfigManager`）、APT/PIP/NPM/Rust 等包管理器镜像源（`sourceConfigs`）、本机 FTP 文件服务开关、SSH 远程配置与开关（`SSHConfigScreen` / `SSHConfigManager`）、共享 `/tmp`、Root `chroot` 挂载检查与卸载、缓存统计与清理。
    - **环境安装与工具链**：顶栏按钮直达 `Screen.TerminalSetup`（Ubuntu rootfs、Python、Node.js、开发工具链管理，`SetupScreen.kt` + `KiyoriEnvironmentCatalog`）。
  - 返回遵循设置来源栈，回到「设置 → 智能体」。

#### 6. 环境变量（新建独立页面 `KiyoriEnvironmentVariablesPage.kt`）

把原藏在 `PackageManagerScreen.kt` 弹层里的环境变量管理提升为一级设置能力，与扩展页共享唯一 owner `EnvPreferences`：

- **数据 Owner**：`apps/android/src/main/java/com/kiyori/data/preferences/EnvPreferences.kt`（`compareAndSetEnvs` 原子乐观锁提交，绝不产生半份凭据）。
- **UI 复用**：从 `apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageEnvironmentVariablesSheet.kt` 抽离共享内容层，既支持在扩展页抽屉内打开，也支持在「设置 → 智能体 → 能力 → 环境变量」作为完整全屏页面浏览、搜索、分类编辑与一键跳转网络代理：
  - **联网搜索包凭据**：OpenAI 搜索 API Key / 自定义端点、DeepSeek 搜索 API Key / 自定义端点。
  - **远程设备与服务**：远程电脑控制 `WINDOWS_AGENT_*`、和风天气 `QWEATHER_API_HOST` / `QWEATHER_API_KEY` / `QWEATHER_DEFAULT_CITY`。
  - **全局与扩展包级变量**：所有已安装 ToolPkg / 脚本包声明的 `EnvVarScope.GLOBAL` 与 `EnvVarScope.PACKAGE` 键值，以及自定义环境变量；敏感字段默认掩码显示，`ON_PAUSE` 自动隐藏。
- **右侧状态摘要**：展示「已配置 N 项」（统计 `EnvPreferences.getAllEnv().size`），绝不泄露任何键值明文。

#### 7. 工作流（直达 `Screen.Workflow`）

- 复用现有 `apps/android/src/main/java/com/kiyori/feature/workflows/screens/WorkflowListScreen.kt` 与 `WorkflowRepository` / `WorkflowScheduler`。
- 右侧显示当前工作流总数或启用中的定时工作流数；返回遵循设置会话来源栈。

### 卡片三：外观（AI 对话页专属视觉）

将原 `ThemeSettingsScreen.kt`（后 5 个 Tab）、`LayoutAdjustmentSettingsScreen.kt` 以及 `GlobalDisplaySettingsScreen.kt` 中的工具折叠模式全部迁移并重组为 5 个清晰入口：

| 入口行 | 承接源码与偏好 Owner | 组织方式 |
| --- | --- | --- |
| **对话样式与方案库** | `ThemeSettingsChatTab.kt` + `ThemeSchemesTab.kt` + `ThemeSchemeStore.kt`（`UserPreferencesManager`） | 独立子页 `KiyoriChatStyleSettingsScreen`：顶部 `AssistantSections` 双分区「样式与气泡 / 方案库」，保留实时预览、角色卡绑定说明、气泡材质/九宫格图、头像与消息元信息开关 |
| **对话背景** | `ThemeSettingsBackgroundTab.kt`（`UserPreferencesManager`） | 独立子页 `KiyoriChatBackgroundSettingsScreen`：角色卡绑定说明、图片/视频背景选择与裁剪、透明度、模糊半径、视频静音与循环，离场正确释放 `ExoPlayer` |
| **输入框与顶栏** | `ThemeSettingsInputTab.kt` + `ThemeSettingsInterfaceTab.kt`（`UserPreferencesManager`） | 独立子页 `KiyoriChatChromeSettingsScreen`：上段输入栏实时预览 + 样式（经典/智能体）+ 悬浮/透明/玻璃材质；下段对话顶栏透明、叠加模式与历史/画中画图标色 |
| **对话排版** | `LayoutAdjustmentSettingsScreen.kt`（`UserPreferencesManager.chatLayoutProfile`） | 保持现有实时 Markdown 预览、三预设（紧凑/默认/阅读）、5 项滑块、并发冲突保护与退出未保存确认 |
| **折叠工具调用过程** | `DisplayPreferencesManager.toolCollapseMode`（`READ_ONLY` / `ALL` / `FULL`） | 在「外观」卡片上直接作为一行展示当前值，点按弹出 `KiyoriModalBottomDrawer` 单选即生效（对标 `dsh-Go` 的「完成后收起过程」） |

### 卡片四：通用（智能体基础交互、语音、后台与服务）

| 入口行 | 承接源码与偏好 Owner | 说明 |
| --- | --- | --- |
| **对话与输入** | 新建轻量页面 `KiyoriAgentInteractionSettingsPage.kt`，承接原 `GlobalDisplaySettingsScreen.kt` 4 项：`startWithNewChat`、`enableEnterToSend`、`convertLongPastedTextToFile` + `longPastedTextFileThreshold`、`ApiPreferences.keepScreenOnFlow` | 归类清晰，均为对话启动、输入行为与常亮体验 |
| **语音与唤醒** | 复用 `KiyoriVoiceWakeupSettingsPage`（`WakeWordPreferences`），底部增加轻量关联卡片快捷跳转到工具箱唯一 owner 的 **语音合成（TTS）**（`TtsSettingsScreen`）与 **语音转文字（STT）**（`SpeechToTextSettingsScreen`） | 对标 `dsh-Go` 的「通用 → 语音」，一站管理唤醒词、声纹模板、语音专属模型及朗读/转写服务（备选放入卡片二「能力」见第 9 节决策点 3） |
| **通知与提醒** | 新建轻量页面 `KiyoriAgentNotificationSettingsPage.kt`，承接原 `GlobalDisplaySettingsScreen.kt` 3 项：`enableReplyNotification`、`enableReplyNotificationSound`、`enableReplyNotificationVibration` | 对标 `dsh-Go` 的「通知」页，总开关关闭时展示提示横幅并禁用子开关 |
| **后台保活** | **内联开关行**（直接放卡片上，省去二级跳转），写入 `DisplayPreferencesManager.enableBackgroundKeepAlive` 并调用 `AIForegroundService.refreshBackgroundKeepAlive(context)` | 对标 `dsh-Go` 的「后台运行」，高频单开关零多余层级 |
| **产物存储** | 复用 `ArtifactStorageSettingsScreen.kt`（`KiyoriArtifactStoragePolicy`） | 管理 AI 生成产物默认保存位置 |
| **局域网与自动化** | 复用 `ExternalHttpChatSettingsScreen.kt`（`ExternalHttpApiPreferences` + `AIForegroundService.externalHttpState`） | 右侧实时展示监听端口（如 `:8080`）或「未运行」 |
| **用量与费用** | 复用 `TokenUsageStatisticsScreen.kt` | 右侧提示查看统计；同时可在「AI → 模型」页保留快捷入口 |

## 「设置 → 界面定制」全软件瘦身方案

### 完整归属迁移总表（确保零遗漏）

| 原页面与字段 | 状态 Owner | 迁移去向 | 原因 |
| --- | --- | --- | --- |
| 快捷明暗模式（跟随系统/浅色/深色） | `UserPreferencesManager.useSystemTheme` / `themeMode` | **保留：设置 → 界面定制** | 全软件主题模式 |
| 应用语言 | `LocaleUtils` / `AppCompatDelegate` | **保留：设置 → 界面定制 → 应用语言** | 全软件语言 |
| 全局字体与字号缩放 | `UserPreferencesManager.useCustomFont` / `fontType` / `systemFontName` / `customFontPath` / `fontScale` | **保留：设置 → 界面定制 → 全局字体** | 全软件字体与缩放 |
| 隐藏系统状态栏 | `UserPreferencesManager.statusBarHidden` | **保留：设置 → 界面定制 → 界面与动效（内联开关）** | 全软件窗口沉浸 |
| 页面切换导航动画 | `DisplayPreferencesManager.enableNavigationAnimation` | **保留：设置 → 界面定制 → 界面与动效（内联开关）** | 全软件导航动效 |
| 显示帧率浮标（FPS） | `DisplayPreferencesManager.showFpsCounter` | **保留：设置 → 界面定制 → 界面与动效（内联开关）** | 全软件性能浮标 |
| `ThemeSettingsTabs`: `CHAT` / `SCHEMES` | `UserPreferencesManager` + `ThemeSchemeStore` | **迁至：设置 → 智能体 → 外观 → 对话样式与方案库** | 仅作用于 AI 对话页 |
| `ThemeSettingsTabs`: `BACKGROUND` | `UserPreferencesManager` | **迁至：设置 → 智能体 → 外观 → 对话背景** | 仅作用于 AI 对话页 |
| `ThemeSettingsTabs`: `INPUT` / `INTERFACE` | `UserPreferencesManager` | **迁至：设置 → 智能体 → 外观 → 输入框与顶栏** | 仅作用于 AI 对话页 |
| `LayoutAdjustmentSettingsScreen`（5 项排版参数） | `UserPreferencesManager.chatLayoutProfile` | **迁至：设置 → 智能体 → 外观 → 对话排版** | 仅作用于 AI 对话 Markdown |
| `GlobalDisplay`: `toolCollapseMode` | `DisplayPreferencesManager` | **迁至：设置 → 智能体 → 外观 → 折叠工具调用过程** | 仅作用于 AI 对话消息流 |
| `GlobalDisplay`: `enableVisualAnswers` / `visualAnswerDensity` | `DisplayPreferencesManager` + `NativeVisualAnswerPlugin` | **迁至：设置 → 智能体 → AI → 个性化** | AI 回答呈现风格 |
| `GlobalDisplay`: `globalUserName` | `DisplayPreferencesManager` | **迁至：设置 → 智能体 → AI → 个性化 → 个人偏好** | 与 `user.md` 合并 |
| `GlobalDisplay`: `uiAccessibilityMode` / `enableExperimentalVirtualDisplay` / `hideRuntimeTaskView` / `virtualDisplayBitrateKbps` / `statusIndicatorStyle` / `screenshotFormat` / `screenshotQuality` / `screenshotScalePercent` | `DisplayPreferencesManager` + `UserPreferencesManager` + `floating_chat_prefs` | **迁至：设置 → 智能体 → 能力 → 控屏** | 全部属于 AI 控屏能力 |
| `GlobalDisplay`: `toolPkgHookTimeoutSeconds` / `visitWebWaitSeconds` | `DisplayPreferencesManager` | **迁至：设置 → 智能体 → 能力 → 扩展（运行设置）** | 属于扩展与联网工具行为 |
| `GlobalDisplay`: `startWithNewChat` / `enableEnterToSend` / `convertLongPastedTextToFile` / `longPastedTextFileThreshold` / `keepScreenOn` | `DisplayPreferencesManager` + `UserPreferencesManager` + `ApiPreferences` | **迁至：设置 → 智能体 → 通用 → 对话与输入** | 属于智能体对话交互 |
| `GlobalDisplay`: `enableReplyNotification` / `Sound` / `Vibration` | `DisplayPreferencesManager` | **迁至：设置 → 智能体 → 通用 → 通知与提醒** | 属于智能体回复提醒 |
| `GlobalDisplay`: `enableBackgroundKeepAlive` | `DisplayPreferencesManager` + `AIForegroundService` | **迁至：设置 → 智能体 → 通用 → 后台保活** | 属于智能体后台服务 |
| `GlobalDisplay`: `rootExecutionMode` / `customSuCommand` | `AndroidPermissionPreferences` | **迁至：设置 → 智能体 → AI → 权限 → 设备与系统执行** | 属于高危设备执行权限 |

### 重构后「设置 → 界面定制」页面结构

```text
设置 → 界面定制（全软件全局）

  外观模式
┌────────────────────────────────────────────────────┐
│   [ 跟随系统 ]      [ 浅色模式 ]      [ 深色模式 ]    │
└────────────────────────────────────────────────────┘

  显示与文字
┌────────────────────────────────────────────────────┐
│ (○) 应用语言                          跟随系统 · 中文 › │
│ (○) 全局字体                        系统默认 · 100% › │
└────────────────────────────────────────────────────┘

  界面与动效
┌────────────────────────────────────────────────────┐
│ (○) 隐藏系统状态栏                           [ 开关 ] │
│ (○) 页面切换导航动画                         [ 开关 ] │
│ (○) 显示帧率浮标（FPS）                      [ 开关 ] │
└────────────────────────────────────────────────────┘

  说明：AI 对话页的气泡、背景、输入框、顶栏与排版设置已归入
  「设置 → 智能体 → 外观」。
```

### 旧页面退役与重置按钮拆分边界

- **退役 `GlobalDisplaySettingsScreen.kt`**：待全部 23 项完成迁移并通过测试后移除原三分区页面；原本“一键重置全部显示设置”会跨领域误清控屏、通知、Root 命令等毫不相干的偏好，重构后改为在「控屏」「对话与输入」「对话样式」各自页面内提供**作用域精确的局部重置**。
- **拆分 `ThemeSettingsScreen.kt`**：原 7-Tab 壳页按全软件与 AI 对话清晰拆分——全软件只保留「全局字体」独立页（直接复用 `ThemeSettingsFontTab`）；AI 对话拆为「对话样式与方案库」「对话背景」「输入框与顶栏」三个独立清晰子页，避免用户在 7 个横向滚动 Tab 中反复翻找。同时保持 `ThemeSettingsShared.saveThemeSettingsWithCharacterCard` 角色卡绑定写入逻辑完全不变。
- **兼容路由与负一屏入口核对**：
  - `KiyoriMinusOnePage.kt`（第 192 行）快捷工具「外观」继续指向 `OPEN_APPEARANCE_SETTINGS`，定位到瘦身后的全局「界面定制」。
  - 若外部调用或旧深链触发 `KiyoriSettingsDetail.THEME_SETTINGS` / `GLOBAL_DISPLAY_SETTINGS`，在映射层平滑重定向到新的目标页，不抛未处理分支异常。

## 精确文件变更清单与架构约束

### 1. 路由、导航与入口层

| 文件路径 | 变更内容 |
| --- | --- |
| `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsHomePage.kt` | 第 154 行「AI 助手」改名为「智能体」（使用字符串资源）；同步无障碍与搜索入口文案 |
| `apps/android/src/main/java/com/kiyori/capability/settings/navigation/KiyoriSettingsDetail.kt` | 新增明细枚举：`AGENT_PERSONALIZATION`、`SCREEN_CONTROL_SETTINGS`、`SUBAGENT_SETTINGS`、`MEMORY_SETTINGS`、`TERMINAL_SETTINGS`、`ENV_VARIABLES_SETTINGS`、`WORKFLOW_SETTINGS`、`EXTENSION_SETTINGS`、`CHAT_STYLE_SETTINGS`、`CHAT_BACKGROUND_SETTINGS`、`CHAT_CHROME_SETTINGS`、`AGENT_INTERACTION_SETTINGS`、`AGENT_NOTIFICATION_SETTINGS`、`GLOBAL_FONT_SETTINGS`；标注并重定向废弃的 `GLOBAL_DISPLAY_SETTINGS` / `THEME_SETTINGS` |
| `apps/android/src/main/java/com/kiyori/app/ai/screens/AiScreens.kt` | 注册上述新增 `Screen` 对象（统一设置 `navItem = NavItem.Settings`、`usesEmbeddedSettingsTopBar = true`，其中 `TerminalSettings` 包装 `libraries/terminal` 公开 `SettingsScreen`）；更新 `Settings`、`EngineManagement`、`KiyoriRuntime`、`AppearanceSettings` 回调接线 |
| `apps/android/src/main/java/com/kiyori/app/KiyoriApp.kt` | 更新 `KiyoriSettingsDetail` → `Screen` 映射表（约第 1270–1310 行） |
| `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsSearchCatalog.kt` | 全量更新搜索路径（`设置 › 智能体 › AI/能力/外观/通用`）与中英文关键词，新增终端（Ubuntu / SSH / FTP / 镜像源 / 虚拟键盘 / chroot）、环境变量（env / 搜索 Key / WINDOWS\_AGENT / QWEATHER）、工作流、子智能体、控屏、记忆条目，保留全部旧称别名 |

### 2. 页面与 UI 原语层

| 操作 | 文件路径 | 职责说明 |
| --- | --- | --- |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsUi.kt` | 新增 `dsh-Go` 风格分组原语：`KiyoriHubSettingsSection`（组外标题 + 卡片 + 脚注）、`KiyoriHubSettingsRow`（一组一色 `32dp` 圆底图标 / 二级页 `20dp` 线性图标、52/64dp 行高、右侧值与告警色、内联开关变体） |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriApplicationSettingsPages.kt` | 重写 `KiyoriAiAssistantSettingsPage` 为 `KiyoriAgentSettingsPage`（4 卡片枢纽、移除顶部当前对话模型卡、接入扩展/控屏/子智能体/记忆/终端/环境变量/工作流等实时状态摘要）；瘦身 `KiyoriAppearanceSettingsPage` 为全软件外观中心 |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/EngineManagementPage.kt` | 改名「智能体」目录页，照抄 `dsh-Go: agents_page.dart` 视觉结构与默认智能体选择卡 |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriRuntimePage.kt` | 重排为 Kiyori 智能体专属页（概览、模型与 API、功能模型分配、上下文与总结、历史媒体保留、单对话请求上限、条件历史授权） |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/CodexSettingsPage.kt`、`AntigravityAccountPage.kt`、`DshRuntimePage.kt` | 统一“智能体”术语、清理 Codex 底部重复权限入口 |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAgentPersonalizationPage.kt` | 卡片一「个性化」聚合页（个人偏好、内联可视化回答开关与密度、拟人回复与表情、角色卡与提示词、虚拟形象） |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/settings/screens/UserPreferencesSettingsScreen.kt` | 顶部合并 `DisplayPreferencesManager.globalUserName` 编辑项，与 `user.md` 统一归属「个人偏好」 |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/settings/screens/ToolPermissionSettingsScreen.kt` | 底部增加「设备与系统执行」组（控屏快捷入口、系统权限入口、Root 条件下显示 `rootExecutionMode` 与 `customSuCommand`） |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/settings/screens/ContextSummarySettingsScreen.kt` | 移除第 4 Tab 中的 `SubagentEngineSettingsEntrySection` 与 `ChatRequestLimitSection`（两者已各归其位），收敛为纯粹的「上下文窗口 / 自动总结 / 历史媒体保留」 |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriScreenControlSettingsPage.kt` | 卡片二「控屏」完整独立设置页（权限就绪卡、`UI_CONTROLLER` 模型入口、虚拟屏/码率/状态条/无障碍、截图格式/质量/缩放、日志与 UI 调试器） |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSubagentSettingsPage.kt` | 卡片二「子智能体」独立设置页，直接复用 `SubagentSettingsContent` |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriMemorySettingsPage.kt` | 卡片二「记忆」独立设置页（顶栏打开记忆库 + 复用抽离的 `MemoryLibrarySettingsContent`） |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/knowledge/screens/dialogs/MemoryLibrarySettingsSheet.kt` | 抽离共享可组合项 `MemoryLibrarySettingsContent`，让设置页与记忆库底部抽屉共用唯一 UI 与提交逻辑 |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriTerminalEnvironmentPage.kt` | 卡片二「终端与环境」宿主包装页，直接挂载 `libraries/terminal` 的公开 `SettingsScreen(onBack, onNavigateToSetup)`（零修改子模块），并衔接 `Screen.TerminalSetup` 与 `KiyoriEnvironmentCatalog` |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriEnvironmentVariablesPage.kt` | 卡片二「环境变量」独立全屏管理页，复用抽离后的 `PackageEnvironmentVariablesContent` 与唯一 owner `EnvPreferences` |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageEnvironmentVariablesSheet.kt` | 抽离可复用内容组件，供扩展页抽屉与「设置 → 智能体 → 能力 → 环境变量」独立页共享同一套分组、校验、掩码与乐观锁提交流程 |
| 修改 | `apps/android/src/main/java/com/kiyori/feature/extensions/screens/PackageManagerScreen.kt` | 增加运行设置入口（底部抽屉），承载 `toolPkgHookTimeoutSeconds` 与 `visitWebWaitSeconds` |
| 新建 | `apps/android/src/main/java/com/kiyori/feature/settings/screens/ChatAppearanceSettingsScreens.kt` | 基于既有 `ThemeSettingsChatTab`、`ThemeSchemesTab`、`ThemeSettingsBackgroundTab`、`ThemeSettingsInputTab`、`ThemeSettingsInterfaceTab`、`ThemeSettingsFontTab` 拆分封装 4 个干净独立页（对话样式与方案库、对话背景、输入框与顶栏、全局字体） |
| 新建 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAgentGeneralSettingsPages.kt` | 卡片四「通用」下两个轻量页：`KiyoriAgentInteractionSettingsPage`（对话与输入）与 `KiyoriAgentNotificationSettingsPage`（通知与提醒） |
| 修改 | `apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAssistantExperienceSettingsPages.kt` | 在 `KiyoriVoiceWakeupSettingsPage` 底部增加指向 TTS / STT 唯一 owner 的便捷关联行 |
| 退役 | `apps/android/src/main/java/com/kiyori/feature/settings/screens/GlobalDisplaySettingsScreen.kt`、`ThemeSettingsScreen.kt` | 全部消费者迁移完成并确认无引用后移除旧壳页，保留被复用的 `theme/*Tab.kt`、`ThemeSchemeStore.kt` 与 `sections/` |

### 3. 唯一状态所有者守恒表

本重构严格遵守 `CONTEXT.md`“一个事实只有一个状态所有者”原则，**不新增第二份偏好存储、不改变既有 DataStore/SharedPreferences/Room 键名**：

| 领域 | 唯一状态所有者 | 所在路径 |
| --- | --- | --- |
| 模型配置与本地模型 | `ModelConfigManager` | `apps/android/src/main/java/com/kiyori/data/preferences/ModelConfigManager.kt` |
| 功能模型分配 | `FunctionalConfigManager` | `apps/android/src/compatibility/java/com/ai/assistance/operit/data/preferences/FunctionalConfigManager.kt` |
| 智能体状态与 Codex/Antigravity/DSH 绑定 | `EngineAssembly` / `RuntimeStatusProjection` / `DefaultConnectionDirectory` | `apps/android/src/main/java/com/kiyori/capability/engines/RuntimeArchitecture.kt` |
| 工具权限 | `ToolPermissionSystem` | `apps/android/src/main/java/com/kiyori/feature/permissions/ToolPermissionSystem.kt` |
| Root 执行策略 | `AndroidPermissionPreferences` | `apps/android/src/main/java/com/kiyori/data/preferences/AndroidPermissionPreferences.kt` |
| 环境变量（全局与工具包凭据） | `EnvPreferences` | `apps/android/src/main/java/com/kiyori/data/preferences/EnvPreferences.kt` |
| 终端字体、虚拟键盘、SSH 与环境源 | `TerminalFontConfigManager` / `VirtualKeyboardConfigManager` / `SSHConfigManager` / `SettingsViewModel` | `libraries/terminal/src/main/java/com/ai/assistance/operit/terminal/` |
| 工作流与定时调度 | `WorkflowRepository` / `WorkflowScheduler` | `apps/android/src/main/java/com/kiyori/data/repository/WorkflowRepository.kt` |
| 可视化回答 / 通知 / 虚拟屏 / 截图 / 保活 / 工具折叠 / 全局称呼 / Hook 超时 | `DisplayPreferencesManager` + `NativeVisualAnswerPlugin` | `apps/android/src/main/java/com/kiyori/data/preferences/DisplayPreferencesManager.kt` |
| 主题 / 字体 / 对话样式 / 方案库 / 排版 / 无障碍 / 长粘贴 | `UserPreferencesManager` + `ThemeSchemeStore` | `apps/android/src/main/java/com/kiyori/data/preferences/UserPreferencesManager.kt` |
| 子智能体 / 记忆自动更新 / 请求上限 / 屏幕常亮 / 媒体保留 | `ApiPreferences` | `apps/android/src/compatibility/java/com/ai/assistance/operit/data/preferences/ApiPreferences.kt` |
| 记忆检索与云端嵌入 | `MemorySearchSettingsPreferences` | `apps/android/src/main/java/com/kiyori/data/preferences/MemorySearchSettingsPreferences.kt` |
| 拟人回复与表情 | `WaifuPreferences` | `apps/android/src/main/java/com/kiyori/data/preferences/WaifuPreferences.kt` |
| 语音唤醒 | `WakeWordPreferences` | `apps/android/src/compatibility/java/com/ai/assistance/operit/data/preferences/WakeWordPreferences.kt` |
| 控屏状态指示器 | `floating_chat_prefs`（`SharedPreferences`） | 由 `KiyoriScreenControlSettingsPage` 继续直接读写同一键 `status_indicator_style` |

### 4. 多语言字符串资源同步范围

所有新增与改名文案必须进入字符串资源（不写死中文），并同步 7 语种目录（`values/`、`values-en/`、`values-es/`、`values-id/`、`values-ko/`、`values-ms/`、`values-pt-rBR/`）：

- `apps/android/src/main/res/values/strings.xml`（`kiyori_ai_settings_*`、`kiyori_appearance_settings_*`）
- `apps/android/src/main/res/values/kiyori_engines.xml`（术语“智能体运行时 → 智能体”）
- `apps/android/src/main/res/values/strings_settings_reimagined.xml`
- `apps/android/src/main/res/values/strings_assistant_workspace.xml`

## 分阶段串行实施路线与风险回滚

按可独立编译、可独立测试、低风险推进的原则分为 5 个阶段：

1. **阶段 1：共享视觉原语落地**
   - 在 `KiyoriSettingsUi.kt` 实现 `dsh-Go` 风格的 `KiyoriHubSettingsSection`、`KiyoriHubSettingsRow`、`KiyoriHubSwitchRow`（支持一组一色圆底徽章与二级页无圆底线性图标）。
   - 验证 `KiyoriSettingsLayoutRegressionTest` 全部布局与无障碍契约不受破坏。
2. **阶段 2：卡片一「AI」与「设置 → 智能体」主枢纽**
   - 设置首页「AI 助手」改名「智能体」；重写 `KiyoriAgentSettingsPage`（删除顶部当前对话模型卡片，搭建 4 卡骨架与实时状态摘要）。
   - 重构 `EngineManagementPage` 为「智能体」目录页；重排 `KiyoriRuntimePage`（整合模型与 API、功能模型分配、上下文与总结、历史媒体保留、单对话请求上限）。
   - 新建 `KiyoriAgentPersonalizationPage`（合并 `globalUserName` 到 `UserPreferencesSettingsScreen`，内联可视化回答开关与密度）；升级 `ToolPermissionSettingsScreen` 承接 Root 执行设置与控屏快捷入口。
   - 统一 `CodexSettingsPage`、`AntigravityAccountPage`、`DshRuntimePage` 术语。
3. **阶段 3：卡片二「能力」独立页面建设**
   - 新建 `KiyoriScreenControlSettingsPage`（收拢全部控屏偏好 + `UI_CONTROLLER` 快捷绑定 + 日志/调试器入口）。
   - 新建 `KiyoriSubagentSettingsPage`（复用 `SubagentSettingsContent`）并清理 `ContextSummarySettingsScreen` 中的旧入口。
   - 抽离 `MemoryLibrarySettingsContent` 并新建 `KiyoriMemorySettingsPage`（顶栏打开记忆库 + 全套记忆策略）。
   - 新建 `KiyoriTerminalEnvironmentPage`（挂载 `libraries/terminal` 公开 `SettingsScreen` + `TerminalSetup`，不修改子模块）。
   - 抽离 `PackageEnvironmentVariablesContent` 并新建 `KiyoriEnvironmentVariablesPage`（全局与包级环境变量独立入口）。
   - 接入 `Screen.Workflow` 工作流入口，并在 `PackageManagerScreen` 补齐扩展运行参数抽屉（`toolPkgHookTimeoutSeconds`、`visitWebWaitSeconds`）。
4. **阶段 4：卡片三「外观」、卡片四「通用」与「界面定制」彻底瘦身**
   - 拆分 `ThemeSettingsScreen` 为 4 个职责单一页面（对话样式与方案库、对话背景、输入框与顶栏、全局字体）；接入「折叠工具调用过程」至外观卡。
   - 新建 `KiyoriAgentInteractionSettingsPage` 与 `KiyoriAgentNotificationSettingsPage`，并在通用卡接入「语音与唤醒」（含 TTS/STT 跳转）、「后台保活」内联开关及产物存储、局域网自动化、用量统计。
   - 瘦身 `KiyoriAppearanceSettingsPage` 为全软件全局外观页，退役 `GlobalDisplaySettingsScreen.kt` 与旧 7-Tab `ThemeSettingsScreen.kt`。
5. **阶段 5：全局搜索、多语言、单测回归与 Debug APK 核验**
   - 全量更新 `KiyoriSettingsSearchCatalog.kt`（补齐新路径与全部旧称/高频别名）与 7 语种 XML 资源。
   - 更新并补齐定向单测、运行文档检查与串行 Debug APK 构建核验。

### 风险与回滚边界

- **路由返回栈风险**：在设置内进入 `Screen.Packages` / `Screen.MemoryBase` / `Screen.TerminalSettings` / `Screen.TerminalSetup` / `Screen.Workflow` 时，必须遵守 `KiyoriSettingsNavigationState` 与 `LocalKiyoriEmbeddedSettingsNavigation` 的来源保持语义，按返回键回到「设置 → 智能体」而非跳回 AI 对话首页或工具箱。
- **子模块只读边界**：`libraries/terminal` 为独立审查交付的 gitlink 子模块，本重构仅在主应用侧调用其公开 `SettingsScreen(onBack, onNavigateToSetup)` 与 `TerminalToolScreen(forceShowSetup = true)`，不混入未完成子模块改动。
- **凭据安全边界**：`KiyoriEnvironmentVariablesPage` 绝不将环境变量值写入 `rememberSaveable` 或日志，页面退后台（`ON_PAUSE`）自动恢复密码掩码，提交必须走 `EnvPreferences.compareAndSetEnvs` 原子校验。
- **角色卡主题绑定风险**：拆分 `ThemeSettingsScreen` 时，必须确保「对话样式与方案库」「对话背景」「输入框与顶栏」继续经由 `ThemeSettingsShared.saveThemeSettingsWithCharacterCard` 写入当前角色卡/群组，而「界面定制 → 全局字体 / 明暗 / 状态栏」继续仅写入全局偏好。
- **并发与生命周期风险**：`KiyoriChatBackgroundSettingsScreen` 离开时必须继续释放 `ExoPlayer`；`KiyoriMemorySettingsPage` 保存云端嵌入配置时保留未保存退出确认与 `ON_PAUSE` 密钥遮罩。
- **回滚策略**：因为不修改任何数据库 schema、DataStore 键名或备份格式，任意阶段均可通过 Git revert 安全回退，不会造成用户配置丢失或损坏。

## 验证矩阵与测试定位

### 受影响与需同步更新的现有 JVM 单测

| 测试文件 | 验证重点 |
| --- | --- |
| `apps/android/src/test/java/com/kiyori/app/ai/shell/KiyoriSettingsPagesTest.kt` | 设置首页入口改名「智能体」、四卡片结构与页面动作接线 |
| `apps/android/src/test/java/com/kiyori/app/ai/shell/KiyoriSettingsSearchTest.kt` | 新路径检索、旧称与高频别名（「AI 助手 / 运行时 / 全局显示 / Waifu / 子代理 / 控屏 / 记忆 / 终端 / Ubuntu / SSH / 环境变量 / env / 工作流」）命中正确目标 |
| `apps/android/src/test/java/com/kiyori/app/ai/shell/KiyoriSettingsLayoutRegressionTest.kt` | 52/64dp 行高、大字体增高、`AssistantSections` 与无障碍契约 |
| `apps/android/src/test/java/com/kiyori/app/ai/shell/KiyoriApplicationSettingsLocalizationTest.kt` | 中英文及 7 语种资源键完整性、无硬编码中文残留 |
| `apps/android/src/test/java/com/kiyori/app/KiyoriSettingsRouterLifecycleTest.kt` | 新路由往返、设置会话退出清理与来源保持 Back 栈 |
| `apps/android/src/test/java/com/kiyori/feature/settings/ThemeAndBackupSettingsContractTest.kt` | 拆分后的主题/方案库偏好写入边界与便携方案纯视觉约束 |
| `apps/android/src/test/java/com/kiyori/feature/settings/SettingsUiComplianceContractTest.kt` | 组件视觉 token、形状与输入框契约 |

### 建议新增单测

- `KiyoriAgentSettingsArchitectureTest`：断言「设置 → 智能体」4 张卡片的分组、一组一色语义、无顶部当前对话模型卡、Kiyori 详情页包含完整模型/功能/上下文/上限入口，以及能力卡包含扩展/控屏/子智能体/记忆/终端与环境/环境变量/工作流。
- `KiyoriAppearanceSplitContractTest`：断言「界面定制」不再挂载任何 AI 对话专属项，且 `GlobalDisplaySettingsScreen` 原有 23 项均已映射至对应新页面无遗漏。

### 收尾必跑命令（实施完成后执行）

```powershell
# 1. 定向 JVM 单元测试
.\gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.app.ai.shell.KiyoriSettings*" --tests "com.kiyori.app.ai.shell.KiyoriApplicationSettingsLocalizationTest" --tests "com.kiyori.app.KiyoriSettingsRouterLifecycleTest" --tests "com.kiyori.feature.settings.*" --no-daemon --console=plain

# 2. 文档结构与链接检查
.\.venv\Scripts\python.exe -B ci/script/check_documentation.py --repository .

# 3. 串行标准 Debug APK 构建与产物核验
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

### 现场验收边界（`verification_pending`）

以下项目在仅执行本地 JVM 测试与 Debug 构建后仍需标记 `verification_pending`，须在真机或模拟器现场复核：

- 窄屏（约 360–390 dp）与系统大字体（1.3x–1.5x）下 4 张卡片、右侧状态值与内联开关不截断、不重叠。
- 从「设置 → 智能体 → 能力 → 扩展 / 记忆 / 终端与环境 / 环境变量 / 工作流」进入后按系统返回键准确退回「设置 → 智能体」，不丢来源栈。
- 「终端与环境」中打开镜像源、SSH、虚拟键盘与环境安装页，修改后立即持久化并在终端会话生效。
- 「环境变量」中增改删除全局及包级变量，切换后台自动重新掩码，返回扩展页数据完全同步。
- 「控屏」页切换虚拟屏/码率/截图质量并跳转无障碍授权后状态实时刷新。
- 「外观」页切换角色卡对话背景视频、气泡玻璃材质、排版预览及方案库应用后返回对话页实时生效，离开背景页无媒体播放残留。
- 暗色模式、浅色模式与跟随系统切换下「一组一色」圆底徽章与二级页线性图标对比度清晰。

## 待确认决策清单

实施前需统一以下 4 个产品取舍，确认后直接进入阶段 1 开发：

1. **「AI → 模型」与「AI → 智能体 → Kiyori」的关系**：
   - **选项 A（推荐）**：卡片一「AI」首行保留「模型」直达服务商与本地模型池（高频刚需、与 `dsh-Go` 一致）；「智能体 → Kiyori」内同样保留「模型与 API」摘要入口，并集中编排「功能模型分配」「上下文与总结」「历史媒体保留」「单对话请求上限」。
   - **选项 B（绝对零重复）**：「AI → 模型」仅管服务商与本地模型；「智能体 → Kiyori」仅管功能模型分配、上下文与总结、单对话请求上限。
   - **选项 C（极致收拢）**：卡片一「AI」只保留「智能体 / 权限 / 个性化」，把「模型与 API」完全收进「智能体 → Kiyori」。
2. **是否保留第 4 张卡片「通用」**：
   - **选项 A（推荐）**：保留第 4 张卡片「通用」（收纳对话与输入、语音与唤醒、通知与提醒、后台保活、产物存储、局域网与自动化、用量与费用），与 `dsh-Go` 四卡视觉节奏完全一致。
   - **选项 B（严格 3 张卡片）**：仅留「AI / 能力 / 外观」，将交互/通知并入「外观」，将语音/后台保活/产物存储/局域网/用量并入「能力」或「更多功能」。
3. **「语音与唤醒」「工作流」「终端与环境」「环境变量」的卡片归属**：
   - 当前方案推荐：**扩展、控屏、子智能体、记忆、终端与环境、环境变量、工作流**归入卡片二「能力」；**语音与唤醒（含 TTS/STT 快捷跳转）**归入卡片四「通用」（与 `dsh-Go` 一致）。如希望「语音与唤醒」也放「能力」或把「环境变量 / 终端」放「通用」，可按偏好微调。
4. **卡片视觉风格**：
   - **选项 A（推荐）**：100% 复刻 `dsh-Go`（组标题外置卡片上方、一组一色圆底徽章、52dp/64dp 极简行、右侧实时值、二级页无圆底线性图标）。
   - **选项 B**：沿用 Kiyori 现行卡片内嵌蓝色标题样式，仅重组分组与内容。
