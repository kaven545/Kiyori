# 2026-12-17 音乐底部抽屉回退闪烁根因与同窗口宿主模式

## 核心根因

1. **双层嵌套 Android `Dialog` 窗口 + 默认窗口动画与 `FLAG_DIM_BEHIND`**：
   - `MusicPlayerPage` 本身托管在全屏 `Dialog` 中，旧版 `MusicDrawer` 通过 `KiyoriModalBottomDrawer` 再创建第二层 `Dialog` 窗口。
   - `KiyoriDialogOwnsScrim` 仅调用 `setDimAmount(0f)`，未清除 `WindowManager.LayoutParams.FLAG_DIM_BEHIND`，也未将 `windowAnimations` 置 `0`。
   - 唤起/按返回键关闭嵌套 `Dialog` 时，Android 窗口管理器执行默认 Dialog 淡入淡出与焦点回切，导致底层音乐页出现 1–2 帧闪烁；抽屉间直接切换（如歌曲菜单→评论/下载、播放器设置→桌面歌词）也会造成两个 `Dialog` 碰撞闪烁。

## 修复方式与长期约定

- `KiyoriDialogOwnsScrim` 统一清除 `FLAG_DIM_BEHIND`、设 `dimAmount = 0f` 且 `setWindowAnimations(0)`，并在 `MusicPlayerPage` 根 `Dialog` 中调用。
- 新增 `MusicOverlaySheetController` 与 `MusicOverlaySheetHost`（`apps/android/src/main/java/com/kiyori/feature/toolbox/music/MusicOverlaySheet.kt`），在 `MusicPlayerPage` 同一窗口顶层直接挂载共享 `KiyoriDraggableBottomDrawer`，通过 `LocalMusicOverlaySheetHost` 承接全部音乐底部抽屉，支持 `onBackIntercept`（抽屉内子页先返回）与 `closeThen`（收起动画完成后衔接下一抽屉/弹窗）。

## 适用场景

后续在 `MusicPlayerPage` 内新增任何底部抽屉，统一使用 `MusicDrawer` / `MusicDrawerEx`（自动接入同窗口 `MusicOverlaySheetHost`），避免在全屏 `Dialog` 上再嵌套新的 `Dialog` 窗口。
