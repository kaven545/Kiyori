# Kiyori Material 设计系统

本合同定义原生 Android 的共用视觉和交互规则。状态与逐页验收由
[UI 专项](../../TODO/ui_style_unification/index.md)持有，不因本合同建立而视为所有页面已验收。
实现入口是 `com.kiyori.design.theme`、`com.kiyori.ui.components`，不另建平行主题库。

## 设计来源与兼容边界

自 2026-12-24 起，依据 [ADR 0010：`dsh-Go` 第一视觉与交互标准](../decisions/0010_dsh_go_visual_and_interaction_standard.md)，
`dsh-Go` 视觉与交互体系为 Kiyori 的第一视觉标准；Material 3 提供 Android 组件语义与无障碍底层，
Kiyori 产品合同决定能力、导航、数据与运行时所有权；同时严格保留 Android 至少 48dp 的触控目标、
TalkBack 语义、系统返回、IME 避让与既有业务边界。

既有 Operit 与旧 Kiyori 源码继续保留来源和许可证；它们不覆盖本合同。
浏览器允许中性 chrome，代码/终端允许等宽正文，图片/媒体预览保持内容原色，
这些都是内容语义差异，按钮、弹层、状态与触控仍遵守同一套规则。
内置阅读从2026-11-11起按用户要求采用Kiyori界面风格，宿主通过`ReaderDesign`注入纯颜色、
Typography与Shapes，阅读UI不另选独立引擎、玻璃材质或应用配色。独立进程、书源、书架、
正文个性化与数据继续由阅读owner管理；相关UI与业务证据由UI专项及阅读专项分别持有。
原生View子页通过同一APK中的`ReaderDesign.legacyTheme`注入宿主Material主题，
资源色值与Compose色板有合同测试；菜单/弹层继承已有Typography和Shapes。
从阅读打开的宿主权限设置使用应用根主题，继承用户主题和字体，不创建第二套偏好。

## 唯一主题与语义角色

`app.theme.KiyoriTheme` 读取原有偏好并解析主题、用户字体和字号；纯设计层
`design.theme.KiyoriTheme` 应用 `MaterialExpressiveTheme`、统一形状和动效。
设置与工具主题只投影语义角色或声明表单模式，不能再次指定绝对字号、重建默认色板或修改系统密度。

| 语义 | 颜色与组件 |
| --- | --- |
| 内容主画布 | `background` / `onBackground`；浅色为纯净白配深墨蓝文字（`#1E232E`），深色为深海石板（`#1C1F28`）配雾白文字（`#E6E9F0`），用于首页、对话和全屏搜索 |
| 普通顶底栏 | `surface` / `onSurface`；滚动不附加 `surfaceTint` 色调；媒体专用覆盖层除外 |
| 分组页面画布 | `KiyoriSurfaceColors.groupedPage`；浅色投影晨雾浅灰蓝（`surfaceContainer`，`#EEF1F9`），深色投影深海石板（`background`）；浏览器保留中性灰白画布，内置阅读进程的 Compose 与 View 统一使用 `KiyoriNeutralLight/DarkColorScheme` 中性预设 |
| 说明和元数据 | `onSurfaceVariant`（浅色 `#4F5562` / 深色 `#B6BBC5`），保留实际背景上的文字对比度 |
| 相关内容分组 | `surfaceContainerLow`（浅色 `#FFFFFF` / 深色 `#232730`）配 `0.5dp` 冷调发丝描边（`outlineVariant`）与 `0dp` 阴影，优先用间距；不为每一行增加独立卡片 |
| 浮层与菜单 | `surfaceContainerHigh` / `onSurface` |
| 首要操作 | `primary` / `onPrimary`，Filled Button |
| 次级强调 | `primaryContainer` / `onPrimaryContainer`，Tonal Button；协作规划与子智能体语义点缀使用低饱和暮紫 `tertiary` |
| 次要操作 | Outlined Button / Text Button |
| 错误 | 低饱和砖玫红 `error` / `errorContainer` / `onErrorContainer`，附可读原因与明确恢复路径 |
| 分隔与边界 | `outlineVariant`（`0.5dp` 发丝线）；字段边界使用 `outline`（≥3:1 对比度），不能用过浅描边替代必要状态标记 |
| 功能图标 | 既有语义色 owner；配对容器与实际对比度检查 |

表面按 `KiyoriSurfaceTier` 分层。下表每一对数值均按浅色、深色排列，表示颜色的不透明度。

| 层级 | 主要用途 | 填充 | 无模糊备用填充 | 可使用背景模糊 |
| --- | --- | --- | --- | --- |
| CHROME | 悬浮栏与输入条 | 70% / 72% | 96% / 97% | 按用户配置 |
| SHEET | 弹层与菜单 | 82% / 86% | 100% / 100% | 按用户配置 |
| CARD | 静态内容组 | 62% / 5% | 72% / 6% | 否 |
| PILL | 静态胶囊 | 55% / 6% | 66% / 7% | 否 |

晨雾背景由 `KiyoriMistBackdropColors` 提供。浅色从 `#EBF1FE` 过渡到 `#F6F7FC`，深色从 `#1D222C` 过渡到 `#1B1C23`，叠加右上和左下光晕。
普通设置分组卡采用 20dp 圆角与中性晨雾底面，不附加投影或边缘高光。需要表达选中、错误和自定义强调时保留显式边缘。悬浮导航、菜单与抽屉沿用各自的玻璃材质。
模态遮罩取主题中性 scrim（32% / 48%）。设置顶栏静止时透明，滚动时渐显羽化遮罩。搜索入口采用下沉色（5% / 7%），可编辑搜索框聚焦时强化边线。


共享底部拖动抽屉使用 `surface` 与单一遮罩 owner；具体材质、阴影和
系统窗口 dim 合同见 [材质与表面规范](kiyori_material_surfaces.md)，这里不复制其窗口实现。

普通文字目标对比度 4.5:1，必要图案/非文字状态 3:1。不能只凭角色名称假设达标，
自定义背景、透明混色与品牌色均需按最终配对核验。禁用态保持禁用语义，选中态不能仅靠颜色。

## 字体、形状与尺寸

根 `KiyoriTypography` 的 Display/Headline/Title/Body/Label 各承担其语义；
应用自定义字体与字号通过唯一偏好 owner 生成，系统字体缩放继续生效。
中文层级只依靠 `Regular(400)` / `SemiBold(600)` 字重、字号与文字色拉大区分；
外置分组小标题、等宽数字（Token/百分比/文件大小/计时）与等宽代码分别使用 `KiyoriTextStyles.eyebrow`、`tabular`、`mono`。
设置说明、工具正文和标签使用对应角色，禁止用绝对字号覆盖用户设置。
终端、编辑器和阅读正文保留专业排版与原有设置，不改变其数据 owner。

形状由 `KiyoriMaterialShapes` 与 `KiyoriUiShapes` 定义，遵循 `dsh-Go` 的 `6 / 10 / 14 / 20 / 28dp + 连续胶囊` 阶梯：
`extraSmall` 6dp（微徽章、代码片段）、`small` 10dp（缩略图、芯片与紧凑标签）、`control`/`field`/`card` 14dp（输入框、普通按钮与内容子卡）、
`groupCard` 20dp（分组玻璃卡片与容器）、`dialog`/`sheet` 28dp（模态弹窗与底部抽屉顶圆角）、`pill` 50%（仅明确的胶囊控件）。
圆形用于头像、圆形进度与明确的图标用途，不把所有导航入口做成胶囊。

触控目标至少 48dp，标准列表单行最低 52dp、双行最低 64dp，视觉图标通常为 20–24dp。顶栏动作槽为 48dp、图案 22dp；
标题允许必要省略，长名称仍可由语义与内容识别。密集工具使用最小高度而非强制裁切文字。
底栏延续既有 50dp 整格点击合同，系统安全区另计。阅读通过 `ReaderChrome` 复用同一组件，
五项文字固定在各图标下方；选中、禁用、角色语义保留。按压使用 Material ripple，
键盘焦点与悬停由同一 Material 状态层提供反馈，不叠加手绘透明层；格子底缘保持完整命中区。

搜索历史标签将可视表面与真实命中区分开：默认32dp的可视胶囊在至少48dp命中区内垂直居中，
使用 `surfaceContainerHigh` 区别白色搜索画布。正文按实际字体行高增高，不固定裁字；
编辑时整枚标签执行暂存删除，右上角叉号仅作视觉提示。查询文字与删除动作名称分开供读屏使用。
标题与隐私入口相邻，清空与完成各至少 48dp，放不下时整组换行。编辑期间显示待删除数量与返回撤销提示。
清空确认区限制宽度，短窗口可滚动，破坏性动作使用错误色容器。

采用 4dp 间距节奏，页面 16dp 边距，相关内容 12/16dp，独立分组 24dp。
单列表单限制可读宽度；宽屏集合增加列数或使用列表详情，不单纯拉长字段。
按实际可用窗口和字体度量决策，不凭设备型号判断布局。

## 弹窗、输入框与形状令牌

全软件弹层按交互语义分为五类（A–E），并遵循三级自适应液态玻璃材质规范：

| 材质等级 | 渲染机制 | 适用范围 |
| --- | --- | --- |
| **L1 真液态玻璃** | 同窗浮层宿主 `LocalKiyoriOverlayHost`（挂载于页面 `layerBackdrop` 兄弟顶层）消费真实 `LocalLiquidGlassBackdrop` 折射模糊 | A 类锚点菜单（AI 对话、设置、文件管理、工具箱等原生页）、B 类轻量悬浮面板（角色选择等） |
| **L2 晨雾实润浮层** | 高实度晨雾面（`mist.sheetFallbackFill`）+ 顶部柔和雾光 + `0.5dp` 发丝描边 + `0.9dp` 顶缘高光 + 投影（零透字重影）；独立模态窗口在 Android 12+ 实时玻璃开启时可选叠加克制 `blurBehindRadius` 柔化暗幕 | C 类标准确认/输入/单选/详情弹窗、D 类表单弹窗、E 类底部抽屉，以及跨窗/WebView/视频上方的 A/B 类浮层 |
| **L3 实体高对比表面** | 不透明主题容器色 + `0.5dp` `outlineVariant` 描边 + 标准投影；减弱动效时即时切换 | 开启降低透明度、关闭液态玻璃、非 `GLASS` 主题包预设或省电降级态 |

### A. 按钮弹出菜单与表单下拉

普通按钮菜单使用 `KiyoriPopupMenu` 与 `KiyoriMenuItem`，外观取自设置首页的主题快捷菜单。
设置页继续在同一窗口绘制，和其他按钮菜单共用 `KiyoriMenuPanel`、`KiyoriMenuVisibility` 及 `kiyoriPopupPanelSurface()`。
表单锚定下拉菜单统一使用 `KiyoriExposedDropdownMenu` + `KiyoriMenuItem`。

- 外框使用 `KiyoriUiShapes.popupMenu`（22dp），内边距 6dp，行圆角 14dp。常规宽 156–260dp，默认最大高度 `360dp`（防溢出底部抽屉），按内容测量，长文本换行。每行至少 48dp，左右留 12dp，图文间距 10dp。超过 6–7 项的重管理菜单（如浏览器书签 10 项操作）改用带图标分组底部动作面板。网格类轻量浮层（如浏览器搜索引擎选择）共用 `kiyoriPopupPanelSurface()` 外框材质与动效。
- 普通操作使用按钮语义，不留勾选空位，可选显示轻量尾部状态（如音乐播放中指示）。单选项使用 `selected` 和单选语义，多选开关使用 `checked` 和复选语义，激活行均有 12% 主色底、加粗文字及尾部勾号。禁用项禁止点击，危险动作沿用错误色与原有确认步骤。
- 沿触发控件末端对齐，间距 4dp，空间不足时向上展开，缩放原点随锚点水平位置和展开方向同步调整。过长内容在菜单内滚动，外部点击和系统返回先关闭菜单。
- 进入用 140ms 淡入和 94% 起始缩放，退出用 90ms 淡出。减弱动效时即时切换。存在同窗 `LocalKiyoriOverlayHost` 与有效采样源时走 L1 真液态玻璃，跨窗 `Popup` 禁止跨窗口采样宿主图层并自动切换至 L2 零透字晨雾磨砂。
- 输入建议、全屏视频控制和扩展 DSL 保留原有焦点、窗口或协议。

### B. 轻量悬浮面板

非阻断或轻遮罩的悬浮选择器（如 AI 对话角色选择器 `CharacterSelectorPanel`）统一使用 `KiyoriFloatingPanel`：

- 外框圆角 24dp，优先经 `LocalKiyoriOverlayHost` 同窗渲染获得 L1 真液态玻璃，无宿主时回退 L2 零透字晨雾磨砂；
- 遮罩克制（浅色 10% / 深色 22%），不压暗整页破坏视觉连续性；外部点击与系统返回优先关闭。

### C/D. 确认、输入与表单模态弹窗

确认与输入弹窗统一由 `ui.components.KiyoriAlertDialog` 持有，表单与复合弹窗由 `ui.components.KiyoriFormDialog` / `KiyoriFormDialogSurface` 及 `kiyoriModalDialogSurface()` 持有；形状固定为 `KiyoriUiShapes.dialog`（28dp），容器采用 L2 晨雾实润浮层 + 发丝描边 + 顶缘高光，自动消费安全区与 `imePadding()`，不接受调用方自定义圆角，且**禁止覆写全局 `MaterialTheme.colorScheme` 局部劫持主题色**（图标徽章可保留柔和语义提示，主按钮、单选与输入焦点统一跟随全局主题）。常用场景直接使用统一变体，不再各页手写：

| 组件 | 用途 |
| --- | --- |
| `KiyoriConfirmDialog` | 普通/危险确认（含清空搜索历史、小窗授权等）；取消在左、胶囊主操作/语义错误容器按钮在右，`busy` 时内嵌进度并禁止外部关闭 |
| `KiyoriTextInputDialog` | 单行/多行输入；`validate` 返回错误文案时禁用确认，单行回车提交，打开即聚焦并全选 |
| `KiyoriChoiceDialog` | 单选列表；整行 `selectable` + `Role.RadioButton`，48dp 命中区，选择即生效 |
| `KiyoriDetailDialog` | 信息/错误详情；可选择、可滚动、可复制，`monospace` 用于堆栈与日志；`ErrorDialog` 委托于此 |
| `KiyoriFormDialog` / `KiyoriFormDialogSurface` | 表单与复合模态弹窗（含浏览器 `WebSessionBrowserDialogSurface` 全部 20 处弹窗）；可选 36dp 语义图标徽章头 + 0.5dp 发丝分隔 + 统一操作栏 |
| `KiyoriDialogConfirmButton` / `KiyoriDialogDismissButton` | 业务弹窗保留自定义正文时使用的按钮；取消在左（轻文字），确认在右（14dp 胶囊主色或危险语义容器色） |

独立进程模块同步规则：`:reader` 通过 `LocalReaderDesign` / `rememberReaderMistTokens()` 对齐 177 处 `AppAlertDialog`、`RoundDropdownMenu`（22dp + 8dp 阴影）与 `AppModalBottomSheet`；`:webtoapp` 与 `:nightmare` 通过宿主桥接委托 `KiyoriAlertDialog` 并对齐 22dp 下拉菜单；`:terminal` 独立子模块按子模块规范单独排期。

通用确认和输入弹窗的 `busy` 禁用确认、取消、系统返回和外部点击，避免未退出的任务被误关后重复提交；
需要真正取消执行的业务应显式接入原任务 owner，不把关闭弹窗当作取消任务。
输入草稿与选区使用可保存状态，Activity 重建后恢复；说明与字段共用有界滚动正文，
避免短屏/大字体时说明独占空间、字段可见区域归零，多行字段自身保留有界编辑滚动。
详情的复制状态跟随具体正文，换一份详情不能沿用上一份“已复制”。

自定义全窗内容使用 `KiyoriModalDialog` 时，遮罩和内容层分开命中。空白内容不得触发关闭，
遮罩点击与无障碍关闭动作经过同一回调，空白层不向读屏暴露无名称按钮。

描边输入框统一使用 `KiyoriOutlinedTextField`（String 与 `TextFieldValue` 两个重载），形状固定为
`KiyoriUiShapes.field`（14dp）；业务输入框避免沿用 Material 默认 4dp 或各页手写圆角。颜色仍可按领域投影传入
（例如设置页 `kiyoriSettingsOutlinedTextFieldColors()`）。紧凑工具表单继续使用 `KiyoriCompactTextField`，
搜索使用 `KiyoriSearchField`。使用 `TextFieldState` 新 API 的提示词/角色卡编辑器与插件 DSL 渲染器直接调用
Material 组件，但显式使用 `field` 令牌；相机追问栏按参考图保留 24dp 胶囊。
`KiyoriDialogAndFieldContractTest` 在源码层面防止回退。

搜索框的两个重载共用文字标签和提示。单行提示沿用输入字阶，过长时一行省略，输入后保留完整的
字段名称语义，页面指定的名称优先。同时传入标签与格式示例时，标签常驻，示例允许换行。
普通图标保留 48dp 槽，槽内留白抵扣字段边距，文字选择器按剩余宽度省略，优先保留末端操作和
编辑区。搜索框使用胶囊形下沉填充，静止时透明描边。设置描边字段静止时用 `outline`，两者聚焦时用 `primary`，分隔线继续使用
`outlineVariant`。禁用搜索期间清除按钮随所属操作同步禁用。

`KiyoriUiShapes` 形状阶梯：`extraSmall` 6dp（徽标、代码片段）、`small` 10dp（缩略图、标签）、
`control`/`field`/`card` 14dp、`groupCard` 20dp、`dialog` 28dp、`sheet` 顶部 28dp、`pill` 50%（仅明确的胶囊控件）。
2026-12-24 起新增或迁移的业务组件采用上述 `dsh-Go` 阶梯（4→6、8→10、12→14、16→20）；
聊天气泡的非对称圆角、0dp、播放器小窗、引导页度量与相机参考图尺寸保留内容语义原值。

工具页默认由 Shell 统一处理顶栏、返回与安全区，嵌入表单继承同一片晨雾背景。自有导航的页面和独立窗口接管其可见顶栏，交接页不额外绘制。插件 DSL 的普通卡片默认采用零海拔和分组圆角，调用方显式传入的形状和海拔优先。
仍使用 `CustomScaffold` 的页面依赖其 FAB、Snackbar 或自有顶栏槽位，不属于工具正文。

## 设置页统一组件与页面原型

全软件设置页以 `com.kiyori.ui.components.settings` 为唯一组件真源，禁止新增平行卡片容器、私有 `SettingsCard` 或嵌套 `Scaffold`：

- **唯一分组与行原语**：`KiyoriSettingsSection`（外置 `eyebrow` 组标题 + `20dp` `KiyoriUiShapes.groupCard` 磨砂玻璃卡 + 外置脚注）、`KiyoriSettingsNavRow`（一级目录 `32dp` 圆底语义色图标，二级详情 `20dp` 无底色线性图标，大字体/长值自动下沉换行）、`KiyoriSettingsSwitchRow`、`KiyoriSettingsSliderRow`、`KiyoriSettingsInfoRow`、`KiyoriSettingsStatusBanner`、`KiyoriSettingsExpandableRow`、`KiyoriSettingsRowDivider` 与下沉无描边搜索入口 `KiyoriSearchCapsuleButton`（供设置与工具箱共用，`KiyoriHubSearchCapsule` 委托于此）。
- 账号目录、服务详情与代理模式分别使用 `KiyoriOverviewCard`、`KiyoriPageHero` 和 `KiyoriSegmentedPill`。导航和只读行按尾部控件占位后的真实宽度排版，值超过可用宽度的 45% 和 55% 或键值同排放不下时换行。
- **明暗极性判定**：全局明暗判定统一使用 `resolveKiyoriIsDarkSurface(colorScheme)`（由 `KiyoriSurfaceTokens.kt` 持有唯一真源，以 surface 亮度决定控件极性，独立画布与壁纸不改变判定），禁止在业务页手写 `background.luminance() < 0.5f` 或 `surface.luminance() < 0.5f` 造成普通表面与晨雾玻璃极性不同步。
- **跨壳层与垂类外壳一致性**：软件底栏在工具箱、文件管理与设置根目的地启用晨雾玻璃铬层（`chromeFill` + `0.5dp` 顶边 `chromeHairline`），浏览器与首页保留中性画布；负一屏、快捷工具管理、数据清理、工具箱、文件首页与对话详情五页签均复用 `kiyoriMistBackdrop` 与 `KiyoriSettingsGroupCard`；共享底部拖动抽屉维持 `28dp` 顶圆角、`0.5dp` 顶边发丝线与 `36×4dp` 拉柄，侧抽屉使用 `28dp` 尾圆角与 `0.5dp` 尾边发丝线；AI 对话默认输入条采用 `28dp` 连续圆角（保留用户自定义壁纸、液态玻璃/水波纹开关与手势边界）。
- **四种页面原型**：① **Hub 目录页**（搜索胶囊 + 外置标题分组 + 只读摘要，无副作用开关）；② **Form 标准配置页**（可选顶部 `KiyoriSettingsStatusBanner` + 若干 `KiyoriSettingsSection`，高频在前、高级折叠、破坏性操作沉底）；③ **Catalog + Editor 列表详情页**（列表页仅负责检索、总览、启停与新建，复杂表单一律进独立二级编辑页或底部抽屉）；④ **Workbench 工作台页**（顶部实时预览或图表 + 下方复用同一套设置分组原语）。
- `KiyoriSettingsDesignContractTest` 守护已完成重构页面的组件合规，随分轮重构逐步覆盖全设置模块直至清理历史旧容器。

## 工具目录与工作台

工具目录消费唯一注册清单与 `ToolboxPreferences`，不新增目录、顺序或分组状态。
入口使用名称、用途说明、功能图标与显式更多操作；打开与管理是两个独立命中区，
长按保留兼容。列数随可用宽度、系统与用户字号调整，保持逻辑顺序。

参数、执行、结果三个区域需能辨认；高级参数按任务需要渐进展示，不隐藏必要输入。
每个任务保留原 owner、冻结参数、取消与真实终态，UI 不复制执行器或自动重提任务。
结果支持原有复制、保存、分享或继续编辑；失败保留输入和旧结果，明确其所属任务。
DSL 插件继承宿主主题与控件语义，内容和状态仍由插件契约持有，下载插件无法由静态清单穷举。

### 工作台与列表的操作边界

- 聊天在对话首尾显示第二行，向中段阅读时收起，进入边界 16dp 内恢复，离开两端超过 120dp 才收起。
  分页窗口的临时边界不触发展开。输入键盘打开时收起，历史选择、审批和活动控制任务保留入口。
  顶栏固定三个操作区，详情及警告始终可见，三点按钮位于最右侧。点标题可查看、选择完整文本。
  消息视口扣除输入栏的实测高度，输入栏的全屏按钮根据行数与文本长度显示。
  对话导航按全部、用户、AI、收藏筛选，先剔除协议内容再搜索和截取摘要，隐藏消息保留位置且不参与正文命中。
  执行摘要区分步骤和工具结果。独立成功且可解析的搜索请求与结果共用一张卡，参数与原始结果从执行详情查看。
  手动展开、失败和待确认状态保留时间线。缺少正文时显示中性提示，不能从工具成功推断回答已完成或自动重试。
- 文档库空状态直接打开或新建。有记录时区分当前记录筛选和本机文档搜索。文件和文档共用检索页，
  默认优先文件名精确、前缀、包含命中和路径命中，手动排序优先。列表文件名至多两行，保留扩展名和匹配片段。
  读取受限时数量旁显示范围入口，空结果同时提示访问限制。应用权限页以范围切换区分应用来源。
- 应用工坊空列表仅保留一组创建入口，有项目时恢复列表操作。浏览器引擎选择保持搜索草稿和输入焦点，
  列数随可用空间与字号变化，选中项有可见标记。键盘避让在面板表面之外，空间不足时内部滚动。
  浏览与编辑共用安全区、圆形操作和地址栏，网页内容在原生底栏上方结束。
- 日志中心在设置入口将实时、刷新和更多操作放在顶栏。筛选抽屉按最低级别和模块预览计数，应用前不改变列表。
  清除筛选保留搜索词，复制继续脱敏，导出与清理保留确认。浮钮的定位修饰符交给父布局直接子项。
- Linux SSH 打开配置页不主动连接。修改目标先保存或放弃，操作指向已选窗口。发送得到确认后清除输入，
  后续读取失败只提示刷新输出。连接状态仅描述最近操作。性能概览优先展示有数据的指标，
  明确区分等待、不可采集和真实零值。采集权限与悬浮窗设置共用抽屉，记录期间仍锁定采样间隔。
  趋势图分别列出最低、平均、最高和有效点数。局部放大只改变纵轴，保留缺测断点和真实上下界。
  内存曲线保留 MiB 采样，刻度、统计与触摸读数按 GiB 显示。小功率读数以带方向的 mW 显示。

## 顶栏、状态栏延伸与三类画布规范

普通栏和搜索栏内容基准为 56dp，顶部安全区另计。标准动作槽为 48dp，垂直留白各 4dp，外侧留白 8dp。悬浮圆面直径 40dp，图标 22dp。左侧导航与左对齐标题独立，右侧动作组成同一胶囊，单图标居中显示圆面。默认标题截断时可查看完整文字。设置折叠高度从 128dp 线性过渡至 56dp，保留 72dp 折叠行程。

分段控件先按选中字体测量最长标签。等分不够时切换紧凑标签，仍不足则允许滚动并定位选中项，滚动期间不同时启用分段拖拽。普通列表长值下移。专业画布保留内容配色及专用手势。

全站顶栏与状态栏遵循「单层延伸、按画布语义分层」的统一契约，由 `KiyoriTopBarChromeContractTest` 在源码层面防回退：

- **不可违反的底线**：
  1. 状态栏与顶栏必须属于同一绘制层，从屏幕物理顶边（`y = 0`）连续延伸；禁止在顶栏之前消费 `statusBarsPadding()`/`safeDrawingPadding()` 后再给顶栏涂底色，禁止在生产页面中用 `KiyoriStatusBarSurface()` 单独填白拼接异色顶栏。
  2. 共享顶栏组件（`KiyoriCompactTopBar`、`KiyoriFileSearchTopBar` 等）严禁在缺少外层 `LocalLiquidGlassBackdrop` 时私自创建 `selfBackdrop` 重绘无光晕 `kiyoriMistBackdrop` 矩形块；需要真实液态玻璃折射的页面由页面根容器提供兄弟 `layerBackdrop`，无采样层时按钮自动平滑降级为 L2 晨雾磨砂，绝不篡改顶栏自身背景色。
  3. 非高频多键工作台统一使用 40dp 视觉悬浮圆钮/合并胶囊 + 48dp 触控热区，不再手写裸 `Surface(surface)` + 平面 `IconButton`/`TextButton` 顶栏。
- **三类页面画布与顶栏模式**：
  - **A 类·沉浸晨雾页（默认，覆盖约 80% 原生页与跨进程管理页）**：设置全系、工具箱、文件首页与分组管理（文件类型/快捷访问/存储位置/AI 项目）、文件搜索与分类浏览、AI 对话与详情（含全屏覆盖的对话详情 5 页签胶囊避让顶部安全区）、负一屏、账号中心、文档库、媒体目录、生图/天气管理页、内置阅读（`:reader` `GlassTopAppBar` 透明融入晨雾 + `TopBarActionsRow` 多键合并悬浮胶囊 + 跨窗 `RoundDropdownMenu`/`AppAlertDialog` 强制使用高实度 `sheetFallbackFill` 杜绝透字重影）以及应用工坊（`:webtoapp` `WtaScreen` 经 `MistPageBackdrop` 全屏铺设连续晨雾并取消顶栏硬分割线）。整页从 `y = 0` 铺设连续 `kiyoriMistBackdrop`，**静止态顶栏完全透明无分界线**，内容上滚 24dp 内渐显羽化晨雾遮罩（`scrollVeilAlpha` / `veilAlpha`）。
  - **B 类·纯净画布页（内容优先，约 15%）**：内置浏览器（顶栏与底栏承载区对称采用中性 `surface` 隔离任意网页配色）、图片生成主画布（状态栏 + 导航栏 + 分段栏 + 模型选择条一体化）、图片编辑、视频剪辑工作台、文档正文阅读/编辑、源码/脚本编辑器、题库答题页、暗色终端工作区（`EnvironmentDrawerHost.TerminalCanvas` 仅在终端主页使用 `KiyoriStatusBarAppearanceOverride(darkIcons = false)` 并在纯黑底内避让顶部安全区）。顶部状态栏与控制区统一使用纯净中性实底 `MaterialTheme.colorScheme.surface`（或画布 `background`）无缝延伸至 `y = 0`，底部以 `0.5dp` `outlineVariant` 发丝线与下方网页/网格/画布利落分隔，不铺晨雾渐变干扰创作视口。
  - **C 类·全屏媒体覆盖页（约 5%）**：全屏视频播放器、图片预览、相机取景、天气动态天空主屏。媒体/天空直达物理顶边，顶栏完全透明并叠加轻度顶部渐隐 scrim，通过 `KiyoriStatusBarAppearanceOverride` 显式声明状态栏图标明暗极性。

## 状态与系统交互

加载要说明正在进行的任务；可知进度用确定进度，未知时用等待说明。
空态区分尚未配置、没有内容和搜索无匹配，并提供相应动作。

`KiyoriStateMessage` 正文最大宽度 480dp。短窗口收紧图案和组间距，限定高度时可滚至恢复动作，
列表项与已有纵向滚动内容交由外层滚动。标题、说明、操作保持顺序，操作至少 48dp。
`rememberDelayedLoading` 只延迟显示，结束的同一帧立即隐藏，修改等待时长重新计时。
成功与警告分别复用绿色和橙色语义前景及容器，错误信息使用 `onErrorContainer`。
错误内联到相关输入或任务，保留上下文；Snackbar 用于简短反馈，Dialog 用于必要决策。
`rememberKiyoriSnackbarFeedback` 由页面持有单一宿主，连续反馈取消前一显示或排队请求，仅显示最新消息；
页面退出时由其组合 scope 取消，不能继续向已离开的页面排队。
模态不叠放，系统 Back 先关闭当前弹层，再退所属页面与来源。

Insets 由原页面宿主消费一次，IME 不遮挡输入与执行操作。窗口变化不能清空草稿、
选择、滚动、播放器或任务；后台页面不能抢占当前 Back 或继续无关高频采样。
动效解释状态、层级或方向并服从系统动画设置，不能成为唯一状态提示；统一物理曲线、时长阶梯、触控缩放与减速退化规则见 [动效与微交互规范](kiyori_motion_system.md)。

分组页面与沉浸晨雾页不得在整页先消费顶部安全区后才绘制顶栏，也不得使用 `KiyoriStatusBarSurface` 在晨雾或半透顶栏上方拼接纯白状态栏；顶部安全区必须由连续背景或顶栏自身容器从 `y = 0` 统一绘制。
阅读设置用同样的白色顶栏、浅灰画布与白色分组，维护入口与阅读资料分开。

## 验证职责

源码清单覆盖静态候选；生产组件布局测试验证指定窗口、字体、主题和交互语义；
离线截图用于视觉检查；Debug APK 验证构建和打包。它们均不替代真实设备、TalkBack、
OEM 系统栏、输入法、网络、相机、推理或媒体现场。

新增/修改页面需在原模块专项注明主任务、共用组件、必要状态、窗口/字号策略与证据。
所有未获得所需证据的项目保持 `verification_pending`，不得用主观评分宣称完美。
