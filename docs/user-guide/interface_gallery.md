# Kiyori 界面与实机截图导览

本页帮助首次使用者把界面与实际入口对应起来。图片由作者于 2026-10-17 提供，来自 Android 实机；展示副本统一裁去顶部 128 像素系统状态栏，保留其余界面，未重绘控件或替换内容。
原图未附 APK 摘要与源码提交，因此这里只描述可见界面，不据此关闭设备或功能验收，也不代表 Flutter、Windows 等平台已有相同体验。

## 按任务找到入口

| 想做什么 | 界面与下一步 |
| --- | --- |
| 搜索网页或开始提问 | 首页切换搜索／AI；先看[首次使用](getting_started.md) |
| 与模型讨论和使用工具 | AI 对话；配置模型、服务和工具后再执行任务 |
| 人工浏览并与 AI 共用页面 | 浏览器；结合[项目代表任务](project_overview.md#任务一-共享网页与可检查的研究结果)体验 |
| 找到文档、音乐、媒体等功能 | [工具箱](toolbox.md)，再进入对应领域指南 |
| 浏览目录、整理文件和绑定工作区 | [文件与工作区](files_and_workspaces.md) |
| 管理脚本、插件、Skill 与 MCP | [扩展与工具](extensions.md)，仅启用实际需要的能力 |
| 管理网络、媒体、权限或数据 | [网络与媒体](network_and_media.md) · [数据与迁移](privacy_and_data.md) |

## 完整界面

### 首页

首页集中搜索、AI 切换与底部导航。天气和城市属于截图当时的配置与数据。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/home.png"><img src="../assets/screenshots/android-2026-10-17/home.png" width="300" alt="Android 实机：首页"></a>
</p>

### AI 对话

AI 对话显示输入、模型选择和回答。图中自我介绍是模型生成文本，不是对每项工具能力的独立验证；实际支持范围见[项目概览](../../README.md#核心能力)。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/ai-chat.png"><img src="../assets/screenshots/android-2026-10-17/ai-chat.png" width="300" alt="Android 实机：AI 对话"></a>
</p>

### 浏览器

浏览器显示真实网页与浏览工具栏。图中的 GoTab 页面、背景、头像、天气及日历来自第三方网站，不属于 Kiyori 自有页面设计。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/browser.png"><img src="../assets/screenshots/android-2026-10-17/browser.png" width="300" alt="Android 实机：浏览器"></a>
</p>

### 工具箱

工具箱按任务组织入口；显示入口不意味着所有模型、服务和运行环境已经配置。使用说明见[工具箱](toolbox.md)。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/toolbox.png"><img src="../assets/screenshots/android-2026-10-17/toolbox.png" width="300" alt="Android 实机：工具箱"></a>
</p>

### 文件管理首页

文件首页提供类型、快捷访问和存储位置；文件数量、容量和路径是拍摄设备的瞬时信息，不作为产品指标。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/files-home.png"><img src="../assets/screenshots/android-2026-10-17/files-home.png" width="300" alt="Android 实机：文件管理首页"></a>
</p>

### 双栏文件管理

双栏文件管理器展示目录与文件操作入口；Android、Linux 与 SAF 路径遵循各自权限，详见[文件与工作区](files_and_workspaces.md)。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/files-dual-pane.png"><img src="../assets/screenshots/android-2026-10-17/files-dual-pane.png" width="300" alt="Android 实机：双栏文件管理"></a>
</p>

### AI 扩展

扩展页区分脚本、插件、Skill 与 MCP。截图中的开关状态属于拍摄现场；服务密钥、运行环境及授权需分别配置。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/extensions.png"><img src="../assets/screenshots/android-2026-10-17/extensions.png" width="300" alt="Android 实机：AI 扩展"></a>
</p>

### 负一屏

负一屏集中收藏、书签、历史、下载和快捷入口。图中数量为当时会话状态。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/quick-access.png"><img src="../assets/screenshots/android-2026-10-17/quick-access.png" width="300" alt="Android 实机：负一屏"></a>
</p>

### 设置

设置按 AI、浏览器、文件、媒体及其他领域组织；迁移或导出前先看[数据说明](privacy_and_data.md)。

<p align="center">
  <a href="../assets/screenshots/android-2026-10-17/settings.png"><img src="../assets/screenshots/android-2026-10-17/settings.png" width="300" alt="Android 实机：设置"></a>
</p>

## 从界面继续到任务

先按[项目导览](project_overview.md)体验一条完整路径，再用对应领域指南配置细节。反馈时补充 APK 的 SHA-256、设备与系统、模型和工具配置，以及最短复现步骤；不要仅用截图日期推断源码版本。

返回[使用指南](README.md)或[项目首页](../../README.md)。
