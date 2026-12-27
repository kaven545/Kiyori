# 文字转语音

## 页面与配置所有权

工具箱文字转语音工作台和设置中的同名页面复用统一页面、卡片、选择器与输入组件。
工作台顶栏右上角进入设置；配置设置通过按钮返回工作台，两页共用唯一 TTS profile 选择。
新装“默认配置”使用系统 TTS；旧 profile 列表、选择、参数和 HTTP 数据均保留。
原 Next 公共服务不可用，删除新建预设，不重写已经保存的 HTTP 配置。

`SpeechServiceProfilesPreferences` 提供原子 snapshot 与 profile CAS 更新；草稿显式保存，
测试使用草稿快照和独立 `VoiceService`，不修改活动配置或接管 AI 对话实例。
保存与 legacy 投影写入完成后重置 factory；AI 对话仍通过唯一 service owner 获取当前实例。
引擎切换产生对应平台的完整预设；更改平台后必须重新填写对应凭据，不跨平台复用密钥。

## 中转语音目标

系统 TTS、阅读桥、工作台中转试听与本地 HTTP 中转共用 `KiyoriTtsRelayEngine`。
请求未指定目标或系统传入默认语音名 `kiyori-default-zh-cn` 时，先读固定中转配置 ID。
只有未固定配置时才跟随当前活动项。固定 ID 已失效时，工作台提示重新选择，保留原偏好。

显式目标优先于中转偏好。阅读与试听只接受精确配置 ID，系统语音名 `kiyori-profile-<id>`
和 HTTP 中相同前缀的目标也只按 ID 解析。HTTP 普通目标依次匹配精确 ID、忽略大小写的
配置名和音色 ID。同一类有多项命中时沿用配置列表顺序。任何指定目标未命中都在创建
语音引擎前报错，不改投其他配置，失败记录不回显未解析的请求目标。

## 平台与协议

预设定义、端点、模型、音色、来源和计费说明集中在 `OfficialTtsPresets`。
目录为 2026-10-19 的官方快照，音色授权和赠送额度以平台控制台为准。

| 引擎 | 协议与结果 | 凭据及限制 |
| --- | --- | --- |
| 系统 TTS | Android `synthesizeToFile` | 已安装的系统引擎/语言包；指定音色缺失明确失败 |
| 智谱 GLM-TTS | HTTP 二进制 WAV，`glm-tts` | Bearer Key，七种内置音色 |
| 硅基流动 | OpenAI 形状 HTTP，CosyVoice2 | Bearer Key，八种模型前缀音色；旧短 ID 保留其含义 |
| 阿里百炼 | Qwen3-TTS Flash SSE Base64 音频 | Bearer Key，等待 `finish_reason=stop` |
| 火山 V3 | 单向 HTTP 分块 JSON | X-Api-Key、资源 ID；完成码 `20000000` |
| 讯飞超拟人 Pro | WebSocket 逐帧音频 | AppID + APIPassword，或 APIKey + APISecret HMAC；结束状态 2 |
| 讯飞智作网页试听 | 官网公开签名与试听音频 | 无开放平台 Key；聆小璎 Pro ID `574645670`，受官网试听限制 |
| 豆包网页版 | 官方网站 TTS WebSocket AAC | 共享豆包账号；须 `finish` 事件、正常关闭与非空音频 |
| 既有引擎 | HTTP、OpenAI、Realtime、MiniMax、MiMo、豆包 V1、VITS/Piper | 保留既有引擎与配置，增加文件合成入口 |

不自动重试计费请求、不跨平台替代、不把错误或截断流作为成功音频。
官方 HTTP 适配禁止重定向转发密钥；阿里直接解码 SSE 数据，不向返回的下载地址转发凭据。
单段音频/响应有界为 32 MiB，网络任务有超时与取消；日志不输出正文、Cookie、密钥或完整错误响应。
Realtime EOF/提前关闭不能交付半成品，取消会关闭 WebSocket。

## 文本、文件与音频

输入上限 50,000 UTF-16 字符、400 段；按最多 400 字符分段，优先标点，保持 Unicode 边界和原文顺序。
不截断正文，不并行提交计费请求。空白段不调用平台；清洗正则只影响既有自动朗读路径，不改写工作台原文。

系统文件选择器只读导入 TXT、Markdown、DOCX 和文字型 PDF，原文件不修改。
文件上限 25 MiB；TXT 支持严格 UTF-8、UTF-16 LE/BE 与 GB18030，解码失败明确提示。
DOCX 只取正文 XML（最多 16 MiB），拒绝文档声明；PDF 最多 500 页，不包含 OCR。
提取结果仍受 50,000 字符上限约束，权限不足、加密或超限明确失败。

每次任务创建独立目录、冻结 profile，逐段合成并用现有 FFmpeg owner 解码为 24 kHz 单声道 PCM16。
单段解码音频最多 32 MiB、最终 PCM 最多 256 MiB；完整合并后生成 WAV，或通过 libmp3lame 编码 MP3。
只有全任务成功才在主线程原子发布结果，取消/失败保留上次成功结果。
退出工作台、后台或销毁时停止当前任务并释放独立引擎，任务目录在 finally 清理。

试听使用本地文件及 ExoPlayer，支持进度和音频焦点，后台/离页暂停。
SAF 导出在启动选择器时固定结果文件，文件扩展名与实际编码匹配；不申请全盘存储权限。
清空同时重置文本、文件来源、结果、进度、错误和右下角耗时。

## 豆包账号与安全边界

`DoubaoAccountRepository` 是 Cookie 的唯一持久 owner，账号 UI、STT、网页 TTS 共同使用。
用户可以手动导入，或主动读取 Kiyori 普通浏览器 `CookieManager` 中的豆包登录态。
打开官网的交互登录由用户完成；不会读取系统 Chrome/Edge 或隐私会话，也不自动搜集其他网站 Cookie。
先调用官网账号接口验证非游客账号，成功后以 AndroidKeyStore AES-256-GCM 加密、AtomicFile 写入
no-backup 目录；UI 的 StateFlow 不包含 Cookie。刷新失败保留原账号；退出删除账号文件并重置语音实例。

Cookie 严格拒绝 CR/LF、重复字段和超限输入，去除统计字段，保留不透明的会话值。
只有固定豆包官网/语音域名接收账号凭据，普通 API Key profile 不保存这份 Cookie。
STT 每次任务读取账号快照，初始化与 WebSocket 使用同一份登录态；已配置账号失效时明确失败，不降为游客。
未配置账号仍保留原 STT 游客行为；网页 TTS 必须先登录。

## 验证边界

JVM 覆盖分段、编码、协议终态、配置兼容/CAS、账号输入策略和 STT 登录态一致性。
外部短句实测只能证明相应时刻的服务可用，不能替代 Android Keystore、系统 TTS、SAF、横屏、
大字体及真实麦克风验收。阶段结果见[专项记录](../../TODO/speech_synthesis_rework/index.md)。
