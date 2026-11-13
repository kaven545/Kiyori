---
status: verification_pending
---

# Anima 原生 2048 模型制作

## 目标与边界

2026-11-13 用户要求重新制作兼容当前图片生成的 2048 模型，吸收旧实现经验，稳定、高效出图。
本轮制作可重复、带摘要与来源的完整离线模型包，继续由 Nightmare 唯一模型 owner 导入和执行。
不训练新的基础权重，不恢复旧执行器，不改应用身份，不提交推送，不连接或操作手机。
用户本轮确认目标为 HONOR BRT-AN00 / SM8850（骁龙 8 Elite Gen 5）/ **16GB 物理内存 + 512GB 存储**，
同时要求文生图和图生图，手机安装与实测由用户手动执行。此前 12GB 仅为旧设备记录，不用于本轮验收。

基线为 `main` / `dc889b4ceb7ddfa90b44586e567f2b61097827b2`，工作树初始干净。
模型产物、下载和日志位于 `work/nightmare-anima-2048/`，不进入 Git。

## 方案与选择理由

| 候选 | 正确性与兼容性 | 成本与失败方式 | 决策 |
| --- | --- | --- | --- |
| 重做旧 flexible 172 图包 | 新工作台没有此执行档，仍需新增执行器及生命周期 | 多次小图调度、自定义 HMX/FastRPC、固定芯片图 ABI，集成和验证成本高 | 不采用 |
| 固定 2048 QNN 大图 | 当前普通 Anima QNN 强制 1024，改文件名不能改变图形状 | 2048 编译、上下文、内存和后端改造风险，不能直接导入执行 | 不采用 |
| 官方 Turbo 1.1 → 工作台原版 Q8_0 GGUF | 复用 `AnimaGguf`、`SafetensorsGguf` 与 `CustomModels.import`；动态画布 | 量化和 2048 质量仍需实测，但无新增设备会话或第二模型 owner | 采用 |

这不是把旧 Base v1.0 + Turbo LoRA v0.2 的结果换名；本包采用完整官方 Turbo 1.1，DiT 为 Q8_0，
敏感张量按原版规则保留 F32。与旧包的质量、速度比较必须披露权重、量化、运行时和步数差异。
不使用 Q4、不减少基准步数、不以 1024 放大或主体分块冒充原生 2048。

作者模型卡推荐尺寸为 512²–1536²；工作台 `DIT_MAX=2048` 只是执行上限，不能证明训练外分辨率的画质。
2048 质量验收检查重复主体、结构、细节、文字和色彩，失败时记录限制，不将较低尺寸算作通过。

## 包与运行合同

- 包含 `ANIMADIT`、`custom-dit`、`dit.gguf`、`llm.gguf`、`vae.safetensors`、`tokenizer.json`、
  `config.json`、组件摘要、原始许可与来源说明；无旧 `ANIMA` marker 或 `anima-flexible.json`。
- 输入来源由 `tools/nightmare_mobile/anima-model-inputs.json` 锁定提交、字节和 SHA-256。
  本地原始权重同样完整校验，下载不使用浮动 main；摘要不符明确停止。
- 使用原版 Kotlin 转换器，保持 32 字节对齐、GGUF 元数据、敏感张量规则和确定性量化。
  Python 只准备输入、调用宿主 JVM 生产流程和复核产物，不再实现一套量化算法。
- ZIP 使用根目录唯一文件名和 STORE，减少手机导入解压计算；完整组件就地导入，不依赖复制其他模型组件。
- 新独立 ID 为 `kiyori-anima-turbo11-q8-2048`。默认 10 步、CFG 1、Euler，不将 4 步样本当作质量基准。
  模型默认初始尺寸沿用工作台；2048 在采样节点显式设置，包名不会强制 UI 选择尺寸。
- 当前 `ANIMA_DIT` 使用原版 `krea2` 启动类型和自身组件；`Fused.kt:runDit` 把底图与 denoise
  送入 `host.generate`，`ANIMA_DIT_INPAINT` 复用蒙版重绘路径。启动类型的旧“no edit”注释不代表
  当前采样节点没有图生图。包外提供由原版工作流构造、retarget、序列化和解析器验证的 2048 文生图与图生图 JSON。
  图生图从图片节点选底图，初始 denoise 0.65；图生图和蒙版效果仍需实际设备验收。
- 当前 16GB 目标满足已有 `NM_KEEP_RUNNERS` 常驻门槛，约多持有 3GB；原版开销说明不是 HONOR 2048 实测。
  保持原有策略，验收比较冷/暖与系统剩余内存，不能为提速随意扩大预算。
- Spectrum 近似步预测保持关闭作为基准；可选近似加速的质量/速度须另列，不能等同完整计算。

## 实施与回滚

1. 锁定输入并检查磁盘余量，复用已完整校验的原始权重；逐文件下载、校验、原子发布。
2. 从原版生产转换器制作 DiT，核对大小、685 张量、类型规则和完整文件范围。
3. 打包完整模型，用当前 `CustomModels.import` 真实提取、重扫、核验分类、组件摘要与默认参数，输出独立报告。
4. 验证 ZIP 所有条目与清单，运行必要定向测试、文档检查与标准 Debug 构建。
5. 由用户在目标手机导入并执行以下矩阵；所有现场项单独保持 `verification_pending`。

风险主要是 2048 活动内存、设备驱动和训练分辨率外的构图质量。模型与应用没有静默切换、尺寸降级或重试。
本次工具与文档可按精确差异撤回；模型使用独立包和 ID，不覆盖旧模型、作品或已有下载。
制作失败仅保留明确标识的中间产物和错误；已校验输入可复用，不自动删除历史证据。

## 验收矩阵

| 层级 | 通过信号 | 当前状态 |
| --- | --- | --- |
| 输入与转换 | 固定 SHA-256、完整原版转换、685 张量、准确输出字节 | completed（宿主） |
| 生产导入 | 真 ZIP 经原版 importer，ANIMA_DIT、own parts、缺失项为空、逐组件 SHA 一致 | completed（宿主） |
| 工作流与请求 | 原版序列化/解析器、完整 2048 文生图及底图/denoise 请求、16GB 既有缓存策略 | completed（JVM，host 为模拟） |
| 宿主工程 | 定向回归、文档、标准 Debug APK 实物 | completed（宿主） |
| 冷启动 | 2048×2048 / 10 步 / CFG 1，合法 PNG、IHDR 与终态一致 | verification_pending |
| 重复与恢复 | 连续 5 张 2048、取消后重跑、前后台、冷暖各分阶段耗时和最低剩余内存 | verification_pending |
| 比例与质量 | 2048×1536、1536×2048、2048 方图，至少人物/多人/场景/细节四类固定提示词与种子 | verification_pending |
| 图片输入 | 2048 底图重绘、denoise 0.3/0.65/0.9、蒙版区域、取消后重复，核对实际输入与输出尺寸 | verification_pending |
| 效率 | 同一新包、精度、步数、种子、画布和后端，冷/暖/热运行分别记录 | verification_pending |

## 权威来源

- [Anima 作者模型卡](https://huggingface.co/circlestone-labs/Anima/blob/6e0b2da2112573380abfb6a1435a60a994b254f2/README.md)
- [Nightmare 固定导入器](https://github.com/AbrahamPaulJ/nightmare-mobile/blob/8e6f9a7d42a6cd32bf86a73f7d3293f54cc244f3/app/src/main/java/com/abrah/nightmare/CustomModels.kt)
- [原版转换规则](https://github.com/AbrahamPaulJ/nightmare-mobile/blob/8e6f9a7d42a6cd32bf86a73f7d3293f54cc244f3/app/src/main/java/com/abrah/nightmare/AnimaGguf.kt)
- [旧统一画布合同](../../doc-src/architecture/anima_qnn_flexible_canvas.md)

## 本轮证据

2026-11-13 后续用户反馈：Q8 包“正常生图，速度也很快”，并补充尺寸、步数、约计耗时与图生图结果。
该反馈及其与新模型的对照条件统一记录于[独立 BF16 专项](06_anima_bf16_2048.md)，
不替代前述完整设备验收；Q8 包与本节制作时的宿主报告保留。

2026-11-13：最终候选位于 `work/nightmare-anima-2048/r2/`，含完整模型 ZIP、两个工作流、
输入/转换/生产导入/逐组件/量化报告。`r1` 为包含旧能力说明的中间候选，不作为交付。

- 模型包：`kiyori-anima-turbo11-q8-2048.zip`，3,177,049,789 字节，SHA-256
  `b37988e62700edbadc16e48274a56e4ac035072eb1395ba1a0c611a26cab4091`，14 个根目录条目。
- DiT：2,276,712,576 字节，SHA-256 `fe13cccb8d4eb4cf40a12c0e95a1f484ef99c17ad238e917cd4f6bd921c17a34`；
  两次独立生产转换结果字节一致。真实 ZIP 经当前 `CustomModels.import` 提取并逐组件回读，
  `ANIMA_DIT` / `krea2` / `ownDitParts=true` / `missing=[]`，默认 10 步、CFG 1、Euler。
- 独立数值审计覆盖全部 685 张量、2,091,068,928 系数；F32 保留值逐位一致，Q8 全部满足
  半量化步长及 FP16 scale 舍入误差界。整体相对 RMS 为 `0.0054795093789917525`；
  这是权重误差，不能解释为图片画质损失比例。
- 实际完整模型生产测试 2 项通过。后续定向 JVM 检查 20 项，19 通过、1 跳过、0 失败/错误；
  跳过项为未提供本轮范围外的 Anima 2.9B 权重。包含两条原版工作流回读、原生图像处理下的
  2048 文生图/图生图 host 请求和 16GB 缓存策略；模拟回复不代表真实推理。
- Python 5 项错误路径与完整画布约束检查通过；新测试被已有 CI 的 `test_*.py` discover 覆盖，
  JVM 测试被 `:nightmare:testDebugUnitTest` 覆盖，不新增 CI 执行器。
- `integration.py audit` 核验固定来源 1010 文件通过；正式开发准备 PASS；文档检查 607 文件、0 问题，
  目录更新仅新增本分项导航，TODO 一级目录无变化。
- 标准 `:app:assembleDebug --no-daemon --console=plain` 成功（2m16s）；本轮未改产品运行时代码，
  实际 APK 为 693,430,050 字节，SHA-256 `33122dadd813485107bc8bd2e871d66077dafa5597f3d5e9b33ec9928a4b7d40`。
  `audit_apk.py` 通过：宿主身份、16 个原版类定义、5 个隔离组件、13 个原生输入、17 个重链接 JNI 导出、
  ELF 16KiB 与 C++ 闭包核验；`deviceVerified=false`。
- 构建保留既有配置期依赖解析和 Gradle 10 弃用提示；新增请求测试存在一条冗余转换编译提示，
  不影响通过结果，不在本轮扩大构建/格式重构。未运行 Release、Lint、全仓测试、新鲜克隆或设备操作；
  本轮未形成候选提交，新鲜克隆检查不能验收未提交工作区。

保留 ZIP 文件名导入，使导入 ID 与随附工作流一致；若用户更改导入 ID，在工作流采样节点重新选模型。
本轮没有连接或操作手机，没有手机出图、速度、最低可用内存或质量证据。

工作流默认种子 0，每次生成新种子，避免连续生成验收只命中节点缓存。固定种子做质量对照时，
另确认日志确实执行去噪，不把缓存回显当作暖启动提速。

## 制作与复核命令

以下制作命令是本轮已运行入口。再次制作应换用新的输出目录，工具拒绝覆盖已有模型包。
下载采用固定公开来源，不上传权重、代码或诊断；普通 JVM 回归未设置 job 时不会制作多 GB 产物。

```powershell
.\.venv\Scripts\python.exe -B tools/nightmare_mobile/package_anima.py build --source work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors --output work/nightmare-anima-2048/r2
.\.venv\Scripts\python.exe -B tools/nightmare_mobile/package_anima.py verify work/nightmare-anima-2048/r2/kiyori-anima-turbo11-q8-2048.zip
.\.venv\Scripts\python.exe -B tools/nightmare_mobile/package_anima.py audit --source work/anima/models/turbo-v1.1/split_files/diffusion_models/anima-turbo-v1.1.safetensors --converted work/nightmare-anima-2048/r2/model/dit.gguf
.\.venv\Scripts\python.exe -B -m unittest discover -s tools/nightmare_mobile -p test_package_anima.py -v
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

制作入口只选择模型生产测试，排除不相关的全屏 UI finalizer；本轮实际生产与定向回归时，原全屏
finalizer 也有通过证据。排除不改变手机运行时，不以跳过测试掩盖已知失败。
