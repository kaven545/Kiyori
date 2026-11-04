# Local Dream 固定运行时

此目录保存 Kiyori“本地图片生成”的第三方运行时来源锁，不保存模型、APK、SDK 或机器配置。
Android 侧运行合同见[本地图片生成](../../docs/doc-src/architecture/anima_local_generation.md)。

## 来源与许可

`source.properties` 固定官方 `xororz/local-dream` 的 `v3.0.0-alpha.6` 发布制品，
源码提交为 `db162df4d9bb6efc6595250423d8df26241f4c27`。构建同时验证长度和 SHA-256。
2026-11-02核对的本地参考仓库 HEAD 为 `770edfca979306471d37cb72e2ff1727534bf5ac`；
构建仍使用上述固定提交，上游后续变化不自动进入构建。

上游源码和发布组件适用 **CC BY-NC 4.0**，包含非商业使用限制；APK 中保留原许可、
QNN 2.51.0.260929 的 LICENSE、NOTICE、QNN_NOTICE、SHA256SUMS 和来源锁。
Kiyori 对该组件的封装不更改上游许可，模型权重还需遵守各自条款。
Solium 的提示词代码与内置双语词库归属见应用的 `assets/local_image/licenses/NOTICE.txt`。
QNN 原始许可独立放在 `assets/local_image/licenses/qnn-2.51.0.260929/`，避免同名归属说明覆盖。
这些归属说明不构成商业分发许可。

## 构建与离线缓存

```powershell
.\gradlew.bat :app:prepareLocalDreamRuntime --no-daemon --console=plain
.\gradlew.bat :buildSrc:test --tests '*PrepareLocalDreamRuntimeTaskTest' --no-daemon --console=plain
```

任务从官方 HTTPS Release 下载固定 APK 到被忽略的 `.cxx/android/app/sources/`。
可预先放入同名官方 APK 用于离线构建，仍需通过完整长度和摘要校验；损坏缓存直接报错，
不静默换版本、换来源或使用另一套引擎。清除已确认损坏的单个缓存后才会重新下载。

仅以下白名单进入生成目录，再由 AGP Variant API 接入 APK：

- `libstable_diffusion_core.so` 与 `libdit_engine.so`：独立子进程输入，不链接到已有 MNNWrapper。
- QNN HTP/System、v68/69/73/75/79/81/85 的运行时、Stub、Skel；DiT v79/v81/v85 DSP Skel。
- 上述第三方许可及来源锁；应用端复制的运行时组件带逐文件 SHA-256。

可在 `build/android/app/generated/localDream/` 检查实际生成目录；路径由应用构建脚本注册。
Arm64 主机 ELF 必须为 AArch64、ELF64 little-endian，PT_LOAD 对齐至少 16 KB。
Hexagon DSP ELF 是另一种架构，不能用 ARM64 检查器判断其兼容性。
最终 APK 还需检查签名、版本、动态依赖、ZIP 对齐及实际字节保留。

## 开发与升级

引擎通过已有 parent-death launcher 启动，只绑定 `127.0.0.1` 随机端口。
启动、推理与退出在同一 worker 线程完成；退出前保持模型 lease。
上游 stdout 含用户描述，因此应用只排空管道，不写日志、不导出原生输出。

九种 Local Dream 格式均通过下述固定源码编译的 `libkiyori_anima_core.so` 执行；
固定发布包继续提供 QNN、DiT 依赖及许可，原 `libstable_diffusion_core.so` 保留为来源制品。
不通过文件存在或请求失败切换执行档。MT6991 Harem 使用自己的 Neuron 执行链。
升级时必须重新研究对应源码、协议、依赖、许可、文件布局和设备矩阵，更新来源锁与行为测试，
再检查实际 APK 和设备。不能仅替换 URL 或宽松接纳未知 SHA。

## Anima 全局原生画布执行档

`native/source-lock.json` 固定同一上游提交及 14 份公开源码归档的大小、摘要和修订，
并记录官方 QAIRT 2.51.0.260929 ZIP 内 280 个构建输入的逐文件摘要。
构建用严格 HTTP Range 读取所需头文件、SampleApp 和许可，不把 2.97 GB SDK 全包加入仓库。
缓存命中仍校验摘要；不接受损坏缓存或未知来源，也不下载模型。

`:app:buildAnimaQnnNative` 由 `buildSrc` 调用仓库 `.venv` Python，按 `toolchains.json`
核验 CMake、Ninja、NDK，并选择固定 Rust 工具链与 `--locked` Cargo 依赖。
若 Ninja 不在 PATH，可显式设置 `KIYORI_NINJA_EXECUTABLE` 指向已安装的合同版本。
源码兼容补丁仅处理固定 SampleApp 补丁、宿主 Windows 编译命令、独立 Rust workspace
及当前 Rust 的指针引用规则；运行算法补丁为 `native/localdream_anima_native.patch`。
当前 profile 为 `kiyori.anima.native_global.v1`：DiT 使用另外编译的整幅目标图，
仅 VAE 重叠解码。旧纯噪声局部 DiT 分块已因重复主体实测失败而停用；历史请求仍可读取。
缓存按来源锁、构建脚本和补丁摘要隔离，未知暂存文件不覆盖。

统一画布的性能策略通过请求冻结后传入独立子进程：`KIYORI_ANIMA_GRAPH_CACHE` 为
`off` / `aux` / `denoise` / `bounded` / `adaptive`。辅助图按组复用，源文件预算384MiB；
有界策略预算 `min(4GiB,(MemAvailable-1GiB)/2)`，固定常驻部分图，其余明确流式执行。
大内存adaptive使用4GiB源文件预算，每个新步骤重新检查未准入的图，满足1GiB加该图二倍文件余量时增加常驻；
已有图不驱逐，解码前释放。旧显式整组去噪策略预算4GiB并保持原准入。
不使用逐层顺序扫描必然抖动的LRU，阶段结束释放。预算不代表真实DSP内存；worker与原生层
分别检查可用内存。加载、执行、释放、HMX注意力、IO检查及命中字节按阶段/采样步聚合为数值诊断，
另记录图文件预算和当前常驻文件字节，不将它们称为真实DSP或进程内存。
不记录用户文本。QNN性能请求使用官方HTP接口，并在释放设备前销毁power配置，不修改系统温控。

DiT的 `KIYORI_DIT_RESIDENT=1` 使用固定ABI已有的
`diffusion=CPU,te=disk,vae=disk` 参数存储策略，计算后端保持HTP。应用侧要求至少6GiB可用内存，
不按标称物理容量禁用选择。通用Anima的DiT选择映射到有界QNN图复用，不使用此CPU存储标志。
常驻只持续当前任务，不跨请求预加载。开关、预算与设备验收边界见正式运行合同。

`verify_tiles.py` 同时以优化模式和 `-fsanitize=address,undefined` 运行
`native/anima_flexible_cache_test.cpp`，检查借用者生命周期、阶段清理、加载/准入失败、缓存字节预算、跨步动态增长和已驻留图保留。
其mock图结果核对不证明QNN数值或手机加速；最终需同权重、画布、seed、步数、线程及相近热状态实测。

```powershell
.\gradlew.bat :app:buildAnimaQnnNative :buildSrc:test --tests '*BuildAnimaQnnNativeTaskTest' --no-daemon --console=plain
.\.venv\Scripts\python.exe -B -m unittest ci.test.test_anima_native_build
.\.venv\Scripts\python.exe -B tools/local_image_generation/native/verify_tiles.py --wsl-distribution Ubuntu-26.04 --output work/anima-tiles-check
```

Linux 数值检查省略 `--wsl-distribution`；输出目录必须全新。检查包括完整目标解码网格的独立预期、
16 通道、接缝覆盖、错误参数、取消，以及 ASan/UBSan。
它不执行 QNN，不证明手机画质或性能。

同一验证入口还编译 `anima_native_mapping_test.cpp`：使用 `/tmp` 下本次唯一创建的稀疏
文件检查超过 3GiB 的只读映射、首尾读取、受限地址空间、句柄/映射释放、链接拒绝及
线程隔离的数值诊断。稀疏文件不写入数GB测试数据；O2 与 ASan/UBSan 分别验证，
ASan 因保留大虚拟地址区不施加该地址空间限制。它不模拟 NPU 驱动成功。

生成目录 `build/android/app/generated/animaQnnNative/` 只向 APK 提供独立 Arm64 ELF、
`assets/local_image/anima_native/source.json` 和公开依赖许可。来源记录绑定实际 ELF SHA-256，
包含固定提交、SDK 版本和 Cargo 包许可，不包含机器路径或 SDK 头文件。
CI 先完成该独立引擎，再执行完整 Android 构建，避免与应用 Kotlin 及其他 native 编译的内存高峰叠加。
独立执行器静态链接合同 NDK 的 C++ 运行库，并附带 `NOTICE`、`NOTICE.toolchain` 及摘要；
APK 审计单独验证其 C++ 符号闭包，不依赖宿主 JNI 或原有共享 C++ 提供缺失符号。
该执行档是 CC BY-NC 4.0 的 Local Dream 派生组件，与原程序一样作为独立子进程运行；
不链接到应用 JNI，不更改模型许可。具体算法、边界和待验证事项见运行合同。

## 全局 QNN 模型制作

`qnn/` 将原始权重导出为完整全局 DiT，不修改既有模型。输入沿用
[`tools/anima/source_lock.json`](../anima/source_lock.json) 的官方 Base v1.0 + Turbo LoRA v0.2，
或显式完整 Turbo v1.1；两种配方不能混用。每个 query 访问整幅图全部 K/V，
分批 query 不减少视野。时间编码、circular patch padding、输出还原沿用独立 FP32 参考；
1080 高度对应 135 行 latent，补齐仅发生在 DiT 内部，不生成 1088 成品再裁剪。

仓库导出器使用项目 `.venv` 与既有固定 Torch；QAIRT 官方转换工具只支持 Python 3.10/3.12，
应另建 SDK 专用环境，不修改项目 `.venv` 或 ComfyUI 的依赖。
本轮 Windows 转换环境为 CPython 3.12.14，实际验证的 Python 包快照见
[`qnn/requirements-sdk.txt`](qnn/requirements-sdk.txt)；该文件仅供隔离的 SDK 环境使用，不安装 QAIRT。
QAIRT 的 NumPy 1.26 ABI 要求 `ml-dtypes` 保持最高兼容稳定版 0.5.4；0.6.0 要求 NumPy 2，
不能混装。ONNX 1.23.2 通过 `qnn/sdk_onnx_converter.py` 显式加载 `onnx.version` 后进入原厂
转换器，不修改 SDK。准备或升级环境后须执行依赖兼容检查及真实转换，并核对输出。
完整 SDK 官方归档为
`v2.51.0.260929.zip`、2971497940 字节、SHA-256
`9b4ca798902f02a2543857f5de4d233830c044d19701b92fc66a12fdc292211f`。
`qnn/prepare_sdk.py` 校验归档后仅解出 Windows 模型工具、头文件与许可等构建输入；
`source-audit.json` 绑定每项实际字节。不将 SDK、缓存、模型权重或编译产物提交进仓库/APK。

```powershell
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/prepare_sdk.py --archive <官方完整SDK.zip> --output work/qnn-sdk
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_global_block.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --width 1920 --height 1080 --query-chunk 128 --template --output work/qnn-block-template
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/verify_outer.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --output work/qnn-outer-validation.json
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_global_dit.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --template work/qnn-block-template --part 1 --segment 0 --output work/qnn-part1-g00-onnx
```

分别导出 part 1 / 2，覆盖 0–13 / 14–27 层。实际交付采用每半段七个双层图，
传入 `--segment 0` 至 `--segment 6`；单个 14 层图在本机 HTP 调度实测发生 `bad allocation`，
不把已生成 ONNX 或 DLL 当作成功的 HTP 模型。按层分区仍保留每层的全部画布 K/V。
模板逐项验证源配方、摘要和全部 20 项 block 权重，
完整 ONNX 使用外部权重存储绕开 protobuf 单文件边界。不得把单 block 当作完整模型。
仓库脚本在 SDK 专用 Python 中经 [`sdk_onnx_converter.py`](qnn/sdk_onnx_converter.py)
调用原样的官方 `qnn-onnx-converter`。入口预加载 ONNX 1.23 的 `onnx.version`，
兼容转换器对版本模块的访问；QAIRT 自带依赖仍要求 NumPy 1.x。导出命令显式使用 `--float_bitwidth 16 --preserve_io`；
FP32 IO 与内部 FP16 分别记录，未做隐式量化或后端替换。实际 QNN/FP32 画质差异仍需验收。

全局导出的数值合同为 `fp16_scaled_residual_128_stable_norm_v1`：hidden保存原残差/128，
所有桥接图使用同一单位；分支gate在乘法前换算单位，最终层恢复匹配的归一化epsilon。
Q/K与残差归一化以每行幅值缩放后再平方，避免大数平方溢出；零行epsilon保持有效。
旧未缩放FP16图会因Anima大残差产生非有限值，不能通过更新执行器修复。
模板、导出报告及打包器校验精度合同和数学源码摘要，不将旧模板或半段混入新包。
`verify_fp16.py`使用真实权重和既有host context对比独立FP32、旧FP16与修正FP16的全部28层；
它属于宿主数值验证，不执行QNN，不等同于HTP精度或画质验收。
该对照使用宿主融合SDPA；`verify_explicit_fp16.py`另按导出器实际128-query公式重放，
默认明确使用FP32 BMM累加、随后FP16舍入，Q/K、矩阵乘法输出及softmax仍为FP16，
检查QK预缩放和半精度输出范围，不允许以FP32矩阵输出掩盖溢出。
`--native-half-bmm`保留原生CPU half BMM路径；本机该路径耗时高昂，不能把未完成回放记为通过。
报告记录累加规则与调用次数，不将此宿主优化视为HTP累加器模拟或位级一致性证明。
两者均需结合编译后目标手机的逐图有限值事件与完整出图验收。

`qnn/compile_windows.py` 校验 SDK 来源，使用 `toolchains.json` 的 CMake、Ninja、NDK Clang 和
MSVC SDK，显式为 x64 宿主编译；不依赖缺失的 ClangCL VS 工具集。
仅相同字节的只读常量可以共用存储，通过链接符号别名减少重复 RoPE 等常量，
不修改 SDK 生成的图结构、tensor 名称、维度或数值。小对象的 `.drectve` 承载别名，
避免 Windows 命令行长度与嵌套 response file 限制。
先实际 `LoadLibrary` 验证宿主库，再离线编译 SM8850（soc_id 87）、HTP v81。
`--resume-link` 仅允许重新核对同一输出中的原始数据、对象覆盖和生成源码后重新链接，
保留每次日志；未知来源或改变的原始文件明确失败。

```powershell
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/compile_windows.py --sdk work/qnn-sdk --model <转换器输出的unet_part1.cpp> --visual-studio <合同VS目录> --output work/qnn-part1-htp
.\.venv\Scripts\python.exe -B -m unittest discover -s tools/local_image_generation/qnn -p 'test_*.py' -v
```

输出报告绑定源 C++/权重、SDK、工具链、常量别名、实际 context 和各阶段日志摘要；
离线 HTP 编译始终记录 `device_executed=false`。模型包另需匹配的文本组件、VAE、
分词器和 `anima-global.json` 清单，清单逐项绑定七个必需组件的 SHA-256 及编译尺寸。
应用导入继续使用原 ModelStore 事务，不覆盖原 1024 模型。

`qnn/build_graphs.py` 按序完成双层图的导出、SDK 转换与 `--host-only` 宿主构建，
逐图记录实际输入、输出和日志摘要。`--start-index/--stop-index` 明确限定 14 图中的非空区间，
每个输出图目录必须全新；区间报告不表示完整模型。转换只使用显式指定的 SDK Python。
`qnn/compile_context.py` 接受每半段七个宿主目录，以官方多图 context 入口编译，
通过 `qnn-context-binary-utility` 读取真实元数据，核对 SM8850/v81、图名、FP32 IO 与全部桥接形状。
1080 的 latent 高为 135，不能用一个固定 1024 图或单 block 冒充。

`qnn/package_model.py` 继续核对十四图的层覆盖、来源配方、转换与宿主证明，
再组合两份 context 与固定原始包的五项文本/VAE/分词组件。
包内保留 Base、Turbo LoRA 各自原始许可、模型卡及 NVIDIA 许可；ZIP 内容重新逐项读回计算 SHA-256。
输出为独立导入 ZIP，包含 `anima-global.json`、来源及实际 context 元数据。
实验包始终标注手机执行、画质和性能 `verification_pending`，不将宿主 CUDA 参考图作为 QNN 验收。
所有模型 ZIP 仅在本地输出，不随源码提交或打包进 APK。
当前分段批量制作与打包器限定 Base v1.0 + Turbo LoRA v0.2；完整 Turbo v1.1
可由单 block / DiT 导出器显式研究，不能贴用 Base 配方的来源或包名。

以下流程从全部十四图的新目录制作完整包。`--start-index/--stop-index` 不用于这一完整流程，
图证明必须齐全。`--licenses` 与 `--lora-licenses` 对应固定原始许可证/模型卡目录，
其文件摘要沿用 [Anima 模型包许可合同](../anima/README.md#完整模型包与-android-接线)。
在 RAM 较小的宿主上顺序编译两个 context，避免同时产生高峰；不降低模型精度。

```powershell
uv venv --python 3.12.14 work/qnn-sdk-venv
uv pip sync --python work/qnn-sdk-venv/Scripts/python.exe tools/local_image_generation/qnn/requirements-sdk.txt
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/build_graphs.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --template work/qnn-block-template --sdk work/qnn-sdk --sdk-python work/qnn-sdk-venv/Scripts/python.exe --visual-studio <合同VS目录> --output work/qnn-graphs
$firstHalfGraphs = 0..6 | ForEach-Object { "work/qnn-graphs/part1-g{0:D2}/host" -f $_ }
$secondHalfGraphs = 0..6 | ForEach-Object { "work/qnn-graphs/part2-g{0:D2}/host" -f $_ }
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/compile_context.py --sdk work/qnn-sdk --part 1 --width 1920 --height 1080 --graphs $firstHalfGraphs --output work/qnn-part1-context
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/compile_context.py --sdk work/qnn-sdk --part 2 --width 1920 --height 1080 --graphs $secondHalfGraphs --output work/qnn-part2-context
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/package_model.py --part1 work/qnn-part1-context --part2 work/qnn-part2-context --graphs work/qnn-graphs --components <固定原包的五项组件目录> --licenses <Base许可目录> --lora-licenses <LoRA许可目录> --output work/qnn-native-model
```

历史固定2048方图配方使用相应2048模板及 `--query-chunk 512`，两份context显式传入2048宽高。
该旧队列已停止，不用于新统一多比例路线；不能只修改包清单宽高，模板、十四图和真实context IO均须匹配。
原生输出尺寸、完整 HTP 编译、真实设备出图、构图、性能与峰值内存是不同验收层级。

### 统一多比例研究与单图探针

新路线见[正式设计](../../docs/doc-src/architecture/anima_qnn_flexible_canvas.md)，尚未接入生产模型与Android请求。
`flexible_block.py`和`vae_spatial_reference.py`为宿主数学参考，会创建完整特征，不是手机缓冲调度实现。
`verify_flexible_block.py`核对真实权重的小画布与选定层half；`export_token_probe.py`仅导出512-token QKV，
`export_token_post_probe.py`导出同批次的self输出投影、cross和MLP，文本K/V与调制作为输入，
对照独立FP32公式及三组幅值的half有限值。这些入口不能代替完整模型。
以下输出目录均须不存在，真实源权重仍按锁定摘要核验。

```powershell
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/verify_flexible_block.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --fixture <独立文本context的trajectory.pt> --output work/flexible-reference
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_token_probe.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --output work/token-qkv-probe
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_token_post_probe.py --base <固定Base.safetensors> --lora <固定Turbo-LoRA.safetensors> --output work/token-post-probe
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_attention_probe.py --capacity 16384 --query-tile 64 --output work/attention-probe
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/export_attention_probe.py --capacity 4096 --query-tile 64 --vae --partial --output work/vae-attention-probe
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/compile_attention_probe.py --probe work/attention-probe --sdk work/qnn-sdk --sdk-python work/qnn-sdk-venv/Scripts/python.exe --visual-studio <合同VS目录> --output work/attention-htp-probe --htp-timeout-seconds 600
```

注意力导出使用独立ONNX CPU参考执行核对掩码和尾块；离线编译报告另行核对真实IO与spill/fill，
两者均记录`device_executed=false`。`--kv-half`是独立传输实验，不能自动改变生产IO合同。
`--partial`输出单个key块的最大值、归一化和与均值，需要全局FP32在线合并，不能单独作为整个VAE注意力。
归一化和通过Softmax峰值倒数计算；真机证明原Exp处理被掩码负无穷的路径会给出错误统计，不能恢复该旧式。
`--flat-heads`显式输出rank3 IO，把固定batch=1合入head轴，研究转换器插入的score布局转换；
张量字节顺序不变，但真实图签名不同，不自动改变生产接口或设备探针打包器的rank4合同。
资源探针要求至少22GiB空闲（2GiB制作配额加20GiB保护），HTP准备缺省600秒截止；超时保留失败与日志，
不改参数重试或写成功报告。底层`compile_windows.py`的可选截止时间缺省关闭，保持既有完整制作行为。

`device_attention_probe.py prepare`为固定SDK与已核验的DiT FP32、VAE partial单图准备6例合成测试，
不调用ADB。`verify`只核验指定结果目录的完成记录、实际输出长度、有限值和数值；真实设备身份与执行过程需另外关联。
宿主fixture测试不证明设备执行。准备包包含官方SDK运行库，保留本地、不提交Git，传输或执行前核实设备授权。

```powershell
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/device_attention_probe.py prepare --dit <DiT离线资源目录> --vae <VAEpartial离线资源目录> --sdk-archive <固定QAIRT归档> --ndk <合同NDK目录> --output work/device-attention-probe
.\.venv\Scripts\python.exe -B tools/local_image_generation/qnn/device_attention_probe.py verify --manifest work/device-attention-probe/manifest.json --results <手机拉取的results目录> --output work/device-attention-result.json
```

包内`run.sh`仅接受`/data/local/tmp/kiyori-anima-probe-*`工作目录，使用官方`qnn-net-run`载入两个context。
不安装APK、不读取业务数据、不改温控、不自动删除远端文件；单图RAW IO通过仍不等于完整模型的峰值、速度或画质通过。
2026-10-31原`device-probe-02`中的VAE归一化统计已被真机判错，不能沿用其旧context作为通过版本；
修正context摘要、成功复测和速度限制见专项进度。即使当前工具重新制作了探针，也须重新核对其现场身份与输出。

完整 ZIP 可以使用生产 `LocalImageModelStore` 做显式宿主导入验收。以下入口只为本次
测试加入 `qnn/verification`，不改变普通构建或 CI；报告路径必须不存在，归档摘要必须来自
实际制品。它核对完整归档、事务导入、持久身份、逐文件 lease 摘要、12/14 步原生请求及删除，
并清理本次隔离目录。测试需要容纳一份解包数据的额外空间，不执行 QNN 或手机出图。

```powershell
.\gradlew.bat --init-script tools/local_image_generation/qnn/verify_import.init.gradle '-Dkiyori.nativeModelArchive=<完整ZIP绝对路径>' '-Dkiyori.nativeModelImportReport=<新报告绝对路径>' '-Dkiyori.nativeModelSha256=<实际ZIP的SHA-256>' :app:testDebugUnitTest --tests '*AnimaNativeArtifactImportTest' --no-daemon --console=plain
```
