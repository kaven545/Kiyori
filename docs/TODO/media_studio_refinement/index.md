---
status: verification_pending
---

# 工具箱剪辑深度优化与专业化重构

本专项记录 2026-11-25 对工具箱「剪辑」（`toolbox.ffmpeg_toolbox` / `Screen.FFmpegToolbox` / `studio/`）
进行的全链路审查修复、专业能力补齐与验收证据。起点提交为
`0473a10112e84121162505a4a375ee08cab8c0a5`（`main`），本页是该专项范围、阶段状态、验证证据与真机待验收项的唯一入口。

## 目标与边界

- 保持原生 Kotlin / Jetpack Compose UI 与 `:ffmpeg` 独立进程运行时（`FFmpegRuntimeClient`、`libopenh264` + `aac`/`libmp3lame`/`pcm_s16le`），不引入重型第三方原生渲染引擎。
- 保留 `toolbox.ffmpeg_toolbox` 路由、`Screen.FFmpegToolbox`、`FFmpegWorkbenchViewModel` 与 `FFmpegCommandBuilder` 高级终端兼容。
- 维持未发布开发期产品版本 `versionName = "0.1.0"`、`versionCode = 1` 与既有草稿目录 `KiyoriPaths.mediaStudioProjectsDir`，向后兼容 schema v1 草稿 JSON。
- 以唯一渲染契约 `MediaRenderPlan` 统一时间轴、预览与导出规则，彻底消除「所见非所得」、导出滤镜图失败、时长错乱、持久化竞态与 AI 虚假成功。
- 宿主 FFmpeg 与 JVM 单测不替代 Android 真机编码、发热、内存、触控、大字体与成品播放验收；真机现场项严格保留 `verification_pending`。

## 阶段计划

| 阶段 | 状态 | 交付与验收 |
| --- | --- | --- |
| 阶段 A：正确性与数据可靠性 | locally_verified | 统一 `MediaRenderPlan` 与 `StudioTimebase`；修复 F01–F06、F12–F21、F23–F26 全部导出滤镜图、时长、分割、并发/取消、持久化恢复与 AI 事务缺陷；通过 JVM 单测与宿主 FFmpeg 9.0.2 实际渲染验证 |
| 阶段 B：预览可信与规则统一 | locally_verified | 双视频 ExoPlayer 真实转场合成、倒放逐帧步进、视频 PiP 独立播放、多轨并发混音与 `LoudnessEnhancer`、画布归一化文字排版与真实描边、调色矩阵同步（F06–F11）；真机渲染效果待设备验收 |
| 阶段 C：手机编辑效率与适配 | locally_verified | 视口虚拟化时间轴、固定左侧轨道头（静音/隐藏/锁定）、原始累加非粘滞吸附、精确数值与时间码输入、长按多选、素材重连、草稿备份恢复、横屏分栏与 48dp 可达操作条（F27–F30）；真机多屏/大字体/长工程流畅度待设备验收 |
| 阶段 D：专业能力预览导出闭环 | locally_verified | 关键帧插值与 FFmpeg 表达式、变速曲线与分段音画变速、PiP 几何蒙版/羽化/反相/混合模式、音频声像/倒放/侧链闪避、按混音时间轴分段 STT 字幕（F22）已贯通模型、预览、导出与工具协议；真机复杂工程压测待设备验收 |
| 阶段 E：真机验收与交付 | verification_pending | 本地 JVM 单测、宿主 FFmpeg 实际渲染、文档/准备检查与串行 Debug APK 核验已完成；真机硬件编码、内存/发热、后台导出与成片播放待真机环境执行 |

## 核心架构变更

1. **统一渲染真源（[MediaRenderPlan.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaRenderPlan.kt)）**：
   - `StudioTimebase` 采用整数帧索引与有理数时间基（`frameIndexFromMs` / `msFromFrameIndex` / `stepFramesFromMs`），修复 30fps 累加漂移（F21）。
   - `MediaRenderPlan.resolve(project)` 统一计算主轨片段区间、相邻转场重叠保护（防止连续转场吞没短片段，F03）、工程总长与 `tailExtensionMs`（F05）、轨道状态投影、有效导出规格 `EffectiveExportSpec`（F26）及 8 通道 + 预设组合调色矩阵（F11）。
   - `StudioTextLayoutContract`、`SpeedCurveMapper`、`KeyframeEvaluator` 同时供预览绘制与导出编译/PNG 渲染消费，避免两套算法漂移（F07）。
2. **导出编译器、遮罩渲染与原子落盘（[MediaProjectCompiler.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaProjectCompiler.kt)、[MediaOverlayRenderer.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaOverlayRenderer.kt)、[MediaExportEngine.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaExportEngine.kt)）**：
   - GIF 分支零音频输入与滤镜链（`-map [vout] -an`，F01）；每段视频及每次 `concat`/`xfade` 均强制归一化 `setsar=1,fps,settb,format=yuv420p,setpts`（F02/F03）；纯音频导出与视频导出共用 `acrossfade`（F04）；尾部自动补黑与静音（F05）；统一背景 + 前景 `overlay` 使 `scale=1` 时偏移生效（F06）；支持文字旋转/动画 PNG、PiP 羽化蒙版 PNG/混合模式/混音、变速曲线、关键帧、声像与 `sidechaincompress` 侧链闪避。
   - `FFmpegRuntimeClient` 在协程取消时先触发 `remote.cancel` 并有限等待原生进程退出（F17）；导出引擎采用目标文件预留、同目录 `.part` `fsync` 原子移动、增量 `RandomAccessFile` 进度读取及导后 `probeMedia` 校验（F26）。
3. **状态并发、持久化与 AI 事务（[MediaStudioWorkspace.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaStudioWorkspace.kt)、[MediaStudioPersistence.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaStudioPersistence.kt)、[MediaAiCopilotEngine.kt](../../../apps/android/src/main/java/com/kiyori/feature/toolbox/screens/ffmpegtoolbox/studio/MediaAiCopilotEngine.kt)、[StandardMediaStudioTools.kt](../../../apps/android/src/main/java/com/kiyori/runtime/tools/builtin/standard/StandardMediaStudioTools.kt)）**：
   - 单一串行 `workspaceLock` + 有序单线程落盘执行器 + 修订号单调保护 + 墓碑过滤 + `.json.bak` 备份与损坏恢复（F12–F15）。
   - 原子任务/导出占位、`CANCELLING` 状态与代际过滤，统一 UI 与 AI 工具导出通道（F16/F17）。
   - 修复倒放分割排序与外侧淡入淡出保留（F18）、音频分离同步速度/倒放/淡入淡出与恢复原声（F19）、定格分割与合成封面渲染（F20）。
   - 流式 32KB PCM 波形与能量通量节拍检测（F23）、基于实际混音时间轴的分段 STT 字幕（F22）、全计划前置校验与原子撤销回滚的 AI Copilot（F24），以及 `schema_version = 2` 完整状态回读与严格参数校验（F25）。

## 30 项审查问题对照台账

| 编号 | 问题描述 | 状态 | 证据等级 |
| --- | --- | --- | --- |
| F01 | 带音频素材导出 GIF 触发 `a0 unconnected` 失败 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F02 | 主轨 `concat` 后接 `xfade` 时间基不一致失败 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F03 | 模型时长与导出转场重叠不一致及短片段吞没 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F04 | 纯音频导出未应用主轨转场重叠导致音画时长不同步 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F05 | 后置音频或叠层超出主视频尾部时被截断 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F06 | `scale=1` 时偏移被忽略及裁剪预览导出不一致 | 已修复 | 宿主 FFmpeg 9.0.2 实际执行 + JVM 单测 |
| F07 | 文字字号、描边、旋转、动画与选中框所见非所得 | 已修复 | JVM 合同单测 + 源码实现（真机视觉待验收） |
| F08 | 预览缺少真实转场渲染、倒放播放与视频 PiP 实时画面 | 已修复 | 源码实现（真机播放流畅度待验收） |
| F09 | 预览附加音频仅播第一条且不支持超 100% 增益 | 已修复 | 源码实现（真机混音听感待验收） |
| F10 | PiP 音频、旋转、蒙版与混合模式链路不完整 | 已修复 | 宿主 FFmpeg 9.0.2 蒙版执行 + JVM 单测 |
| F11 | 预设与色温冲突及 HDR 命名不实 | 已修复 | JVM 单测 + 源码实现 |
| F12 | `StateFlow.update` 回调内存在磁盘 I/O 与非纯状态变更 | 已修复 | JVM 单测 + 源码实现 |
| F13 | 异步编辑/分析结果缺少工程 ID 与修订号版本隔离 | 已修复 | JVM 并发/切工程单测 |
| F14 | 防抖落盘、删除、撤销与切工程存在覆盖竞态 | 已修复 | JVM 墓碑与修订单测 |
| F15 | 草稿 JSON 损坏静默丢失且缺少备份恢复入口 | 已修复 | JVM 损坏备份恢复单测 |
| F16 | 智能任务与导出并发占位存在竞态且 UI/工具导出双轨 | 已修复 | JVM 单测 + 源码实现 |
| F17 | 导出取消与临时目录清理竞态（`FFmpegRuntimeClient` 未等退出） | 已修复 | 源码实现（真机取消压测待验收） |
| F18 | 倒放片段分割顺序颠倒且复制转场/淡入淡出异常 | 已修复 | JVM 单测 |
| F19 | 分离音频丢失变速/倒放/淡入淡出且缺少关联恢复 | 已修复 | JVM 单测 |
| F20 | 定格不分割原片段，封面仅抓原始单帧而非合成画面 | 已修复 | JVM 单测 + 源码实现 |
| F21 | 30fps 步进累计漂移且图片时长受限于原视频上限 | 已修复 | JVM 单测 |
| F22 | 自动字幕仅读首段原文件且未按工程混音时间轴对齐 | 已修复 | 源码实现（真机 STT 实测待验收） |
| F23 | 波形 `readBytes()` 整文件入内存存在 OOM 且忽略静默/场景错误 | 已修复 | JVM 静默区间与流式实现单测 |
| F24 | AI Copilot 智能动作被外层 busy 误吞且批量计划无事务回滚 | 已修复 | JVM 事务回滚单测 |
| F25 | `media_studio` 工具参数校验宽松且状态回读缺失关键字段 | 已修复 | JVM 工具参数与回读单测 |
| F26 | 21:9 4K 规格扭曲画幅、导出规格展示漂移、进度全量重读与落盘非原子 | 已修复 | JVM 规格/进度单测 + 源码实现 |
| F27 | 长工程时间轴全宽布局、假正弦波形与解码器无界并发 | 已修复 | 源码实现（真机 60 分钟工程性能待验收） |
| F28 | 缺少轨道静音/隐藏/锁定、精确数值输入、多选与素材重连 | 已修复 | JVM + 源码实现（真机交互待验收） |
| F29 | 窄屏、大字体、横屏适配与 48dp 可达性不足 | 已修复 | 源码实现（真机多配置截图待验收） |
| F30 | 文档宣称超出已验证范围，缺少专项待验收边界 | 已修复 | 本专项与契约文档已同步收口 |

## 本地验证记录

2026-11-25 本地验证（起点提交 `0473a10112e84121162505a4a375ee08cab8c0a5`）：

1. 定向 JVM 单元测试与宿主 FFmpeg 9.0.2（`D:/01_Environment/Tools/ffmpeg/current/bin/ffmpeg.exe`）实际渲染回归：

```bash
.\gradlew.bat :app:testDebugUnitTest --tests "com.kiyori.feature.toolbox.screens.ffmpegtoolbox.*" --no-daemon --console=plain
```

- `FFmpegCommandBuilderTest`：3 tests, 0 failures, 0 errors, 0 skipped
- `FFmpegWorkbenchViewModelTest`：3 tests, 0 failures, 0 errors, 0 skipped
- `MediaProjectCompilerTest`：9 tests, 0 failures, 0 errors, 0 skipped（含宿主 FFmpeg 9.0.2 实际执行：带音频 GIF 导出、4s+1s+4s `concat`+`xfade` 精确 8.55s 输出、2s+2s 0.5s 转场 MP4 与 WAV 同为 3.50s、2s 主视频+3s–5s 后置音频+`scale=1` 偏移+PiP 圆形蒙版精确 5.00s 输出；注：宿主 MP4 用例因环境无 `libopenh264` 仅替换视频编码器为 `libx264`，滤镜图与 GIF/WAV 参数零改动）
- `MediaStudioWorkspaceAndToolsTest`：7 tests, 0 failures, 0 errors, 0 skipped（含 v1 迁移、损坏备份恢复、墓碑防复活、倒放分割、音频分离与恢复、异步修订隔离、AI Copilot 全计划校验与事务回滚、`media_studio` 工具参数校验与 v2 回读）
- 合计 22 项全部通过。

2. 串行 Debug APK 构建与产物核验：

```bash
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

- 构建结果：`BUILD SUCCESSFUL in 1m 59s`（含 `:app:verifySingleDebugLauncher`、`:app:verifyDebugScriptProxyRuntimePackaging`、`:app:verifyDebugPlayerRuntimePackaging`）。
- 产物路径：`build/android/app/outputs/apk/debug/app-debug.apk`
- 产物大小：`709860795` 字节（构建时间 `2026-11-25 02:12:12 +08:00`）
- SHA-256：`f106dc5f7015d978cfeb4fd87058e1391c50544b8aa72665dd67e20dee7fd1f3`

3. 文档与正式准备检查：见提交前执行的 `check_documentation.py --write-catalogs` 与 `check_formal_readiness.py --repository . --require-main` 实测结果。

## 待真机验收清单（verification_pending）

以下项目依赖真实 Android 设备、手机编解码器与系统交互环境，当前尚未在真机执行：

- 真机 `:ffmpeg` 独立进程下 `libopenh264` 480p/720p/1080p/4K 与 GIF/WAV/MP3/M4A 实际导出，以及系统相册、VLC、微信转发播放兼容性验证。
- 5 分钟与 30–60 分钟多轨工程在真机上的时间轴缩放/滚动帧率、内存峰值、解码器发热与缩略图缓存回收验证。
- 预览与导出真机视觉逐帧比对（构图偏移、非居中裁剪、旋转/描边/动画文字、9 种双通道转场、PiP 羽化蒙版与混合模式、8 通道调色与 12 套滤镜）。
- 导出中途取消、切后台导出保活/恢复、存储空间不足告警与公共下载目录写入权限验证。
- 360dp 窄屏、系统大字体（2.0x）、横屏/平板分栏、深浅色主题与 TalkBack 无障碍朗读的实际 UI 截图与交互验证。
- 真实语音 STT 引擎在多段变速/裁剪/混音工程上的时间轴字幕对齐验收。
