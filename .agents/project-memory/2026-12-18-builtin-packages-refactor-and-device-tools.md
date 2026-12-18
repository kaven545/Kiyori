# 内置 AI 工具包与插件深度重构、原生设备工具与双语分类架构（2026-12-18）

## 关键事实与架构契约

1. **手电筒、音量与屏幕亮度原生宿主工具**
   - `daily_life:toggle_flashlight` 不再使用旧 MIUI/厂商私有 `Settings.System` 键（`FlashState` / `back_flashlight_state`），改为调用 `StandardSystemOperationTools.controlFlashlight`（Android 标准 `CameraManager.setTorchMode` + API 33+ `turnOnTorchWithStrengthLevel` 与进程级 `TorchCallback` 状态缓存，零特权生效）。
   - `daily_life:adjust_volume` 不再依赖 `Tools.UI.pressKey`（强依赖无障碍/Root），改为调用 `StandardSystemOperationTools.controlVolume`（Android 标准 `AudioManager`，零特权支持全通道步进、百分比/档位与静音）。
   - `StandardIntentToolExecutor` 修复三项底层缺陷：`android.intent.extra.alarm.DAYS` 使用 `putIntegerArrayListExtra`（修复重复闹钟静默丢日）、支持 `mime_type`/`setDataAndType` 与 `categories` 透传、支持字符串 Flag 名称解析。

2. **12+1 规范双语分类体系与 Operit 兼容**
   - 规范分类固定为 `Search / Life / File / Media / Draw / Academic / Development / Automation / Chat / Memory / Network / System / Other`，按产品使用频率排序，横向筛选条（`PackageCategoryFilterRow`）、分组头、插件卡片与环境变量抽屉全部通过 `localizedPackageCategoryLabel` 跟随应用语言切换中英文。
   - `ToolPackage.category` 与 `ToolPkgManifest.category` 使用 `CategoryStringSerializer` 同时兼容纯字符串和 Operit `{ zh, en }` 对象；历史 Operit 分类别名（`Automatic` / `Workflow` / `UI_AUTOMATION` / `Utility` / `ToolPkg` / `Experimental` / `未分类` 等）自动无损归一化。
   - `google_search.js` 已正式退役并在 `PackageManager.RETIRED_SEARCH_PACKAGES` 自动清理旧启用状态；内置包基线版本统一锁定 `1.0.0`，产品版本保持 `0.1.0 / 1`。
   - `tools/example_packages/audit_packages.py` 锁定全部 40 个 JS 包与 14 个 ToolPkg 的双语元数据、规范分类、容器=子包分类一致与反模式检查。

3. **工具箱映射与聊天内工具结果卡片**
   - `ToolboxCatalog.resolvePluginPresentation` 仅匹配官方 `com.kiyori.*` / `com.operit.*` 或确切内置短名（防止第三方同名劫持），且 `buildToolboxCatalog` 接收 Compose 实时 `LocalConfiguration` 语言并补齐全部内置工具英文化。
   - AI 对话内工具渲染新增 `WeatherToolResultDisplay`（消费 `daily_life:search_weather` 与 `qweather:*`，展示城市/温度/天气/降雨/AQI/预警/部分失败与观测更新时间）、`DeviceActionToolResultDisplay`（新增手电筒未知/待核实/暂不可用、亮度部分写入及闹钟/日历待保存确认卡片）与 `AcademicSearchToolResultDisplay`，全部使用 Compose `LocalConfiguration` 而非 `Locale.getDefault()`。

4. **第二轮深层加固契约（2026-12-18）**
   - **手电筒观测与真实状态机**：`TorchObservationStore` 仅由 `CameraManager.TorchCallback` 写入观测，写操作按 `cameraId` 加锁串行并有限等待回调确认；未知态禁止盲目 `toggle`，`daily_life.ts` 绝不从 `{}` 或 `state="unknown", enabled=null` 捏造 `enabled=false/true`。
   - **亮度/音量/闹钟/时区**：亮度逐次检查 `Settings.System.putInt` 返回值并报告部分失败；闹钟拒绝任意非法星期值而非静默过滤；`time.ts` 经 `Tools.System.convertTimezone` 调用原生 `java.time.ZoneId`/`ZoneRules` 精确处理夏令时。
   - **Bilibili 新分享链接与 `build.mjs` 同步**：`extensions/bilibili_toolkit/src/lib/target.ts`、`ToolPkgBilibiliBridge.kt`、`BangumiApi.kt`、`BiliLibraryModels.kt` 统一适配移动端完整分享文案（`【标题-哔哩哔哩】 https://b23.tv/...`）、`bili2233.cn`/`acg.tv`、无协议头/HTTP 短链升 HTTPS、活动/列表页 `?bvid=` 查询参数及新追踪参数；`sync_example_packages.py` 自动识别并执行受信任 ToolPkg 的 `build.mjs`。
   - **结构化审计门禁**：`tools/example_packages/audit_packages.py` 使用内置 HJSON/JSON 解析器校验全部 40 JS + 14 ToolPkg + 15 子包 + 498 工具 + 2,087 参数的导出、去重、双语文案与 ZIP 归档一致性，支持 `--apk <path>` 直接核验实包 APK。

## 适用场景

后续新增或修改内置 JS 工具包、ToolPkg 插件、扩展中心分类 UI、工具箱插件投影或聊天内工具卡片时，遵循上述分类表、原生设备控制桥接与 `audit_packages.py` 校验门禁。
