# 源码研究与兼容方案

## 决策

采用固定原版源码库 `:nightmare`，保留 `com.abrah.nightmare` 包和 JNI 身份、原版 MainActivity、NightmareTheme、资源、ViewModel、节点执行器及专用 native。宿主通过稳定的图片生成路由启动同 APK 内的非导出 Activity，Activity 和所属 Service 均运行于 `:nightmare`。不启动另一个 APK，不在现有页面里重新实现原版画布。

此方式比逐个移植控件更能控制视觉及交互漂移；比直接把所有类放入主 app 更容易约束资源、生命周期和归属。代价是需要显式处理进程初始化、存储、共享 AndroidX 版本与 APK native 包装。

## 控制面与调用链

| 层 | 原版源与职责 | 宿主适配 |
| --- | --- | --- |
| 启动 | MainActivity 初始化 Prefs、SelectedModel、设备探针、目录及 API；setContent 挂载 NightmareTheme/HarnessScreen | 原 Activity 保留；入口不显示软件底栏或 Kiyori 页面头；返回恢复原来源 |
| 会话 | HarnessViewModel 持有图、画布、模型、下载、作品、批量和弹窗；MainActivity 绑定生命周期 | 同一原版 owner，不转换为旧 Anima ViewModel |
| 图执行 | Graph 类型/端口/参数、Executor 拓扑执行、NodeCache 与服务端句柄核对 | 原执行器保留；不写第二套“简单生图”逻辑 |
| 扩散 | BackendHost / Ops → HTTP encode_text、sample、vae_encode、vae_decode、latent_blend、generate、video 等 | 原版后端协议和 token 保留；本地通信不接宿主外网代理 |
| 进程 | BackendProcess 准备运行时、构造环境/命令、健康检查、加载模型；BackendIdle/KeepAlive 处理驻留 | 原版生命周期保留；可执行文件名隔离，避免覆盖 Kiyori 旧 core |
| 原生 | nmjs QuickJS JNI；nmqnn/nmportrait；Local Dream 分叉 executable；下载式 DiT 与设备 DSP 组件 | 核心/Foxlet/DSP 固定制品；两个原 JNI 以原依赖重建 16KB；不以宿主 QuickJS 或旧 DiT 替代 |
| 模型 | ModelCatalog/ModelStorage、LoRA、ControlNet、辅助模型目录与安装器 | 保留模型格式、芯片判定和按需下载；不同来源与 ABI 不混用 |
| 持久化 | 工作流、ImageStore、ResultsStore、ClipStore、Prefs、Agent 配置等 | 原 schema 保留，宿主私有路径下独立根；旧 Anima 文件不移动 |
| 周边 | 蒙版、SAM/Parser、姿态/深度、ADetailer、LivePortrait、Describe、翻译、标签、Agent/API | 所有源码进入同一模块，按原能力门槛逐项验收 |

## 不可照搬的安装身份

1. applicationId 仍为 `com.kiyori`，不引入第二 launcher，不采用原版签名、更新版本自增或发布脚本。
2. 原 Java/Kotlin 包及 native 方法名保持，第三方源码版本用于原版诊断；宿主安装版本仍为 `0.1.0 / 1`。
3. 所有原版资源增加构建期前缀，Kotlin R 引用和 XML 引用同步映射；原始资源原字节保存。避免宿主 `app_name`、颜色、字符串、字体或 file_paths 覆盖原界面。
4. FileProvider 采用专用 authority 和 cache 子目录；原版 share 操作同步适配，不扩大 provider 暴露根。
5. 所有入口/Service 的进程一致；KiyoriApplication 在该进程初始化前返回，不加载浏览器、数据库、插件或第二代理 owner。语言和主题继续归原模块。
6. Android 12 门槛由宿主启动适配器显式检查；库编译保持可供 minSdk26 宿主打包，不代表其功能支持 API26。
7. 同 APK UID 无法提供安全沙箱。目录和进程隔离服务于生命周期/命名，不宣称对恶意代码建立权限隔离。

## 源码及制品策略

`upstream/` 保存固定 Git 树的原始生产源码、测试、公开工具、补丁、LICENSE 和 NOTICE。来源锁逐文件保存 SHA-256；兼容变换仅写入 `build/android/nightmare/generated/`，不改写原版 UI 文件。适配器为独立源码，可审阅的变换必须有精确次数断言，不能靠全局模糊替换悄悄修改语义。

核心引擎、Foxlet 和 DSP/canary 资产采用固定原版发布 APK 制品，逐文件长度和 SHA-256 核验。nmjs/nmqnn 发布库只有 4KB 对齐，必须由原版源码及固定 QuickJS/QAIRT 头文件用宿主 NDK 重建为 16KB；不能放宽宿主检查。原版动态下载的 DiT、QAIRT 仍按固定源码执行，不能与旧 Kiyori 引擎互换。核心引擎重建另行记录，不把持有二进制描述成已重建。

Foxlet Java/Kotlin API 必须使用原版固定 commit，native 与同一原版发布包配对。两个 JNI 源码、QuickJS v0.16.2 和原脚本指定 QAIRT 2.49 头文件均固定；不擅自用宿主2.51头文件代替。复用 JDK17、SDK35 与宿主 NDK30/CMake4.4.5；不复制原作者机器路径。

## 行为兼容与逐步退出

旧图片生成入口及设置入口都转到同一原版 Activity。复刻期间不把旧 UI 作为运行失败的回退，也不双写旧作品存储。旧模型、历史及授权文件不删除；其兼容导入只在存在真实格式转换依据后实施。完成引用审计后退出无消费者的旧 UI；底层尚有消费者的文件与工具链单独保留并说明用途。

后续统一 UI 是另一阶段，本阶段不得将原主题替换成 Kiyori token、修改布局密度、调整按钮和页面导航或删减原版高级能力来降低移植成本。
