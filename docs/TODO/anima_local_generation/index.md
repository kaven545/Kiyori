# Anima本地生图专项

## 2026-10-26 Harem完整原生请求链计划

起点`main@9dc5c1c00f257df275189eed1daf3e79ee640997`已通过候选检查并推送，工作区干净。
本阶段把已验证组件接成一次完整原生请求，不新增安装/任务状态owner，不操作手机。

1. 原生有界读取九份NPUG stub，验证完整元数据结构、拓扑及IO身份，从真实IO读取量化尺度；
   四图桥接、共享条件/RoPE尺度须一致，AMOD逐输入结构与五画布VAE尺寸明确，不猜测或复制尺度。
2. 请求资产仅读取已核验SHA且持有lease的私有目录；固定路径/尺寸、拒绝链接，DLA显式只读映射，
   原始ATXW、8/12步AMOD、五组RoPE由同一目录提供，ctx.bin不替代用户提示词编码。
3. 原始Qwen→Adapter→四图采样→NPU VAE串行连接，报告既有阶段；文本与四图资源先释放再解码，
   取消不返回RGB，异常原样传播。默认画布设计为896×1152，实际7:9；仅开放五份真实编译桶。
4. 独立Python解析与原生元数据逐项比较，O2/ASan/UBSan覆盖坏元数据、资产、请求及生命周期；
   完整真实文本和AMOD/RoPE配合明确标记的mock图验证全链绑定、阶段、取消和释放，不当作NPU画质。
5. 同步正式合同，完成Debug构建审计和候选/远端核验后提交；Android目录下载、JNI/worker及UI
   接线随后按同一模型store边界推进，2K/4K细节生成和60秒性能目标继续保留待验证。

回滚至本阶段起点；不更改既有512模型与作品格式，不用自动降级或伪造模型包提前开放入口。

`harem-native-metadata-20261026-02/report.json`：九份真实stub的原生IO与独立Python逐字节一致，
O2/ASan/UBSan各16项有效、75项拒绝。首次验证误传SDK子目录在来源核验时失败，未进入编译；
最终使用固定SDK根目录，不更改来源要求。
`harem-full-pipeline-20261026-01/report.json`：每种构建完成五画布×8/12步的10条完整真实文本链；
context对独立参考最多1个INT16刻度，其余patch/Euler/VAE输入/RGB边界逐字节一致。
逐次核验真实AMOD/RoPE、桥接原字节及零辅助输入；每请求5次恢复/释放，DiT在VAE前全部释放。
每种构建另有41项请求/资产拒绝、13个取消位置、3个观察者异常和2个图失败位置，均不发布输出，
恢复调用者executor；54项生产者、469项产物及固定MNN/原始权重身份在结束时核对。
这是实际CPU文本加明确mock图的接线验证，不是NPU模型数学、画质或性能验收。
`harem-full-runtime-20261026-01/report.json`回归原FP32、字节接口、原后端及Harem ABI和sanitizer通过。
Debug构建`harem-full-assemble-20261026-01.log`成功（1m9s，240任务/25执行），
APK 607446340字节，SHA-256 `dc718796e31b20e6aee1355e11874c10afb32cc56ce7b8f36c5989c5f7a545a2`；
`harem-full-apk-audit-20261026-01.json`通过签名、JNI、worker及71库对齐，`deviceVerified=false`。
文档589/0、正式准备PASS。候选与远端ref在阶段交接记录核对。
本轮只读刷新ModelScope公开文件API，27份固定来源的尺寸/SHA均未变化；目录仍缺tokenizer，
README为通用模板，仅声明Apache元数据，不能据此替代Anima上游权重许可或推断Turbo叠加方案。
Android下载、JNI/worker与模型选择尚待接入；当前用户入口仍为512，不能将原生组件编译当作手机1MP已可用。

## 2026-10-26 Harem DLA只读映射计划

起点`main@a5ebb2343a577b50ef576674b7db52a79c6b750f`已推送，原始ATXW完整CPU文本链已验证。
四张DiT DLA总计1795195773字节，当前字节后端以vector保留至句柄释放，形成额外堆驻留。
本阶段增加受限只读编译源所有权，复用现有ByteGraph与四图/VAE后端，保留vector调用兼容。

1. 为只读源提供vector及文件映射两种显式构造；映射精确长度、regular、最终路径不为链接，
   只读且不复制权重，映射/fd至少覆盖compilation/model的整个生命周期。
2. 保留模型store的完整SHA、父目录和lease责任；映射前后/执行边界检测文件身份变化，
   不声称可抵抗root并发改写。错误原样上报、实例中止，不切换装载模式或执行设备。
3. 四图与VAE loader显式选择映射，限额仍统计源逻辑字节；虚拟映射长度不是进程驻留峰值，
   vendor额外内存与真实速度保留设备待验收。
4. 用O2与ASan/UBSan验证vector兼容、映射内容/来源、引用与fd生命周期、取消/异常、
   截断/替换/链接/FIFO和字节ABI；回归原FP32与Harem后端、VAE边界。
5. Android Debug构建审计、文档及候选提交检查后精确推送；不操作手机，不上传模型。

回滚为本阶段起点提交，不更改既有安装/作品/模型身份；完整Harem安装和worker接线仍在后续阶段。

最终来源验证：`harem-mapped-source-20261026-02/report.json`的O2和ASan/UBSan各通过
7项有效路径、30项拒绝及3项取消；真实首张DLA九个64KiB窗口逐字节一致，验证只读映射与fd/句柄寿命。
`harem-mapped-runtime-20261026-03/report.json`通过原FP32 4/36、字节接口3/30、
原后端8/22及Harem后端1/35项有效/拒绝路径；Harem后端及mock的ASan/UBSan通过。
`harem-mapped-vae-20261026-02/report.json`对五画布的O2和sanitizer各完成3项有效、
42项拒绝和3项取消，仿射、输入及RGB字节与独立参考一致。上述均不是真实NPU数学或性能实测。
最终Debug构建`harem-mapped-assemble-20261026-02.log`成功（2m18s，240任务/20执行），
APK 607446340字节，SHA-256 `64ec2af52b5c9f37ab7655e20361057ce88bd140259134b6b985e2150aca4c50`。
`harem-mapped-apk-audit-20261026-02.json`通过签名、JNI、隔离worker及71库对齐合同，
`deviceVerified=false`；589文档0问题、正式准备PASS。候选及远端ref在阶段记录核对。

## 2026-10-26 原始ATXW完整文本网络

起点`main@4d5d1bceaa466053b42a23c962d478105d6662d5`已推送，原始权重读取已独立验证。
本阶段复用已有MNN表达式CPU API，逐层直接消费ATXW FP16，避免要求上传电脑转换产物。
固定Qwen28层、GQA相邻头映射、split-half RoPE、RMSNorm/SiLU及Adapter6层/最终投影，
使用erf精确GELU；每层释放图和权重并回收executor缓存后再报告进度。
执行器为请求私有CPU/Precision_High/Memory_Low作用域，不修改调用者或全局配置。
与冻结完整Harem文本参考比较Qwen、Adapter及256-token context，覆盖取消、观察者异常与输入边界；
只有数值和构建通过后才提交。该阶段仍不接管模型安装/worker，不操作手机。

`work/anima/harem-raw-text-20261026-03/report.json`已完成固定原始ATXW与MNN来源核验。
O2及ASan/UBSan各4组完整真实权重链：两组冻结提示词、1/1 token及512/256 token；
Qwen最大相对误差`3.431844e-6`、context最大相对误差`5.945366e-6`，padding精确为零。
每种构建另有20种非法请求、6取消位置及2观察者异常，均恢复调用者且不发布部分结果；
20个生产者与84个产物身份在结束时核验。固定MNN关闭RTTI，首轮sanitizer链接因缺typeinfo失败；
最终验证匹配`-fno-rtti`，保留ASan/其它UBSan，跨上游库vptr检查不可用，不放宽数值阈值。
Android Debug构建`harem-raw-text-assemble-20261026-01.log`成功（2m40s，240任务/25执行）；
APK 607446340字节，SHA-256 `db57f6a931343f22e98e22e159847882f2175f6e352a787a82f1bce63d5b2f86`。
`harem-raw-text-apk-audit-20261026-01.json`通过签名、JNI、worker与71库16KiB对齐合同，
`deviceVerified=false`；589文档0问题、正式准备PASS。候选/远端ref在阶段交接记录核对。
下一步连接原始文件装载、四图与VAE的请求生命周期，以及Android目录安装/worker；
当前手机入口仍为既有512模型，不把本阶段CPU数学对照当作1MP手机执行或60秒性能验收。

## 2026-10-26 原始ATXW手机文本执行计划

起点 `main@649720aac9ae128bc1d67adf02842f76babcdf48`，已推送且工作区干净。
用户要求使用现成ModelScope目录一键下载；该目录的ATXW不能直接作为MNN模型文件加载，
此前电脑转换的35张文本图不解决原始目录在手机上的安装缺口。本阶段不操作手机或上传转换模型。

1. 先验证项目现有固定MNN的表达式CPU API、独立执行作用域及调用者恢复，避免增加第二个推理库。
   `harem-expr-probe-20261026-01`已用固定静态库完成FP32矩阵计算与作用域恢复；仅是能力探针。
2. 实现固定Harem ATXW v1原生有界读取：428项名称/形状、偏移、重叠、对齐与尺寸检查；
   FP16使用既有位转换，embedding按有限token行读取，不将整份1.46GB权重展开驻留。
   原始文件身份仍由模型lease owner核验，原生读取检测文件替换/变化，不接管安装状态。
3. 用完整真实ATXW和独立Python参考逐值对照；坏头、错名、越界、重复、重叠、非有限权重、
   截断/替换、错误embedding行及生命周期用O2与ASan/UBSan覆盖，保留来源哈希。
4. 使用固定MNN表达式逐层构建Qwen/Adapter CPU计算，精度/后端/作用域明确；
   与已有独立Harem文本参考完整链对照后，才进入模型安装及worker接线。
5. 每个可审查增量同步文档、执行适当检查与Debug APK构建审计，精确提交推送。
   容器读取或表达式探针不作为完整文本、Android/NPU执行或1MP出图验收。

回滚为起点提交，既有512模型、作品与UI可用状态不变；不提前开放未连接的高分辨率入口。

本阶段读取增量：`HaremTextWeights`已进入Android构建源列表，普通权重逐项读取、embedding按需读取，
固定头/形状/偏移边界，检测文件替换和变化，不接管完整SHA或安装lease。
`work/anima/harem-atxw-reader-20261026-02/report.json`使用完整真实ATXW核验来源SHA；
O2及ASan/UBSan各完成426项非embedding数值指纹对照、11项输出逐字节对照和60种拒绝路径。
读取结果不构成完整文本执行或手机出图；原始ATXW表达式网络、安装和worker仍待开发。
最终源码Debug构建`harem-atxw-reader-assemble-20261026-02.log`成功（2m7s，240任务/25执行）；
APK 607446340字节，SHA-256 `0b7c6318ed284637e4afc14c759920b4b4e065fdcf1e72580a06313bad47e378`。
`harem-atxw-reader-apk-audit-20261026-02.json`确认0.1.0/1、arm64、71库16KiB对齐、签名/JNI/隔离worker合同；
`deviceVerified=false`。589文档0问题、正式准备PASS。候选提交检查与远端ref在阶段交接记录核对。

## 2026-10-26 Harem NPU VAE五画布解码组件

起点 `main@95358b7e3b56c78e596655b533017f70e1955786`，已推送且工作区干净，延续授权边界。
先实现五画布的请求局部NPU VAE组件，再连接可安装模型和worker；不操作手机或上传模型。

1. 解码入口只接受扩散域NCHW latent，复用唯一仿射/量化实现，按当前VAE桶的输入尺度转NHWC INT16。
   输出按该桶尺度转RGB888，不能重复仿射、猜测尺度或复用旧CPU VAE的固定512形状。
2. 解码图按需恢复且请求内复用，源字节显式限额；先释放四图去噪后端再创建VAE。
   加载、恢复及compute均有计时，取消在每个同步边界检查，失败实例不继续执行或自动换设备。
3. 九份冻结stub的五组尺度和真实尺寸驱动验证，mock只核对实际传入字节和生命周期；
   独立Torch比较完整VAE输入和RGB，ASan/UBSan覆盖错误、取消、驻留及释放，保留原ABI回归。
4. 更新正式合同、执行Debug构建及审计，精确提交推送；完整VAE数学、实际DLA/NPU执行、
   手机速度/温度和生成画质仍保留`verification_pending`，不以mock产物提前开放UI。

回滚为起点提交。`NeuronHaremVae`已实现并纳入Android原生构建，仍未接入Harem模型安装及生成worker。
加载器必须来自已验证模型lease，源驻留显式限额最多64MiB，五份冻结DLA各约27MB。
解码图请求内按需恢复和复用，错误实例被隔离；取消不提供RGB，不改走CPU/GPU。

### 验证证据

`harem-vae-pipeline-20261026-01/report.json`：O2及同时插桩的ASan/UBSan版各覆盖五种画布，
每桶3个正常场景、42个错误/非法状态拒绝、3个取消不返回RGB。
实际经动态ABI传入的完整INT16 VAE输入及RGB输出均与独立Torch参考逐字节相同。
零latent区域同样执行mean/std，捕获省略或重复仿射；测试持续/fast/Turbo偏好、
图及execution复用/释放、源限额、失败隔离，以及加载后和同步compute返回后取消。
正常双解码只恢复1次，compute及execution各2次，VaeLoad1次、VaeCompute2次、缓存命中1次、释放1次。
报告核对26份源码、Android CMake及59个夹具/产物身份；未报告内存或未定义行为问题。

mock只提供固定原始INT16输出，不使用真实VAE权重；该结果不能替代完整VAE数学、
真实DLA/NPU执行、手机速度或画质验收，也不会以这些RGB字节发布模拟出图结果。

`harem-vae-runtime-20261026-01/report.json`回归原FP32 4正常/36拒绝、
字节ABI 3正常/30拒绝、旧后端8正常/22拒绝及Harem后端1正常/35拒绝，Harem后端额外ASan/UBSan通过。
`harem-host-20261026-04/report.json`重新通过五桶量化/布局及旧Flow；
`harem-sampler-20261026-02/report.json`重新通过全部四图调度与取消/错误数值对照。
`harem-vae-tests-20261026-01.log`：42项Python测试通过。

`harem-vae-assemble-20261026-01.log`：Debug构建成功，2m9s、240任务、25执行/215最新。
`harem-vae-apk-audit-20261026-01.json`：607446340字节、版本0.1.0/1、arm64-v8a、target36，
71份native库16 KiB ELF、签名、JNI与worker边界通过，设备未执行。APK SHA-256
`b7320567c5f4063016a1c91ce69f7504de13974031558a1118e90ac646c9972b`。
下一步处理原始ATXW文本的手机执行/安装，避免仅支持电脑转换产物。

## 2026-10-26 Harem四图融合采样调度

起点 `main@826a264d8d3308dc16a85a189c98584f18438f4c`，前一阶段已提交推送且工作区干净。
延续原授权，继续不操作手机、不上传模型、不将合成测试或APK构建当作NPU出图验收。

1. 将已验证主机内核、真实AMOD及RoPE连接为8/12步四图采样；每步输入patch只量化一次，
   context只量化一次，AMOD借用原始INT16，两个16.5MB桥接缓冲交替传递且不复制中间结果。
2. 新Neuron后端按需恢复四个图并在请求内复用，每调用创建并释放execution。
   源数据驻留限额由调用者显式给出，最多2GiB；超限或驱动失败不自动重载/换后端，失败实例禁止继续。
3. 在每个同步图边界处理取消；取消只返回进度，不提供部分latent。
   去噪后端必须先退出作用域释放源/句柄，再进入VAE，vendor额外内存仍需设备验收。
4. 真实AMOD/RoPE和五画布分别执行8/12步，独立参考逐步核对完整输入patch、条件、调制偏移、
   位置编码和最终Euler latent；测试全部图边界取消、执行失败及观察者异常。
5. 字节运行时补齐Restore/Compute/execute_total/Release计数，回归原FP32/量化ABI及旧后端；
   同步文档、构建审计、候选检查和精确提交推送。

回滚为起点提交。新增采样器和四图后端均进入Android原生构建，但Harem模型安装及生成worker
尚未连接；NPU VAE、手机内存/速度/画质和2K/4K全局细化仍待完成，UI不提前展示可用状态。

### 调度与数值证据

`harem-sampler-20261026-01/report.json`：O2与ASan/UBSan各执行五桶×8/12步共10组，
每组32/48张图的输入patch、context、全部AMOD原字节及RoPE绑定均通过；
最终latent与独立Torch完整轨迹逐字节相等。每变体共132个取消场景均不返回latent，
180个非法参数/图执行/观察者错误被拒绝，没有下一图执行或静默回退。
两个桥接缓冲的地址在所有步之间复用，图间输入/输出分离，context地址保持不变。
报告核对25份源码、Android CMake和242个夹具/产物摘要，未报告内存或未定义行为问题。

预测由显式合成后端提供，用于检验完整调度、绑定和采样，不是Harem模型真实预测或NPU数值证明。
本轮提取独立参考的patch变换供两类验证共用，已重新执行
`harem-host-20261026-03/report.json`：两变体全部五桶十输出仍逐字节相等，
每变体57拒绝及旧Flow3正常/14拒绝通过；42项Python Harem测试通过。

`native_runtime_verification.py`另行覆盖实际动态ABI封装、四图缓存及资源回收；
源限额只计自有编译数据，不能据此推断目标手机PSS或可驻留图的真实上限。
`harem-sampler-runtime-20261026-02/report.json`：原FP32 ABI 4正常/36拒绝、
字节ABI 3正常/30拒绝、旧后端8正常/22拒绝，Harem后端1正常/35拒绝均通过。
Harem场景精确验证4次restore、12次compute、12次execution、8次缓存命中及4次release；
execution每次返回后均为零驻留。Harem后端及其动态mock同时以ASan/UBSan重新构建执行通过。

`harem-sampler-assemble-20261026-01.log`：Debug构建成功，2m11s、240任务、25执行/215最新。
`harem-sampler-apk-audit-20261026-01.json`：607446340字节、版本0.1.0/1、arm64-v8a、target36，
71份native库16 KiB ELF、签名、JNI和worker边界通过，设备未执行。APK SHA-256
`11e3e30fffbf22bc8d8bd81d12e7d2b62d1e5fdc327b60b4e2e4916aecacb6e1`。
正式准备PASS；文档检查589份、0问题。下一阶段连接NPU VAE及模型安装/生成worker。

## 2026-10-26 Harem五画布主机数据链路

起点 `main@bfc390091bae2917d4e5a71228ae0e50769a7185`，工作区干净，延续提交推送授权及不操作手机约束。
本轮先打通四图调用需要的实际主机数据，后续连接融合后端及原子安装；不提前开放不可执行的尺寸。

1. 五个冻结画布按各自H/W验证，不能只比较面积；保留旧512的64格限制与离散sigma，
   Harem明确采用8/12步连续shift3时间表，禁止把调制文件重命名为10步。
2. 实现NCHW latent到4032×68输入patch、context量化、256辅助零输入，以及末图4032×64
   输出patch到NCHW速度；输入channel-major与输出patch-major分别处理。
3. 复用唯一Flow Euler和Wan VAE仿射数学，增加显式Harem画布合同；VAE输入另做NHWC排列及
   各桶尺度量化，输出按规范[-1,1]域转RGB888。旧API及常量来源保持兼容。
4. 用九份真实stub的尺度、独立Torch reshape/permute和有理sigma验证五画布完整8/12步；
   O2与ASan/UBSan覆盖有限值、尺寸、尺度、INT16饱和、别名及旧Flow回归。
5. 同步原生构建、轻量CI和正式合同，完成Debug APK审计，按精确清单提交推送。

回滚为起点提交。新内核已经参与Android交叉编译，但完整Harem生成请求尚未消费，
1MP实际NPU执行、60s目标、原子模型安装及2K/4K细化仍未验收。

### 实现和数值证据

`harem-host-20261026-02/report.json`：优化版与ASan/UBSan版各覆盖全部五画布、
每桶10份输出，包括输入/条件/辅助量化、输出解包、VAE输入/RGB和8/12步sigma及Euler结果，
均与独立张量参考逐字节相同。每变体拒绝57个非法调用，旧Flow的3个正常/14个拒绝场景也通过。
报告起止核对19份生产者源码、Android CMake及136个输入/产物的摘要，未报告内存或未定义行为问题。
结构化夹具不是真实Harem去噪轨迹，不构成全VAE、AMOD时间语义或设备数值验收。

四图辅助256输入各有112个实际ADD消费者，按冻结元数据逐项验证，未删除或绕过输入。
经授权的参考APK打包静态证据显示context后显式memset辅助区域为零；独立实现使用完整256个INT16零。
`harem-host-tests-20261026-01.log`：42项Python测试通过。
首轮数值测试已通过57个拒绝调用，但验证器遇到WSL混合UTF-16启动提示而无法读取日志；
保留原始日志，修正日志解析后在新目录完整重跑，没有放宽数值条件。

`harem-host-legacy-engine-20261026-01/report.json`：旧完整核心生命周期回归通过，4个正常/17个拒绝场景，
使用显式合成分支，不执行NPU。准备检查PASS；文档检查589份、0问题。

`harem-host-assemble-20261026-01.log`：Debug构建成功，2m25s、240任务、25执行/215最新。
`harem-host-apk-audit-20261026-01.json`：607446340字节、版本0.1.0/1、arm64-v8a、target36，
71份native库的16 KiB ELF、签名、JNI及worker边界审计通过，设备未验证。APK SHA-256
`4e9624672d69192976ab2a9e6bc53ff675f76a24d6905263aa4ded153406bc32`。
后续优先连接四图串行调度、桥接缓冲区复用及取消边界，仍不提前开放高分辨率生成。

## 2026-10-25 Harem 1MP调制输入绑定

起点 `main@805524213d615c2a09f935d300ab0786aff60aa4`，工作区干净，延续提交推送授权，
继续不操作手机。前一阶段已经验证实际文本MNN；本轮不修改其生产者源码或沿用失效报告。

1. 冻结AMOD原始INT16的步/层/向量顺序与四图输入对应关系，分别处理8/12步文件，
   禁止作为FP16读取或进行第二次量化；最后两条投影向量只送到末图。
2. 实现有界、持有数据所有权的原生调制读取及零复制输入视图；校验版本、结构、文件尺寸、
   步/图索引和生命周期。来源摘要仍由模型资产owner验证，读取器不冒充来源校验。
3. 完整来源文件通过Python解析与实际C++绑定的逐字节对照，坏头/错档/截断/越界和INT16位模式
   单独验证；接入Android原生构建，完成APK审计及精确提交推送。
4. 继续调查辅助输入与采样步序；AMOD字节绑定成功不等于sigma配方、NPU执行或画质已验收，
   不以本轮工具提前开放1MP/2K/4K入口。

回滚为起点提交；既有模型格式和生成路径不变。新读取器由后续Harem融合后端消费，
先完成可复用原生实现及与完整真实资产的验证，不接入尚未闭合的生成请求。

### 格式证据与原生实现

当前公开AMOD的头、整文件大小及四图INT16输入相互一致。经用户授权的参考APK静态互操作分析中，
`nativeLoadMods`按16位元素原样读取；`nativeGenerate`逐层将9条4096字节向量复制至图输入，
末图追加向量252/253，没有将其解释为FP16或按输入尺度重新量化。
封闭程序的代码/二进制不进入产品；原生实现按已核对的头、维度、层范围和偏移公式独立编写。

`HaremModulations`持有不可变字节并禁止复制/移动，返回供同步执行借用的视图。
四张图每步覆盖全部254条向量，最后2条只给末图，8/12步读取保持独立，拒绝10步错配。
本轮没有接入尚未闭合的生成请求，原有模型及作品格式保持不变。

### 验证与交付证据

`harem-amod-native-20261025-02/report.json`：O2与显式ASan/UBSan两变体各通过2个正常、
19个拒绝场景；均执行8/12步两份完整来源，分别覆盖32/48次图调用与2032/3048条向量，
输出8323072/12484608字节与原始payload逐字节相同。未报告内存错误、未定义行为或泄漏。
`harem-amod-contract-tests-20261025-01.log`：36项Python测试通过；
`harem-amod-readiness-20261025-01.log`：PASS；文档检查589份、0问题。

`harem-amod-assemble-20261025-01.log`：Debug构建成功，59s，240任务、25执行/215最新。
`harem-amod-apk-audit-20261025-01.json`：607446340字节，版本0.1.0/1、arm64-v8a、target36，
APK/JNI/服务与16 KiB ELF审计通过，SHA-256
`b882d72f682ec1a3779c80a691ebd23f1b1d1bc3ca188598768c96a9d74563cb`。
新原生组件已交叉编译/打包，但尚未由Android Harem生成请求调用，设备执行仍未验证。

下一阶段先闭合辅助256输入及连续/离散sigma配方差异，连接原生主机数据层；
NPU VAE、完整融合后端、模型原子安装和原生1MP默认画布仍待完成，2K/4K不提前开放。

## 2026-10-25 Harem 原生1MP文本执行链

起点 `main@724f64b3816123446a5eaeee453acb39d82d7eab`，工作区干净。延续原任务的
提交推送授权及不操作手机约束；既有512包和作品不变，尚未闭合的融合图不得出现在可用模型列表。

1. 使用仓库 `.venv` 的固定CPU Torch及带SHA的ONNX导出依赖，读取完整固定身份ATXW；
   Qwen与Adapter embedding保持FP16，不将位模式误作BF16。逐层导出28+7张动态文本图。
2. 对照现有独立Harem FP32夹具，验证真实权重、全部图边界、最终hidden、Adapter及256-token条件。
   使用项目固定MNN converter和实际native实现执行完整链，比较累积误差及补零，检查取消与非法输入。
3. 继续闭合1MP辅助输入、AMOD路由和VAE变换；文本转换完成不等于融合去噪已经可用。
   原生画布先按已冻结五桶实现，896×1152为拟定默认；2K/4K依赖后续分块细化验收。
4. 同步合同与专项证据，定向检查后串行构建、审计Debug APK，精确提交推送并核对远端。

回滚为本轮起点提交；导出产物只进入忽略的 `work/anima`，不上传模型、不改变现有归档身份。
宿主数值及格式证据不能替代Android/NPU执行、速度、画质及热稳定性验收。

### 已取得的文本与VAE输入证据

旧 `harem-text-reference-20261024-02` 因容器解析器后来更新被新消费者拒绝，没有放宽来源检查。
当前源码重新执行 `harem-text-reference-20261025-01`，两组真实文本Qwen相对误差不超过
8.62e-7，实际Harem Adapter与独立参考逐值相同。
`harem-text-onnx-20261025-02` 已导出35张图，两组完整链导出时数学逐值一致；
此状态只表示ONNX结构/导出时数学，实际MNN执行及最终源码身份核对另行记录。

`harem-text-mnn-20261025-02/report.json` 已完成全部35张MNN转换及实际native CPU执行：
两组输入分别为33/38与36/7个Qwen/T5 token，Qwen最大相对RMSE为3.55624e-6、
最大绝对误差0.000849486；端到端256-token context最大相对RMSE为5.46918e-6、
最大绝对误差4.61191e-6。独立源Adapter与端到端路径均通过，补零区域精确为零。
全部图请求CPU，实际后端为13，显式FP16 embedding；报告结束前复核源码、转换器、
头文件、库、输入及产物摘要。13项取消/非法输入全部拒绝且不发布结果。
第一轮完整数值通过后，损坏embedding拒绝场景因验证器预期文案写错而失败，
修正文案后重新完整转换/执行；未降低任何数值、来源或无发布条件。

本轮 `test_harem*.py` 共33项通过，新增6项覆盖导出消费者来源/夹具身份以及VAE量化误差拒绝。
Linux宿主的加载和forward时间不作为Android速度指标，35张文本图不是4张融合去噪图；
尚无Harem手机安装包、1MP图像或60s性能验收。

完整公开VAE原始图25503636字节按revision/SHA核验，`harem_vae_contract.py`只读对照
官方VAE首层，确认原始卷积未折叠latent仿射变换，不能直接把扩散latent传入VAE。
完整权重INT8量化误差最大0.49999977 LSB、INT32偏置0.49667139 LSB；不是NaN/Inf
容忍或宽松百分比比较。它只覆盖112×144 latent桶的首层，完整解码质量及绑定仍待验收。

### 本阶段交付验证

`harem-contract-tests-20261025-01.log`：33项通过；`harem-text-docs-20261025-03.log`：
589份文档、0问题；`harem-text-readiness-20261025-01.log`：PASS；固定导出依赖的`pip check`通过。
`harem-text-assemble-20261025-01.log`：完整Debug构建成功，2m17s，240任务，20执行/220最新。
`harem-text-apk-audit-20261025-01.json`：版本0.1.0/1、arm64-v8a、target36、
16 KiB ELF与打包/JNI/服务边界审计通过，设备未执行。
APK仍为607446340字节，SHA-256
`6a8a866288882b58e1b177e3aa79f2a919f66c96f46ab041b5f1c266bdfb4e0e`，
与上一阶段完全相同；本阶段是高分辨率前置工具/数值合同增量，不是新增手机生成能力。

后续必须闭合辅助输入、AMOD路由/步序、Euler噪声及NPU VAE，形成新模型原子安装合同，
再接入五种原生1MP画布和默认896×1152。2K/4K的全局latent分块细化仍未实现；
不得以本阶段文本MNN执行或现有裁切缩放导出替代该验收。

## 2026-10-25 晚间执行复用、作品清理与模型入口简化

起点 `main@1611fe47d8185b8501ff2ff0fe4f58028e78e599`，工作区干净。
本轮用户明确要求提交推送；继续只构建 APK，不操作手机、不上传模型，不删除既有电脑模型。
新日志请求 `7c791a31-acc6-4eeb-85ca-9e81c97ae50c` 完整完成，Turbo、512×512、8步：

| 观测 | 时间 / 数量 | 含义 |
| --- | --- | --- |
| 全程 | 295594 ms | 用户手机日志证据，较此前929092 ms改善；不代表新候选性能 |
| 去噪 | 234692 ms | 包含主机计算、读取、恢复、执行、释放和桥接 |
| 资产读取 | 35383539 μs / 225次 / 19921577536字节 | 逻辑读取量，不是物理闪存流量 |
| 图恢复 / 释放 | 57958392 / 27315808 μs，各1120次 | 有明确重复开销 |
| 执行 / compute | 51987443 / 28020563 μs，各1120次 | 前者包含后者，不相加 |
| 主机数学 / QK | 37283375 / 17493969 μs | 独立输出范围可并行化 |
| VAE 加载 / 计算 | 5181073 / 39033621 μs | 解码阶段44419 ms，仍为CPU |

Java堆上限512 MiB与系统可用约4 GiB是不同口径。离散PSS采样不是执行峰值，不能据此断言
应用只能使用4GB。用户提出的768×1024、10步约60s是待验收目标，与上述512、8步不是相同工作负载。

### 实施计划及回滚边界

1. 请求内固定驻留前缀缓存：源数据最多512 MiB、已恢复图最多20张；不使用循环LRU。
   Session重建只重置分支顺序；compilation/model及源字节共同存活，execution仍逐调用创建/释放。
   缓存在VAE前完整析构，取消/异常不遗留句柄。高级参数可显式关闭缓存；开启要求开始时系统可用至少3 GiB。
   此上限不是vendor内存上限，真实占用、驱动稳定性与热状态须单独验收。
2. 核对官方Neuron API已恢复图的执行偏好，补齐每次execution的100性能提示；返回错误明确传播，
   不忽略调度设置失败，不绕过系统温控。并行化独立QK、调制、残差及完整有限值检查，保持严格FP32顺序。
3. 默认只推荐官方Turbo；Base+Turbo LoRA置于兼容筛选，已有安装/当前选择始终可管理。
   UI不展示r标签，目录下载使用无r后缀的文件名；旧归档可按任意文件名导入，冻结ID/摘要和旧图禁用仍保留。
4. 作品单删/清空使用确认时全部ID快照，覆盖50项列表之外的作品；原子移出后只清理两种已知文件。
   损坏作品可清理，链接/未知文件拒绝；中断清理目录可再次清空重试，预览与Coordinator失效引用同步清除。
5. Anima日志选择性清空复用KiyoriLogger队列及跨进程文件锁，流式原子替换保留其他日志原始字节。
   正在运行的任务可继续追加；已导出副本不受影响。
6. 明确区分原生生成画布与导出尺寸。现有固定512图保持真实边界；显式导出可选64–4096宽高、
   1MP及3840×2160/2160×3840，居中裁切缩放，不宣称增加细节或实现原生4K扩散。
   导出冻结作品ID与尺寸，保留原图及原始参数。Harem 1MP原生后端仍按下文独立合同推进。
7. 验证缓存命中/预算/失败释放、调度设置错误、并行数值与NaN拒绝、数据删除、日志隔离、旧参数兼容、
   4K实际像素和窄屏大字体；串行构建审计APK后精确提交推送并核对远端。

回滚为起点提交及现有图复用开关；模型包内容未改，不要求重新下载。不得用本轮宿主测试
或4K缩放导出宣称60s、原生1MP/任意分辨率/4K已验收。下一必需阶段是Harem四图输入绑定、
实际文本权重导出、NPU VAE与尺寸桶接通；没有这些，逐层1120图架构无法仅靠UI达到相同执行路径。

### 用户补充后的原生高分辨率计划

补充需求明确：默认不固定512，需实际改变生成画布，并尽可能支持2K、4K及质量/速度平衡。
因此缩放导出只属于独立文件操作，不计入高分辨率生成完成条件。设计详见
[自适应原生画布与2K/4K生成设计](../../doc-src/architecture/anima_local_generation.md#自适应原生画布与2k4k生成设计)。

1. 先闭合1MP的辅助256输入、AMOD图路由/尺度、Euler/noise及NPU VAE变换；辅助输入真实参与输出依赖，
   不能以全零或未使用假设代替证明。独立核对Harem文本权重并导出256-token Adapter，不借用Turbo同名权重。
2. 形成新引擎/模型清单及原子安装合同后，接通五种真实原生画布；拟以896×1152竖图为新模型默认，
   其他方向供显式选择。请求、噪声、位置编码、VAE、作品及预设共同迁移；旧512合同和历史保持可读。
3. 在支持的sigma上验证全局latent重叠分块细化和NPU VAE拼接，再开放2K、4K；
   比例、原生生成尺寸与最终输出尺寸分别记录，不声称插值增加细节，不冒充任意步数。
4. 宿主不能恢复APUSYS_2_0目标图；先完成不依赖手机的协议、文本数值、内存和错误路径验证。
   设备操作仍不在当前授权范围，NPU执行、60s目标、画质、热稳定性保留`verification_pending`。

新增进展：五份完整RoPE表共10321920字节已通过冻结SHA和独立三角函数/量化对照，
全部为cos/sin整平面、64频率双半区，最大整数误差cos=1/sin=0；四图输入尺度一致。
`harem_1mp_contract.py --bindings`只在完整表通过后移除该项未闭合状态，仍明确不能执行完整1MP生成。
三个夹具场景覆盖长方网格、量化阈值、平面/半区/字节序/频率错误与无效尺寸/尺度，已通过。

### 本轮验证状态

源码实现已形成，`native-cache-20261025-06`完成15个正常/88个拒绝场景，另验证计数、
并行池、缓存预算/命中、Session跨backend生命周期、偏好查询与boost失败释放、并行NaN/Inf及未写输出拒绝。
`host-cache-20261025-02`非零512固定输入在O0、O2单线程与O2四线程间逐字节相同；
四线程三次中位52196 μs，前一候选同类宿主中位68353 μs，受宿主调度影响，不能当手机倍数。
最终综合JVM轮67项、66通过/1跳过，包含真实4K缩放导出像素、原图字节保持、窄屏大字体、
55项作品快照、非法快照拒绝、删除中禁止收起/选择及并发日志清理；跳过项为未提供参数的5GB归档测试。
其后只修改偏好错误诊断，定向6项全部通过；不重复声称整个JVM集合来自该定向轮。
`cache-tsan-20261025-02`检查最终runtime与并行验证，未报告数据竞争；全部native数值/生命周期
报告在收尾时重新核对源码摘要，匹配最终代码。

反向审阅发现SDK在已完成compilation上设置偏好会返回BAD_STATE；运行时已改成getPreference，
mock明确拒绝恢复后的setPreference，覆盖sustained/fast/turbo成功、低功耗/未知/查询失败和boost失败。
没有将仅在宽松mock通过的调用顺序交给用户测试。

串行`:app:assembleDebug --no-daemon --console=plain`成功（5m14s），最终APK为607446340字节，
SHA-256为`6a8a866288882b58e1b177e3aa79f2a919f66c96f46ab041b5f1c266bdfb4e0e`。
`audit_android.py`通过身份0.1.0/1、签名、71份arm64 native库及16KB对齐、唯一C++运行时、
系统Neuron加载与Anima非导出worker打包检查，`deviceVerified=false`。
文档589文件0问题，正式开发准备检查通过。模型包内容未修改，更新APK即可测试本轮执行复用。
高分辨率后端、60s目标、真实内存峰值与连续温控稳定性仍未验收；提交推送不改变这些状态。

## 2026-10-25 性能与 1MP 适配增量

起点 `main@1a36ae131e88fee985162801de664eb1455f4427`，工作区干净，前一候选已推送并核对远端。
用户手动运行 Turbo r2，8步完整发布耗时929092ms，其中去噪867954ms、VAE44223ms。
这证明该次请求完成，不构成其他模型、1MP或连续稳定性验收。继续沿用只构建APK、不操作手机的边界。

### 目标、风险与执行顺序

1. 核对实际Android编译命令与调用链。当前Debug的Anima源码命令只有`-g`，无`-O`优化；
   以宿主同输入数值和耗时对照验证优化收益，单独为Anima启用优化，保留严格浮点、NaN和边界检查。
2. 增加可导出的数值型性能诊断，区分模型读取、图恢复、执行调用、主机计算、释放和解码；
   每步汇总，不逐图刷屏。内存区分Java heap、native heap、进程RSS/PSS与系统可用量，
   不把约4GB占用当作分配上限，也不靠扩大heap或关闭检查解决吞吐。
3. 核实图驻留、资产读取与CPU边界的收益和内存成本。当前8步涉及1120次图执行/恢复；
   少于完整工作集的循环LRU不能减少下一步的恢复，不引入没有命中依据的大缓存。
4. 冻结Harem 1MP专用产物和图/量化/尺寸/采样合同，推进独立后端。不能将512固定图改尺寸冒充1MP；
   未形成完整安装和执行合同的档位保持待适配。1MP输入路由、VAE、输出尺寸和模型许可分别核验。
5. 相关数值、生命周期、诊断过滤回归通过后串行构建并审计Debug APK，更新正式合同和用户说明，
   精确提交推送。回滚点为本轮起点；不更改模型权重、采样步数、版本号、结果身份或设备状态。

宿主基准只证明该宿主及输入的性能；实际加速倍数、NPU利用率、峰值与热状态、1MP出图仍须现场证据。
新阶段使用独立Goal及任务日记延续段，阶段结果与未完成条件持续回填。

### 已实施与验证中的结果

- 真实Debug编译命令确认Anima缺少优化，已对Anima源码独立启用O2并保留严格浮点与全部边界检查。
  请求内有界CPU线程池复用于矩阵/LayerNorm，在VAE前释放，不改变各输出元素的累加次序。
- `host-optimization-20261025-04`的512非零输入三次中位：O0 1031982us、O2单线程161895us、
  O2四线程68353us；全部输出与原始内核基准字节一致。这是Linux x86_64宿主结果，
  不代表手机整张图15.10倍提速。
- `native-performance-20261025-04`通过7个正常/76个拒绝场景，以及计数、嵌套作用域、线程隔离、
  并行分块、异常后重用和嵌套派发拒绝。此前线程实现的TSan检查无报告，最终候选另做定向检查。
- 诊断/worker定向JVM8项通过；新增固定性能字段和Java/native/PSS/系统内存分离采样，
  导出拒绝未知指标、非整数、负值、缺项及私有字段。仍不记录提示词、token、路径或URI。
  应用既有`android:largeHeap=true`，本轮不修改该设置；它不能单独解释native生成进程的总内存或吞吐。
- 重新读取公开来源并冻结27个文件revision/尺寸/哈希；9份完整stub校验通过，1MP四图输入数
  为68/68/68/70，三处INT16桥接尺度与16515072字节一致。五份VAE原生canvas已按图IO核对。
- 第一张1MP DLA已完整下载并匹配448746864字节及冻结SHA。锁定宿主SDK8.2.30恢复返回status4，
  日志明确`Cannot create device for APUSYS_2_0`，因此宿主无法完成该产物的IO恢复验收。
  这不是手机8.2.26执行失败证据，也不证明文件损坏。工具保留失败，不绕过校验或换后端。
  Harem辅助256元素输入、AMOD/RoPE/采样及VAE变换仍需闭合，1MP未开放。

### 性能增量交付证据

- 最终Android编译命令14份Anima源码均含`-O2 -fno-fast-math -ffp-contract=off`；
  `native-performance-20261025-04`及`host-optimization-20261025-04`记录的源码摘要与最终候选一致。
  最终线程实现TSan宿主检查通过，无数据竞争报告。该检查不替代Android并发/热状态验收。
- Harem容器、文本与1MP合同24项Python测试通过，既有阶段耗时分析9项通过；真实9份stub最终审计通过。
  首张1MP DLA宿主恢复仍如上受限；没有将其登记为可运行模型。
- Anima JVM完整定向集53项：52通过、1跳过、0失败/错误。跳过为需要显式传入大模型归档的安装测试；
  本轮模型字节未改，真实Turbo/Base r2归档安装证据见前一增量，不宣称本轮重跑了该现场。
- 最终串行`./gradlew.bat :app:assembleDebug --no-daemon --console=plain`成功，耗时2分6秒。
  APK607446340字节，SHA-256 `2920d80d9d3dd6ae73e7d49238da1e7b48a6e0a3e3ae01131466d8cb430e04de`，
  独立交付副本`work/anima/app-debug-anima-performance-20261025.apk`与标准产物哈希相同。
- 锁定JDK及证书锚的APK审计通过；版本0.1.0/code1、ARM64、71份原生库、16KB ELF/ZIP对齐、
  C++运行时闭包、JNI/DEX/worker均通过。另核对实际APK含新`onPerformance`及`(IJJJ)V`桥接，
  构建后27份候选源码与冻结摘要一致。报告`work/anima/performance-android-audit-20261025-01.json`。
- 文档589份0问题、正式准备检查通过。1MP合同测试同步接入既有CI检查步骤。
  候选仅31份精确任务文件，不含APK、模型、闭源参考物或work记录。

当前状态为**部分完成**：性能优化实现及本地验证完成，手机加速倍数/内存/温度仍为`verification_pending`；
Harem 1MP执行后端尚未闭合，不能选择1MP生成。本轮不操作设备，不以宿主CPU加速倍数或元数据审计冒充现场验收。

## 2026-10-24 NPU 首图输出边界修复

起点 `main@e4d269d9639acdce5c9517e3dff284c21a0026a5`，工作区干净。
用户提供 V2507A / MT6991、Android16/API36、Neuron8.2.26 的手动测试日志：
模型完整校验5219507558字节、Qwen28层、Adapter7阶段完成；去噪0/672时抛出
`Neuron output padding differs from audited boundary`，未发布图片。
日志未包含 actual/expected，不能据此声称手机实际返回0字节。

### 发现与实施计划

- 用同一首层 self.pre 原图和锁定 SDK8.2.30 的真实编译接口查询，输入8388608字节，
  输出查询成功但为0字节；逻辑FP32输出应为25165824字节。
  保持原运算、常量、量化尺度和Q/K/V顺序，仅追加 `[1,3072,2048]` reshape，
  查询恢复为25165824；cross.pre使用 `[1,2048,2048]`。
  这是与真机症状吻合的本机复现，因果闭环仍需修订包手机复测。
- 编译器在存储DLA前检查所有FP32输入/输出逻辑大小与padded-size相等，拒绝0和其他差异；
  后续导出直接使用三维边界，旧校准不会被静默冒充新合同。
- 从原固定清单及其绑定的开发图制作独立r2包：逐文件复核原包，56个前半图重编译，
  其余模型字节保留，首层其余三种图额外核对编译边界。只做reshape，不重估尺度或合并LoRA。
  r1与r2使用独立身份及文件名；旧模型、历史和预设保留，旧图停止新生成并提供r2入口。
- Native仍严格拒绝不匹配，诊断增加固定方向、IO索引、期望/实际字节数和层/图号。
  Java仅允许严格解析的数值语法，不记录路径、提示词或任意原生消息。
- 验证覆盖图变换字节合同、宿主数值重放、真实SDK正反例、native mock生命周期、
  Android目录/旧图限制/日志过滤和真实修订包安装；串行构建审计APK后提交推送。

回滚点为起点提交；不覆盖、删除或上传旧/新模型包，不操作手机，不改版本号、后端或采样参数。
完成信号为本地检查与交付证据闭合；手机去噪、PNG、画质、速度及稳定性保持
`verification_pending`，不把成功编译或shape查询当作NPU计算验收。

### r2 产物与已核验结果

两包均保留原权重、量化尺度、采样与许可合同；每包重编译56个前半图，
另编译首层其余3图检查边界，共118次真实SDK编译IO检查通过。
新包均为实验状态，`device_executed=false`、`quality_accepted=false`。

| 本机归档 | 字节数 | SHA-256 |
| --- | --- | --- |
| `work/anima/generation-package-turbo11-r2-01/anima-turbo11-mt6991-512-r2.anima.zip` | 5219592120 | `82c6afdb2bbb1b4fbd279c8eb9b28a665eda1fc7eb1f7f4687a4a3baef7d92b4` |
| `work/anima/generation-package-base10-lora02-r2-01/anima-base10-turbolora02-mt6991-512-r2.anima.zip` | 5219608695 | `d8f04982b793074a1c43b9a2df1f8223810b6164fa1f493a2c67ee316f25ca22` |

- 真实SDK反例：新编译器拒绝原一维图，记录expected25165824、actual0，未保存DLA；
  `work/anima/output-boundary-rejection-01.log`。
- Python定向49项通过，覆盖三维边界、宿主数值、原二进制对照、reshape不更改原常量/运算、
  包修订身份、校准/缓存拒绝及r2日志汇总；`work/anima/output-layout-python-tests-final.log`。
- Native mock：7个有效场景、76个拒绝场景通过，覆盖0/不等字节数、层图编号、ABI、
  输入输出别名及异常释放；`work/anima/native-neuron-boundary-01/report.json`。
- Android宿主全部Anima回归52项通过、0跳过，包括实际Turbo r2 ZIP安装/校验/lease/删除，
  旧清单管理、Coordinator与worker双重拒绝r1、日志数值语法脱敏、旧图显式升级操作。
  宿主渲染覆盖320/360/800宽与1.0/1.5字体，按钮保持在视口内；这不是手机视觉验收。
  日志`work/anima/output-layout-jvm-turbo-01.log`，原XML摘要已保存至
  `work/anima/output-layout-jvm-turbo-results.json`，避免随后单包回归覆盖测试结果。
- Base r2真实ZIP单独安装/校验/lease/删除回归1项通过、0跳过，
  `work/anima/output-layout-jvm-base-01.log`；这是宿主临时目录测试，没有安装或操作手机。
- 串行`:app:assembleDebug --no-daemon --console=plain`成功，使用工具链JDK27+35；
  `work/anima/output-layout-assemble-debug-01.log`。产品版本保持`0.1.0 / 1`。
  实际APK607446340字节，SHA-256
  `30edc4185104626e27ff01795dfe578938d4514711506f443b32bb225b0db180`，
  核验后复制至`work/anima/app-debug-anima-r2-20261024.apk`，副本摘要一致。
- `audit_android.py`通过签名锚点/v2、全部ELF与ZIP16KiB对齐、JNI/DEX、系统Neuron可选依赖、
  worker与传输接线；`work/anima/android-debug-audit-output-layout-r2-20261024.json`，
  `deviceVerified=false`。另外直接核对APK内MNNWrapper的新数值边界字符串，
  以及DEX的两个r2模型身份和旧图拒绝码，确认交付包含本轮实现。
- 文档589文件、0问题，差异检查通过；根README、参考APK、模型与运行产物不进入提交。

2026-10-25用户反馈已能成功出图，并提供10月24日晚的Turbo r2 / Neuron8.2.26日志：
去噪672/672完成，保存后`complete`；总耗时929092ms，去噪867954ms，解码44223ms，
模型校验10120ms。这为该设备、该包的一次完整生成提供用户现场证据；未独立查看最终PNG，
不能推广为Base包、1MP、画质或连续稳定性验收。用户要求继续解决性能及1MP适配，进入后续专项增量。

## 2026-10-24 真机失败诊断与三页体验完善

起点 `main@9640e0c0a9dd961c3bfae59564986bd1505cc7f4`，工作区干净。用户手动导入
Turbo 包后截图显示 `ANIMA_GENERATION_FAILED`；仅此截图不能确定底层故障原因。
本轮继续已授权的开发、构建、提交推送，不安装、读取或操作手机。

1. 修复异常码仅允许字母而丢弃数字、原生异常被通用码覆盖、失败阶段丢失的问题。
   诊断只记录固定阶段、模型身份、运行时、进度和受限错误信息；不记录提示词、token、
   模型 JSON、URI 或私有路径。未知异常保留类型及消息摘要，不原样泄漏用户输入。
2. 复用 KiyoriLogger 文件 owner，增加有界尾部快照和 Anima 专用结构化事件；
   日志页面提供刷新、复制、导出，导出绑定点击时快照，不清理其他功能日志。
3. 生成页压缩顶部留白，模型和参数分层、失败卡展示阶段并直达日志，运行进度清晰；
   模型库突出已安装与导入，设置收敛为下载源、模型管理入口、诊断与设备信息。
4. 对异常分类、日志脱敏/边界/快照、worker 状态传递、窄屏与大字体执行定向回归，
   串行构建并审计实际 APK，再审阅精确清单提交推送。截图中的真实故障根因及修复效果
   必须通过后续日志与手机复测确认，不能把可诊断性改进宣称为 NPU 已修复。

回滚点为本轮起点；不迁移或删除用户已安装模型，不更换推理后端与模型配方。
日志不会重提生成，已有全局日志开关仍生效；不新增并行模型/生成状态 owner。

### 本轮新增参考与工作台计划

用户追加提供 `base.apk` 和四张参考截图。本轮只读核对：APK 包名 `com.anima.npu`，
版本 `0.9.9 / 360`，53019224 字节，SHA-256
`dcf99f85dd3ea72875b408d74c1a3b69b48d6a809cab6558558dc98d98ff4f09`。
静态资产可见 LiteRT MediaTek 插件、独立 `libanima.so`，DEX 有 Workspace、History、
Settings、LogScreen/exportFile 符号；这些不证明其按钮、网络、NPU 稳定性或闭源实现可直接复用。
不复制其闭源代码、账号内容、图像资源或二进制到工程。
逐成员摘要确认当前 APK 的 `classes2.dex`、`libanima.so` 与既有只读反汇编样本一致。
进一步调用点复核：ConfigStore 使用按模型/名称组织的 SharedPreferences JSON，
History 枚举文件与 JSON 索引，HistoryBackup 使用 ZipOutputStream 和 ContentResolver，
日志导出先创建缓存文件。本轮借鉴操作分层，Kiyori 仍使用自己的私有预设和结果合同，
不声称兼容参考软件的预设、索引或备份格式。

| 参考步骤 | 截图可见发现 | 本工程实施 |
| --- | --- | --- |
| 1 首页选档 | 模型卡与可刷新内存信息清楚，首页内容较长 | 保留三页导航，模型状态与资源信息集中，生成主操作固定在页面底部 |
| 2 工作台 | 预览、提示词、参数分组；长尺寸列表占屏 | 增加作品预览区与历史入口，提示词与参数分组，尺寸只显示当前引擎支持的512×512 |
| 3 参数复用 | 随机种子、存取配置入口可见 | 提供显式保存/读取本机预设、随机种子、CPU线程选项；请求使用点击时快照 |
| 4 设置管理 | 历史、日志、模型文件入口分明 | 复用结果仓库展示历史、读取原参数；诊断刷新/复制/导出及设备内存刷新 |
| 5 能力边界 | 1MP、低内存和Root开关依赖专用引擎 | 不增加虚假开关或强制装载；Harem仍按独立适配计划推进 |

这是用户截图与静态包参考分析，不是对参考软件现场交互或无障碍的完整审计。
新增预设仅在用户显式保存时写入应用私有配置；历史复用现有 `AnimaResultStore`，
不新增图片数据源、不删除作品。扩展验证覆盖预设损坏/参数边界、历史排序与参数读取、
固定主操作、三页重组及大字体；完成后重新构建APK，不沿用参考加入前的构建结论。

### 本轮验证结果

- 定向 JVM 回归：`:app:testDebugUnitTest --tests '*Anima*Test' --tests '*KiyoriLogFileOperationsTest'`
  共50项，49通过、1项显式5GB实验包输入检查按环境条件跳过，0失败/错误。
  覆盖异常链/数字码/脱敏/完整事件限长、worker终态、预设损坏、历史排序与大小边界，
  以及合法提示词JSON转义膨胀、目录枚举失败。最终日志：
  `work/anima/ui-reference-tests-20261024-10.log`。
- 实际生产页面宿主渲染：320/360/800宽度与1.0/1.5字体组合；生成主按钮留在视口内，
  日志跳转、真实日志队列读取及剪贴板复制通过。宿主用可控帧时钟驱动重组，
  表单几何和诊断工作流分别断言，不把视口外未放置节点的零矩形当输入宽度。
  错误态是测试注入的投影，不代表手机实际返回Neuron状态8；预览位于
  `apps/android/build/outputs/anima-layout-qa/`，不提交截图或参考APK。
- 串行 `:app:assembleDebug --no-daemon --console=plain` 成功；JDK为工具链指定的27+35。
  版本固定 `0.1.0 / 1`，实际APK为607446340字节，SHA-256
  `358700e2aec2a3bd18745a67c812070a02a1c6e78046863ead71c7fa66b0cc17`。
  DEX中已核对新诊断、工作台预设、历史入口及失败阶段字段，避免误交付旧APK。
- `audit_android.py` 对实际APK审计通过：签名锚点、v2签名、ELF/ZIP 16KiB对齐、JNI/DEX、
  系统Neuron可选依赖及worker/传输接线；报告：
  `work/anima/android-debug-audit-ui-reference-20261024-01.json`，`deviceVerified=false`。
- 文档检查589个文件、0问题；用户指南与架构合同同步，根README和模型身份未修改。

当前交付为UI、操作和诊断链的本地实现/验证。MT6991真机出图、SAF导出现场、
画质、速度、内存峰值与温度仍为 `verification_pending`；截图中通用错误的根因未知。
下一步是用户更新本轮APK后手动重现一次，从错误卡进入日志并刷新、复制或导出；
旧版丢失的异常不能恢复，已有两个实验模型无需因本轮UI/日志更新而重新导入。

## 2026-10-24 Harem 实际文本权重与数值接入续轮

起点 `main@4af3e611c85bd10b6b836d8f3a87754b97af5fbb`，工作区干净。
沿用提交推送授权；本轮只构建 APK，不安装或操作手机。

1. 固定完整 ATXW 的公开文件身份、428 个名称与形状；按需读取 FP16 tensor 和
   embedding 行，不把 1.46 GB 文件整体转为 FP32，也不修改既有 source lock。
2. 用实际 Harem 权重运行 Qwen 与 Adapter 宿主参考。Qwen 对照独立上游条件；
   Adapter 对照独立算子实现，不能沿用数值不同的官方 Turbo Adapter。
   输出显式固定为 256 token，超长拒绝；不擅自裁剪或宣称匹配封闭应用。
3. 原生文本文件合同增加显式 FP16/BF16 存储类型、256/512 context 长度；
   默认值保留现有 schema 1 的 BF16/512 行为。穷举存储解码并验证原生 MNN 回归。
4. 定向测试、源码身份审阅、串行 Debug 构建和实际 APK 审计后，提交并推送 main。
   本阶段不开放尚缺量化执行、采样和模型安装合同的 Harem 下载/生成入口。

风险与回滚：FP16 与 BF16 的字节长度相同，不能凭尺寸猜类型；context 长度必须由
已验证图合同明确给出。新增字段保留旧默认值，拒绝未知类型与溢出，回滚点为本轮起点。
宿主数值一致不等于 Android/NPU、温度、速度或画质已验收，仍保留 `verification_pending`。

### 实际文本权重验证

- 完整 ATXW 的 310 个 Qwen tensor 与固定官方文本编码器逐值对照，显式 BF16→FP16
  后全部一致；118 个 Adapter tensor 中有 116 个与官方 Turbo 不同，共 15432184 个值不同。
  因此新增读取实际 Harem 权重的参考，不以官方 Adapter 的形状匹配代替内容匹配。
- 两组独立上游留出条件使用 Qwen 33/36 token、T5 38/7 token；实际 Harem Qwen 对照
  相对 RMSE 为 `8.613e-7 / 8.063e-7`，最大绝对误差 `7.058e-5 / 4.197e-5`。
  使用 Harem 实际 Adapter 权重的显式算子与独立 RMSNorm 路径输出一致，
  加权 context 为 `[1,256,1024]` 且尾部严格为零。报告：
  `work/anima/harem-text-reference-20261024-02/report.json`。
- 最初指定的旧夹具集合含空提示词的 Qwen padding ID，入口按既有非 padding 合同拒绝；
  未放宽断言或过滤后伪称整组通过。改用两组非空留出，新增测试明确覆盖 PAD 拒绝。
- 新增 7 组文本表/CPU 边界测试通过，含缺失、重复、错形状、前缀、超长、dtype、
  EOS、非有限值、乘法溢出及 256 token 满长度/零填充；既有 13 组容器测试通过。
  CI 仅纳入不依赖 Torch 的文本表测试，CPU 数值测试按固定参考环境独立执行。
- 原生存储穷举通过：两种格式共 128768 个有限位模式精确匹配独立算术参考，
  全部 2304 个非有限模式及未知类型拒绝。真实旧 MNN 图的 8 项数值回归通过，
  覆盖两组 Qwen/Adapter 条件、默认 BF16/512 与显式 FP16/256，尾部补零正确。
  最大相对 RMSE 为 `4.429e-6`，最大绝对误差为 `8.499e-4`。
  格式、context、超长和 Qwen/Adapter 中途取消共 5 项拒绝且不发布输出；
  报告：`work/anima/native-text-storage-20261024-01/report.json`。
  这些图使用既有官方权重，只证明存储/长度接口兼容，不认证 Harem MNN 权重或 Android 执行。
- 同一原生 probe 另行验证完整 embedding 中注入 FP16 NaN、embedding 截断两项，
  均在执行前拒绝且无输出；报告：
  `work/anima/harem-text-candidate-20261024-01/bad-embedding/report.json`。
- 串行 Debug 构建成功并正常退出（1 分 49 秒，240 个任务），实际包为 607446340 字节，
  SHA-256 `75011b82c9b45ffe421c753552b6e43c85f7fce077c18f08710408db852b8470`。
  签名、71 个原生库、16 KiB ELF/ZIP 对齐、JNI/DEX、系统 Neuron 声明及 worker 审计通过。
  `libMNNWrapper.so` 为 4346856 字节，包含新增存储/context 校验；版本仍为 `0.1.0 / 1`。
  构建日志及审计报告为 `work/anima/android-debug-*-harem-text-20261024-01.*`。
- 最终 16 份源码/测试/CI 文件与构建前摘要一致；精确交付清单为 19 份文件，
  不含 `work/`、权重、构建产物、私有配置或子模块变更。正式准备检查通过，
  文档 589 份、0 问题；新鲜克隆与远端 ref 在候选提交形成后核对。

本阶段仍为**部分完成**：Harem 宿主文本数学已有独立对照，原生 API 已明确 FP16/256；
schema 1 装载器继续请求既有 BF16/512，尚不接受 Harem 容器。下一步需导出实际 Harem
文本/Adapter 的 Android 图，核对量化路由、context mask、调制、采样与 VAE，再闭合安装合同。
真机出图、1MP、多档位质量与温度/性能仍为 `verification_pending`，本轮没有操作手机。

## 2026-10-24 Harem 容器与量化图接口续轮

起点 `main@ff233166c8f663c1793d9809eff880f40a411eb5`，工作区干净；继续既有提交推送授权，
不安装或操作手机。先落实 H1 的有界读取与边界核验，再进入量化执行和文本链，
不把容器读取通过升级为完整后端已实现。

1. 公开 NPUG 文件前缀确认了 operand、operation、输入/输出索引与常量 payload 边界；
   512 最终图有 8416 operand、3481 operation、70 输入、1 输出。其元数据结束偏移
   1306364 与公开 Neuron 8 manifest 的 stub 长度一致；仍需逐图对照。
2. 实现标准库离线容器读取与审计入口，限制计数、rank、乘积、偏移、量化参数、
   数据区、图依赖和文件身份；不读取整个 NPUG 权重到内存，不执行封闭参考引擎。
   ATXW 428 个张量的表结束于 10847，数据区 64 字节对齐至 10880，
   最后 FP16 tensor 与公开文件尺寸吻合。AMOD 的 8 步文件尺寸与
   `20 + 8 × (28 × 9 + 2) × 2048 × 2` 一致，语义路由另行证明。
3. 用合成坏文件检查截断、溢出、重叠、重复、无效量化和图依赖；真实公开元数据
   与 manifest stub、文件尺寸、边界签名交叉核验。输入与引用数据只放在 `work/`。
4. 运行定向检查、串行 Debug 构建、审计精确提交清单再推送；后续 Android 接入
   继续复用仓库、worker 和 lease，不新增下载或模型状态 owner。

风险：公开格式没有正式规范；从字节获得的结构必须保留证据与限制，未知类型、
布局或图版本明确拒绝。回滚为本轮起点，不改变现有 schema 1、用户模型或生成结果。

### 续轮实现与验证

- `harem_containers.py` 与 `inspect_harem.py` 实现离线有界解析和报告，支持显式声明总尺寸
  的元数据前缀。前缀报告明确 `complete_file=false`、`full_file_sha256=null`，不认证省略权重。
  清单检查拒绝重复键、错误目标、runtime major 与 stub 不符；没有读取 DLA 时不认证 DLA。
- 四张 512 图均解析通过，stub 分别为 1304888、1309772、1346852、1306364 字节，
  与公开 manifest 一致。前三张各 68 输入，最后一张 70 输入；四张均单输出。
  图间输出与后继输入的量化尺度逐项一致，但真实驱动 padding/数值尚未验证。
- ATXW 文本权重完整下载 1461438080 字节并校验公开 SHA-256
  `685e2d45d750068310a36a15de8c7b32b44312c1dc89dcaf1737bb321044e59e`；
  310 个 Qwen 与 118 个 Adapter tensor 的偏移、范围、形状和整文件大小核验通过。
  实际数值与采样尚未对照，不能直接替换当前按 BF16 读取的 embedding。
- ACTX、8 步 AMOD 和 32×32 RoPE 的完整文件哈希与公开目录一致；解析确认 context 为
  256×1024、调制为 28 层/2048 维，RoPE 是量化整数缓冲区，语义路由尚待独立数值对照。
- 新增 `NeuronByteGraph`，与既有运行时 loader 共用 API 生命周期，支持有界多 IO 原始字节
  借用、逐项 padded size 校验与输出重叠拒绝。真实 adapter 恢复/执行失败仍直接报错，
  不转换精度、补齐 padding 或替换设备。原 FP32 接口保留有限数值检查。
- 13 组容器定向测试通过；完整 mock ABI/既有后端回归共 7 个有效、70 个异常拒绝场景通过，
  包含 70 输入/双输出 int16、末尾 IO 错误、重复执行与句柄回收。报告：
  `work/anima/harem-byte-runtime-20261024-02/report.json`。mock 不代表真实 NPU 成功。
- Debug 构建成功并正常退出（2 分 25 秒）；APK 内 `libMNNWrapper.so` 实际含新增字节接口。
  APK 为 607446340 字节，SHA-256
  `d49316aecfd89ea8f6a18c63ee5b46fcaf30c74b93a76d043a8e3938ecef7cb2`，
  正式二进制审计通过，版本仍为 `0.1.0 / 1`，原生库仍为 71 个且符合 16 KiB 对齐。
  审计：`work/anima/android-debug-audit-harem-protocol-20261024-01.json`。
- 九份源码/测试/CI 配置摘要在最终定向检查与 Android 构建后保持一致；
  文档 589 份、0 问题。CI 纳入新增标准库测试；本地结果不表示远端 Actions 已执行。

本续轮仍为**部分完成**：已推进 H1 与底层量化 IO 接口，尚未完成 DLA 实际边界恢复、
文本/Adapter、调制、图间执行、采样、VAE 和 Android 模型安装合同。ModelScope Harem
仍不作为可执行模型开放。下一步按 H2 在宿主核对 FP16 文本链和量化图路由，不操作手机。

## 2026-10-24 下载、模型管理与界面改进计划

本轮起点为 `main@9e528ac7dff6b8b85d10837fd31f0d98f8d2efde`，工作区干净。
用户提供两张真实手机截图，要求优化 UI、配置下载源、一键下载、多档位与设置内模型管理，
明确授权本任务最终提交、推送 `origin/main`；不包含发布、安装 APK 或操作手机。

### 验收与边界

1. 生成页不重复堆叠模型全名；输入框占满容器，窄屏和大字体下操作能够换行。
   未安装、损坏、设备不支持和运行中的状态分别说明下一步；主操作有清晰名称。
2. 设置提供持久下载源、明确保存/恢复默认值及模型管理。地址校验拒绝明文 HTTP、
   用户信息、查询凭据和片段；镜像不能更换固定模型内容身份。
3. 模型状态仍由 `AnimaModelRepository` 发布，选择身份由同一 owner 持久管理；
   下载/导入/删除、并发互斥、取消、安装校验和 worker lease 复用原链。
4. 用户指定 ModelScope 是目录源。核对清单、版本、目标、哈希、文件格式和执行合同，
   不把 `.npug` 或其他分图的 `.dla` 当作现有 `.anima.zip` 安装包。
   明确区分“服务器有文件”和“本应用已适配”，不将下载完成等同于可以生图。
5. 定向覆盖下载源解析/保存、模型选择与未知 ID、错误状态及安装/传输回归；
   串行构建 Debug APK，核验实际产物和精确提交清单，推送后核对远端 ref。
   真机 NPU 出图、温度、速度、质量和 vivo 后台行为保留 `verification_pending`。

### 阶段、依赖和回滚

- **发现**：截图显示模型未安装、下载地址为空；prompt/seed 未填满宽度，模型全名重复，
  长卡片混合安装与说明，缺少下载源设置。审查仅覆盖生成/模型库两个静态状态，
  不声称已验收交互、深色模式或读屏。
- **外部合同**：公开 `aot/mt6991/manifest.json` 标注 `runtimeMajor=8`、`built=2026-09-26`；
  `manifest_np9.json` 是独立 Neuron 9 合同，不用于用户的 Neuron 8.2.26。
  `models/miaomiao8` 包含 NPUG、`text.bin`、modulation 和 RoPE；与当前 140 图、
  Qwen/Adapter/MNN schema 不同。README 为模板，Apache-2.0 元数据不覆盖上游模型许可，
  也不能据此推断封闭运行引擎的再分发权。
- **实现**：落地原生 Material 生成/模型库/设置及持久配置，保持稳定路由；
  同步用户指南、运行合同。外部档位接入以可复核输入输出协议为依赖，不伪造可用状态。
- **交付**：回滚点为本轮起点提交；新增配置键不迁移、删除已有模型或结果。
  仅提交本任务源码、测试和权威文档，排除 `work/`、模型和运行产物。

### 本轮核实与剩余依赖

公开 [MT6991 Neuron 8 清单](https://www.modelscope.cn/models/ledi123456789/anima-npu-dimensity9400/resolve/master/aot/mt6991/manifest.json)
与 [模型目录](https://www.modelscope.cn/models/ledi123456789/anima-npu-dimensity9400/resolve/master/models)
已在 2026-10-24 读取。Range 请求分别返回 `NPUG`、`ATXW`、`AMOD`、`ACTX` 版本 1 文件头；
`ctx.bin` 声明 256×1024、`modsq16s4_4032_8.bin` 声明 8 步、2048 维、28 层。
这些仅证明容器与结构不同，不能据此推断完整量化输入输出和路由已明确。
参考 APK 的 DEX 与 native 导出只在 `work/` 只读研究，未复制封闭引擎到产品。

Harem 仍需独立完成：NPUG tensor/操作元数据与 DLA 边界一致性、每个档位的图路由、
量化尺度/零点/布局、ATXW 文本/Adapter 对照、AMOD 步长与宿主采样、RoPE 与 canvas、
VAE 路由/尺寸，以及真实 Neuron 8.2.26 的恢复执行和质量/内存/温度验收。
本轮不能把参考档位的展示或默认下载源配置标记为这些能力已完成。

### 2026-10-24 界面与设置交付证据

本轮状态为**部分完成**：生成、模型库、设置三个页面及应用设置入口已实现，
下载源与模型选择由唯一仓库持久保存；用户指定 Harem 目录的执行后端仍未实现，
默认源当前不能一键安装为可用模型。五个参考档位标记为待适配，不混入支持目录。
兼容本工程冻结归档的自定义目录可以按选定模型拼接文件名并进入既有下载/安装链，
其真实网络端到端下载本轮未验收；临时完整镜像地址不持久保存。

- 修复共享 `KiyoriCompactTextField` 的装饰布局按标签宽度收缩问题，使描边与编辑区同宽；
  prompt、种子和下载源输入不再呈现截图中的窄框。保留编辑、焦点、密码、错误和禁用状态。
- 生成页使用简短模型卡片、完整宽度 prompt、8/12 步和折叠种子参数；安装与运行状态、
  进度和取消入口可见。设置提供源保存/恢复默认值、模型选择、导入、下载、删除及存储说明。
- 镜像下载已知长度不匹配时在传输前拒绝；未知长度仍逐块限制并做最终哈希校验。
  页面导航取消正确传播协程取消，避免误报生图或导出失败。
- 最终定向 JVM/Compose 检查共 62 项：61 通过、1 跳过、0 失败、0 错误；跳过项需要显式提供
  实际大模型包，本轮没有重跑该安装现场。测试范围覆盖 Anima 数据层、传输服务、下载器、
  设置搜索/返回导航和公共输入框；18 份源码、测试及配置在测试前后和 APK 构建后哈希一致。
  报告：`work/anima/anima-settings-tests-20261024-05/report.json`。
- 实际宿主渲染检查覆盖 320/360/800 dp 与最高 1.5 倍字体，共五个生成/设置画面，
  输出位于 `apps/android/build/outputs/anima-layout-qa/`。这是 Robolectric 证据，
  不代表 vivo 手机界面、深色模式、读屏或 NPU 执行已验收。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 正常退出，耗时 4 分 30 秒。
  实际产物为 `build/android/app/outputs/apk/debug/app-debug.apk`，607446340 字节，
  SHA-256 `baf3afe38b81d7465fbbb2aa74a554667552b224aa921cfabfe0a5ffe6716379`。
  版本保持 `com.kiyori` / `0.1.0` / `1`，ARM64、targetSdk 36。
- `tools/cross_platform/audit_android.py` 使用工具链 JDK 与既有证书锚核验通过：
  71 个原生库、16 KiB ZIP/ELF、C++ 闭包、JNI/DEX、隔离生图 worker、主进程 dataSync
  传输服务和可选系统 Neuron 运行时声明；不内置参考 APK 或厂商 Neuron 库。
  报告：`work/anima/android-debug-audit-anima-settings-20261024-01.json`。
- 文档检查 589 份文件、0 问题；正式准备检查通过。新增持久化 API 与字面量注册定向检查通过。
  全量架构检查曾报 47 项，包含已修复的本轮持久化注册；其余语音、主题与快照问题未在本轮
  扩展处理，不能把定向通过写成全量架构通过。
- 用户随后明确选择“本轮只构建 APK，暂不操作手机”。本轮未安装、导入模型或执行手机计算，
  真实 NPU 出图、速度、峰值内存、温度和稳定性均为 `verification_pending`。

下一阶段按运行合同中的 H0–H6 顺序推进 Harem 协议与独立执行后端；首先冻结 manifest
与文件身份、核对 tensor/图路由和 256 token 文本链，再实现单一 512 档，最后扩大档位。
真机阶段需要另行取得设备操作授权。回滚代码以本轮起点为界，不删除用户模型和已生成作品。

### 2026-10-24 原量化矩阵的独立收尾

此前后台批次已结束。本轮合并显式目录并重新逐项核验，得到 12 条提示词×3 seeds 的
36/36 FP32 与 W8A16 宿主配对，缺失与未判定校准重合项均为空；case 2 与校准重合，
其余 35 项按实际 tensor 排除重合。报告明确 `quality_accepted=false`、`device_executed=false`、
`manual_review_verified=false`；完成矩阵不等于整体语义或手机质量验收。

- 证据：`work/anima/quality-aggregate-36-cases-20261024-01/report.json`，SHA-256
  `990677022628f40b5342fcb350187ea3499cd1f8812141f6f64ba266d572f60a`；显式清单 SHA-256
  `1126617a0cd59dd2a80e664f908250006f042ac5cfc9b5557ffe0ec10534ae86`。
- 重算 latent relative RMSE 范围 0.077260–0.645725，中位数 0.242355；归一化 RGB PSNR
  范围 11.307–29.439 dB，中位数 20.101 dB。这是量化误差观测，不作为质量通过阈值。

页内导航：[任务契约](#任务契约与当前状态) · [事实与未知项](#事实选择与未知项) ·
[架构与所有权](#架构与所有权计划) · [阶段与验收](#阶段与验收) ·
[实施证据](#2026-10-21-实施与本地证据)

## 任务契约与当前状态

- 目标：在工具箱提供名为“Anima本地生图”的 Android 本地文生图工具，首个目标为
  MT6991（天玑 9400/9400+），在 NPU 执行经质量、内存和稳定性验证的 Anima 图。
- 用户设备输入：vivo V2507A、Android 16/API 36、Neuron 8.2.26、可用内存约 4519 MB。
  这是用户提供的探针快照，尚未由本工程在设备上复测；能加载库、枚举设备不等于推理成功。
- 范围：可复现的来源/转换/量化/编译链，Turbo LoRA 配方，用户下载与删除模型，任务
  生命周期、结果保存和诊断。速度、质量、稳定性分别提供证据。
- 非目标：首轮不做图生图、ControlNet、修复/放大、多生成并发、非 MT6991 芯片；不修改
  ComfyUI 或参考 APK，不复制封闭引擎和来源不明的编译模型。
- 首轮授权：2026-10-21 用户在先行评估后要求正式开始。当时允许本地工程实施和验证，
  未含提交、推送、发布或手机操作；2026-10-24 提交推送授权见本页顶部。产品版本保持 `0.1.0` / `1`。
- 起点：`main`，`d8ee962723295f1219617e6d90d831a00ce58397`，工作区干净。
- 状态：`in_progress`。P1 已完成来源校验、真实投影编译、完整 block/28 层 DiT/文本 Adapter 的 FP32 参考与独立对照、桌面采样/VAE 图片闭环、显式 TANH 的混合 W8A16 AOT，以及 FP32 原生层与 NPU 分支的宿主验证；
  真实 8 步轨迹已完成 28 层范围校准、固定尺度自由采样与图片对照；完整 DiT AOT
  开发制品已编译并审计。最新 Turbo v1.1 原三分支 AOT 已完成；范围审计发现
  图内 Q/K 平方的 FP16 风险，五分支 FP32 Q/K 方案已独立冻结校准，140 图编译与
  两条留出量化轨迹均已完成；固定 512/T=1 VAE 与完整 Qwen 的实际 MNN CPU 对照通过。
  Rust tokenizer 的 38 条独立语料与真实 JVM JNI 对照通过，Adapter 七个 ONNX 图对照通过；
  Android tokenizer APK 构建及审计通过；MNN Adapter 双条件与取消检查通过，完整实验模型包已装配并审计。
  Qwen→Adapter 串联与重构 VAE 数值检查通过。模型仓库六项定向测试通过，包含实际 5.22 GB 包安装、取消、lease、损坏检测及删除。
  产品接线已覆盖工具箱页面、模型导入/镜像下载、隔离 worker、前台服务、取消及 PNG 保存/导出；
  完整 Android Debug 构建、71 个原生库的 16 KiB 对齐/JNI/DEX/签名及二进制 Manifest 审计通过；37项定向 JVM 测试通过（原29项、协调器3项、模型仓库命令4项、新配方清单1项），包含第二个实际大包安装回归，尚不将接线视为设备成功。提示词语义质量、真机恢复/执行、速度、峰值内存及温度仍 `verification_pending`；P2–P4 尚有现场验收未完成。

## 事实、选择与未知项

2026-10-21 已核对本机 local-dream、玑绘 0.9.9 build 360 的静态结构、ComfyUI 模型和
公开上游元数据。local-dream 的 Anima 后端采用 Qualcomm QNN HTP，不能直接用于
MediaTek。玑绘是独立参考，静态导出有 Neuron adapter、模型分片、低内存阶段释放等路径，
没有据此取得其源代码、构建过程或模型重分发许可。

Google LiteRT 2.3.0 的固定提交公开指向 NeuroPilot SDK 归档；其 MediaTek 适配器提供
MT6991 AOT 路径。本轮使用其公开 C API 独立写编译探针，不复制第三方头文件/库到源码。
官方参考见 [SDK 来源](https://github.com/google-ai-edge/LiteRT/blob/4352e261d3f1b3cda00345db5dbd75859d3bf0d3/third_party/neuro_pilot/workspace.bzl)、
[AOT 编译](https://github.com/google-ai-edge/LiteRT/blob/4352e261d3f1b3cda00345db5dbd75859d3bf0d3/litert/vendors/mediatek/compiler/compile_model.cc)。

“最新”按架构和可验证兼容性表达。首个工程切片冻结官方 Anima 2B，不把 2.9B/3.8B
当成相同图；更大模型的支持范围保持后续评估。以下配方互相独立：

| 配方 | 用途 | 当前证据 |
| --- | --- | --- |
| 官方 Turbo v1.1 高精度源 → 本工程 W8A16 | 最新 2B Turbo 候选 | 来源、685 张量映射、独立文本/Adapter/28 层 DiT 与真实 FP32 采样通过；原三分支有 FP16 Q/K 风险；新五分支独立校准、140 图 AOT 审计和两条留出量化对照通过，整体质量与设备执行未验收 |
| 官方 Base v1.0 + Turbo LoRA v0.2 → 本工程 W8A16 | 验证真实 LoRA 合并链 | 685 个 Base tensor、508 个 LoRA 目标逐项匹配，rank 均为32；两条FP32轨迹冻结校准、140图AOT、Adapter MNN数值、217文件包及独立审计/Android合同/实际安装通过；真机与整体质量未验收 |
| Silvermoon 2.9B / 3.8B | 后续架构和内存实验 | 不由 2B 的通过结果推定兼容 |

上游模型见 [Anima](https://huggingface.co/circlestone-labs/Anima)、
[官方 LoRA](https://huggingface.co/circlestone-labs/Anima-Official-LoRAs)。冻结信息由
[`source_lock.json`](../../../tools/anima/source_lock.json) 唯一维护。GGUF/桌面 INT8 ConvRot
不能直接作为 Neuron 图；转换从合法高精度源开始，不二次反量化再量化。

首个 LoRA 路径是离线预合并包：用户下载的是注明来源、强度、量化和编译版本的独立包。
手机任意导入/切换强度仍属于用户目标的待定能力，尚未实现，不能以预合并宣称支持动态
LoRA。后续需验证显式 A/B 图输入或公开权重更新接口；不修改封闭 DLA 权重。Turbo
完整模型不默认再叠加 Turbo LoRA。

## 架构与所有权计划

详细合同见 [Anima 运行合同](../../doc-src/architecture/anima_local_generation.md)。
以下 Android 组合已接入工具箱，设备执行仍待验证。

```mermaid
flowchart TD
    UI[工具箱与 AI 抽屉入口] --> Plugin[NativeCapabilityPlugin]
    Plugin --> Coordinator[AnimaGenerationCoordinator]
    UI --> Models[AnimaModelRepository]
    Coordinator --> Worker[非导出 anima worker 与 Binder]
    Worker --> Engine[C++ AnimaEngine]
    Engine --> Runtime[公开 LiteRT / 系统 Neuron adapter]
    Runtime --> Hardware[MT6991 MDLA / MVPU]
    Models --> Download[现有下载与代理 owner]
    Models --> Files[私有模型文件与 lease]
    Coordinator --> Output[现有产物存储与导出 owner]
```

| 层 | 职责与不变量 |
| --- | --- |
| 插件与路由 | 复用 `PluginRegistry`、`ToolboxCatalog` 和来源返回；稳定 ID 计划为 `toolbox.anima_local_generation`；注册不加载模型 |
| Coordinator | 唯一持久任务状态和串行调度 owner；冻结模型、prompt、seed、尺寸、步数、CFG、采样器；页面重建不重跑 |
| ModelRepository | 唯一模型清单、安装事务和共享文件引用 owner；下载前校验兼容性/空间，最终哈希通过后原子安装 |
| worker / native | 主进程隔离 NPU 崩溃；JNI/Binder 有界数据传递，显式取消和释放；Android 16 生命周期与 FGS 用途单独验收 |
| 网络与存储 | 复用 KiyoriPaths、产物存储、代理配置和下载传输；生成离线，不发送 prompt/原图；不创建平行下载或历史真相 |

模型包清单至少包含 schema、架构/层数、上游 revision/哈希/许可、LoRA recipe、权重与激活
精度、SoC、Neuron/编译器/插件版本、固定 shape 桶、图 I/O、分片、文件哈希、磁盘/内存
估计、采样参数与已验收能力。来源清单与内容哈希分离；缓存键覆盖上述编译输入及驱动
指纹，OTA 后重新检查，不能只按 `.dla` 文件名复用。

下载状态计划为 Queued → Downloading → Verifying → Installing → Installed，暂停、失败、
取消各自记录。断点恢复验证 ETag/Range，最终始终核对整文件 SHA-256。先下载 `.part`，
同卷原子提交；缺少空间、断电和摘要错误不能留下“已安装”。生成持有模型 lease 时拒绝
删除；共享编码器/VAE 按引用计数删除，展示实际可回收空间。删除模型、缓存和输出图片
是三个不同操作，失败可恢复。

生成状态计划为 Queued → Preparing → Loading → Encoding → Denoising → Decoding →
Saving → Succeeded；Cancelling、Cancelled、Failed、Interrupted 分开。成功要求 native
终态、可解码输出和原子保存同时满足。取消在图/步边界确认；驱动调用超时不得假报已释放。
worker 死亡不自动重试。禁止静默切 CPU、云端、分辨率或另一模型。

首个质量候选是 W8A16 按输出通道量化，敏感归一化、attention、VAE 精度由校准和数值
证据决定。低内存时按文本编码、DiT、VAE 阶段释放；512 通过后再验证 768 和横竖桶。
不根据物理总内存宣称 4519 MB 当前余量足够；记录 host、worker、native/DMA 可观测
内存范围。热状态严重时在安全边界停止，不把电池温度当作芯片温度。

## 阶段与验收

| 阶段 | 工作与退出条件 | 状态 |
| --- | --- | --- |
| P0 评估 | 参考工程/APK 静态研究、公开来源、机型约束与方案 | 已完成调查；不能替代真机推理证明 |
| P1 编译链 | 固定来源、LoRA 校验与合并、核心算子/完整 block、校准/量化、AOT；单块数值误差可接受 | Turbo 与 Base+LoRA 各自140图五分区 AOT；CPU组件数值、215/217文件完整包和独立审计通过，整体图像质量未验收 |
| P2 512 真机闭环 | 自有探针加载/恢复图，完整 tokenizer/文本编码/DiT/VAE/FlowMatch；Base+LoRA 与 Turbo v1.1 分别验收；真实执行设备证据 | 原生/JNI 完整链已接线并构建；真实手机恢复/执行仍待验证，手机操作需明确授权 |
| P3 产品集成 | 插件、生成/模型库/诊断、worker、模型及结果持久状态、下载/取消/校验/删除、结果保存、错误恢复 | 已实施与定向验证；只恢复最近作品，未做完整历史列表、下载断点续传或进程重启后自动重提生成；真实界面/生命周期仍待验证 |
| P4 性能与质量 | 768/横竖桶、低内存分片、量化对照、连续测试、盲评、OTA/缓存与 APK native 共存 | 512 宿主成对质量子集运行中；其他尺寸、手机资源/连续生成及盲评未验收，不发布无报告档位 |
| 动态 LoRA / 大模型 | 显式确认交付形态；0/0.5/1 强度、切换/恢复/错误架构/rank、量化后质量；大模型独立内存与图验证 | 待研究，预合并结果不能代替 |

质量基线使用 12 组 prompt × 3 seeds，与同一源模型/采样配置的桌面高精度参考比较；先比
文本编码/单步，再比全图。覆盖人物/手部/背景/长文本/画风/宽高比，记录语义与缺陷盲评，
不以相似度代替人工质量结论。当前没有承诺具体出图秒数。

性能记录冷启动、图恢复/首次编译、文本编码、分片/每步、VAE、保存、端到端的原始样本
和 P50/P95。每配置从 1 次冒烟、5 次热运行、10 次连续生成起步；升温终止/冷却并记录。
异常覆盖下载与生成时磁盘耗尽、损坏文件、系统杀进程、Binder death、取消、内存不足、
热状态变化和重启恢复。native 验证同时覆盖 16 KiB ELF/ZIP、JNI 寿命、C++ 符号与现有
MNN/llama/播放器装载共存。

## 2026-10-22 夜间连续开发 Goal 修订

用户要求重新核对进度、完善 Goal，并在平台五小时额度窗口内持续自主开发，不在普通
阶段节点暂停等待。正式 Goal 已重新设置为 `active`，不设 token 预算；平台额度与终止
不由工程控制，不以额度接近耗尽代替完成。阶段依赖与交付如下，日期延续不重置任务。

| 顺序 | 实施内容与依赖 | 交付和验收证据 | 当前状态 |
| --- | --- | --- | --- |
| A：稳固模型链 | 保留五分区 140 图、冻结校准和来源锁；修复 MNN VAE 图丢失，补齐完整文本/Adapter 和采样前后处理；先 FP32 数值再评估压缩 | 两组真实 latent/文本输入与 ComfyUI 逐阶段对照；失败日志保留；完整模型包清单及独立摘要/边界审计 | 两配方各自140图与完整实验包已审计；组件CPU数值通过，整体质量及设备继续验证 |
| B：原生与安装包 | A 的边界稳定后复用现有 MNN owner 和单一 Neuron 核心；显式 manifest loader、逐片释放、串行任务、取消和原子产物 | C++/JNI 合同、错误/取消/句柄生存期检查，arm64/16 KiB 链接；完整输入到图片的本地可回放报告 | 已实现；CPU 串联、APK09 双模型完整构建及增强审计通过；Qwen added-token 边界修复及 6 接受/34 拒绝原生检查通过；新阶段内存生存期由 CPU04 编译/对照覆盖，手机仍未运行 |
| C：工具箱与模型管理 | 复用插件、路由、代理下载、私有存储和产物 owner；隔离 worker 与持久模型/结果状态；模型下载/校验/安装/lease/删除 | 页面不重启任务、下载损坏不安装、生成期间不删除、重启恢复/失败可诊断；Debug APK 和实际内容审计 | 已实现；37项定向测试通过，含两配方合同与实际第二包；SAF身份冻结、恢复等待与报忙已覆盖，手机界面与系统生命周期仍待验证 |
| D：真实设备与质量 | 完整链与兼容性预检后，用实际授权设备验证 Neuron 8.2.26 恢复/执行；质量矩阵和资源测试分别验收 | 明确实际执行设备、冷/热耗时、内存、温度、连续生成、取消/进程死亡；12 prompt × 3 seed 对照与盲评 | 512 成对宿主质量子集运行中；手机未执行，无安装/操作授权，不虚构测量 |

关键选择：NPU 仅承担已编译且可审计的 DiT 图，FP32 host 计算边界是显式数学分区，
不能把 CPU 文本/VAE 冒充 NPU；系统不提供所需后端时明确失败，不自动换 GPU/CPU
生成。模型包区分 Turbo v1.1 与 Base+Turbo LoRA 预合并配方，动态 LoRA 与更大
架构另行验证。优先满足 MT6991、512/T=1 单图闭环，再新增分辨率桶。

风险与恢复：转换器成功退出仍可能丢图，必须检查真实输出；设备驱动/编译器版本和
linker namespace 兼容性不能由宿主证明；约 4.5 GB 可用内存要求分阶段/分片生存期。
所有试验输出进 `work/anima`，失败目录保留；源码变更独立、没有数据迁移，未提交
推送、不覆盖现有模型/参考工程。后续 APK 如仍未含完整功能，必须继续明确标记。

## 2026-10-21 实施与本地证据

实现入口：[工程工具](../../../tools/anima/README.md)、
[Python 校验与编排](../../../tools/anima/anima_toolchain.py)、
[自有 C++ 编译探针](../../../tools/anima/compile_projection.cpp)、
[回归测试](../../../ci/test/test_anima_toolchain.py)。

已验证 SDK 归档 `66646832` 字节及 SHA-256，准备器只物化四个锁定宿主文件和 SONAME
别名。没有打包 APK 提取库或公开仓库中来源不明的编译模型，没有修改参考工程。

真实实验取 Base 的第 0 层 self-attention Q 投影（2048×2048），在 FP32 合并 Turbo
LoRA v0.2，再建立 `[1024,2048]` W8A16 fully-connected 图。激活尺度仅为编译实验常量，
尚未校准。宿主编译器报告 **8.2.30**；手机快照为 **8.2.26**，同为 v8 不能推定恢复兼容。

| 实验 | 权重相对 RMSE | 图支持/编译 | 制品 |
| --- | --- | --- | --- |
| 整张量对照 | 0.224064（约 22.4%） | 通过 | 4199032 字节 |
| 按输出通道 | 0.01715274585（约 1.72%） | 通过 | 4229232 字节 |

按通道最终实验的本机证据目录为 `work/anima/projection-turbo-channel-04/`，报告包含
实际命令、来源、native 版本、五处独立合并采样检查与 DLA 哈希。当前制品 SHA-256：
`596892083ec97a035aee7e3c2b0b16059d06b35106c73cedf405bd36be6cec91`。
这些是权重误差和宿主编译证据，不是图片质量或 NPU 耗时；未承诺逐字节可重复编译。

宿主日志有 MVPU/OpenCL 驱动缺失诊断。MDLA 候选图的编译成功不证明全图没有 CPU
分区；必须在手机记录恢复、实际执行设备、输出数值和内存。完整 block 的设备数值、
文本编码器、VAE、FlowMatch、分片边界及动态 LoRA 均保留 `verification_pending`。

另已实现完整 block 的自有 FP32 参考，使用真实 20 个 tensor 与 Turbo LoRA，输入为
1024 个图像 token、512 个上下文 token。固定 seed 的合成输入上静态导出重放与 FP32
参考一致；只量化矩阵权重再反量化的 block 输出 relative RMSE 为 **0.0180708952**。
它不是 W8A16 激活/NPU误差，也不是实际 prompt 的校准或图像质量结论。证据目录：
`work/anima/block0-reference-02/`，静态中间图 `block.pt2` 为 288068081 字节，SHA-256 为
`de6cabfeec4e5cbfc9ab0e98e7543cf2adb4f7450d82a89ded93f0522f38967c`。

进一步增加 [Neuron 基础图](../../../tools/anima/neuron_graph.py)、
[完整 block 编排](../../../tools/anima/compile_block.py)、
[通用宿主编译器](../../../tools/anima/compile_graph.cpp) 与
[图测试](../../../tools/anima/test_neuron_graph.py)。LayerNorm/RMSNorm、AdaLN、RoPE 和
attention 显式展开；相同真实权重与合成夹具上，159 算子 FP32 重放相对参考误差为
`2.28152004e-7`。原 ERF GELU 是支持查询唯一拒绝的操作，工具保留失败，不自动替换。

以下两个成功实验均由调用方显式选择 TANH GELU；其相对原 ERF block 的输出 RMSE
为 `3.92859220e-5`。浮点图请求 FP16 relaxation；未在宿主执行 DLA。

| 完整 block 实验 | 图支持/编译 | 制品 | 证据目录 |
| --- | --- | --- | --- |
| 浮点源 + TANH | 159/159，通过 | 138541814 字节 | `work/anima/block0-neuron-tanh-01/` |
| 16 个 FC W8A16 + 浮点归一化/attention + TANH | 191/191，通过 | 70027328 字节 | `work/anima/block0-neuron-w8a16-01/` |

混合 W8A16 制品 SHA-256 为
`fd45ef3664375fdd2084a2fea6aeeb3f1c1c13c8a9e0fb847b876314668a4535`。
每个 FC 使用 INT8 按输出通道权重、INT16 对称输入/输出与按通道 INT32 bias，并显式
quantize/dequantize。尺度来自同一组合成输入的范围 × 1.1 headroom；宿主模拟相对原
ERF block 输出 RMSE 为 `0.0180544779`，32 个量化边界的 clipping 均为 0。这是单组合成
夹具的编译与数值实验，未覆盖真实 prompt 分布、定点累加、设备 FP16 或全层误差积累，
不构成质量验收或可发布量化参数。日志中的 per-channel zero point 警告和宿主 MVPU/OpenCL
诊断完整保留，仍需真实设备恢复与执行证据。

补查完整 DiT 时发现精度约束：本机 ComfyUI 提交
`8f04fd6ecf4a548937971e840af2a985529fab76` 的 `comfy/ldm/cosmos/predict2.py`
明确保留 FP32 residual stream，并在 attention/MLP 前转换 compute dtype。该文件 SHA-256
为 `ed9e8fde76422040f749516d994b90af4db062ac2e5f20874f2e314d83cfe61d`。
关闭 relaxation 后重编完整混合图，140/191 个操作被当前宿主拒绝，日志明确包含
`MDLA: Cannot support Float32 input/output`；没有最终 DLA 或成功报告，证据目录为
`work/anima/block0-neuron-w8a16-strict-01/`。本机缺少 MVPU 宿主驱动，不能据此断言
手机 MVPU 的能力，也不能把关闭 relaxation 的支持失败绕过为 FP16 成功。

因此完整 block 工具现在默认关闭 FP16 relaxation，必须显式传
`--allow-fp16-relaxation` 才允许上述覆盖实验。最终方案需比较：应用原生层显式保存
FP32 残差、归一化/调制与 gate 累加，NPU 执行 attention/MLP 重计算分支；或者取得可验证
的系统 MVPU 高精度路径。前者是待验证的固定混合执行方案，需要单独测量三路图调用、
数据往返和 native 计算成本，不是运行失败后自动切换 CPU。后者缺少可用宿主/真机证据。
两者都不以当前 AOT 成功或合成误差取代全模型质量验收。

已进一步实现固定的 `host-fp32` 分区：复用完整图的依赖闭包提取 self-attention、
cross-attention、MLP，原生层保留 FP32 调制、LayerNorm、gate 与残差。10 个重计算 FC
在 NPU 图中按通道 W8A16，6 个调制 FC 保持 FP32；不会在失败后自动切换方案。
`work/anima/block0-host-native-02/` 三个图分别 59、43、11 个算子，全部支持并编译，
DLA 合计 `63443944` 字节；六个 FP32 宿主矩阵 `25165824` 字节。父级报告记录各分支与
宿主文件哈希，当前还是内部实验，未打包成可安装完整模型。

同一组合成输入上，浮点分区重放与原 block 输出相同；量化分支模拟相对 ERF block 的
RMSE 为 `0.0179956928`。C++ 数据层使用真实调制权重，调制/归一化相对参考误差约
`2.4e-7` 至 `2.9e-7`；与同一量化分支组合后的整块输出相对宿主组合误差为
`0.000128893475`，最大绝对差 `0.0542374`。该差异包含累加顺序与量化阈值敏感性，
不是 NPU 误差。90000 大残差、±1000 embedding 与四种坏文件拒绝通过。
独立 C++ API 场景进一步覆盖正常调用和 alias/维度/形状/非有限值拒绝。

[`host_kernels.cpp`](../../../tools/anima/host_kernels.cpp) 是无 SDK 依赖的 C++17 核心，
LayerNorm 统计用 double，数据/线性/gate 保持 FP32；宿主 ELF `DT_NEEDED` 核对未链接
Neuron。NDK 30 以 Android 26/AArch64 编译 `host-kernels-arm64-01.o` 成功，只证明编译
兼容，尚未连接 Android worker/JNI 或运行手机。首次原生实验遇到 WSL UTF-16 诊断和
英文输出混编码，保留失败目录，依赖检查改为直接读取 ELF 表后通过。

分区每 block 需要三次 NPU 调用；当前 FP32 图 I/O 名义合计 `52953088` 字节（50.5 MiB），
不能当成实测 DMA/拷贝量。真正缓冲复用、调制缓存、调用开销、全层峰值内存和数值积累
仍需后续验证；不根据这组通过结果宣称手机速度或质量已达到目标。

内部图格式升级为 `ANIMANG2`，显式保存量化参数；旧实验文件留在原目录，当前工具
拒绝旧 magic。投影与完整图复用同一 `NeuronHostCompiler`；重构后重新执行真实投影，
`work/anima/projection-turbo-channel-05/` 的编译、独立合并采样与权重误差核对通过。

定向标准库回归 14 项、可选 CPU 数学参考测试 4 项、图测试 7 项、分区测试 7 项通过；命令见工程工具说明。
文档检查 586 文件、0 问题；正式准备检查通过。最终完整 Debug APK 构建成功（240 个任务，
20 执行、220 up-to-date）；重核最终 APK 哈希与独立审计一致，71 个 native 库的 ELF 对齐、ZIP 16 KiB、C++
闭包、JNI、身份与 V2 签名均核验。APK 为 `590729246` 字节，SHA-256 为
`f7a8740168265c3cb9b20d8fd2177c41f74ea421e9f79eb43200a25266b58933`。
它是工程验证 APK，未包含可用 Anima 页面或手机生图引擎。
完整 block 增量后再次执行相同完整 Debug 构建，结果仍为 48 秒、240 个任务；新审计报告
`work/anima/android-debug-audit-block-20261021.json` 与上述最终 APK 大小/哈希一致，全部
native、16 KiB、身份和签名检查通过。
FP32/NPU 分区与 C++ 核心增量后，最终完整 Debug 构建为 47 秒、240 个任务；
`work/anima/android-debug-audit-host-20261021.json` 再次核验上述 APK，大小/哈希、71 个
native 库、16 KiB、C++ 闭包、JNI、身份及可信签名通过。该 APK 仍未集成 Anima 引擎。

签名锚点从现有 Gradle signingReport 的 keystore 配置及可信历史审计独立确认；本机 Debug
变体沿用现有 Kiyori 签名，未改为普通 Android debug key。APK 和模型运行设备验收均未执行。

完整 28 层 FP32 DiT 参考已实现，真实 Base + Turbo LoRA 在 512 对应 latent、1024 图像
token、512 合成上下文 token、timestep=0.5 上完成前向。证据目录
`work/anima/dit-fp32-turbo-01/`，含逐层激活、真实权重读取/计算耗时与预测夹具。宿主耗时
21.6477 秒（含逐层读权重），不代表手机延迟。28 层均为有限值，最后 block 残差 absmax
37550.1797，最终预测 absmax 6.5019207；单组合成结果不能推定真实 prompt 的最坏范围。

独立对照使用 ComfyUI 自有 Python/torch 2.9.1+cu130 的 CPU 路径及真实 MiniTrainDIT、
Block、RoPE 与 attention，自有参考使用锁定 torch 2.14.1+cpu。两边共享 safetensors
读取和 FP32 LoRA 合并，前向计算独立；28 层预测 relative RMSE `4.36752502e-7`，最大
绝对差 `6.19888306e-6`，通过显式 `1e-5` relative RMSE 阈值。首次上游实验将非持久 RoPE
buffers 建在 meta 上导致失败，保留目录；修正仅 outer/RoPE 使用真实 CPU 构造后通过，
逐 block 仍流式加载。最终对照报告在 `work/anima/dit-upstream-turbo-03/comparison.json`。

同时核实真实架构：VAE 下采样为 8 倍，2×2 patch 后的总 token 缩放为 16 倍；官方空间
RoPE NTK 外推比例为 4。此前单 block 合成夹具的 ratio=1 只作算子覆盖，未作为真实模型
校准。新增五项测试覆盖输入/输出不同排列、标量时间/RoPE、完整 28 次调用和异常拒绝。
本轮合计 37 项定向测试通过；文档检查 586 文件、0 问题，正式准备与差异检查通过。
完整 Debug 构建 50 秒、240 任务（20 执行、220 up-to-date），最终 APK 哈希/大小仍与前述
一致；独立审计 `work/anima/android-debug-audit-dit-20261021.json` 核验 71 个 native 库、
16 KiB、JNI、C++ 闭包、身份与可信签名。APK 尚未集成 Anima 引擎，未做设备验收。

真实文本条件进一步完成：官方 Qwen 3 0.6B 高精度源完整哈希与锁定 revision tree API
核对一致，文件 `1192135096` 字节，SHA-256
`cd2a512003e2f9f3cd3c32a9c3573f820bb28c940f73c57b1ddaa983d9223eba`。来源见
[官方文件](https://huggingface.co/circlestone-labs/Anima/blob/f973fc41ec7545364ac9776c2440285f43ff2a30/split_files/text_encoders/qwen_3_06b_base.safetensors)。
ComfyUI 的 Qwen/T5 tokenization、Qwen 编码与六层 LLMAdapter 用于独立参考；不需要运行
T5 encoder。源码和 tokenizer 文件均锁定哈希，工具离线运行，不补取缺失依赖。

`text-conditions-turbo-02` 导出英文、权重语法、中文、空提示词四组条件；对应 Qwen token
数量为 18/14/18/1、T5 token 为 19/15/9/1。自有 `adapter_reference.py` 使用 118 个真实
tensor，四组独立 FP32 对照 relative RMSE 为 `1.19235e-6`、`1.35359e-6`、`1.83001e-6`、
`7.01298e-7`；T5 权重后补零到 512 token 的顺序核对通过。证据为 `adapter-turbo-02`。
这些目录均位于忽略的 `work/anima/`。当前 Qwen 是桌面参考，不宣称 Android 编码已完成。

真实条件入口接入完整 DiT，核对来源、Adapter 成功状态和 fixture 哈希，并在报告保留
来源链。`dit-real-prompt-00` 与 `dit-real-empty-03` 在 timestep=1 完成 28 层 FP32 前向。
正向与空提示词的中间残差峰值分别 `246203.6875` / `228239.21875`，超过 FP16 最大有限
值；最终预测仍为有限值。`dit-upstream-real-00/comparison.json` 独立完整 DiT 对照
relative RMSE `3.13530344e-7`、最大绝对差 `2.14576721e-6`。这为 FP32 残差边界提供了
真实文本条件证据，不能再以单块 relaxation 编译成功推定纯 FP16 完整模型可用。

本轮跨至 2026-10-22 收尾：合计 42 项定向测试通过，文档检查 586 文件、0 问题；正式
准备、差异与源码 UTF-8/LF/AST 核对通过。完整 Debug 构建 49 秒、240 任务（20 执行、
220 up-to-date），APK 大小/哈希仍与前述一致。实际 APK 审计
`work/anima/android-debug-audit-text-20261022.json` 再次核验 71 个 native 库、16 KiB、
JNI、C++ 闭包、身份与可信签名；未集成 Anima 引擎或做设备验收。

图片闭环前已只读核对 VAE 输入：本机 `qwen_image_vae.safetensors` 为 253806246 字节、
194 个 tensor，SHA-256 `a70580f0213e67967ee9c95f05bb400e8fb08307e017a924bf3441223e023d1f`，
与同一官方固定 revision 的 `split_files/vae/` tree API 一致；本段随后锁定来源并运行下述
参考解码，尚未转换为 NPU 图。

2026-10-22 进一步实现桌面图片闭环：`sampling_reference.py` 使用真实正向条件，
Base v1.0 + Turbo LoRA v0.2、CFG 1、8 步、Euler/simple、shift=3/multiplier=1、seed=42。
`sampling-turbo-8-01/trajectory.pt` 保存实际 sigma/逐步 latent/速度，7084853 字节，SHA-256
`4fd80efeef3d34da6d3659d26dd85e4989cd74b8c417d4a341614012e88ee653`。
采样全程有限，宿主 158.0397 秒（含逐 block 读权重），不是手机耗时。轨迹残差峰值达到
`260092.859375`，FP32 边界贯穿整个采样过程。

`decode_reference.py` 用上游 ModelSamplingDiscreteFlow/simple/Euler 与 Wan21 独立重放
积分及通道变换，sigma 表逐位相同、8 步输出与 latent 转换最大绝对误差均为 0。该重放
复用记录的 DiT 速度，不独立重算所有前向。之后直接运行锁定 WanVAE 的未分块 CPU FP32
解码；不经过自动 tiling 包装层。`decode-turbo-8-01` 中 `image.png` 为 512×512 RGB、
406766 字节，SHA-256 `af9fc333f09d9135960c7b5ee2467a585e6cc92f723f79b7614fa94cce6ae22f`；
VAE 3.2967 秒，原始输出有限值。已查看 PNG，画面与提示词的人物/白裙/花园相符，不能
以单张图片代替量化质量、手机性能或用户验收。VAE 当前仅为上游桌面参考，尚未转换。

新增五项采样测试覆盖离散 simple 网格、Euler 方向与零终点、16 通道缩放、有界轨迹和
错误配方/损坏拒绝。另核实 LoRA 的 508 个目标为 448 个 DiT + 60 个 LLMAdapter，未来
文本缓存键必须包含该 recipe；现有条件来源匹配已经覆盖，未宣称动态 LoRA 已实现。
本段合计 47 项定向测试通过，文档检查 586 文件、0 问题；正式准备、差异、UTF-8/LF、
Python AST 与 JSON 核对通过。完整 Debug 构建 56 秒、240 任务（20 执行、220 up-to-date）；
最终实际 APK 审计 `work/anima/android-debug-audit-sampling-20261022.json` 通过，71 个
native 库、16 KiB、JNI、C++ 闭包、身份和可信签名核验；大小/哈希与前述 APK 一致。
APK 尚未集成 Anima 引擎，未进行手机验收；本段图片是桌面参考产物。

2026-10-22 进一步实现 `calibrate_dit.py`，按层复用实际 8 步 FP32 轨迹，覆盖 28 层、
280 个重矩阵 FC。每层的 self/cross attention 和 MLP 显式使用 tanh GELU 分支；
FP32 ERF 模型推进校准状态，收集所有时间步的范围后固定 headroom=1.1。宿主数学
模拟包含逐通道 W8、FC 输入/输出 INT16 Q/DQ；外层、AdaLN、LayerNorm、gate 和
残差维持 FP32。它不模拟 Neuron 整数内核或编译器 FP16 relaxation 的逐位误差。

证据为 `work/anima/calibration-turbo-8-01/`。宿主 482.3265 秒（包含读权重、范围统计、
局部比较和量化模拟），不是手机延迟。8 个样本的 28 层基线重放最终预测与既有轨迹最大
绝对差为 0。局部量化输出相对原始 FP32 的最高 relative RMSE 为 `0.0105989260`，
对应第 27 层；此比例受残差幅度影响，不能充当最终图像质量指标。校准输入上共统计
`11039408128` 个 Q/DQ 元素，截断数为 0；这是跨时间步和量化位置的累计计数，
不是同时驻留的内存元素数。这里只有同一 prompt/seed 的样本内校准，不构成留出集验收。

校准清单固定来源、算法源码哈希、图签名、分辨率、范围和完成状态。
`quantized_sampling.py` 只读取固定范围，后续 latent 用量化预测自由演进；不根据当前输入
重校准、不静默换后端。消费者核对逐步 Euler 连续性；VAE 解码量化模拟轨迹必须显式
传入 `--allow-hybrid-simulation`，报告记录精度与校准清单哈希。

`work/anima/quantized-turbo-8-01/` 完成固定尺度的 8 步全模型自由采样；宿主
327.0160 秒，包含每步重新读原始权重、构图和量化，不是手机延迟或已优化的部署方式。
每步 560 个量化位置，累计 5 个截断元素；最终 latent 相对 FP32 的 relative RMSE
`0.2265447490`、最大绝对差 `1.90031135`。全过程有限，范围未随输入变化。轨迹
`7084853` 字节，SHA-256
`45fbdf558359daf12ee2eac16a7042085db817091e1f2e854b0b03398bdf3477`。
量化清单 SHA-256 为
`a54020a9cf1c622a332bdcd3cf3c0283bdd968f87a5422ca0ed3a1393af6f55a`。

`decode-quantized-turbo-8-01/` 的上游 Euler 重放和 latent 转换最大绝对差仍为 0，
CPU VAE 解码 3.3187 秒。图片 512×512 RGB、403993 字节，SHA-256
`a8792b8394b4be588184307ea787c7b27fbcfb1c0dd7038a72d8b89caf57854c`。
已同时查看 FP32 与模拟图片：人物、白裙、花园和整体构图保留，嘴部表情、发饰和花朵
存在明显变化。`quantized-image-comparison-01.json` 核验两份 decoder fixture 哈希后比较
归一化浮点 RGB：MAE `0.057550714`、RMSE `0.122764921`、PSNR `18.2185143 dB`。
这些差异指标没有被解释为质量通过或失败；单张样本内结果也不能代替语义盲评或设备
质量。当前尚未独立分离 GELU 近似、权重量化和激活量化对累积差异的贡献。

本段合计 52 项定向测试通过；源码 AST、UTF-8/LF/末尾换行检查通过。完整 Debug 构建
1 分 11 秒、240 个任务（20 执行、220 up-to-date）；最终 APK 大小/哈希仍与前述一致。
`work/anima/android-debug-audit-calibration-20261022.json` 再次核验 71 个 native 库、
16 KiB、C++ 闭包、JNI、身份和可信签名，设备执行未验证。APK 仍未集成 Anima 引擎。

2026-10-22 已进一步实现显式消融：`quantization_ablation.py` 复用 W8A16 量化 owner，
分别保留 tanh FP32、仅 W8 重矩阵或仅 A16 激活边界；不量化 host AdaLN，不更新尺度。
默认 W8A16 通过独立测试确认与原路径一致。消融轨迹使用独立状态/精度，解码必须显式
传 `--allow-ablation`；不能被原有 W8A16 或 FP32 入口静默接受。

同一英文 prompt、seed=42、8 步完成三组消融及上游 VAE 解码。成对比较工具
`compare_generation.py` 要求同一来源、初始噪声、真实 context 和 sigma，核对采样与
decoder 的精度、报告绑定及文件哈希；默认使用 ERF FP32，显式
`--reference-tanh-fp32` 可用 tanh FP32 控制 GELU 因素。记录为
`work/anima/ablation-generation-comparison-02.json` 和
`work/anima/ablation-generation-comparison-tanh-01.json`。

| 计算方式 | 对 ERF FP32 的最终 latent relative RMSE | 对 ERF FP32 的浮点 RGB PSNR | 对 tanh FP32 的最终 latent relative RMSE |
| --- | --- | --- | --- |
| tanh FP32 | 0.0449263910 | 31.44855 dB | 0 |
| tanh + 仅 W8 | 0.2122687119 | 18.53610 dB | 0.2091683283 |
| tanh + 仅 A16 | 0.0887254106 | 25.11197 dB | 0.0727649216 |
| tanh + W8A16 | 0.2265447490 | 18.21851 dB | 0.2238740453 |

三张消融 PNG 均已查看，整体人物/白裙/花园保留，W8 的表情和发饰变化更明显。这组
控制实验支持在该 prompt/seed 下优先研究 W8 敏感层；不能将误差比例线性相减，不能
推广为全提示词的质量结论。三个实验的实际宿主时间分别为 219.3069、324.4466、
383.5975 秒，受同时运行的 AOT 任务影响，不用于手机延迟估计。

`export_calibrated_dit.py` 已实现完整固定配方导出：七个外层 FP32 权重、28 组六个
FP32 host 矩阵、84 个静态 W8A16 分支，来源/校准清单和逐文件哈希。已在
`work/anima/dit-calibrated-aot-01/` 完成实际串行编译；只有全部分支支持查询/编译成功、
且运行中源码与校准未改变，才写 `calibrated_dit_aot_compiled`。产物用途固定为
`dit_only_development_bundle`，不是可安装完整模型包。只读审计工具
`verify_calibrated_dit.py` 核对覆盖、raw FP32 布局、图边界、文件/编译记录；它不重新
执行编译器，也不代替设备或质量验收。

完整 AOT 实际耗时 1578.5653 秒，84 分支共 3164 个算子，全部宿主 Neuron 8.2.30
支持查询及编译通过。清单 SHA-256
`fd2895b1be9f9624264319efa6056b84d9f45788980092ed773b6b100ea31667`，只读审计
`dit-calibrated-aot-01-audit.json` 通过，且从冻结范围重算全部 FC 的 INT16 尺度、核对
W8/bias 逐通道参数和 Q/DQ 连接。84 个 DLA 为 1776431944 字节、28 组 host 权重
704643072 字节、外层权重 74489856 字节，合计运行 DiT 资产 **2555564872 字节**；
不包含编码器、Adapter、VAE，也不是峰值 RAM，开发目录还保留原始图、工具和日志。

独立留出已完成中文条件 index=2、seed=7，参考 187.5893 秒、冻结 W8A16 模拟
394.3321 秒，不回填至既有校准清单。最终 latent relative RMSE `0.1648735221`，
全程有限，累计 11039408128 个量化元素中截断 4200 个。成对浮点 RGB PSNR
`19.1254238 dB`；记录为 `heldout-zh-7-comparison-01.json`。

但实际查看两张图片发现：FP32 和量化图均是相近的多人 Q 版构图，没有符合“雨后街道、
透明雨伞”的中文语义。因此该用例**未通过提示词语义质量**，不能用数值有限或成像
相似宣称质量完成。条件索引、原始提示词和哈希链已复核；Qwen 有正常中文 token，
T5 对齐侧 ID 为 `[3,2,6,2,6,2,6,2,1]`，锁定 tokenizer 中 ID 2 是 `<unk>`。
这是语言对齐的线索，尚不单独证明原因。同场景英文控制建立独立条件并通过 Adapter
数值对照，relative RMSE `1.2844808736e-6`；随后用同一 seed=7 完成 FP32 采样，
没有替换中文输入或更新校准集。

英文控制为 “a girl holding a transparent umbrella on a street after the rain, soft lights,
anime illustration”。`sampling-heldout-en-7-01/` 宿主 162.5456 秒；
`decode-heldout-en-7-01/` 上游 Euler/latent 重放误差 0，VAE 3.1434 秒，PNG
373352 字节、SHA-256
`1cf56232f40d2cad84c6a2d2f59680ffac8ba60a3e83b501225ade71b60efbab`。
实际查看英文图可见透明雨伞、雨后街道与灯光中的女孩，符合该描述。两种语言的
FP32 结果不同，优先排查当前配方的语言对齐而非仅归咎于量化；这仍不是全中文或
全英文能力的泛化结论。首版不得承诺未经验证的中文语义，也不得静默翻译/改写输入。

官方模型卡建议自然语言采用充分描述、至少两句，过短可能出现意外内容；本次简短
英文控制仅用于语言因素诊断，不构成完整质量基准。来源见
[官方 Prompting 说明](https://huggingface.co/circlestone-labs/Anima#natural-language-prompting-tips)。

本段合计 67 项定向测试通过；文档检查 586 文件、0 问题，正式准备、源码 AST/格式及
差异检查通过。完整 Debug 构建 54 秒、240 任务（20 执行、220 up-to-date）；实际 APK
审计 `android-debug-audit-aot-20261022.json` 通过，71 个 native 库、16 KiB、JNI、C++
闭包、身份和可信签名核验，APK 大小/哈希与前述一致。APK 尚未集成 Anima 引擎，
未进行设备执行、远端或用户验收。

下一步扩展语义基准与敏感层精度，再推进最新 Turbo 候选和完整原生链；在获授权时
验证手机 8.2.26 恢复兼容性及 512 闭环。P1 不通过时不先堆叠完整产品 UI。

## 2026-10-22 最新 Turbo 来源与原生 DiT 外层

已通过隔离的 Hugging Face CLI 缓存取得锁定 revision 的官方 Turbo v1.1，未读取账号
令牌、未修改 ComfyUI。实际 `4182230656` 字节、SHA-256
`fba11953276b57edf59d1dc4f1857ac05aa079c56f982b4d7c20298d57d3f7eb`。
新 `turbo_source.py` 显式处理 `model.diffusion_model.* -> net.*`，保留文件偏移/权重值；
685 个 BF16 张量与 Base 的完整名称/形状/类型映射一致。Base 严格来源检查不变，
不默认对完整 Turbo 再叠加 Turbo LoRA。来源报告明确量化、LoRA、设备执行均为 false。

新增 `dit_host_kernels.h/.cpp` 实现固定 2B 的原生 DiT 外层，复用块调制的 FC、SiLU 和
LayerNorm：输入零 mask/patch、时间编码与共享 AdaLN、原始 sample 的 RMSNorm、
RoPE、final 调制与投影重排；保持 FP32 残差与 double LayerNorm 统计。限定每边
2..64 偶数 latent，不将内核网格支持等同于存在相应 NPU 图。C++ API 测试检查非方形
网格的两种 patch 顺序、独立标量时间/RoPE 公式、26 万级残差及拒绝路径，4 个有效
场景、13 个非法调用检查通过；两份内核通过固定 NDK 30、API 26 arm64 对象编译。

`native_dit_verification.py` 使用原 8 步真实采样轨迹，重新计算首末步 28 层输出并要求
预测逐值相等，然后执行 C++ 外层的六组数值对照。28 层计算仍是 Python 参考，不是
原生完整 DiT/NPU 执行。所有新产物留在 `work/anima/`；源码、SDK 和模型均未提交推送。

首末步实际对照已通过，`native-dit-outer-01/report.json` SHA-256
`7d6e51911043b828b72f87fbb87ea7009167c4a40bbf9f8256cc4909eb3f72bd`。
重新计算预测与原轨迹逐值一致；原生外层预测 relative RMSE 为
`9.6705446515e-7` / `1.0653167671e-6`，最坏前处理 relative RMSE
`1.3857965944e-6`。共享内核的原有单块回归 `block0-native-dit-regression-01` 也通过，
原生 host + 同分支模拟的 relative RMSE `0.0001288934751`，与此前数值一致；8 项 API
拒绝及 4 种非法文件拒绝通过。新 DiT API 最终测试记录为 `native-dit-api-02`。

本段 56 项工具测试、14 项标准库 toolchain 测试均通过；34 份 Python 的 AST/UTF-8/LF
及 native 文件格式检查、文档 586 文件 0 问题、正式准备检查通过。Android 编译对象
已核验为 ELF64 AArch64 REL，记录为 `native-dit-android-compile-01.json`。

收尾完整 Debug 构建通过，1 分 47 秒、240 任务（20 执行、220 up-to-date）。实际 APK
`590729246` 字节、SHA-256
`f7a8740168265c3cb9b20d8fd2177c41f74ea421e9f79eb43200a25266b58933`，与此前相同；
本轮工具未接入 APK。`android-debug-audit-native-dit-20261022.json` 审计通过，包含
16 KiB 对齐、native/JNI/C++ 闭包、身份及独立可信 Debug 证书核验，仍为
`deviceVerified=false`。未安装或操作手机，未提交推送。

下一步将显式 Turbo 配方接入文本/Adapter/采样/校准来源合同，避免复用 Base+LoRA
的旧范围；继续实现原生 28 层分支调度、采样器、文本与 VAE 生命周期，再进入 Android
worker/JNI 和用户模型管理。没有将来源通过、宿主数值或 NDK 对象编译升级为手机验收。

## 2026-10-22 Turbo v1.1 独立配方贯通

本段顺序为：显式来源与拒绝混合配方 → 独立文本/Adapter 与 28 层数值 → 两组真实
八步轨迹和独立校准 → 冻结范围自由采样、VAE 看图及 MT6991 AOT。各阶段只以实际
完成记录为证据；没有借用旧 Base+LoRA 校准或已编译权重。旧制品保留，代码回滚点为
已验证的 49 文件归档 `P1-tool-sources-native-dit-final-20261022-03.zip`，不覆盖用户工作。

新增 `model_recipe.py` 作为唯一来源选择 owner，文本/Adapter、block/DiT、采样、
校准、量化自由采样、完整导出与审计接入互斥的 `--base`/`--turbo`。完整 Turbo 禁止
附加 Turbo LoRA；8/12 步路径拒绝裸 Base。旧 Base 报告格式和命令保持；Turbo 使用
独立 sources schema 2，明确 recipe/checkpoint，逐阶段绑定，不能拼接旧 LoRA 身份。
校准合同增加两个来源模块的摘要，共六份源码；旧摘要不改写，旧报告用匹配归档复现。

已实际用归档源码重新审计旧 28/84 AOT，结果
`dit-calibrated-aot-01-legacy-source-audit-02.json` 通过。新来源模块五项定向测试，
连同轨迹跨配方拒绝与原工具测试共 61 项通过；14 项标准库 toolchain 测试通过。

`text-conditions-turbo11-01` 已导出四组实际提示词条件；`adapter-turbo11-01` 四项
独立数值比较通过。`dit-turbo11-fp32-01` 执行完整 28 层，43.4138 秒；上游独立
前向 `dit-turbo11-upstream-01/comparison.json` relative RMSE `5.0532785760e-7`、
最大绝对误差 `6.0200691223e-6`，通过预设 `1e-5` 上限。导入前新增核验锁定
ComfyUI 的 Cosmos 前向/位置编码与 quant_ops 三文件摘要，未修改参考工程。
该单步使用合成 context，不代替真实条件采样或图片质量。

`sampling-turbo11-cal0-01`（提示词 0、seed=42）和 `sampling-turbo11-cal1-01`
（提示词 1、seed=7）的独立 8 步真实轨迹均已完成，宿主时间 231.7194 / 232.5352 秒；
两任务同时运行，不能用于手机延迟或串行速度结论。上游 VAE 解码分别 5.5136 / 5.4382
秒，Euler 与 latent 转换重放误差均为 0。两张 FP32 PNG 已实际查看：首张保留蓝眼、
白裙、花园日光；第二张保留银发、蓝眼、红丝带，但水彩风格不明显，未据此宣称完整
语义质量通过。当前进行两轨迹共 16 状态的独立范围校准，不包含后续留出条件。

同时新增原生 `flow_host_kernels.h/.cpp`：固定 8/12 步离散 Flow sigma、FP32 Euler
和 Wan21 latent 转换，不拥有模型、seed/RNG 或任务。独立 C++ 用两组真实速度记录
重放，sigma、全部 8 步 latent 与 VAE 输入逐值相等；另一个 12 步非方形用例逐值相等，
12 步 sigma 又经锁定 ComfyUI 的上游调度逐值核验。报告
`native-flow-turbo11-01/report.json` SHA-256
`4091a4a262453495fb71e5d512d02ada1888dfee74f0771271cee071fdeff5ca`。
3 个有效 API 场景、14 个非法调用及 4 种损坏文件拒绝通过；内核通过 NDK 30/API 26
arm64 对象编译，文件 SHA-256
`7cc1d5d752a266fa22e1ffc52262fb4c5fff86ba2c010a99a88db6b7368c0210`。
这不证明原生完整采样循环、噪声一致性、DiT/NPU 或 Android 执行。

新增独立中英文两句式透明雨伞场景留出输入，来源为
`tools/anima/turbo_heldout_prompts.json`；不回填现有 16 状态校准。手机执行、完整
原生链及 P2–P4 仍待实施或验证。

本段收尾：61 项工具测试与 14 项标准库 toolchain 测试通过；37 份 Python AST、14 份
native UTF-8/LF 和 JSON 解析、文档 586 文件 0 问题、正式准备与差异检查通过。
Debug 构建 8 分 38 秒、240 任务（20 执行、220 up-to-date）通过；与 CPU 实验同时
运行，构建耗时不用于性能结论。实际 APK 审计
`android-debug-audit-turbo-recipe-20261022.json` 通过，71 个 native 库、16 KiB、JNI、
C++ 闭包、身份与可信 Debug 证书核验；APK 仍为 590729246 字节、SHA-256
`f7a8740168265c3cb9b20d8fd2177c41f74ea421e9f79eb43200a25266b58933`，未接入新引擎。
21:17 恢复现场后，确认原全层校准与两份独立留出进程均已退出，三个目录均无最终
`report.json`；原中间结果与日志保留，状态记为中断，不能作为完成证据。21:22 使用
新目录 `calibration-turbo11-two-prompts-02`、4 个 CPU 线程和隐藏后台进程重新执行
16 状态校准，暂不并发留出采样。尚无本配方最终校准、量化自由采样或 AOT 成功报告；
旧进程退出原因与宿主变慢原因未确定。

## 2026-10-22 统一原生执行核心

新增 `engine_core.h/.cpp`，以唯一已有数学内核串联 DiT 前处理、28 层三分支、后处理、
8/12 步 Flow/Euler 和 VAE latent 转换。`BlockBackend` / `BlockSession` 是同步设备
后端合同，每层持有六个 host 矩阵和三个分支，RAII 释放后才能打开下一层；不创建第二
任务或模型库 owner。取消在同步边界确认，取消结果不携带部分 latent，后端/观察者
异常直接传播；即使取消同时发生，也不掩盖执行错误。

`native_engine_verification.py` 在固定 WSL/编译器下实际完成完整 8 步、224 次层 lease、
672 次分支调用的顺序与释放检查，4 个有效场景和 17 个异常场景全部通过，报告为
`work/anima/native-engine-core-04/report.json`。分支明确为合成后端，零权重使最终
速度为零；该结果验证原生调度/取消/资源生命周期，不是模型精度或 NPU 执行证据。
同一核心与三组共享数学实现通过 NDK 30/API 26 的 arm64 共享库链接，三个 LOAD 段
均 `0x4000` 对齐，依赖只有 Android libc/libm/libdl 与 `libc++_shared.so`。
文件 `libanima_engine_core-arm64.so` 的 SHA-256 为
`ead213cbd710544dd74a83c5457e7e67b07834b7884b155906b890a80c5e78aa`。

这一步提供可接入 Android 的原生循环；实际 Neuron 后端、完整原生 tokenizer/文本
编码/VAE、JNI/worker 与产品页面尚未实现，没有据此更改 P2–P4 的验收状态。

随后新增 `neuron_runtime.h/.cpp`：固定外部 SDK 声明、显式单路径 `dlopen`、完整符号
检查、major=8、设备名枚举、编译图恢复及 padded size 严格核对。DLA/API 生命周期
覆盖 model/compilation，每次同步执行独立创建和释放 execution，缓冲区活到释放后。
失败保留 Neuron 状态码，不扫描候选库、不更改布局或替换设备。

`native_runtime_verification.py` 使用独立共享库 mock 实际验证 1 个有效场景和 24 个
异常场景，报告 `work/anima/native-neuron-abi-01/report.json`；包括部分创建失败的
句柄释放、重复执行后 execution 为零、runtime 外壳先释放、padding 与未写完输出。
包装器另通过 NDK 30/API 26 arm64 共享库链接和 16 KiB LOAD 对齐，文件
`libanima_neuron_runtime-arm64.so` SHA-256
`8a8cdff880f579ac8a89acba74e98a2ae8f9f4f800ee0892cbe2a57c4f67fb59`。
此处没有真实 Neuron 恢复/执行；与 `BlockBackend`、清单加载、JNI 的绑定尚待实施。

继续新增 `neuron_backend.h/.cpp`，完成 `BlockBackend` 与上述同步 C API 包装的绑定。
模型 owner 通过 `BlockLoader` 提供已验证的六个 host 矩阵和三个 DLA，按已知边界
绑定 self/cross/MLP 输入，每次仅恢复一个分支，执行返回前释放图和 execution。
Android 清单/文件加载 owner 尚未实现，不能直接消费用户下载或宣称可用模型包。

`native-neuron-backend-02/report.json` 重跑 ABI 的 1 有效/24 异常场景，并新增实际
28 层、84 次 C API 调用的核心集成、取消与 12 个异常场景，2 个有效场景通过。
逐分支确认 model/compilation/execution 均为零；mock 结果只证明接线与生命周期。
合并后的 `libanima_engine-neuron-arm64.so` 通过 NDK 30/API 26 链接、16 KiB LOAD
对齐及无 Neuron/mock 静态依赖检查，SHA-256
`4414cdccef665c965e13df1c52c8b71f3e96d6d36bc98f759aeabbe4af854e60`。

21:41 的 `calibration-turbo11-two-prompts-02` 完成 28 层后未通过最终 FP32 回放：
首个比较中 65536 个元素有 3 个超差，最大绝对差 `1.2665987015e-6`；没有写最终报告，
范围不冻结、不用于自由采样。该轮 4 线程与原轨迹 8 线程不一致，归约差异是待对照原因；
没有放宽 `atol=rtol=1e-6`。新增校准前线程/来源/shape 一致性检查和回归测试，62 项
工具测试通过；21:42 用匹配原轨迹的 8 线程、独立目录
`calibration-turbo11-two-prompts-03` 重新串行执行，失败目录与日志全部保留。

独立恢复探针还实际调用了真实 x86_64 SDK adapter，尝试恢复旧全层制品中第 0 层
self-attention 图。API 返回状态 `4`，日志为 `Cannot create device for APUSYS_2_0`、
`Cannot prepare execution`，未生成成功探针报告；外层记录
`genuine-neuron-host-restore-01/report.json` 明确 `host_restore_failed`。该结果证明
包装器传播真实恢复错误，不证明目标手机恢复失败，也不更改真机待验边界。

已将 69 份源码/锁/测试输入快照留在忽略目录
`P1-tool-sources-native-engine-neuron-20261022-04.zip`，逐条大小/SHA 校验通过；归档
171679 字节，SHA-256
`fed0f6039fb9c060e5410c77ca413a33eef48ba6822a63b7744db11683890c92`，
不含模型或 SDK。它是该观察点的恢复快照，不是提交、发布或最新模型包。

## 2026-10-22 公开参考复核

- 官方 [Anima 文件树](https://huggingface.co/circlestone-labs/Anima/tree/main) 与
  [提交记录](https://huggingface.co/circlestone-labs/Anima/commits/main) 仍显示 Turbo
  v1.1 的 `f973fc4`，与工程来源锁一致；没有据搜索结果替换模型或 revision。
- [nightmare-mobile](https://github.com/AbrahamPaulJ/nightmare-mobile) 明确采用 Qualcomm
  Hexagon/QNN；可研究 Android 模型管理与工作流，但不能直接替代 MT6991 后端。
- `KintCark/stable-diffusion.cpp-Mediatek` 复核至
  `6ff7598bc7d6f200493eaf18025605d8af45ea67`。其
  [Android CMake](https://github.com/KintCark/stable-diffusion.cpp-Mediatek/blob/6ff7598bc7d6f200493eaf18025605d8af45ea67/android-app/app/src/main/cpp/CMakeLists.txt)
  指向 Dimensity 7025 的 ARM64 CPU 优化；已检查的
  [JNI 桥](https://github.com/KintCark/stable-diffusion.cpp-Mediatek/blob/6ff7598bc7d6f200493eaf18025605d8af45ea67/android-app/app/src/main/cpp/jni_model_bridge.cpp)
  以候选库/符号猜测调用生成入口，未提供可复用的已验证 Neuron 路径。不能凭仓库名
  宣称其实现天玑 NPU，也不采用该符号猜测方式。
- [Siliconed](https://github.com/gwenn-ha-dev/Siliconed) 提供 Swift/Metal 的原生 Anima
  与 LoRA、分阶段参考验证；平台与后端不同，保留为算子/质量研究来源，不引用其
  Mac 时间或内存数字作为手机性能证据。

## 2026-10-22 Turbo v1.1 校准冻结

`calibration-turbo11-two-prompts-03/report.json` 已实际完成 28 层、两条轨迹共 16 个
状态的独立范围校准，8 线程、headroom=1.1，用时 `968.1686745` 秒。16 个最终
FP32 prediction 与原始轨迹逐值一致，最大绝对误差和 relative RMSE 均为零，
`baseline_replay_passed=true`，状态为 `host_calibration_frozen`。原 `1e-6` 回放断言
未改动；结果支持上一轮 4/8 线程配置不一致导致重放差异的判断。

校准报告 SHA-256 为
`9cba546c6898ddc2626febb9a980794a75f8a269a121726009fc94a76c1fc1e8`；
六份数学/来源合同摘要固定，没有使用留出输入、旧 Base 范围或量化自由采样反馈。
随后独立目录 `quantized-turbo11-cal0-01` 已完成冻结尺度的 8 步自由采样，详情见下节。

本段源码收尾验证：62 项工具测试和 14 项标准库 toolchain 测试通过；38 份 Python
AST、25 份 native 文件 UTF-8/LF、JSON 与差异检查通过；文档 586 文件 0 问题、正式
准备检查通过。最终 Debug 构建 `android-debug-build-engine-neuron-final-20261022.log`
用时 1 分 17 秒、240 任务通过，实际 APK 审计
`android-debug-audit-engine-neuron-final-20261022.json` 再次通过 71 个 native 库、
16 KiB、JNI、C++ 闭包、身份与可信 Debug 签名。APK 大小/摘要仍与上段相同，
新核心仍属于工具源码和独立 arm64 链接制品，未进入 APK。未操作手机、提交或推送。

## 2026-10-22 Turbo 量化、留出输入与精度分区修正

本节为校准冻结后的新增证据；前文的进行中状态保留为对应观察时间的历史记录。

### 原三分支配方的实际结果

- `quantized-turbo11-cal0-01`：8 步、seed=42、8 线程，320.4045 秒；冻结尺度下
  11,039,408,128 个检查元素中 30 个裁剪。最终 latent relative RMSE 为
  `0.31558411637473`；这是与 FP32 自由轨迹的累积差异，不能当成画质百分比。
- `decode-quantized-turbo11-cal0-01`：独立 ComfyUI CPU VAE 解码完成，Euler 和
  latent 变换回放误差均为零。与 FP32 图片比较，RGB PSNR 为 `18.140200640392965 dB`。
  实际查看两图均保留金发、蓝眼、白裙与花园主题，但背景、头发和姿态有差异。
  该输入属于校准集，`quality_accepted=false`。
- `dit-turbo11-calibrated-aot-01`：28 层、84 分支、3164 个算子全部编译，
  用时 `1311.7265947` 秒。清单摘要
  `e5a6965898fc2414fa65b531d1685150d5743f3cfc344c574d66cad47ac91f04`；
  `dit-turbo11-calibrated-aot-audit-01.json` 审计通过，DiT 运行资产共
  `2,555,566,216` 字节，不包含完整文本编码器/VAE 包。
- 两条未加入校准的透明伞/雨街留出输入均完成 FP32 8 步、seed=19：英文
  `sampling-turbo11-heldout-en-19-02` 用时 158.3901 秒，中文
  `sampling-turbo11-heldout-zh-19-02` 用时 155.0046 秒；独立解码和采样回放通过。
  实际图片中英文包含透明伞、湿街与暖路灯，中文生成人物肖像，未跟随场景。
  这两条是 FP32 结果，不能归因于量化；也不能据此断言所有中文输入均不支持。

### 范围审计揭示的 FP16 风险

`turbo11-fp16-risk-operands-01.json` 将冻结范围映射回实际图：第 27 层 self Q
平方最大 `142319.75`，第 23 层 self K 平方 `109032.75`，第 12 层 cross Q 平方
`108322.078125`，均超过 FP16 最大有限值 65504。第 12 层 self K/Q 平方
`58567.8125` 在 headroom 的平方扩展后也有风险。它们是允许 FP16 relaxation 的
图内中间值；尚未证明真实编译器是否安全融合或真机是否溢出，不能直接宣称设备 NaN。

关闭 relaxation 的实测替代路径失败：`turbo11-strict-fp32-branches-01/12-cross_attn`
保留编译器 `MDLA: Cannot support Float32 input/output`、`unsupported operations`
失败日志；首个分支失败后停止，未把其余分支记作已测试。原 84 分支制品保留为开发
对照，不作为已批准的质量配方。

### 显式 FP32 Q/K 分区

新增 `split_attention.py` 的 `fp32_host_qk_v1`，每层为
`self_attn.pre/self_attn.post/cross_attn.pre/cross_attn.post/mlp` 五图，28 层共 140 图。
投影后 Q/K 的 RMSNorm、self RoPE 移到 FP32 host；前图单输出按 Q/K/V 顺序拼接，
后图接收 head-major Q/K 和 token-major V。原 LayerNorm、调制、gate、残差仍由原
host 合同处理。多出的传输和调用成本留待真机测量，不预设一定更快。

`calibrate_dit.py`、`quantized_sampling.py`、`export_calibrated_dit.py` 通过显式
`--partition fp32_host_qk_v1` 选择新分区。新配方独立绑定源码摘要、图签名、五分支
范围和 10 个 FP32 host 权重；旧三分支默认值保留可复现实验用途，不能自动混用范围。
重新校准目录 `calibration-turbo11-host-qk-01` 已完成，140 图最终报告见后续记录。
旧三分支制品的复核须使用其原始源码归档，不改写历史摘要。

原生 `attention_host_kernels.h/.cpp` 用 FP32 输入输出与 double RMS 统计，明确固定
16×128 头部、eps=1e-6、split-half RoPE、有限值和别名约束。独立报告
`native-attention-host-01/report.json` 通过 4 组 PyTorch 对照、3 个解析有效场景、
16 个 API 错误和 4 个坏文件；最大绝对误差不超过 `1.9073486328125e-6`。
输入包含平方超 FP16 的数值、全零 key padding 与超 FP32 平方范围的大值。

同一 `NeuronBlockBackend` 通过显式 `NeuronPartition::HostQk` 接入该内核；前图释放
后才归一化，后图返回前释放全部设备句柄。`native-neuron-host-qk-02/report.json`
的 mock ABI 1 个有效/24 个错误、后端 5 个有效/20 个错误均通过，其中完整 DiT
确实发生 140 次 C API 调用，mock 校验中间 Q/K/V 排列与大幅值归一化。
另含四 token 排列、取消、后半图失败和非有限 Q/K 权重拒绝检查；后半图前释放原始
Q/K 临时缓冲以降低显式 CPU 内存峰值，真实峰值仍待设备测量。
这仍不是实际 Neuron 推理。新组合 arm64 库已链接成功，摘要
`dd00a1994c74338e4fcbefa9f01967448819fb82b2705cb0b256df155069ae6b`，
`native-engine-neuron-host-qk-android-link-02.json` 核对三个 16 KiB LOAD 段，
动态依赖仅 libc++、libdl、libm、libc，尚未进入 APK。

本节当前验证：68 项工具 Python 测试、14 项标准库 toolchain 测试通过；
41 份 Python AST、29 份 native 编码/LF、3 份 JSON 检查通过。
上述测试数量是该观察点记录。后续仍需整体质量、Android 包安装与生命周期接线，以及目标设备
Neuron 8.2.26 的恢复、实际执行、内存、温度与稳定性验收。

### 五分支校准冻结与导出进度

`calibration-turbo11-host-qk-01/report.json` 完成 28 层、16 状态，8 线程，耗时
`1242.6906128` 秒，报告摘要
`cf7f08612f67d1ab000cfa9737169ff73ac7c7cdfefa0eef7782f9d65d0fc58b`。
FP32 参考回放逐值一致；`turbo11-host-qk-calibration-range-audit-01.json` 核对全部
五分支范围，最大观测值为第 25 层 self-attention post 的 `2417.340087890625`，
没有超过 65504 的观测浮点激活。该结果不涵盖编译器融合、FP16 舍入或未见输入。

首次 `dit-turbo11-host-qk-aot-01` 在首个 self pre 图因工具解析器的逐轴 100 万
限制失败，日志 `compile_graph: invalid dimension`，尚未进入 NPU 算子支持查询。
Q/K/V 单输出包含 6,291,456 个元素；新增 `graph_shape_limits.h` 改为总元素预算
67,108,864（FP32 为 256 MiB），在乘法前检查，拒绝零维度、超过预算与乘积溢出。
它同时收紧旧解析器未限制形状乘积的问题。7 个有效和 8 个错误 native 形状检查通过；
未修改数学图、校准摘要或量化范围。导出清单绑定新头文件摘要及明确预算字段。

23:02 启动新目录 `dit-turbo11-host-qk-aot-02`，完成第 0–24 层的 125 图后进程中断，
没有完整成功报告。已检查 Windows 与 WSL 均无残留编译进程；第 25 层只有部分图，
不采纳该层，保留原始目录。现有日志不足以确定中断原因，不归因为 SDK 编译失败。

`quantized-turbo11-host-qk-heldout-en-01` 完成未参与校准的英文输入，seed=19、8 步、
固定尺度，316.4085 秒。独立解码 `decode-turbo11-host-qk-heldout-en-01` 通过 Euler/
latent 零误差回放；`turbo11-host-qk-heldout-en-comparison-01.json` 记录 latent relative
RMSE `0.34351132424364555`、RGB PSNR `19.23190052953521 dB`、MAE `0.05001165797542247`。
实际查看仍保留透明伞、雨街和暖灯场景，发丝、手部、构图有差异，
`reference_was_calibration_input=false`、`quality_accepted=false`。
中文 `quantized-turbo11-host-qk-heldout-zh-01` 也已完成，336.8740 秒，独立解码回放
零误差；`turbo11-host-qk-heldout-zh-comparison-01.json` 的 latent relative RMSE
为 `0.19276029800120448`、RGB PSNR `21.70763715055896 dB`、MAE
`0.021217064786090607`。查看图片仍是人物肖像，未跟随雨街场景，与 FP32 语义问题一致；
不能把像素相近等同于提示词遵循良好。两条均为留出输入，整体质量仍未验收。

当前源码观察点 `P1-tool-sources-host-qk-20261022-05.zip` 为形状预算修正前的
76 文件快照，大小/SHA 逐项核验通过，摘要
`25f8d5492dfdaeb6646d7f3fdcbc5c8c4aa96f8c75248862b77d662efc600849`。
该快照不是最新导出器，后续新 AOT 必须与修正后的工具摘要绑定。

### 完整五分支 AOT 与可核验的编译复用

`export_calibrated_dit.py --reuse-bundle` 是显式的完整层复用入口。它要求源校准与
source lock 字节一致、完成层为连续前缀、逐层报告与进度一致；按当前冻结配方重新
生成 host 权重、图与常量，再核对逐文件大小/SHA 和边界、量化、范围审计。新编译的
工具二进制还须与旧编译器二进制逐字节相同，才复制旧 DLA；任何不一致直接失败，
不自动转为重新编译。原生结果必须确实是 `compiled`，单纯 `queried` 不可复用。

- `dit-turbo11-host-qk-aot-03`：186.1500 秒，核验复用前 125 图，新调用 SDK 编译
  最后 15 图，最终 28 层/140 图全部完成。首轮独立审计通过。
- `dit-turbo11-host-qk-aot-04`：为最终复用来源审计和校验器自身摘要绑定重新形成清单，
  37.7092 秒，核验复用 03 的全部 140 图；本次没有新增 SDK 编译调用。最终独立审计
  `dit-turbo11-host-qk-aot-audit-04.json` 通过：1988 算子、DiT 运行资产
  `2,555,357,560` 字节，清单摘要
  `4d1f3b3a2dd316970e10533b38b7343f1a024200dd5f249f6b65bc8f1079d084`。
- 校验器自身 SHA 为
  `47ca91792053b06526c1b6d8402267193d0286b8812cff7d972b170d216c5730`；
  `cache_validation_version=1` 的清单同时要求该源码摘要，防止仅改变审计规则仍接受
  旧工具绑定。5 个缓存异常/来源测试通过，涵盖未完成层、篡改、编译器不符与源不符。

这是 DiT 开发包，不是包含文本、VAE、Tokenizer 和 Android 生命周期的安装包，
`device_executed=false`；1988 个算子编译通过不能推出目标设备全程使用 NPU 或数值正确。

### 固定 VAE 的 ONNX CPU 对照

复用工程固定的 MNN 提交 `ea44a3ebd5dd6348eea501047b17c43aa3ecccb6` 作为下一阶段
CPU VAE 候选，不升级依赖。`build_mnn_host.py` 在 `work/anima` 中复制并逐文件核对
既有源缓存后构建独立 converter，不修改缓存或 Android CMake。内部文件链接仅在
目标仍属于源根且为普通文件时显式复制，外部/目录链接拒绝。23:48 的 MNN03 构建
仍在进行，尚无 MNN 转换或推理成功结论。

`export_vae_onnx.py` 使用 ComfyUI 自有 `torch 2.9.1+cu130`，显式 CPU、固定
`[1,16,1,64,64] → [1,3,1,512,512]`、FP32、opset 17，不修改上游。首轮保留
`aten::_upsample_nearest_exact2d` 不支持的失败。第二轮显式
`--lower-exact-2x-nearest` 仅对静态二维恰好 2 倍 nearest-exact 使用等价 ONNX
nearest/asymmetric/floor；其他倍率拒绝，3 个独立 PyTorch/ORT 用例逐值一致。

`vae-onnx-512-02/report.json` 通过 ONNX checker 与 ORT 1.22.0 CPU 对照，模型
101,250,386 字节，摘要
`98574f27a44e88a35e689b0b09e985a2987d74402c16fb4cb76691ba57f41447`。
对两条真实 FP32 留出 latent，英文 relative RMSE `1.2415371582064037e-6`、最大
绝对误差 `9.279139339923859e-5`；中文分别为 `5.479670019693661e-7`、
`3.764033317565918e-5`。CPU 运行约 2.86/3.01 秒，不代表手机耗时。
该证明只覆盖固定首帧/512 解码，没有扩展到动态尺寸、视频或 Android。

### 2026-10-23 MNN VAE 实际解码通过

`mnn-host-03/report.json` 完成 8320 源文件指纹与隔离构建，1859.2653 秒，converter
14,643,872 字节、摘要
`6578cd7fb852da666e40a69b68fe96ee3e2d0cf411e0acf788de04ecb32b40de`。
首轮 `mnn-vae-512-01` 的转换器日志虽然显示成功，模型却只有 344 字节，JSON 导出
检查确认仅剩输入节点；实际 CPU 探针失败，未写成功报告。

问题定位到末尾单输入 `Concat` 输出别名。`onnx_vae_output.py` 只接受固定 axis=2、
唯一私有 Conv 生产者及唯一消费，利用 `Concat(x)=x` 去掉终端别名节点；其他图拒绝。
`export_vae_onnx.py --canonicalize-terminal-concat` 显式选择该变换，保留变换前 ONNX，
两条真实输入的前后 ORT 输出逐值一致。`vae-onnx-512-03/report.json` 再次与独立
ComfyUI 对照通过，规范化 ONNX 为 101,250,292 字节，SHA
`22623b16f6f775a3be105f40f8857960de6ba6aac6c93add0cf9a1ed4afb5f40`。

`verify_mnn_vae.py` 完成转换、编译 C++ 探针和真实执行。最终
`mnn-vae-512-02/report.json` 为 `mnn_vae_cpu_verified`，结果如下：

| 输入 | relative RMSE 对 ComfyUI | 最大绝对误差 | 宿主 forward 秒 |
| --- | --- | --- | --- |
| 英文留出 latent | 1.8466797356405074e-6 | 0.0001814514398574829 | 3.37869 |
| 中文留出 latent | 6.672953742954087e-7 | 0.000041425228118896484 | 3.29443 |

模型 101,338,528 字节，SHA
`25ec3595e6bdaba7713517cc7bac9ffa28343776f7a8ee81f62dc780cc86e8a4`。
请求后端明确为 CPU=0，MNN 在该 x86 主机报告内部 `CPU_EXTENSION=13`（固定头文件
明确说明的 CPU 指令集实现），探针记录实际值，只允许 0/13，不接受其他设备。
501.651 MB 是 MNN session 的估计值，不是进程 RSS 或手机峰值。截断文件、NaN、非法
线程数三个坏输入均在加载前拒绝，无输出/成功报告。探针摘要
`f681ff2fb268c5e31d9483e09aaa28f5d058dafefc4c7fa4c3522ab4ca82a377`。
该证据仍不代表 Android MNN 执行；完整文本、包清单、JNI/worker/页面继续开发。

规范化前的源码快照 `P1-tool-sources-vae-onnx-20261023-06.zip` 包含 86 文件，
239,846 字节，SHA
`8f691673bf811c1b4a06132afd52a55be512b8d4fba612264c3c9f3521100611`，逐项核验。
它用于恢复 ONNX02 等历史摘要，不代表规范化后的最新源码。

### 2026-10-23 分片 Qwen 文本编码

`qwen_reference.py` 独立实现固定 Qwen3 0.6B 的 28 层 FP32 数学，包括 16 个 Q 头、
8 个 KV 头的 GQA、128 维 head、theta=1e6 split-half RoPE、RMSNorm 和 SwiGLU。
按实际 token ID 读取 BF16 embedding 行，避免加载整张 FP32 embedding；各层单独
导出，避免完整 FP32 protobuf 超过 2 GB，也为手机阶段控制驻留提供边界。

`qwen-fp32-01/report.json` 对 33/36 token 两条锁定 ComfyUI 文本参考的 relative RMSE
分别为 `8.177681175476802e-7`、`7.810354766596743e-7`。`qwen-onnx-01` 的 28 个
动态 token 长度图均通过 ONNX checker 与实际 ORT CPU 运行；完整最终 hidden 与
ComfyUI 的 relative RMSE 为 `1.0977936838225793e-6`、`8.968472452357188e-7`。
动态声明为 1..512，但这不等于所有长度已经实测；padding ID 151643 暂不接受。

`mnn_text_encoder.h/.cpp` 在同一调用中自行读取 embedding、生成因果 mask/RoPE、
逐层执行并释放 MNN，最后做 FP32 norm；只接受明确 CPU/内部 CPU_EXTENSION。
取消在加载前、embedding 行间、层间和最终发布前检查，取消时不返回部分 hidden，
观察者在该层资源释放后调用。模型摘要与调用期间不可变性由模型 owner/lease 保证。

`mnn-qwen-01/report.json` 实际执行 28 层，结果如下：

| tokens | relative RMSE 对 ComfyUI | 最大绝对误差 | 宿主累计加载秒 | 宿主 forward 秒 |
| --- | --- | --- | --- | --- |
| 33 | 3.5076164889717024e-6 | 0.0008498430252075195 | 56.0178 | 0.799363 |
| 36 | 2.3689350499946995e-6 | 0.0002841949462890625 | 55.5181 | 0.721704 |

每层 MNN 模型 63,006,704 字节。session 最大自报估计为 67.4268/67.5323 MB，不能
推出整个进程或手机峰值；上述 WSL/Windows 文件系统加载耗时也不是手机预测值。
六个非法/取消场景通过：截断 ID 文件、越界词表、padding ID、非法线程数、开始前取消、
首层完成后取消，均不发布 hidden 或成功报告。probe SHA
`4a1d04c3905d8b2ef3f86b9a834d8986df494b35b51a62c309848a0c7c52ab73`。

Tokenizer 选择：固定 MNN 导出器会把 T5 `Precompiled` 规范化映射为 NFKC，不能未经
逐项证明就当作等价。新增可选 `anima-tokenizer` feature，使用与桌面参考一致的
`tokenizers = 0.22.2`，保留原始 JSON 规范化规则，关闭默认和 HTTP 功能，仅启用 onig。
它属于共享核心的纯文本算法，不读取文件、不访问网络、不接管 Android 数据 owner；
模型持有者负责加载和摘要。依据为实际固定源码及
[Hugging Face tokenizers 0.22.2](https://docs.rs/tokenizers/0.22.2/tokenizers/)。
`rust-tokenizer-verified-01/report.json` 从当前源构建 Rust CLI 后执行 38 条语料，31 条有效
输入的 token ID 和 FP32 权重逐位一致，7 条无效输入按明确契约拒绝。覆盖中日英韩、
Unicode 规范化、空白、嵌套/显式/转义权重、embedding 标记分段、长输入和深度限制。
`kiyori_core --features anima-tokenizer` 的 102 项测试通过，JNI crate 1 项测试通过。
真实 JVM `-Xcheck:jni` 加载 DLL 后检查 Unicode 参考 ID、无效代理项、NUL、超长输入、
NaN 权重及 token 上限，全部通过。它证明宿主 ABI/异常路径，仍不代表 Android 设备执行。

新增 Android `AnimaTokenizerBridge` 仅接收模型 owner 提供且已校验的 JSON，不读取配置或
接管安装/任务状态。首次 APK 构建暴露原构建任务只配置 Rust linker、cc-rs 找不到 Android
clang 的问题；`BuildRustJniTask` 现将 CC/CXX/AR 绑定相同 NDK/API，缺工具时保留上次产物。
CI 同步启用共享核心分词 feature 测试、JVM JNI 边界验证，APK 审计要求新增 JNI 符号与 DEX 类。

### 2026-10-23 Adapter 的可导出数学

`adapter_portable.py` 使用显式 FP32 RMSNorm、split-half RoPE、无 mask attention 与 GELU，
将真实 Qwen hidden 和 T5 IDs 对应 embedding 经六层映射后做末端投影/norm。
按真实 T5 长度先计算，再乘 token 权重并补零到 `[1,512,1024]`；不在 Adapter 前补 token。
`export_adapter_onnx.py` 保留 BF16 embedding，逐层导出六图与一个末端图，避免整图驻留。

`adapter-onnx-01/report.json` 的 ONNX checker、实际 ORT CPU 执行与独立 ComfyUI 对照通过：

| 输入长度 Qwen/T5 | FP32 relative RMSE | ORT relative RMSE | ORT 最大绝对误差 |
| --- | --- | --- | --- |
| 33/38 | 1.165961962604197e-6 | 1.2322507204731708e-6 | 1.1622905731201172e-6 |
| 36/7 | 1.7604338087662137e-6 | 1.9596448869802977e-6 | 1.475214958190918e-6 |

上述均非 Android/NPU 证据；动态长度声明不代表所有 1..512 长度实测。
`mnn_cpu_graph` 和 `mnn_adapter` 提供固定 CPU/FP32、逐图释放及边界取消的运行接口，
模型摘要与文件不可变性由调用方 lease 保证；MNN 转换和实际运行验证继续进行。

### 2026-10-23 MNN Adapter 与完整实验模型包

`mnn-adapter-01` 实际执行后英文条件 relative RMSE 为 `0.00032251915597451993`，
超过预设 `1e-4`，未输出成功报告。固定转换器 `config.hpp` 默认
`useGeluApproximation=true`，将精确 ERF GELU 改成近似；未放宽误差限。
`verify_mnn_adapter.py` 显式传 `--useGeluApproximation 0` 后，`mnn-adapter-02` 通过：

| Qwen/T5 tokens | 完整输出 relative RMSE | 最大绝对误差 | MNN session 估计 MB |
| --- | --- | --- | --- |
| 33/38 | 2.5654043010976416e-6 | 2.4437904357910156e-6 | 72.0523 |
| 36/7 | 4.428024020904429e-6 | 3.0994415283203125e-6 | 71.1819 |

乘权重并补零后的 context 同样通过。七个拒绝/取消场景通过，未发布部分结果；实际
后端均为 CPU_EXTENSION=13。这些是 Linux CPU 证据，加载耗时不是手机性能预测。

`build_generation_package.py` 将已审计五图 DiT、Qwen、Adapter、VAE、分词文件与
许可装配为封闭 schema 1 包。`generation-package-01` 共 215 文件、5,219,507,558
字节，manifest SHA `6a9d53ed94aa82db166c55b0db245d24d9ac91751c9237ee4e60d9471e99e94e`。
ZIP64 安装包为 5,219,573,864 字节，SHA
`bc3dd2ea6fce2c912574003403a1734fc1ca34443a33ae8f748db84c0d85b2f4`。
`verify_generation_package.py` 独立流式核验每项路径、大小、CRC/SHA、来源锁与许可，
`zip-audit.json` 通过；没有安装、上传或公开分发。

`package_contract` 的五项定向测试包含路径穿越、重复/遗漏、非法尺寸/哈希、伪造真机
或质量放行、修改执行参数与来源，以及分词 FP32 位比较错误路径，全部通过。
完整模型包仍明确 `experimental` / `device_executed=false` / `quality_accepted=false`；
完整 Android 链的设备执行、12 提示词×3 seed 质量矩阵、真实 Neuron 恢复/执行/内存/速度仍待验收。

### 2026-10-23 Android 工具箱与 worker 本地验证

工具箱入口已接入既有插件注册、导航和 Material 页面。`AnimaModelRepository` 负责
SAF 导入/HTTPS 镜像下载和模型状态；`AnimaModelStore` 以封闭目录、逐文件摘要、
原子安装及独立 OS 文件锁管理模型。跨进程共享锁放在模型目录之外且不删除锁文件，
避免主进程重启后换 inode 绕过仍在运行的 worker。删除必须取得同一把排他锁。

`AnimaGenerationCoordinator` 先绑定非导出 `:anima` 服务，再启动 mediaProcessing
前台任务；请求被冻结，页面重组不重复提交。worker 与主进程共享应用 UID，独立进程
加载系统 Neuron adapter、执行 Rust 分词和共用 C++ 数值链。死亡、取消、温度限制、
启动超时和错误均显式结束，不自动重试或切换后端。PNG 和参数使用独立目录原子发布。

`android-anima-tests-20261023-06.log`：29 项 JVM 测试全部通过。包含实际 5.22 GB 包的
安装、首块取消、哈希损坏拒绝、共享 lease/删除互斥，以及另一真实 JVM 持锁时删除失败、
退出后成功。Robolectric 检查不支持设备的显式终止路径；未模拟 NPU 成功。

`android-debug-build-anima-worker-20261023-06.log`：Debug APK 构建通过，产物
`build/android/app/outputs/apk/debug/app-debug.apk`，601,852,701 字节，SHA
`8108a1680deeaea3349759bfa8567defdda333f3018537e544b3036aebde888f`。
`android-debug-audit-anima-20261023-06.json`：71 个原生库的 16 KiB 对齐、分词及五个
生成 JNI、worker/页面 DEX、签名与 C++ 依赖闭包全部通过。版本保持 `0.1.0` / `1`。

`android-default-sdk-configure-20261023-01.log` 在未指定本机 SDK 目录时，通过来源锁
下载、校验归档、仅提取所需头文件/许可并完成 CMake 配置。该项是默认 SDK 配置证据；
APK06 使用显式本机 SDK 路径和相同锁定头文件，不混称为默认配置的完整构建。
`jni-platform-fixture-03.log` 的真实 JVM `-Xcheck:jni` 对当前 platform 分词桥通过。

`architecture-20261023-03.json` 仍报告 47 条全仓架构错误，涉及既存 app/feature、
语音、账号与主题依赖快照；当前错误列表没有 Anima 路径。仅为本轮新增 owner、组件、
日志及存储消费者作精确接线，未批量刷新无关快照。全仓架构检查不宣称通过。

Base v1.0 + Turbo LoRA v0.2 与完整 Turbo v1.1 现在在包构建器中使用不同 ID、标题和
归档名；五项包契约测试拒绝错标配方。Android 当前目录仍只放行已实际构建并锁定摘要的
Turbo v1.1 包，完整 Base + LoRA 包继续验证，动态 LoRA 不宣称实现。

### 2026-10-23 独立 LoRA 校准与质量矩阵执行

`sampling-base10-lora02-cal1-01` 完成 seed 43、第二个真实条件的 8 步 FP32 采样，
宿主采样 179.60 秒；该时间不代表手机性能。`adapter-base10-lora02-onnx-01` 对真实
18/22-token 条件执行 ONNX CPU 链，相对 ComfyUI 输出 relative RMSE
`1.4434268357591612e-6`。使用 Base + Turbo LoRA 的两条完整轨迹独立重新校准五分区，
不沿用完整 Turbo 的尺度；`calibration-base10-lora02-host-qk-01` 已通过 28 层、16 状态
的独立校准和 FP32 回放。`dit-base10-lora02-host-qk-aot-01` 正在单独编译 140 个图。

新 `quality_matrix.py` 固定 12 个提示词×3 seed，每项完整执行参考采样、冻结量化模拟、
VAE 解码和严格成对输入核验。`quality-turbo11-six-scenes-01` 正在执行明确索引
0、6、9、18、21、30 六项，不能当作 36 项矩阵已完成；状态和覆盖率按实际最终报告更新。
两项纯输入/覆盖契约测试通过。模型语义和手机质量仍须另外审阅。

`cpu-pipeline-01/verified-source-inputs-02` 保存原串联证明绑定的 32 份输入，包括与原
摘要一致的历史包契约源码及 Android 接线前 MNN CMake 合同。它补全历史可追溯性，
不将旧证明改写成当前所有源码重新执行过。`mnn-host-04` 正在按当前构建合同重建，
供新的转换与后续验证使用。

反向审查发现 API 36 应用尚缺 Neuron 厂商库声明。新增可选
`uses-native-library`，仅请求 `libneuronusdk_adapter.mtk.so`；运行时不存在仍显式报错，
不阻止非天玑设备使用其他工具。APK06 的实际二进制 Manifest 缺少此项，新审计按预期
拒绝该旧 APK（`apk06-binary-manifest.txt`），因此 APK06 不能作为此修复的最终交付物。
八项 APK 审计测试通过，包含缺失、必需依赖、错误父节点、错误库与重复项拒绝。
新增协调器生命周期测试和修复后的完整 APK 构建继续进行；库声明不代替固件公开库
配置及真实加载/执行验收。

`android-anima-lifecycle-tests-20261023-02.log`：3 项协调器测试和 1 项服务拒绝路径全部
通过。协调器覆盖绑定前取消不发送 START、运行请求冻结/忽略过期 terminal、取消回执
及断线明确失败不自动重提。首轮失败保留在 01：Robolectric 把 bindService 的无 action
Intent 也记入启动队列，断言现以实际生成 START 协议为边界；没有放宽产品终止行为。

人工查看既有 seed 19 的两组成对图片：英文雨伞场景的 FP32 和五分区量化模拟均呈现
女孩、透明伞、街灯与湿路面；手部、衣袖和发丝线条有变化，未据此通过全局质量验收。
同义中文描述的两张图均为白底人物肖像，遗漏雨伞与街道，FP32 也存在此语义偏差。
因此界面不把“可输入中文”表述为语义质量已验收，空白输入可填入英文示例；初始噪声
复现说明也不承诺跨固件、驱动和完整推理逐位相同。图片路径分别为
`decode-turbo11-heldout-en-19-02` / `decode-turbo11-host-qk-heldout-en-01` 和
`decode-turbo11-heldout-zh-19-02` / `decode-turbo11-host-qk-heldout-zh-01` 下的 `image.png`。

`android-debug-build-anima-worker-20261023-07.log`：默认 SDK 路径完整 Debug 构建成功，
4 分 57 秒。APK 为 607,446,340 字节，SHA
`0eb3f2998a522781b358295e055629917f8dc8a6457f7d3b5f090dd96a2628ae`。
`android-debug-audit-anima-20261023-07.json` 的二进制 Manifest、71 原生库、16 KiB、
分词/生成 JNI、DEX、C++ 闭包和签名均通过，并拒绝在 APK 中携带 Neuron SDK 运行库。
该制品取代 APK06 作为包含厂商库声明修复的构建证据，仍未安装/执行手机。

边界复核发现：Rust/Java/MNN 允许 Qwen embedding 范围内的额外 token（排除 EOS），
但 `generation_pipeline.cpp` 用了 BPE 基础词表长度作上限。实际旧 CPU 探针对合法
ID 151644 返回错误而非取消，已记录 `qwen-added-id-boundary-01/report.json`。
原生上限已修正为 embedding 的 151936 行，并单独排除 EOS 151643；新增真实 C++
拒绝/取消回归正在执行。长质量批次原先冻结整个工具目录，包含并未执行的 C++ 与包
构建器；修改前已保存 `quality-tool-snapshot-01` 的 119 份精确源码。旧批次遇来源守卫
失败时保留失败状态，已完成的单项报告另行复核，剩余实验从冻结副本启动，不放宽守卫。

复核固定 `Anima-Official-LoRAs` 修订 `218b5466a07e8a79328dd8b73ff810706d73cb86`：
Turbo LoRA v0.2 的许可证为 CircleStone Labs Non-Commercial License **v1.0**，与
Base/Turbo 仓库的 **v1.2** 不同。原文件保存在 `licenses-lora-218b546-01`；新包构建
合同要求 Base + LoRA 的 217 个文件包含独立许可证和模型卡，并逐项核对已审阅摘要。
完整 Turbo 的 215 文件合同和已有包身份保持不变。五项包契约测试通过，包含错标
配方、遗漏 LoRA 许可/文件覆盖拒绝；尚未将未构建的 Base + LoRA 包加入 Android 目录。

### 2026-10-23 词表修复、新 APK 与冻结质量批次

`generation-request-boundary-post-fix-01/report.json`：真实 C++ 测试通过 6 组合法取消
请求、34 条非法输入检查，覆盖 Qwen added tokens、EOS、词表越界、长度、非有限值、
步数与线程数。首次启动测试遗漏目录参数的失败日志保留，随后以完整参数重新运行通过；
该测试在取消边界结束，不宣称执行模型或 NPU。

`android-anima-model-selection-tests-20261023-01.log`：请求、清单、协调器 8 项 JVM
测试通过。模型传输/生成已携带明确模型 ID，文件选择器保留发起选择时的 ID，删除确认
同样绑定目标，避免扩展模型目录后操作错对象。目录仍只包含摘要已冻结的 Turbo 包。

`android-debug-build-anima-worker-20261023-08.log`：Debug APK 构建通过；607,446,340
字节，SHA `b210cfd9017eaf98ea91113664a2189b5a79c069a18c4606514480ce163a7baa`。
`android-debug-audit-anima-20261023-08.json` 核验 Manifest、71 原生库、16 KiB、JNI、
DEX、签名及未打包 Neuron 运行库全部通过。它包含词表与模型身份传递修复，取代 APK07
作为当前构建证据；未安装、未运行真实手机。

`mnn-host-04` 已完成当前构建合同的重建。Base + LoRA 的首轮 AOT 在 block-04 MLP
触发宿主 300 秒超时，未生成最终成功报告；子进程已不存在。新目录
`dit-base10-lora02-host-qk-aot-02` 显式重新核验并复用前四个完整 block，未完成层重新
编译。失败目录和日志保留，不把超时视为图编译成功。

旧质量批次 01/02 已按预期因整个工具目录摘要变化而失败；不改写其最终状态。
`quality-retained-cases-recheck-01` 从冻结源码独立复核已生成的 0、3、6、9 四项完整
成对报告，数值结果一致。剩余 18/21/30 和 12/15/24/27/33 由冻结批次 03/04 执行。
人工逐图记录保存在同目录 `visual-review.json`，绑定每张 PNG 的 SHA：英文雨伞场景
主体关系成立，花园场景背景偏向室内；中文银发提示得到深发肖像，中文森林湖泊提示
得到四个人物头像。后两项 FP32 基线也失败，因此不能用量化误差指标代替提示词语义
验收，当前 `quality_accepted=false`。

### 2026-10-23 宿主 I/O 根因与当前 CPU 证明闭合

挂载盘上的 AOT02、CPU pipeline02 和 LoRA Adapter01 观察到 Linux
`p9_client_rpc` 等待。pipeline02 构建与 Adapter01 执行触发原有 300 秒上限，保留失败
日志。`host-io-ext4-proof-01.json` 对同一 MLP 图/常量在 ext4 完成严格编译，21.75 秒。
AOT02 在五个完整 block 后由本任务精确终止，并核对其独立编译子进程退出，记录于
`aot02-storage-migration-01.json`。AOT03 在独立 ext4 目录继续，按同一规则重新核验
并复用 25 个图；不改变数值源码、编译器、许可或超时断言。

模型 215 文件逐项按原清单核验后暂存于 ext4，MNN04 的 converter、静态库与公开头
文件也按同一字节身份暂存。Windows 文件复制未保留 converter 的执行位，Adapter02
因此明确失败；补回该已核验二进制的执行位后，Adapter03 转换、真实执行及 7 个错误/
取消检查全部通过。relative RMSE `2.8592037119895163e-6`，最大绝对误差
`2.8423964977264404e-6`；宿主估计内存 70.11 MB，不当作进程峰值或手机结果。

`cpu-pipeline-03/report.json` 对当前 Qwen→Adapter 链、两组 VAE 和三阶段取消全部
通过。两组条件 relative RMSE 为 `3.381841095109559e-6` / `5.85932685473032e-6`，
VAE 输出与原已验证探针逐位相同。31 份当前源码均与保存的源码包 10 精确对应，见
同目录 `source-snapshot-proof.json`。`ext4-verified-evidence-copy-01.json` 记录原始
执行目录向本仓库证据目录复制的逐文件摘要，没有重写执行报告。

`cpu-four-threads-02/report.json` 和 `cpu-four-threads-ext4-03.json` 均通过六组独立
4 线程数值检查：Qwen 两组、Adapter 两组、VAE 两组均与原 8 线程输出逐位一致。
前者在挂载盘运行、后者使用同字节探针和模型的 ext4 副本；两者的加载时间不用于
线程速度比较，仍未执行手机或 NPU。

源码包 `P2-toolbox-and-native-sources-20261023-10.zip` 保存 189 个版本化任务源码，
658,087 字节，SHA `98e2c75c3dcb4ace40198188ed9d60e4cdd37f54ec944cc87f9667a0c500af6d`。
它是当前 CPU 证明的来源归档，后续模型库界面与测试继续变化，不作为最终完整源码包。

### 2026-10-23 模型仓库恢复与第二配方收敛

`android-anima-library-tests-20261023-03.log`：9 项 JVM 测试通过，零失败/跳过；
其中 Repository 4 项覆盖启动恢复期间收到文件选择回执、未知身份先于文件/网络访问
被拒绝、原导入/HTTPS 政策和重叠命令明确报忙。原29项与协调器3项之外新增4项，
当前累计36个不同用例，后续模型目录扩展仍需再验证。

`cpu-pipeline-04` 已对新阶段作用域完成编译、两组 Qwen→Adapter 数值、两组 VAE
及三个取消边界检查，数值与03一致。DiT outer 约71 MiB及采样临时量在 VAE 创建前
结束生存期；这是源代码分阶段释放约束，CPU 报告没有执行完整 NPU，也没有测量
实际手机峰值内存。生成期间打开文件选择器导出作品，现冻结发起时的结果 ID，避免
新作品完成后导出内容与原文件名不一致；这项界面改动尚待下一份 APK 构建覆盖。

Base + Turbo LoRA AOT03 最终完成140图，报告主机编译2131.73秒，严格核验复用25图。
原始 ext4 执行目录保留不变，独立审计和217文件完整包组装继续，不将复制中的目录
当作成功制品。UNC 复制02因吞吐低由本任务精确停止，部分目录和退出1保留；复制03
从 Linux 本地读取到独立 Windows 目录，继续逐项核对源/目标 SHA，不放宽原断言。

新增质量 case18（双手红杯）与case12（咖啡桌两人）均已完成成对图像，记录于
`quality-visual-review-02.json`。主要主体和关系保留，手指、衣物、腿部与线条有变化；
case12 latent relative RMSE 0.42649、RGB PSNR 15.98245 dB，也不能仅凭误差高低
推断语义或整体质量通过。当前人工记录共6个 seed7 场景；36项矩阵仍未完成。

`generation-package-base10-lora02-01/report.json` 与 `zip-audit.json` 已通过：完整包217
文件、模型数据5,219,520,472字节；ZIP64归档5,219,587,679字节，SHA
`6f8d842bf6258006c749e53247a2285c78c4b0a422af4b72efc4a5dcb98fac44`；
manifest SHA `96426ade778c64d88974f35d957a86374d6994c4f9270c3eb4e16a66fba0a43e`。
DiT 独立审计140图/1988算子、2,555,352,340字节运行时资产，25个缓存分支来源通过。
该包保留独立 LoRA v1.0 许可和模型卡，区别于 Base v1.2；与 Turbo 包分别绑定实际
归档/清单摘要加入 Android 目录，真实 Python 清单加入 JVM 夹具。

`android-anima-tests-20261023-07` 保存8份 XML 与汇总：37项、零失败/错误/跳过，
Gradle15分42秒完成。包括新217文件跨语言/许可合同、两个模型身份请求，以及实际
Base+LoRA 5.22 GB包的取消、安装、共享lease阻止删除、内容损坏拒绝、删除和锁释放。
此前 Turbo 包的实际安装证明保留独立。模型镜像 URL 改为页面内存态，不再进入保存
状态；中文复杂场景已有不符的提示已同步。新 APK09正在串行构建，尚不复用APK08
来宣称这些后续界面/目录变更已覆盖。

冻结质量case21已完成，`quality-visual-review-03.json` 记录两图均缺少请求的绿色短发
全身人物和右侧红自行车，FP32基线同样失败。目前人工核对7个seed7场景。另发起独立
12步seed19英文轨迹，用于验证界面开放的另一档；它不并入固定8步36项矩阵。

### 2026-10-23 双模型 APK09 与当前源码闭合

`android-debug-build-anima-worker-20261023-09.log`：Debug构建15分1秒完成，240任务中
31执行；实际APK607,446,340字节，SHA
`b23da86a967ca53f4bbc53fea81df4df297d2ef61d62d056fa5fe47a1c8f3153`。
`android-debug-audit-anima-20261023-09.json`核验71个ELF的16 KiB、JNI/DEX、C++依赖、
签名、可选adapter Manifest声明与仅用系统Neuron运行库全部通过；产品仍0.1.0/1，
API36、arm64。`android-debug-apk-content-anima-20261023-09.json`进一步检查APK内
两个模型ID、Base+LoRA归档/清单SHA、报忙/中文质量提示/预合并强度文字均存在。
这份APK覆盖双模型目录、恢复等待、报忙、导出身份冻结、镜像地址内存态及阶段释放，
取代08作为当前本地构建证据；没有安装或执行手机。

源码归档11保存191个可版本化任务文件，676,635字节，SHA
`556b65cee43bb46c6b59549f5e333eeb96f55949ab37c859bb4cc0bbebae93df`。
`cpu-pipeline-04-source-snapshot-proof.json`确认实际CPU04报告的31个源码单元均与
归档及当前文件逐字节一致，报告SHA
`d9afd97657b91bef75dcb4918e9484ea1163118aaf400b4e18942e90b5f71c0b`。
归档不是Git提交，不含SDK、权重、签名配置或运行产物；文档后续追加的验收事实由
工作区专项保存。真实设备恢复/完整执行、峰值内存、速度、温度、连续稳定性，以及
完整36项和12步图像质量仍待验证，正式Goal保持active。

### 2026-10-23 制品复制闭合与官方来源复核

`ext4-verified-evidence-copy-03.json` 最终为 `copied_bytes_verified`：DiT 原始执行目录
向 `dit-base10-lora02-host-qk-aot-03-ext4-copy` 复制1,595文件、7,291,176,384字节；
CPU04向 `cpu-pipeline-04` 复制21文件、15,386,153字节。源读取、目标写入及回读摘要
一致，原始报告未改写；DiT报告SHA仍为
`84339a65c715780e9a361c8ea081138cc932cff4f57ce3ee991bbaac1f5c013b`。
先前被停止的UNC复制02仍保留失败状态和部分目录，不作为有效制品消费。

`official-source-heads-20261023-01.json` 在2026-10-23通过官方公开Hub API重新核对：
Anima当前HEAD为 `f973fc41ec7545364ac9776c2440285f43ff2a30`，官方LoRA当前HEAD为
`218b5466a07e8a79328dd8b73ff810706d73cb86`，均与来源锁一致；Base、Turbo、文本编码器、
VAE与LoRA五文件的大小及LFS SHA全部匹配。这确认本方案使用的官方来源没有漂移，
不代表已比较所有第三方衍生版本、量化配方或商业授权。未下载替换权重。

文档检查09覆盖588文件、零问题。后续继续冻结场景与12步对照，并排队启动
Base+Turbo LoRA独立seed19的8步FP32/量化/独立VAE成对检查；校准使用seed42/43，
新增轨迹不得作为校准输入。排队任务不增加同时运行的采样线程数，仍保留
`quality_accepted=false`、`device_executed=false`。

### 2026-10-23 中文分词线索与分区开销分析

`quality-tokenization-audit-01.json`核对两次冻结条件导出的12组ID/权重及24个夹具摘要，
并按来源锁确认T5 tokenizer的 `<unk>` 为ID2。六条英文提示词未知token均为零；六条
中文提示词各有4或5个未知token，按标点结构形成两组三条相同T5 ID序列。
这是上游ComfyUI分词的可重复现象，不是Android JNI分词失败；Qwen序列仍有区别，
不能由此断言完整条件相同，或把中文出图失败归因于唯一原因。未增加自动翻译、
提示词改写或替换分词器；保持现有中文质量限制。

`package-residency-audit-01.json`按两份已审计manifest及五个当前native源码摘要推导：
每层五个图、成功完整采样每步140次恢复，8/12步分别1,120/1,680次。单层原始DLA
最多63,434,606字节，单图最多33,726,998字节；8步逻辑DLA文件读取约14.21GB。
它不是物理I/O、进程RSS、设备峰值或速度测量。正式运行合同加入这项可复核取舍及
分阶段设备测量要求，未提前添加驻留缓存或宣称NPU速度达标。

### 2026-10-23 文本动态形状与新增图像对照

`cpu-token-extents-01/reference-report.json`从冻结ComfyUI源码离线计算1/512 token合成
ID边界，随后 `native-02/report.json`使用未修改的CPU04原生二进制完成同输入串联。
31源码与CPU04证明一致，38个包内Qwen/Adapter文件及二进制在ext4逐项核验摘要。
1 token用例实际读取最高合法Qwen ID151935；512用例同时覆盖Qwen512与T5 512。
relative RMSE分别 `1.2756395703918646e-6`、`4.221216399390085e-6`，最大绝对误差
`8.046627044677734e-7`、`2.682209014892578e-6`，通过既有串联数值界限。

GNU time记录两个原生宿主子进程峰值RSS为172,236/221,052 KiB，8线程池限制在
两个逻辑CPU，参考使用2线程。并行存在其他质量任务，耗时仅作诊断；该RSS不包含
Android主进程、VAE、NPU或厂商分配，也不外推手机峰值。初次native包装器在解析
混合WSL UTF-16启动诊断与UTF-8摘要时明确失败，尚未执行推理；保留原日志，新尝试
独立保存stdout/stderr与输出目录，未忽略解码错误或放宽数值断言。

冻结批次03最终成功完成18/21/30三项，新的Base+LoRA留出轨迹已按排队条件开始。
`quality-visual-review-04.json`核对case30黑猫/白伞/红邮箱，主体关系保留，猫头、眼睛、
伞面和邮箱细节变化；两图均有淡水印状痕迹，FP32基线同样存在，不推断来源。
该对照latent relative RMSE为0.16397753、RGB PSNR24.43659 dB。

`quality-visual-review-05.json`核对case15中文三只橘猫：两图均变成人物肖像，所求猫、
木窗台和雪景缺失，量化图还增加了未请求的文字气泡。latent relative RMSE0.64572542、
RGB PSNR11.30724 dB。分别记录基线提示词不符与量化差异，不用其中一项掩盖另一项。
当前人工核对9个seed7场景，36项及独立12步/Base+LoRA轨迹仍未全部完成，未运行手机。

### 2026-10-23 同进程 CPU 会话生存期检查

`cpu-repeated-lifetimes-02/report.json`与 `ext4-staging-proof.json`均通过：同一Linux
x86进程连续5轮执行Qwen512→Adapter512及固定VAE，条件输出轮次间逐位一致，VAE
与已有独立数值检查通过的MNN输出逐位一致，文件描述符从初始到每轮均为5。
每轮结束RSS依次为123,940,864、124,071,936、124,071,936、124,354,560、124,354,560
字节；末两轮相同。GNU time进程峰值634,932 KiB，2线程、两个逻辑CPU，约2分38秒。
这是并发负载下的CPU组件资源记录，不是速度基准、无泄漏证明或Android/NPU峰值。
未执行DiT，也不把这5轮称为5次完整生图。

编译01再次从挂载盘读取源码时观察到 `p9_client_rpc`；按确切命令和PID停止该实验
构建，保留退出1和迁移记录，并核对没有遗留编译子进程。新02将31源码单元、新探针
与固定SDK头文件逐字节暂存ext4，前后SHA均通过；MNN库/公开头及39个CPU模型文件
也按已有包与CPU04证明核验。编译选项和300秒断言未改变，原始失败不改写为成功。

12步检查后已排队相同prompt/seed19的8步对照，使用同一条件和冻结校准，复用其
释放的3线程并发槽；最终图像与差异仍需检查，未以排队状态计入矩阵完成项。

已按固定SDK的 `NeuronAdapterResultCode`补充生成页错误码1/4/8/10/11/12的中文说明，
对应运行时内存、数据拒绝、版本、设备与计算时限；保留原码，数据拒绝不被断言为
唯一版本原因，不增加自动重试或后端切换。此界面小改尚需APK10构建覆盖，APK09
仍是修改前已审计制品，不能用于宣称新文字已打包。

独立12步/seed19英文场景最终闭合，`quality-turbo11-12-step-01/report.json`与
`comparison.json`通过：冻结校准未使用该轨迹，latent relative RMSE0.351377415，
RGB MAE0.069508738、PSNR16.380799 dB；独立上游Euler与latent变换重放误差为0。
`quality-visual-review-06.json`记录两图均有蓝眼睛、白裙、室外花丛及远景，脸部比例、
表情、肩带、衣褶和花朵位置有变化；两图左上角均有未请求的细小文字状痕迹。
不与seed7的8步图混比来推断步数收益，相同seed19/条件的8步对照已接替运行。
这项独立12步检查不并入36项8步矩阵，也不授予整体画质或手机验收。

Codex只读额度查询已尝试但未返回，结束该等待后继续项目工作；额度仍未知，不以
Goal耗时、查询等待或缺失字段判断五小时用量已耗尽。没有修改账户、购买额度或重置窗口。

为后续真机定位实际瓶颈，worker补充经既有日志owner输出的阶段耗时：同阶段回调不
重置计时，成功/错误/取消后的收尾记录最后阶段及worker总时长、发布/取消标记。
没有记录prompt/token/URI/私有路径，没有修改结果JSON、Binder协议或任务owner。
“准备采样”单独覆盖噪声、句柄及native初始化，去噪时间明确包含主机与DLA恢复。
同时把错误说明标注为“Neuron 错误码”，避免与实际Neuron版本号混淆。上述后续小改
需APK11构建覆盖，不用已结束的APK10构建来宣称新日志已经验收。

### 2026-10-23 APK11 与中断任务恢复

生命周期回归08最终通过4项，零失败、错误或跳过，Gradle用时10分15秒；
`android-anima-lifecycle-tests-20261023-08/report.json`保留两份原始XML摘要，并核对
Service、Coordinator和界面源码与归档12一致。这是原37项中的4项重跑，不增加独立
用例数量，也不测量真实阶段耗时。归档12为191文件、682,591字节，SHA
`f93689478fb3a33efe1628f1b0faa6097280b3c3bb3163355610bf28449f4510`。
文档检查13通过588文件、零问题；归档和检查不代表Git提交。

APK11构建成功，用时2分42秒；实际标准APK为607,446,340字节，SHA
`f7b14fdd30fbc148e74672dba463ac42c6544761ceb5f2d7cd2ef02d40aa7fc5`。
`android-debug-audit-anima-20261023-11.json`确认71个原生库的16 KiB对齐、JNI、DEX、
C++依赖闭合、签名、ZIP对齐及仅使用系统Neuron运行库均通过；版本仍为0.1.0/1。
`android-debug-apk-content-anima-20261023-11.json`进一步核对两个模型ID、六类Neuron
错误码、中文说明、“准备采样”与阶段日志常量实际进入DEX；MNNWrapper摘要仍为
`7c0dc711dc2f06f5e2624d31a5a2d8d58d9a097caea864889d9ea367facd5400`。
这份制品取代APK10作为当前构建证据；没有安装、执行手机或验证日志的实际耗时。

16:10恢复现场时，旧三项CPU质量进程已不存在，原目录无最终成功报告，退出原因未知。
Base+LoRA留出01、Turbo八步seed19的01、冻结批次04的case24分别保留7、2、3步量化
进度，不能计为完成；批次04已经完成的case12/15保留独立证据，其余case27/33未执行。

新 `recover_quality_pairs_02.py` 在私有工作目录核对冻结源码清单、原FP32轨迹全部
摘要/形状/Euler重放、实际条件来源与context相等后，仅复制完整参考阶段；没有可恢复
量化状态的部分步骤全部从头重跑。三个新02输出各自独立，原失败/中断目录不覆盖，
最终还须闭合源/输入摘要、独立VAE解码、成对比较与人工复核。恢复启动不等于质量通过，
仍保持 `quality_accepted=false`、`device_executed=false`，不因等待或Goal累计耗时
推断平台五小时额度已经耗尽。

静态收尾审查另发现诊断竞态：`stopSelf()`触发的正常`onDestroy()`也会设置取消标记，
原最终日志若在此后读取标记，可能把正常结束记为取消。现于finally开始时与完成时间
一起冻结取消状态，生成、取消和结果发布协议均未改变。这是源码时序修正，未声称在
手机重现；后续生命周期回归09和APK12须覆盖该增量，APK11仍是修正前的独立制品。

为P4设备采样补充 `tools/anima/analyze_worker_timings.py`：仅离线读取应用导出日志，
核对固定阶段/求和/有界时长，保留失败、取消与缺终态，按nearest-rank汇总完整未取消
发布样本的阶段及worker P50/P95。操作者声明的模型/步数/线程不能冒充日志验证身份，
工具不联网、不访问ADB，也不将日志统计变成NPU执行、内存、温度或性能通过证据。
9项定向标准库测试覆盖取消与发布竞争、缺终态、异常数据、百分位、小样本、日志隐私、
1000轮/时长边界及CLI禁止覆盖；`worker-timing-analyzer-tests-20261023-03.log`记录通过。
已接入两份既有CI工作流，PR范围检查22项再次通过，合成测试不是手机性能数据。

`quality-recovery-prefix-recheck-01/report.json`独立保存并绑定旧/新进度快照，扣除宿主
耗时后，Base、Turbo8、case24的3/2/2个共同已完成步骤的全部记录统计分别一致。
这是前缀统计复核，不是所有中间tensor逐位一致或最终图像通过。该核对同时更正了
先前混读多任务日志的步数记录：Turbo8旧01实际只有2步，未达到5步；上文已按原
`progress.json`修正，原始目录及摘要不改写。

生命周期回归09最终4项通过，零失败/错误/跳过，12分33秒；两份XML及Service/Coordinator/
界面源码绑定归档13，SHA `bfdf1e465695f4c6c77258083d2d79cecbc7f7565e3987d425cf6f5421aa39b6`。
其中Service源码SHA为 `5f6570ba5e740436136061489b02d3fefa83e120574dc0f57fb0bc4895aac740`，
包含收尾前冻结取消标记。该回归仍是既有37项中的4项，不验证真实NPU或日志时间。

APK12构建5分8秒成功，实际标准APK607,446,340字节，SHA
`d61362bf4ccdfa38720de92e7098d97a3de58d09520a8ac255e154621331a622`。
完整审计12再次通过71个ELF/16 KiB/JNI/DEX/C++闭合/签名及系统Neuron库声明；DEX
内容核对12通过，MNNWrapper摘要与APK11相同。APK12取代11成为当前Debug构建证据，
没有安装或运行设备，`deviceVerified=false`。新增Python分析器与CI命令不属于APK
运行时。文档检查16为588文件、零问题；后续新证据追加按本轮文档检查核对。

### 2026-10-23 校准重合判定修正

扩大矩阵前审查发现，旧 `quantized_sampling.py`仅按参考报告SHA判断校准重合。
同一初始输入重新导出会改变报告和容器摘要，不能由不同SHA推断留出。新
`sampling_overlap.py`与采样接线保留三态：已确认重合为true，完整原校准轨迹按实际
noise/context对照均不同时才为false，缺少原轨迹且元数据不能确认时为null。
重复 `--calibration-reference`要求精确覆盖冻结报告集合，核对原报告/夹具SHA与来源、
FP32形状/Euler重放；前后绑定全部输入摘要。不同seed或序列化context文件不自动证明
独立；即使8/12步网格不同，相同noise/context也算初始输入重合。未更改尺度、量化
数学、已有AOT/模型包、运行中的冻结快照01或旧结果。

矩阵新增分别列出重合、排除、未知索引的覆盖统计，36项完成不是36项留出通过。
标准库重合规则5项、实际对照接线4项、矩阵3项和既有量化消融4项均通过，日志分别为
`sampling-overlap-tests-20261023-01.log`、`quantized-sampling-overlap-tests-20261023-01.log`、
`quality-matrix-tests-20261023-03.log`、`quantization-ablation-tests-20261023-02.log`。
新增标准库规则测试进入两份既有CI；接线/消融测试使用本项目固定CPU Torch。

`calibration-overlap-audit-01/report.json`调用当前实际对照函数，核对原校准报告与轨迹，
对13份已完成FP32参考的noise/context全部排除重合；包括9个已有矩阵场景、新恢复
任务参考及独立12步参考，不能把13份输入参考说成13组图像已经完成。另从已核验
Adapter实际条件与seed42噪声确认计划矩阵case2与校准首输入相同，它只能算校准内
诊断样本。这项补充证据保留旧报告，不改写其原始false字段或报告摘要。

新工具快照02已冻结126文件，清单SHA
`254d73cf9b8430bd895bc0b1024b9b720eb637e1f1cfa3a6100f5147ccd8f02f`。
初次冻结因白名单未包含固定依赖清单 `requirements-reference-windows.txt`而在创建目标
目录前失败；核对其仅含公开依赖及哈希后按精确文件名纳入，原失败日志保留。
`quality-snapshot-coexistence-proof-01.json`分别回读核验快照01的119文件与02的126文件，
没有修改或用新规则替换正在执行的旧快照。文档检查18为588文件、零问题。

### 2026-10-23 同输入8/12步对照闭合

Turbo8/seed19恢复02已完成采样、两次独立上游VAE与成对比较，源/输入/恢复记录摘要
闭合。latent relative RMSE `0.4558499771`、RGB MAE `0.0963807220`、PSNR
`14.91904611 dB`。它是矩阵case1；原中断01不变成成功批次。固定矩阵当前有10项完整
数学及人工图像对照，覆盖9个不同提示词；完整36项尚未结束，独立12步不并入矩阵。

`quality-visual-review-07.json`实际查看8/12步四张PNG，并直接核对两参考的noise、context
逐值一致，sigma网格按步数不同。8步两图均有蓝眼、白裙、长深发与花丛；FP32是窗边
举手构图，量化图改为室外天空并改变手臂、脸、衣裙及花朵。量化图的室外背景更接近
花园要素，仍不能据此放行整体画质。12步对照保留室外构图更接近，仍有表情和衣裙
差异；四图左上角都有未请求的小文字状痕迹，不推断来源。

8步14.9190 dB与12步16.3808 dB分别对照各自FP32基线，不是同一目标图片的质量评分。
这一个匹配seed/条件实验不能推广为12步必然更好，也不触发自动档位选择；手机速度、
硬件数值、资源与整体语义质量仍待验收。Base恢复02与case24仍继续，case27/33排队。

### 2026-10-23 Base留出与机械鸟场景闭合

Base恢复02最终完成8步seed19成对检查，源、输入、恢复与独立解码摘要全部闭合。
latent relative RMSE `0.1840697153`、RGB MAE `0.0376057061`、PSNR `20.68541290 dB`。
`quality-visual-review-08.json`直接查看两图：蓝眼、长深发与蓝色内层发束、白裙蓝蝴蝶结、
蓝紫花丛及近景姿态保留，面部、衣褶、发丝和花朵变化；量化图左上角新增细小文字状
痕迹。两图浅色竖向背景均不足以明确表达室外花园。实际noise/context已在独立校准
审计排除重合；这是已校准英文条件的新seed，不是新提示词覆盖、动态LoRA或与完整
Turbo模型的因果对照。离线预合并强度仍为1，整体画质未放行。

恢复case24也最终完成，latent relative RMSE `0.5324705020`、RGB MAE `0.0987307753`、
PSNR `15.04986681 dB`。`quality-visual-review-09.json`核对两图均在木桌圆盘齿轮上站有
小鸟、窗外明亮且背景虚化、没有人物；鸟身本身仍呈羽毛质感，机械鸟要求仅由周围齿轮
部分表达。量化图改变头、眼、喙、体型、尾、足与齿轮构造，右下角新增细小文字状痕迹。
该参考输入在13份实际校准对照审计内，排除重合；旧中断批次04仍不改写为成功。
矩阵当前11项成对数学及人工图像核对，覆盖10个不同提示词；独立Base与12步不并入36项。

case27/33已在冻结快照01、4线程下接续执行。另以新快照02和全部原校准轨迹启动剩余
23项矩阵，使用6线程，与前者合计10个采样线程。新任务只写独立06目录，固定选择索引
并前后核对全部源码与校准输入摘要；case2已知重合须明确列为校准内诊断，其余是否
独立以实际noise/context判定。排队、FP32参考完成或局部进度不计为完整成对核对。

### 2026-10-23 分散产物的独立矩阵聚合

新增 `aggregate_quality.py`仅消费显式完成项，不跳过缺失输入或修改原批次状态。
它核对固定矩阵索引与真实提示词/Adapter条件、实际seed噪声、512/8步五分区W8A16、
冻结校准来源，重放轨迹、核对独立解码产物并重算已有像素/latent误差；重新对照全部
原校准noise/context，保留旧布尔值并按实际结果统计重合、排除和未知。所有输入与
当前工具摘要前后闭合，重复索引、错配提示词、混合模型或输入变化均拒绝。

`quality-aggregate-11-cases-01/report.json`以当前11项真实完整产物通过独立复核，
索引0/1/3/6/9/12/15/18/21/24/30，覆盖10个提示词，均排除实际校准输入重合。
缺少的25项明确列出，`matrix_complete=false`、`manual_review_verified=false`、
`quality_accepted=false`、`device_executed=false`。人工核对仍由独立07/08/09等图像
记录支撑，汇总不冒充语义审阅或原始执行真实性认证。聚合不重跑DiT，不影响两组
冻结质量任务或APK12运行时。

`quality-aggregate-tests-20261023-01.log`记录5项定向测试通过，覆盖清单重复/边界、
旧误差数值的有界舍入、报告大小、seed/尺寸/精度/校准拒绝、实际提示词与噪声绑定及
旧重合结论独立重算。另将既有消融四项独立数学测试扩展到五分区实现，
`quantization-ablation-tests-20261023-03.log`共8项通过；没有改动部署量化数学。

工具快照03冻结128文件，清单SHA
`5efa3e2d1663f02389c629b5de4ebc00e1b1028a419a445be1fad0d63e196e5d`，
冻结前分别回读校验快照01/02的全部原清单。case24同输入的tanh FP32、仅W8、仅A16
三项CPU消融已排队，等待case27/33完整报告与源检查完成后接替其4线程槽；与剩余
矩阵6线程合计仍为10。计划复用已闭合FP32参考与独立解码，对ERF及tanh各自成对
比较并核对实际校准重合，结果完成前不计入证据，也不更换模型包或手机精度配方。

### 2026-10-23 独立执行探针与第一层实际输入夹具

完整CPU工具单元检查04通过110项，零失败/错误/跳过，固定Torch1线程；报告和原始
日志位于`anima-tool-tests-20261023-04`。这是合成夹具/合同检查，不增加完整采样样本。
APK13构建4分45秒成功，240任务20执行；完整审计13再次通过71个ELF/16 KiB/JNI/
DEX/签名及系统Neuron库声明。实际APK仍607,446,340字节，SHA与APK12相同：
`d61362bf4ccdfa38720de92e7098d97a3de58d09520a8ac255e154621331a622`。
本轮仅增加离线工具和独立诊断可执行文件，未修改APK运行时或安装/操作设备。

新增`neuron_execute_probe.cpp`复用产品运行时，显式读取DLA、1–3份FP32输入及
预期输出，恢复后执行一次并保存原始输出与RMSE/relative RMSE/最大误差，分别记录
恢复和执行调用的墙钟时间。错误、非有限值、填充不匹配和覆盖请求明确拒绝。
退出0表示调用完成，不自动授予数值通过；报告始终保留硬件和应用上下文未验证。

`verify_execute_probe.py`将精确源码/SDK头暂存ext4，宿主mock的2项有效输入及12项
拒绝检查通过，已有报告保持原摘要，实际数值不符也只记录、不冒充通过。
`neuron-execute-probe-android-01/report.json`记录NDK30/API26 ARM64交叉编译，
三个PT_LOAD均16 KiB，无外部C++导入或厂商Neuron链接依赖；二进制4,470,816字节，
SHA `17db51ea071db977b8fe4d844e02423e773e4a6efea39d167ef9f8d22fa6c5a0`。
它未编入APK、未安装或执行手机；独立进程不能验证应用linker namespace与权限。

新增`export_graph_fixtures.py`以机械鸟参考seed7/step0生成第一层实际五分区夹具，
重新生成outer/host权重、图与常量后逐项匹配已有AOT。输出37文件、364,361,947字节，
实际原校准noise/context排除重合；三个原始写出单元检查通过。独立
`first-block-fixtures-independent-audit-01.json`重新解析graph.bin全部operand/operation/
I/O记录并与JSON精确匹配，再从保存的constants和原始输入重放，五个CPU输出逐位
一致，五个DLA均与应用模型包对应文件匹配。这里复用Graph的CPU数学，只独立核验
序列化与文件绑定，不声称另一个数学实现、完整28层或硬件数值通过。

### 2026-10-23 校准诊断case2完成

剩余批次06的case2最终完成，实际noise/context与原校准首输入相同，报告明确为true。
latent relative RMSE `0.3219340259`、RGB MAE `0.0721115201`、PSNR `17.84974049 dB`。
`quality-visual-review-10.json`实际查看两图：蓝眼、浅棕/金色长发、白裙红蝴蝶结、粉花、
明亮光照和近景姿态保留，眼脸、肩带/领口/袖口/衣褶、头发、花和窗框/天空变化。
两图仍有明显窗框，室外花园语义仅部分表达；此对未见突出的新增文字状痕迹。

`quality-aggregate-12-cases-02/report.json`独立重验当前12组完整对照：11项排除校准
重合，case2确认重合，未知为零；仍覆盖10个提示词、缺24项，不是12项留出或完整
36项矩阵。父批次06继续下一项case4，批次05继续case27；都不因一项完成而改写为
最终成功，整体画质和设备执行继续待验证。

新增夹具工具后，完整CPU工具单元检查05共113项通过，零失败/错误/跳过；保留
`anima-tool-tests-20261023-05/report.json`与原始unittest日志。宿主执行探针的ext4证据
已另存39文件、231,123字节，并逐项三次SHA核对，见
`neuron-execute-probe-ext4-copy-01.json`；字节复制不声称Windows副本保留执行权限，
或在副本目录再次执行。文档检查21为588文件、零问题，`git diff --check`通过。
正式开发准备检查`--require-main`通过；未形成候选提交，不运行冒充未提交工作区
证明的新鲜克隆检查。分支/HEAD仍为本轮起点，没有提交、推送或设备操作。

模型传输生命周期静态复查确认，`AnimaModelRepository`使用主进程IO协程与已有下载/
代理传输层，尚未接入后台执行服务或用户发起的数据传输任务。不能由“页面重建仍有
同一owner”推断“系统退后台、休眠或结束进程后仍可靠下载”。用户指南明确要求当前
下载/导入/安装保持应用前台，中断后重发，不承诺断点续传。

后续P3须复用适当的平台执行生命周期并保持仓库为唯一事务owner，覆盖恢复等待时
取消、重复命令、通知取消、系统时限/进程结束和安装原子发布的竞争，再进行真实
后台现场验收。浏览器既有下载运行时有自己的持久任务和网络owner，不能仅借其
service或复制另一份任务真相；本轮未进行未经现场需要的跨领域重构。

### 2026-10-23 模型传输前台生命周期实施中

对上段发现的生命周期缺口继续实施：`AnimaModelRepository`保留唯一下载、校验、
安装事务与串行状态；新增非导出主进程`AnimaModelTransferService`，仅持有不含地址/
URI的session、通知和六小时有界唤醒锁。服务以`dataSync`启动，仓库等待本次前台
就绪后才打开大文件输入，10秒未就绪明确失败，启动失败不静默继续。

通知取消按session身份匹配，PendingIntent身份包含session防止旧通知更新成新任务。
正常完成与异常销毁分开，旧完成回调不停止新session；系统超时先立即结束服务，
同步传输在下一安全取消边界退出。保留首次服务失败原因，防止超时被销毁误写为
用户取消。无自动重启、终态后整任务重发或断点续传。网络层保留既有下载器最多
三次可重试I/O错误尝试；安装事务/模型lease和既有下载代理owner不变。

依据[Android前台服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types#data-sync)
中的下载、导入和本地文件处理适用范围，选择同一生命周期覆盖传输和安装；该实现
仍受系统前台服务运行时限约束。未将浏览器持久任务或第二个网络owner引入模型库。
已新增前台就绪、精确取消、超时/销毁原因、旧回调/新任务竞争以及仓库执行门限的
定向测试，首轮JVM构建运行中；后台/息屏和vivo现场始终`verification_pending`。

case27已完成并实际查看FP32/量化两图，记录`quality-visual-review-11.json`。
中文提示要求无人的黄昏未来城市，但两图均为蓝底两位制服女孩，语义失败已存在于
FP32；量化改变左侧领结颜色、手势和服装细节，右侧领口出现浅色文字状标记。
latent relative RMSE `0.3519125816`、PSNR `16.83034093 dB`，不视作城市语义通过。
批次05继续case33，06继续case4；消融等待05完整来源证明，不凭单项完成跳过依赖。
文档检查22为588文件、零问题（早于本小节与新服务文档），后续检查须针对最终树。

### 2026-10-23 模型传输定向验证闭合

`android-anima-transfer-tests-20261023-04/report.json`记录当前冻结源码的11项JVM检查
通过，零失败/错误/跳过：仓库5项、服务6项。覆盖请求前台被拒绝与平台进入前台被
拒绝时不执行传输，精确任务取消、正常完成/异常销毁、超时首原因保留、旧完成/新任务
竞争、旧通知PendingIntent不指向新任务，以及仓库等待前台就绪后执行并在异常后清理。

收尾使用最近收到的`startId`调用`stopSelfResult`，包括取消Intent产生的新id，避免
直接`stopSelf()`停止系统已收到但尚未投递的新start。测试核对取消后的id为3；
Robolectric的该方法总返回true，并未模拟真实AMS拒绝旧id，保留设备验收边界。

源码快照18为205文件、730,556字节，SHA
`eb31edede18f5fb8094563e8c12991b9e47c1b57140e37a029f25e79869fd52f`，
验证前后205项源码SHA一致，两个实际XML已复制并逐字节校验。
日志SHA `a13b0632b110f4db68acd6de75d8111f32d1697c56bfc6b03134f9ec62e8f351`。
旧十项中间验证02因期间继续修正源码不作为当前树证明；01是测试API类型参数编译失败，
03是Windows PowerShell拆分未引用属性参数的调用失败，均保留原始记录。
最终04仅通过本次命令的`-Pkotlin.internal.collectFUSMetrics=false`关闭本地Kotlin
使用统计，未关闭编译/测试检查或改动持久环境。旧37项与本次11项有重合，不相加为48项。

APK审计器新增实际二进制Manifest中的worker/传输服务进程、非导出和精确前台类型
检查，并要求传输服务DEX类；其9项边界/负向测试通过。架构owner与Manifest定向
检查02未发现Anima错误；另42项既有owner/继承计数差异仍存在，不宣称全仓架构通过。
文档23检查588文件、零问题；此小节晚于该检查。已开始串行Debug构建14，未安装
或执行手机，后台/息屏、真实NPU及完整画质验收仍`verification_pending`。

`quality-aggregate-13-cases-03/report.json`独立核验13个完整对照，12项排除实际校准
输入、case2确认重合、未知为零，覆盖11提示词，仍非36项完整矩阵。case4随后完整
并实际查看两图，见`quality-visual-review-12.json`：银发/红丝带/水彩要求在FP32已
失败，两图为白底深发、绿色上衣和颈圈人像；量化改变眼脸、发束、领口与气泡内容。
latent relative RMSE `0.2503529217`、RGB MAE `0.0344310103`、PSNR `20.57725957 dB`。
此项尚未并入上述13项汇总；case33与case5继续量化，机械鸟消融仍按05完整证明排队。

## 2026-10-23 浏览器轮次合并交付核验

用户明确要求提交推送此前未提交工作，本轮保留并审阅上述 Anima 实现。Android 定向回归合计
65 项零失败/错误，包含 Anima；外部大模型包安装测试 1 项按显式输入契约跳过。Rust 102 项、
CI 164 项、Anima 工具 17 项、构建逻辑 1 项通过；修正 native load 与 logger 精确登记后，
对应边界通过，架构检查器 119 项回归通过。完整架构门禁仍有既有语音/主题/快照问题。

最终 Debug 实包包含 tokenizer、生成 JNI 和两个服务，进程、非导出、前台类型与符号审计通过。
实包标识和哈希统一见[浏览器本轮证据](../kiyori_browser_product_completion/index.md#2026-10-23-显示工具与多平台网页翻译)。
本次构建与提交不改变上述 NPU、36 项完整画质矩阵、实际模型安装及后台/息屏的设备验收边界。
