# 文档工作台格式查看页

2026-09-21 起的第三轮专项。范围是工具箱 → 文档工作台点击任意格式文档后进入的那一个页面：
三种呈现状态、沉浸式顶底栏、按格式与状态取值的顶栏底栏、三个抽屉，以及各格式画布的逐项完善。

首版信号见 [index](index.md)，专业化与发布准备的长期开口仍在
[第二轮计划](02_professional_workbench.md)。本页不重复那两页已记录的事实。

2026-09-22 小说优化的当前状态以 [本轮入口](index.md#2026-09-22-小说阅读优化) 为准：
TXT/EPUB 使用磁盘按需正文，小说滑条改为全书定位，真实目录与内部片段分离；新增阅读排版设置、
全书搜索、字符书签和包内插图。下文 S2/S3 的章内滑条、置灰翻页说明与测试数字保留当时的历史含义，
不再描述当前小说界面。2026-09-23 起，小说侧边点击加入五种视口翻页动效；
它们作用于连续阅读视口，不建立 Legado 的独立分页排版坐标。

## 2026-12-19 第四轮方案一 · 统一查找结果和画布坐标

本轮起点 `0c21349d27`。下文相对路径以 `apps/android/src/main/java/com/kiyori/feature/documents/` 为根。该方案用于工作台查看页，独立阅读器的查找继续由其自身维护。

### 现象与实现定位

| 复现方式 | 原因 | 修复入口 |
| --- | --- | --- |
| 大 TXT 停留在第一章，快捷查找一个只在末章出现的词 | 无完整编辑缓冲时只搜索当前分片，跳转时又使用当前章节 | `DocumentFindPage.kt` 第 21 行和第 105 行按完整缓冲或章节元数据扫描，保留原文位置 |
| 词跨越三片，或整词最后一字恰好在物理边界 | 旧目录搜索只拼接上一片，分片末尾被当作词尾 | `DocumentLiteralSearch.Cursor` 跨块保留匹配长度、原始偏移和整词右边界。`DocumentNovelLayout.kt` 第 145 行按起止两端定位摘要 |
| 用户快速换词、切文档或关闭查找 | 异步结果仍保留上一轮的可点击位置 | `DocumentViewerScreen.kt` 第 274 行按文档、修订、查询、正文与索引重建状态，先撤下旧操作再发起扫描 |
| 第一次点“下一个”落到第二处，预览态代码跳转无效 | 未选中时索引预置为零，预览误走阅读滚动分支 | 第 351 行 `selectMatch` 与 `nextDocumentMatch` 区分未选择、代码编辑器和分片阅读 |
| Office 第 31 张卡片无法直接选择，200 项时无法判断有无更多 | 固定只绘制前 30 项，索引截断与匹配上限混用 | `DocumentOfficeTextIndex.search` 复用已编译词条。`DocumentOfficeTextIndex.findPage` 额外探测一项，惰性展示最多 200 张卡片并跟随选择 |

### 扫描与渲染约定

1. `DocumentLiteralSearch.java` 先构造 KMP 前缀表。字面匹配按码点进行，输出 UTF-16 半开区间。整词检查包含组合标记、非 BMP 字母和连接符，候选的右侧字符尚未加载时暂不计数。只接受不重叠命中。忽略大小写采用单码点映射，不执行正则、语言特定分词或规范化扩展。
2. `DocumentSectionReader.java` 顺序读取私有派生文件，复用文件句柄。磁盘文本以原始 UTF-16 单元分块，允许代理对跨内部缓冲。章节和图片阻断跨界匹配。取消、截断和非法字符均终止本次扫描，不发布半份结果。
3. `DocumentSectionMap.java` 使用 Long 类型的累计偏移和二分定位跳过空段。`clip` 仅裁剪可见分片内的命中。正文、小说和 Markdown 共用查找结果，后两者再应用各自显示映射。磁盘搜索额外空间主要来自分片索引、查询前缀表、固定读缓冲及有限命中，未拼接全书。
4. `DocumentViewerFindBar` 第 1670 行按窄屏可换行布局。替换当前须先明确定位，全部替换在截断时禁用。留空替换时确认框明确说明删除。查询词与替换文本留在当前文档的界面状态中，重建后需重新输入。

### 回归场景

- 从首章、末章、章节空行和跨三片短语分别向上、向下定位，比较选区、标题、摘要和实际高亮。正文滚动不应重新启动扫描。
- 在小窗口及两倍字体下分别操作清空、关闭、上下匹配、整词开关、替换和取消。旋转后检查没有旧确认框，也没有将大段替换文字写入系统状态。
- 切换编辑和阅读期间连续修改 Markdown，禁止将编辑偏移应用到上一版段落。选取含 emoji 的 Office 段落，验证摘要首尾与跳转位置。

## 设计决策

| 编号 | 决策 | 理由 |
| --- | --- | --- |
| D0 | 私有记录配额拆成 input / export 两个池；进程级构造时回收孤儿 `input-`；export 配额只阻止导出，不阻止打开 | 见「S0 私有记录配额缺陷」 |
| D1 | 办公三格式本轮不做键盘编辑，「编辑模式」置灰并给出原因 | 后端只有 `commitText` 与六条白名单命令，没有按键事件通道 |
| D2 | 编辑态单击不唤起顶底栏；预览与阅读态单击切换；TXT/EPUB 阅读回看不自动展开，其他画布反向滚动或到顶展开 | 小说只由正文单击展开；输入法、选区输入、弹层、查找和进度拖动保持可见 |
| D3 | 顶栏第一个图标语义固定为「保存副本」，不做就地覆盖原文 | 来源可能是 SAF URI；办公写入不可重放，失败后是未知态 |
| D4 | 文件抽屉先上五项，打印与重命名/移动/复制按能力置灰并标注阶段 | 打印零基础；重命名与移动依赖来源是否为真实路径 |
| D5 | Word 最小缩放等于整页宽，不做 reflow | reflow 是独立版式坐标系，连带页码、页眉与书签两套维护 |
| D6 | Calc 允许越界滚动，但有界：已用范围外再留一个视口 | 无界则右侧拉链没有可表达的总长 |
| D7 | 工作表切换放顶栏下一行，与顶栏同组显隐 | 属于文档身份而不是当前阅读位置 |
| D8 | PPTX 纵向拼接复用单一瓦片缓存，按可见区请求各 part | 已核实原生 `paintPartTile` 支持指定 part 而不切换活动页；无需第二套整页快照与切页节流 |
| D9 | 右侧拉链只在非阅读态显示；阅读态由底部进度行承担 | 两条进度控件同时在屏是噪音 |
| D10 | 底部区域等于可选情境行加必有五格行，两行都按格式与状态取表 | 承载「不同格式顶栏底栏不同」的主要机制 |
| D11 | 朗读复用既有 `VoiceService`，按引擎真实完成语义推进 | 系统 TTS 的 `speak()` 只表示提交，需等待 utterance 结束；HTTP 音频提前生成有界后续句，无需新建 TTS 栈 |
| D12 | S5 暂不实现行列标题，情境行保留置灰项与具体原因 | 标题查询依赖原生可见区域同步，还需闭合冻结行列与 RTL 版式；本轮只读尺寸元数据不创建第二个视口，也不输出可能错位的半成品标题 |
| D13 | 沉浸同时收起查看页栏和 Dialog 系统栏；Word/PDF/编辑器释放栏占位 | 平移必须在窗口边界裁剪；透明模态背景与 SurfaceView 换尺寸会产生露底风险，窗口和页面均需完整绘制底色 |
| D14 | 编辑顶栏为七个图标加第二行文件身份；符号由 Shell 底栏持有 | 避免编辑器内符号栏与 Shell 工具栏重复；撤销/重做继续消费 Workspace 历史 |
| D15 | 办公文字选择入口移入工具抽屉；拉链共用文件管理器拖柄 | 清除画布常驻工具区域，同时保留原选区能力；拖柄只拦截自身触摸，不占满右侧轨道 |

## 状态机与能力表

进入页面默认预览，所有格式无例外。底栏的模式开关互斥，都关闭即回到预览。
不支持的状态置灰并给出原因，不隐藏，避免同一排图标在格式之间跳动。

| 格式 | 预览 | 阅读 | 编辑 |
| --- | --- | --- | --- |
| TEXT、CODE | 原文等宽只读 | 小说阅读器 | `CodeEditor` |
| MARKDOWN | 原文加语法着色 | 渲染页面 | `CodeEditor` |
| EPUB | 章节正文按原始段落呈现，不重排不限宽 | 小说阅读器 | 不支持（只读解包） |
| PDF | 页面渲染 | 不支持 | 不支持 |
| DOCX | 打印版式连续滚动 | 不支持（S9 后开启） | 不支持（D1） |
| XLSX | 网格加工作表 | 不支持 | 不支持（D1） |
| PPTX | 全页纵向滚动 | 不支持 | 不支持（D1） |

阅读态的五格里没有模式开关，退出阅读有两条路径：返回键分级（阅读/编辑先回预览，再回工作台），
以及阅读版式抽屉的第一项「退出阅读模式，回到原文」。

## 顶栏、底部区域与抽屉

预览/阅读顶栏第一行为返回、文件名与副标题，右侧固定四个图标
（保存副本、已打开、分享、三横）。XLSX 第二行承载工作表切换。
文本编辑顶栏第一行为返回、保存副本、撤销、重做、查找替换、跳转到行、文件菜单七个图标，
第二行为文件名、未保存标记、行列/选区信息和 UTF-8 编码。
查找替换栏是临时覆盖行，打开时锁定 chrome 常显。

底部区域等于可选情境行加固定五格行：

| 格式与状态 | 情境行 | 五格 |
| --- | --- | --- |
| 文本族预览 | 无 | 编辑、阅读、AI、查找、工具 |
| 文本族编辑 | 紧凑快捷符号；可在工具中关闭 | 编辑、阅读、AI、查找替换、工具 |
| 文本族与 EPUB 阅读 | 先章名与百分比，再文字上一章、可拖动章节进度、文字下一章 | 目录、朗读、AI、页面、设置 |
| PDF、DOCX、PPTX 预览 | 无；正文连续纵向阅读，PPTX 相邻页面同时呈现 | 编辑（灰）、阅读（灰）、AI、查找（灰）、工具 |
| XLSX 预览 | 缩放、适合视图、单元格定位、真实已用范围与行列标题置灰原因；工作表在顶栏第二行 | 编辑（灰）、阅读（灰）、AI、查找（灰）、工具 |

三个抽屉职责不重叠：顶栏三横管文件级操作，底栏「工具」管当前格式的内容呈现，
底栏「页面」（仅阅读态）管阅读版式。「设置」直接进 `DocumentSettingsScreen`，不是抽屉。

## S0 私有记录配额缺陷

`DocumentOfficeFiles.allocate()` 曾用 `storedTokens().size < 16` 做配额，而 `storedTokens()`
同时包含打开文档用的 `input-` 工作副本与导出记录 `export-`。`input-` 只在下一次 `open()`
进入 office lane 或 `engine.close()` 的 `backend.close()` 真实返回后释放，进程被系统回收或
崩溃时目录残留在 `noBackupFilesDir/document_workbench/office-documents/`，且没有任何启动回收。
累计到 16 项后任何办公文档都打不开，而提示语指向的却是输出记录。

修复分四部分：

1. 配额拆分。`input-` 上限 4（`open()` 期间新旧并存需要至少 2）；`export-` 上限 16 并新增
   256 MiB 总字节上限，任一触发即拒绝新导出。`prepare()` 只看 input 池，输出配额不再阻止打开。
2. 构造时回收孤儿工作副本。`DocumentOfficeFiles` 在进程级 `DocumentOfficeRuntime` 初始化内构造，
   那一刻不可能存在活动 native 句柄，残留 `input-` 只可能来自上次进程异常结束。回收它们不改变
   任何输出事实、不重放保存，也不触碰 `export-`。回收失败不静默，聚合原因后带路径抛出。
3. 配额满的出口。导出被拒时给出「管理私有办公副本」入口；存在已交付记录时提供
   「清理全部已交付副本」，仍是显式用户动作，不自动清理未确认与损坏记录。
4. 用量可见。私有办公副本对话框与文件操作抽屉头部常驻 `n / 16 · x MiB`。

## 切片计划

| 刀 | 范围 | 状态 |
| --- | --- | --- |
| S0 | 私有记录配额拆分、孤儿回收、用量可见 | 已完成（本地验证） |
| S1 | Shell：三态、沉浸 chrome、顶栏四图标、第二行骨架、情境行、五格行、三个抽屉；内容区接入既有画布 | 已完成（本地验证） |
| S2 | 小说阅读模式：章内进度、本章与全书百分比、纸色主题、正文版式 | 已完成（本地验证） |
| S3 | 朗读：句子切分、逐句推进、高亮跟随、跨章续读、暂停与停止 | 已完成（本地验证） |
| S4 | 办公/PDF 情境行与沉浸接线；DOCX 整页宽、阻尼回弹、页条、右侧拉链 | 本地验证通过；现场 verification_pending |
| S5 | XLSX：顶栏工作表行、真实已用范围、有界越界、单元格定位与 JNI 查询；行列标题按 D12 保留未实现 | 本地验证通过；行列标题未实现，现场 verification_pending |
| S1–S5 反馈修复 | 系统栏/视口沉浸、Word 工具迁移、共用拉链、小说三行底栏、TXT 模式与编辑工具布局 | 本地测试与构建通过；现场 verification_pending |
| S6 | PPTX 多页纵向拼接（复用 paintPartTile 与有界瓦片缓存，无需切换活动 part） | 本地验证通过；现场 verification_pending |
| S7 | 文件操作抽屉全量：打开方式、重命名、移动、复制 | 待实施 |
| S8 | 导出 PDF 与系统打印；办公查找替换 | 待实施 |
| S9 | 左右翻页；DOCX reflow 阅读模式 | 待评估 |

## 本轮记录

### 连续画布与小说性能修复（2026-09-22）

- 基线：干净 main `7b610ddd09840e1ec266b684310f4ffd49fab95d`。当前用户纠正首页文字范围，并要求真正的 PPT 上下相接、Word 横向锁定、删除办公/PDF 页条及修复小说卡死。
- 参考：legado-E `8b8de45d7ce7bc387c795a50f6307d93d43fcca0` 的 `model/localBook/TextFile.kt` 有界章节缓冲、`EpubFile.kt` 的 lazy EPUB 资源与按章读取。采用限制单次读取和排版工作量的原则，不导入新引擎，不声称完整移植其磁盘缓存。
- 根因证据：上一轮以普通 Column/verticalScroll 展开全部章节；Writer 按纸宽缩放但按含纸外区域的画布限制位移并允许横向回弹；PPT 通过切 part 模拟连续；EPUB 在大量兄弟节点中逐个插入换行节点。
- 实现：小说改用单一 LazyListState，章节、章内位置与显式跳转分离；大型 TXT 严格流解码仅保留有界章节；EPUB 一次遍历投影段落与累计配额；PPT 虚拟纵向坐标映射可见 part 瓦片；Writer 每帧约束真实纸框；首页恢复原图标几何，Word/PDF/PPT 删除常驻页条和 Slide 行。
- 取舍：图片是预览视口与连续页面的目标，不更换原生排版或伪造源文件内容；Calc 已有 D12 行列标题限制仍独立待实现。
- 额外边界：每个正文 Text 限制为 2048 字符/64 行，保持原章节与书签索引，避免大量空行或长段落突破布局尺寸；PDF 不提前 recycle 已发布位图，打开错误留在页内显示。
- 验证：`:app:testDebugUnitTest --tests 'com.ai.assistance.operit.ui.features.documents.*' --no-daemon --console=plain`，35 类 421 项，420 通过、0 失败/错误、1 项既有真实办公 APK 输入条件跳过。覆盖跨 part 可见瓦片、累计高度溢出、纸框锁定、严格流解码、取消、跨章进度与有界正文布局。首次测试编译因遗留页条枚举断言失败，更新断言后通过。
- 桌面 JVM 样本：9,150,000 字节 TXT 分成 263 段，108 ms；30,000 个 EPUB 段落投影为 588,890 字符，44 ms。数字仅描述本次合成样本，不代表手机打开耗时、帧率或原书闪退验收。
- 本地检查：文档检查 539 文件/0 问题，正式准备与 `git diff --check` 通过；首页底栏与 `312fed170` 加文字之前的源码逐字一致。未运行 Lint、Release 或设备操作。
- 最终构建：`:app:assembleDebug --no-daemon --console=plain` 成功（2m 11s）。APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 字节，生成于 `2026-09-22 03:57:45 Asia/Shanghai`，包身份 `com.kiyori / 45 / 0.1.0`，V2 签名与 `zipalign -c -P 16 4` 通过。包内 DEX 已确认包含本轮新增的连续演示坐标、有界文字块和流读取类型。
- APK SHA-256：`7D5CD98FEE8DF6656AA8AD9882D5FC5B64C789A0BDE11E11CBCD2369A924BFFA`。
- 未验证：用户设备的具体 EPUB 闪退栈与原书尚未提供；手机触控、峰值内存和截图对照保持 verification_pending。本轮不操作设备。

### 查看页现场反馈修复（2026-09-22）

- 起点：`a1b1faa6b71664825b6c9fb0b103dd5788c80553`，干净 main；本轮不扩展 S6。
- 直接原因：固定安全区、无边界裁剪的 chrome 平移和始终保留的原生画布边距共同阻止全屏；顶端常显锁抵消小说单击隐藏。
- TXT 残留风险：CodeEditor 使用 SurfaceView，透明 Dialog 在视图尺寸/生命周期变化时可能露出下层工具箱；增加窗口不透明背景和页面裁剪，设备复测前不把此推断当作现场已验收。
- 方案：统一系统栏生命周期，移除 Word 常驻选区工具和字体提示（能力/说明迁入工具），共用文件管理拖柄；调整阅读三行和编辑两行底栏，编辑顶栏七图标；返回先退出阅读/编辑模式。
- 关联缺陷：预览/编辑改为同一 CodeEditor 调用点和实例，保留光标并减少 SurfaceView 重建；只读设置幂等化，避免重组关闭查找框输入法。小说显隐只监听正文 UserInput，进度条/书签/朗读定位不会误触发收栏；回调消费最新呈现状态。
- 验证计划：documents 与 filemanager 定向 JVM 测试、文档及正式准备检查、串行 Debug 构建、APK 身份/签名/对齐/摘要、候选提交链接和新鲜克隆检查；不运行设备操作，状态保持 `verification_pending`。
- 实际回归：documents、filemanager、editor 共 59 个测试类、677 项，676 通过，0 失败/错误，1 项真实办公 APK 输入未指定而按既有 Assume 跳过。三个范围分别为 406、258、13 项。新增回归覆盖顶端单击后的空布局回报、编辑七图标与历史能力、编辑/阅读返回预览；安全区源码契约同步更新。
- 文档检查：539 个文件、0 问题；正式准备与 `git diff --check` 通过。首次编译缺少 Insets 实验 API 注解、旧安全区断言与新合同不符，均已修正后重新验证通过。
- 构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 33s）。最终 `apps/android/build/outputs/apk/debug/app-debug.apk` 为 589,005,044 bytes，时间 `2026-09-22 01:21:33 +08:00`，SHA-256 `daf90cd20883c5d4b10d1a8543e07e800658bf29a6dbeec4120e5522381dbd93`。
- APK：`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 签名与 `zipalign -c -P 16 -v 4` 通过。
- 未验证：未安装或操作设备，状态栏/系统导航、窄屏与大字体、SurfaceView 模式切换残影、键盘与查找竞争、正文长按选区、Word 全屏回弹和共享拖柄触感均待现场复测；未运行 Lint、Release 或远端 CI。native、架构快照和 libraries/terminal 均未变更，本轮未重跑原生或架构专项检查。

### S0 与 S1（2026-09-21）

- 目标：修复办公私有记录配额缺陷；把查看页换成统一 Shell，顶栏底栏与抽屉按格式和状态取自纯数据表。
- 基线与回滚点：干净 `main`，`7da070f7d`。本轮差异可独立回退，libraries/terminal 子模块不变。
- 范围：`ui/features/documents` 内的呈现层与 `DocumentOfficeFiles` 配额；不改包名、协议、持久化格式，
  不改 AI、文件管理、Terminal 与办公引擎的状态 owner，不新增依赖。
- 新增：`DocumentViewerMode`、`DocumentViewerChrome`、`DocumentChromeVisibility`、`DocumentFileActionPolicy`
  四个纯策略文件，以及 `DocumentViewerShell`、`DocumentViewerScreen`、`DocumentViewerDrawers`、
  `DocumentTextCanvas`。`DocumentEditorScreen` 拆分后删除，`DocumentOfficeReader` 的顶栏与菜单上移到 Shell。
- 当前状态：实现与本地验证完成；真机触摸、沉浸手势、输入法避让、窄宽屏与深浅色现场验收保持 `verification_pending`。
- 验证：`:app:testDebugUnitTest` 定向运行 `com.ai.assistance.operit.ui.features.documents.*`，
  28 个类 357 项通过，0 失败/错误，1 项跳过（宿主不支持测试符号链接时的既有 `Assume`）。
  其中新增 `DocumentViewerModeTest` 5 项、`DocumentViewerChromeTest` 12 项、`DocumentChromeVisibilityTest` 7 项、
  `DocumentFileActionPolicyTest` 8 项，`DocumentOfficeFilesTest` 由 18 项增至 23 项。
- 构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 15s）。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 bytes，2026-09-21 22:53 +08:00；
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 签名与 16 KB zipalign 通过。
- APK SHA-256：`e891cbd1883e3b6730b2fc198d358024e64b47f7335dfc59b202ffa468d84a72`。
- 未验证边界：未运行 Lint、Release 构建与设备操作；朗读、章内进度、纸色主题、办公与 PDF 的
  情境行迁移、文件抽屉后四项与打印均未实现，对应按钮显示具体原因而不是静默失效。

### S2 小说阅读模式完整版（2026-09-21）

- 目标：把阅读态底部的进度条从「章序号定位」改成「章内定位」，并补齐纸色、页边距与屏幕常亮。
- 基线与回滚点：干净 `main`，`d14a8acdc`。本轮差异可独立回退，libraries/terminal 子模块不变。
- 范围：`ui/features/documents` 的阅读呈现与 `DocumentEditorPreferences` 三个新字段；
  不改包名、协议与持久化格式（`state.json` 只新增键，旧记录原样加载），不新增依赖，
  不替换 AI、文件管理、Terminal 与办公引擎的状态 owner。
- 章内进度语义：滑块夹在「上一章 / 下一章」之间，只在当前章内定位滚动位置；跨章定位仍走
  「目录」抽屉。右端常驻「本章 n% · 全书 m%」，全书按各章字符数加权（`documentReadingProgress`），
  不是章序号比例；加权在 Double 下完成，避免千万级字符时 Float 尾数不足。
- 阅读位置所有权不变：`DocumentReadingCanvas` 内部自持的 `ScrollState` 提升到
  `DocumentViewerScreen`，`key(document.id, sectionIndex)` 与 `document.readingOffset` 初值原样保留；
  `saveReadingOffset` / `finishReadingNavigation` / `readingTarget` 仍归 `DocumentWorkspace`，
  没有新增第二个阅读位置持有者。
- 新增：`DocumentReadingPolicy.kt`（章内比例、滚动换算、全书加权、纸色解析与取色，纯函数）。
  阅读版式抽屉补齐纸色（跟随系统 / 纸白 / 米黄 / 护眼绿 / 夜间，系统深色时跟随系统解析为夜间）、
  页边距（8–72 dp，步长 8）与屏幕常亮开关；纸色只作用于阅读画布的背景与正文色，不进入全局 ColorScheme。
- 「翻页方式」按 D 的口径保持置灰并标注 S9，行内常驻原因「左右翻页属于 S9，当前只有上下滚动」，
  不做一半实现。朗读按钮本刀仍显示「将在下一刀（S3）接入语音服务后开放」。
- 偏好持久化沿用同一条通道：`paperTheme` / `readingMargin` / `keepScreenOn` 三键写入既有 `state.json`，
  读取给缺省值，收敛仍在 `updateEditorPreferences` 的 `coerceIn`，未新增第二条持久化路径。
- 验证：`:app:testDebugUnitTest` 定向运行 `com.ai.assistance.operit.ui.features.documents.*`，
  29 个类 368 项通过，0 失败/错误，1 项跳过（宿主不支持测试符号链接时的既有 `Assume`）。
  较 S1 基线新增 `DocumentReadingPolicyTest` 11 项。
- 文档与准备检查：`check_documentation.py --write-catalogs --base d14a8acdc`、
  `check_formal_readiness.py --repository . --require-main`、`git diff --check` 均通过。
- 构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 17s）。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 bytes，2026-09-21 23:30 +08:00；
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 签名通过（v1/v3 均为 false），
  `zipalign -c -P 16 -v 4` 校验通过。
- APK SHA-256：`284a11c2b01ec8ada46369ccfdeb3d58c6117394480166c203818bbe57e0562b`。
- 未验证边界：未运行 Lint 与 Release 构建。纸色在真机深浅色与不同屏幕上的观感、页边距与正文宽度
  在窄屏叠加后的可读性、屏幕常亮在对话框宿主上的实际生效、拖动进度条与 `SelectionContainer`
  手势的冲突均为现场项，保持 `verification_pending`。朗读、办公与 PDF 情境行迁移、
  文件抽屉后四项与打印仍未实现，对应按钮显示具体原因而不是静默失效。

### S3 朗读（2026-09-21）

- 目标：接上阅读态的「朗读」格与 `DocumentChromeLocks.narrating`，逐句推进、正文高亮跟随、
  本章读完自动续读下一章，并给出暂停、语速与停止。
- 基线与回滚点：S2 提交之后的 `main`。本轮差异可独立回退，libraries/terminal 子模块不变。
- 范围：`ui/features/documents` 的朗读呈现与一条语音设置导航；不新建 TTS 栈，不新增依赖，
  不改包名、协议与持久化格式（朗读状态是会话内呈现状态，不写入 `state.json`）。
- 引擎所有权：复用 `VoiceServiceFactory.getInstance(context)` 的唯一语音服务，不调用
  `createVoiceService` 另起一份实例——那会在同一进程里出现第二个播放器与第二份 `speakingStateFlow`。
  `speak()` 挂起到该句真正播完才返回，因此「当前句」是精确的，无需估算时长。
- 句子切分是纯函数 `documentNarrationSentences`（`DocumentNarration.kt`）：按 `。！？；…!?;` 与换行断句，
  英文句点两侧都是数字时不断（版本号与小数），尾随右引号与连续标点并入同一句，单句上限 200 字符，
  超长按逗号类软断点再切、无软断点时硬切且不拆代理对，空白片段并入相邻句。切分结果完整覆盖原文
  且互不重叠——高亮按原文坐标定位，漏字会表现成朗读位置突然前跳。
- 句间间隙由引擎的预取与解码决定：顺序 `speak(sentence, interrupt = false)`，不做人工填充，
  文案里也没有「无缝」之类的承诺。语速按每次 `speak()` 取值，改动从下一句生效，不打断当前句。
- 停止条件：切换状态（`mode != READ`）、切换文档（控制器按 `document.id` 重建）、关闭工作台
  （`onDispose` 调用 `shutdown()`）、进入编辑（同状态切换）、用户停止与朗读异常，都会真正调用
  引擎 `stop()`，不只是改一个标志位。用户暂停走 `pause()/resume()`，停在同一句不重念也不跳句。
- 未配置语音服务时按钮照常可点：引擎 `initialize()` 返回 false 时弹出「语音服务尚未就绪」，
  提供「前往语音设置」跳到已注册的 `toolbox.text_to_speech` 入口（复用办公控制台那条导航与返回记录）；
  入口未注册或文档正在操作时按钮置灰并在正文里写出具体原因，不静默失败。
- chrome 接线：`DocumentChromeLocks.narrating` 与 `DocumentViewerCapabilities.narrating` 接上实际状态，
  底部情境行在朗读时换成「⏸暂停 │ 句 n / m │ 语速 │ ⏹停止」，启用位与置灰原因仍只来自
  `DocumentViewerChrome` 的纯表，Compose 侧没有新增判断分支。
- 验证：`:app:testDebugUnitTest` 定向运行 `com.ai.assistance.operit.ui.features.documents.*`，
  30 个类 380 项通过，0 失败/错误，1 项跳过（宿主不支持测试符号链接时的既有 `Assume`）。
  较 S2 新增 `DocumentNarrationTest` 12 项（断句、数字保护、超长切分、代理对、空白合并、区间覆盖与上限）。
- 文档与准备检查：`check_documentation.py --write-catalogs --base d14a8acdc`、
  `check_formal_readiness.py --repository . --require-main`、`git diff --check` 均通过。
- 构建：`./gradlew.bat :app:assembleDebug --no-daemon --console=plain` 成功（1m 15s）。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 bytes，2026-09-21 23:34 +08:00；
  `com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36；V2 签名通过（v1/v3 均为 false），
  `zipalign -c -P 16 -v 4` 校验通过。
- APK SHA-256：`75e02cf4f1d3ec1cccdda6ae7d0d865c9faf5891f1c5d6d28337f582d9b05039`。
- 未验证边界：**朗读全程没有在真机或模拟器上出过声**。句间实际间隙、跨章续读的听感、
  暂停与恢复在各 TTS 提供方上的真实行为、语速改动的生效时机、高亮跟随与用户手动滚动的争用、
  以及朗读时长屏与后台切换的表现均未现场验收，保持 `verification_pending`。
  未运行 Lint 与 Release 构建。`speak()` 返回 false 被当作朗读异常处理并停止，
  与「被其他语音占用」尚无法在无设备条件下区分。

### S4 DOCX 与办公/PDF chrome 归位（2026-09-21）

- 目标/范围：将缩放、页与 part 导航迁入 Shell 唯一情境行，接入同一沉浸状态机；DOCX 最小比例取最宽真实页框，增加阻尼回弹、派生页条及非阅读态右侧拉链。
- 基线/回滚点：干净 `main`，`ff79997c0`。不改引擎所有权、原文件、持久化格式、依赖或 libraries/terminal。
- 坐标契约：页间隙归前页，首尾留白归首末页；页条定位到真实页框。拉链按可滚动总长换算；原始手势位移与阻尼输出分离，松手插值回到 bounded 边界。页码不独立存储。
- 控件契约：画布保留选区输入 chips，其高度在画布内部测量；导航位于 Shell 情境行独立避让，不叠画。删除 Writer 旧页选择对话框。所有新增导航启用位及原因来自纯表。
- 生命周期：视口、缓存、回弹与手势状态保留在临时 `view == null` 分支之外；失效时撤销 Shell 导航投影，不调用旧修订控件。PDF 页码继续归 Workspace。
- 验证计划：定向 documents JVM 测试；`check_documentation.py --write-catalogs --base ff79997c0`；`check_formal_readiness.py --repository . --require-main`；`git diff --check`；串行 `:app:assembleDebug --no-daemon --console=plain`，核验 APK 身份、V2 签名、16 KB 对齐和 SHA-256。
- 实际验证（2026-09-22）：31 个测试类、391 项测试，390 通过、0 失败/错误、1 项既有 Assume 跳过。新增导航策略测试覆盖真实页宽、页间隙、页条、阻尼/回弹端点、拉链单页缩放和 PDF 上沿。
- 文档检查 539 文件/0 问题、正式准备及差异检查通过；最终 Debug 构建成功（52s）。未改 native 或架构快照，本刀不运行架构检查。
- 实际 APK：`apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 bytes，`2026-09-22T00:06:36+08:00`；`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36，V2 签名及 16 KB zipalign 通过。
- APK SHA-256：`44debf7025822e74c0ed53a5b06749d090364c67e7d437bed0f36d6a6f20ad97`。
- 未验证边界：实际连续页观感、阻尼手感、窄屏控件高度、选区/单击与双指手势竞争、PDF 双击和沉浸显隐均保持 `verification_pending`；没有设备操作，S3 所有现场风险仍未验收。

### S5 XLSX 工作表与定位（2026-09-22）

- 目标/范围：顶栏 `secondRow` 挂接真实工作表名称；情境行保留缩放、单元格定位与已用范围，行列标题按 D12 置灰。PPTX part 暂留情境行，S6 不在本刀范围内。
- 基线/回滚点：S4 已验证并推送的 `main`，`1d8894aab`。本刀独立提交，不改变原始文档、持久格式、依赖、libraries/terminal 或既有状态 owner。
- JNI 增量：`sheetGeometryNative` 同时声明于 NativePort/Bridge、原生导出白名单和 JVM JNI 探针。Session 先验证 `nSize` 覆盖完整 `getDataArea` 字段，再显式检查 `getDataArea`/`getCommandValues` 指针；不完整运行时明确失败。
- 几何来源：`getDataArea` 取当前 part 已用末列/末行，`.uno:SheetGeometryData` 只读查询提供真实行高/列宽和隐藏/筛除压缩段。固定上游依据是 `doc_getDataArea`、`ScModelObj::getDataArea`、`ScTabView::getSheetGeometryData` 与 `ScTable::dumpSheetGeomData`，未新增 UNO 派发命令或扩大 Writer 六条白名单。
- 坐标契约：纯函数解析 A1 至 XFD1048576；行列累计使用宽整数和压缩段索引，不把百万行展开，不用默认单元格尺寸估算。已用范围外加一个当前视口，并受表边界/Int 瓦片坐标上限约束；右侧拉链使用同一边界。已用范围外但边界内的空白目标明确提示，超界或隐藏目标明确拒绝。
- 所有权：Sheet 几何由既有 Engine 在同一代际/渲染修订发布；part 切换仍经 `workspace.selectOfficePart` → `engine.setPart`。页码、地址和视口仅为呈现坐标，不写 `state.json`；临时 view 失效时撤销操作能力但保留工作表行占位。
- 缓存：尾部可浏览范围随视口变化，瓦片键纳入实际裁剪尺寸，避免横竖屏切换时命中旧半块位图。
- 验证计划：documents 定向 JVM 测试；原生 C++ 函数表边界与 JNI 探针；文档、正式准备、架构 `--phase m03`、`git diff --check`；串行 Debug 构建及 APK 身份、V2 签名、16 KB 对齐、SHA-256；候选新鲜克隆后推送 main。
- 实际验证：32 个类、404 项定向 JVM 测试，403 通过、0 失败/错误、1 项既有 Assume 跳过；原生验证 2 项通过，包括 C++ ABI 故障注入、绑定正式导出白名单的 JNI 探针和固定头文件/许可证校验。
- 文档检查 539 文件/0 问题，正式准备与差异检查通过。架构检查仍且仅有既有 5 条 ARCH041：颜色源摘要与四个颜色 literal count；没有新增第 6 条，未修改颜色文件或快照。`native-ipc-identifiers.txt` 经复核保持不变。
- 最终 Debug 构建成功（1m 32s）。实际 APK 为 `apps/android/build/outputs/apk/debug/app-debug.apk`，589,005,044 bytes，`2026-09-22T00:26:44+08:00`；`com.kiyori / 45 / 0.1.0`，minSdk 26、targetSdk 36，V2 签名与 16 KB zipalign 通过。
- APK SHA-256：`e61973bd96ff3f700f734c5d9a4fb3985978e8d36bf3e1f46a3e4ac3dee6519e`。从 APK 实际提取的办公桥包含全局导出 `sheetGeometryNative`，全部 `LOAD` 对齐为 `0x4000`；Debug 的办公桥确实由本轮源码重新生成。
- 未验证边界：未操作设备；真实 Calc 可视网格、变行高列宽、隐藏/筛选、RTL、冻结窗格、边界拖动、拉链、工作表显隐及窄屏布局仍为 `verification_pending`。行列标题明确未实现；S3 朗读与三画布触摸竞争的现场风险均保留。

本刀实际验证入口（仓库根目录，按顺序执行；架构命令保留上述已知失败）：

```powershell
./gradlew.bat :app:testDebugUnitTest --tests "com.ai.assistance.operit.ui.features.documents.*" --console=plain
$env:KIYORI_OFFICE_TEST_WSL = 'Ubuntu-26.04'
.venv/Scripts/python.exe -B -m unittest ci.test.test_office_native_bridge -v
.venv/Scripts/python.exe -B ci/script/check_documentation.py --write-catalogs --base ff79997c0
.venv/Scripts/python.exe -B ci/script/check_formal_readiness.py --repository . --require-main
.venv/Scripts/python.exe -B ci/script/check_architecture_boundaries.py --phase m03
git diff --check
./gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

APK 另用 `aapt2 dump badging`、`apksigner verify --verbose`、`zipalign -c -P 16 -v 4` 核验；
包内实际 `.so` 通过 `llvm-readelf --dyn-syms --wide` 与 `-l` 核对导出及 LOAD 对齐。

### 本轮连续阅读与残留区域修复（2026-09-22）

- 目标：消除工具箱底栏上方 72dp 灰色残留；让 TXT、Markdown、EPUB、DOCX、PDF、PPTX 均可从顶部连续滑到底部，目录与上一页/下一页仅用于定位；底部五格显示文字；提高大型 TXT 阅读上限并改善 Markdown 编辑配色。
- 实现：工具箱移除旧底栏空白预留；Markdown/EPUB 复用一条纵向 `ScrollState`；PDF 改为按页懒加载的 `LazyColumn`；PPTX 在 part 边界按纵向手势衔接；Impress 最小缩放固定为整页宽；Markdown 编辑器增加标题/引用/列表/围栏配色；文本阅读上限提升至 64 MiB。
- 未验证：真实设备的长文性能、PDF/PPTX 连续手势观感、横屏/大字体、SurfaceView 合成和触摸竞争仍需现场验收，保持 `verification_pending`。

## 已知限制

- 阅读画布、办公 pan.y 与 PDF 纸张位移已接入同一显隐状态机。办公选区态单击只定位端点。
  `CodeEditor` 已通过交互回报接线；固定版式画布在收起栏后释放占位，栏动画不逐帧改变视口。
  三种画布的真实触摸、选区取消与顶底栏显隐竞争尚未现场验收。
- 阅读态的单击切换顶底栏与 `SelectionContainer` 的取消选择手势位于同一条指针链上，
  真机触摸行为未验收，保持 `verification_pending`。
- XLSX 工作表只在顶栏第二行，随顶栏一起显隐；PPTX 多页纵向拼接已实施，Slide 情境行移除，真实触控待验证。
- XLSX 行列标题按 D12 未实现；情境行显示置灰项并解释原因。跳转拒绝隐藏/筛除的目标，以及
  超出已用范围外一个视口的地址，避免把边界夹取伪装成目标定位。大型表的瓦片坐标受 Int 上限约束。
- 办公三格式的查找、PDF 的文字查找与办公原位编辑均未接入，按钮点击后给出具体原因。
- 朗读复用应用唯一的语音服务：AI 对话或工具箱同时发声会互相打断，引擎 `stop()` 是全局的。
  这是单一所有者的固有结果，不通过第二个 TTS 实例规避。
