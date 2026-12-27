# 文字转语音双页与合成文件重做

## 2026-12-27 中转目标选择

- W128 / G667 仅处理 F87-09。按[中转语音目标](../../doc-src/contracts/speech_synthesis.md#中转语音目标)
  统一来源判定，保留旧偏好和 HTTP 别名顺序。工作台允许重新选择失效的固定配置。
- V87-09、V97-05 保持 `verification_pending`。本轮只静态审阅，未运行编译、测试、构建、
  文档检查或设备验收。后续运行 `KiyoriTtsRelayEngineTest`，用冷缓存确认失效 ID、过期系统语音名
  和未知别名零引擎创建，重选后可合成。另验系统默认语音、阅读桥、试听和 HTTP 显式别名。

## 任务契约与阶段

- 起点：2026-10-19，`main` / `faa3a2eb8513e601d0ad676ec3b0ec83563c277d`，工作区干净。
- 目标：工具箱提供文本、文件、合成进度、取消、试听和 SAF 导出；设置复用模型与 API / STT 的页面、卡片和输入组件，显式保存配置与测试草稿。
- 范围：唯一 speech profiles owner、系统 TTS、官方平台目录与协议、原有引擎兼容、音频文件生成，以及用户追加的豆包账号和 STT 登录态共用；不修改版本、子模块或设备状态。
- 授权：本地实现与验证、使用用户提供的智谱凭据进行短句测试、本轮精确文件提交推送。凭据不得进入项目、文档、日志和日记。
- P1 调查：核实接口、模型和音色，诊断 Next；已完成。智谱短句请求返回 HTTP 200 / WAV；Next 原固定 HTTP 服务普通请求 502、直连失败，无法修复远端服务，已移除新建选项和默认绑定，保留已有用户 HTTP 数据。
- P2 实现：已完成配置草稿与 CAS 保存、平台原生协议和音色选择、系统音色获取、完整分段合成、文件读取、试听与 SAF 导出。
- P3 反向审查：已覆盖取消与异常不发布半成品、不自动重试计费请求、不记录正文/凭据、不向下载地址转发凭据及旧配置兼容。
- P4 验证交付：定向 JVM、文档检查、串行 Debug APK 与签名/ABI 审计、新鲜克隆、提交和推送均已通过；设备 UI / SAF / 系统 TTS 与未持有凭据的平台保持 `verification_pending`。

## 设计与风险

- 追加范围（用户本轮明确要求）：设置“我的账号”新增豆包 Cookie / Kiyori 浏览器登录；设备绑定加密账号 owner 同时供豆包 STT 与网页 TTS 使用。用户提供 Cookie 仅用于授权测试，禁止写入项目与过程记录。账号信息接口与音色查询已实际返回成功；音频与共享链路继续验证。
- 用户补充的讯飞插件确定 `574645670` 为讯飞智作聆小璎 Pro；官网公开签名与试听返回 HTTP 200 / WAV。增加独立网页试听引擎，使用官网 `listen=1` 流程，不复制插件的自动跨供应商替代、符号改写和失败重试。

- 新装唯一初始 TTS 配置为“默认配置”/系统 TTS；不改变已选择的历史引擎与参数。Next 已有配置作为普通 HTTP 历史数据保留，不继续预设不可用公共服务。
- 引擎目录区分系统、本地、HTTP、自有平台协议；智谱、硅基流动、阿里百炼 Qwen、火山 V3、讯飞超拟人独立适配。旧 MiniMax/MiMo/豆包/OpenAI/VITS 参数继续可编辑。
- 合成任务固定启动时配置；文本按平台上限前的共同安全长度分段，保持 Unicode 与完整文本顺序。原文件只读；超过明确大小/字数限制应拒绝，不能静默截断。
- 任务临时目录隔离，只有全部音频合并成功才发布结果；取消/失败保留上次成功结果。导出使用用户选择的 SAF 目标，不申请广泛存储权限。
- 音色目录是 2026-10-19 官网快照，免费指具体试用/音色授权，不能声称平台永久免费；控制台额度与计费为准。
- 聆小璎：官网试听验证 `574645670` 对应用户指定 Pro；与开放平台助手 `x4_lingxiaoying_assist` 分属不同产品，不混用 ID，不承诺永久免费或商用权限。
- 回滚：Git 还原本轮代码；新增配置字段均有默认值，旧数据可读取。系统默认仅影响首次初始化。

## 官方依据

- [智谱 GLM-TTS API](https://docs.bigmodel.cn/api-reference/模型-api/文本转语音)：`glm-tts`、七种音色、WAV 二进制。
- [硅基流动音频接口](https://docs.siliconflow.cn/docs/api/audio-speech-post)：CosyVoice2 与八种预置音色。
- [阿里云 Qwen-TTS API](https://help.aliyun.com/zh/model-studio/qwen-tts-api)及[音色列表](https://help.aliyun.com/zh/model-studio/qwen-tts-voice-list)：模型/音色必须配套。
- [火山 V3 HTTP 合成](https://docs.volcengine.com/docs/DoubaoVoice/unidirectional-streaming-text-to-speech-http?lang=zh)：资源 ID、分块 JSON 音频与完成状态。
- [讯飞超拟人接口](https://www.xfyun.cn/doc/spark/super%20smart-tts.html)及[助手音色表](https://www.xfyun.cn/doc/tts/virtual_human/API.html)：WebSocket、鉴权、逐帧音频，产品间音色不能混用。
- [讯飞智作](https://peiyin.xunfei.cn/)：官网公开试听签名与 `listen=1` 合成，聆小璎 Pro 已取得可解码音频。
- [豆包网页版](https://www.doubao.com/chat/)：账号验证、音色目录及 TTS WebSocket；不承诺网页协议稳定性，不复制第三方插件的身份轮换、跨平台替代或自动重试。

## 验证证据

2026-10-20 本地验证：

- `:app:testDebugUnitTest` 定向覆盖 `TtsSynthesisContractTest`、`SpeechServicesDefaultProfileTest`、`SpeechProfilesIntegrationTest`、`DoubaoCookiePolicyTest` 和 `DoubaoAsrClientTest`，`BUILD SUCCESSFUL`。
- `python -B ci/script/check_formal_readiness.py --repository . --require-main` 通过；`python -B ci/script/check_documentation.py --repository .` 检查 581 个文件、0 个问题；`git diff --check` 通过。
- `:app:assembleDebug --no-daemon --console=plain` 通过，240 项任务；包含单一 Debug launcher、Script Proxy 与播放器运行时打包检查。
- `tools/cross_platform/audit_android.py` 审计 `build/android/app/outputs/apk/debug/app-debug.apk` 通过：598,930,985 字节，SHA-256 `b6639c63d6665e0e0adc1178e4c1c2bd6ddb1fc6ff996cf7e8c58da3e96c69b5`，`com.kiyori` / `0.1.0` / `versionCode 1` / ARM64 / 71 个 native 库；V2 签名、16 KB ZIP/ELF、JNI 和 companion APK 检查通过，`deviceVerified=false`。审计报告为 `work/cross_platform/tts_synthesis_apk_20261020.json`。
- 豆包账号真实接口/音色目录与讯飞智作官方试听、智谱短句请求的 HTTP/音频结果仅证明当时服务可访问；不等同于应用内端到端、登录态持久化或授权/计费现场验收。凭据未写入仓库或日记。
- 候选提交 `f5c9a073d5c8265856753aaad9f7079fd4d4feac` 的新鲜克隆检查通过。已推送至 `origin/main`；远端 ref 核对与最终工作区状态见本轮收尾。
- 剩余 `verification_pending`：Android 系统 TTS、KeyStore、SAF、真实平台配置与页面交互仍需设备/用户现场验证；本轮未操作设备。
