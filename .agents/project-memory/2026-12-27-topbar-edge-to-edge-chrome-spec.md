# 全站顶栏三类画布规范与状态栏延伸治理（2026-12-27）

## 核心决策与共识

- **底线铁律**：
  1. 状态栏与顶栏必须同层从 `y = 0` 连续绘制；禁止先消费 `statusBarsPadding()`/`safeDrawingPadding()` 再绘制异色顶栏，禁止生产页面使用 `KiyoriStatusBarSurface()` 填白拼接半透/晨雾顶栏。
  2. 共享顶栏组件（`KiyoriCompactTopBar`、`KiyoriFileSearchTopBar`）严禁在缺少外层 `LocalLiquidGlassBackdrop` 时私自创建 `selfBackdrop` 重绘无光晕 `kiyoriMistBackdrop`（此逻辑曾导致文件搜索页出现泛白横条、图片生成画布页出现白-蓝-白三明治）。需要真实液态玻璃折射的页面由页面根容器提供兄弟 `layerBackdrop`，无采样层时圆钮/胶囊平滑降级为 L2 晨雾磨砂。
- **三类页面画布与顶栏模式**：
  - **A 类·沉浸晨雾页（默认 ~80%）**：设置、工具箱、文件首页与分组管理（`KiyoriFileHomeManager`）、文件搜索（`KiyoriFileSearchPage`）、AI 对话与全屏覆盖的对话详情（`ConversationDetailsScreen` 顶部 5 页签胶囊消费顶部安全区）、`AppContent` 透明正文宿主页、负一屏、文档库、媒体目录、生图/天气管理页、内置阅读（`:reader` `TopBarActionsRow` 合并悬浮胶囊 + `GlassTopAppBar` 透明融入 + `RoundDropdownMenu`/`AppAlertDialog`/`PageKeyConfigSheet`/`BookshelfScreen` 跨窗弹窗强制使用高实度 `sheetFallbackFill` 杜绝透字重影）以及应用工坊（`:webtoapp` `WtaScreen` 经 `MistPageBackdrop` 全屏连续晨雾 + `showBottomHairline = false`）。全屏连续 `kiyoriMistBackdrop` + 静止透明顶栏 + 滚动渐显羽化晨雾遮罩（`KiyoriCompactTopBar(scrollVeilAlpha = ...)`）。
  - **B 类·纯净画布页（~15%）**：内置浏览器（`WebSessionBrowserTopBar` 与 `WebSessionBrowserBottomBar` 对称使用中性 `surface` 承载区）、图片生成画布（`CanvasScreen` 状态栏 + 顶栏 + 分段栏 + 模型条一体化 + 底部 `0.5dp` `outlineVariant` 发丝线）、图片编辑、剪辑（`MediaStudioScreen`）、文档阅读/编辑、题库答题（`QuestionBankPracticeScreen`）、暗色终端（`ComputerScreen` 显式 `darkIcons = false` + 顶部安全区避让）。统一中性实底 `MaterialTheme.colorScheme.surface`/`background` 无缝延伸至状态栏。
  - **C 类·全屏媒体覆盖页（~5%）**：播放器、大图预览、相机、天气动态天空主屏。透明浮层 + 顶部轻 scrim + `KiyoriStatusBarAppearanceOverride`。
- **源码守护**：`KiyoriTopBarChromeContractTest` 与 `ReaderMistTokensTest` 锁定零 `selfBackdrop` 重绘、零生产 `KiyoriStatusBarSurface()` 调用、跨进程透明/实底对称、跨窗 L2 零透字与关键页面安全区合规。

## 何时应用

新增或修改任何页面顶栏、搜索栏或安全区处理时，必须先按 A/B/C 三类归属画布语义，直接由顶栏消费 `WindowInsetsSides.Top + WindowInsetsSides.Horizontal`，并跑通 `KiyoriTopBarChromeContractTest`。
