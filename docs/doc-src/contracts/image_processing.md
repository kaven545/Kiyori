---
document_type: contract
status: active
---

# 统一图片编辑器与图片处理

本合同定义工具箱统一“图片编辑”（`toolbox.image_editor`）、多来源入口、非破坏文档、坐标与单一渲染计划、本地草稿持久化、批量处理、AI 超分和可靠导出边界。
图片生成继续由 `:nightmare` 进程的 Nightmare Mobile 原版入口与存储持有，不迁移生成作品或模型。

## 目录、偏好迁移与多入口

- 工具箱默认 `IMAGE` 分组位于 `TEXT` 和 `AI` 之间，仅展示两个可见工具：“图片生成”（`toolbox.anima_local_generation`）和“图片编辑”（`toolbox.image_editor`）。
- 旧三个工具 `toolbox.image_stitch`、`toolbox.image_compress`、`toolbox.image_upscale` 从可见目录退役，仅保留隐藏兼容路由别名（`Screen.ImageStitch` / `Screen.ImageCompress` / `Screen.ImageUpscale`）以映射进入同一统一编辑器并定位到对应初始工具（拼图/尺寸/超分）。
- `mergeImageEditorToolPreferences` 在 `ToolboxPreferences` 首次发出前原子执行、纯函数幂等：收藏与 AI 抽屉快捷项按原顺序映射并去重（显式空列表保持为空）；颜色与分组归属采用新 ID 显式值优先，其次按 `stitch -> compress -> upscale` 确定性继承；`categoryOrders` 统一去重并清理非最终归属组的跨组幽灵占位；保留用户自定义分组、分组顺序、折叠与展示模式。
- 所有入口共用同一状态所有者 `ImageEditorViewModel` 与 `ImageEditorScreen`：
  - 工具箱与旧三工具兼容路由经 `com.kiyori.integration.imageprocessing` 挂载；
  - 内置文件管理/图库查看器（`FileManagerImageViewer`）通过非导出的 `InternalGalleryImageEditorActivity`（`android:exported="false"`）进入统一编辑器，返回后保持原图库队列、位置与目录来源；导出的 `ImageEditorActivity` 严格拒绝外部伪造的内部图库 Action、`EXTRA_INTERNAL_FILE_PATH` 与 `file://` URI；
  - 独立 `ImageEditorActivity` 仅注册 `image/*` 的 `ACTION_EDIT` 与显式标签“在 Kiyori 图片编辑中打开”的 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`，保留 `MainActivity` 原有 AI 附件分享与通用 `ACTION_VIEW`；独立 Activity 完整复用宿主 `KiyoriTheme`（手动深浅色、自定义字体/字号、状态栏外观与系统栏边距）；
  - 外部 `ACTION_EDIT` 默认通过“保存副本”返回只读 `FileProvider` URI；若调用方提供独立且可写的 `MediaStore.EXTRA_OUTPUT`（与源 URI 不同），仅通过 Intent 标志、`checkCallingOrSelfUriPermission` 与只读 `DocumentsContract` 查询判断可写性，**严禁在进入或取消时以 `"w"` 模式打开输出文件描述符探针**；仅在用户明确选择写回目标时才写入，绝不静默覆盖原图，失败时绝不删除非本应用新建的外部文档；外部结果交付必须在本地文档状态与草稿提交之后执行；
  - 外部请求按一次性 `requestId` 消费。若当前存在未导出草稿则弹出冲突仲裁（保存草稿并打开 / 作为图层添加 / 取消）。选择“保存并打开”须等待草稿落盘完成。仅新单图或拼图文档导入成功后才绑定本次外部返回目标。加入批量队列、添加叠图或导入失败时保留原文档的返回目标。普通换图、打开草稿、新建画布和离开文档均清除旧目标。进程重建时 `SavedStateHandle` 与 `onSaveInstanceState` 分别留存文档标识与请求信息，已消费的请求 ID 无法单独证明二者的关联。

## 响应式布局、工具层级与统一返回协议

- 布局预算由 `resolveEditorLayoutBudget` 唯一计算：
  - `< 600dp` 竖屏及所有窄窗（即使弹出 IME 导致可用高度 `< 440dp`）保持 `COMPACT_PORTRAIT`，绝不突然切为三栏挤压画布；
  - `600dp–839dp` 中等窗口保持单主画布 + 底部操作区（`COMPACT_PORTRAIT`），不启用挤压主画布的三栏；
  - `width >= 600dp && height < 440dp` 手机横屏使用 `COMPACT_LANDSCAPE`（画布居中 + 右侧紧凑面板/侧栏）；
  - `width >= 840dp && height >= 480dp` 宽屏启用 `EXPANDED_THREE_PANE`（左侧分组导轨 + 中央主画布 + 右侧属性检查器）；
  - 视口缩放/平移状态提升至自适应壳层外，屏幕旋转或窗口尺寸变化时不丢失缩放视角。
- 15 类工具按任务收拢为 6 个顶层分组：`基础`（裁剪/几何/尺寸/画布）、`色彩`（调节/曲线/滤镜）、`标注`（文字/涂鸦/形状）、`隐私`（马赛克/虚化）、`组合`（图层/水印/拼图）、`增强`（AI 超分/批量）；紧凑竖屏下工具属性面板采用浏览器历史/下载同款三态可拖拽底部抽屉（`KiyoriDraggableBottomDrawer`，支持半展开实时预览、上拉全展开、下滑/点外收起，直接画布工具收起后保留轻量底栏快捷条，吸色自动收起并在取色后重开），宽屏/横屏复用同一属性检查器于右侧栏；Snackbar 锚定于顶部安全区避免遮挡底栏；导出抽屉采用固定头部 + 滚动表单 + 固定底部主操作栏，关闭与启动外部系统选择器/分享走延迟交接协议。
- 系统返回、顶部返回键、工具切换与面板关闭遵循 `resolveEditorBackDecision` 统一十层优先级：顶层弹窗/菜单 -> 导出抽屉 -> 吸色/临时画布手势 -> 忙碌任务优先确认取消任务 -> 存在未应用工具草案时统一弹出三选项确认（应用并继续 / 放弃更改 / 继续编辑）-> 无文档批量模式先返回图片编辑首页 -> 工具抽屉展开态先平滑收起抽屉 -> 活动直接画布工具退出工具模式 -> 主画布离开前弹出“是否保存当前编辑？”确认弹窗（提供保存草稿、去导出、不保存、取消；工具箱入口返回图片编辑首页而非直接退回工具箱首页，外部独立入口返回调用方，选择不保存会清理本次新建自动草稿或恢复已有草稿的会话前基线）-> 图片编辑首页安全退出至工具箱/调用方；多图导入在已有活动文档时弹出明确去向确认（作为图层叠加 / 拼图 / 批量 / 仅打开首图），不静默丢弃其余图片。

## 非破坏文档、坐标与单一渲染计划

- 持久化文档 `ImageEditorDocument` 采用版本化 schema（当前 `v1`），包含画布几何、私有素材引用表、有序图层栈（底图、图片叠加、文字、涂鸦、形状、隐私遮挡、局部调节）、15 项非线性/空间调色参数、RGB/分通道单调三次 Hermite 曲线、HSL 6 分色、10 套内置滤镜预设、景深虚化、水印（含文字与图片水印及预设素材保护）、拼图布局及导出设置（`explicitResize` 显式区分自然裁剪尺寸与用户主动缩放尺寸）。
- 撤销/重做通过唯一命令事务提交（上限 50 步），保存结构快照而非全尺寸位图；滑杆连续拖动、单笔绘制与对象拖拽均在草案期实时预览，确认后合并为单条原子历史；若存在未应用工具草案时触发离散操作，先原子提交草案再执行离散操作，保证撤销链完整可退回导入起点；取消草案不落历史。手动保存草稿与 `ON_STOP` 自动保存始终持久化屏幕可见的 `effectiveDocument`。已导出状态基于视觉内容摘要 `contentHash()` 判断（排除 `persistGeneration`）：导出修订 `N` 后继续编辑到 `N+1` 显示未导出，撤销回相同视觉内容时准确识别为已导出。
- `EditorCoordinateMath` 与 `ViewportTransform` 是唯一坐标真源：视口缩放/平移仅影响查看；文档逻辑坐标与输出像素坐标通过同一包含透视单应矩阵的正/逆矩阵转换（不可逆奇异矩阵安全拒绝），保证“先画后裁”“先透视后拖拽”与“先裁后画”在预览和导出完全一致；裁剪编辑工作在未裁剪的旋转空间中并支持比例锁定向拖拽；扩展画板（不重采样）保持底图原像素矩形不变并同步按 9 点锚点平移标注图层；文字点击命中与包围盒使用真实 `StaticLayout` 度量；透视矫正强制校验四边形凸性与非退化面积。
- `ImageRenderPlan` 编译不可变渲染计划，由 CPU 参考引擎 `ImageRenderEngine` 在 API 26–36 统一执行（不以 API 31/33 限定的 `RenderEffect`/`RuntimeShader` 或截屏 View 冒充导出，不用单个 4×5 `ColorMatrix` 冒充阴影/高光/曲线/清晰度/锐化/降噪）：
  1. 输入检查允许最高 1.28 亿像素，`32MP` 限制仅作用于最终输出尺寸；超大分辨率小区域裁剪优先编译 `sourceCropRegion` 并经 `BitmapRegionDecoder` 1:1 区域解码，避免整图降采样后放大失真；
  2. 底图（按非重采样内容框绘制）或长图/网格拼图合成（EXIF 归一、sRGB `ARGB_8888`）；导出前校验底图、图层与图片水印素材存在性，正式导出遇素材缺失显式报错失败，预览态渲染明确占位提示；
  3. 非线性全局调色（EV 曝光、中调亮度、对比度、亮度加权高光/阴影/白场/黑场、色温/色调、饱和度与自然饱和度）、曲线 LUT、HSL 6 分色及按 `intensity` 混合的滤镜（强度 0 严格恒等，全链路避免热循环每像素装箱分配）；
  4. 空间算法：边缘保护双边降噪、清晰度局部对比、预乘 alpha 反差蒙版锐化、分块带 halo 邻域预乘近似高斯景深虚化（零接缝、无透明黑边）、径向暗角；
  5. 有序图层合成：底图固定在图层栈底不可上移，锁定图层受保护；隐私层（马赛克/局部虚化/纯色遮挡）采样下方已合成像素并烤入栅格，每次新建独立颜色/样式不反向改写旧层；涂鸦层在离屏画布执行橡皮擦除，绝不破坏底图；文字层采用 `StaticLayout` 统一排版并支持混合模式；局部调节与隐私层统一应用图层变换矩阵；
  6. 单遍合并透视/镜像/旋转/拉直/裁剪几何变换；
  7. 单点九宫格或平铺文字/图片水印（默认不自动添加品牌水印，时间戳在导出开始时冻结）；
  8. 按 `ExportSettings`（自然尺寸或 `explicitResize` 目标尺寸）重采样并编码。

## 图像输入、安全边界与编码

- 外部导入优先使用系统 Photo Picker，辅以 SAF 文件选择器，不额外索取全图库权限；`ImageFiles.import(uri)` 仅接受 `content://` URI，内置图库受信任文件仅由非导出内部入口走受约束的 `importTrustedInternalAsset`（拒绝符号链接并复制到私有受管素材目录）；解码与 EXIF 读取均以受控流 `use {}` 确定性关闭文件句柄。
- 识别真实文件头与解码能力，不依赖扩展名；支持 JPEG、PNG、WebP 及设备可解码静态 HEIF/AVIF；动画 GIF/WebP 按静态首帧导入并明确提示；当前工作空间为 sRGB SDR，不宣称保留动画、RAW 或 HDR gain map。
- 保留既有安全上限：单次最多 24 张、单张 200 MiB、累计 512 MiB；输入最多 1.28 亿像素；输出单边最多 32768、总计 3200 万像素；分配前以 `Long` 算术预检堆内存峰值与磁盘可用空间。
- 尺寸工具支持自由双向缩放（像素 1–32768 或百分比 1–800%），普通插值缩放与 AI 超分明确区分；批量模式对每张图片保持各自原比例，执行前整批预检并以“第 N 张”报错；Android 29+ 支持直接发布到相册，Android 26–28 支持 SAF 目标目录树写入（`OpenDocumentTree`）、逐项 SAF 另存或一键分享已生成副本；批量参数变化自动刷新 `batchId` 与 `paramsFingerprint`，记账追踪 `inFlightItemId` 并在崩溃恢复窗口显式标记 `PENDING_VERIFICATION` 不谎报成功，取消时准确汇总已完成/已取消/待重试项。
- 导出支持 JPEG、PNG、WebP（API 30+ 支持 WebP 有损/无损切换），并核验真实文件头、非空与解码尺寸；PNG / 无损 WebP 严格无损不展示虚假品质滑杆并在切换时自动清空隐藏的 `targetMaxBytes`；JPEG 透明区域按选定不透明底色合成（透明默认转白）；指定目标文件大小上限时采用有限二分品质搜索与内联校验，绝不悄悄缩小像素，无法达标时如实报告最小结果；默认清除 GPS/EXIF，仅在用户开启“保留非敏感拍摄信息（仅 JPEG）”时按白名单复制并重写方向与尺寸。

## 本地草稿、并发与文件归属

- 草稿与私有素材持久化在 `KiyoriPaths.imageEditorDraftsDir` / `imageEditorAssetsDir` / `imageEditorPresetsDir`（位于 `filesDir`，不放临时 `cacheDir`）。
- 同一规范目录下的 `ImageDraftStore` 在进程内共用 `StoreCoordinator`。每个编辑窗口单独保存最后确认的 `(documentId, revision, persistGeneration, contentHash)`。写入和删除在同一把锁内重读磁盘并核对前版。只有前版相同才允许递增修订，或在同修订上提高保存代际以更新设置与导出记账。高修订号不能代替前版。同修订、同代际的重试只有在整份文档与磁盘一致时才返回成功。列表删除使用弹窗打开时的版本。删除成功后登记墓碑，迟到的保存不得重建文档。遇到未来版本、符号链接或路径越界时拒绝写入。
- 草稿与缩略图各自使用同目录独占暂存件。遇到旧版遗留的同名 `.json.tmp` 或 `.thumb.tmp` 时，暂停该草稿的保存、删除和备份恢复，保留现场。扫描发现遗留的 `<id>.json.tmp` 或 `.<id>.json.<随机值>.tmp` 时，无法确认素材引用是否完整，暂停本轮素材回收。
- 自动保存、显式保存、导出记账、离场刷新和丢弃使用同一窗口的写入顺序。打开已有草稿和显式保存成功时记录可还原的基线。选择“不保存”会等待在途写入结束，已有草稿以更高修订恢复基线内容。仅本窗口新建且从未显式保存、磁盘前版仍相符的草稿可以清理。发生冲突或写入失败时保留编辑内容、活动素材和窗口，不触发离场回调。
- 仅凭进程重建后保留的文档 ID 无法确定中断前基线。此时打开磁盘快照并提示用户，暂停自动写入与丢弃，手动保存后建立新基线。主件损坏时需在列表明确恢复可读备份。恢复前重新核验主件并保留备份，若其他窗口已经修复主件则停止恢复。素材回收保护草稿及其备份、会话基线、撤销历史、水印预设和持久化批量队列。
- 预览采用原子 latest-wins 校验 `(sessionId, documentId, revision, draftSeq, jobId)`，先快速交互预览再自动精算高清帧，旧任务晚到直接回收；吸色采用原子递增事件 `EyedropperSampleEvent` 交接给目标控件；错误与状态提示分离 `errorMessageId` / `statusMessageId` 避免覆盖；离开选图/SAF/分享触发的 `ON_STOP` 不会取消或销毁活动编辑状态，返回 `ON_RESUME` 自动清理挂起启动令牌。
- 相册导出在 Android 29+ 使用 MediaStore `IS_PENDING` 发布，失败只清理本次新建项；Android 26–28 使用 SAF `CreateDocument` / `OpenDocumentTree`；分享使用 `KiyoriPaths.imageProcessingShareDir` 独立只读副本与 `FileProvider`，退出编辑器不立即删除，按过期策略清理。

## 模型与原生超分进程

- 完整保留 `tumuyan/RealSR-NCNN-Android@0eb16763761e46f55c6223439ca1ad20216bc4ab`（1.13.2）隔离运行链：`PrepareRealSrRuntimeTask` 校验固定长度与 SHA-256、AArch64 与 16 KB 对齐；独立子进程 argv 无 shell 执行；`RealSrModels` 经 `DOWNLOADS` 代理按需 Range 断点下载并校验 SHA-256 与文件锁。
- AI 超分支持作用于底图或当前合成画面，生成可撤销的派生素材而不覆盖原图：仅超分底图时同步按倍率放大所有标注/图层坐标与字号，保留独立水印；对合成画面超分时因水印已烤入结果图，自动关闭文档独立水印开关避免二次叠印；完成后留在同一编辑文档，可继续编辑并由统一导出器编码为 JPEG/PNG/WebP。
- 对含透明通道图片，`RealSrRunner.runWithAlphaPreservation` 拆分 RGB 与 Alpha：RGB 由 AI 模型超分，Alpha 同步双线性插值放大并合成 RGBA，避免透明区域静默变黑/变白，并在结果文案中明确说明。

## 验证边界

- 坐标、透视单应矩阵、比例锁裁剪、画板非重采样扩展、48MP 降采与小区域 1:1 解码、无副作用 `EXTRA_OUTPUT` 探针、非导出内部图库入口边界、迁移、几何、模型清单、Range/断点、RealSR argv、真实像素（非线性调色、曲线、滤镜、马赛克、虚化、橡皮、分块 halo、8 类 EXIF、格式文件头与目标体积）、草稿多实例协调与 `persistGeneration` 故障注入、统一返回状态机、布局预算及 16 组多断点/深浅/大字体/英文生产 Composable 布局截图均由定向自动测试覆盖。
- 真机系统相册 `ACTION_EDIT` 唤起与 OEM 返回、真机触控/双指/IME/预测返回/TalkBack 现场、大图真机峰值内存与发热、RealSR GPU/CPU 实际推理、API 26–28 真实 SAF 文件夹选择与延迟分享读取仍为 `verification_pending`，详见[统一图片编辑器专项](../../TODO/image_editor/index.md)与[工具箱指南](../../user-guide/toolbox.md#图片处理)。
