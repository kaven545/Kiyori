# Anima MT6991 工程工具

这是 [Anima本地生图专项](../../docs/TODO/anima_local_generation/index.md) 的 P1 宿主工具。
当前实现官方 Base 1.0 与 Turbo LoRA v0.2 的来源/结构校验、真实 Q 投影的 W8A16
离线编译、单个完整 block 的 FP32 参考、基础算子图、混合 W8A16 AOT、固定 FP32/NPU
分区和 C++ 数据层宿主验证；完整 28 层 DiT 与文本 Adapter 已有 FP32 参考和独立 CPU 对照，
8 步 Flow/Euler 与上游 VAE 已跑通桌面参考图片闭环。
完整 Turbo v1.1 已有显式独立来源、文本/Adapter、完整 DiT 和真实 FP32 采样链；原生
DiT 外层与 Flow/Euler/latent 转换通过宿主对照及 Android arm64 编译。
另提供真实采样轨迹的全层范围校准与固定尺度自由采样入口，显式标记为宿主数学模拟。
已有 28 层/140 图的五分支完整 DiT 开发制品导出与审计，以及两个 schema 1 实验安装包、
Kiyori 页面、模型管理和隔离 worker 接线；尚未取得手机执行、整体画质或动态 LoRA 验收。
投影与分支 `.dla` 均不是可安装的完整生图模型包。

Harem另使用固定4032-token四图与五种原生1MP画布，Android目录安装、真实文本、AMOD/RoPE、
去噪及NPU VAE已接线，仍需目标设备验收。额外6/10步由`harem_extra_steps_source.json`独立固定完整SHA，
不修改基础27文件来源。`build_harem_extra_steps_manifest.py`只派生追加两份AMOD的兼容清单，
不改权重、重命名其他步数或叠加Turbo LoRA；基础34文件身份继续有效。
`verify_harem_modulations.py`、`verify_harem_sampling.py`和`verify_harem_generation_pipeline.py`
可传`--extra-assets <真实6/10步AMOD目录>`，验证四种步数；不传仍验证基础8/12步资产。
额外步数的Android事务测试可显式设置`KIYORI_ANIMA_EXTRA_ASSETS`指向该目录，
覆盖真实新增文件校验、取消、完整文件复用及原子清单提交；不将本地权重加入测试源码。
完整链验证使用真实CPU文本与明确mock DLA，不代表模型数学、画质、速度或2K/4K验收。

`harem_tiling.h/.cpp`提供高分辨率计划、全局RoPE与单步预测融合基础，
`verify_harem_tiling.py --assets <固定stub及RoPE目录> --wsl-distribution <发行版> --output <新目录>`
独立对照五桶、2K/4K和4096方图的覆盖/字节/取消边界。它不执行模型、不更新sigma、
不解码图片，也不开放用户高分辨率入口；完整尾段采样和VAE接线仍须后续验证。

Turbo v1.1 原三分支范围审计发现 Q/K 平方的 FP16 风险，新增显式 FP32 Q/K 五分支
实验及原生后端接线；新配方独立校准、AOT 审计及两条留出量化轨迹已完成。
固定 512/T=1 VAE 的 ONNX 与 MNN 真实 CPU 对照通过；整体质量尚未批准。

页内导航：[输入与依赖](#输入依赖与副作用) · [使用](#使用) ·
[数学参考](#完整-block-的-fp32-参考) · [Neuron 基础图](#完整-block-的-neuron-基础图) ·
[FP32/NPU 分区](#fp32-残差与-npu-分支) · [完整 DiT](#完整-dit-宿主参考) ·
[真实文本条件](#真实文本条件与-adapter) · [采样与 VAE](#采样轨迹与-vae-参考) ·
[全层校准](#真实轨迹校准与固定尺度自由采样) · [消融与完整 AOT](#误差消融与完整-dit-aot) ·
[原生 DiT 与 Turbo 源](#原生-dit-外层与-turbo-v11-来源) ·
[显式 Turbo 配方](#显式-turbo-配方与独立校准) ·
[原生 Flow](#原生-floweuler-与-vae-latent-转换) ·
[结果边界](#结果与证据边界)

## Harem v1 容器与量化图边界

用户指定的 ModelScope Harem 源与本工程 schema 1 包不同。以下工具服务于独立后端
适配，不使这些模型在 Android 自动变为可下载或可执行。阶段与验收见
[运行合同](../../docs/doc-src/architecture/anima_local_generation.md#harem-目录源接入顺序与验收设计)。

`harem_containers.py` 只依赖标准库，按 little-endian 解析 NPUG operand/operation/IO、
ATXW FP16 tensor 表、AMOD 调制与 ACTX context。读取元数据最多 16 MiB，限制计数、
维度、类型、量化尺度、常量大小和重叠；检查图中的前向引用、重复写入与输入/输出身份。
NPUG 不整体载入权重。ATXW 验证表尾到 64 字节数据起点的零填充与 tensor 区间。
AMOD v1 数据布局为 `steps × (layers × 9 + 2) × dimension` 个 int16；
ACTX 要求完整且有限的 FP32 数据。未知版本或类型明确失败，不加载参考 APK。

`inspect_harem.py` 离线生成观察报告；输入可以是完整文件，也可以用
`--prefix-total-bytes` 显式声明公开目录中的总尺寸来审计元数据前缀。前缀报告的
`complete_file=false`、`full_file_sha256=null`，不能认证省略的权重。可选 Neuron 8
manifest 只核对 MT6991、runtime major、图名及 stub 边界；没有读取 DLA 时明确保留
`compiled_file_verified=false`。报告始终不声明执行兼容或设备执行成功。

```powershell
.\.venv\Scripts\python.exe -B -m unittest discover -s tools/anima -p test_harem_containers.py -v
.\.venv\Scripts\python.exe -B tools/anima/inspect_harem.py work/anima/dit-prefix.bin --prefix-total-bytes 443597568 --manifest work/anima/manifest.json --graph ditc1c_w8_w16L1024s4 --report work/anima/dit-prefix-audit-new.json
.\.venv\Scripts\python.exe -B tools/anima/inspect_harem.py work/anima/ctx.bin --report work/anima/ctx-audit-new.json
```

参数中的路径由调用方提供；工具不下载、不修改输入，不覆盖旧报告。格式验证与哈希
绑定仅证明被观察的字节，来源、许可证、数值、文本链与真实 DLA 边界仍分别验收。

`NeuronByteGraph` 与既有 FP32 `NeuronGraph` 共用唯一动态运行时 loader，提供最多
128 个输入、8 个输出的同步原始字节接口。逐 IO 核对驱动报告的 padded size，拒绝
输入/输出及多个输出重叠，每次执行结束或异常时释放 execution；保留编译字节和 API
直到 graph 释放。它不转换精度、不补齐 padding、不更换设备；原始字节没有通用 NaN
哨兵，上层必须按明确 dtype 和量化边界验证结果。原 FP32 接口继续保留有限数值校验。

通过 `native_runtime_verification.py` 同时验证原 FP32、70 输入/双输出 int16 借用、
末尾 IO 错误与句柄回收；此入口是显式 mock，不执行真实 NPU。该字节接口不是完整
Harem 后端，Android 文本链、调制与图间重定标、VAE 和模型管理安装合同仍需接入。

### Harem 实际文本权重与存储合同

`harem_text_contract.py` 固定 ATXW 文件 revision、尺寸、SHA-256 与全部 428 个名称/形状。
`harem_text_reference.py` 先校验完整文件，再按需读取 FP16 embedding 行和单层权重；
Qwen 对照已有独立上游 CPU 条件，Adapter 必须读取 Harem 自身的 118 个权重，
使用显式算子与独立 fused RMSNorm 路径交叉验证。它不使用官方 Turbo Adapter 替代 Harem。

```powershell
.venv/Scripts/python.exe -B tools/anima/harem_text_reference.py --text work/anima/harem-protocol-20261024-01/text.bin --conditions work/anima/text-conditions-turbo11-heldout-01 --output work/anima/harem-text-reference-new
.venv/Scripts/python.exe -B -m unittest discover -s tools/anima -p 'test_harem_text*.py'
```

此入口使用项目固定的 `2.15.0+cpu` Torch，不依赖 NumPy/ONNX。
Qwen 输入为 1..512 个非 padding ID；T5 目标为 1..256 个 ID，终端 EOS 的权重必须为 1。
context 先按 T5 权重相乘，再补零至 `[1,256,1024]`；超长明确拒绝，不截断。
报告绑定源码、文件、独立条件和输出摘要，结束前重新校验输入完整摘要。
Qwen 的上游输出可独立对照；Harem Adapter 只证明两种数学实现一致，
没有封闭参考引擎的相同提示词输出，不能据此声称与参考应用数值一致。

原生 `QwenModelFiles`、`AdapterModelFiles` 使用显式 `EmbeddingStorage::BF16/FP16`，
不按文件长度猜存储类型；逐值拒绝 NaN/Inf。Adapter 的 `contextTokens` 只接受 256/512，
目标 token 不得超过对应长度。旧 schema 1 默认仍为 BF16/512；新增参数不修改安装包格式。

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_text_storage.py --host-build work/anima/mnn-host-04 --qwen-root work/anima/mnn-qwen-01 --adapter-root work/anima/mnn-adapter-02 --qwen-fixtures work/anima/qwen-onnx-01/fixtures.pt --adapter-fixtures work/anima/adapter-onnx-01/fixtures.pt --wsl-distribution Ubuntu-26.04 --output work/anima/native-text-storage-new
```

该验证入口检查固定 MNN host 构建和既有模型/条件摘要，穷举两种 16 位格式的所有位模式，
再执行真实 Qwen/Adapter MNN 图，分别核对默认 BF16/512 与显式 FP16/256 的结果、
补零与错误/取消路径。FP16 embedding 从旧模型显式转换并记录误差；
这些 MNN 图仍是旧模型权重，不是 Harem Adapter MNN 或 Android/NPU 验收。

## 输入、依赖与副作用

- `anima_toolchain.py` 仅依赖标准库，在仓库根目录使用 `.venv`。不加载 pickle、不导入 ComfyUI，
  不修改输入模型，不调用网络，不安装软件，不连接手机。
- 编译器是 Linux x86_64 的 NeuroPilot v8 宿主库。Windows 显式选择已准备的 WSL
  distribution；该环境须已有 `g++`。工具不自动创建 WSL、安装依赖或选择另一发行版。
- [`source_lock.json`](source_lock.json) 固定 LiteRT 2.3.0 的公开 SDK 来源、归档哈希、
  四个宿主文件哈希和模型 revision/哈希。Base 与 LoRA 的完整文件哈希每次校验。
- SDK 受其自带 `LICENSE AGREEMENT.pdf` 约束，使用前阅读。工具仅在本机物化编译输入，
  不把 SDK 头文件、库、模型或编译产物加入源码。归档、实验日志与报告放在忽略的 `work/anima/`。
- `prepare-sdk` 只提取四个锁定常规文件，保留许可证；额外物化同哈希的 `.so.8` SONAME
  文件别名。输出目录必须不存在；失败的实验保留日志，不覆盖或自动删除旧结果。

## 使用

以下 PowerShell 命令在仓库根目录运行；模型路径替换为自己从锁定上游取得的文件。
工具不把 Base + LoRA 称为 Turbo v1.1；两者必须显式选择，分别生成校准与编译制品。

```powershell
$basePath = 'D:\models\anima-base-v1.0.safetensors'
$loraPath = 'D:\models\anima-turbo-lora-v0.2.safetensors'
.\.venv\Scripts\python.exe -B tools/anima/anima_toolchain.py inspect --base $basePath --lora $loraPath
```

SDK 下载地址以锁文件为准。下面的下载是维护者主动执行的构建输入准备，不属于工具的
自动行为。准备失败时先读取错误，不跳过 SHA-256 校验。

```powershell
$sourceLock = Get-Content tools/anima/source_lock.json -Raw | ConvertFrom-Json
New-Item -ItemType Directory -Force work/anima | Out-Null
Invoke-WebRequest -Uri $sourceLock.sdk.url -OutFile work/anima/neuro_pilot.tar.gz
.\.venv\Scripts\python.exe -B tools/anima/anima_toolchain.py prepare-sdk --archive work/anima/neuro_pilot.tar.gz --output work/anima/sdk-v8
.\.venv\Scripts\python.exe -B tools/anima/anima_toolchain.py compile-projection --base $basePath --lora $loraPath --sdk work/anima/sdk-v8 --output work/anima/turbo-projection-01 --wsl-distribution Ubuntu-26.04
```

Linux x86_64 使用自己的仓库 `.venv/bin/python`，省略 `--wsl-distribution`。
不提供 ARM 宿主或 Windows 原生编译器替代路径。只编译 Base 时省略 `--lora`；整张量
量化对照显式传 `--quantization per-tensor`，默认使用 `per-channel`，不会失败后自动切换。

编译固定 `net.blocks.0.self_attn.q_proj.weight`，输入/输出 shape 为 `[1024, 2048]`，
对应 512 冒烟候选的单个投影。可选 LoRA 在 FP32 中以强度 1 合并，随后量化成
INT8 权重、INT16 激活；输出通道尺度与 INT32 bias 尺度显式设置。

```powershell
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_anima_toolchain -v
```

这些测试进入既有 `ci/test` 发现入口，覆盖损坏容器、重复键、越界/重叠、错误 LoRA
配对/shape、来源哈希、SDK 链接拒绝、原子输出、独立合并参考和隐式转储目录隔离；
不需要真实模型或 SDK。

## 完整 block 的 FP32 参考

[`block_reference.py`](block_reference.py) 是自有 T=1 block 数学实现，包含三路 AdaLN、
self/cross attention、Q/K RMSNorm、split-half RoPE、MLP 与残差。它只在宿主 CPU 运行，
不是手机运行时的降级后端，不导入或改写 ComfyUI。Windows CPython 3.15 的可选依赖
固定在 [`requirements-reference-windows.txt`](requirements-reference-windows.txt)，不进入 APK。

```powershell
.\.venv\Scripts\python.exe -m pip install --disable-pip-version-check --index-url https://pypi.org/simple --require-hashes -r tools/anima/requirements-reference-windows.txt
.\.venv\Scripts\python.exe -B tools/anima/test_block_reference.py -v
.\.venv\Scripts\python.exe -B tools/anima/block_reference.py --base $basePath --lora $loraPath --output work/anima/block0-reference-01 --grid 32 --context-tokens 512 --export
```

只读取指定 block 的 20 个 BF16 tensor 并在 FP32 合并其 LoRA。输出包含自有 `reference.pt`
夹具、可选 `block.pt2` 静态图和 JSON 报告。夹具为本机生成的内部 PyTorch 文件，不接受
外来 pickle 输入。`--grid 32` 表示 1024 个图像 token，默认 512 个上下文 token。
生成固定 seed 的合成输入，记录各层激活范围；这不是实际 prompt 的校准集。

导出后重新执行静态图并核对 FP32 输出。另将矩阵权重按输出通道 INT8 量化后反量化到
FP32，比较整个 block 的输出误差。此实验不包含 INT16 激活量化或 NPU 执行误差；
`torch.export` 图还需要降低成 Neuron/LiteRT 支持的算子。四项可选数学测试覆盖与独立
PyTorch SDPA 的一致性、RoPE 配对/范数、零 gate 残差和确定输入。

## 完整 block 的 Neuron 基础图

[`neuron_graph.py`](neuron_graph.py) 将同一 block 显式展开为 FC、均值、乘加、RSQRT、
split/concat、transpose、batch matmul、softmax 与 GELU 等算子，先在宿主重放并与独立
FP32 参考核对，再由 [`compile_graph.cpp`](compile_graph.cpp) 查询每个算子的支持状态。
宿主 SDK、命令和转储目录由投影工具共用的 `NeuronHostCompiler` 管理。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/test_neuron_graph.py -v
.\.venv\Scripts\python.exe -B tools/anima/compile_block.py --base $basePath --lora $loraPath --sdk work/anima/sdk-v8 --wsl-distribution Ubuntu-26.04 --gelu-mode tanh --allow-fp16-relaxation --output work/anima/block0-float-tanh-01
.\.venv\Scripts\python.exe -B tools/anima/compile_block.py --base $basePath --lora $loraPath --sdk work/anima/sdk-v8 --wsl-distribution Ubuntu-26.04 --gelu-mode tanh --linear-precision w8a16-synthetic --allow-fp16-relaxation --output work/anima/block0-w8a16-01
```

默认 `--gelu-mode erf` 保留原模型数学定义。2026-10-21 的 MT6991/Neuron 8.2.30 宿主
查询只拒绝 ERF GELU；工具返回失败，不自动改变近似。上例的 `tanh` 是调用方显式选择的
数学实验，报告分别记录降低误差与 TANH 相对 ERF 的误差。未启用全局 aggressive/fast-GELU
编译选项；这项近似仍需真实图像质量验收。

默认 `--linear-precision float` 保留浮点源，不允许 FP16 relaxation；上例的
`--allow-fp16-relaxation` 必须显式选择。当前 ComfyUI 的参考实现保留 FP32 residual stream，
提示直接 FP16 残差可能影响质量。因此单 block 的 FP16 编译只是算子覆盖实验，不能由
合成输入误差推定全模型残差范围安全；后续需保留残差精度并单独核对 native 精度。
`w8a16-synthetic` 将全部 16 个 FC 改为 INT8 按输出通道权重、INT16 对称输入/输出和
按通道 INT32 bias，在边界增加显式 quantize/dequantize。归一化、attention 等仍为浮点图，
不能据此把整块的所有运算标为 INT16。激活尺度取本次单组合成夹具的范围并乘 1.1 headroom，
不是实际 prompt 校准。宿主重放会模拟量化、反量化、饱和并记录 clipping；其 FP32 累加
不代表手机定点累加与舍入的逐位结果。

当前内部格式为 `ANIMANG2`，带静态类型、shape、量化尺度、按通道参数和有界常量偏移。
`graph.bin`、`constants.bin` 与可读的 `graph.json` 是本工程实验输入，不是公共模型包。
旧 `ANIMANG1` 实验保留在自己的证据目录，当前编译器不会隐式转换它。
`--prepare-only` 显式只做降低/宿主重放；AOT 模式必须提供 SDK。失败保留中间报告和日志，
仅所有操作支持且编译/制品核对成功后生成最终 `report.json`。

七项图测试覆盖非零 gate 的完整 block、不同上下文长度、独立 norm 参考、显式 GELU
差异、二进制字段、按通道 W8A16 边界/饱和统计及无效 shape/输入/范围拒绝。它们与四项
数学参考测试依赖可选 PyTorch，不进入只依赖标准库的 CI 测试发现入口。

## FP32 残差与 NPU 分支

显式选择 `--partition host-fp32` 后，执行计划固定为宿主 FP32 调制、LayerNorm、gate
乘加与残差，以及三个 NPU 重计算分支。默认仍是 `monolithic`，不会在某个方案失败后
自动切换。分支通过完整 block 图的显式边界提取依赖闭包，缺少或多声明输入会失败，
没有第二套 attention/MLP 数学实现。self/cross/MLP 分别有 4/4/2 个 FC 在图中量化；
6 个 AdaLN FC 保持原生 FP32，不能把这个方案标为所有矩阵均为 INT8。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/test_hybrid_block.py -v
.\.venv\Scripts\python.exe -B tools/anima/compile_block.py --base $basePath --lora $loraPath --sdk work/anima/sdk-v8 --wsl-distribution Ubuntu-26.04 --gelu-mode tanh --linear-precision w8a16-synthetic --allow-fp16-relaxation --partition host-fp32 --verify-native-host --output work/anima/block0-host-fp32-01
```

输出包含三个分支的图/常量/AOT/独立日志，`host-weights.bin` 的六个 FP32 调制矩阵，
带有偏移/shape/哈希的父级报告，以及内部参考夹具。分支仍显式请求 FP16 relaxation，
宿主 FP32 残差不进入这些图；当前图 I/O 的公开类型仍为 FP32。名义边界数据量不等于
实测拷贝或 DMA 字节数，报告不假定缓冲复用、上下文缓存或零拷贝。完整模型的峰值内存
必须测量，不能用单块权重/制品大小推定可用内存充足。

[`host_kernels.cpp`](host_kernels.cpp) / [`host_kernels.h`](host_kernels.h) 是无 Neuron
依赖的 C++17 数据层：FP32 SiLU、两路线性调制、归一化、gate 和残差；LayerNorm 统计用
double 累加，线性与 gate 使用显式 FP32 `fma`。不启用 fast-math，输出不能与输入 alias。
[`host_math.cpp`](host_math.cpp) 仅是有界文件夹具验证入口，Android 引擎应调用内存 API，
不能将实验文件传输当作手机运行时。NDK arm64 编译不等于 Android 执行验收。

`--verify-native-host` 在 Linux x86_64 宿主编译并运行这些核心，核对真实权重的调制、
归一化、gate 累加和整块组合输出，另覆盖 90000 残差、±1000 embedding 以及坏魔数、
截断、尾随字节、非有限值拒绝。独立 C++ API 测试包含两项正常场景与八项 alias、维度、
形状和有限值拒绝。该选项需要 `--sdk` 以复用当前宿主路径/编译编排，但 C++ 核心不链接
SDK；工具直接读取 ELF `DT_NEEDED` 验证依赖，保留 WSL 混合编码原始诊断。
NPU 分支在此数值核对中仍由宿主图模拟，不是设备推理。

可以显式添加 `--prepare-only` 单独完成分区和可选 native host 验证；此时报告状态为
`host_verified`、`compile_requested=false`，分支没有 AOT 结果。三个分支都完成支持查询、
编译和大小/哈希核对后，父报告才为 `compiled`；失败保留中间报告，不发布父级成功报告。
七项分区测试覆盖非零 gate 一致性、大残差、分区排除项、量化与原生权重不变、六矩阵导出，
以及错误依赖边界和无效宿主输入。

## 完整 DiT 宿主参考

[`dit_reference.py`](dit_reference.py) 使用真实 Base 与可选 Turbo LoRA，依次完成输入 patch、
时间正弦嵌入、共享 AdaLN、28 个 block、最终调制/投影与 unpatchify。每次只读取一个 block
的 FP32 权重；全层激活统计与耗时留在报告中。它输出去噪预测 tensor，尚不执行文本编码、
采样或 VAE，不产生图片。默认使用明确标记的合成随机上下文；真实条件由下文的独立
文本参考导出并验证后显式传入。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/test_dit_reference.py -v
.\.venv\Scripts\python.exe -B tools/anima/dit_reference.py --base $basePath --lora $loraPath --latent-height 64 --latent-width 64 --context-tokens 512 --timestep 0.5 --output work/anima/dit-fp32-turbo-01
```

512 图像对应 VAE 下采样 8 倍的 64×64 latent，2×2 patch 后为 32×32 token。官方 2B
空间 RoPE 使用 NTK 外推比例 4，T=1 下 temporal angle 为零；此前单 block 的 ratio=1
合成夹具仍仅用于算子覆盖。输入 patch 的 channel-major 与输出的 patch-major 排列不同，
五项新增测试用显式索引及标量公式核对排列、RoPE、时间嵌入、28 次调用与坏输入拒绝。

[`verify_upstream_dit.py`](verify_upstream_dit.py) 必须显式使用 ComfyUI 已有 Python，加载
其真实 `MiniTrainDIT`、`Block`、RoPE、归一化与 attention 源码。验证固定使用 CPU，不启动
ComfyUI 服务，不改动其项目、依赖或输入模型；逐 block 加载真实权重。两个路径共享
safetensors 读取和 FP32 LoRA 合并规则，前向计算独立；报告明确记录此边界及两边 torch 版本。

```powershell
E:/ComfyUI/python/python.exe -B tools/anima/verify_upstream_dit.py --comfy-root E:/ComfyUI/ComfyUI --base $basePath --lora $loraPath --reference work/anima/dit-fp32-turbo-01 --output work/anima/dit-upstream-turbo-03
```

合成条件、timestep=0.5 的 512 形状实验中，28 层全 FP32 输出相对 ComfyUI 的 RMSE 为
`4.36752502e-7`，最大绝对差 `6.19888306e-6`，低于显式 `1e-5` relative RMSE 对照阈值。
该阈值只判定本次 FP32 前向一致性，不能作为量化图像质量指标。真实 prompt、时间步分布、
完整采样、VAE、全层 W8A16 与手机执行仍需独立验收。失败只保留过程或比较报告，不写成功状态。

## 真实文本条件与 Adapter

Anima 先用 Qwen 3 0.6B 编码文本，再用六层 LLMAdapter 对齐到 T5 token；这里不运行 T5
文本编码器。`source_lock.json` 进一步锁定官方 Qwen 文件的 revision、大小和完整哈希，
以及 ComfyUI 文本源码和六个 tokenizer 文件哈希。输入不符直接失败，不联网补取文件。

[`export_text_conditions.py`](export_text_conditions.py) 使用 ComfyUI 已有 Python、CPU FP32
编码器和原生 Adapter，导出独立参考。默认 [`text_prompts.json`](text_prompts.json) 包含普通
英文、显式权重、中文和空提示词四组公开测试输入。它不启动服务，不修改 ComfyUI 或模型。

```powershell
E:/ComfyUI/python/python.exe -B tools/anima/export_text_conditions.py --comfy-root E:/ComfyUI/ComfyUI --text-encoder E:/ComfyUI/ComfyUI/models/text_encoders/qwen_3_06b_base.safetensors --base $basePath --lora $loraPath --output work/anima/text-conditions-turbo-02
.\.venv\Scripts\python.exe -B tools/anima/adapter_reference.py --base $basePath --lora $loraPath --conditions work/anima/text-conditions-turbo-02 --output work/anima/adapter-turbo-02
.\.venv\Scripts\python.exe -B tools/anima/test_adapter_reference.py -v
.\.venv\Scripts\python.exe -B tools/anima/dit_reference.py --base $basePath --lora $loraPath --conditions work/anima/adapter-turbo-02 --condition-index 0 --timestep 1 --output work/anima/dit-real-prompt-00
```

[`adapter_reference.py`](adapter_reference.py) 以真实 118 个 tensor 实现独立的 FP32 self/cross
attention、split-half RoPE、RMSNorm、带 bias 的 ERF GELU MLP 与输出层。Qwen token 权重固定
为 1；提示词权重作用在 T5 token 对应的 Adapter 输出，之后精确补零到 512 token。长度超过
512、非单段或 textual inversion 会明确拒绝，不自动截断。该限制属于宿主实验入口，不能
写成 Anima 原模型本身的长度限制。

四组独立 Adapter 对照 relative RMSE 为 `7.01298e-7` 至 `1.83001e-6`，通过显式 `1e-5`
阈值。完整 DiT 只接收来源一致、Adapter 对照通过且 fixture 哈希正确的条件，报告保存
条件与上游清单的哈希；不依赖一个裸 `.pt` 文件来判断来源。五项新增测试覆盖独立 SDPA、
不同 query/context 长度、非零 bias、权重/补零顺序及坏 shape、ID、来源和损坏文件拒绝。

真实正向提示词在 timestep=1 的 512 前向中，block 残差 absmax 达 `246203.6875`，空提示词
达 `228239.21875`，均超过 FP16 最大有限值 65504；FP32 预测保持有限。正向输入的独立
ComfyUI 完整 DiT 对照 relative RMSE `3.13530344e-7`，最大绝对差 `2.14576721e-6`，
证据为 `work/anima/dit-upstream-real-00/comparison.json`。这直接支持保留 FP32 残差的
分区设计；不能用纯 FP16 block 或截断残差替代。Qwen 仍由桌面参考提供，尚未实现 Android
文本编码；实际采样轨迹、VAE、全层量化、图像质量和手机性能均未由这组前向验收。

## 采样轨迹与 VAE 参考

[`sampling_reference.py`](sampling_reference.py) 复用完整 DiT 与已验证的真实条件，运行明确的
Base v1.0 + Turbo LoRA v0.2、CFG 1、8 或 12 步、Euler/simple 参考配方。Flow 参数为
shift=3、multiplier=1；使用 1000 点离散表的 simple 索引，不能用连续 linspace 替代。
Euler 保留上游 CONST 去噪换算与 `to_d` 的 FP32 运算顺序。命令不提供 Base 无 LoRA 的
CFG 1 少步数模式，避免把实验配方混写为其他模型的默认设置。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/test_sampling_reference.py -v
.\.venv\Scripts\python.exe -B tools/anima/sampling_reference.py --base $basePath --lora $loraPath --conditions work/anima/adapter-turbo-02 --condition-index 0 --steps 8 --seed 42 --output work/anima/sampling-turbo-8-01
E:/ComfyUI/python/python.exe -B tools/anima/decode_reference.py --comfy-root E:/ComfyUI/ComfyUI --vae E:/ComfyUI/ComfyUI/models/vae/qwen_image_vae.safetensors --sampling work/anima/sampling-turbo-8-01 --output work/anima/decode-turbo-8-01
```

`trajectory.pt` 保存噪声、真实上下文、sigma 网格、每步 latent/速度和最终 model/VAE latent，
用于实际轨迹校准；不是手机运行格式。共享消费者核对模型来源、固定配方、hash/大小、
有界形状、有限值、初始噪声与 Wan21 通道缩放。坏输入不会自动截断或替换。五项新测试
覆盖离散网格、速度方向、零 sigma 终点、16 通道缩放与损坏轨迹/错误配方拒绝。

[`decode_reference.py`](decode_reference.py) 在 ComfyUI 自有 Python/CPU 上，独立重放
实际 Euler 积分和 Wan21 `process_out`。重放复用轨迹记录的 DiT 速度，不重新计算全部
DiT；报告明确保留这一边界。之后直接调用锁定的上游 WanVAE，以未分块 FP32 解码，
不进入 OOM 后自动 tiling 包装层。VAE 高精度文件和采样/latent/VAE 源码均锁定哈希。

2026-10-22 的 seed=42、512×512、8 步实验完成：宿主采样 158.0397 秒（含逐 block 读权重），
VAE 3.2967 秒；sigma 网格、Euler 重放和 latent 变换与上游逐位相同。图片为 `image.png`，
512×512 RGB、406766 字节，SHA-256
`af9fc333f09d9135960c7b5ee2467a585e6cc92f723f79b7614fa94cce6ae22f`。
轨迹内 block 残差峰值为 `260092.859375`；最终 VAE 原始输出有限值。已查看真实 PNG，
存在与输入相符的人物、白裙与花园，不是空白或噪声占位。单张图片不构成广泛质量验收，
这些耗时不能用于预测手机性能。VAE 仍是上游 CPU 参考，未实现 Android/NPU 解码。

Turbo LoRA 的 508 个目标中，448 个属于 DiT block，60 个属于 LLMAdapter；文本条件
缓存也必须包含 LoRA recipe 身份，不能切换 LoRA 后继续复用另一个 Adapter 的条件。
当前条件源匹配与哈希链已经覆盖该身份，手机缓存/动态 LoRA 尚未实现。

## 真实轨迹校准与固定尺度自由采样

[`calibrate_dit.py`](calibrate_dit.py) 只接受共享消费者核验过的 Base + Turbo LoRA FP32
采样轨迹。消费者还逐步复算 Euler 更新，拒绝报告/夹具哈希正确但采样状态不连续的输入。
校准最多接受八条同形状轨迹，重复 `--trajectory` 传入。按层遍历各时间步，保留所有样本
的逐 operand 绝对最大值；下一层的输入由原始 ERF FP32 模型推进。校准结束必须重新得到
每个时间步已记录的 FP32 预测，失败时只有过程文件，没有 `host_calibration_frozen` 报告。

三个分支显式使用 tanh GELU，host 的调制、LayerNorm、gate 与残差维持 FP32。重矩阵
采用逐输出通道 INT8 权重、对称 INT16 FC 输入/输出，范围乘显式 `headroom`，默认 1.1。
每层同时报告 tanh 对 ERF 的局部差异、量化对 ERF 的局部差异、全部 Q/DQ 截断计数和
权重量化尺度。局部误差的输入是 FP32 基线，不代表多层累积误差或图像质量。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/test_calibrate_dit.py -v
.\.venv\Scripts\python.exe -B tools/anima/calibrate_dit.py --base $basePath --lora $loraPath --trajectory work/anima/sampling-turbo-8-01 --headroom 1.1 --output work/anima/calibration-turbo-8-01
.\.venv\Scripts\python.exe -B tools/anima/quantized_sampling.py --base $basePath --lora $loraPath --calibration work/anima/calibration-turbo-8-01 --reference work/anima/sampling-turbo-8-01 --output work/anima/quantized-turbo-8-01
E:/ComfyUI/python/python.exe -B tools/anima/decode_reference.py --comfy-root E:/ComfyUI/ComfyUI --vae E:/ComfyUI/ComfyUI/models/vae/qwen_image_vae.safetensors --sampling work/anima/quantized-turbo-8-01 --allow-hybrid-simulation --output work/anima/decode-quantized-turbo-8-01
```

[`quantized_sampling.py`](quantized_sampling.py) 从参考轨迹只取初始噪声、真实 context、
sigma 和配方；后续 latent 由当前量化预测自由演进。每层重新加载真实源权重，但只能
读取冻结范围，不重新观测当前输入来调尺度。模型/LoRA 来源、前向与图算法源码哈希、
分辨率、图签名及校准完成状态必须一致。采样报告明确标记参考是否参与过校准；同一
prompt/seed 的成功只构成样本内实验，不是留出集质量验收。

两条轨迹可用同一个 VAE 路径解码，但量化模拟轨迹必须显式传
`--allow-hybrid-simulation`，不会被默认为 FP32 基线。输出报告保留采样精度和校准报告
哈希。当前 CPU 模拟在 Q/DQ 后使用浮点算术，非 FC 算子仍为 FP32；既不逐位模拟
Neuron 整数内核，也不涵盖编译器 FP16 relaxation 的误差，不能据此宣称手机质量或速度。
尺度清单不是模型包；完整 AOT 导出、原生逐分支执行、手机恢复与缓冲生存期另行验证。

2026-10-22 单条 512×512、seed=42、8 步真实轨迹实验：28 层校准与 FP32 基线重放通过，
8 个预测最大绝对差为 0；校准中累计 11039408128 个 Q/DQ 元素、截断 0，宿主
482.3265 秒。固定尺度自由采样最终 latent relative RMSE 为 `0.2265447490`、累计截断
5 个元素、全程有限，宿主 327.0160 秒。开发工具每步重新读权重、构图和量化，这些耗时
不能用于推定手机性能；部署需要预处理模型包，而非在手机重复该验证流程。

两条轨迹均已解码并查看，人物/白裙/花园和整体构图保留，表情、发饰与花朵有变化。
归一化浮点 RGB 的成对比较为 MAE `0.057550714`、RMSE `0.122764921`、PSNR
`18.2185143 dB`，记录在 `work/anima/quantized-image-comparison-01.json`。该指标不是
语义质量标准；当前样本参与了校准，未据此宣称质量通过。下一步需分离 GELU 近似、
权重/激活量化误差，并用独立 prompt/seed 对照，随后验证完整 AOT 和设备执行。

## 误差消融与完整 DiT AOT

`quantized_sampling.py --experiment` 显式选择 `w8a16`（默认）、`tanh-fp32`、`w8-only`
或 `a16-only`。后三者是 CPU 误差归因实验，使用独立成功状态和精度标识，不作为部署
配方。`quantization_ablation.py` 复用同一个量化 owner 取得相同尺度和 W8 权重，分别
移除激活 Q/DQ 或恢复原始 FP32 权重；没有改变 host 调制/残差或根据当前输入重校准。
四项定向数学测试用独立 block 线性边界与权重舍入核对，并确认默认路径保持一致。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/quantized_sampling.py --base $basePath --lora $loraPath --calibration work/anima/calibration-turbo-8-01 --reference work/anima/sampling-turbo-8-01 --experiment w8-only --output work/anima/ablation-w8-turbo-8-01
E:/ComfyUI/python/python.exe -B tools/anima/decode_reference.py --comfy-root E:/ComfyUI/ComfyUI --vae E:/ComfyUI/ComfyUI/models/vae/qwen_image_vae.safetensors --sampling work/anima/ablation-w8-turbo-8-01 --allow-ablation --output work/anima/decode-ablation-w8-turbo-8-01
```

消融轨迹必须显式传 `--allow-ablation` 才能解码，原有 `--allow-hybrid-simulation` 不会
把它视为 W8A16。2026-10-22 的同一提示词/seed 上，仅 tanh GELU 的最终 latent relative
RMSE 为 `0.0449263910`，仅 W8 为 `0.2122687119`；完整 W8A16 为 `0.2265447490`。
采样是非线性的，这些比例不能直接相减分摊贡献，亦不构成全提示词或语义质量结论。

[`compare_generation.py`](compare_generation.py) 成对核对来源、初始噪声、真实 context、
sigma 和 decoder 绑定，读取经过摘要核验的 raw FP32 图像后记录浮点 RGB 差异。
默认参考为 ERF FP32；`--reference-tanh-fp32` 必须显式指定，才能用 tanh FP32 做控制。
候选可以重复传入，数量与对应解码目录一一匹配，最多八组。不以 PSNR/latent RMSE
自动判定语义质量。三项测试覆盖不匹配输入、已知误差和 decoder 来源/损坏拒绝。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/compare_generation.py --reference-sampling work/anima/sampling-turbo-8-01 --reference-decoded work/anima/decode-turbo-8-01 --candidate-sampling work/anima/quantized-turbo-8-01 --candidate-decoded work/anima/decode-quantized-turbo-8-01 --report work/anima/generation-comparison-new.json
```

中文 index=2、seed=7 的独立留出已完成：未参与校准，冻结尺度下最终 latent relative
RMSE `0.1648735221`，累计截断 4200/11039408128 元素；浮点 RGB PSNR `19.12542 dB`。
但查看高精度与量化图片发现两者均不符合“雨后街道、透明雨伞”的语义，而是相近的
多人 Q 版构图。该用例没有通过语义质量，不能因数值有限或两张图相近就判为成功。
条件/索引已核对，T5 侧多个 `<unk>` 是语言对齐线索；同 seed 的独立英文控制用于
继续诊断，不自动翻译中文输入，也不将留出样本回填到校准范围。英文控制现已完成：
`decode-heldout-en-7-01/image.png` 可见透明雨伞、雨后街道与灯光中的女孩，符合输入。
这是当前配方的语言对齐线索，不是对全部语言/提示词的能力判定；首版不承诺尚未验证
的中文语义，不能把中文基线偏差直接归咎于整数精度。

[`export_calibrated_dit.py`](export_calibrated_dit.py) 导出同一冻结配方的完整 DiT 开发
制品，默认逐层、逐分支串行 AOT。输入和输出目录必须显式指定；不足 8 GiB 剩余磁盘
时提前拒绝。零值占位仅用于静态 shape 描述，不执行、不用于校准。旧分区每层保存六个
FP32 host 矩阵和三个图；`fp32_host_qk_v1` 保存十个 host 权重和五个图。顶层保存七个
外层 FP32 权重、校准清单、来源锁和完整清单。只有 28 层、所选分区的 84 或 140 分支
全部成功，且运行中源码/校准未变化才写最终成功报告。

`graph_shape_limits.h` 对每个张量施加 67,108,864 总元素预算，乘法前检查零维度、
超限与溢出，替代无法容纳 Q/K/V 单输出的旧逐轴 100 万限制。预算和头文件摘要进入
新清单；形状检查成功不代表 NPU 支持。新分区导出前还拒绝已有观测值超过 FP16 范围
的浮点激活，但不以有限范围宣称设备或留出输入安全。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/export_calibrated_dit.py --base $basePath --lora $loraPath --calibration work/anima/calibration-turbo-8-01 --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --allow-fp16-relaxation --output work/anima/dit-calibrated-aot-01
.\.venv\Scripts\python.exe -B tools/anima/verify_calibrated_dit.py --bundle work/anima/dit-calibrated-aot-01 --report work/anima/dit-calibrated-aot-01-audit.json
```

`--prepare-only` 仅输出原始图，状态是 `calibrated_dit_graphs_prepared`，不会通过要求 AOT
的审计。编译分支的 FP16 relaxation 需要显式启用；没有执行失败后自动更换精度或后端。
完整清单的 `purpose` 为 `dit_only_development_bundle`，不包含可用文本编码器、Adapter、
采样器、VAE、Android 任务生命周期或安装事务，不能直接作为用户下载的完整生图模型。

[`verify_calibrated_dit.py`](verify_calibrated_dit.py) 是只读开发制品审计：核对当前锁定
来源/算法、28/84 覆盖、逐文件大小与哈希、raw FP32 名称/形状/对齐/范围、图边界与
二进制/JSON 头、Neuron 8 算子支持和精度/产物记录。它不是 Android 安装器，不重新
执行编译器，也不证明手机恢复、NPU 数值或图像质量。手机 8.2.26 与宿主 8.2.30 的
兼容性仍要独立验证。五项纯标准库测试覆盖损坏、错误路径/摘要、raw 布局、冻结尺度/
QDQ 连接和错误编译状态拒绝。审计还从冻结范围重算 FC 输入/输出尺度，验证 W8 与
bias 的逐通道参数。

2026-10-22 的完整导出实际完成：`work/anima/dit-calibrated-aot-01/`，28 层、84 分支、
3164 个算子均通过宿主 Neuron 8.2.30 支持查询和 AOT；总耗时 1578.5653 秒。
`dit-calibrated-aot-01-audit.json` 的全部文件/布局/尺度绑定审计通过。DLA、FP32 host 与
外层权重合计 `2555564872` 字节，是 DiT 磁盘资产，不含编码器/Adapter/VAE，不是峰值
RAM，也不包括开发目录中的原始图和日志。该结果不提升手机或语义质量的验收状态。

## 原生 DiT 外层与 Turbo v1.1 来源

[`dit_host_kernels.h`](dit_host_kernels.h) / [`dit_host_kernels.cpp`](dit_host_kernels.cpp)
实现固定 2B 结构的内存内核：输入 patch/零 mask、时间编码、共享 AdaLN、原始正弦
sample 的 RMSNorm、NTK RoPE，以及最终 AdaLN/投影/输出重排。输入 patch 采用
channel-major，输出采用 patch-major；final 两个调制 FC 之间没有激活。当前只接受
batch=1、16 通道、每边 2..64 的偶数 latent 网格，不据此宣布对应任意尺寸的 NPU 图可用。
LayerNorm、无 bias FC 和 SiLU 与块调制共用 `host_kernels.cpp`；残差与边界数据保留
FP32，显式 FP32 fma，LayerNorm 统计 double，不启用 fast-math。

[`native_dit_verification.py`](native_dit_verification.py) 从经摘要/逐步 Euler 核验的 FP32
轨迹取首末步，重新执行 28 层并要求预测与原记录逐值相等，再使用独立 C++ 内核对照
六组结果。预测 relative RMSE 上限为 `1e-3`，其余为 `1e-4`；阈值是实验合同，不是
图像质量分数。`dit_host_math.cpp` 的有界二进制协议只用于宿主实验；Android 直接调用
内存接口，不在生成过程中传输这些实验文件。该脚本只执行外层 CPU 内核，28 层仍由
Python FP32 参考计算，不证明原生完整 DiT 或 NPU 数值通过。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/native_dit_verification.py --base $basePath --lora $loraPath --trajectory work/anima/sampling-turbo-8-01 --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --output work/anima/native-dit-outer-new
```

实际 `work/anima/native-dit-outer-01/report.json` 对首步/末步均通过：预测 relative RMSE
分别为 `9.6705446515e-7` / `1.0653167671e-6`，最大绝对误差分别为
`8.8214874268e-6` / `9.5367431641e-6`；两步的 patch 投影逐值相等，其余前处理最坏
relative RMSE `1.3857965944e-6`。报告与全部绑定源码摘要已复核，二进制不依赖 Neuron。

`dit_host_kernels_test.cpp` 独立检查非方形网格的输入/输出排列、时间/RoPE 标量公式与
26 万级 FP32 残差；另检查尺寸、非有限数、输出别名与 FC/LN/SiLU 错误调用。
2026-10-22 宿主结果为 4 个有效场景和 13 个非法调用拒绝。两个内核已用项目固定
NDK 30 编译为 Android API 26 arm64 对象文件；这不是设备执行或 APK 集成证据。

[`turbo_source.py`](turbo_source.py) 核验同一锁定 revision 的官方 Turbo v1.1 文件。
它只接受 `model.diffusion_model.*`，显式映射为工具内部 `net.*`，保留原始文件偏移和
权重值，不改写 checkpoint，不叠加 Turbo LoRA。映射后的全部名称/shape/dtype 必须
与已校验的 Base 2B 结构完全一致，未知前缀、额外/缺失张量与形状变化均拒绝。三项
测试覆盖映射不修改输入和上述拒绝路径。Base 的既有入口仍坚持 Base 来源锁；没有
因为 Turbo 新命名而放宽旧校验。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/turbo_source.py --turbo work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors --base $basePath --report work/anima/turbo-v1.1-source-new.json
```

实际文件 `4182230656` 字节、SHA-256 与 `source_lock.json` 完全匹配；685 个 BF16
张量、28 层结构映射一致。报告 `work/anima/turbo-v1.1-source-verification-01.json`
明确 `quantized=false`、`lora_applied=false`；该来源报告本身只证明最新 Turbo 候选的
来源与结构，后续执行证据分别记录。

## 显式 Turbo 配方与独立校准

[`model_recipe.py`](model_recipe.py) 是文本条件、Adapter、block/DiT、采样、校准、
自由采样、完整导出及审计共用的来源选择 owner。上述 CLI 选择互斥的 `--base` 或
`--turbo`；`--lora` 只允许与 Base 同用。8/12 步流程要求 Base + Turbo LoRA 或完整
Turbo，不接受未蒸馏的裸 Base。底层 Base 投影实验 `anima_toolchain.py` 保留原命令。

完整 Turbo 采用独立的 sources schema 2，包含明确的 recipe/checkpoint，不借用
Base 字段。轨迹、Adapter、校准和制品逐项绑定此身份；禁止额外叠加 Turbo LoRA，
禁止把 Base 范围搬到 Turbo。五项来源模块测试覆盖参数冲突、错误摘要、混合配方、
完整来源绑定和兼容的旧 Base 调用；轨迹测试也验证新配方可消费、跨配方拼接被拒绝。

```powershell
$turboPath = 'work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors'
E:/ComfyUI/python/python.exe -B tools/anima/export_text_conditions.py --comfy-root E:/ComfyUI/ComfyUI --text-encoder E:/ComfyUI/ComfyUI/models/text_encoders/qwen_3_06b_base.safetensors --turbo $turboPath --output work/anima/text-conditions-turbo11-new
.\.venv\Scripts\python.exe -B tools/anima/adapter_reference.py --turbo $turboPath --conditions work/anima/text-conditions-turbo11-new --output work/anima/adapter-turbo11-new
.\.venv\Scripts\python.exe -B tools/anima/sampling_reference.py --turbo $turboPath --conditions work/anima/adapter-turbo11-new --condition-index 0 --steps 8 --seed 42 --output work/anima/sampling-turbo11-new
.\.venv\Scripts\python.exe -B tools/anima/calibrate_dit.py --turbo $turboPath --trajectory work/anima/sampling-turbo11-new --headroom 1.1 --output work/anima/calibration-turbo11-new
```

校准合同现包含六份源码：原四份数学/图定义，加上 `model_recipe.py` 与
`turbo_source.py`。旧冻结产物的摘要不会被重写为新版本；需使用其归档源码复现审计，
或在当前代码下重新校准。2026-10-22 已用校验过的 49 文件归档实际重审旧 Base+LoRA
84 分支制品，`dit-calibrated-aot-01-legacy-source-audit-02.json` 通过。

当前 Turbo v1.1 的四组真实文本条件已独立验证，完整 28 层 DiT 与锁定 ComfyUI
上游对照 relative RMSE `5.0532785760e-7`，最大绝对误差 `6.0200691223e-6`。
上游前向在导入前核验 `source_lock.json` 新增的 `dit_reference` 三文件摘要；不修改
ComfyUI。此单步参考使用合成 context，真实提示词的八步轨迹、范围和图像分别验收。

## 原生 Flow/Euler 与 VAE latent 转换

[`flow_host_kernels.h`](flow_host_kernels.h) / [`flow_host_kernels.cpp`](flow_host_kernels.cpp)
提供固定 shift=3、1000 点离散表的 8/12 步 sigma、FP32 Euler 更新和 Wan21 逐通道
latent 转换。当前输入是 batch=1、16 通道、每边 2..64 偶数网格；输出不得与输入别名。
所有输入/输出检查有限数，sigma 必须严格下降到零，零点不再执行模型或除法。
Euler 保留上游 CONST → to_d → Euler 的 FP32 舍入顺序，不用代数化简或 fma；模型
到 VAE 的乘加也保持两次 FP32 舍入，编译必须禁用 fast-math/隐式 FMA。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/native_flow_verification.py --trajectory work/anima/sampling-turbo11-cal0-01 --trajectory work/anima/sampling-turbo11-cal1-01 --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --output work/anima/native-flow-turbo11-new
```

[`native_flow_verification.py`](native_flow_verification.py) 实际用独立 C++ 重放两组
Turbo v1.1 的完整 8 步轨迹；sigma、所有 latent 状态和 VAE 输入与 FP32 记录均逐值
相等。额外的 12 步非方形固定速度用例也逐值相等；其 sigma 另经锁定 ComfyUI
上游 `simple_scheduler` 逐值核验，记录 `native-flow-12-upstream-01.json`。API 的
3 个有效场景和 14 个非法调用、魔数/截断/尾部/NaN 四种损坏文件拒绝通过。
原生报告为 `work/anima/native-flow-turbo11-01/report.json`，明确模型速度来自记录，
不执行 DiT/NPU、不实现噪声 RNG 或任务状态。该内核也通过 NDK 30、API 26 arm64
对象编译；当前还没有接入 APK 或进行 Android 执行。

## 统一原生执行核心

[`engine_core.h`](engine_core.h) / [`engine_core.cpp`](engine_core.cpp) 直接组合已有的
DiT 外层、FP32 调制/归一化/残差与 Flow/Euler 内核，提供同步的 `predictDit` 和
`sampleFlow`。固定 2B、28 层、每层 self-attention/cross-attention/MLP 三个分支，
8/12 步、CFG=1；输入是调用方冻结的噪声、512-token context 和已核验权重。
核心不实现 RNG、文本编码或 VAE 解码，不持久化任务状态。

`BlockBackend` / `BlockSession` 是设备后端接入点。每层一个 RAII lease，包含六个
host 矩阵与三个分支；该 lease 析构后才打开下一层，不同时持有 28 层资源。
`execute` 必须同步完成设备访问，禁止保留借入的张量引用。同一后端实例串行使用。
取消只在同步边界确认；驱动失败直接传播，取消不能掩盖驱动错误；取消结果不发布部分
latent。Observer 同样不能把失败转为成功。`NeuronBlockBackend` 已将此接口接入显式
系统 adapter，真实手机执行仍须单独验证。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/native_engine_verification.py --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --output work/anima/native-engine-new
```

[`engine_core_test.cpp`](engine_core_test.cpp) 的合成后端实际执行完整 8 步、672 次
分支调用，检查层/分支/进度顺序及逐层释放。4 个有效场景覆盖完成、预取消、驱动返回
时取消与观察者取消；17 个异常场景覆盖恢复/执行失败、取消同时失败、缺失 session、
输出尺寸/有限数、输入/权重/步数、观察者异常。`native-engine-core-04/report.json`
全部通过；这不是模型数值或 NPU 验证。NDK 30/API 26 的 arm64 共享库链接通过，
三个 LOAD 段均为 16 KiB 对齐，动态依赖为 Android libc/libm/libdl 与
`libc++_shared.so`。这份独立合成报告不证明 APK、JNI 或手机执行；当前 APK 接线
和组件证据见文末“完整模型包与 Android 接线”及专项计划。

## Neuron 动态运行时包装

[`neuron_runtime.h`](neuron_runtime.h) / [`neuron_runtime.cpp`](neuron_runtime.cpp) 使用
外部固定 SDK 的声明编译，源码树不携带其头文件或二进制。运行时只加载调用方显式指定
的一个绝对 adapter 路径，逐项检查所需符号与 major=8，公开版本和设备名。不会扫描
候选库或访问设备节点；列出设备名不构成实际执行设备的证明。

`NeuronGraph` 保留 DLA 字节与 API 共享所有权，恢复 model/compilation 后核对每个
输入/输出的 padded size 与已审计 FP32 边界；不一致立即拒绝，不自行补齐或更改布局。
每次调用新建 execution，绑定有限 FP32 输入和独立输出，同步 compute 后释放
execution。C API 要求缓冲区一直活到 execution 释放，因此不跨调用缓存 execution。
部分恢复/创建失败也释放已返回的句柄；graph 仍存活时释放 runtime 外壳不会卸载 API。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/native_runtime_verification.py --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --output work/anima/native-neuron-abi-new
```

`native-neuron-backend-02/report.json` 的独立 C API mock 测试通过：1 个有效生命周期场景
含重复执行，24 个异常场景覆盖版本/符号/加载、恢复/创建部分失败、I/O 绑定、compute、
padding、未写完输出、非有限数、形状与别名，逐项检查没有遗留句柄。mock 仅属于测试，
不是执行后端或回退。包装器通过 NDK 30/API 26 arm64 链接、16 KiB LOAD 对齐，
动态依赖没有 Neuron 或 mock；真实库只通过显式 `dlopen` 加载。

[`neuron_backend.h`](neuron_backend.h) / [`neuron_backend.cpp`](neuron_backend.cpp)
已把此包装器绑定到统一核心的 `BlockBackend`。`BlockLoader` 必须由模型 owner 交付
已验证的每层六个 host 矩阵和三个 DLA；当前尚无 Android 文件/清单加载 owner。
执行时按明确的 self/cross/MLP 边界绑定输入，每次只恢复一个分支，返回前释放图，
不使同层三个设备图同时驻留。调用次序、网格、RoPE、context 和权重尺寸不符立即拒绝。
同一报告的集成测试实际走完 28 层/84 次 C API 调用，逐次确认无驻留句柄，另覆盖
取消与 12 个异常场景；2 个有效场景通过。分支仍是 mock 数学，不能证明模型精度。

统一核心、Neuron 包装器和后端已合并链接为独立 arm64 共享库；尚未接入 JNI/APK。
系统 adapter 的 linker
namespace 可达性、8.2.30 编译物在 8.2.26 的恢复、真实 padding/执行设备和数值仍待
目标手机验证；mock 通过不能替代这些证据。

`neuron_restore_probe.cpp` 提供显式 adapter/DLA/边界大小的恢复探针，只调用恢复与
边界查询，不调用 `NeuronExecution_compute`。2026-10-22 已用真实 x86_64 SDK adapter
尝试恢复已编译的第 0 层 self-attention 图：返回 Neuron 状态 `4`，日志包括
`Cannot create device for APUSYS_2_0` 与 `Cannot prepare execution`，没有写成功报告。
记录为 `work/anima/genuine-neuron-host-restore-01/report.json` 的 `host_restore_failed`，
不是 mock 成功或手机失败；该宿主结果不能判断目标 vivo 上的恢复兼容性。

## 结果与证据边界

### FP32 Q/K 分区实验

Turbo v1.1 冻结范围中，三个 Q/K RMSNorm 平方中间值超过 FP16 65504；关闭
relaxation 的第 12 层 cross-attention 编译实测不受 MDLA 支持。原三图结果保留为
开发对照，实际编译器融合和设备行为仍待验证。

`split_attention.py` 新增显式 `fp32_host_qk_v1`，Q/K RMSNorm 与 self RoPE 留在
FP32 host，每层五图，完整 DiT 共 140 图。校准、自由采样、导出均须指定相同
`--partition fp32_host_qk_v1`；新分区必须重新校准，禁止使用旧三图范围。
省略参数仍选择旧的 `fp32_host_modulation_v1` 以保留历史实验入口。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/calibrate_dit.py --turbo $turboPath --partition fp32_host_qk_v1 --trajectory work/anima/sampling-turbo11-cal0-01 --trajectory work/anima/sampling-turbo11-cal1-01 --threads 8 --output work/anima/calibration-turbo11-host-qk-new
.\.venv\Scripts\python.exe -B tools/anima/native_attention_verification.py --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 --output work/anima/native-attention-host-new
```

原生同一 `NeuronBlockBackend` 通过 `NeuronPartition::HostQk` 接入已独立核对的
`attention_host_kernels.h/.cpp`。它要求五个编译图及四个 FP32 Q/K norm 权重，
拒绝与三图配置混用。每次前图释放后才进行 host 计算，再恢复后图；多出的调用与
传输成本必须测量。`native-neuron-host-qk-02` 的 mock 走完 140 次调用，并以四 token
检查 Q/K/V 布局，覆盖取消、后图失败和权重错误，5 个有效/20 个异常检查通过。
这仍不证明真实设备执行。新分区 140 图 AOT 的最终审计已通过，整体质量仍待验收。

`export_calibrated_dit.py --reuse-bundle <old-bundle>` 显式复用完整连续层。它重新生成
图/权重，核对校准、源锁、逐文件摘要、编译器二进制及原生 `compiled` 报告后才采纳
DLA。部分层不采纳；完成层不一致立即报错，不静默重编译。最终清单与审计绑定复用
来源和校验器自身摘要。2026-10-22 的 `dit-turbo11-host-qk-aot-04` 核验复用 140 图，
1988 算子、2,555,357,560 字节 DiT 运行资产；实际 SDK 编译来自 02 的 125 图与 03
的 15 图。该包不含完整文本/VAE 或 Android 安装清单。

### VAE ONNX 与固定 MNN 候选

`export_vae_onnx.py` 由 ComfyUI 自有 Python 执行，要求其锁定源码、官方 VAE 和成对
采样/解码报告，固定 CPU FP32、512/T=1。显式 `--lower-exact-2x-nearest` 只启用已
逐值核验的静态二维 2 倍 nearest-exact 等价映射；不支持的形状/倍率直接拒绝。
`verify_onnx_exact_nearest.py` 独立检查该映射。ONNX checker 和真实 latent 的 ORT
CPU 数值对照全部通过后才输出最终报告，不把导出成功当成推理成功。

`build_mnn_host.py` 使用工程已固定提交的本地 MNN 缓存，逐文件摘要后复制到新输出
目录并构建 WSL CPU converter；不安装依赖、不修改项目 MNN owner 或源缓存。
`mnn_vae_probe.cpp` 为固定形状/命名/FP32 边界的独立 CPU 探针，已完成转换与双输入
实际数值对照；它不是 Android 模型加载器。正式记录见
[`Anima 专项`](../../docs/TODO/anima_local_generation/index.md)。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/build_mnn_host.py --source .cxx/android/mnn/sources/mnn-ea44a3ebd5dd6348eea501047b17c43aa3ecccb6-src --wsl-distribution Ubuntu-26.04 --jobs 2 --output work/anima/mnn-host-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/export_vae_onnx.py --comfy-root E:/ComfyUI/ComfyUI --vae E:/ComfyUI/ComfyUI/models/vae/qwen_image_vae.safetensors --sampling work/anima/sampling-turbo11-heldout-en-19-02 --decoded work/anima/decode-turbo11-heldout-en-19-02 --lower-exact-2x-nearest --canonicalize-terminal-concat --output work/anima/vae-onnx-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/verify_mnn_vae.py --host-build work/anima/mnn-host-new --onnx work/anima/vae-onnx-new --sampling work/anima/sampling-turbo11-heldout-en-19-02 --decoded work/anima/decode-turbo11-heldout-en-19-02 --wsl-distribution Ubuntu-26.04 --output work/anima/mnn-vae-new
```

外部参考 Python 使用已存在的 torch 2.9.1+cu130、ONNX 1.18.0、ORT 1.22.0 和 NumPy，
实际执行固定 CPU；不把这些依赖安装到仓库 `.venv`。MNN 验证同时核对 converter
来源、ONNX 摘要和成对参考，再编译自己的探针；真实浮点输出与 ComfyUI 对照通过，
且坏输入被拒绝后才写最终报告。失败目录保留，不覆盖重跑。

显式 `--canonicalize-terminal-concat` 只处理固定输出单输入 Concat 别名，并要求变换
前后的真实 ORT 输出逐值一致。固定 MNN converter 对原别名图曾错误丢掉解码图，
产物仅 344 字节而日志称成功；保留该失败，不能只检查退出码。当前 MNN02 的两个
实际 CPU 输出 relative RMSE 均低于 2e-6；请求 CPU 后实际内部类型 13 是固定 MNN
定义的 CPU 指令集扩展，报告原值，不将其描述为 NPU。

文本阶段按真实 token 长度执行：`qwen_reference.py` / `export_qwen_onnx.py` 将 28 层
Qwen3 0.6B 导出为独立 FP32 图；`verify_mnn_qwen.py` 编译并运行逐层加载的 C++ CPU
编码器，与锁定 ComfyUI 最终 hidden 对照。BF16 embedding 按 ID 读取，最终 norm
由调用层执行。`export_adapter_onnx.py` 导出六个 Adapter 层和末端投影；
`verify_mnn_adapter.py` 转换并执行同一 MNN CPU 链，先乘 T5 权重，再补零至 512。
这些工具不把动态长度声明等同于所有长度的实测，也不把宿主性能当作手机性能。

`export_tokenizer_fixtures.py` 从锁定 ComfyUI 文件生成 Qwen JSON 并保留原始 T5
Precompiled 规范化；`verify_tokenizer_corpus.py` 在当前激活的 Rust 工具链下构建
共享核心 CLI，比较 ID 与 FP32 权重位模式，包含显式拒绝契约。运行方式：

```powershell
& 'E:/ComfyUI/python/python.exe' -B tools/anima/export_tokenizer_fixtures.py --comfy-root E:/ComfyUI/ComfyUI --output work/anima/tokenizer-fixtures-new
. ./tools/cross_platform/activate.ps1 -Platform Windows
.venv/Scripts/python.exe -B tools/anima/verify_tokenizer_corpus.py --fixtures work/anima/tokenizer-fixtures-new --output work/anima/tokenizer-verified-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/export_qwen_onnx.py --text-encoder E:/ComfyUI/ComfyUI/models/text_encoders/qwen_3_06b_base.safetensors --conditions work/anima/text-conditions-turbo11-heldout-01 --export-onnx --output work/anima/qwen-onnx-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/verify_mnn_qwen.py --host-build work/anima/mnn-host-new --qwen work/anima/qwen-onnx-new --wsl-distribution Ubuntu-26.04 --output work/anima/mnn-qwen-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/export_adapter_onnx.py --turbo work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors --conditions work/anima/text-conditions-turbo11-heldout-01 --output work/anima/adapter-onnx-new
& 'E:/ComfyUI/python/python.exe' -B tools/anima/verify_mnn_adapter.py --host-build work/anima/mnn-host-new --adapter work/anima/adapter-onnx-new --wsl-distribution Ubuntu-26.04 --output work/anima/mnn-adapter-new
```

参考导出使用已核实的外部 Python，Rust 对照 CLI 和纯 Python 检查使用工程 `.venv`；
所有新实验目录必须不存在。MNN 调用只允许 CPU=0 或固定头文件定义的内部
CPU_EXTENSION=13，明确记录实际类型，不自动切换其他设备或精度。

成功输出包含 `projection.dla`、`native.json`、`report.json`、`build.log`、`compile.log`
及宿主编译器版本日志、Windows 的 `wslpath.log`。失败返回非零；只有图支持查询、编译、制品大小、Neuron
主版本及独立 Python 合并采样检查全部通过，才写最终 `report.json`。

报告记录来源、工具源码哈希、命令、投影、量化、权重误差、制品 SHA-256 与仍待验证的事项。权重
relative RMSE 为 `sqrt(sum((W-dequant(Q(W)))²)/sum(W²))`，不是激活误差或图像质量分数。
工具用五个跨行位置核对 C++ 的实际 LoRA 合并与独立 FP32 参考。SDK 子进程的工作目录
和 `MTKNN_ADAPTER_DLA_DIR` 都指向本次实验目录，支持查询产生的隐式 `.dla` 也留在其中。

宿主库会尝试枚举 MVPU/OpenCL；本机没有这些驱动时会输出相关诊断，即使 MDLA
图编译成功也须保留日志。宿主编译不执行推理，不能证明手机恢复、实际执行设备、全图
无 CPU 分区、速度或稳定性。产物可能含编译器元数据；目前不承诺两次构建逐字节一致，
每次结果以自己的 SHA-256 标识。

旧投影激活尺度是实验常量，旧单 block 编译产物的尺度来自单组合成夹具；新全层轨迹
实验不改变这些旧产物的证据等级。
宿主已完成完整 Qwen→Adapter 条件对照与可复用 VAE 对照；Android 上的文本编码、采样、
VAE、全层量化数值积累及分片生存期仍须实测。手机 Neuron 8.2.26 与当前宿主 8.2.30
的恢复兼容性也必须单独验证。

## 完整模型包与 Android 接线

`build_generation_package.py` 组合五分区 DiT、MNN Qwen/Adapter/VAE、Rust 分词语料
证明与来源/许可。完整 Turbo 包固定 215 个文件，Base + Turbo LoRA 包固定 217 个文件。
后者额外保留 LoRA 自己的 v1.0 许可证和模型卡，不能用 Base 的 v1.2 许可证替代。
Adapter 转换须显式使用
`--useGeluApproximation 0`，保留 ERF GELU；MNN 默认近似值未通过本工程数值界限。
完整 Turbo 与 Base + Turbo LoRA 按配方得到不同包名和身份，不允许用 Turbo v1.1
标签覆盖 Base + LoRA 的来源。
Base + Turbo LoRA 构建时还必须传入 `--lora-licenses`，指向固定修订
`218b5466a07e8a79328dd8b73ff810706d73cb86` 的 `LICENSE.md` / `README.md`；
构建器和 ZIP 审计均检查原文件尺寸与 SHA-256。完整 Turbo 配方不接受此参数。

```powershell
.\.venv\Scripts\python.exe -B tools/anima/build_generation_package.py `
  --dit work/anima/dit-turbo11-host-qk-aot-04 `
  --qwen work/anima/mnn-qwen-01 --adapter work/anima/mnn-adapter-02 `
  --vae work/anima/mnn-vae-512-02 --tokenizers work/anima/rust-tokenizer-verified-02 `
  --tokenizer-fixtures work/anima/tokenizer-fixtures-02 `
  --licenses work/anima/licenses-anima-f973fc4-01 `
  --output work/anima/new-generation-package --zip
.\.venv\Scripts\python.exe -B tools/anima/verify_generation_package.py `
  --archive work/anima/new-generation-package/anima-turbo11-mt6991-512.anima.zip `
  --report work/anima/new-generation-package/zip-audit.json
```

以上目录是阶段证据示例，不随源码分发。每个证明绑定其输入和源码哈希，当前代码
或构建合同变化后需要相应的新证明，不能跳过来源检查重用旧报告。
WSL 挂载盘出现小块 I/O 等待时，可将新的 `--output` 显式指向 WSL 原生文件系统的
Windows UNC 路径。先对同一输入验证编译结果，复制已核验宿主 ELF 时保留其执行位；
向工程复制证据后保留原报告路径与摘要，不改写旧证明来伪装原地执行。
`verify_cpu_pipeline.py` 可在实际安装目录上执行 Qwen→Adapter 与 VAE 的组合检查，
独立检查取消；它不执行 NPU，不把合成后端或宿主速度当作手机结果。

Android 的 `libraries/mnn/anima.cmake` 与宿主探针编译同一份有界数值源码，共用已有
`MNNWrapper`/MNN。仅把锁定 SDK 头文件作为构建输入，不打包厂商 SDK 运行库。
默认构建按来源锁取得并校验 SDK；已有四文件 SDK 目录时可显式传入
`-Pkiyori.anima.neuronSdkRoot=work/anima/sdk-v8-01`。源码不包含 SDK 或模型权重。

运行所有权和模型包字段见[正式运行合同](../../docs/doc-src/architecture/anima_local_generation.md)，
界面操作与限制见[用户指南](../../docs/user-guide/anima_local_generation.md)。完整包仍是
实验制品，安装、宿主数值通过和 APK 构建都不自动授予真机或画质验收状态。

## 成对质量矩阵

`quality_prompts.json` 固定 12 个中英文提示词，`quality_matrix.py` 按每个提示词的
7、19、42 三个种子生成 36 项固定 512/8 步实验。每项分别执行 FP32 参考、冻结尺度
的五分区 W8A16 CPU 模拟、独立 ComfyUI VAE 解码和像素/latent 差异比较。脚本不把
NPU AOT 编译视为手机输出，不按像素误差自动放行语义质量，也不涵盖 12 步性能。

```powershell
.venv/Scripts/python.exe -B tools/anima/quality_matrix.py `
  --turbo work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors `
  --reference-python E:/ComfyUI/python/python.exe --comfy-root E:/ComfyUI/ComfyUI `
  --text-encoder E:/ComfyUI/ComfyUI/models/text_encoders/qwen_3_06b_base.safetensors `
  --vae E:/ComfyUI/ComfyUI/models/vae/qwen_image_vae.safetensors `
  --calibration work/anima/calibration-turbo11-host-qk-01 `
  --calibration-reference work/anima/sampling-turbo11-cal0-01 `
  --calibration-reference work/anima/sampling-turbo11-cal1-01 `
  --case 0 --case 6 --case 9 --case 18 --case 21 --case 30 `
  --threads 8 --output work/anima/quality-six-scenes-new
```

省略 `--case` 执行全部 36 项；重复参数表示明确子集，索引为 `prompt_index * 3 + seed_index`。
输出目录必须不存在，失败不覆盖旧证据或静默跳过阶段。`progress.json` 只列完整通过
成对校验的项，最终报告区分选择范围、完成覆盖率和 `quality_accepted=false`。完整矩阵
的数学结果仍须逐图检查主体、属性、关系、构图和明显伪影；这些判断由人工审阅记录。

长实验期间要继续修改工具时，先复制并核验一份封闭的工具源码快照，再从该快照发起
新的批次。运行中的批次若因源码摘要变化失败，保留失败状态和已生成的逐项报告；
不得删除来源检查、改写旧摘要或把不完整批次称为最终矩阵证明。

校准重合不能只按参考报告SHA判断。重新导出同一输入会改变耗时、报告或`.pt`容器的
摘要，也可能使用别名seed；不同元数据不等于独立输入。新增重复参数
`--calibration-reference`必须精确覆盖冻结校准报告中所有原始轨迹，逐项校验报告与
夹具SHA、来源、形状及Euler重放，再按实际noise/context tensor相等性判定初始输入
重合。8/12步即使sigma网格不同，共用相同noise/context仍按重合处理。

`reference_was_calibration_input`为三态：明确重合为`true`，所有原输入实际对照后均
不同才为`false`；未提供原轨迹、且元数据不能确认重合时为`null`。矩阵分别列出重合、
已排除和未知索引，完整36项覆盖不能被解释为36项留出验证。采样前后冻结参考/校准
报告及原轨迹摘要，过程中发生变化则不发布成功报告。旧报告保留其原始规则，不能
用旧`false`字段代替这项新验证；必要时另附完整输入复核证据，不改写历史摘要。

`aggregate_quality.py`可在批次中断或拆分后汇总明确指定的完整图像对。输入JSON采用
`schema_version: 1`及`cases`数组，每项只含`index`、`directory`、`adapter`、`conditions`；
三个目录可为绝对路径或相对清单所在目录的路径。`directory`必须包含完整的
`reference`、`candidate`、两份`*-decoded`及`comparison.json`，不会跳过缺失项。

```powershell
.venv/Scripts/python.exe -B tools/anima/aggregate_quality.py `
  --manifest work/anima/completed-pairs.json `
  --calibration work/anima/calibration-turbo11-host-qk-01 `
  --calibration-reference work/anima/sampling-turbo11-cal0-01 `
  --calibration-reference work/anima/sampling-turbo11-cal1-01 `
  --report work/anima/completed-pairs-audit-new.json
```

汇总逐项核对固定seed实际噪声、512/8步/五分区W8A16、真实提示词与Adapter条件来源，
重放Euler/latent变换、核验解码产物并重算差异；同时重新比较全部原校准noise/context。
报告分别保留旧重合字段与重新核验的覆盖率，绑定所有输入及工具摘要，拒绝重复索引、
混合模型配方、错配提示词或过程中变化的输入。报告数值复算容许`1e-12`的归约舍入
差别，不是模型误差或画质通过界限。父批次不完整状态保持原样；完整矩阵、人工语义
审阅、原始执行真实性和设备验收分别陈述，汇总不会自动设置这些通过状态。

定向聚合测试需使用本项目固定CPU Torch环境：
`.venv/Scripts/python.exe -B -m unittest discover -s tools/anima -p test_aggregate_quality.py`。

## 单图数值夹具与执行探针

`export_graph_fixtures.py`从一条已完成FP32轨迹的指定时间步导出第一层五分区输入。
它重新生成图、常量、outer及host权重，与指定AOT制品逐字节匹配后，导出各分区的
原始小端FP32输入、CPU W8A16模拟参考输出及原DLA。只覆盖第一层的一个时间步，
不把这份夹具说成完整28层、所有步数或真实硬件中间结果。

```powershell
.venv/Scripts/python.exe -B tools/anima/export_graph_fixtures.py `
  --turbo work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors `
  --compiled work/anima/dit-turbo11-host-qk-aot-04 `
  --calibration work/anima/calibration-turbo11-host-qk-01 `
  --reference work/anima/quality-turbo11-scene24-recovered-02/reference `
  --calibration-reference work/anima/sampling-turbo11-cal0-01 `
  --calibration-reference work/anima/sampling-turbo11-cal1-01 `
  --step 0 --threads 2 --output work/anima/graph-fixtures-new
```

每个分区的`input-N.bin`顺序对应`graph.json`的`inputs`，`expected.bin`对应唯一输出；
`report.json`绑定输入、源码、所有导出文件与校准重合判定。分区输入沿用顺序CPU模拟
及FP32主机数学，不是上一分区在设备执行后的输出；编译器FP16放宽、整数累加/舍入
误差仍须真实执行对照，不能用CPU参考自动判定设备通过。原始FP32写出测试使用
`test_export_graph_fixtures.py`，覆盖非连续tensor的行优先布局及错误/覆盖拒绝。

`neuron_execute_probe.cpp`是独立诊断可执行文件，复用产品的`neuron_runtime.cpp`，
不编入APK。参数依次为显式adapter绝对路径、DLA、新输出目录、参考FP32文件及
1到3份FP32输入文件；每个tensor至多256 MiB，DLA至多512 MiB。探针拒绝非有限值、
尺寸/填充不匹配和已有输出目录，成功时保存`output.bin`和有界数值误差报告。

```text
neuron_execute_probe ADAPTER DLA NEW_OUTPUT_DIR EXPECTED_FP32 INPUT_FP32...
```

退出0只表示adapter调用完成并记录差异，参考不匹配也不会被自动批准。报告始终标注
`hardware_execution_verified=false`、`application_context_verified=false`、
`numerical_accepted=false`。枚举设备或`compute`成功不证明实际执行单元；恢复与执行
墙钟时间包含封装和驱动工作，不是纯NPU kernel耗时。独立进程与APK的权限、linker
namespace不同，须分别验收。失败可保留新建的空目录，重新运行须使用另一个新目录。

宿主mock构建与14项命令行检查由以下入口执行，Windows可把新输出放在WSL原生
文件系统以避免挂载盘小块编译I/O；不会连接手机或使用真实DLA执行：

```powershell
.venv/Scripts/python.exe -B tools/anima/verify_execute_probe.py `
  --sdk work/anima/sdk-v8-01 --wsl-distribution Ubuntu-26.04 `
  --output '\\wsl.localhost\Ubuntu-26.04\tmp\anima-execute-probe-new'
```

Android版本用`toolchains.json`固定NDK，以`aarch64-linux-android26`、C++17、
`-fno-fast-math -ffp-contract=off -fPIE -pie -static-libstdc++`和
`-Wl,-z,max-page-size=16384`编译探针与运行时两个源码，包含锁定SDK公开头并链接`dl`。
只动态加载指定系统adapter，不链接或分发厂商运行库。交叉编译和16 KiB ELF检查
不代表已安装、已运行或通过目标固件的数值验收。

## 设备阶段耗时的离线汇总

`analyze_worker_timings.py`只读取已导出的应用日志，不连接ADB、操作手机或联网。
输入为既有 `KiyoriLogger` 文件格式的 `I/AnimaTiming:` 行；其他标签不进入输出。
同一配置分别保存冷启动、热运行和连续运行样本，避免把两个模型或8/12步混算。

```powershell
.venv/Scripts/python.exe -B tools/anima/analyze_worker_timings.py `
  --log work/anima/device-turbo8-warm.log `
  --model-id anima-turbo11-mt6991-hostqk-512-r1 `
  --steps 8 --cpu-threads 4 --run-kind warm `
  --report work/anima/device-turbo8-warm-timings.json
```

工具核对固定阶段顺序、整数时长和阶段之和等于worker总时长，拒绝未知、重复、缺失
或乱序阶段。新任务前或文件末尾缺少终态的记录明确列为不完整；失败与取消保留原始
阶段，只有完整发布且未观测到取消标记的样本进入nearest-rank P50/P95。取消可与已经
完成的原子发布竞争；同时出现 `published=true` / `cancelled=true`会保留，不作为正常
性能样本。少量样本仍显示实际数量，不能以一个样本的P95宣称持续性能达标。

配置参数由操作者声明，日志本身不绑定模型、步数或线程，因此输出明确标注
`configuration_verified_from_log=false`、`device_execution_verified=false`及
`performance_accepted=false`。worker时间不含主进程排队/绑定/前台服务启动，去噪阶段
含主机数学、DLA读取/恢复与执行，不能单独解释为NPU kernel时间。内存、温度、固件与
真实APU执行需另行采集并与模型/结果参数绑定；汇总器不替代这些证据。

输入限制32 MiB、1000轮及单阶段24小时，UTF-8严格解码，输出路径必须不存在。
报告仅保留固定阶段/时长/布尔值与输入摘要，不复制其他日志、提示词、地址或私有路径。
