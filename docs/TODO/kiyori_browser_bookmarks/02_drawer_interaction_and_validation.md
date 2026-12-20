# 抽屉交互与验证

## 2026-12-19 第三轮方案二 · 备份和抽屉交互

以下界面文件位于 `apps/android/src/main/java/com/kiyori/feature/browser/`。主浏览器和负一屏由同一书签抽屉实施这些规则。

| 入口 | 异常路径 | 验收结果要求 |
| --- | --- | --- |
| `BrowserBookmarkFiles.kt` 第 63 行 `rememberBrowserBookmarkFiles` | 选择文件时旋转设备、取消、返回迟到结果 | 仅匹配正在等待的请求。导入空间随选择请求保存，取消不写数据，下一次可重新选择 |
| `encodeBookmarkArchive`、`BookmarkArchiveIO.Buffer` | 输出过大、导出期间 Activity 重建、提供方拒绝写入 | 先在有界内存中编码，再打开文件选择器。快照丢失则明确提示重新导出，不能改用重建后的列表 |
| `WebSessionBookmarkDialogs.kt` 第 65 行 `WebSessionBookmarkEditorDialog` | 输入新文件夹名后列表刷新或原文件夹被移走 | 保持输入，目标消失则禁用保存并要求重选。深层目录缩进设上限，选中项按 ID 判定 |
| `WebSessionBookmarkSheet.kt` 第 125 行 `WebSessionBookmarkSheet` | 深层路径、多个相同目录、切换排序后拖动 | 路径支持滚动，移动选项只展示末端路径并标注重名序号。按选项身份定位，禁止把目录移入后代 |
| `WebSessionBookmarkConfirmDialog` 第 408 行 | 等待写入时再点一次或目标变更 | 提交期间锁定确认与取消，失败保留弹窗及原因。长文案能滚动，确认键保持可达 |

### 文件和文本的共同边界

- 读取严格 UTF-8，允许文件头 BOM。文件最多读取 16 MiB 加一字节以探测越界。提供方未取得进展即失败。文本按 UTF-8 字节计数，拒绝不完整的代理对。
- 复制前按 100000 个 UTF-16 单元检查，超出时提示改用文件。两个入口均先验证同一版本和目录结构，再提交一次合并。
- 系统文档提供方可能在返回 URI 时已创建文件。重建后快照丢失可能留下空文件，写入中断可能留下部分内容。不得把这些结果提示为成功，也不主动删除提供方的文件。

## 页面结构

标题行提供返回上级按钮。路径可点击，系统 Back 在搜索时先清空搜索，在目录内先回父级，根目录再关闭抽屉。

## 新增书签

- 加书签图标始终使用 `ic_kiyori_tool_bookmark_add`
- 未收藏显示“加书签”，点击后先关闭主菜单，再打开“新增书签”对话框
- 已收藏显示“移除书签”，点击后确认普通空间的匹配记录，多条时展示数量，可改到列表单独移除
- 名称取当前页面标题，网址取归一化当前 URL，图标取同源 `/favicon.ico`，文件夹默认根目录
- 四行均可编辑；文件夹行既能选择现有层级，也能输入新文件夹名称
- 文件夹选择第一行固定显示 `/`；其后按书签树中每级手动顺序做深度优先展开，只显示当前文件夹名，并按层级逐级缩进

## 管理抽屉

- 根目录标题为“我的书签”，进入文件夹后显示该文件夹名称
- 搜索提示固定为“搜索书签标题、链接”
- 路径从“根目录”开始，每段都可点击跳转
- 列表使用 `LazyColumn.fillMaxSize()`，由 `WebSessionBrowserBottomDrawer` 的可见 viewport 约束，不设置独立固定高度
- 半展开、全展开、IME 出现和导航栏 inset 下都保留底部 content padding

## 菜单

顶部更多菜单从右上角锚定，分别提供文件和文本备份操作。文件夹和书签长按菜单分别显示用户指定动作；不会把后台打开、新窗口打开或移动书签改成复制链接提示。

书签与下载的锚定菜单统一使用 `40dp` 紧凑选项行、圆角表面和抽屉内遮罩。菜单跟随实际触发按钮或列表行定位，不使用相对屏幕顶部的固定偏移；居中编辑、排序、确认和操作弹窗统一使用全屏遮罩，避免半抽屉与全抽屉状态下位置脱节。拖拽模式禁用长按菜单，避免生成只有遮罩而没有可见菜单的阻塞状态。

负一屏书签卡只打开这一份书签抽屉。书签列表和文件夹继续观察 `WebSessionHistoryStore`，打开书签继续交给共享 Browser Runtime，不创建独立页面状态或数据副本。

排序方式提供手动、标题和时间。拖拽排序进入明确排序模式，并复用项目现有 `sh.calvin.reorderable` 手势实现同类条目的真实拖动；搜索结果和非手动排序状态不接受拖拽写入。

## 验收

- `git diff --check`
- 定向 JVM 测试覆盖书签策略和旧数据兼容
- 项目 `.venv` 运行正式开发准备检查
- `./gradlew :app:assembleDebug --no-daemon --console=plain`
- 核验 `apps/android/build/outputs/apk/debug/app-debug.apk` 的存在、大小、修改时间和 SHA-256

## 2026-07 初版验证结果

- [DONE] `git diff --check`
- [DONE] `WebSessionBookmarkPolicyTest`：7 个用例通过
- [DONE] `KiyoriShellStateTest`：39 个用例通过
- [DONE] `python -B ci/script/check_formal_readiness.py --repository . --require-main`
- [DONE] `./gradlew :app:assembleDebug --no-daemon --console=plain`
- [DONE] Debug APK：`449493413` bytes，`2026-07-27 20:53:04 +08:00`，SHA-256 `2B03E7A94718BE30A34FBCF5A62101DA10177275D23DA96CA141A40742A4C9FF`

真机仍需验证：主菜单文字切换、四行输入和软键盘、长按菜单锚点、半/全抽屉滑到底、深层路径、旋转恢复、favicon 加载、后台/新窗口打开，以及普通/秘密空间切换。

[DONE]
