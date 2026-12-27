# 语音转文字

## 所有权与入口

工具箱工作台负责录音、文件输入、任务和正文；设置中的语音转文字负责配置管理。
两页共用 `SpeechServiceProfilesPreferences` 和同一当前 STT profile，不持久保存另一份引擎选择。
保存配置仅表示本地持久化成功，不表示服务已连通；打开页面不自动录音或提交在线请求。
初次安装的 STT 配置名为“默认配置”，默认引擎为 Sherpa NCNN（本地）；迁移已有配置时
保留名称、选择和凭据。工作台顶栏右上角进入设置，两页复用模型与 API 的卡片、选择器和输入组件。

## 音频与任务

一次录音操作只申请一次麦克风权限。等待期间只在当前页面内存中保留所选配置和语言，
不写入界面恢复状态。授权返回时复核实际权限、当前页面、录音模式、空闲状态、完整配置、
语言、保存状态及本地模型是否就绪。同一配置 ID 下的修改也会使这次请求失效。
离开页面、切到文件模式或宿主停止后丢弃请求，迟到的回调不能启动录音。
拒绝后可手动打开应用权限设置，或主动选择文件转写。从设置返回只复核权限，不自动录音。

录音和系统选择的音频归一为 16 kHz、单声道 PCM16。常规引擎读取完整临时文件；
支持实时 PCM 的豆包在会话准备成功后开始采集并边录边传，结束后仍需完整协议确认。
准备阶段不显示正在录音；音频流有界，慢网络超出发送积压上限明确失败，不丢帧或交付截断文字。
输入、解码结果与响应有界，超限明确失败，不交付截断音频。只有用户主动开始后才访问在线服务。
任务中冻结配置；结束录音与取消任务语义不同。成功结果追加到正文，失败和取消保留原正文。
任务期间按返回须先确认，确认后等待取消完成并离开。确认期间识别自然完成时，工作台保留已识别正文，直至用户选择。
正文处理期间禁止编辑，完成后支持编辑、复制、系统分享与主动保存 TXT；不自动保存录音或历史。
清空正文同时重置音频时长、错误、进度与待导出快照；任务期间不允许清空。

## 服务

- 本地 Sherpa 使用原本地模型和唯一实例租约；不建立平行模型 owner。
  模型权重（`sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13`，约 134.8 MiB）不再打入首包 APK，
  改由唯一所有者 `SherpaSttModels` 按需下载（支持显式选择 HF-Mirror / HuggingFace 源、Range 断点续传、
  逐文件 SHA-256 校验与原子安装）或由用户导入官方离线包；已有用户磁盘中已解包的完整模型直接识别为就绪，
  识别期间持有租约防止并发删除，模型未就绪时明确提示下载而不静默切换云端服务。
  连续采集的全部帧交给模型自身端点检测，不用独立 VAD 丢弃轻声和静音帧；
  停止时补齐 0.5 秒尾部上下文、结束输入并排空解码，再发布最终文字。
- OpenAI 兼容和 Deepgram 继续使用 profile 的端点、密钥和模型，接入同一文件转写边界。
  严格解析 JSON 的文字字段；HTTP 错误、HTML 提示、错误对象和缺字段不交付为识别文字。
- 豆包网页版使用网页初始化和 VoiceGenie WebSocket。无需用户 API Key；未配置账号时使用游客会话，
  已在“设置 → 我的账号”登录时，从 `DoubaoAccountRepository` 获取同一份凭据用于网页初始化和 WebSocket。
  登录态过期明确失败，不静默改用游客。账号只在用户主动导入 Cookie / Kiyori 浏览器登录态后建立。
  音频发送至豆包；这是网页接口适配，网页和服务可变化，不等同于火山引擎官方 API。
  工作台和助手录音共用实时 PCM 路径，避免结束录音后再等时重传；文件模式仍按原时长发送。
- 微信参考实现依赖 Windows 微信及原生 iLink/鉴权，当前未提供独立 Android 直连；不显示虚假可用项。

豆包只在 `ASREnded` 与 `SessionFinished` 完成、且存在最终文本时交付；EOF、临时文本、
HTTP 成功或任务建立均不表示识别完成。失败不自动重发、初始化新身份或切服务。
取消是尽力停止本请求和释放本机资源，不能撤回已经发送的音频。

助手对话把 partial 作为当前分句的可修订快照，只追加已确认 final；静默触发停止采集，
不直接发送 partial。停止完成前的分句 final 不代表整个录音完成，停止后读取最后确认结果，
无需固定等待三秒。最终网络等待可取消，资源释放仍保证完成；服务错误同步结束录音 UI 状态。

2026-10-20 使用用户授权的登录态完成网页 TTS → PCM → VoiceGenie STT 回环，识别正文正确，
标点由服务归一化。该证据证明账号可共用，不证明登录能提升识别速度或额度；实时采集与尾部完成仍是延迟优化的主要路径。
本地完整帧和尾部处理依据 [Sherpa 端点检测](https://k2-fsa.github.io/sherpa/ncnn/endpoint.html)
及[文件识别尾部上下文](https://k2-fsa.github.io/sherpa/ncnn/python/index.html)。

## 官方付费预设

六家预设与自定义 OpenAI/Deepgram 共用同一 profile、工作台任务和显式保存流程。
新增可选字段 `appId`、`accessKey`、`apiSecret` 缺省为空，旧配置可直接读取；
Tencent 的 `apiKey` 对应 SecretKey、`accessKey` 对应 SecretID，讯飞使用独立 APISecret。
切换引擎采用无凭据的默认配置，不携带原供应商密钥；不自动创建或选中付费配置。
官方预设要求 HTTPS/WSS，拒绝协议路径不匹配和额外查询参数；支持用户主动改为对应服务的专属端点。

| 预设 | 协议与鉴权 | 输入约束 |
| --- | --- | --- |
| 智谱 GLM-ASR | multipart，Bearer，`glm-asr-2512`，`stream=false` | 单段 ≤30 秒，发送 WAV |
| 火山引擎豆包语音 | 官方 nostream WebSocket 二进制协议，X-Api-Key 与资源 ID，默认 `volc.seedasr.sauc.duration` | 本预设 ≤60 秒，PCM 按原时长上传，等待最终帧 |
| 讯飞听写 | 官方 iat WebSocket，AppID/API Key/APISecret，HMAC-SHA256 | 单段 ≤60 秒，PCM 按原时长上传，等待 status=2；长静音提前结束明确失败 |
| 阿里云百炼 | chat 音频 JSON，Bearer，`qwen3-asr-flash` | ≤5 分钟，Base64 编码后 ≤10 MB |
| 腾讯云极速版 | 原始 WAV，AppID/SecretID/SecretKey，HMAC-SHA1 | 保留工作台 25 MiB PCM 上限；16k 引擎决定语种 |
| 小米 MiMo | chat 音频 JSON，api-key，`mimo-v2.5-asr` | Base64 编码后 ≤10 MB，中英文 |

仍同时受工作台的输入/解码上限约束。超限在上传前拒绝，不自动拆分、截断、上传对象存储、
切换服务或重试。计费、地域、服务开通和账户额度由供应商控制台决定，不在本地硬编码价格。
腾讯/讯飞签名依赖准确的设备时间；设置保存不代表账户、模型和额度验证成功。
Chat 结果只有 finish_reason=stop 才交付，腾讯要求 code=0，WebSocket 必须收到完整结束标志。
唤醒识别继续使用原本地引擎，新增在线服务不能触发后台音频外发。

2026-10-19 核实的官方来源：

- [智谱语音转文本](https://docs.bigmodel.cn/api-reference/模型-api/语音转文本)
- [火山引擎流式识别协议](https://docs.volcengine.com/docs/DoubaoVoice/LargemodelstreamingautomaticspeechrecognitionAPI?lang=zh)
- [讯飞听写 WebAPI](https://www.xfyun.cn/doc/asr/voicedictation/API.html)
- [百炼 Qwen-ASR](https://help.aliyun.com/zh/model-studio/qwen-asr-api-reference)
- [腾讯云录音文件识别极速版](https://cloud.tencent.com/document/product/1093/52097)
- [小米 MiMo-ASR API](https://mimo.mi.com/docs/zh-CN/api/audio/Speech-Recognition)、
  [音频编码限制](https://mimo.mi.com/docs/en-US/quick-start/usage-guide/audio/Speech-Recognition)

## 证据边界

协议参考 `kuxiaowo/wechat-asr-bridge` 的 `2b4657f`，保留 MIT 许可与版权。
实施与验收记录见[专项](../../TODO/speech_transcription_rework/index.md)。
构建、模拟协议测试和历史桌面成功不能代替 Android 录音、在线服务和 UI 现场验收。
