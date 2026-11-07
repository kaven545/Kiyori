# 本地 LazyColumn 实现

这里是从 Jetpack Compose Foundation 提取并本地化的 `LazyColumn` 相关源码。

- 来源版本：`androidx.compose.foundation:foundation-android:1.10.4`
- 入口文件：[RecyclerLazyColumn.kt](RecyclerLazyColumn.kt)
- 核心布局：[LazyList.kt](LazyList.kt)
- 核心测量：[LazyListMeasure.kt](LazyListMeasure.kt)
- 状态管理：[LazyListState.kt](LazyListState.kt)

处理方式：

- 已改为本地包名 `com.kiyori.feature.chat.components.lazy`
- 文件全部平铺在当前目录下，不再保留上游多级目录
- `LazyColumn` 入口已重命名为 `RecyclerLazyColumn`
- 仅保留 `LazyColumn/LazyList` 这条链路相关文件，没有带入 `grid` 和 `staggeredgrid`

这些文件是当前聊天列表使用的本地实现；迁移沿用原布局和测量行为。验证证据由架构专项维护。

2026-11-07 配合宿主 Compose ABI 修复，预取改用当前 Foundation 的可暂停组合路径，
删除已移除的实验开关与旧同步组合分支；其余布局实现仍基于上述原始版本。
预算耗尽后续跑、apply 和取消释放由 `LazyLayoutPrefetchStateTest` 验证，
本轮验收见[音乐专项](../../../../../../../../../../../docs/TODO/music_player_migration/index.md)。
