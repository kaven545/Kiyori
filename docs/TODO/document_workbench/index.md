---
status: verification_pending
---

# 统一文档工作台

## 2026-12-19 第四轮 · 文档查找、编辑与恢复

基线 `0c21349d27`，沿用开发分支 `codex/review-reliability-20261219`，状态 `verification_pending`。

1. 检查磁盘分片、全文缓冲和 Office 索引的查找范围，统一字符边界、结果位置、取消和失效规则。见[查看页](03_format_viewer.md)。
2. 复核替换、撤销、AI 建议和编辑容量的提交条件，覆盖超限、空命中与跨修订。见[工作台](02_professional_workbench.md)。
3. 核对草稿发现、读写、另存与导出回执，区分提交前失败、外部结果未知和本地收尾异常。保留版本 2 草稿、旧 JSON 和现有唯一工作区。
4. 用宿主差分测试、边界输入、工作区回归和设备清单验证。范围不含原生办公引擎、外部阅读器、应用版本与下载模块。

### 本轮验证记录

| 范围 | 用例 | 状态 |
| --- | --- | --- |
| `DocumentLiteralSearchTest` | 16 项，含 5000 轮随机分片与朴素整串扫描比对、重叠候选、组合符号、大小写和取消 | 独立 JVM 通过 |
| `DocumentSectionReaderTest` | 9 项，含跨缓冲代理对、空分片、超过 Int 的累计坐标、截断与停止读取 | 独立 JVM 通过 |
| `DocumentEditBatchTest` | 15 项，含 3000 轮替换、反向恢复与 UTF-8 长度比对，500 万字符间隔与超大扩展预检 | 独立 JVM 通过 |
| `DocumentDraftCodecTest` | 14 项，含精确版本 2 字节布局、所有截断前缀、等长旧文件回执、旧 JSON 和大草稿 | 独立 JVM 通过 |
| `DocumentCopyTargetTest` | 6 项，含同一文档的树授权 URI、加号与空格、根目录和同名冲突 | 独立 JVM 通过 |
| `DocumentFindPageTest`、`DocumentWorkspaceTest`、`DocumentTextDraftTest`、`KiyoriSearchFieldLayoutTest` | 新增 13、11、3、1 项，另更新工作区替换测试与阅读翻页设备测试调用 | 未执行 |

JDK 21 以 Java 17 语言级别编译 7 个生产文件，临时测试副本去除 JUnit 注解并使用独立断言运行器，`-Xss256k -Xmx192m` 下通过 60 项。单元测试与 Debug 构建按顺序执行下列命令，均在下载 Gradle 9.9.2 时遇到 `Network is unreachable`，未开始 Kotlin 编译或 Android 测试。没有生成 `build/android/app/outputs/apk/debug/app-debug.apk`。后续应在具备仓库规定工具链和 Android SDK 的完整检出中复验。

```bash
./gradlew :app:testDebugUnitTest --tests 'com.kiyori.feature.documents.*' --tests 'com.kiyori.ui.components.KiyoriSearchFieldLayoutTest' --no-daemon --console=plain
./gradlew :app:assembleDebug --no-daemon --console=plain
```

### 合并前现场检查

| 场景 | 操作与判据 |
| --- | --- |
| 磁盘 TXT 与 EPUB | 用跨三片、带 emoji 的短语，在首章查找末章内容。逐处确认跳转与高亮，取消后切换文件，无旧结果残留 |
| Markdown 与代码 | 两倍字体、小窗口和键盘展开时验证清空、上下跳转、空值替换确认及取消。超限后原文与撤销历史不变 |
| Office | 在超过 200 处命中的样本里选择第 31、200 项，观察卡片跟随、片段高亮、工作表及幻灯片定位 |
| 草稿恢复 | 在可丢弃的测试数据上模拟预写失败、外部返回前中断、已确认后删除失败和重启。逐项核对工作台提示、恢复内容及目标目录的副本数量 |
| 选择器 | 旋转屏幕、取消、切换窗口以及同源 URI 返回。无效回调不应写入。系统提供方已经创建的空文件需在目标处核查 |

## 2026-12-09 Word 浮动底栏背景修复

- 目标：保留「编辑、阅读模式」等胶囊和独立 AI 按钮，消除其下方额外整条宿主背景。
- 实现：Word 原版画布先铺连续桌面背景，再在内部留出底部视口安全间距；保留末页滚动、命中与光标避让语义，不改变其他格式的视口。
- 本机回归：`DocumentOfficeCanvasFrameTest` 1 项核对浅色、深色、手机适应布局三种桌面颜色的底部像素及保留安全距离的实际内容高度；文档 chrome 21 项、视口 4 项均通过。本轮连同账号回归共 36 项，失败/错误/跳过均为 0。
- 串行 Debug 构建成功（1m 52s），标准实包身份、签名、80 个 native 库及运行库契约审计通过；本轮共同产物的大小与 SHA-256 见[账号表单修复记录](../kiyori_account_license/index.md#2026-12-09-注册表单修复)。HONOR 视觉与键盘交互保持 `verification_pending`。回滚仅限本轮画布 inset 接线与绘制顺序差异。

## Word（DOCX）渲染清晰度、适应屏幕、工具抽屉与打字流畅度深度修复（2026-12-07，进行中）

- 基线与范围：`main@8e4f5ca6b97273f383158aa2f0cfa299b77b561f`，针对实测暴露的四大根因（整页缓存仅 96 MiB 导致预渲染驱逐可见页并引发边滑边渲染/反复重绘、双指缩放中阻塞细节层且量化欠采样、`BrowseView` 适应屏幕纸宽越界/68px 糊图/切版式拉伸/键盘高度变化重排、底部抽屉硬编码 `480.dp`/`540.dp` 导致上拉全屏底部大面积留白、逐字编辑清光标/全本重绘/20ms 轮询阻塞）做全链路架构级修复；继续保留工作区既有 5 个 `anime` 修改，不改产品版本、JNI 导出表（17 符号）、依赖、子模块或根 README。
- 渲染清晰度与一次性全量预渲染：在 `DocumentOfficeRenderPlan` 与 `DocumentOfficeReader` 中按设备总内存分配 128–256 MiB 整页缓存预算与 72 MiB 细节预算，按页数自适应求取无驱逐最高分辨率（常规文档 1080–1448px 满血常驻）并将预热上限严格约束在缓存容量内，杜绝 LRU 驱逐当前页引发的边滑边渲染与反复重绘；将量化防抖收紧至 0.985 杜绝欠采样发糊，缩放阈值降至 1.06 且捏合中实时刷新可见高清瓦片，缩小回退时保留按分辨率由粗到细排序的高清瓦片做 GPU 超采样降采样。
- 修复「编辑-适应屏幕」：新增 `documentOfficeMobileFitScale` 贴合实际返回纸宽杜绝宽表格/宽图横向溢出；手机流式模式跳过 68px 糊图改由全宽高清细节瓦片 + 上下 1.5 屏 Overscan 承接且滑动不阻塞；切换原始分页与手机流式时清空跨版式过渡图杜绝拉伸错位；键盘弹收仅改变高度而宽度不变时不重复派发 `.uno:BrowseView`。
- 统一全部底部抽屉样式：新增浏览器同款 `DocumentOfficeDrawerHeader`，将 `DocumentOfficeToolsDrawer`（六标签并接入 `HorizontalPager` 手势切页）、`DocumentFileActionsDrawer`、`DocumentToolsDrawer`、`DocumentOfficeOutlineDrawer`、`DocumentOfficeReadModeDrawer`、`DocumentOfficeImageDrawer` 与 `DocumentReadingLayoutDrawer` 统一升级为 `fillMaxSize()` + `surface` 顶栏 + `weight(1f)` 滚动区，彻底移除 `480.dp`/`540.dp` 上限并消除上拉全屏底部留白。
- 极致打字流畅度与零滚动重组：命令回执轮询升级为 2ms 自适应退避；连续打字队尾合并 `refreshView`；保留 `lastValidInteraction` 与打字常亮光标避免逐字闪烁消失；编辑态优先原子翻转当前可见区热区并延迟后台整页重绘；新增输入法组合态光标处实时浮标预览、140ms 平滑光标滚入动画与持续保留的实时字数浮标；选区悬浮条支持横向滚动防窄屏裁切；解除滚动逐帧触发外层 `DocumentViewerScreen` 重组。
- 主机验证（2026-12-07）：文档领域 JVM 回归 55 类、594 项通过（0 失败、0 错误、1 项缺少显式 APK 输入条件跳过），`:app:compileDebugAndroidTestKotlin` 通过；新增用例覆盖自适应 RAM 预算、无驱逐预热上限、紧致缩放档位、由粗到细超采样排序、`documentOfficeMobileFitScale` 宽表格防溢出、仅高度变化不重排 `BrowseView` 及输入法组合态回调。
- Debug 交付核验（2026-12-07）：串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2m 20s），标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 679,363,810 字节，SHA-256 `bd52ed4b82a20527b0cae6f332de650c68fc8f7f12e9abc976685aba07b75ee4`；`audit_apk.py` 核验 14 个办公库、186 项资源及固定源码 commit `8221e31b3ac356a1623c672912a3d2b492f7e3d1` 通过；显式 `KIYORI_OFFICE_TEST_APK` 运行 `DocumentOfficePackagedRuntimeTest` 1 项通过（0 失败/错误/跳过）。APK 仍包含受保护但未提交的 5 个 anime 修改；真实设备双指缩放清晰度、适应屏幕流式编辑、上拉抽屉视觉与连续打字手感保持 `verification_pending`。

## Word（DOCX）极致 UI 与功能深度完善（2026-12-07，进行中）

- 基线与范围：`main@30f0e4804eb236f970319e2c7a56a4fc2f7634e3`，本轮仅聚焦 Word（DOCX）及共享办公工作台表面，对照本机 WPS 全部 20 张参考截图做全链路 UI 与功能深度完善；保留起点 5 个既有未提交的 `anime` 修改，不改产品版本、JNI 导出表（17 符号）、依赖、子模块或根 README。
- 原生命令与新建文档：逐一在固定 LibreOffice 26.2.6.3 源码核实零弹窗与 `rReq.Done()` 语义后，在 Kotlin/C++ 双端新增 `.uno:ResetAttributes`（清除格式）、`.uno:InsertLinebreak`（软换行）、`.uno:InsertColumnBreak`（分栏符）与 `.uno:SetHyperlink`（仅接受校验后的 HTTP/HTTPS 地址与有界单行文字），并将 `.uno:StyleApply` 扩展至 `Title`、`Subtitle`、`Heading 1`–`Heading 4`、`Quotations`、`Text body`、`Standard` 九种内置段落样式。新增 `writeBlankDocxPackage` 与 `DocumentWorkspace.newDocument("*.docx")`，支持从新建文档弹窗创建合规 A4 OOXML `.docx` 并直接进入原生 Writer 会话。
- WPS 级 UI 与交互升级：新增浅/深色自适应 `DocumentOfficePalette` 覆盖全部办公浮条与抽屉；编辑底栏新增左下角实时字数浮标、主胶囊活跃高亮、带当前色条的动画二级工具条（格式/段落/插入/字色/高亮/样式）及按需直达对应标签页的 `···` 跳转；重构六标签工具面板（论文工具/开始/插入/查看/审阅/画笔），修复开始页段落图标重复问题并升级字号预设步进器、6×6 交互式可视化表格选格、超链接弹窗、阅读进度滑块、五色非破坏性护眼/背景滤镜、音量键翻页与三段画笔/四档笔宽选择；画布支持闪烁光标、光标自动滚动入视口、直接拖动水滴选区柄框选及选区悬浮快捷条（加粗/高亮/批注/清格式/删除/全选）；硬件键盘新增 `Shift+Enter`（软换行）与 `Tab` 输入；文件抽屉去重重复的分享行并自动加载字数；大纲抽屉升级为目录/书签双页签并支持长目录筛选；阅读模式选择抽屉升级矢量示意图；可视化阅读升级结构摘要仪表面板；查找结果卡片支持命中关键词高亮与一键清空。
- 主机与原生验证（2026-12-07）：C++/JNI 桥接回归 `ci/test/test_office_native_bridge.py` 3 项通过（覆盖新增命令及非法链接/参数拒绝）；文档领域 JVM 回归 55 类、589 项通过（0 失败、0 错误、1 项缺少显式 APK 输入条件跳过），`:app:compileDebugAndroidTestKotlin` 通过；文档检查 617 文件、0 问题；正式开发准备 PASS。
- Debug 交付核验（2026-12-07）：串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2m 18s），标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 679,326,650 字节，SHA-256 `45251fd4843ecfd7f41910364bd7126d7e4a31b1f5b18bc8ccb30c97055fb9b9`；`audit_apk.py` 核验 14 个办公库、186 项资源及固定源码 commit `8221e31b3ac356a1623c672912a3d2b492f7e3d1` 通过，单一 Debug Launcher 与运行库打包校验通过；显式 `KIYORI_OFFICE_TEST_APK` 运行 `DocumentOfficePackagedRuntimeTest` 1 项通过（0 失败/错误/跳过）。APK 仍包含受保护但未提交的 5 个 anime 修改，不将其冒充干净候选树产物；真实设备交互、触控拖动选区、输入法、LOK 往返保真与像素级效果保持 `verification_pending`。

## WPS 办公界面与画布修复（2026-12-02，进行中）

- 目标与基线：`main@9517f8f80b1ae125426d6f00c6b5bf12dab84135`，按本机 WPS 参考目录全部 20 张图片完善阅读、编辑与工具；首先修复连续修订闪白及混合横竖页偏窄左偏。
- 计划：缓存与失效/坐标根因 → 阅读编辑悬浮工具和真实输入 → 文件与多 Tab 工具能力 → 文档领域 JVM、native bridge、文档检查 → 串行 Debug APK 核验 → 精确提交推送 `origin/main`。
- 约束：保留起点 5 个 `anime` 修改；Workspace 为唯一业务 owner；设置不初始化引擎；产品版本与 JNI 导出不变；不操作设备、不升级依赖、不改根 README。
- 风险与回滚：旧修订只能作同文档过渡显示，不准提交为新内容；所有编辑仍经有完成身份的队列。回滚仅撤销本轮办公差异，已推送使用新修复提交，不覆盖用户工作。
- 验收：连续修订和尺寸变化保帧、有界缓存、无旧修订渲染、混合页适宽居中、IME 组合输入与命令边界、四项胶囊/独立 AI 和抽屉状态；真实设备帧时、LOK 编辑及逐像素效果保持 `verification_pending`，不能用构建代替。
- 参考审阅：已逐张查看全部 20 张图片（3 张现状、17 张 WPS）。覆盖基础显隐与文件菜单、阅读选择与沉浸模式、编辑/IME/格式/段落/图片/插入二级条，以及开始/插入/查看/审阅/画笔面板；图片仅作本机参考，未加入仓库。
- 缓存与几何：整页 fallback 按页码跨修订增量合并、保留不同像素尺寸的旧图；细节层保留尚未替换瓦片，预算统计两代总占用。合并几何查询前的失效、阻止旧 view 发起绘制、去除 composition 写入和纸张 `setShadowLayer`；中位页宽适宽，混合页共享中心线，点选映射回真实纸框。后台绘制去重，可见页淘汰后补画；超长文档仍受字节预算约束。
- 已实现的界面与能力：Office/PDF 四项胶囊加独立 AI、Word 编辑二级浮条与 IME 紧凑条、六 Tab 分组工具、文件输出卡；真实组合输入/回车/退格和原生格式命令；相机/系统相册/文件图片输入；本地章节卡片与连续重排阅读；AI 请求预设、统计、导航、朗读和原有打印链。
- 内容与输出边界：阅读/查找/AI 索引绑定当前内容修订，分享冻结并核验当前正文副本而非旧原文件；分享不标记已交付。画笔提供归一化页坐标笔迹、荧光笔、整笔橡皮、手指开关、撤销/重做/清除和原子持久化；恢复完成前不编辑正文，有批注时阻止正文重排。分页 PDF / 当前页 PNG 从新绘制页面生成，目标回读摘要后确认，未知写入保留私有副本供用户明确另存或删除。
- 本轮已核实：`:app:testDebugUnitTest --tests "com.kiyori.feature.documents.*" :app:compileDebugAndroidTestKotlin --no-daemon --console=plain` 成功，51 类 540 项、0 失败/错误、1 项因未指定 APK 条件跳过。原生画笔像素覆盖 API 28/35；完整 PDF/PNG 导出回读属于 Android 测试，仅编译未现场执行（本机 Robolectric 4.18 没有 PDF API 替身，不能以返回空句柄的 JVM 环境作现场证据）。native bridge 3 项通过，覆盖真实 Linux C++ 核心与 JNI 守卫，不是 LOK 设备执行；文档检查 617 文件、0 问题；正式开发准备 PASS。
- Debug：串行 `:app:assembleDebug --no-daemon --console=plain` 成功（2m 8s）；标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 697574261 字节，SHA-256 `93cbd90806cd320ab0bd5e7a657ad58bd742875b433db9433b630f70bf2951b0`。身份 `com.kiyori / 1 / 0.1.0`、minSdk 26、targetSdk 36、`arm64-v8a`，V2 签名及 16 KiB ZIP 对齐通过；14 个 Office 库、177 项资源摘要通过，APK bridge 的 17 个 JNI 导出与未改动的 map 完全一致。APK 从保留既有 anime 修改的工作树构建，不将其冒充只含候选提交的干净树产物。
- APK 补验：显式设置 `KIYORI_OFFICE_TEST_APK` 指向上述产物，单独运行 `DocumentOfficePackagedRuntimeTest` 成功（1 项、0 失败/错误/跳过）；生产资源 owner 从实际 APK 提取、验证并重新打开资源。该项是宿主资源导入证据，不是 Android native/LOK 启动或文档往返证据。
- 接续边界：后续字体/表格及手机流式编辑实现见下方迭代记录；表格高级操作、形状、文本框、图表、格式刷/分栏、页眉页脚/脚注、修订审阅对象等能力仍未完整闭合，不能将六个 Tab 已存在写成全部 WPS 能力完成。文件位置导航、截图逐像素、真实 LOK 回调/往返、输入法与多指手势、热量/帧时仍待后续实现或现场验收。

### 语音与扫描文字插入（2026-12-02，进行中）

- 基线与范围：接续 `8f8e1e4229dd30562cb8b9334a544c479aa7b525`，补全编辑二级条的语音输入、思维导图、扫描文本、语音记事，以及插入 Tab 的同源入口；继续保留 5 个既有 anime 修改。
- 实现：系统语音活动返回候选文本；语音记事明确标为转文字，不存音频。扫描复用已有本地 ML Kit 中文模型和有界私有图片输入。思维导图填写既有 AI 面板预设，须用户明确发送，不以按钮触发模型调用。
- 安全与状态：结果先进入 Workspace 持有的审阅窗口，支持修改、复制、取消和确认插入；绑定身份、代际、修订及请求 token，重复/跨文档结果不写入。原生修订已变化时保留文字供复制，禁止自动插入过时位置；审阅结果参与离开保护但不宣称跨进程持久化。
- 风险与验证：系统语音服务可自行决定是否联网，离线优先只是请求；扫描取消后须等底层任务完成再释放图片，确保不会提前回收识别位图。重点回归确认前零编辑、陈旧结果拒绝、识别失败与立即取消清理、输入字节预算。JVM/构建结果待本轮回填；实际语音服务、ML Kit 识别质量和触摸视觉为 `verification_pending`。
- 回滚：仅撤销本轮文档领域文件与文档，不改变依赖、原文件、JNI、版本或其他领域。
- 最终 JVM 回归：文档领域 52 类、549 项，0 失败、0 错误、1 项缺少显式 APK 输入条件跳过；`compileDebugAndroidTestKotlin` 通过。新增用例覆盖审阅前零写入、重复确认只提交一次、正文修订变化拒绝插入、长结果保留供复制、NUL/不完整 Unicode/超限拒绝、输入失败可重试、调度前立即取消和实际图片输入流释放。取消用例发现 IO 清理切回已取消上下文后跳过状态复位的问题，已将资源与状态收尾放入同一不可取消范围并回归通过。
- 文档检查：617 文件、0 问题；本轮同步修正用户指南和原生引擎文档中已过期的只读/未开放输入说明。
- Debug：串行构建成功（1m 49s），标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 697602419 字节，SHA-256 `67b4a61586a19c7270a9dbc438fc1097f8461d22244ecbdb4fc1ff16c3abc3e8`；`com.kiyori / 1 / 0.1.0`、minSdk 26、targetSdk 36、`arm64-v8a`，V2 签名及 16 KiB ZIP 对齐通过；Office 14 库与 177 项资源摘要通过。APK 包含保留的既有 anime 源码修改，不宣称是仅候选提交的干净树构建。系统语音、本地 OCR 质量、LOK 往返和像素级效果仍为 `verification_pending`。

### LOK 带参数命令完成回执（2026-12-03，进行中）

- 基线：`833b1162d5ea4086dbadbc175dc51a50ecceb166`；语音/OCR 迭代新鲜克隆及推送已核验。继续保护原有 5 个 anime 文件。
- 已核实根因：固定上游 `SfxDispatchController_Impl::dispatch` 无参数路径使用 `SfxRequest::IsDone()`，带参数路径经 `SfxDispatcher::Execute` 仅返回 `GetReturnValue()`；`SwBaseShell::ExecTextCtrl` 应用字体/字号后只设置 `Done`，可能使真实修改被回报为失败。宿主严格拒绝不明确回执的规则不能放宽。
- 方案与范围：在固定上游的 LOK 调用路径中，将已完成且无显式返回值的请求转换为明确完成回执；保留已有返回值（含显式 false），不把空返回值或存在参数本身当作成功。以新锁定补丁维护源码/补丁摘要，复用既有 WSL 编译树与资源生成、ELF/打包校验入口；JNI 导出、产品版本与原文件保存协议保持原合同。
- 验证与风险：先审阅实际调用链和补丁、核对源码/活动进程，再进行输入门禁回归、真实核心增量编译、资源重建、native bridge、文档领域及串行 Debug 验证。新核心完成前不覆盖已核验候选运行时；真实 LOK 对象编辑、保存往返和逐像素效果仍需 Android 现场证据。
- 回滚：使用已审阅的反向补丁或独立固定 checkout，保留当前可核验运行时及构建证据；不重置源码树或删除未知输出。
- 接续能力：回执修复后接入已捆绑字体族选择和原生空表格插入，双端限制字体、参数类型、行列和表格选项；沿用当前编辑队列、未导出保护及原生撤销。同步补齐识别弹窗窄屏滚动和系统活动按文档隔离，避免迟到活动结果进入另一文档。
- 已实现：五个已捆绑西文字体族选择、1–50 行/1–20 列空表格及标题行选项，提示原生选区替换；表格仅在明确完成后关闭，提交期间拒绝重复点击。工作台不再把 `execute` 的空结果回报为成功。识别结果弹窗支持纵向滚动，语音/OCR 活动 launcher 按文档身份隔离。
- 已核验（2026-12-03）：新增补丁摘要及源码门禁回归 43 项通过（1 项 WSL 现场入口按条件跳过），真实 WSL 核心增量编译成功；新资源 178 项、库记录 14 项逐一摘要匹配，C++ 共享运行时仍唯一复用播放器 AAR。旧运行库保留在 `work/office-runtime-before-completion-20261203`。真实 C++/JNI 守卫 3 项通过；最终文档 JVM 52 类 551 项、0 失败/错误、1 项因缺少显式 APK 跳过，AndroidTest 编译通过；文档检查 617 文件/0 问题，正式开发准备 PASS。
- 后续边界：以上主机及编译证据不能证明真实 LOK 字体/表格对象保存往返、设备布局或像素效果。手机流式编辑、表格高级操作、其余插入和审阅对象仍未完整闭合，继续保持 `verification_pending`。
- Debug 交付核验（2026-12-03）：标准 `:app:assembleDebug --no-daemon --console=plain` 成功。发现增量 ZIP 留有约 95 MB 空洞，保留原包后移开标准输出并重新构建（1m 22s），13980 个 ZIP 条目的解压内容 SHA-256 完全一致。提交前去除补丁末尾多余上下文空行，重新核验反向应用、43 项构建合同及资源来源清单；再次构建（1m 27s）只改变 source offer 的补丁及两份清单，其余 13977 个条目内容摘要一致。最终标准 APK 为 674208145 字节，SHA-256 `0bb6ca451b7f34784c3b4a6c44cbb3212cb6c5b1fbbb4768aa8aafe2bdb75b50`；V2 签名、16 KiB 对齐、arm64-v8a、`com.kiyori`/`0.1.0`/`1`、min26/target36 均核验通过。包内 14 库/178 资源摘要匹配、211846 个 DEX 类无重复、大 ZIP 空洞已消除；APK 仍包含已保护但未提交的 anime 代码，设备执行为 `verification_pending`。

### 原生手机流式编辑布局（2026-12-03，进行中）

- 基线：`main@52f10da2751987df2c614bff558ab3314e846f65` 已通过新鲜克隆并推送，继续保护原有 5 个 anime 文件；字体/表格迭代交付不代表完整 WPS 目标完成。
- 根因与目标：固定上游 Writer 的 `PaintTile` 会以瓦片区域调用 `VisPortChgd`，`GetBrowseWidth()` 与浏览单页最小高度又依赖该可视区域。需把手机流式排版的逻辑视口与临时瓦片绘制区域分开，实现同一原生正文在手机流式和原始分页版式间切换，不能继续以页面缩放冒充流式编辑。
- 方案：逐文件锁定源码补丁，在 view 生命周期中保存稳定逻辑宽高；复用标准 `BrowseView`/`PrintLayout`，在固定源码中为前者声明 `WidthTwips`/`HeightTwips` 的 Int32 参数，避免 `SvxSizeItem` 按不同 item pool metric 换算尺寸。通过现有 JNI/命令队列执行，布局完成后才投影工作台状态，视图命令不推进正文修订；屏幕尺寸变化按当前文档/代际合并处理，不创建第二份正文。
- 源码设计：浏览布局去除 LOK 固定 200 mm 最小宽度，改用已明确设置的逻辑视口及稳定 240 twip 边距，保留宽对象的原生最小尺寸；最小高度、段落限宽和新页面初始宽度也不再随瓦片改变。视图偏好不写成其他文档的默认值，DOCX 导出不写入受控手机视口的 Web 阅读偏好；显式受控初始化恢复原始分页布局，保留原有 modified 状态。8 份新增逐文件补丁连同原 3 份摘要受统一门禁约束，不改变 JNI 导出或方法签名。
- 约束与风险：JNI 导出及原方法签名、产品版本、Workspace 所有权不变；分页笔迹、页面图/PDF 与布局坐标的关系必须显式处理，不能自动切换或把旧版式坐标套到新布局。完整核心编译和新运行库核验之前保留已验证运行库，不覆盖原文件或用户工作。
- 验证计划：先核对 SDI 参数映射、版式宽高及边距调用点；再执行源码门禁、真实核心编译、C++/JNI、视图命令/状态/尺寸合并 JVM 回归、文档及串行 Debug 验证，核对 source offer 和最终 APK。真实 LOK 手机编辑、横竖屏/IME、对象往返和像素效果继续保持 `verification_pending`。
- 已实现：实际画布尺寸/密度/系统字体倍率接入受控原生视口，90 ms 合并连续尺寸请求；按钮仅在原生确认后高亮，查看面板可恢复原始版式。布局命令不推进正文修订或清空正文索引，不创建第二正文。流式/切换期间拒绝页坐标画笔、历史笔迹恢复、分页 PDF/PNG 及打印；正文重排后同样不能撤销恢复旧笔迹。IME 条只保留五个编辑入口及固定工具/键盘，工具 Tab 采用黑色加粗和蓝色短条、明确关闭图标。
- 核心核验（2026-12-03）：受控源码十一份补丁已应用，r4 真实 WSL 核心编译成功；源码/资源/原生打包合同 43 项、0 失败，1 可选 WSL 入口跳过。最终运行时 186 项资源、14 条库记录逐一摘要和 16 KiB ELF 对齐通过；核心 SHA-256 `cefe4015d57c69482f13bc3cd26f4510e9089aa0ada9f7fd3b05734a9f719729`。前一运行时保留在忽略目录 `work/office-runtime-before-mobile-20261203`。C++/JNI 主机守卫 3 项通过。
- 最终源码回归（2026-12-03）：文档领域 JVM 53 类、559 项，0 失败/错误、1 APK 条件跳过；AndroidTest 编译通过。覆盖尺寸换算/合并、旧文档测量拒绝、实际回执后投影、未知结果不重放、正文修订与几何失效分离、索引保留、笔迹历史与分页输出守卫，以及流式长页默认高清瓦片策略。过渡底图保留旧版式比例。文档 617 文件/0 问题，正式开发准备 PASS；真实设备动态版式、输入法及像素效果不在这些主机证据内。
- Debug 核验（2026-12-03）：串行构建成功，标准 `build/android/app/outputs/apk/debug/app-debug.apk` 为 674228288 字节，SHA-256 `8c26af65a508aca120219a5f2d22e1e8d3d21b5e3b9d947b151e0a25c6002824`；`com.kiyori / 0.1.0 / 1`，minSdk 26、targetSdk 36、arm64-v8a。V2 签名、16 KiB ZIP 对齐与办公库摘要通过，APK 桥接库 17 个 JNI 导出匹配未修改的 map，ELF LOAD 对齐满足 16 KiB；211858 个 DEX 类无重复，未发现异常 ZIP 空洞。旧 APK 与中间版仅保留在忽略目录，不作为本次最终产物。APK 仍从包含受保护 anime 改动的工作区构建，不能冒充干净候选树产物。
- 实际 APK 资源补验（2026-12-03）：显式 `KIYORI_OFFICE_TEST_APK` 指向上述最终 APK，单独运行 `DocumentOfficePackagedRuntimeTest`，1 项、0 失败/错误/跳过，实际包内资源提取、摘要验证和重新打开通过；该主机证据不等同 Android/LOK 初始化、触控或文档往返验收。

### 文件位置与原生插入工具（2026-12-03，进行中）

- 基线与授权：`main@359509753a3a72fad42f886673d09f5b300239b4` 已新鲜克隆、推送并核对三方 ref；继续原 WPS 工作台范围，保留原有 5 个 anime 修改，不操作设备、不升级依赖、不新增 JNI 或正文所有者。
- 计划与影响面：复用现有文件管理路由，接通查看页文件位置入口，统一源目录解析并沿用 Workspace 离开保护；随后将已核实的脚注、尾注、固定日期/时间及页码字段标准命令接入原生队列和插入工具。涉及文件动作策略、查看页/宿主接线、Workspace、Office 命令双端及相应回归和权威文档。
- 成功条件：本机/Linux 源文件定位真实父目录并保留环境；草稿/外部 URI 不泄露私有快照目录；异步离开和未导出修改不能丢失会话。原生字段实际回执后才触发后续键盘操作，沿用正文修订/撤销/导出保护。运行文档领域及必要 C++ 回归，文档检查和串行 Debug 核验后仅提交本阶段文件。
- 风险与回滚：定位属于导航，不能清空当前文档来绕过离开保护；脚注/字段不使用应用端字符串或第二模型冒充原生对象。失败保留真实错误，不自动重放。设备输入、字段/脚注保存往返及像素效果继续 `verification_pending`；回滚仅撤销本阶段专项差异。
- 已实现：文件抽屉经现有宿主路由定位真实源父目录，列表和查看页共用解析；Workspace 在草稿持久化或未导出原生修改保护后才决定离开，回调绑定文档身份与环境，URI 不映射私有快照。统一操作状态也覆盖版式切换和批注保存，避免 UI 显示可离开而 owner 拒绝。
- 原生插入：固定源码 `textsh1.cxx` 的脚注/尾注分支及 `textfld.cxx` 的日期、时间、页码、总页数字段均有标准直接执行及 `Done` 路径；固定日期/时间使用原生固定字段，页码字段明确为原始版式当前光标处插入。沿用双端显式命令清单、单次结构插入准入、正文修订及撤销；面板销毁后不执行迟到的关闭/键盘回调。C++/JNI 主机守卫 3 项通过，未执行 LOK 设备对象往返。
- 后续边界：现有 DOCX 纯文本索引仅主文档正文，注释正文的检索、阅读/AI 投影尚需单独闭合；本阶段不将插入工具呈现写成所有脚注工作流完成。字段/注释保存和设备交互继续待验证。
- 最终源码回归（2026-12-03）：文档领域 JVM 53 类、566 项，0 失败/错误、1 APK 条件跳过，AndroidTest 编译通过；新增覆盖源路径与环境保留、异步草稿保存、保存失败/外部 URI/未导出修改拒绝离开、六个原生命令及参数守卫、字段等待回执时重复拒绝、正文修订和索引失效。首次测试的同步假后端不能证明等待行为，已改用受控延迟并通过完整回归。C++/JNI 主机守卫 3 项通过，设备与原生对象往返不在本地证据内。
- Debug 核验（2026-12-03）：串行构建成功（2m 19s），标准 APK `build/android/app/outputs/apk/debug/app-debug.apk` 为 674237692 字节，SHA-256 `360ebb2e62c3053b59e5aaf8e79dd46443d10e9a45bfdc7539ae6109eed77325`；`com.kiyori / 0.1.0 / 1`、min26/target36、arm64-v8a，V2 签名和 16 KiB ZIP 对齐通过。14 个办公库、186 项资源摘要匹配，17 个 JNI 导出与既有 map 一致，桥接 ELF LOAD 对齐满足 16 KiB；211871 个 DEX 类无重复、无异常 ZIP 空洞。上一轮已核验 APK 保留在忽略目录；本包仍包含受保护但未提交的 anime 代码，不宣称为干净候选树产物。
- 实际 APK 资源导入补验 1 项通过，0 失败/错误/跳过，生产资源 owner 已从上述 APK 提取、核对并重新打开资源。文档检查 617 文件、0 问题，正式开发准备 PASS；主机资源验证不等同 Android 原生会话或字段保存往返。

### 脚注尾注投影与阅读定位（2026-12-03，进行中）

- 基线：文件位置/插入阶段 `48552728d684b0ef278804dc4c898f35eca446ff` 已通过新鲜克隆并推送，三方 ref 一致；继续原任务，不修改受保护的 5 个 anime 文件。本轮完成提交推送后按用户要求终止，后续实机检查由用户执行。
- 目标与阶段：按实际包内关系读取正文引用的脚注、尾注 → 在既有内容修订索引中接入阅读、检索、统计和 AI → 修复 Workspace 阅读定位校验仍使用原始空分段的根因 → 定向及文档领域回归、文档检查、串行 Debug 和精确 Git 交付。
- 约束与验收：不创建第二正文或持久 schema；保留原正文导航比例，注释标识不冒充原生编号；排除特殊分隔符和未引用条目。外部/缺失/不安全关系与损坏注释显式报错，沿用压缩/字符预算、取消和当前修订保护。阅读跳转使用真实分段及字符坐标，原生页面跳转只定位引用附近，不宣称精确页坐标。
- 风险与回滚：长注释与格式标签不能放大预算或改变原始正文，版式仍由同一原生会话持有。回滚仅撤销本阶段索引和阅读定位差异；设备脚注保存往返、真实触摸和像素效果仍为 `verification_pending`。
- 已实现：实际关系绑定的标准/Strict 脚注、尾注投影，普通 ID `0`、前缀别名、首次引用去重和分隔类型过滤；正文进度不因追加注释改变，展示标识参与投影预算。注释段落保留制表/换行并避免嵌套段落重复计数，阅读/搜索/统计和 AI 共用同一索引；未知、损坏和外部目标显式失败。
- 阅读根因：搜索和目录改用索引实际字符坐标；Workspace 统一从当前修订索引校验 Word 阅读定位、进度和书签，清空索引会取消旧定位。原生文档打开时不再把未就绪分段的已保存阅读坐标钳制到零，等投影就绪后校验，持久化格式未改变。正在执行定向回归，未将源码实现视为设备验收。
- 反向复核：支持合法包根路径及整数空白，拒绝越界/外部/片段目标和重复展开属性；默认命名空间重置不能混入外来文字。阅读、查找、统计与 AI 显式提示提取截断，模型上下文也携带此限制；读取失败在查找栏明确显示。阅读态查找/目录切换到连续正文再按字符定位，避免仅改变后台坐标而停留在卡片总览。
- 最终源码验证（2026-12-03）：文档领域 JVM 54 类、582 项，0 失败/错误、1 项因缺少显式 APK 条件跳过，`compileDebugAndroidTestKotlin` 通过。新增 16 项覆盖真实关系/命名空间与 ID、重复引用和特殊分隔符、缺失/外部/越界/重复/XXE 拒绝、长注释精确坐标、换行/制表/嵌套段落、投影预算与取消，以及真实加载路径下的阅读恢复、进度、书签和修订失效。主机回归不证明 LOK 保存往返或设备像素效果。
- 最终 Debug（2026-12-03）：串行 `:app:assembleDebug --no-daemon --console=plain` 成功（1m 50s），标准产物 `build/android/app/outputs/apk/debug/app-debug.apk` 为 674248032 字节，SHA-256 `08d560f1fa4da47a2eab392530e0de81b8db7052b3d95cdfe2b4163161fac12b`；`com.kiyori / 0.1.0 / 1`、min26/target36、arm64-v8a。V2 签名、16 KiB ZIP 对齐通过，14 个办公库和 186 项资源摘要匹配，17 个 JNI 导出不变且桥接 ELF LOAD 对齐满足 16 KiB；211877 个 DEX 类无重复、无异常 ZIP 空洞。本轮未修改原生核心或资源；上一轮 APK 保留在忽略目录，本包仍包含保留但未提交的 anime 代码。
- 实际 APK 资源补验 1 项通过、0 失败/错误/跳过；生产资源 owner 从最终 APK 提取、核对并重新打开资源。文档检查 617 文件/0 问题，正式开发准备 PASS。候选提交、新鲜克隆与远端 ref 在交付回执核对；本轮完成后停止持续开发，设备安装、原生编辑保存往返和像素体验由用户实机验收，状态保持 `verification_pending`。

## TXT/EPUB 连续行边界与交互复核（2026-09-25）

- 基线及回滚点：干净 `main@f2e7e7df766c2cd55da339cf2125794da85ae0a8`；只读对照 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。
- 目标：覆盖、滑动、仿真与无动画模式连续翻页不重行、不漏行、不以段距作为页首；减少翻页及上下滚动中的重复测量和状态发布；复核目录、朗读、AI 助手、界面、设置的功能与布局。
- 阶段：统一实测行边界与像素取整规则 → 加载、导航、动画生命周期及性能 → 五入口对照与修复 → 原生文字测量/JVM 回归、AndroidTest 编译、串行 Debug APK 核验 → 精确审计提交推送。
- 已确认根因：行几何是浮点数而 LazyList 位移为整数；现有页首裁切采用严格比较，但对齐忽略 1px 内误差，能够隐藏一整行；段距中的落点没有对应的行顶校正。Legado 在 `TextChapterLayout.prepareNextPageIfNeed` 先决定行归属再发布页面。
- 约束：继续使用 Workspace 和 LazyListState；不改写原书及源字符坐标、不增加依赖、不修改 Office/terminal，不安装或操作设备。
- 验收：小数行高、多段距、多字体倍率、跨块/跨章、首尾页、连续正反翻与取消的边界回归；本地证据不替代真实图形管线、设备帧时间、TTS 与模型验收。
- 分页实现：整数绝对页首与统一半像素容差；段距落点对齐；首次回翻以原页首为独占终点；静止页与动画使用同一完整行裁切，删除重复快照裁切。恢复、字号/窗口变化和系统字体倍率变化使旧边界失效；插图加入边界，长图可分屏阅读。
- 性能与手势：稳定布局签名省去当前页重复等帧；行几何随测量缓存，正文分片的 TextMeasurer 缓存由 256 项降为 8 项；无动画不创建页图；慢拖与同向短促甩动分别按距离/速度判定。
- 五入口：目录搜索中添加书签先结束搜索；朗读停止后保留面板、操作使用当前阅读锚点，旧暂停/恢复失败回调校验代际，连续停止串行完成；AI 原文预览复用安全分段、选区从附近原文开始；界面主面板集中对齐/退出/恢复/完成；设置分组在同一面板内前进返回，长标签与大字体不再挤入固定窄列。
- 最终回归（2026-09-25）：文档工作台 44 类、502 项，0 失败、0 错误、1 条件跳过（Office 用例未传显式 APK 输入）；`compileDebugAndroidTestKotlin` 通过。新增连续 3000 行、整数页首误差、首次回翻、段距、插图、快速手势及朗读锚点回归；API 28/35 原生测量覆盖 3 种字体倍率、3 种段距、2 种视口高度和跨块正文。
- 人工查看本机生成的 API 28/35 原生排版 PNG；图像与日志属于构建/工作产物，未纳入交付。文档检查 539 文件、0 问题；正式开发准备 PASS。测试与图像不替代设备动态页面截图、帧时间、真实 TTS 或模型验收。
- Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（1m 53s，239 个任务）；`apps/android/build/outputs/apk/debug/app-debug.apk` 为 588,977,682 字节，生成时间 `2026-09-25 23:50:26 Asia/Shanghai`，SHA-256 `A843F0FA05E50C7C70D68CDB545106D1B813EF9DAACFA1427A4C3675B8D5160F`。身份 `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36，V2 签名与 16 KiB ZIP 对齐通过。
- 交付审查：15 个普通文本文件；未改变子模块、依赖、协议或持久格式，未纳入凭据、构建产物、工作日志、链接或异常大文件。候选新鲜克隆、推送和远端 ref 在交付回执核对。
- 当前状态：实现、本地回归与 Debug 核验完成；设备触摸、动态分页、长书帧时间、TTS 与真实模型验收保持 `verification_pending`，未将本机测试当作现场通过。

## TXT/EPUB 稳定分页与阅读入口（2026-09-25）

- 基线：`main@3ac46e8895d6d44635d86f74e93511d2fe9fa297`，工作区干净；参考 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。
- 目标：修复覆盖、滑动、仿真翻页时内容二次跳变、往返漂移及菜单压缩正文，完善滚动和目录、朗读、AI 助手、界面、设置入口。
- 计划：先闭合固定视口、页首往返与双页冻结事务；再核对章节加载、滚动测量、弹层切换和五入口；最后定向回归、串行 Debug 构建、候选树审计及提交推送。
- 参考链：Legado `HorizontalPageDelegate` / `SlidePageDelegate` 冻结前后页，`TextPageFactory` 用确定的页索引前进后退，`ReadMenu` 独立覆盖正文，`ReadAloudDialog` / `MoreConfigDialog` 为底部面板。
- 边界：复用 `DocumentWorkspace`、`LazyListState`、现有朗读与 AI 所有者，不变更源文本、持久格式、依赖或 Office；回滚单位为本轮提交。
- 验收：翻页锚点的逆操作及失效、正文几何不依赖菜单、双页动画不读取变化中的正文、失败恢复、文档工作台 JVM 与 Debug APK；真实触摸、字体/插图和帧时间保留 `verification_pending`。
- 实现：移除菜单高度对小说内容边距的影响；前后两张不透明页图、目标加载/测量完成条件、手指跟随与取消回弹；同代际 256 条有界页首边界保证往返，首次后翻向完整容纳的页首取整，避免交界漏行。滚动位置不再触发行几何代际和额外校正，动画结束不再次定位。
- 五入口：目录常驻当前位置/书签；朗读语速滑杆与加减、倒计时动作、手动翻页停止语音跟随；AI 默认附近选段并预览；界面补回可达的恢复默认/完成；设置补齐两端对齐入口。界面、朗读、AI、设置共用无暗幕底部窗口。
- 第一轮本地证据：文档工作台 43 类 493 项，0 失败、0 错误、1 条件跳过；文档 539 文件 0 问题；正式准备 PASS。随后首次后翻边界及图片就绪条件有补充，最终证据以下方收尾记录为准。
- 最终本地验证：`:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.documents.*' :app:compileDebugAndroidTestKotlin --no-daemon --console=plain` 成功（5m 12s），43 类 493 项，0 失败/错误，1 项 `DocumentOfficePackagedRuntimeTest` 因未传显式 APK 按条件跳过；新增连续往返与菜单显隐 Android 用例仅编译，未执行设备测试。
- Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（3m 55s）。`apps/android/build/outputs/apk/debug/app-debug.apk` 为 581,366,603 字节，观察时间 `2026-09-25 18:10:46 Asia/Shanghai`，SHA-256 `4F7E0E4CDF563F049D6C6938C611A47CE656955E79246228C31264F4A09511AB`；`aapt` 确认 `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36，V2 签名及 16 KiB ZIP 对齐通过。
- 交付边界：16 个预期文件，未改子模块/依赖/持久格式，无凭据、构建产物、工作日志或链接文件进入候选清单。设备触摸、帧时间、不同字体/插图样本、真实 TTS/模型验收仍为 `verification_pending`；提交推送与候选克隆结果在最终回执核对。

## 阅读设置与小视口继续对照（2026-09-25）

- 基线：干净 `main@056b3b1816da736ce10d57fc1b32e3ffcbb73283`；沿用本任务既有提交推送授权及 Legado 只读参考。
- 当前缺口：`TipConfigDialog.clearRepeat` 的六槽去重尚未迁移，字重/简繁按钮没有选择提示；页式阅读的极小视口未约束上下留白总预算，可能无完整可用行。
- 本阶段：修复信息选择与布局 → 补 JVM/原生测量回归 → 串行 Debug 与产物核验 → 精确提交推送。保持原文及 Workspace 状态所有权，不操作设备，不修改其他文档格式。
- 验收：选择同类信息时只出现在最后选中的位置；空槽保持自由；中文行与大字号首尾行完整；顶部状态可读且无额外持久状态。设备验收仍为 `verification_pending`。
- 回滚点为本阶段基线提交；旧信息配置读取保持兼容，只有用户主动选择才清除重复槽。
- 实现：六槽去重与当前位置/选中项提示、三槽等宽、顶部字重和简繁高亮、共享排版单一复选语义；上下留白预算保留完整正文/标题行，极小窗口提示不替换正文 Lazy 项且暂停无效位置回写。
- 本地回归：42 类、487 项，0 失败、0 错误、1 项既有 Office APK 输入条件跳过；`compileDebugAndroidTestKotlin` 通过。新增 6 项回归覆盖六槽迁移、旧配置兼容、顶部高亮、小视口预算，原有 10 项 API 28/35 native 排版测量保持通过。
- 文档检查：539 个文件，0 问题；源码与设备视觉证据仍分别记录。Debug 与 Git 交付核验随后回填。
- Debug 构建成功（3m 55s，239 任务、23 执行）。APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，581,341,041 字节，观察时间 `2026-09-25 16:57:40 Asia/Shanghai`；SHA-256 `75BD4B5340EE566D589AEDBDB13CF7347410B27E58FA7DDBCE046F0DAF13BAD0`。
- `aapt`：`com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36；V2 签名与 `zipalign -c -P 16 4` 通过。8 文件精确交付清单未含私密配置、构建产物、符号链接或异常大文件，libraries/terminal 不变。
- 当前为本地实现与验证交付，设备、小窗口真实触摸和像素级抽屉验收仍待验证；完整目标中的其余预设/背景对照差异未据此标记完成。

## TXT EPUB 排版根因与 Legado 界面对照（2026-09-25）

- 基线与回滚点：干净 `main@709be8a991450963f26524ac1e0926c661f0b998`；只读参考 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。
- 目标：消除段落样式边界产生的额外空行；中文无空格行按实际宽度两端对齐；对照 `ReadStyleDialog` 的控件顺序、滑条、翻页选择和预设编辑，闭合关联状态与交互。
- 范围：TXT/EPUB 显示投影、排版、界面面板及偏好；保持原文、搜索/书签/朗读坐标、Workspace 与阅读位置唯一所有者。Office、libraries/terminal、首页和网络书源不在范围内。
- 阶段：参考源码与调用链审查 → 排版及面板实现 → 定向 JVM 与 Android 测试编译、文档检查、串行 Debug 构建 → 精确清单审计、候选克隆、提交推送与 ref 核对。
- 风险与验收：分段不得丢字，字距不拆开代理项/组合字符，段末短行和首行缩进遵循 Legado；滑条预览/取消及预设切换不能覆盖新状态；旧偏好兼容。设备视觉、触摸与性能独立记录，不以编译代替现场验收。
- 授权：用户已明确要求全部提交推送；不操作设备、不部署。当前阶段为源码调查与实现，状态 `verification_pending`。

### 实现与验证范围

- 深度对照发现：只给 Compose Text 设置 `Justify` 无法覆盖旧 Android 中文字符伸展；单独的 ParagraphStyle 与合成换行会重复产生空白高度，纯字符串测试无法证明段距正确。
- 正文：零段距自然换行、正段距精确度量、段首投影及源坐标、中文实际行宽校正、长段跨存储片段延续；正文与选择共用 Text，不另建绘制/选择 owner。
- 翻页：覆盖、滑动、仿真的静止页/目标页/快照统一只显示完整行，标题参与测量，页眉页脚预留随字体倍率变化；文末保留定位空间且禁止翻入纯空白页。
- 界面：Legado 顺序的六入口、四行右侧数值滑条、五列翻页动画、48dp 圆形预设和共享排版；按内容高度从底部展开且不压暗正文。新增简繁、字体导入、预设增删、独立排版、页眉页脚三槽及颜色/边距。
- 依赖必要性：`quick-transfer-core:0.2.17` 与参考同版，提供离线简繁词典；`robolectric:4.16.1` 仅用于测试 Android 字体测量，不进入 APK。配置新增字段均可缺省读取；回滚可回退本轮提交，源书不受影响。
- 2026-09-25 本地中间证据：基础 6 项 Android API 28/35 字体测量通过，生成的两张基础阅读图已查看；首次全领域 480 项回归中 2 项新增复杂排版失败，其余通过、1 项既有 APK 条件跳过。已据失败继续修复，最终结果以下续写，不以中间通过代替最终树。
- 文档结构 539 个文件、0 问题；正式准备 PASS。架构检查仍有 7 项 ARCH040/ARCH041，失败信息涉及的 87 个源码文件、主题源和架构快照均未在本轮改变；不更新无关快照来掩盖该项失败。
- 对照边界：当前没有 Legado 的全书分页索引、联网预设导入和网络背景下载；信息栏使用真实章节序号，预设交换沿用 Kiyori 本地 JSON。设备上的像素级抽屉外观、点击/拖动、不同屏幕和帧时仍待现场验收。

### 最终本地回归（2026-09-25）

- `:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.documents.*' :app:compileDebugAndroidTestKotlin --no-daemon --console=plain`：41 个类、481 项，0 失败、0 错误、1 项跳过（既有 `DocumentOfficePackagedRuntimeTest` 缺少显式真实 APK 输入）。Android 测试仅编译，未运行设备用例。
- 新增 native 字体测量在 API 28 和 35 共 10 项通过：零段距、段距增量、三种行宽、正负字距、多段中文、表情/组合音标、实际绘制；同时核对正文非空和规范等价完整内容，防止空投影假通过。
- 规范等价字形与简繁替换均通过源坐标回归；共享/独立排版、配置重载、预设删除重排、长段存储边界及翻页几何回归通过。
- 主机生成并人工查看 `apps/android/build/outputs/reader-layout-qa/api-28.png` 与 `api-35.png`；均为测试产物，不提交，也不等同设备视觉验收。
- 中途测量用例曾发现真实段距、旧系统缩进、混排字距及 NFC 初始化遮蔽错误，均保留回归并修复；最终断言没有放宽。Debug 与 Git 最终回执在下方补充。
- 最终 Debug：`:app:assembleDebug --no-daemon --console=plain` 成功，11m 26s；239 个任务，84 执行。包内运行时检查、单一启动器检查通过。
- APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，578,055,290 字节，观察时间 `2026-09-25 16:21:04 Asia/Shanghai`；SHA-256 `F693A2C74671626346D11EAB1384E34602D428A915023A1DA938EC332E85C187`。
- `aapt dump badging`：`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；`apksigner verify --verbose` V2 签名通过；`zipalign -c -P 16 4` 返回 0。
- 提交范围审计：29 个文件，未包含凭据、私密配置、符号链接、异常大文件、构建产物、`work/` 或子模块改动；源书和 Office 行为未修改。候选提交与远端 ref 由最终交付回执核对。现场验收保持 `verification_pending`。

## TXT EPUB 阅读体验实现交接（2026-09-24）

- 基线与回滚点：干净 `main@554ca0cfa298e48b597b039a7f4187bbd1f59824`；参考只读 `legado-E@8b8de45d7ce7`。
- 目标与范围：承接 Luna 的只读结论，修复阅读主题与系统栏、进度触摸生命周期、目录绝对定位、非滚动模式和密集段落布局，完善界面预览、预设编辑、阅读设置与 AI 来源。
- 阶段：核心交互 → 有界正文与设置/AI → 代码交接；保留 Workspace、LazyListState、模型和语音唯一所有者。
- 约束：不改原书、Office、libraries/terminal 或依赖，不提交推送。用户要求代码编写完成立即停止，因此本轮不运行构建、测试或设备操作，由 Luna 接手收尾。
- 风险与验收：文字投影必须保持 UTF-16 坐标；预览不得泄漏到持久状态；滑条取消必须解锁；嵌套窗口必须恢复系统栏。Luna 需审阅最终差异、运行新增与相关 JVM 回归、文档检查及串行 Debug 构建，再按设备授权验收触摸、视觉和帧时。
- 状态：实现与本地验证完成；真实设备触摸、视觉和帧时仍为 `verification_pending`。

### 收尾证据（2026-09-24）

- 交接代码存在两处编译错误，已修复：`DocumentReaderTheme.kt` 在顶层声明之后残留 `import androidx.compose.ui.graphics.{Color,lerp,luminance}`；`DocumentTextCanvas.kt` 误把 `nativeKeyEvent`（`KeyEvent` 成员属性）当顶层导入。修复后 `:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin`、`:app:compileDebugAndroidTestKotlin` 均通过。
- 清理本轮替换产生的失效实现：正文投影改用 `DocumentNovelTextBlock` 后 `documentNovelDisplayOffset` 已无生产调用方，删除该函数并把仅验证它的用例改为直接断言 `documentNovelParagraphs` 的标题隐藏与源坐标；同时移除本轮新引入的未使用导入（`DocumentTextCanvas` 的 `TextIndent`、`DocumentNovelPresetEditor` 的 `Alignment`）。
- 定向 `:app:testDebugUnitTest --tests '...documents.*'`：458 项，失败 0、错误 0、跳过 1；新增 `DocumentNovelReaderRefinementTest`（6 项）与 `DocumentWorkspaceTest` 预览事务/AI 来源用例已执行。
- 文档检查 `check_documentation.py --base 554ca0cfa298`：539 个文件 0 个问题。
- 串行 `:app:assembleDebug` 通过；`apps/android/build/outputs/apk/debug/app-debug.apk` 大小 `586246466` bytes，SHA-256 `529505A7507E68DB49A1DCFC3AE7CE3F0BF0963E61D7EA2D7241B6F284FE7144`，`apksigner` v2 校验与 `zipalign -c 4` 通过。
- `check_architecture_boundaries.py` 仍报 ARCH040 M-05A1 / ARCH041 M-05A2 漂移；已在干净基线工作树 `main@554ca0cfa298` 复跑，失败项数量与代码集合完全一致（7 项，零差异），确认为基线既有快照漂移，本轮未新增设计系统 import 漂移。
- `:app:compileDebugAndroidTestKotlin` 只证明新增的 `DocumentReaderSliderAndroidTest` 可编译；触摸取消、对角线拖动与离场解锁断言仍需真机运行，不把编译当作设备证据。

## TXT EPUB 阅读体验第二轮深度完善（2026-09-23）

- 基线：干净 `main@7e8ff947f05fe2cd55f589ab6d7e0ddbfa68b8cf`，对照只读 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。
- 目标：修正滚动与排版的性能/坐标问题，完善目录、朗读、AI 助手、界面、设置五入口及模态返回；保留单击展开栏位与章内滑条锁定语义。
- 阶段：源码对照与问题定位 → 正文/五入口实现 → 定向回归与 Debug APK → 精确文件审计、提交推送并核对远端。
- 范围与回滚：复用 Workspace、LazyListState、语音服务和模态抽屉；不改变源文件、Office、libraries/terminal、软件首页或依赖。基线提交可用于逐文件审查与回退，不覆盖用户工作。
- 验收：相关 JVM、文档检查、串行 `assembleDebug`、APK 与候选提交核验；真实设备滚动帧时、左右边距截图、横屏/大字体/无障碍及真实语音为独立现场验收，保留 `verification_pending`。
- 当前阶段：正文与五入口实现、定向 JVM 回归和最终 Debug APK 已完成；正在做精确文件审计，随后提交推送。真实设备视觉、触摸、帧时和语音听感仍保持 `verification_pending`。

### 本轮本地证据（2026-09-23）

- `:app:compileDebugKotlin` 已通过；定向 `testDebugUnitTest` 共 455 项，失败 0、错误 0，覆盖文档、语音队列、流式读取、阅读缓存与隐私回归。
- `git diff --check` 已通过；架构边界检查报告的是基线中的 `DocumentViewerShell` 主题消费者快照和 M-05A2 语义颜色源/消费者快照漂移，本轮没有新增设计系统 import，不把该基线问题冒充为本轮门禁通过。
- 串行 `:app:assembleDebug` 已通过；`apps/android/build/outputs/apk/debug/app-debug.apk` 大小 `586239410` bytes，SHA-256 `F9732FCA4B2ED50656292DBEF827BD8D9DF3E6E2385B174BED4F75490B8A7D6E`，`aapt`、`apksigner` v2 和 `zipalign -c -v 4` 均通过。

## 2026-09-23 TXT/EPUB 阅读反馈与 Legado 对照

- 状态：实现、本地回归与 Debug 产物验证完成；真实设备视觉、触摸和听感保持 `verification_pending`。
- 目标：修复阅读菜单误展开、章内滑条收栏、边距与百分比、全屏目录、朗读句间停顿；补五种翻页动效、预设长按和阅读设置。
- 基线与回滚点：干净 `main@a97583f7b028eec39bfb875b976fa885263e78e4`，参考本地 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0`。本轮只在 Workspace 与既有 VoiceService 所有者上扩展，不改原书、Office、libraries/terminal、包名或书源。
- 计划：核对 Legado `ReadMenu`、`TocActivity`、`ChapterProvider`、`ReadStyleDialog`、`HttpReadAloudService` → 修正文档界面与朗读调用链 → 定向回归、正式准备与串行 Debug 构建 → 审计精确文件后按授权提交推送 `main`。
- 取舍：Legado 的独立分页渲染和音频流媒体栈不移植进 Kiyori 的连续阅读视口；五种选项实现视口点击动效。`MediaPlayer` 不具备可靠静音剪除和边下边播能力，故不添加无效开关；HTTP 语音用有界预取解决逐句下载间隙。
- 验收：TXT/EPUB 下滑仅收栏、单击展开，滑条拖动保持栏可见；左右边距按可见宽度独立计算，百分比读视口坐标；目录单顶栏和共用拉链；语音不会把“提交”误判成“播完”，网络音频预取保持有界。设备侧检查大字、窄屏、长目录、长书、触摸和真实 TTS。
- 本地证据（2026-09-23）：定向 `Document*` JVM 回归 37 套件、443 项、0 失败/错误、1 项既有办公打包条件跳过；正式开发准备 PASS，`git diff --check` 通过。完整架构检查仍报既有 1 条 `ARCH040` 与 5 条 `ARCH041`；`DocumentViewerShell.kt`、`KiyoriSemanticColors.kt`、架构快照及检查脚本与起点一致，本轮未改快照以掩盖失败。
- Debug：最终 `:app:assembleDebug --no-daemon --console=plain` 成功。`apps/android/build/outputs/apk/debug/app-debug.apk` 为 586239410 bytes，生成于 2026-09-23 20:15:22 Asia/Shanghai，SHA-256 `56DD0F2394B09DD80D2D09E68CECA59B812C78F956A5CE92C27CFE931C44BE65`；`aapt` 核实 `com.kiyori / 45 / 0.1.0 / arm64-v8a`，V2 签名与 `zipalign -c -P 16 4` 通过。
- 待现场验收：真实 TXT/EPUB 的单击与拖动优先级、目录长列表拉链、窄屏右边距、预设日夜切换、五种翻页视觉和系统/HTTP TTS 句间停顿；自动化与 APK 不能证明这些设备体验。候选提交、新鲜克隆与远端 ref 在交付时核对。

## 2026-09-22 小说阅读优化

- 目标：取消 TXT/EPUB 阅读的文件大小与全书正文预算限制，修复编码、章节导航和阅读体验；保留文本编辑安全边界。
- 基线与回滚点：干净 `main`，`7c0387105ac6009befc9345efd1943815cb5853f`；本轮独立提交，可回退该提交，原书不改写。
- 参考：本地 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0` 的 `TextFile`、`EpubFile`、`ReadMenu`、`ReadStyleDialog` 和 `ReadBookConfig`。采用章节索引/范围读取、编码识别、段间距/缩进/字体、目录筛选、阅读设置的设计；保留 Kiyori Compose、Workspace 和已有语音/AI owner，不移植书源、网络、脚本或第二套数据库。
- 阶段一：流式构建私有正文索引，按需读取有界片段；UTF-8/BOM UTF-16/GB18030 支持；取消小说全书大小门槛，保留包内路径、CRC、XML 外部实体边界。
- 阶段二：目录/书签、全书搜索、朗读起点、页面排版和阅读设置闭环；真实章节与渲染分片分开，避免“续读”伪章节污染目录。
- 阶段三：大文件、编码、锚点、搜索和排版边界回归；文档检查、串行 Debug 构建，审计后提交推送并核对远端。
- 风险与验收：磁盘空间和首次索引耗时依赖设备；错误/取消不能发布半本书，正文不在主线程读盘。设备视觉、触摸、SAF 与真实 TTS 仍需现场验收，状态 `verification_pending`。
- 实现结果：前三阶段的实现与本地验证完成；新增 EPUB 包内 JPEG/PNG/GIF/WebP 插图惰性显示、全书跨片段搜索、目录内锚点判定、字符书签/进度及排版重定位。修复小 TXT 编辑后旧目录残留、朗读从片段首句重复开始以及停止回调与新朗读竞争；删除被磁盘索引替代的旧全书驻留 TXT 读取入口。
- 本地回归：`:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.documents.Document*' --no-daemon --console=plain` 通过，431 项中 430 通过、0 失败/错误、1 跳过。跳过的是需显式真实 APK 输入的既有办公打包测试，与本轮小说解析无关。覆盖超过 64 MiB TXT、EPUB 单章超过 64 MiB、GB18030/UTF-16/BOM、代理对、取消、目录锚点、实体保护、插图隔离、跨片段搜索和字符位置持久化；JVM 结果不等同于手机耗时/峰值内存。
- 检查：文档检查 539 文件、0 问题；正式开发准备、`git diff --check`、精确暂存文件及私密/产物审计通过。未运行 Lint、Release 或设备操作。
- Debug：`:app:assembleDebug --no-daemon --console=plain` 成功（1m 35s）。实际 `apps/android/build/outputs/apk/debug/app-debug.apk` 为 589005044 bytes，2026-09-22 15:53:47 +08:00；`com.kiyori / 45 / 0.1.0`，ARM64、V2 签名及 16 KB zipalign 通过。
- APK SHA-256：`109B17628442F3BE4E15456FD96828D2F2D972EEE8954DF6086C4E1FCDD2243A`。
- 交付范围：本轮 22 个源码/测试/文档文件按用户授权交付 `origin/main`，libraries/terminal 不变；Git 交付以新鲜克隆、候选树链接检查和远端 ref 核对为证据，结果随交付报告记录。设备真实书籍、长按选择、字号切换、亮度恢复、SAF 与 TTS 继续 `verification_pending`，不宣称已移植 Legado 全部书源或分页动画。

后续用户要求的专业化、全流程交互及发布准备由 [第二轮计划](02_professional_workbench.md) 持续跟踪，
格式查看页的三态、沉浸顶底栏与各格式画布由 [第三轮计划](03_format_viewer.md) 持续跟踪。
下文首版完成信号只描述首版，不代表第二轮、第三轮目标或完整 WPS/VS Code 能力已经达成。

## Legado 小说阅读与大 TXT 编辑重做（2026-09-22）

- 目标：按用户指定的本地 `legado-E@8b8de45d7ce7bc387c795a50f6307d93d43fcca0` 对照小说阅读 UI、目录、朗读、界面、设置与默认排版；取消 TXT 编辑文件大小门槛并解决编辑性能；最终验证后提交推送。
- 起点：`main@99a46cc966df41e1f3117b741186bf3766229721`，保留并审查上轮 8 个未提交文件；这些差异尚未验收，不能作为完成证据。
- 范围：DocumentWorkspace 是唯一正文、修订和持久化 owner；不改原书、Office、libraries/terminal 或书源系统，不操作设备。
- 阶段一（进行中）：逐项源码审查与功能矩阵。重点参考 `ReadMenu`、`ReadStyleDialog`、`ReadAloudDialog`、`pref_config_read.xml`、`ChapterProvider`、`TextChapterLayout` 和 `defaultData/readConfig.json`。
- 阶段二（待实现）：重做大 TXT 编辑状态、增量修改、草稿与流式另存；保留代码/Markdown 原有内存保护，禁止通过删除所有窗口预算解决 TXT 性能。
- 阶段三（待实现）：章内滑条、独立底部信息行、全屏目录与四入口；逐项实现原版界面抽屉、排版计算和设置行为，不以按钮占位代表功能。
- 阶段四（待验证）：边界/竞态/性能回归、文档检查、串行 Debug APK、候选提交与远端 ref 核验；视觉/触控/输入法/真实语音保持 `verification_pending`。
- 已发现：上轮仍在展开底栏显示章节百分比；目录仍是底部抽屉；默认段距误把原版字体度量比例当 dp；全书字符串、章节副本、每键重新解析及 JSON 草稿共同放大内存，草稿恢复仍有 14 MiB 限制。
- 回滚边界：仅修改本轮明确文件，基线提交与原有未提交差异可追溯；不重置工作区，不覆盖来源文件，不引入第二阅读运行时。

### 源码对照与实施清单

| 参考入口 | 原版行为 / 本轮要求 | 当前实现状态 |
| --- | --- | --- |
| `ReadMenu` | 目录/朗读/界面/设置四入口、前后章、章内进度；隐藏菜单时独立窄信息行 | 已实现并通过回归；底栏仍为固定五格，第三格保留既有 AI 助手，避免阅读态丢能力；不改变 Markdown 五格工具 |
| 目录页面 | 全屏目录、当前章节、筛选、书签、全书搜索 | 已接入全屏并通过回归；排序、书签编辑和其它原版菜单待逐项核对 |
| `readConfig.json` / `ChapterProvider` | 24sp、标题 +4sp、左右 22dp、上下 5/4dp；行距 10/10、段距 6/10 字体高度 | 已实现独立小说配置与字体度量，待视觉验收 |
| `ReadStyleDialog` | 字重、字体、缩进、繁简、边距、信息；四滑杆；翻页；背景预设 | 字重/系统字体/缩进/边距/标题信息/四滑杆/六预设已接入；繁简、自定义字体/背景、共享排版和五种翻页仍待完成。繁简转换本可复用原版的 `quick-chinese-transfer`，但 JitPack 本次返回过 500，会牵动新鲜克隆检查；平台 ICU 的 `android.icu.text.Transliterator` 在 API 29 才可用（minSdk 26），且无法在本机或设备验证其转换表存在，故本轮不落地 |
| `TipConfigDialog` | 标题位置/大小/间距、页眉页脚及信息槽 | 标题与底部信息开关已接入；完整信息槽与页眉页脚配置待完成 |
| `ReadAloudDialog` | 播放/暂停/停止、前后段/章、语速、定时、目录、后台、引擎设置 | 控制面板及定时已接入；后台生命周期和完整引擎配置对照待完成 |
| `pref_config_read.xml` | 屏幕方向/常亮/系统栏/刘海/双页/排版/按键/触控/选择等 | 旧实现仅常亮、亮度与点击两侧；完整设置对照待完成，不标为原版全功能 |
| TXT 编辑 | 不按字节大小禁止进入；输入、撤销、草稿、恢复、另存可用 | 保留连续完整编辑缓冲；增量行索引/换行、同修订字符串缓存、差量撤销、延迟阅读投影、流式草稿/SAF 输出已实现，待性能回归 |

草稿兼容设计：保留既有 `draft.json` 的发现与 AtomicFile 事务路径，新记录以 `KIYORI2` 标识
版本化流式 UTF-16 正文；旧 JSON 仍可读取。该私有记录不向外分发，不更改原文件或用户导出格式。
切换理由是旧 JSON 转义与整书 UTF-8 数组放大峰值内存，14 MiB 恢复预算也不适用于大 TXT。

### 本轮验证（2026-09-23，Asia/Shanghai）

- 定向 JVM：`:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.documents.Document*' --tests 'com.ai.assistance.operit.ui.features.chat.webview.workspace.editor.Editor*' --no-daemon --console=plain` 通过，39 套件 450 项、0 失败/错误、1 跳过（`DocumentOfficePackagedRuntimeTest` 需显式真实 APK 输入，与本轮小说解析无关）。最终树以 `--rerun` 复跑同一结果。
- 曾出现的 `OutOfMemoryError` 与 Gradle worker 卡死定位为 `EditorIncrementalLayoutTest` 用 Mockito 拦截 `SpannableStringBuilder`：350 轮逐字符访问产生约 76 万个调用记录对象。改用 `withSettings().stubOnly()` 后同一测试通过，`EditorVisualLayout.updated` 的增量结果与全量重建逐行、逐 checkpoint 一致。
- 修正三处与已变更契约冲突的旧断言：`validateEditableText` 不再按字节上限拒绝（改由 `WorkspaceDocument.editable`/`update` 承担代码与 Markdown 的 1 MiB 预算）、大草稿用 `readDocumentTextDraft` 解码而非按文本直读、草稿断言改为真实超 14 MiB 的记录。
- 检查：文档检查 539 文件、0 问题（`--base 99a46cc966df41e1f3117b741186bf3766229721`）；正式开发准备 PASS；`git diff --check` 通过。
- 构建：`:app:assembleDebug --no-daemon --console=plain` 成功；`apps/android/build/outputs/apk/debug/app-debug.apk` 为 589005044 bytes，2026-09-23 02:01:41 +08:00，`com.kiyori / 45 / 0.1.0`，V2 签名与 `zipalign -c -P 16 4` 通过，SHA-256 `0C308EC0889777C7096975F66D454094ECFAEABAB857B82677F57BDC4FE99FC8`。APK 内已确认包含 `DocumentChapterProgress`、`DocumentTextDraft`、`DocumentTextEdit`、`DocumentNovelStyleDrawer` 与 `KIYORI2` 标识，不是复用旧产物。
- 架构检查基线：`check_architecture_boundaries.py --phase auto` 报 1 条 ARCH040 与 5 条 ARCH041。两者输入文件在本轮完全未改动且与 HEAD 字节一致（`DocumentViewerShell.kt` 无差异，`KiyoriSemanticColors.kt` 的 `git hash-object` 等于 HEAD blob，`config/architecture` 快照与脚本未修改），因此是基线既有失败，不是本轮引入；本轮未放宽任何检查，也未改颜色文件或快照。
- 仍未完成：繁简转换、自定义字体与背景、共享排版、五种翻页、`TipConfigDialog` 完整信息槽与页眉页脚、`ReadAloudDialog` 后台生命周期与完整引擎配置、`pref_config_read.xml` 的屏幕方向/系统栏/刘海/双页/按键/触控等设置。设备视觉、触摸、输入法与真实 TTS 保持 `verification_pending`，本轮不操作设备。

## 任务契约

### 连续画布与小说性能修复（2026-09-22）

- 目标：恢复软件首页无文字五图标；小说有界懒排版；PPT 相邻页面纵向拼接；Word 最小缩放贴合纸框并锁定横向位移；删除 Word/PDF/PPT 底部页条及 PPT 页签。
- 范围：复用 Workspace、OfficeEngine、paintPartTile 和瓦片缓存；参考 legado-E 的章节缓冲思想，不引入第二引擎，不改原文件、持久协议、libraries/terminal 或依赖。
- 阶段：源码与参考对照 → 阅读与画布修复 → 定向回归 → 串行 Debug 构建 → 文档及候选提交审计 → 提交推送 main。
- 风险与回滚点：干净 main `7b610ddd09840e1ec266b684310f4ffd49fab95d`；重点覆盖跨页坐标、缩放锚点、异步失效、长书布局与目录/书签/朗读定位。
- 验收：自动回归、Debug APK、候选提交与远端 ref；截图为视觉目标，本轮不操作设备，现场内存、触控与全屏保持 `verification_pending`。
- 当前阶段：实现与本地验证完成；35 类 421 项回归（420 通过、1 项既有条件跳过）、文档 539 文件/0 问题、正式准备与 Debug 构建通过。APK 身份、V2 签名和 16 KB 对齐已核验；按用户授权提交推送，现场保持 `verification_pending`。详细证据见 [第三轮专项](03_format_viewer.md#连续画布与小说性能修复2026-09-22)。

### 查看页现场反馈修复（2026-09-22）

- 目标：闭合系统栏与顶底栏沉浸、Word 全屏和画布残留、文件管理同款拉链、小说三行底栏、TXT 模式往返与两行编辑工具布局。
- 范围：复用 Workspace、Office 引擎、CodeEditor 和既有拖柄；不扩展 S6、不改持久协议、依赖或 libraries/terminal。
- 阶段：源码定位 → 窗口/布局与状态修复 → 定向回归与串行 Debug 构建 → 文档核对、提交并推送 main。
- 风险与回滚点：SurfaceView 与模态窗口合成、系统 Insets、模式切换和滚动回调；基线 `a1b1faa6b71664825b6c9fb0b103dd5788c80553`。
- 验收：相关 JVM 测试、文档和正式准备检查、最终 APK 与候选提交检查；本轮不操作设备，真实显示与触控保留 `verification_pending`。
- 当前进度：实现、59 类 677 项定向回归（676 通过、1 项既有条件跳过）、Debug 构建和 APK 静态核验已通过；具体证据与现场复测边界见 [第三轮记录](03_format_viewer.md#查看页现场反馈修复2026-09-22)。

### S4 与 S5 顺序交付（2026-09-21）

- 目标与范围：先完成办公/PDF 情境行归位与 DOCX 预览，再完成 XLSX 工作表第二行、真实已用范围与单元格定位；详见 [第三轮计划](03_format_viewer.md)。
- 基线/回滚点：干净 `main`，`ff79997c0`；S4、S5 各自验证后独立提交，按用户授权推送 main。
- 依赖与风险：继续使用唯一 OfficeEngine、Workspace 与画布视口；S5 原生函数表须先验证大小和指针。原始文档、持久格式、libraries/terminal 与依赖不变。
- 验证：每刀定向 documents JVM 测试、文档与正式准备检查、差异审阅、串行 Debug 构建及 APK 身份/签名/对齐/哈希；native 改动额外核对架构检查。
- 当前阶段：S4 已独立验证并推送；S5 实现与本地验收完成，行列标题按 D12 保留未实现；现场手势、视觉、朗读继续保持 `verification_pending`，不操作设备。


### 星标与选择顶栏修正（2026-09-20）

- 目标：首页及文档搜索选择顶栏为白底黑字；列表和双列条目在文件夹左侧提供即时收藏星标，未收藏为中性轮廓，已收藏为黄色实心星；不弹确认框。
- 选择语义：所选记录全部已收藏时，底栏显示“取消收藏”并批量取消；混合或未收藏选择显示“收藏”并统一收藏。继续复用 Workspace 原状态及持久化。
- 基线与回滚点：干净 `main`，`fb6d59b3f53fe2182cebc97d2149ba4e2f8e5b8d`。范围限于控件、颜色和文档，不改文件操作、引擎、依赖或设备。
- 计划与验收：定向修改 → 差异/文档检查 → 串行 Debug 构建与 APK 核验 → 按原任务授权提交推送。普通文件管理选择栏保留原配色。
- 当前状态：实现与本地验证完成；触摸、窄屏双列和系统现场保持 `verification_pending`。
- 验证：文档检查 538 文件、0 问题，`git diff --check` 通过；`:app:assembleDebug --no-daemon --console=plain` 成功（3m 54s）。本轮控件接线复用已有收藏持久化，没有新增或运行单测、Lint、Release，也没有设备操作。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，586,239,170 bytes，2026-09-20 15:05:02 +08:00；`com.kiyori / 45 / 0.1.0`，V2 签名与 16 KB zipalign 通过。
- APK SHA-256：`565D18A03869B12CA01DCF3598EA029F93C143A32222B91E19D2295636421B7F`。

### 选择与文件操作统一（2026-09-20）

- 目标：两个全屏搜索页的格式页签关闭按压灰影；首页选择、列表/双列视图直接切换；条目右侧定位文件夹；选择顶栏与文件管理一致，底栏为分享、收藏、另存、移除、更多。
- 范围：复用文件管理菜单、传输/分享/属性等操作 owner；移除只更新 Workspace 历史，另存复制源文件。保留最近/收藏范围和双列首页预览，不改文档引擎、依赖或设备状态。
- 基线与回滚点：干净 `main`，`34296ac0bc4375f3092dcce253cdcdd6cea4fe52`；本次差异可独立回退，libraries/terminal 不变。
- 计划：共享控件和来源适配 → 路径/选择/复制边界验证 → 文档检查与串行 Debug 构建 → 精确清单提交推送并核对 refs。
- 风险：记录可来自普通路径、Linux 或授权 URI；只给安全文件引擎可处理的真实路径开放写操作，不伪造目录或静默丢弃批次中的不支持来源。未保存保护继续生效。
- 当前状态：实现与本地验证完成；设备视觉、触摸与系统分享/文件操作保留 `verification_pending`。本轮按用户授权提交推送。
- 验证：`testDebugUnitTest` 定向运行 `FileManagerSourceSelectionTest`、`FileManagerCategoryActionsTest`、`FileManagerTransferPolicyTest`、`DocumentListPolicyTest`，43 项通过，0 失败/错误/跳过；覆盖另存不移动源文件、来源身份、整批拒绝无效路径、Linux 刷新及删除确认/指纹。文档检查 538 文件、0 问题，正式准备、完整架构 `phase=m03` 与 `git diff --check` 通过。
- 最终构建：`:app:assembleDebug --no-daemon --console=plain` 成功（3m 30s）；APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，583,679,460 bytes，2026-09-20 14:40:10 +08:00；`com.kiyori / 45 / 0.1.0`，V2 签名和 16 KB zipalign 通过。未运行 Lint、Release 或设备操作。
- APK SHA-256：`E9E7AB4C0F1DCAB549DD5FDF2195A979FED6752349D28C997D6701564B422266`。

### 页签背景与搜索刷新修正（2026-09-20）

- 目标：最近/收藏行去掉灰色底和点击灰色效果；首页右侧保留已打开，进入搜索后右侧恢复刷新文件索引。
- 范围：页签使用透明容器并关闭局部涟漪，保留文字/下划线选择反馈；搜索复用原刷新与忙碌保护，删除上一轮不再需要的搜索右侧覆盖参数。记录范围、索引 owner 和第三行布局不变。
- 基线与回滚点：干净 `main`，`13e03f0188157fd36501c50508e611441e34d37f`；不操作设备、不更改依赖，可独立回退本次提交。
- 计划与验收：修改界面及文档 → 定向差异检查 → 串行 Debug 构建与实际 APK 核对 → 精确提交推送及 refs 核验。设备视觉/点击效果继续保留 `verification_pending`。
- 当前状态：实现与本地验证完成；设备视觉/触摸未验收，继续按原任务授权提交推送。
- 验证：文档检查 538 文件、0 问题；`git diff --check` 通过。最终 `:app:assembleDebug --no-daemon --console=plain` 成功（2m 2s），没有运行单测、Lint、Release 或设备操作。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，583,679,460 bytes，2026-09-20 13:44:00 +08:00；`com.kiyori / 45 / 0.1.0`，V2 签名及 16 KB zipalign 通过。
- APK SHA-256：`62BA12C56AF7A8AF59DFA7BC35C41190BCB7ED35C62DC7F7556A41C98B28AF9C`。

### 三行顶栏统一（2026-09-20）

- 目标：移除首页首行设置；返回、搜索框、已打开与文件管理全屏搜索使用同一首行几何；第二行使用搜索页同款横向页签，第三行左侧数量/格式、右侧四个无文字图标。
- 范围与非目标：保留首页最近/收藏、系统打开、新建及原抽屉；搜索页右侧统一为已打开。复用原索引与 Workspace，不改变记录、持久格式、文件操作或设备状态。
- 基线与回滚点：干净 `main`，`558ad77b6bf598fb4d75814b3af3deaf68095311`；libraries/terminal 无改动。可独立回退本轮提交。
- 计划：对照搜索页 → 复用首行布局及调整二、三行 → 差异与文档检查 → 串行 Debug 构建 → 精确暂存、提交推送并核对远端。
- 风险与验收：确认搜索输入焦点、已打开入口、选择状态和安全区不受影响；动态显示真实数量，不硬编码示例数值。构建与候选树验证后交付，设备窄屏、大字号和键盘切换保留 `verification_pending`。
- 当前状态：实现与本地验证完成；用户已明确保留最近/收藏记录，本轮仅调整顶栏布局。设备视觉与交互保留 `verification_pending`。
- 验证：`git diff --check`、正式准备、完整架构 `phase=m03` 均通过；文档检查 538 个文件、0 问题。纯展示调整未新增测试，未运行单元测试、Lint 或 Release。
- 最终构建：`:app:assembleDebug --no-daemon --console=plain` 成功（1m 47s）；Debug APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，586,331,732 bytes，2026-09-20 13:36:29 +08:00 生成，`com.kiyori / 45 / 0.1.0`，V2 签名与 16 KB zipalign 通过。
- APK SHA-256：`7A9360A899C67EA58903DE23576B335EE7F55BBB9043D6E12066A9BD4D948F38`。

### 窗口与管理交互优化（2026-09-19）

- 目标：窗口页参考 `WebSessionBrowserTabOverview` 的页签、编号卡片与固定底栏；最近/收藏、选择、筛选、排序、视图及更多操作参考文件管理抽屉。
- 范围：复用 Workspace、预览缓存和共享抽屉骨架；补充真实记录支持的名称/来源筛选、排序方向、批量收藏及窗口管理。保留前轮全屏搜索改动，一起交付。
- 非目标：不新增索引或办公引擎，不修改原文件，不安装或操作设备，不改根 README。
- 计划：对照源码 → 页面与抽屉实现 → 投影/会话保护验证 → 串行 Debug 构建 → 精确暂存审计 → 提交推送并核对 main。
- 风险与回滚：重点检查抽屉退场、隐藏选择、来源身份及未保存保护；基线为 `96db88fc1b7a79f52c9f5c101557a647da3c4a44`，前轮未提交搜索保留。提交后可按明确授权回退本次提交。
- 实现：下划线数量页签、编号窗口卡片、固定底栏及关闭全部；最近/收藏列表与双列预览；选择、筛选、排序、视图草稿抽屉；批量收藏、分组更多菜单、详情与文件位置导航。
- 验证（2026-09-20，Asia/Shanghai）：相关 6 组 JVM 测试共 94 项，0 失败/错误/跳过；首次新增测试混淆辅助函数的 Linux 来源，修正输入后全部通过。覆盖来源身份、不可见选择、批量关闭保护及部分清理失败。
- 检查：正式准备 PASS、完整架构边界 PASS（phase=m03）、文档 537 文件/0 问题、`git diff --check` PASS。Shell hash 沿用前轮已审阅的搜索接线结果，本轮没有新增 Shell 改动。
- 构建：`:app:assembleDebug --no-daemon --console=plain` 成功（1m 16s）；`apps/android/build/outputs/apk/debug/app-debug.apk`，586,336,489 bytes，生成于 2026-09-20 00:05:19 +08:00。包身份 `com.kiyori / 45 / 0.1.0`，V2 签名与 16 KB zipalign 核验通过。
- APK SHA-256：`7611506D9F67E6587F8BC41E059423BC1A6E077013970E978A5B38B604DF97DF`。
- 未验证：没有安装或操作设备；抽屉动画、窄屏/横屏、大字号、多选触控与实际来源跳转保留 `verification_pending`。本地测试与构建不代表现场或远端 CI 验收。

### 复用文件管理全屏搜索（2026-09-19）

- 目标：首页搜索入口改为黑边框，点击复用文件管理全屏搜索；横向分类按全部、Word、演示、表格、PDF、文本、代码、电子书、其他排列。
- 基线与回滚点：`96db88fc1b7a79f52c9f5c101557a647da3c4a44`，干净 `main`；只保留本地差异，不提交、不推送。
- 范围：搜索页、格式投影、工作台及 Shell 接线、入口边框和相应文档；复用同一文件索引、操作后端与 Workspace，不改办公引擎、依赖或持久格式。
- 阶段：复用搜索组件与分类；检查返回、打开和未保存保护；定向 JVM、架构与文档检查；串行构建 Debug 并核验产物。
- 风险：全屏模态安全区重复、旧 Office 分类遗漏、后台查询过期、跨页操作绕过未保存保护；使用原有投影取消、操作保护与单次安全区消费。
- 验收：搜索范围和分类行为回归通过、原文件搜索回归通过、Debug APK 实物生成；设备视觉、键盘与触摸保持 `verification_pending`。
- 当前状态：实现与本地验证完成，设备交互 `verification_pending`；未提交、未推送，等待用户后续指令。

本轮验证（2026-09-19，Asia/Shanghai）：

- 定向 `:app:testDebugUnitTest`：`DocumentSearchCategoryTest`、`DocumentWorkbenchSourceContractTest`、`KiyoriFileSearchSelectionTest`、`FileManagerCategoryIndexTest`、`FileManagerCategoriesTest`、`FileManagerCategoryActionsTest`，6 套件共 61 项，0 失败、0 错误、0 跳过；1m 57s。
- 正式准备 PASS；完整架构 `phase=m03` PASS。Shell 仅增加原文件会话与来源导航接线，审阅差异后同步 ARCH024 精确哈希；没有放宽检查。
- `check_documentation.py --base 96db88fc1b7a79f52c9f5c101557a647da3c4a44`：537 个 Markdown，0 问题；`git diff --check` 通过。
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：`BUILD SUCCESSFUL in 1m 30s`，单启动器及运行时打包验证通过。
- Debug APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，583,685,083 字节，生成于 `2026-09-19 22:37:45 Asia/Shanghai`；`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 验签和 `zipalign -c -P 16 4` 通过。
- SHA-256：`DD9C839FBCAF054B98DDB4E5B071063E3FB893F239BF0A007143DF9515303E2F`。
- 未安装 APK、未操作设备；视觉、输入法、横向分类滑动、多选和实际文件操作等待现场验收。未形成候选提交，不运行新鲜克隆检查。

### 首页、索引搜索与文档窗口（2026-09-19）

- 基线与回滚点：`d18a42ec6701f968b50057c2ca44279d1e82a925`，干净 `main`。
- 目标：首页改为返回 / 搜索入口 / 设置 / 数字窗口；全屏搜索复用文件管理文档分类索引；
  最近、收藏行右侧仅保留打开图标；移除首页办公入口；右下角加号；操作顺序为选择、筛选、排序、视图。
- 视图：列表与两列横向首页预览切换，文件名位于预览下方；窗口页分已打开、最近关闭，支持切换、关闭、重新打开。
- 所有权：仍由 `DocumentWorkspace` 管理正文、快照、后台会话及关闭记录；Shell 提供现有文件索引；
  Office 只保留一个活动引擎，缩略图不启动第二个运行时，不以结构提取伪装原生页面。
- 边界：不修改原文件、不升级依赖、不操作设备；未保存和未知结果继续显式保护。
  最近关闭仅重新打开来源，不承诺恢复用户明确丢弃的修改；私有新建草稿不伪装成可重新读取的源文件。
- 阶段：源码调查 → 会话与索引接线 → 首页及预览 → 错误/取消/回退审查 → 定向测试与串行 Debug → 精确审计提交推送。
- 验收：会话身份、切换/关闭/重开、草稿保护和失败路径回归；文档检查；Debug APK 元数据与摘要；
  提交后新鲜克隆与远端 ref 核对。大字号、深浅色、软键盘、真实 PDF/Office 预览和设备手势保持 `verification_pending`。
- 当前状态：本地实现与自动验证完成，设备视觉、交互与真实原生显示保持 `verification_pending`。

2026-09-19 最终验证：`:app:assembleDebug --no-daemon --console=plain` 为 `BUILD SUCCESSFUL in 2m 7s`；
随后以 `KIYORI_OFFICE_TEST_APK` 指向该实际 APK，执行 `:app:testDebugUnitTest --tests '*Document*Test'`，
25 个套件、322 项测试，零失败、错误和跳过，包括真实 APK 的办公资源准备。完整架构 `phase=m03`、
正式准备、文档检查（536 文件、0 问题）及 `git diff --check` 通过。
最终 APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，583,670,379 字节，
SHA-256 `f1547e5ab2e7b95f1f2b8d29071e47966cfeb5645a66d277dc5bf377dfdcab21`；
application ID `com.kiyori`、版本 `45 / 0.1.0`，V2 签名和 16 KiB ZIP 对齐通过。
日志为 `work/document-workbench-delivery-assemble-20260919.log`、同前缀的 `tests` 与 `architecture` 日志。

专项补修包括：后台窗口不误删快照或活动草稿；最近关闭与最近/收藏分离；收藏保留不打乱最近顺序；
工具箱入口固定打开首页，文件打开和办公 route 返回保持正文来源；Office 旧输入快照不得冒充已修改修订。
Office 旧记录尚无真实首页缓存时需先成功打开一次；未保存或待确认状态先处理再切换，最多 8 个进程内窗口，
不宣称多文档跨进程恢复。未安装、未操作设备，未运行 Release、全量 Lint 或远端 CI。

### Android hook 覆盖 APK 资源根修复

2026-09-18，用户 20:08 截图进一步报告 `O06-N8-FAILED`，将失败限定到 hook 调用阶段。
核对固定上游 `desktop/source/lib/init.cxx:lo_initialize`：非空 profile 参数不只设置
UserInstallation，还会把 `BRAND_BASE_DIR` 改为 `program/..`。Kiyori 的 registry 和 bootstraprc
实际位于 APK `/assets`，这会使注册表及后续配置查找错根。`unotools/source/config/bootstrap.cxx`
也从 BRAND_BASE_DIR 构造 bootstraprc 位置；本机随包 bootstraprc 已指定相同的私有 profile。

JNI 改为 `hook_2(data/program, nullptr)`，保留 fundamentalrc 的 APK 资源根并从 bootstraprc
读取 `file://$APP_DATA_DIR/profile`，与上游 Android wrapper 的参数行为一致。不复制第二份 share、
不修改核心和既有资源产物、不自动重试。原生参数探针在旧调用上失败，修复后通过；增加 hook 异常与
成功分支，六种模式在独立 JVM 执行。该配置冲突已由源码确认并修正，手机实际启动仍待复测。

本轮同时完成下述未保存保护，补充磁盘删除静默失败检测：清理失败时保留当前文档记录与可用快照，
不提前清空或隐藏。最终 `*Document*Test` 为 23 套件、297 项，零失败/错误/跳过；真实 APK 资源准备
测试已执行。原生 Session/JNI、资源生成及 native 包共 22 项通过，日志
`work/office-apk-root-native-20260918.log`。最终 Debug 为 `BUILD SUCCESSFUL in 38s`，日志
`work/office-apk-root-final-20260918.log`；APK 578,530,343 字节，SHA-256
`fadd638f675dfbe1181709b968649dc15e7289b49a0d9b48d811cd750a17d943`。
14 库、177 资源、V2 签名和 16 KiB ZIP 对齐通过；正式准备通过。完整架构 `phase=m03` 已通过，
之后增量仅补磁盘删除检查、hook 参数和相应测试/文档。未安装、未操作设备，真实核心启动、三格式
显示/编辑/保存往返、持久恢复、中文组合输入和同修订打印仍为 `verification_pending`。

### 原生未保存保护与启动内部阶段定位

从 `ff08506fa` 继续；用户新截图为 `O06-FAILED`，证明失败位于 BOOTSTRAP 调用范围，
资源准备与桥加载已返回。现有码不能区分核心装载、VM 注册、资源 bootstrap、hook 与 Session 校验，
不指定未经证实的根因。补充原生阶段只读查询，首次失败后保留阶段；空 API、截断接口、Java 异常与
bootstrap=false 均由独立 JVM probe 验证。未操作设备，不重编核心，不自动重试启动。

同时补齐办公内容保护：Engine 发布待完成编辑数量和已交付内容修订，Workspace/Host/Home/Reader
共同消费只读投影。私有密封不等于用户位置保存；未知编辑/保存/交付始终需要处理。
未导出修改阻止新建、切换、草稿恢复、隐式隐藏和套件交接；显式关闭需确认，真实 close 失败时
保留当前文档、快照与修改事实。已导出修改也不能使用旧输入快照交接给办公套件。
本增量不开放正文编辑，不把内存会话当作跨进程恢复；后续仍需持久恢复和原位中文输入。
验证覆盖状态分类、导出旧修订、未知结果、编辑进行中、关闭失败、私有保存及修改后交接。

### 安装包现场失败与后续推进顺序

2026-09-18 用户提供 19:16 的安装包截图：工作台首页可见 DOCX 最近记录，打开后显示
“办公组件未能就绪”，未出现实际页面。该证据确认现场显示失败，但没有设备日志与安装包摘要，
不能据此指定库缺失、资源错误或 linker 为根因。继续遵守不操作设备的要求。

1. 先补齐初始化阶段、首次失败保留和文档内可复制错误；失败不能因关闭提示条而丢失，
   也不能自动重放初始化。使用真实候选 APK 运行生产资源准备代码，核对首次解包与重复打开。
2. 再完成已开始的 Writer 光标/选区快照、当前画布坐标定位和过期请求拒绝。保持同一 Engine，
   选择文字不改变正文修订，不提前开放未保存保护不完整的正文输入。
3. 后续完成未保存内容保护、原位输入及中文组合、Calc/Impress 编辑与同修订打印；
   真实设备启动失败尚未复测前，不能将宿主测试和 APK 构建写成现场修复已确认。

本增量回滚点 `f18e09653`；保留既有原生核心、177 个资源及用户文档，不重新编译整棵核心。
影响范围为 Runtime/Resources、Workspace/Reader、Session/JNI/Backend/Engine、对应测试和领域合同。
验证按初始化单元及真实 APK 资源准备、C++/JNI 合同、Office JVM、Debug 产物审计的顺序串行推进。

2026-09-18，本增量本地验证通过：`*Document*Test` 共 22 套件、287 项，零失败/错误/跳过；
包括直接消费真实候选 APK 的生产资源准备测试（首次准备、重复打开均成功），不加载 Android 核心。
第一轮初始化定向 55 项通过后完成选区接线，最终 WSL C++/JNI 与 native 包测试 11 项通过。
标准不带 `-P` 的 `:app:assembleDebug` 与文档测试合并执行，`BUILD SUCCESSFUL in 3m 22s`，
日志 `work/office-startup-selection-20260918.log`。本机仅在忽略的 `local.properties` 设置已有核验运行时路径；
正式打包不再允许跳过办公输入。另以不存在目录运行 `prepareOfficeRuntime`，按预期在输入校验阶段
失败（`Input file does not exist`），未重新打包或覆盖已成功的 APK。

最终 APK 578,520,001 字节，SHA-256
`8ac2f24ac7643ea0bb7064d75788fd7a66162c0093653254b07b8b17eba20cd6`；14 库、177 资源、V2 签名和
16 KiB ZIP 对齐通过；完整架构 `phase=m03`、正式准备检查通过。固定上游的光标 JSON 将 viewId
编码为字符串，已按源码纠正解析并有回归。Kotlin 编译器对带 else 的该 when 表达式产生穷尽性警告，
不影响本次测试与构建；未修改编译器或依赖以消除提示。

现场失败根因尚不能由截图确定：当前核验包通过宿主资源准备，但手机安装包身份、Android linker、
核心启动与真实文档显示尚未复测。新增可复制阶段错误用于保留下一次现场证据；不写作“手机问题已修复”。
Writer 光标/选区 UI、三格式真实保存往返、未编辑对象保真、中文组合输入与同修订打印保持
`verification_pending`。远端 CI 的大型办公输入供应尚待配置，不能把本机构建通过视为远端可出包。

### Writer 原位光标与文字选区

从 `f18e09653` 继续，固定上游 `SwXTextDocument::setTextSelection` 在 SolarMutex 下同步调用
`SwEditWin::SetCursorTwipPosition`；不以异步鼠标事件返回代替已设置选区。增加有界合并的光标、
选区矩形和端点回调快照，按当前 view 与会话核对后由既有 Engine 发布；画布仅绘制原生几何。
文字定位请求绑定画布修订，复用编辑准入队列且不推进内容修订。此增量先接通阅读中的原生选择，
仍不开放未保存保护尚未完成的文字输入，不操作设备。回滚点为上述提交，不改原生核心与资源。
验证覆盖空/零宽光标、JSON/旧式 payload、越界/损坏数据、跨线程合并、旧会话/旧画布拒绝与原生调用顺序。

### 原生办公副本交付到系统位置

从 `74d853ac6` 干净主线继续，接通三格式原生保存与系统创建文件选择器。先调用既有 Engine 保存、
密封及回读，再生成绑定文档/会话/内容修订的导出票据；选择期间文档改变则拒绝外部写入。
交付前在原输出目录独占写入意图，复制及关闭流后读回用户目标并核对长度/SHA-256，成功后写完成记录。
异常或进程终止保留未确认记录，不通过重放覆盖目标。UI 使用 Material 菜单与准确的 OOXML MIME。
范围为 Files/Engine 的交付事务、Workspace/Host/Reader 接线、流校验及相关测试；原文件不回写，
原位编辑/设备操作/模型调用不在本增量内。验证覆盖取消选择、过期票据、写入失败、目标损坏和重复交付。
回滚点为该主线提交，既有工作副本与记录保留。

本增量同时补齐“管理私有办公副本”：列出已核验、未确认、历史已交付及未完成/损坏记录，
用户逐项确认后只删除选中 `export-` 输出，不能清理活动 input 或待选择器返回的副本。
这提供输出预算达到上限后的明确处理入口；不自动删除未知结果，也不将历史交付标记当成目标现状。

2026-09-18，本增量最终 `*Document*Test` 为 19 套件、271 项，零失败/错误/跳过；其中 Workspace 39、
Office Engine 76、Files 19、Transfer 5。首轮 269 项通过后增加记录状态及显式删除保护回归。
`work/office-delivery-final-20260918.log` 为 Debug `BUILD SUCCESSFUL in 3m 2s`；APK 578,495,578 字节，
SHA-256 `947b0d1c4ef102620e9ca173b2e20d776175712a96450ead4914a9b360219f0a`。
14 个办公库、177 个资源、V2 签名与 16 KiB ZIP 对齐通过；完整架构 `phase=m03`、正式准备和文档检查通过。
系统选择器与 provider 测试使用宿主替身；真实 SAF 提供者、设备 UI、原生格式往返和对象保真仍为
`verification_pending`。下一步继续未保存保护、原位选区/光标和中文输入，不将导出功能视为专业办公目标完成。

### 编辑修订与保存记录绑定

从已推送的 `79bc7553a` 继续。Engine 增加独立内容修订：渲染失效不算编辑，已确认的内容操作才推进；
未知编辑保持未知，不猜测新增修订。保存等待先行编辑后冻结内容修订，并写入已有私有输出记录。
新记录使用 schema 2；schema 1 继续可验证读取，但缺失的内容修订保持 null，不能冒充修订 0。
本增量只修改 Engine/Files 及合同测试，不开放尚无未保存保护的编辑 UI，不操作设备。
验证覆盖渲染与内容修订区别、保存等待输入、迟到/未知操作、记录重启回读及旧记录兼容。
回滚点为该提交；不重写或删除已有输出记录。

2026-09-18，本增量已实现；8 套件 Office JVM 共 150 项，0 失败/错误/跳过。
`work/office-revision-20260918.log` 为 Debug `BUILD SUCCESSFUL in 2m 39s`。
最终 APK 578,466,332 字节，SHA-256
`17b544a99170caa0bc5b41ae103f8cc405bbea572993d7671981ed6357f88771`；14 库、177 资源、
V2 签名、16 KiB ZIP 对齐及文档检查 535 文件 0 问题通过。新记录重启回读、旧 schema 1 保留 null、
负数/小数/字符串/篡改修订拒绝，以及已保存副本不随后续编辑变动均有 JVM 回归。
这些是宿主事务与构建证据，真实原位编辑、用户目录交付、格式往返和同修订打印仍待完成。

### 原生命令完成与回调队列

在 `4543ed3e0` 已推送的真实画布接线上继续，用户选择仅做代码开发，设备验收继续待验证。
下一增量在 Session 增加有界、线程安全的回调队列，在 NativeBackend 以独立调用身份关联 UNO
完成结果。固定源码 `DispatchResultListener` 保留完整 `commandName`；`SfxDispatchController_Impl`
支持类型化 URL 参数并按 URL Path 分发。因此只对已审阅的通用命令附加宿主调用身份，
不修改正文、不复用命令名作为唯一身份；特殊保存、侧栏、图表/公式专用操作不在开放清单中。
`DONTKNOW` 缺少 success、回调丢失/越界、原生报错与超时均不能推断为成功；超时只表示未知，
不能重放写操作。影响文件为 C++ Session/JNI、NativeBackend、命令协议与对应测试。
验证覆盖同名迟到回调、重复通知、Unicode、队列预算和取消；仍需后续输入/保存/设备闭环。

2026-09-18，定向修改将不可靠的 `.uno:InsertText` 从 C++ allowlist、descriptor 和 JVM 能力测试中移除。
固定上游 `FN_INSERT_STRING` 不设置 `SfxRequest` 返回值，失败回调不能证明文字没有写入，也不能被解释成成功。
新增 `commitTextNative` / `Session::commitText` / `DocumentOfficeEngine.commitText`：在当前 LOK 私有
clipboard 写入有界 UTF-8 后 dispatch 带随机身份的 `.uno:Paste`，复用原有 64 项编辑准入队列、完成通知
和未知结果停写规则。原生桥接 11 项、Office JVM 定向 146 项均通过；这证明接口预算和状态合同，不证明
真实核心已在 Android 设备完成输入、中文组合、保存或打印验收。

最终本地证据：`work/office-text-native-final-20260918.log` 为启用 `KIYORI_OFFICE_TEST_WSL=Ubuntu-26.04`
后的 11 项通过、零跳过；早先未启用 WSL 的 Windows 运行跳过了编译项，不作为原生实编译证据。
`work/office-text-20260918-rerun.log` 为 Office JVM 146 项通过；首次运行唯一失败是遗留断言仍要求
开放 `InsertText`，改为断言拒绝该命令且公布独立文字提交能力后通过。
`work/office-text-final-20260918.log` 为 Debug `BUILD SUCCESSFUL in 39s`；最终 APK 为 578,462,695 字节，
SHA-256 `6b25150fd80ce12fbe28b660c60f5bc0f6c3c7579068b057a782eb3962dd6d72`，14 库、177 资源、
V2 签名及 16 KiB ZIP 对齐通过。正式准备、文档 535 文件 0 问题通过。画布 UI 仍为只读，
下一增量需完成编辑修订/未保存保护、Workspace 保存交付与原位光标，再接输入法和打印。

### Workspace 与真实可见画布接线

从 `f81f4ba37` 继续阶段 B：DOCX/XLSX/PPTX 打开由 Workspace 将私有快照交给唯一 Engine，
界面消费 Engine 的实际几何与瓦片，停止把结构文字提取作为办公显示。Workspace 负责打开/关闭，
Compose 仅持有视口、缩放与有界位图缓存；返回首页或设置不重建 native 文档。
关闭、换文档与取消等待实际 native 关闭后再清理旧快照，失败保持可见且不自动重试初始化。
影响范围为 documents 的 Workspace、Reader、格式说明及对应回归，不改变文本/EPUB/PDF 路线。
回滚按本增量差异反向处理，原文件与已有运行库保留。验证先覆盖生命周期、像素转换和坐标边界，
再做串行 Debug/APK 核验；真实格式渲染、触控、字体与设备证据仍须后续取得。

本轮代码已接通上述链路，并新增有界 `getPartName` / UTF-8 JNI 名称传输、工作表/幻灯片标签、
Writer 页码跳转及原有办公套件交接。原生桥接/打包回归 11 项通过；首轮 239 项 JVM 中一项
对严格 UTF-8 失败的异常类型断言错误，改为精确 `MalformedInputException`，没有放宽解码。
新增取消后关闭失败的回归后，最终 17 套件、240 项 JVM 全部通过，无失败/错误/跳过；
`work/office-canvas-verified-20260918.log` 为 `BUILD SUCCESSFUL in 2m 43s`。
APK 578,456,328 字节，SHA-256
`59affed24044da7320bcf758a501905a06e9a3f2271263ecb9b8ea54d2d26251`；
14 库、177 资源、清单/STORE/唯一 C++、V2 签名和 16 KiB ZIP 对齐通过。
完整架构、正式准备 PASS；文档检查 535 文件 0 问题。未取得设备、真实引擎渲染或格式往返证据。

`tools/office_native_build/samples.py` 新增可重复验收输入，包含真实表格/图片/图表/公式/主题/备注对象，
并记录预期与 SHA-256。生成器的 3 项回归确认结构回读、Unicode/公式/对象存在、ZIP 确定性及不覆盖
已有证据目录；这不是排版、公式计算或保存兼容性通过。样本保存在忽略的 `work/`，不提交二进制。

下一次设备验收使用本轮最终 APK 和明确校验过的样本，精确范围为：首次运行库初始化，
各格式打开、纸张/网格/幻灯片实际显示，标签切换、缩放平移、前后台、返回设置再继续、关闭重开。
记录 APK 摘要、设备/Android 版本、样本摘要、截图与日志；不清数据、不覆盖原文件、不调用模型、
不对外发布。用户在本轮明确选择“暂不操作设备，继续代码开发”，因此设备方案保留待执行，
后续继续推进代码及本地验证，不把缺少设备证据写成阶段 B 已验收。

### 真实画布几何与调度增量

2026-09-18，初始化与候选打包增量 `1ed2c6c42` 已通过候选卫生、链接和新鲜克隆检查并推送，
本地、跟踪与远端 main 一致。本增量从该干净基线推进阶段 B，完整专业办公目标不变。

1. Engine 在既有串行通道查询真实几何，原子发布绑定 generation/renderRevision 的视图快照；
   查询期间失效、关闭或切换时拒绝旧结果，UI 不猜测尺寸，也不另建几何所有者。
2. 修复 TileGrid 先全量枚举再截断的中间集合风险：从视口中心按距离逐步取预算内瓦片，
   保持边缘裁剪和稳定顺序；用小网格穷举对照及极大画布验证正确性和有界性。
3. 影响范围限于 Office Engine、NativeBackend、TileGrid、定向测试与领域合同；
   专用线程、工作副本、保存事务和原文保护继续复用。回滚为该增量精确差异。
4. 定向 JVM 回归及含真实核心的串行 Debug/APK 审计通过后，继续真实 part 切换、Workspace
   生命周期和可见瓦片画布。此增量不宣称真实格式/设备显示已验收，不操作设备。

2026-09-18，该增量已提交为 `94817d7b57396f8a2a91f9357c20f12812c77fe3` 并推送，
本地、跟踪与远端 main 已核对一致。Debug 构建成功（6m37s），APK 578,405,943 字节，
SHA-256 `e3ddc5f652c38dc741df33694ee0435dfdcd474d86da0113e326c3cb78ba6e27`。
14 库、177 资源、V2 签名、16 KiB ZIP 对齐及新鲜克隆检查通过；这些是历史增量证据。

### 真实 part 切换增量

在几何增量 `94817d7b5` 基线上继续，LOK 的 `setPart` 已接入 C++ Session、JNI、NativeBackend
和 Engine。Calc/Impress 切换后重新取得当前 part 的画布；Writer 因单一坐标系拒绝按物理页框切换。
这一步只提供原生状态合同，不开放 UI；part 名称、工作表/幻灯片导航、Workspace 打开生命周期、
真实样本和设备显示仍待后续。验证必须覆盖 C++ ABI、JNI、Kotlin 状态代际和失败后停止渲染。

2026-09-18，本轮 Office JVM 共 128 项（Engine 70、NativeBackend 16、Files 13、
Command 8、RuntimeResources 10、TileGrid 11），0 失败、0 错误、0 跳过；XML 时间为
`09:32:29Z` 至 `09:32:36Z`。原生桥接与打包回归 11 项通过，含 C API 替身与独立 JVM。
最终日志 `work/office-part-verified-20260918.log` 为 `BUILD SUCCESSFUL in 6m 12s`；
APK 578,407,860 字节，SHA-256
`6cf5dab26e67b7b3fc740f8be8a5dd1f39ae03c825dc342eabdd87ff37c8f530`。
APK 清单绑定的 14 库、177 资源、STORE、唯一 C++、`com.kiyori / 45 / 0.1.0`、V2 签名
及 16 KiB ZIP 对齐通过。此前测试编译失败源于中断遗留的 `classes.jar` 缺少 ZIP END header；
重建 `bundleDebugClassesToCompileJar` 后校验 ZIP 全部条目并完成本轮验证，没有降低源码断言。
本轮仍未安装 APK 或操作设备，真实引擎显示、编辑和打印保持 `verification_pending`。

### 生产初始化增量

从 `1f7a216f4` 的 main 继续，保留上一轮 15 个已暂存文件。核心编译已经完成，复用已核验产物；在 documents 领域实现
生产资源准备与进程级初始化 owner。它只持有一个办公线程、已验证运行时目录和既有 Engine，
不创建另一份正文、导航或保存状态。资源/native 清单必须绑定，全部摘要与必需文件核验后才调用桥接。
解包采用私有临时目录及完成后发布，fontconfig 缓存使用实际应用目录；native 初始化进入后失败不重试。
本增量不在缺失真实核心时开放 UI。影响文件包括 documents 的 runtime/resources 类、原生包生成与审计、
buildSrc 打包任务、app Variant 接线、相关测试与领域文档；
以文件事务/清单错误路径回归、Kotlin 编译和最终 Debug 验证，真实加载仍须后续完整产物及设备验收。
回滚为本增量精确差异，资源目录不存用户原文，工作副本与保存仍归 `DocumentOfficeFiles`。

2026-09-18 已取得本增量的真实证据：固定源码核心 make 退出 0，14 个原生库全部生成；
`liblo-native-code.so` 为 195,618,608 字节，SHA-256
`0d82ab9417b0a65310f81d66bb7b40cb8d34f1618d17f8beddb6def0adad3e13`。
资源生成得到 177 文件；`native.py` 对真实库的 ARM64、SONAME、依赖、16 KiB LOAD、bootstrap
和 Android API 26 强符号/版本闭包审计通过。APK 选定播放器 AAR 的唯一 C++ 库，摘要
`c4c2fe5cbcb1fba0003a31fc7ab29a9bb12df6cc187ec45a806462540e83d93b`；不打包构建树中第二份 C++ 库。
本轮最终 Gradle 在 `work/office-final-build-20260918-resume.log` 记录 `BUILD SUCCESSFUL in 5m 55s`，
使用 `work/office-runtime-20260918-vm`；此前 `office-final-build-20260918.log` 无终态的中断证据保留。
RuntimeResources JVM 10 项无失败、无错误、无跳过，XML 时间为 `2026-09-18T08:02:27.453Z`；
buildSrc 的 `PrepareOfficeRuntimeTaskTest` 显式 `--rerun` 后 5 项全部通过，XML 时间为
`2026-09-18T08:03:18.514Z`。正式准备 PASS，文档检查 535 文件、0 问题。
原生桥接、打包与 CI 分类合并回归 29 项通过，包含 WSL 实际 C++/JNI 编译与独立 JVM，
但使用 C API 替身，不代表真实格式加载。
最终 APK 为 576,083,642 字节，SHA-256
`007e05d7faff3238344496a79759fbb22ceb8681e888add624fba180184a1721`。
`audit_apk.py` 核对 14 库、177 资源、两份清单、实际字节、STORE 和唯一 C++ owner 通过；
`aapt` 核对 `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36，V2 验签与 16 KiB ZIP 对齐通过。
该产物替代此前中间候选作为本增量构建证据。三格式 UI 仍未接线，核心打开、编辑、保存重开、
打印一致性与设备验收均保持 `verification_pending`，这不是专业办公目标完成。

### 2026-09-18 阶段 B 续接

本次起点 `f6df70ce3607849354d1d4c811d0ebf367874b09`；本地、跟踪与远端 main 一致，工作区干净，
libraries/terminal gitlink 不变。恢复原日记并观察现有 WSL make，禁止因等待超时重复启动。
完整专业办公目标继续有效，下文首版范围不限制此次续期目标。

1. 核实原生构建终态、固定输入、共享运行时与核心 ELF，修复真实构建阻断。
2. 在 `tools/office_native_build/` 生成上游定义的两类资源、bootstrap、字体和许可证，
   用确定清单与摘要记录来源；对应行为回归放在 `ci/test/`。缺失输入拒绝生成可用包。
3. 复用 `DocumentOfficeEngine`，由生产初始化 owner 核验/解包资源并初始化唯一办公线程；
   随后接可见视口瓦片及 Writer/Calc/Impress，真实核心打开与渲染是本阶段完成条件。
4. 每个可交付增量运行定向检查、文档检查、正式准备与串行 Debug；候选提交后做新鲜克隆，
   精确审计并推送 main。运行产物和 `work/` 不提交。

依赖是已启动的真实原生构建，主要风险是上游静态 C++ 链接、资源路径、字体替代和初始化不可重试。
当前源码发现 `Makefile.shared` 显式链接 `-lc++_static/-lc++abi`，默认目标还构建 Viewer APK；
这不满足最终共享运行时与 Kiyori 打包合同，需在构建链中明确修正及核验。
回滚按本增量精确差异反向提交，不触碰原文、libraries/terminal 或无关功能。设备安装/控制、模型调用和发布
仍未授权；阶段 B 以后的编辑、打印一致性和完整现场验收保持开放。

2026-09-18，用户授权自主研究、规划、实现、验证及提交推送。第二轮续接基线为 `main` /
`a260896b0861f9e63dbf4b25bf885ef83350a1e1`，libraries/terminal gitlink 不变；本轮工作区变更必须在收尾前单独审计。
产品名称采用“文档工作台”，统一文本、代码、阅读、办公内容与 AI 交互。
本专项是该产品的实施状态入口；现有办公引擎仍由[办公套件](../office_document_suite/index.md)持有。

## 交付范围

- 一个共享文档会话，设置与文件管理入口复用；不创建第二文件管理器或 AI 请求服务。
- TXT/代码编辑、Markdown 阅读，安全另存、未保存提示、撤销与修订校验。
- TXT/EPUB 章节阅读及进度；PDF 原页面阅读；DOCX/XLSX/PPTX 明确标记的结构阅读。
- AI 对当前章节或编辑内容问答、生成待审阅文本修改；不自动发送，不自动执行模型工具。
- 办公高级处理衔接已有 ToolPkg，保留启用、环境安装与操作权限边界。
- 设置偏好、最近文档与草稿恢复、格式能力提示、失败可见、来源保持的返回。
- 专项自动化检查、Debug APK、精确提交审计与 origin/main ref 核对。

本轮不承诺完整 VS Code 扩展生态/调试器、Office 任意对象所见即所得编辑、DRM 解密、
扫描 PDF 自动 OCR、后台全文上传与知识库自动导入。已有办公结构编辑继续由原工具执行；
不能将结构文本视图宣称为 Office 原版排版，也不能将功能存在宣称为设备验收通过。

## 阶段与验收

| 阶段 | 工作 | 状态 | 完成信号 |
| --- | --- | --- | --- |
| D0 | 源码调查、能力矩阵、自我质询与架构决策 | 已完成 | 调用链、限制、错误路径和回滚已记录 |
| D1 | 共享会话、文本/Markdown、文件与设置接线 | 本地验证通过 | 会话、另存、关闭、恢复测试及 Debug 构建通过；设备待验收 |
| D2 | EPUB/PDF/办公阅读与阅读位置 | 本地验证通过 | ZIP 格式夹具、恶意输入及文字边界测试通过；PDF 触控/复杂排版待验收 |
| D3 | AI 修订审阅与现有办公套件衔接 | 本地验证通过 | 版本冲突、取消、无重试、工具输出拒绝通过；真实模型/办公路由待验收 |
| D4 | 集成审查、文档、构建与交付 | 第二轮本地验证通过 | 51 项文档定向测试、重编译、文档/架构/正式准备、Debug APK 与提交推送通过；设备/原生引擎仍待验收 |

每阶段完成后先核对差异与相应验证，再进入下一阶段；最终构建串行运行。
设备触控、输入法、SAF provider、复杂 Office/WPS 排版和真实模型请求保持 `verification_pending`。

## 自我质询与设计结论

1. **为什么不把所有格式转成文本保存？** OOXML/EPUB 是结构包，PDF 是页面；转文本会丢失对象。
   原格式只提供实际支持的动作，结构阅读不回写原包。
2. **是否重复建设？** FileManagerContentHost 已复用 CodeEditor；WorkspaceReadOnlyDocumentPreview
   已有 PDF/Office 预览，office_suite 已有高级操作。复用编辑组件与办公 owner，收敛文档入口。
3. **谁拥有未保存文本？** 文档会话独占当前内容与修订；读取视图和 AI 都消费该修订。
4. **AI 回答期间用户修改了文件怎么办？** 候选补丁绑定文档身份、修订与原文；不满足则拒绝应用。
5. **AI 会否偷偷执行代码或上传全文？** 每次调用有明确范围与按钮；使用已有功能模型租约，
   availableTools 为空，无自动请求和重试，模型输出只作为文字或待审阅修订。
6. **读取恶意 EPUB/OOXML 如何处理？** 压缩包条目数量、解压字节、单条目和文本量有界，
   不写出包内路径，不加载网络资源，XML 禁止外部实体；加密/损坏文件明确失败。
7. **大书和大 PDF 是否一次渲染？** 章节/页面按需显示，图片受像素预算限制；编辑大小与阅读
   大小分别限制，超限不能截断后保存。
8. **写失败或结果未知怎么办？** 复用不覆盖的原子文本保存；未知结果不重试，提示检查目标。
   SAF 另存单独说明 provider 的写入语义，不能声称跨 provider 原子性。
9. **返回会否丢失来源？** 文档内容作为 Shell 管理的模态工作表面，关闭回原入口；关闭脏文件
   必须选择保留草稿或丢弃，设置与文件管理不复制会话。
10. **办公引擎未启用怎么办？** 明示需要启用原套件和准备环境，不自动安装，不创建替代引擎。
11. **重建与进程死亡怎么办？** 可恢复草稿置于应用私有存储，有界并校验；不把正文塞进
    Bundle。最近记录失效时提示重新选择，不按旧授权推测可以读取。
12. **“全部完成”如何判断？** 按本表逐项验收代码与本地交付，明确现场边界；未交付项保留状态，
    不用计划文字或宽泛的“支持 Office”代替证据。

## 风险与回滚

- 新持久化只存工作台私有偏好、阅读位置和草稿，不修改用户原文件与现有偏好。
- 不升级依赖，不改 libraries/terminal，不引入第二浏览器/文件系统/AI 服务。
- 回滚使用本轮精确文件差异，保留原文件和草稿；已推送后采用普通反向提交，不强推。
- Office 图像、版式、公式计算和 EPUB 富排版保真需要独立引擎，不用纯文本渲染冒充完成。

## 验证计划

- JVM：格式识别、章节顺序、ZIP/XML 防护、文本边界、修订冲突、草稿恢复与保存错误。
- 导航：设置/文件管理来源、脏文件关闭、加载/AI 取消、旧代际不能覆盖新状态。
- `.venv/Scripts/python.exe -B ci/script/check_documentation.py --repository . --write-catalogs`
- `.venv/Scripts/python.exe -B ci/script/check_formal_readiness.py --repository . --require-main`
- `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`
- 候选提交后运行新鲜克隆检查，核对 `origin/main` 与本地提交一致。

## 当前证据

2026-09-18，首版能力矩阵内实现与本地验证完成；第二轮在此基础上补充专业工作台 UI、编辑事务和引擎研究。源码复用既有 CodeEditor、文件保存工具、
CHAT 功能模型与办公套件；移除了 FileManager 的重复文本缓冲区。未升级依赖、未修改 libraries/terminal，
未安装 APK、未操作模拟器或真实设备。

| 证据 | 结果 |
| --- | --- |
| 文档模型、会话、来源接线、文件管理及设置 JVM 套件 | 88 项，0 失败、0 错误；最终运行 1m 29s |
| 完整 `check_architecture_boundaries.py --require-main` | PASS；Shell/root 精确快照与实际接线同步 |
| 架构门禁的四项定向 Python 测试 | 4 项 PASS；新主题消费点的夹具已同步 |
| `check_formal_readiness.py --require-main` | PASS |
| `check_documentation.py --base 6691fe752fca06546de9e1c52fa939a8ec973d82` | 532 个 Markdown，0 问题 |
| `:app:assembleDebug --no-daemon --console=plain` | BUILD SUCCESSFUL，1m 7s |
| APK 身份与签名 | `com.kiyori`，`45 / 0.1.0`，minSdk 26，targetSdk 36；v2 验签通过 |
| APK 页面对齐 | `zipalign -c -P 16 4` 通过 |

首轮产物为 `apps/android/build/outputs/apk/debug/app-debug.apk`，483,342,670 字节，
观察时间 `2026-09-18 03:07:26 Asia/Shanghai`。APK 与 `work/` 验证日志不纳入提交。
SHA-256：`A41D79BBD9E9F701009591CC72E1F48F050CF1270E7C2BCC477B676AFA63CD97`。
提交 SHA、新鲜克隆及远端 ref 必须在候选提交形成后核对，最终结果以本轮交付回执为准，
避免在被检查的提交内预写其自身校验结果。

最终反向审查补充了：草稿日志失败禁止外部写入；未知保存结果禁止重复提交；草稿清理期间
禁止新会话，避免异步删除新恢复记录；初始化期间不覆盖读取中的偏好；XLSX 共享字符串展开
采用独立正文预算，防止小压缩包通过重复引用放大。以上重要错误路径已纳入 JVM 回归。

## 第二轮续接证据

第二轮已实现并正在收尾验证：`DocumentHomeScreen`、`DocumentEditorScreen`、`DocumentAiPanel`、
`DocumentSettingsScreen` 分层界面；查找替换、行号定位、选区修订、导出身份票据、撤销重做、
最近/收藏/书签、草稿恢复、浅深色系统栏与响应式目录/AI 面板。办公原生引擎边界和 LibreOfficeKit
研究记录在 [原生办公引擎集成边界](../../doc-src/architecture/document_engine_integration.md)，
研究结论不等于已打包或设备验收。

已通过的第二轮定向 suite 为 `DocumentEditingPolicyTest` 5、`DocumentModelTest` 11、
`DocumentWorkspaceTest` 21、`DocumentWorkbenchSourceContractTest` 2、`LocalTextDocumentTest` 8、
`MemoryDocumentReaderTest` 4，共 51 项；后续代码修订后必须重新运行。PDF 翻页现在在渲染开始前
发布逻辑页码，Markdown 投影处理标题、代码围栏、列表和引用且不执行 HTML/脚本/外链资源。
真实设备、SAF provider、真实模型、复杂 Office/WPS 排版、原生引擎构建与许可证验收仍为
`verification_pending`。

最终第二轮 Debug 产物为 `apps/android/build/outputs/apk/debug/app-debug.apk`，488,654,723 字节，
观察时间 `2026-09-18 04:26:55 Asia/Shanghai`；SHA-256 为
`187DF0A848165C95DDB096484946CC6E7836DE2439D143A9D07BDF3BFE2C1F6D`。`aapt dump badging`
确认 `com.kiyori / 45 / 0.1.0`，`apksigner verify --verbose` 的 V2 签名通过，
`zipalign -c -P 16 4` 通过。该 Debug 证据不替代 Release 签名、设备 UI、原生办公引擎和许可证验收。

## 现场验收与后续优先级

状态保持 `verification_pending`，不能用本地构建代替以下验收：

1. 真实设备的设置/文件管理入口、返回来源、输入法、大字号、横屏、阅读滚动与 PDF 双指操作。
2. SAF 提供者的授权失效、另存失败/中断、进程终止后的私有草稿恢复。
3. 真实模型的发送范围、取消、修订审阅，以及已启用办公套件进入/返回。
4. 真实 EPUB/Office/PDF 样本兼容性；结构阅读不等同于原版排版或完整 Office 编辑。

现场验收后，再独立规划完整安全 Markdown、EPUB 富排版、编码选择、办公对象编辑与工程/LSP；
这些扩展不属于本轮已交付能力，不以全量 WPS/VS Code 替代品的名义宣称完成。

## 文档界面重设计与透底修复（2026-09-18）

- 基线：`0507b821579bc453f6bf7e2b7ab28315603d2fe2`，main 工作区干净；用户授权本轮提交推送，未授权设备操作。
- 目标：文档设置复用完整设置页面容器，独立覆盖背景并统一安全区；首页采用文件优先的紧凑布局和文件管理同款顶栏。
- 设计：设置使用分组、双行选项、选择抽屉；首页为打开/新建、继续会话/恢复草稿、最近/收藏、名称搜索、格式筛选、排序与紧凑文件列表。长按多选与更多抽屉管理引用，不删除原文件。
- 阶段一：设置页面与系统栏；阶段二：首页及操作抽屉；阶段三：初始化、记录操作、返回和失败路径审查；阶段四：回归、Debug 构建、候选提交审计与推送。
- 影响：DocumentSettingsScreen、DocumentHomeScreen、DocumentWorkbenchHost、DocumentWorkspace、Shell 设置接线、相关测试和用户指南。
- 不变量：复用唯一 Workspace、Office Engine、设置存储；不改变原文件、持久格式、原生库或设备；不加入云盘、扫描、共享等尚未实现的入口。
- 风险与回滚：重点验证双重状态栏间距、背景触摸、初始化失败误写、草稿丢弃和批量记录身份；无数据迁移，可按本轮提交回退。
- 验收：状态与列表策略 JVM 测试、来源导航与文档回归、正式准备、必要架构快照、文档检查、Debug APK 实物和候选提交新鲜克隆；设备视觉、大字、横屏和手势保持 `verification_pending`。
- 当前状态：实现、本地验证与 Debug 交付包完成；设备视觉、状态栏、大字、横屏与触摸交互仍为 `verification_pending`。

本轮最终本地证据（2026-09-18）：

| 检查 | 结果 |
| --- | --- |
| 文档、设置页面与来源导航 JVM 回归 | 27 个套件，344 项，0 失败、0 错误、0 跳过 |
| Debug 构建 | `BUILD SUCCESSFUL`，2m 35s |
| 完整架构边界 / 正式准备 | PASS；复用主题的精确消费者和 Shell 哈希经审阅同步 |
| 主题消费者定向 Python 回归 | 4 项通过 |
| 文档结构 | 535 个文件，0 问题 |
| APK 办公资源与身份 | 14 个办公库、177 项资源；`com.kiyori / 45 / 0.1.0` |
| APK 验签与对齐 | V2 签名通过、16 KiB ZIP 对齐通过 |
| APK 代码核对 | DEX 包含新文件首页、列表策略、共用顶栏及初始化错误状态 |

新增回归覆盖初始化失败后关闭提示、重新读取保留原记录、批量记录环境隔离、当前文档保留、
搜索与排序投影、格式过滤以及设置独立背景/安全区接线。初次架构检查的主题引用和哈希差异
已逐项同步并通过完整检查，没有放宽包级约束。办公原生核心与 libraries/terminal 未修改。

产物为 `apps/android/build/outputs/apk/debug/app-debug.apk`，583,670,491 字节，
生成于 `2026-09-18 22:15:45 Asia/Shanghai`；SHA-256 为
`c8faaca22ff0237d9744e5c4bb7322a69eaaeb6c19a3874e74f6358ac6dc0b43`。
候选提交、新鲜克隆及远端 ref 在交付回执核对，不在提交正文预写自身提交号。

## 小程序入口与设置布局迁移（2026-09-18）

- 目标：底栏第三项展示小程序列表，首项为内置文档工作台；设置保持四组三项，广告拦截器替换原工作台入口。
- 页面：小程序为紧凑整行卡片，无虚构市场或安装动作；文档设置由总设置与工作台共用。
- 导航：设置新增小程序及文档偏好路由；小程序来源返回自身，文档窗口仍由原 Host 挂载一次。
- 风险：首次读取偏好不能弹出工作台或覆盖持久配置；设置往返不得关闭办公会话或绕过未保存保护。
- 依赖与回滚：复用现有 Shell、Workspace、主题和广告规则 owner；无数据格式或依赖变更，可回退本轮提交。
- 验证：导航与文档定向 JVM 测试、架构检查、文档检查、Debug 构建及 APK 审计；候选提交新鲜克隆后推送 main。
- 用户现场反馈：几种办公文档可正确预览；不据此宣称编辑、格式往返和打印验收完成。
- 状态：代码、本地验证与 Debug 产物已完成；新布局的设备交互与大字体验收仍为 `verification_pending`。未安装 APK、未操作设备、未调用真实模型。

本轮最终验证（2026-09-18）：

| 检查 | 结果 |
| --- | --- |
| 文档、设置、Shell 和来源返回 JVM 回归 | 27 个套件、424 项，0 失败、0 错误、0 跳过 |
| 架构主题消费者定向 Python 测试 | 4 项通过 |
| 完整架构边界、正式准备 | PASS；新增引用及 Shell 哈希经过差异审阅 |
| 文档结构 | 535 个 Markdown，0 问题 |
| Debug 构建 | `BUILD SUCCESSFUL`，2m 27s |
| APK 办公资源、签名及对齐 | 14 个库、177 项资源，V2 签名、16 KiB ZIP 对齐通过 |

新增回归覆盖：独立设置初始化不显示工作台或创建办公引擎、初始读取期间不覆盖偏好、
设置与工作台共用持久偏好、设置往返保留办公会话、总设置与小程序来源的不同返回链、
Browser/AI 来源保持、广告规则子页逐级返回。

最终 APK 位于 `apps/android/build/outputs/apk/debug/app-debug.apk`，583,670,491 字节，
SHA-256 为 `985277088f883f4fefd694724bea78f501e164ce09fed5bb8eabb2b3c271894b`。
候选提交、克隆与推送结果在最终交付回执核对；不在提交正文预写其自身提交号。

## TXT/EPUB 阅读排版与翻页安全（2026-09-25）

- 基线：`main` / `554ca0cfa298e48b597b039a7f4187bbd1f59824`。接续工作区中已有的同领域未提交实现；不重置、覆盖或拆散该项工作。
- 目标：依照 `D:\10_Project\legado-E` 的小说阅读排版与翻页边界，修复段距最小值残留空行、TXT/EPUB 行宽对齐、覆盖/滑动/仿真裁字、界面抽屉误触及目录拉链章节名浮窗。
- 实现：段距为 0 时不生成额外空段；新默认行距 `1.1×`、段距 `0.2×`、上下边距 `8dp`；TXT/EPUB 默认两端对齐，并在“界面”抽屉保留原有对齐偏好开关，同时保留首行缩进与源字符坐标。页式翻动计入系统栏与字体行高安全边界、按已测量行顶对齐前后翻页，并从旧页快照隐藏跨页半行；目录拉链只定位列表，不弹章节名；界面抽屉收紧留白并把字号、字距、行距、段距控件压成紧凑单行。
- 持久化与恢复：候选实现增加可缺省读取的阅读设置 JSON 键（预设名、系统栏、按键、选区/图片与进度选项）；缺失字段按默认值读取并有序列化回归，无破坏性迁移。本次段距/翻页修复未新增持久字段；既有已保存字号/间距继续保留，新默认作用于缺省值与“恢复默认排版”。
- 验证（2026-09-25）：文档工作台 JVM 共 39 个测试类、461 项，0 失败、0 错误、1 项跳过（`DocumentOfficePackagedRuntimeTest` 因缺少显式真实 APK 输入按条件跳过）；`compileDebugAndroidTestKotlin` PASS（未运行设备用例）；文档检查 539 个文件、0 问题；正式开发准备 PASS。
- Debug：`:app:assembleDebug --no-daemon --console=plain` 成功，1m 15s；`aapt` 确认 `com.kiyori / 45 / 0.1.0`、minSdk 26、targetSdk 36；V2 APK 签名与 16 KiB ZIP 对齐通过。
- 产物：`apps/android/build/outputs/apk/debug/app-debug.apk`，586,246,466 字节，观察时间 `2026-09-25 00:31:12 Asia/Shanghai`，SHA-256 `CCC1EF0B48FC1C7A3254501E9C8C6BC0274C43BAEFA4024C50DD2F9F5B421AE7`。
- 现场边界：尚未安装或操作设备。覆盖/滑动/仿真视觉和触摸、目录快拖、不同字体倍率与 EPUB 样本现场验收保持 `verification_pending`。
- Git 交付：用户已授权全部提交推送；候选树、子模块、敏感文件、构建产物与远端 `main` 结果由最终交付回执核验，不在候选提交内预写自身提交号。
