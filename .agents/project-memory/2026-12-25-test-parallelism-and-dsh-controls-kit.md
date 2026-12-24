# 2026-12-25 测试并行调优、Android 15 排版修复与 dsh-Go 统一控件库

## 关键发现与决策

- **单测提速与硬件并行纪律**：
  - 根因定位：此前 `:app:testDebugUnitTest` 耗时 9 分 03 秒，主要因为 `maxParallelForks` 未配置（单进程顺序跑 1,155 套件），且前三大慢测试占 45% CPU 时间：`EditorIncrementalLayoutTest`（90.90s，Mockito `mockConstruction(SpannableStringBuilder)` 拦截百万次 `charAt`）、`AnimeScreenTest`（82.94s，每次 `settle()` 分配 12 张全屏 Bitmap）、`DocumentNovelTypesettingTest`（41.84s，API 35 中文两端对齐触发 $O(N^2)$ 整块重复测量）。
  - 在 10 核（6 P 核 + 4 E 核）/ 16 线程 / 64 GB 内存主机上，实测 **4 个常驻热并行进程（不设 `forkEvery`）** 优于 6 进程 + `forkEvery(120)`：避免 Robolectric 沙箱频繁冷启动和 P 核争用，全量 7,379 项单测耗时从 9m03s 降至 5m57s。
  - 修复 `DocumentNovelTypesetting.kt` 为按自然段局部二分校正后，`DocumentNovelTypesettingTest` 由 41.84s 降至 18.24s，并同步消除 Android 15 长文小说阅读的真实排版卡顿；`EditorIncrementalLayoutTest` 切换为 Robolectric 真实 `SpannableStringBuilder` 后由 90.90s 降至 3.63s。
  - 执行增量单测时切勿随意添加 `--rerun-tasks`，否则会强制重跑所有子模块 CMake/KAPT/Kotlin 任务。
- **统一 dsh-Go 控件真源（`com.kiyori.ui.components.KiyoriDshControls`）**：
  - 新增 `KiyoriGlassCard`、`KiyoriSwitch`（等大圆钮 + WCAG 对比度守卫）、`KiyoriSlider` / `KiyoriSliderRow`（注意 Material3 1.4+ 带自定义 `thumb`/`track` 的 `Slider` 必须传 `SliderState(value, steps, trackRange)`）、`KiyoriFloatingTopBar`、`KiyoriSectionHeader`、`KiyoriEmptyState`、`KiyoriStatusChip`、`KiyoriCapsuleChip`、`KiyoriInlineNotice`、`KiyoriSheetHeader` / `KiyoriSheetIconButton` / `KiyoriSheetActionRow`、`KiyoriPrimaryButton`。
  - 后续 Wave 2–Wave 6 迭代直接复用该控件库并在 `docs/TODO/ui_style_unification/index.md` 接力推进。
