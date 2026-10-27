# 本地图片生成参考研究与实施取舍

观察日期：2026-10-27。此文件记录本轮固定提交的研究，不把上游后续变化写成当前实现。
正式行为见[运行合同](../../doc-src/architecture/anima_local_generation.md)，操作见
[用户指南](../../user-guide/anima_local_generation.md)。

## 固定来源

| 项目 | 已检查的本地仓库与提交 | 关键证据 |
| --- | --- | --- |
| Solium Frontend | `D:/10_Project/Solium-s-Local-dream-Frontend`，`f26557cad54d5ab09950323851755f0b27f0d9a0` | `README.md`、`data/PromptTokens.kt`、`PromptLibraryRepository.kt`、`ui/screens`、`webui`、`LICENSE` |
| Local Dream | `D:/10_Project/local-dream`，`db162df4d9bb6efc6595250423d8df26241f4c27` | `data/Model.kt`、`DitEngine.kt`、`service/BackendService.kt`、`cpp/src/main.cpp`、`RequestParser.hpp`、各 `Pipeline*.hpp`、CMake、`LICENSE` |

上表 Kotlin 路径分别以 `app/src/main/java/io/github/localdream/frontend/` 与
`app/src/main/java/io/github/xororz/localdream/` 为根，C++ 位于 `app/src/main/cpp/`。
两个参考仓库仅作读取，不创建修改或提交。

Solium 是连接与控制前端，本身不执行扩散：控制面端口 8808，原生生成面端口 8081；
生成使用 SSE，超分接口接收 RGB、返回 JPEG。Local Dream 才持有模型、native 和 QNN/Hexagon 运行时。
直接复制前端界面不能让 MT6991 编译图在骁龙运行，也不能把单个 checkpoint 当作完整模型包。

## 界面与功能映射

| 参考能力 | Kiyori 本轮实现或取舍 | 依据与边界 |
| --- | --- | --- |
| 文生图、正负词、权重标签 | 创作页、双语标签与分类搜索、完整描述、提示词收藏 | 适配 Solium PromptTokens，分隔逗号保留括号组；Harem 固定 CFG=1，无负面词 |
| 3981 条双语词库、文本导入 | 随包词库、合并导入、单标签删除、提示词收藏管理 | 保留 Solium / Physton GPL-3.0 归属；分类批量删除/排序没有移植 |
| 参数预设 | 每导入模型独立保存/恢复完整请求 | 保留模型、后端、种子、画布与重绘参数；不静默换执行档 |
| 模型选择、目录与下载 | 固定 Harem 原下载/续传 owner；其他格式完整 ZIP 导入、SHA 校验与显式删除 | 不复制上游易漂移下载目录，不支持把 Harem 当 QNN 包；模型版权由来源决定 |
| SD1.5、SDXL MNN | CPU / OpenCL 显式选择 | 不因 GPU 失败自动回 CPU；驱动需现场验收 |
| SD1.5/SDXL/Anima QNN | 芯片白名单与导入目标匹配 | SD1.5 patch 尺寸按包内文件列出；SDXL/Anima 固定 1024 |
| 新 DiT 模型 | Z-Image、FLUX.2 Klein、Qwen Image 2.1、Krea 2 Turbo | 固定 Hexagon v79/81/85 组件，不将未知未来芯片自动放行 |
| 图生图、局部重绘 | 底图导入、强度滑块、涂抹蒙版、参考图编辑 | 能力根据 encoder/模型格式判断；Klein/Qwen 单参考图，Krea 仅文生图 |
| 采样器、步数、CFG、低内存 | 显式请求与参数范围校验 | Harem 仍保留自己的固定配方，不向其传 Local Dream 任意参数 |
| 过程预览、阶段、取消 | 同一 Coordinator 的状态、按修订更新预览、前台通知、HTTP/子进程退出 | stdout 含 prompt，排空不记录；EOF 不等于成功 |
| 自动 4× 超分 | 有匹配 `upscaler.bin` 的 QNN/DiT 模型另存派生作品 | 原图先发布；JPEG 超分响应不冒充无损扩散原图，失败保留原图 |
| 历史、批量保存/删除、缩放预览 | 统一原 ResultStore、最近 100 张虚拟网格、多选、双指缩放、复用参数、送往图生图 | 不另造作品数据库，不重写旧 schema 或 ID |
| 温度/后台与资源 | 既有严重热状态停止、唤醒锁、任务通知与资源信息 | 系统热状态不是所有设备可获取的温度传感器读数，不能伪造摄氏温度 |
| 手动启动/停止外部宿主 | 改为 Kiyori 任务内加载/卸载独立 native 进程 | 不依赖另一个 APK、Shizuku 或 Root；子进程与 worker 线程绑定生命周期 |
| 远程连接、WebUI/A1111、Shizuku、开发者转换 | 本轮不嵌入 | 本地图片生成在本应用完成；这些是外部控制/开发服务，具有额外身份、网络及设备边界 |
| 多参考图、固定画布比例填充、ultrafix、在线 LoRA | 尚未接入产品 UI | 不展示不可兑现的开关，不能视为已移植或已验收 |

四页布局保留参考项目创作工作流，使用 Kiyori 既有 Material token、输入组件、路由、
作品与保存位置 owner。模型页处理导入和管理，作品页承担历史操作，设置集中设备与保存位置。
页面退出和切换不取消任务；后台状态与取消入口保持可见。

## 原生制品选择

研究提交与官方 `v3.0.0-alpha.6` tag 为同一提交。官方 Arm64 制品约 100 MB，
来源 URL、字节数与 SHA-256 见[来源锁](../../../tools/local_image_generation/source.properties)。
只提取白名单 native、QNN/DiT DSP assets 和许可，不打包上游 Activity、DEX、账号或网络服务。
完整源码构建需要当前缺失的 QNN/Hexagon SDK 与子模块，因此采用固定、可校验的官方运行时，
不静默降级为另一套 MNN 引擎，也不与已有 MNNWrapper 混合链接。

骁龙 8 Elite Gen 5 / SM8850 与 Hexagon v81 的对应关系已通过 Qualcomm 产品和 QNN 官方资料核实；
参考源码实际提供 v81 组件。型号、文件存在及构建通过是不同证据层，只有真机模型加载、出图、
取消、后台切换和热稳定性才能完成设备验收。

## 保护原有 Harem

Harem 的模型目录、清单摘要、Neuron 8 校验、MT6991 设备判断、五画布、步数配方、
JNI、精度、温控、内部发布与默认目录副本顺序保持原合同。新引擎只是同一 worker 的另一显式请求，
不能放宽旧校验或在失败后自动顶替 Harem。
保留旧模型历史 schema 1/2；Local Dream 新参数使用 schema 3，作品继续位于同一结果目录。
新增模型目录独立命名；删除新模型不删除作品，导入取消不删除其他模型。

## 验收记录入口

构建、测试数量、APK 摘要、远端提交和未验证项统一回填[专项索引](index.md)。
2026-10-26 用户日志曾证明 Harem 完成；该历史事实不等于本轮候选 APK 已在目标设备验收。
本轮未安装或操作手机，天玑 9400 与骁龙实际生图均保留 `verification_pending`。
