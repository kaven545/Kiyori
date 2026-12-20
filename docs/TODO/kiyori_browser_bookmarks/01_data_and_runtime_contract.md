# 数据与运行时合同

## 2026-12-19 第三轮方案一 · 保护资料和合并书签

本节以 `apps/android/src/main/java/com/kiyori/runtime/browser/browser/` 为运行时目录。策略文件位于 `apps/android/src/compatibility/java/com/ai/assistance/operit/core/tools/defaultTool/websession/browser/`。行号以本轮交付为准，后续改动按符号查找。

| 复现条件 | 代码入口 | 提交规则 |
| --- | --- | --- |
| 已保存目录，但书签字段变成空白、截断 JSON 或重复 ID | `WebSessionHistoryStore.kt` 第 84 行 `bookmarkStateFlow`、第 376 行 `decodeBookmarkCollection` | 同次读取两个键。仅缺少键可作空集合。读取失败展示不可用状态，禁用导出和修改，原始字段留存 |
| 另一个窗口在弹窗打开后移入一条书签或重命名子目录 | `WebSessionBookmarkPolicy.kt` 第 60 行 `folderRemoval`、第 74 行 `removeConfirmed` | 记录目标子树和实际书签，在 `applyBookmarkMutation` 的编辑事务中复核成员与内容。有变化则整次拒绝，无关目录可继续编辑 |
| 移动目标已有相同网址，拖动中同级条目变化 | `hasConflict`、`BrowserRecordOrder.permutation` | 编辑或移动发生碰撞时保留双方。拖动只提交同级完整排列，过时或重复 ID 导致回退 |
| 同一网站以不同锚点路由打开文章 | `BookmarkAddress.normalize` | 书签保留片段、查询顺序和原始路径，网页历史及来源页沿用无片段语义。拒绝用户凭据和无效端口 |

### 目录与合并算法

1. `BookmarkFolderIndex.java` 先检查父级、空间与 ID，再按手动顺序、创建时间和 ID 排列同级目录。从根用显式栈构建前序序列。遍历数不完整时，环和无法到达的分支都不能提交。
2. 逆序合并每个子树的右边界与直接书签数。移动到自身或后代可通过区间判断。排序之后构建索引和汇总为线性工作量，额外空间随条目数增长。只在快照变化时重建。
3. `WebSessionBookmarkPolicy.kt` 第 470 行 `mergeBookmarks` 使用 `BookmarkMergePlan.java`。先登记两空间已用 ID，再按目标父目录和不区分大小写的名称依次配对。同名兄弟各自只能匹配一次。对同一目标目录、网址的第 N 条书签匹配第 N 个位置，保留旧版重复记录。
4. 已匹配的书签保持 ID、创建时间和位置，按导入内容更新标题与图标。新增项在同级末尾追加。相同备份再次导入不新增条目，元数据相同也不刷新更新时间。向主页发送快捷方式仍按网址合并。

### 兼容性边界

沿用第 1 版备份与既有偏好键。普通和秘密两种来源混入一份归档时拒绝导入。单空间归档按用户选定的目标空间映射。损坏偏好不会被自动重置，恢复需先保留原始数据再单独处理。合并不会生成删除日志，回退代码无法撤销用户已经提交的导入或删除。

## 模型

`WebSessionBookmark` 在现有 `url`、`title`、`createdAt`、`updatedAt` 基础上增加稳定 ID、图标 URL、文件夹 ID、手动顺序和秘密空间标记。新增 `WebSessionBookmarkFolder` 表示父子文件夹关系。

旧 JSON 不含新增字段。Kotlin Serialization 默认值从旧字段确定稳定 ID 和初始顺序，使旧数据保持根目录普通书签，不另建迁移存储，也不删除旧 key。

## 唯一 owner

`WebSessionHistoryStore` 继续负责：

- `bookmarkStateFlow` 及其只读投影 `bookmarksFlow`、`bookmarkFoldersFlow`
- 新建、编辑、移动、删除和排序书签
- 新建、重命名、移动和删除文件夹
- 普通空间与秘密空间迁移
- JSON 导入后的原子合并

UI 只提交明确的 mutation。App Shell、overlay 和 AI 浏览器工具观察同一 DataStore Flow，不缓存第二份持久状态。

## 页面打开语义

- 单击书签在当前活动 WebSession 导航
- 后台打开在当前 Profile 新建 session，然后恢复原活动 session
- 新窗口打开在当前 Profile 新建并激活 session
- 抽屉开关、路径和搜索仅属于 Compose 展示状态，不进入 Browser Runtime

## 数据操作规则

- URL 归一化继续复用当前 HTTP/HTTPS 规则
- 同一 URL 可以位于不同文件夹或空间；普通主菜单只识别并删除该 URL 的普通空间记录，不暴露或误删秘密空间记录
- 删除文件夹同时删除该文件夹及后代内相同空间的书签
- 文件夹不能移动到自身或后代
- 普通和秘密空间共享一个 owner，但列表、目标文件夹和批量操作严格按 `secret` 隔离
- 导出内容包含版本、文件夹和书签；导入先解析与验证，再一次性写入

## 验证

- 旧扁平记录解码后仍可搜索、打开和移除
- 文件夹后代计数、路径、移动合法性和排序结果有纯 Kotlin 测试
- 导出后重新导入空库保持标题、规范网址、图标、层级与相对顺序，空间由导入时选择的目标决定

本轮进度见[验证记录](../kiyori_browser_product_completion/10_validation_build_git_and_device_acceptance.md)。
