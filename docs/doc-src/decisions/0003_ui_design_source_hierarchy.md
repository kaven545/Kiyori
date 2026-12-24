---
status: accepted
date: 2026-07-22
---

# UI 设计来源层级

## 背景

Kiyori 同时拥有两类设计来源：当前 Operit AI 原版界面提供成熟的 AI 视觉体系，旧 `kiyori-android` 提供 Kiyori 浏览器、首页、负一屏、媒体和文件等页面设计。如果逐页自由混用，两部分会形成明显不同的产品观感。

## 决策

> **2026-12-24 视觉权威更新**：本决策中的视觉来源优先级已由
> [ADR 0010：`dsh-Go` 第一视觉与交互标准](0010_dsh_go_visual_and_interaction_standard.md) 取代——后续全应用以
> `dsh-Go` 体系作为第一视觉与交互标准，同步保留 Android 48dp 触控底线、无障碍语义与 Kiyori 既有产品合同。
> 下方参考来源存档节继续有效。

2026-11-10 用户要求全应用统一专业 Material 设计，当前视觉权威更新为
[Kiyori Material 设计系统](../architecture/material_design_system.md)。下述来源保留历史归属，
不再要求逐项复刻上游外观；本轮实施与未验收范围见 [UI 专项](../../TODO/ui_style_unification/index.md)。

- Material 3 官方规范决定组件语义，Kiyori 共用主题、token 与组件决定全局视觉
- Kiyori 产品合同负责默认色板、导航、内容、能力及状态所有权；用户字体、字号和配色保持有效
- Operit 原版为 AI 交互与既有组件的来源参考；玻璃效果遵守已有用户配置，不作为全局设计的必要条件
- `Kiyori-CN/kiyori-android` 负责 Kiyori 自有页面的内容结构、导航意图、浏览器行为和功能布局参考
- 已接受的 Kiyori 产品合同负责最终行为；参考实现不能覆盖本项目已经确认的页面归属和交互规则
- 旧 Kiyori 页面保留有效结构和行为，组件、形状、排版、图标与动效遵循同一 Material 合同；默认色板遵守 [专业浏览器灰白默认主题](0007_professional_browser_theme.md)
- 两份参考仓库只提供可定位到提交、文件和符号的来源证据，不成为运行依赖

当前参考基线：

- Operit：[ef00abc5099187b4665957e9697cb743c81fa154](https://github.com/AAswordman/Operit/tree/ef00abc5099187b4665957e9697cb743c81fa154)
- kiyori-android：`24a2dfa91f0a4166dc58e5c4732d11861173f766`（仓库已退役，取用方式见下节）

## 参考来源存档

`Kiyori-CN/kiyori-android` 于 2026-09-17 退役：GitHub 远端仓库与本地工作副本均已删除，
原先按提交号构造的 GitHub 链接不再可达。该仓库的全部历史已打包为 git bundle 保存在开发机，
`24a2dfa9` 及其全部源文件仍可完整取回：

```powershell
git clone "D:\01_Environment\Legacy\Android\kiyori-android-retired-20260917\kiyori-android-full.bundle" <目标目录>
```

归档目录内的 `README.md` 记录了打包时的校验结果与只取单个文件的方式。

本节是全部文档中唯一记录该归档机器路径的位置。其余文档引用这一来源时只写
`kiyori-android@24a2dfa9` 并链接回本决策，不再重复本机绝对路径，也不再写出失效的 GitHub 链接。
Operit 参考仓库仍在上游，不受影响。

## 影响

- 新页面不得建立与 Kiyori 共用设计层并行的硬编码颜色、Typography、Shape 或通用组件体系
- 2026-09-10 文件管理器采用[原创产品方案](../architecture/kiyori_file_manager.md)：双位置等通用能力保留，
  页面组合、按钮和文案重新设计；此前 MT 截图几何不再作为当前 UI 验收依据，仍复用 Kiyori 主题 token。
- UI 评审需要同时检查功能来源和视觉来源
- 浏览器页面可以按旧 Kiyori 进行 source-port，但不能原样保留其独立硬编码主题
- 上游 Operit UI 更新需要先评估是否改变 Kiyori 共用的视觉 token 或组件合同
- 页面对照文档必须记录参考提交、源文件、目标文件和刻意差异

## 相关资料

- [Kiyori 产品壳与导航架构](../architecture/kiyori_product_shell_and_navigation.md)
- [模态 AI 左抽屉导航](0004_modal_ai_drawer_navigation.md)
- [产品壳实施计划](../../TODO/kiyori_product_shell/index.md)
