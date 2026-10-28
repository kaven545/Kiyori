# 浏览器显示与网页翻译

从浏览器底部菜单打开“工具箱”。工具箱依次提供 AI对话、文件管理、全屏模式、无图模式、夜间/日间模式、密码管理、网页翻译、网页朗读、页内查找、保存网页、保存PDF、添加桌面。

## 全屏、图片与主题

- **全屏模式**：直接隐藏当前网页的浏览器顶栏、下载提示和底栏，系统顶部状态栏保留，网页从状态栏下方开始。点击右下角退出全屏按钮或按系统返回恢复；网页会话和进度保留。
- **无图模式**：底部抽屉提供智能无图（仅 Wi-Fi 显示）、始终无图、关闭无图。设置立即同步现有与新窗口；已经显示的图片需要手动刷新后移除，切换设置不会自动重载表单或网页。
- **夜间/日间模式**：直接切换 Kiyori 的现有应用主题，并关闭跟随系统。网站自己的背景和配色仍由网页和 WebView 决定。

## 选择网页文本

长按正文后继续拖动，或拖动选区两端的蓝色手柄；手指靠近网页区域上边缘或下边缘时，
网页会持续向对应方向滚动，能选中原先屏幕之外的文本。停在边缘可继续扩展，移回中间停止
自动滚动，松手结束。内嵌正文滚动区域优先滚动自身；输入框继续使用系统编辑菜单。

松手后显示白底黑字的紧凑菜单：“问AI、复制、全选、搜索、翻译、分享”。问AI 打开现有
AI 草稿/对话选择，由你确认和发送；搜索沿用当前搜索引擎及普通或无痕窗口，分享打开系统
分享面板。字号较大或屏幕较窄时，可横向滑动菜单查看后面的选项。点击正文其他位置或系统
返回可退出选区，切页或离开浏览器也会清除。

这里的“翻译”只翻译本次选文，不改写网页。弹窗显示原文、源/目标语言及服务，沿用
“网页翻译”的已保存设置，点击“翻译”后才发送。单次最多 12000 字符；关闭会取消请求，
失败不自动重试，再次主动重试复用本次弹窗中已有的成功批次。更换服务/语言或关闭弹窗后
缓存清除；请求可能按字符或 Token 收费，译文可直接选择或点击“复制译文”。

## 开始翻译

打开“网页翻译”先显示底部悬浮横条。有保存配置时立即翻译当前页面，无需再次点击开始；首次没有配置时点击齿轮，在与下载/历史同款的底部抽屉中选择服务并填写配置。设置页列出正文外发和计费说明，保存后自动翻译。“测试连接”经确认后只发送固定示例，可在保存前核对接口和密钥。

横条从左到右是源语言、居中右箭头、目标语言、恢复原文、设置和关闭。两侧语言可独立点击，紧凑列表向横条上方弹出，对应箭头由向下变为向上，选中项显示勾选，横条位置保持固定。选择其他语言后自动保存并重新翻译；点击当前选中项只收起菜单。

点击恢复原文会停止当前请求并还原文字，按钮变成翻译；再次点击使用本次缓存的译文，并继续处理新增文字。上下滑动网页时，横条收为右下方翻译图标，点击图标重新展开，收起期间继续翻译。语言菜单打开时系统返回先收起菜单，再次返回关闭翻译；关闭会恢复原文并清除本次缓存。

翻译模式会自动翻译后来新增、改写或显现的正文；恢复原文期间暂停外发。同一文档、语言和服务中，已成功翻译的相同文字复用缓存，无需重复请求；更换语言、服务或关闭后重新打开会建立新缓存。一次打开累计最多 800 段和 60000 字符，达到上限时提示并停止新增翻译，已完成译文仍可来回切换。

表单、密码输入、可编辑区域、代码、不可见文字、纯图标和跨域框架不参与翻译。网页在请求期间自行更新的段落保留站点的新内容。成功批次逐节点显示，后续失败时保留已完成译文，横条提示具体失败类别和批次并停止自动请求，可以恢复原文。应用不自动重试；再次点击翻译时只请求尚无成功缓存的内容，可能继续计费。

API Key 不进入网页脚本，独立配置在本机加密保存且不进入备份。切换服务可读取该服务以前保存的配置；“清除全部配置”经确认后删除翻译服务与密钥，不影响 AI 对话配置。配置无法解密时会显示错误，需要主动清除并重新配置。

## 服务配置

以下接口信息于 2026-10-23 核对。免费额度、认证要求、支持语种和计费以各供应商控制台为准。应用不内置共享密钥或保证公共服务永久免费，也不在失败后自动重试或切换服务。

| 服务 | 配置方式 | 官方来源 |
| --- | --- | --- |
| 百度通用翻译 | 填写已开通通用翻译服务的 APP ID 和密钥；接口为 `https://fanyi-api.baidu.com/api/trans/vip/translate`。签名使用 APP ID、原始 UTF-8 文本、随机 salt 与密钥计算，不把密钥当作普通 API Key 请求头 | [官方接口文档](https://fanyi-api.baidu.com/doc_bd/21) |
| DeepL API Free | 填写控制台 API Key，保留 `https://api-free.deepl.com/v2/translate`；Free 与 Pro 主机不同，不能混用。当前适配不提供繁体中文目标 | [认证](https://developers.deepl.com/docs/getting-started/auth)、[文本翻译](https://developers.deepl.com/api-reference/translate/request-translation) |
| DeepL API Pro | API Key 与 `https://api.deepl.com/v2/translate` 配对，按实际套餐计费 | [认证](https://developers.deepl.com/docs/getting-started/auth) |
| Microsoft Translator | 填写 Translator 资源 Key；按资源要求填写 region。默认全球文本接口 `https://api.cognitive.microsofttranslator.com/translate`，应用补入 v3 及所选语种参数 | [REST 配置](https://learn.microsoft.com/azure/ai-services/translator/text-translation/quickstart/rest-api)、[翻译方法](https://learn.microsoft.com/azure/ai-services/translator/text-translation/reference/v3/translate) |
| LibreTranslate | 自建可免 Key，托管服务通常需要 Key。填写实际实例的完整 `/translate` 地址；默认托管地址不代表免费开放。自建实例支持语种取决于已安装模型 | [API 使用](https://docs.libretranslate.com/guides/api_usage/)、[语种](https://docs.libretranslate.com/guides/supported_languages/) |
| DeepSeek | 选择预设，填写 Key，默认模型 `deepseek-flash`，完整接口 `https://api.deepseek.com/chat/completions` | [官方 Chat Completions](https://api-docs.deepseek.com/zh-cn/api/create-chat-completion) |
| 自定义大模型 | 填写完整 Chat Completions URL、Key 和模型名称；也可显式复制 AI 对话中的兼容配置，再独立修改。其他协议不会自动转换，多 Key 轮换配置需要手动指定一个翻译 Key | 使用所选供应商的官方 API 文档 |

接口地址要求 HTTPS，仅本机回环地址允许 HTTP；仍受设备 Android 网络策略约束。不支持把凭据放在 URL、查询参数或片段里。DeepSeek 使用[官方 JSON 输出](https://api-docs.deepseek.com/zh-cn/guides/json_mode/)和逐段编号，自定义大模型使用 JSON 字符串数组；都必须完整、正常完成，格式不合要求时本批不写入网页。

## 验收边界

本地协议测试与模拟 DOM 测试不代替 Android WebView、键盘、系统 Back、Wi-Fi 切换和复杂网站现场。真实服务测试只证明所测账号、接口、模型和固定文本当时成功，不保证所有语种、额度或后续可用性。当前设备验收状态由[浏览器专项](../TODO/kiyori_browser_product_completion/index.md)维护。
