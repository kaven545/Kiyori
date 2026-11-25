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
  - 内置文件管理/图库查看器（`FileManagerImageViewer`）提供“编辑”动作，启动 `ImageEditorActivity` 并在返回后保持原图库队列、位置与目录来源；
  - 独立 `ImageEditorActivity` 仅注册 `image/*` 的 `ACTION_EDIT` 与显式标签“在 Kiyori 图片编辑中打开”的 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`，保留 `MainActivity` 原有 AI 附件分享与通用 `ACTION_VIEW`；
  - 外部 `ACTION_EDIT` 默认通过“保存副本”返回只读 `FileProvider` URI；若调用方提供独立且可写的 `MediaStore.EXTRA_OUTPUT`（与源 URI 不同），仅作为显式可选目标，绝不静默覆盖原图，且失败时绝不删除非本应用新建的外部文档；
  - 外部请求按一次性 `requestId` 消费，若当前存在未导出草稿则弹出冲突仲裁（保存草稿并打开 / 作为图层添加 / 取消），不静默覆盖活动文档。

## 非破坏文档、坐标与单一渲染计划

- 持久化文档 `ImageEditorDocument` 采用版本化 schema（当前 `v1`），包含画布几何、私有素材引用表、有序图层栈（底图、图片叠加、文字、涂鸦、形状、隐私遮挡、局部调节）、15 项非线性/空间调色参数、RGB/分通道单调三次 Hermite 曲线、HSL 6 分色、10 套内置滤镜预设、景深虚化、水印、拼图布局及导出设置。
- 撤销/重做通过唯一命令事务提交（上限 50 步），保存结构快照而非全尺寸位图；滑杆连续拖动、单笔绘制与对象拖拽均在草案期实时预览，确认后合并为单条原子历史；取消草案不落历史。已导出状态基于视觉内容摘要 `contentHash()` 判断：导出修订 `N` 后继续编辑到 `N+1` 显示未导出，撤销回相同视觉内容时准确识别为已导出。
- `EditorCoordinateMath` 与 `ViewportTransform` 是唯一坐标真源：视口缩放/平移仅影响查看；文档逻辑坐标与输出像素坐标通过同一正/逆矩阵转换（不可逆奇异矩阵安全拒绝），保证“先画后裁”与“先裁后画”在预览和导出完全一致；透视矫正强制校验四边形凸性与非退化面积。
- `ImageRenderPlan` 编译不可变渲染计划，由 CPU 参考引擎 `ImageRenderEngine` 在 API 26–36 统一执行（不以 API 31/33 限定的 `RenderEffect`/`RuntimeShader` 或截屏 View 冒充导出，不用单个 4×5 `ColorMatrix` 冒充阴影/高光/曲线/清晰度/锐化/降噪）：
  1. 底图或长图/网格拼图合成（EXIF 归一、sRGB `ARGB_8888`）；
  2. 非线性全局调色（EV 曝光、中调亮度、对比度、亮度加权高光/阴影/白场/黑场、色温/色调、饱和度与自然饱和度）、曲线 LUT、HSL 6 分色及按 `intensity` 混合的滤镜（强度 0 严格恒等）；
  3. 空间算法：边缘保护双边降噪、清晰度局部对比、预乘 alpha 反差蒙版锐化、分块带 halo 邻域预乘近似高斯景深虚化（零接缝、无透明黑边）、径向暗角；
  4. 有序图层合成：隐私层（马赛克/局部虚化/纯色遮挡）采样下方已合成像素并烤入栅格；涂鸦层在离屏画布执行橡皮擦除，绝不破坏底图；文字层采用 `StaticLayout` 统一排版；
  5. 透视/镜像/旋转/拉直/裁剪；
  6. 单点九宫格或平铺水印（默认不自动添加品牌水印，时间戳在导出开始时冻结）；
  7. 按 `ExportSettings` 重采样并编码。

## 图像输入、安全边界与编码

- 外部导入优先使用系统 Photo Picker，辅以 SAF 文件选择器，不额外索取全图库权限；`ImageFiles.import(uri)` 仅接受 `content://` URI，内置图库受信任文件走受约束的 `importTrustedInternalAsset`（拒绝符号链接并复制到私有受管素材目录）。
- 识别真实文件头与解码能力，不依赖扩展名；支持 JPEG、PNG、WebP 及设备可解码静态 HEIF/AVIF；动画 GIF/WebP 按静态首帧导入并明确提示；当前工作空间为 sRGB SDR，不宣称保留动画、RAW 或 HDR gain map。
- 保留既有安全上限：单次最多 24 张、单张 200 MiB、累计 512 MiB；输入最多 1.28 亿像素；输出单边最多 32768、总计 3200 万像素；分配前以 `Long` 算术预检堆内存峰值与磁盘可用空间。
- 尺寸工具支持自由双向缩放（像素 1–32768 或百分比 1–800%），普通插值缩放与 AI 超分明确区分；批量模式对每张图片保持各自原比例，执行前整批预检并以“第 N 张”报错，支持逐项成功/失败/取消状态及失败重试跳过已发布项。
- 导出支持 JPEG、PNG、WebP（API 30+ 支持 WebP 有损/无损切换），并核验真实文件头、非空与解码尺寸；PNG 严格无损不展示虚假品质滑杆；JPEG 透明区域按选定不透明底色合成（透明默认转白）；指定目标文件大小上限时采用有限二分品质搜索，绝不悄悄缩小像素，无法达标时如实报告最小结果；默认清除 GPS/EXIF，仅在用户开启“保留非敏感拍摄信息（仅 JPEG）”时按白名单复制并重写方向与尺寸。

## 本地草稿、并发与文件归属

- 草稿与私有素材持久化在 `KiyoriPaths.imageEditorDraftsDir` / `imageEditorAssetsDir` / `imageEditorPresetsDir`（位于 `filesDir`，不放临时 `cacheDir`）。
- `ImageDraftStore` 采用 `.tmp` + `fsync` + `.json.bak` + `ATOMIC_MOVE` 原子保存、修订单调保护、删除墓碑防迟到复活、未知高版本 schema 拒绝覆盖、路径穿越与符号链接拒绝；素材垃圾回收严格受活跃 lease（当前文档、撤销/重做栈、导出、批量、AI）保护。
- 预览采用 latest-wins 校验 `(sessionId, documentId, revision, draftSeq, jobId)`，先快速交互预览再自动精算高清帧，旧任务晚到直接回收；进入系统选择器、SAF 或分享触发的 `ON_STOP` 不会取消或销毁活动编辑状态。
- 相册导出在 Android 29+ 使用 MediaStore `IS_PENDING` 发布，失败只清理本次新建项；Android 26–28 使用 SAF `CreateDocument`；分享使用 `KiyoriPaths.imageProcessingShareDir` 独立只读副本与 `FileProvider`，退出编辑器不立即删除，按过期策略清理。

## 模型与原生超分进程

- 完整保留 `tumuyan/RealSR-NCNN-Android@0eb16763761e46f55c6223439ca1ad20216bc4ab`（1.13.2）隔离运行链：`PrepareRealSrRuntimeTask` 校验固定长度与 SHA-256、AArch64 与 16 KB 对齐；独立子进程 argv 无 shell 执行；`RealSrModels` 经 `DOWNLOADS` 代理按需 Range 断点下载并校验 SHA-256 与文件锁。
- AI 超分支持作用于底图或当前合成画面，生成可撤销的派生素材而不覆盖原图；完成后留在同一编辑文档，可继续编辑并由统一导出器编码为 JPEG/PNG/WebP。
- 对含透明通道图片，`RealSrRunner.runWithAlphaPreservation` 拆分 RGB 与 Alpha：RGB 由 AI 模型超分，Alpha 同步双线性插值放大并合成 RGBA，避免透明区域静默变黑/变白，并在结果文案中明确说明。

## 验证边界

- 坐标、迁移、几何、模型清单、Range/断点、RealSR argv、真实像素（非线性调色、曲线、滤镜、马赛克、虚化、橡皮、分块 halo、8 类 EXIF、格式文件头与目标体积）、草稿故障注入、意图解码、状态机及多断点/深浅/大字体生产 Composable 布局截图均由定向自动测试覆盖。
- 真机系统相册 `ACTION_EDIT` 唤起与 OEM 返回、触控/双指/IME/TalkBack 现场、大图真机峰值内存与发热、RealSR GPU/CPU 实际推理及延迟分享读取仍为 `verification_pending`，详见[统一图片编辑器专项](../../TODO/image_editor/index.md)与[工具箱指南](../../user-guide/toolbox.md#图片处理)。
