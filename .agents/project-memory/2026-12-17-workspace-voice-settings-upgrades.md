# 2026-12-17 工作区导航修复、语音架构升级与设置页 2.0 优化

## 关键架构决策与落地事实

- **工作区返回栈与手势锁隔离（`ChatViewModel` / `AIChatScreen` / `KiyoriAppShell` / `WorkspaceScreen`）**：
  - `ChatViewModel` 通过 `workspaceReturnPanel` 记录打开工作区前的来源面板（如从五页签「工作台」进入），`closeWorkspacePanel()` 恢复来源面板而非总是落回 `CHAT`。
  - `WorkspaceScreen` 在子页前注册 `BackHandler(enabled = isVisible && systemBackEnabled)`，并向 `WorkspaceSetup` / `WorkspaceManager` 透传 `systemBackEnabled`，杜绝隐藏工作区或根页 Back 穿透至软件首页 Pager。
  - 双层防御手势锁：`AIChatScreen` 仅在 `isCurrentScreen && aiHostSystemBackEnabled` 时上报手势锁定；`KiyoriAppShell` 通过 `resolveEffectiveAiHomeGestureBlocked` 将 `aiHomeGestureBlocked` 严格限定在 `SoftwareHomePage.AI_HOME` 页。
  - `WorkspaceSetup` 迁移至 `KiyoriSettingsWorkspacePage`，提供三段环境切换器（Android 本地 / Linux 终端 / 真实 SAF `OpenDocumentTree` 授权与权限探测）、复用最近对话绑定工作区及带分类/自定义目录名的模板抽屉。

- **全屏语音通话防回声、空闲超时与独立推理配置**：
  - 默认唤醒词切换为「开始对话」（7 套多语言同步，并通过 `WakeWordPreferences.migrateWakePhraseIfNeeded()` 平滑迁移旧默认词而不覆盖用户自定义词）；默认空闲超时上调为 20 秒并支持 0（永不退出）与退场前 3 秒倒计时轻触续期。
  - 4 层抗回声：`SpeechVoiceCallAudioPolicy`（`MODE_IN_COMMUNICATION` + 耳机检测）、`SpeechAudioInput`（自动升级 `VOICE_COMMUNICATION` + 硬件 AEC/NS/AGC）与 `QueuedTtsPlayback`（`USAGE_VOICE_COMMUNICATION`）、问候语同步播完 + 380ms 尾音保护窗、`VoiceEchoTextGuard` 文本回声指纹过滤。
  - `VoiceService.hasPendingPlayback` + `QueuedTtsPlayback.hasPendingOrPlaying` 消除句间合成假空闲；`startInactivityMonitor` 仅在严格 `LISTENING` 且无待播 TTS、无 AI 生成时推进倒计时。
  - 语音专属模型与思考策略（`FORCE_OFF` / `FOLLOW_CHAT` / `FORCE_ON` + 1..5 级强度）在 `MessageProcessingDelegate` 的 `PromptFunctionType.VOICE` 分支解析，并通过 `RequestThinkingQualityOverride`（`ThreadLocal.asContextElement`）透传至全部 8 个 LLM Provider，零侵入主文字对话。

- **TTS 并发预取与 STT 提速/后处理**：
  - `TtsSegmenter.nextAdaptiveSegmentEnd` / `splitAdaptive` 实现首句 8 字+弱标点快切、后续短句自动合并（24..96 字）；`QueuedTtsPlayback` 升级为 3 路有界并发预取 + 4 槽有序 FIFO 管道；`SpeechInteractionManager.enqueueSpeak` 在锁外等待播放完成。
  - `DoubaoAsrClient` 按 Cookie SHA-256 指纹缓存首页会话参数 30 分钟（连接建立前失败自动失效，绝不静默降级为游客），跳过每轮重复下载最高 10 MiB 豆包首页。
  - 新增 `SttTranscriptPostProcessor` + `SttPostProcessPreferences`（热词模糊替换、短句去句号、中英空格）。

- **设置页 2.0 视觉统一（严守既有契约测试）**：
  - 保留 `KiyoriAccountCenterUiTest`、`KiyoriSettingsPagesTest`、`KiyoriSettingsSearchTest`、`ThemeAndBackupSettingsContractTest` 全部契约；在 `KiyoriSettingsUi` 新增 `KiyoriSettingsActionRow`，彻底清除 Bilibili / Doubao / GitHub 详情页的 `FlowRow` 散装按钮，豆包登录升级为 `KiyoriModalBottomDrawer`。
  - AI 助手、界面定制（三段可视化主题快切）、数据备份根页均补齐顶部概览 Hero 卡；`GlobalDisplaySettingsScreen` 将通知/后台/虚拟屏/Root 系统参数收纳至可折叠高级区；STT/TTS 设置页新增状态摘要卡、热词后处理、合成耗时统计与清洗正则预设。
