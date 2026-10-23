# Anima 本地生图运行合同

本文定义首个 Android Anima 2B 实验包及其所有权。阶段结果与待验收项见
[专项计划](../../TODO/anima_local_generation/index.md)，工具入口见
[转换工具链](../../../tools/anima/README.md)。组件实现不等同于完整产品交付。

## 范围与阶段

首个合同 `anima2b_host_qk_v1` 固定 MT6991、Neuron 主版本 8、512×512、batch=1，
8/12 步 Euler、simple 1000 网格、shift=3、CFG=1。配方只接受来源锁中的完整 Turbo
v1.1 或 Base v1.0 与 Turbo LoRA v0.2 预合并；完整 Turbo 不再叠加 Turbo LoRA。
手机动态导入 LoRA/调整强度仍待独立实现与验收。

执行顺序为分词、Qwen、Adapter、DiT/Flow、VAE、产物发布。文本阶段使用真实 token
长度，Adapter 输出乘 T5 权重后补零至 `[1,512,1024]`。DiT 每层具有 self.pre、
self.post、cross.pre、cross.post、mlp 五图；FP32 Q/K norm、self RoPE、modulation、
gate 和 residual 在主机执行，其余明确图在 Neuron 执行。线性权重 W8、激活 A16；
Qwen、Adapter、VAE 明确采用 MNN FP32 CPU，并非全链 NPU。

禁止静默修改 shape、步数、精度、模型或设备。Neuron 恢复/执行失败直接报告，不切换
CPU/GPU 继续生成。CPU 阶段只接纳固定 MNN 定义的 CPU 或内部 CPU_EXTENSION。
Adapter 保留精确 ERF GELU，转换参数 `--useGeluApproximation 0`；DiT 的 TANH
GELU 属于其单独冻结的量化合同。

## Android 所有权

- `PluginRegistry` 声明入口，Screen/路由和来源返回由原宿主负责；注册不加载模型。
- 模型仓库持有安装清单、事务、删除和 lease；目录只由 `KiyoriPaths` 计算。
- Coordinator 冻结请求并串行调度，持有任务状态；页面重建不重新启动任务。
- 非导出 worker 在独立应用进程持有 native 生命周期。JNI 接受有界数据，不接管配置、
  网络或数据库；共享 Rust 核心仅实现分词算法。
- 下载复用原网络/代理/传输 owner，完整校验后才安装；生成不联网。
- Native 读取调用方已验证且持有 lease 的文件，按阶段/层释放资源；同步执行返回前不
  释放借入缓冲区。取消只在安全边界生效，不发布部分 hidden、latent 或图片。

模型库位于应用私有目录；当前目录固定绑定已审计包的归档与 manifest SHA-256。
`AnimaModelRepository`仍是唯一传输和事务owner。主进程非导出的
`AnimaModelTransferService`以`dataSync`类型建立通知、有限时唤醒锁及生命周期；
不持有地址、URI或第二份任务清单。仓库先等待本次session的前台就绪信号，再打开输入，
等待超过10秒或服务启动失败即终止。通知取消按session身份匹配；系统超时立即停止服务，
仓库在下一取消边界退出并清理。旧完成回调不结束新session；不自动重启、断点续传
或在终态后自动重发整个任务。网络读取仍遵循原`HttpMultiPartDownloader`的最多三次
可重试I/O错误尝试，不新增另一套重试或绕过网络owner。
进程结束后的事务恢复沿用模型仓库；后台/息屏运行继续`verification_pending`。
下载复用 `HttpMultiPartDownloader` 和 `DOWNLOADS` 代理快照，地址由用户提供；当前没有
公开托管地址。镜像地址不会覆盖包身份，也不持久化带查询参数的镜像 URL。
初始化恢复由模型仓库先完成；重建期间返回的 SAF 命令在同一 owner 等待就绪，并保留
发起时的模型身份。恢复阶段不提供取消按钮，下载、导入和安装的可取消状态显式发布，
避免把尚未执行的回执当作普通忙碌请求丢弃。

worker 为非导出的 `:anima` 应用进程，使用 `mediaProcessing` 前台服务。主进程先建立
Binder，再发送冻结请求；不因页面重建或进程重启自动重提。主进程死亡触发取消，
worker 死亡形成明确失败。取消在同步计算边界生效，通知和页面均可取消。媒体处理
前台服务采用 Android 15 的图像处理语义，超时回调停止前台服务；后台/系统现场仍需
设备验证。[Android 前台媒体处理服务](https://developer.android.com/about/versions/15/changes/foreground-service-types)。

共享 FP32 内核和 Neuron 适配代码保留单一实现，宿主验证器与 `MNNWrapper` 编译同一
源码；`libraries/mnn/anima.cmake` 增加接线，不引入第二份 MNN。固定 SDK 头文件只作为
构建输入，按来源锁下载和校验或由显式 Gradle 参数提供；不打包厂商 SDK 运行库。
应用以 API 36 为目标，Manifest 显式声明可选
`libneuronusdk_adapter.mtk.so`，满足 Android 12 起的厂商原生库依赖声明要求。
该声明不能使厂商私有库变成公开库，也不能替代目标固件的 linker namespace 与实际
`dlopen` 验证；库不可访问时生成明确失败，不尝试私有设备节点或另一后端。
[Android 厂商原生库声明](https://developer.android.com/guide/topics/manifest/uses-native-library-element)。

种子合同为 `splitmix64_box_muller_52_v1`，生成 65536 个 FP32 标准正态样本；同号种子
不等同 PyTorch 的 RNG。保存结果时连同提示词、种子、步数、CPU 线程与模型身份一起
原子发布，页面可恢复最近一次作品并通过系统文档选择器导出 PNG。各实现实际验证
状态由专项计划记录。
导出文件选择器保存发起时的结果 ID，回执按该 ID 重新读取已发布产物；不使用回执时的
最新作品，避免后台生成完成或页面重建改变导出内容。

## 模型包 schema 1

`manifest.json` 为 ZIP64 第一项，UTF-8、不超过 256 KiB。封闭文件集合由
`tools/anima/package_contract.py` 生成。完整 Turbo 为 215 个模型/许可文件，Base +
Turbo LoRA 为 217 个文件，最多 8 GiB。每项包含
相对路径、精确字节数和 SHA-256；拒绝未知文件、重复路径、大小写别名、父目录跳转、
链接、加密项或压缩项。ZIP_STORED 避免压缩炸弹及大型解压峰值。

| 路径 | 内容 |
| --- | --- |
| `dit/outer.bin` | 七组固定顺序 FP32 外层权重 |
| `dit/block-NN/host.bin` | 三分支 modulation 权重与四组 Q/K norm |
| `dit/block-NN/*.dla` | 每层五个分区图，共 140 图 |
| `qwen/` | BF16 embedding、FP32 final norm、28 个 MNN 层 |
| `adapter/` | BF16 embedding、六层与末端 MNN 图 |
| `vae/vae.mnn` | 固定 `[1,16,1,64,64]` 至 `[1,3,1,512,512]` 解码器 |
| `tokenizers/` | 保留原始规范化规则的 Qwen/T5 JSON |
| `source-lock.json` | 上游 revision、模型/SDK/参考代码来源锁 |
| `licenses/`、`NOTICE.txt` | 模型许可、模型卡、NVIDIA 许可和修改说明 |

安装先核对归档大小与 SHA-256，再读取有界 manifest 并核对固定目录摘要、引擎、芯片、
来源、配方及空间，流式写临时目录并计算逐文件摘要，核对完整集合后保存原始 manifest，
最后同文件系统原子改名发布。manifest 为安装后的身份凭证；生成前重新完整核对内容。
失败/取消不产生可选模型。删除只允许仓库拥有的已解析路径；每个模型在目录外保留
不被 unlink 的锁文件，worker 共享锁和删除独占锁互斥，且 Windows 也可持锁原子改名。
损坏清单仍可删除；中断安装/删除事务只在主进程 owner 初始化时清理。用户原始导入
文档不删除，导入 URI 与镜像地址不写入安装清单；摘要不等同于发布者认证。

schema 1 当前仅承载 `experimental`，`device_executed=false`、`quality_accepted=false`。
宿主数值对照、芯片编译、真实设备执行和图像质量是独立证据；安装完成不能自动升级
验收状态。宿主 Neuron 8.2.30 与手机 8.2.26 的恢复兼容性须实测。
2026-10-23 补查的 [MediaTek Adapter 工具链说明](https://developer.mediatek.com/ai/64254ccbf55b040d6989a99a.html)
明确说明恢复编译网络时检查缓存版本，不匹配会返回 `NEURON_BAD_DATA`。该公开文档含
较早 SDK 示例，没有给出这两个8.2补丁版本的兼容保证；因此 major=8 只作为运行时
预检，不能替代在目标固件恢复实际包，也不据此自动更换模型或在线重编译。

## 资源与性能验收边界

当前每层载入五个DLA原始文件和25,167,872字节主机权重，分区依次恢复、同步执行、
释放设备句柄。成功执行完整28层时，每步恢复140图，8步共1,120次、12步共1,680次。
这避免全部图同时驻留，也使恢复开销可能成为瓶颈；尚无手机数据证明该取舍已满足
速度目标。不能以芯片编译通过或NPU名称代替性能测量。

2026-10-23对两份固定manifest的文件统计显示，单层DLA原始数据最多63,434,606字节，
单个DLA最多33,726,998字节；outer为74,489,856字节，并在VAE创建前结束生存期。
全部DLA原始文件约1.78GB，8步的逻辑文件读取量约14.21GB。后者不等于物理存储流量，
系统页缓存、驱动复制和设备分配仍未知。以上数字不含激活、MNN会话、厂商运行库、
应用进程和分配器开销，不能与用户报告的可用内存直接相减来推定峰值或是否会OOM。
逐包、逐层统计见专项证据 `package-residency-audit-01.json`。

设备验收应分别记录冷/热加载、文本编码、Adapter、图恢复/执行、VAE和总耗时，以及
主进程/worker峰值、可用内存、热状态、连续运行及取消后的释放。先核实恢复兼容性与
同输入数值，再按实际瓶颈决定是否引入有界图驻留或改变读取策略；当前不实施未经
测量的缓存、精度替换或后端回退。

worker经既有 `KiyoriLogger`以 `AnimaTiming`记录阶段切换时的 `elapsed_ms`及退出时的
`worker_elapsed_ms`、`published`、`cancelled`。同阶段进度不会重置起点或逐block刷日志；
最后阶段在成功/错误/取消后的资源收尾路径记录。时间从worker执行开始计算，不涵盖
主进程排队、绑定和前台服务启动；“NPU 去噪”包含主机边界、DLA读取/恢复与执行，
不能解读为纯NPU kernel时间。仅记录固定阶段名、单调时钟与终态，不写prompt、token、
URI或私有路径，不增加另一份任务/结果状态；实际手机日志仍待授权设备验证。

取消标记在资源收尾开始时冻结，避免正常 `onDestroy` 设置标记后误记取消；此标记
仍表示观测到取消请求，可与已完成的原子发布竞争。离线
[`analyze_worker_timings.py`](../../../tools/anima/analyze_worker_timings.py)按固定顺序和
阶段求和核对应用导出的日志，保留失败/取消/缺少终态样本，只汇总完整发布且未取消
的worker与阶段墙钟时长，P50/P95使用nearest-rank。工具不访问设备或联网，输入摘要
仅绑定所分析字节；模型/步数/线程是人工声明，不是日志验证的身份。它不授予真实性、
执行设备、峰值资源或性能验收，具体命令与限制见[工具说明](../../../tools/anima/README.md#设备阶段耗时的离线汇总)。

宿主质量矩阵的覆盖与校准独立性分开记录。不同报告SHA、seed或`.pt`容器摘要不能
单独证明留出；只有冻结原校准报告/夹具身份并逐项比较实际noise/context后，才排除
输入重合。元数据确认重合为true，完整实际对照排除为false，其余为null；未知不能
当作留出。报告中的36项完成仅说明所选数学与解码阶段完成，画质、硬件执行及性能
仍分别验收，原始历史报告不追写新规则。命令见[矩阵说明](../../../tools/anima/README.md#成对质量矩阵)。

批次中断后的完整图像对可由`aggregate_quality.py`通过显式清单重新核验，不能仅按
目录、父批次状态或已有累计数字相加。聚合重算完整轨迹/解码误差，核对实际seed噪声、
提示词及条件来源，并重新判定原校准输入重合；缺失与重复项明确拒绝。它不认证原始
执行现场，也不把完整数学覆盖升级为人工语义或设备通过，历史批次状态保持原样。

## 许可与可见信息

冻结 Base/Turbo 仓库采用 CircleStone Labs Non-Commercial License v1.2。Turbo LoRA
所在独立仓库固定修订 `218b5466a07e8a79328dd8b73ff810706d73cb86` 采用 v1.0；
Base + LoRA 包必须同时保留两份许可证和各自模型卡，清单明确标识这两项许可。
包构建与 ZIP 审计按配方封闭文件集合，并核对许可原文件的固定尺寸和 SHA-256。
模型包保留原文、模型卡、
修改声明与 NVIDIA Open Model License。模型使用条款与图片输出条款分别展示，不给
本工程源码重新套用模型许可。详情显示来源 revision、量化、尺寸、大小、实验状态、
许可入口及 Built on NVIDIA Cosmos 归属。

本文记录已核对的上游文件与工程行为；后续公开分发、商业用途或服务发布按实际授权
和适用条款处理，不由本地构建推定授权。
