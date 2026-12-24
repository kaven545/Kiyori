# Kiyori Material 设计系统

本合同定义原生 Android 的共用视觉和交互规则。状态与逐页验收由
[UI 专项](../../TODO/ui_style_unification/index.md)持有，不因本合同建立而视为所有页面已验收。
实现入口是 `com.kiyori.design.theme`、`com.kiyori.ui.components`，不另建平行主题库。

## 设计来源与兼容边界

Material 3 是组件语义与设计依据，Kiyori 产品合同决定能力、导航和数据；
第三方 skill 是检索与审查辅助，具体 API 以已解析 AndroidX 制品为准。
Expressive 是 Material 3 的扩展，在主要操作、选择与反馈中使用，普通阅读和专业工作台保持清晰。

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
| 分组页面画布 | `KiyoriSurfaceColors.groupedPage`；浅色投影晨雾浅灰蓝（`surfaceContainer`，`#EEF1F9`），深色投影深海石板（`background`）；浏览器与内置阅读保留中性灰白画布，另保留 `KiyoriNeutralLight/DarkColorScheme` 中性预设 |
| 说明和元数据 | `onSurfaceVariant`（浅色 `#4F5562` / 深色 `#B6BBC5`），保留实际背景上的文字对比度 |
| 相关内容分组 | `surfaceContainerLow`（浅色 `#FFFFFF` / 深色 `#232730`）配 `0.5dp` 冷调发丝描边（`outlineVariant`）与 `0dp` 阴影，优先用间距；不为每一行增加独立卡片 |
| 浮层与菜单 | `surfaceContainerHigh` / `onSurface` |
| 首要操作 | `primary` / `onPrimary`，Filled Button |
| 次级强调 | `primaryContainer` / `onPrimaryContainer`，Tonal Button；协作规划与子智能体语义点缀使用低饱和暮紫 `tertiary` |
| 次要操作 | Outlined Button / Text Button |
| 错误 | 低饱和砖玫红 `error` / `errorContainer` / `onErrorContainer`，附可读原因与明确恢复路径 |
| 分隔与边界 | `outlineVariant`（`0.5dp` 发丝线）；字段边界使用 `outline`（≥3:1 对比度），不能用过浅描边替代必要状态标记 |
| 功能图标 | 既有语义色 owner；配对容器与实际对比度检查 |

表面材质分为四级（`KiyoriSurfaceTier`）：仅浮在滚动内容上的 `CHROME`（顶底栏、悬浮胶囊、输入条）与 `SHEET`（底部弹层、菜单）允许按用户配置开启模糊并保留不透明 `fallbackFill`；静止内容层 `CARD` 与 `PILL` 禁止逐卡模糊，统一采用晨雾玻璃材质（`KiyoriMistBackdropColors`：浅色 `#EBF1FE → #F6F7FC` 竖向渐变配右上雾蓝 / 左下暮紫柔和光晕与 `68%` 半透白卡，深色 `#1D222C → #1B1C23` 深海石板渐变配 `5.5%` 烟灰玻璃卡，均叠加 `20dp` 大圆角、`0.5dp` 冷墨/浅白发丝描边与顶边高光，零阴影）。设置页顶栏静止时透明融入背景并配悬浮玻璃圆钮，滚动时渐显羽化晨雾遮罩；静止搜索胶囊采用无描边下沉半透明胶囊。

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

形状由 `KiyoriMaterialShapes` 与 `KiyoriUiShapes` 定义：Material 的 4/8/12/16/28dp
形状阶梯；应用字段/普通控件 12dp、内容容器 16dp、模态 28dp。
圆形用于头像、圆形进度与明确的图标用途，不把所有导航入口做成胶囊。

触控目标至少 48dp，视觉图标通常为 20–24dp。顶栏动作槽为 48dp、图案 22dp；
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

弹窗统一由 `ui.components.KiyoriAlertDialog` 持有：参数与 Material3 `AlertDialog` 对齐，
形状固定为 `KiyoriUiShapes.dialog`（28dp），容器默认浮层表面，不接受调用方圆角。
常用场景直接使用同文件中的变体，不再各页手写：

| 组件 | 用途 |
| --- | --- |
| `KiyoriConfirmDialog` | 普通/危险确认；`destructive` 只把确认按钮改为 error 色，`busy` 时内嵌进度并禁止外部关闭 |
| `KiyoriTextInputDialog` | 单行/多行输入；`validate` 返回错误文案时禁用确认，单行回车提交，打开即聚焦并全选 |
| `KiyoriChoiceDialog` | 单选列表；整行 `selectable` + `Role.RadioButton`，48dp 命中区，选择即生效 |
| `KiyoriDetailDialog` | 信息/错误详情；可选择、可滚动、可复制，`monospace` 用于堆栈与日志；`ErrorDialog` 委托于此 |
| `KiyoriDialogConfirmButton` / `KiyoriDialogDismissButton` | 业务弹窗保留自定义正文时使用的按钮；取消在左、确认在右 |

通用确认和输入弹窗的 `busy` 禁用确认、取消、系统返回和外部点击，避免未退出的任务被误关后重复提交；
需要真正取消执行的业务应显式接入原任务 owner，不把关闭弹窗当作取消任务。
输入草稿与选区使用可保存状态，Activity 重建后恢复；说明与字段共用有界滚动正文，
避免短屏/大字体时说明独占空间、字段可见区域归零，多行字段自身保留有界编辑滚动。
详情的复制状态跟随具体正文，换一份详情不能沿用上一份“已复制”。

自定义全窗内容使用 `KiyoriModalDialog` 时，遮罩和内容层分开命中。空白内容不得触发关闭，
遮罩点击与无障碍关闭动作经过同一回调，空白层不向读屏暴露无名称按钮。

描边输入框统一使用 `KiyoriOutlinedTextField`（String 与 `TextFieldValue` 两个重载），形状固定为
`KiyoriUiShapes.field`（12dp）；Material 默认 4dp 与各页手写圆角不再出现。颜色仍可按领域投影传入
（例如设置页 `kiyoriSettingsOutlinedTextFieldColors()`）。紧凑工具表单继续使用 `KiyoriCompactTextField`，
搜索使用 `KiyoriSearchField`。使用 `TextFieldState` 新 API 的提示词/角色卡编辑器与插件 DSL 渲染器直接调用
Material 组件，但显式使用 `field` 令牌；相机追问栏按参考图保留 24dp 胶囊。
`KiyoriDialogAndFieldContractTest` 在源码层面防止回退。

搜索框的两个重载共用文字标签和提示。单行提示沿用输入字阶，过长时一行省略，输入后保留完整的
字段名称语义，页面指定的名称优先。同时传入标签与格式示例时，标签常驻，示例允许换行。
普通图标保留 48dp 槽，槽内留白抵扣字段边距，文字选择器按剩余宽度省略，优先保留末端操作和
编辑区。设置描边字段和搜索框静止时用 `outline`，聚焦时用 `primary`，分隔线继续使用
`outlineVariant`。禁用搜索期间清除按钮随所属操作同步禁用。

`KiyoriUiShapes` 形状阶梯：`extraSmall` 4dp（徽标、代码片段）、`small` 8dp（缩略图、标签）、
`control`/`field` 12dp、`card` 16dp、`dialog` 28dp、`sheet` 顶部 28dp、`pill` 50%（仅明确的胶囊控件）。
2026-11-22 起业务页的 4/6/8/10/12/14/16/28/999dp 手写圆角映射到对应令牌（6→8、10→12、14→16 为有意收敛）；
聊天气泡的非对称圆角、0dp、播放器小窗、引导页度量与相机参考图尺寸保留原值。

工具页正文由 Shell 路由宿主绘制顶栏、返回与安全区；工具正文只铺内容画布，不再套无栏 `CustomScaffold`。
仍使用 `CustomScaffold` 的页面依赖其 FAB、Snackbar 或自有顶栏槽位，不属于工具正文。

## 设置页统一组件与页面原型

全软件设置页以 `com.kiyori.ui.components.settings` 为唯一组件真源，禁止新增平行卡片容器、私有 `SettingsCard` 或嵌套 `Scaffold`：

- **唯一分组与行原语**：`KiyoriSettingsSection`（外置 `eyebrow` 组标题 + `20dp` `KiyoriUiShapes.groupCard` 磨砂玻璃卡 + 外置脚注）、`KiyoriSettingsNavRow`（一级目录 `32dp` 圆底语义色图标，二级详情 `20dp` 无底色线性图标，大字体/长值自动下沉换行）、`KiyoriSettingsSwitchRow`、`KiyoriSettingsSliderRow`、`KiyoriSettingsInfoRow`、`KiyoriSettingsStatusBanner`、`KiyoriSettingsExpandableRow`、`KiyoriSettingsRowDivider` 与下沉无描边搜索入口 `KiyoriSearchCapsuleButton`（供设置与工具箱共用，`KiyoriHubSearchCapsule` 委托于此）。
- **明暗极性判定**：`kiyoriMistBackdropColors()` 依据 `MaterialTheme.colorScheme.surface.luminance() < 0.5f` 解析晨雾/深海石板色阶，避免自定义深色画布背景或防漏色测试画布误翻转铬层极性。
- **跨壳层与垂类外壳一致性**：软件底栏在工具箱、文件管理与设置根目的地启用晨雾玻璃铬层（`chromeFill` + `0.5dp` 顶边 `chromeHairline`），浏览器与首页保留中性画布；负一屏、快捷工具管理、数据清理、工具箱、文件首页与对话详情五页签均复用 `kiyoriMistBackdrop` 与 `KiyoriSettingsGroupCard`；共享底部拖动抽屉维持 `28dp` 顶圆角、`0.5dp` 顶边发丝线与 `36×4dp` 拉柄，侧抽屉使用 `24dp` 尾圆角与 `0.5dp` 尾边发丝线；AI 对话默认输入条采用 `28dp` 连续圆角（保留用户自定义壁纸、液态玻璃/水波纹开关与手势边界）。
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

分组页面不得在整页先消费顶部安全区后才绘制白色顶栏。顶部安全区必须绘制同一`surface`，
工具箱与文件首页通过`KiyoriStatusBarSurface`绘制剩余安全区，顶栏内容不再重复留白。
阅读设置用同样的白色顶栏、浅灰画布与白色分组，维护入口与阅读资料分开。

## 验证职责

源码清单覆盖静态候选；生产组件布局测试验证指定窗口、字体、主题和交互语义；
离线截图用于视觉检查；Debug APK 验证构建和打包。它们均不替代真实设备、TalkBack、
OEM 系统栏、输入法、网络、相机、推理或媒体现场。

新增/修改页面需在原模块专项注明主任务、共用组件、必要状态、窗口/字号策略与证据。
所有未获得所需证据的项目保持 `verification_pending`，不得用主观评分宣称完美。
