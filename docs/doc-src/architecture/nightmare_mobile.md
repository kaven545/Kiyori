# 图片生成 Nightmare 内置合同

## 入口与所有权

“图片生成”沿用 `toolbox.anima_local_generation` / `native.anima_local_generation`，替换原工作台。
工具箱直接启动同 APK 非导出的 `com.abrah.nightmare.MainActivity`；旧 Compose 路由与设置入口通过
Activity Result 交接并返回原来源。Android 12 以下入口说明系统门槛，宿主最低安装版本仍为 API26。
宿主包名与自有版本不改变，原版 BuildConfig 版本仅供其内部协议和诊断。

`:nightmare` 模块固定原 UI、主题、字体、资源、视图模型、执行器和存储；不把原工作流转换为旧
Kiyori Anima 请求。宿主在 `:nightmare` 应用初始化时只建立该进程的必要上下文，不启动主进程
数据库、AI、代理或播放器。该进程不继承宿主网络代理单例；原版网络行为及镜像设置保持自身语义，
跨进程统一路由尚需专项设计和验证。同 UID 的独立进程不构成权限沙箱。

## 来源与兼容变换

`libraries/nightmare/upstream.json` 固定源码提交、原文件集合/摘要、Foxlet 提交与 native 制品。
`upstream/` 和 `foxlet/` 是只读来源，原测试也保留。`tools/nightmare_mobile/integration.py`
审计后生成 `build/android/nightmare/generated/`；兼容修改不回写原 UI。

- Kotlin 包名与 JNI 类名保留原值；原版资源名与引用增加 `nightmare_`，避免宿主资源合并覆盖。
- 原生执行文件改名 `libnightmare_diffusion_core.so`，原协议不变；nmjs、nmqnn 和 Foxlet 保持原 JNI。
- Activity、三个服务运行于 `:nightmare`。原开发 Harness/OpService 保留 DUMP 权限要求，普通入口非导出。
- 分享 Provider 使用专属类与 `${applicationId}.nightmare.share`，只开放专属分享缓存。
- 同 UID 的通知也共享身份；4 个原通知 channel 增加 `nightmare.`，通知 ID 使用
  `0x4E4D0001` 至 `0x4E4D0004`，避免覆盖或取消宿主通知。工具名称按用户要求显示“图片生成”。
- `NightmareContext` 将 files/cache/noBackup/codeCache/externalFiles/externalCache 加入 `nightmare/`，
  `getDir` 与 SharedPreferences 增加前缀；Application、Activity、服务使用一致上下文。原 schema 不改。
- 原语言卡片改接 `NightmareLocales`：保留语言选项与重建行为，使用专属偏好和资源配置；
  不调用同 APK 全局 LocaleManager，不改变宿主语言。语言资源缓存随基础配置、语言、字体与方向失效。
- AndroidX/Compose/ONNX 采用宿主既有解析版本；需要实际渲染和数值对照，不能推导为零差异。

原生库来自官方 `v1.6.293` APK，UI 源为 `1.6.294`；官方差异中未变更 production native。
核心引擎、Foxlet 与 DSP/canary 共 11 个条目逐字节核验。官方 nmjs/nmqnn 只有 4KB 对齐，
改由原版源码、原 CMake、固定 QuickJS v0.16.2 和 QAIRT2.49 头文件用宿主 NDK 重建为 16KB，
核验全部 17 个原 JNI 导出、ELF 对齐和 C++ 闭合。输入摘要见 `tools/nightmare_mobile/native-inputs.json`。
核心引擎仍未从源码重建，需要补齐 backend 等输入。DiT 引擎、QAIRT 和模型权重保留原版按需安装行为，不用宿主库静默替代。

## 旧数据与回滚

旧模型、作品、偏好和转换工具保持原路径，不自动迁移、删除或扫描接管。重用模型通过原版显式导入，
复用旧文件格式前应核对完整性与原版解析要求。已退出旧 UI、Coordinator/LAN/worker/LocalDream 执行链及其 APK 原生资产；
保留旧格式、模型传输和显式转换工具。共享 MNN/Rust JNI ABI 仍由宿主现有构建持有，不作为新工作台后端。旧格式依据见[旧合同](anima_local_generation.md)。

回滚按精确差异同步撤回模块、Application 进程接线和入口；不要把新 UI 接到旧后端。新旧数据各自
保留，不以覆盖恢复 UI。提交、推送、发布与设备操作均需当前授权。

## 验收边界

来源审计、兼容生成测试、原版 JVM 测试、完整 Debug APK 构建及打包审计分别提供证据。
真实 UI、下载、导入导出、分享、前后台、模型出图、视频、性能/热稳定与原版一致性必须现场验收。
当前状态只由[专项](../../TODO/nightmare_mobile_integration/index.md)维护；未完成项为 `verification_pending`。

保留原 CC BY-NC 4.0、NOTICE 与 Foxlet 许可证。公开合并分发的许可兼容尚未解决，进程与模块隔离
不能代替许可授权；本地技术准备不表示可以公开发布。
